package sts1solver.search;

import com.megacrit.cardcrawl.potions.*;
import sts1solver.fast.NumericBelt;
import sts1solver.fast.NumericBelt.Kind;
import sts1solver.fast.TurnPlanner.State;
import java.util.List;

/** Import only the physical slots and effects needed by the general search. */
final class BeltSnapshot {
    final NumericBelt belt=new NumericBelt();
    private final String[] ids=new String[NumericBelt.SLOTS];

    static Kind kind(AbstractPotion p) {
        Class<?> type=p.getClass();
        if(type==FirePotion.class) return Kind.FIRE;
        if(type==StrengthPotion.class) return Kind.STRENGTH;
        if(type==DexterityPotion.class) return Kind.DEXTERITY;
        if(type==BlockPotion.class) return Kind.BLOCK;
        if(type==EnergyPotion.class) return Kind.ENERGY;
        if(type==ExplosivePotion.class) return Kind.EXPLOSIVE;
        if(type==FearPotion.class) return Kind.FEAR;
        if(type==FocusPotion.class) return Kind.FOCUS;
        if(type==PoisonPotion.class) return Kind.POISONED;
        if(type==WeakenPotion.class) return Kind.WEAK;
        if(type==SwiftPotion.class) return Kind.SWIFT;
        if(type==SpeedPotion.class) return Kind.SPEED;
        if(type==SteroidPotion.class) return Kind.STEROID;
        return null;
    }
    boolean add(int i,AbstractPotion p) {
        Kind k=kind(p);
        if(i>=ids.length || k==null || !p.canUse() || p.targetRequired!=k.aimed ||
                p.getPotency()<=0) return false;
        ids[i]=p.ID;
        belt.add(i,k,p.getPotency(),PotionPolicy.expectedHp(i,p.ID),
                PotionPolicy.modeFor(i,p.ID)==PotionPolicy.Mode.FORCE);
        return true;
    }
    String mismatch(List<AbstractPotion> current,State state) {
        for(int bits=belt.slots();bits!=0;bits&=bits-1) {
            int i=Integer.numberOfTrailingZeros(bits);
            AbstractPotion p=i<current.size()?current.get(i):null;
            if((state.usedSlots()&(1<<i))!=0) {
                if(!(p instanceof PotionSlot)) return "used-potion-"+i;
            } else if(p==null || !ids[i].equals(p.ID) || kind(p)!=belt.kind(i)
                    || p.getPotency()!=belt.potency(i)) return "potion-"+i;
        }
        return null;
    }
    Action bind(List<AbstractPotion> current,int i,int target,String name) {
        if(i<0 || i>=current.size() || i>=ids.length || ids[i]==null) return null;
        AbstractPotion p=current.get(i);
        if(p==null || !ids[i].equals(p.ID) || kind(p)!=belt.kind(i) || p.targetRequired!=(target>=0)
                || !p.canUse() || !PotionPolicy.allowsUse(i,p.ID) || p.getPotency()!=belt.potency(i)) return null;
        return Action.potion(i,target,p.name+"::"+name,p.ID);
    }
}
