/*
 * Decompiled with CFR 0.152.
 */
package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import sts1solver.drive.Driver;
import sts1solver.mirror.Digest;
import sts1solver.mirror.World;
import sts1solver.search.Action;
import sts1solver.search.EscapePolicy;
import sts1solver.search.GrowthCredit;
import sts1solver.search.Legal;
import sts1solver.search.PostCombatHealing;
import sts1solver.util.Log;

public final class Solver {
    // The game engine has one simulation thread. The harness selects the
    // pre-refactor or new search before (never during) each entire job.
    static boolean accelerated = !Boolean.getBoolean("sts1solver.disableSearchOpt");
    // v030 already used the accelerated engine but still collapsed separated
    // copies. Only the old side of the paired benchmark requests that rule.
    static boolean legacyHandOrder;

    public static void benchmarkMode(boolean enable) {
        benchmarkMode(enable, false);
    }

    public static void benchmarkMode(boolean enable, boolean legacyOrder) {
        accelerated = enable;
        legacyHandOrder = legacyOrder;
        profile = new Profile();
        fastRebuilds = fastRebuildFallbacks = 0;
    }

    public static String benchmarkCounters() {
        return " forkUs="+profile.fork/1000+" applyUs="+profile.apply/1000
                +" digestUs="+profile.digest/1000+" transfers="+profile.transfers
                +" cut="+profile.cut+" parkedCut="+profile.parkedCut+" certificates="+profile.certificates
                +" rebuilds="+fastRebuilds+" fallbacks="+fastRebuildFallbacks;
    }
    private static final int CHOICE_OPTIONS = 2;
    /**
     * P2-8: how many extra layers to keep searching after the first winning line. The reference
     * project keeps refining while the baseline is not a proven zero-damage win and budget remains
     * (CombatSolver-main `docs\archive\strategy\beam-width-portfolio.md`), it does not stop at the
     * first win either. Eight layers is enough to matter in one fight without spending the whole
     * budget on a fight that is already won.
     */
    public static final int REFINE_LAYERS = 8;
    /**
     * A3 (docs/SEARCH-OPTIONS.md §7.2): a node pushed out of the beam used to be dropped forever
     * (`continue`), which is exactly the "浅层打分把可能最优的路线永久排除了" the user objected to.
     * Such nodes are now parked in a deferred list (path + score only, never a World) and promoted
     * later with whatever budget is left, so beam position decides ORDER, not EXISTENCE.
     */
    private static final int DEFERRED_LIMIT = 2000;
    /**
     * How many parked nodes one search may re-materialize (each costs depth x apply).
     *
     * <p>P2-41 (user m19889 "6条世界线是不是太少了"): this used to be a flat ceiling of 6, which threw
     * away almost the whole parking lot even when minutes of budget were left. It is now the FLOOR of
     * an adaptive limit computed by {@link #promotionLimit(long)} from the budget actually left and
     * the measured cost of the promotions this session already ran. A fixed count is still the
     * answer when there is no budget, and {@link #setPromotionLimitOverride(int)} pins it for gates.
     */
    private static final int MAX_PROMOTIONS = 6;
    /** P2-41: ceiling of the adaptive limit (each promotion replays a whole line, so not unbounded). */
    private static final int MAX_PROMOTIONS_CAP = 60;
    /** m00420: "not computed yet" for the signed HP value of a result (see {@link #netValueOf}). */
    static final int NO_NET = Integer.MIN_VALUE;
    /** P2-41: cost guess for the first promotion of a session, before anything was measured. */
    private static final long PROMOTE_COST_GUESS_MS = 150L;
    /** P2-41: weight of the newest measurement in the moving average. */
    private static final double PROMOTE_COST_WEIGHT = 0.4;
    /**
     * P2-41: a promotion is only worth doing if the search AFTER it gets a real slice of budget.
     * The replay itself measures 1-2 ms (shallow paths), but a 1 ms search on the rebuilt state is
     * worthless, so every promotion is charged at least this much.
     */
    private static final long MIN_PROMOTION_SLICE_MS = 250L;
    private static volatile double promoteCostMs;
    private static volatile int promoteCostSamples;
    private static volatile int promotionLimitOverride;
    /** Below this much leftover budget a promotion cannot pay for itself. */
    private static final long MIN_PROMOTION_MS = 60L;
    /** Promotion recurses into solveInternal; one level is enough, deeper would re-defer forever. */
    private static final int MAX_PROMOTION_DEPTH = 1;
    private static final ThreadLocal<Integer> PROMOTION_DEPTH = new ThreadLocal<Integer>();
    /** B44: below this much leftover time, continuing the deepest line is not worth starting. */
    private static final long MIN_EXTEND_MS = 800L;
    /** B44: fraction of the budget kept back from promotions for the "finish the fight" step. */
    private static final long EXTEND_RESERVE_DIV = 4L;
    /** B44: how many times one search may continue the deepest line (each shrinks the budget). */
    private static final int MAX_EXTEND_DEPTH = 6;
    private static final ThreadLocal<Integer> EXTEND_DEPTH = new ThreadLocal<Integer>();
    /** B44: whether the line handed back was walked to the end of the battle. */
    private static final ThreadLocal<Boolean> LINE_FINISHED = new ThreadLocal<Boolean>();
    /**
     * B78 (user m21889): where the last replay stopped matching the plan, or -1 when it walked the
     * whole line. The plan is printed only if this is -1 and the step count matches, otherwise the
     * panel would promise a win that came from the exploration tree while showing a shorter line.
     */
    private static final ThreadLocal<Integer> REPLAY_FAILED_AT = new ThreadLocal<Integer>() {
        @Override
        protected Integer initialValue() {
            return Integer.valueOf(-1);
        }
    };
    private static final ThreadLocal<String> REPLAY_FAILED_ON = new ThreadLocal<String>() {
        @Override
        protected String initialValue() {
            return "";
        }
    };

    /** Index of the step the last {@link #replay(World, List)} could not reproduce, or -1. */
    public static int lastReplayFailedAt() {
        return REPLAY_FAILED_AT.get().intValue();
    }

    /** Label of the action at {@link #lastReplayFailedAt()}, or "". */
    public static String lastReplayFailedOn() {
        return REPLAY_FAILED_ON.get();
    }

    /**
     * B79 (user m22205-3): WHY the last replay failed, bucketed -- "not-offered: …" / "not-settled:
     * …" / "not-in-hand: …". The log needs the bucket, not just a stack trace: a line that cannot be
     * reproduced for "the screen never came up" is our timing, one for "the screen does not offer
     * that card" is the plan (or the model) being wrong.
     */
    private static final ThreadLocal<String> REPLAY_FAILURE = new ThreadLocal<String>() {
        @Override
        protected String initialValue() {
            return "";
        }
    };

    public static String lastReplayFailure() {
        return REPLAY_FAILURE.get();
    }
    /** A3 switch, for the gate that has to show the difference between parking and dropping. */
    private static boolean deferredEnabled = true;

    public static void setDeferredEnabled(boolean enabled) {
        deferredEnabled = enabled;
    }

    public static boolean deferredEnabled() {
        return deferredEnabled;
    }

    /**
     * B215 (user m00993): the deterministic birth noise of one line, in rank points.
     *
     * <p>Taken from the board digest, so it is a property of the STATE and not of the order the
     * candidates were generated in: two paths that reach the same board draw the same value (which is
     * what the dedupe table already assumes), and the plan cache stays keyed on the same digest.
     * Magnitude comes from {@code search.lineNoise} (default 300, 0 disables B215's noise entirely).
     */
    static int lineNoise(String digest) {
        int magnitude = Limits.lineNoise();
        if (magnitude <= 0 || digest == null) {
            return 0;
        }
        int h = digest.hashCode();
        h ^= h >>> 16;
        h *= 0x7feb352d;
        h ^= h >>> 15;
        h *= 0x846ca68b;
        h ^= h >>> 16;
        return Math.floorMod(h, 2 * magnitude + 1) - magnitude;
    }

    /**
     * B215: the bucket a parked line is replayed in -- where it was parked and how it opened.
     *
     * <p>Two actions, not one: with one the seal line still shared its bucket with every other
     * "sarira first" line and stayed at the bottom of that bucket. Two makes each opening its own
     * bucket, so the round-robin in {@link #sortDeferred} guarantees it one replay before any opening
     * gets a second.
     */
    private static String deferredBucket(Deferred d) {
        StringBuilder sb = new StringBuilder(24);
        sb.append(d.layer).append('|');
        if (d.path != null) {
            for (int i = 0; i < d.path.size() && i < 2; ++i) {
                Action a = d.path.get(i);
                if (i > 0) {
                    sb.append('/');
                }
                sb.append(a == null || a.label == null ? "?" : a.label);
            }
        }
        return sb.toString();
    }

    /** P2-41: measured cost of ONE promotion (moving average), 0 before anything was measured. */
    public static double promotionCostMs() {
        return promoteCostMs;
    }

    public static int promotionCostSamples() {
        return promoteCostSamples;
    }

    /** P2-41: record how long replaying one parked candidate actually took. */
    public static void notePromotionCost(long ms) {
        if (ms < 0L) {
            return;
        }
        synchronized (Solver.class) {
            if (promoteCostSamples <= 0) {
                promoteCostMs = ms;
            } else {
                promoteCostMs = promoteCostMs * (1.0 - PROMOTE_COST_WEIGHT) + ms * PROMOTE_COST_WEIGHT;
            }
            ++promoteCostSamples;
        }
    }

    /** P2-41: forget the measurements (a new game has a different machine state). */
    public static void resetPromotionStats() {
        synchronized (Solver.class) {
            promoteCostMs = 0.0;
            promoteCostSamples = 0;
            promotionLimitOverride = 0;
        }
    }

    /** P2-41: pin the limit for a gate (0 restores the adaptive rule). */
    public static void setPromotionLimitOverride(int n) {
        promotionLimitOverride = Math.max(0, n);
    }

    /**
     * P2-41: how many parked candidates this search may re-run, given the budget it has left.
     *
     * <p>Each promotion replays its whole line from the root, so the affordable count is
     * {@code (remaining / 2) / cost}: half the leftover budget may go to the parking lot, the other
     * half stays for finishing the line. Below {@link #MAX_PROMOTIONS} it never goes down, above
     * {@link #MAX_PROMOTIONS_CAP} it never goes up. With no budget left it is the old flat 6.
     */
    /**
     * B103: the reason no parked candidate was replayed, from the counters {@code promote()} kept.
     *
     * <p>Ordered by what the player can do about it: a fidelity gap and the shared parked-pass
     * ceiling are worth reporting separately from the layer cap, which is just the configured
     * limit. Never returns "" -- an unexplained zero would put the panel back where it started.
     */
    public static String parkedRefusal(int depth, int earlier, int dup, int rebuild) {
        return parkedRefusal(depth, earlier, dup, rebuild, 0);
    }

    /**
     * B107: the same reason, with the lines skipped because a step of theirs cannot be replayed.
     *
     * <p>These are not "retried later": a rebuild is deterministic, so a step the plan has no answer
     * for fails for every line that reaches it. They are skipped by name instead.
     */
    public static String parkedRefusal(int depth, int earlier, int dup, int rebuild, int poisoned) {
        if (poisoned > 0) {
            return poisoned + " 条被挤掉的线要走一个无法重放的动作（本搜索已确认那一步缺答案），跳过；"
                    + "另有 " + rebuild + " 条重建不回当时的状态（不再重试）";
        }
        if (rebuild > 0) {
            return rebuild + " 条被挤掉的线重建不回当时的状态（保真缺口，不是预算问题；不再重试）";
        }
        if (depth > 0 && earlier == 0 && dup == 0) {
            return "被挤掉的线全部在层数上限之外（调高层数才能看）";
        }
        if (earlier > 0 && dup == 0) {
            return earlier + " 条属于更早的层，且当前不允许回放更早的层";
        }
        if (dup > 0 && earlier == 0 && depth == 0) {
            return "这些线本次已经回放过了";
        }
        return "没有任何一条命中回放条件（depth=" + depth + " earlier=" + earlier
                + " duplicate=" + dup + " rebuild=" + rebuild + "）";
    }

    public static int promotionLimit(long remainingMs) {
        int override = promotionLimitOverride;
        if (override > 0) {
            return override;
        }
        if (remainingMs <= 0L) {
            return Limits.promotions();
        }
        double cost = promoteCostMs > 0.0 ? promoteCostMs : PROMOTE_COST_GUESS_MS;
        double perPromotion = Math.max(cost, (double) MIN_PROMOTION_SLICE_MS);
        long affordable = (long) (remainingMs * 0.5 / perPromotion);
        int limit = (int) Math.min((long) Math.max(MAX_PROMOTIONS_CAP, Limits.promotionCap()), affordable);
        return Math.max(Limits.promotions(), limit);
    }
    /**
     * A1 (docs/SEARCH-OPTIONS.md §3.5): optional short-rollout re-ranking of the beam frontier.
     *
     * <p>The static score ranks candidates by the state reached after ONE action; it cannot see
     * that a slightly worse-looking state has a much better follow-up. With this switch on, the
     * best `2 x beam` candidates of each layer are re-scored by playing one greedy action on a
     * throwaway fork and reading the result, then re-ordered. It only changes ORDER, never the
     * verdict: every number still comes from the real engine (JUDGMENT.md R10), and the switch
     * defaults OFF until an on/off experiment proves it pays for itself.
     */
    public static final int ROLLOUT_REFINE_FACTOR = 2;
    private static volatile boolean rolloutOn = Boolean.parseBoolean(System.getProperty("sts1solver.search.rollout", "false"));
    private static volatile long rolloutMs = 0L;
    private static volatile int rolloutCalls = 0;

    public static void setRolloutEnabled(boolean on) {
        rolloutOn = on;
    }

    public static boolean rolloutEnabled() {
        return rolloutOn;
    }

    /** Milliseconds spent inside rollout probes since the last reset (experiment only). */
    public static long rolloutMs() {
        return rolloutMs;
    }

    public static int rolloutCalls() {
        return rolloutCalls;
    }

    public static void resetRolloutStats() {
        rolloutMs = 0L;
        rolloutCalls = 0;
    }

    /**
     * One-ply greedy rollout: fork, play the single most useful action, read the state back.
     * The policy is deliberately dumb (hit the weakest living monster, else use anything untargeted,
     * else end the turn) because its ONLY job is to break ties better than the static score.
     */
    static int rolloutScore(World base) {
        long t0 = System.nanoTime();
        World probe = null;
        boolean installed = false;
        int result = Integer.MIN_VALUE;
        try {
            probe = base.fork();
            probe.install();
            installed = true;
            int hp0 = Solver.hp();
            int gold0 = Solver.playerGold();
            List<Action> actions = Legal.actions();
            Action greedy = Solver.greedyRolloutAction(actions);
            if (greedy != null) {
                Legal.apply(greedy);
                if (Driver.selectionKind() != Driver.SelectionKind.NONE) {
                    Driver.resolveSelectionHeuristically();
                }
            }
            int hp1 = Solver.hp();
            int gold1 = Solver.playerGold();
            boolean win = hp1 > 0 && Solver.monstersDead();
            boolean dead = hp1 <= 0;
            result = Solver.score(Math.max(0, hp0 - hp1), 0, win, dead, 1,
                    Solver.monsterHp(), Solver.block(), Solver.aliveCount(), 0, gold1 - gold0);
        }
        catch (Throwable throwable) {
            result = Integer.MIN_VALUE;
        }
        finally {
            if (installed) {
                try {
                    probe.uninstall();
                }
                catch (Throwable throwable) {
                    // Best-effort cleanup inside a finally-style block; the result the caller asked
                    // for is already computed, and a failed uninstall is reported by the world check.
                }
            }
        }
        rolloutMs += (System.nanoTime() - t0) / 1000000L;
        ++rolloutCalls;
        return result;
    }

    private static Action greedyRolloutAction(List<Action> actions) {
        if (actions == null || actions.isEmpty()) {
            return null;
        }
        int[] hps = Solver.monsterHps();
        Action end = null;
        Action untargeted = null;
        Action targeted = null;
        int weakest = Integer.MAX_VALUE;
        for (int i = 0; i < actions.size(); ++i) {
            Action a = actions.get(i);
            if ("end".equals(a.kind)) {
                if (end == null) {
                    end = a;
                }
                continue;
            }
            if (a.targetIndex >= 0 && a.targetIndex < hps.length) {
                if (hps[a.targetIndex] > 0 && hps[a.targetIndex] < weakest) {
                    weakest = hps[a.targetIndex];
                    targeted = a;
                }
            }
            else if (untargeted == null) {
                untargeted = a;
            }
        }
        if (targeted != null) {
            return targeted;
        }
        if (untargeted != null) {
            return untargeted;
        }
        return end;
    }

    /**
     * Re-rank the first `count` candidates of an already statically sorted layer by rollout score.
     * The rest of the list keeps its static order, so this can only permute the head of the layer.
     */
    static void rerankByRollout(List<Node> nodes, int count) {
        int k = Math.min(count, nodes.size());
        if (k < 2) {
            return;
        }
        final java.util.Map<Node, Integer> refined = new java.util.IdentityHashMap<Node, Integer>();
        for (int i = 0; i < k; ++i) {
            Node node = nodes.get(i);
            refined.put(node, Integer.valueOf(Solver.rolloutScore(node.world)));
        }
        List<Node> head = new ArrayList<Node>(nodes.subList(0, k));
        Collections.sort(head, new Comparator<Node>() {
            @Override
            public int compare(Node a, Node b) {
                int ra = refined.get(a).intValue();
                int rb = refined.get(b).intValue();
                if (ra != rb) {
                    return rb - ra;
                }
                if (a.rank != b.rank) {
                    return b.rank - a.rank;
                }
                if (a.score != b.score) {
                    return b.score - a.score;
                }
                return a.digest.compareTo(b.digest);
            }
        });
        for (int i = 0; i < k; ++i) {
            nodes.set(i, head.get(i));
        }
    }

    /**
     * P2-11b: soft heap ceiling for the wide beam, in MB. Measured long runs peak at 1.7-2.0GB
     * because the widest pass (beam=128) keeps 128 fully cloned Worlds; on a machine with a small
     * heap that is an OOM rather than a slow search. When the used heap crosses this line the
     * widest pass narrows to {@link #GUARDED_BEAM} for its next layer, which loses candidates but
     * converges instead of dying.
     *
     * <p>B72 (user m20740): this used to default to a flat 1400MB. This machine has a 6.9GB heap
     * (physical 31.2GB), so any search that touched 1.4GB stayed pinned at beam=48 for the whole
     * fight; on the two-slime fight that threw away the defensive line and returned a 7-HP
     * "race the monster" line the player beat by hand. An unpinned guard now follows the JVM:
     * {@link #HEAP_LIMIT_AUTO_PCT}% of {@code Runtime.maxMemory()}. Set the property
     * `-Dsts1solver.heapLimitMb=N` to pin it, or 0 to switch the guard off.
     */
    public static volatile long heapLimitMb = Long.getLong("sts1solver.heapLimitMb", -1L);
    /** B72: share of {@code Runtime.maxMemory()} the unpinned guard may use. */
    public static final long HEAP_LIMIT_AUTO_PCT = 65L;
    /** Below this configured beam the guard does nothing: 32-wide passes are already cheap. */
    public static final int GUARD_MIN_BEAM = 64;
    /** Beam the widest pass falls back to while the heap is over the limit (48 = 3/8 of 128). */
    public static final int GUARDED_BEAM = 48;
    /** B59: release the narrowed beam only below this percentage of the limit (hysteresis). */
    public static final long GUARD_RELEASE_PCT = 65L;

    /** Used heap in MB (what the panel can show; the JVM has no cheaper honest number). */
    public static long heapUsedMb() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) >> 20;
    }

    /**
     * The ceiling actually in force: the pinned property value (0 = guard off), or a share of the
     * real heap when nothing was pinned (B72).
     */
    public static long effectiveHeapLimitMb() {
        if (heapLimitMb >= 0L) {
            return heapLimitMb;
        }
        long maxMb = Runtime.getRuntime().maxMemory() >> 20;
        if (maxMb <= 0L) {
            return 0L;
        }
        return Math.max(256L, maxMb * HEAP_LIMIT_AUTO_PCT / 100L);
    }

    /**
     * The beam the truncation code should really use this layer. Pure apart from the heap read, so
     * a gate can pin `heapLimitMb` and assert both branches without allocating gigabytes.
     */
    public static int effectiveBeam(int configured) {
        // P2-58: the beam tier caps whatever a profile asked for (LOW 45, HIGH 96, unlimited 256);
        // the heap guard below can still narrow it, because memory is a fact and a setting is a wish.
        int tier = Limits.beam();
        if (configured > tier) {
            configured = tier;
        }
        long limit = effectiveHeapLimitMb();
        if (limit <= 0L || configured < GUARD_MIN_BEAM) {
            return configured;
        }
        long used = heapUsedMb();
        if (!guardLatched) {
            if (used <= limit) {
                return configured;
            }
            guardLatched = true;
            return Math.min(configured, GUARDED_BEAM);
        }
        // B59: the collector routinely frees a gigabyte between two layers, so a plain "used > limit"
        // test flipped 128 -> 48 -> 128 -> 48 inside one second (the elite fight logged exactly that).
        // Stay narrowed until the heap is comfortably down again.
        if (used * 100L < limit * GUARD_RELEASE_PCT) {
            guardLatched = false;
            return configured;
        }
        return Math.min(configured, GUARDED_BEAM);
    }

    /**
     * B72 (user m20740): replay parked candidates from EARLIER layers as well, not only the layer
     * that just dried up. False restores the old layer-locked rule, which is what the two-slime
     * fight ran into (kept=270, promoted=0). Kept switchable so a gate can A/B the change.
     */
    public static volatile boolean replayEarlier = true;

    public static void setReplayEarlier(boolean on) {
        replayEarlier = on;
    }

    /** Latch state of the heap guard (B59); reset at the start of every search. */
    private static volatile boolean guardLatched;

    public static boolean guardLatched() {
        return guardLatched;
    }

    public static void resetGuards() {
        guardLatched = false;
        deferredPhaseStarted = 0L;
        deferredCapped = false;
        // B107: "this step cannot be replayed" is a fact about THIS search; a new search re-learns it.
        rebuildPoison.clear();
        rebuildPoisonList.clear();
        promotedSkippedPoisoned = 0;
    }

    /*
     * B59: "no live branch left, so try the parked candidates" is where an unwinnable elite fight
     * spent 12 of its 15 seconds (4186 nodes + 2000 deferred, then no win anyway). The parked phase
     * is a bonus pass, not the proof, so it gets its own wall-clock ceiling.
     *
     * <p>B103: that ceiling is now charged per pass and scaled to the pass's own budget
     * ({@link #parkedCapFor(long)}), because one search runs several profiles in a row and a single
     * shared latch silently starved every profile after the first. The panel no longer offers a
     * deeper button to escape it (B43): the refusal reason itself is shown instead
     * ({@link PlanText#parkedNote(boolean, int, int, String)}).
     */
    public static volatile long deferredPhaseMs = Long.getLong("sts1solver.deferredPhaseMs", 6000L);
    private static volatile long deferredPhaseStarted;
    private static volatile boolean deferredCapped;

    /** Start the clock the first time a search falls back to its parked candidates. */
    public static void deferredPhaseBegin() {
        if (deferredPhaseStarted == 0L) {
            deferredPhaseStarted = System.currentTimeMillis();
        }
    }

    /** True once the parked-candidate pass has used its ceiling. */
    public static boolean deferredPhaseExpired() {
        if (deferredPhaseMs <= 0L || deferredPhaseStarted == 0L) {
            return false;
        }
        return System.currentTimeMillis() - deferredPhaseStarted > deferredPhaseMs;
    }

    public static boolean deferredPhaseCapped() {
        return deferredCapped;
    }

    /** Marks (and logs once) that the parked pass was cut short. */
    public static void deferredPhaseCap() {
        if (!deferredCapped) {
            deferredCapped = true;
            Log.warn("deferred phase: capped at " + deferredPhaseMs
                    + "ms -- no live branch was left, the parked candidates are the only work left;"
                    + " the result is a survival line, not proof the fight is lost");
        }
    }
    /**
     * B103 (user m03616): the ceiling belongs to ONE pass, not to the whole search. The panel runs
     * several search profiles back to back inside one resetGuards window; the old static latch let
     * profile 1 spend the only 6 seconds and left profiles 2..4 promoting nothing while the log said
     * "kept=2000 promoted=0 budgetLeftMs=2886" -- thousands of parked lines and 3 seconds left to
     * spend them with. A parked pass may now use min(deferredPhaseMs, a quarter of that pass' own
     * budget): the B59 protection (no single parked pass eats the run) survives, and every profile
     * gets its own shot instead of inheriting an empty clock.
     */
    public static long parkedCapFor(long passBudgetMs) {
        long cap = deferredPhaseMs;
        if (passBudgetMs > 0L) {
            cap = Math.min(cap <= 0L ? Long.MAX_VALUE : cap, Math.max(500L, passBudgetMs / 4L));
        }
        return cap;
    }

    /** Marks (and logs once) that one pass' parked work was cut short, naming that pass' ceiling. */
    public static void deferredPhaseCap(long capMs) {
        if (!deferredCapped) {
            deferredCapped = true;
            Log.warn("deferred phase: capped at " + capMs
                    + "ms for this pass -- no live branch was left, the parked candidates are the only"
                    + " work left; the result is a survival line, not proof the fight is lost");
        }
    }

    private static Profile profile = new Profile();

    // ---- B170 (user m20332): name the microSteps that cost more than a slice ------------------
    // The frame budget is checked BETWEEN microSteps (Session.advance), so one expensive step is
    // exactly one long frame. The 2026-11-09 22:22 elite log showed a 40ms slice plan with ~1/s
    // frames of 500-700ms and no evidence of what those steps were; this measures them instead of
    // guessing (loot = PostCombatLoot.settle, which runs inside the step for every winning child).
    /** B170: a slice the player can feel, even when its individual steps look cheap. */
    private static final long SLOW_SLICE_US = 120000L;

    private static final long SLOW_STEP_US = 60000L;
    private static final int SLOW_STEP_LOG_CAP = 40;
    private static int slowSteps;
    private static int slowLogged;
    private static long slowWorstMs;
    private static String slowWorstWhat = "-";
    /** Time spent inside PostCombatLoot.settle for this search (part of the step's own work). */
    private static long lootNanos;

    private static final Map<String, Integer> EXPAND_FAILURES = new LinkedHashMap<String, Integer>();

    private Solver() {
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    /** Last limits line written to the log, so a search only reports a settings change once. */
    private static String loggedLimits = "";

    /**
     * P2-58: say out loud which caps this search runs with. The player edits settings.txt by hand,
     * so without this line there is no way to tell "the tier did not apply" from "the fight was easy".
     */
    static void logLimits() {
        try {
            String line = sts1solver.search.Limits.describe();
            if (!line.equals(Solver.loggedLimits)) {
                Solver.loggedLimits = line;
                Log.info(line);
            }
        } catch (Throwable t) {
            // a settings read must never break a search
        }
    }

    /** Public solving never dispatches a game-backed beam. The legacy
     * width and layer arguments remain for source compatibility. */
    public static Result solve(World world, int width, int layers, long ms) {
        return QuickSession.solve(world,ms);
    }

    public static Result solvePortfolio(World world, long ms) {
        return QuickSession.solve(world,ms);
    }

    /** Explicit offline oracle for differential tests only. */
    public static Result solveMirrorForProbe(World world, int n, int n2, long l) {
        Solver.resetGuards();
        Solver.logLimits();
        // B219 (user m00005): a search that starts on the second of the two A20 act-3 bosses takes
        // the second boss as ITS fight (a new snapshot); a search that starts while the first is
        // still alive keeps the fight's snapshot, so the first kill still ends the line.
        BossSplit.noteSearchStart();
        try {
            Result result = Solver.solveInternal(world, n, n2, l, 0);
            return result;
        }
        finally {
            World.forceRestore();
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static Result solveMirrorPortfolioForProbe(World world, long l) {
        // B59: a parked-candidate ceiling belongs to ONE search. Without this reset the static clock
        // survived the previous search and the next one gave up on its parked work in the first layer.
        Solver.resetGuards();
        Solver.logLimits();
        BossSplit.noteSearchStart();
        try {
            Result result = Solver.solvePortfolioInternal(world, l);
            return result;
        }
        finally {
            World.forceRestore();
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    /**
     * P2-8: the beam profiles tried in order, narrow-and-fast first, wide-and-deep last. Same list
     * for the blocking and the sliced portfolio, so "compute" and "deep" run one algorithm and
     * only differ in how much budget they are given (merging the two entry points, user m06154).
     */
    /**
     * B44: the layer cap is a safety net, not a stopping rule (user m13104: "打六火我要条件最好的
     * 战斗路线，要打完打赢；实在赢不了才给最长路线"). A cap of 32/64/96 truncated a Hexaghost fight
     * halfway (the boss was still at 74/264 HP and the panel showed no further steps), because a
     * fight can need 20+ turns = 60+ layers. The real limit is the budget, and the digest set already
     * makes revisiting a state impossible, so a large cap here only guards against a runaway loop.
     */
    /**
     * B146 (user m11490): one gold is worth 80 score points, and spending gold costs the same -- the
     * same rate the growth book used to price gold at (25 gold = 1 HP, 1 HP = 2000 points), but now a
     * direct, always-on term instead of an out-of-combat budget. Measured against the fight's opening
     * gold, so a line that gains 50 gold is worth +4000 and a line that pays 30 gold loses 2400.
     */
    public static final int GOLD_POINTS = 80;
    public static final int MAX_SEARCH_LAYERS = 400;

    /**
     * P2-58: the layer cap comes from the settings tiers (settings.txt {@code limits=low|high|
     * unlimited}), so widening the search is a setting, not a rebuild. HIGH is the historical value.
     */
    private static int[][] portfolioProfiles() {
        int layers = Limits.layers();
        // B172 (user m21118): the widest profile used to be the literal 128, so under
        // limits=unlimited the Boss ladder (QuickSession, Limits.beam()=256) searched wider than
        // an ordinary fight did. It is a ceiling now: never narrower than the historical 128, and
        // never narrower than Limits.beam(). Read per call so a settings change is picked up.
        int top = Math.max(128, Limits.beam());
        return new int[][]{
                {10, layers, 0},
                {28, layers, 0},
                {64, layers, 0},
                {top, layers, 0}};
    }

    /** Test hook: the profile table the search really uses (B172 gate S232). */
    public static int[][] portfolioProfilesForTest() {
        return Solver.portfolioProfiles();
    }
    /** B179 shares; P7's tier driver reuses the same split for the rung ladders inside a tier. */
    static final int[] PORTFOLIO_SHARES = new int[]{35, 25, 25, 15};

    private static Result solvePortfolioInternal(World world, long l) {
        // B179 (user m23836): the four beams share ONE session. This used to build a fresh Session
        // per member from the same root, so the narrow member's expansions were redone -- same
        // boards, same children, same order -- by every wider member. Now a wider rung continues
        // from the layer the previous one reached; only the time/node share per rung remains, via
        // {@code deadlines} (the historical 35/25/25/15).
        long started = System.currentTimeMillis();
        int[][] profiles = Solver.portfolioProfiles();
        // P7 (user m00001): the ladder is now the LADDER INSIDE one potion tier; the tiers themselves
        // (0 potions, 1 potion, ... K) are run by PotionTieredSession and merged on net HP.
        int[] ladder = new int[profiles.length];
        for (int i = 0; i < profiles.length; i++) {
            ladder[i] = profiles[i][0];
        }
        PotionTieredSession session = new PotionTieredSession(world, ladder, profiles[0][1], l, 0);
        long deadline = started + l;
        while (!session.advance(Math.max(4L, deadline - System.currentTimeMillis()))) {
            // A paused tier returns false until an explicit resume. This blocking
            // call has no resumer: return its snapshot instead of spinning forever.
            if (session.paused()) break;
            if (System.currentTimeMillis() > deadline + 2000L) {
                session.requestStop();
            }
        }
        return session.result();
    }

    /** B179: the beams of the portfolio after the narrow rung (the ladder of the shared session). */
    private static int[] rungBeams(int[][] profiles) {
        int[] beams = new int[Math.max(0, profiles.length - 1)];
        for (int i = 1; i < profiles.length; ++i) {
            beams[i - 1] = profiles[i][0];
        }
        return beams;
    }

    /**
     * B179: cumulative wall-clock deadline per rung, from the historical shares of the job budget
     * ({@link #PORTFOLIO_SHARES}). Entry 0 is the narrow rung's deadline, the last is the whole budget.
     */
    static long[] rungDeadlines(int rungs, long budgetMs) {
        long[] out = new long[rungs];
        long cumulative = 0L;
        for (int i = 0; i < rungs; ++i) {
            cumulative += budgetMs * (long)PORTFOLIO_SHARES[Math.min(i, PORTFOLIO_SHARES.length - 1)] / 100L;
            out[i] = cumulative;
        }
        return out;
    }

    /** Compare a general planner's selected win before and after replay.
     * A provisional opening can arrive before the regular guide establishes
     * its HP floor. In a price conflict the guide has already ruled out
     * cheaper wins below that floor. Do not reinstate them during publication. */
    static boolean improvesPublished(sts1solver.fast.VictoryOrder order, int loss, int price,
                                     int used, int gold, int growth, int curses, boolean priceConflict, Result old) {
        return improvesPublished(order,loss,price,used,gold,growth,curses,priceConflict,old,null);
    }

    static boolean improvesPublished(sts1solver.fast.VictoryOrder order, int loss, int price,
                                     int used, int gold, int growth, int curses, boolean priceConflict,
                                     Result old, sts1solver.fast.vanilla.BattlePlanner.Result route) {
        int prior = netValueOf(old);
        // A win carried across a belt edit is an independent alternative.
        // The new guide's HP floor cannot override the player's SMART prices.
        if (!old.compareBeltWins && !(old.multipleSmart && price<old.potionHpSpent)
                && order == sts1solver.fast.VictoryOrder.HP_FIRST && growth <= old.growthHp) {
            if (loss > prior || loss == prior && used > old.potionsUsed) return false;
            if (priceConflict && growth == old.growthHp && price > old.potionHpSpent && loss < prior)
                return true;
        }
        int comparison=order.compare(loss, price, used, gold, 0, growth, curses, prior, old.potionHpSpent,
                old.potionsUsed, old.goldDelta, 0, old.growthHp, old.curses);
        return comparison<0 || comparison==0 && route!=null && old.verifiedRoute!=null &&
                route.compareRetained(old.verifiedRoute)>0;
    }

    /** B171: package-visible so a sliced job (QuickSession) can merge passes the same way. */
    static boolean better(Result result, Result result2) {
        if (result2 == null) {
            return result != null;
        }
        if (result == null) {
            return false;
        }
        if (result.forcedUnsatisfied != result2.forcedUnsatisfied) return !result.forcedUnsatisfied;
        if (result.planVerified != result2.planVerified) return result.planVerified;
        if (result.win && !result.escaped && result2.win && !result2.escaped) {
            if (result.planVerified && "vanilla".equals(result.reason))
                return improvesPublished(result.order, netValueOf(result), result.potionHpSpent,
                        result.potionsUsed, result.goldDelta, result.growthHp, result.curses, result.priceConflict,
                        result2, result.verifiedRoute);
            return result.order.compare(netValueOf(result), result.potionHpSpent, result.potionsUsed,
                    result.goldDelta, result.predictedTurns, result.growthHp, result.curses,
                    netValueOf(result2), result2.potionHpSpent, result2.potionsUsed, result2.goldDelta,
                    result2.predictedTurns, result2.growthHp, result2.curses) < 0;
        }
        return CombatObjective.compare(result.win, result.escaped, netValueOf(result), result.potionHpSpent,
                result.potionsUsed, result.predictedTurns, result2.win, result2.escaped,
                netValueOf(result2), result2.potionHpSpent, result2.potionsUsed, result2.predictedTurns) < 0;
    }

    // A victory uses the same SMART potion estimates here and in the portfolio merge.
    private static boolean preferNode(Node a, Node b) {
        if (b == null) return true;
        if (!a.win && !b.win) return a.score > b.score;
        if (a.win != b.win) return a.win;
        if (a.engineRank!=null && b.engineRank!=null)
            return sts1solver.fast.VictoryOrder.HP_FIRST.compare(
                    a.hpLoss-a.postHeal,a.potionCost(),usedBy(a)+a.deathSaves,0,a.turn,a.engineRank.growth,a.engineRank.curses,
                    b.hpLoss-b.postHeal,b.potionCost(),usedBy(b)+b.deathSaves,0,b.turn,b.engineRank.growth,b.engineRank.curses)<0;
        return CombatObjective.compare(true, false, a.hpLoss-a.postHeal, a.potionCost(), usedBy(a)+a.deathSaves, a.turn,
                true, false, b.hpLoss-b.postHeal, b.potionCost(), usedBy(b)+b.deathSaves, b.turn) < 0;
    }

    private static int usedBy(Node n) {
        return n.potionsUsed >= 0 ? n.potionsUsed : Solver.potionUses(n.path);
    }

    /**
     * B227 (user m01039): the best of the complete lines of a run, ignoring absent tiers.
     *
     * <p>{@link #better} is package-private, and the panel (sts1solver.Gameplay) has to merge the
     * per-tier answers a stopped ladder left behind, so it needs the same ordering here.
     */
    public static Result bestOf(Result[] results) {
        Result best = null;
        if (results == null) {
            return null;
        }
        for (Result r : results) {
            if (r != null && better(r, best)) {
                best = r;
            }
        }
        return best;
    }

    /** Compatibility overloads. Potion arguments now count bottles, not their estimated HP value. */
    /** Old signature, kept for the gates: no post-combat heal. */
    public static int compareRoutes(boolean win, boolean escaped, int deathSaves,
                                    int hpLoss, int potionHp, int turns, int layers,
                                    boolean win2, boolean escaped2, int deathSaves2,
                                    int hpLoss2, int potionHp2, int turns2, int layers2) {
        return Solver.compareRoutes(win, escaped, deathSaves, hpLoss, 0, potionHp, turns, layers,
                win2, escaped2, deathSaves2, hpLoss2, 0, potionHp2, turns2, layers2);
    }

    public static int compareRoutes(boolean win, boolean escaped, int deathSaves,
                                    int hpLoss, int postHeal, int potionHp, int turns, int layers,
                                    boolean win2, boolean escaped2, int deathSaves2,
                                    int hpLoss2, int postHeal2, int potionHp2, int turns2, int layers2) {
        return CombatObjective.compare(win, escaped, win && !escaped ? hpLoss-postHeal : hpLoss, potionHp, turns,
                win2, escaped2, win2 && !escaped2 ? hpLoss2-postHeal2 : hpLoss2, potionHp2, turns2);
    }

    private static void noteExpandFailure(Throwable throwable) {
        String string = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
        Integer n = EXPAND_FAILURES.get(string);
        int n2 = n == null ? 1 : n + 1;
        EXPAND_FAILURES.put(string, n2);
        if (n2 <= 3) {
            Log.warn("expand failed (" + n2 + "x): " + string);
        }
        if (n2 == 1) {
            Log.error("expand failed, stack follows", throwable.getCause() == null ? throwable : throwable.getCause());
        }
    }

    public static void clearExpandFailures() {
        EXPAND_FAILURES.clear();
    }

    public static String expandFailures() {
        StringBuilder stringBuilder = new StringBuilder();
        for (Map.Entry<String, Integer> entry : EXPAND_FAILURES.entrySet()) {
            if (stringBuilder.length() > 0) {
                stringBuilder.append(" | ");
            }
            stringBuilder.append(entry.getValue()).append('x').append(' ').append(entry.getKey());
        }
        return stringBuilder.toString();
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     * Enabled aggressive block sorting
     * Enabled unnecessary exception pruning
     * Enabled aggressive exception aggregation
     */
    /**
     * B124 (user m03444): the cards played so far this turn, in play order, inside the sandbox.
     *
     * <p>GameActionManager clears this list when a new turn starts, so an action that ends a turn
     * gives an empty list on the far side of the call. {@link #recordAutoPlays} treats a list that
     * is not an extension of the one seen before the action as "unknown" and records nothing rather
     * than inventing plays.
     */
    private static java.util.List<String> cardsPlayedNames() {
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        readPlayedNames(out);
        return out;
    }

    private static void readPlayedNames(List<String> out) {
        out.clear();
        try {
            if (AbstractDungeon.actionManager == null
                    || AbstractDungeon.actionManager.cardsPlayedThisTurn == null) {
                return;
            }
            for (Object o : AbstractDungeon.actionManager.cardsPlayedThisTurn) {
                out.add(o instanceof AbstractCard ? ((AbstractCard) o).name : "");
            }
        } catch (Throwable ignored) {
            // a sandbox that cannot read the list simply records nothing
        }
    }

    /**
     * B128 (user m05245): the turn an action ENDED in, never behind the one it started in.
     *
     * <p>After the fight ends, {@code room.endBattle()} calls {@code actionManager.clear()}, which
     * resets {@code GameActionManager.turn} (measured: 11 -> 1). That number is meaningless once
     * there is no fight, and taken literally it rewinds the plan: the panel drew a "第 1 回合" row
     * after the smoke bomb that left the fight. Clamping keeps every action's span >= 0.
     */
    private static int turnAfterOf(int turnBefore) {
        int t = GameActionManager.turn;
        return t < turnBefore ? turnBefore : t;
    }

    /**
     * B124 (user m03444): store the cards the fight played by itself during one action.
     *
     * <p>The player's own card is played first in almost every case, but an action can also fail to
     * play at all (refused, not offered), so the player's card is dropped by position -- the first
     * new entry that carries the action's card name -- instead of by name alone, or two 防御 (one
     * played by the player, one by the fight) would collapse into one entry.
     */
    private static void recordAutoPlays(Action action, java.util.List<String> before,
                                        java.util.List<String> after) {
        action.autoPlays.clear();
        Solver.recordAutoPlaysInto(action.autoPlays, action.isCard(), action.cardName, before, after);
    }

    /**
     * B135 (user m07728): the same delta, written into a branch's own list.
     *
     * <p>Expansion walks every answer to a selection screen on its own fork, and each answer decides
     * which card the fight then plays by itself (豹指导 -> PlayCardAction -> NewQueueCardAction).
     * Recording only the probe's all-first run and copying it onto every branch (via withChoice) made
     * the panel print the wrong "（自动：…）" card for any branch that answered differently -- and,
     * worse, made autopilot skip the wrong planned step. The list belongs to the branch, so it is
     * recorded per branch here.
     */
    private static void recordAutoPlaysInto(java.util.List<String> out, boolean ownCard, String ownName,
                                            java.util.List<String> before, java.util.List<String> after) {
        if (after.size() <= before.size()) {
            return;
        }
        for (int i = 0; i < before.size(); ++i) {
            if (!before.get(i).equals(after.get(i))) {
                // the turn restarted under us; the delta would be a lie
                return;
            }
        }
        boolean ownSeen = !ownCard;
        for (int i = before.size(); i < after.size(); ++i) {
            String name = after.get(i);
            if (!ownSeen && name.equals(ownName)) {
                ownSeen = true;
                continue;
            }
            if (name != null && !name.isEmpty()) {
                out.add(name);
            }
        }
    }

    /**
     * B135 (user m07728): the action a branch actually carries -- its answer plus the cards the fight
     * played by itself while that answer resolved. Both loop copies (the blocking portfolio and the
     * sliced session) go through here so a choice can never inherit another branch's auto-plays.
     */
    private static Action actionFor(Choice choice, Action action) {
        // B190 (user m01149): a step that answered a screen with NOTHING still has an answer -- the
        // click on 确定. It used to be folded away entirely (no label, no cached answer), so the
        // panel showed a plain 结束回合 and autopilot had nothing to give the picker.
        Action a = (choice.choice.isEmpty() && choice.screenKinds.isEmpty()) ? action
                : action.withChoice(choice.choice, choice.choiceDisplay, choice.choiceUuids,
                        choice.choicePrints, choice.screenKinds);
        a.autoPlays = new ArrayList<String>(choice.autoPlays);
        // B140 (user m09491): the answer travels with the KIND of screen it was written on.
        a.screenKinds = choice.screenKinds;
        // B203: the same for what those screens offered -- the states every branch's screens held.
        a.screenOffered = choice.screenOffered;
        a.previewHp = choice.hp;
        a.previewEnergy = choice.energy;
        return a;
    }

    private static List<Choice> expand(World world, Action action, int n) {
        return Solver.expandCore(world, action, n, true);
    }

    /**
     * B135 (user m07728): the shared walk. {@code applyNow} decides whether the walk applies an
     * Action itself or walks screens an action already queued in the manager opened (the probe's
     * test doubles do the latter, because a mod action cannot be named by the core gates).
     */
    private static List<Choice> expandCore(World world, Action action, int n, boolean applyNow) {
        // B170 follow-up: a single expansion is no longer one indivisible slice. Probe first, then
        // each answer combination is its own transaction in ExpandRun.step(). The blocking callers
        // keep the old behaviour by simply draining the run; Session.advance pauses between steps.
        ExpandRun run = new ExpandRun(world, action, n, applyNow);
        while (!run.step()) {
            // drain for the blocking path and the probe test hooks
        }
        return run.out;
    }

    /**
     * B170 follow-up: the resumable expansion walk. The probe and every answer combination are
     * separate steps; a step always finishes its World install/uninstall before it returns, so a
     * slice may end between steps without leaving a fork installed. The generated order, count
     * and contents of choices are the same as the old single-loop expandCore.
     */
    private static final class ExpandRun {
        final World world;
        final Action action;
        final int n;
        final boolean applyNow;
        final ArrayList<Choice> out = new ArrayList<Choice>();
        final java.util.List<java.util.List<String>> ids = new java.util.ArrayList<java.util.List<String>>();
        final java.util.List<java.util.List<String>> displays = new java.util.ArrayList<java.util.List<String>>();
        final java.util.List<java.util.List<String>> uuids = new java.util.ArrayList<java.util.List<String>>();
        final java.util.List<java.util.List<String>> prints = new java.util.ArrayList<java.util.List<String>>();
        final java.util.List<String> kinds = new java.util.ArrayList<String>();
        // B203 (user m01393): what each screen OFFERED, one entry per screen, laid out exactly like
        // the plan's answer chain so the live walk can compare entry by entry.
        final java.util.List<String> offeredPrints = new java.util.ArrayList<String>();
        private java.util.List<int[]> combos;
        private int nextCombo;
        private int limit;
        // Only a unique non-root world with no outstanding siblings may be
        // consumed. A selection can need an intact parent for other answers.
        private boolean consume;
        private boolean engine;
        private boolean ownFinalAnswer;
        private boolean probeDone;
        private boolean done;

        ExpandRun(World world, Action action, int n, boolean applyNow) {
            this.world = world;
            this.action = action;
            this.n = n;
            this.applyNow = applyNow;
        }

        /** @return true when the probe and every allowed combination have been handled. */
        boolean step() {
            if (this.done) {
                return true;
            }
            if (!this.probeDone) {
                this.probeDone = true;
                this.probe();
                return this.done;
            }
            this.combination();
            return this.done;
        }

        private void probe() {
            // B184: fork/install/apply/readBack/digest/uninstall are charged to the profile, the same
            // split the slow step line prints.
            long forkStart = System.nanoTime();
            World probeWorld = this.consume ? this.world : this.world.fork();
            if (this.consume) ++profile.transfers;
            Solver.profile.fork += System.nanoTime() - forkStart;
            Choice probe = new Choice();
            probe.child = probeWorld;
            boolean installed = false;
            boolean complete = false;
            try {
                long installStart = System.nanoTime();
                probeWorld.install();
                Solver.profile.install += System.nanoTime() - installStart;
                installed = true;
                // B122 (user m02740): both ends of the action are read inside the sandbox.
                if (this.applyNow && this.action != null) {
                    this.action.turnBefore = GameActionManager.turn;
                    this.action.turnAfter = this.action.turnBefore;
                }
                // B124/B165: auto-plays and normalized random are facts about THIS sandbox action.
                long rngBefore = sts1solver.mirror.DiscoveryRandom.count();
                java.util.List<String> playedBefore = Solver.cardsPlayedNames();
                if (this.applyNow && this.action != null) {
                    long applyStart = System.nanoTime();
                    Legal.apply(this.action);
                    Solver.profile.apply += System.nanoTime() - applyStart;
                }
                complete = expandScreens(this.ids, this.displays, this.uuids, this.prints,
                        this.kinds, this.offeredPrints, this.n);
                if (this.applyNow && this.action != null) {
                    this.action.turnAfter = Solver.turnAfterOf(this.action.turnBefore);
                    if (sts1solver.mirror.DiscoveryRandom.count() != rngBefore) {
                        this.action.rngNormalized = true;
                    }
                }
                Solver.recordAutoPlaysInto(probe.autoPlays,
                        this.action != null && this.action.isCard(),
                        this.action != null ? this.action.cardName : "",
                        playedBefore, Solver.cardsPlayedNames());
                // B205/B212: one slot per screen actually found; the option cap is n, not a screen count.
                int[] firstPick = new int[this.ids.size()];
                probe.choice = Solver.joinSegments(this.ids, firstPick);
                probe.choiceDisplay = Solver.joinSegments(this.displays, firstPick);
                probe.choiceUuids = Solver.joinSegments(this.uuids, firstPick);
                probe.choicePrints = Solver.joinSegments(this.prints, firstPick);
                probe.screenKinds = Solver.joinStrings(this.kinds);
                // B208: one entry per screen, never folded -- the plan answers every screen.
                probe.screenOffered = Solver.joinScreens(this.offeredPrints);
                probeWorld.trimPresentation();
                long readBackStart = System.nanoTime();
                probeWorld.readBack();
                Solver.readChoice(probe);
                if(engine) EngineBeam.inspect(probe);
                Solver.profile.readBack += System.nanoTime() - readBackStart;
                // B129: the escape belongs to THIS action, not to the session's best node.
                if (this.action != null) {
                    this.action.escaped = probe.escaped;
                }
                this.out.add(probe);
            } catch (Throwable t) {
                Solver.noteExpandFailure(t);
                World.forceRestore();
                this.done = true;
                return;
            } finally {
                if (installed) {
                    try {
                        long uninstallStart = System.nanoTime();
                        probeWorld.uninstall();
                        Solver.profile.uninstall += System.nanoTime() - uninstallStart;
                    } catch (Throwable ignored) {
                        // the force-restore path already put the live world back
                    }
                }
            }
            if (this.ids.size() == 0) {
                this.done = true;
                return;
            }
            if (!complete) {
                Log.warnEvery("step-incomplete", 5000L, "step "
                        + (this.action == null ? "(already queued)" : this.action.label)
                        + " could not be walked to the end of its screen chain; the action has no branch");
                this.out.clear();
                this.done = true;
                return;
            }
            // P2-57: combinations are generated ONCE for this run; the next combos are handled one
            // per step. The all-first combination was already probed above.
            this.combos = Solver.combinations(this.ids);
            this.limit = Math.max(1, Limits.combos());
            if (this.nextCombo >= this.combos.size() || this.out.size() >= this.limit) {
                this.done = true;
            }
        }

        private void combination() {
            if (this.combos == null || this.nextCombo >= this.combos.size()
                    || this.out.size() >= this.limit) {
                this.done = true;
                return;
            }
            int i = this.nextCombo++;
            int[] pick = this.combos.get(i);
            int screens = this.ids.size();
            // A probe which may open a picker always works on its own fork.
            // Keep the unmodified parent until the final answer tuple. An
            // earlier tuple can fail, so the success count isn't a safe test.
            boolean transfer = ownFinalAnswer && !consume && nextCombo==combos.size();
            long forkStart = System.nanoTime();
            World w = transfer ? this.world : this.world.fork();
            if(transfer) ++profile.transfers;
            profile.fork += System.nanoTime()-forkStart;
            Choice choice = new Choice();
            choice.child = w;
            boolean ok = false;
            try {
                w.install();
                ok = true;
                // B135: record what THIS branch's answer made the fight play, not the probe's auto-plays.
                java.util.List<String> branchPlayedBefore = Solver.cardsPlayedNames();
                if (this.applyNow && this.action != null) {
                    Legal.apply(this.action);
                }
                boolean answered = true;
                java.util.List<String> branchKinds = new java.util.ArrayList<String>();
                // B207: walk offered states in answer order; a shorter branch measures fewer screens.
                java.util.List<String> branchOffered = new java.util.ArrayList<String>();
                for (int s = 0; s < screens && answered; s++) {
                    if (!Driver.pumpUntilSelection(24)) {
                        answered = false;
                        break;
                    }
                    Driver.SelectionKind kind = Driver.selectionKind();
                    branchOffered.add(Solver.stateRun(Driver.selectionCandidates()));
                    answered = Driver.resolveSelectionByNames(
                            this.ids.get(s).get(pick[s]), this.displays.get(s).get(pick[s]),
                            this.uuids.get(s).get(pick[s]), this.prints.get(s).get(pick[s]));
                    if (answered) {
                        branchKinds.add(kind == null ? "" : kind.name());
                    }
                    if (answered && Driver.lastAnswerUnfinished()) {
                        // B153: same unfinished-screen rule as the probe, per branch.
                        answered = false;
                    }
                }
                // B140: a branch is only a step outcome when its last answer finished the chain.
                if (answered && Driver.settleForReplay(12) != Driver.SelectionKind.NONE) {
                    answered = false;
                }
                if (!answered) {
                    Log.warnEvery("screens-branch", 5000L, "a branch left the screen chain unfinished"
                            + " (answer " + Solver.joinSegments(this.ids, pick) + "); it is not a step"
                            + " outcome, so it is not stored");
                } else {
                    Solver.recordAutoPlaysInto(choice.autoPlays,
                            this.action != null && this.action.isCard(),
                            this.action != null ? this.action.cardName : "",
                            branchPlayedBefore, Solver.cardsPlayedNames());
                    w.trimPresentation();
                    w.readBack();
                    Solver.readChoice(choice);
                    if(engine) EngineBeam.inspect(choice);
                    // B208: one answer per screen THIS branch answered, never folded.
                    choice.choice = Solver.joinSegments(this.ids, pick);
                    choice.choiceDisplay = Solver.joinSegments(this.displays, pick);
                    choice.choiceUuids = Solver.joinSegments(this.uuids, pick);
                    choice.choicePrints = Solver.joinSegments(this.prints, pick);
                    choice.screenKinds = Solver.joinStrings(branchKinds);
                    // B203: the screens offered the same list before any answer was given.
                    choice.screenOffered = Solver.joinScreens(this.offeredPrints);
                    this.out.add(choice);
                }
            } catch (Throwable t) {
                Solver.noteExpandFailure(t);
                World.forceRestore();
            } finally {
                if (ok) {
                    try {
                        w.uninstall();
                    } catch (Throwable ignored) {
                        // nothing to put back after a failed install
                    }
                }
            }
            if (this.nextCombo >= this.combos.size() || this.out.size() >= this.limit) {
                this.done = true;
            }
        }
    }

    /**
     * B135 (user m07728) test hook: walk screens an already-queued action opens and report, per
     * branch, "answer => cards the fight played by itself after that answer". The core gates cannot
     * name a mod action, so they queue a test double and read the arrows here -- the same walk the
     * search uses, not a copy of it.
     */
    public static java.util.List<String> expandQueuedAutoForTest(World world, int n) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        java.util.List<Choice> choices = Solver.expandCore(world, null, n, false);
        for (int i = 0; i < choices.size(); i++) {
            Choice c = choices.get(i);
            StringBuilder sb = new StringBuilder();
            sb.append(c.choice);
            sb.append(" => ");
            for (int j = 0; j < c.autoPlays.size(); j++) {
                if (j > 0) {
                    sb.append(',');
                }
                sb.append(c.autoPlays.get(j));
            }
            out.add(sb.toString());
        }
        return out;
    }

    /**
     * B138 (m08865) test hook: apply one action and report every screen the search's own walk sees
     * (with the options on each) plus the digest the walk leaves behind. The user's fight opened a
     * chain of pickers inside one step (an auto-played 豹指导 picks a card, that card opens two
     * grids); this is how a probe can read what the sandbox actually did with that chain.
     */
    public static java.util.List<String> screenWalkForTest(World world, Action action, int n) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        java.util.List<java.util.List<String>> ids = new java.util.ArrayList<java.util.List<String>>();
        java.util.List<java.util.List<String>> displays = new java.util.ArrayList<java.util.List<String>>();
        java.util.List<java.util.List<String>> uuids = new java.util.ArrayList<java.util.List<String>>();
        java.util.List<java.util.List<String>> prints = new java.util.ArrayList<java.util.List<String>>();
        World probeWorld = world.fork();
        boolean installed = false;
        try {
            probeWorld.install();
            installed = true;
            if (action != null) {
                Legal.apply(action);
            }
            Solver.expandScreens(ids, displays, uuids, prints,
                    new java.util.ArrayList<String>(), new java.util.ArrayList<String>(), n);
            out.add("digest: " + Digest.stable(Digest.ofCurrent()));
        } catch (Throwable t) {
            Solver.noteExpandFailure(t);
            World.forceRestore();
            out.add("walk threw: " + t);
            return out;
        } finally {
            if (installed) {
                try {
                    probeWorld.uninstall();
                } catch (Throwable ignored) {
                    // the force-restore path already put the live world back
                }
            }
        }
        for (int i = 0; i < ids.size(); i++) {
            StringBuilder sb = new StringBuilder();
            sb.append("screen ").append(i + 1).append(": ");
            for (int j = 0; j < ids.get(i).size(); j++) {
                if (j > 0) {
                    sb.append(',');
                }
                sb.append(ids.get(i).get(j));
            }
            out.add(sb.toString());
        }
        return out;
    }

    /**
     * Walks the selection screens one action opens and records every option of every screen.
     *
     * <p>Called with the action already applied, on a throwaway world. It answers each screen with
     * its first (best) option just to reach the next one -- those answers are the all-first
     * combination, so the walk doubles as the first branch instead of costing an extra fork.
     *
     * @param ids      filled with, per screen, the card ids of each option
     * @param displays filled with, per screen, the human names of each option
     * @param uuids    filled with, per screen, the uuids of each option
     * @param n        the caller's option count request (a floor for the settings tier)
     */
    private static boolean expandScreens(java.util.List<java.util.List<String>> ids,
                                        java.util.List<java.util.List<String>> displays,
                                        java.util.List<java.util.List<String>> uuids,
                                        java.util.List<java.util.List<String>> prints,
                                        java.util.List<String> kinds,
                                        java.util.List<String> offeredPrints, int n) {
        int maxScreens = Math.max(1, Limits.screens());
        // B212 (user m03920): a picker that reopens with the SAME kind and the SAME cards can only
        // ask the same question again -- answering it a second time cannot move the fight. One log
        // line per walk is enough to say so, and the walk stops instead of recording a 16-deep
        // answer chain that the live game will never ask for.
        String lastScreenKey = null;
        int sameScreen = 0;
        for (int s = 0; s < maxScreens; s++) {
            if (!Driver.pumpUntilSelection(24)) {
                // No picker is waiting: the chain this step opened is finished, and the state that
                // follows is the step's real outcome.
                return true;
            }
            Driver.SelectionKind kind = Driver.selectionKind();
            int cap = Limits.choiceBranches(kind, n);
            List<List<AbstractCard>> options = Driver.selectionOptions(cap);
            if (options == null || options.isEmpty()) {
                // B140: a picker with nothing to record means the answers for this step are
                // incomplete. Half a chain is not a step outcome; say so instead of storing it.
                Log.warnEvery("screens-empty", 5000L, "a " + kind + " screen opened with no option to"
                        + " record; the answers for this step are incomplete");
                return false;
            }
            java.util.List<String> screenIds = new java.util.ArrayList<String>();
            java.util.List<String> screenDisplays = new java.util.ArrayList<String>();
            java.util.List<String> screenUuids = new java.util.ArrayList<String>();
            java.util.List<String> screenPrints = new java.util.ArrayList<String>();
            // B203 (user m01393): the STATE of every card the picker offers, read once with the
            // option list it came from (the order candidates are enumerated in is the order of this
            // string, and that is the index a screenStates entry names).
            java.util.List<com.megacrit.cardcrawl.cards.AbstractCard> offered =
                    Driver.selectionCandidates();
            // B204: the STATE run (not the card-by-card print list) is what a live screen is compared
            // with: same states in any order is the same screen.
            String offeredRun = Solver.stateRun(offered);
            offeredPrints.add(offeredRun);
            String screenKey = kind + "#" + offeredRun + "#" + options.size();
            if (screenKey.equals(lastScreenKey)) {
                if (++sameScreen >= 2) {
                    Log.warnEvery("screens-repeat", 5000L, "the same " + kind + " screen ("
                            + options.size() + " option(s)) came back " + (sameScreen + 1)
                            + " times in a row with the same cards; one of the answers is not being"
                            + " consumed, so the answers for this step are incomplete");
                    return false;
                }
            } else {
                lastScreenKey = screenKey;
                sameScreen = 0;
            }
            for (int i = 0; i < options.size(); i++) {
                screenIds.add(Driver.namesOf(options.get(i)));
                screenDisplays.add(Driver.displayNamesOf(options.get(i)));
                screenUuids.add(Driver.uuidsOf(options.get(i)));
                // B98: the state each option carries, the identity a replay can still resolve after
                // the fork that chose it is gone.
                screenPrints.add(Driver.printsOf(options.get(i)));
            }
            ids.add(screenIds);
            displays.add(screenDisplays);
            uuids.add(screenUuids);
            prints.add(screenPrints);
            kinds.add(kind == null ? "" : kind.name());
            if (!Driver.resolveSelection(options.get(0))) {
                Log.warnEvery("screens-refused", 5000L, "the walk could not answer screen "
                        + (s + 1) + " (" + kind + "); the answers for this step are incomplete");
                return false;
            }
            if (Driver.lastAnswerUnfinished()) {
                // B153 (user m14038): the answer resumed a queue (an end turn behind the pick) that the
                // completion drain still could not settle. The state that follows is mid-chain, so it
                // is not this step's outcome -- same rule as B140 below.
                Log.warnEvery("screens-unfinished", 5000L, "answering screen " + (s + 1) + " (" + kind
                        + ") resumed work that did not settle; the answers for this step are incomplete");
                return false;
            }
        }
        // B139 (user m08865): reaching the cap is not a quiet end. The walk stops while the acting
        // action is still mid-chain, and the caller would then trim/read back/digest that half-done
        // state as if it were the step's outcome -- the recorded answers and the stored digest then
        // describe a fight that never happened. Pump once more so the last answer settles, and say
        // out loud that the answers are incomplete instead of pretending the chain ended.
        if (Driver.pumpUntilSelection(24)) {
            Log.warnEvery("screens", 5000L, "a step opened more than " + maxScreens
                    + " selection screen(s); the walk stopped there, so the answers recorded for this"
                    + " step are incomplete and the state read back is mid-chain"
                    + " (raise limits.screens= in settings.txt)");
            return false;
        }
        return true;
    }

    /**
     * Test hook (S139): the branch strings expand() would hand the search, for an action that is
     * already queued in the given world. No action is applied -- a mod action that asks twice cannot
     * be replayed by name from the core gates, so they enqueue a test double of the same shape.
     */
    public static java.util.List<String> expandQueuedForTest(World world, int n) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        java.util.List<java.util.List<String>> ids = new java.util.ArrayList<java.util.List<String>>();
        java.util.List<java.util.List<String>> displays = new java.util.ArrayList<java.util.List<String>>();
        java.util.List<java.util.List<String>> uuids = new java.util.ArrayList<java.util.List<String>>();
        java.util.List<java.util.List<String>> prints = new java.util.ArrayList<java.util.List<String>>();
        World probeWorld = world.fork();
        boolean installed = false;
        try {
            probeWorld.install();
            installed = true;
            Solver.expandScreens(ids, displays, uuids, prints,
                    new java.util.ArrayList<String>(), new java.util.ArrayList<String>(), n);
        } catch (Throwable t) {
            Solver.noteExpandFailure(t);
            World.forceRestore();
            return out;
        } finally {
            if (installed) {
                try {
                    probeWorld.uninstall();
                } catch (Throwable ignored) {
                    // the force-restore path already put the live world back
                }
            }
        }
        if (ids.isEmpty()) {
            return out;
        }
        out.add(Solver.joinSegments(ids, 0));
        java.util.List<int[]> combos = Solver.combinations(ids);
        int limit = Math.max(1, Limits.combos());
        for (int i = 0; i < combos.size() && out.size() < limit; i++) {
            out.add(Solver.joinSegments(ids, combos.get(i)));
        }
        return out;
    }

    /**
     * Index tuples over all screens, minus the all-first one, ordered by summed option rank.
     *
     * <p>A HeadChase opens two screens of ~7 options each: 49 combinations, all real outcomes, all
     * cheap. When the product explodes (three screens of 20) the per-screen lists are truncated to
     * keep the tuple count bounded; the truncated ones are the worst-rated options.
     */
    private static java.util.List<int[]> combinations(java.util.List<java.util.List<String>> ids) {
        final int screens = ids.size();
        int[] sizes = new int[screens];
        int total = 1;
        for (int i = 0; i < screens; i++) {
            sizes[i] = Math.max(1, ids.get(i).size());
            total *= sizes[i];
            if (total > 200000) {
                total = 200001;
                break;
            }
        }
        if (total <= 1) {
            return new java.util.ArrayList<int[]>();
        }
        final int[] cap = new int[screens];
        int product = 1;
        for (int i = 0; i < screens; i++) {
            cap[i] = sizes[i];
            product *= cap[i];
        }
        while (product > 20000) {
            int widest = 0;
            for (int i = 1; i < screens; i++) {
                if (cap[i] > cap[widest]) {
                    widest = i;
                }
            }
            if (cap[widest] <= 1) {
                break;
            }
            --cap[widest];
            product = 1;
            for (int i = 0; i < screens; i++) {
                product *= cap[i];
            }
        }
        java.util.List<int[]> all = new java.util.ArrayList<int[]>();
        int[] idx = new int[screens];
        while (true) {
            int rank = 0;
            for (int i = 0; i < screens; i++) {
                rank += idx[i];
            }
            if (rank > 0) {
                all.add(idx.clone());
            }
            int i = screens - 1;
            while (i >= 0 && idx[i] == cap[i] - 1) {
                idx[i] = 0;
                --i;
            }
            if (i < 0) {
                break;
            }
            ++idx[i];
        }
        java.util.Collections.sort(all, new java.util.Comparator<int[]>() {
            public int compare(int[] a, int[] b) {
                int ra = 0;
                int rb = 0;
                for (int i = 0; i < screens; i++) {
                    ra += a[i];
                    rb += b[i];
                }
                if (ra != rb) {
                    return ra - rb;
                }
                for (int i = 0; i < screens; i++) {
                    if (a[i] != b[i]) {
                        return a[i] - b[i];
                    }
                }
                return 0;
            }
        });
        return all;
    }

    /**
     * B204 (user m01614): "id@STATE" per card -- the id plus the state that tells two copies of one
     * card apart (打击 vs 打击+). B205 (user m01995): no "#k" any more; the slot number reached the
     * panel, so the plan answer is plain ids and this form is only used to COMPARE two screens (see
     * {@link #positionsOn}), never written into {@code Action.choice}.
     */
    public static String positionedIds(java.util.List<com.megacrit.cardcrawl.cards.AbstractCard> cards) {
        return Driver.positionedIds(cards);
    }

    /**
     * B204: the distinct states of one screen in enumeration order, "state,state,...".
     *
     * <p>The live screen and the screen the search walked are compared by this alone, NOT card by
     * card. Two same-state copies are identical to the game (same card, same numbers) -- the
     * engine's removal is order-preserving and nothing reads "which copy", so they are one choice
     * in two slots. A card for card comparison calls a screen "different" when the engine merely
     * filled its slots in another order (hand order after a rebuild), which is no difference at all.
     */
    public static String stateRun(java.util.List<com.megacrit.cardcrawl.cards.AbstractCard> candidates) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < candidates.size(); i++) {
            com.megacrit.cardcrawl.cards.AbstractCard c = candidates.get(i);
            sb.append(i > 0 ? "," : "").append(c == null ? "?" : sts1solver.mirror.CardPrint.of(c));
        }
        return sb.toString();
    }

    /**
     * B204 (user m01614): the plan's positioned answer ("id@STATE#k,..."), re-expressed for the
     * screen that is open NOW -- same distinct cards in the same order as the ones the search
     * walked, so the k names the same copy. Returns plain ids ready to match.
     *
     * <p>B206 (user m02438): every entry that cannot be re-expressed (a state the live screen shows
     * at another cost, a copy number that does not resolve, an enumeration that moved) falls back to
     * the id the plan named -- the caller's matcher answers it by card face. Only an entry that does
     * not parse at all returns null. A slot is a hint about WHICH COPY, never a reason to refuse a
     * screen that clearly holds the card.
     *
     * <p>Nothing here knows about a card or a relic: it compares two enumerations of the same screen.
     *
     * <p>B204 rework (user m01642): when the caller also knows the screen's states in enumeration
     * order ({@code walked} = the search's, {@code liveStates} = the live screen's), a screen that
     * merely lists the same states in another order is NOT a different screen -- which copy sits in
     * which slot is unobservable -- so the answer is filled by state and the slot detail is
     * dropped. Only a different multiset of states refuses.
     */
    public static String positionsOn(String planned, String live, String walked) {
        return Solver.positionsOn(planned, live, walked, null, null);
    }

    /** {@link #positionsOn(String, String, String)} with both surfaces compared by state run. */
    public static String positionsOn(String planned, String live, String walked,
                                     String liveStates, String walkedStates) {
        if (planned == null || planned.isEmpty()) {
            return null;
        }
        String[] want = planned.split(",", -1);
        String[] here = live == null || live.isEmpty() ? new String[0] : live.split(",");
        String[] before = walked == null || walked.isEmpty() ? new String[0] : walked.split(",");
        boolean sameSurface = sameStates(here, liveStates, walkedStates);
        if (sameSurface) {
            // The two screens hold the same cards, only in another order: which slot a copy sat in
            // is unobservable, so the answer is filled by state. (`here` is the live screen's own
            // "id@STATE" run, so the card really is offered; matching resolves it by state.)
            StringBuilder byState = new StringBuilder();
            for (int i = 0; i < want.length; i++) {
                byState.append(i > 0 ? "," : "").append(Solver.baseOf(want[i]));
            }
            return byState.toString();
        }
        boolean checkShape = here.length == before.length;
        boolean positional = false;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < want.length; i++) {
            String entry = want[i].trim();
            int hash = entry.lastIndexOf('#');
            // B205 (user m01995): a plan answer is plain ids again ("Strike_R,Defend_R"), and a plan
            // carried over from 1.0.7 still holds "id@STATE#k". Only an entry that carries a copy
            // number is resolved here -- it is the one that could land on the wrong copy. Anything
            // else is left to picksFor's own matchers (state first, then id), exactly as before.
            if (hash < 0) {
                sb.append(i > 0 ? "," : "").append(entry);
                continue;
            }
            positional = true;
            // B205: a "…#k" answer from an older build still replays, but only where the k-th copy
            // of that state is the same card on both screens.
            int k;
            try {
                k = Integer.parseInt(entry.substring(hash + 1).trim());
            } catch (NumberFormatException e) {
                return null;
            }
            // B206 (user m02438): the slot is a hint, not a demand. A copy number that does not
            // resolve -- because the live screen shows that card at another cost, or holds fewer
            // copies of it -- falls back to the plan's plain id for this entry and lets picksFor
            // answer it (face first, then id). Returning null here refused the whole screen over a
            // number the user never sees and the game never reads.
            String positionedNow = Solver.nthOfState(here, entry.substring(0, hash).trim(), k);
            if (positionedNow == null) {
                sb.append(i > 0 ? "," : "").append(entry.substring(0, hash).trim());
                continue;
            }
            if (checkShape && !entry.substring(0, hash).trim().equals(
                    Solver.nthOfState(before, entry.substring(0, hash).trim(), k))) {
                // The k-th copy of that state is a different card on the live screen than it was on
                // the walked one: the enumeration moved, so the position no longer means anything --
                // answer by the card the plan named instead.
                sb.append(i > 0 ? "," : "").append(entry.substring(0, hash).trim());
                continue;
            }
            sb.append(i > 0 ? "," : "").append(positionedNow);
        }
        return positional ? sb.toString() : planned;
    }

    /** B204: do the two surfaces hold the same state multiset (a different order is no difference)? */
    private static boolean sameStates(String[] here, String liveStates, String walkedStates) {
        if (here.length == 0 || liveStates == null || liveStates.isEmpty()
                || walkedStates == null || walkedStates.isEmpty()
                || !liveStates.equals(Solver.stateRunOf(here))) {
            return false;
        }
        String[] a = liveStates.split(",");
        String[] b = walkedStates.split(",");
        if (a.length != b.length) {
            return false;
        }
        String[] sa = (String[])a.clone();
        String[] sb = (String[])b.clone();
        java.util.Arrays.sort(sa);
        java.util.Arrays.sort(sb);
        return java.util.Arrays.equals(sa, sb);
    }

    /** The states of "id@STATE" entries, in their order ("id@STATE#k" -> "STATE"). */
    private static String stateRunOf(String[] entries) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < entries.length; i++) {
            String entry = entries[i].trim();
            int hash = entry.lastIndexOf('#');
            String base = hash < 0 ? entry : entry.substring(0, hash).trim();
            int at = base.indexOf('@');
            sb.append(i > 0 ? "," : "").append(at < 0 ? base : base.substring(at + 1));
        }
        return sb.toString();
    }

    /** B205: "id@STATE#k" -> "id@STATE". */
    private static String baseOf(String entry) {
        String one = entry == null ? "" : entry.trim();
        int hash = one.lastIndexOf('#');
        return hash < 0 ? one : one.substring(0, hash).trim();
    }

    /** The "id@STATE#k" of the k-th entry of {@code listed} whose prefix is {@code idAndState}. */
    private static String nthOfState(String[] listed, String idAndState, int k) {
        int at = 0;
        for (int j = 0; j < listed.length; j++) {
            String entry = listed[j].trim();
            int hash = entry.lastIndexOf('#');
            String base = hash < 0 ? entry : entry.substring(0, hash);
            if (base.equals(idAndState)) {
                at++;
                if (at == k) {
                    return entry;
                }
            }
        }
        return null;
    }

    /** The old form (ids only), kept for the callers that never answer a screen (B204). */
    private static String joinSegments(java.util.List<java.util.List<String>> byScreen, int[] pick) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < byScreen.size(); i++) {
            if (i > 0) {
                sb.append('|');
            }
            java.util.List<String> screen = byScreen.get(i);
            if (screen == null || screen.isEmpty()) {
                continue;
            }
            int at = pick == null || i >= pick.length ? 0
                    : Math.min(Math.max(pick[i], 0), screen.size() - 1);
            sb.append(screen.get(at) == null ? "" : screen.get(at));
        }
        return sb.toString();
    }

    /**
     * B203: '|' per screen, nothing between them -- for a list that already has one entry per screen
     * (the states every card a screen offered). No index is applied: a screen is its whole option list.
     */
    private static String joinScreens(java.util.List<String> perScreen) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < perScreen.size(); i++) {
            if (i > 0) {
                sb.append('|');
            }
            String one = perScreen.get(i);
            sb.append(one == null ? "" : one);
        }
        return sb.toString();
    }

    /** The same at one fixed option index (the probe walk always takes index 0). */
    private static String joinSegments(java.util.List<java.util.List<String>> byScreen, int pick) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < byScreen.size(); i++) {
            if (i > 0) {
                sb.append('|');
            }
            java.util.List<String> screen = byScreen.get(i);
            if (screen == null || screen.isEmpty()) {
                continue;
            }
            int at = Math.min(Math.max(pick, 0), screen.size() - 1);
            sb.append(screen.get(at) == null ? "" : screen.get(at));
        }
        return sb.toString();
    }

    /** One value per screen, joined with '|' (the recorded screen kinds travel the same way). */
    private static String joinStrings(java.util.List<String> byScreen) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < byScreen.size(); i++) {
            if (i > 0) {
                sb.append('|');
            }
            sb.append(byScreen.get(i) == null ? "" : byScreen.get(i));
        }
        return sb.toString();
    }


    private static void readChoice(Choice choice) {
        choice.hp = Solver.hp();
        choice.mhp = Solver.monsterHp();
        // The cloned world is uninstalled before scoring. Capture its turn now.
        choice.turn = GameActionManager.turn;
        choice.block = Solver.block();
        choice.energy = Solver.energyNow();
        choice.powers = Solver.powersNow();
        choice.alive = Solver.aliveCount();
        // B64: the engine's own death flag, not the HP number -- a corpse can be healed back above
        // zero (Bird Faced Urn), so hp alone "revived" a dead branch.
        choice.dead = sts1solver.drive.Driver.playerDead() || choice.hp <= 0;
        choice.win = !choice.dead && Solver.monstersDead();
        choice.escaped = Solver.roomEscaped();
        choice.postHeal = choice.win && !choice.escaped ? PostCombatHealing.bound() : 0;
        choice.monsters = Solver.monsterCount();
        // G3 (JUDGMENT.md): both death saves are observable after the fact -- Lizard Tail flips its
        // counter to -2, and Fairy in a Bottle can only leave the potion bar through death.
        choice.fairies = DeathSaves.fairiesInBar();
        choice.lizardTail = DeathSaves.lizardTailSpent();
        long digestStart = System.nanoTime();
        choice.digest = Digest.ofCurrent();
        Solver.profile.digest += System.nanoTime() - digestStart;
        // B176 (user m22904): the digest carries the action manager's phase/queues, which are not
        // part of the board. Record whether the board was finished so the visited key may drop them;
        // a mid-flight sample keeps its raw string, because merging it with the settled sample would
        // merge two different positions (the queue still owes state changes).
        choice.settled = sts1solver.drive.Driver.settled();
        if (!choice.settled) {
            // B178: snapshot the reason NOW; by log time the engine has drained and says "".
            choice.settleWhy = sts1solver.drive.Driver.settleBlock();
        }
        choice.positionKey = combatKey(choice.digest, choice.settled);
    }

    private static String combatKey(String digest, boolean settled) {
        StringBuilder key = settled ? Digest.stableKey(digest,576)
                : new StringBuilder((digest==null?0:digest.length())+576).append(positionKey(digest,false));
        if(AbstractDungeon.player!=null && AbstractDungeon.player.stance!=null)
            key.append("|stance=").append(AbstractDungeon.player.stance.ID);
        key.append("|rng=").append(sts1solver.mirror.RngStamp.of()).append("|pot=");
        if (AbstractDungeon.player != null && AbstractDungeon.player.potions != null) {
            for (com.megacrit.cardcrawl.potions.AbstractPotion p : AbstractDungeon.player.potions) {
                if (p != null) key.append(p.ID);
                key.append(',');
            }
        }
        return key.toString();
    }

    /** B170: one step over the slice budget, with the profile split that explains it. */
    static void noteSlowStep(long stepUs, int layer, int nodeIndex, int frontier, Action action,
            int branches, long workMs, long lootMs, long forkMs, long installMs, long applyMs,
            long readBackMs, long digestMs, long uninstallMs) {
        long ms = stepUs / 1000L;
        ++slowSteps;
        String what = action == null ? "-" : action.label;
        if (ms > slowWorstMs) {
            slowWorstMs = ms;
            slowWorstWhat = what;
        }
        if (slowLogged >= SLOW_STEP_LOG_CAP) {
            return;
        }
        ++slowLogged;
        Log.info("slow step: " + ms + "ms layer=" + layer + " node=" + nodeIndex + "/" + frontier
                + " action=" + what + " kind=" + (action == null ? "-" : action.kind)
                + " branches=" + branches + " work=" + workMs + "ms loot=" + lootMs + "ms"
                + " fork=" + forkMs + " install=" + installMs + " apply=" + applyMs
                + " readBack=" + readBackMs + " digest=" + digestMs + " uninstall=" + uninstallMs
                + " (B170)");
    }

    /** B170: per-search counters, reset where a search starts. */
    public static void resetSlowSteps() {
        slowSteps = 0;
        slowLogged = 0;
        slowWorstMs = 0L;
        slowWorstWhat = "-";
        lootNanos = 0L;
    }

    /** B170: one line for the search summary, so a log without the step detail still says the cost. */
    public static String slowStepSummary() {
        long threshold = SLOW_STEP_US / 1000L;
        if (slowSteps == 0) {
            return "none over " + threshold + "ms";
        }
        return slowSteps + " step(s) over " + threshold + "ms, worst " + slowWorstMs + "ms ("
                + slowWorstWhat + "), logged " + slowLogged + ", loot="
                + (lootNanos / 1000000L) + "ms total (B170)";
    }

    public static String profileLine() {
        return profile.line();
    }

    public static int lastTranspositions() {
        return Solver.profile.transpositions;
    }

    public static int lastNodeBudget() {
        return Solver.profile.nodeBudget;
    }

    public static int lastNodesExpanded() {
        return Solver.profile.nodes;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private static Result solveInternal(World world, int n, int n2, long l, int n3) {
        Object object;
        int n4;
        Object object2;
        int n5;
        Node node;
        int n6;
        int n7;
        int n8;
        String string;
        int n10;
        profile = new Profile();
        World.tClone = 0L;
        World.tContainer = 0L;
        World.tColor = 0L;
        Legal.clearPromptCards();
        long l2 = System.currentTimeMillis();
        int n11 = 0;
        int n12 = 0;
        boolean bl = false;
        Choice choice = null;
        ArrayList<Action> arrayList = null;
        int n13 = 0;
        int n14 = 0;
        int n15 = 0;
        int n16 = 0;
        int n17 = 0;
        int fairies0 = 0;
        String string2 = "layers";
        // A3: candidates the beam had to drop, kept as paths so they can be re-run later.
        ArrayList<Deferred> deferred = new ArrayList<Deferred>();
        int promoted = 0;
        int promoNodes = 0;
        int promoExpansions = 0;
        // Continue after zero loss: further lines can heal or win earlier.
        int bestWinLayer = -1;
        int layersAfterFirstWin = 0;
        boolean frontierDead = false;
        world.install();
        try {
            n10 = Solver.hp();
            fairies0 = DeathSaves.fairiesInBar();
            string = Digest.ofCurrent();
        }
        finally {
            world.uninstall();
        }
        world.setDigest(string);
        world.install();
        try {
            n8 = Solver.monsterHp();
            n7 = Solver.block();
            n6 = Solver.aliveCount();
        }
        finally {
            world.uninstall();
        }
        int n18 = Solver.score(0, 0, false, false, 0, n8, n7, n6, 0);
        Node node2 = node = new Node(world, new ArrayList<Action>(), n18, n18, 0, GameActionManager.turn, false, false, Solver.monsterCount(), 0, string);
        // B173: the root costs nothing by definition; every later node computes its own net.
        node2.netHpLoss = 0;
        node2.netHpValue = 0;
        ArrayList<Node> arrayList2 = new ArrayList<Node>();
        arrayList2.add(node);
        HashSet<String> hashSet = new HashSet<String>();
        Driver.begin();
        try {
            for (n5 = 0; n5 < n2; ++n5) {
                int n19;
                // A0 evidence: how many extra layers were explored AFTER a win was already known.
                if (bestWinLayer >= 0) {
                    ++layersAfterFirstWin;
                }
                if (System.currentTimeMillis() - l2 > l) {
                    string2 = "time";
                    break;
                }
                object2 = new HashMap();
                for (n4 = 0; n4 < arrayList2.size(); ++n4) {
                    object = (Node)arrayList2.get(n4);
                    if (System.currentTimeMillis() - l2 > l) {
                        string2 = "time";
                        break;
                    }
                    Node parent = (Node)object;
                    if (!hashSet.add(parent.positionKey == null ? parent.digest : parent.positionKey)) continue;
                    List<Action> list = Solver.candidates(((Node)object).world);
                    ++n12;
                    if (list.size() > n17) {
                        n17 = list.size();
                    }
                    for (int i = 0; i < list.size(); ++i) {
                        if (System.currentTimeMillis() - l2 > l) {
                            string2 = "time";
                            break;
                        }
                        Action action = list.get(i);
                        List<Choice> list2 = Solver.expand(((Node)object).world, action, 2);
                        for (int j = 0; j < list2.size(); ++j) {
                            Node node3;
                            Choice choice2 = list2.get(j);
                            ++n11;
                            if (list2.size() > 1) {
                                ++n13;
                            }
                            if (choice2.monsters != ((Node)object).monsters) {
                                ++n14;
                            }
                            choice2.child.setDigest(choice2.digest);
                            ArrayList<Action> arrayList3 = new ArrayList<Action>(((Node)object).path);
                            arrayList3.add(Solver.actionFor(choice2, action));
                            if (!choice2.dead && arrayList3.size() > n15) {
                                n15 = arrayList3.size();
                                choice = choice2;
                                arrayList = arrayList3;
                            }
                            // m00420: signed HP delta against the fight's opening HP (n10).
                            int n20 = n10 - choice2.hp;
                            int saves2 = DeathSaves.used(fairies0, choice2.fairies, choice2.lizardTail);
                            int n22 = Solver.score(n20, 0, choice2.win, choice2.dead, n5 + 1,
                                    choice2.mhp, choice2.block, choice2.alive, saves2);
                            Node node4 = new Node(choice2.child, arrayList3, n22,
                                    Solver.rankOf(n22, choice2.block, choice2.energy, choice2.powers), n20,
                                    Math.max(choice2.turn, action.turnBefore), choice2.win,
                                    choice2.dead, choice2.monsters, saves2, choice2.digest);
                            node4.positionKey = choice2.positionKey;
                            node4.postHeal = choice2.postHeal;
                            node4.netHpLoss = Math.max(0, n20 - node4.postHeal);
                            node4.netHpValue = n20;
                            if (preferNode(node4, node2)) {
                                node2 = node4;
                                bl = choice2.escaped && !choice2.win && EscapePolicy.mayRecommendEscape();
                            }
                            if (choice2.win && !choice2.dead) {
                                string2 = "win";
                                if (bestWinLayer < 0) bestWinLayer = n5 + 1;
                                // A finished battle has no children: never put a win back into the frontier.
                                continue;
                            }
                            java.util.Map<String, Node> nextMap = (java.util.Map<String, Node>) object2;
                            if ((node3 = nextMap.get(choice2.positionKey)) != null && n22 <= node3.score) continue;
                            nextMap.put(choice2.positionKey, node4);
                        }
                    }
                }
                n16 = n5 + 1;
                java.util.Map<String, Node> nextMap2 = (java.util.Map<String, Node>) object2;
                if (nextMap2.isEmpty()) {
                    if (!string2.equals("win")) {
                        string2 = "no-live-branches";
                        frontierDead = true;
                    }
                    break;
                }
                // A0 (docs/SEARCH-OPTIONS.md §7): never stop just because a winning line was
                // found. The search keeps using its budget until it can prove the result cannot be
                // improved (zero HP lost, zero potions), the live frontier runs dry, or the
                // budget/layer limit is reached. `bestWinLayer` is kept for the log only.
                ArrayList arrayList4 = new ArrayList(nextMap2.values());
                Collections.sort(arrayList4, new Comparator<Node>(){

                    @Override
                    public int compare(Node node, Node node2) {
                        // B215: noised rank decides the cut; see Solver.lineNoise.
                        int rankA = node.rank + node.noise;
                        int rankB = node2.rank + node2.noise;
                        if (rankA != rankB) {
                            return rankB - rankA;
                        }
                        if (node.score != node2.score) {
                            return node2.score - node.score;
                        }
                        return node.digest.compareTo(node2.digest);
                    }
                });
                arrayList2 = new ArrayList();
                int beam = Solver.effectiveBeam(n);
                // A1: optional rollout re-ranking of the candidates that could still make the beam.
                if (Solver.rolloutEnabled()) {
                    Solver.rerankByRollout(arrayList4, Math.max(beam, beam * Solver.ROLLOUT_REFINE_FACTOR));
                }
                for (int i = n19 = Math.min(n3, arrayList4.size()); i < arrayList4.size() && arrayList2.size() < beam; ++i) {
                    arrayList2.add((Node)arrayList4.get(i));
                }
                // A3: everything the beam could not keep is parked, not dropped. Beam position now
                // decides the order in which lines are tried, not whether they are ever tried.
                if (Solver.deferredEnabled()) {
                    java.util.Set<Node> kept = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Node, Boolean>());
                    kept.addAll(arrayList2);
                    for (int i = 0; i < arrayList4.size(); ++i) {
                        Node overflow = (Node)arrayList4.get(i);
                        if (!kept.contains(overflow)) {
                            Solver.defer(deferred, overflow, n5 + 1);
                        }
                    }
                }
            }
        }
        finally {
            Driver.end();
        }
        // ---- B44: never hand back a line that stops in the middle of a fight ----
        // A beam search can run out of live branches while one long line is still healthy: with the
        // Hexaghost fixture the frontier died at layer 37 and the panel showed the fight "ending"
        // with the boss at 71/264 HP. The rule (user m13104) is: keep going until the battle really
        // ends -- a win, or a line that dies -- and only then report the longest survival line.
        int extendedHpLoss = 0;
        boolean lineFinished = false;
        long left = l - (System.currentTimeMillis() - l2);
        if (Solver.promotionDepth() == 0 && Solver.extendDepth() == 0) {
            Log.info("extend check: choice=" + (choice != null) + " steps=" + (arrayList == null ? -1 : arrayList.size())
                    + " reason=" + string2 + " left=" + left);
        }
        if (choice != null && arrayList != null
                && !"win".equals(string2) && left >= MIN_EXTEND_MS
                && Solver.extendDepth() < MAX_EXTEND_DEPTH) {
            int depth = Solver.extendDepth();
            EXTEND_DEPTH.set(depth + 1);
            Result sub = null;
            World seed = Solver.stateAfter(world, arrayList);
            try {
                sub = seed == null ? null : Solver.solveInternal(seed, n, Solver.MAX_SEARCH_LAYERS, left, 0);
            } catch (Throwable throwable) {
                Log.warn("extend from the deepest node failed: " + throwable);
            } finally {
                EXTEND_DEPTH.set(depth);
            }
            if (Solver.extendDepth() == 0) {
                Log.info("extend probe: sub=" + (sub == null ? "null" : sub.summary())
                        + " plan=" + (sub == null || sub.plan == null ? -1 : sub.plan.size())
                        + " child=" + (choice.child == null ? "null" : "world"));
            }
            if (sub != null) {
                promoNodes += sub.nodes;
                promoExpansions += sub.expansions;
                if (sub.plan != null && !sub.plan.isEmpty()) {
                    ArrayList<Action> combined = new ArrayList<Action>(arrayList);
                    for (int i = 0; i < sub.plan.size(); ++i) {
                        combined.add(sub.plan.get(i).action);
                    }
                    if (combined.size() > arrayList.size()) {
                        int combinedHp = n10 - choice.hp + combatValueOf(sub);
                        arrayList = combined;
                        n15 = combined.size();
                        if (sub.win) {
                            int saves2 = node2.deathSaves + sub.deathSaves;
                            int sscore = Solver.score(combinedHp, 0, true, false, sub.predictedTurns, 0, 0, 0, saves2);
                            node2 = new Node(choice.child, combined, sscore, sscore, combinedHp,
                                    sub.predictedTurns, true, false, choice.monsters, saves2, choice.digest);
                            node2.postHeal = sub.postHeal;
                            node2.netHpLoss = Math.max(0, combinedHp-sub.postHeal);
                            node2.netHpValue = combinedHp;
                            bl = false;
                            string2 = "win";
                            Log.info("extend: the deepest line was continued to a win (+"
                                    + sub.plan.size() + " actions)");
                        } else {
                            extendedHpLoss = sub.hpLoss;
                            Log.info("extend: the deepest line was continued by " + sub.plan.size()
                                    + " more actions (hpLoss +" + sub.hpLoss + ")");
                        }
                    }
                }
            }
        }

        // ---- A3: spend the leftover budget on the candidates the beam had to drop ----
        // B103: same accounting as the sliced path's Session.promote(), so "deferred>0,
        // promoted==0" always comes with the refusal that caused it.
        String promoWhy = null;
        int promoDepthSkip = 0;
        int promoRebuildFail = 0;
        int promoPoisoned = 0;
        if (!deferred.isEmpty() && Solver.promotionDepth() < MAX_PROMOTION_DEPTH) {
            Solver.deferredPhaseBegin();
            Solver.sortDeferred(deferred);
            for (int i = 0; i < deferred.size(); ++i) {
                long remaining = l - (System.currentTimeMillis() - l2);
                // P2-41: the limit follows the budget left, not a fixed 6. See promotionLimit().
                int promoLimit = Solver.promotionLimit(remaining);
                if (promoted >= promoLimit) {
                    if (promoWhy == null) {
                        promoWhy = "已回放 " + promoted + " 条，到预算允许的上限";
                    }
                    break;
                }
                // B44: keep a slice of the budget for "finish the line" below; promotions are a
                // refinement, a battle that ends is the answer the player asked for.
                long extensionReserve = Math.max(300L, l / EXTEND_RESERVE_DIV);
                if (Solver.deferredPhaseExpired()) {
                    Solver.deferredPhaseCap();
                    if (promoWhy == null) {
                        promoWhy = "停牌阶段已用完 " + Solver.deferredPhaseMs + "ms（一次搜索共用）";
                    }
                    break;
                }
                if (remaining - extensionReserve < MIN_PROMOTION_MS) {
                    if (promoWhy == null) {
                        promoWhy = "剩余预算不足一次回放（还留了收尾用的预留）";
                    }
                    break;
                }
                Deferred entry = deferred.get(i);
                if (entry.layer >= n2) {
                    ++promoDepthSkip;
                    continue;
                }
                // B107: a step this search already proved it cannot replay -- do not spend the time
                // again, and count the line as skipped rather than failed.
                if (Solver.poisonedStepOf(entry.path) != null) {
                    ++promoPoisoned;
                    ++Solver.promotedSkippedPoisoned;
                    continue;
                }
                long materializeAt = System.currentTimeMillis();
                World seed = Solver.materialize(world, entry);
                Solver.notePromotionCost(System.currentTimeMillis() - materializeAt);
                if (seed == null) {
                    ++promoRebuildFail;
                    continue;
                }
                ++promoted;
                int depth = Solver.promotionDepth();
                Result sub;
                PROMOTION_DEPTH.set(depth + 1);
                try {
                    sub = Solver.solveInternal(seed, n, Math.max(1, n2 - entry.layer),
                            Math.max(MIN_PROMOTION_MS, remaining - extensionReserve), 0);
                }
                finally {
                    PROMOTION_DEPTH.set(depth);
                }
                promoNodes += sub.nodes;
                promoExpansions += sub.expansions;
                if (sub.plan == null || sub.plan.isEmpty()) {
                    continue;
                }
                int combinedHp = entry.hpLoss + combatValueOf(sub);
                if (sub.win && sub.planVerified) {
                    ArrayList<Action> combined = new ArrayList<Action>(entry.path);
                    for (int s = 0; s < sub.plan.size(); ++s) {
                        combined.add(sub.plan.get(s).action);
                    }
                    if (combined.size() <= entry.path.size()) {
                        continue;
                    }
                    int saves2 = entry.deathSaves + sub.deathSaves;
                    int sscore = Solver.score(combinedHp, 0, true, false, sub.predictedTurns, 0, 0, 0, saves2);
                    Node promotedNode = new Node(seed, combined, sscore, sscore, combinedHp,
                            sub.predictedTurns, true, false, node2.monsters, saves2, entry.digest);
                    promotedNode.postHeal = sub.postHeal;
                    if (!preferNode(promotedNode, node2)) continue;
                    node2 = promotedNode;
                    bl = false;
                    node2.netHpLoss = Math.max(0, combinedHp-sub.postHeal);
                    node2.netHpValue = combinedHp;
                    string2 = "win";
                    if (bestWinLayer < 0) {
                        bestWinLayer = entry.layer;
                    }
                }
            }
            if (Solver.promotionDepth() == 0) {
                Log.info("A3 deferred: kept=" + deferred.size() + " promoted=" + promoted
                        + " limit=" + Solver.promotionLimit(l - (System.currentTimeMillis() - l2))
                        + " costMs=" + Math.round(Solver.promotionCostMs())
                        + " samples=" + Solver.promotionCostSamples()
                        + " budgetLeftMs=" + Math.max(0L, l - (System.currentTimeMillis() - l2)));
            }
        }
        n5 = 0;
        object2 = node2.path;
        // m00420: display value only (floored); the signed one travels as netHpValue.
        n4 = Math.max(0, node2.hpLoss);
        // B63: the "time" / "layers" reason was overwriting "win" as soon as the budget ran out
        // during the refine phase (A0 keeps searching after the first win). The fallback below then
        // saw "no win" and replaced a zero-damage winning line with the deepest LOSING line, while
        // still reporting win=true. Whether a win exists is node2.win, not the reason string.
        if (node2.win && !"win".equals(string2)) {
            Log.info("search: a win was already found when the search stopped (" + string2 + ")");
            string2 = "win";
        }
        if (!"win".equals(string2) && arrayList != null && arrayList.size() > node2.path.size()) {
            List<Step> list;
            int n24 = Math.max(0, n10 - choice.hp) + extendedHpLoss;
            // B43: once the search has found no winning line at all, the useful answer is the
            // longest line that survives, not the cheapest short one. The old rule demanded
            // hpLoss <= best + max(6, hp/5), so a 34-step line that dies at the end lost to a
            // 9-step stub and the panel ended mid-fight with the boss alive.
            arrayList = (ArrayList<Action>) Solver.finishLine(world, (List<Action>)arrayList, 8);
            lineFinished = Boolean.TRUE.equals(LINE_FINISHED.get());
            n15 = arrayList.size();
            List<Step> list3 = list = Solver.replay(world, (List<Action>)arrayList);
            if (list != null && list.size() == arrayList.size()) {
                object2 = arrayList;
                n4 = n24;
                n5 = 1;
                Log.info("route: no win found, reporting the deepest playable line (" + arrayList.size() + " actions, hpLoss=" + n24 + ")");
            } else {
                Log.info("route: the deepest line was not usable (steps=" + arrayList.size()
                        + " hpLoss=" + n24 + " bestSteps=" + node2.path.size()
                        + " replayed=" + (list == null ? -1 : list.size()) + ")");
            }
        }
        object = Solver.replay(world, (List<Action>)object2);
        int failedAt = Solver.lastReplayFailedAt();
        int replayedSteps = object == null ? 0 : ((List<?>)object).size();
        int plannedSteps = ((List<?>)object2).size();
        boolean verified = failedAt < 0 && replayedSteps == plannedSteps;
        String failedOn = Solver.lastReplayFailedOn();
        Solver.profile.nodes = n11 + promoNodes;
        Solver.profile.transpositions = hashSet.size();
        if (Solver.promotionDepth() == 0) {
            Log.info(profile.line());
        }
        // G2 (JUDGMENT.md): `win` stays the engine's verdict; the reference's extra `actionCount > 0`
        // condition is carried separately as Result.completeVictory (see 4e in JUDGMENT.md).
        Step last = replayedSteps == 0 ? null : ((List<Step>)object).get(replayedSteps - 1);
        boolean won = verified && last != null && last.victory;
        int loss = last == null ? n4 : n10 - last.hp;
        Result result5 = new Result((List<Step>)object, won, Math.max(0, loss),
                last == null ? node2.turn : last.turnAfter, n11 + promoNodes, n12 + promoExpansions,
                System.currentTimeMillis() - l2, string2, n16, n17, Legal.promptCards(),
                Solver.planEscaped((List<Step>)object, bl), n2, n13, n14, n15, node2.deathSaves, n5 != 0);
        result5.startHp = n10;
        result5.netHpLoss = Math.max(0, loss-result5.postHeal);
        result5.netHpValue = loss;
        result5.planVerified = verified;
        result5.planFailedAt = failedAt;
        result5.planFailedOn = failedOn;
        result5.planRequested = plannedSteps;
        if (!verified) {
            Log.warn("the printed line is shorter than the one the search found (replayed "
                    + replayedSteps + " of " + plannedSteps + " steps, first failure at "
                    + failedAt + (failedOn.isEmpty() ? "" : " on " + failedOn) + "); it is not offered as a win");
        }
        result5.lineFinished = verified && (lineFinished || result5.win);
        result5.frontierExhausted = frontierDead;
        result5.frontierLeft = frontierDead ? 0 : arrayList2.size();
        // Every way out of the loop except a dry frontier is a limit (time, node cap, layer cap,
        // stop request), so the flag needs no reason parsing.
        result5.cutShort = !frontierDead;
        result5.layersAfterFirstWin = layersAfterFirstWin;
        result5.deferred = deferred.size();
        result5.promoted = promoted;
        if (promoted == 0 && !deferred.isEmpty()) {
            result5.deferredWhy = promoWhy != null ? promoWhy
                    : Solver.parkedRefusal(promoDepthSkip, 0, 0, promoRebuildFail, promoPoisoned);
        }
        return result5;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static List<Step> replay(World world, List<Action> list) {
        return replay(world,list,null);
    }

    /** A proposal is bound only after the preceding move has settled. A null
     * binding rejects it cleanly without executing a substitute action. */
    static List<Step> replay(World world,List<Action> list,java.util.function.IntFunction<Action> binder) {
        return replay(world,list,binder,null);
    }

    /** Resolve a fixed sequence of numeric positions on screens that exist
     * only after application (for example, a newly generated reward).
     * No search, substitution or alternate route is allowed here. */
    interface LockedChoices extends java.util.function.IntFunction<Action> {
        Action answer(int index,Action issued);
    }

    /** Check terminal effects before uninstalling the disposable replay
     * world. A rejected last step leaves an incomplete, unusable route. */
    static List<Step> replay(World world,List<Action> list,java.util.function.IntFunction<Action> binder,
                             java.util.function.BooleanSupplier afterLast) {
        ReplayCursor replay=new ReplayCursor(list,binder,afterLast);
        replay.advance(world,Long.MAX_VALUE);
        return replay.steps;
    }

    /** A locked line owns exactly one disposable fork. Only a fully settled
     * action (including all its pickers, effects and annotations) can end a
     * frame. Between frames the fork is uninstalled and may be discarded
     * without running any cleanup on a worker or on the next game tick. */
    static final class ReplayCursor {
        final List<Action> list;
        final List<Step> steps;
        private final java.util.function.IntFunction<Action> binder;
        private final java.util.function.BooleanSupplier afterLast;
        private final List<String> before=new ArrayList<>(), after=new ArrayList<>();
        private final boolean timed;
        private World fork;
        private boolean finished, capturedStart;
        private int startGold, startBottles;
        private int prevGold, prevMaxHp, prevUpgrades, prevDagger, prevGenetic, prevBottles;
        private final int[] stepCounts = new int[2 * sts1solver.fast.vanilla.GrowthPolicy.Source.values().length];
        int goldDelta;
        List<String> gains = Collections.emptyList();

        private static boolean upgradedAction(Action a) {
            if (a == null) return false;
            String n = a.cardName != null && !a.cardName.isEmpty() ? a.cardName : a.label;
            if (n == null) return false;
            int arrow = n.indexOf(" → ");
            if (arrow >= 0) n = n.substring(0, arrow);
            return n.endsWith("+");
        }

        private void noteSource(sts1solver.fast.vanilla.GrowthPolicy.Source source, boolean plus, int times) {
            if (times > 0) stepCounts[2 * source.ordinal() + (plus && source.card() ? 1 : 0)] += times;
        }

        private static int[] snapshotPlayer() {
            int[] out = new int[6];
            AbstractPlayer player = AbstractDungeon.player;
            if (player == null) return out;
            out[0] = player.gold;
            out[1] = player.maxHealth;
            if (player.masterDeck != null) {
                for (AbstractCard card : player.masterDeck.group) {
                    out[2] += card.timesUpgraded;
                    if ("RitualDagger".equals(card.cardID)) out[3] += card.misc;
                    if ("Genetic Algorithm".equals(card.cardID)) out[4] += card.misc;
                }
            }
            if (player.potions != null) {
                for (AbstractPotion potion : player.potions) {
                    if (potion != null && !(potion instanceof PotionSlot)) out[5]++;
                }
            }
            return out;
        }

        ReplayCursor(int size,java.util.function.IntFunction<Action> binder,
                     java.util.function.BooleanSupplier afterLast) {
            this(new ArrayList<>(Collections.nCopies(size,(Action)null)),binder,afterLast);
        }

        private ReplayCursor(List<Action> list,java.util.function.IntFunction<Action> binder,
                             java.util.function.BooleanSupplier afterLast) {
            this.list=list;
            this.binder=binder;
            this.afterLast=afterLast;
            steps=new ArrayList<>(list.size());
            timed=binder!=null && Boolean.getBoolean("sts1bench.trace");
        }

        /** False means more work, never permission to use a partial line. */
        boolean advance(World root,long deadline) {
            if(finished) throw new IllegalStateException("Replay already complete");
            REPLAY_FAILED_AT.set(Integer.valueOf(-1));
            REPLAY_FAILED_ON.set("");
            REPLAY_FAILURE.set("");
            if(fork==null) {
                fork=root.fork();
                if(System.nanoTime()>=deadline) return false;
            }
            Driver.begin();
            try {
                fork.install();
                try {
                    if (!capturedStart) {
                        capturedStart = true;
                        int[] snap = snapshotPlayer();
                        startGold = prevGold = snap[0];
                        prevMaxHp = snap[1];
                        prevUpgrades = snap[2];
                        prevDagger = snap[3];
                        prevGenetic = snap[4];
                        startBottles = prevBottles = snap[5];
                    }
                    for (int i = steps.size(); i < list.size(); ++i) {
                        long bindStart=timed?System.nanoTime():0;
                        long ticks=timed?Driver.updates:0;
                        Action action = binder==null ? list.get(i) : binder.apply(i);
                        long stepStart=timed?System.nanoTime():0;
                        if (binder!=null) {
                            if (action==null) break;
                            list.set(i,action);
                        }
                        // B85 (m23938 / m24017): the turn a step belongs to is the turn it was TAKEN in,
                        // read BEFORE the action runs. Read afterwards, an end-turn step already reports
                        // the turn it advanced into and an extra-turn card (Vault) reports the NEXT turn,
                        // so both used to be guessed back with a "-1" inside Gameplay.turnOfStep(). That
                        // guess is wrong whenever the turn does not advance (poison killing the last
                        // monster inside the end turn -> the step was filed under turn 0 and the plan was
                        // dropped) and wrong for a CARD that advances it (Vault -> filed under the next
                        // turn). AutoWatcher records the same fact instead of reconstructing it: the card
                        // is tagged as ending the turn and its turn pipeline advances the turn
                        // (AutoWatcher src/WatcherVerbs.cs:272-282 and
                        // docs/VERIFICATION.md:72-74).
                        int turnBefore = GameActionManager.turn;
                        int energyBefore = EnergyPanel.totalCount;
                        // B126: remember both ends on the action too, so the Step this replay builds
                        // reports how many turns the action moved the fight through.
                        action.turnBefore = turnBefore;
                        // B135 (user m07728): the plan that gets printed and executed is THIS replay, so
                        // its "（自动：…）" list is recorded here as well -- a line rebuilt from the
                        // deferred pool may never have passed through the branch that learned it.
                        Solver.readPlayedNames(before);
                        // B147 (user m12327): the sandbox's side of the play trace. Every play inside
                        // this action (the player's card and whatever the fight plays by itself) lands
                        // on the engine-side trace with the random position it happened at, so the plan
                        // carries what the simulation did and the live fight can be compared play by
                        // play instead of by a hand diff that cannot see order, duplicates or RNG.
                        long traceMark = sts1solver.mirror.PlayTrace.mark();
                        int handPosition = Legal.positionHint(action);
                        ReplayStats stats=ReplayStats.begin();
                        Legal.applyOrRefuse(action);
                        long applied=timed?System.nanoTime():0;
                        // The plan stores the answer it chose for any screen the action opened
                        // (Action.choice). Replaying without answering it left HAND_SELECT/GRID/
                        // card-reward screens open, so endTurn became a no-op and the line died at the
                        // next "no card at hand index N" -- the reason reported plans were far shorter
                        // than the explored line and autopilot had to recompute mid-fight.
                        // B78 (user m21889): a planned answer the screen does not offer means this
                        // line cannot be reproduced. The old fallback guessed with
                        // resolveSelectionHeuristically(), which answered with a different card and
                        // shifted every later hand position -- the printed plan and the verified plan
                        // were then two different games.
                        if(binder instanceof LockedChoices) {
                            action=((LockedChoices)binder).answer(i,action);
                            if(action==null) break;
                            list.set(i,action);
                        } else Solver.answerForReplay(action);
                        Solver.readPlayedNames(after);
                        Solver.recordAutoPlays(action, before, after);
                        action.turnAfter = Solver.turnAfterOf(turnBefore);
                        fork.trimPresentation();
                        if(binder==null) fork.readBack();
                        if(afterLast!=null && i+1==list.size() && !afterLast.getAsBoolean()) break;
                        Step replayStep = new Step(action, Digest.ofCurrent(),
                                sts1solver.mirror.RngStamp.of(),
                                sts1solver.mirror.PlayTrace.describe(traceMark),
                                turnBefore, Solver.hp(), Solver.block(), EnergyPanel.totalCount,
                                Solver.monsterHps(), Solver.monsterMaxHps(), Solver.monsterNames());
                        int[] nowSnap = snapshotPlayer();
                        int dGold = nowSnap[0] - prevGold;
                        int dMaxHp = nowSnap[1] - prevMaxHp;
                        int dUpgrades = nowSnap[2] - prevUpgrades;
                        int dDagger = nowSnap[3] - prevDagger;
                        int dGenetic = nowSnap[4] - prevGenetic;
                        int dBottles = nowSnap[5] - prevBottles;
                        prevGold = nowSnap[0]; prevMaxHp = nowSnap[1]; prevUpgrades = nowSnap[2];
                        prevDagger = nowSnap[3]; prevGenetic = nowSnap[4]; prevBottles = nowSnap[5];
                        boolean plus = upgradedAction(action);
                        String cid = action.cardId == null ? "" : action.cardId;
                        if (dMaxHp > 0 && "Feed".equals(cid))
                            noteSource(sts1solver.fast.vanilla.GrowthPolicy.Source.FEED, plus, Math.max(1, dMaxHp / (plus ? 4 : 3)));
                        if (dUpgrades > 0)
                            noteSource(sts1solver.fast.vanilla.GrowthPolicy.Source.LESSON, plus, dUpgrades);
                        if (dDagger > 0)
                            noteSource(sts1solver.fast.vanilla.GrowthPolicy.Source.DAGGER, plus, Math.max(1, dDagger / (plus ? 5 : 3)));
                        if (dGenetic > 0)
                            noteSource(sts1solver.fast.vanilla.GrowthPolicy.Source.GENETIC, plus, Math.max(1, dGenetic / (plus ? 3 : 2)));
                        if (dGold > 0) {
                            if ("HandOfGreed".equals(cid))
                                noteSource(sts1solver.fast.vanilla.GrowthPolicy.Source.GREED, plus, Math.max(1, dGold / (plus ? 25 : 20)));
                            else if ("Wish".equals(cid) || "FameAndFortune".equals(cid))
                                noteSource(sts1solver.fast.vanilla.GrowthPolicy.Source.WISH, plus, Math.max(1, dGold / (plus ? 30 : 25)));
                        }
                        if (dBottles > 0 && "Venomology".equals(cid))
                            noteSource(sts1solver.fast.vanilla.GrowthPolicy.Source.ALCHEMY, plus, dBottles);
                        if (i == list.size() - 1) {
                            replayStep.victory = replayStep.hp > 0 && !Driver.playerDead() && Solver.monstersDead();
                            // Read victory effects before uninstalling this route's world.
                            if (replayStep.victory) {
                                replayStep.postHeal = PostCombatHealing.bound();
                                if(action.expectedPosition!=null) {
                                    replayStep.masterCurses = EngineBeam.masterCurses();
                                    replayStep.lostStashes = EngineBeam.lostStashes();
                                }
                            }
                            goldDelta = nowSnap[0] - startGold;
                            int bottleDelta = nowSnap[5] - startBottles;
                            List<String> labels = new ArrayList<>();
                            for (sts1solver.fast.vanilla.GrowthPolicy.Source src : sts1solver.fast.vanilla.GrowthPolicy.Source.values()) {
                                if (!src.card() || src == sts1solver.fast.vanilla.GrowthPolicy.Source.ALCHEMY) continue;
                                int pCount = stepCounts[2 * src.ordinal() + 1];
                                int bCount = stepCounts[2 * src.ordinal()];
                                if (pCount > 0) labels.add(pCount > 1 ? src.label + "+ ×" + pCount : src.label + "+");
                                if (bCount > 0) labels.add(bCount > 1 ? src.label + " ×" + bCount : src.label);
                            }
                            if (bottleDelta > 0) {
                                sts1solver.fast.vanilla.GrowthPolicy.Source alc = sts1solver.fast.vanilla.GrowthPolicy.Source.ALCHEMY;
                                int pAll = stepCounts[2 * alc.ordinal() + 1];
                                int bAll = stepCounts[2 * alc.ordinal()];
                                int totalBrewed = Math.min(bottleDelta, pAll + bAll);
                                int pCount = Math.min(totalBrewed, pAll);
                                int bCount = totalBrewed - pCount;
                                if (pCount > 0) labels.add(pCount > 1 ? alc.label + "+ ×" + pCount : alc.label + "+");
                                if (bCount > 0) labels.add(bCount > 1 ? alc.label + " ×" + bCount : alc.label);
                            }
                            if (replayStep.victory && PostCombatHealing.victoryMaxHp() > 0) {
                                labels.add(sts1solver.fast.vanilla.GrowthPolicy.Source.CLERIC.label);
                            }
                            gains = labels.isEmpty() ? Collections.<String>emptyList() : Collections.unmodifiableList(labels);
                        }
                        if(action.expectedPosition!=null && !action.expectedPosition.equals(
                                combatKey(replayStep.digest,Driver.settled()))) {
                            throw new ReplayException("state-mismatch","engine successor diverged at "+i);
                        }
                        stats.finish(replayStep);
                        replayStep.handPosition = handPosition;
                        replayStep.energyBefore = energyBefore;
                        steps.add(replayStep);
                        if(timed) Log.info("REPLAY-PROFILE index="+i+" action="+action.kind+
                                " ticks="+(Driver.updates-ticks)+" bind="+(stepStart-bindStart)/1000+
                                " apply="+(applied-stepStart)/1000+" annotate="+(System.nanoTime()-applied)/1000);
                        if(i+1<list.size() && deadline!=Long.MAX_VALUE && System.nanoTime()>=deadline) {
                            // Carry mutated statics and the same physical card identities
                            // into the next window. Do not fork or replay the prefix again.
                            if(binder!=null) fork.readBack();
                            return false;
                        }
                    }
                }
                finally {
                    ReplayStats.clear();
                    fork.uninstall();
                }
            }
            catch (Throwable throwable) {
                World.forceRestore();
                REPLAY_FAILED_AT.set(Integer.valueOf(steps.size()));
                REPLAY_FAILED_ON.set(steps.size() < list.size() && list.get(steps.size()) != null
                        ? list.get(steps.size()).label : "");
                if (throwable instanceof ReplayException) {
                    String kind = ((ReplayException)throwable).kind;
                    String detail = String.valueOf(throwable.getMessage());
                    // The message already names the bucket ("… : not-offered: …"); do not say it twice.
                    REPLAY_FAILURE.set(detail.indexOf(kind) >= 0 ? detail : kind + ": " + detail);
                } else {
                    REPLAY_FAILURE.set(String.valueOf(throwable));
                }
                Log.warn("plan replay failed at step " + steps.size() + ": " + throwable);
                if(Boolean.getBoolean("sts1bench.audit")) throwable.printStackTrace();
            }
            finally {
                Driver.end();
            }
            finished=true;
            return true;
        }
    }

    /**
     * B174 (user m21993 / m22084): what a planned potion actually buys the line.
     *
     * <p>The search charges the potion its {@link PotionBook} HP (9 for a standard one, 18000 points)
     * before it prefers a line, but nothing in the log ever said WHICH part of the fight that bought,
     * so "it drank a potion that changed nothing" could be neither confirmed nor refuted. This
     * rebuilds the same plan with every potion step removed and reports the first step where the two
     * lines diverge -- the step where the potion's effect actually showed up.
     *
     * <p>Read-only: it replays into a fork, puts the replay failure fields back and returns a line
     * for the log. It never touches the search, the result or the plan.
     */
    static String potionCounterfactual(World root, List<Action> plan, List<Step> with, int startHp) {
        if (root == null || plan == null || plan.isEmpty()) {
            return "";
        }
        ArrayList<Action> stripped = new ArrayList<Action>();
        ArrayList<Integer> at = new ArrayList<Integer>();
        int potions = 0;
        for (int i = 0; i < plan.size(); ++i) {
            Action a = plan.get(i);
            if (a != null && "potion".equals(a.kind)) {
                ++potions;
                continue;
            }
            stripped.add(a);
            at.add(Integer.valueOf(i));
        }
        if (potions == 0) {
            return "";
        }
        int failedAtBefore = Solver.lastReplayFailedAt();
        String failedOnBefore = Solver.lastReplayFailedOn();
        String failureBefore = Solver.lastReplayFailure();
        List<Step> without = Solver.replay(root, stripped);
        int failedAt = Solver.lastReplayFailedAt();
        String failure = Solver.lastReplayFailure();
        REPLAY_FAILED_AT.set(Integer.valueOf(failedAtBefore));
        REPLAY_FAILED_ON.set(failedOnBefore);
        REPLAY_FAILURE.set(failureBefore);
        boolean ok = failedAt < 0 && without != null && without.size() == stripped.size();
        String firstDiff = "none";
        if (with != null && without != null) {
            int n = Math.min(without.size(), at.size());
            for (int k = 0; k < n; ++k) {
                int planAt = at.get(k).intValue();
                if (planAt >= with.size()) {
                    break;
                }
                Step a = with.get(planAt);
                Step b = without.get(k);
                if (Solver.potionStepDiffers(a, b)) {
                    firstDiff = "@" + (planAt + 1) + " with[" + Solver.potionStepDesc(a) + "] without["
                            + Solver.potionStepDesc(b) + "]";
                    break;
                }
            }
        }
        Step lastWith = with == null || with.isEmpty() ? null : with.get(with.size() - 1);
        Step lastWithout = without == null || without.isEmpty() ? null : without.get(without.size() - 1);
        String line = "potion counterfactual (B174): potions=" + potions + " plan=" + plan.size()
                + " stripped=" + stripped.size() + " replayOk=" + ok
                + " with{loss=" + Math.max(0, startHp - (lastWith == null ? startHp : lastWith.hp))
                + " " + Solver.potionStepDesc(lastWith) + "}"
                + " without{loss=" + Math.max(0, startHp - (lastWithout == null ? startHp : lastWithout.hp))
                + " " + Solver.potionStepDesc(lastWithout) + "}"
                + " firstDiff=" + firstDiff;
        if (!ok) {
            line = line + " failure=" + failure;
        }
        return line;
    }

    /**
     * B174 gate hook: the HP value of the potions left in the bar -- the number the search subtracts
     * at a node to price what the route spent (see {@link #potionValueLeft}).
     */
    public static int potionValueForTest() {
        return Solver.potionValueLeft();
    }

    /** B174 gate hook: the counterfactual line for a plan (empty when the plan spends no potion). */
    public static String potionCounterfactualForTest(World root, List<Action> plan, List<Step> with, int startHp) {
        return Solver.potionCounterfactual(root, plan, with, startHp);
    }

    /**
     * B174 gate hook: the numeric twin of {@link #potionCounterfactual}. It replays the same plan with
     * every potion step removed and reports what that costs, so a gate can ask the only question the
     * log line cannot answer by eye: did the potion buy more than its PotionBook price?
     *
     * <p>Returns {@code {hpLossWithout, potions, replayOk?1:0, winWithout?1:0}} or null when the plan
     * spends no potion. "win" means the stripped replay walked the WHOLE plan and ended with every
     * monster down and the player alive -- i.e. the potions were not needed at all.
     */
    public static int[] potionSkipForTest(World root, List<Action> plan, int startHp) {
        if (root == null || plan == null || plan.isEmpty()) {
            return null;
        }
        ArrayList<Action> stripped = new ArrayList<Action>();
        int potions = 0;
        for (int i = 0; i < plan.size(); ++i) {
            Action a = plan.get(i);
            if (a != null && "potion".equals(a.kind)) {
                ++potions;
                continue;
            }
            stripped.add(a);
        }
        if (potions == 0) {
            return null;
        }
        int failedAtBefore = Solver.lastReplayFailedAt();
        String failedOnBefore = Solver.lastReplayFailedOn();
        String failureBefore = Solver.lastReplayFailure();
        List<Step> without = Solver.replay(root, stripped);
        int failedAt = Solver.lastReplayFailedAt();
        REPLAY_FAILED_AT.set(Integer.valueOf(failedAtBefore));
        REPLAY_FAILED_ON.set(failedOnBefore);
        REPLAY_FAILURE.set(failureBefore);
        boolean ok = failedAt < 0 && without != null && without.size() == stripped.size();
        Step last = without == null || without.isEmpty() ? null : without.get(without.size() - 1);
        boolean allDown = last != null && last.monsterHp != null;
        if (allDown) {
            for (int i = 0; i < last.monsterHp.length; ++i) {
                if (last.monsterHp[i] > 0) {
                    allDown = false;
                }
            }
        }
        boolean alive = last != null && last.hp > 0;
        int loss = last == null ? 0 : Math.max(0, startHp - last.hp);
        return new int[]{loss, potions, ok ? 1 : 0, ok && allDown && alive ? 1 : 0};
    }

    private static boolean potionStepDiffers(Step a, Step b) {
        if (a == null || b == null) {
            return a != b;
        }
        if (a.hp != b.hp || a.block != b.block || a.energy != b.energy || a.turn != b.turn) {
            return true;
        }
        if (a.monsterHp == null || b.monsterHp == null || a.monsterHp.length != b.monsterHp.length) {
            return true;
        }
        for (int i = 0; i < a.monsterHp.length; ++i) {
            if (a.monsterHp[i] != b.monsterHp[i]) {
                return true;
            }
        }
        return !(a.digest == null ? "" : a.digest).equals(b.digest == null ? "" : b.digest);
    }

    /**
     * B176 (user m22904): the key two samples of the SAME board share. With a settled board the
     * transient action-manager fields are stripped ({@link Digest#stable}); a mid-flight sample
     * keeps its raw digest, because a queue that has not run yet is a different position, not a
     * presentation difference.
     */
    /** Harness hook (B176): the visited key a digest would get at the given settle state. */
    public static String positionKeyForTest(String digest, boolean settled) {
        return Solver.positionKey(digest, settled);
    }

    /** B176: how many "kept raw" reasons were printed in this process (bounded, log only). */
    private static int settleReasonLogged;

    static String positionKey(String digest, boolean settled) {
        if (digest == null) {
            return "";
        }
        return settled ? Digest.stable(digest) : digest;
    }

    private static String potionStepDesc(Step s) {
        if (s == null) {
            return "hp=- b=- e=- mhp=- pw=-";
        }
        int mhp = 0;
        if (s.monsterHp != null) {
            for (int i = 0; i < s.monsterHp.length; ++i) {
                mhp += s.monsterHp[i];
            }
        }
        return "hp=" + s.hp + " b=" + s.block + " e=" + s.energy + " mhp=" + mhp + " " + Solver.potionPowers(s.digest);
    }

    private static String potionPowers(String digest) {
        if (digest == null) {
            return "pw=-";
        }
        int i = digest.indexOf(" pw=");
        if (i < 0) {
            return "pw=-";
        }
        int j = digest.indexOf(' ', i + 4);
        return j < 0 ? digest.substring(i + 1) : digest.substring(i + 1, j);
    }


    /**
     * Answers the select screen an action opened while a line is being rebuilt (B79, user m22205).
     *
     * <p>Two things matter here. (1) The plan's uuid decides which PHYSICAL card to pick, so the
     * replay copies the search's answer instead of choosing again -- an id matches the upgraded and
     * the plain copy, a name matches two identical copies in hand. (2) A refusal is retried ONCE
     * after letting the engine settle: the screen can open a few updates after the action that opens
     * it, so "the screen does not offer X" on the first read is sometimes only "not yet". Only a
     * refusal that survives the settle is a fact about the line, and it is raised with a bucket
     * (not-offered / not-settled) so the log can be read without guessing which one happened.
     */
    public static void answerForReplay(Action a) {
        // Legal.apply has answered the opening picker itself. A second
        // screen triggered by that choice still belongs to this step.
        if (a.isSelection() && (a.choice == null || a.choice.indexOf('|') < 0)) {
            checkResumedDrain();
            return;
        }
        // A split with trailing empties has multiple entries exactly when
        // there is a separator. Most actions have no picker at all.
        if (a.choice == null || a.choice.indexOf('|') < 0) {
            // B106: ask the same question expansion asks ("is a screen WAITING for an answer"), not
            // "which screen enum is set". A screen the game is only closing is not a decision, and
            // reading it as one is what made a plan step demand an answer it never had.
            // B190 (user m01149): a screen answered with nothing is still a screen this step walked
            // (screenKinds is what says so), so the replay has to wait for it and confirm it empty
            // instead of treating the step as "asked nothing".
            boolean expected = (a.choice != null && !a.choice.isEmpty())
                    || (a.screenKinds != null && !a.screenKinds.isEmpty());
            if (!Driver.isAwaitingSelection()) {
                if (!expected) {
                    // No answer was recorded and no screen is waiting: this step asked nothing.
                    return;
                }
                // B108: the plan DID record an answer for this step, so a screen was expected here.
                // Returning silently would turn "this line cannot be replayed" into "it played fine"
                // -- exactly the kind of quiet pass the user forbade (m04606). Give the engine a few
                // frames (a screen can open a tick late) and then refuse with the real state.
                if (!Driver.pumpUntilSelection(8) || !Driver.isAwaitingSelection()) {
                    throw new ReplayException("not-settled", "the plan answered a screen ("
                            + a.choice + ") but none opened (" + Driver.selectionState() + ")");
                }
            }
            // B219 (user m00005): this step recorded no answer of any kind (no choice, no
            // screenKinds) and yet a screen is waiting. That is not "an answer was not offered" --
            // it means the step never had an answer to begin with, which is what the appended
            // 结束回合 of 2026-11-28 looked like. Say so, instead of walking the empty answer into
            // answerOneScreen and reporting a generic "chain-unfinished".
            if (!expected && Driver.isAwaitingSelection()) {
                throw new ReplayException("no-answer-for-screen",
                        "the line cannot be replayed: this step recorded no answer (no choice, no"
                        + " screenKinds) but a " + Driver.selectionKind() + " screen is waiting ("
                        + Driver.selectionState() + ")");
            }
            Solver.checkScreenKind(Solver.firstScreen(a.screenKinds), a, 1);
            // B205: the entry point that already knows the screen's recorded states compares them
            // with the live screen's, so "same cards, other order" is answered by state instead of
            // being refused. Passing no surfaces here made that comparison impossible.
            String singleOffered = Solver.firstPrintScreen(a.screenOffered, 1);
            Solver.answerOneScreen(Solver.positionsOn(a.choice,
                            Driver.positionedIds(Driver.selectionCandidates()),
                            singleOffered,
                            Driver.stateRunOf(Driver.selectionCandidates()),
                            singleOffered),
                    a.choice, a.choiceDisplay, a.choiceUuids, a.choicePrints, a, 0,
                    Boolean.TRUE.equals(a.replayLive));
            Solver.checkChainFinished(a, 1);
            return;
        }
        // B86 / P2-57: one action can ask several questions in a row (HeadChase picks from the
        // discard pile and then from the draw pile). The plan stores one answer per screen, '|'
        // separated, and the replay answers them in the order the engine opens them.
        String[] choices = Solver.segments(a.choice);
        String[] displays = Solver.segments(a.choiceDisplay);
        String[] uuids = Solver.segments(a.choiceUuids);
        String[] prints = Solver.splitPrints(a.choicePrints, choices.length);
        String[] offered = Solver.splitPrints(a.screenOffered, choices.length);
        String[] kinds = Solver.segments(a.screenKinds);
        for (int i = a.isSelection() ? 1 : 0; i < choices.length; i++) {
            if (!Driver.pumpUntilSelection(24)) {
                // B140 (user m09491): the chain the plan recorded ends before the plan's answers
                // do. Stopping here would hand a mid-chain state to the caller as if it were the
                // step's outcome, so refuse the line instead.
                throw new ReplayException("chain-unfinished", "the line cannot be replayed: the step"
                        + " answered " + i + " of " + choices.length + " recorded screen(s) and the"
                        + " fight opened no more (" + Driver.selectionState() + "; kind="
                        + Driver.selectionKind() + " handScreen=" + Driver.handScreenSummary() + ")");
            }
            Solver.checkScreenKind(Solver.at(kinds, i), a, i + 1);
            // B205: same as the single-screen path -- with the recorded states the "same cards, other
            // order" case is answered by state; without them the chain used to refuse.
            Solver.answerOneScreen(Solver.positionsOn(choices[i],
                            Driver.positionedIds(Driver.selectionCandidates()),
                            Solver.at(offered, i),
                            Driver.stateRunOf(Driver.selectionCandidates()),
                            Solver.at(offered, i)),
                    choices[i], Solver.at(displays, i), Solver.at(uuids, i), Solver.at(prints, i), a, i,
                    Boolean.TRUE.equals(a.replayLive));
        }
        Solver.checkChainFinished(a, choices.length);
    }

    /**
     * B140 (user m09491): the screen now open must be the KIND the answer was written on.
     *
     * <p>The plan used to carry only the answers, so a replay filled whatever picker happened to be
     * open: when TangPower auto-played a different card, the answer landed on the wrong screen, the
     * mod's action read an empty selection and quietly did nothing, and the sandbox kept a state the
     * real fight never had. A mismatch is not a guess to fix -- it means this line is not replayable.
     */
    private static void checkScreenKind(String recorded, Action a, int screenNo) {
        if (recorded == null || recorded.isEmpty()) {
            return;
        }
        Driver.SelectionKind now = Driver.selectionKind();
        String here = now == null ? "NONE" : now.name();
        if (!recorded.equals(here)) {
            throw new ReplayException("screen-mismatch", "the line cannot be replayed: answer "
                    + screenNo + " of " + Solver.describeChoice(a) + " was recorded on a " + recorded
                    + " screen, but a " + here + " screen is open (" + Driver.selectionState() + ")");
        }
    }

    /**
     * B140 (user m09491): after the plan's last answer the chain has to be over.
     *
     * <p>If the fight opens one more picker, the plan has no answer for it. Reading the state there
     * is reading a half-done step (a swap that never ran, the piles unchanged) -- the silent
     * divergence the user reported. Refusing keeps the search honest: such a line is dropped rather
     * than stored with a state that never happened.
     */
    private static void checkChainFinished(Action a, int answered) {
        Driver.SelectionKind left = Driver.settleForReplay(12);
        if (left != Driver.SelectionKind.NONE) {
            throw new ReplayException("chain-unfinished", "the line cannot be replayed: after "
                    + answered + " answer(s) (" + Solver.describeChoice(a) + ") a " + left
                    + " screen is still waiting and the plan has none for it ("
                    + Driver.selectionState() + ")");
        }
    }

    /** Answers exactly one screen with one recorded answer, retrying once after a settle. */
    private static void answerOneScreen(String resolved, String recorded, String display, String uuids,
                                        String prints, Action a, int screen, boolean live) {
        // B204 (user m01614): "resolved" is the recorded answer re-expressed for the screen that is
        // open (positions resolved); null means the two enumerations do not line up.
        String fail = resolved == null
                ? "not-offered: the line's recorded answer [" + recorded
                        + "] names a copy this screen does not enumerate the same way" : null;
        // B204 (user m01642): "state + position + throw the line away" is only safe where a refusal
        // costs nothing -- a live answer can stop and ask for a recompute. In the sandbox a refusal
        // also costs the branch, so it keeps today's behaviour (state only, then id): the fork came
        // from the live game, so its first copy of a state IS the live game's first copy.
        if (resolved == null && !live) {
            resolved = recorded;
        }
        if (resolved == null) {
            Driver.refuseNow("not-offered", fail.substring("not-offered: ".length()));
            throw new ReplayException("not-offered", "the line cannot be replayed: " + fail);
        }
        String moved=at(segments(a.moved),screen);
        if (!moved.isEmpty()) {
            if (!Driver.resolveSelectionByNames(resolved,display,uuids,prints,moved,
                    at(segments(a.movedUuids),screen),
                    at(splitPrints(a.movedPrints,Math.max(1,Action.chainCount(a.choice))),screen)))
                throw new ReplayException("not-offered","Hand order: "+Driver.lastSelectionFailure());
            checkResumedDrain();
            return;
        }
        if (Driver.resolveSelectionByNames(resolved, display, uuids, prints)) {
            checkResumedDrain();
            return;
        }
        String first = Driver.lastSelectionFailure();
        Driver.SelectionKind after = Driver.settleForReplay(16);
        if (after != Driver.SelectionKind.NONE
                && Driver.resolveSelectionByNames(resolved, display, uuids, prints)) {
            Log.info("replay selection: answered " + Solver.describeChoice(a) + " after settling "
                    + Driver.lastSettlePumps() + " update(s) (first try said " + first + ")");
            checkResumedDrain();
            return;
        }
        String second = Driver.lastSelectionFailure();
        throw new ReplayException(after == Driver.SelectionKind.NONE ? "not-settled" : "not-offered",
                "the line cannot be replayed: " + second
                        + (first.equals(second) ? "" : " -- the first read said " + first));
    }

    private static void checkResumedDrain() {
        Driver.Drain d = Driver.lastAnswerDrain();
        if (d != null && d.refused) {
            String why = Driver.lastRefusal();
            throw new ReplayException("not-settled", "the line cannot be replayed: "
                    + (why == null || why.isEmpty() ? "resumed queue failed" : why));
        }
        if ((d != null && (d.stalled || d.timedOut || (!d.settled && !d.awaitingSelection)))
                || Driver.lastAnswerUnfinished()) {
            String why = Driver.lastRefusal();
            throw new ReplayException("not-settled", "the line cannot be replayed: "
                    + (why != null && !why.isEmpty() ? why
                    : (d != null && d.stalled ? "resumed queue stalled" : "resumed queue unfinished")));
        }
    }

    /** Splits a screen chain of CardPrints on screen-boundary '|', never inside a CardPrint field. */
    public static String[] splitPrints(String joined, int screens) {
        if (screens <= 0) {
            return new String[0];
        }
        if (screens == 1) {
            return new String[]{joined == null ? "" : joined};
        }
        String[] out = new String[screens];
        java.util.Arrays.fill(out, "");
        if (joined == null || joined.isEmpty()) {
            return out;
        }
        int seg = 0;
        int start = 0;
        int n = joined.length();
        for (int i = 0; i < n && seg < screens - 1; i++) {
            if (joined.charAt(i) != '|') continue;
            int next = i + 1;
            int end = next;
            while (end < n && joined.charAt(end) != '|' && joined.charAt(end) != ',') end++;
            String token = joined.substring(next, end);
            if (!token.startsWith("@slot/") && ("free".equals(token) || token.indexOf('=') >= 0)) continue;
            out[seg++] = joined.substring(start, i);
            start = next;
        }
        out[seg] = joined.substring(start);
        return out;
    }

    public static String firstPrintScreen(String joined, int screens) {
        if (joined == null || joined.isEmpty()) return "";
        if (screens <= 1) return joined;
        String[] parts = splitPrints(joined, screens);
        return parts.length > 0 ? parts[0] : "";
    }

    /** Splits a plan's '|' separated chain into one entry per screen ("" -> empty array). */
    private static String[] segments(String joined) {
        if (joined == null || joined.isEmpty()) {
            return new String[0];
        }
        return joined.split("\\|", -1);
    }

    /** The first '|' separated entry of a plan chain ("" -> ""). */
    static String firstScreen(String joined) {
        if (joined == null) return "";
        int at = joined.indexOf('|');
        return at < 0 ? joined : joined.substring(0, at);
    }

    /** Element {@code i} of an array that may be shorter than the chain. */
    private static String at(String[] values, int i) {
        return values != null && i < values.length ? values[i] : "";
    }

    /** The plan's answer, written for a human ("" when the step needs no answer). */
    private static String describeChoice(Action a) {
        if (a == null || a.choice == null || a.choice.isEmpty()) {
            return "?";
        }
        String text = a.choiceDisplay == null || a.choiceDisplay.isEmpty() ? a.choice : a.choiceDisplay;
        return text.replace("|", " → ");
    }

    private static int rankOf(int n, int n2, int n3, int n4) {
        return n + n2 * 4 + n3 * 40 + n4 * 150;
    }

    /**
     * The CURRENT energy, from the same source the game and X-cost cards use.
     *
     * <p>B228: this used to read {@code player.energy.energy}, i.e. the turn's ALLOWANCE. Nothing
     * subtracts a card's cost from that field ({@code EnergyManager.use} only calls
     * {@code EnergyPanel.useEnergy}), so it stays at the turn's maximum while the bar empties: two
     * boards holding 0 and 4 energy were priced and deduped as the same node, and the plan's X value
     * came from the allowance rather than the bar. {@code EnergyPanel.totalCount} is the number
     * {@code AbstractCard.hasEnoughEnergy} and every X-cost card read.
     */
    private static int energyNow() {
        try {
            return AbstractDungeon.player == null ? 0 : Math.max(0, EnergyPanel.totalCount);
        }
        catch (Throwable throwable) {
            return 0;
        }
    }

    private static int powersNow() {
        try {
            return AbstractDungeon.player == null ? 0 : AbstractDungeon.player.powers.size();
        }
        catch (Throwable throwable) {
            return 0;
        }
    }

    private static int score(int n, int n2, boolean bl, boolean bl2, int n3, int n4, int n5, int n6, int deathSaves) {
        return score(n, n2, bl, bl2, n3, n4, n5, n6, deathSaves, 0);
    }

    /** Heuristic for retaining promising prefixes, never the final victory comparator. */
    private static int score(int loss, int potionHp, boolean win, boolean dead, int layer,
                             int enemyHp, int block, int enemies, int saves, int gold) {
        if (dead) return -50000000 - Math.max(0, loss) * 100;
        int board = enemyHp * 20 + enemies * 400 + (win ? 0 : block * 2) + layer;
        return (win ? 10000000 : 0) - loss * StrategicDeficit.POINTS_PER_HP - board;
    }

    public static int goldRate() { return 0; }

    /**
     * The exact score formula, exposed for gate S53 (JUDGMENT.md G2/G5) so the exchange rates and
     * the win/block invariant cannot drift silently. Production code always goes through the search.
     */
    public static int scoreOf(int hpLost, int potionsSpent, boolean win, boolean dead,
                              int layers, int monsterHp, int block, int monstersAlive) {
        return scoreOf(hpLost, potionsSpent, win, dead, layers, monsterHp, block, monstersAlive, 0);
    }

    /** Same formula plus the G3 death-save term (JUDGMENT.md). */
    public static int scoreOf(int hpLost, int potionsSpent, boolean win, boolean dead,
                              int layers, int monsterHp, int block, int monstersAlive,
                              int deathSaves) {
        return scoreOf(hpLost, potionsSpent, win, dead, layers, monsterHp, block, monstersAlive,
                deathSaves, 0);
    }

    /**
     * B146 (user m11490): the same formula plus the gold term, written for gates. {@code goldDelta}
     * is the gold the line gained or spent against the fight's opening gold.
     */
    public static int scoreOf(int hpLost, int potionsSpent, boolean win, boolean dead,
                              int layers, int monsterHp, int block, int monstersAlive,
                              int deathSaves, int goldDelta) {
        // This overload takes a COUNT of potions (what gate S53 and the old callers speak), so it
        // converts at the reference's floor rate first. The search itself prices each potion by its
        // own tier through score(hpLost, potionHp, ...).
        int potionHp = potionsSpent * (sts1solver.search.StrategicDeficit.POTION_POINTS
                / sts1solver.search.StrategicDeficit.POINTS_PER_HP);
        return score(hpLost, potionHp, win, dead, layers, monsterHp, block, monstersAlive, deathSaves, goldDelta);
    }

    // Potion estimates are compared separately. Only HP actually restored counts.
    static int netHpLoss(int hpLoss, int growthHp, int postHeal, int potionHp) {
        return Math.max(0, netHpValue(hpLoss,growthHp,postHeal,potionHp));
    }

    static int netOf(Result result) {
        return Math.max(0, netValueOf(result));
    }

    private static int combatValueOf(Result result) {
        return result.netHpValue != NO_NET ? result.netHpValue : result.hpLoss;
    }

    static int netValueOf(Result result) {
        return combatValueOf(result) - (result.win && !result.escaped ? result.postHeal : 0);
    }

    static int netHpValue(int hpLoss, int growthHp, int postHeal, int potionHp) {
        return hpLoss - postHeal;
    }

    /** B173: gate hook -- the ruler itself is package-private. */
    public static int netHpLossForTest(int hpLoss, int growthHp, int postHeal, int potionHp) {
        return Solver.netHpLoss(hpLoss, growthHp, postHeal, potionHp);
    }

    /** B173: gate hook -- {@link #netOf} is package-private. */
    public static int netOfForTest(Result result) {
        return Solver.netOf(result);
    }

    /**
     * B173 correction (user m21803): a finished result we know lost a given number of HP, so a gate
     * can give it a rich reward screen and prove the ruler still reports every HP of the loss.
     */
    public static Result resultWithLossForTest(int hpLoss) {
        return new Result(new ArrayList<Step>(), false, Math.max(0, hpLoss), 0, 0, 0, 0L,
                "test", 0, 0, new ArrayList<String>(), false, 0, 0, 0, 0, 0, false);
    }

    /** B173: gate hook -- {@link #better} is package-private. */
    public static boolean betterForTest(Result result, Result result2) {
        return Solver.better(result, result2);
    }

    private static int monsterCount() {
        try {
            return AbstractDungeon.getMonsters() == null ? 0 : AbstractDungeon.getMonsters().monsters.size();
        }
        catch (Throwable throwable) {
            return 0;
        }
    }

    private static int aliveCount() {
        try {
            int n = 0;
            ArrayList arrayList = AbstractDungeon.getMonsters().monsters;
            for (int i = 0; i < arrayList.size(); ++i) {
                AbstractMonster abstractMonster = (AbstractMonster)arrayList.get(i);
                if (abstractMonster == null || abstractMonster.isDying || abstractMonster.isEscaping || abstractMonster.currentHealth <= 0) continue;
                ++n;
            }
            return n;
        }
        catch (Throwable throwable) {
            return 0;
        }
    }

    private static int monsterHp() {
        try {
            int n = 0;
            ArrayList arrayList = AbstractDungeon.getMonsters().monsters;
            for (int i = 0; i < arrayList.size(); ++i) {
                AbstractMonster abstractMonster = (AbstractMonster)arrayList.get(i);
                if (abstractMonster == null || abstractMonster.isDying || abstractMonster.currentHealth <= 0) continue;
                n += abstractMonster.currentHealth;
            }
            return n;
        }
        catch (Throwable throwable) {
            return 0;
        }
    }

    private static int block() {
        AbstractPlayer abstractPlayer = AbstractDungeon.player;
        return abstractPlayer == null ? 0 : abstractPlayer.currentBlock;
    }

    private static int[] monsterHps() {
        try {
            ArrayList arrayList = AbstractDungeon.getMonsters().monsters;
            int[] nArray = new int[arrayList.size()];
            for (int i = 0; i < arrayList.size(); ++i) {
                nArray[i] = arrayList.get(i) == null ? 0 : ((AbstractMonster)arrayList.get((int)i)).currentHealth;
            }
            return nArray;
        }
        catch (Throwable throwable) {
            return new int[0];
        }
    }

    private static int[] monsterMaxHps() {
        try {
            ArrayList arrayList = AbstractDungeon.getMonsters().monsters;
            int[] nArray = new int[arrayList.size()];
            for (int i = 0; i < arrayList.size(); ++i) {
                nArray[i] = arrayList.get(i) == null ? 0 : ((AbstractMonster)arrayList.get((int)i)).maxHealth;
            }
            return nArray;
        }
        catch (Throwable throwable) {
            return new int[0];
        }
    }

    private static String[] monsterNames() {
        try {
            List<AbstractMonster> arrayList = AbstractDungeon.getMonsters().monsters;
            String[] stringArray = new String[arrayList.size()];
            // The same labels the plan rows use, ranks included: a step's target is matched against
            // this array. MonsterLabels ignores null slots, so the engine order is already suitable.
            for (int i = 0; i < arrayList.size(); ++i) {
                stringArray[i] = arrayList.get(i) == null
                        ? "?" : MonsterLabels.of(arrayList.get(i), arrayList);
            }
            return stringArray;
        }
        catch (Throwable throwable) {
            return new String[0];
        }
    }

    /**
     * B129 (user m05700): does the line that is actually being printed end by leaving the fight?
     *
     * <p>The session kept that fact in a single flag that only followed its best node; the printed
     * plan can come from a different stored line (the deepest one, a split), and then the panel
     * showed a plan ending in the smoke bomb while the result still said the fight was running.
     * The flag now rides on the action, and the fallback keeps the old answer for lines whose last
     * action was never expanded here.
     */
    private static boolean planEscaped(List<Step> steps, boolean fallback) {
        if (steps != null && !steps.isEmpty()) {
            Step last = steps.get(steps.size() - 1);
            if (last.action != null && last.action.escaped) {
                return EscapePolicy.mayRecommendEscape();
            }
        }
        return fallback;
    }

    private static boolean roomEscaped() {
        // B129 (m05700 #1): "smoked" is set the moment the potion is used, but the fight is only
        // really left once the escape animation has finished and the room called endBattle(). The
        // sandbox runs that frame in Driver.tickEscapeFrame(); a node taken before it must not count
        // as an escape, otherwise a truncated drain could bank the escape value without leaving.
        try {
            return AbstractDungeon.getCurrRoom() != null && AbstractDungeon.getCurrRoom().smoked
                    && Driver.combatOver();
        }
        catch (Throwable throwable) {
            return false;
        }
    }

    private static int hp() {
        AbstractPlayer abstractPlayer = AbstractDungeon.player;
        return abstractPlayer == null ? 0 : abstractPlayer.currentHealth;
    }

    private static int playerMaxHealth() {
        AbstractPlayer p = AbstractDungeon.player;
        return p == null ? 0 : p.maxHealth;
    }

    private static int playerGold() {
        AbstractPlayer p = AbstractDungeon.player;
        return p == null ? 0 : p.gold;
    }

    /** Cards the master deck already has upgraded (Lesson Learned's unit, P2-36). */
    private static int upgradedCards() {
        AbstractPlayer p = AbstractDungeon.player;
        if (p == null || p.masterDeck == null || p.masterDeck.group == null) {
            return 0;
        }
        int n = 0;
        java.util.ArrayList<AbstractCard> g = p.masterDeck.group;
        for (int i = 0; i < g.size(); i++) {
            AbstractCard c = g.get(i);
            if (c != null && c.upgraded) {
                n++;
            }
        }
        return n;
    }

    /**
     * Sum of the permanent damage the deck's Ritual Dagger carries (its {@code misc}), P2-36.
     * RitualDaggerAction bumps {@code misc} on the master deck card when the dagger kills, so the
     * delta across a line is exactly the damage it gained.
     */
    private static int ritualDamage() {
        AbstractPlayer p = AbstractDungeon.player;
        if (p == null || p.masterDeck == null || p.masterDeck.group == null) {
            return 0;
        }
        int n = 0;
        java.util.ArrayList<AbstractCard> g = p.masterDeck.group;
        for (int i = 0; i < g.size(); i++) {
            AbstractCard c = g.get(i);
            if (c != null && "RitualDagger".equals(c.cardID)) {
                n += Math.max(0, c.misc);
            }
        }
        return n;
    }

    /** One pass over the master deck for both P2-36 units, so a node pays for it once. */
    private static void readDeckGrowth(Choice choice) {
        AbstractPlayer p = AbstractDungeon.player;
        if (p == null || p.masterDeck == null || p.masterDeck.group == null) {
            return;
        }
        int up = 0;
        int ritual = 0;
        java.util.ArrayList<AbstractCard> g = p.masterDeck.group;
        for (int i = 0; i < g.size(); i++) {
            AbstractCard c = g.get(i);
            if (c == null) {
                continue;
            }
            if (c.upgraded) {
                up++;
            }
            if ("RitualDagger".equals(c.cardID)) {
                ritual += Math.max(0, c.misc);
            }
        }
        choice.upgradedCards = up;
        choice.ritualDamage = ritual;
    }

    /**
     * P7 (user m00001): how many potions the search may actually drink from the root. Deliberately
     * stricter than {@link #potionsLeft()}: a Smoke Bomb sits in the belt but Legal never offers it
     * as a drink. P7c: this is no longer the tier ceiling by itself -- see {@link #potionSlots(World)}
     * and {@code PotionTieredSession.tierCount}: a tier above today's count still differs whenever
     * the fight can create a potion (Entropic Brew, Alchemize, mod potions), so the ceiling is the
     * belt capacity, and this count only decides whether the job tiers at all.
     */
    static int potionCountUsable(World world) {
        int n = 0;
        try {
            world.install();
            try {
                ArrayList bar = AbstractDungeon.player.potions;
                for (int i = 0; i < bar.size(); ++i) {
                    Object p = bar.get(i);
                    if (p == null || p instanceof PotionSlot) continue;
                    if (PotionBook.usable((com.megacrit.cardcrawl.potions.AbstractPotion)p)) ++n;
                }
            } finally {
                world.uninstall();
            }
        } catch (Throwable throwable) {
            return 0;
        }
        return n;
    }

    /**
     * P7c (user m00172): the belt capacity the GAME reports, not a constant. Vanilla is three slots,
     * but Potion Belt and mods raise {@code AbstractPlayer.potionSlots}, and that capacity -- not
     * today's potion count -- bounds how many potions a line may drink, because a fight can refill
     * the belt (Entropic Brew, Alchemize, mod potions). Falls back to the live belt size when the
     * field reports nothing, and 0 when the game cannot be inspected.
     */
    static int potionSlots(World world) {
        try {
            world.install();
            try {
                if (AbstractDungeon.player == null) return 0;
                int slots = AbstractDungeon.player.potionSlots;
                if (slots <= 0) {
                    ArrayList bar = AbstractDungeon.player.potions;
                    slots = bar == null ? 0 : bar.size();
                }
                return Math.max(0, slots);
            } finally {
                world.uninstall();
            }
        } catch (Throwable throwable) {
            return 0;
        }
    }

    /** P7: potion steps already taken along this line. */
    static int potionUses(List<Action> path) {
        int n = 0;
        for (int i = 0; i < path.size(); ++i) {
            Action a = path.get(i);
            if (a != null && "potion".equals(a.kind)) ++n;
        }
        return n;
    }

    /** P7: the same candidate list with every potion action removed (the tier's ceiling is reached). */
    static List<Action> withoutPotions(List<Action> acts) {
        ArrayList<Action> out = new ArrayList<Action>(acts.size());
        for (int i = 0; i < acts.size(); ++i) {
            Action a = acts.get(i);
            if (a == null || !"potion".equals(a.kind)) out.add(a);
        }
        return out;
    }

    private static int potionsLeft() {
        try {
            int n = 0;
            ArrayList arrayList = AbstractDungeon.player.potions;
            for (int i = 0; i < arrayList.size(); ++i) {
                if (arrayList.get(i) == null || arrayList.get(i) instanceof PotionSlot) continue;
                ++n;
            }
            return n;
        }
        catch (Throwable throwable) {
            return 0;
        }
    }

    /**
     * The HP value of every potion still in the bar (PotionBook tiers). A route's potion cost is
     * this number at the root minus this number at the node, so a cheap potion and a Fairy in a
     * Bottle no longer cost the same.
     */
    private static int potionValueLeft() {
        try {
            int hp = 0;
            ArrayList bar = AbstractDungeon.player.potions;
            for (int i = 0; i < bar.size(); ++i) {
                Object p = bar.get(i);
                if (p == null || p instanceof PotionSlot) continue;
                hp += PotionBook.valueHp((com.megacrit.cardcrawl.potions.AbstractPotion)p);
            }
            return hp;
        }
        catch (Throwable throwable) {
            return 0;
        }
    }

    private static boolean monstersDead() {
        // B128 (user m05245): a fight the player LEFT is over, but it is not a victory.
        // room.endBattle() clears the action queue and (through onVictory) heals -- that made
        // Driver.combatOver() true while getCurrRoom().smoked says the player ran away, and the
        // search booked the smoke bomb line as a WIN with rewards.
        // B219 (user m00005): the first of the two A20 act-3 bosses dying is not "the fight
        // continues" -- the room simply loads the second one, so combatOver() goes back to false.
        // Only an A20 act-3 boss room can answer true here; every other fight is unchanged.
        return (Driver.combatOver() || BossSplit.reached()) && !Solver.roomEscaped();
    }

    private static List<Action> candidates(World world) {
        return candidates(world, Integer.MAX_VALUE);
    }

    /** P9: the same candidates, with the potion branch capped by what the line may still drink. */
    private static List<Action> candidates(World world, int potionQuotaLeft) {
        return candidates(world,potionQuotaLeft,null);
    }

    private static List<Action> candidates(World world,int potionQuotaLeft,Session owner) {
        world.install();
        try {
            // B125 (m03996 #2): a decided fight has no decisions; Legal.actions() answers empty
            // for it, and the search must treat that as TERMINAL instead of inventing a step.
            if (Driver.combatOver()) {
                return new ArrayList<Action>();
            }
            // B219 (user m00005): the first act-3 boss is down and the second has not been taken as
            // its own fight yet: this line ends here. Without this the search walked straight into
            // the second boss and produced a plan three steps longer than the live fight.
            if (BossSplit.reached()) {
                return new ArrayList<Action>();
            }
            // B162 (user m16041): a screen that is already waiting is the decision. Answering it is a
            // step of the plan, so a search started while the player is looking at a picker produces
            // "答选牌（选：…）" first instead of a plan that starts one click too late.
            List<Action> waiting = Legal.selectionActions();
            if (!waiting.isEmpty()) {
                return waiting;
            }
            List<Action> list = Legal.actions(potionQuotaLeft);
            if(owner!=null && owner.allowProjection && !Solver.rolloutEnabled())
                owner.planBasic(world,list);
            return list;
        }
        finally {
            world.uninstall();
        }
    }

    static final class Profile {
        int transfers, cut, parkedCut, certificates;
        long fork;
        long install;
        long apply;
        long readBack;
        long digest;
        long uninstall;
        int nodes;
        int nodeBudget;
        int transpositions;
        int skipped;

        Profile() {
        }

        String line() {
            long l = this.fork + this.install + this.apply + this.readBack + this.digest + this.uninstall;
            return "profile: nodes=" + this.nodes + "/" + this.nodeBudget + " transposed=" + this.transpositions + " skipped=" + this.skipped + " fork=" + Profile.ms(this.fork) + "(clone=" + Profile.ms(World.tClone) + ",container=" + Profile.ms(World.tContainer) + ",color=" + Profile.ms(World.tColor) + ") cloneTop=" + World.cloneCostReport() + " install=" + Profile.ms(this.install) + " apply=" + Profile.ms(this.apply) + " readBack=" + Profile.ms(this.readBack) + " digest=" + Profile.ms(this.digest) + " uninstall=" + Profile.ms(this.uninstall) + " total=" + Profile.ms(l);
        }

        private static String ms(long l) {
            return l / 1000000L + "ms";
        }
    }

    public static final class Result {
        public final List<Step> plan;
        public final boolean win;
        public final int hpLoss;
        public int goldDelta, growthHp, curses;
        // Immutable numerical route for independent valuation after verification.
        List<sts1solver.fast.vanilla.Move> verifiedMoves;
        sts1solver.fast.vanilla.BattlePlanner.Result verifiedRoute;
        public List<String> gains = Collections.emptyList();
        boolean priceConflict, compareBeltWins;
        final boolean multipleSmart;
        public sts1solver.fast.VictoryOrder order = sts1solver.fast.VictoryOrder.HP_FIRST;
        public final int potionsUsed;
        /** Sum of the SMART expectations, kept separate from actual HP loss. */
        public final int potionHpSpent;
        public final int predictedTurns;
        public final int nodes;
        public final int expansions;
        public final long millis;
        public final String reason;
        public final int layersRun;
        public final int maxBranch;
        public final List<String> promptCards;
        public final boolean escaped;
        public final int maxLayers;
        public final int choiceBranches;
        public final int splitStates;
        public final int deepestActions;
        public final boolean deepestRoute;
        /** G3 (JUDGMENT.md): Lizard Tail / Fairy in a Bottle uses this route needed. */
        public final int deathSaves;
        /**
         * The reference's `IsCompleteVictory` (CombatSolver-main `src\Search\SolverInterimResultOrdering.cs:5-13`):
         * a victory only counts once it has a real action behind it. There the solver can hold a
         * "won" node whose actions are still projected, so publishing needs `actionCount > 0`
         * (plus all enemies dead, player alive, projected HP > 0 -- all implied by our engine's
         * `Driver.combatOver()`). We keep the same predicate as a separate flag instead of folding
         * it into {@link #win}: win is the engine's verdict, this says whether it is replayable.
         */
        public final boolean completeVictory;

        /**
         * m00448: this answer is a pause snapshot -- the best COMPLETE line found so far, with the tree
         * still alive. The panel marks it "未算完，点「计算」继续"; it is never cached as a final answer.
         */
        public boolean pausedSnapshot;
        /** Compact proposals are distinct from full native beam expansions. */
        public int projected;
        /** Wall time and work for the entire UI search, excluding pauses.
         * Keep the native counters untouched for node limits and benchmarks. */
        public long searchWork = -1;
        public double searchMillis = -1;

        /**
         * P9 (user m00711): the ladder itself finished -- all potion tiers/cells ran (or the win was
         * proven optimal), as opposed to a job cut off by 停止 or by the budget. Only an answer with
         * this flag may enter {@link sts1solver.search.PlanCache}: a stopped/skipped half line used to
         * be stored as "a converged answer" and was then served back forever (B226: 计算 looked dead
         * and a save-scum got the same half answer again).
         */
        public boolean terminal;
        public boolean engineSearch;

        /**
         * m00448 (user m00448 #2): the line does not drink every potion the per-slot policy marked
         * FORCE. "Missing forced potions" is reported as no solution, never silently downgraded.
         */
        public boolean forcedUnsatisfied;

        /** A bounded beam cannot certify an optimum, including a zero-loss win. */
        public boolean provenOptimal;

        /** Current HP after the final simulated action, or -1 if unavailable. */
        public int endHp() {
            if (plan != null && !plan.isEmpty()) return plan.get(plan.size() - 1).hp;
            return startHp < 0 ? -1 : startHp - combatValueOf(this);
        }

        /**
         * HP the player had when the plan was made (before its first action), -1 when unknown.
         *
         * <p>The panel's first turn row prints "HP a -> b". {@link Step#hp} is read AFTER a step, so
         * using the first step's own value as the start of the row showed the HP the turn had
         * already spent (an Offering or a Hemokinesis made the row start at the wrong number, user
         * m00002 item 3: the panel must not print numbers the sandbox did not produce).
         */
        public int startHp = -1;
        /** Live nodes still unexplored when the search stopped (0 = the frontier ran dry). */
        public int frontierLeft;

        /**
         * True when the search stopped on a LIMIT (time / node cap / layer cap / stop request) and
         * may therefore have real work left; false means the beam frontier ran dry, i.e. it
         * converged. Derived as {@code !frontierExhausted}: every loop exit other than a dry
         * frontier is a limit. The panel must not call the parked beam overflow "candidates still
         * to expand" after a converged search (user m19708).
         */
        public boolean cutShort;

        /** The live frontier ran out at this beam width. NOT a proof of exhaustiveness: beam
         *  truncation may have dropped lines earlier, so the UI must not call this "all routes". */
        public boolean frontierExhausted;
        /** B44: true when the returned line was walked to the end of the battle (win or death). */
        public boolean lineFinished;

        /**
         * B78 (user m21889): the printed plan was REPLAYED to the end without losing a step.
         *
         * <p>{@link #win} is the exploration tree's verdict and stays that (JUDGMENT.md R1). This
         * flag answers a different question: can the steps being shown actually be played in this
         * order? A line that fails to replay is not offered as 可赢 and the autopilot refuses it,
         * because printing the names from one tree next to the state of another is exactly how the
         * panel asked for a card that had already been exhausted.
         */
        public boolean planVerified = true;
        /** Index of the step that could not be replayed (-1 when the whole line replayed). */
        public int planFailedAt = -1;
        /** Label of that step, or "". */
        public String planFailedOn = "";
        /** How many steps the search's own line had (the printed plan may be a shorter prefix). */
        public int planRequested;

        /** Pending victory healing. Applied once when comparing wins, never to replay HP. */
        public int postHeal;

        /** Nonnegative net loss when available. Use netOf for uninitialized results. */
        public int netHpLoss = -1;
        /** Signed loss before room rewards. netValueOf subtracts postHeal once. */
        public int netHpValue = NO_NET;

        /**
         * L1 (user m17363): the post-combat reward this winning line earns (gold, cards, relic,
         * potions read from the engine's own settlement). The panel prints it as "战后 +X 金 +Y 卡"
         * so the reason the line killed the Looter is visible instead of being a hidden score term.
         */
        public PostCombatLoot.Loot loot;

        /** Layers explored after a winning line was already in hand (A0: >0 means it kept going). */
        public int layersAfterFirstWin;

        /**
         * A3 (docs/SEARCH-OPTIONS.md §7.2): how many candidates were parked because the beam could
         * not keep them, and how many of those the leftover budget managed to re-run. A non-zero
         * `deferred` with `promoted == 0` means "there was more to look at and no budget for it" --
         * the panel is allowed to say that, and only that.
         */
        public int deferred;
        public int promoted;
        /** B72: how many of those promotions came from an earlier layer than the one that dried up. */
        public int promotedEarlier;
        /**
         * B103: why none of {@link #deferred} was replayed, in words the panel can print.
         *
         * <p>Null when something was replayed (or nothing was parked). "deferred &gt; 0 and
         * promoted == 0" alone is not an explanation: the parked pass can be refused for the
         * budget, for its own shared ceiling, for the layer cap, or because the rebuild did not
         * reproduce the parked state -- and those call for different things from the player.
         */
        public String deferredWhy;

        /**
         * P2-11b: the same two numbers for the WHOLE job, not just the pass that produced this
         * line. The panel counts every pass (a portfolio runs four, the quick path up to two), so
         * the headline must not say "only 256 branches" while the panel says 20602 -- that reads
         * like two different searches. `nodes`/`expansions` stay per pass because they describe
         * how thoroughly THIS answer was explored; these totals describe the effort behind it.
         */
        public int totalNodes;
        public int totalExpansions;
        /**
         * B179 (user m23836): the work of the PASS that produced this answer, next to the job-wide
         * totals above. A widening ladder spends its rungs in one session; the panel counts every
         * rung, so the headline has to name both or it reads like two different searches.
         *
         * <p>{@code nodes}/{@code expansions} already mean "this pass"; these are the same numbers
         * kept under a name that cannot be confused with the totals.
         */
        public int passNodes;
        public int passExpansions;
        /** How many search passes (portfolio members / widening rungs) contributed; >= 1. */
        public int passes = 1;

        Result(List<Step> list, boolean bl, int n, int n3, int n4, int n5, long l, String string, int n6, int n7, List<String> list2, boolean bl2, int n8, int n9, int n10, int n11, int saves, boolean bl3) {
            this.plan = list;
            this.win = bl && !bl2;
            this.hpLoss = n;
            // B53: both call sites used to pass a literal 0 here, so every result claimed "no potion
            // drunk" -- the panel never showed one, and compareRoutes ranked a potion line exactly
            // like a potion-free one. The plan is the truth: count its potion steps and price them.
            int used = 0;
            int potionHp = 0;
            int smartSlots=0;
            if (list != null) {
                for (int i = 0; i < list.size(); i++) {
                    Step step = list.get(i);
                    if (step == null || step.action == null) continue;
                    used+=step.passiveUsed;
                    potionHp+=step.passivePrice;
                    if (!step.action.isPotion()) continue;
                    ++used;
                    int price=PotionPolicy.cost(step.action);
                    potionHp+=price;
                    if(price>0 && step.action.potionSlot>=0) smartSlots|=1<<step.action.potionSlot;
                }
            }
            this.multipleSmart=Integer.bitCount(smartSlots)>1;
            this.potionsUsed = used;
            this.potionHpSpent = potionHp;
            this.predictedTurns = n3;
            this.nodes = n4;
            this.expansions = n5;
            this.millis = l;
            this.reason = string;
            this.layersRun = n6;
            this.maxBranch = n7;
            this.promptCards = list2;
            this.escaped = bl2;
            this.maxLayers = n8;
            this.choiceBranches = n9;
            this.splitStates = n10;
            this.deepestActions = n11;
            this.deathSaves = saves;
            this.deepestRoute = bl3;
            this.completeVictory = this.win && list != null && !list.isEmpty();
            if (this.completeVictory && list.get(list.size()-1)!=null)
                this.postHeal = list.get(list.size()-1).postHeal;
            this.totalNodes = n4;
            this.totalExpansions = n5;
            this.passNodes = n4;
            this.passExpansions = n5;
        }

        public String summary() {
            return (this.win ? "win" : (this.escaped ? "escape" : "no-win")) + " splits=" + this.splitStates + " deepest=" + this.deepestActions + " hpLoss=" + this.hpLoss + " potions=" + this.potionsUsed + " potionHp=" + this.potionHpSpent + " saves=" + this.deathSaves + " complete=" + this.completeVictory + " turns=" + this.predictedTurns + " nodes=" + this.nodes + " totalNodes=" + this.totalNodes
                    + " expansions=" + this.expansions + " totalExpansions=" + this.totalExpansions
                    + " goldDelta=" + this.goldDelta + " priority=" + this.order
                    + " passes=" + this.passes
                    + " " + this.millis + "ms reason=" + this.reason + " layers=" + this.layersRun + " maxBranch=" + this.maxBranch + " deferred=" + this.deferred + " promoted=" + this.promoted;
        }

        public String planText() {
            StringBuilder stringBuilder = new StringBuilder();
            for (int i = 0; i < this.plan.size(); ++i) {
                if (i > 0) {
                    stringBuilder.append(" | ");
                }
                stringBuilder.append(this.plan.get((int)i).action.label);
            }
            return stringBuilder.toString();
        }

        /**
         * B125 (m03996 #7): the sandbox's own account of every plan step -- the turn the step ran in,
         * the HP/energy/block it left behind and the monsters' HP. The panel only prints the labels, so
         * when live play and the prediction disagree this line says WHICH beat drifted instead of
         * leaving the report to guess. `!stuck` marks an end turn that closed a turn no later step ever
         * left (the shape that put four end turns in one turn row).
         */
        public String planTrace() {
            // B126 (user m04653): t=<before>-><after>, so a step the fight ends by itself reads
            // "t=2->4 skip=1" instead of hiding the jump. B125 marked every end turn that followed
            // another end turn as !stuck because it compared the step's START turn with the previous
            // step's; only an end turn whose own after == before did not move the fight is stuck.
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < this.plan.size(); ++i) {
                Step st = this.plan.get(i);
                if (st == null || st.action == null) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append(" | ");
                }
                sb.append(i + 1).append(":t=").append(st.turnBefore).append("->").append(st.turnAfter)
                        .append(" hp=").append(st.hp)
                        .append(" b=").append(st.block)
                        .append(" e=").append(st.energy)
                        .append(" mhp=").append(totalHp(st.monsterHp));
                int skipped = st.turnAfter - st.turnBefore - (st.action.isEndTurn() ? 1 : 0);
                if (skipped > 0) {
                    sb.append(" skip=").append(skipped);
                }
                if (st.action.isEndTurn() && st.turnAfter == st.turnBefore) {
                    sb.append("!stuck");
                }
                java.util.List<String> auto = st.action.autoPlays;
                if (auto != null && !auto.isEmpty()) {
                    sb.append(" auto=").append(auto);
                }
            }
            return sb.toString();
        }

        private static int totalHp(int[] hp) {
            if (hp == null) {
                return -1;
            }
            int sum = 0;
            for (int i = 0; i < hp.length; ++i) {
                sum += Math.max(0, hp[i]);
            }
            return sum;
        }
    }

    private static final class Source {
        final World board;
        int retained;
        Source(World board) { this.board=board; }
    }
    static final class Choice {
        Source source;
        World child;
        String digest;
        int hp;
        int turn;
        int potions;
        /** Sum of PotionBook.valueHp over the bar: what the potions still held are worth. */
        int potionHp;
        int mhp;
        EngineBeam.Rank engineRank;
        /** P2-35: the player's own max HP and gold inside this node (growth is measured on them). */
        int maxHealth;
        int gold;
        /** P2-36: master deck cards already upgraded (Lesson Learned) ... */
        int upgradedCards;
        /** P2-36: sum of the deck's permanent damage (Ritual Dagger's misc), in points. */
        int ritualDamage;
        /**
         * m22600: HP this board would heal at victory (PostCombatHealing.bound() read inside this
         * node's own world). It is per node on purpose: the live player's heal is a constant for
         * every winner, so reading it at scoring time gave the search no reason to play the card.
         */
        int postHeal;
        /**
         * L1 (user m17363): what this board's post-combat reward screen is worth, read in this
         * node's own world by {@link PostCombatLoot} (only on a win, and only while 局外 is counted).
         */
        PostCombatLoot.Loot loot;
        int block;
        int energy;
        int powers;
        int alive;
        boolean win;
        boolean dead;
        boolean escaped;
        int monsters;
        int fairies;
        boolean lizardTail;
        String choice = "";
        /** Same answer as {@link #choice}, written for the panel ("防御+"). */
        String choiceDisplay = "";
        /** B79: uuids of the cards in {@link #choice}, so a replay copies the pick, not re-derives it. */
        String choiceUuids = "";
        /**
         * B98 (user m02347): the state each named card carried inside this node. uuids are fork local
         * (the live game never saw them), so the print is the copy of the pick that survives a replay
         * into another engine.
         */
        String choicePrints = "";
        /** B140 (user m09491): the KIND of screen each answer was given on, '|' joined. */
        String screenKinds = "";
        /**
         * B203 (user m01393): what each of those screens OFFERED, the state of every card in the order
         * the screen listed them, '|' between screens -- the sandbox's side of the question "was the
         * card the plan wants even on this screen?".
         */
        String screenOffered = "";
        /**
         * B135 (user m07728): the cards the fight played by itself while THIS branch's answer
         * resolved. Per branch, because the answer decides which card gets auto-played.
         */
        java.util.List<String> autoPlays = new java.util.ArrayList<String>();
        /**
         * B176 (user m22904): true when {@link #digest} was sampled on a finished board, so its
         * action-manager fields (ph/q/use/end) may be dropped when it is used as a visited key.
         */
        boolean settled = true;
        /** B176: the canonical visited key for this board; see {@link Solver#positionKey}. */
        String positionKey = null;
        /**
         * B178 (user m23534): why the board was NOT settled at sampling time, captured here and not
         * later -- reading {@code Driver.settleBlock()} when the log line is written reports the state
         * after the drain, which is always "" and made the diagnostic useless.
         */
        String settleWhy = "";

        private Choice() {
        }
    }

    static final class Node {
        World world;
        Source source;
        final List<Action> path;
        final int score;
        final int rank;
        EngineBeam.Rank engineRank;
        final int hpLoss;
        final int turn;
        final boolean win;
        final boolean dead;
        final int monsters;
        final int deathSaves;
        final String digest;
        /**
         * B215 (user m00993): this line's birth noise, drawn once from {@link #digest}. Added to
         * {@link #rank} by every ordering (beam cut, parked pool, replay) so the tie between lines
         * whose real value has not landed yet is broken by something other than the digest string.
         */
        final int noise;
        /** B176: the canonical visited key (see {@link Solver#positionKey}); null means raw digest. */
        String positionKey;
        /** m22600: post-combat heal this node's board would get; see {@link Choice#postHeal}. */
        int postHeal;
        /** L1: the reward screen this node's win would earn; see {@link Choice#loot}. */
        PostCombatLoot.Loot loot;
        /**
         * B173 (user m21300): what this line costs on the ONE ruler the panel, the in-rung best and
         * the cross-rung merge all use -- growth credit, the post-combat heal and the win's loot are
         * subtracted, the potions it drinks are added back. -1 until {@code expandAndRecord} fills it.
         */
        int netHpLoss = -1;
        /** m00420: signed twin of {@link #netHpLoss} -- the number every ordering reads. */
        int netHpValue = NO_NET;
        /**
         * P9 (user m00005 #3): potions this line has drunk so far, kept incrementally so the tiered
         * search does not walk the whole path on every expansion. -1 means "not tracked" -- paths
         * that never set it (the blocking solve, the rollout) fall back to {@link Solver#potionUses}.
         */
        int potionsUsed = -1;

        // Only competing victories need pricing. Cache the incumbent's cost and
        // reconstruct promoted paths from their own actions, including refills.
        private int expectedHp = -1;
        int potionCost() {
            if (potionsUsed == 0) return 0;
            if (expectedHp < 0) {
                expectedHp = 0;
                for (Action action : path) expectedHp += PotionPolicy.cost(action);
            }
            return expectedHp;
        }

        Node(World world, List<Action> list, int n, int n2, int n3, int n4, boolean bl, boolean bl2, int n5, int n6, String string) {
            this.world = world;
            this.path = list;
            this.score = n;
            this.rank = n2;
            this.hpLoss = n3;
            this.turn = n4;
            this.win = bl;
            this.dead = bl2;
            this.monsters = n5;
            this.deathSaves = n6;
            this.digest = string;
            this.noise = Solver.lineNoise(string);
        }
    }

    /**
     * A3: a candidate the beam could not keep. Only the replayable path and its ranking are stored --
     * keeping the World would cost as much as the node itself and defeat the point of the beam.
     */
    private static final class Deferred {
        final List<Action> path;
        final int score;
        final int rank;
        /** B215: the line's birth noise, same value its Node drew from the same digest. */
        final int noise;
        final int hpLoss;
        final int layer;
        final int deathSaves;
        final String digest;
        /** B176: the canonical visited key recorded with the parked node; null means raw digest. */
        final String positionKey;

        Deferred(List<Action> path, int score, int rank, int hpLoss, int layer, int deathSaves, String digest, String positionKey) {
            this.path = path;
            this.score = score;
            this.rank = rank;
            this.noise = Solver.lineNoise(digest);
            this.hpLoss = hpLoss;
            this.layer = layer;
            this.deathSaves = deathSaves;
            this.digest = digest;
            this.positionKey = positionKey;
        }
    }

    /** Park a beam overflow candidate, keeping the list bounded without dropping the best ones. */
    private static void defer(List<Deferred> deferred, Node node, int layer) {
        Solver.defer(deferred, node, layer, 0);
    }

    /** P7: same, with a per-tier ceiling so a wider beam can park more than the global 2000. */
    private static void defer(List<Deferred> deferred, Node node, int layer, int cap) {
        if (node == null || node.path == null || node.digest == null) {
            return;
        }
        int limit = cap > 0 ? Math.max(Limits.deferred(), cap) : Limits.deferred();
        if (deferred.size() < limit) {
            deferred.add(new Deferred(node.path, node.score, node.rank, node.hpLoss, layer, node.deathSaves, node.digest, node.positionKey));
            return;
        }
        int worst = 0;
        for (int i = 1; i < deferred.size(); i++) {
            Deferred d = deferred.get(i);
            Deferred w = deferred.get(worst);
            if (d.rank < w.rank || (d.rank == w.rank && d.score < w.score)) {
                worst = i;
            }
        }
        Deferred w = deferred.get(worst);
        if (node.rank < w.rank || (node.rank == w.rank && node.score <= w.score)) {
            return;
        }
        deferred.set(worst, new Deferred(node.path, node.score, node.rank, node.hpLoss, layer, node.deathSaves, node.digest, node.positionKey));
    }

    /**
     * B215 (user m00993): order the parking lot so the replay quota is spread over openings.
     *
     * <p>Before this, the pass walked the pool in plain rank order and stopped at the promotion
     * limit, so the lines that were already best on the layer they were parked at took every slot:
     * "kept=2000 promoted=240 duplicate=1388" -- the rest of the pool, including the seal line parked
     * at layer 2 with a rank 240 points below the survivors, was never replayed in ANY pass.
     *
     * <p>Now the pool is grouped by {@link #deferredBucket} (parked layer + the first two actions) and
     * the slots are handed out round-robin: one line per opening, then a second per opening, and so on.
     * Inside a bucket the old order still holds (noised rank, then score, then digest), so a bucket
     * with many lines still offers its best first. The pool size, the admission rule and the quota are
     * unchanged -- this only changes WHICH parked line gets the slot.
     *
     * <p>{@code search.deferredRotation=off} restores the pure rank scan.
     */
    private static void sortDeferred(List<Deferred> deferred) {
        Collections.sort(deferred, new Comparator<Deferred>() {
            @Override
            public int compare(Deferred a, Deferred b) {
                int rankA = a.rank + a.noise;
                int rankB = b.rank + b.noise;
                if (rankA != rankB) {
                    return rankB - rankA;
                }
                if (a.score != b.score) {
                    return b.score - a.score;
                }
                return a.digest.compareTo(b.digest);
            }
        });
        if (!Limits.deferredRotation() || deferred.size() < 2) {
            return;
        }
        java.util.LinkedHashMap<String, java.util.List<Deferred>> buckets =
                new java.util.LinkedHashMap<String, java.util.List<Deferred>>();
        for (int i = 0; i < deferred.size(); ++i) {
            Deferred d = deferred.get(i);
            String key = Solver.deferredBucket(d);
            java.util.List<Deferred> bucket = buckets.get(key);
            if (bucket == null) {
                bucket = new java.util.ArrayList<Deferred>();
                buckets.put(key, bucket);
            }
            bucket.add(d);
        }
        if (buckets.size() < 2) {
            return;
        }
        java.util.ArrayList<Deferred> ordered = new java.util.ArrayList<Deferred>(deferred.size());
        for (int round = 0; ; ++round) {
            boolean any = false;
            for (java.util.Iterator<java.util.List<Deferred>> it = buckets.values().iterator(); it.hasNext(); ) {
                java.util.List<Deferred> bucket = it.next();
                if (round < bucket.size()) {
                    ordered.add(bucket.get(round));
                    any = true;
                }
            }
            if (!any) {
                break;
            }
        }
        deferred.clear();
        deferred.addAll(ordered);
    }

    private static int promotionDepth() {
        Integer d = PROMOTION_DEPTH.get();
        return d == null ? 0 : d;
    }

    private static int extendDepth() {
        Integer d = EXTEND_DEPTH.get();
        return d == null ? 0 : d;
    }

    /**
     * Rebuilds the world at the end of a deferred path by replaying it from the root. This is the
     * cost A3 pays for not having kept the World: depth x (fork + apply).
     */
    /**
     * B107: the steps whose rebuild is impossible for a reason that belongs to the PLAN, not to the
     * parked line -- the recorded action carries no answer for a screen the engine always opens
     * there ({@code not-offered} with an empty {@code choice}).
     *
     * <p>Replaying is deterministic, so such a step fails identically for every line that reaches it.
     * Until B107 each of the ~1300 parked lines rediscovered that at ~3 ms apiece, inside a single
     * promote pass: 4 seconds of one frame, 6660 log lines, and nothing learnt. The fix is not to give
     * the pass a time budget (that hides it); it is to record the impossibility once and skip the
     * lines that would hit it.
     *
     * <p>Deliberately NOT poisoned: a state-level failure (the screen offers different cards, a
     * fingerprint mismatch). Those can succeed for a sibling line whose state differs, so treating
     * them as plan defects would silently throw away good lines.
     */
    private static final java.util.Set<String> rebuildPoison = new java.util.HashSet<String>();
    /** Same keys in insertion order, so {@link #poisonedStepOf} never allocates while scanning. */
    private static final java.util.List<String> rebuildPoisonList = new java.util.ArrayList<String>();
    private static volatile int promotedSkippedPoisoned;

    /** Records that {@code step} (that action) cannot be replayed in this search. Idempotent. */
    private static void poisonStep(int step, Action action) {
        String key = step + "|" + (action == null ? "?" : action.label);
        if (rebuildPoison.add(key)) {
            rebuildPoisonList.add(key);
            Log.warn("A3 promote: step " + step + " '" + (action == null ? "?" : action.label)
                    + "' cannot be replayed in this search (the plan carries no answer for it);"
                    + " every parked line that reaches it is skipped from now on, no retry");
        }
    }

    /** The poisoned step this path would reach (its key), or null. */
    private static String poisonedStepOf(java.util.List<Action> path) {
        if (rebuildPoisonList.isEmpty() || path == null) {
            return null;
        }
        for (int i = 0; i < rebuildPoisonList.size(); i++) {
            String key = rebuildPoisonList.get(i);
            int bar = key.indexOf('|');
            int step;
            try {
                step = Integer.parseInt(key.substring(0, bar));
            } catch (Throwable t) {
                continue;
            }
            if (step < path.size() && key.substring(bar + 1).equals(path.get(step).label)) {
                return key;
            }
        }
        return null;
    }

    /** B107 gate hook: which poisoned step (if any) this line would hit. */
    public static String poisonedStepForTest(java.util.List<Action> path) {
        return poisonedStepOf(path);
    }

    /** B107 gate hook: poison one step, as a failed rebuild would. */
    public static String poisonStepForTest(int step, Action action) {
        poisonStep(step, action);
        return step + "|" + action.label;
    }

    /** B107 gate hook: how many distinct steps this search knows it cannot replay. */
    public static int poisonedCountForTest() {
        return rebuildPoisonList.size();
    }

    /** How many parked lines were skipped because of a poisoned step (report/gate). */
    public static int poisonedSkippedForTest() {
        return promotedSkippedPoisoned;
    }

    // Whole-path replay is speculative. Only the stepwise reference may mark a
    // parked path as bad, poison a step or increment promotionMismatch.
    private static volatile long fastRebuilds, fastRebuildFallbacks;

    public static long fastRebuildsForTest() {
        return fastRebuilds;
    }

    public static long fastRebuildFallbacksForTest() {
        return fastRebuildFallbacks;
    }

    private static World materialize(World root, Deferred entry) {
        if (accelerated && entry.path.size() > 1 && entry.digest != null
                && !entry.digest.contains("| unreadable:") && !World.anyInstalled()) {
            World rebuilt = materializeInPlace(root, entry);
            if (rebuilt != null) {
                ++fastRebuilds;
                return rebuilt;
            }
            ++fastRebuildFallbacks;
        }
        return materializeStepwise(root, entry);
    }

    /**
     * Unlike a branching expansion, a deferred prefix has just one continuation
     * at every step. Use one private world for the entire prefix. Check every
     * action, screen and known turn boundary, and settle effects between plays.
     * A raw digest mismatch (including a transient phase change) leaves the
     * original replay in charge of deciding whether this line can be promoted.
     */
    private static World materializeInPlace(World root, Deferred entry) {
        try {
            World w = root.fork();
            w.install();
            try {
                for (Action recorded : entry.path) {
                    if (recorded.turnBefore >= 0 && recorded.turnBefore != GameActionManager.turn) {
                        return null;
                    }
                    Action action = recorded.withCardPrint(recorded.cardPrint);
                    // withCardPrint copies selections but not the recorded offer
                    // or the live-answer flag needed to replay them identically.
                    action.screenOffered = recorded.screenOffered;
                    action.replayLive = recorded.replayLive;
                    Legal.applyOrRefuse(action);
                    Solver.answerForReplay(action);
                    w.trimPresentation();
                    if (Driver.playerDead() || (recorded.turnAfter >= 0
                            && recorded.turnAfter != GameActionManager.turn)) {
                        return null;
                    }
                }
                w.readBack();
                if (!entry.digest.equals(Digest.ofCurrent()) || entry.positionKey == null
                        || !entry.positionKey.equals(combatKey(entry.digest, Driver.settled()))) {
                    return null;
                }
            } finally {
                w.uninstall();
            }
            w.setDigest(entry.digest);
            return w;
        } catch (Throwable t) {
            World.forceRestore();
            return null;
        }
    }

    private static World materializeStepwise(World root, Deferred entry) {
        World cur = root;
        int step = 0;
        String rebuilt = null;
        try {
            for (int i = 0; i < entry.path.size(); i++) {
                step = i;
                Action action = entry.path.get(i);
                World next = cur.fork();
                boolean installed = false;
                try {
                    next.install();
                    installed = true;
                    Legal.applyOrRefuse(action);
                    // B78 (user m21889): a planned answer the screen does not offer means this
                    // line cannot be reproduced. The old fallback guessed with
                    // resolveSelectionHeuristically(), which answered with a different card and
                    // shifted every later hand position -- the printed plan and the verified plan
                    // were then two different games.
                    Solver.answerForReplay(action);
                    next.trimPresentation();
                    next.readBack();
                    // B101 (user m2901): a walk that only throws no exception proves nothing. Read
                    // the state here, while this fork is still installed, and compare it with what
                    // the search parked. Only a silent mismatch explains "the line replays, but the
                    // hand at the marked step is a different hand": every step accepted, and the
                    // world still ended up somewhere else.
                    rebuilt = Digest.stable(Digest.ofCurrent());
                } finally {
                    if (installed) {
                        next.uninstall();
                    }
                }
                cur = next;
            }
            if (rebuilt != null) {
                String parked = Digest.stable(entry.digest);
                if (!rebuilt.equals(parked)) {
                    ++promotionMismatch;
                    Log.warn("A3 promote: the rebuilt state is not the parked one (" + entry.path.size()
                            + " actions, " + firstDifference(parked, rebuilt) + ")");
                    return null;
                }
            }
            cur.setDigest(entry.digest);
            return cur;
        } catch (Throwable t) {
            World.forceRestore();
            String reason = String.valueOf(t);
            Action failing = step < entry.path.size() ? entry.path.get(step) : null;
            // B107: only a plan-level defect poisons the step. "not-offered" with an empty recorded
            // answer means the action itself has no answer to give, so the same step fails for every
            // line. A state-level refusal (different cards on the screen, a fingerprint mismatch) can
            // succeed for a sibling line and must not be written off.
            if (failing != null && reason.indexOf("not-offered") >= 0
                    && (failing.choice == null || failing.choice.isEmpty())) {
                poisonStep(step, failing);
            }
            Log.warn("A3 promote: cannot rebuild a deferred path (" + entry.path.size() + " actions) at step "
                    + step + (failing != null ? " on " + failing : "") + ": " + t);
            return null;
        }
    }

    /** B101: how many promoted paths rebuilt into a state that was not the parked one. */
    private static volatile int promotionMismatch;

    /** B101: the number of A3 paths that rebuilt into a different state than the search parked. */
    public static int promotionMismatchForTest() {
        return promotionMismatch;
    }

    /** B101: where two digests stop agreeing, with a little context on both sides. */
    private static String firstDifference(String parked, String rebuilt) {
        int n = Math.min(parked.length(), rebuilt.length());
        int i = 0;
        while (i < n && parked.charAt(i) == rebuilt.charAt(i)) {
            i++;
        }
        int from = Math.max(0, i - 24);
        String a = i < parked.length() ? parked.substring(from, Math.min(parked.length(), i + 40)) : "<end>";
        String b = i < rebuilt.length() ? rebuilt.substring(from, Math.min(rebuilt.length(), i + 40)) : "<end>";
        return "first difference at char " + i + ": parked=<" + a + "> rebuilt=<" + b + ">";
    }

    /**
     * B44: rebuilds the world after a concrete action path (the same walk A3 uses) so the search can
     * continue from the end of the deepest line. The deepest node's own {@code child} world is not
     * usable for this: it is the state right after one action, before the screen that action opened
     * has been answered, so its candidate list is empty.
     */
    /**
     * B44: a battle line must reach the end of the battle. When the search has no winning line, the
     * deepest line is handed to the player; if it stops while the fight is still going, keep ending
     * turns (a legal, minimal continuation) until the fight is over or the cap is reached. This is
     * what makes the panel able to say "this is the whole fight, and you lose here" instead of
     * showing a line that stops with the boss alive (user m13104).
     */
    private static java.util.List<Action> finishLine(World root, java.util.List<Action> path, int maxExtra) {
        java.util.ArrayList<Action> out = new java.util.ArrayList<Action>(path);
        World w = Solver.stateAfter(root, path);
        if (w == null) {
            return out;
        }
        Driver.begin();
        boolean installed = false;
        boolean finished = false;
        try {
            w.install();
            installed = true;
            for (int i = 0; i < maxExtra; i++) {
                // B219 (user m00005): three ways this line is already over, checked BEFORE a step is
                // appended. The old loop only asked "is the fight over?", and that question is false
                // in all three: the second act-3 boss is loaded into the same room, the killing blow
                // is still inside the action queue, or a screen is waiting. Each of those used to
                // earn the plan an extra 结束回合 that the live game never needed.
                if (BossSplit.reached()) {
                    finished = true;
                    break;
                }
                if (Driver.combatOver()) {
                    finished = true;
                    break;
                }
                if (Driver.selectionKind() != Driver.SelectionKind.NONE) {
                    Log.info("B219: the line ends on an unanswered " + Driver.selectionKind()
                            + " screen; no turn is appended (" + Driver.selectionState() + ")");
                    break;
                }
                if (Limits.stepSettle() && !Driver.settleQueueForFinish(4000)) {
                    break;
                }
                if (BossSplit.reached()) {
                    finished = true;
                    break;
                }
                if (Driver.combatOver()) {
                    finished = true;
                    break;
                }
                if (Driver.selectionKind() != Driver.SelectionKind.NONE) {
                    // The settle above can open a pick (an end-of-turn card, a Codex). That is a
                    // decision, not a turn to append: stop and let the line end where it is.
                    Log.info("B219: the settle opened a " + Driver.selectionKind()
                            + " screen; the line is not extended past it (" + Driver.selectionState() + ")");
                    break;
                }
                Action action = Action.endTurn();
                Driver.Drain drained = Legal.applyOrRefuse(action);
                if (drained != null && (drained.refused || (drained.timedOut && !drained.awaitingSelection))) {
                    Log.info("B219: the end turn appended to the line was refused; the line ends at "
                            + out.size() + " steps");
                    break;
                }
                // B219 (user m00005): the screens this step answered are part of the step. The old
                // code answered them heuristically and threw the answer away, so the plan carried a
                // bare 结束回合 and the replay met a screen with no answer for it.
                Action answered = Solver.recordAnswers(action);
                if (answered == null) {
                    Log.info("B219: the end turn appended to the line could not answer the screen it"
                            + " opened; the line ends at " + out.size() + " steps");
                    break;
                }
                out.add(answered);
            }
            if (!finished) {
                // The loop can also stop because the cap was reached: that is not "the fight ended".
                finished = BossSplit.reached() || Driver.combatOver();
            }
            LINE_FINISHED.set(finished);
        } catch (Throwable t) {
            Log.warn("B44: cannot finish the line after " + out.size() + " actions: " + t);
        } finally {
            if (installed) {
                w.uninstall();
            } else {
                World.forceRestore();
            }
            Driver.end();
        }
        return out;
    }

    /**
     * B219 (user m00005): answer the screens a just-applied step opened, and write the answers INTO
     * the step, so the plan can be replayed.
     *
     * <p>The search's own steps get this for free: {@code Legal.selectionActions} turns a waiting
     * screen into a step of its own, with its answer. The steps {@link #finishLine} appends are raw
     * {@code Action.endTurn()} objects, and the screens they opened used to be answered by
     * {@code Driver.resolveSelectionHeuristically()} -- the sandbox saw a correct answer, the plan
     * saw nothing. That is why the plan's last step read "结束回合" with no answer and the replay
     * stopped at "a REWARD screen is still waiting and the plan has none for it".
     *
     * @return the step with its answers attached, or null when a screen could not be answered (the
     *         caller must then not extend the line: an unanswered screen is not a finished fight)
     */
    private static Action recordAnswers(Action action) {
        if (action.isSelection()) {
            return action;
        }
        int screens = 0;
        int maxScreens = 1;
        try {
            maxScreens = Math.max(1, Limits.screens());
        } catch (Throwable ignored) {
            // one is the safe default
        }
        String ids = "";
        String names = "";
        String uuids = "";
        String prints = "";
        String kinds = "";
        while (Driver.selectionKind() != Driver.SelectionKind.NONE && screens < maxScreens) {
            Driver.SelectionKind kind = Driver.selectionKind();
            java.util.List<AbstractCard> picks = Driver.heuristicPicks();
            if (picks == null) {
                break;
            }
            if (!Driver.resolveSelection(picks)) {
                Log.info("B219: the " + kind + " screen opened by an appended step could not be"
                        + " answered; the step is not recorded (" + Driver.selectionState() + ")");
                return null;
            }
            String oneIds = Driver.namesOf(picks);
            String oneNames = Driver.displayNamesOf(picks);
            String oneUuids = Driver.uuidsOf(picks);
            String onePrints = Driver.printsOf(picks);
            if (screens == 0) {
                ids = oneIds;
                names = oneNames;
                uuids = oneUuids;
                prints = onePrints;
                kinds = kind.name();
            } else {
                ids = ids + "|" + oneIds;
                names = names + "|" + oneNames;
                uuids = uuids + "|" + oneUuids;
                prints = prints + "|" + onePrints;
                kinds = kinds + "|" + kind.name();
            }
            ++screens;
            // A chain of screens opens the next one a few frames later; wait for it instead of
            // deciding "no more screens" on the frame the previous one closed.
            if (!Driver.pumpUntilSelection(8)) {
                break;
            }
        }
        if (screens == 0) {
            return action;
        }
        return action.withChoice(ids, names, uuids, prints, kinds);
    }

    private static World stateAfter(World root, java.util.List<Action> path) {
        World w = root.fork();
        Driver.begin();
        try {
            // B59: every begin() needs an end(), or the whole live game keeps the borrowed frame
            // delta (animations at SIM_DELTA per frame). The frame-boundary check used to hide this.
            return Solver.walkTo(root, w, path);
        } finally {
            Driver.end();
        }
    }

    private static World walkTo(World root, World w, java.util.List<Action> path) {
        try {
            w.install();
            try {
                for (int i = 0; i < path.size(); i++) {
                    Action action = path.get(i);
                    Legal.applyOrRefuse(action);
                    // B78 (user m21889): a planned answer the screen does not offer means this
                    // line cannot be reproduced. The old fallback guessed with
                    // resolveSelectionHeuristically(), which answered with a different card and
                    // shifted every later hand position -- the printed plan and the verified plan
                    // were then two different games.
                    Solver.answerForReplay(action);
                    // B64: once the player is dead the rest of the line is fiction -- replaying it used
                    // to walk a corpse through turns that healed it back up.
                    if (Driver.playerDead()) {
                        break;
                    }
                }
                w.trimPresentation();
                w.readBack();
            } finally {
                w.uninstall();
            }
            return w;
        } catch (Throwable t) {
            World.forceRestore();
            Log.warn("B44: cannot rebuild the deepest line (" + path.size() + " actions): " + t);
            return null;
        }
    }

    public static final class Step {
        public final Action action;
        public final String digest;
        // Optional per-slot end-turn numbers for inert exhaust batches.
        // Exhume binds these cards by state within their original batch.
        int[] fadedBatches;
        /**
         * B147 (user m12327): where the game's random streams stood when this step finished, as the
         * sandbox measured them ({@link sts1solver.mirror.RngStamp#of()}). "" for a step built by
         * hand (a test result). The digest cannot see this: two fights with the same board but a
         * different card random position play different cards the moment anything rolls, which is
         * how 唐 (TangPower) turned a matching plan into a wrong one.
         */
        public final String rng;
        /**
         * B147: the cards the FIGHT played while this step ran, in order, with the random position
         * each was played at ({@link sts1solver.mirror.PlayTrace#describe(long)}). This is the
         * sandbox's side of the evidence; the live fight's side is recorded by the same patch, so a
         * step that came out differently can say WHICH play was the first one that differed.
         */
        public final String plays;
        /**
         * B85: the turn this step was TAKEN in (read before the action ran), not the turn it left the
         * fight on. An end-turn step closes this turn; a card that presses End Turn (Vault) belongs to
         * this turn too, and the steps after it belong to the next one. Grouping, staleness and cache
         * reuse all read this field, so there is exactly one meaning for it.
         */
        public final int turn;
        public final int hp;
        public final int block;
        public final int energy;
        public final int[] monsterHp;
        public final int[] monsterMaxHp;
        public final String[] monsterNames;
        /**
         * B126 (user m04653): the turn this step STARTED in and the turn it LEFT the fight in, as the
         * sandbox measured them around the action. They differ by more than one when the fight skips
         * turns by itself (a power that presses End Turn at the start of a turn, such as TrancePower;
         * one stack per skipped turn). {@code turn} alone could not say that, so the panel had no way
         * to expect a 2 -> 4 jump and read a correct skip as "the plan is stale".
         *
         * <p>-1 means "not measured" (a hand-built Result, or an action applied outside the sandbox).
         */
        public final int turnBefore;
        public final int turnAfter;
        /** Energy immediately before the replayed decision, including a bare end turn. */
        public int energyBefore = -1;
        public int damageDealt, damagePrevented, damageThrough, energySpent, fairyUsed, passiveUsed, passivePrice;
        public String passiveNames = "";
        private boolean victory;
        int postHeal, masterCurses, lostStashes;
        public boolean endsInVictory() { return victory; }
        private int handPosition;

        /** Display only. Never used to resolve a live action. */
        public String routeLabel() {
            return handPosition == 0 ? action.routeLabel() : "手牌 " + handPosition + " · " + action.label;
        }

        public boolean groupsWith(Step other) {
            return turn == other.turn && handPosition == 0 && other.handPosition == 0
                    && action.isCard() && other.action.isCard()
                    && action.targetIndex == other.action.targetIndex && action.label.equals(other.action.label)
                    && java.util.Objects.equals(action.cardId,other.action.cardId) && action.rngNormalized == other.action.rngNormalized
                    && action.autoPlays.isEmpty() && other.action.autoPlays.isEmpty();
        }

        Step(Action action, String string, int n, int n2, int n3, int n4, int[] nArray, int[] nArray2, String[] stringArray) {
            this(action, string, "", "", n, n2, n3, n4, nArray, nArray2, stringArray);
        }

        Step(Action action, String string, String rng, String plays, int n, int n2, int n3, int n4,
             int[] nArray, int[] nArray2, String[] stringArray) {
            this.action = action;
            this.digest = string;
            this.rng = rng == null ? "" : rng;
            this.plays = plays == null ? "" : plays;
            this.turn = n;
            this.turnBefore = action != null && action.turnBefore >= 0 ? action.turnBefore : n;
            this.turnAfter = action != null && action.turnAfter >= 0 ? action.turnAfter : n;
            this.hp = n2;
            this.block = n3;
            this.energy = n4;
            this.monsterHp = nArray;
            this.monsterMaxHp = nArray2;
            this.monsterNames = stringArray;
        }

        public String targetDelta() {
            int n = this.action.targetIndex;
            if (n < 0 || this.monsterHp == null || n >= this.monsterHp.length) {
                return "";
            }
            return "\u654c " + this.monsterHp[n] + "/" + this.monsterMaxHp[n];
        }

        public String toString() {
            return this.action.label;
        }
    }

    /**
     * Test hook (S177, B122): a hand-built Result so the panel's row builder can be driven without a
     * search. {@code turns[i]} is the turn step i was taken in, {@code hp[i]} the HP it left the
     * fight on.
     */
    /**
     * B124 (user m03444): run one action in the sandbox and return it with its automatic plays.
     *
     * <p>Test hook: a gate has to ask "what did the fight play by itself while this action ran"
     * without driving a whole search. The action is applied exactly the way {@code expand} applies
     * it, so the answer is the same one a plan would carry.
     */
    /** B124: test hook -- the cards played so far this turn, as {@link #cardsPlayedNames} sees them. */
    public static java.util.List<String> cardsPlayedNamesForTest() {
        return Solver.cardsPlayedNames();
    }

    public static Action simulateForTest(World root, Action action) {
        World probe = root.fork();
        boolean installed = false;
        try {
            probe.install();
            installed = true;
            java.util.List<String> before = Solver.cardsPlayedNames();
            Driver.Drain d = Legal.apply(action);
            try {
                Driver.drain(4000, 1500L);
            } catch (Throwable ignored) {
                // a sandbox that cannot settle simply has no delta to record
            }
            java.util.List<String> after = Solver.cardsPlayedNames();
            Solver.recordAutoPlays(action, before, after);
        } finally {
            if (installed) {
                try {
                    probe.uninstall();
                } catch (Throwable ignored) {
                    // the caller's world is still the live one; nothing to restore
                }
            }
        }
        return action;
    }

    public static Result resultForTest(List<Action> actions, int[] turns, int[] hp) {
        ArrayList<Step> steps = new ArrayList<Step>();
        for (int i = 0; i < actions.size(); ++i) {
            steps.add(new Step(actions.get(i), "test", turns[i], hp[i], 0, 3,
                    new int[0], new int[0], new String[0]));
        }
        return new Result(steps, false, 0, 0, 0, 0, 0L, "test", 0, 0,
                new ArrayList<String>(), false, 0, 0, 0, 0, 0, false);
    }

    public static final class Session {
        private boolean checkEdges=Boolean.getBoolean("sts1solver.edgeAudit");
        private boolean allowProjection,leased;
        private final Node initial;
        private final java.util.IdentityHashMap<Action,Choice> edges=new java.util.IdentityHashMap<>();
        private int estimated,realized,failed;
        private void planBasic(World board,List<Action> legal) {
            try {
                BasicEdge e=BasicEdge.inspect();
                if(e==null) return;
                Source src=new Source(board);
                for(Action a:legal) if(e.project(a)) {
                    Choice c=new Choice();
                    c.source=src;
                    c.hp=hp(); c.turn=GameActionManager.turn;
                    c.mhp=monsterHp()-e.damage; c.energy=e.energy; c.block=e.block;
                    c.powers=powersNow(); c.monsters=monsterCount(); c.alive=aliveCount();
                    c.fairies=DeathSaves.fairiesInBar(); c.lizardTail=DeathSaves.lizardTailSpent();
                    c.digest=e.digest;
                    c.positionKey=combatKey(c.digest,true);
                    edges.put(a,c);
                }
            } catch(RuntimeException | LinkageError unsupported) {
                edges.clear();
                allowProjection=false;
            }
        }
        private boolean verifyEdge(String digest,String key,Choice actual) {
            if(!actual.dead && !actual.win && !actual.escaped && actual.settled &&
                    actual.autoPlays.isEmpty() && actual.screenKinds.isEmpty() &&
                    digest.equals(actual.digest) && key.equals(actual.positionKey)) return true;
            if(++failed<3) {
                Log.info("Edge expected "+key+" raw="+digest);
                Log.info("Edge actual "+actual.positionKey+" raw="+actual.digest);
            }
            allowProjection=false;
            return false;
        }
        // Even a paused prefix, an exact potion tier and the deepest fallback
        // must have a genuine world. Only delay an edge used for ranking.
        private boolean rankOnly(Node node,Choice c) {
            if(deepestActions<=node.path.size() || best==null) return false;
            Node prior=bestForPotions(node.potionsUsed);
            int score=Solver.score(startHp-c.hp,0,false,false,layer+1,c.mhp,c.block,c.alive,0);
            return prior!=null && (best.win || best.score>=score) && (prior.win || prior.score>=score);
        }
        // The captured root is never consumed. On an unexpected discrepancy
        // invalidate every pending rank and key, retaining native incumbents
        // and all charges to the current time and node budgets.
        private void restartNative() {
            allowProjection=false;
            edges.clear();
            leased=false;
            frontier=new ArrayList<Node>();
            frontier.add(initial);
            next=null;
            seen.clear();
            deferred.clear();
            promotedKeys.clear();
            layer=nodeIndex=actionIndex=0;
            currentActs=null;
        }
        private boolean realize(Node n) {
            Source src=n.source;
            Action play=n.path.get(n.path.size()-1);
            ExpandRun run=new ExpandRun(src.board,play,2,true);
            run.consume=--src.retained==0 && src.board!=root;
            // No picker is possible under the gate. Never attempt a
            // second combination on a parent already transferred.
            boolean complete=run.step();
            realized++;
            if(!complete || run.out.size()!=1 || !verifyEdge(n.digest,n.positionKey,run.out.get(0))) {
                if(!complete || run.out.size()!=1) failed++;
                restartNative();
                return false;
            }
            n.world=run.out.get(0).child;
            n.world.setDigest(n.digest);
            n.source=null;
            return true;
        }
        private boolean lastChildMayOwn;
        private int healAllowance = -1;
        private int minLoss;
        private Node checkedWinner;
        private int certifiedLoss = Integer.MAX_VALUE;
        private int certifiedTurn;
        private DamageWindow window = DamageWindow.UNKNOWN;
        private boolean reachedBound;

        // Establish the incumbent by replay, independently of the scoring code.
        // A failed or non-reproducible victory cannot justify discarding work.
        private void certifyWinner() {
            if (this.healAllowance < 0 || this.best == null || !this.best.win
                    || this.best == this.checkedWinner || this.best.potionsUsed != this.mustUse.size()
                    || (this.tiered && this.maxPotionUses != this.mustUse.size())) return;
            this.checkedWinner = this.best;
            List<Action> path = new ArrayList<>(this.best.path.size());
            for (Action original : this.best.path) {
                Action a=original.withCardPrint(original.cardPrint);
                a.screenOffered=original.screenOffered;
                a.replayLive=original.replayLive;
                path.add(a);
            }
            List<Step> proof = Solver.replay(this.root,path);
            if (Solver.lastReplayFailedAt() >= 0 || proof.isEmpty() || proof.size() != path.size()) return;
            Step end = proof.get(proof.size()-1);
            if (!end.endsInVictory() || end.hp != this.startHp-this.best.hpLoss
                    || end.turnAfter != this.best.turn || end.monsterHp == null || end.monsterHp.length == 0) return;
            for (int hp:end.monsterHp) if (hp>0) return;
            this.certifiedLoss = this.best.hpLoss-end.postHeal;
            this.certifiedTurn = end.turnAfter;
            this.reachedBound = this.mustUse.isEmpty() && this.certifiedLoss==this.minLoss
                    && this.certifiedTurn==this.window.earliest;
            ++profile.certificates;
        }

        private boolean dominated(int loss,int turn) {
            if(engine) return engineBeam.dominated(loss);
            return certifiedLoss != Integer.MAX_VALUE && VictoryCut.dominated(
                    loss,turn,minLoss,healAllowance,certifiedLoss,certifiedTurn);
        }
        private final World root;
        /** B177 (user m23168): not final -- a widening rung raises the beam inside this session. */
        private int beamWidth;
        private final int maxLayer;
        /** m00448: not final -- a resumed job is handed a whole new budget (resume()). */
        private long budgetMs;
        /** B177: not final -- every rung gets its own node cap on top of the nodes already run. */
        private int maxNodes;
        private final int bandOffset;
        /** B119: not final -- a paused span is handed back by shifting it (compensatePause). */
        private long startedAt = System.currentTimeMillis();
        private int startHp;
        private int startMonsterHp;
        private int startBlock;
        private int startAlive;
        private int startFairies;
        private String startDigest;
        private Node best;
        private List<Node> frontier = new ArrayList<Node>();
        private Map<String, Node> next;
        private int nodeIndex;
        private int actionIndex;
        private List<Action> currentActs;
        // B170 follow-up: the expansion currently in flight. It survives pause/resume so a turn
        // ends after one whole answer-combination transaction, never in the middle of one.
        private Solver.ExpandRun expandRun;
        private Node expandNode;
        private Action expandAction;
        private int layer;
        private int nodes;
        private int expansions;
        private int maxBranch;
        private int choiceBranches;
        private int splitStates;
        private int deepestActions;
        private int layersRun;
        private Choice deepest;
        private List<Action> deepestPath;
        private String reason = "layers";
        private boolean bestEscaped;
        private int bestWinLayer = -1;
        private int layersAfterFirstWin;
        private boolean frontierDead;
        private boolean done;
        private boolean finished;
        /**
         * m00448 (user m00448 #1): the job was STOPPED or ran out of budget with work left. The search
         * tree (frontier, best line, root clone) is kept alive so the next 「计算」 press resumes here
         * instead of starting over, and the best COMPLETE line is still handed out as a snapshot.
         */
        private boolean paused;
        /** m00448: when the pause started, so the resumed budget is not billed for the idle span. */
        private long pausedAt;
        /** m00448: the snapshot was taken for this pause already (finish(false) runs once). */
        private boolean snapshotTaken;
        private Result result;
        /**
         * B230 (user m01999): the best line found per EXACT potion count, index = bottles drunk.
         * Allocated lazily by {@link #exact()}; each slot holds a node of this tree (no copy).
         */
        private Node[] bestExact;
        private final Set<String> seen = new HashSet<String>();
        /**
         * m00448 (user m00448 #2): potion ids this line MUST drink (per-slot FORCE). Read once here,
         * never per node: this is walked on every candidate the beam accepts and the search expands
         * tens of thousands of nodes. Empty (the normal case) makes every check a no-op.
         */
        private final Set<String> mustUse;
        /** B177: not final -- reset per rung (see {@link #widenToNextRung}). */
        private int nodeBudget;
        private int expansionsThisLayer;
        private int layerAllowance = Integer.MAX_VALUE;
        private int transpositions;
        private int skipped;
        /**
         * B176 (user m22904): nodes whose digest was taken on a board that had NOT finished, so its
         * raw string had to be kept as the visited key. A number above zero is the honest signal that
         * the fingerprint could not be canonicalised there (mid-flight sample).
         */
        private int unsettledNodes;
        /** B176: how many times two samples of one board were merged thanks to the canonical key. */
        private int mergedByPhase;
        // A3: same rule as the blocking search -- beam overflow is parked, not dropped.
        private final List<Deferred> deferred = new ArrayList<Deferred>();
        private int promoted;
        /** B72: promotions of a candidate that was parked on an EARLIER layer than the dry one. */
        private int promotedEarlier;
        /** B72: identity of the parked candidates already replayed, so none is re-run twice. */
        private final Set<String> promotedKeys = new HashSet<String>();
        /** P2-41: how many parked candidates THIS search may re-run (0 = not computed yet). */
        private int promotionLimit;
        private volatile boolean stopRequested;
        /** P2-11b: log the narrow-the-beam fallback once per pass, not once per layer. */
        private boolean guardLogged;

        /*
         * B177 (user m23168, option C): the widening ladder runs INSIDE this session.
         *
         * <p>The quick job used to finish the narrow pass and then build a brand-new Session from
         * the same root for every wider rung, so the first layers were expanded again at every
         * rung -- the same boards, the same children, the same order. Here the rung is a state
         * change: the beam grows, the node cap is topped up, and the search continues from the
         * layer it had already reached. The lines the narrow beam squeezed out are not lost: they
         * sit in {@link #deferred} and are replayed into the frontier under the wider beam.
         */
        private int[] rungBeams;
        /** Widening rungs already started (0 while the narrow rung runs); not the ladder index. */
        private int rung;
        /** Node cap for one widening rung, fixed from the narrow rung's own work (B171 rule). */
        private int rungCapNodes;
        /** Nodes run at the moment the current rung started (its own work is nodes - this). */
        private int nodesAtRungStart;
        /** Parked candidates replayed in the current rung; the quota is per rung, not per session. */
        private int promotedThisRung;
        /** Layer the last widening happened on; -1 while the narrow rung is still running. */
        private int widenedAtLayer = -1;
        /** Expansions run when the FIRST widening happened (what the narrow rung had done). */
        private int expansionsAtWiden;
        /**
         * B179 (user m23836): per-rung wall-clock deadline, cumulative milliseconds measured from
         * {@link #startedAt}, one entry per rung (index 0 = the narrow rung). Null keeps the old
         * rule: one deadline for the whole session. The portfolio runs its four beams this way --
         * 35/25/25/15 of the job's budget -- but inside ONE session, so a wider rung continues
         * from the layer the narrow one reached instead of re-expanding it from the root.
         */
        private long[] rungDeadlines;
        /**
         * B179: per-rung node cap, one entry per widening rung (index 0 is unused: the narrow rung
         * gets its cap through the constructor). Null = the B177 rule (twice the previous rung).
         */
        private int[] rungNodeCaps;
        /** B179: expansions at the moment the current rung started (its own work is the delta). */
        private int expansionsAtRungStart;

        /**
         * Why the parked candidates were not replayed, when they were not (B103).
         *
         * <p>The panel used to print "前沿跑完，但没回放被挤掉的线" without saying which of the refusals
         * in {@link #promote()} fired, so telling "the parked pass ran out of time" apart from "the
         * beam overflow was all above the layer cap" needed the source. Worse, the ceiling is a
         * static clock that starts at the FIRST portfolio member's promotion attempt, so members
         * 2..4 inherit an expired phase and can never promote at all -- 2000 parked lines, zero
         * replays, and not one warning.
         */
        private String promoteWhy;
        /** B103: true once the refusal has been explained, so a dry frontier logs it once. */
        private boolean promoteExplained;
        /*
         * B103: this pass' own parked budget. -1 means "not measured yet"; the ceiling is pinned on the
         * first promotion attempt ({@link Solver#parkedCapFor(long)}) and is never shared with the
         * other profiles running under the same resetGuards window. Only the time actually spent
         * rebuilding parked lines is charged: the panel's sliced search expands the promoted node
         * between two promotions, and billing that to the parked pass made profile 1 stop after four
         * replays while 4.5 of its 7 seconds were still unspent.
         */
        private long parkedCapMs = -1L;
        private long parkedSpentMs;
        /*
         * B103: refusal counters live on the session, not in the method, so the one "nothing replayed"
         * line can report them even when the refusal happened before a single entry was looked at.
         */
        private int skipDepth;
        private int skipEarlier;
        private int skipDup;
        private int skipRebuild;
        /** B107: lines skipped because they would reach a step this search cannot replay. */
        private int skipPoisoned;
        /*
         * P7 (user m00001): potion-tier controls. The tiered driver narrows a rung to "at most N
         * potions drunk", keeps the potion price out of the ranking INSIDE that tier (the price is
         * charged once, at the cross-tier merge, through netHpLoss) and gives wider tiers a wider
         * beam plus a bigger parked list. A plain Session leaves every field at its default, so the
         * blocking solve() and the untiered portfolio behave exactly as before.
         */
        private int maxPotionUses = Integer.MAX_VALUE;
        private boolean deferPotionCost;
        private int deferredCap;
        private int promoteFloor;
        private boolean tiered;

        public void requestStop() {
            this.stopRequested = true;
        }

        /** P7: do not offer any more potion actions once a line has drunk this many. */
        public void limitPotionUses(int n) {
            this.maxPotionUses = Math.max(0, n);
        }

        /** P7: keep the potion price out of the in-tier ranking (the merge charges it instead). */
        public void deferPotionCost(boolean b) {
            this.deferPotionCost = b;
        }

        /** P7: parked-line ceiling / promotion quota that grow with the tier beam. */
        public void setCaps(int deferredCap, int promoteFloor) {
            this.deferredCap = deferredCap;
            this.promoteFloor = promoteFloor;
        }

        /** P7: this session is one potion tier; skip the B174 counterfactual (tier 0 is the baseline). */
        public void markTiered() {
            this.tiered = true;
        }

        /*
         * WARNING - Removed try catching itself - possible behaviour change.
         */
        public Session(World world, int n, int n2, long l, int n3, int n4) {
            this(world,n,n2,l,n3,n4,false);
        }

        // The compatibility session always expands real actions. In particular it
        // must never project a vanilla edge, assume a healing bound or extend a
        // losing path outside the grant. Only a checked victory is publishable.
        private final boolean engine;
        private final EngineBeam engineBeam;
        private ReplayCursor proof, rebuild;
        private Node published;
        private boolean mismatch;

        Session(World world, int n, int n2, long l, int n3, int n4, boolean engine) {
            this.engine=engine;
            this.engineBeam=engine?new EngineBeam(n):null;
            Node node;
            this.root = world;
            this.beamWidth = n;
            this.maxLayer = n2;
            this.budgetMs = l;
            this.maxNodes = n3;
            this.nodeBudget = n3;
            this.bandOffset = n4;
            Legal.clearPromptCards();
            world.install();
            try {
                this.startHp = Solver.hp();
                this.startMaxHp = AbstractDungeon.player.maxHealth;
                this.startDigest = Digest.ofCurrent();
                this.startMonsterHp = Solver.monsterHp();
                this.startBlock = Solver.block();
                this.startAlive = Solver.aliveCount();
                this.startFairies = DeathSaves.fairiesInBar();
                // Bind forced slots to this search's root, including when
                // the live belt has changed since the snapshot was captured.
                this.mustUse = PotionPolicy.mustUse();
                if(engine) lastChildMayOwn=engineBeam.captureBound();
                if (accelerated && !engine) {
                    try {
                        ContinuationBound rules = ContinuationBound.installed();
                        ContinuationBound selection=rules.healAllowance<0
                                ?ContinuationBound.selectionRules():rules;
                        this.allowProjection=selection.noSelection && !legacyHandOrder;
                        this.healAllowance = rules.healAllowance;
                        this.minLoss = Math.max(-Math.max(0,this.healAllowance),
                                Math.min(0,this.startHp - AbstractDungeon.player.maxHealth));
                        this.lastChildMayOwn=selection.noEndTurnSelection;
                        if (this.healAllowance>=0) this.window=DamageWindow.installed();
                    } catch (RuntimeException | LinkageError unavailable) {
                        Log.warnEvery("combat-bound",30000L,"Unrecognized combat; normal beam: "+unavailable);
                    }
                }
            }
            finally {
                world.uninstall();
            }
            world.setDigest(this.startDigest);
            int n5 = Solver.score(0, 0, false, false, 0, this.startMonsterHp, this.startBlock, this.startAlive, 0);
            this.best = node = new Node(world, new ArrayList<Action>(), n5, n5, 0, GameActionManager.turn, false, false, Solver.monsterCount(), 0, this.startDigest);
            // B173: the root costs nothing by definition; every later node computes its own net.
            node.netHpLoss = 0;
            node.netHpValue = 0;
            // B176: the root is captured from a finished board by definition.
            node.positionKey = Solver.positionKey(this.startDigest, true);
            // P9: the root has drunk nothing; every child adds its own action's cost.
            node.potionsUsed = 0;
            this.initial=node;
            this.frontier.add(node);
        }

        public boolean finished() {
            return this.finished;
        }

        public Result result() {
            return this.result;
        }

        public int nodes() {
            return this.nodes;
        }

        /** P2-11b: expansions this pass, so a portfolio can add them up for the headline. */
        public int expansions() {
            return this.expansions;
        }

        public int layersRun() {
            return this.layersRun;
        }

        public long elapsedMs() {
            return System.currentTimeMillis() - this.startedAt;
        }

        public String reason() {
            return this.reason;
        }

        public int bestActions() {
            return this.best.path.size();
        }

        /**
         * B115 (m00748): the best line the search holds right now, as a copy of its actions.
         *
         * <p>The panel used to show a route only after {@code finish()} had replayed it, so a
         * ten-second budget showed nothing route-shaped for ten seconds. This lets the panel preview
         * the line the search is holding WITHOUT replaying it: the copy is cheap (a few references)
         * and the caller cannot mutate the tree while the search keeps expanding.
         */
        public List<Action> bestPath() {
            if (this.best == null || this.best.path == null || this.best.path.isEmpty()) {
                return null;
            }
            return new ArrayList<Action>(this.best.path);
        }

        /**
         * B118 (m01978): HP the held line is expected to cost, from the node the search is holding.
         *
         * <p>{@code hpLoss} is cumulative from the search root, which is the board as it stood when
         * the search started, so the panel can turn it into "预计 -N HP" without replaying. -1 when
         * no line is held yet.
         */
        public int bestHpLoss() {
            return this.best == null ? -1 : Math.max(0, this.best.hpLoss);
        }

        /**
         * B173 (user m21300): the same held line's cost on the shared ruler (growth/loot/heal
         * credited, potions added). This is the number the panel prints as "预计 -N HP".
         */
        public int bestNetHpLoss() {
            return this.best == null ? -1 : this.best.netHpLoss;
        }

        /** Harness hook (B176): nodes whose fingerprint came from a board that had not finished. */
        /** Harness hook (B176): how many boards this run expanded (same number as nodes()). */
        public int nodesForTest() {
            return this.nodes;
        }

        public int unsettledNodesForTest() {
            return this.unsettledNodes;
        }

        /** Harness hook (B176): how often the canonical key merged two phase-different samples. */
        public int mergedByPhaseForTest() {
            return this.mergedByPhase;
        }

        /**
         * B120 (m02336): whether the line {@link #bestPath()} holds already reaches victory.
         *
         * <p>The preview needs it: "no HP lost so far" means optimal for a won line and means
         * nothing at all for a line still mid-fight, so the panel used to read a partial route as
         * if it were the final answer.
         */
        public boolean bestIsWin() {
            return this.best != null && this.best.win;
        }

        /**
         * B119 (m02060): give the session back a span it did not actually run in.
         *
         * <p>The budget is measured as {@code System.currentTimeMillis() - startedAt}, which keeps
         * growing while the pause menu is up. Shifting the start forward means exactly "that span
         * did not count": every deadline derived from it (layer budget, this profile's node share,
         * the parked-candidate pass) moves with it and no derived number is touched.
         */
        public void compensatePause(long ms) {
            if (ms > 0L) {
                this.startedAt += ms;
                if (deferredPhaseStarted != 0L) {
                    deferredPhaseStarted += ms;
                }
            }
        }

        /**
         * B177 (user m23168): give this session the widening ladder to run after the narrow rung.
         *
         * <p>Beams are tried in the given order and a rung whose beam is not strictly wider than
         * the one before it is skipped, so the caller can hand in a sorted list without filtering.
         * Without a ladder the session behaves exactly as before (one rung, one finish).
         */
        public void planWidening(int[] beams) {
            this.planWidening(beams, null, null);
        }

        /**
         * B179 (user m23836): the same ladder with a wall-clock and a node budget per rung.
         *
         * <p>{@code deadlinesMs} holds one cumulative deadline per rung (index 0 = the narrow one),
         * measured from the session start; {@code nodeCaps} holds one cap per WIDENING rung. Both
         * may be null to keep the old behaviour. The portfolio uses them to give its four beams the
         * historical 35/25/25/15 share of the job while sharing one frontier.
         */
        public void planWidening(int[] beams, long[] deadlinesMs, int[] nodeCaps) {
            this.rungBeams = beams == null ? null : beams.clone();
            this.rungDeadlines = deadlinesMs == null ? null : deadlinesMs.clone();
            this.rungNodeCaps = nodeCaps == null ? null : nodeCaps.clone();
            this.rung = 0;
            this.nodesAtRungStart = 0;
            this.promotedThisRung = 0;
            this.rungCapNodes = 0;
        }

        /** B177: which rung is running (0 = the narrow one). */
        public int rung() {
            return this.rung;
        }

        /**
         * B179: the wall-clock budget of the rung that is running. Without per-rung deadlines this
         * is the session's single budget, exactly as before.
         */
        private long budgetNow() {
            if (this.rungDeadlines == null) {
                return this.budgetMs;
            }
            int at = Math.min(this.rung, this.rungDeadlines.length - 1);
            return this.rungDeadlines[at] > 0L ? this.rungDeadlines[at] : this.budgetMs;
        }

        /** B177: how many rungs this session plans to run (1 when no ladder was given). */
        public int rungs() {
            return this.rungBeams == null ? 1 : this.rungBeams.length + 1;
        }

        /** B177: the beam the current rung runs with (the memory guard may still narrow it). */
        public int beamWidth() {
            return this.beamWidth;
        }

        /** B177: nodes expanded since the current rung started -- the panel's "本档" counter. */
        public int passNodes() {
            return this.nodes - this.nodesAtRungStart;
        }

        /** Harness hook (B180): the node cap the running rung obeys (0 = no cap). */
        public int maxNodesForTest() {
            return this.maxNodes;
        }

        /** Harness hook (B177): the layer the last widening happened on (-1 = never widened). */
        public int widenedAtLayerForTest() {
            return this.widenedAtLayer;
        }

        /** Harness hook (B177): parked candidates replayed in total (quota is per rung). */
        public int promotedForTest() {
            return this.promoted;
        }

        /** Harness hook (B177): expansions the narrow rung had run when the first widening fired. */
        public int expansionsAtWidenForTest() {
            return this.expansionsAtWiden;
        }

        /** Harness hook (B177): how many lines are parked for a wider rung to pick up. */
        public int deferredCountForTest() {
            return this.deferred.size();
        }

        public int deepestActions() {
            return this.deepestActions;
        }

        /*
         * WARNING - Removed try catching itself - possible behaviour change.
         */
        public boolean advance(long l) {
            if (this.finished) {
                return true;
            }
            if (this.paused) {
                // m00448: a paused job waits for resume(); it is NOT done, so the caller must not treat
                // it as finished. Returning false here is what lets Gameplay park it instead of
                // dropping the search tree (which was why a second 「计算」 press re-ran the whole
                // search, or came back as a cache hit of the stop snapshot).
                return false;
            }
            // B170 follow-up: the whole sliced advance -- including candidate scans, hooks and logging --
            // is a sandbox window. ConsoleMute's depth keeps the inner World.install/uninstall pairs
            // balanced; solver.log (file) is unaffected, only the Swing console appender is silenced.
            sts1solver.mirror.SfxMute.beginSession();
            sts1solver.util.ConsoleMute.push();
            try {
                long sliceStart = System.nanoTime();
                long l2 = System.currentTimeMillis() + Math.max(engine?1L:4L, l);
                Driver.begin();
                try {
                    while (!this.done && System.currentTimeMillis() < l2) {
                        if(engine && best.win && published!=best) break;
                        this.microStep();
                    }
                }
                finally {
                    Driver.end();
                }
                long sliceUs = (System.nanoTime() - sliceStart) / 1000L;
                if (sliceUs >= Solver.SLOW_SLICE_US) {
                    // B170: the budget is checked between steps, so one expensive step IS the frame.
                    // This line names the frame the player felt even when that step was neither an
                    // expand (slow step) nor a candidate scan (slow candidates).
                    Log.warn("slow slice: " + (sliceUs / 1000L) + "ms layer=" + this.layer
                            + " node=" + this.nodeIndex + "/" + this.frontier.size()
                            + " budget=" + Math.max(4L, l) + "ms (B170)");
                }
                if(engine) return finishEngineSlice(sliceStart+Math.max(1L,l)*1000000L);
                if (this.done) {
                    // B177 (user m23168): a rung ending is not a search ending. Widen in place and keep
                    // the frontier/layer this session already reached; only the last rung finishes.
                    if (!this.widenToNextRung()) {
                        // m00448 (user m00448 #1): a stop or an exhausted budget is a PAUSE, not an ending.
                        // The snapshot (the best complete line) is still built and handed out, exactly as
                        // before -- but the tree stays alive so the next press continues from here.
                        // Only a converged search (dry frontier, proven win, layer cap) is final.
                        this.finish(this.converged());
                    }
                }
                return this.finished;
            } finally {
                sts1solver.mirror.SfxMute.endSession();
                sts1solver.util.ConsoleMute.pop();
            }
        }

        // QuickSession owns the active-time clock, including inspection, creation
        // and proof. Never charge an idle frame, or issue a second grant.
        void alignClock(long activeMs) {
            startedAt=System.currentTimeMillis()-activeMs;
        }

        boolean replayMismatch() { return mismatch; }

        int engineWaves() { return engineBeam.waves(); }

        private ReplayCursor engineReplay(Node node) {
            // Replay annotates its actions. A queued prefix can share its
            // actions with both a sibling and a victory already on display.
            List<Action> path=new ArrayList<>(node.path.size());
            for(Action a:node.path) {
                Action copy=a.withCardPrint(a.cardPrint);
                copy.screenOffered=a.screenOffered;
                copy.replayLive=a.replayLive;
                copy.expectedPosition=a.expectedPosition;
                path.add(copy);
            }
            return new ReplayCursor(path,null,null);
        }

        private void restorePrefix(Node node) {
            if(rebuild==null) rebuild=engineReplay(node);
            // Force a yield after a single transaction, so the session can
            // observe its normal budget, frame boundary or stop request.
            if(!rebuild.advance(root,Long.MIN_VALUE)) return;
            if(lastReplayFailedAt()>=0 || rebuild.steps.size()!=node.path.size()) {
                result=null;
                mismatch=done=finished=true;
            } else {
                node.world=rebuild.fork;
                node.world.setDigest(node.digest);
            }
            rebuild=null;
        }

        private boolean finishEngineSlice(long deadline) {
            if(mismatch) return true;
            if(stopRequested) {
                paused=true;
                pausedAt=System.currentTimeMillis();
                return false;
            }
            if(best.win && published!=best) {
                if(proof==null) proof=engineReplay(best);
                if(!proof.advance(root,deadline)) return false;
                List<Step> steps=proof.steps;
                Step end=steps.isEmpty()?null:steps.get(steps.size()-1);
                if(lastReplayFailedAt()>=0 || steps.size()!=best.path.size() || end==null
                        || !end.endsInVictory() || end.hp!=startHp-best.hpLoss || end.turnAfter!=best.turn
                        || Math.max(0,end.lostStashes-engineBeam.startStashes)!=best.engineRank.stashes
                        || Math.max(0,end.masterCurses-engineBeam.startCurses)!=best.engineRank.curses
                        || end.postHeal!=best.postHeal || !PotionPolicy.satisfied(mustUse,best.path)) {
                    result=null;
                    mismatch=finished=true;
                    return true;
                }
                result=buildResult(best,false,false);
                result.engineSearch=true;
                result.curses=best.engineRank.curses;
                result.growthHp=best.engineRank.growth;
                published=best;
                engineBeam.verified(best,mustUse.size());
                proof=null;
                // Stop at full health with only required drinks. No optimality claim.
                if(result.growthHp==0 && result.curses==0 && end.hp+end.postHeal>=startMaxHp && result.potionsUsed==mustUse.size()) {
                    done=true;
                    reason="win";
                }
            }
            if(done) {
                finished=converged();
                paused=!finished;
                if(paused) pausedAt=System.currentTimeMillis();
                if(result!=null) {
                    result.pausedSnapshot=paused;
                    result.terminal=finished;
                }
            }
            return finished;
        }

        private int startMaxHp;

        private void microStep() {
            if (this.stopRequested) {
                this.reason = "stopped";
                this.done = true;
                return;
            }
            // B179: a rung gets its own deadline; the session's total budget is still the outer wall.
            if (System.currentTimeMillis() - this.startedAt >= this.budgetNow()) {
                this.reason = "time";
                this.done = true;
                return;
            }
            if (this.maxNodes > 0 && this.nodes >= this.maxNodes) {
                this.reason = "nodes";
                this.done = true;
                return;
            }
            // Finish the expansion transaction the previous slice started before doing anything else
            // (the budget/stop checks above still win, and the pending run is kept for resume()).
            if (this.expandRun != null) {
                this.continueExpand();
                return;
            }
            if (this.layer >= this.maxLayer) {
                // A3: the layer cap is not a reason to abandon parked candidates while budget lasts.
                if (this.promote()) {
                    return;
                }
                this.done = true;
                return;
            }
            if (this.next == null) {
                this.next = new HashMap<String, Node>();
                this.nodeIndex = 0;
                this.actionIndex = 0;
                this.currentActs = null;
                this.expansionsThisLayer = 0;
                int n = this.nodeBudget - this.nodes;
                int n2 = Math.max(1, this.maxLayer - this.layer);
                int n3 = this.layerAllowance = this.nodeBudget > 0 ? Math.max(64, n / n2) : Integer.MAX_VALUE;
            }
            if (this.nodeBudget > 0 && this.expansionsThisLayer >= this.layerAllowance) {
                this.nodeIndex = this.frontier.size();
            }
            if (this.nodeIndex >= this.frontier.size()) {
                int n;
                this.layersRun = this.layer + 1;
                if (this.next.isEmpty()) {
                    // A3: before calling the frontier dead, try a candidate the beam dropped.
                    if (this.promote()) {
                        return;
                    }
                    // The frontier is dry either way. A win used to leave this flag false, which
                    // made the panel say "预算内最好" and report the parked beam overflow as if it
                    // were still computable work -- both wrong once the search has converged.
                    if (!"win".equals(this.reason)) {
                        this.reason = "no-live-branches";
                    }
                    this.frontierDead = true;
                    this.done = true;
                    return;
                }
                // A0: a found win is not a reason to stop; only a proof (zero HP lost, no
                // potion), a dry frontier, or the layer/budget limit ends the search.
                ArrayList<Node> arrayList = new ArrayList<Node>(this.next.values());
                Collections.sort(arrayList, new Comparator<Node>(){

                    @Override
                    public int compare(Node node, Node node2) {
                        // B215: noised rank decides the cut; see Solver.lineNoise.
                        int rankA = node.rank + node.noise;
                        int rankB = node2.rank + node2.noise;
                        if (rankA != rankB) {
                            return rankB - rankA;
                        }
                        if (node.score != node2.score) {
                            return node2.score - node.score;
                        }
                        return node.digest.compareTo(node2.digest);
                    }
                });
                List<Node> arrayList2 = new ArrayList<>();
                int beam = Solver.effectiveBeam(this.beamWidth);
                // A1: same optional rollout re-ranking as the blocking path (deep search).
                if (!engine && Solver.rolloutEnabled()) {
                    for(Node candidate:arrayList) if(candidate.source!=null) {
                        restartNative();
                        return;
                    }
                    Solver.rerankByRollout(arrayList, Math.max(beam, beam * Solver.ROLLOUT_REFINE_FACTOR));
                }
                if (beam != this.beamWidth && !this.guardLogged) {
                    this.guardLogged = true;
                    // B217: this line used to say "over limit" whenever the beam changed, even when
                    // the only thing that narrowed it was the beam tier. Report the cause that is
                    // actually in force, so a log reader can tell a heap guard from a profile cap.
                    int tier = Limits.beam();
                    String why = tier < this.beamWidth
                            ? "tier cap " + tier
                            : "memory guard: heap " + Solver.heapUsedMb() + "MB, limit " + Solver.effectiveHeapLimitMb() + "MB";
                    Log.info("beam " + this.beamWidth + " -> " + beam + " (" + why + ")");
                }
                if(engine) arrayList2=engineBeam.select(arrayList,this.layer+1,beam);
                else for (int i = n = Math.min(this.bandOffset, arrayList.size()); i < arrayList.size() && arrayList2.size() < beam; ++i) {
                    arrayList2.add((Node)arrayList.get(i));
                }
                if (!engine && Solver.deferredEnabled()) {
                    java.util.Set<Node> kept = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Node, Boolean>());
                    kept.addAll(arrayList2);
                    for (int i = 0; i < arrayList.size(); ++i) {
                        Node overflow = (Node)arrayList.get(i);
                        if (!kept.contains(overflow)) {
                            Solver.defer(this.deferred, overflow, this.layer + 1, this.deferredCap);
                        }
                    }
                }
                for(Node retained:arrayList2) if(retained.source!=null) retained.source.retained++;
                this.frontier = arrayList2;
                this.next = null;
                ++this.layer;
                // A0 evidence: this layer only exists because the search kept going after a win.
                if (this.bestWinLayer >= 0) {
                    ++this.layersAfterFirstWin;
                }
                return;
            }
            Node node = this.frontier.get(this.nodeIndex);
            if (this.currentActs == null) {
                this.certifyWinner();
                if (this.reachedBound) {
                    this.done = true;
                    this.reason = "win";
                    return;
                }
                if (this.dominated(node.hpLoss,node.turn)) {
                    ++profile.cut;
                    ++this.nodeIndex;
                    return;
                }
                String visitKey = node.positionKey == null ? node.digest : node.positionKey;
                if(engine && node.world==null && !seen.contains(visitKey)) {
                    restorePrefix(node);
                    return;
                }
                if (!this.seen.add(visitKey)) {
                    if (!visitKey.equals(node.digest)) {
                        ++this.mergedByPhase;
                    }
                    ++this.skipped;
                    ++this.transpositions;
                    profile.skipped = this.skipped;
                    profile.transpositions = this.transpositions;
            // B178 (user m23534): this branch runs once per DUPLICATE node, so the summary line that
                    // used to sit here wrote ~12.7k lines (96% of a 13k-line log) on the render thread,
                    // through Log.write() which is synchronized and flushes every line. Counters only;
                    // the one summary is logged by finish().
                    ++this.nodeIndex;
                    this.actionIndex = 0;
                    this.currentActs = null;
                    return;
                }
                long candStart = System.nanoTime();
                if(node.source!=null && !realize(node)) return;
                edges.clear();
                leased=false;
                this.currentActs = Solver.candidates(node.world, this.potionQuota(node),this);
                long candUs = (System.nanoTime() - candStart) / 1000L;
                if (candUs >= Solver.SLOW_STEP_US) {
                    // B170: enumerating actions can open screens and replay choices; that work is
                    // outside expandAndRecord's timer, so it needs its own line.
                    Log.warn("slow candidates: " + (candUs / 1000L) + "ms layer=" + this.layer
                            + " node=" + this.nodeIndex + "/" + this.frontier.size()
                            + " actions=" + this.currentActs.size() + " (B170)");
                }
                ++this.expansions;
                ++this.expansionsThisLayer;
                if (this.currentActs.size() > this.maxBranch) {
                    this.maxBranch = this.currentActs.size();
                }
            }
            if (this.actionIndex >= this.currentActs.size()) {
                ++this.nodeIndex;
                this.actionIndex = 0;
                this.currentActs = null;
                return;
            }
            Action action = this.currentActs.get(this.actionIndex);
            ++this.actionIndex;
            // No poison, orbs, thorns or end-turn effects in this ruleset.
            // Even a flawless enemy phase cannot beat the incumbent's turn.
            if (action.isEndTurn() && this.window.noPassiveKill && this.dominated(node.hpLoss,node.turn+1)) {
                ++profile.cut;
                return;
            }
            Choice projection=edges.get(action);
            if(projection!=null && !checkEdges && rankOnly(node,projection)) {
                action.turnBefore=action.turnAfter=projection.turn;
                estimated++;
                expandAndRecord(node,action,Collections.singletonList(projection));
                return;
            }
            this.expandRun = new Solver.ExpandRun(node.world, action, 2, true);
            this.expandRun.engine=engine;
            this.expandRun.ownFinalAnswer = accelerated && this.actionIndex==this.currentActs.size()
                    && node.world!=this.root && !leased;
            this.expandRun.consume = this.lastChildMayOwn && this.expandRun.ownFinalAnswer
                    && action.isEndTurn();
            this.expandNode = node;
            this.expandAction = action;
            this.continueExpand();
        }

        /**
         * P9 (user m00005 #3): how many potions this line may still drink, from the quota the tier
         * set and the count the node already carries. MAX_VALUE keeps the untiered behaviour.
         */
        private int potionQuota(Node node) {
            if (this.maxPotionUses == Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
            int used = node.potionsUsed >= 0 ? node.potionsUsed : Solver.potionUses(node.path);
            return Math.max(0, this.maxPotionUses - used);
        }

        /**
         * B170 follow-up: a microStep now runs exactly one whole transaction of the resumable
         * expansion: the probe, or one answer combination. Timings are per transaction and only
         * feed the existing slow-step diagnosis; they never affect expansion order or results.
         */
        private void continueExpand() {
            Solver.ExpandRun run = this.expandRun;
            if (run == null) {
                return;
            }
            long stepStart = System.nanoTime();
            long fork0 = Solver.profile.fork;
            long install0 = Solver.profile.install;
            long apply0 = Solver.profile.apply;
            long readBack0 = Solver.profile.readBack;
            long digest0 = Solver.profile.digest;
            long uninstall0 = Solver.profile.uninstall;
            long loot0 = Solver.lootNanos;
            boolean stepDone = run.step();
            long stepUs = (System.nanoTime() - stepStart) / 1000L;
            if (stepUs >= Solver.SLOW_STEP_US) {
                long lootMs = (Solver.lootNanos - loot0) / 1000000L;
                Solver.noteSlowStep(stepUs, this.layer, this.nodeIndex, this.frontier.size(), run.action,
                        run.out.size(), stepUs / 1000L - lootMs, lootMs,
                        (Solver.profile.fork - fork0) / 1000000L,
                        (Solver.profile.install - install0) / 1000000L,
                        (Solver.profile.apply - apply0) / 1000000L,
                        (Solver.profile.readBack - readBack0) / 1000000L,
                        (Solver.profile.digest - digest0) / 1000000L,
                        (Solver.profile.uninstall - uninstall0) / 1000000L);
            }
            if (!stepDone) {
                return;
            }
            Node node = this.expandNode;
            Action action = this.expandAction;
            this.expandRun = null;
            this.expandNode = null;
            this.expandAction = null;
            this.expandAndRecord(node, action, run.out);
        }

        private void expandAndRecord(Node node, Action action, List list) {
            if(checkEdges && edges.containsKey(action)) {
                Choice e=edges.get(action);
                estimated++;
                if(list.size()!=1) throw new AssertionError("Unexpected screen");
                Choice n=(Choice)list.get(0);
                if(!verifyEdge(e.digest,e.positionKey,n) || e.hp!=n.hp || e.mhp!=n.mhp ||
                        e.block!=n.block || e.energy!=n.energy || e.powers!=n.powers ||
                        e.turn!=n.turn || e.monsters!=n.monsters || e.alive!=n.alive)
                    throw new AssertionError("Basic edge mismatch "+action.cardId);
            }
            for (int i = 0; i < list.size(); ++i) {
                Node node2;
                Choice choice = (Choice)list.get(i);
                if (!choice.settled) {
                    ++this.unsettledNodes;
                    if (Solver.settleReasonLogged < 5) {
                        ++Solver.settleReasonLogged;
                        Log.info("position key kept raw (B176): " + choice.settleWhy);
                    }
                }
                ++this.nodes;
                if (list.size() > 1) {
                    ++this.choiceBranches;
                }
                if (choice.monsters != node.monsters) {
                    ++this.splitStates;
                }
                if(choice.child!=null) choice.child.setDigest(choice.digest);
                ArrayList<Action> arrayList = new ArrayList<Action>(node.path);
                Action chosen=Solver.actionFor(choice, action);
                if(engine) chosen.expectedPosition=choice.positionKey;
                arrayList.add(chosen);
                if (!choice.dead && arrayList.size() > this.deepestActions) {
                    this.deepestActions = arrayList.size();
                    this.deepest = choice;
                    this.deepestPath = arrayList;
                }
                int n = this.startHp - choice.hp;
                int saves = DeathSaves.used(this.startFairies, choice.fairies, choice.lizardTail);
                int n3 = Solver.score(n, 0, choice.win, choice.dead, this.layer + 1,
                        choice.mhp, choice.block, choice.alive, saves);
                int rank=engine ? engineBeam.rank(choice,n+node.potionCost()+PotionPolicy.cost(action))
                        : Solver.rankOf(n3,choice.block,choice.energy,choice.powers);
                Node node3 = new Node(choice.child, arrayList, n3,
                        rank, n,
                        Math.max(choice.turn, action.turnBefore), choice.win, choice.dead, choice.monsters,
                        saves, choice.digest);
                // P9: carry the running potion count so the next expansion's quota costs O(1).
                node3.potionsUsed = node.potionsUsed >= 0
                        ? node.potionsUsed + ("potion".equals(action.kind) ? 1 : 0)
                        : Solver.potionUses(node3.path);
                node3.engineRank=choice.engineRank;
                node3.positionKey = choice.positionKey;
                node3.source=choice.source;
                node3.postHeal = choice.postHeal;
                node3.netHpLoss = Math.max(0, n - node3.postHeal);
                node3.netHpValue = n;
                // m00448: a line that skips a FORCED potion is not a candidate. Rejecting it here (not
                // only at the end) keeps the search looking for a line that does satisfy the policy
                // instead of settling on the best non-compliant one.
                boolean forcedOk = PotionPolicy.satisfied(this.mustUse, arrayList);
                if (forcedOk && preferNode(node3, this.best)) {
                    this.best = node3;
                    this.bestEscaped = choice.escaped && !choice.win && EscapePolicy.mayRecommendEscape();
                }
                if (forcedOk && choice.win) {
                    this.reason = "win";
                    if (this.bestWinLayer < 0) {
                        this.bestWinLayer = this.layer + 1;
                    }
                }
                // B230 (user m01999): keep the best line per exact potion count as well, so a tier can
                // report "exactly N bottles" while the global best is still the cheapest line.
                this.noteExact(node3, forcedOk);
                if (choice.win || choice.dead || choice.escaped) continue;
                String layerKey = choice.positionKey == null ? choice.digest : choice.positionKey;
                if(engine && seen.contains(layerKey)) continue;
                if ((node2 = this.next.get(layerKey)) != null && n3 <= node2.score) {
                    if (!layerKey.equals(choice.digest)) {
                        ++this.mergedByPhase;
                    }
                    continue;
                }
                if (this.dominated(node3.hpLoss,node3.turn)) {
                    ++profile.cut;
                    continue;
                }
                this.next.put(layerKey, node3);
                if(node3.source!=null) leased=true;
            }
        }


        /**
         * A3: refill the frontier from the parked candidates. Costs depth x (fork + apply) to rebuild
         * the state, which is exactly the price of not having kept the World; budget and promotion
         * count bound it, so a dry frontier still terminates.
         */
        private boolean promote() {
            if(engine) {
                List<Node> retry=engineBeam.refill(seen,Solver.effectiveBeam(beamWidth));
                if(retry.isEmpty()) return false;
                frontier=retry;
                next=null;
                layer=retry.get(0).path.size();
                layersRun=layer;
                return true;
            }
            boolean ok = promoteOne();
            // B103: one line per pass, whatever the refusal was. Logging only after the scan finished
            // left every early refusal (no budget, quota used, clock spent) silent -- which is how
            // "kept=2000 promoted=0" reached the panel with no explanation attached at all.
            if (!ok && !this.deferred.isEmpty() && !this.promoteExplained) {
                this.promoteExplained = true;
                if (this.promoteWhy == null || this.promoteWhy.isEmpty()) {
                    this.promoteWhy = "没有可回放的线";
                }
                Log.info("A3 promote: nothing replayed (poisoned=" + this.skipPoisoned + ") ("
                        + this.promoteWhy + ") kept="
                        + this.deferred.size() + " promoted=" + this.promoted
                        + " limit=" + this.promotionLimit + " layer=" + this.layer
                        + " maxLayer=" + this.maxLayer + " depth-skip=" + this.skipDepth
                        + " earlier-skip=" + this.skipEarlier + " duplicate=" + this.skipDup
                        + " rebuild-failed=" + this.skipRebuild + " budgetLeftMs="
                        + Math.max(0L, this.budgetNow() - (System.currentTimeMillis() - this.startedAt)));
            }
            return ok;
        }

        private boolean promoteOne() {
            if (this.deferred.isEmpty()) {
                return false;
            }
            long left = this.budgetNow() - (System.currentTimeMillis() - this.startedAt);
            if (left <= 0L) {
                this.promoteWhy = "搜索预算已用完";
                return false;
            }
            // P2-41: the adaptive limit follows the budget left, not a flat 6. The first call pins
            // it for this search so a slow promotion cannot shrink it halfway through.
            if (this.promotionLimit <= 0) {
                this.promotionLimit = Solver.promotionLimit(left);
                // P7: a wider tier parks and replays proportionally more lines, otherwise the extra
                // beam width only feeds the parked list and never reaches the answer.
                if (this.promoteFloor > 0) {
                    this.promotionLimit = Math.max(this.promotionLimit, this.promoteFloor);
                }
            }
            if (this.promotedThisRung >= this.promotionLimit) {
                this.promoteWhy = "已回放 " + this.promotedThisRung + " 条，到本档的上限";
                return false;
            }
            // B103: this pass' own ceiling, not a latch every profile in the search shares.
            if (this.parkedCapMs < 0L) {
                this.parkedCapMs = Solver.parkedCapFor(this.budgetNow());
            }
            if (this.parkedSpentMs > this.parkedCapMs) {
                Solver.deferredPhaseCap(this.parkedCapMs);
                this.promoteWhy = "停牌阶段已用掉 " + this.parkedCapMs + "ms 的回放预算（本次轮廓的预算 "
                        + this.budgetNow() + "ms）";
                return false;
            }
            this.certifyWinner();
            if (this.reachedBound) return false;
            if (this.certifiedLoss != Integer.MAX_VALUE) {
                java.util.Iterator<Deferred> it = this.deferred.iterator();
                while (it.hasNext()) {
                    Deferred line = it.next();
                    int turn = line.path.isEmpty() ? -1 : line.path.get(line.path.size()-1).turnAfter;
                    if (this.dominated(line.hpLoss,turn)) {
                        it.remove();
                        ++profile.parkedCut;
                    }
                }
            }
            Solver.sortDeferred(this.deferred);
            // B103: count every refusal instead of a silent "promoted=0". depth = the parked line
            // sits at or above the layer cap; earlier = replayEarlier is off; dup = already replayed
            // in this pass; rebuild = it did not rebuild into the state it was parked on. The counters
            // are session fields so the refusing line can report them from any exit.
            for (int i = 0; i < this.deferred.size() && this.promotedThisRung < this.promotionLimit; ++i) {
                Deferred entry = this.deferred.get(i);
                // B72 (user m20740): the old rule also demanded `entry.layer >= this.layer`, so when a
                // layer dried up WITHOUT overflow (every child died) the deepest parked candidate was
                // one layer below and every entry was skipped -- the two-slime fight logged
                // "kept=270 promoted=0" and reported a 7-HP race line. A parked line is precisely the
                // line the beam squeezed out earlier (the defensive one), so replay it from whatever
                // layer it was parked on. promotedKeys keeps one candidate from being re-run twice.
                if (entry.layer >= this.maxLayer) {
                    ++this.skipDepth;
                    continue;
                }
                boolean earlier = entry.layer < this.layer;
                if (earlier && !Solver.replayEarlier) {
                    ++this.skipEarlier;
                    continue;
                }
                // Identical visible boards can retain different bottle slots and
                // RNG states. Reuse the frontier's full identity for promotion.
                String key = entry.layer + "|" + (entry.positionKey == null ? entry.digest : entry.positionKey);
                if (!this.promotedKeys.add(key)) {
                    ++this.skipDup;
                    continue;
                }
                // B107: do not spend 3 ms re-discovering a step this search already proved is not
                // replayable. The skipped lines are named in the report, not silently dropped.
                if (Solver.poisonedStepOf(entry.path) != null) {
                    ++this.skipRebuild;
                    ++this.skipPoisoned;
                    ++Solver.promotedSkippedPoisoned;
                    continue;
                }
                long materializeAt = System.currentTimeMillis();
                World seed = Solver.materialize(this.root, entry);
                long materializeMs = System.currentTimeMillis() - materializeAt;
                this.parkedSpentMs += materializeMs;
                Solver.notePromotionCost(materializeMs);
                if (seed == null) {
                    // B107 (user m04659): NO retry. A rebuild is deterministic -- same root, same
                    // mirror, same actions, same missing answer -- so a second attempt cannot succeed;
                    // re-adding the key only rediscovered the failure. The key stays in promotedKeys,
                    // i.e. this line is "already tried" and is skipped from now on.
                    ++this.skipRebuild;
                    continue;
                }
                ++this.promoted;
                ++this.promotedThisRung;
                if (earlier) {
                    ++this.promotedEarlier;
                }
                int count, promotedTurn;
                seed.install();
                try {
                    count = Solver.monsterCount();
                    promotedTurn = GameActionManager.turn;
                }
                finally {
                    seed.uninstall();
                }
                Node node = new Node(seed, new ArrayList<Action>(entry.path), entry.score, entry.rank,
                        entry.hpLoss, accelerated ? promotedTurn : GameActionManager.turn, false, false, count, entry.deathSaves, entry.digest);
                node.positionKey = entry.positionKey;
                this.frontier = new ArrayList<Node>();
                this.frontier.add(node);
                this.nodeIndex = 0;
                this.actionIndex = 0;
                this.currentActs = null;
                this.next = null;
                this.layer = entry.layer;
                if (this.layer + 1 > this.layersRun) {
                    this.layersRun = this.layer + 1;
                }
                return true;
            }
            // B103: the pass ended without filling the quota. Say which refusal emptied it, so a
            // panel that reports "2000 parked, 0 replayed" has an answer attached.
            this.promoteWhy = Solver.parkedRefusal(this.skipDepth, this.skipEarlier, this.skipDup,
                    this.skipRebuild, this.skipPoisoned);
            return false;
        }

        /**
         * B177 (user m23168, option C): continue this same session one rung wider.
         *
         * <p>What a rung change does, and nothing else:
         * <ul>
         *   <li>the beam grows to the next rung (only ever upwards),</li>
         *   <li>the node cap becomes "nodes run so far + twice the work the previous rung did"
         *       (floor 20000), the same bound the old per-rung Session had,</li>
         *   <li>the parked-candidate quota starts over, so the lines the narrow beam dropped are
         *       replayed into the frontier under the wider beam -- the reason a wider rung still
         *       has new work to do without re-expanding the layers already run,</li>
         *   <li>the search state itself (frontier, layer, seen table, best line, counters) is
         *       kept, so the next slice carries on from where the narrow rung stopped.</li>
         * </ul>
         *
         * <p>No widening when the answer is proven, when the job was stopped, or when the time
         * budget is already gone: in each of those a wider beam cannot buy anything.
         */
        private boolean widenToNextRung() {
            if (this.reachedBound) return false;
            if (this.rungBeams == null || this.rung >= this.rungBeams.length) {
                return false;
            }
            if (this.stopRequested) {
                return false;
            }
            if (System.currentTimeMillis() - this.startedAt >= this.budgetMs) {
                return false;
            }
            int next = this.rungBeams[this.rung];
            if (next <= this.beamWidth) {
                // Nothing wider to run -- skip the rung rather than re-running the same width.
                ++this.rung;
                return this.widenToNextRung();
            }
            // B180 (user m24185, option A): the last rung of a job whose time budget is "unlimited"
            // must not carry a node cap. B171/B179 gave every widening rung 2 * narrow nodes, so a
            // 90k-node job ended with 169 positions still open while the panel said the player had
            // set no limit -- that number was a budget, not the fight's complexity. The session still
            // stops on maxLayer, a proven line, a dry frontier or the stop button.
            boolean lastRung = this.rung == this.rungBeams.length - 1;
            boolean noCap = lastRung && sts1solver.ui.DeepBudget.unlimited(this.budgetMs);
            int cap;
            if (noCap) {
                cap = 0;
            } else if (this.rungNodeCaps != null && this.rung < this.rungNodeCaps.length) {
                // B179: the portfolio gives each beam its historical share of the node budget.
                cap = Math.max(200, this.rungNodeCaps[this.rung]);
            } else {
                if (this.rungCapNodes <= 0) {
                    // B171's bound, measured once from the narrow rung: one widening rung may do
                    // twice the work the narrow pass did (floor 20000). Every wider rung gets the
                    // same cap, so the ladder cannot grow exponentially just because it is wider.
                    int done = Math.max(1, this.nodes - this.nodesAtRungStart);
                    this.rungCapNodes = Math.max(20000, done * 2);
                }
                cap = this.rungCapNodes;
            }
            ++this.rung;
            this.expansionsAtRungStart = this.expansions;
            if (this.widenedAtLayer < 0) {
                this.expansionsAtWiden = this.expansions;
            }
            this.widenedAtLayer = this.layer;
            this.beamWidth = next;
            this.nodesAtRungStart = this.nodes;
            this.nodeBudget = noCap ? 0 : this.nodes + cap;
            this.maxNodes = this.nodeBudget;
            this.done = false;
            this.frontierDead = false;
            this.reason = "layers";
            this.promotedThisRung = 0;
            this.promotionLimit = 0;
            this.parkedCapMs = -1L;
            this.parkedSpentMs = 0L;
            this.promoteExplained = false;
            this.promoteWhy = null;
            if (this.next != null) {
                // Widened in the middle of a layer: give this layer the new rung's allowance
                // instead of the narrow rung's leftover, or it would end on the old cap.
                this.expansionsThisLayer = 0;
                int left = Math.max(1, this.nodeBudget - this.nodes);
                int layersLeft = Math.max(1, this.maxLayer - this.layer);
                // B180: an uncapped rung must not inherit the narrow rung's per-layer allowance.
                this.layerAllowance = noCap ? Integer.MAX_VALUE : Math.max(64, left / layersLeft);
            }
            Log.info("widening in place (B177): rung=" + (this.rung + 1) + "/" + this.rungs()
                    + " beam=" + next + " layer=" + this.layer + " nodes=" + this.nodes
                    + " cap=" + (noCap ? "+unlimited" : "+" + cap)
                    + " parked=" + this.deferred.size());
            return true;
        }

        /**
         * m00448: did this job actually finish its work? A dry frontier, a proven win or the layer cap
         * are endings; a stop request and a spent time/node budget are not.
         */
        private boolean converged() {
            return this.frontierDead || "win".equals(this.reason) || "layers".equals(this.reason);
        }

        /** m00448: true while the job waits for {@link #resume(long)} (the tree is still alive). */
        public boolean paused() {
            return this.paused;
        }

        /**
         * m00448 (user m00448 #1): continue a paused job with a fresh budget.
         *
         * <p>The idle span is handed back (the deadlines are measured from {@link #startedAt}) and
         * every remaining rung gets the extra milliseconds, so "继续" means a whole new round, not the
         * crumbs of the old one. Idempotent: a second call while running does nothing.
         */
        public boolean resume(long extraMs) {
            if (this.finished || !this.paused) {
                return false;
            }
            long now = System.currentTimeMillis();
            long idle = Math.max(0L, now - this.pausedAt);
            this.paused = false;
            this.snapshotTaken = false;
            this.done = false;
            this.stopRequested = false;
            this.reason = "layers";
            this.startedAt += idle;
            if (extraMs > 0L) {
                this.budgetMs += extraMs;
                if (this.rungDeadlines != null) {
                    for (int i = Math.max(0, this.rung); i < this.rungDeadlines.length; ++i) {
                        this.rungDeadlines[i] += extraMs;
                    }
                }
            }
            // B228 (user m01470): a job paused on its node wall resumes with nodes == maxNodes, so the
            // very first step of the new round hit the same wall and paused again -- "计算" looked dead
            // and the ladder never reached the next potion tier. Hand the rung a fresh slice of the
            // same size instead of reusing the spent cap.
            if (this.maxNodes > 0 && this.nodes >= this.maxNodes) {
                int slice = Math.max(20000, this.maxNodes - this.nodesAtRungStart);
                this.maxNodes = this.nodes + slice;
                this.nodeBudget = this.maxNodes;
                Log.info("resume (m00448): node wall lifted cap=+" + slice + " maxNodes=" + this.maxNodes);
            }
            this.parkedCapMs = -1L;
            this.parkedSpentMs = 0L;
            Log.info("resume (m00448): +" + extraMs + "ms layer=" + this.layer + " nodes=" + this.nodes
                    + " frontier=" + this.frontier.size()
                    + " best=" + (this.best == null ? 0 : this.best.path.size()) + " steps");
            return true;
        }

        private void finish(boolean complete) {
            if (this.finished) {
                return;
            }
            if (!complete && this.snapshotTaken) {
                return;
            }
            this.result = this.buildResult(this.best, true);
            if (complete) {
                this.finished = true;
            } else {
                // m00448: the snapshot is a display answer, not the end of the job. QuickSession /
                // Gameplay park this object and resume() clears the flag.
                this.paused = true;
                this.pausedAt = System.currentTimeMillis();
                this.snapshotTaken = true;
                this.result.pausedSnapshot = true;
                Log.info("paused (m00448): reason=" + this.reason + " layer=" + this.layer
                        + " nodes=" + this.nodes + " frontier=" + this.frontier.size()
                        + " steps=" + this.result.plan.size()
                        + " lineFinished=" + this.result.lineFinished);
            }
        }

        /**
         * B230 (user m01999): build the answer for ONE node of the tree without ending the job.
         *
         * <p>This used to be the body of {@link #finish(boolean)}, so it could only ever describe
         * {@link #best} and it had the side effect of setting finished/paused/snapshotTaken. A potion
         * tier has to hand out its own exact-N-potion line WHILE the ladder keeps running, and a pause
         * has to hand out the tree's current best without consuming the single snapshot slot. Both
         * need exactly this construction and none of the state change, hence the split.
         *
         * @param node         the line to describe (usually {@link #best}, or a {@link #bestExact} entry)
         * @param allowDeepest only the global best may be replaced by the longest losing line; a
         *                     per-potion-count answer must stay the line that was actually found
         */
        private Result buildResult(Node node, boolean allowDeepest) {
            return buildResult(node, allowDeepest, true);
        }

        /**
         * B230: extendLine=false builds the answer for EXACTLY the node's own line. The losing-line
         * extension below searches up to 8 more actions and can therefore drink another potion; an
         * answer that is supposed to carry "exactly N potions" must not be reshaped that way.
         */
        private Result buildResult(Node node, boolean allowDeepest, boolean extendLine) {
            boolean bl = false;
            List<Action> list = node.path;
            int n = Math.max(0, node.hpLoss);
            if (allowDeepest && !node.win && !"win".equals(this.reason) && this.deepestPath != null
                    && this.deepestPath.size() > node.path.size()) {
                List<Step> list2;
                int n3 = Math.max(0, this.startHp - this.deepest.hp);
                // B43: same rule as the blocking path -- a losing search reports its longest line.
                List<Step> list3 = list2 = Solver.replay(this.root, this.deepestPath);
                if (list2 != null && list2.size() == this.deepestPath.size()) {
                    list = this.deepestPath;
                    n = n3;
                    bl = true;
                } else {
                    Log.info("route: the deepest line was not usable (steps=" + this.deepestPath.size()
                            + " hpLoss=" + n3 + " bestSteps=" + node.path.size()
                            + " replayed=" + (list2 == null ? -1 : list2.size()) + ")");
                }
            }
            // B44: a losing line has to reach the end of the battle here too (m13104). Without this
            // the sliced path (计算 on a boss) handed back a line that stopped mid-fight.
            boolean lineFinished = false;
            if (extendLine && !node.win && list != null && !list.isEmpty()) {
                java.util.List<Action> longer = Solver.finishLine(this.root, list, 8);
                if (longer != null && longer.size() > list.size()) {
                    list = longer;
                    lineFinished = Boolean.TRUE.equals(LINE_FINISHED.get());
                }
            }
            ReplayCursor cursor = engine ? proof : null;
            if (cursor == null) {
                cursor = new ReplayCursor(list, null, null);
                cursor.advance(this.root, Long.MAX_VALUE);
            }
            List<Step> list4 = cursor.steps;
            int failedAt = Solver.lastReplayFailedAt();
            boolean verified = failedAt < 0 && list4 != null && list4.size() == list.size();
            String failedOn = Solver.lastReplayFailedOn();
            profile.nodes = this.nodes;
            profile.nodeBudget = this.nodeBudget;
            // B178 (user m23534): ONE summary per pass instead of one line per duplicate node.
            Log.info("position keys (B176): nodes=" + this.nodes + " unsettled=" + this.unsettledNodes
                    + " mergedByPhase=" + this.mergedByPhase + " skipped=" + this.skipped);
            if(estimated!=0) Log.info("Edge totals predicted="+estimated+" realized="+realized+" failed="+failed+" audit="+checkEdges);
            profile.skipped = this.skipped;
            profile.transpositions = this.transpositions;
            // B184: the sliced path never printed the split, so the one place a player actually
            // watches (the panel's 计算 search) had no fork/install/apply numbers at all.
            Log.info(profile.line());
            // G2 (JUDGMENT.md): same split as solveInternal -- win is the verdict, the reference's
            // actionCount > 0 travels as Result.completeVictory.
            // B179 (user m23836): the result carries both scales -- the rung that produced the
            // answer (final fields, so they go through the constructor) and the whole job.
            int passNodes = Math.max(0, this.nodes - this.nodesAtRungStart);
            int passExpansions = Math.max(0, this.expansions - this.expansionsAtRungStart);
            Step last = list4 == null || list4.isEmpty() ? null : list4.get(list4.size() - 1);
            boolean won = verified && last != null && last.victory;
            int loss = last == null ? n : this.startHp - last.hp;
            Result r = new Result(list4, won, Math.max(0, loss), last == null ? node.turn : last.turnAfter,
                    passNodes, passExpansions, System.currentTimeMillis() - this.startedAt,
                    this.reason, this.layersRun, this.maxBranch, Legal.promptCards(),
                    Solver.planEscaped(list4, (node == this.best && this.bestEscaped)),
                    this.maxLayer, this.choiceBranches, this.splitStates, this.deepestActions, node.deathSaves, bl);
            r.passNodes = passNodes;
            r.passExpansions = passExpansions;
            r.totalNodes = this.nodes;
            r.totalExpansions = this.expansions;
            r.passes = this.rung + 1;
            r.startHp = this.startHp;
            if (won) {
                if (r.goldDelta == 0) r.goldDelta = cursor.goldDelta;
                r.gains = cursor.gains;
            }
            r.netHpLoss = Math.max(0, loss-r.postHeal);
            r.netHpValue = loss;
            r.planVerified = verified;
            r.planFailedAt = failedAt;
            r.planFailedOn = failedOn;
            r.planRequested = list.size();
            // m00448 (user m00448 #2): a line that never drinks a forced potion is not an answer.
            // Said out loud here; Gameplay turns it into "no solution under the current policy"
            // instead of quietly showing an ordinary line as if the policy had been obeyed.
            r.forcedUnsatisfied = !PotionPolicy.satisfied(this.mustUse, list);
            if (r.forcedUnsatisfied) {
                Log.info("forced potions (m00448): the best line does not drink "
                        + this.mustUse + " -- reported as no solution under the current policy");
            }
            if (!verified) {
                Log.warn("the printed line is shorter than the one the search found (replayed "
                        + (list4 == null ? 0 : list4.size()) + " of " + list.size() + " steps, first failure at "
                        + failedAt + (failedOn.isEmpty() ? "" : " on " + failedOn) + "); it is not offered as a win");
            }
            // B174 (user m21993 / m22084): say what the planned potion buys. Log only -- the search,
            // the ranking and the printed plan are untouched.
            // P7 (T6): a tiered run reports its own tier-0 baseline instead; the extra counterfactual
            // replay would just re-search the same fight a fifth time.
            if (!engine && !this.tiered) {
                String counterfactual = Solver.potionCounterfactual(this.root, list, list4, this.startHp);
                if (!counterfactual.isEmpty()) {
                    Log.info(counterfactual);
                }
            }
            r.frontierExhausted = this.frontierDead;
            r.layersAfterFirstWin = this.layersAfterFirstWin;
            r.lineFinished = verified && (lineFinished || r.win);
            // A3 may leave `next` null when it refills the frontier from a parked candidate.
            int left = (this.next == null ? 0 : this.next.size())
                    + Math.max(0, this.frontier.size() - this.nodeIndex);
            r.frontierLeft = this.frontierDead ? 0 : left;
            r.cutShort = !this.frontierDead;
            r.deferred = this.deferred.size();
            r.promoted = this.promoted;
            r.promotedEarlier = this.promotedEarlier;
            if (this.promoted == 0 && !this.deferred.isEmpty()) {
                r.deferredWhy = this.promoteWhy;
            }
            if (!this.deferred.isEmpty()) {
                Log.info("A3 deferred: kept=" + this.deferred.size() + " promoted=" + this.promoted
                        + " earlier=" + this.promotedEarlier
                        + " limit=" + this.promotionLimit
                        + " costMs=" + Math.round(Solver.promotionCostMs())
                        + " samples=" + Solver.promotionCostSamples()
                        + " budgetLeftMs=" + Math.max(0L, this.budgetMs - (System.currentTimeMillis() - this.startedAt)));
            }
            return r;
        }

        /**
         * B230: the best complete line the tree holds right now, WITHOUT taking the pause snapshot.
         *
         * <p>Cold spot: called when a tier is skipped or when a paused job is asked for its answer.
         * Runs one replay of the line plus the finishLine extension, i.e. milliseconds per call.
         *
         * @return null when the tree has no line yet (only the root node)
         */
        public Result liveSnapshot() {
            if (this.result != null) {
                return this.result;
            }
            if (this.best == null || this.best.path.isEmpty()) {
                return null;
            }
            return this.buildResult(this.best, true);
        }

        /**
         * B230 (user m01999 #2): the answer of THIS session for a line that drinks EXACTLY
         * {@code used} potions, or null when no such line was found.
         *
         * <p>Strict by user decision (m01989): tier "2 bottles" must not be filled with a 1-bottle
         * line, even when that line is cheaper. Callers merge it with
         * {@code PotionTieredSession.mergeTier}, which enforces the same rule.
         */
        public Result resultForPotions(int used) {
            Node node = bestForPotions(used);
            if (node == null) {
                return null;
            }
            if (node == this.best && this.result != null) {
                return this.result;
            }
            // B230: the line must still carry exactly "used" potions after the display reshaping.
            Result built = buildResult(node, false, true);
            if (built != null && built.potionsUsed != used) {
                Result plain = buildResult(node, false, false);
                if (plain != null) {
                    built = plain;
                }
            }
            return built;
        }

        /** B230: the best line that drinks exactly {@code used} potions, or null. */
        private Node bestForPotions(int used) {
            if (used < 0) {
                return null;
            }
            Node[] slots = this.bestExact;
            if (slots == null || used >= slots.length) {
                return null;
            }
            return slots[used];
        }

        /** B230: does this session hold a line that drinks exactly {@code used} potions? */
        public boolean hasLineForPotions(int used) {
            return bestForPotions(used) != null;
        }

        /** B230: would the exact-count line be a WIN? Cheap (no replay); false when there is none. */
        public boolean lineWinForPotions(int used) {
            Node node = bestForPotions(used);
            return node != null && node.win;
        }

        /** B230: the exact-count line's net HP loss (the panel's ruler), cheap; 0 when there is none. */
        public int lineNetForPotions(int used) {
            Node node = bestForPotions(used);
            return node == null ? 0 : node.netHpLoss;
        }

        /**
         * B230: one slot per potion count. Allocated on first use, not in the constructor: the tier
         * driver calls {@link #limitPotionUses(int)} right after construction, and an unbounded
         * session (Integer.MAX_VALUE) would otherwise allocate two billion slots.
         */
        private Node[] exact() {
            if (this.bestExact == null) {
                int n = this.maxPotionUses == Integer.MAX_VALUE ? 32 : Math.max(0, this.maxPotionUses);
                this.bestExact = new Node[Math.max(1, n + 1)];
            }
            return this.bestExact;
        }

        /** Keep the same single-combat objective inside each exact potion count. */
        private void noteExact(Node node3, boolean forcedOk) {
            if (!forcedOk || node3 == null || node3.path.isEmpty() || node3.potionsUsed < 0) {
                return;
            }
            Node[] slots = exact();
            int used = node3.potionsUsed;
            if (used >= slots.length) {
                return;
            }
            Node have = slots[used];
            if (preferNode(node3, have)) {
                slots[used] = node3;
            }
        }
    }

    /**
     * B179 shell kept for the callers (Gameplay, the panel, QuickSession, probes): the portfolio is
     * a four-rung ladder, and since P7 that ladder runs once per potion tier. All accounting lives in
     * {@link PotionTieredSession}; this class only owns the job's clock and the stop flag.
     */
    public static final class PortfolioSession {
        /** Test hook: the widest beam this session will run (B172 gate S232). */
        public static int topBeamForTest() {
            int[][] p = Solver.portfolioProfiles();
            return p[p.length - 1][0];
        }
        private final World root;
        /** m00448: not final -- resume() grants the job another round of budget. */
        private long budgetMs;
        private final int maxNodes;
        private PotionTieredSession current;
        private volatile boolean stopRequested;
        private boolean finished;

        public PortfolioSession(World world, long l, int n) {
            this.root = world;
            this.budgetMs = Math.max(300L, l);
            this.maxNodes = n;
        }

        public boolean finished() {
            return this.finished;
        }

        public Result result() {
            return this.current == null ? null : this.current.result();
        }

        public void requestStop() {
            this.stopRequested = true;
            PotionTieredSession session = this.current;
            if (session != null) {
                session.requestStop();
            }
        }

        /** m00448: the job is paused (its tree is alive), waiting for {@link #resume(long)}. */
        public boolean paused() {
            return this.current != null && this.current.paused();
        }

        /** m00448: continue a paused ladder with a fresh budget. */
        public boolean resume(long extraMs) {
            if (this.finished || this.current == null || !this.current.paused()) {
                return false;
            }
            if (extraMs > 0L) {
                this.budgetMs += extraMs;
            }
            // Same reason as PotionTieredSession.resume: advance() re-arms the stop on every slice.
            this.stopRequested = false;
            return this.current.resume(extraMs);
        }

        public int nodes() {
            return this.current == null ? 0 : this.current.nodes();
        }

        /** P2-11b: nodes of the pass currently running (B179: the rung, not a rebuilt member). */
        public int passNodes() {
            return this.current == null ? 0 : this.current.passNodes();
        }

        /** B179: expansions run by the whole ladder so far. */
        public int expansions() {
            return this.current == null ? 0 : this.current.expansions();
        }

        /** B179: how many rungs the running tier plans (the number of portfolio profiles). */
        public int rungsForTest() {
            return this.current == null ? 0 : this.current.rungs();
        }

        /** B179: which rung of the running tier (0 = narrow). */
        public int rungForTest() {
            return this.current == null ? -1 : this.current.rung();
        }

        /** B179: the beam the running rung uses. */
        public int beamForTest() {
            return this.current == null ? -1 : this.current.beamWidth();
        }

        /** B179: passes (rungs) run so far by the running tier; a "pass" is a rung of one tier. */
        public int passes() {
            return this.current == null ? 0 : this.current.rung() + 1;
        }

        public int bestActions() {
            return this.current == null ? 0 : this.current.bestActions();
        }

        public List<Action> bestPath() {
            return this.current == null ? null : this.current.bestPath();
        }

        public boolean bestIsWin() {
            return this.current != null && this.current.bestIsWin();
        }

        public int bestHpLoss() {
            return this.current == null ? -1 : this.current.bestHpLoss();
        }

        public int bestNetHpLoss() {
            return this.current == null ? -1 : this.current.bestNetHpLoss();
        }

        /** B115 (m00748): the best line available right now, for the panel's preview row. */
        public List<Action> previewPath() {
            return this.current == null ? null : this.current.previewPath();
        }

        /** B120 (m02336): whether the line {@link #previewPath()} holds already wins. */
        public boolean previewWin() {
            return this.current != null && this.current.previewWin();
        }

        /** B119 (m02060): the running session's deadline (see Session#compensatePause). */
        public void compensatePause(long ms) {
            if (ms > 0L && this.current != null) {
                this.current.compensatePause(ms);
            }
        }

        /** B118 (m01978): expected HP cost of {@link #previewPath()}, or -1 when none is held. */
        public int previewHpLoss() {
            return this.current == null ? -1 : this.current.previewHpLoss();
        }

        /** B173 (user m21300): the same held line's cost on the shared ruler. */
        public int previewNetHpLoss() {
            return this.current == null ? -1 : this.current.previewNetHpLoss();
        }

        public String phase() {
            if (this.finished) {
                return "done";
            }
            return this.current == null ? "准备中" : this.current.phase();
        }

        /** P7b: the potion-worldline hint of the running cell (empty in the tier-order rollback). */
        public String hint() {
            return this.current == null ? "" : this.current.hint();
        }

        /*
         * P9: the potion tiers live inside the tiered ladder, so an ordinary fight (this class, not
         * the narrow-deep QuickSession.session) has to forward 跳过/切换 here. Without these the panel
         * saw tiers()==0 for every non-boss fight and greyed both buttons out (user m00432).
         */
        public int tiers() {
            return this.current == null ? 0 : this.current.tiers();
        }

        public int tierIndex() {
            return this.current == null ? -1 : this.current.tierIndex();
        }

        public boolean tierRunning(int i) {
            return this.current != null && this.current.tierRunning(i);
        }

        public Solver.Result tierResult(int i) {
            return this.current == null ? null : this.current.tierResult(i);
        }

        /** B230: the merged (cheap) tier answer; see PotionTieredSession.tierMergedResult. */
        public Solver.Result tierMergedResult(int i) {
            return this.current == null ? null : this.current.tierMergedResult(i);
        }

        /** B230: did the ladder stop before tier i (an earlier tier already won for free)? */
        public boolean tierNotRun(int i) {
            return this.current != null && this.current.tierNotRun(i);
        }

        /** B230: is tier i the paused tier? */
        public boolean tierPaused(int i) {
            return this.current != null && this.current.tierPaused(i);
        }

        /** B230: nodes the tier spent; see PotionTieredSession.tierExplored. */
        public int tierExplored(int i) {
            return this.current == null ? 0 : this.current.tierExplored(i);
        }

        /** B230: the running tier holds a line with exactly its potion count. */
        public boolean tierHasExact(int i) {
            return this.current != null && this.current.tierHasExact(i);
        }

        /** B230: that exact-count line is a win. */
        public boolean tierExactWin(int i) {
            return this.current != null && this.current.tierExactWin(i);
        }

        /** B230: that exact-count line's net HP loss. */
        public int tierExactNet(int i) {
            return this.current == null ? 0 : this.current.tierExactNet(i);
        }

        public boolean tierConverged(int i) {
            return this.current != null && this.current.tierConverged(i);
        }

        public boolean tierSkipped(int i) {
            return this.current != null && this.current.tierSkipped(i);
        }

        public String tierText() {
            return this.current == null ? "" : this.current.tierText();
        }

        /** P9 (user m00711): why the ladder ended ("" while it still runs); see PotionTieredSession. */
        public String endWhy() {
            return this.current == null ? "" : this.current.endWhy();
        }

        public boolean canSkipTier() {
            return !this.finished && this.current != null && this.current.canSkipTier();
        }

        /** P9: jump the running tier; true means the ladder ran out and this job is over. */
        public boolean skipTier() {
            return this.skipTier(false);
        }

        /** m01680: same jump, but the ladder stays paused; see PotionTieredSession.skipTierHolding. */
        public boolean skipTier(boolean hold) {
            if (this.finished || this.current == null || !this.current.canSkipTier()) {
                return false;
            }
            // m00500: advance() forwards a pending stop to the running tier on every slice, so a skip
            // that left it set would stop the NEW tier on its first slice ("按下跳过就停了").
            this.stopRequested = false;
            if (hold ? this.current.skipTierHolding() : this.current.skipTier()) {
                // No tier left: the job finished with what the earlier tiers produced.
                this.finished = true;
            }
            // P9 (user m00711): the callers use this answer as "the whole job ended", so it has to
            // mean exactly that. It used to return true unconditionally, which made QuickSession
            // finish the job on EVERY 跳过 -- the next tier was built and then thrown away, and
            // finishQuick() cached the half line (B225: "跳过后显示已经算完").
            return this.finished;
        }

        /*
         * B179: the four profiles become one ladder. P7: the ladder repeats once per potion tier,
         * each tier on its own share of the budget and node cap, and the answers are merged on net HP.
         */
        public boolean advance(long l) {
            // B170 follow-up: a sliced advance is one continuous sandbox window; World install/uninstall
            // nested pushes stay balanced via ConsoleMute depth. The solver.log file is not filtered.
            sts1solver.mirror.SfxMute.beginSession();
            sts1solver.util.ConsoleMute.push();
            try {
                if (this.finished) {
                    return true;
                }
                if (this.current != null && this.current.paused()) {
                    // m00448: paused, not done -- resume() is the only way forward.
                    return false;
                }
                if (this.current == null) {
                    int[][] profiles = Solver.portfolioProfiles();
                    int[] ladder = new int[profiles.length];
                    for (int i = 0; i < profiles.length; i++) {
                        ladder[i] = profiles[i][0];
                    }
                    this.current = new PotionTieredSession(this.root, ladder, profiles[0][1],
                            this.budgetMs, this.maxNodes);
                    Log.info("portfolio ladder (B179): beams=" + java.util.Arrays.toString(ladder)
                            + " potionTiers=" + this.current.tiersForTest()
                            + " potionSlots=" + this.current.slotsForTest()
                            + " usablePotions=" + this.current.usablePotionsForTest()
                            + " cellMode=" + this.current.cellMode()
                            + " cells=" + this.current.cellsForTest()
                            + " nodes=" + this.maxNodes);
                }
                if (this.stopRequested) {
                    this.current.requestStop();
                }
                if (!this.current.advance(l)) {
                    return false;
                }
                this.finished = true;
                return true;
            } finally {
                sts1solver.mirror.SfxMute.endSession();
                sts1solver.util.ConsoleMute.pop();
            }
        }
    }
}
