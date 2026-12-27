package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.*;
import sts1solver.mirror.CardPrint;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/** Development-only step-by-step oracle. Runs in a new headless JVM. */
public final class VanillaCheck {
    public static State capture() { return VanillaSnapshot.capture(); }
    public static String mismatch(State expected) { return VanillaCompare.mismatch(expected); }
    private static List<AbstractCard> cards(List<AbstractCard> offer,int[] indices) {
        List<AbstractCard> cards=new ArrayList<>();
        for(int index:indices) cards.add(offer.get(index));
        return cards;
    }
    public static Action action(Move m) {
        AbstractPlayer p=AbstractDungeon.player;
        AbstractMonster monster=m.target<0?null:AbstractDungeon.getMonsters().monsters.get(m.target);
        String name=monster==null?"":monster.name;
        if(m.kind==Move.DRINK) {
            AbstractPotion potion=p.potions.get(m.slot);
            return Action.potion(m.slot,m.target,potion.name+"::"+name,potion.ID);
        }
        if(m.kind==Move.END) return Action.endTurn();
        AbstractCard f=p.hand.group.get(m.slot);
        return Action.boundCard(m.slot,m.target,Driver.energyFor(f,p),f.name,name,f.cardID,Legal.uuidOf(f),CardPrint.of(f));
    }
    public static Combat run(State expected,Move move) {
        Combat c=new Combat(expected);
        c.step(move,true);
        boolean enter=!Driver.isInstalled();
        if(enter) Driver.begin();
        try {
            if(move.kind!=Move.SELECT) Legal.applyOrRefuse(action(move));
            for(Choices.Window w:c.choices.windows()) {
                Driver.SelectionKind kind=Driver.settleForReplay(12);
                List<AbstractCard> offered=Driver.selectionCandidates();
                if(!kind.name().equals(w.screen) || offered==null || offered.size()!=w.ids.length)
                    throw new AssertionError("Expected "+w.screen+" "+Arrays.toString(w.ids)+" actual "+
                            kind+" "+(offered==null?null:Driver.namesOf(offered)));
                for(int i=0;i<w.ids.length;i++) if(!w.ids[i].equals(offered.get(i).cardID) ||
                        w.upgrades[i]!=offered.get(i).timesUpgraded)
                    throw new AssertionError("Offer "+Arrays.toString(w.ids)+" actual "+Driver.namesOf(offered)+
                            " at "+i+" upgrades="+w.upgrades[i]+" native="+offered.get(i).timesUpgraded);
                if(!Driver.resolveSelection(cards(offered,w.picked),cards(offered,w.moved)))
                    throw new AssertionError("Cannot answer "+kind+" "+Driver.lastSelectionFailure());
            }
            if(Driver.settleForReplay(12)!=Driver.SelectionKind.NONE)
                throw new AssertionError("Unexpected screen "+Driver.selectionState());
        } finally { if(enter) Driver.end(); }
        return c;
    }
    public static void requireStep(State expected,Move move) {
        run(expected,move);
        String error=mismatch(expected);
        if(error!=null) throw new AssertionError(move+" "+error);
    }
    public static void run() {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=73405L;
        spec.deck=new String[]{"Strike_R","Strike_R","Defend_R","Defend_R","Bash"};
        spec.relics=new String[0];
        ExecutionCheck.room(spec);
        State s=capture();
        Log.info("VANILLA root "+s+" classPool="+s.classPool.length+" colorless="+s.colorlessPool.length);
        String diff=mismatch(s);
        if(diff!=null) throw new AssertionError(diff);
        requireStep(s,Move.END_TURN);
        Log.info("VANILLA turn "+s);
    }
}
