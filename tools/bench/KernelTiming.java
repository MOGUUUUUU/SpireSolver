package sts1solver.search;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import sts1solver.fast.CombatKernel;
import sts1solver.fast.TurnPlanner.State;
import sts1solver.util.Log;

/** Optional steady-state timing of the very same branches that passed
 * KernelCheck. Does not time search, move selection, setup or native replay. */
final class KernelTiming {
    static final boolean ENABLED=Boolean.getBoolean("sts1bench.kernelTiming");
    private static final List<KernelTiming> lines=new ArrayList<>();
    private static volatile long sink;

    private final CombatKernel kernel;
    private final State start;
    private final int[] moves;
    private final long expected;

    private KernelTiming(CombatKernel kernel,State start,List<Integer> path,State end) {
        this.kernel=kernel;
        this.start=start;
        moves=new int[path.size()];
        for(int i=0;i<moves.length;i++) moves[i]=path.get(i);
        expected=signature(end);
    }

    static void record(CombatKernel kernel,State start,List<Integer> path,State end) {
        if(!path.isEmpty()) lines.add(new KernelTiming(kernel,start,path,end));
    }

    private static long signature(State s) {
        long h=s.loss()*101L+s.energy()*7L+s.block();
        for(int i=0;i<3;i++) h=h*65537+s.enemy(i)*31L+s.armor(i);
        h=h*137+s.shuffleCount()*17L+s.cardRolls();
        for(int i=0;i<s.handCount();i++) h=h*17+s.hand(i);
        return h*257+s.drawCount()*32L+s.discardCount();
    }

    private static long replay(KernelTiming[] batch,State left,State right,int repeats) {
        long total=0;
        for(int r=0;r<repeats;r++) for(KernelTiming line:batch) {
            State current=line.start;
            for(int move:line.moves) {
                State next=current==left?right:left;
                if(!line.kernel.step(current,next,move)) throw new AssertionError("Refused warm step");
                current=next;
            }
            long key=signature(current);
            if(key!=line.expected) throw new AssertionError("Reused scratch changed branch");
            total+=key;
        }
        return total;
    }

    static void measure() {
        KernelTiming[] batch=lines.toArray(new KernelTiming[0]);
        lines.clear();
        int repeat=3000,steps=0;
        for(KernelTiming line:batch) steps+=line.moves.length;
        if(steps==0) throw new AssertionError("No verified branches");
        State left=new State(),right=new State();
        com.sun.management.ThreadMXBean bean=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        if(!bean.isThreadAllocatedMemorySupported()) throw new IllegalStateException("No allocation counters");
        if(!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        long thread=Thread.currentThread().getId();
        sink=replay(batch,left,right,repeat);
        long[] elapsed=new long[7],allocated=new long[7];
        for(int i=0;i<elapsed.length;i++) {
            long memory=bean.getThreadAllocatedBytes(thread);
            long start=System.nanoTime();
            sink=replay(batch,left,right,repeat);
            elapsed[i]=System.nanoTime()-start;
            allocated[i]=bean.getThreadAllocatedBytes(thread)-memory;
        }
        Arrays.sort(elapsed);
        Arrays.sort(allocated);
        long count=(long)steps*repeat;
        double ns=elapsed[elapsed.length/2]/(double)count;
        Log.info(String.format(Locale.ROOT,
                "KERNEL TIMING branches=%d actions=%d runs=%d stepsPerRun=%d nsPerStep=%.2f stepsPerSecond=%.0f bytesPerRun=%d",
                batch.length,steps,elapsed.length,count,ns,1e9/ns,allocated[allocated.length/2]));
    }
}
