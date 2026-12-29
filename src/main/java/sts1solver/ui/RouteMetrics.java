package sts1solver.ui;

import java.util.Collections;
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
    private int goldDelta, growthHp;
    int curses;
    private List<String> gains=Collections.emptyList();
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
        metrics.curses=result.curses;
        metrics.growthHp=result.growthHp;
        metrics.gains=result.gains==null || result.gains.isEmpty()?Collections.<String>emptyList():result.gains;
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
                startHp - estimate.loss + healing, estimate.price, potionName);
        metrics.curses=estimate.curses;
        metrics.growthHp=estimate.growthHp;
        metrics.goldDelta=estimate.goldDelta;
        metrics.gains=estimate.gains==null || estimate.gains.isEmpty()?Collections.<String>emptyList():estimate.gains;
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
        return prior==null || order.compare(loss, expected, potions, goldDelta, turns, growthHp, curses,
                prior.loss, prior.expected, prior.potions, prior.goldDelta, prior.turns, prior.growthHp, prior.curses) < 0;
    }

    public String budget() {
        return budget(true);
    }

    int goldDelta() { return goldDelta; }
    List<String> gains() { return gains; }
    boolean hasGoldCardGain() {
        for(String label:gains)
            if(label.startsWith("贪婪之手") || label.startsWith("许愿")) return true;
        return false;
    }
    boolean hasPassiveUse() { return passive; }

    String lossText() {
        return "HP 变化 "+signed(currentDelta)+" / "+signed(-loss);
    }

    private static String signed(int n) { return n>0?"+"+n:Integer.toString(n); }

    String budget(boolean showNames) {
        StringBuilder out=new StringBuilder();
        out.append(turns).append(" 回合    ·    ").append(lossText());
        if(curses>0) out.append("    ·    诅咒 +").append(curses);
        if(potions>0) {
            out.append("    ·    用药 ").append(potions).append(passive?" 次":" 瓶");
            if(showNames && !potionNames.isEmpty()) out.append("（").append(potionNames).append("）");
        }
        if(endHp>=0) out.append("    ·    剩余 ").append(endHp).append(" HP");
        if(goldDelta<0 || (goldDelta>0 && !hasGoldCardGain()))
            out.append("    ·    金币 ").append(signed(goldDelta));
        for(String label:gains) out.append("    ·    ").append(label);
        return out.toString();
    }

    private static String compact(double value) {
        if(value < 1000) return Long.toString(Math.round(value));
        boolean millions=value>=1000000;
        return String.format(java.util.Locale.ROOT,"%,.2f",value/(millions?1000000:1000))+(millions?" m":" k");
    }

    public static String worldlines(long nodes, double millis) {
        return "已遍历 "+compact(nodes)+" 世界线 · "+(millis>0?compact(nodes*1000.0/millis):"—")+" /s";
    }

    public static String speed(long nodes, double millis) {
        return (millis <= 0 ? "—" : Long.toString(Math.round(nodes * 1000.0 / millis))) + " 节点/秒";
    }

    /** HP includes enemy settlement. Energy stops at End Turn, before the next refill. */
    public static RouteRow turn(Solver.Result result, int first) {
        List<Solver.Step> steps = result.plan;
        Solver.Step start = steps.get(first), last = start;
        PotionNames names = new PotionNames();
        int damage=0, prevented=0, through=0, spent=0, used=0;
        for (int i=first; i < steps.size() && steps.get(i).turn == start.turn; i++) {
            last = steps.get(i);
            names.addStep(last);
            damage+=last.damageDealt;
            prevented+=last.damagePrevented;
            through+=last.damageThrough;
            spent+=last.energySpent;
            used+=last.fairyUsed+(last.action.isPotion()?1:0);
        }
        int hp = first == 0 ? result.startHp : steps.get(first-1).hp;
        boolean ends = last.action.isEndTurn();
        return row(start.turn, names, hp, last.hp, start.energyBefore, ends ? last.energyBefore : last.energy,
                damage, prevented, through, spent, used);
    }

    public static RouteRow previewTurn(List<Action> path, int first, int turn,
                                       int hp, int energy) {
        if (first > 0) {
            Action prior = path.get(first-1);
            hp = prior.previewHp;
            energy = prior.previewEnergy;
        }
        PotionNames names = new PotionNames();
        int endHp = -1, endEnergy = energy, used = 0;
        for (int i=first; i < path.size(); i++) {
            Action a = path.get(i);
            if (i > first && a.turnBefore >= 0 && a.turnBefore != turn) break;
            endHp = a.previewHp;
            names.add(a);
            if(a.isPotion()) used++;
            if (a.isEndTurn()) break;
            endEnergy = a.previewEnergy;
            if (a.turnAfter > turn) break;
        }
        return row(turn, names, hp, endHp, energy, endEnergy, -1, 0, 0, -1, used);
    }

    private static RouteRow row(int turn, PotionNames names, int hp, int endHp,
                                int energy, int endEnergy, int damage, int prevented, int through, int spent, int used) {
        return new RouteRow("第 " + turn + " 回合", delta("HP", hp, endHp),
                delta("能量", energy, endEnergy), endHp >= 0 && hp > endHp, names.text(),
                damage, prevented, through, spent, used);
    }

    private static String delta(String label, int before, int after) {
        return after < 0 ? "" : label + " " + (before < 0 ? "" : before + " → ") + after;
    }
}
