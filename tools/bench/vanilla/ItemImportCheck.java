package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.helpers.RelicLibrary;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.potions.FirePotion;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.relics.Orichalcum;
import com.megacrit.cardcrawl.relics.SacredBark;
import java.util.ArrayList;
import sts1solver.fast.vanilla.ItemIndex.Potion;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import sts1solver.fast.vanilla.ItemFlags;
import sts1solver.fast.vanilla.State;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/** Exercise the installed-state adapter against the physical native objects. */
public final class ItemImportCheck {
    private ItemImportCheck() {}

    private static State capture(AbstractPlayer player) {
        State s=new State();
        s.belt(player.potionSlots);
        for(AbstractRelic r:player.relics) s.counter(r.relicId,r.counter);
        for(AbstractPotion p:player.potions) if(!(p instanceof PotionSlot)) s.potions[p.slot]=p.ID;
        VanillaItemSnapshot.capture(s,player);
        return s;
    }
    private static void reject(AbstractPlayer player) {
        try { capture(player); }
        catch(IllegalArgumentException expected) { return; }
        throw new AssertionError("Accepted a non-stock subclass");
    }

    public static void run() throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=37087L;
        spec.relics=new String[0];
        AbstractPlayer player=Synthetic.build(spec,new Synthetic.SyntheticStep());
        int imports=0;
        ArrayList<String> old=PotionHelper.potions;
        AbstractPotion previous=player.potions.get(0);
        try {
            PotionHelper.potions=new ArrayList<>();
            PotionHelper.initialize(player.chosenClass);
            for(Relic type:Relic.values()) {
                AbstractRelic r=type.registered()?RelicLibrary.getRelic(type.id).makeCopy():
                        (AbstractRelic)Class.forName(type.className).getConstructor().newInstance();
                player.relics.add(r);
                State state=capture(player);
                if(!state.relic(type.id) || state.counter(type.id)!=r.counter)
                    throw new AssertionError("Relic import "+type);
                if(type==Relic.NECRONOMICON) {
                    r.atTurnStart();
                    State ready=capture(player);
                    if(VanillaItemSnapshot.mismatch(ready,player)!=null) throw new AssertionError("ready mismatch");
                    ready.vars.remove(ItemFlags.NECRO);
                    if(VanillaItemSnapshot.mismatch(ready,player)==null) throw new AssertionError("missed latch drift");
                }
                imports++;
                player.relics.clear();
            }
            player.relics.add(new Orichalcum(){});
            reject(player);
            player.relics.clear();
            AbstractPotion mod=new FirePotion(){};
            mod.slot=0;
            player.potions.set(0,mod);
            reject(player);
            for(boolean bark:new boolean[]{false,true}) {
                if(bark) player.relics.add(new SacredBark());
                for(Potion type:Potion.values()) {
                    AbstractPotion p=PotionHelper.getPotion(type.id);
                    p.slot=0;
                    player.potions.set(0,p);
                    State state=capture(player);
                    if(state.potency[0]!=type.potency(player.potionSlots,bark) ||
                            !type.id.equals(state.potions[0]) || state.itemPool.size()!=PotionHelper.potions.size())
                        throw new AssertionError("Potion import "+type+" bark="+bark);
                    state.potency[0]++;
                    if(VanillaItemSnapshot.mismatch(state,player)==null)
                        throw new AssertionError("missed potency drift "+type);
                    imports++;
                }
            }
        } finally {
            player.potions.set(0,previous);
            player.relics.clear();
            PotionHelper.potions=old;
        }
        Log.info("ITEM IMPORT objects="+imports+" rejectedSubclasses=2");
    }
}
