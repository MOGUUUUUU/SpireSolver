package sts1solver.search;

/** A bounded search can report the best route seen, but cannot prove infeasibility. */
public final class PlanText {

    private PlanText() {
    }

    /**
     * Below this many expanded states a drained frontier is NOT a proof of death.
     *
     * <p>Measured live (A20 Gremlin Gang, Silent): a losing-looking position drains 279 states in
     * 1.4s, because the beam collapses to the few lines that still breathe. The player then won that
     * fight by hand, so saying "every line dies" at that size is not a fact about the game, it is a
     * fact about how little was searched. The honest wording has to carry that difference (bug #1 of
     * the four-gremlin report).
     */
    public static final int PROVEN_EXPANSIONS = 1500;

    /** Headline for a finished search. */
    public static String headline(Solver.Result r) {
        // B78 (user m21889): a line that did not replay is not a plan. The printed steps would be a
        // prefix of the searched line while `win` came from the full one -- that is how the panel
        // told the player to play a card the plan itself had already exhausted.
        if (!r.planVerified) {
            return replayedPartially(r.planFailedAt, r.planFailedOn, r.plan.size());
        }
        if (r.win) {
            StringBuilder w = new StringBuilder("可赢（");
            w.append(winBest(r.frontierExhausted, r.promoted, r.deferred));
            w.append(PlanText.costText(Solver.netOf(r), r.potionsUsed, r.potionHpSpent));
            if (r.curses > 0) w.append("，诅咒 +").append(r.curses);
            if (r.goldDelta != 0) w.append("，金币 ").append(r.goldDelta > 0 ? "+" : "").append(r.goldDelta);
            if (r.potionsUsed > 0) w.append(" · ").append(PotionNames.replay(r.plan));
            w.append("）");
            // The "N candidates are still open" tail only belongs on a search that stopped on a
            // LIMIT. A search that converged has nothing waiting: the beam frontier ran dry, and
            // the A3 parking lot is a bounded promotion queue, not work the next pass would pick up
            // (user m19708: the panel showed hundreds of "可再算" candidates on a finished search).
            // B180 (user m24185, option C): the tail names WHICH limit stopped the search, and when
            // the parking lot is not being replayed it says how many lines are sitting there.
            String note = candidateNote(r.cutShort, openCandidates(r), r.reason, r.deferred, r.promoted);
            if (note.length() > 0) {
                w.append(note);
            }
            String parked = parkedNote(r.frontierExhausted, r.promoted, r.deferred, r.deferredWhy);
            if (parked.length() > 0) {
                w.append(parked);
            }
            return w.toString();
        }
        // P2-11b: the whole job searched more than this one pass did, and the panel shows that
        // total. Quoting only the last pass would read as a contradiction (panel: 20602, text: 256).
        return headline(r.win, r.escaped, r.reason, r.splitStates, r.plan.size(),
                r.deepestRoute, r.layersRun, r.maxLayers, r.expansions, r.totalExpansions);
    }

    /** Show the actual loss and number of bottles, without the SMART price. */
    public static String costText(int hpLoss, int potionsUsed, int potionHpSpent) {
        StringBuilder w = new StringBuilder(hpLoss > 0 ? "净掉血 " + hpLoss : "净掉血 0");
        if (potionsUsed > 0) w.append("，用药 ").append(potionsUsed).append(" 瓶");
        return w.toString();
    }

    /**
     * Candidates the search has not opened yet -- and only when it stopped on a limit.
     *
     * <p>A converged search has no such thing: the live frontier ran dry, so {@code frontierLeft}
     * is 0 anyway, and the A3 parking lot is beam overflow that only a bounded number of promotions
     * ever re-runs. Counting it as "still to be computed" (the old behaviour) told the player there
     * were hundreds of branches one second away from being explored when in fact nothing would look
     * at them again.
     */
    /**
     * B78: what the panel says instead of a win when the line could not be replayed.
     *
     * <p>Kept separate from {@link #headline(Solver.Result)} so a gate can assert the wording
     * without building a whole search result.
     */
    public static String replayedPartially(int failedAt, String failedOn, int stepsKept) {
        StringBuilder sb = new StringBuilder("这条线重放不通过（第 ");
        sb.append(failedAt + 1).append(" 步");
        if (failedOn != null && !failedOn.isEmpty()) {
            sb.append("：").append(failedOn);
        }
        sb.append("），只给前 ").append(stepsKept).append(" 步；不算可赢，可以再算一次");
        return sb.toString();
    }

    public static int openCandidates(Solver.Result r) {
        return r.cutShort ? r.frontierLeft : 0;
    }

    /**
     * B72: what "best" means for a winning line, given what the search did with its parked
     * candidates. A dry frontier with a non-empty parking lot that was never replayed is NOT
     * "已搜完可用路线" -- the lines the beam dropped are still unlooked-at.
     */
    public static String winBest(boolean frontierExhausted, int promoted, int deferred) {
        return "本次搜索最佳，";
    }

    /**
     * B72: the tail that has to appear when the beam dropped lines and the leftover budget never
     * re-ran any of them. Empty when there is nothing parked or something was replayed.
     */
    public static String parkedNote(boolean frontierExhausted, int promoted, int deferred) {
        return parkedNote(frontierExhausted, promoted, deferred, null);
    }

    /**
     * B103 (user m03616): the same tail, saying WHY nothing was replayed.
     *
     * <p>"可以再算" was the only advice the panel gave while 2000 parked lines sat unreplayed; for
     * the shared parked-pass ceiling or the layer cap that advice is wrong (computing again hits the
     * same wall unless the cap moves), and for a failed rebuild it is not advice at all -- it is a
     * fidelity gap the player cannot fix by pressing the button again.
     */
    public static String parkedNote(boolean frontierExhausted, int promoted, int deferred, String why) {
        if (!frontierExhausted || promoted > 0 || deferred <= 0) {
            return "";
        }
        String tail = why == null || why.isEmpty() ? "可以再算" : why;
        return " 还有 " + deferred + " 条被挤掉的线没回放（" + tail + "）";
    }

    /**
     * The "N candidates are still open" tail, or "" when the search converged. Pure so a gate can
     * assert each case without building a whole {@link Solver.Result}.
     */
    public static String candidateNote(boolean cutShort, int open) {
        if (!cutShort || open <= 0) {
            return "";
        }
        return " 还有 " + open + " 条没展开（受层数/预算限制，可以再算）";
    }

    /**
     * B180 (user m24185, option C): the same tail, naming the limit that actually stopped the
     * search. Before this the panel said "受层数/预算限制" for every stop, so a player who had set
     * no time limit read it as the search still working through candidates (the 169 open positions
     * were a per-rung node budget, { user m24116 }). When the parking lot is not being replayed the
     * tail also states how many lines are parked, so the "can compute again" advice is honest about
     * what a second run would pick up.
     */
    public static String candidateNote(boolean cutShort, int open, String reason, int deferred, int promoted) {
        if (!cutShort || open <= 0) {
            return "";
        }
        boolean redo = reason == null || reason.isEmpty()
                || "nodes".equals(reason) || "time".equals(reason) || "stopped".equals(reason);
        StringBuilder w = new StringBuilder();
        w.append(" 还有 ").append(open).append(" 条没展开（").append(limitText(reason));
        w.append(redo ? "，可以再算）" : "）");
        if (deferred > 0 && promoted > 0) {
            w.append("；另有 ").append(deferred).append(" 条被挤掉的线停着（本档回放 ")
                    .append(promoted).append(" 条）");
        }
        return w.toString();
    }

    /** B180: the search's stop reason in words the panel can print. */
    public static String limitText(String reason) {
        if (reason == null || reason.isEmpty()) {
            return "受层数/预算限制";
        }
        if ("nodes".equals(reason)) {
            return "节点预算用完";
        }
        if ("time".equals(reason)) {
            return "时间预算用完";
        }
        if ("layers".equals(reason)) {
            return "到层数上限";
        }
        if ("stopped".equals(reason)) {
            return "手动停止";
        }
        return "受层数/预算限制";
    }

    /**
     * Same text from raw fields, so a gate can assert each case.
     *
     * @param splits    how many split points the search walked through (Slime Boss and friends)
     * @param steps     length of the plan that is shown (deepest surviving line when {@code deepest})
     * @param expansions how many states the search expanded; below {@link #PROVEN_EXPANSIONS} a
     *                   drained frontier is reported as "not found", never as "all lines die"
     */
    public static String headline(boolean win, boolean escaped, String reason, int splits,
                                  int steps, boolean deepest, int layersRun, int maxLayers) {
        return headline(win, escaped, reason, splits, steps, deepest, layersRun, maxLayers,
                Integer.MAX_VALUE);
    }

    /** Same text with the search size, which decides how strongly a dead end may be worded. */
    public static String headline(boolean win, boolean escaped, String reason, int splits,
                                  int steps, boolean deepest, int layersRun, int maxLayers,
                                  int expansions) {
        return headline(win, escaped, reason, splits, steps, deepest, layersRun, maxLayers,
                expansions, expansions);
    }

    /**
     * Same text, with both the pass that produced the line and the whole job. The verdict still
     * keys off the pass alone (a portfolio's four beams are not a proof of anything on their own),
     * but the number the player reads is not allowed to be smaller than the panel's without saying
     * so.
     */
    public static String headline(boolean win, boolean escaped, String reason, int splits,
                                  int steps, boolean deepest, int layersRun, int maxLayers,
                                  int expansions, int totalExpansions) {
        if (win) {
            return "可赢";
        }
        if (escaped) {
            return "找到逃跑路线（烟雾弹），未找到胜线";
        }
        boolean drained = "no-live-branches".equals(reason);
        boolean exhausted = drained && expansions >= PROVEN_EXPANSIONS;
        boolean thin = drained && expansions < PROVEN_EXPANSIONS;
        StringBuilder b = new StringBuilder("未找到胜线");
        if (exhausted && splits > 0) {
            b.append("（已搜索 ").append(splits).append(" 条分叉）");
        }
        if (thin) {
            // P2-11b: name both scales. The pass figure decides how strongly this may be worded
            // (R10 推论 3), the job figure explains the number the panel was showing.
            b.append("（本档只搜了 ").append(expansions).append(" 条分叉");
            if (totalExpansions > expansions && totalExpansions < Integer.MAX_VALUE) {
                b.append("，整次搜索共 ").append(totalExpansions).append(" 条");
            }
            b.append("，可增加预算重试）");
        }
        if (deepest) {
            b.append(" · 生存路线 ").append(steps).append(" 步");
            if (maxLayers > 0 && layersRun >= maxLayers) {
                // B43 (Hexaghost): the deepest line ended at the layer cap, not at the end of the
                // fight -- say so, or the player reads "32 steps" as "the fight is decided".
                b.append("（到深度上限，未模拟到战斗结束；可再算）");
            }
        } else if (exhausted) {
            b.append(" · 本次搜索已结束");
        } else if (!thin && maxLayers > 0 && layersRun >= maxLayers) {
            b.append("（到深度上限，未模拟到战斗结束）");
        }
        return b.toString();
    }
}
