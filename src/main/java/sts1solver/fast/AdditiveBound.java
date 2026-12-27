package sts1solver.fast;

import java.util.Arrays;
import static sts1solver.fast.TurnPlanner.*;

/** A future hand with no mid-turn draws. Before the shuffle it is
 * known exactly; after that grant every copy in the entire deck.
 * Ignore hand-size limits and Survivor's mandatory discard. The
 * allowed cards can never make extra copies or grant energy.
 */
final class AdditiveBound {
    private final Input in;
    private static final int SIZE=512;
    private final int[] lethal=new int[MAX_TURNS+SIZE], safe=new int[MAX_TURNS+SIZE];
    private final long[] keys=new long[SIZE];
    private final int[] known=new int[10];
    private final int[] deck;
    AdditiveBound(Input in) {
        this.in=in;
        deck=new int[in.hand.length+in.draw.length+in.discard.length];
        int i=0;
        for(int[] pile:new int[][]{in.hand,in.draw,in.discard}) for(int id:pile) deck[i++]=id;
        Arrays.fill(lethal,-1);
    }

    private void tabulate(int round,int slot,int[] cards,int count) {
        Frame f=in.frames[round];
        int strength=in.strength+f.strength-in.frames[0].strength;
        int dexterity=in.dexterity+f.dexterity-in.frames[0].dexterity;
        int energy=in.recharge;
        // Grant Weak and ignore any new Enrage stacks.
        int incoming=Math.max(0,f.attacks[0])*3*(f.vulnerable>0?3:2)/8;
        if(incoming>128) incoming=0;
        int stride=incoming+1;
        // Greatest attack for each energy cost and useful block amount.
        // Descending iteration consumes even a zero-cost card only once.
        int[] dp=new int[(energy+1)*stride];
        Arrays.fill(dp,-1);
        dp[0]=0;
        for(int i=0;i<count;i++) {
            Card c=in.cards[cards[i]];
            if(c.cost<0 || c.cost>energy) continue;
            int hit=c.hit>0?Math.max(0,c.hit+strength):0;
            if(in.vulnerable>round) hit=hit*3/2;
            int shield=c.block>0?Math.max(0,c.block+dexterity):0;
            for(int e=energy-c.cost;e>=0;e--) for(int b=incoming;b>=0;b--) {
                int old=dp[e*stride+b];
                if(old<0) continue;
                int next=(e+c.cost)*stride+Math.min(incoming,b+shield);
                dp[next]=Math.max(dp[next],old+hit);
            }
        }
        int best=0,guarded=-1;
        for(int x:dp) best=Math.max(best,x);
        for(int e=0;e<=energy;e++) guarded=Math.max(guarded,dp[e*stride+incoming]);
        lethal[slot]=Math.max(0,best-f.armor[0]);
        safe[slot]=guarded<0?-1:Math.max(0,guarded-f.armor[0]);
    }

    private int lookup(State s,int round) {
        int n=in.handSize, bottom=s.draw-(round-s.round)*n;
        if(bottom<0) {
            if(lethal[round]<0) tabulate(round,round,deck,deck.length);
            return round;
        }
        // Ten copies fit in one nibble; face zero is reserved for the
        // round index. Check the full key even after a slot collision.
        long key=round;
        for(int i=0;i<n;i++) {
            int id=known[i]=s.draw(bottom+i);
            key+=1L<<(4*id);
        }
        int k=(int)(key*0x9e3779b97f4a7c15L>>>55);
        if(keys[k]!=key) {
            keys[k]=key;
            tabulate(round,MAX_TURNS+k,known,n);
        }
        return MAX_TURNS+k;
    }

    // Conditional on tying both the loss and potion minima, any further
    // raw injury is impossible: it would either spend the saved bottle or
    // strictly increase net damage after choosing the largest absorbed hit.
    int earliest(State s,int peak) {
        int left=s.hp-Math.max(0,peak-s.armor);
        int end=Math.min(MAX_TURNS,s.round+6);
        for(int r=s.round+1;r<end;r++) {
            // A known winning line has already sampled every prior turn.
            // A speculative bound must not advance the native forecast.
            if(in.frames[r]==null || in.frames[r].enrage<0 || in.frames[r].status[0]!=0) return r;
            int slot=lookup(s,r);
            if(lethal[slot]>=left) return r;
            if(safe[slot]<0) return Integer.MAX_VALUE;
            left-=safe[slot];
        }
        return end;
    }
}
