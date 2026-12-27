package sts1solver.ui;

import java.util.List;
import sts1solver.fast.TurnPlanner;
import sts1solver.search.Action;
import sts1solver.fast.VictoryOrder;
import sts1solver.search.PotionNames;
import sts1solver.search.PotionPolicy;
import sts1solver.search.Solver;

/** Use the route's own observations, never the live player's changing resources. */
public final class RouteMetrics {
    public final int turns, loss, potions, endHp;
    public final String potionNames;
    private final int expected;
    private int currentDelta;
    private int goldDelta;
    private VictoryOrder order=VictoryOrder.HP_FIRST;
    private boolean passive;

    RouteMetrics(int turns, int loss, int potions, int endHp, int expected, String potionNames) {
        this.turns = turns;
        this.loss = loss;
        this.potions = potions;
        this.endHp = endHp;
        this.expected = expected;
        this.potionNames = potions > 0 ? potionNames : "";
    }

    public static RouteMetrics replay(Solver.Result result) {
        return replay(result, result.startHp);
    }

    public static RouteMetrics replay(Solver.Result result,int liveHp) {
        List<Solver.Step> steps=result.plan;
        int turns=steps.isEmpty()?0:steps.get(steps.size()-1).turn-steps.get(0).turn+1;
        int hp=result.endHp();
        int loss=result.startHp>=0 && hp>=0?result.startHp-hp:result.hpLoss;
        int healing=result.win && !result.escaped && hp>0 ? result.postHeal : 0;
        RouteMetrics metrics=new RouteMetrics(turns, loss-healing, result.potionsUsed, hp+healing, result.potionHpSpent,
                result.potionsUsed == 0 ? "" : PotionNames.replay(steps));
        if(result.startHp>=0 && liveHp>=0) metrics.currentDelta=liveHp-result.startHp;
        metrics.goldDelta=result.goldDelta;
        metrics.order=result.order;
        for(Solver.Step step:steps) if(step.passiveUsed>0) { metrics.passive=true; break; }
        return metrics;
    }

    public static RouteMetrics projected(TurnPlanner.Estimate estimate, int startHp, String potionName) {
        return projected(estimate,startHp,potionName,0);
    }

    public static RouteMetrics projected(TurnPlanner.Estimate estimate, int startHp, String potionName, int healing) {
        if (estimate == null) return null;
        RouteMetrics metrics=new RouteMetrics(estimate.round + 1, estimate.loss-healing, estimate.potions,
                startHp - estimate.loss + healing, 0, potionName);
        metrics.goldDelta=estimate.goldDelta;
        metrics.order=estimate.order;
        return metrics;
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
        return prior == null || order.compare(loss, expected, potions, goldDelta, turns,
                prior.loss, prior.expected, prior.potions, prior.goldDelta, prior.turns) < 0;
    }

    public String budget() {
        return budget(true);
    }

    String lossText() {
        return "HP 变化 "+signed(currentDelta)+" / "+signed(-loss);
    }

    private static String signed(int n) { return n>0?"+"+n:Integer.toString(n); }

    /** Each line includes all decisions so far in this turn, including enemy settlement. */
    static String[] progress(Solver.Result result) {
        String[] lines=new String[result.plan.size()];
        int turn=-1, damage=0, prevented=0, used=0, hp=result.startHp;
        for(int i=0;i<lines.length;i++) {
            Solver.Step step=result.plan.get(i);
            if(i==0 || step.turn!=turn) {
                turn=step.turn;
                if(i>0) hp=result.plan.get(i-1).hp;
                damage=prevented=used=0;
            }
            damage+=step.damageDealt;
            prevented+=step.damagePrevented;
            used+=step.passiveUsed+(step.action.isPotion()?1:0);
            lines[i]="伤害 "+damage+"  减免 "+prevented+"  HP "+(hp<0?"—":signed(step.hp-hp))+"  药 "+used;
        }
        return lines;
    }

    String budget(boolean showNames) {
        return turns + " 回合    ·    " + lossText() + (goldDelta==0?"":"    ·    金币 "+signed(goldDelta))
                + (potions==0?"":"    ·    用药 " + potions + (passive?" 次":" 瓶"))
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
            names.addStep(last);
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
