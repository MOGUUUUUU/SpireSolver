package sts1solver.search;

import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.locks.LockSupport;

/** Opt-in diagnostic. The comparison launcher never enables sampling.
 * Sample the solving thread only during capture, numeric work and final
 * verification, excluding the separate cross-check and fixture setup. */
final class VanillaSampling implements AutoCloseable,Runnable {
    private final Thread target=Thread.currentThread(),sampler=new Thread(this,"VanillaSampling");
    private final com.sun.management.ThreadMXBean memory=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
    private final Map<String,Long> direct=new HashMap<>(),allocation=new HashMap<>(),candidates=new HashMap<>();
    private final Map<String,Long> inclusive=new HashMap<>(),regions=new HashMap<>();
    private volatile boolean active,running=true;
    private long next;
    private int count;
    VanillaSampling() {
        if(!memory.isThreadAllocatedMemoryEnabled()) memory.setThreadAllocatedMemoryEnabled(true);
        sampler.setDaemon(true);
        sampler.start();
    }
    void begin() {
        next=memory.getThreadAllocatedBytes(target.getId());
        active=true;
    }
    void finish(String name,long nodes) {
        active=false;
        long bytes=memory.getThreadAllocatedBytes(target.getId())-next;
        allocation.merge(name,bytes,Long::sum);
        candidates.merge(name,nodes,Long::sum);
    }
    @Override public void run() {
        while(running) {
            LockSupport.parkNanos(1300000L);
            if(!active) continue;
            StackTraceElement[] stack=target.getStackTrace();
            if(!active || stack.length==0) continue;
            String region="other";
            boolean leaf=true;
            for(StackTraceElement frame:stack) {
                String type=frame.getClassName();
                if(!type.startsWith("sts1solver.")) continue;
                String method=type.substring("sts1solver.".length())+"."+frame.getMethodName();
                if(type.endsWith(".BattlePlanner")) region="search";
                if(method.equals("search.Solver.replay")) region="verify";
                if(method.equals("mirror.World.captureLive")) region="capture";
                if(method.equals("search.VanillaSnapshot.read")) region="import";
                if(leaf) {
                    direct.merge(method,1L,Long::sum);
                    leaf=false;
                }
                inclusive.merge(method,1L,Long::sum);
            }
            regions.merge(region,1L,Long::sum);
            count++;
        }
    }
    private void entries(PrintWriter out,String name,Map<String,Long> map) {
        List<String> keys=new ArrayList<>(map.keySet());
        keys.sort(Comparator.comparingLong((String key)->map.get(key)).reversed());
        for(String k:keys) out.println(name+"\t"+k+"\t"+map.get(k));
    }
    @Override public void close() throws Exception {
        running=false;
        sampler.join();
        try(PrintWriter out=new PrintWriter("sampling.tsv","UTF-8")) {
            out.println("group\tcategory\tvalue");
            out.println("total\tsamples\t"+count);
            entries(out,"region",regions);
            entries(out,"self",direct);
            entries(out,"inclusive",inclusive);
            entries(out,"bytes",allocation);
            entries(out,"candidates",candidates);
        }
    }
}
