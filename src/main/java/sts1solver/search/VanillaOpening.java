package sts1solver.search;

import com.megacrit.cardcrawl.actions.AbstractGameAction;
import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.actions.animations.TalkAction;
import com.megacrit.cardcrawl.actions.animations.VFXAction;
import com.megacrit.cardcrawl.actions.common.*;
import com.megacrit.cardcrawl.actions.defect.IncreaseMaxOrbAction;
import com.megacrit.cardcrawl.actions.unique.GamblingChipAction;
import com.megacrit.cardcrawl.actions.utility.ChooseOneColorless;
import com.megacrit.cardcrawl.actions.utility.SFXAction;
import com.megacrit.cardcrawl.actions.utility.WaitAction;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.DamageInfo;
import com.megacrit.cardcrawl.cards.status.Wound;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.relics.CultistMask;
import com.megacrit.cardcrawl.relics.MarkOfPain;
import com.megacrit.cardcrawl.relics.MercuryHourglass;
import com.megacrit.cardcrawl.relics.RedSkull;
import com.megacrit.cardcrawl.vfx.combat.OrbFlareEffect;
import java.util.ArrayList;
import java.util.List;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.Opening;
import sts1solver.fast.vanilla.Opening.Kind;
import sts1solver.fast.vanilla.Opening.Pending;
import sts1solver.reflect.Reflect;

/** A picker before the first playable card. The captured remainder is
 * interpreted numerically, never drained speculatively in the game. */
public final class VanillaOpening {
    private VanillaOpening() {}

    public static boolean ready() {
        if(!AbstractDungeon.isScreenUp) return false;
        GameActionManager a=AbstractDungeon.actionManager;
        AbstractPlayer p=AbstractDungeon.player;
        if(a==null || p==null || a.currentAction==null || a.currentAction.isDone
                || a.turnHasEnded || a.usingCard || !a.monsterQueue.isEmpty() || !a.cardQueue.isEmpty()
                || !a.preTurnActions.isEmpty() || p.isEndingTurn || p.endTurnQueued || p.cardInUse!=null
                || !p.limbo.isEmpty()) return false;
        Class<?> type=a.currentAction.getClass();
        if(type==GamblingChipAction.class)
            return Driver.selectionKind()==Driver.SelectionKind.HAND
                    && AbstractDungeon.handCardSelectScreen.canPickZero
                    && AbstractDungeon.handCardSelectScreen.selectedCards.isEmpty();
        return type==ChooseOneColorless.class && GameActionManager.turn==1
                && a.currentAction.amount==1 && p.hasRelic("Toolbox")
                && Driver.selectionKind()==Driver.SelectionKind.REWARD
                && AbstractDungeon.cardRewardScreen.discoveryCard==null;
    }

    private static IllegalArgumentException unsupported(AbstractGameAction a) {
        return new IllegalArgumentException("开场选牌后的动作 "+(a==null?"null":a.getClass().getName()));
    }
    private static boolean hourglass(DamageAllEnemiesAction action) {
        if(!AbstractDungeon.player.hasRelic(MercuryHourglass.ID) || action.source!=null ||
                action.damageType!=DamageInfo.DamageType.THORNS ||
                action.attackEffect!=AbstractGameAction.AttackEffect.BLUNT_LIGHT ||
                action.damage==null || action.damage.length!=AbstractDungeon.getMonsters().monsters.size())
            return false;
        for(int damage:action.damage) if(damage!=3) return false;
        return true;
    }
    static Opening capture(VanillaSnapshot reader) {
        if(!ready()) throw new IllegalArgumentException("未结算的选牌界面 "+AbstractDungeon.screen);
        GameActionManager a=AbstractDungeon.actionManager;
        boolean chip=a.currentAction.getClass()==GamblingChipAction.class;
        if(chip && Driver.readyChip()) return Opening.CHIP;
        int[] offers=new int[chip?0:3];
        if(!chip) {
            List<AbstractCard> cards=Driver.selectionCandidates();
            if(cards==null || cards.size()!=3) throw new IllegalArgumentException("工具箱选项不完整");
            for(int i=0;i<offers.length;i++) offers[i]=reader.add(cards.get(i));
        }
        List<Pending> actions=new ArrayList<>();
        for(AbstractGameAction step:a.actions) {
            if(step==null || step.isDone) throw unsupported(step);
            Class<?> type=step.getClass();
            if(type==WaitAction.class || type==EnableEndTurnButtonAction.class ||
                    type==RelicAboveCreatureAction.class) continue;
            if(type==SFXAction.class && AbstractDungeon.player.hasRelic(CultistMask.ID) &&
                    "VO_CULTIST_1A".equals(Reflect.get(type,"key",step))) continue;
            if(type==TalkAction.class && AbstractDungeon.player.hasRelic(CultistMask.ID) &&
                    Boolean.TRUE.equals(Reflect.get(type,"player",step))) continue;
            if(type==VFXAction.class) {
                // Plasma's animation is cosmetic. The actual gain remains
                // a separate action behind it. Reject other effects here.
                Object effect=Reflect.get(type,"effect",step);
                if(effect==null || effect.getClass()!=OrbFlareEffect.class) throw unsupported(step);
                continue;
            }
            int n=step.amount;
            if(type==DrawCardAction.class && n>0 && Reflect.get(type,"followUpAction",step)==null)
                actions.add(new Pending(Kind.DRAW,-1,n,null));
            else if(type==GainBlockAction.class && step.target==AbstractDungeon.player)
                actions.add(new Pending(Kind.BLOCK,-1,n,null));
            else if(type==GainEnergyAction.class) {
                // This action sets AbstractGameAction.amount to zero.
                Object energy=Reflect.get(type,"energyGain",step);
                if(!(energy instanceof Integer) || (Integer)energy<=0) throw unsupported(step);
                actions.add(new Pending(Kind.ENERGY,-1,(Integer)energy,null));
            } else if(type==IncreaseMaxOrbAction.class && n>0)
                actions.add(new Pending(Kind.ORB_SLOTS,-1,n,null));
            else if(type==DamageAllEnemiesAction.class && hourglass((DamageAllEnemiesAction)step))
                actions.add(new Pending(Kind.HOURGLASS,-1,3,null));
            else if(type.getEnclosingClass()==RedSkull.class && type.getName().equals(RedSkull.class.getName()+"$1")
                    && AbstractDungeon.player.hasRelic(RedSkull.ID)
                    && Reflect.get(type,"this$0",step)==AbstractDungeon.player.getRelic(RedSkull.ID)) {
                // This anonymous action reads isBloodied only when it runs.
                AbstractPlayer p=AbstractDungeon.player;
                actions.add(new Pending(Kind.RED_SKULL,p.currentHealth,p.isBloodied?1:0,null));
            } else if(type==MakeTempCardInDrawPileAction.class && n==2 &&
                    AbstractDungeon.player.hasRelic(MarkOfPain.ID)) {
                Object card=Reflect.get(type,"cardToMake",step);
                if(card==null || card.getClass()!=Wound.class ||
                        !Boolean.TRUE.equals(Reflect.get(type,"randomSpot",step)) ||
                        !Boolean.FALSE.equals(Reflect.get(type,"toBottom",step))) throw unsupported(step);
                actions.add(new Pending(Kind.WOUNDS,-1,n,null));
            } else if(type==UpgradeRandomCardAction.class)
                actions.add(new Pending(Kind.UPGRADE,-1,1,null));
            else if(type==GamblingChipAction.class && !chip) {
                chip=true;
                actions.add(new Pending(Kind.CHIP,-1,0,null));
            } else if(type==MakeTempCardInHandAction.class && n>0) {
                AbstractCard card=(AbstractCard)Reflect.get(type,"c",step);
                int serial=reader.add(card);
                if(Boolean.TRUE.equals(Reflect.get(type,"sameUUID",step))) serial=-serial;
                actions.add(new Pending(Kind.CARD,serial,n,null));
            } else if(type==ApplyPowerAction.class) {
                AbstractPower power=(AbstractPower)Reflect.get(type,"powerToApply",step);
                if(power==null || !power.getClass().getName().startsWith("com.megacrit.cardcrawl.powers."))
                    throw unsupported(step);
                int target=-1;
                if(step.target!=AbstractDungeon.player) {
                    target=AbstractDungeon.getMonsters().monsters.indexOf(step.target);
                    if(target<0) throw unsupported(step);
                }
                actions.add(new Pending(Kind.POWER,target,power.amount,power.ID));
            } else throw unsupported(step);
        }
        return new Opening(offers,actions.toArray(new Pending[0]));
    }
}
