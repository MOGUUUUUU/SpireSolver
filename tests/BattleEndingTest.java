package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.EnemyCatalog.*;

/** Battle-ending checks on queued actions must not suppress unrelated draws. */
public final class BattleEndingTest {
    private static Unit monster(int kind,int hp) {
        Unit m=new Unit(hp);
        m.id=id(kind);
        m.species=species(kind);
        m.enemy=new int[]{kind};
        return m;
    }
    private static void play(String card,boolean lethal,boolean minion,int pile) {
        State s=new State();
        s.player.hp=s.player.maxHp=60;
        Unit target=monster(THE_COLLECTOR,lethal?9:10);
        s.enemies=minion?new Unit[]{target,monster(TORCH_HEAD,36)}:new Unit[]{target};
        s.hand.add(s.create(card,false));
        s.hand.add(s.create("Strike_G",false));
        s.hand.add(s.create("Defend_G",false));
        int draw=s.create("Strike_R",false);
        s.draw.add(draw);
        for(int i=0;i<pile;i++) s.discard.add(s.create("Defend_R",false));

        Combat c=new Combat(s);
        c.step(Move.play(0,0),true);
        boolean grid="Headbutt".equals(card);
        boolean prompt=!lethal && (!grid || pile>1);
        assert s.won()==lethal;
        assert c.choices.count()==(prompt?1:0) : card+" lethal="+lethal+" minion="+minion+" pile="+pile;
        if(prompt) assert c.choices.windows().get(0).screen.equals(grid?"GRID":"HAND");
        if(grid) {
            assert s.draw.n==(lethal?1:2);
            assert s.discard.n==(lethal?pile+1:pile);
        } else {
            // A direct kill clears the queued draw. A queued minion death
            // allows the draw to resolve, but DiscardAction checks again.
            assert s.draw.n==(lethal && !minion?1:0);
            assert s.discarded==(lethal?0:1);
            if(lethal && minion) assert s.hand.contains(draw);
        }
    }
    public static void main(String[] args) {
        if(!BattleEndingTest.class.desiredAssertionStatus()) throw new AssertionError("Enable -ea");
        for(boolean lethal:new boolean[]{false,true}) for(boolean minion:new boolean[]{false,true}) {
            play("Headbutt",lethal,minion,2);
            play("Headbutt",lethal,minion,1);
            play("Dagger Throw",lethal,minion,2);
        }
        System.out.println("BattleEndingTest passed");
    }
}
