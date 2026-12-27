package sts1solver.probe;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import com.sun.management.ThreadMXBean;
import javassist.ClassPool;
import javassist.CtClass;
import javassist.CtMethod;
import sts1solver.util.Log;

/** Diagnostic JVM only. Includes callees and warm-up. No production patch or class on disk. */
public final class AllocationProbe {
    private static final ThreadMXBean BEAN = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final long[] bytes=new long[64], ns=new long[64], calls=new long[64];
    private static final String[] label=new String[64];
    private static int used;
    private static long start, gcBefore;
    private static final String NAME=AllocationProbe.class.getName();

    private static void instrument(ClassPool pool,String type,String... names) throws Exception {
        CtClass c=pool.get("sts1solver."+type);
        for(String name:names) {
            int index=used++;
            label[index]=c.getSimpleName()+"."+name;
            for(CtMethod m:c.getDeclaredMethods(name)) {
                m.addLocalVariable("_startNs",CtClass.longType);
                m.addLocalVariable("_startBytes",CtClass.longType);
                m.insertBefore("{ _startBytes="+NAME+".bytes(); _startNs=System.nanoTime(); }");
                m.insertAfter("{ "+NAME+".record("+index+", _startBytes, _startNs); }");
            }
        }
        c.toClass();
    }

    public static void install() throws Exception {
        if(!BEAN.isThreadAllocatedMemorySupported()) throw new UnsupportedOperationException("allocated bytes");
        BEAN.setThreadAllocatedMemoryEnabled(true);
        ClassPool pool=ClassPool.getDefault();
        instrument(pool,"mirror.World","fork","captureLive","install","swapStatics","openWindow",
                "readBack","trimPresentation","uninstall","restoreStatics");
        instrument(pool,"mirror.LiveGuard","capture","verify");
        instrument(pool,"search.Legal","apply","actions");
        instrument(pool,"search.Solver","readChoice","candidates","replay");
        instrument(pool,"search.QuickSession","advance");
        instrument(pool,"mirror.Digest","ofCurrent");
        instrument(pool,"mirror.SpineIsolation","isolate");
        instrument(pool,"search.NativeTactics","forecast","verify","verifyPhase","pass","inspectInstalled");
        instrument(pool,"fast.TurnPlanner","checkpoints");
        instrument(pool,"fast.TurnPlanner$Job","advance");
    }

    public static long bytes() { return BEAN.getThreadAllocatedBytes(Thread.currentThread().getId()); }

    public static void record(int id,long before,long started) {
        ns[id]+=System.nanoTime()-started;
        bytes[id]+=bytes()-before;
        calls[id]++;
    }

    private static long gc() {
        long n=0;
        for(GarbageCollectorMXBean g:ManagementFactory.getGarbageCollectorMXBeans()) n+=g.getCollectionTime();
        return n;
    }

    public static void begin() { gcBefore=gc(); start=bytes(); }

    public static void dump() {
        Log.info("ALLOC totalBytes="+(bytes()-start)+" gcMs="+(gc()-gcBefore));
        for(int i=0;i<used;i++) if(calls[i]>0)
            Log.info("ALLOC "+label[i]+" n="+calls[i]+" bytes="+bytes[i]+" per="+(bytes[i]/calls[i])
                    +" ns="+ns[i]+" perNs="+(ns[i]/calls[i]));
    }
}
