package sts1solver.fast;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.function.LongSupplier;

/**
 * An inner planner's computation limit must not consume the rest of its
 * work allowance during a long JVM or scheduling pause. The owner still
 * enforces the original wall-clock budget, yields and candidate limits.
 * The plain absolute-deadline APIs do not use this clock.
 */
final class PlannerClock {
    // Charge a full coarse CPU-clock tick as work before taking any credit.
    static final long TICK = 16000000L;
    private static final class Source {
        static final LongSupplier CPU = source();
        private static LongSupplier source() {
            try {
                ThreadMXBean bean = ManagementFactory.getThreadMXBean();
                if (bean.isCurrentThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled())
                    return bean::getCurrentThreadCpuTime;
            } catch (RuntimeException | LinkageError unavailable) {
                // No permission, no module or no CPU clock. Use elapsed time.
            }
            return () -> -1L;
        }
    }

    private final LongSupplier cpu;
    private long begin, cpuBegin, ceiling, credited, spare;
    private boolean initialized;

    PlannerClock() { this(Source.CPU); }
    PlannerClock(LongSupplier cpu) { this.cpu = cpu; }

    private long read() {
        try { return cpu.getAsLong(); }
        catch (RuntimeException | LinkageError unavailable) { return -1L; }
    }

    long start(long now,long remaining) {
        if(!initialized) {
            // Even a broken, permanently frozen CPU clock can at most add
            // one computation allowance over the entire life of this pass.
            spare=remaining;
            initialized=true;
        }
        begin=now;
        cpuBegin=spare>0?read():-1;
        credited=0;
        ceiling=now>Long.MAX_VALUE-remaining?Long.MAX_VALUE:now+remaining;
        return ceiling;
    }

    long check(long now) {
        long wall=now-begin;
        if(cpuBegin<0 || spare<=0 || wall<=TICK+credited) return ceiling;
        long cpuEnd=read();
        if(cpuEnd<cpuBegin || cpuEnd-cpuBegin>=wall-TICK) return ceiling;
        long offCpu=wall-(cpuEnd-cpuBegin)-TICK;
        long add=Math.min(spare,offCpu-credited);
        if(add<=0) return ceiling;
        if(ceiling>Long.MAX_VALUE-add) add=Long.MAX_VALUE-ceiling;
        credited+=add;
        spare-=add;
        ceiling+=add;
        return ceiling;
    }

    long finish(long now) {
        return Math.max(0L,check(now)-now);
    }
}
