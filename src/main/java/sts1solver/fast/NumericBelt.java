package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Slot-aware drinks for the general planner. Move token zero is reserved
 * for the older one-bottle specializations. No game references or callbacks.
 * A mask also identifies the sum of the prices of all SMART drinks.
 */
public final class NumericBelt {
    public static final int SLOTS=9, MASK=(1<<SLOTS)-1;
    public enum Kind {
        FIRE(true), FEAR(true), WEAK(true), POISONED(true),
        BLOCK(false), STRENGTH(false), DEXTERITY(false), ENERGY(false),
        EXPLOSIVE(false), FOCUS(false), SWIFT(false), STEROID(false), SPEED(false);
        public final boolean aimed;
        Kind(boolean aimed) { this.aimed=aimed; }
    }
    private final Kind[] types=new Kind[SLOTS];
    private final int[] values=new int[SLOTS], cost=new int[1<<SLOTS];
    private int allowed,required;
    public void add(int slot,Kind kind,int potency,int price,boolean forced) {
        if(slot<0 || slot>=SLOTS || kind==null || potency<=0 || potency>100 || price<0 ||
                price>100000 || types[slot]!=null) throw new IllegalArgumentException("Invalid potion");
        int bit=1<<slot;
        types[slot]=kind;
        values[slot]=potency;
        allowed|=bit;
        if(forced) required|=bit;
        else for(int i=bit;i<cost.length;i++) if((i&bit)!=0) cost[i]+=price;
    }
    public Kind kind(int slot) { return types[slot]; }
    public int potency(int slot) { return values[slot]; }
    public boolean required(int slot) { return (required&(1<<slot))!=0; }
    public boolean satisfied(int mask) { return (required&mask)==required; }
    public int price(int mask) { return cost[mask&MASK]; }
    public int slots() { return allowed; }

    int moves(State s,int enemies,int[] out) {
        int count=0;
        for(int bits=allowed & ~s.drinks;bits!=0;bits&=bits-1) {
            int i=Integer.numberOfTrailingZeros(bits);
            if(!types[i].aimed) out[count++]=code(POTION,i+1,-1,-1,0);
            else for(int j=0;j<enemies;j++) if(s.enemy(j)>0) out[count++]=code(POTION,i+1,j,-1,0);
        }
        return count;
    }

    boolean drink(CombatKernel core,State from,State s,int move) {
        int i=token(move)-1, target=target(move);
        if(i<0 || i>=SLOTS || types[i]==null || (from.drinks&(1<<i))!=0 ||
                move!=code(POTION,i+1,target,-1,0) || types[i].aimed!=(target>=0) ||
                target>=core.in.enemies || target>=0 && from.enemy(target)<=0) return false;
        s.copy(from);
        core.in.kernelSteps++;
        s.drinks|=1<<i;
        s.used++;
        int n=values[i];
        switch(types[i]) {
            case FIRE: CombatKernel.hit(s,target,n); break;
            case EXPLOSIVE:
                // DamageAllEnemiesAction has a null attacker. Louse Curl Up
                // requires an attacker even though the damage type is NORMAL.
                for(int j=0;j<core.in.enemies;j++) CombatKernel.hit(s,j,n);
                break;
            case SWIFT: return core.draw(s,n);
            case ENERGY: s.energy+=n; break;
            case FOCUS: s.focus=Math.min(999,s.focus+n); break;
            case BLOCK: s.gainBlock(n); break;
            case STRENGTH: case STEROID:
                s.gainStrength(n);
                if(types[i]==Kind.STEROID) s.drinks+=n<<9;
                break;
            case DEXTERITY: case SPEED:
                s.dexterity=Math.min(999,s.dexterity+n);
                if(types[i]==Kind.SPEED) s.drinks+=n<<19;
                break;
            case FEAR: return CombatKernel.debuff(s,target,BASH,n);
            case WEAK: return CombatKernel.debuff(s,target,NEUTRALIZE,n);
            case POISONED: return CombatKernel.debuff(s,target,POISON,n);
            default: return false;
        }
        return true;
    }

    // The guard excludes player Artifact and all other sources of temporary
    // stats. Remove the pending amounts before the enemy's stat changes.
    static void expire(State s) {
        s.gainStrength(-s.temporaryStrength());
        s.dexterity=Math.max(-999,s.dexterity-s.temporaryDexterity());
        s.drinks&=MASK;
    }
}
