package sts1solver.search;

import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import sts1solver.fast.AttackOrder;
import sts1solver.fast.FastCombat;
import sts1solver.mirror.CardPrint;
import sts1solver.mirror.World;

import java.util.*;

/**
 * A cheap candidate may bypass the beam ONLY after engine replay attains a
 * conservative bound on every component of the objective. Never accept lower HP
 * in return for a shorter computation. A miss leaves the ordinary search intact.
 */
final class BoundedFinish {
    // These cards cannot generate arbitrary cards, heal, or raise max HP.
    private static final Set<String> BASIC=new HashSet<>(Arrays.asList(
        "Strike_R","Strike_G","Strike_B","Strike_P","Defend_R","Defend_G","Defend_B","Defend_P"));
    private static final Set<String> OTHER=new HashSet<>(Arrays.asList(
        "Bash","Neutralize","Survivor","Eruption","Vigilance","Zap","Dualcast",
        "Anger","Cleave","Pommel Strike","Shrug It Off","Iron Wave","Inflame","Body Slam","Twin Strike",
        "Deadly Poison","Backflip","Dagger Spray","Cold Snap","Ball Lightning","Wound","Dazed","Slimed","Burn",
        "AscendersBane","Miracle","Clumsy","Injury","Writhe"));
    private static final Set<String> ENEMIES=new HashSet<>(Arrays.asList(
        "JawWorm","Cultist","LouseNormal","LouseDefensive","SpikeSlime_S","SpikeSlime_M",
        "AcidSlime_S","AcidSlime_M","FungiBeast","GremlinNob","Lagavulin","Sentry","Looter"));

    private final int startHp, startTurn, ceiling;
    private final List<Action> candidate;
    private final int earliest, enemyCount;

    private BoundedFinish(int hp,int max,int turn,int earliest,int count,List<Action> actions) {
        this.enemyCount=count;
        startHp=hp; ceiling=max; startTurn=turn; this.earliest=earliest; candidate=actions;
    }

    static boolean safeMods() {
        if(Loader.MODINFOS==null) return false;
        for(ModInfo mod:Loader.MODINFOS) {
            if(mod==null || !("basemod".equals(mod.ID) || "sts1-battle-solver".equals(mod.ID))) return false;
        }
        return true;
    }

    // The maximum is a safe upper bound on total first-turn damage. Share
    // Vulnerable across targets and refund Calm energy before the fight. If
    // drawing cards or other unmodelled effects could help, make no inference.
    static AttackOrder.Result firstTurn(List<AbstractCard> hand,int energy) {
        int[] damage=new int[hand.size()], cost=new int[hand.size()];
        int bash=0, eruption=0;
        for(int i=0;i<hand.size();i++) {
            AbstractCard c=hand.get(i);
            if(c.isInAutoplay || c.freeToPlayOnce) return null;
            if("AscendersBane".equals(c.cardID) || "Dazed".equals(c.cardID)
                    || "Wound".equals(c.cardID) || "Clumsy".equals(c.cardID)
                    || "Injury".equals(c.cardID) || "Writhe".equals(c.cardID)) continue;
            if(c.costForTurn<0 || c.costForTurn>3) return null;
            if(c.cardID.startsWith("Defend_")) continue;
            if("Vigilance".equals(c.cardID)) {
                energy+=Math.max(0,2-c.costForTurn);
                continue;
            }
            if("Bash".equals(c.cardID)) bash|=1<<i;
            else if("Eruption".equals(c.cardID)) eruption|=1<<i;
            else if(!c.cardID.startsWith("Strike_") && !"Neutralize".equals(c.cardID)) return null;
            if(c.baseDamage<=0 || c.baseDamage>50) return null;
            damage[i]=c.baseDamage;
            cost[i]=c.costForTurn;
        }
        return AttackOrder.solve(energy,damage,cost,bash,eruption);
    }

    private static Action play(AbstractCard c,int index,int target,String targetName) {
        return Action.boundCard(index,target,0,c.name,targetName,c.cardID,Legal.uuidOf(c),CardPrint.of(c));
    }

    // Basic-card projection. Keep indices in the original hand, including
    // positions occupied by cards the small model cannot play.
    private static int[] project(List<AbstractCard> hand,int[][] hits,int[][] blocks,int t) {
        int[] map=new int[hand.size()];
        int count=0;
        for(int i=0;i<hand.size();i++) {
            AbstractCard c=hand.get(i);
            if(BASIC.contains(c.cardID) && c.costForTurn==1 && !c.isInAutoplay && !c.freeToPlayOnce)
                map[count++]=i;
        }
        hits[t]=new int[count];
        blocks[t]=new int[count];
        for(int i=0;i<count;i++) {
            AbstractCard c=hand.get(map[i]);
            if(c.cardID.startsWith("Strike_")) hits[t][i]=Math.max(1,c.baseDamage);
            else blocks[t][i]=Math.max(1,c.baseBlock);
        }
        return map;
    }

    private static boolean recoveryCard(AbstractCard c) {
        Class<?> type=c.getClass();
        return type==com.megacrit.cardcrawl.cards.red.Feed.class ||
                type==com.megacrit.cardcrawl.cards.red.Reaper.class ||
                type==com.megacrit.cardcrawl.cards.colorless.BandageUp.class;
    }

    /**
     * A single-target finish with one-shot recovery. No generated copies,
     * retrieval, stance changes, positive Strength or damage relics. Count
     * recovery from *all* remaining cards, even inaccessible ones. A miss on
     * that optimistic ceiling must leave the whole fight to native search.
     */
    private static BoundedFinish recovery(AbstractPlayer p,AbstractMonster m,boolean blood) {
        if(com.megacrit.cardcrawl.core.Settings.isTrial || com.megacrit.cardcrawl.core.Settings.isDailyRun
                || com.megacrit.cardcrawl.core.Settings.isEndless || m.isDeadOrEscaped()) return null;
        int turn=GameActionManager.turn, energy=EnergyPanel.totalCount;
        if(turn<1 || energy<0 || energy>20 || p.maxHealth>100000) return null;
        int feed=0,healing=0,drain=0;
        boolean bash=false;
        for(CardGroup pile:new CardGroup[]{p.hand,p.drawPile,p.discardPile,p.exhaustPile}) {
            for(AbstractCard c:pile.group) {
                if(!c.getClass().getName().startsWith("com.megacrit.cardcrawl.cards.")
                        || c.baseDamage>100 || c.baseMagicNumber>100 || c.isInAutoplay || c.freeToPlayOnce) return null;
                if(recoveryCard(c)) {
                    if(!c.exhaust) return null;
                    if(pile==p.exhaustPile) continue;
                    if(c instanceof com.megacrit.cardcrawl.cards.red.Feed) feed+=c.baseMagicNumber;
                    else if(c instanceof com.megacrit.cardcrawl.cards.red.Reaper) drain+=c.baseDamage;
                    else healing+=c.baseMagicNumber;
                } else if("Bash".equals(c.cardID)) bash=true;
                else if(!BASIC.contains(c.cardID)) {
                    switch(c.cardID) {
                        case "Iron Wave": case "Cleave": case "Anger":
                        case "Dazed": case "AscendersBane": case "Wound": case "Slimed": break;
                        default: return null;
                    }
                }
            }
        }
        // Each Feed can raise max HP at most once. A heal is capped at
        // missing HP. Use the full cap if a victory relic might also heal.
        if(bash) drain=drain*3/2;
        int hp=p.currentHealth;
        int ceiling=feed+(blood?p.maxHealth:Math.min(p.maxHealth,hp+healing+drain));
        if(ceiling<=hp || feed<0 || healing<0 || drain<0) return null;
        List<AbstractCard> hand=p.hand.group;
        int mask=0, fewest=11;
        for(int bits=1;bits<(1<<hand.size());bits++) {
            if(Integer.bitCount(bits)>=fewest) continue;
            int cost=0,damage=0,raise=0,heal=0;
            for(int j=bits;j!=0;j&=j-1) {
                AbstractCard c=hand.get(Integer.numberOfTrailingZeros(j));
                if(c.costForTurn<0 || c.costForTurn>energy) { cost=energy+1; break; }
                cost+=c.costForTurn;
                damage+=Math.max(0,c.baseDamage);
                if(c instanceof com.megacrit.cardcrawl.cards.red.Feed) raise+=c.baseMagicNumber;
                else if(c instanceof com.megacrit.cardcrawl.cards.red.Reaper) heal+=c.baseDamage;
                else if(c instanceof com.megacrit.cardcrawl.cards.colorless.BandageUp) heal+=c.baseMagicNumber;
            }
            if(cost>energy || damage<m.currentHealth+m.currentBlock || raise<feed || hp+raise+heal<ceiling) continue;
            mask=bits;
            fewest=Integer.bitCount(bits);
        }
        if(mask==0) return null;
        List<Action> path=new ArrayList<>();
        for(int phase=0;phase<4;phase++) for(int j=mask;j!=0;j&=j-1) {
            int index=Integer.numberOfTrailingZeros(j);
            AbstractCard c=hand.get(index);
            int order=c instanceof com.megacrit.cardcrawl.cards.red.Feed?3:
                    c instanceof com.megacrit.cardcrawl.cards.colorless.BandageUp?0:
                    c instanceof com.megacrit.cardcrawl.cards.red.Reaper?1:2;
            if(order!=phase) continue;
            boolean aimed=sts1solver.drive.Driver.needsEnemyTarget(c);
            path.add(play(c,index,aimed?0:-1,aimed?m.name:""));
        }
        return new BoundedFinish(hp,ceiling,turn,turn,1,path);
    }

    boolean hasCandidate() { return candidate!=null && !candidate.isEmpty(); }

    // Caller owns the isolated root. There are no simulated actions here.
    static BoundedFinish inspectInstalled(boolean allowRecovery) {
        if (!World.anyInstalled()) throw new IllegalStateException("no isolated combat");
        AbstractPlayer p=AbstractDungeon.player;
        if(p==null || p.currentHealth<=0 || AbstractDungeon.isScreenUp ||
                !p.getClass().getName().startsWith("com.megacrit.cardcrawl.characters.") ||
                !p.powers.isEmpty() || p.hand.isEmpty() || p.hand.size()>10 ||
                !p.limbo.isEmpty() || p.cardInUse!=null || !p.orbs.isEmpty()) return null;
        List<AbstractMonster> mobs=AbstractDungeon.getMonsters().monsters;
        if(mobs.isEmpty()) return null;
        AbstractMonster m=mobs.get(0);
        int required=0;
        boolean noBuff=p.stance!=null && "Neutral".equals(p.stance.ID);
        for(AbstractMonster enemy:mobs) {
            if(!ENEMIES.contains(enemy.getClass().getSimpleName()) ||
                    !enemy.getClass().getName().startsWith("com.megacrit.cardcrawl.monsters.exordium.")
                    || enemy.currentHealth<=0 || enemy.currentBlock<0 || enemy.currentHealth+enemy.currentBlock>4096)
                return null;
            required+=enemy.currentHealth;
            for(com.megacrit.cardcrawl.powers.AbstractPower power:enemy.powers)
                if(!"Curl Up".equals(power.ID)) noBuff=false;
        }
        boolean canHeal=false;
        for(AbstractRelic r:p.relics) {
            if(!("Burning Blood".equals(r.relicId) || "Ring of the Snake".equals(r.relicId)
                    || "PureWater".equals(r.relicId) || "NeowsBlessing".equals(r.relicId))) return null;
            if("Burning Blood".equals(r.relicId)) canHeal=true;
        }
        for(AbstractPotion pot:p.potions) if(pot!=null && !(pot instanceof PotionSlot)
                && !(pot instanceof com.megacrit.cardcrawl.potions.FirePotion)) return null;
        if(!PotionPolicy.mustUse().isEmpty()) return null;
        for(CardGroup pile:new CardGroup[]{p.hand,p.drawPile,p.discardPile,p.exhaustPile}) {
            for(AbstractCard c:pile.group) {
                if(!c.getClass().getName().startsWith("com.megacrit.cardcrawl.cards.")) return null;
                if(!BASIC.contains(c.cardID) && !OTHER.contains(c.cardID)) {
                    if(allowRecovery && noBuff && mobs.size()==1 && recoveryCard(c))
                        return recovery(p,m,canHeal);
                    return null;
                }
            }
        }
        int hp=p.currentHealth, max=canHeal?p.maxHealth:hp;
        if(hp!=max) return null;
        int turn=GameActionManager.turn, energy=EnergyPanel.totalCount;
        if(energy<0 || turn<1) return null;
        int target=m.currentHealth+m.currentBlock;
        int earliest=turn;
        // Only ordinary direct damage is represented in the bound.
        for(AbstractMonster enemy:mobs) required+=enemy.currentBlock;
        List<AbstractCard> hand=p.hand.group;
        AttackOrder.Result order=noBuff && energy<=30?firstTurn(hand,energy):null;
        if(order!=null && order.damage<required) earliest++;
        List<Action> path=new ArrayList<>();
        if(mobs.size()>1) {
            // A common Neow opening. Insist on one simple strike per enemy.
            for(int i=0;i<hand.size() && path.size()<mobs.size() && path.size()<energy;i++) {
                AbstractCard c=hand.get(i);
                AbstractMonster next=mobs.get(path.size());
                if(c.cardID.startsWith("Strike_") && c.costForTurn==1
                        && c.baseDamage>=next.currentHealth+next.currentBlock)
                    path.add(play(c,i,path.size(),next.name));
            }
            if(path.size()!=mobs.size()) path.clear();
            return new BoundedFinish(hp,max,turn,earliest,mobs.size(),path);
        }
        // The optional second hand is a prediction only. Its order, enemy
        // intent and block are never trusted as a proof of optimality.
        int n=earliest>turn && p.gameHandSize>0 && p.gameHandSize<=10 && p.drawPile.size()>=p.gameHandSize?2:1;
        List<AbstractCard> next=new ArrayList<>();
        if(n==2) for(int i=0;i<p.gameHandSize;i++)
            next.add(p.drawPile.group.get(p.drawPile.size()-1-i));
        int[][] damage=new int[n][], block=new int[n][], map=new int[n][];
        int[] energies=new int[n], incoming=new int[n];
        for(int t=0;t<n;t++) {
            List<AbstractCard> cards=t==0?hand:next;
            energies[t]=t==0?energy:Math.max(0,p.energy.energy);
            incoming[t]=t==0?Math.max(0,m.getIntentDmg()):0;
            map[t]=project(cards,damage,block,t);
        }
        FastCombat.Result guess=FastCombat.solve(hp,target,Math.max(0,p.currentBlock),energies,incoming,damage,block);
        if(guess.won && guess.finalHp==max && guess.turns+turn-1==earliest) {
            for(int t=0;t<guess.turns;t++) {
                List<AbstractCard> cards=t==0?hand:next;
                if(t>0) path.add(Action.endTurn());
                for(int j:guess.plays[t]) {
                    int i=map[t][j];
                    AbstractCard c=cards.get(i);
                    boolean attack=c.cardID.startsWith("Strike_");
                    path.add(play(c,i,attack?0:-1,attack?m.name:""));
                }
            }
        } else if(order!=null && order.damage>=required) {
            for(int i:order.plays) path.add(play(hand.get(i),i,0,m.name));
        }
        return new BoundedFinish(hp,max,turn,earliest,1,path);
    }

    Solver.Result candidate(World root,long startedAt) {
        return verify(root,candidate,startedAt,0,ceiling>startHp?"recovery":"kernel");
    }

    Solver.Result verify(World root,List<Action> path,long startedAt,int visited,String via) {
        if(path==null || path.isEmpty() || path.size()>24) return null;
        int ends=0;
        for(Action a:path) {
            if(a.potionSlot>=0 || a.isSelection()) return null;
            if(a.isEndTurn()) ends++;
        }
        if(ends>earliest-startTurn) return null;
        // Replay annotates the actions. Keep the search tree untouched on a miss.
        List<Action> copy=new ArrayList<>(path.size());
        for(Action a:path) copy.add(a.withCardPrint(a.cardPrint));
        List<Solver.Step> steps=Solver.replay(root,copy);
        if(Solver.lastReplayFailedAt()>=0 || steps.size()!=path.size()) return null;
        Solver.Step last=steps.get(steps.size()-1);
        if(last.monsterHp==null || last.monsterHp.length!=enemyCount || enemyCount==0) return null;
        for(int hp:last.monsterHp) if(hp>0) return null;
        if(!last.endsInVictory() || last.hp!=ceiling || last.turnAfter!=earliest || last.turn!=earliest) return null;
        Solver.Result r=new Solver.Result(steps,true,0,earliest,visited,visited,
                System.currentTimeMillis()-startedAt,via,0,0,Collections.<String>emptyList(),false,
                0,0,0,steps.size(),0,false);
        r.startHp=startHp;
        r.netHpValue=startHp-last.hp;
        r.planVerified=true;
        r.planRequested=steps.size();
        r.lineFinished=r.terminal=true;
        // This is a local bound in an allowlisted ruleset, not a global proof for arbitrary mods.
        return r;
    }
}
