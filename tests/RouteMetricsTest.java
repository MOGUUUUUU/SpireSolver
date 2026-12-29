package sts1solver.search;

import java.util.Arrays;
import java.util.List;
import sts1solver.fast.TurnPlanner;
import sts1solver.ui.RouteMetrics;
import sts1solver.ui.RouteRow;

/** Deterministic route data, independent of the player's current combat and settings. */
public final class RouteMetricsTest {
    private static Solver.Step step(Action action, int turn, int hp, int energy, int block,
                                    int energyBefore) {
        action.turnBefore = turn;
        action.turnAfter = turn + (action.isEndTurn() ? 1 : 0);
        action.previewHp = hp;
        action.previewEnergy = energy;
        Solver.Step result = new Solver.Step(action, "", turn, hp, block, energy,
                new int[0], new int[0], new String[0]);
        result.energyBefore = energyBefore;
        return result;
    }

    public static void main(String[] args) {
        System.setProperty("user.home", new java.io.File("build", java.util.UUID.randomUUID().toString()).getAbsolutePath());
        Solver.Step potion = step(Action.potion(0, -1, "格挡药水", "Block Potion"), 5, 62, 2, 12, 2);
        Solver.Step card = step(Action.card(0, -1, 0, "防御"), 5, 62, 1, 17, 2);
        Solver.Step end = step(Action.endTurn(), 5, 60, 3, 0, 1);
        Solver.Step pass = step(Action.endTurn(), 6, 55, 4, 1, 3);
        Solver.Step heal = step(Action.card(1, -1, 0, "回复"), 8, 65, 2, 1, 4);
        List<Action> path = Arrays.asList(potion.action,card.action,end.action,pass.action,heal.action);
        Solver.Result r = new Solver.Result(Arrays.asList(potion,card,end,pass,heal), true,
                0, 8, 5, 1, 100, "test", 0, 0, java.util.Collections.<String>emptyList(),
                false, 0, 0, 0, 5, 0, false);
        r.startHp = 62;
        RouteMetrics budget = RouteMetrics.replay(r);
        assert RouteMetrics.replay(r,60).budget().contains("HP 变化 -2 / +3");
        assert !RouteMetrics.preview(path.subList(1,3),62,2).budget().contains("用药");
        assert budget.turns == 4 && budget.loss == -3 && budget.potions == 1;
        assert budget.budget().contains("HP 变化 0 / +3") && budget.budget().contains("用药 1 瓶（格挡药水）");
        assert budget.budget().equals(RouteMetrics.preview(path, 62, 0).budget());
        card.damageDealt=12;
        end.damageDealt=3;
        end.damagePrevented=17;
        end.damageThrough=2;
        card.energySpent=3;
        pass.passiveUsed=1;
        heal.fairyUsed=1;
        heal.postHeal=6;
        Solver.Result victory = new Solver.Result(r.plan, true, 0, 8, 5, 1, 100, "test", 0, 0,
                java.util.Collections.<String>emptyList(), false, 0, 0, 0, 5, 0, false);
        victory.startHp=62;
        RouteMetrics settled=RouteMetrics.replay(victory,60);
        assert settled.endHp==71 && settled.loss==-9 && victory.endHp()==65;
        assert settled.budget().contains("HP 变化 -2 / +9");
        assert RouteMetrics.replay(victory,71).budget().contains("HP 变化 +9 / +9");
        assert RouteMetrics.projected(new TurnPlanner.Estimate(11,0,1),51,"",18).endHp==58;
        heal.postHeal=0;
        RouteRow first = RouteMetrics.turn(r, 0);
        assert first.damageDealt==15 && first.damagePrevented==17 && first.damageThrough==2;
        assert first.energySpent==3 && first.potionsUsed==1;
        assert RouteMetrics.turn(r, 3).damageDealt==0 && RouteMetrics.turn(r, 3).damageThrough==0;
        assert RouteMetrics.turn(r, 3).potionsUsed==0;
        assert RouteMetrics.turn(r, 4).potionsUsed==1;
        assert first.health.equals("HP 62 → 60") && first.damaged;
        assert first.potionNames.equals("格挡药水") && first.head.contains("用药 格挡药水");
        assert first.resources.equals("能量 2 → 1");
        assert RouteMetrics.turn(r, 3).resources.equals("能量 3 → 3");
        assert RouteMetrics.turn(r, 4).health.equals("HP 55 → 65") && !RouteMetrics.turn(r, 4).damaged;
        for (int i : new int[]{0,3,4}) {
            RouteRow preview = RouteMetrics.previewTurn(path, i, path.get(i).turnBefore, 62, 2);
            assert !preview.head.contains("格挡 0");
            assert preview.damageDealt<0 && preview.energySpent<0;
            assert preview.damaged == RouteMetrics.turn(r, i).damaged;
            assert preview.stats.equals(RouteMetrics.turn(r, i).stats);
        }
        assert RouteMetrics.preview(path.subList(0,3), 62, 2).turns == 1;
        assert RouteMetrics.preview(path.subList(0,3), 62, 2).budget().contains("HP 变化 0 / -2");
        assert RouteMetrics.projected(null, 62, "") == null;
        String projection = RouteMetrics.projected(new TurnPlanner.Estimate(4,1,2), 62, "力量药水").budget();
        assert projection.startsWith("3 回合") && projection.contains("剩余 58 HP") && projection.contains("力量药水");
        assert !RouteMetrics.projected(new TurnPlanner.Estimate(4,0,2), 62, "力量药水").budget().contains("力量药水");
        String gains = RouteMetrics.projected(new TurnPlanner.Estimate(2,0,1,20,
                sts1solver.fast.VictoryOrder.HP_FIRST,70,0,5,0,0,
                Arrays.asList("贪婪之手","狂宴+ ×2","牧师的脸")), 62, "").budget();
        assert gains.contains("贪婪之手") && gains.contains("狂宴+ ×2") && gains.contains("牧师的脸")
                && !gains.contains("金币 +20");
        List<Action> drinks = Arrays.asList(Action.potion(1, 0, "火焰药水::大颚虫", "Fire Potion"),
                Action.potion(2, -1, "力量药水", "Strength Potion"), Action.potion(0, 1, "火焰药水::虱虫", "Fire Potion"));
        RouteMetrics mix = RouteMetrics.preview(drinks, 62, 0);
        assert mix.budget().contains("用药 3 瓶（火焰药水 ×2、力量药水）");
        assert RouteMetrics.previewTurn(drinks, 0, 1, 62, 2).potionNames.equals(mix.potionNames);
        assert RouteMetrics.worldlines(8437392,7200).equals("已遍历 8.44 m 世界线 · 1.17 m /s");
        assert RouteMetrics.worldlines(123110,1000).equals("已遍历 123.11 k 世界线 · 123.11 k /s");
        assert RouteMetrics.worldlines(0,0).equals("已遍历 0 世界线 · — /s");
        assert RouteMetrics.speed(123, 250).equals("492 节点/秒");
        assert RouteMetrics.speed(1, 0).equals("— 节点/秒");
        assert RouteMetrics.speed(7, .5).equals("14000 节点/秒");
        assert RouteMetrics.speed(3000000000L, 1000).equals("3000000000 节点/秒");
        System.out.println("RouteMetricsTest OK");
    }
}
