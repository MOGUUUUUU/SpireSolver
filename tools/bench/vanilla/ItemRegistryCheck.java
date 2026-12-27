package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.characters.AbstractPlayer.PlayerClass;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.helpers.RelicLibrary;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.random.Random;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.relics.SacredBark;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import sts1solver.fast.CombatRng;
import sts1solver.fast.vanilla.ItemIndex;
import sts1solver.fast.vanilla.ItemIndex.Potion;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import sts1solver.fast.vanilla.ItemIndex.Scope;
import sts1solver.fast.vanilla.ItemPool;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;

/** Private headless fixture. The comparisons use the actual library and
 * potion functions, including rejected random candidates on every call. */
public final class ItemRegistryCheck {
    private static void check(boolean ok,String issue) {
        if(!ok) throw new AssertionError(issue);
    }

    private static HashSet<String> registeredRelics() throws ReflectiveOperationException {
        HashSet<String> ids=new HashSet<>();
        for(String name:new String[]{"sharedRelics","redRelics","greenRelics","blueRelics","purpleRelics"}) {
            Field field=RelicLibrary.class.getDeclaredField(name);
            field.setAccessible(true);
            Map<?,?> library=(Map<?,?>)field.get(null);
            for(Object key:library.keySet()) ids.add((String)key);
        }
        return ids;
    }

    // Any new callback on an item classified as outside normal play needs
    // a manual review. Compare declared stock methods, including helper
    // methods, so a renamed or added hook cannot be silently skipped.
    private static boolean reviewed(Relic item,String method) {
        switch(method) {
            case "makeCopy": case "getUpdatedDescription": case "playLandingSFX":
            case "canSpawn": case "setCounter": case "setDescription": case "setDescriptionAfterLoading":
            case "updateDescription": case "update": case "getCard":
            case "onEquip": case "onUnequip": case "onEnterRoom": case "justEnteredRoom":
            case "onChestOpen": case "onChestOpenAfter": case "onEnterRestRoom":
            case "addCampfireOption": case "canUseCampfireOption": case "changeNumberOfCardsInReward":
            case "changeRareCardRewardChance": case "giveCards": case "deleteCards": case "removeStrikeTip":
                return true;
            case "onSpendGold": return item==MAW_BANK;
            case "onPreviewObtainCard": case "onObtainCard":
                return item==FROZEN_EGG2 || item==TOXIC_EGG2 || item==MOLTEN_EGG2;
            case "atBattleStart": return item.scope==Scope.OPENING || item==CULTIST_MASK;
            case "atPreBattle": case "atBattleStartPreDraw": return item.scope==Scope.OPENING;
            case "beforeEnergyPrep": return item==SLAVERS_COLLAR;
            case "atTurnStart":
                return item==ANCIENT_TEA_SET || item==LANTERN || item==RUNIC_CAPACITOR ||
                        item==RING_OF_THE_SERPENT;
            case "onTrigger": case "onBloodied": case "onNotBloodied": return item==MEAT_ON_THE_BONE;
            case "onVictory":
                return item==FACE_OF_CLERIC || item==BLACK_BLOOD || item==BURNING_BLOOD ||
                        item==BLACK_STAR || item==SLAVERS_COLLAR;
            default: return false;
        }
    }

    public static void run() throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=37084L;
        spec.relics=new String[0];
        AbstractPlayer player=Synthetic.build(spec,new Synthetic.SyntheticStep());
        int registered=0,rolls=0,calls=0,reviewed=0,methods=0;
        HashSet<String> remaining=registeredRelics();
        for(Relic type:Relic.values()) {
            AbstractRelic relic;
            if(type.registered()) {
                registered++;
                check(remaining.remove(type.id),"Not registered "+type);
                relic=RelicLibrary.getRelic(type.id);
            } else relic=(AbstractRelic)Class.forName(type.className).getConstructor().newInstance();
            check(type.id.equals(relic.relicId) && type.className.equals(relic.getClass().getName())
                    && ItemIndex.relic(relic.relicId)==type,"Relic mismatch "+type);
            if(type.scope!=Scope.ACTIVE) {
                if(type.registered()) reviewed++;
                for(Method method:relic.getClass().getDeclaredMethods()) if(!method.isSynthetic()) {
                    check(reviewed(type,method.getName()),"Unreviewed stock callback "+type+"."+method.getName());
                    methods++;
                }
            }
        }
        check(reviewed==96,"Recheck non-active inventory "+reviewed);
        check(remaining.isEmpty(),"Missing native relics "+remaining);
        check(registered==178 && Relic.values().length==180,"Relic count "+registered);
        ArrayList<String> all=PotionHelper.getPotions(null,true);
        check(all.size()==42 && new HashSet<>(all).size()==42 && Potion.values().length==42,"Potion count");
        Random saved=AbstractDungeon.potionRng;
        ArrayList<String> old=PotionHelper.potions;
        try {
            for(boolean bark:new boolean[]{false,true}) {
                player.relics.clear();
                if(bark) player.relics.add(new SacredBark());
                for(int i=0;i<all.size();i++) {
                    String id=all.get(i);
                    Potion type=ItemIndex.potion(id);
                    AbstractPotion p=PotionHelper.getPotion(id);
                    check(type!=null && type.ordinal()==i && type.className.equals(p.getClass().getName())
                            && type.targeted==p.targetRequired && type.rarity.name().equals(p.rarity.name())
                            && type.potency(player.potionSlots,bark)==p.getPotency(),"Potion mismatch "+id+"/"+bark);
                }
            }
            player.relics.clear();
            PlayerClass[] heroes={PlayerClass.IRONCLAD,PlayerClass.THE_SILENT,PlayerClass.DEFECT,PlayerClass.WATCHER};
            PotionHelper.potions=new ArrayList<>();
            for(int h=0;h<heroes.length;h++) {
                PotionHelper.initialize(heroes[h]);
                ItemPool pool=ItemPool.standard(h,player.potionSlots);
                check(pool.size()==PotionHelper.potions.size(),"Pool size "+heroes[h]);
                for(int i=0;i<pool.size();i++) check(pool.get(i).id.equals(PotionHelper.potions.get(i)),
                        "Pool order "+heroes[h]+" at "+i);
                Random nativeRng=AbstractDungeon.potionRng=new Random(92L+h);
                CombatRng sim=new CombatRng(nativeRng.random.getState(0),nativeRng.random.getState(1),nativeRng.counter);
                for(int step=0;step<128;step++) {
                    CombatRng sibling=sim.copy();
                    Potion got=pool.generate(sim);
                    AbstractPotion expected=AbstractDungeon.returnRandomPotion(true);
                    check(got.id.equals(expected.ID) && got!=Potion.FRUIT_JUICE && pool.generate(sibling)==got
                            && sibling.counter()==sim.counter() && sibling.first()==sim.first() && sibling.second()==sim.second()
                            && sim.counter()==nativeRng.counter && nativeRng.random.getState(0)==sim.first()
                            && nativeRng.random.getState(1)==sim.second(),"Random potion "+heroes[h]+" step="+step);
                    rolls++;
                }
                calls+=sim.counter();
            }
        } finally {
            player.relics.clear();
            PotionHelper.potions=old;
            AbstractDungeon.potionRng=saved;
        }
        Log.info("ITEM REGISTRY registered="+registered+" extra=2 potions="+all.size()+
                " bark=checked generated="+rolls+" rngCalls="+calls+
                " nonActive="+reviewed+"+2 reviewedMethods="+methods);
    }
}
