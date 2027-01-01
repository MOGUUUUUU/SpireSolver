package sts1solver.search;

import java.util.Collections;
import sts1solver.fast.VictoryOrder;
import sts1solver.fast.vanilla.BattlePlanner;
import sts1solver.fast.vanilla.EnemyCatalog;
import sts1solver.fast.vanilla.GrowthPolicy;
import sts1solver.fast.vanilla.State;
import sts1solver.fast.vanilla.Unit;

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

    private static Solver.Result beltWin(int hp,Action... actions) throws Exception {
        java.util.List<Solver.Step> plan=new java.util.ArrayList<>();
        for(Action a:actions) plan.add(new Solver.Step(a,"test",1,hp,0,0,new int[0],new int[0],new String[0]));
        java.lang.reflect.Field victory=Solver.Step.class.getDeclaredField("victory");
        victory.setAccessible(true);
        victory.setBoolean(plan.get(plan.size()-1),true);
        Solver.Result r=new Solver.Result(plan,true,44-hp,1,0,0,0L,"vanilla",0,0,
                Collections.<String>emptyList(),false,0,0,0,0,0,false);
        r.startHp=44;
        r.lineFinished=true;
        return r;
    }

    private static void beltEdits() throws Exception {
        Action chaos=Action.potion(0,-1,"精炼混沌","DistilledChaos");
        Action fear=Action.potion(1,0,"恐惧药水","FearPotion");
        PotionWins wins=new PotionWins();
        java.util.Set<String> required=new java.util.LinkedHashSet<>();
        Solver.Result both=beltWin(44,chaos,fear);
        Solver.Result one=beltWin(39,fear);
        wins.remember(both);
        wins.remember(one);
        check(Solver.better(one,both) && !Solver.better(both,one),
                "An initial multi-drink win must not lock in raw HP");
        Solver.Result saved=wins.best(required);
        check(saved.endHp()==39 && saved.potionHpSpent==9 && both.potionHpSpent==23,
                "Five HP cannot justify Distilled Chaos on top of Fear");
        check(!Solver.improvesPublished(saved.order,0,23,2,0,0,0,true,saved),
                "A fresh guide cannot bypass the carried route's price threshold");
        PotionPolicy.setMode(0,chaos.cardId,PotionPolicy.Mode.DISABLED);
        PotionPolicy.setMode(1,fear.cardId,PotionPolicy.Mode.DISABLED);
        check(wins.best(required)==null,"Never carry a disabled drink");
        wins.remember(beltWin(29,Action.endTurn()));
        PotionPolicy.setMode(1,fear.cardId,PotionPolicy.Mode.SMART);
        check(wins.best(required).endHp()==39,"Spend Fear for ten HP");
        wins.remember(beltWin(30,Action.endTurn()));
        check(wins.best(required).endHp()==30,"Save Fear for nine HP");
        PotionPolicy.setMode(0,chaos.cardId,PotionPolicy.Mode.FORCE);
        PotionPolicy.require(required,0,chaos.cardId,PotionPolicy.Mode.FORCE);
        Solver.Result forced=wins.best(required);
        check(forced.endHp()==44 && forced.potionHpSpent==9 && both.potionHpSpent==23,
                "Force the exact slot and reprice without modifying the old result");
        PotionPolicy.setMode(0,chaos.cardId,PotionPolicy.Mode.SMART);
        required.clear();
        PotionPolicy.setExpectedHp(0,chaos.cardId,4);
        check(wins.best(required).endHp()==44,"Spend both after lowering the expectation");
    }

    private static void retainedTie() throws Exception {
        State s=new State();
        s.player.hp=s.player.maxHp=44;
        Unit u=new Unit(1);
        u.id=u.species="Cultist";
        u.enemy=new int[]{EnemyCatalog.CULTIST,100};
        u.attack=100;
        u.intent="ATTACK";
        u.nextMove=1;
        u.moves.add(1);
        s.enemies=new Unit[]{u};
        s.hand.add(s.create("Strike_R",false));
        s.hand.add(s.create("LessonLearned",false));
        s.vars.put("card.lessons",1);
        s.growth=s.growth.with(GrowthPolicy.Source.LESSON.key(false),0);
        BattlePlanner planner=new BattlePlanner(s).searchToLimit();
        planner.advanceTo(2);
        Solver.Result old=beltWin(44,Action.endTurn());
        old.verifiedRoute=planner.best();
        check(old.verifiedRoute!=null && old.verifiedRoute.moves.get(0).slot==0,"Initial strike");
        planner.advanceTo(10000);
        Solver.Result learned=beltWin(44,Action.endTurn());
        learned.verifiedRoute=planner.best();
        check(learned.verifiedRoute.growthHp==0 && learned.verifiedRoute.moves.get(0).slot==1,
                "Keep a permanent upgrade even at zero assigned price");
        check(Solver.improvesPublished(old.order,0,0,0,0,0,0,false,old,learned.verifiedRoute),
                "Offer the improved line for replay");
        old.planVerified=learned.planVerified=true;
        check(Solver.better(learned,old) && !Solver.better(old,learned),"Preserve the replayed upgrade");
    }

    public static void main(String[] args) throws Exception {
        // No settings file should influence a synthetic bottle.
        System.setProperty("user.home", new java.io.File("build", java.util.UUID.randomUUID().toString()).getAbsolutePath());
        beltEdits();
        retainedTie();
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
