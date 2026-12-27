package sts1solver.search;

import sts1solver.mirror.World;
import sts1solver.util.Log;

/**
 * A resumable job scheduled between frames on the game thread. The short
 * finish, compact planner and native fallback share one deadline. Every
 * candidate delivered by the planner is replayed in a private game world.
 * The native fallback uses the ordinary portfolio or a widening single
 * session for expensive battles. Refinement retains a verified incumbent.
 */
public final class QuickSession {

    /** B171: the first rung, unchanged -- the short pass that gives a usable answer fast. */
    private static final int NARROW_BEAM = 10;

    private final World root;
    private final int nodeLimit;
    private boolean inspectBound, inspectTactics;
    private NativeTactics tactics;
    private String gate="disabled";
    /** Diagnostic categories only. The retained answer can originate in a
     * previous search. Never report it as work a refinement just performed. */
    public String planningSummary() {
        String check=tactics==null ? gate : tactics.stage();
        return "gate="+check+" path="+path+" retained="+(retained!=null && best==retained);
    }
    public String tacticalCounters() { return tactics==null?"":tactics.counters(); }
    private BoundedFinish bound;
    private java.util.List<Action> lastPreview;
    private String path = "beam";
    public String searchPath() { return path; }
    public boolean planning() { return inspectTactics && tactics!=null && tactics.pending; }
    public sts1solver.fast.TurnPlanner.Estimate estimate() { return planning() ? tactics.estimate() : null; }
    public String estimatePotionName() { return planning() ? tactics.estimatePotionName() : ""; }
    public boolean refining() { return retained!=null; }
    /** m00448: not final -- resume() hands the job a whole new round of budget. */
    private long budgetMs;
    private final boolean narrowDeep;
    /** B119: not final -- a paused span is handed back instead of being billed to the budget. */
    private long startedAt = System.currentTimeMillis();
    private long rateStartNs = System.nanoTime();

    private Solver.PortfolioSession portfolio;
    /* B177 (user m23168, option C): ONE session runs the whole ladder. The narrow rung and every
     * wider rung used to be separate Sessions built from the same root, so each rung re-expanded
     * the layers the previous one had already run. The session now widens in place: same frontier,
     * same layer, same visited table; a wider beam only means the parked lines come back. */
    private PotionTieredSession session;
    private Solver.Result best;
    private Solver.Result retained;
    private int finishedNodes;
    private int finishedExpansions;
    /** B171: the ladder, cached once per job (ascending, first widening rung first). */
    private int[] beams;
    private boolean finished;
    /**
     * m00448 (user m00448 #1): the job stopped (or ran out of budget) with work left. The tree stays
     * alive in {@code session}/{@code portfolio} and {@link #resume(long)} continues it; {@link #best}
     * holds the pause snapshot (the best complete line), so the panel still hands out an answer.
     */
    private boolean paused;
    private long pausedAt;
    /** m00448: milliseconds granted by 继续 presses (panel: "本轮 +Ns"). */
    private long extraMs;
    private int resumeCount;
    private volatile boolean stopRequested;

    // Heartbeat: when the node counter last moved. A long stall means the engine is stuck inside one
    // settlement (a card or power that loops), which is exactly what the panel must say instead of
    // looking frozen.
    private int lastNodes;
    private long lastProgressAt = this.startedAt;

    public QuickSession(World world, long budgetMs, boolean narrowDeep) {
        this(world, budgetMs, narrowDeep, !Boolean.getBoolean("sts1solver.disableFast"),
                Integer.getInteger("sts1solver.quickNodes",0));
    }

    /** The benchmark runs both implementations from the same captured world. */
    public QuickSession(World world, long budgetMs, boolean narrowDeep, boolean optimize) {
        this(world,budgetMs,narrowDeep,optimize,0);
    }

    public QuickSession(World world,long budgetMs,boolean narrowDeep,boolean optimize,int nodeLimit) {
        this(world,budgetMs,narrowDeep,optimize,nodeLimit,!Boolean.getBoolean("sts1solver.disablePlanner"));
    }

    public QuickSession(World world,long budgetMs,boolean narrowDeep,boolean optimize,int nodeLimit,boolean plan) {
        this.inspectTactics = optimize && plan;
        if (inspectTactics) gate="not-tried";
        this.nodeLimit = Math.max(0,nodeLimit);
        this.inspectBound = optimize;
        this.root = world;
        this.budgetMs = Math.max(200L, budgetMs);
        this.narrowDeep = narrowDeep;
    }

    /** The caller has rechecked the live position and potion policy. Bypass
     * the first-answer paths and give the native search a fresh budget. */
    public static QuickSession refine(World world,long budgetMs,boolean narrowDeep,int nodeLimit,Solver.Result winner) {
        if (!eligible(winner)) throw new IllegalArgumentException("A verified victory is required");
        QuickSession job=new QuickSession(world,budgetMs,narrowDeep,false,nodeLimit,false);
        job.best=job.retained=winner;
        job.gate="refine";
        return job;
    }

    private static boolean eligible(Solver.Result r) {
        return r!=null && r.win && !r.escaped && r.planVerified && !r.forcedUnsatisfied
                && r.plan!=null && !r.plan.isEmpty() && r.plan.get(r.plan.size()-1).endsInVictory();
    }

    private void adopt(Solver.Result candidate) {
        // Stops and tier changes may yield an incomplete or null candidate.
        // A refinement can replace its previous answer only with a better win.
        if (retained==null || eligible(candidate) && Solver.better(candidate,best)) best=candidate;
    }

    public void requestStop() {
        this.stopRequested = true;
        Solver.PortfolioSession p = this.portfolio;
        if (p != null) {
            p.requestStop();
        }
        if (this.session != null) {
            this.session.requestStop();
        }
    }

    public boolean finished() {
        return this.finished;
    }

    /** m00448: paused with its tree alive -- the next 计算 continues instead of re-searching. */
    public boolean paused() {
        return this.paused;
    }

    /** m00448: how many 继续 presses this job has had. */
    public int resumeCount() {
        return this.resumeCount;
    }

    /** m00448: budget granted by those presses, for the status line. */
    public long extraGrantedMs() {
        return this.extraMs;
    }

    /**
     * m00448 (user m00448 #1): continue a paused job with a whole new budget.
     *
     * <p>The idle span is handed back to the job's own clock (otherwise the first slice would already
     * be over budget), and the extra milliseconds go to the running pass -- the tree, the frontier and
     * every node already expanded are kept.
     */
    public boolean resume(long extraBudgetMs) {
        if (this.finished || !this.paused) {
            return false;
        }
        long now = System.currentTimeMillis();
        long idle = Math.max(0L, now - this.pausedAt);
        long extra = Math.max(0L, extraBudgetMs);
        // Resume the tree FIRST: if it refuses (a job that already converged, or one whose child
        // finished while it was parked), this object must stay paused, otherwise advance() would sit
        // on a paused child forever with no paused() flag to tell the panel to stop showing progress.
        // A stop or timeout before the native beam has no child to resume.
        // A pending planner and the untouched root both remain valid.
        boolean ok = session==null && portfolio==null;
        if (this.session==null && this.portfolio==null && ("phase".equals(path) || "attrition".equals(path))
                && best!=null && !best.win && best.pausedSnapshot) {
            // The retained root has never been mutated. On continuation run
            // the original native search, bypassing the compact planner.
            path="beam";
            ok=true;
        }
        if (this.session != null) {
            ok = this.session.resume(extra);
        }
        if (this.portfolio != null) {
            ok = this.portfolio.resume(extra);
        }
        if (!ok) {
            Log.warn("quick resume (m00448): the tree refused to resume; the job stays paused");
            return false;
        }
        this.paused = false;
        this.stopRequested = false;
        this.startedAt += idle;
        this.rateStartNs += idle * 1000000L;
        if (this.lastProgressAt != 0L) {
            this.lastProgressAt = now;
        }
        this.budgetMs += extra;
        this.extraMs += extra;
        ++this.resumeCount;
        Log.info("quick resume (m00448): +#" + this.resumeCount + " +" + extra + "ms totalBudget="
                + this.budgetMs + "ms");
        return true;
    }

    public Solver.Result result() {
        return this.best;
    }

    /** Finished tiers and a retained refinement winner are already replayed.
     * Reading either is safe between slices and never initiates a replay. */
    public Solver.Result verifiedWinner() {
        Solver.Result r = session != null ? session.result() : portfolio != null ? portfolio.result() : null;
        if (eligible(r) && (!eligible(best) || Solver.better(r, best))) return r;
        return eligible(best) ? best : null;
    }

    public long budgetMs() {
        return this.budgetMs;
    }

    /**
     * B119 (m02060): do not bill the search for time the game spent paused.
     *
     * <p>Every deadline in here is {@code System.currentTimeMillis() - startedAt}: shifting the
     * start (and the heartbeat, or a long pause would read as a stall) forward by the paused span
     * is the whole fix. The running pass gets the same shift.
     */
    public void compensatePause(long ms) {
        if (ms <= 0L) {
            return;
        }
        this.startedAt += ms;
        this.rateStartNs += ms * 1000000L;
        if (this.lastProgressAt != 0L) {
            this.lastProgressAt += ms;
        }
        if (this.session != null) {
            this.session.compensatePause(ms);
        }
        if (this.portfolio != null) {
            this.portfolio.compensatePause(ms);
        }
    }

    public long elapsedMs() {
        return System.currentTimeMillis() - this.startedAt;
    }

    /** Preserve sub-millisecond solves for the speed readout without changing deadlines. */
    public double measuredMs() {
        return Math.max(0L, System.nanoTime() - rateStartNs) / 1000000.0;
    }

    public int nodes() {
        int n = this.finishedNodes;
        if (this.portfolio != null) {
            n += this.portfolio.nodes();
        }
        if (this.session != null) {
            n += this.session.nodes();
        }
        if (n != this.lastNodes) {
            this.lastNodes = n;
            this.lastProgressAt = System.currentTimeMillis();
        }
        return n;
    }

    /** Displayed work includes compact candidate states even when a native
     * fallback follows. Those states do not consume the native node cap. */
    public long workNodes() {
        return (long)nodes() + (tactics == null ? 0 : tactics.generated);
    }

    /** Harness hook (B177): rungs the single session was given (1 = no widening ladder). */
    public int rungsForTest() {
        return this.session == null ? 0 : this.session.rungs();
    }

    /** Harness hook (B177): rung the single session is on (0 = still the narrow rung). */
    public int rungForTest() {
        return this.session == null ? -1 : this.session.rung();
    }

    /** P2-11b: nodes of the pass currently running (the panel shows total AND this pass). */
    public int passNodes() {
        if (this.portfolio != null) {
            return this.portfolio.passNodes();
        }
        return this.session == null ? 0 : this.session.passNodes();
    }

    /**
     * B115 (m00748): the best line this job can show right now, without replaying it.
     *
     * <p>Null until some pass holds a line. Costs one small copy and never touches the live world;
     * the panel calls it at most once per slice.
     */
    public java.util.List<Action> previewPath() {
        java.util.List<Action> path = this.session != null ? this.session.bestPath() : null;
        if (path != null) {
            return path;
        }
        if (this.portfolio != null) {
            path = this.portfolio.previewPath();
            if (path != null) {
                return path;
            }
        }
        if (this.best == null || this.best.plan == null || this.best.plan.isEmpty()) {
            return null;
        }
        java.util.ArrayList<Action> out = new java.util.ArrayList<Action>(this.best.plan.size());
        for (Solver.Step step : this.best.plan) {
            out.add(step.action);
        }
        return out;
    }

    /**
     * B120 (m02336): whether the line {@link #previewPath()} holds already reaches victory. Same
     * order of preference as the path itself; false when nothing is held.
     */
    public boolean previewWin() {
        if (this.session != null && this.session.bestPath() != null) {
            return this.session.bestIsWin();
        }
        if (this.portfolio != null) {
            return this.portfolio.previewWin();
        }
        return this.best != null && this.best.win;
    }

    /**
     * B118 (m01978): expected HP cost of {@link #previewPath()}, in the same order of preference.
     *
     * <p>Comes from the node the winning pass is holding, so it is the search's own number, not a
     * replay: no sandbox work on the render thread. -1 when nothing is held.
     */
    public int previewHpLoss() {
        if (this.session != null && this.session.bestPath() != null) {
            return this.session.bestHpLoss();
        }
        if (this.portfolio != null) {
            int hp = this.portfolio.previewHpLoss();
            if (hp >= 0) {
                return hp;
            }
        }
        return this.best == null ? -1 : this.best.hpLoss;
    }

    /**
     * B173 (user m21300): expected cost of {@link #previewPath()} on the shared ruler (growth,
     * post-combat heal and loot credited), in the same order of preference as the path itself.
     * The panel prints THIS number, so a line the search prefers cannot print a bigger cost than
     * the line it replaced.
     */
    public int previewNetHpLoss() {
        if (this.session != null && this.session.bestPath() != null) {
            return this.session.bestNetHpLoss();
        }
        if (this.portfolio != null) {
            int net = this.portfolio.previewNetHpLoss();
            if (net >= 0) {
                return net;
            }
        }
        return this.best == null ? -1 : Solver.netOf(this.best);
    }

    /**
     * P2-11b: copy the job-wide numbers onto the answer. The panel counts every pass, so a result
     * that only knew its own pass would look like a different (smaller) search than the panel.
     */
    private void stampTotals() {
        if (this.best == null || this.best==retained) {
            return;
        }
        this.best.totalNodes = this.finishedNodes
                + (this.portfolio == null ? 0 : this.portfolio.nodes())
                + (this.session == null ? 0 : this.session.nodes());
        this.best.totalExpansions = this.finishedExpansions
                + (this.portfolio == null ? 0 : Math.max(0, this.portfolio.expansions()))
                + (this.session == null ? 0 : Math.max(0, this.session.expansions()));
        this.best.passes = Math.max(1, this.passes());
    }

    /** Expanded states per second so far; 0 while the first slice is still running. */
    public long nodesPerSecond() {
        long ms = this.elapsedMs();
        if (ms < 200L) {
            return 0L;
        }
        return workNodes() * 1000L / ms;
    }

    /** Milliseconds since the node counter last moved. */
    public long stalledMs() {
        this.nodes();
        return System.currentTimeMillis() - this.lastProgressAt;
    }

    public int bestActions() {
        if (this.best != null) {
            return this.best.plan.size();
        }
        return this.session == null ? 0 : this.session.bestActions();
    }

    public int layers() {
        if (this.portfolio != null) {
            return 0;
        }
        return this.session == null ? 0 : this.session.layersRun();
    }

    /** Short human description of the current pass, shown under the progress lines. */
    public String phase() {
        if (this.finished) {
            return "done";
        }
        if (planning())
            return "推演中 · 已检查 " + tactics.generated + " 个候选";
        if (!this.narrowDeep) {
            return this.portfolio == null ? "准备中" : this.portfolio.phase();
        }
        if (this.session == null) {
            return "准备中";
        }
        // P7d: the potion-worldline hint now also belongs to the tier layout (the default again),
        // so the panel keeps showing which potion ceiling is running.
        String h = this.session.hint();
        String body;
        if (this.session.cellMode()) {
            // P7b: a cell is a single beam, so the in-place "widened to rung N" text would be wrong.
            return this.session.phase();
        }
        if (this.session.rung() > 0) {
            body = "加宽搜 beam=" + this.session.beamWidth() + "（第 "
                    + (this.session.rung() + 1) + "/" + this.session.rungs() + " 档）";
        } else {
            body = "窄深搜 beam=" + NARROW_BEAM + " layers=" + this.session.layersRun();
        }
        return h.isEmpty() ? body : h + " \u00b7 " + body;
    }

    /**
     * P7b: the potion-worldline hint the status line shows, e.g. {@code 药水 ≤1 瓶（2/3）· beam 28
     * （2/4 档）}. Empty before a session exists and in the tier-order rollback, so nothing is added.
     */
    public String potionHint() {
        if (this.portfolio != null) {
            return this.portfolio.hint();
        }
        return this.session == null ? "" : this.session.hint();
    }

    /**
     * P9 (user m00005): hand the 跳过 press to the tiered job. False when there is nothing to jump to
     * (no job yet, no tier left, or only one tier). A PAUSED job is skipped too (m00500): the pause is
     * waiting for a way forward, and 跳过 is one.
     *
     * <p>The tier ladder lives in {@link PotionTieredSession}: the narrow-deep job holds it directly,
     * every ordinary fight holds it inside {@link Solver.PortfolioSession}. Both paths are forwarded
     * here -- before, only the narrow one was, so the panel saw no tiers on ordinary fights and greyed
     * the 跳过/切换 buttons out (user m00432).
     */
    public boolean skipTier() {
        return this.skipTier0(false);
    }

    /**
     * m01680 (user m01680 #1): 跳过 pressed on a STOPPED job -- jump one tier and stay stopped.
     * The parked tree is not thrown away, so every tier answer it holds survives (user m01591);
     * only the next 计算 starts the new tier for real.
     */
    public boolean skipTierHolding() {
        return this.skipTier0(true);
    }

    private boolean skipTier0(boolean hold) {
        if (this.finished) {
            return false;
        }
        // m00500 (user m00500 #1): ask the child FIRST. It is the one that may refuse (nothing to jump
        // to), and a refusal must leave this wrapper -- including the paused flag -- exactly as it was.
        boolean wasPaused = this.paused;
        boolean ended;
        Solver.Result now;
        if (this.session != null) {
            if (!this.session.canSkipTier()) {
                return false;
            }
            ended = hold ? this.session.skipTierHolding() : this.session.skipTier();
            now = this.session.result();
        } else if (this.portfolio != null) {
            if (!this.portfolio.canSkipTier()) {
                return false;
            }
            // P9 (user m00711): PortfolioSession.skipTier() answers "the ladder ran out", NOT "the
            // press was handled". Reading the old unconditional true as "ended" finished the job on
            // every 跳过, so the freshly built next tier was never advanced (B225).
            ended = this.portfolio.skipTier(hold) && this.portfolio.finished();
            now = this.portfolio.result();
        } else {
            return false;
        }
        if (wasPaused) {
            // The child was un-paused by skipTier(); mirror that here and hand the idle span back so
            // the panel's "已用 Ns" (and the next tier's slice) excludes the time spent paused.
            long idle = Math.max(0L, System.currentTimeMillis() - this.pausedAt);
            this.paused = false;
            this.pausedAt = 0L;
            this.startedAt += idle;
            this.rateStartNs += idle * 1000000L;
            if (this.lastProgressAt != 0L) {
                this.lastProgressAt = System.currentTimeMillis();
            }
            Log.info("quick skip: unpaused by the skip (m00500) idle=" + idle + "ms");
        }
        if (ended) {
            adopt(now);
            this.stampTotals();
            this.finished = true;
        } else if (hold) {
            // m01680: the child was un-paused by its own skip; put the stop back so the panel keeps
            // saying 已停止 and nothing runs until the player asks. The idle span above was already
            // handed back, so the next tier's budget does not pay for the time spent stopped.
            this.paused = true;
            this.pausedAt = System.currentTimeMillis();
            Log.info("quick skip (held): tier=" + this.tierIndex() + " still paused");
        }
        return true;
    }

    /** P9 (user m00711): why the ladder ended ("" while it still runs); see PotionTieredSession. */
    public String endWhy() {
        if (this.session != null) {
            return this.session.endWhy();
        }
        return this.portfolio == null ? "" : this.portfolio.endWhy();
    }

    /** P9: is there a tier left to jump to right now? */
    public boolean canSkipTier() {
        if (this.finished) {
            return false;
        }
        if (this.session != null) {
            return this.session.canSkipTier();
        }
        return this.portfolio != null && this.portfolio.canSkipTier();
    }

    public int tiers() {
        if (this.session != null) {
            return this.session.tiers();
        }
        return this.portfolio == null ? 0 : this.portfolio.tiers();
    }

    public int tierIndex() {
        if (this.session != null) {
            return this.session.tierIndex();
        }
        return this.portfolio == null ? 0 : this.portfolio.tierIndex();
    }

    public boolean tierRunning(int i) {
        if (this.session != null) {
            return this.session.tierRunning(i);
        }
        return this.portfolio != null && this.portfolio.tierRunning(i);
    }

    public Solver.Result tierResult(int i) {
        if (this.session != null) {
            return this.session.tierResult(i);
        }
        return this.portfolio == null ? null : this.portfolio.tierResult(i);
    }

    /** B230: the merged (cheap, no replay) answer of tier i. */
    public Solver.Result tierMergedResult(int i) {
        if (this.session != null) {
            return this.session.tierMergedResult(i);
        }
        return this.portfolio == null ? null : this.portfolio.tierMergedResult(i);
    }

    /** B230: did the ladder stop before tier i (an earlier tier already won for free)? */
    public boolean tierNotRun(int i) {
        if (this.session != null) {
            return this.session.tierNotRun(i);
        }
        return this.portfolio != null && this.portfolio.tierNotRun(i);
    }

    /** B230: is tier i the paused tier? */
    public boolean tierPaused(int i) {
        if (this.session != null) {
            return this.session.tierPaused(i);
        }
        return this.portfolio != null && this.portfolio.tierPaused(i);
    }

    /** B230: nodes tier i spent so far (the running tier included). */
    public int tierExplored(int i) {
        if (this.session != null) {
            return this.session.tierExplored(i);
        }
        return this.portfolio == null ? 0 : this.portfolio.tierExplored(i);
    }

    /** B230: the running tier holds a line that drinks exactly its potion count. */
    public boolean tierHasExact(int i) {
        if (this.session != null) {
            return this.session.tierHasExact(i);
        }
        return this.portfolio != null && this.portfolio.tierHasExact(i);
    }

    /** B230: that exact-count line is a win. */
    public boolean tierExactWin(int i) {
        if (this.session != null) {
            return this.session.tierExactWin(i);
        }
        return this.portfolio != null && this.portfolio.tierExactWin(i);
    }

    /** B230: that exact-count line's net HP loss. */
    public int tierExactNet(int i) {
        if (this.session != null) {
            return this.session.tierExactNet(i);
        }
        return this.portfolio == null ? 0 : this.portfolio.tierExactNet(i);
    }

    public boolean tierConverged(int i) {
        if (this.session != null) {
            return this.session.tierConverged(i);
        }
        return this.portfolio != null && this.portfolio.tierConverged(i);
    }

    public boolean tierSkipped(int i) {
        if (this.session != null) {
            return this.session.tierSkipped(i);
        }
        return this.portfolio != null && this.portfolio.tierSkipped(i);
    }

    public String tierText() {
        if (this.session != null) {
            return this.session.tierText();
        }
        return this.portfolio == null ? "" : this.portfolio.tierText();
    }

    /** Read both independent projections during one install. Never run an
     * action on this root, even when the short finish has to be verified. */
    private void inspectOpening() {
        if (!BoundedFinish.safeMods()) {
            gate="mods";
            inspectTactics=false;
            return;
        }
        root.install();
        try {
            bound=BoundedFinish.inspectInstalled(inspectTactics);
            if (!inspectTactics || tactics!=null || bound!=null && bound.hasCandidate()) return;
            NativeTactics initial=new NativeTactics();
            if (initial.inspectInstalled()) tactics=initial;
            else {
                gate=initial.stage();
                inspectTactics=false;
            }
        } finally {
            root.uninstall();
        }
    }

    private boolean finishAtBound() {
        if (finished || paused || stopRequested) return false;
        try {
            Solver.Result candidate = null;
            if (inspectBound) {
                inspectBound = false;
                inspectOpening();
                if (bound != null) candidate = bound.candidate(root, startedAt);
            } else if (bound != null && previewWin() && previewHpLoss() == 0) {
                java.util.List<Action> preview = previewPath();
                if (preview == null || preview.equals(lastPreview)) return false;
                lastPreview = preview;
                candidate = bound.verify(root, preview, startedAt, nodes(), "bound");
            }
            if (candidate == null) return false;
            path = candidate.reason;
            best = candidate;
            finished = true;
            return true;
        } catch (RuntimeException | LinkageError ex) {
            bound = null;
            World.forceRestore();
            Log.warnEvery("bound", 30000L, "Fast route unavailable; continuing beam: " + ex);
            return false;
        }
    }

    public boolean advance(long sliceMs) {
        // B170 follow-up: a sliced advance is one continuous sandbox window; World install/uninstall
        // nested pushes stay balanced via ConsoleMute depth. The solver.log file is not filtered.
        sts1solver.mirror.SfxMute.beginSession();
        sts1solver.util.ConsoleMute.push();
        try {
            if (this.finished) {
                return true;
            }
            if (this.paused) {
                return false;
            }
            long left = remaining();
            if (session==null && portfolio==null && (stopRequested || left==0L))
                return pauseBeforeBeam();
            if (left==0L) requestStop(); // the child must snapshot its own frontier
            long sliceEnd=System.nanoTime()+Math.max(1L,Math.min(left,Math.min(sliceMs,60000L)))*1000000L;
            if (finishAtBound()) return true;
            if (!stopRequested && System.nanoTime()>=sliceEnd)
                return session==null && portfolio==null && remaining()==0L ? pauseBeforeBeam() : false;
            if (inspectTactics && !stopRequested) {
                if(tactics==null) tactics=new NativeTactics();
                try {
                    Solver.Result candidate=tactics.advance(root,startedAt,sliceEnd);
                    if(tactics.pending) return remaining()==0L ? pauseBeforeBeam() : false;
                    if(candidate!=null && (candidate.win || !sts1solver.ui.DeepBudget.unlimited(budgetMs)
                            && !Boolean.getBoolean("sts1solver.continueNoWin"))) {
                        best=candidate;
                        path=candidate.reason;
                        if(candidate.pausedSnapshot) {
                            paused=true;
                            pausedAt=System.currentTimeMillis();
                            return false;
                        }
                        finished=true;
                        return true;
                    }
                } catch (RuntimeException | LinkageError ex) {
                    tactics.release();
                    World.forceRestore();
                    Log.warnEvery("tactics",30000L,"Planner unavailable, continuing beam: "+ex);
                } finally {
                    if(!tactics.pending) {
                        inspectTactics=false;
                        tactics.release();
                    }
                }
            }
            // Charge the bound check and planner once. Carry only the unused
            // time into the fallback, including the very first native slice.
            left = remaining();
            if (left==0L && session==null && portfolio==null) return pauseBeforeBeam();
            long remainingNanos=sliceEnd-System.nanoTime();
            if(remainingNanos<=0L && !stopRequested) return false;
            sliceMs=Math.max(1L,Math.min(left,remainingNanos/1000000L));
            if (!this.narrowDeep) {
                if (this.portfolio == null) {
                    this.portfolio = new Solver.PortfolioSession(this.root, left, nodeLimit);
                }
                if (this.stopRequested) {
                    this.portfolio.requestStop();
                }
                if (!this.portfolio.advance(sliceMs)) {
                    if (this.portfolio.paused()) {
                        // m00448: a pause still hands out the best COMPLETE line (the old stop behaviour),
                        // it just is not the end of the job.
                        adopt(this.portfolio.result());
                        this.stampTotals();
                        this.paused = true;
                        this.pausedAt = System.currentTimeMillis();
                    }
                    return false;
                }
                adopt(this.portfolio.result());
                this.finished = true;
                return true;
            }
            if (this.session == null) {
                // B177: one session for the whole ladder. P7 (user m00001): that ladder now repeats once
                // per potion tier, inside PotionTieredSession; the narrow rung keeps its unlimited node
                // count, and each tier still widens in place (Session.widenToNextRung).
                int[] widen = this.widenBeams();
                int[] ladder = new int[widen.length + 1];
                ladder[0] = NARROW_BEAM;
                System.arraycopy(widen, 0, ladder, 1, widen.length);
                this.session = new PotionTieredSession(this.root, ladder, Limits.layers(), left, nodeLimit);
            }
            if (this.stopRequested) {
                this.session.requestStop();
            }
            if (!this.session.advance(sliceMs)) {
                if (this.session.paused()) {
                    adopt(this.session.result());
                    this.stampTotals();
                    this.paused = true;
                    this.pausedAt = System.currentTimeMillis();
                }
                return false;
            }
            adopt(this.session.result());
            this.stampTotals();
            this.finished = true;
            return true;
        } finally {
            sts1solver.mirror.SfxMute.endSession();
            sts1solver.util.ConsoleMute.pop();
        }
    }

    /**
     * B177: how many passes the job has run (1 while the narrow rung is still going). Read by the
     * gate and by the panel; a pass is a rung, and the rungs now share one session.
     */
    public int passes() {
        if (this.portfolio != null) {
            // B179: the portfolio is a ladder inside one session now, so a pass is a rung here too.
            return this.portfolio.passes();
        }
        return this.session == null ? 0 : this.session.passes();
    }

    /**
     * B171: the widening ladder, ascending, strictly wider than the first rung, capped by the
     * configured {@link Limits#beam()} so "unlimited" reaches 256 instead of stopping at 40.
     */
    private int[] widenBeams() {
        if (this.beams != null) {
            return this.beams;
        }
        int top = Math.max(NARROW_BEAM + 1, Limits.beam());
        int[] candidates = new int[] {28, 64, top};
        java.util.Arrays.sort(candidates);
        int[] out = new int[candidates.length];
        int n = 0;
        for (int i = 0; i < candidates.length; ++i) {
            int b = candidates[i];
            if (b <= NARROW_BEAM || (n > 0 && out[n - 1] == b)) {
                continue;
            }
            out[n++] = b;
        }
        this.beams = java.util.Arrays.copyOf(out, n);
        return this.beams;
    }

    private boolean pauseBeforeBeam() {
        paused=true;
        pausedAt=System.currentTimeMillis();
        return false;
    }

    private long remaining() {
        // Preserve the sentinel: even one millisecond less changes the
        // unlimited search's final rung into a node-capped search.
        if (sts1solver.ui.DeepBudget.unlimited(budgetMs)) return budgetMs;
        return Math.max(0L, budgetMs - Math.max(0L, elapsedMs()));
    }
}
