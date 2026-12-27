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
import sts1solver.fast.TurnPlanner;
import sts1solver.fast.PhasePlanner;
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
 * Adapter between the turn planner and live combat. One isolated passive continuation
 * gives us intent, incoming damage, block and status generation from the real game.
 * Only permit opponents whose scheduled moves do not depend on player choices.
 */
final class NativeTactics {
    private static final boolean TRACE=Boolean.getBoolean("sts1bench.trace");
    private final Input in=new Input();
    private final String[] ids=new String[16];
    private final boolean[] upgraded=new boolean[16];
    private int turn,slot=-1,faces,deferredBlock;
    private boolean sentries,phased,simplePhase,optionalBelt;
    // Beam widths and rankings are search policies, never part of combat
    // mechanics. The richer-deck searches share a native intent graph.
    private enum PhasePass {
        BASIC(128,21,600000,false), DIVERSITY(80,21,180000,false),
        ACID(64,21,40000,false,30), BALANCED(52,35,350000,false),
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
    private World sample;
    private NativeIntents oracle;
    private ReactiveFrames branches;
    private boolean lagavulin,louses,nobDuel;
    private PhasePlanner phaseSearch;
    private PhasePlanner.Proposal incumbent;
    private PhaseBackups phaseBackups;
    private int previousGenerated,previousExpanded;
    private TurnPlanner.Job turnSearch;
    private boolean prepared, rootRead;

    private final ContinuationBound.PlannerCheck check=new ContinuationBound.PlannerCheck();
    boolean optionalInventory() { return optionalBelt; }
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
    long inspectUs,planUs,replayUs;
    String outcome="skip";

    Estimate estimate() {
        if(!pending) return null;
        if(!phased) {
            if(route!=null && route.moves!=null) return new Estimate(route.loss,route.potions,route.round);
            return turnSearch==null ? null : turnSearch.estimate();
        }
        PhasePlanner.Proposal prior=phasePlan!=null?phasePlan:incumbent;
        Estimate active=phaseSearch==null?null:phaseSearch.estimate();
        if(prior==null || !prior.win) return active;
        if(active!=null && TurnPlanner.prefer(in.potionExpectedHp,active.loss,active.potions,active.round,
                prior.loss,prior.used,prior.round)) return active;
        return new Estimate(prior.loss,prior.used,prior.round);
    }

    public String estimatePotionName() {
        Estimate plan=estimate();
        AbstractPlayer player=AbstractDungeon.player;
        if(plan==null || plan.potions==0 || slot<0 || player==null || slot>=player.potions.size()) return "";
        AbstractPotion potion=player.potions.get(slot);
        return potion==null || potion instanceof PotionSlot || potion.name==null ? "" : potion.name;
    }

    String counters() {
        return " proposals="+generated+" rounds="+expanded+" samples="+samples
                +" attempts="+attempts+" rejected="+rejected+" tactics="+outcome+" rolls="+rolls
                +" inspectUs="+inspectUs+" planUs="+planUs+" replayUs="+replayUs;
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
            case "Survivor": return SURVIVOR;
            case "Deadly Poison": return POISON;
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
            case "Slimed": return SLIMED;
            case "Miracle": return MIRACLE;
            default: return 0;
        }
    }
    private int tokenOf(AbstractCard c) {
        boolean miracle="Miracle".equals(c.cardID);
        if(miracle && (!c.selfRetain || c.cost!=0)) return 0;
        if(!miracle && (c.retain || c.selfRetain) || c.freeToPlayOnce || c.isInAutoplay || c.purgeOnUse
                || c.costForTurn!=c.cost || c.cost>3 || c.baseDamage>100 || c.baseBlock>100) return 0;
        int type=kind(c.cardID);
        if(type==0 || c.cost<0 && type!=ETHEREAL && type!=INERT) return 0;
        if(in.enemies!=1 && (type==ZAP || type==DUALCAST || type==BALL || type==SNAP || type==COOL || type==DEFRAG)) return 0;
        int hit=Math.max(0,c.baseDamage), block=Math.max(0,c.baseBlock);
        int magic=miracle?(c.upgraded?2:1):type==CATALYST?(c.upgraded?3:2):Math.max(0,c.baseMagicNumber);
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
        if("Dazed".equals(c.cardID)) in.statusToken=id;
        return id;
    }
    private int[] read(CardGroup pile) {
        int[] tokens=new int[pile.size()];
        for(int i=0;i<tokens.length;i++) if((tokens[i]=tokenOf(pile.group.get(i)))==0) return null;
        return tokens;
    }
    private boolean readRoot() {
        int healing=ContinuationBound.installedForPlanner(check).healAllowance;
        if(healing<0) return false;
        optionalBelt=check.optional;
        check.stage="player";
        if(AbstractDungeon.isScreenUp) return false;
        AbstractPlayer p=AbstractDungeon.player;
        turn=GameActionManager.turn;
        if(turn<1 || !p.limbo.isEmpty() || p.hand.size()>10 || p.hand.isEmpty()
                || p.hand.size()+p.drawPile.size()+p.discardPile.size()>32) return false;
        // Burning Blood can grant HP outside the combat objective. Never
        // credit that heal here. Both verifiers require exact pre-reward HP
        // from the terminal native step, including when starting wounded.
        check.stage="relics";
        for(AbstractRelic r:p.relics)
            if(!passiveRelic(r.relicId) && !PassiveInventory.outsideCombat(r)) return false;
        check.stage="powers";
        for(AbstractPower power:p.powers) if(!passivePower(power.ID)) return false;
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
        if(in.energy<0 || in.energy>6 || in.recharge<1 || in.recharge>5 || in.handSize<1 ||
                in.handSize>10 || in.slots<0 || in.slots>10) return false;
        check.stage="enemies";
        List<AbstractMonster> enemies=AbstractDungeon.getMonsters().monsters;
        in.enemies=enemies.size();
        if(in.enemies==0 || in.enemies>3) return false;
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
                case "JawWorm": case "SlaverBlue": case "GremlinNob":
                    if(in.enemies>1) return false;
                    break;
                case "Sentry": sentries=true; break;
                case "Lagavulin":
                    if(in.enemies!=1) return false;
                    lagavulin=in.attrition=true;
                    in.branching=m.intent==AbstractMonster.Intent.SLEEP || m.hasPower("Metallicize");
                    break;
                case "LouseNormal": case "LouseDefensive":
                    louses=in.branching=true;
                    in.curl|=Input.pack(amount(m,"Curl Up"),i);
                    break;
                case "SlimeBoss":
                    if(in.enemies!=1 || m.currentHealth*2<=m.maxHealth || m.maxHealth>255 ||
                            m.currentBlock!=0 || in.stance!=NEUTRAL || p.hasPower("Vulnerable")) return false;
                    phased=true;
                    bossMax=m.maxHealth;
                    break;
                default: return false;
            }
            for(AbstractPower power:m.powers) {
                if(phased && "Split".equals(power.ID)) continue;
                if(lagavulin && "Metallicize".equals(power.ID)) continue;
                if(louses && "Curl Up".equals(power.ID) && power.amount>=0 && power.amount<=64) continue;
                if(power.amount<0 || power.amount>64) return false;
                switch(power.ID) {
                    case "Poison":
                        if(phased || in.branching || in.enemies!=1) return false;
                        in.poison=power.amount;
                        break;
                    case "Strength": case "Anger": case "Ritual": case "Artifact":
                    case "Vulnerable": case "Weakened": break;
                    default: return false;
                }
            }
            in.enemyHp|=Input.pack(m.currentHealth,i);
            in.vulnerable|=Input.pack(amount(m,"Vulnerable"),i);
            in.weak|=Input.pack(amount(m,"Weakened"),i);
            in.artifact|=Input.pack(amount(m,"Artifact"),i);
        }
        check.stage="powers";
        if(louses && sentries || in.branching && in.slots!=0) return false;
        for(int i=0;i<p.orbs.size();i++) {
            AbstractOrb orb=p.orbs.get(i);
            if(orb instanceof com.megacrit.cardcrawl.orbs.EmptyOrbSlot) continue;
            if(in.enemies!=1 || i>=in.slots) return false;
            if(orb instanceof com.megacrit.cardcrawl.orbs.Lightning) in.orbs|=LIGHTNING<<(i*2);
            else if(orb instanceof com.megacrit.cardcrawl.orbs.Frost) in.orbs|=FROST<<(i*2);
            else return false;
        }
        check.stage="belt";
        int available=0,first=-1;
        for(int i=0;i<p.potions.size();i++) {
            AbstractPotion pot=p.potions.get(i);
            if(pot==null || pot instanceof PotionSlot) continue;
            PotionPolicy.Mode mode=PotionPolicy.modeFor(i,pot.ID);
            if(mode==PotionPolicy.Mode.DISABLED) continue;
            if(optionalBelt && mode==PotionPolicy.Mode.SMART && !(pot instanceof FirePotion)) {
                if(++available==1) first=i;
                continue;
            }
            if(slot!=-1 || !(pot instanceof FirePotion) || !pot.canUse() || pot.getPotency()<=0) return false;
            slot=i; in.fire=pot.getPotency(); in.forced=mode==PotionPolicy.Mode.FORCE;
        }
        // SMART isn't a disable directive. If an allowed bottle might
        // improve the outcome, the native search must still see the belt.
        if(optionalBelt && (slot!=-1 || in.enemies!=1 || phased || in.branching ||
                sentries || healing!=check.afterVictory)) return false;
        // No other eligible bottle may compete with the one we model.
        // Multiple enabled bottles can only use the zero-potion bound.
        if(optionalBelt && available==1) {
            AbstractPotion pot=p.potions.get(first);
            if(pot.getClass()==BlockPotion.class || pot.getClass()==StrengthPotion.class) {
                int potency=pot.getPotency();
                if(!pot.canUse() || potency<=0) return false;
                slot=first;
                if(pot.getClass()==BlockPotion.class) in.blockPotion=potency;
                else in.strengthPotion=potency;
            }
        }
        if(slot>=0 && !in.forced)
            in.potionExpectedHp=PotionPolicy.expectedHp(slot,p.potions.get(slot).ID);
        if(optionalBelt && in.attrition) {
            // Keep the attrition horizon strictly potion-free. A covered
            // win is eligible only if it can realize the full loss bound.
            if(!lagavulin || in.blockPotion<=0) return false;
            deferredBlock=in.blockPotion;
            in.blockPotion=0;
        }
        check.stage="cards";
        in.hand=read(p.hand); in.draw=read(p.drawPile); in.discard=read(p.discardPile);
        if(in.hand==null || in.draw==null || in.discard==null) return false;
        for(int i=1;i<=faces;i++) {
            int kind=in.cards[i].kind;
            if(kind==BLADES || kind==CLOAK) {
                if(in.cards[i].magic<1 || in.cards[i].magic>4) return false;
                AbstractCard shiv=com.megacrit.cardcrawl.helpers.CardLibrary.getCard("Shiv");
                if(shiv==null || (in.shivToken=tokenOf(shiv))==0) return false;
            }
        }
        if(phased) {
            // Phase plans have no Artifact charges in their per-enemy state.
            if(in.artifact!=0) return false;
            simplePhase=in.fire==0 && in.orbs==0;
            if(in.orbs!=0) return false;
            for(int i=1;i<=faces;i++) {
                int k=in.cards[i].kind;
                if(upgraded[i] || !(ids[i].equals("Strike_R") || ids[i].equals("Defend_R") ||
                        ids[i].equals("Bash") || ids[i].equals("Slimed") || ids[i].equals("AscendersBane")))
                    simplePhase=false;
                switch(k) {
                    case STRIKE: case DEFEND: case BASH: case WAVE: case ANGER:
                    case POMMEL: case SHRUG: case CLEAVE: case INFLAME: case INERT: case ETHEREAL: break;
                    case SLIMED: in.statusToken=i; break;
                    default: return false;
                }
            }
            if(in.statusToken==0) {
                if(faces>=15) return false;
                ids[++faces]="Slimed";
                in.cards[faces]=new Card(SLIMED,1,0,0,0,false,false);
                in.statusToken=faces;
            }
        }
        if(sentries && in.statusToken==0) {
            if(faces>=15) return false;
            ids[++faces]="Dazed";
            in.cards[faces]=new Card(ETHEREAL,-2,0,0,0,false,false);
            in.statusToken=faces;
        }
        com.megacrit.cardcrawl.random.Random rng=AbstractDungeon.shuffleRng.copy();
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=rng.randomLong();
        check.stage=(in.utilityPotion() || deferredBlock>0)?"belt-duel":optionalBelt?"no-loss":"accepted";
        return true;
    }
    private int statuses(AbstractPlayer p) {
        int count=0;
        for(CardGroup pile:new CardGroup[]{p.hand,p.drawPile,p.discardPile,p.exhaustPile})
            for(AbstractCard c:pile.group) if(ids[in.statusToken].equals(c.cardID)) count++;
        return count;
    }
    private Frame takeFrame(int round) {
        AbstractPlayer p=AbstractDungeon.player;
        if(GameActionManager.turn!=turn+round || !Driver.settled()) return null;
        List<AbstractMonster> mobs=AbstractDungeon.getMonsters().monsters;
        if(mobs.size()!=in.enemies) return null;
        Frame f=new Frame();
        f.strength=amount(p,"Strength"); f.dexterity=amount(p,"Dexterity");
        f.vulnerable=amount(p,"Vulnerable"); f.frail=amount(p,"Frail"); f.weak=amount(p,"Weakened");
        for(int i=0;i<mobs.size();i++) {
            AbstractMonster m=mobs.get(i);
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
    private static void pass(World sample) {
        Legal.applyOrRefuse(Action.endTurn());
        sample.trimPresentation();
        // Only a yield needs to capture the statics for reinstallation.
    }
    private static boolean repeats(Frame a,Frame b) {
        return a.weak==b.weak && a.frail==b.frail && a.vulnerable==b.vulnerable && a.enrage==b.enrage
                && java.util.Arrays.equals(a.moves,b.moves)
                && java.util.Arrays.equals(a.attacks,b.attacks)
                && java.util.Arrays.equals(a.armor,b.armor)
                && java.util.Arrays.equals(a.status,b.status);
    }
    private boolean forecastSentries(World sample,AbstractPlayer p) {
        // Require a full repeated period, including status count, before reuse.
        for(int r=0;r<10;r++) {
            Frame f=takeFrame(r);
            if(f==null) return false;
            int debuffs=0;
            for(int status:f.status) debuffs+=status;
            int before=debuffs>0?statuses(p):0;
            pass(sample);
            if(debuffs>0) {
                int added=statuses(p)-before;
                if(added<=0 || added%debuffs!=0) return false;
                for(int i=0;i<in.enemies;i++) f.status[i]*=added/debuffs;
            }
            if(r>=3 && repeats(f,in.frames[r-2]) && repeats(in.frames[r-1],in.frames[r-3])) {
                for(int t=r+1;t<10;t++) in.frames[t]=in.frames[t-2];
                break;
            }
        }
        return true;
    }
    private Route route;
    private long passNanos;
    private boolean badForecast;
    /**
     * Only the disposable passive forecast uses this projection. The planner
     * already owns the three ordered piles, energy, hand size and shuffle RNG.
     * Our non-reactive allowlist has no draw/discard/hand-dependent intent,
     * end-of-turn penalty or trigger on exhaust. Dazed and Slimed are counted
     * across all piles. Still use the game's action queue for every enemy turn.
     */
    static void omitPassiveDraw(AbstractPlayer p) {
        if(!World.anyInstalled() || p!=AbstractDungeon.player)
            throw new IllegalStateException("expected a private enemy forecast");
        p.hand.group.clear();
        p.gameHandSize=p.masterHandSize=0;
    }

    private boolean prepare() {
        AbstractPlayer p=AbstractDungeon.player;
        // Only on the private fork. No eligible monster reacts to player HP.
        p.currentHealth=p.maxHealth=999;
        p.orbs.clear();
        if(!in.branching) omitPassiveDraw(p);
        // Poison damage belongs to individual routes. Keep the single,
        // nonreactive forecast target alive for later intent samples.
        if(in.poison>0)
            AbstractDungeon.getMonsters().monsters.get(0).powers.removeIf(power->"Poison".equals(power.ID));
        if(phased) {
            oracle=new NativeIntents();
            for(int r=0;r<3;r++) {
                Frame f=takeFrame(r);
                if(f==null) return false;
                oracle.observe(r,AbstractDungeon.getMonsters().monsters.get(0),f.attacks[0],0);
                int before=statuses(p);
                pass(sample);
                oracle.setAdded(r,statuses(p)-before);
            }
            if(AbstractDungeon.getMonsters().monsters.get(0).nextMove!=oracle.start().move[0]) return false;
            beginPhase(simplePhase?PhasePass.BASIC:PhasePass.BALANCED);
        } else {
            if(in.branching) {
                Frame first=takeFrame(0);
                if(first==null) return false;
                sample.readBack();
                in.branch=branches=new ReactiveFrames(first,sample,this::takeFrame);
            } else if(sentries) {
                if(!forecastSentries(sample,p)) return false;
            } else {
                if(takeFrame(0)==null) return false;
                // Only ask the native game for a new round when a branch reaches it.
                in.nextFrame=r->{
                    long before=System.nanoTime();
                    try {
                        if(r!=samples || badForecast) return null;
                        // A passive three-enemy forecast can outlast even
                        // the enlarged HP pool. Only its private player is
                        // modified, without firing any healing triggers.
                        p.currentHealth=p.maxHealth;
                        pass(sample);
                        Frame f=takeFrame(r);
                        badForecast=f==null;
                        return f;
                    } finally { passNanos+=System.nanoTime()-before; }
                };
            }
            if(TRACE) in.report=part->Log.info("PROGRESS "+part);
            nobDuel=TurnPlanner.stanceDuel(in) && "GremlinNob".equals(
                    AbstractDungeon.getMonsters().monsters.get(0).getClass().getSimpleName());
            boolean wide=sentries || nobDuel || in.attrition && !in.branching;
            turnSearch=in.utilityPotion() ? TurnPlanner.Job.belt(in,1000000,180000000L) :
                    optionalBelt && deferredBlock==0 ? TurnPlanner.Job.perfect(in,24000,12000000L) :
                    new TurnPlanner.Job(in,wide?400000:260000,wide?120000000L:80000000L);
        }
        return prepared=true;
    }

    private void beginPhase(PhasePass pass) {
        phasePass=pass;
        phaseWidth=Integer.getInteger("sts1bench.phaseWidth",pass.width);
        long time=Long.getLong("sts1bench.phaseMs",(long)pass.millis)*1000000L;
        int cap=Integer.getInteger("sts1bench.phaseLimit",pass.limit);
        int weight=Integer.getInteger("sts1bench.phaseSafety",pass.injuryWeight);
        if(pass==PhasePass.REORDER) {
            spareNanos=Long.getLong("sts1bench.phaseMs",(long)PhasePass.SAFEGUARD.millis)*1000000L;
            spareCandidates=Integer.getInteger("sts1bench.phaseLimit",PhasePass.SAFEGUARD.limit);
        }
        if(pass==PhasePass.EARLY_SPLIT) {
            time=Math.min(time,spareNanos);
            cap=Math.min(cap,spareCandidates);
        }
        if(pass==PhasePass.REBALANCE || pass==PhasePass.ACID)
            phaseSearch=phaseSearch.refineWithinBudget(time,cap);
        else phaseSearch=phaseSearch==null ? new PhasePlanner(in,oracle,oracle.start(),bossMax,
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
    }
    private static boolean preferred(PhasePlanner.Proposal a,PhasePlanner.Proposal b,int price) {
        if(a.moves==null) return false;
        if(b==null || a.win!=b.win) return b==null || a.win;
        if(!a.win) return a.remaining<b.remaining;
        return TurnPlanner.prefer(price,a.loss,a.used,a.round,b.loss,b.used,b.round);
    }
    // Each completed pass owns its proposal. Only strict improvements
    // displace the incumbent, so the most recent displaced win ranks first.
    // Reuse its existing checkpoints without retaining the old search.
    static final class PhaseBackups {
        private final ArrayDeque<PhasePlanner.Proposal> wins=new ArrayDeque<>(2);
        private final int price;
        PhaseBackups() { this(0); }
        PhaseBackups(int price) { this.price=price; }
        private static boolean complete(PhasePlanner.Proposal p) {
            if(p==null || !p.win || p.moves==null || p.moves.length==0 ||
                    p.checkpoints==null || p.checkpoints.length!=p.moves.length) return false;
            for(PhasePlanner.Position state:p.checkpoints) if(state==null) return false;
            return true;
        }
        void displaced(PhasePlanner.Proposal prior,PhasePlanner.Proposal winner) {
            if(!complete(prior) || !complete(winner) || !preferred(winner,prior,price)) return;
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
            boolean refining=phasePass==PhasePass.SAFEGUARD || phasePass==PhasePass.REBALANCE
                    || phasePass==PhasePass.FINISH;
            long start=refining?System.nanoTime():0;
            PhasePlanner.Proposal proposed=phaseSearch.advance(phaseWidth,sliceEnd);
            if(refining) spareNanos-=System.nanoTime()-start;
            rolls=oracle.rolls;
            generated=previousGenerated+phaseSearch.generated();
            expanded=previousExpanded+phaseSearch.expanded();
            if(proposed==null) return;
            if(refining) spareCandidates-=proposed.generated;
            // Additional basic-deck passes may only replace a completed
            // first-pass line with an actual win.
            boolean winOnly=phasePass==PhasePass.DIVERSITY || phasePass==PhasePass.ACID;
            if((!winOnly || proposed.win) && preferred(proposed,incumbent,in.potionExpectedHp)) {
                phaseSearch.fillCheckpoints();
                if(incumbent!=null && incumbent.win) {
                    if(phaseBackups==null) phaseBackups=new PhaseBackups(in.potionExpectedHp);
                    phaseBackups.displaced(incumbent,proposed);
                }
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

    /** A private forecast can span several UI frames. Leave no game static
     * pointing into it on a yield, a rejected proposal or a thrown exception. */
    private boolean forecast(World root,long sliceEnd) {
        if(!prepared) {
            // A short candidate normally wins immediately. If it fails its
            // replay, or this forecast was invoked on its own, read lazily.
            if(!rootRead) {
                root.install();
                try {
                    if(!readRoot()) return false;
                    rootRead=true;
                } finally { root.uninstall(); }
            }
            sample=root.fork();
        }
        Driver.begin();
        try {
            if(in.branching) {
                if(!prepared) {
                    sample.install();
                    try { if(!prepare()) return false; }
                    finally { sample.uninstall(); }
                }
                long begin=System.nanoTime(), prior=branches.nanos;
                route=turnSearch.advance(sliceEnd);
                generated=turnSearch.generated(); expanded=turnSearch.expanded();
                planUs+=(System.nanoTime()-begin-(branches.nanos-prior))/1000;
                return !branches.invalid;
            }
            sample.install();
            try {
                if(!prepared && !prepare()) return false;
                long begin=System.nanoTime(), prior=passNanos;
                if(phased) {
                    planPhase(sliceEnd);
                } else {
                    route=turnSearch.advance(sliceEnd);
                    generated=turnSearch.generated(); expanded=turnSearch.expanded();
                }
                planUs+=(System.nanoTime()-begin-(passNanos-prior))/1000;
                if(route==null && phasePlan==null && !badForecast) sample.readBack();
                return !badForecast;
            } finally { sample.uninstall(); }
        } finally { Driver.end(); }
    }
    void release() {
        pending=false;
        in.nextFrame=null;
        sample=null;
        branches=null;
        in.branch=null;
        oracle=null;
        phaseSearch=null;
        turnSearch=null;
        phasePlan=null;
        incumbent=null;
        phaseBackups=null;
        route=null;
    }

    private boolean matches(AbstractCard c,int token) {
        return token>0 && ids[token].equals(c.cardID) && upgraded[token]==c.upgraded;
    }
    private Action bind(int move,int[] targets,State before,boolean last) {
        if(index(move)==END) return Action.endTurn();
        AbstractPlayer p=AbstractDungeon.player;
        int index=index(move), t=target(move);
        if(t>=0 && targets!=null) t=targets[t];
        AbstractMonster m=t<0?null:AbstractDungeon.getMonsters().monsters.get(t);
        if(m!=null && m.isDeadOrEscaped()) return null;
        String name=m==null?"":MonsterLabels.of(m);
        if(index==POTION) {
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
        if(k<0) return a;
        boolean dagger=in.cards[token(move)].kind==DAGGER;
        if(last && dagger) return a;
        int count=hand.size()-1+(dagger && (!p.drawPile.isEmpty() || !p.discardPile.isEmpty())?1:0);
        if(count==1) return a; // automatic discard
        AbstractCard d;
        if(k==hand.size() && dagger) {
            if(!p.drawPile.isEmpty()) d=p.drawPile.getTopCard();
            else {
                int next=before.nextDiscardIndex(in);
                if(next<0 || next>=p.discardPile.size()) return null;
                d=p.discardPile.group.get(next);
            }
        } else {
            if(k>=hand.size() || k==index) return null;
            d=hand.get(k);
        }
        if(!matches(d,face(move))) return null;
        return a.withChoice(d.cardID,d.name,Legal.uuidOf(d),CardPrint.of(d),"HAND");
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
            if(!state.splitting(i) && state.move(i)!=m.nextMove)
                return "intent-"+i+"-"+state.move(i)+"-got-"+m.nextMove;
        }
        return null;
    }

    private Solver.Result verifyPhase(World root,long startedAt) {
        PhasePlanner.Proposal a=phasePlan;
        if(a.moves==null) { outcome="miss"; return null; }
        attempts++;
        List<Action> path=new ArrayList<>(Collections.nCopies(a.moves.length,(Action)null));
        int[] slots=new int[4];
        long begin=System.nanoTime();
        List<Solver.Step> steps=Solver.replay(root,path,i->{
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
            Action action=why==null?bind(a.moves[i],slots,state,i+1==a.moves.length):null;
            if(TRACE || action==null && Boolean.getBoolean("sts1bench.audit"))
                Log.info("PHASE-STEP i="+i+" want="+index(a.moves[i])+" target="+target(a.moves[i])
                        +" check="+why+" bind="+(action!=null)+" "+sts1solver.mirror.Digest.ofCurrent());
            return action;
        });
        replayUs+=(System.nanoTime()-begin)/1000;
        outcome="rejected"; rejected++;
        if(Solver.lastReplayFailedAt()>=0 || steps.size()!=path.size() || steps.isEmpty()) return null;
        Solver.Step last=steps.get(steps.size()-1);
        if(TRACE) Log.info("PHASE-END win="+last.endsInVictory()+" hp="+last.hp+" turn="+last.turn+" after="+last.turnAfter);
        if(last.endsInVictory()!=a.win || last.hp!=in.hp-a.loss || last.turn!=turn+a.round) return null;
        if(!PotionPolicy.satisfied(PotionPolicy.mustUse(),path)) return null;
        if(last.monsterHp==null || last.monsterHp.length==0) return null;
        if(a.win) {
            for(int hp:last.monsterHp) if(hp>0) return null;
        } else {
            // A losing projection is not proof. Only a fully explored round beam
            // with an actual terminal replay may provide a resumable snapshot.
            // Branch caps, unsupported mechanics or a nonterminal prefix defer
            // immediately to the ordinary native search.
            if(last.hp!=0 || !last.action.isEndTurn() || a.truncated || a.moves.length<2 ||
                    !simplePhase || basicWidth<PhasePass.BASIC.width || a.generated<10000 || a.expanded<100) {
                rejected--; outcome="incomplete"; return null;
            }
        }
        Solver.Result r=new Solver.Result(steps,a.win,a.loss,last.turnAfter,0,0,System.currentTimeMillis()-startedAt,
                "phase",0,0,Collections.<String>emptyList(),false,0,0,0,steps.size(),0,false);
        if(r.potionsUsed!=a.used) return null;
        r.startHp=in.hp;
        r.netHpValue=a.loss;
        r.planVerified=true;
        r.planRequested=steps.size();
        r.lineFinished=true;
        r.terminal=a.win;
        r.pausedSnapshot=r.cutShort=!a.win;
        r.projected=generated;
        outcome=a.win?"phase":"defeat";
        rejected--;
        return r;
    }
    private String mismatch(State state,int[] slots) {
        AbstractPlayer p=AbstractDungeon.player;
        if(GameActionManager.turn!=turn+state.round()) return "turn";
        if(p.currentHealth!=in.hp-state.loss()) return "health";
        if(p.currentBlock!=state.block()) return "block";
        if(amount(p,"Strength")!=state.strength() || amount(p,"Dexterity")!=state.dexterity()) return "stats";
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
        if(monsters.size()!=in.enemies) return "enemies";
        Frame frame=state.forecast();
        if(frame.weak!=amount(p,"Weakened") || frame.frail!=amount(p,"Frail") ||
                frame.vulnerable!=amount(p,"Vulnerable")) return "playerPowers";
        for(int i=0;i<monsters.size();i++) {
            AbstractMonster m=monsters.get(i);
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

    private Solver.Result verify(World root,Route route,long startedAt,boolean victory) {
        attempts++;
        List<Action> path=new ArrayList<>(Collections.nCopies(route.moves.length,(Action)null));
        State[] checkpoints=TurnPlanner.checkpoints(in,route);
        List<Solver.Step> steps=Solver.replay(root,path,i->{
            String why=mismatch(checkpoints[i],null);
            if(why!=null) {
                if(TRACE || Boolean.getBoolean("sts1bench.audit"))
                    Log.info("MISMATCH at="+i+" field="+why+" "+sts1solver.mirror.Digest.ofCurrent());
                return null;
            }
            int move=route.moves[i];
            Action a=bind(move,null,checkpoints[i],i+1==route.moves.length);
            if(TRACE) Log.info("BIND i="+i+" move="+index(move)+" expected="+ids[token(move)]
                    +" target="+target(move)+" ok="+(a!=null)+" "+sts1solver.mirror.Digest.ofCurrent());
            return a;
        });
        if(Solver.lastReplayFailedAt()>=0 || steps.size()!=path.size() || steps.isEmpty()) return null;
        Solver.Step last=steps.get(steps.size()-1);
        if(last.endsInVictory()!=victory || last.hp!=in.hp-route.loss
                || last.monsterHp==null || last.monsterHp.length!=in.enemies) return null;
        if(victory) {
            if(last.turnAfter!=turn+route.round) return null;
            for(int hp:last.monsterHp) if(hp>0) return null;
        } else {
            // This is a replayed loss, not a certificate of impossibility.
            // Require the last forecast and the terminal enemy HP to match.
            if(!(lagavulin || nobDuel) || in.branching || in.enemies!=1 || in.fire!=0 || last.hp!=0
                    || last.turn!=turn+route.round || !last.action.isEndTurn() || last.monsterHp[0]<=0
                    || last.monsterHp[0]!=checkpoints[steps.size()-1].enemy(0)) return null;
        }
        if(!PotionPolicy.satisfied(PotionPolicy.mustUse(),path)) return null;
        Solver.Result r=new Solver.Result(steps,victory,in.hp-last.hp,last.turnAfter,0,0,
                System.currentTimeMillis()-startedAt,victory?"tactical":"attrition",0,0,Collections.<String>emptyList(),
                false,0,0,0,steps.size(),0,false);
        if(r.potionsUsed!=route.potions) return null;
        r.startHp=in.hp;
        r.netHpValue=in.hp-last.hp;
        r.projected=generated;
        r.planVerified=true;
        r.planRequested=steps.size();
        r.lineFinished=true;
        r.terminal=victory;
        r.pausedSnapshot=r.cutShort=!victory;
        return r;
    }
    Solver.Result advance(World root,long startedAt,long sliceEnd) {
        if(route==null && phasePlan==null) {
            long start=System.nanoTime(), prior=planUs;
            boolean ready=forecast(root,sliceEnd);
            inspectUs+=(System.nanoTime()-start)/1000-(planUs-prior);
            if(!ready) { release(); return null; }
            if(route==null && phasePlan==null || System.nanoTime()>=sliceEnd) return null;
        }
        // Binding and replay require a single uninterrupted native window.
        if(System.nanoTime()>=sliceEnd) return null;
        pending=false;
        in.nextFrame=null;
        in.branch=null;
        if(phased) {
            Solver.Result verified=verifyPhase(root,startedAt);
            if(verified==null && phasePlan.win && phaseBackups!=null) {
                PhasePlanner.Proposal next=phaseBackups.next();
                if(next!=null) {
                    // Yield between attempts. The next call replays from the
                    // original root with fresh bindings and its own slot map.
                    phasePlan=next;
                    pending=true;
                    phaseSearch=null;
                    incumbent=null;
                    sample=null;
                    oracle=null;
                }
            }
            return verified;
        }
        long planned=System.nanoTime();
        if(deferredBlock>0) {
            Route covered=TurnPlanner.withFullBlock(in,route,deferredBlock);
            if(covered==null) {
                outcome=route.settled?"miss":"capped";
                return null;
            }
            route=covered;
            in.blockPotion=deferredBlock;
        }
        boolean victory=route.moves!=null;
        if(TRACE) Log.info("PROPOSE loss="+route.loss+" turn="+(victory?turn+route.round:-1)+" potions="+route.potions+
                " settled="+route.settled+" expanded="+route.expanded+" moves="+java.util.Arrays.toString(route.moves));
        // With unmodeled non-healing bottles we may only accept a no-loss
        // zero-potion win. With a single block or strength bottle we can
        // compare all its timing choices as well. Still require completion
        // of the ordered search and a fresh native replay.
        if(optionalBelt && (!victory || !route.settled ||
                (in.utilityPotion() ? route.potions>1 : route.loss!=0 || route.potions!=0))) {
            outcome=route.settled?"miss":"capped";
            return null;
        }
        Route proposal=victory?route:turnSearch.terminalExample();
        if(proposal==null) { outcome="miss"; return null; }
        Solver.Result result=verify(root,proposal,startedAt,victory);
        replayUs+=(System.nanoTime()-planned)/1000;
        if(result==null) {
            outcome="rejected";
            rejected++;
            // Yield before replaying one displaced win. It gets a fresh
            // fork and must pass the very same checks. Dropping the search
            // here also prevents an unsuccessful backup from being retried.
            Route next=!optionalBelt && victory && turnSearch!=null ? turnSearch.previousWin() : null;
            if(next!=null) {
                route=next;
                pending=true;
                turnSearch=null;
                sample=null;
                branches=null;
            }
            return null;
        }
        outcome=!victory?"survival":!route.settled?"limited":in.utilityPotion() && route.loss>0?"belt":"settled";
        return result;
    }
}
