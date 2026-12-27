package sts1solver.search;

import java.util.Collections;

/** Exercise the final portfolio merge without launching a game. */
public final class ObjectiveTest {
    private static Solver.Result line(boolean won, boolean escaped, int hp, int turn, boolean potion) {
        Action action = potion ? Action.potion(0, -1, "Heal", "BloodPotion") : Action.endTurn();
        Solver.Step last = new Solver.Step(action, "test", turn, hp, 0, 0, new int[0], new int[0], new String[0]);
        Solver.Result r = new Solver.Result(Collections.singletonList(last), won, Math.max(0, 30 - hp),
                turn, 0, 0, 0L, "test", 0, 0, Collections.<String>emptyList(), escaped,
                0, 0, 0, 0, 0, false);
        r.startHp = 30;
        r.netHpValue = 30 - hp;
        return r;
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        check(CombatObjective.compare(true, false, 70, 3, 20, false, false, 0, 0, 1) < 0,
                "Victory beats a partial line");
        check(CombatObjective.compare(true, true, -1, 0, 1, true, false, 4, 2, 4) > 0,
                "Even an erroneously flagged escape cannot win");
        check(CombatObjective.compare(true, false, -2, 3, 20, true, false, 0, 0, 1) < 0,
                "Healing can improve on a zero-loss win");
        check(CombatObjective.compare(true, false, 1, 3, 20, true, false, 2, 0, 1) < 0,
                "Saving one HP outweighs all potions and turns");
        check(CombatObjective.compare(true, false, 2, 1, 20, true, false, 2, 2, 1) < 0,
                "At equal HP fewer potions beats a faster line");
        check(CombatObjective.compare(true, false, 2, 1, 3, true, false, 2, 1, 2) > 0,
                "Earlier victory breaks a tie");
        check(CombatObjective.compare(true, false, -1, 1, 4, true, false, -1, 1, 4) == 0,
                "Equally good lines compare equal");
        Solver.Result heal = line(true, false, 31, 5, true);
        Solver.Result zero = line(true, false, 30, 1, false);
        Solver.Result escape = line(true, true, 35, 1, false);
        zero.postHeal = 20;
        check(!escape.win && !escape.completeVictory, "No escape may count as a victory");
        check(Solver.bestOf(new Solver.Result[]{escape, zero, heal}) == heal,
                "Portfolio must ignore post-combat HP and value actual in-combat healing");
        check(heal.endHp() == 31 && heal.hpLoss == 0 && heal.potionsUsed == 1,
                "Replay metrics must preserve healing");
        check(Solver.betterForTest(line(true, false, 31, 6, false), heal), "Potion tiebreak");
        check(Solver.betterForTest(line(true, false, 31, 4, true), heal), "Turn tiebreak");
        heal.planVerified = false;
        check(Solver.betterForTest(zero, heal), "Reject incomplete replays");
        check(!zero.provenOptimal && !PlanText.headline(zero).contains("已证明"), "No false proof");
        check(Solver.netHpLossForTest(4, 8, 10, 7) == 4, "No strategic credits");
        System.out.println("ObjectiveTest OK");
    }
}
