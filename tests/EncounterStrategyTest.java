package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.EnemyCatalog.*;
import static sts1solver.fast.vanilla.EncounterStrategy.Tactic.*;

/** Check preferences, not just whether the planner can kill a dummy. */
public final class EncounterStrategyTest {
    private static Unit enemy(int kind) {
        Unit u=new Unit(80);
        u.species=species(kind);
        u.id=id(kind);
        return u;
    }

    private static State room(int... kinds) {
        State s=new State();
        s.player.hp=s.player.maxHp=50;
        s.enemies=new Unit[kinds.length];
        for(int i=0;i<kinds.length;i++) s.enemies[i]=enemy(kinds[i]);
        return s;
    }

    private static long bonus(State s) {
        return new EncounterStrategy(s).enemyBonus(s,true,0,0,5);
    }

    private static void coverage() {
        for(int k=1;k<=COUNT;k++) {
            if(k==APOLOGY_SLIME) continue;
            State s=room(k);
            assert EncounterStrategy.tactic(k)!=STANDARD && new EncounterStrategy(s).enabled : species(k);
            State before=s.copy();
            bonus(s);
            assert s.same(before);
        }
        assert EncounterStrategy.tactic(UNKNOWN)==STANDARD;
        assert EncounterStrategy.tactic(TRANSIENT)==ENDURE;
        assert EncounterStrategy.tactic(TIME_EATER)==GUARD;
        assert EncounterStrategy.tactic(SLIME_BOSS)==SPLIT;
        assert EncounterStrategy.tactic(LAGAVULIN)==PREPARE;
        assert EncounterStrategy.tactic(GREMLIN_NOB)==RACE;
    }

    private static void enemies() {
        State s=room(SLAVER_BLUE,TASKMASTER,SLAVER_RED);
        s.enemy(2).hp-=20;
        long red=bonus(s);
        s.enemy(2).hp+=20;
        s.enemy(0).hp-=20;
        assert red>bonus(s);
        // The same starting room may now contain freshly summoned enemies.
        EncounterStrategy plan=new EncounterStrategy(s);
        s.enemies=new Unit[]{enemy(TIME_EATER)};
        s.enemy(0).set("Time Warp",11);
        long tight=plan.enemyBonus(s,true,0,0,5);
        s.enemy(0).set("Time Warp",2);
        assert tight<plan.enemyBonus(s,true,0,0,5);
        s=room(CORRUPT_HEART);
        s.enemy(0).set("BeatOfDeath",2);
        long exposed=bonus(s);
        s.player.block=6;
        assert bonus(s)>exposed;
        s=room(BOOK_OF_STABBING);
        s.enemy(0).set("Strength",-2);
        long single=bonus(s);
        s.enemy(0).hits=4;
        assert bonus(s)>single;
        s=room(TRANSIENT);
        long before=bonus(s);
        s.enemy(0).hp-=30;
        assert bonus(s)+5*30==before;
        s=room(SLIME_BOSS);
        s.enemy(0).nextMove=3;
        s.enemy(0).hp=39;
        long split=bonus(s);
        s.enemy(0).hp=12;
        assert bonus(s)>split;
    }

    private static void decks() {
        State s=room(SENTRY,SENTRY,SENTRY);
        s.draw.add(s.create("Dark Embrace",false));
        s.discard.add(s.create("Pummel",true));
        s.hand.add(s.create("Pommel Strike",true));
        s.player.set("Confusion",-1);
        EncounterStrategy plan=new EncounterStrategy(s);
        long before=plan.deckBonus(s);
        s.player.set("Dark Embrace",1);
        s.player.set("Strength",4);
        assert plan.deckBonus(s)>before;
        s.player.remove("Strength");
        s.player.remove("Dark Embrace");
        s.edit(s.hand.top()).turnCost=0;
        State copy=s.copy();
        assert plan.deckBonus(s)>before;
        assert s.same(copy);
        s=room(CHAMP);
        s.hand.add(s.create("Catalyst",false));
        plan=new EncounterStrategy(s);
        before=plan.deckBonus(s);
        s.enemy(0).set("Poison",8);
        assert plan.deckBonus(s)>before;
    }

    public static void main(String[] args) {
        if(!EncounterStrategyTest.class.desiredAssertionStatus()) throw new AssertionError("Enable -ea");
        coverage();
        enemies();
        decks();
        System.out.println("EncounterStrategyTest passed");
    }
}
