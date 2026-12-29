package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.monsters.exordium.Sentry;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.FirePotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import java.util.Arrays;
import sts1solver.fast.vanilla.CardIndex;
import sts1solver.fast.vanilla.Face;
import sts1solver.fast.vanilla.State;

/**
 * Only for comparing replay steps. Cache keys, root drift checks and search
 * dominance remain order-sensitive. DiscardAtEndOfTurnAction shuffles the
 * trigger list with Collections.shuffle(List), outside the game's RNG streams.
 */
public final class ReplayEquivalence {
    private ReplayEquivalence() {}

    // Exhume offers the exhaust pile in pile order. Check the complete
    // locked route, including generated cards and automatic plays.
    static boolean canCompareFadeBatches(State root,State end) {
        if(end.playedCards.n<root.playedCards.n) return false;
        for(int i=root.playedCards.n;i<end.playedCards.n;i++)
            if(end.card(end.playedCards.a[i]).kind==CardIndex.EXHUME) return false;
        return true;
    }

    static int[] batches(State s) {
        if(s.exhaust.n<2) return null;
        int[] times=null;
        int last=0;
        for(int i=0;i<s.exhaust.n;i++) {
            Face f=s.card(s.exhaust.a[i]);
            int t=f.ethereal && passiveFade(f.id)?f.fadedAt:0;
            if(t>0 && t==last) {
                if(times==null) times=new int[s.exhaust.n];
                times[i-1]=times[i]=t;
            }
            last=t;
        }
        return times;
    }
    // Ghostly Armor has no card-specific effect when it fades. Its
    // upgraded form stays Ethereal. Digest includes the upgrade suffix,
    // which must survive the multiset comparison exactly.
    private static boolean passiveFade(String token) {
        return "Dazed".equals(token) || "Void".equals(token) ||
                "AscendersBane".equals(token) || "Clumsy".equals(token) ||
                "Ghostly Armor".equals(token) || "Ghostly Armor+".equals(token);
    }

    public static boolean sameStep(Solver.Step step,String expected,String actual) {
        if(expected.equals(actual)) return true;
        if(step.fadedBatches==null) return sameStep(expected,actual);
        return BoundedFinish.safeMods() && !Settings.isTrial && !Settings.isDailyRun && !Settings.isEndless
                && sameBatches(expected,actual,step.fadedBatches);
    }

    // Compare only the marked runs, retaining every other byte of the
    // digest. Sorting these temporary token arrays never changes a pile.
    static boolean sameBatches(String a,String b,int[] batches) {
        if(a.length()!=b.length() || batches==null) return false;
        int i=a.indexOf(" E=");
        if(i<0 || i!=b.indexOf(" E=") || !a.regionMatches(0,b,0,i+3)) return false;
        int end=a.indexOf('|',i+3);
        if(end<0 || end!=b.indexOf('|',i+3) || !a.regionMatches(end,b,end,a.length()-end)) return false;
        String[] x=a.substring(i+3,end).split(",",-1),y=b.substring(i+3,end).split(",",-1);
        if(x.length!=batches.length || y.length!=x.length) return false;
        for(int start=0;start<x.length;) {
            if(batches[start]<=0) {
                if(!x[start].equals(y[start])) return false;
                start++; continue;
            }
            int stop=start;
            while(stop<x.length && batches[stop]==batches[start]) {
                if(!passiveFade(x[stop]) || !passiveFade(y[stop])) return false;
                stop++;
            }
            Arrays.sort(x,start,stop);
            Arrays.sort(y,start,stop);
            start=stop;
        }
        return Arrays.equals(x,y);
    }

    public static boolean sameStep(String a,String b) {
        if(a.equals(b)) return true;
        if(!inertPermutation(a,b)) return false;
        try {
            if(!BoundedFinish.safeMods() || Settings.isTrial || Settings.isDailyRun || Settings.isEndless)
                return false;
            AbstractPlayer p=AbstractDungeon.player;
            if(p==null || !p.limbo.isEmpty() || p.cardInUse!=null) return false;
            if(AbstractDungeon.getMonsters().monsters.isEmpty()) return false;
            for(AbstractMonster enemy:AbstractDungeon.getMonsters().monsters)
                if(enemy.getClass()!=Sentry.class) return false;
            for(AbstractRelic r:p.relics)
                if(!NativeTactics.passiveRelic(r.relicId) && !PassiveInventory.outsideCombat(r)) return false;
            for(AbstractPower power:p.powers) if(!NativeTactics.passivePower(power.ID)) return false;
            for(int i=0;i<p.potions.size();i++) {
                AbstractPotion pot=p.potions.get(i);
                if(pot!=null && !(pot instanceof PotionSlot) && pot.getClass()!=FirePotion.class
                        && !PassiveInventory.disabled(i,pot)) return false;
            }
            // No card capable of recovering or randomly sampling the exhaust pile.
            for(CardGroup pile:new CardGroup[]{p.hand,p.drawPile,p.discardPile,p.exhaustPile,p.masterDeck})
                for(AbstractCard card:pile.group)
                    if(NativeTactics.kind(card.cardID)==0) return false;
            return true;
        } catch(RuntimeException | LinkageError unknown) {
            return false;
        }
    }

    static boolean inertPermutation(String a,String b) {
        if(a.length()!=b.length()) return false;
        int i=a.indexOf(" E=");
        if(i<0 || b.indexOf(" E=")!=i || !a.regionMatches(0,b,0,i+3)) return false;
        int end=a.indexOf('|',i+3);
        if(end<0 || b.indexOf('|',i+3)!=end || !a.regionMatches(end,b,end,a.length()-end)) return false;
        int count=onlyBaneAndDazed(a.substring(i+3,end));
        return count>0 && count==onlyBaneAndDazed(b.substring(i+3,end));
    }
    private static int onlyBaneAndDazed(String exhaust) {
        int banes=0,dazed=0;
        for(String id:exhaust.split(",",-1)) {
            if("Dazed".equals(id)) dazed++;
            else if("AscendersBane".equals(id)) banes++;
            else return -1;
        }
        return banes==1?dazed:-1;
    }
}
