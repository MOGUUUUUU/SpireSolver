package sts1solver.fast.vanilla;

import sts1solver.fast.CombatRng;

public final class DrawOrderTest {
    private static void eligibility() {
        State s=new State();
        for(int i=0;i<5;i++) s.hand.add(s.create("Strike_R",false));
        assert !DrawOrder.useful(s);
        s.discard.add(s.create("Defend_R",false));
        assert DrawOrder.useful(s);
        for(int i=0;i<8;i++) s.draw.add(s.create("Defend_R",false));
        assert !DrawOrder.useful(s);
        s.exhaust.add(s.create("Purity",false));
        assert !DrawOrder.useful(s);
        s.discard.add(s.exhaust.pop());
        assert DrawOrder.useful(s);
        s.discard.pop();
        s.player.set("Confusion",-1);
        assert DrawOrder.useful(s);
    }

    private static void orders() {
        State s=new State();
        s.player.hp=s.player.maxHp=50;
        s.discard.add(s.create("Bash",false));
        s.discard.add(s.create("Defend_R",false));
        s.discard.add(s.create("Strike_R",false));
        State other=s.copy();
        other.discard.add(other.discard.take(0));
        assert DrawOrder.group(s)!=DrawOrder.group(other);
        new Combat(s).shuffle();
        new Combat(other).shuffle();
        assert s.shuffle.same(other.shuffle);
        assert DrawOrder.group(s)!=DrawOrder.group(other);
        s.hand.addAll(s.draw);
        s.draw.clear();
        other.hand.addAll(other.draw);
        other.draw.clear();
        assert DrawOrder.group(s)!=DrawOrder.group(other);
    }

    private static void preview() {
        DrawOrder plan=new DrawOrder();
        State s=new State();
        s.player.hp=s.player.maxHp=50;
        s.player.set("Confusion",-1);
        s.draw.add(s.create("Bash",false));
        s.discard.add(s.create("Dazed",false));
        s.discard.add(s.create("Strike_R",false));
        s.discard.add(s.create("Defend_R",false));
        for(int n=0;n<12;n++) {
            State actual=s.copy();
            int estimate=plan.preview(s);
            assert s.same(actual);
            new Combat(actual).draw(3);
            int value=0;
            for(int id:actual.hand.array()) {
                Face f=actual.card(id);
                if(f.turnCost>=0) value+=24/(1+f.turnCost);
            }
            assert estimate==value : actual;
            s.shuffle.randomLong();
            s.cardRandom.random(3);
        }
        s.shuffle=new CombatRng(0,0,-1);
        assert plan.preview(s)==24/(1+s.cardRandom.copy().random(3));
        s.cardRandom=new CombatRng(0,0,-1);
        assert plan.preview(s)==0;
    }

    public static void main(String[] args) {
        if(!DrawOrderTest.class.desiredAssertionStatus()) throw new AssertionError("Enable -ea");
        eligibility();
        orders();
        preview();
        System.out.println("DrawOrderTest passed");
    }
}
