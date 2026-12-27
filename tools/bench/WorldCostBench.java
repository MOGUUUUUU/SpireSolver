package sts1solver.probe;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import sts1solver.drive.Driver;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.Statics;
import sts1solver.mirror.World;
import sts1solver.search.Action;
import sts1solver.search.Legal;
import sts1solver.util.Log;

/** Headless-only timings in ns per operation. Not a solver benchmark. */
public final class WorldCostBench {
    private static volatile World sink;
    private static final int COUNT=192;
    private static final String[] names={"capture","fork","install","pass","trim","read","evidence","restore"};
    private static String observation() {
        return Digest.ofCurrent()+"\n"+RngStamp.of();
    }

    private static String measure(World root,boolean legacy,String expected,long[][] costs) {
        boolean old=Cloner.disableCloneOpt;
        Cloner.disableCloneOpt=legacy;
        try {
            long now=System.nanoTime();
            if(costs!=null) sink=World.captureLive();
            long begin=System.nanoTime();
            World child=root.fork();
            long fork=System.nanoTime();
            child.install();
            String actual;
            long install,pass,trim,read,evidence;
            try {
                install=System.nanoTime();
                Legal.applyOrRefuse(Action.endTurn());
                pass=System.nanoTime();
                child.trimPresentation();
                trim=System.nanoTime();
                child.readBack();
                read=System.nanoTime();
                actual=observation();
                evidence=System.nanoTime();
            } finally { child.uninstall(); }
            long restored=System.nanoTime();
            if(World.anyInstalled() || expected!=null && !expected.equals(actual))
                throw new IllegalStateException("Branch drift: "+expected+" != "+actual);
            if(costs!=null) {
                int j=(int)costs[names.length][0]++;
                costs[0][j]=begin-now;
                costs[1][j]=fork-begin;
                costs[2][j]=install-fork;
                costs[3][j]=pass-install;
                costs[4][j]=trim-pass;
                costs[5][j]=read-trim;
                costs[6][j]=evidence-read;
                costs[7][j]=restored-evidence;
            }
            return actual;
        } finally {
            Cloner.disableCloneOpt=old;
        }
    }

    public static void run() throws Exception {
        System.setProperty("sts1bench.field","true");
        Constructor<BattleBench> ctor=BattleBench.class.getDeclaredConstructor();
        Method setup=BattleBench.class.getDeclaredMethod("setup",String.class,long.class);
        ctor.setAccessible(true);
        setup.setAccessible(true);
        BattleBench bench=ctor.newInstance();
        int repeats=Integer.getInteger("sts1bench.repeats",3);
        for(String name:new String[]{"red-start","blue-powers","red-sentries"}) {
            setup.invoke(bench,name,73151L);
            String baseline=observation();
            World root=World.captureLive();
            Log.info("WORLD-LAYOUT "+Statics.report());
            Driver.begin();
            try {
                String reference=measure(root,true,null,null);
                for(int j=0;j<COUNT;j++) measure(root,false,reference,null);
                for(int r=0;r<repeats;r++) {
                    long[][] samples=new long[names.length+1][COUNT];
                    for(int j=0;j<COUNT;j++) measure(root,false,reference,samples);
                    if(!baseline.equals(observation())) throw new IllegalStateException("Live state drift");
                    StringBuilder b=new StringBuilder("WORLD-COST name=").append(name).append(" rep=").append(r);
                    for(int c=0;c<names.length;c++) {
                        Arrays.sort(samples[c]);
                        b.append(' ').append(names[c]).append('=').append(samples[c][COUNT/2]);
                    }
                    Log.info(b.toString());
                }
            } finally { Driver.end(); }
        }
    }
}
