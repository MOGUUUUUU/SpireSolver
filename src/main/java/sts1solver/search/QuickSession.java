package sts1solver.search;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import sts1solver.fast.TurnPlanner.Estimate;
import sts1solver.fast.vanilla.BattlePlanner;
import sts1solver.mirror.World;
import sts1solver.util.Log;

/**
 * Only the isolated engine expands real actions. After a rejected replay
 * Auto can start an independent engine search from the unchanged root.
 */
public final class QuickSession {
    public enum Mode {
        AUTO("自动"), FAST("极速"), COMPAT("兼容");
        public final String label;
        Mode(String label) { this.label=label; }
    }

    private final World root;
    private final Mode requested;
    private final boolean narrow;
    private boolean routed;
    private Solver.Session engine;
    private String engineRoot;
    private long restorationMark;

    private static long restorationErrors() {
        return World.restoreErrors()+sts1solver.mirror.LiveGuard.dirtyWindows()
                +sts1solver.mirror.StaticWatch.detectedWrites();
    }

    public Mode requestedMode() { return requested; }
    public Mode actualMode() { return engine!=null?Mode.COMPAT:routed && !"unsupported".equals(status)?Mode.FAST:requested; }
    private NativeTactics tactics;
    private String path="numeric",status="incomplete",detail="";
    private Solver.Result best,retained;
    private boolean paused,finished,refinePass;
    private volatile boolean stopRequested;
    private long budgetMs,extraMs,spent,startSlice;
    private long startedAt=System.currentTimeMillis(),lastProgress;
    private int resumeCount,passes=1,priorWork;
    private boolean background;
    private NumericSlice running;
    // Rejection at the route gate precedes both a planner and a replay.
    private String snapshotCounters=" proposals=0 attempts=0 rejected=0",snapshotProgress="";
    private int publications;

    // Keep the game and the world snapshot on the calling thread. The
    // worker owns only a detached planner for at most one short grant.
    // Even if the player leaves the fight, it cannot call back into it.
    private static final class NumericSlice implements Runnable {
        static final Executor WORKER=Executors.newSingleThreadExecutor(task->{
            Thread t=new Thread(task,"STS1 numeric DFS");
            t.setDaemon(true);
            return t;
        });
        final BattlePlanner planner;
        final long duration;
        volatile boolean complete;
        boolean done;
        long nanos;
        Throwable error;
        NumericSlice(BattlePlanner planner,long remaining) {
            this.planner=planner;
            // Leave some slack for dispatch and the next 60 Hz frame.
            duration=Math.min(14000000L,remaining);
        }
        public void run() {
            long start=System.nanoTime();
            try {
                done=planner.advance(start+duration,Long.MAX_VALUE);
            } catch(Throwable failure) {
                error=failure;
            } finally {
                nanos=System.nanoTime()-start;
                complete=true;
            }
        }
    }

    /** Only the detached general planner runs off-thread. The frame pump
     * also opts into yielding native replay between settled actions. */
    public QuickSession background() { background=true; return this; }

    private boolean dispatch(long nanos) {
        if(!background || stopRequested || nanos<=0 || tactics==null) return false;
        BattlePlanner planner=tactics.backgroundPlanner();
        if(planner==null) return false;
        snapshotCounters=tactics.counters();
        snapshotProgress=tactics.progress();
        running=new NumericSlice(planner,nanos);
        NumericSlice.WORKER.execute(running);
        return true;
    }

    /** Freeze exactly the displayed route before the first real click.
     * No callbacks from a discarded numeric slice can update this session. */
    public boolean takePublished(Solver.Result shown) {
        if(finished || paused || stopRequested || shown==null || shown!=verifiedWinner()) return false;
        if(running==null) snapshotCounters=tactics==null?"":tactics.counters();
        running=null;
        tactics=null;
        path=engine!=null?"engine":shown.reason;
        status="verified";
        detail="已采用当前复核胜局";
        finished=true;
        return true;
    }

    public QuickSession(World world,long ms,boolean narrow) {
        this(world,ms,narrow,Mode.AUTO);
    }

    public QuickSession(World world,long ms,boolean narrow,Mode mode) {
        requested=java.util.Objects.requireNonNull(mode);
        this.narrow=narrow;
        root=world;
        budgetMs=Math.max(1L,ms);
    }

    // Legacy flags do not override the automatic routing decision.
    public QuickSession(World w,long ms,boolean narrow,boolean optimize) { this(w,ms,narrow); }
    public QuickSession(World w,long ms,boolean narrow,boolean optimize,int limit) { this(w,ms,narrow); }
    public QuickSession(World w,long ms,boolean narrow,boolean optimize,int limit,boolean plan) { this(w,ms,narrow); }

    public static QuickSession refine(World world,long ms,boolean narrow,int limit,Solver.Result winner) {
        return refine(world,ms,narrow,limit,winner,Mode.AUTO);
    }

    public static QuickSession refine(World world,long ms,boolean narrow,int limit,Solver.Result winner,Mode mode) {
        if(!eligible(winner) || winner.engineSearch || mode==Mode.COMPAT) throw new IllegalArgumentException("A verified victory is required");
        QuickSession job=new QuickSession(world,ms,narrow,mode);
        job.best=job.retained=winner;
        job.refinePass=true;
        return job;
    }

    /** Blocking front end for callers without a frame pump. */
    public static Solver.Result solve(World root,long ms) {
        return solve(root,ms,Mode.AUTO);
    }

    public static Solver.Result solve(World root,long ms,Mode mode) {
        QuickSession job=new QuickSession(root,ms,false,mode);
        while(!job.advance(40L) && !job.paused()) { /* continue this grant */ }
        return job.result();
    }

    private static boolean eligible(Solver.Result r) {
        return r!=null && r.win && !r.escaped && r.planVerified && !r.forcedUnsatisfied &&
                r.plan!=null && !r.plan.isEmpty() && r.plan.get(r.plan.size()-1).endsInVictory();
    }

    public boolean numericOnly() { return engine==null; }
    public String numericStatus() { return status; }
    public String diagnostic() { return detail; }
    public int engineRefills() { return engine==null?0:engine.engineWaves(); }
    public String planningSummary() {
        if(engine!=null) return "gate=engine path="+path+" status="+status+" nodes="+nodes()+" refills="+engineRefills();
        return "gate="+(tactics==null?(finished?"closed":"pending"):tactics.stage())+" path="+path+" numericStatus="+status+
                " retained="+(retained!=null && best==retained);
    }
    public String tacticalCounters() {
        return (running!=null || tactics==null?snapshotCounters:tactics.counters())+" published="+publications;
    }
    public String searchPath() { return path; }
    public boolean planning() { return !finished && !paused && tactics!=null && tactics.pending; }
    public Estimate estimate() { return running==null && planning()?tactics.estimate():null; }
    public String estimatePotionName() { return running==null && planning()?tactics.estimatePotionName():""; }
    public boolean refining() { return retained!=null; }
    public void requestStop() { stopRequested=true; }
    public boolean finished() { return finished; }
    public boolean paused() { return paused; }
    public int resumeCount() { return resumeCount; }
    public long extraGrantedMs() { return extraMs; }
    public long budgetMs() { return budgetMs; }
    public Solver.Result result() { return best; }
    public Solver.Result verifiedWinner() { return eligible(best)?best:null; }
    public int passes() { return passes; }

    // Active monotonic time only. Frame gaps, menus and paused time cost
    // nothing, and changing planners never replenishes a grant.
    private long activeNs() { return spent+(startSlice==0?0:System.nanoTime()-startSlice); }
    public void compensatePause(long ms) { /* excluded by construction */ }
    public long elapsedMs() { return activeNs()/1000000L; }
    public double measuredMs() { return activeNs()/1000000.0; }
    public int nodes() { return engine==null?0:engine.nodes(); } // game-backed search nodes, historical CSV unit
    public long workNodes() { return engine!=null?engine.nodes():tactics==null?priorWork:tactics.generated; }
    public int passNodes() { return (int)workNodes(); }
    public int rungsForTest() { return passes; }
    public int rungForTest() { return passes-1; }
    public long nodesPerSecond() { return elapsedMs()<1?0:workNodes()*1000L/elapsedMs(); }
    public long stalledMs() { return Math.max(0L,elapsedMs()-lastProgress); }
    public int bestActions() { return best==null?0:best.plan.size(); }
    public int layers() { return engine!=null?engine.layersRun():tactics==null || running!=null?0:tactics.genericDepth(); }
    public boolean previewWin() { return eligible(best); }
    public int previewHpLoss() { return previewWin()?best.hpLoss:-1; }
    public int previewNetHpLoss() { return previewWin()?Solver.netOf(best):-1; }
    public List<Action> previewPath() {
        if(!previewWin()) return null;
        List<Action> out=new ArrayList<>(best.plan.size());
        for(Solver.Step step:best.plan) out.add(step.action);
        return out;
    }
    public String phase() {
        if(finished || paused) return detail;
        if(engine!=null) return "引擎模拟 · 已检查 "+nodes()+" 个局面";
        if(running!=null) return snapshotProgress+" · 已检查 "+workNodes()+" 个候选";
        return (tactics==null?"数值推演":tactics.progress())+" · 已检查 "+workNodes()+" 个候选";
    }

    // Numeric jobs model legal drinks at the point of use. There is no
    // independent native portfolio or potion ladder to skip or switch.
    public String potionHint() { return estimatePotionName(); }
    public boolean skipTier() { return false; }
    public boolean skipTierHolding() { return false; }
    public String endWhy() { return status; }
    public boolean canSkipTier() { return false; }
    public int tiers() { return 0; }
    public int tierIndex() { return -1; }
    public boolean tierRunning(int i) { return false; }
    public Solver.Result tierResult(int i) { return null; }
    public Solver.Result tierMergedResult(int i) { return null; }
    public boolean tierNotRun(int i) { return true; }
    public boolean tierPaused(int i) { return false; }
    public int tierExplored(int i) { return 0; }
    public boolean tierHasExact(int i) { return false; }
    public boolean tierExactWin(int i) { return false; }
    public int tierExactNet(int i) { return -1; }
    public boolean tierConverged(int i) { return false; }
    public boolean tierSkipped(int i) { return false; }
    public String tierText() { return ""; }

    public boolean resume(long extra) {
        if(!paused || finished || extra<=0) return false;
        if(engine!=null && !engine.resume(extra)) return false;
        if(tactics!=null && !tactics.pending) {
            if(!tactics.canContinue()) return false;
            tactics.resumeNumeric();
            passes++;
        }
        if(eligible(best)) retained=best;
        else best=null;
        paused=stopRequested=false;
        extraMs+=extra;
        budgetMs+=extra;
        resumeCount++;
        return true;
    }

    /** Caller has already validated the live root and policy fingerprint. */
    public boolean optimize(Solver.Result winner,long ms) {
        if(!finished || winner!=best || !eligible(best) || tactics==null || !tactics.canContinue() || ms<=0) return false;
        finished=false;
        paused=true;
        return resume(ms);
    }

    private boolean stop(String state,String reason,String message,boolean more) {
        status=state; path=reason; detail=message;
        paused=more; finished=!more;
        if(!eligible(best) || "mismatch".equals(state) || "unsupported".equals(state)) {
            best=new Solver.Result(Collections.<Solver.Step>emptyList(),false,0,0,0,0,elapsedMs(),reason,
                    0,0,Collections.<String>emptyList(),false,0,0,0,0,0,false);
            best.planVerified=false;
            best.lineFinished=false;
            best.startHp=tactics==null?-1:tactics.input().hp;
            best.projected=(int)workNodes();
            best.pausedSnapshot=best.cutShort=more;
        }
        if(finished && tactics!=null && !eligible(best)) tactics.release();
        return finished;
    }

    private boolean pause() {
        return stop(eligible(best)?"verified":"incomplete",tactics==null?"numeric":tactics.unfinishedPath(),
                eligible(best)?"已保留复核胜局，可继续优化":"暂未找到胜局，已保存数值进度，可继续搜索",true);
    }

    private static String position() {
        return sts1solver.mirror.Digest.stable(sts1solver.mirror.Digest.ofCurrent())+"|"+
                sts1solver.mirror.RngStamp.of()+"|"+PotionPolicy.cacheTag();
    }

    private boolean startEngine() {
        String blocked=sts1solver.modsupport.CombatMods.engineBlocker();
        if(blocked!=null || retained!=null)
            return stop("unsupported","unsupported","无法安全隔离 · "+(blocked==null?"求解模式已变化":blocked),false);
        Solver.resetGuards();
        BossSplit.noteSearchStart();
        engine=new Solver.Session(root,narrow?16:24,160,budgetMs,0,0,true);
        path="engine";
        if(restorationErrors()!=restorationMark || !engineRoot.equals(position()))
            return stop("mismatch","engine","引擎启动时现场恢复不一致",false);
        return false;
    }

    private boolean rejectedReplay() {
        String why=tactics.detail();
        if(requested!=Mode.AUTO || restorationErrors()!=restorationMark || World.anyInstalled()
                || sts1solver.drive.Driver.isInstalled() || !engineRoot.equals(position()))
            return stop("mismatch","mismatch","复核不一致，已停止执行 · "+why,false);
        snapshotCounters=tactics.counters();
        tactics.release();
        tactics=null;
        if(eligible(best)) return stop("verified",best.reason,"新路线复核失败，保留已复核胜局",false);
        if(Solver.guardLatched()) return stop("mismatch","mismatch","内存保护已触发，已停止 · "+why,false);
        Log.warn("Auto discarded numeric replay, starting isolated engine: "+why);
        // Keep spent time and the original grant. Only a new, fully
        // verified engine result may be published from this point on.
        priorWork=0;
        return startEngine();
    }

    private boolean route(long sliceMs) {
        routed=true;
        if(requested==Mode.FAST) return false;
        startSlice=System.nanoTime();
        try {
            restorationMark=restorationErrors();
            engineRoot=position();
            if(requested==Mode.AUTO && sts1solver.modsupport.CombatMods.unsupportedMod()==null) return false;
            return startEngine() || activeNs()>=Math.min(60000L,Math.max(1L,sliceMs))*1000000L;
        } catch(RuntimeException | LinkageError error) {
            World.forceRestore();
            return stop("unsupported","unsupported","兼容检查失败 · "+error,false);
        } finally {
            spent+=System.nanoTime()-startSlice;
            startSlice=0;
        }
    }

    private boolean advanceEngine(long sliceMs) {
        startSlice=System.nanoTime();
        try {
            if(sts1solver.modsupport.CombatMods.engineHookBlocker()!=null || !engineRoot.equals(position()))
                return stop("mismatch","engine","战斗或药水策略已变化，已停止",false);
            if(stopRequested) engine.requestStop();
            engine.alignClock(elapsedMs());
            long grant=Math.max(1,Math.min(Math.min(60000,sliceMs),budgetMs-elapsedMs()));
            engine.advance(grant);
            if(restorationErrors()!=restorationMark || World.anyInstalled() || sts1solver.drive.Driver.isInstalled()
                    || !engineRoot.equals(position()) || engine.replayMismatch()) {
                World.forceRestore();
                return stop("mismatch","engine","引擎复核或现场恢复不一致，已停止",false);
            }
            Solver.Result checked=engine.result();
            if(checked!=null && checked!=best) {
                if(!eligible(checked)) return stop("mismatch","engine","引擎胜局未通过复核",false);
                best=checked;
                best.searchWork=nodes();
                best.searchMillis=measuredMs();
                status="verified";
                publications++;
            }
            if(nodes()!=priorWork) { priorWork=nodes(); lastProgress=elapsedMs(); }
            if(!engine.finished() && !engine.paused()) return false;
            return stop(eligible(best)?"verified":"incomplete","engine",eligible(best)?
                    "引擎胜局已复核，尚未证明最优":engine.paused()?"已保留引擎进度，可继续搜索":"引擎未找到胜局，未证明无解",
                    engine.paused());
        } catch(RuntimeException | LinkageError error) {
            World.forceRestore();
            return stop("mismatch","engine","引擎模拟中止 · "+error,false);
        } finally {
            spent+=System.nanoTime()-startSlice;
            startSlice=0;
        }
    }

    /** Returns true on completion. A paused job returns false without consuming time. */
    public boolean advance(long sliceMs) {
        if(finished || paused) return finished;
        if(!routed) {
            if(stopRequested) return stop("incomplete","pending","已暂停，尚未开始搜索",true);
            if(route(sliceMs)) return finished;
            if(engine!=null) sliceMs=Math.max(1,sliceMs-elapsedMs());
        }
        if(engine!=null) return advanceEngine(sliceMs);
        if(running!=null) {
            NumericSlice slice=running;
            if(!slice.complete) return false;
            running=null;
            spent+=slice.nanos;
            if(slice.error!=null) {
                if(slice.error instanceof VirtualMachineError) throw (VirtualMachineError)slice.error;
                Log.warn("Background search stopped: "+slice.error);
                tactics=null;
                return eligible(best) ? stop("verified",best.reason,"优化已中止，保留已复核胜局",false)
                        : stop("incomplete","numeric","后台推演已中止，未找到复核胜局",false);
            }
            tactics.collectBackground(slice.done,slice.nanos,retained);
            recordProgress();
        }
        // A partial replay is a detached fork between ticks. Park it on
        // stop, without forcing the player to wait for the rest of a line.
        if(background && stopRequested) return pause();
        // An unlimited DFS may already have a winning candidate when the
        // user stops. Lock and replay it before parking the remaining work.
        if(stopRequested && (tactics==null || !tactics.finishCurrentWin())) return pause();
        long remaining=sts1solver.ui.DeepBudget.unlimited(budgetMs)?Long.MAX_VALUE:budgetMs*1000000L-spent;
        // Keep up to 20 ms of the active grant for a final improvement.
        // Never interrupt a native action in the middle of a verification.
        long reserve=remaining==Long.MAX_VALUE?0L:Math.min(20000000L,budgetMs*50000L);
        if(remaining<=reserve && (tactics==null || !tactics.readyToVerify() && !tactics.finishCurrentWin()))
            return pause();
        if(remaining<=reserve || stopRequested) remaining=Math.max(remaining,1000000L);
        if(dispatch(remaining-reserve)) return false;
        startSlice=System.nanoTime();
        long sliceNs=Math.min(60000L,Math.max(1L,sliceMs))*1000000L;
        // A locked final check may outlast its reserve. Never grant extra
        // search time, but keep slicing that check at normal frame cadence.
        long end=startSlice+(background && tactics!=null && tactics.readyToVerify()
                ?sliceNs:Math.min(remaining,sliceNs));
        try {
            if(tactics==null) tactics=new NativeTactics();
            startedAt=System.currentTimeMillis()-spent/1000000L;
            long grantEnd=remaining==Long.MAX_VALUE?Long.MAX_VALUE:startSlice+remaining;
            Solver.Result candidate=tactics.advance(root,startedAt,end,retained,grantEnd,reserve,background);
            recordProgress();
            if(tactics.pending) {
                // Submit immediately after import rather than wasting a frame.
                if(background) dispatch(grantEnd==Long.MAX_VALUE?Long.MAX_VALUE:grantEnd-reserve-System.nanoTime());
                return false;
            }
            if("unsupported".equals(tactics.outcome))
                return stop("unsupported","unsupported","暂不支持此局面 · "+tactics.detail(),false);
            if(tactics.rejected!=0) return rejectedReplay();
            if(tactics.proved())
                return stop("provenLoss","proved","当前规则和用药限制下已证明无胜解",false);
            if(candidate!=null) {
                if(!eligible(candidate) || retained!=null && !Solver.better(candidate,retained))
                    return stop("mismatch","mismatch","复核结果与所选路线不一致",false);
                // Later publications must still beat the carried win under
                // the current prices, even after an intermediate improvement.
                candidate.compareBeltWins=retained!=null && retained.compareBeltWins;
                best=candidate;
                best.totalExpansions=tactics.expanded;
                best.passes=passes;
                best.searchWork=workNodes();
                best.searchMillis=measuredMs();
                publications++;
                if(!stopRequested && tactics.canContinue() && "vanilla".equals(tactics.outcome)
                        && (grantEnd==Long.MAX_VALUE || System.nanoTime()<grantEnd-reserve)) {
                    // Publish on the game thread. Resume this same frontier,
                    // with all validation time charged against the same grant.
                    retained=best;
                    refinePass=false;
                    status="verified";
                    path=candidate.reason;
                    detail="胜局已复核，继续优化中";
                    tactics.resumeNumeric();
                    return false;
                }
                return stop("verified",candidate.reason,tactics.atCeiling()?
                        "胜局已复核，达到当前数值模型的收益上界":tactics.exhausted()?
                        "胜局已复核，当前数值模型内已穷尽分支":"胜局已复核，尚未证明最优",
                        stopRequested && tactics.canContinue());
            }
            if(stopRequested && tactics.canContinue()) return pause();
            if(refinePass && tactics.canContinue()) {
                refinePass=false;
                tactics.resumeNumeric();
                passes++;
                return false;
            }
            if(eligible(best)) return stop("verified",best.reason,"未找到更优路线，保留已复核胜局",false);
            if(tactics.canContinue()) {
                // Keep using the current grant while an unexplored numeric
                // frontier remains. Only user stop or time exhaustion parks it.
                tactics.resumeNumeric();
                passes++;
                return false;
            }
            return stop("incomplete",tactics.unfinishedPath(),"暂未找到胜局，未证明无解",false);
        } catch(RuntimeException | LinkageError error) {
            World.forceRestore();
            Log.warn("Numeric job stopped: "+error);
            return tactics!=null && tactics.attempts>0 ?
                    stop("mismatch","mismatch","复核失败，已停止执行 · "+error,false) :
                    stop("unsupported","unsupported","数值规则未覆盖 · "+error,false);
        } finally {
            spent+=System.nanoTime()-startSlice;
            startSlice=0;
        }
    }

    private void recordProgress() {
        if(tactics.generated!=priorWork) {
            priorWork=tactics.generated;
            lastProgress=elapsedMs();
        }
    }
}
