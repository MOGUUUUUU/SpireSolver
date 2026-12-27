package sts1solver.fast;

import java.util.Arrays;
import static sts1solver.fast.TurnPlanner.*;

/**
 * A turn with no lethal play and no draws is independent of the piles
 * until its final discard. Store relative changes and the exact discard
 * suffix. The caller still performs each enemy turn and deal on its own
 * branch. Entries belong to one search, and all keys are checked in full.
 */
final class TurnCatalog {
    private static final int SLOTS=2048;
    private final Entry[] table=new Entry[SLOTS];
    static final class Change {
        int damage,block,strength,vulnerable,anger,stance,n,weak,appended;
        long suffix,retained,packed;
        int packedKey;
        int[] moves;
        void apply(State s) {
            s.hp-=Math.max(0,damage-s.armor);
            s.armor=Math.max(0,s.armor-damage);
            s.weak+=weak;
            s.block=block;
            s.strength=strength;
            s.vulnerable=vulnerable;
            s.stance=stance;
            s.anger+=anger;
            s.hand=retained;
            s.n=n; s.energy=0;
            // A single packed write on small piles. The fallback can
            // straddle words without relying on a 64-bit shift by 64.
            if(s.discard+appended<=16) {
                s.x0|=suffix<<(4*s.discard);
                s.discard+=appended;
            } else for(long x=suffix;x!=0;x>>>=4) s.drop((int)x&15);
        }
    }

    // One batch shares a discard prefix. Each change owns an independent
    // suffix. A fixed permutation can be applied to the disjoint parts and
    // recombined. Cache the prefix only within this one origin, and reset
    // the suffix cache whenever record() replaces a change.
    private final long[] prefixes=new long[17];
    private int ready;
    private long dealt;
    void start(State from) {
        ready=0;
        long v=from.d0;
        v=(v&0x0f0f0f0f0f0f0f0fL)<<4 | (v&0xf0f0f0f0f0f0f0f0L)>>>4;
        dealt=from.draw==0?0:Long.reverseBytes(v)>>>(64-from.draw*4);
    }
    // Preserve the undrawn cards in low nibbles. The rest, in draw order,
    // append to the cards dealt before this shuffle.
    private static long scatter(long v,byte[] perm,int kept) {
        long out=0;
        for(int i=0;i<kept;i++)
            out|=((v>>>(4*perm[i]))&15)<<(4*i);
        for(int i=perm.length-1,k=kept;i>=kept;i--,k++)
            out|=((v>>>(4*perm[i]))&15)<<(4*k);
        return out;
    }
    boolean shuffled(State from,State s,Change c,Deck deck,int n) {
        int needed=deck.in.handSize-from.draw;
        int next=Deck.afterShuffle(from.shuffle,n,needed);
        if(next>deck.in.seeds.length) return false;
        int kept=Math.max(0,n-needed);
        if((ready & (1<<n))==0) {
            prefixes[n]=scatter(from.x0,deck.order(from.shuffle,n),kept);
            ready|=1<<n;
        }
        // n and this fixed suffix length also determine from.discard.
        // n is 1..16 and kept is 0..15, so zero is an unused key.
        int key=n|(kept<<6)|(from.shuffle<<12);
        if(c.packedKey!=key) {
            c.packed=scatter(c.suffix<<(4*from.discard),deck.order(from.shuffle,n),kept);
            c.packedKey=key;
        }
        long result=prefixes[n]|c.packed;
        s.hand=dealt|((result>>>(4*kept))<<(4*from.draw));
        s.n=from.draw+(n-kept);
        s.draw=kept;
        s.d0=result&((1L<<(4*kept))-1);
        s.discard=0;
        s.x0=0;
        s.shuffle=next;
        return true;
    }

    static final class Entry {
        long hand;
        Frame frame;
        int strength,dexterity,energy,vulnerable,stance;
        Change[] list=new Change[16];
        int count;
        void record(State before,State after,int[] actions,int length) {
            long suffix=0;
            for(int i=after.discard-1;i>=before.discard;i--)
                suffix=(suffix<<4)|after.discarded(i);
            // Incoming Weak is independent of enemy HP, as is the damage
            // absorbed by block. The caller excludes lethal turns, Curl Up
            // and Artifact before reusing these relative changes.
            int damage=before.hp+before.armor-after.hp-after.armor;
            int anger=after.anger-before.anger, weak=after.weak-before.weak;
            int i=0;
            for(;i<count;i++) {
                Change e=list[i];
                if(e.suffix!=suffix || e.vulnerable!=after.vulnerable || e.strength!=after.strength ||
                        e.stance!=after.stance || e.retained!=after.hand) continue;
                if(e.weak>=weak && e.damage>=damage && e.block>=after.block && e.anger<=anger) return;
                if(e.weak<=weak && e.damage<=damage && e.block<=after.block && e.anger>=anger) break;
            }
            if(i==list.length) list=Arrays.copyOf(list,list.length*2);
            if(i==count) count++;
            Change c=list[i];
            if(c==null) list[i]=c=new Change();
            c.damage=damage;
            c.block=after.block;
            c.vulnerable=after.vulnerable;
            c.strength=after.strength;
            c.suffix=suffix;
            c.packedKey=0;
            c.appended=after.discard-before.discard;
            c.anger=anger;
            c.weak=weak;
            c.stance=after.stance;
            c.retained=after.hand;
            c.n=after.n;
            c.moves=Arrays.copyOf(actions,length);
        }
    }

    Entry get(State s) {
        long h=s.hand+s.strength*71L+s.vulnerable*113L+s.round*211L+s.stance*193L;
        int slot=(int)((h*0x9e3779b97f4a7c15L)>>>53);
        Entry e=table[slot];
        if(e==null) table[slot]=e=new Entry();
        else if(e.hand==s.hand && e.frame==s.intent && e.strength==s.strength &&
                e.dexterity==s.dexterity && e.energy==s.energy && e.vulnerable==s.vulnerable && e.stance==s.stance)
            return e;
        e.hand=s.hand;
        e.frame=s.intent;
        e.strength=s.strength;
        e.dexterity=s.dexterity;
        e.energy=s.energy;
        e.vulnerable=s.vulnerable;
        e.stance=s.stance;
        e.count=0;
        return e;
    }
}
