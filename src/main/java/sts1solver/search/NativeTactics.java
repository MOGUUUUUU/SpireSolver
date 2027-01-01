package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.AbstractCreature;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.AbstractOrb;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.BlockPotion;
import com.megacrit.cardcrawl.potions.StrengthPotion;
import com.megacrit.cardcrawl.potions.FirePotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import sts1solver.drive.Driver;
import sts1solver.fast.CombatKernel;
import sts1solver.fast.vanilla.BattlePlanner;
import sts1solver.fast.HandOrderKernel;
import sts1solver.fast.SimpleCards;
import sts1solver.fast.HandOrderPlanner;
import sts1solver.fast.CombatRng;
import sts1solver.fast.EnemyBranches;
import sts1solver.fast.EnemyTurns;
import sts1solver.fast.StanceProof;
import sts1solver.fast.TurnContinuation;
import sts1solver.fast.PhaseContinuation;
import sts1solver.fast.SlimeTurns;
import sts1solver.fast.TurnPlanner;
import sts1solver.fast.PhasePlanner;
import sts1solver.fast.PhaseKernel;
import sts1solver.mirror.CardPrint;
import sts1solver.mirror.World;
import sts1solver.util.Log;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Capture a settled fight once. Fixed enemy schedules can run off-world.
 * Unsupported schedules fail at import without sampling a native turn.
 * Every proposed route must still replay on a fresh fork of the root.
 */
final class NativeTactics {
    private static final boolean TRACE=Boolean.getBoolean("sts1bench.trace");
    private final Input in=new Input();
    private EnemyTurns numeric;
    private EnemyBranches reactive;
    private SlimeTurns splits;
    private boolean detached;
    private CombatRng ai;
    private int shuffleBase,cardBase;
    private final long[] shuffleWords=new long[in.seeds.length+2];
    private final String[] ids=new String[16];
    private final boolean[] upgraded=new boolean[16];
    private int turn,slot=-1,faces,deferredBlock;
    private BeltSnapshot beltSnapshot;
    private RecoverySnapshot finish;
    private BattlePlanner vanilla;
    private sts1solver.fast.vanilla.State fallbackRoot;
    private long previousSteps;
    private String finalPlannerCounts="";
    int genericDepth() { return vanilla==null?0:vanilla.depth(); }
    private String initialStreams;
    // The native monster list can retain dead members of a group. Compact
    // them once at capture; later kills keep their original numeric slots.
    private int roomSize,eliminated;
    private int[] livingSlots;
    private int roomSlot(int target) { return livingSlots==null?target:livingSlots[target]; }
    private boolean sentries,phased,simplePhase,optionalBelt,mediumSlime;
    // Beam widths and rankings are search policies, never part of combat
    // mechanics. All passes share a numeric intent graph.
    private enum PhasePass {
        BASIC(128,21,600000,false), DIVERSITY(80,21,180000,false),
        ACID(64,21,40000,false,30), SPLIT_SETUP(600,21,460000,false,80),
        QUIET_PAIR(180,21,240000,false,60),
        BALANCED(52,35,350000,false),
        DEFENSIVE(52,150,220000,false), SETUP(52,45,220000,true),
        BURST(16,15,120000,true), REORDER(32,50,160000,false),
        SAFEGUARD(80,150,120000,true,80), FINISH(32,150,40000,true,30),
        REBALANCE(12,150,18000,true,20), EARLY_SPLIT(32,35,40000,false,30);
        final int width,injuryWeight,limit,millis;
        final boolean delaySplit;
        PhasePass(int width,int injuryWeight,int limit,boolean delaySplit) {
            this(width,injuryWeight,limit,delaySplit,200);
        }
        PhasePass(int width,int injuryWeight,int limit,boolean delaySplit,int millis) {
            this.millis=millis;
            this.width=width; this.injuryWeight=injuryWeight; this.limit=limit;
            this.delaySplit=delaySplit;
        }
        PhasePass next() {
            switch(this) {
                case BALANCED: return DEFENSIVE;
                case DEFENSIVE: return SETUP;
                case SETUP: return BURST;
                case BURST: return REORDER;
                case REORDER: return SAFEGUARD;
                default: return null;
            }
        }
    }
    private PhasePass phasePass;
    private int phaseWidth,basicWidth,spareCandidates;
    private long spareNanos;
    private boolean lagavulin,louses,nobDuel;
    private PhasePlanner phaseSearch;
    private PhasePlanner.Proposal incumbent;
    private int previousGenerated,previousExpanded;
    private TurnPlanner.Job turnSearch;
    private Route route;
    private HandOrderKernel orderKernel;
    private HandOrderPlanner orderSearch;
    private HandOrderPlanner.Plan orderPlan;
    private boolean orderedHand,orderOptional,fastConfirm;
    private boolean rootRead;

    private final ContinuationBound.PlannerCheck check=new ContinuationBound.PlannerCheck();
    boolean optionalInventory() { return optionalBelt; }
    Input input() { return in; }
    PhaseKernel splitKernel() {
        if(!rootRead || splits==null) throw new IllegalStateException("No detached split position");
        return new PhaseKernel(in,splits,splits.start(),bossMax);
    }
    String stage() { return check.stage; }

    boolean inspectInstalled() {
        if(rootRead) return true;
        long before=System.nanoTime();
        try { return rootRead=readRoot(); }
        finally { inspectUs+=(System.nanoTime()-before)/1000; }
    }
    boolean pending=true;
    private int bossMax;
    private PhasePlanner.Proposal phasePlan;
    int generated,expanded,samples,attempts,rejected,rolls;
    private int proofGenerated,proofExpanded;
    long inspectUs,planUs,replayUs;
    String outcome="skip";

    Estimate estimate() {
        if(vanilla!=null || ready || !pending) return candidate();
        if(!phased) {
            if(route!=null && route.moves!=null) return new Estimate(route.loss,route.potions,route.round);
            return turnSearch==null ? null : turnSearch.estimate();
        }
        PhasePlanner.Proposal prior=phasePlan!=null?phasePlan:incumbent;
        Estimate active=phaseSearch==null?null:phaseSearch.estimate();
        if(prior==null || !prior.win) return active;
        if(active!=null && in.preferWin(in.potionExpectedHp,active.loss,active.potions,active.round,
                prior.loss,prior.used,prior.round)) return active;
        return new Estimate(prior.loss,prior.used,prior.round);
    }

    public String estimatePotionName() {
        Estimate plan=estimate();
        return plan!=null && plan.potions>0?potionName:"";
    }

    // Keep branch counts observable after releasing a completed or
    // rejected search, without retaining the frontiers themselves.
    private String plannerCounts() {
        return vanilla==null?finalPlannerCounts:" vanillaPass="+vanilla.pass()+" encounterPasses="+vanilla.tacticalPasses()
                +" orderCandidates="+vanilla.orderWork()
                +" potionCandidates="+vanilla.potionWork()
                +" reuseActive="+vanilla.reuseActive()+" reuseAt="+vanilla.reuseAt()
                +" reuseEntries="+vanilla.reuseEntries()+" reuseHits="+vanilla.reuseHits()
                +" scoreHits="+vanilla.scoreHits()+" orderHits="+vanilla.orderHits()
                +" invalid="+vanilla.invalid()
                +" deferred="+vanilla.deferred()+vanilla.depthCounters();
    }
    String counters() {
        return " proposals="+generated+" rounds="+expanded+" samples="+samples
                +" attempts="+attempts+" rejected="+rejected+" tactics="+outcome+" rolls="+rolls
                +" inspectUs="+inspectUs+" planUs="+planUs+" replayUs="+replayUs
                +" replaySlices="+replaySlices+" maxReplayUs="+longestReplayUs
                +" kernelSteps="+in.kernelSteps+" numericAI="+detached
                +plannerCounts()
                +(proofGenerated==0?"":" proofProposals="+proofGenerated+" proofExpanded="+proofExpanded);
    }
    private static int amount(AbstractCreature who,String id) {
        AbstractPower power=who.getPower(id);
        return power==null?0:power.amount;
    }
    static boolean passiveRelic(String id) {
        switch(id) {
            case "Burning Blood": case "Ring of the Snake": case "Cracked Core": case "PureWater":
            case "Bag of Preparation": case "Anchor": case "Lantern":
            case "Vajra": case "Oddly Smooth Stone": case "DataDisk": case "Bag of Marbles":
            case "PreservedInsect": case "Red Mask": case "Girya": case "Strawberry":
            case "Empty Cage": return true;
            default: return false;
        }
    }
    static boolean passivePower(String id) {
        switch(id) {
            case "Strength": case "Dexterity": case "Focus":
            case "Vulnerable": case "Frail": case "Weakened": return true;
            default: return false;
        }
    }
    static int kind(String id) {
        switch(id) {
            case "Strike_R": case "Strike_G": case "Strike_P": case "Strike_B":
            case "Bludgeon": case "Slice": case "Swift Strike": return STRIKE;
            case "Defend_R": case "Defend_G": case "Defend_P": case "Defend_B":
            case "Leap": case "Deflect": case "Good Instincts": return DEFEND;
            case "Bash": case "Beam Cell": return BASH;
            case "Neutralize": case "Clothesline": case "Sucker Punch": return NEUTRALIZE;
            case "Prepared": return HandOrderKernel.PREPARED;
            case "Purity": return HandOrderKernel.PURITY;
            case "Madness": return HandOrderKernel.MADNESS;
            case "Forethought": return HandOrderKernel.FORETHOUGHT;
            case "Survivor": return SURVIVOR;
            case "Deadly Poison": return POISON;
            case "Poisoned Stab": return POISON;
            case "Twin Strike": case "Dagger Spray": case "Riddle With Holes": return MULTI_HIT;
            case "Pummel": return PUMMEL;
            case "Sword Boomerang": case "Rip and Tear": return RANDOM_HITS;
            case "Thunderclap": return THUNDERCLAP;
            case "Uppercut": return UPPERCUT;
            case "Leg Sweep": return LEG_SWEEP;
            case "Impervious": case "Die Die Die": case "Backstab": case "Dramatic Entrance": return EXHAUST;
            case "Body Slam": return SLAM;
            case "Seeing Red": return ENERGY;
            case "Flying Knee": case "Conserve Battery": return NEXT_ENERGY;
            case "EmptyFist": case "EmptyBody": return EXIT_STANCE;
            case "JustLucky": return SCRY;
            case "Shockwave": return SHOCKWAVE;
            case "Intimidate": return INTIMIDATE;
            case "Footwork": return FOOTWORK;
            case "Bane": return BANE;
            case "Glacier": return GLACIER;
            case "Barrage": return BARRAGE;
            case "BowlingBash": return BOWLING_BASH;
            case "EmptyMind": return EMPTY_MIND;
            case "Blade Dance": return BLADES;
            case "Cloak And Dagger": return CLOAK;
            case "Dagger Throw": return DAGGER;
            case "Shiv": return SHIV;
            case "Catalyst": return CATALYST;
            case "Eruption": return ERUPTION;
            case "Vigilance": return VIGILANCE;
            case "Zap": return ZAP;
            case "Dualcast": return DUALCAST;
            case "Ball Lightning": return BALL;
            case "Cold Snap": return SNAP;
            case "Coolheaded": return COOL;
            case "Defragment": return DEFRAG;
            case "Anger": return ANGER;
            case "Cleave": case "Consecrate": return CLEAVE;
            // Each of these draws a fixed number after its attack or block.
            case "Pommel Strike": case "Quick Slash": case "Flash of Steel":
            case "Sweeping Beam": case "WheelKick": case "Skim": case "Backflip": return POMMEL;
            case "Shrug It Off": case "Finesse": return SHRUG;
            case "Iron Wave": case "Dash": return WAVE;
            case "Inflame": return INFLAME;
            case "Dazed": case "Clumsy": case "AscendersBane": return ETHEREAL;
            case "Wound": case "Writhe": case "Injury": return INERT;
            case "Burn": case "Decay": return HandOrderKernel.BURN;
            case "Slimed": return SLIMED;
            case "Miracle": return MIRACLE;
            default: return SimpleCards.kind(id);
        }
    }
    private int tokenOf(AbstractCard c) {
        boolean miracle="Miracle".equals(c.cardID);
        if(miracle && (!c.selfRetain || c.cost!=0)) return 0;
        if(!miracle && (c.retain || c.selfRetain) || c.freeToPlayOnce || c.isInAutoplay || c.purgeOnUse
                || c.costForTurn!=c.cost || c.cost>3 || c.baseDamage>100 || c.baseBlock>100) return 0;
        int type=kind(c.cardID);
        if(type==0 || c.cost<0 && type!=ETHEREAL && type!=INERT && type!=HandOrderKernel.BURN) return 0;
        // Body Slam recalculates damage from the current Block at play time.
        int hit=type==SLAM?0:Math.max(0,c.baseDamage), block=Math.max(0,c.baseBlock);
        int magic=miracle?(c.upgraded?2:1):type==CATALYST?(c.upgraded?3:2):Math.max(0,c.baseMagicNumber);
        if(type==MULTI_HIT) magic="Riddle With Holes".equals(c.cardID)?5:2;
        if(type==ENERGY) magic=2;
        if(type==HandOrderKernel.BURN) magic="Decay".equals(c.cardID)?2:c.baseMagicNumber;
        if(type==HandOrderKernel.PREPARED) magic=c.upgraded?2:1;
        if(type==HandOrderKernel.PURITY) magic=c.upgraded?5:3;
        if(type==HandOrderKernel.FORETHOUGHT) magic=c.upgraded?99:1;
        if(type>=HandOrderKernel.PREPARED) {
            // Use the general transition search here. Basic-deck bounds do
            // not include conditional draws, stance changes or delayed energy.
            orderedHand=true;
            if(type==SimpleCards.TERROR && !c.exhaust) return 0;
            magic=SimpleCards.magic(type,c.upgraded,magic);
        }
        if(type==SURVIVOR || type==DAGGER) orderOptional=true;
        if(type==SCRY && (magic<1 || magic>2)) return 0;
        if((type==PUMMEL || type==RANDOM_HITS) && (magic<1 || magic>5)) return 0;
        if((type==PUMMEL || type==ENERGY || type==EXHAUST || type==SHOCKWAVE || type==INTIMIDATE)
                && !c.exhaust) return 0;
        if((type==FOOTWORK || type==EMPTY_MIND) && magic!=(c.upgraded?3:2) ||
                type==INTIMIDATE && magic!=(c.upgraded?2:1) ||
                type==SHOCKWAVE && magic!=(c.upgraded?5:3) || type==GLACIER && magic!=2) return 0;
        // These three cards use constants in the native draw action.
        if(type==POMMEL) {
            if("Backflip".equals(c.cardID)) magic=2;
            if("Quick Slash".equals(c.cardID) || "Flash of Steel".equals(c.cardID)) magic=1;
            if(magic<1 || magic>4) return 0;
        }
        boolean aimed=Driver.needsEnemyTarget(c);
        for(int i=1;i<=faces;i++) if(ids[i].equals(c.cardID) && upgraded[i]==c.upgraded) {
            Card old=in.cards[i];
            return old.hit==hit && old.block==block && old.cost==c.cost && old.magic==magic?i:0;
        }
        if(faces>=15) return 0;
        int id=++faces;
        ids[id]=c.cardID; upgraded[id]=c.upgraded;
        in.cards[id]=new Card(type,c.cost,hit,block,magic,aimed,c.type==AbstractCard.CardType.SKILL);
        if(sentries && "Dazed".equals(c.cardID) || mediumSlime && type==SLIMED)
            in.statusToken=id;
        return id;
    }
    private int[] read(CardGroup pile) {
        int[] tokens=new int[pile.size()];
        for(int i=0;i<tokens.length;i++) if((tokens[i]=tokenOf(pile.group.get(i)))==0) {
            detail="卡牌 "+pile.group.get(i).cardID+"，位置 "+(i+1);
            return null;
        }
        return tokens;
    }
    // The compact turn planner stops at 16 plays. Let the full planner
    // check sustained draws, including engines with a separate finisher.
    private boolean recurringDraws(AbstractPlayer player) {
        int draws=0;
        for(int[] pile:new int[][]{in.hand,in.draw,in.discard}) for(int id:pile) {
            Card c=in.cards[id];
            if(c.kind==SimpleCards.DROPKICK || c.kind==SimpleCards.HEEL_HOOK ||
                    c.cost==0 && (c.kind==POMMEL || c.kind==SHRUG)) {
                draws++;
            }
        }
        if(draws<2) return false;
        // Powers and exhausts can make a larger opening fit. A full
        // hand can still alternate with one card in discard.
        int size=in.hand.length+in.draw.length+in.discard.length;
        if(size>11) for(CardGroup pile:new CardGroup[]{player.hand,player.drawPile,player.discardPile})
            for(AbstractCard card:pile.group) {
                if(card.exhaust || card.isEthereal || card.type==AbstractCard.CardType.POWER) size--;
                if("Purity".equals(card.cardID)) size-=card.baseMagicNumber;
            }
        return size<=11;
    }
    private boolean readRoot() {
        fastConfirm=com.megacrit.cardcrawl.core.Settings.FAST_HAND_CONF;
        check.chip=Driver.readyChip();
        orderedHand=check.chip;
        int healing=ContinuationBound.installedForPlanner(check).healAllowance;
        if(healing<0) { detail=check.missing; return false; }
        optionalBelt=check.optional;
        check.stage="player";
        if(AbstractDungeon.isScreenUp && !check.chip) return false;
        AbstractPlayer p=AbstractDungeon.player;
        turn=GameActionManager.turn;
        // ContinuationBound already ruled out queued actions and plays in
        // flight. An empty hand still has END and possibly a potion.
        if(turn<1 || !p.limbo.isEmpty() || p.hand.size()>10
                || p.hand.size()+p.drawPile.size()+p.discardPile.size()>32) return false;
        in.maxHp=p.maxHealth;
        in.victoryHeal=check.afterVictory;
        check.stage="relics";
        for(AbstractRelic r:p.relics) {
            if(r.getClass()==com.megacrit.cardcrawl.relics.Orichalcum.class) {
                if(((com.megacrit.cardcrawl.relics.Orichalcum)r).trigger || in.orichalcum) {
                    detail="遗物 Orichalcum，已触发或重复";
                    return false;
                }
                orderedHand=in.orichalcum=true;
                continue;
            }
            if(!passiveRelic(r.relicId) && !(r instanceof com.megacrit.cardcrawl.relics.GamblingChip) && !PassiveInventory.outsideCombat(r)) {
                detail="遗物 "+r.relicId; return false;
            }
        }
        check.stage="powers";
        for(AbstractPower power:p.powers) {
            if(passivePower(power.ID)) continue;
            if(power.amount<1 || power.amount>10) { detail="玩家能力 "+power.ID; return false; }
            if("Energized".equals(power.ID)) in.energized=power.amount;
            else if("EnergizedBlue".equals(power.ID)) in.energizedBlue=power.amount;
            else { detail="玩家能力 "+power.ID; return false; }
        }
        if(p.stance==null) return false;
        switch(p.stance.ID) {
            case "Neutral": break;
            case "Wrath": in.stance=WRATH; break;
            case "Calm": in.stance=CALM; break;
            default: return false;
        }
        in.strength=amount(p,"Strength"); in.dexterity=amount(p,"Dexterity"); in.focus=amount(p,"Focus");
        in.hp=p.currentHealth; in.block=p.currentBlock; in.energy=EnergyPanel.totalCount;
        // The native recharge reads this combat's allowance. energyMaster
        // is copied into it at preparation, and may have changed since.
        in.recharge=p.energy.energy; in.handSize=p.gameHandSize; in.slots=p.maxOrbs;
        // A fresh request may follow the payout of both Energized powers.
        // Future fixed-energy bounds depend on recharge, not this initial amount.
        if(in.energy<0 || in.energy>10 || in.recharge<1 || in.recharge>5 || in.handSize<1 ||
                in.handSize>10 || in.slots<0 || in.slots>10) return false;
        check.stage="enemies";
        List<AbstractMonster> room=AbstractDungeon.getMonsters().monsters;
        roomSize=room.size();
        List<AbstractMonster> enemies=room;
        if(SlimeSnapshot.required(room)) {
            if(in.stance!=NEUTRAL || p.hasPower("Vulnerable") || !Driver.settled()) return false;
            SlimeSnapshot resumed=SlimeSnapshot.capture(in,room);
            if(resumed==null) return false;
            splits=resumed.turns;
            bossMax=resumed.maxHp;
            phased=true;
        } else {
            if(roomSize==0 || roomSize>3) return false;
            for(int i=0;i<roomSize;i++) if(room.get(i).isDeadOrEscaped()) {
                if(!EnemySnapshot.eliminated(room.get(i))) return false;
                eliminated|=1<<i;
            }
            if(eliminated!=0) {
                enemies=new ArrayList<>(roomSize);
                livingSlots=new int[roomSize-Integer.bitCount(eliminated)];
                for(int i=0;i<roomSize;i++) if((eliminated&(1<<i))==0) {
                    livingSlots[enemies.size()]=i;
                    enemies.add(room.get(i));
                }
            }
            in.enemies=enemies.size();
            if(in.enemies==0) return false;
            for(int i=0;i<in.enemies;i++) {
                AbstractMonster m=enemies.get(i);
                if(m.isDeadOrEscaped() || m.currentHealth<=0 || m.currentHealth>512 || m.currentBlock>256) return false;
                switch(m.getClass().getSimpleName()) {
                    case "Cultist":
                        // Multiple cultists continue the same Ritual schedule
                        // after an ally dies. Mixed encounters are not covered.
                        if(in.enemies>1) for(AbstractMonster ally:enemies)
                            if(!"Cultist".equals(ally.getClass().getSimpleName())) return false;
                        break;
                    case "GremlinWizard": case "GremlinTsundere": case "TorchHead":
                    case "BanditBear": case "BanditLeader":
                    case "JawWorm": case "SlaverBlue": case "GremlinNob":
                        if(in.enemies>1 || eliminated!=0) return false;
                        break;
                    case "AcidSlime_M": case "SpikeSlime_M":
                        if(in.enemies>1) in.branching=true;
                        mediumSlime=true;
                        break;
                    case "FungiBeast": case "AcidSlime_S": case "GremlinFat": case "GremlinThief":
                        if(in.enemies>1) in.branching=true;
                        break;
                    case "SpikeSlime_S":
                        for(AbstractMonster ally:enemies) if(ally.getClass()!=m.getClass()) in.branching=true;
                        break;
                    case "Sentry": sentries=true; break;
                    case "Lagavulin":
                        if(in.enemies!=1 || eliminated!=0) return false;
                        lagavulin=in.attrition=true;
                        in.branching=m.intent==AbstractMonster.Intent.SLEEP || m.hasPower("Metallicize");
                        break;
                    case "LouseNormal": case "LouseDefensive":
                        louses=in.branching=true;
                        in.curl|=Input.pack(amount(m,"Curl Up"),i);
                        break;
                    case "SlimeBoss":
                        if(in.enemies!=1 || eliminated!=0 || m.currentHealth*2<=m.maxHealth || m.maxHealth>255 ||
                                m.currentHealth>m.maxHealth || m.currentBlock!=0 || in.stance!=NEUTRAL ||
                                p.hasPower("Vulnerable") || !m.hasPower("Split") ||
                                !EnemySnapshot.ticking(p) || !EnemySnapshot.ready(m,m.nextMove)) return false;
                        phased=true;
                        bossMax=m.maxHealth;
                        break;
                    default: detail="敌人 "+m.id; return false;
                }
                for(AbstractPower power:m.powers) {
                    if(phased && "Split".equals(power.ID)) continue;
                    if("FungiBeast".equals(m.getClass().getSimpleName())
                            && "Spore Cloud".equals(power.ID)) continue;
                    if(lagavulin && "Metallicize".equals(power.ID)) continue;
                    if(louses && "Curl Up".equals(power.ID) && power.amount>=0 && power.amount<=64) continue;
                    if(power.amount<0 || power.amount>64) return false;
                    switch(power.ID) {
                        case "Poison":
                            if(phased || lagavulin && in.branching) return false;
                            in.poison|=Input.pack(power.amount,i);
                            break;
                        case "Strength": case "Anger": case "Ritual": case "Artifact":
                        case "Vulnerable": case "Weakened": break;
                        default: detail="敌人能力 "+power.ID; return false;
                    }
                }
                in.enemyHp|=Input.pack(m.currentHealth,i);
                in.vulnerable|=Input.pack(amount(m,"Vulnerable"),i);
                in.weak|=Input.pack(amount(m,"Weakened"),i);
                in.artifact|=Input.pack(amount(m,"Artifact"),i);
            }
        }
        check.stage="powers";
        if(in.branching && (sentries || lagavulin && in.slots!=0)) return false;
        boolean emptyOrb=false;
        for(int i=0;i<p.orbs.size();i++) {
            AbstractOrb orb=p.orbs.get(i);
            if(orb instanceof com.megacrit.cardcrawl.orbs.EmptyOrbSlot) { emptyOrb=true; continue; }
            // Evoking and channeling assume an occupied prefix of the slots.
            if(emptyOrb || i>=in.slots) return false;
            if(orb instanceof com.megacrit.cardcrawl.orbs.Lightning) in.orbs|=LIGHTNING<<(i*2);
            else if(orb instanceof com.megacrit.cardcrawl.orbs.Frost) in.orbs|=FROST<<(i*2);
            else return false;
        }
        check.stage="cards";
        in.hand=read(p.hand); in.draw=read(p.drawPile); in.discard=read(p.discardPile);
        if(in.hand==null || in.draw==null || in.discard==null) return false;
        if(recurringDraws(p)) return false;
        for(int i=1;i<=faces;i++) {
            int kind=in.cards[i].kind;
            if(kind==BLADES || kind==CLOAK) {
                if(in.cards[i].magic<1 || in.cards[i].magic>4) return false;
                AbstractCard shiv=com.megacrit.cardcrawl.helpers.CardLibrary.getCard("Shiv");
                if(shiv==null || (in.shivToken=tokenOf(shiv))==0) return false;
            }
        }
        check.stage="belt";
        int enabled=0,first=-1;
        boolean general=orderedHand || in.enemies!=1 || phased || in.branching || sentries || healing!=check.afterVictory;
        String missingDrink=null;
        for(int i=0;i<p.potions.size();i++) {
            AbstractPotion pot=p.potions.get(i);
            if(pot==null || pot instanceof PotionSlot) continue;
            PotionPolicy.Mode mode=PotionPolicy.modeFor(i,pot.ID);
            if(mode==PotionPolicy.Mode.DISABLED) continue;
            enabled++;
            first=i;
            if(BeltSnapshot.kind(pot)==null) missingDrink=pot.ID;
            if(mode==PotionPolicy.Mode.FORCE || !(pot instanceof BlockPotion || pot instanceof StrengthPotion)
                    || in.attrition && (!lagavulin || !(pot instanceof BlockPotion))) general=true;
        }
        if(enabled>0) {
            AbstractPotion pot=p.potions.get(first);
            if(missingDrink!=null) {
                // Read the complete belt into the general numeric model.
                // No unused narrow forecast or speculative potion-free run.
                detail="药水 "+missingDrink;
                return false;
            } else if(enabled==1 && pot instanceof FirePotion) {
                if(!pot.canUse() || pot.getPotency()<=0) return false;
                slot=first;
                in.fire=pot.getPotency();
                in.forced=PotionPolicy.modeFor(first,pot.ID)==PotionPolicy.Mode.FORCE;
            } else if(enabled==1 && !general) {
                int potency=pot.getPotency();
                if(!pot.canUse() || potency<=0) return false;
                slot=first;
                if(pot.getClass()==BlockPotion.class) in.blockPotion=potency;
                else in.strengthPotion=potency;
            } else {
                if(phased) { detail="分裂阶段药水 "+pot.ID; return false; }
                beltSnapshot=new BeltSnapshot();
                for(int i=0;i<p.potions.size();i++) {
                    AbstractPotion b=p.potions.get(i);
                    if(b==null || b instanceof PotionSlot || PotionPolicy.modeFor(i,b.ID)==PotionPolicy.Mode.DISABLED)
                        continue;
                    if(!beltSnapshot.add(i,b)) { detail="药水 "+b.ID+"，槽位 "+(i+1); return false; }
                }
                orderedHand=true;
                optionalBelt=false;
                potionName=enabled==1?pot.name:"多槽药水";
            }
        }
        if(slot>=0) potionName=p.potions.get(slot).name;
        if(slot>=0 && !in.forced)
            in.potionExpectedHp=PotionPolicy.expectedHp(slot,p.potions.get(slot).ID);
        if(optionalBelt && in.attrition) {
            // Keep the attrition horizon strictly potion-free. A covered
            // win is eligible only if it can realize the full loss bound.
            if(!lagavulin || in.blockPotion<=0) return false;
            if(in.contains(SLAM)) return false;
            deferredBlock=in.blockPotion;
            in.blockPotion=0;
        }
        if(phased) {
            // Phase plans have no Artifact charges in their per-enemy state.
            if(in.artifact!=0) return false;
            // Only the original pre-split boss can use the basic-deck loss witness.
            simplePhase=splits==null && in.fire==0 && in.orbs==0;
            if(in.orbs!=0) return false;
            for(int i=1;i<=faces;i++) {
                int k=in.cards[i].kind;
                if(upgraded[i] || !(ids[i].equals("Strike_R") || ids[i].equals("Defend_R") ||
                        ids[i].equals("Bash") || ids[i].equals("Slimed") || ids[i].equals("AscendersBane")))
                    simplePhase=false;
                if(!PhaseKernel.supports(k)) return false;
                if(k==SLIMED) in.statusToken=i;
            }
        }
        if((phased || mediumSlime) && in.statusToken==0) {
            if(faces>=15) return false;
            ids[++faces]="Slimed";
            in.cards[faces]=new Card(SLIMED,1,0,0,0,false,false);
            in.statusToken=faces;
        }
        if(sentries && in.statusToken==0) {
            if(faces>=15) return false;
            ids[++faces]="Dazed";
            in.cards[faces]=new Card(ETHEREAL,-2,0,0,0,false,false);
            in.statusToken=faces;
        }
        CombatRng shuffle=EnemySnapshot.snapshot(AbstractDungeon.shuffleRng);
        CombatRng card=EnemySnapshot.snapshot(AbstractDungeon.cardRandomRng);
        ai=EnemySnapshot.snapshot(AbstractDungeon.aiRng);
        if(shuffle==null || card==null || ai==null) return false;
        initialStreams=sts1solver.mirror.RngStamp.of();
        shuffleBase=shuffle.counter(); cardBase=card.counter();
        in.cardRandom=card.start();
        shuffleWords[0]=shuffle.first(); shuffleWords[1]=shuffle.second();
        for(int i=0;i<in.seeds.length;i++) {
            in.seeds[i]=shuffle.randomLong();
            shuffleWords[i+2]=shuffle.second();
        }
        if(splits!=null) {
            // A four-slot schedule stores the monsters separately from the
            // ordinary three-slot forecast. Only player stats are needed here.
            Frame initial=in.frames[0]=new Frame();
            initial.strength=in.strength; initial.dexterity=in.dexterity;
            initial.frail=amount(p,"Frail"); initial.weak=amount(p,"Weakened");
            detached=true; samples=1;
        } else {
            Frame initial=takeFrame(0);
            if(initial==null) return false;
            if(phased) {
                AbstractMonster boss=enemies.get(0);
                if((boss.nextMove==1 || boss.nextMove==2 || boss.nextMove==4) &&
                        boss.damage.size()==2 && !boss.hasPower("Ritual") && !boss.hasPower("Anger")) {
                    int slam=boss.damage.get(1).base+amount(boss,"Strength");
                    if(slam>0 && initial.attacks[0]==(boss.nextMove==1?slam:0))
                        splits=new SlimeTurns(AbstractDungeon.ascensionLevel,boss.nextMove,slam,ai);
                }
            } else if(in.branching) in.branch=reactive=EnemySnapshot.captureBranches(in,initial,enemies);
            else numeric=EnemySnapshot.capture(in,initial,enemies);
            if(numeric!=null) {
                // Eager, immutable frames keep the sentry subset masks valid.
                // A long fight can outlive the old ten-turn native sample.
                if(sentries) for(int i=1;i<in.frames.length;i++) in.frames[i]=numeric.apply(i);
                else in.nextFrame=numeric;
                nobDuel=TurnPlanner.stanceDuel(in) && "GremlinNob".equals(enemies.get(0).getClass().getSimpleName());
            }
            detached=numeric!=null || reactive!=null || splits!=null;
            if(!detached) { in.frames[0]=null; samples=0; }
        }
        if(!detached) { check.stage="forecast"; detail="敌人行动 "+enemies.get(0).id; return false; }
        if(orderedHand) {
            if(phased || optionalBelt || deferredBlock>0) { check.stage="hand-order-combination"; return false; }
            orderKernel=new HandOrderKernel(in,fastConfirm,check.chip,beltSnapshot==null?null:beltSnapshot.belt);
        }
        check.stage=(in.utilityPotion() || deferredBlock>0)?"belt-duel":optionalBelt?"no-loss":"accepted";
        return true;
    }
    private Frame takeFrame(int round) {
        AbstractPlayer p=AbstractDungeon.player;
        if(GameActionManager.turn!=turn+round || !check.chip && !Driver.settled()) return null;
        List<AbstractMonster> mobs=AbstractDungeon.getMonsters().monsters;
        if(mobs.size()!=roomSize) return null;
        Frame f=new Frame();
        f.strength=amount(p,"Strength"); f.dexterity=amount(p,"Dexterity");
        f.vulnerable=amount(p,"Vulnerable"); f.frail=amount(p,"Frail"); f.weak=amount(p,"Weakened");
        for(int i=0;i<in.enemies;i++) {
            AbstractMonster m=mobs.get(roomSlot(i));
            if(in.branching && m.isDeadOrEscaped()) continue;
            if(m.intent==null || m.intent==AbstractMonster.Intent.DEBUG || m.isDeadOrEscaped()) return null;
            if(lagavulin && (m.intent==AbstractMonster.Intent.SLEEP || m.hasPower("Metallicize"))) f.sleeping=true;
            f.armor[i]=m.currentBlock;
            f.moves[i]=m.nextMove;
            f.enrage+=amount(m,"Anger");
            if(m.intent.name().startsWith("ATTACK")) {
                if(m.getIntentBaseDmg()<=0) return null;
                f.attacks[i]=m.getIntentBaseDmg()+amount(m,"Strength");
            } else if(sentries && m.intent==AbstractMonster.Intent.DEBUFF) f.status[i]=1;
        }
        if(!in.branching || round==0) in.frames[round]=f;
        samples++;
        if(TRACE) Log.info("FORECAST t="+(turn+round)+" a="+java.util.Arrays.toString(f.attacks)
                +" b="+f.armor[0]+" anger="+f.enrage+" vuln="+f.vulnerable);
        return f;
    }
    private void beginTurns() {
        boolean wide=sentries || nobDuel || in.attrition && !in.branching;
        turnSearch=in.utilityPotion() ? TurnPlanner.Job.belt(in,1000000,180000000L) :
                optionalBelt && deferredBlock==0 ? TurnPlanner.Job.perfect(in,24000,12000000L) :
                new TurnPlanner.Job(in,wide?400000:260000,wide?120000000L:80000000L);
    }

    private void beginPhase(PhasePass pass) {
        phasePass=pass;
        phaseWidth=Integer.getInteger("sts1bench.phaseWidth",pass.width);
        long time=Long.getLong("sts1bench.phaseMs",(long)pass.millis)*1000000L;
        int cap=Integer.getInteger("sts1bench.phaseLimit",pass.limit);
        int weight=Integer.getInteger("sts1bench.phaseSafety",pass.injuryWeight);
        if(pass==PhasePass.BASIC) {
            spareNanos=time;
            spareCandidates=cap;
        }
        if(pass==PhasePass.REORDER) {
            spareNanos=Long.getLong("sts1bench.phaseMs",(long)PhasePass.SAFEGUARD.millis)*1000000L;
            spareCandidates=Integer.getInteger("sts1bench.phaseLimit",PhasePass.SAFEGUARD.limit);
        }
        if(pass==PhasePass.EARLY_SPLIT || pass==PhasePass.SPLIT_SETUP || pass==PhasePass.QUIET_PAIR) {
            time=Math.min(time,spareNanos);
            cap=Math.min(cap,spareCandidates);
        }
        if(pass==PhasePass.REBALANCE || pass==PhasePass.ACID)
            phaseSearch=phaseSearch.refineWithinBudget(time,cap);
        else phaseSearch=phaseSearch==null ? new PhasePlanner(in,splits,splits.start(),bossMax,
                time,cap,weight,pass.delaySplit) : phaseSearch.nextPass(time,cap,weight,pass.delaySplit);
        // The defensive pass can concentrate on surviving with more HP.
        // Keep the first two delayed-split rankings independent so their slots
        // still represent alternative ways to reach the split.
        if(pass==PhasePass.DEFENSIVE && incumbent!=null && incumbent.win) phaseSearch.improve(incumbent);
        // When the first split was costly, test a broader delayed split.
        // Only a strict improvement over all preceding passes is eligible.
        if(pass==PhasePass.SAFEGUARD) phaseSearch.improve(incumbent);
        if(pass==PhasePass.FINISH || pass==PhasePass.REBALANCE) {
            phaseSearch.improve(incumbent);
            phaseSearch.preferBoardDiversity();
        }
        if(pass==PhasePass.REORDER) phaseSearch.followSplit(incumbent);
        if(pass==PhasePass.EARLY_SPLIT) phaseSearch.beforeSlam(incumbent);
        if(pass==PhasePass.BASIC) basicWidth=phaseWidth;
        if(pass==PhasePass.DIVERSITY) phaseSearch.preferDeckDiversity();
        if(pass==PhasePass.ACID) phaseSearch.focusAcid();
        if(pass==PhasePass.SPLIT_SETUP || pass==PhasePass.QUIET_PAIR) phaseSearch.prepareSplit();
    }
    private static boolean preferred(PhasePlanner.Proposal a,PhasePlanner.Proposal b,Input input) {
        if(a.moves==null) return false;
        if(b==null || a.win!=b.win) return b==null || a.win;
        if(!a.win) return a.remaining<b.remaining;
        return input.preferWin(input.potionExpectedHp,a.loss,a.used,a.round,b.loss,b.used,b.round);
    }
    // Each completed pass owns its proposal. Only strict improvements
    // displace the incumbent, so the most recent displaced win ranks first.
    // Reuse its existing checkpoints without retaining the old search.
    static final class PhaseBackups {
        private final ArrayDeque<PhasePlanner.Proposal> wins=new ArrayDeque<>(2);
        private final Input input=new Input();
        PhaseBackups() { this(0); }
        PhaseBackups(int price) { input.potionExpectedHp=price; }
        private static boolean complete(PhasePlanner.Proposal p) {
            if(p==null || !p.win || p.moves==null || p.moves.length==0 ||
                    p.checkpoints==null || p.checkpoints.length!=p.moves.length) return false;
            for(PhasePlanner.Position state:p.checkpoints) if(state==null) return false;
            return true;
        }
        void displaced(PhasePlanner.Proposal prior,PhasePlanner.Proposal winner) {
            if(!complete(prior) || !complete(winner) || !preferred(winner,prior,input)) return;
            wins.removeIf(p->Arrays.equals(p.moves,winner.moves) || Arrays.equals(p.moves,prior.moves));
            if(Arrays.equals(prior.moves,winner.moves)) return;
            if(wins.size()==2) wins.removeLast();
            wins.addFirst(prior);
        }
        PhasePlanner.Proposal next() { return wins.pollFirst(); }
    }
    private void planPhase(long sliceEnd) {
        while(true) {
            // Charge running time, never the pause between UI slices.
            boolean refining=phasePass==PhasePass.BASIC ||
                    phasePass==PhasePass.SAFEGUARD || phasePass==PhasePass.REBALANCE
                    || phasePass==PhasePass.FINISH;
            long start=refining?System.nanoTime():0;
            PhasePlanner.Proposal proposed=phaseSearch.advance(phaseWidth,sliceEnd);
            if(refining) spareNanos-=System.nanoTime()-start;
            rolls=splits.rolls();
            generated=previousGenerated+phaseSearch.generated();
            expanded=previousExpanded+phaseSearch.expanded();
            if(proposed==null) return;
            if(refining) spareCandidates-=proposed.generated;
            // Additional basic-deck passes may only replace a completed
            // first-pass line with an actual win.
            boolean winOnly=phasePass==PhasePass.DIVERSITY || phasePass==PhasePass.ACID
                    || phasePass==PhasePass.SPLIT_SETUP || phasePass==PhasePass.QUIET_PAIR;
            if((!winOnly || proposed.win) && preferred(proposed,incumbent,in)) {
                phaseSearch.fillCheckpoints();

                incumbent=proposed;
            }
            // If upgrading or scaling is possible, defensive setup can be
            // worth delaying the split. Compare only replayable objectives.
            PhasePass next=phasePass.next();
            if(phasePass==PhasePass.BASIC && !proposed.win && !proposed.truncated
                    && proposed.moves!=null && basicWidth>=PhasePass.BASIC.width)
                next=PhasePass.DIVERSITY;
            if(phasePass==PhasePass.DIVERSITY && !proposed.win && !proposed.truncated
                    && PhasePlanner.quietSplit(incumbent)) next=PhasePass.ACID;
            // A different first wave calls for a different setup. Borrow
            // only unused BASIC time and proposals, never the native budget.
            if(phasePass==PhasePass.DIVERSITY && next==null && !proposed.win && !proposed.truncated
                    && spareCandidates>0 && spareNanos>0 && in.recharge==3 && in.handSize==5
                    && in.strength==0 && in.dexterity==0 && splits!=null && splits.acidAttacksAlone())
                next=PhasePass.SPLIT_SETUP;
            // Two setup turns in a row reward different pre-split hands.
            // Only use leftover BASIC work after the existing passes fail.
            if(next==null && simplePhase && phasePass!=PhasePass.QUIET_PAIR
                    && basicWidth>=PhasePass.BASIC.width && !proposed.truncated
                    && incumbent!=null && !incumbent.win && spareCandidates>0 && spareNanos>0
                    && in.recharge==3 && in.handSize==5 && in.strength==0 && in.dexterity==0
                    && splits!=null && splits.quietPair()) next=PhasePass.QUIET_PAIR;
            if(next==PhasePass.REORDER && (incumbent==null || !incumbent.win)) next=null;
            // All post-REORDER refinements together fit in the safeguard budget.
            if(next==PhasePass.SAFEGUARD && !PhasePlanner.lostAfterSplit(incumbent))
                next=PhasePlanner.slowAfterSplit(incumbent)?PhasePass.FINISH:null;
            if(phasePass==PhasePass.SAFEGUARD && !proposed.truncated && !proposed.win)
                next=PhasePass.REBALANCE;
            if(next==null && !simplePhase && phasePass!=PhasePass.EARLY_SPLIT
                    && !proposed.truncated && spareCandidates>0 && spareNanos>0
                    && PhasePlanner.tryEarlySplit(incumbent)) next=PhasePass.EARLY_SPLIT;
            if(next!=null && System.getProperty("sts1bench.phaseSafety")==null) {
                previousGenerated=generated;
                previousExpanded=expanded;
                beginPhase(next);
                continue;
            }
            phasePlan=incumbent!=null?incumbent:proposed;
            if(TRACE) Log.info("PHASE win="+phasePlan.win+" round="+phasePlan.round+
                    " loss="+phasePlan.loss+" remaining="+phasePlan.remaining+" oracle="+rolls);
            return;
        }
    }

    void release() {
        pending=false;
        replay=null;
        locked=null;
        in.nextFrame=null;
        in.branch=null;
        finalPlannerCounts=plannerCounts();
        vanilla=null; fallbackRoot=null;
        phaseSearch=null;
        turnSearch=null;
        phaseContinuation=null;
        continuation=null;
    }

    private boolean matches(AbstractCard c,int token) {
        int id=orderKernel==null?token:orderKernel.base(token);
        if(id<=0 || !ids[id].equals(c.cardID) || upgraded[id]!=c.upgraded) return false;
        return orderKernel==null || c.freeToPlayOnce==orderKernel.once(token) &&
                (!orderKernel.mad(token) || c.cost==0);
    }
    Action bind(int move,int[] targets,State before,boolean last) {
        if(index(move)==END) return Action.endTurn();
        AbstractPlayer p=AbstractDungeon.player;
        int index=index(move), t=target(move);
        if(t>=0) t=targets!=null?targets[t]:roomSlot(t);
        AbstractMonster m=t<0?null:AbstractDungeon.getMonsters().monsters.get(t);
        if(m!=null && m.isDeadOrEscaped()) return null;
        String name=m==null?"":MonsterLabels.of(m);
        if(index==POTION) {
            if(beltSnapshot!=null) return beltSnapshot.bind(p.potions,token(move)-1,t,name);
            if(slot<0 || slot>=p.potions.size()) return null;
            AbstractPotion pot=p.potions.get(slot);
            if(pot==null || !PotionPolicy.allowsUse(slot,pot.ID) || !pot.canUse()) return null;
            if(in.utilityPotion()) {
                Class<?> expected=in.blockPotion>0?BlockPotion.class:StrengthPotion.class;
                if(t!=-1 || pot.getClass()!=expected || pot.getPotency()!=in.blockPotion+in.strengthPotion ||
                        PotionPolicy.modeFor(slot,pot.ID)!=PotionPolicy.Mode.SMART) return null;
            } else if(!(pot instanceof FirePotion)) return null;
            return Action.potion(slot,t,pot.name+"::"+name,pot.ID);
        }
        List<AbstractCard> hand=p.hand.group;
        if(index>=hand.size() || !matches(hand.get(index),token(move))) return null;
        AbstractCard c=hand.get(index);
        if(!Driver.playerCanUse(c,p,m)) return null;
        Action a=Action.boundCard(index,t,Driver.energyFor(c,p),c.name,name,c.cardID,
                Legal.uuidOf(c),CardPrint.of(c));
        int k=chosen(move);
        if(in.cards[token(move)].kind==SCRY) {
            int count=Math.min(p.drawPile.size(),in.cards[token(move)].magic);
            if(count==0) return k<0?a:null;
            if(k>3 || count==1 && k>0) return null;
            List<AbstractCard> offered=new ArrayList<>(count), picked=new ArrayList<>(count);
            for(int i=0;i<count;i++) offered.add(p.drawPile.group.get(p.drawPile.size()-1-i));
            if(k>=0) picked.add(offered.get(k&1));
            if(k>=2) picked.add(offered.get(1-(k&1)));
            String prints="",display="";
            for(AbstractCard d:picked) {
                int slot=offered.indexOf(d);
                if(!prints.isEmpty()) { prints+=","; display+=","; }
                prints+=Driver.choiceAt(Driver.SelectionKind.GRID,count,slot,d);
                display+=choiceName(d,offered,slot);
            }
            a=a.withChoice(Driver.namesOf(picked),display,Driver.uuidsOf(picked),prints,"GRID");
            a.screenOffered=Solver.stateRun(offered);
            return a;
        }
        if(k<0) return a;
        boolean dagger=in.cards[token(move)].kind==DAGGER;
        if(last && dagger) return a;
        int count=hand.size()-1+(dagger && (!p.drawPile.isEmpty() || !p.discardPile.isEmpty())?1:0);
        if(count==1) return a; // automatic discard
        if(k==index || k>hand.size() || k==hand.size() && !dagger) return null;
        List<AbstractCard> offered=new ArrayList<>(hand);
        offered.remove(index);
        if(count>offered.size()) {
            if(!p.drawPile.isEmpty()) offered.add(p.drawPile.getTopCard());
            else {
                int next=before.nextDiscardIndex(in);
                if(next<0 || next>=p.discardPile.size()) return null;
                offered.add(p.discardPile.group.get(next));
            }
        }
        int pick=k>index?k-1:k;
        if(pick>=count) return null;
        AbstractCard d=offered.get(pick);
        if(!matches(d,face(move))) return null;
        return a.withChoice(d.cardID,choiceName(d,offered,pick),Legal.uuidOf(d),
                Driver.choiceAt(Driver.SelectionKind.HAND,count,pick,d),"HAND");
    }

    // Replay a locked answer from the physical identities visible before
    // the play. Draws crossing a shuffle refer back to the original discard.
    private Action bindOrder(State before,int move,long answer) {
        if(answer==0) return bind(move,null,before,false);
        AbstractPlayer p=AbstractDungeon.player;
        int[] source=new int[10];
        int n=orderKernel.offered(before,move,source);
        if(n!=HandOrderKernel.size(answer)) return null;
        List<AbstractCard> offered=new ArrayList<>(n),picked=new ArrayList<>(),moved=new ArrayList<>();
        for(int i=0;i<n;i++) {
            int j=source[i];
            if(j>=0) offered.add(p.hand.group.get(j));
            else {
                int at=orderKernel.drawIndex(before,-1-j);
                if(at==Integer.MIN_VALUE) return null;
                offered.add(at>=0?p.drawPile.group.get(at):p.discardPile.group.get(-1-at));
            }
        }
        StringBuilder display=new StringBuilder(),prints=new StringBuilder(),moves=new StringBuilder();
        StringBuilder movedPrints=new StringBuilder();
        for(int i=0;i<HandOrderKernel.moved(answer);i++) {
            int at=HandOrderKernel.move(answer,i);
            AbstractCard card=offered.get(at);
            if(i>0) moves.append("、");
            moves.append("第").append(1+HandOrderKernel.moveSlot(answer,i)).append("张").append(card.name);
            if(i>0) movedPrints.append(',');
            movedPrints.append(Driver.choiceAt(Driver.SelectionKind.HAND,n,at,card));
            moved.add(card);
        }
        for(int i=0;i<HandOrderKernel.picked(answer);i++) {
            int j=HandOrderKernel.pick(answer,i);
            AbstractCard card=offered.get(j);
            if(i>0) { display.append(','); prints.append(','); }
            display.append(card.name).append("（第").append(1+HandOrderKernel.clickSlot(answer,i)).append("张）");
            prints.append(Driver.choiceAt(Driver.SelectionKind.HAND,n,j,card));
            picked.add(card);
        }
        String ids=Driver.namesOf(picked),uuids=Driver.uuidsOf(picked);
        String back=Driver.namesOf(moved),refs=Driver.uuidsOf(moved);
        if(move==HandOrderKernel.CHIP) {
            Action selection=Action.selectionWithMoves(ids,display.toString(),uuids,prints.toString(),back,refs,moves.toString(),"HAND");
            selection.movedPrints=movedPrints.toString();
            return selection;
        }
        Action a=bind(move,null,before,false);
        if(a==null) return null;
        a.moved=back; a.movedUuids=refs; a.movedPrints=movedPrints.toString(); a.movedDisplay=moves.toString();
        return a.withChoice(ids,display.toString(),uuids,prints.toString(),"HAND");
    }

    private boolean planOrders(long deadline) {
        if(orderSearch==null) orderSearch=new HandOrderPlanner(orderKernel);
        while(System.nanoTime()<deadline) {
            boolean done=orderSearch.advance(256);
            generated=baseGenerated+orderSearch.generated();
            expanded=baseExpanded+orderSearch.expanded();
            if(done) {
                orderPlan=orderSearch.route();
                return true;
            }
        }
        return false;
    }

    private State[] orderStates() {
        State[] states=new State[orderPlan.moves.length];
        states[0]=orderKernel.root();
        for(int i=1;i<states.length;i++) {
            states[i]=new State();
            if(!orderKernel.step(states[i-1],states[i],orderPlan.moves[i-1],orderPlan.answers[i-1]))
                throw new IllegalStateException("Invalid numeric order at "+i);
        }
        return states;
    }

    private static String choiceName(AbstractCard card,List<AbstractCard> offered,int slot) {
        for(AbstractCard other:offered) if(other!=card && card.cardID.equals(other.cardID)
                && card.upgraded==other.upgraded) return card.name+"（第"+(slot+1)+"张）";
        return card.name;
    }

    private String phaseMismatch(PhasePlanner.Position state,int[] slots) {
        List<AbstractMonster> enemies=AbstractDungeon.getMonsters().monsters;
        AbstractPlayer p=AbstractDungeon.player;
        if(amount(p,"Weakened")!=state.playerWeak() || amount(p,"Frail")!=state.playerFrail())
            return "playerPowers-"+state.playerWeak()+"-"+state.playerFrail();
        for(int i=0;i<state.count();i++) {
            if(slots[i]<0 || slots[i]>=enemies.size()) return "order";
            AbstractMonster m=enemies.get(slots[i]);
            if(Math.max(0,m.currentHealth)!=state.enemy(i)) return "phaseHp-"+i+"-"+state.enemy(i);
            if(state.enemy(i)==0) continue;
            if(m.maxHealth!=state.maximum(i) || m.currentBlock!=0) return "phaseStats-"+i;
            String id=m.getClass().getSimpleName();
            int kind;
            switch(id) {
                case "SlimeBoss": kind=PhasePlanner.BOSS; break;
                case "SpikeSlime_L": kind=PhasePlanner.SPIKE; break;
                case "AcidSlime_L": kind=PhasePlanner.ACID; break;
                case "SpikeSlime_M": kind=PhasePlanner.SMALL_SPIKE; break;
                case "AcidSlime_M": kind=PhasePlanner.SMALL_ACID; break;
                default: return "identity";
            }
            if(kind!=state.kind(i)) return "kind-"+i+"-"+state.kind(i);
            if(state.enemyVulnerable(i)!=amount(m,"Vulnerable")) return "phaseVulnerable-"+i;
            if(state.enemyWeak(i)!=amount(m,"Weakened")) return "phaseWeak-"+i;
            int expected=state.splitting(i)?3:state.move(i);
            if(expected!=m.nextMove) return "intent-"+i+"-"+expected+"-got-"+m.nextMove;
            int hit=m.intent!=null && m.intent.name().startsWith("ATTACK")?
                    m.getIntentBaseDmg()+amount(m,"Strength"):0;
            if(hit!=state.attackBase(i)) return "phaseAttack-"+i;
        }
        return null;
    }

    private Solver.ReplayCursor beginPhaseReplay() {
        PhasePlanner.Proposal a=phasePlan;
        if(a.moves==null) { outcome="miss"; return null; }
        int[] slots=new int[4];
        ReplayPiles physical=new ReplayPiles(in);
        return new Solver.ReplayCursor(a.moves.length,i->{
            PhasePlanner.Position state=a.checkpoints[i];
            if(i==0 || index(a.moves[i-1])==END) {
                int n=0;
                List<AbstractMonster> enemies=AbstractDungeon.getMonsters().monsters;
                for(int k=0;k<enemies.size();k++) if(!enemies.get(k).isDeadOrEscaped()) {
                    if(n==slots.length) return null;
                    slots[n++]=k;
                }
                if(n!=state.count()) return null;
            }
            String why=mismatch(state,slots);
            if(why==null) why=physical.check();
            if(why==null && i+1<a.moves.length && !physical.expect(state,a.moves[i],a.checkpoints[i+1]))
                why="physicalTransition";
            Action action=why==null?bind(a.moves[i],slots,state,i+1==a.moves.length):null;
            if(action==null) detail="第 "+(i+1)+" 步 "+(why==null?"动作绑定":why);
            if(TRACE || action==null && Boolean.getBoolean("sts1bench.audit"))
                Log.info("PHASE-STEP i="+i+" want="+index(a.moves[i])+" target="+target(a.moves[i])
                        +" check="+why+" bind="+(action!=null)+" "+sts1solver.mirror.Digest.ofCurrent());
            return action;
        },()->terminalMatches(a.checkpoints[a.moves.length-1],a.moves[a.moves.length-1]));
    }
    private Solver.Result finishPhaseReplay(long startedAt) {
        PhasePlanner.Proposal a=phasePlan;
        List<Action> path=replay.list;
        List<Solver.Step> steps=replay.steps;
        if(Solver.lastReplayFailedAt()>=0 || steps.size()!=path.size() || steps.isEmpty()) return null;
        Solver.Step last=steps.get(steps.size()-1);
        if(TRACE) Log.info("PHASE-END win="+last.endsInVictory()+" hp="+last.hp+" turn="+last.turn+" after="+last.turnAfter);
        if(last.endsInVictory()!=a.win || last.hp!=in.hp-a.loss || last.turn!=turn+a.round) return null;
        if(!PotionPolicy.satisfied(PotionPolicy.mustUse(),path)) return null;
        if(last.monsterHp==null || last.monsterHp.length==0) return null;
        for(int hp:last.monsterHp) if(hp>0) return null;
        Solver.Result r=new Solver.Result(steps,a.win,a.loss,last.turnAfter,0,0,System.currentTimeMillis()-startedAt,
                "phase",0,0,Collections.<String>emptyList(),false,0,0,0,steps.size(),0,false);
        if(r.potionsUsed!=a.used || r.potionHpSpent!=potionCost(a.used)) return null;
        r.startHp=in.hp;
        r.netHpValue=a.loss;
        r.planVerified=true;
        r.planRequested=steps.size();
        r.lineFinished=true;
        r.terminal=a.win;
        r.pausedSnapshot=r.cutShort=!a.win;
        r.projected=generated;
        return r;
    }
    private static boolean same(com.megacrit.cardcrawl.random.Random rng,int calls,long a,long b) {
        return rng!=null && rng.random!=null && rng.counter==calls &&
                rng.random.getState(0)==a && rng.random.getState(1)==b;
    }

    // No next binder observes the last card or END. Verify the streams
    // here while the native replay still owns the installed world.
    boolean terminalMatches(State before,int move) {
        if(!detached) return false;
        State end;
        if(before instanceof PhasePlanner.Position) {
            PhasePlanner.Position next=new PhasePlanner.Position();
            PhaseKernel kernel=phaseSearch==null?splitKernel():phaseSearch;
            if(!kernel.step((PhasePlanner.Position)before,next,move)) return false;
            end=next;
        } else {
            end=new State();
            if(orderPlan!=null) {
                if(!orderKernel.step(before,end,move,orderPlan.answers[orderPlan.moves.length-1])) return false;
            } else if(!new CombatKernel(in).step(before,end,move)) return false;
        }
        String why=rngMismatch(end);
        if(why==null && GameActionManager.turn!=turn+end.round()) why="turn";
        if(why!=null) detail="终局 "+why;
        if(why!=null && (TRACE || Boolean.getBoolean("sts1bench.audit")))
            Log.info("MISMATCH at=terminal field="+why+" "+sts1solver.mirror.Digest.ofCurrent());
        return why==null;
    }

    String rngMismatch(State state) {
        int k=state.shuffleCount();
        if(k<0 || k>in.seeds.length ||
                !same(AbstractDungeon.shuffleRng,shuffleBase+k,shuffleWords[k],shuffleWords[k+1]))
            return "shuffleRng";
        CombatRng.Position card=state.cardRandom();
        if(card==null || !same(AbstractDungeon.cardRandomRng,cardBase+card.calls,card.first,card.second))
            return "cardRandomRng";
        if(detached) {
            CombatRng expected;
            if(splits!=null) expected=splits.aiAfter((PhasePlanner.Position)state);
            else if(reactive!=null) expected=reactive.aiAfter(state.forecast());
            else if(in.enemies==1) expected=numeric.aiAfter(state.round());
            else {
                // Dead enemies do not roll. Surviving members of the
                // admitted groups consume exactly one bounded roll each.
                expected=ai.copy();
                for(int i=state.aiRolls();i>0;i--) expected.random(99);
            }
            if(expected==null || !same(AbstractDungeon.aiRng,expected.counter(),expected.first(),expected.second()))
                return "aiRng";
        }
        return sts1solver.mirror.RngStamp.unchangedTail(initialStreams);
    }

    String mismatch(State state,int[] slots) {
        String rng=rngMismatch(state);
        if(rng!=null) return rng;
        AbstractPlayer p=AbstractDungeon.player;
        if(GameActionManager.turn!=turn+state.round()) return "turn";
        if(p.currentHealth!=in.hp-state.loss()) return "health";
        if(beltSnapshot!=null) {
            String issue=beltSnapshot.mismatch(p.potions,state);
            if(issue!=null) return issue;
            if(amount(p,"Flex")!=state.temporaryStrength() || amount(p,"DexLoss")!=state.temporaryDexterity())
                return "temporary-stats";
        }
        if(p.currentBlock!=state.block()) return "block";
        if(amount(p,"Strength")!=state.strength() || amount(p,"Dexterity")!=state.dexterity()) return "stats";
        if(amount(p,"Energized")!=state.energized() || amount(p,"EnergizedBlue")!=state.energizedBlue())
            return "nextEnergy";
        if(p.stance==null || !(state.stance()==WRATH?"Wrath":state.stance()==CALM?"Calm":"Neutral")
                .equals(p.stance.ID)) return "stance";
        int actualOrbs=0;
        for(int i=0;i<p.orbs.size();i++) {
            AbstractOrb orb=p.orbs.get(i);
            if(orb instanceof com.megacrit.cardcrawl.orbs.Lightning) actualOrbs|=LIGHTNING<<(i*2);
            else if(orb instanceof com.megacrit.cardcrawl.orbs.Frost) actualOrbs|=FROST<<(i*2);
            else if(!(orb instanceof com.megacrit.cardcrawl.orbs.EmptyOrbSlot)) return "orbType";
        }
        if(actualOrbs!=state.orbs() || amount(p,"Focus")!=state.focus()) return "orbs";
        if(EnergyPanel.totalCount!=state.energy()) return "energy";
        if(p.hand.size()!=state.handCount() || p.drawPile.size()!=state.drawCount()
                || p.discardPile.size()!=state.discardCount()) return "sizes";
        for(int i=0;i<p.hand.size();i++)
            if(!matches(p.hand.group.get(i),state.hand(i))) return "hand-"+i;
        for(int i=0;i<p.drawPile.size();i++)
            if(!matches(p.drawPile.group.get(i),state.draw(i))) return "draw-"+i;
        for(int i=0;i<p.discardPile.size();i++)
            if(!matches(p.discardPile.group.get(i),state.discarded(i))) return "discard-"+i;
        if(slots!=null) return phaseMismatch((PhasePlanner.Position)state,slots);
        List<AbstractMonster> monsters=AbstractDungeon.getMonsters().monsters;
        if(monsters.size()!=roomSize) return "enemies";
        for(int mask=eliminated;mask!=0;mask&=mask-1)
            if(!EnemySnapshot.eliminated(monsters.get(Integer.numberOfTrailingZeros(mask)))) return "revival";
        Frame frame=state.forecast();
        if(frame.weak!=amount(p,"Weakened") || frame.frail!=amount(p,"Frail") ||
                state.playerVulnerable()!=amount(p,"Vulnerable")) return "playerPowers";
        for(int i=0;i<in.enemies;i++) {
            AbstractMonster m=monsters.get(roomSlot(i));
            if(state.enemy(i)!=Math.max(0,m.currentHealth)) return "enemyHp-"+i;
            if(state.enemy(i)<=0) continue;
            if(state.armor(i)!=m.currentBlock) return "enemyBlock-"+i;
            if(state.enemyWeak(i)!=amount(m,"Weakened") || state.enemyVulnerable(i)!=amount(m,"Vulnerable")
                    || state.enemyArtifact(i)!=amount(m,"Artifact") || state.enemyPoison(i)!=amount(m,"Poison"))
                return "enemyPowers-"+i;
            if(state.curl(i)!=amount(m,"Curl Up")) return "curl-"+i;
            if(state.awakened()) {
                if(m.intent==AbstractMonster.Intent.SLEEP ||
                        frame.wakeMove!=Integer.MIN_VALUE && frame.wakeMove!=m.nextMove) return "asleep";
            } else if(frame.moves[i]!=m.nextMove) return "intent-"+i;
            if(frame.attacks[i]>0 && frame.attacks[i]+state.anger()!=m.getIntentBaseDmg()+amount(m,"Strength"))
                return "attack-"+i;
        }
        return null;
    }

    private Solver.ReplayCursor beginTurnReplay(Route route) {
        State[] checkpoints=orderPlan==null?TurnPlanner.checkpoints(in,route):orderStates();
        ReplayPiles physical=new ReplayPiles(in);
        return new Solver.ReplayCursor(route.moves.length,i->{
            String why=mismatch(checkpoints[i],null);
            if(why==null) why=physical.check();
            if(why==null && i+1<route.moves.length && !physical.expect(checkpoints[i],route.moves[i],checkpoints[i+1],
                    orderPlan==null?0L:orderPlan.answers[i]))
                why="physicalTransition";
            if(why!=null) {
                detail="第 "+(i+1)+" 步 "+why;
                if(TRACE || Boolean.getBoolean("sts1bench.audit"))
                    Log.info("MISMATCH at="+i+" field="+why+" "+sts1solver.mirror.Digest.ofCurrent());
                return null;
            }
            int move=route.moves[i];
            Action a=orderPlan==null?bind(move,null,checkpoints[i],i+1==route.moves.length):
                    bindOrder(checkpoints[i],move,orderPlan.answers[i]);
            if(a==null) detail="第 "+(i+1)+" 步动作绑定";
            if(TRACE) Log.info("BIND i="+i+" move="+index(move)+" expected="+ids[token(move)]
                    +" target="+target(move)+" ok="+(a!=null)+" "+sts1solver.mirror.Digest.ofCurrent());
            return a;
        },()->terminalMatches(checkpoints[route.moves.length-1],route.moves[route.moves.length-1]));
    }
    private Solver.Result finishTurnReplay(long startedAt) {
        List<Action> path=replay.list;
        List<Solver.Step> steps=replay.steps;
        if(Solver.lastReplayFailedAt()>=0 || steps.size()!=path.size() || steps.isEmpty()) return null;
        Solver.Step last=steps.get(steps.size()-1);
        if(!last.endsInVictory() || last.hp!=in.hp-route.loss || last.turnAfter!=turn+route.round
                || last.monsterHp==null || last.monsterHp.length!=roomSize) return null;
        for(int hp:last.monsterHp) if(hp>0) return null;
        if(!PotionPolicy.satisfied(PotionPolicy.mustUse(),path)) return null;
        Solver.Result r=new Solver.Result(steps,true,in.hp-last.hp,last.turnAfter,0,0,
                System.currentTimeMillis()-startedAt,"tactical",0,0,Collections.<String>emptyList(),
                false,0,0,0,steps.size(),0,false);
        if(r.potionsUsed!=route.potions || r.potionHpSpent!=potionCost(route.potions)) return null;
        r.startHp=in.hp;
        r.netHpValue=in.hp-last.hp;
        r.projected=generated;
        r.planVerified=true;
        r.planRequested=steps.size();
        r.lineFinished=true;
        r.terminal=true;
        r.pausedSnapshot=r.cutShort=false;
        return r;
    }
    // The game world is not passed to the planner. A slice may finish a
    // numerical search, or resume a suspended one, without installing it.
    private TurnContinuation continuation;
    private PhaseContinuation phaseContinuation;
    private int baseGenerated,baseExpanded;
    private boolean continuing,ready,proved;
    private String detail="";
    private String potionName="";

    String detail() { return detail.isEmpty()?check.stage:detail; }
    boolean proved() { return proved; }
    boolean atCeiling() { return vanilla!=null && vanilla.atCeiling(); }
    boolean exhausted() { return vanilla!=null && vanilla.exhausted(); }
    String progress() {
        if(replay!=null) return "原版复核 "+replay.steps.size()+"/"+replay.list.size()+" 步";
        return vanilla==null?"数值推演":vanilla.progress();
    }
    boolean finishCurrentWin() {
        if(!pending || vanilla==null || vanilla.best()==null) return false;
        ready=true;
        return true;
    }
    boolean readyToVerify() { return ready; }
    // A worker can own only this detached numeric planner, never the installed
    // game, the import/verification machinery or any UI state.
    BattlePlanner backgroundPlanner() { return pending && !ready ? vanilla : null; }
    boolean canContinue() {
        if(!rootRead || finish!=null || proved || rejected!=0) return false;
        if(vanilla!=null) return !vanilla.finished();
        if(orderSearch!=null) return !orderSearch.finished();
        if(phased) return phaseSearch!=null && (phaseContinuation==null || phaseContinuation.hasNext());
        return (!optionalBelt || in.utilityPotion() || deferredBlock>0) &&
                (continuation==null || continuation.hasNext());
    }

    void resumeNumeric() {
        if(!canContinue()) throw new IllegalStateException("No suspended numeric frontier");
        if(vanilla!=null) {
            vanilla.resume(); pending=true; ready=false;
            return;
        }
        if(!continuing) {
            baseGenerated=generated;
            baseExpanded=expanded;
            if(orderSearch!=null) {
                baseGenerated-=orderSearch.generated();
                baseExpanded-=orderSearch.expanded();
            } else if(orderOptional && !phased && !fastConfirm && !optionalBelt) {
                orderKernel=new HandOrderKernel(in,false,false);
            } else if(phased) phaseContinuation=new PhaseContinuation(phaseSearch,phasePlan,simplePhase);
            else {
                if(deferredBlock>0) in.blockPotion=deferredBlock;
                continuation=new TurnContinuation(in,estimate());
            }
            continuing=true;
        }
        pending=true;
        ready=false;
    }

    private void general() {
        baseGenerated=generated; baseExpanded=expanded;
        previousSteps=in.kernelSteps;
        vanilla=new BattlePlanner(fallbackRoot).searchToLimit();
        in.hp=fallbackRoot.player.hp;
        turn=fallbackRoot.turn;
        fallbackRoot=null;
        phased=lagavulin=nobDuel=optionalBelt=false;
        finish=null; beltSnapshot=null; orderKernel=null;
        detail=""; check.stage="vanilla";
        potionName="药水"; rootRead=detached=true;
    }

    private void observeVanilla() {
        generated=baseGenerated+vanilla.generated();
        expanded=baseExpanded+vanilla.expanded();
        in.kernelSteps=previousSteps+vanilla.steps();
        proved=vanilla.exhausted() && vanilla.best()==null && vanilla.invalid()==0;
        if(vanilla.invalid()>0) detail=vanilla.failure();
    }
    private BattlePlanner.Result considered;
    private boolean publishable(Solver.Result retained) {
        if(vanilla==null || vanilla.best()==null || vanilla.best()==considered) return false;
        considered=vanilla.best();
        return improves(candidate(),retained);
    }
    void collectBackground(boolean done,long nanos,Solver.Result retained) {
        planUs+=nanos/1000;
        observeVanilla();
        ready=done || publishable(retained);
    }

    private boolean plan(long deadline,long timeLeft,boolean framePump) {
        long grantEnd=timeLeft==Long.MAX_VALUE?Long.MAX_VALUE:System.nanoTime()+timeLeft;
        if(finish!=null) {
            if(finish.solve()) finishWin=new Estimate(in.hp-finish.finalHp(),0,0,0,
                    sts1solver.fast.VictoryOrder.HP_FIRST,-1,-1,finish.growthHp(),0);
            generated=finish.generated();
            expanded=finish.expanded();
            in.kernelSteps=finish.kernelSteps();
            if(finishWin!=null) { fallbackRoot=null; return true; }
            general();
        }
        if(vanilla!=null) {
            // Even the first batch belongs to the numeric worker. This
            // includes the fallback from an unsuccessful one-turn finish.
            if(framePump) return false;
            boolean done=vanilla.advance(deadline,grantEnd);
            observeVanilla();
            return done || vanilla.best()!=null && deadline+100000L>=grantEnd && grantEnd!=Long.MAX_VALUE;
        }
        if(orderKernel!=null) {
            if(!planOrders(deadline)) return false;
            route=orderPlan.moves==null?null:TurnPlanner.orderedRoute(orderPlan);
            return true;
        }
        if(continuing) {
            if(phased) {
                boolean done=phaseContinuation.advance(deadline);
                generated=baseGenerated+phaseContinuation.generated();
                expanded=baseExpanded+phaseContinuation.expanded();
                rolls=splits.rolls();
                if(!done) return false;
                phasePlan=phaseContinuation.best();
            } else {
                boolean done=continuation.advance(deadline);
                generated=baseGenerated+continuation.generated;
                expanded=baseExpanded+continuation.expanded;
                if(!done) return false;
                if(continuation.best()!=null) route=continuation.best();
            }
            return true;
        }
        if(phased) {
            if(phaseSearch==null) beginPhase(simplePhase?PhasePass.BASIC:PhasePass.BALANCED);
            planPhase(deadline);
            return phasePlan!=null;
        }
        if(turnSearch==null) beginTurns();
        if(route==null) {
            route=turnSearch.advance(deadline);
            generated=turnSearch.generated();
            expanded=turnSearch.expanded();
            if(route==null) return false;
        }
        if(deferredBlock>0) {
            route=TurnPlanner.withFullBlock(in,route,deferredBlock);
            in.blockPotion=deferredBlock;
        }
        // A death trace is not a proof. Only this complete numeric check
        // may rule out a victory in the supported stance duel.
        if(route!=null && route.moves==null && nobDuel && numeric!=null && !optionalBelt
                && !in.utilityPotion() && turnSearch.terminalExample()!=null) {
            if(System.nanoTime()>=deadline) return false;
            StanceProof proof=new StanceProof(in,numeric);
            proved=proof.noWin(360000,Math.min(timeLeft,60000000L));
            generated+=proofGenerated=proof.generated;
            expanded+=proofExpanded=proof.expanded;
        }
        return true;
    }

    private int potionCost(int count) {
        if(vanilla!=null) return vanilla.best().price;
        return beltSnapshot==null?count*in.potionExpectedHp:beltSnapshot.belt.price(orderPlan.slots);
    }

    private Estimate finishWin;
    private boolean improves(Estimate win,Solver.Result retained) {
        if(win==null) return false;
        if(retained==null) return true;
        int loss=vanilla!=null?vanilla.best().victoryLoss:finish!=null?finish.victoryLoss():in.victoryLoss(win.loss);
        if(vanilla!=null) return Solver.improvesPublished(win.order,loss,potionCost(win.potions),
                win.potions,win.goldDelta,win.growthHp,win.curses,vanilla.priceConflict(),retained,vanilla.best());
        int prior=Solver.netValueOf(retained);
        return win.order.compare(loss,potionCost(win.potions),win.potions,win.goldDelta,turn+win.round,win.growthHp,
                prior,retained.potionHpSpent,retained.potionsUsed,retained.goldDelta,
                retained.predictedTurns,retained.growthHp)<0;
    }
    private Estimate candidate() {
        if(vanilla!=null) return vanilla.best()==null?null:vanilla.best().estimate();
        if(finish!=null) return finishWin;
        if(phased) return phasePlan==null || !phasePlan.win ? null :
                new Estimate(phasePlan.loss,phasePlan.used,phasePlan.round);
        if(route==null || route.moves==null) return null;
        if(optionalBelt && !continuing && (!route.settled ||
                (in.utilityPotion()?route.potions>1:route.loss!=0 || route.potions!=0))) return null;
        return new Estimate(route.loss,route.potions,route.round);
    }

    // Diagnostic entry point for offline fixtures.
    Solver.Result advance(World root,long startedAt,long sliceEnd) {
        return advance(root,startedAt,sliceEnd,null);
    }

    Solver.Result advance(World root,long startedAt,long sliceEnd,Solver.Result retained) {
        return advance(root,startedAt,sliceEnd,retained,Long.MAX_VALUE,0L,false);
    }

    private Solver.ReplayCursor replay;
    private VanillaReplay locked;
    private int replaySlices;
    private long longestReplayUs;

    private Solver.ReplayCursor lock() {
        attempts++;
        if(vanilla!=null) {
            locked=new VanillaReplay(vanilla);
            return locked.begin();
        }
        if(finish!=null) return finish.begin();
        return phased?beginPhaseReplay():beginTurnReplay(route);
    }

    // Continue the very same fork until its final native step has been
    // checked. The planner stays idle and no partial result leaves here.
    private Solver.Result verify(World root,long startedAt,long deadline) {
        long start=System.nanoTime();
        try {
            if(replay==null) replay=lock();
            if(replay!=null && (System.nanoTime()>=deadline || !replay.advance(root,deadline))) return null;
            pending=false;
            if(replay==null) return null;
            if(locked!=null) {
                Solver.Result result=locked.finish(replay,startedAt,generated);
                if(result==null) detail=locked.reason();
                else result.priceConflict=vanilla.priceConflict();
                return result;
            }
            if(finish!=null) return finish.finish(replay,startedAt);
            return phased?finishPhaseReplay(startedAt):finishTurnReplay(startedAt);
        } finally {
            if(!pending) {
                replay=null;
                locked=null;
            }
            long us=(System.nanoTime()-start)/1000;
            replayUs+=us;
            replaySlices++;
            longestReplayUs=Math.max(longestReplayUs,us);
        }
    }

    Solver.Result advance(World root,long startedAt,long sliceEnd,Solver.Result retained,
                          long grantEnd,long reserve,boolean framePump) {
        if(!pending || System.nanoTime()>=sliceEnd) return null;
        if(!rootRead) {
            root.install();
            try {
                BossSplit.noteSearchStart();
                if(!inspectInstalled()) {
                    // Read the wider rule model in this same initial install.
                    // Even a failed short certificate must never reinstall
                    // the root, predict a move natively or start a game search.
                    long start=System.nanoTime();
                    try {
                        fallbackRoot=VanillaSnapshot.forSearch();
                        finish=RecoverySnapshot.capture();
                        if(finish==null) general();
                        else {
                            rootRead=detached=true;
                            turn=GameActionManager.turn;
                            in.hp=finish.startHp();
                            check.stage=finish.via();
                            beltSnapshot=null;
                        }
                    } catch(IllegalArgumentException unavailable) {
                        pending=false; outcome="unsupported";
                        String message=unavailable.getMessage();
                        if(message!=null && !message.isEmpty() && (detail.isEmpty() || !message.startsWith("Mod ")))
                            detail=message;
                        return null;
                    } finally { inspectUs+=(System.nanoTime()-start)/1000; }
                }
            } finally { root.uninstall(); }
        }
        if(!ready) {
            long t=System.nanoTime();
            long end=grantEnd==Long.MAX_VALUE?sliceEnd:Math.min(sliceEnd,grantEnd-reserve);
            if(t>=end) return null;
            ready=plan(end,grantEnd==Long.MAX_VALUE?Long.MAX_VALUE:grantEnd-reserve-t,framePump);
            planUs+=(System.nanoTime()-t)/1000;
            if(!ready) ready=publishable(retained);
            if(!ready) return null;
        }
        Estimate win=candidate();
        if(!improves(win,retained)) {
            pending=false;
            outcome=proved?"proved":win==null?"incomplete":"retained";
            if(win==null && finish!=null) outcome="unsupported";
            return null;
        }
        if(System.nanoTime()>=sliceEnd) return null;
        // Leave headroom for restoring the live window, the panel and a
        // final atomic action that may run past the nominal frame slice.
        long deadline=framePump?Math.min(sliceEnd,System.nanoTime()+6000000L):Long.MAX_VALUE;
        Solver.Result result=verify(root,startedAt,deadline);
        if(pending) return null;
        if(result==null) {
            rejected=1;
            outcome="mismatch";
            if(detail.isEmpty()) detail="终局或动作不一致，步骤 "+(1+Solver.lastReplayFailedAt());
            return null;
        }
        outcome=vanilla!=null?"vanilla":finish!=null?finish.via():phased?"phase":!route.settled?"limited":in.utilityPotion() && route.loss>0?"belt":"settled";
        return result;
    }

    String unfinishedPath() { return vanilla!=null?"vanilla":phased?"phase":lagavulin || nobDuel?"attrition":"numeric"; }
}
