package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import java.lang.reflect.Field;
import sts1solver.fast.vanilla.ItemFlags;
import sts1solver.fast.vanilla.ItemIndex;
import sts1solver.fast.vanilla.ItemIndex.Potion;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import sts1solver.fast.vanilla.ItemPool;
import sts1solver.fast.vanilla.Numbers;
import sts1solver.fast.vanilla.State;

/** Called while the root is installed. The detached model retains no
 * reference to the native inventory, directives, or static latches. */
public final class VanillaItemSnapshot {
    private VanillaItemSnapshot() {}

    private static Field field(Class<?> type,String name) {
        try {
            Field f=type.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch(ReflectiveOperationException ex) { throw new IllegalStateException(type.getName()+"."+name,ex); }
    }
    private static boolean flag(AbstractRelic r,String key) throws IllegalAccessException {
        return field(r.getClass(),key).getBoolean(r);
    }

    private static void flags(Numbers s,AbstractRelic r,Relic type) throws IllegalAccessException {
        switch(type) {
            case ANCIENT_TEA_SET: ItemFlags.set(s,ItemFlags.TEA,flag(r,"firstTurn")); break;
            case ART_OF_WAR:
                ItemFlags.set(s,ItemFlags.WAR,flag(r,"gainEnergyNext"));
                ItemFlags.set(s,ItemFlags.WAR_FIRST,flag(r,"firstTurn")); break;
            case CAPTAINS_WHEEL: ItemFlags.set(s,ItemFlags.WHEEL,r.grayscale); break;
            case HORN_CLEAT: ItemFlags.set(s,ItemFlags.CLEAT,r.grayscale); break;
            case CENTENNIAL_PUZZLE: ItemFlags.set(s,ItemFlags.PUZZLE,flag(r,"usedThisCombat")); break;
            case GAMBLING_CHIP: ItemFlags.set(s,ItemFlags.CHIP,flag(r,"activated")); break;
            case LANTERN: ItemFlags.set(s,ItemFlags.LANTERN,flag(r,"firstTurn")); break;
            case NECRONOMICON: ItemFlags.set(s,ItemFlags.NECRO,flag(r,"activated")); break;
            case ORANGE_PELLETS:
                int bits=(flag(r,"ATTACK")?1:0)|(flag(r,"SKILL")?2:0)|(flag(r,"POWER")?4:0);
                if(bits!=0) s.put(ItemFlags.PELLETS,bits);
                else s.remove(ItemFlags.PELLETS);
                break;
            case ORICHALCUM: ItemFlags.set(s,ItemFlags.ORICHALCUM,flag(r,"trigger")); break;
            case POCKETWATCH: ItemFlags.set(s,ItemFlags.WATCH,flag(r,"firstTurn")); break;
            case UNCEASING_TOP:
                ItemFlags.set(s,ItemFlags.TOP,flag(r,"canDraw"));
                ItemFlags.set(s,ItemFlags.TOP_DISABLED,flag(r,"disabledUntilEndOfTurn")); break;
            case HOVERING_KITE: ItemFlags.set(s,ItemFlags.KITE,flag(r,"triggeredThisTurn")); break;
            case RED_SKULL: ItemFlags.set(s,ItemFlags.SKULL,flag(r,"isActive")); break;
            case EMOTION_CHIP:
                ItemFlags.set(s,ItemFlags.EMOTION,field(AbstractRelic.class,"pulse").getBoolean(r)); break;
            case RUNIC_CAPACITOR: ItemFlags.set(s,ItemFlags.CAPACITOR,flag(r,"firstTurn")); break;
            default: break;
        }
    }

    private static ItemPool pool(int slots) {
        int[] policies=new int[slots*ItemPool.COUNT];
        int[] prices=new int[policies.length];
        for(Potion potion:Potion.values()) for(int slot=0;slot<slots;slot++) {
            int i=slot*ItemPool.COUNT+potion.ordinal();
            PotionPolicy.Mode mode=PotionPolicy.modeFor(slot,potion.id);
            policies[i]=mode==PotionPolicy.Mode.DISABLED?-1:mode==PotionPolicy.Mode.FORCE?1:0;
            prices[i]=mode==PotionPolicy.Mode.SMART || potion==Potion.FAIRY_POTION?PotionPolicy.expectedHp(slot,potion.id):0;
        }
        return new ItemPool(PotionHelper.potions.toArray(new String[0]),PotionHelper.POTION_COMMON_CHANCE,
                PotionHelper.POTION_UNCOMMON_CHANCE,policies,prices);
    }

    private static final Field POTENCY=field(AbstractPotion.class,"potency");

    private static void read(AbstractPlayer p,Numbers vars,int[] potency) {
        try {
            for(AbstractRelic item:p.relics) {
                Relic type=ItemIndex.relic(item.relicId);
                if(type==null || !type.className.equals(item.getClass().getName()))
                    throw new IllegalArgumentException("Unrecognized relic "+item.getClass().getName());
                flags(vars,item,type);
                if(type==Relic.DU_VU_DOLL) {
                    int count=0;
                    for(AbstractCard f:p.masterDeck.group) if(f.type==AbstractCard.CardType.CURSE) count++;
                    vars.put(ItemFlags.CURSES,count);
                }
            }
            if(potency.length!=p.potions.size() || p.potionSlots!=p.potions.size())
                throw new IllegalArgumentException("Potion slot count differs from active belt");
            for(int slot=0;slot<p.potions.size();slot++) {
                AbstractPotion item=p.potions.get(slot);
                if(item==null || item.getClass()==PotionSlot.class) continue;
                Potion type=ItemIndex.potion(item.ID);
                if(type==null || !type.className.equals(item.getClass().getName()) ||
                        item.targetRequired!=type.targeted || slot!=item.slot)
                    throw new IllegalArgumentException("Unrecognized potion "+item.getClass().getName()+" at "+slot);
                // The native use() reads the object's initialized potency,
                // which need not equal a fresh getPotency() after relic changes.
                potency[slot]=POTENCY.getInt(item);
            }
        } catch(IllegalAccessException ex) { throw new IllegalStateException("Item state unavailable",ex); }
    }

    public static void capture(State s,AbstractPlayer p) {
        read(p,s.vars,s.potency);
        s.itemPool=pool(s.potions.length);
    }

    /** Hidden state comparison for final replay. No price table or
     * generation pool construction is needed after root capture. */
    public static String mismatch(State s,AbstractPlayer p) {
        Numbers vars=new Numbers();
        int[] potency=new int[s.potency.length];
        read(p,vars,potency);
        for(int i=0;i<potency.length;i++) if(s.potency[i]!=potency[i])
            return "potency["+i+"]="+s.potency[i]+" native="+potency[i];
        for(int i=0;i<vars.n;i++) {
            String key=vars.keys[i];
            if(!s.vars.has(key) || vars.values[i]!=s.vars.get(key))
                return key+"="+(s.vars.has(key)?s.vars.get(key):null)+" native="+vars.values[i];
        }
        for(int i=0;i<s.vars.n;i++) {
            String key=s.vars.keys[i];
            if(key.startsWith("item.") && !vars.has(key)) return key+"="+s.vars.values[i]+" native=null";
        }
        return null;
    }
}
