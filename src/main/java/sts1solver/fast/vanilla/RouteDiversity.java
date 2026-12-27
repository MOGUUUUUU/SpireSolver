package sts1solver.fast.vanilla;

import java.util.Arrays;

/**
 * Beam-local quotas for exploration passes. A key describes a group of
 * candidates competing for space, never a transposition or a legal move.
 * The regular passes have no quotas. Only admitted states count, and an
 * eviction releases its slot even when the frontier stays at full width.
 */
final class RouteDiversity {
    private static final int LIMIT=3;
    private final long[] keys;
    private final byte[] counts;

    RouteDiversity(int width) {
        // Keep at least half the table empty, including for power-of-two widths.
        keys=new long[Integer.highestOneBit(width)*4];
        counts=new byte[keys.length];
    }
    void clear() { Arrays.fill(counts,(byte)0); }
    private int slot(long key) {
        int mask=keys.length-1;
        long mixed=key*0x9e3779b97f4a7c15L;
        int i=(int)(mixed^(mixed>>>32))&mask;
        while(counts[i]!=0 && keys[i]!=key) i=(i+1)&mask;
        return i;
    }
    boolean crowded(long key) { return counts[slot(key)]>=LIMIT; }
    void add(long key) {
        int i=slot(key);
        keys[i]=key;
        counts[i]++;
    }
    void remove(long key) {
        int i=slot(key);
        if(counts[i]==0) throw new IllegalStateException("Missing frontier group");
        if(--counts[i]!=0) return;
        // Reinsert the rest of this probe chain so all remaining entries
        // are reachable. Empty slots have count zero, including after clear.
        int mask=keys.length-1;
        while(counts[i=(i+1)&mask]!=0) {
            long other=keys[i];
            byte count=counts[i];
            counts[i]=0;
            int dest=slot(other);
            keys[dest]=other;
            counts[dest]=count;
        }
    }

    /** Ignore permutations with similar tactical outcomes in this pass.
     * Keep different targets, potion decisions and resources separate.
     * A small score band limits how much stronger a later sibling can be
     * when its group has already filled up (32 score points per HP). */
    static long group(State s,long score) {
        long key=score>>6;
        key=31*key+s.stance.hashCode();
        key=31*key+s.used;
        key=31*key+s.energy;
        key=31*key+s.hand.n;
        key=31*key+s.player.hp/3;
        key=31*key+s.player.block/5;
        key=31*key+s.player.power("Strength");
        key=31*key+s.player.power("Dexterity");
        key=31*key+s.player.power("Focus");
        for(Unit u:s.enemies) {
            key=31*key+(u.alive()?1+(u.hp-1)/6:u.halfDead?-1:0);
            key=31*key+u.power("Poison")/3;
        }
        return key;
    }
    /** Prefer different physical orders deterministically without advancing
     * any game stream. Perturb only this pass, by roughly ten HP either way. */
    static long scatter(long score,int hash) { return score+hash%350; }
}
