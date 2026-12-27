package sts1solver.ui;

import java.util.List;
import sts1solver.fast.TurnPlanner;
import sts1solver.search.Action;
import sts1solver.search.CombatObjective;
import sts1solver.search.PotionNames;
import sts1solver.search.PotionPolicy;
import sts1solver.search.Solver;

/** Use the route's own observations, never the live player's changing resources. */
public final class RouteMetrics {
    public final int turns, loss, potions, endHp;
    public final String potionNames;
    private final int expected;

    RouteMetrics(int turns, int loss, int potions, int endHp, int expected, String potionNames) {
        this.turns = turns;
        this.loss = loss;
        this.potions = potions;
        this.endHp = endHp;
        this.expected = expected;
        this.potionNames = potions > 0 ? potionNames : "";
    }

    public static RouteMetrics replay(Solver.Result result) {
        List<Solver.Step> steps = result.plan;
        int turns = steps.isEmpty() ? 0 : steps.get(steps.size()-1).turn - steps.get(0).turn + 1;
        int hp = result.endHp();
        int loss = result.startHp >= 0 && hp >= 0 ? result.startHp - hp : result.hpLoss;
        return new RouteMetrics(turns, loss, result.potionsUsed, hp, result.potionHpSpent,
                result.potionsUsed == 0 ? "" : PotionNames.replay(steps));
    }

    public static RouteMetrics projected(TurnPlanner.Estimate estimate, int startHp, String potionName) {
        if (estimate == null) return null;
        return new RouteMetrics(estimate.round + 1, estimate.loss, estimate.potions,
                startHp - estimate.loss, 0, potionName);
    }

    public static RouteMetrics preview(List<Action> path, int startHp, int loss) {
        int used = 0, expected = 0, turns = 1;
        PotionNames names = new PotionNames();
        for (int i = 0; i < path.size(); i++) {
            Action action = path.get(i);
            if (action.isPotion()) {
                names.add(action);
                used++;
                expected += PotionPolicy.cost(action);
            }
            // An end-turn kill doesn't imply another turn. Count gaps even
            // when a power automatically skipped an entire player turn.
            if (i + 1 < path.size()) {
                int next = path.get(i+1).turnBefore;
                if (action.turnBefore >= 0 && next >= 0) turns += Math.max(0, next - action.turnBefore);
                else if (action.isEndTurn()) turns++;
            }
        }
        int hp = path.get(path.size()-1).previewHp;
        if (hp >= 0 && startHp >= 0) loss = startHp - hp;
        else if (startHp >= 0 && loss >= 0) hp = startHp - loss;
        return new RouteMetrics(turns, loss, used, hp, expected, names.text());
    }

    public boolean improves(RouteMetrics prior) {
        return prior == null || CombatObjective.compare(true, false, loss, expected, potions, turns,
                true, false, prior.loss, prior.expected, prior.potions, prior.turns) < 0;
    }

    public String budget() {
        return budget(true);
    }

    String lossText() {
        return (loss < 0 ? "净回复 " + -loss : "扣血 " + loss) + " HP";
    }

    String budget(boolean showNames) {
        return turns + " 回合    ·    " + lossText() + "    ·    用药 " + potions + " 瓶"
                + (showNames && !potionNames.isEmpty() ? "（" + potionNames + "）" : "")
                + (endHp < 0 ? "" : "    ·    剩余 " + endHp + " HP");
    }

    public static String speed(long nodes, double millis) {
        return (millis <= 0 ? "—" : Long.toString(Math.round(nodes * 1000.0 / millis))) + " 节点/秒";
    }

    /** HP includes enemy settlement. Energy stops at End Turn, before the next refill. */
    public static RouteRow turn(Solver.Result result, int first) {
        List<Solver.Step> steps = result.plan;
        Solver.Step start = steps.get(first), last = start;
        PotionNames names = new PotionNames();
        for (int i=first; i < steps.size() && steps.get(i).turn == start.turn; i++) {
            last = steps.get(i);
            names.add(last.action);
        }
        int hp = first == 0 ? result.startHp : steps.get(first-1).hp;
        boolean ends = last.action.isEndTurn();
        return row(start.turn, names, hp, last.hp, start.energyBefore, ends ? last.energyBefore : last.energy);
    }

    public static RouteRow previewTurn(List<Action> path, int first, int turn,
                                       int hp, int energy) {
        if (first > 0) {
            Action prior = path.get(first-1);
            hp = prior.previewHp;
            energy = prior.previewEnergy;
        }
        PotionNames names = new PotionNames();
        int endHp = -1, endEnergy = energy;
        for (int i=first; i < path.size(); i++) {
            Action a = path.get(i);
            if (i > first && a.turnBefore >= 0 && a.turnBefore != turn) break;
            endHp = a.previewHp;
            names.add(a);
            if (a.isEndTurn()) break;
            endEnergy = a.previewEnergy;
            if (a.turnAfter > turn) break;
        }
        return row(turn, names, hp, endHp, energy, endEnergy);
    }

    private static RouteRow row(int turn, PotionNames names, int hp, int endHp,
                                int energy, int endEnergy) {
        return new RouteRow("第 " + turn + " 回合", delta("HP", hp, endHp),
                delta("能量", energy, endEnergy), endHp >= 0 && hp > endHp, names.text());
    }

    private static String delta(String label, int before, int after) {
        return after < 0 ? "" : label + " " + (before < 0 ? "" : before + " → ") + after;
    }
}
