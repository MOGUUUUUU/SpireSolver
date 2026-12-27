package sts1solver.fast;

import java.util.Arrays;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Independent numeric refinement after a fast pass, or for a retained win.
 * DFS keeps every untried sibling on its stack across slices and grants.
 * Replacing a hash entry only costs time. A search hitting any representation
 * limit is explicitly incomplete, never a certificate of impossibility.
 */
public final class TurnContinuation {
    private final Input in;
    private final CombatKernel kernel;
    private final State[] seen=new State[16384];
    private final State[] stack=new State[256];
    private final int[][] choices=new int[stack.length][];
    private final int[] path=new int[stack.length], cursor=new int[path.length], count=new int[path.length];
    private int depth,stop,quota=65536,loss,used,turn;
    private Route best;
    private boolean truncated;

    public int generated,expanded;
    public TurnContinuation(Input input,Estimate incumbent) {
        in=input;
        kernel=new CombatKernel(in);
        stack[0]=kernel.root();
        loss=incumbent==null?in.hp:incumbent.loss;
        used=incumbent==null?Integer.MAX_VALUE:incumbent.potions;
        turn=incumbent==null?Integer.MAX_VALUE:incumbent.round;
        open();
    }

    public boolean hasNext() { return depth>=0; }
    public boolean truncated() { return truncated; }
    public Route best() { return best; }

    private void open() {
        if(choices[depth]==null) choices[depth]=new int[CombatKernel.MAX_MOVES];
        count[depth]=kernel.moves(stack[depth],choices[depth]);
        cursor[depth]=0;
        expanded++;
    }

    private boolean duplicate(State s) {
        int ix=(s.bucket()+37*s.hp+s.block+103*s.armor)&(seen.length-1);
        State p=seen[ix];
        if(p==null) seen[ix]=p=new State();
        else if(p.hp==s.hp && p.block==s.block && p.armor==s.armor && p.aiRolls==s.aiRolls &&
                p.loss<=s.loss && p.sameFuture(s)) return true;
        p.copy(s);
        return false;
    }

    /** Complete one increasing tranche. A deadline yield preserves its cursor. */
    public boolean advance(long deadline) {
        if(stop==0) {
            stop=generated+quota;
            quota=Math.min(1048576,quota*2);
        }
        while(depth>=0 && generated<stop) {
            if((generated&127)==0 && System.nanoTime()>=deadline) return false;
            if(cursor[depth]==count[depth]) { depth--; continue; }
            State parent=stack[depth];
            int move=path[depth]=choices[depth][cursor[depth]++];
            generated++;
            if(depth+1==stack.length) { truncated=true; continue; }
            State s=stack[depth+1];
            if(s==null) stack[depth+1]=s=new State();
            if(!kernel.step(parent,s,move)) { truncated=true; continue; }
            // No healing or potion generation is admitted to this search.
            if(s.loss>=in.hp || !in.preferWin(in.potionExpectedHp,s.loss,s.used,s.round,loss,used,turn)) continue;
            if(s.hp==0) {
                if(in.forced && s.used==0) continue;
                loss=s.loss; used=s.used; turn=s.round;
                best=new Route(Arrays.copyOf(path,depth+1),loss,used,turn,generated,expanded,false);
            } else if(!duplicate(s)) {
                depth++;
                open();
            }
        }
        stop=0;
        return true;
    }
}
