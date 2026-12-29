package sts1solver.probe;

import javassist.ClassPool;
import javassist.CtClass;
import javassist.CtMethod;

/** Diagnostic JVM only. None of these probes are installed in timing runs.
 * Count the replay implementation, not its two delegating overloads.
 * A root install reads the initial state. A later native transition outside
 * the delivery replay, even when reported as a zero-node search, is a bug. */
public final class NumericProbe {
    private NumericProbe() {}
    private static final String NAME=NumericProbe.class.getName();
    private static volatile boolean active;
    private static Thread owner;
    static boolean failReplay, oneAction, sliced;
    private static int depth;
    static int installs, forks, sessions, samples, previews, actions, drains, frames;
    static int replays, replaySteps, replayActions, replayInstalls, replayForks;
    static int replayFrames;

    public static void replay(int size) {
        if (!active) return;
        depth++;
        if(size>=0) {
            replays++;
            replaySteps+=size;
        }
    }

    /** Force a yield after every settled action in the frame test only. */
    public static long deadline(long value) {
        return active && oneAction ? System.nanoTime() : value;
    }

    public static void leave() {
        if (active) depth--;
    }

    public static void hit(int event) {
        if (!active) return;
        if (Thread.currentThread()!=owner) throw new AssertionError("Native work on a worker: "+event);
        switch(event) {
            case 1: if(depth==0) installs++; else replayInstalls++; break;
            case 2: if(depth==0) forks++; else replayForks++; break;
            case 3: sessions++; break;
            case 4: samples++; break;
            case 5: previews++; break;
            case 6:
                if(depth==0) actions++;
                else if(++replayActions==2 && failReplay)
                    throw new IllegalStateException("Numeric audit injected replay refusal");
                break;
            case 7: if(depth==0) drains++; break;
            case 8: if(depth==0) frames++; else replayFrames++; break;
            default: throw new AssertionError(event);
        }
    }

    static void start() {
        if (active) throw new IllegalStateException("Nested audit");
        depth=installs=forks=sessions=samples=previews=actions=drains=frames=0;
        replays=replaySteps=replayActions=replayInstalls=replayForks=replayFrames=0;
        failReplay=oneAction=false;
        owner=Thread.currentThread();
        active=true;
    }

    static void stop() {
        active=false;
        owner=null;
        failReplay=oneAction=false;
        if(depth!=0) throw new AssertionError("Unbalanced replay boundaries");
    }

    static String counters() {
        return " imports="+installs+" searchForks="+forks+" nativeSessions="+sessions
                +" nativeSamples="+samples+" previews="+previews+" actions="+actions
                +" drains="+drains+" frames="+frames+" replays="+replays
                +" replaySteps="+replaySteps+" replayActions="+replayActions
                +" replayInstalls="+replayInstalls+" replayForks="+replayForks+" replayFrames="+replayFrames;
    }

    private static void hook(CtClass c,String method,int event) throws Exception {
        CtMethod[] found=c.getDeclaredMethods(method);
        if(found.length==0) throw new NoSuchMethodException(c.getName()+"."+method);
        for(CtMethod m:found) m.insertBefore("{ "+NAME+".hit("+event+"); }");
    }

    public static void install() throws Exception {
        ClassPool pool=ClassPool.getDefault();
        CtClass c=pool.get("sts1solver.mirror.World");
        hook(c,"install",1);
        hook(c,"fork",2);
        c.toClass();
        c=pool.get("sts1solver.drive.Driver");
        hook(c,"drain",7);
        hook(c,"engineFrame",8);
        c.toClass();
        c=pool.get("sts1solver.search.Legal");
        hook(c,"apply",6);
        c.toClass();
        c=pool.getOrNull("sts1solver.search.Solver$ReplayCursor");
        sliced=c!=null;
        if(sliced) {
            CtMethod method=c.getDeclaredMethod("advance");
            method.insertBefore("{ "+NAME+".replay(this.fork==null ? this.list.size() : -1); "+
                    "$2="+NAME+".deadline($2); }");
            method.insertAfter("{ "+NAME+".leave(); }",true);
        } else {
            // Keep the frozen, single-window implementation measurable.
            c=pool.get("sts1solver.search.Solver");
            int count=0;
            for(CtMethod method:c.getDeclaredMethods("replay")) {
                if(method.getParameterTypes().length!=4) continue;
                method.insertBefore("{ "+NAME+".replay($2.size()); }");
                method.insertAfter("{ "+NAME+".leave(); }",true);
                count++;
            }
            if(count!=1) throw new IllegalStateException("Unexpected number of replay implementations "+count);
        }
        c.toClass();
        for(String type:new String[]{"Solver$Session","Solver$PortfolioSession","PotionTieredSession"}) {
            c=pool.get("sts1solver.search."+type);
            hook(c,"advance",3);
            c.toClass();
        }
        // These paths may disappear from a future numeric-only build.
        // The unconditional driver and Legal hooks above remain mandatory.
        for(String[] target:new String[][]{{"NativeTactics","pass","4"},
                {"ReactiveFrames","after","4"},{"BoundedFinish","verify","5"}}) {
            c=pool.getOrNull("sts1solver.search."+target[0]);
            if(c==null || c.getDeclaredMethods(target[1]).length==0) continue;
            hook(c,target[1],Integer.parseInt(target[2]));
            c.toClass();
        }
    }
}
