package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.DamageInfo;
import com.megacrit.cardcrawl.cards.red.*;
import com.megacrit.cardcrawl.cards.green.*;
import com.megacrit.cardcrawl.cards.blue.*;
import com.megacrit.cardcrawl.cards.purple.*;
import com.megacrit.cardcrawl.cards.tempCards.*;
import com.megacrit.cardcrawl.cards.status.*;
import com.megacrit.cardcrawl.cards.curses.*;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.AbstractOrb;
import com.megacrit.cardcrawl.orbs.EmptyOrbSlot;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.FirePotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.powers.*;
import com.megacrit.cardcrawl.relics.*;
import com.megacrit.cardcrawl.stances.*;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import sts1solver.drive.Driver;
import sts1solver.mirror.CardPrint;
import sts1solver.mirror.Digest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Rank a nonterminal edge from an installed, picker-free board. Legal
 * actions, terminal checks and materialized children remain native. */
final class BasicEdge {
    private static final Set<Class<?>> CARDS = new HashSet<Class<?>>(Arrays.asList(
            Strike_Red.class, Defend_Red.class, Bash.class, Cleave.class, IronWave.class, Anger.class, PommelStrike.class, ShrugItOff.class, Inflame.class,
            Strike_Green.class, Defend_Green.class, DeadlyPoison.class, Neutralize.class, Backflip.class,
            Strike_Blue.class, Defend_Blue.class, Zap.class, Dualcast.class,
            Strike_Purple.class, Defend_Watcher.class, Eruption.class, Vigilance.class,
            Miracle.class,
            Slimed.class, Wound.class, Dazed.class,
            AscendersBane.class));
    private static final Set<Class<?>> RELICS = new HashSet<Class<?>>(Arrays.asList(
            PureWater.class, BagOfMarbles.class, BurningBlood.class, BagOfPreparation.class,
            Anchor.class, Vajra.class, OddlySmoothStone.class, SnakeRing.class));
    private static final Set<Class<?>> PLAYER = new HashSet<Class<?>>(Arrays.asList(
            StrengthPower.class, DexterityPower.class, FrailPower.class, WeakPower.class,
            VulnerablePower.class, ArtifactPower.class, MetallicizePower.class));
    private static final Set<Class<?>> ENEMY = new HashSet<Class<?>>(Arrays.asList(
            StrengthPower.class, WeakPower.class, VulnerablePower.class, ArtifactPower.class,
            MetallicizePower.class, SplitPower.class, AngerPower.class, RitualPower.class));

    // Match the exact runtime class first, then its native constant. A
    // subclass or an ID copied onto a different card cannot opt in.
    private static final ClassValue<String> NATIVE_ID=new ClassValue<String>() {
        @Override protected String computeValue(Class<?> t) {
            try {
                String id=AbstractPower.class.isAssignableFrom(t)?"POWER_ID":
                        AbstractPotion.class.isAssignableFrom(t)?"POTION_ID":
                        AbstractStance.class.isAssignableFrom(t)?"STANCE_ID":"ID";
                return (String)t.getDeclaredField(id).get(null);
            } catch(ReflectiveOperationException | RuntimeException ignored) { return ""; }
        }
    };
    private static boolean matches(Object item,String id) {
        return id!=null && !id.isEmpty() && id.equals(NATIVE_ID.get(item.getClass()));
    }
    // Even apparently normal damage overrides can change intent, phase or
    // queued actions. Check dispatch, never a monster or encounter ID.
    private static final ClassValue<Boolean> BASE_DAMAGE=new ClassValue<Boolean>() {
        @Override protected Boolean computeValue(Class<?> t) {
            try {
                return t.getMethod("damage",DamageInfo.class).getDeclaringClass()==AbstractMonster.class;
            } catch(ReflectiveOperationException | RuntimeException ignored) { return false; }
        }
    };
    private static boolean plain(AbstractCard c) {
        return CARDS.contains(c.getClass()) && matches(c,c.cardID) && !c.retain &&
                (!c.selfRetain || c.getClass()==Miracle.class) && !c.isInAutoplay &&
                !c.shuffleBackIntoDrawPile && !c.returnToHand && !c.purgeOnUse &&
                !c.exhaustOnUseOnce && !c.dontTriggerOnUseCard;
    }
    int block,energy,damage;
    String digest;
    private boolean enrage;
    static BasicEdge inspect() {
        AbstractPlayer p=AbstractDungeon.player;
        GameActionManager g=AbstractDungeon.actionManager;
        if(!Driver.settled() || g.turnHasEnded || g.usingCard || p.cardInUse!=null ||
                !g.cardQueue.isEmpty() || !g.monsterQueue.isEmpty() || !g.actions.isEmpty() ||
                !p.limbo.isEmpty() || p.currentBlock<0 || p.currentBlock>999 ||
                EnergyPanel.totalCount<0 || EnergyPanel.totalCount>10) return null;
        Class<?> stance=p.stance.getClass();
        if((stance!=WrathStance.class && stance!=NeutralStance.class && stance!=CalmStance.class)
                || !matches(p.stance,p.stance.ID)) return null;
        for(AbstractPower power:p.powers)
            if(!PLAYER.contains(power.getClass()) || !matches(power,power.ID) || power.owner!=p ||
                    power.amount < -999 || power.amount > 999) return null;
        for(AbstractRelic relic:p.relics)
            if(!(RELICS.contains(relic.getClass()) || PassiveInventory.outsideCombat(relic))
                    || !matches(relic,relic.relicId)) return null;
        // Manual potions remain legal according to the existing slot policy.
        // No automatic bottle or generator is allowed, even when disabled.
        for(AbstractPotion b:p.potions) {
            if(b.getClass()==PotionSlot.class) continue;
            if(!(b.getClass()==FirePotion.class || PassiveInventory.noPicker(b)) || !matches(b,b.ID))
                return null;
        }
        for(AbstractOrb orb:p.orbs) if(orb.getClass()!=EmptyOrbSlot.class) return null;
        BasicEdge edge=new BasicEdge();
        for(AbstractMonster enemy:AbstractDungeon.getMonsters().monsters) {
            if(enemy.isEscaping || enemy.isDying || enemy.currentHealth<=0 || enemy.halfDead)
                return null;
            for(AbstractPower power:enemy.powers) {
                if(!ENEMY.contains(power.getClass()) || !matches(power,power.ID) || power.owner!=enemy)
                    return null;
                if(power.getClass()==AngerPower.class) edge.enrage=true;
            }
        }
        for(AbstractCard c:p.drawPile.group) if(!plain(c)) return null;
        for(AbstractCard c:p.discardPile.group) if(!plain(c)) return null;
        for(AbstractCard c:p.exhaustPile.group) if(!plain(c)) return null;
        for(AbstractCard c:p.hand.group)
            if(!plain(c) || c.freeToPlayOnce || c.costForTurn!=c.cost || c.ignoreEnergyOnUse) return null;
        return edge;
    }

    boolean project(Action a) {
        if(!a.isCard()) return false;
        AbstractPlayer p=AbstractDungeon.player;
        AbstractCard c=p.hand.group.get(a.handIndex);
        if(!a.cardId.equals(c.cardID) || c.cost!=(c.getClass()==Miracle.class?0:1) ||
                c.cost>EnergyPanel.totalCount || (a.targetIndex>=0)!=c.cardID.startsWith("Strike_") ||
                enrage && c.type==AbstractCard.CardType.SKILL ||
                a.cardPrint==null || a.cardPrint.isEmpty() || !CardPrint.matches(c,a.cardPrint)) return false;
        block=p.currentBlock;
        energy=EnergyPanel.totalCount-c.cost;
        damage=0;
        int postHp=0;
        // These are the native, pure numeric hooks in their installed order.
        // Never assume Strength precedes Weak or Dexterity precedes Frail.
        if(a.cardId.startsWith("Strike_")) {
            if(c.exhaust || c.damageTypeForTurn!=DamageInfo.DamageType.NORMAL ||
                    c.type!=AbstractCard.CardType.ATTACK || c.baseDamage!=(c.upgraded?9:6)) return false;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(a.targetIndex);
            if(m.currentBlock!=0 || !BASE_DAMAGE.get(m.getClass())) return false;
            float hit=c.baseDamage;
            for(AbstractPower power:p.powers) hit=power.atDamageGive(hit,c.damageTypeForTurn,c);
            hit=p.stance.atDamageGive(hit,c.damageTypeForTurn,c);
            for(AbstractPower power:m.powers) hit=power.atDamageReceive(hit,c.damageTypeForTurn,c);
            damage=Math.max(0,(int)hit);
            postHp=m.currentHealth-damage;
            if(postHp<=0) return false;
        } else if(a.cardId.startsWith("Defend_")) {
            if(c.exhaust || c.type!=AbstractCard.CardType.SKILL || c.baseBlock!=(c.upgraded?8:5))
                return false;
            float shield=c.baseBlock;
            for(AbstractPower power:p.powers) shield=power.modifyBlock(shield,c);
            block+=Math.max(0,(int)shield);
            if(block>999) return false;
        } else if(c.exhaust && c.getClass()==Miracle.class && c.type==AbstractCard.CardType.SKILL) {
            energy+=c.upgraded?2:1;
        } else if(!c.exhaust || c.getClass()!=Slimed.class || c.type!=AbstractCard.CardType.STATUS)
            return false;
        digest=Digest.afterBasicPlay(a.handIndex,a.targetIndex,postHp,block,energy);
        return !digest.contains("unreadable");
    }
}
