package sts1solver.fast.vanilla;

import sts1solver.fast.CombatRng;

/** Numeric regression for the A20 missed win, with no forced moves or drinks. */
public final class FirstVictoryTest {
    private static Unit enemy(String species,int hp,int kind,int move,int first,int second) {
        Unit u=new Unit(hp);
        u.species=u.id=species;
        u.nextMove=move;
        u.moves.add(move);
        u.intent=move==1?"ATTACK":"ATTACK_DEBUFF";
        u.enemy=new int[]{kind,first,second,0,0};
        u.attack=u.enemy[move];
        return u;
    }
    private static State root() {
        State s=new State();
        s.ascension=20;
        s.player.hp=43;
        s.player.maxHp=82;
        s.player.set("Confusion",-1);
        s.player.set("Strength",1);
        s.gold=55;
        s.handSize=7;
        for(String relic:new String[]{"Burning Blood","Bag of Preparation","Vajra","Snecko Eye"})
            s.counter(relic,-1);
        String[] hand={"Strike_R","Bash","Dark Embrace","Pummel","AscendersBane","Defend_R",
                "Strike_R","Defend_R","Disarm"};
        int[] costs={3,1,2,2,-2,1,0,1,0};
        for(int i=0;i<hand.length;i++) {
            int id=s.create(hand[i],false);
            Face card=s.edit(id);
            card.cost=card.turnCost=costs[i];
            s.hand.add(id);
        }
        for(String name:new String[]{"Ghostly Armor","Shrug It Off","Second Wind","Feel No Pain",
                "Purity","Defend_R","Shrug It Off","Offering","Defend_R","Spot Weakness+",
                "True Grit+","Pommel Strike+","Double Tap+","Strike_R"})
            s.draw.add(s.create(name.replace("+",""),name.endsWith("+")));
        s.belt(2);
        s.potions[0]="BlessingOfTheForge"; s.price[0]=14;
        s.potions[1]="Ancient Potion"; s.price[1]=9; s.potency[1]=1;
        Unit left=enemy("SlaverBlue",49,EnemyCatalog.SLAVER_BLUE,1,13,8);
        left.vars.put("weakAmt",1);
        Unit middle=enemy("Taskmaster",63,EnemyCatalog.TASKMASTER,2,4,7);
        middle.id="SlaverBoss";
        middle.vars.put("woundCount",3);
        Unit right=enemy("SlaverRed",49,EnemyCatalog.SLAVER_RED,1,14,9);
        right.vars.put("VULN_AMT",1);
        s.enemies=new Unit[]{left,middle,right};
        s.ai=new CombatRng(-2413937947807761393L,4332766453273575341L,3);
        s.shuffle=new CombatRng(-1005680277416851421L,-6724537790770248212L,1);
        s.cardRandom=new CombatRng(-3169030703599105012L,4899386520221447829L,8);
        return s;
    }
    public static void main(String[] args) {
        State s=root(),original=s.copy();
        BattlePlanner planner=new BattlePlanner(s);
        // Test early discovery without spending the rest of the deep grant.
        while(planner.generated()<1000000 && !planner.finished()) {
            boolean done=planner.advance(System.nanoTime()+500000L,Long.MAX_VALUE);
            BattlePlanner.Result win=planner.best();
            if(win!=null && win.loss+win.price<=43) break;
            if(done) break;
        }
        BattlePlanner.Result best=planner.best();
        assert best!=null && best.loss+best.price<=43 : planner.generated()+" "+planner.failure();
        assert planner.invalid()==0 && s.same(original);
        Combat replay=new Combat(original);
        for(Move move:best.moves) replay.step(move,true);
        assert original.won() && original.player.hp==best.hp && original.turn==best.turn;
        assert original.potionPrice==best.price && original.consumed==best.used;
        System.out.println("FirstVictoryTest passed, HP="+best.hp+" price="+best.price);
    }
}
