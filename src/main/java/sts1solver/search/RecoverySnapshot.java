package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.cards.DamageInfo;
import com.megacrit.cardcrawl.cards.red.*;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.characters.Ironclad;
import com.megacrit.cardcrawl.core.AbstractCreature;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.monsters.exordium.*;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.FirePotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.powers.CurlUpPower;
import com.megacrit.cardcrawl.powers.LoseStrengthPower;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.relics.BurningBlood;
import com.megacrit.cardcrawl.relics.NeowsLament;
import com.megacrit.cardcrawl.stances.NeutralStance;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import sts1solver.drive.Driver;
import sts1solver.fast.RecoveryFinish;
import sts1solver.fast.vanilla.GrowthPolicy;
import sts1solver.fast.RecoveryFinish.Card;
import sts1solver.fast.RecoveryFinish.State;
import sts1solver.mirror.CardPrint;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;

import java.util.Collections;
import java.util.List;

import static sts1solver.fast.RecoveryFinish.*;

/** Import an isolated one-turn finish. The snapshot owns only numbers and
 * immutable identity strings. It cannot sample actions from the original
 * game. The first and only replay is reserved for a locked winning route. */
final class RecoverySnapshot {
    private final RecoveryFinish plan;
    private final int hp,turn;
    private int victoryHeal;
    private final GrowthPolicy growth=CombatObjective.growth();
    int growthHp() {
        int total=0;
        for(int i=0;i<plan.length();i++) {
            int gain=plan.at(i+1).maxHp-plan.at(i).maxHp;
            if(gain>0) total+=growth.hp(GrowthPolicy.Source.FEED,gain==4);
        }
        return total;
    }
    private final String[] uuids,prints,enemies;
    private final String rng,reason;
    private boolean attempted;

    private RecoverySnapshot(RecoveryFinish plan,int hp,String[] uuids,String[] prints,
                             String[] enemies,boolean recovery) {
        this.plan=plan; this.hp=hp; this.uuids=uuids; this.prints=prints; this.enemies=enemies;
        turn=GameActionManager.turn;
        rng=RngStamp.of();
        reason=recovery?"recovery":"neow";
    }

    private static boolean plainEnemy(Class<?> type) {
        return type==JawWorm.class || type==Cultist.class || type==SlaverBlue.class ||
                type==SlaverRed.class || type==GremlinNob.class ||
                type==AcidSlime_S.class || type==AcidSlime_M.class ||
                type==SpikeSlime_S.class || type==SpikeSlime_M.class ||
                type==LouseNormal.class || type==LouseDefensive.class ||
                type==GremlinThief.class || type==GremlinFat.class ||
                type==GremlinWizard.class || type==GremlinTsundere.class;
    }

    private static int kind(AbstractCard card) {
        Class<?> c=card.getClass();
        if(c==Strike_Red.class || c==Anger.class || c==IronWave.class) return ATTACK;
        if(c==Bash.class) return BASH;
        if(c==Cleave.class) return CLEAVE;
        if(c==Feed.class) return FEED;
        if(c==Reaper.class) return REAPER;
        if(c==Flex.class) return FLEX;
        if(c==com.megacrit.cardcrawl.cards.colorless.BandageUp.class) return BANDAGE;
        // No source converts block to damage, triggers an exhaust or draws.
        if(c==Defend_Red.class || c==com.megacrit.cardcrawl.cards.curses.AscendersBane.class ||
                c==com.megacrit.cardcrawl.cards.status.Wound.class ||
                c==com.megacrit.cardcrawl.cards.status.Dazed.class ||
                c==com.megacrit.cardcrawl.cards.status.Slimed.class) return UNUSED;
        return -1;
    }

    static RecoverySnapshot capture() {
        if(!World.anyInstalled() || !BoundedFinish.safeMods() || Settings.isTrial ||
                Settings.isDailyRun || Settings.isEndless || AbstractDungeon.actionManager==null ||
                !Driver.settled() || AbstractDungeon.actionManager.turnHasEnded ||
                GameActionManager.turn<1 || !PotionPolicy.mustUse().isEmpty()) return null;
        AbstractPlayer p=AbstractDungeon.player;
        if(p==null || p.getClass()!=Ironclad.class || p.currentHealth<=0 || p.currentHealth>p.maxHealth ||
                p.maxHealth>900 || p.isDead || p.cardInUse!=null || !p.limbo.isEmpty() ||
                !p.powers.isEmpty() || !p.orbs.isEmpty() || p.stance==null ||
                p.stance.getClass()!=NeutralStance.class || p.hand.isEmpty() || p.hand.size()>MAX_PLAYS ||
                p.currentBlock<0 || p.currentBlock>999 || EnergyPanel.totalCount<0 ||
                EnergyPanel.totalCount>20) return null;
        boolean neow=false;
        for(AbstractRelic relic:p.relics) {
            if(relic.getClass()==NeowsLament.class) neow=true;
            else if(relic.getClass()!=BurningBlood.class) return null;
        }
        for(AbstractPotion pot:p.potions)
            if(pot!=null && pot.getClass()!=PotionSlot.class && pot.getClass()!=FirePotion.class) return null;

        List<AbstractMonster> room=AbstractDungeon.getMonsters().monsters;
        int n=room.size();
        if(n<1 || n>MAX_ENEMIES) return null;
        int[] health=new int[n],armor=new int[n],curl=new int[n];
        String[] enemies=new String[n];
        neow&=n>1;
        for(int i=0;i<n;i++) {
            AbstractMonster m=room.get(i);
            if(!plainEnemy(m.getClass()) || m.isDeadOrEscaped() || m.halfDead || m.isEscaping ||
                    m.currentHealth<1 || m.currentHealth>999 || m.currentBlock<0 || m.currentBlock>999) return null;
            for(AbstractPower power:m.powers) {
                if(power.getClass()!=CurlUpPower.class || power.amount<1 || power.amount>999 ||
                        curl[i]!=0) return null;
                curl[i]=power.amount;
            }
            enemies[i]=m.getClass().getName();
            health[i]=m.currentHealth; armor[i]=m.currentBlock;
            neow&=health[i]==1 && armor[i]==0;
        }

        int count=p.hand.size(),seen=0;
        Card[] hand=new Card[count];
        String[] uuids=new String[count],prints=new String[count];
        int[] feed=new int[n];
        int heals=0,drain=0,reapers=0,flex=0;
        boolean bash=false,recovery=false;
        for(CardGroup pile:new CardGroup[]{p.hand,p.drawPile,p.discardPile,p.exhaustPile}) {
            for(int i=0;i<pile.size();i++) {
                AbstractCard c=pile.group.get(i);
                int k=kind(c);
                if(++seen>256 || k<0 || c.retain || c.selfRetain || c.purgeOnUse || c.freeToPlayOnce ||
                        c.isInAutoplay || c.costForTurn!=c.cost || c.cost>3 || c.baseDamage>100 ||
                        c.baseBlock>100 || c.baseMagicNumber>50 || k!=UNUSED && c.cost<0) return null;
                int hit=Math.max(0,c.baseDamage),block=Math.max(0,c.baseBlock);
                int magic=Math.max(0,c.baseMagicNumber);
                if(k!=UNUSED) {
                    if((k==FEED || k==REAPER || k==BANDAGE)!=c.exhaust ||
                            (k==BASH || k==FLEX || k==FEED || k==BANDAGE) &&
                                    (magic<1 || c.magicNumber!=magic)) return null;
                    if(k!=FLEX && k!=BANDAGE &&
                            (hit==0 || c.damageTypeForTurn!=DamageInfo.DamageType.NORMAL)) return null;
                }
                if(pile==p.hand) {
                    hand[i]=new Card(k,c.cost,hit,block,magic);
                    if(k!=UNUSED && hand[i].aimed()!=Driver.needsEnemyTarget(c)) return null;
                    prints[i]=CardPrint.of(c); uuids[i]=Legal.uuidOf(c);
                    if(uuids[i].isEmpty()) return null;
                }
                if(pile==p.exhaustPile) continue;
                switch(k) {
                    case FEED:
                        // An inverted price invalidates the largest-Feed shortcut.
                        if(CombatObjective.growth().hp(GrowthPolicy.Source.FEED,false)>
                                CombatObjective.growth().hp(GrowthPolicy.Source.FEED,true)) return null;
                        // At most one Feed per non-reviving enemy. Keep the
                        // largest n rewards across all still-reachable copies.
                        recovery=true;
                        for(int j=0;j<n;j++) if(magic>feed[j]) {
                            int prior=feed[j]; feed[j]=magic; magic=prior;
                        }
                        break;
                    case REAPER: recovery=true; drain+=hit; reapers++; break;
                    case BANDAGE: recovery=true; heals+=magic; break;
                    case FLEX: flex+=magic; break;
                    case BASH: bash=true; break;
                    default: break;
                }
            }
        }
        if(!recovery && !neow) return null;
        // Give every Reaper every Flex and Vulnerable on every enemy.
        // Flex expires before it can stack across turns. The enemies
        // admitted above cannot restore HP. Burning Blood pays out only
        // after the last combat step. Reaching both HP and growth ceilings
        // also maximizes HP after that capped heal.
        drain+=reapers*flex;
        if(bash) drain=drain*3/2;
        int growth=0;
        for(int i=0;i<n;i++) { heals+=Math.min(drain,health[i]); growth+=feed[i]; }
        int ceiling=growth+Math.min(p.maxHealth,p.currentHealth+heals);
        if(!neow && ceiling<=p.currentHealth) return null;
        RecoveryFinish plan=new RecoveryFinish(p.currentHealth,p.maxHealth,EnergyPanel.totalCount,
                p.currentBlock,ceiling,hand,health,armor,curl);
        RecoverySnapshot snapshot=new RecoverySnapshot(plan,p.currentHealth,uuids,prints,enemies,ceiling>p.currentHealth);
        snapshot.victoryHeal=p.hasRelic("Burning Blood")?6:0;
        return snapshot;
    }

    boolean solve() { return plan.solve(); }
    int startHp() { return hp; }
    int victoryLoss() {
        return hp-Math.min(plan.at(plan.length()).maxHp,finalHp()+victoryHeal);
    }
    int finalHp() { return plan.length()==0?hp:plan.at(plan.length()).hp; }
    int generated() { return plan.generated; }
    int expanded() { return plan.expanded; }
    long kernelSteps() { return plan.generated; }
    String via() { return reason; }

    private static int amount(AbstractCreature c,String power) {
        AbstractPower p=c.getPower(power);
        return p==null?0:p.amount;
    }

    private boolean matches(int i) {
        State s=plan.at(i);
        AbstractPlayer p=AbstractDungeon.player;
        if(p.currentHealth!=s.hp || p.maxHealth!=s.maxHp || GameActionManager.turn!=turn ||
                !rng.equals(RngStamp.of())) return false;
        List<AbstractMonster> room=AbstractDungeon.getMonsters().monsters;
        if(room.size()!=enemies.length) return false;
        for(int j=0;j<enemies.length;j++) {
            AbstractMonster m=room.get(j);
            if(!enemies[j].equals(m.getClass().getName()) || Math.max(0,m.currentHealth)!=s.enemy(j)) return false;
            if(s.enemy(j)>0 && (m.currentBlock!=s.armor(j) || amount(m,"Curl Up")!=s.curl(j) ||
                    amount(m,"Vulnerable")!=s.vulnerable(j))) return false;
        }
        if(i==plan.length()) return true;
        if(!Driver.settled() || p.currentBlock!=s.block || EnergyPanel.totalCount!=s.energy ||
                amount(p,"Strength")!=s.strength || amount(p,LoseStrengthPower.POWER_ID)!=s.strength ||
                p.hand.size()!=Integer.bitCount(s.hand)) return false;
        int index=0;
        for(int bits=s.hand;bits!=0;bits&=bits-1) {
            int j=Integer.numberOfTrailingZeros(bits);
            AbstractCard card=p.hand.group.get(index++);
            if(!uuids[j].equals(Legal.uuidOf(card)) || !prints[j].equals(CardPrint.of(card))) return false;
        }
        return true;
    }

    private Action bind(int i) {
        if(!matches(i)) return null;
        int slot=plan.slot(i),t=plan.target(i);
        AbstractPlayer p=AbstractDungeon.player;
        AbstractCard card=p.hand.group.get(slot);
        AbstractMonster enemy=t<0?null:AbstractDungeon.getMonsters().monsters.get(t);
        if(enemy!=null && enemy.isDeadOrEscaped() || !Driver.playerCanUse(card,p,enemy)) return null;
        return Action.boundCard(slot,t,Driver.energyFor(card,p),card.name,enemy==null?"":MonsterLabels.of(enemy),
                card.cardID,uuids[plan.original(i)],prints[plan.original(i)]);
    }

    Solver.Result verify(World root,long startedAt) {
        Solver.ReplayCursor replay=begin();
        if(replay==null) return null;
        replay.advance(root,Long.MAX_VALUE);
        return finish(replay,startedAt);
    }
    Solver.ReplayCursor begin() {
        int size=plan.length();
        if(attempted || size==0 || World.anyInstalled() || !BoundedFinish.safeMods() ||
                !PotionPolicy.mustUse().isEmpty()) return null;
        attempted=true;
        return new Solver.ReplayCursor(size,this::bind,()->matches(size));
    }
    Solver.Result finish(Solver.ReplayCursor replay,long startedAt) {
        int size=plan.length();
        List<Solver.Step> steps=replay.steps;
        if(Solver.lastReplayFailedAt()>=0 || steps.size()!=size) return null;
        Solver.Step last=steps.get(size-1);
        if(!last.endsInVictory() || last.hp!=finalHp() || last.turnAfter!=turn || last.turn!=turn ||
                last.monsterHp==null || last.monsterHp.length!=enemies.length) return null;
        for(int remaining:last.monsterHp) if(remaining>0) return null;
        Solver.Result result=new Solver.Result(steps,true,0,turn,0,0,System.currentTimeMillis()-startedAt,
                reason,0,0,Collections.<String>emptyList(),false,0,0,0,size,0,false);
        result.growthHp=growthHp();
        result.startHp=hp; result.netHpValue=hp-last.hp;
        result.projected=plan.generated; result.planRequested=size;
        result.planVerified=result.lineFinished=result.terminal=true;
        result.pausedSnapshot=result.cutShort=false;
        return result;
    }
}
