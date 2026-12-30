package sts1solver.search;

import java.util.Arrays;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import sts1solver.fast.vanilla.Unit;

public final class ReplayEquivalenceTest {
    private static String sample(String e) {
        return "|t=4 hp=52 H=A,B D=C,D X=D E="+e+"|M0=Sentry:22 b=0";
    }
    // twins-r-blood, turn 6. Only the two cards fading together may
    // trade places. A Ghostly Armor exhausted by another action stays put.
    private static void ghostlyArmor(boolean upgraded) {
        State s=new State();
        s.player.hp=s.player.maxHp=52;
        s.enemies=new Unit[]{new Unit(22)};
        s.enemy(0).species="Sentry";
        s.turn=6;
        s.handSize=0;
        s.vars.put("card.skipEnemies",1);
        s.hand.add(s.create("Ghostly Armor",upgraded));
        s.hand.add(s.create("Dazed",false));
        s.hand.add(s.create("Ghostly Armor",upgraded));
        Combat combat=new Combat(s);
        combat.exhaust(s.hand.a[0]);
        combat.step(Move.END_TURN);
        int[] times=ReplayEquivalence.batches(s);
        assert Arrays.equals(times,new int[]{0,6,6});
        String armor=upgraded?"Ghostly Armor+":"Ghostly Armor";
        String a=sample(armor+",Dazed,"+armor);
        String b=sample(armor+","+armor+",Dazed");
        assert ReplayEquivalence.sameBatches(a,b,times);
        assert ReplayEquivalence.sameBatches(b,a,times);
        assert !ReplayEquivalence.inertPermutation(a,b);
        assert !ReplayEquivalence.sameBatches(a,sample("Dazed,"+armor+","+armor),times);
        assert !ReplayEquivalence.sameBatches(a,b,new int[]{0,5,6});
        assert !ReplayEquivalence.sameBatches(a,b.replace("52","51"),times);
        assert !ReplayEquivalence.sameBatches(a,b.replace("Dazed","Wound"),times);
        assert !ReplayEquivalence.sameBatches(sample("Ghostly Armor,Dazed,Ghostly Armor+"),
                sample("Ghostly Armor,Ghostly Armor,Dazed+"),times);
        combat.choices.begin(true);
        combat.playAuto(s.create("Exhume",false),null,true,false);
        assert combat.choices.count()==1;
        assert Arrays.equals(combat.choices.windows().get(0).fadeTurns,times);
        // Exhume is exhausted separately after the selected card returns.
        assert Arrays.equals(ReplayEquivalence.batches(s),new int[]{6,6,0});
    }
    private static void passiveFadeCards() {
        for (String id:new String[]{"Carnage","Echo Form","DevaForm"}) {
            State s=new State();
            s.player.hp=s.player.maxHp=52;
            s.enemies=new Unit[]{new Unit(22)};
            s.enemy(0).species="Sentry";
            s.turn=3;
            s.handSize=0;
            s.vars.put("card.skipEnemies",1);
            s.hand.add(s.create("Dazed",false));
            s.hand.add(s.create(id,false));
            Combat combat=new Combat(s);
            combat.step(Move.END_TURN);
            int[] times=ReplayEquivalence.batches(s);
            assert Arrays.equals(times,new int[]{3,3});
            String a=sample("Dazed,"+id);
            String b=sample(id+",Dazed");
            assert ReplayEquivalence.sameBatches(a,b,times);
            assert ReplayEquivalence.sameBatches(b,a,times);
        }
        assert ReplayEquivalence.passiveFade("Carnage");
        assert ReplayEquivalence.passiveFade("Carnage+");
        assert ReplayEquivalence.passiveFade("Echo Form");
        assert !ReplayEquivalence.passiveFade("Echo Form+");
        assert ReplayEquivalence.passiveFade("DevaForm");
        assert !ReplayEquivalence.passiveFade("DevaForm+");
    }
    public static void main(String[] args) {
        ghostlyArmor(false);
        ghostlyArmor(true);
        passiveFadeCards();
        String a=sample("Dazed,AscendersBane,Dazed");
        String b=sample("AscendersBane,Dazed,Dazed");
        assert ReplayEquivalence.inertPermutation(a,b);
        assert !ReplayEquivalence.inertPermutation(a,b.replace("22","23"));
        assert !ReplayEquivalence.inertPermutation(a,b.replace("A,B","B,A"));
        assert !ReplayEquivalence.inertPermutation(a,b.replace("C,D","D,C"));
        assert !ReplayEquivalence.inertPermutation(a,b.replace("X=D","X=C"));
        assert !ReplayEquivalence.inertPermutation(a,sample("AscendersBane,Dazed"));
        assert !ReplayEquivalence.inertPermutation(a,sample("AscendersBane,Dazed,Dazed+"));
        assert !ReplayEquivalence.inertPermutation(a,sample("AscendersBane,Dazed,Wound"));
        assert !ReplayEquivalence.inertPermutation(sample("Wound,Dazed"),sample("Dazed,Wound"));
        assert !ReplayEquivalence.inertPermutation(sample("Dazed,Dazed"),sample("Dazed,Dazed"));
        assert !ReplayEquivalence.inertPermutation(sample("AscendersBane,Dazed,Shiv"),sample("Shiv,Dazed,AscendersBane"));
        int[] batches={0,1,1,2,2};
        String heart=sample("Shiv,Dazed,Void,AscendersBane,Dazed");
        String flipped=sample("Shiv,Void,Dazed,Dazed,AscendersBane");
        assert ReplayEquivalence.sameBatches(heart,flipped,batches);
        assert !ReplayEquivalence.sameBatches(heart,sample("Shiv,Dazed,AscendersBane,Void,Dazed"),batches);
        assert !ReplayEquivalence.sameBatches(heart,sample("Dazed,Shiv,Void,AscendersBane,Dazed"),batches);
        assert !ReplayEquivalence.sameBatches(heart,flipped.replace("52","51"),batches);
        assert !ReplayEquivalence.sameBatches(heart,flipped.replace("Void","Daze"),batches);
        assert !ReplayEquivalence.sameBatches(heart,flipped,new int[]{1,1});
        System.out.println("ReplayEquivalenceTest OK");
    }
}
