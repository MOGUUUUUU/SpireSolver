package sts1solver.fast;

public final class PlannerClockTest {
    private static final long MS=1000000L;
    public static void main(String[] args) {
        long[] c={0};
        PlannerClock clock=new PlannerClock(()->c[0]);
        assert clock.start(0,80*MS)==80*MS;
        c[0]=21*MS;
        assert clock.check(86*MS)==129*MS;
        assert clock.check(86*MS)==129*MS;
        assert clock.finish(86*MS)==43*MS;
        assert clock.start(2000*MS,43*MS)==2043*MS;
        c[0]+=12*MS;
        assert clock.check(2100*MS)==2074*MS;
        assert clock.finish(2100*MS)==0;
        assert clock.start(4000*MS,0)==4000*MS;
        assert clock.finish(4010*MS)==0;
        clock=new PlannerClock(()->-1);
        assert clock.start(1,20*MS)==1+20*MS;
        assert clock.finish(300*MS)==0;
        clock=new PlannerClock(()->{throw new SecurityException();});
        assert clock.start(0,80*MS)==80*MS && clock.finish(47*MS)==33*MS;
        clock=new PlannerClock(()->c[0]);
        assert clock.start(0,80*MS)==80*MS;
        c[0]+=100*MS;
        assert clock.finish(60*MS)==20*MS;
        assert clock.start(Long.MAX_VALUE-20,100)==Long.MAX_VALUE;
        assert clock.finish(Long.MAX_VALUE-2)==2;
        System.out.println("PlannerClockTest OK: stalls, ticks, elapsed fallback, recovery ceiling");
    }
}
