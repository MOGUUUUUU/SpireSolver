package sts1solver.search;

import java.util.Collections;
import sts1solver.fast.VictoryOrder;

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
        // No settings file should influence a synthetic bottle.
        System.setProperty("user.home", new java.io.File("build", java.util.UUID.randomUUID().toString()).getAbsolutePath());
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
        check(CombatObjective.compare(true, false, 2, 1, 3, true, false, 2, 1, 2) == 0,
                "Turn count does not break a reward tie");
        check(CombatObjective.compare(true, false, -1, 1, 4, true, false, -1, 1, 4) == 0,
                "Equally good lines compare equal");
        Solver.Result heal = line(true, false, 31, 5, true);
        Solver.Result zero = line(true, false, 30, 1, false);
        Solver.Result escape = line(true, true, 35, 1, false);
        Solver.Result stacked=line(true,false,25,5,false);
        stacked.growthHp=2+3;
        check(Solver.betterForTest(stacked,zero) && !Solver.betterForTest(zero,stacked),"Inclusive stacked budget");
        check(sts1solver.ui.RouteMetrics.replay(stacked).improves(sts1solver.ui.RouteMetrics.replay(zero)) &&
                sts1solver.ui.RouteMetrics.replay(stacked).loss==5,"Preview keeps actual loss");
        stacked.growthHp=4;
        check(!Solver.betterForTest(stacked,zero),"One HP outside the budget");
        Solver.Result doubleFatal=line(true,false,24,2,false);
        doubleFatal.growthHp=6;
        check(Solver.betterForTest(doubleFatal,zero),"Two upgraded triggers cover six HP");
        check(!Solver.betterForTest(doubleFatal,line(true,false,31,1,false)),"Seven HP exceeds six");
        Solver.Result gold = line(true, false, 30, 5, false);
        gold.goldDelta = 30;
        check(Solver.betterForTest(gold, zero), "Gold beats faster lethal on equal HP");
        check(sts1solver.ui.RouteMetrics.replay(gold).budget().contains("金币 +30"), "Show gold on replay");
        Solver.Result thief = line(true, false, 28, 1, false);
        thief.goldDelta = 55;
        check(Solver.betterForTest(gold, thief), "Keep HP by default");
        thief.order = gold.order = sts1solver.fast.VictoryOrder.GOLD_FIRST;
        check(Solver.betterForTest(thief, gold) && !Solver.betterForTest(gold, thief),
                "Keep more gold during refinement");
        check(sts1solver.ui.RouteMetrics.replay(thief).improves(sts1solver.ui.RouteMetrics.replay(gold)),
                "The panel uses the verified order");
        Solver.Result bone = line(true, false, 19, 2, false);
        bone.postHeal=18;
        zero.postHeal=6;
        check(Solver.betterForTest(bone,zero) && Solver.netValueOf(bone)==-7,
                "A half-health trigger can finish above a no-damage route");
        check(sts1solver.ui.RouteMetrics.replay(bone).improves(sts1solver.ui.RouteMetrics.replay(zero)),
                "The preview and the solver agree about victory healing");
        check(bone.endHp()==19 && Solver.netValueOf(zero)==-6,"Replay HP stays pre-reward");
        zero.postHeal=0;
        check(!escape.win && !escape.completeVictory, "No escape may count as a victory");
        check(heal.potionHpSpent == 9 && Solver.bestOf(new Solver.Result[]{escape, zero, heal}) == zero,
                "A one-HP gain does not justify a standard bottle");
        Solver.Result tie = line(true, false, 39, 1, true);
        Solver.Result drink = line(true, false, 40, 5, true);
        check(Solver.bestOf(new Solver.Result[]{tie, zero}) == zero,
                "Keep a bottle when healing equals the expectation");
        check(Solver.bestOf(new Solver.Result[]{escape, zero, drink}) == drink,
                "Count in-combat healing above the expectation");
        check(CombatObjective.compare(true, false, 0, 14, 2, 1, true, false, 5, 9, 1, 2) > 0,
                "Two drinks saving exactly the extra cost lose to one drink");
        check(CombatObjective.compare(true, false, 0, 14, 2, 1, true, false, 6, 9, 1, 2) < 0,
                "Strictly exceeding the extra bottle cost is worthwhile");
        check(CombatObjective.compare(true, false, 0, 18, 1, 1, true, false, 1, 9, 1, 2) > 0,
                "Two bottles may have different expectations");
        check(CombatObjective.compare(true, false, 5, 99, 1, 1, false, false, 0, 0, 0, 2) < 0,
                "Winning has priority regardless of estimated price");
        VictoryOrder smart=VictoryOrder.HP_FIRST;
        check(smart.compare(7,0,0,0,5, 0,9,1,0,5)<0, "A 9 HP bottle is worth keeping for 7 HP");
        check(!smart.improvesWin(24,0,0,0, 15,9,1,0), "Do not trade a verified 29 HP for 20 HP");
        check(!smart.improvesWin(43,0,0,0, 39,18,1,0), "Do not lose 4 HP to keep the Tail");
        check(!smart.improvesWin(1,9,1,0, 10,0,0,0), "Keep a bottle at break-even");
        check(smart.improvesWin(0,9,1,0, 10,0,0,0), "Spend a bottle for a net gain");
        check(smart.improvesWin(10,0,0,0, 10,9,1,0), "Save a bottle at equal settlement HP");
        check(!VictoryOrder.GOLD_FIRST.improvesWin(0,0,0,0, 10,0,0,1), "Keep the selected gold priority");
        Solver.Result opening=line(true,false,10,2,false);
        check(!Solver.improvesPublished(smart,14,9,1,0,0,0,false,opening),
                "Ordinary SMART threshold still applies");
        check(Solver.improvesPublished(smart,14,9,1,0,0,0,true,opening),
                "A provisional 10 HP opening cannot suppress the guide's protected 16 HP win");
        check(!Solver.improvesPublished(smart,20,9,1,0,0,0,true,opening),
                "Price conflict alone never justifies spending a bottle");
        check(!Solver.improvesPublished(VictoryOrder.GOLD_FIRST,14,9,1,-1,0,0,true,opening),
                "Publication honours gold priority");
        opening.curses=1;
        opening.growthHp=-5;
        check(Solver.improvesPublished(smart,25,0,0,0,0,0,false,opening),
                "Exactly five HP can prevent a curse");
        check(!Solver.improvesPublished(smart,26,0,0,0,0,0,false,opening),
                "Six HP exceeds the curse budget");
        check(heal.endHp() == 31 && heal.hpLoss == 0 && heal.potionsUsed == 1,
                "Replay metrics must preserve healing");
        check(Solver.betterForTest(line(true, false, 31, 6, false), heal), "Potion tiebreak");
        Solver.Result faster=line(true, false, 31, 4, true);
        check(!Solver.betterForTest(faster,heal) && !Solver.betterForTest(heal,faster),
                "Equally rewarding routes keep the incumbent regardless of turn count");
        heal.planVerified = false;
        check(Solver.betterForTest(zero, heal), "Reject incomplete replays");
        check(!zero.provenOptimal && !PlanText.headline(zero).contains("已证明"), "No false proof");
        check(Solver.netHpLossForTest(4, 8, 2, 7) == 2, "Only actual victory healing reduces HP loss");
        System.out.println("ObjectiveTest OK");
    }
}
