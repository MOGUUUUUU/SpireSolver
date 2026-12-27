package sts1solver.fast.vanilla;

import sts1solver.fast.CombatRng;
import static sts1solver.fast.vanilla.Move.END_TURN;
import static sts1solver.fast.vanilla.Move.play;

/** A20 floor 29, report-20261228-000003-003. Both lines were checked
 * step by step against the native engine. HP is measured before Burning Blood. */
public final class SentryAndSphereTest {
    private static State opening() {
        State s=new State();
        s.ascension=20;
        s.player.id=s.player.species="Ironclad";
        s.player.hp=52;
        s.player.maxHp=84;
        s.handSize=7;
        s.player.set("Confusion",-1);
        s.player.set("Strength",1);
        for(String relic:new String[]{"Burning Blood","Bag of Preparation","Vajra",
                "Snecko Eye","Toxic Egg 2","Singing Bowl"}) s.counter(relic,-1);
        s.belt(2);
        s.potions[0]="CultistPotion";
        s.potions[1]="Ancient Potion";
        s.potency[0]=s.potency[1]=1;
        s.price[0]=18;
        s.price[1]=9;

        Unit sentry=new Unit(45),sphere=new Unit(20);
        s.enemies=new Unit[]{sentry,sphere};
        sentry.id=sentry.species="Sentry";
        sentry.enemy=new int[]{EnemyCatalog.SENTRY,10,0,0,0};
        sentry.nextMove=3;
        sentry.moves.add(sentry.nextMove);
        sentry.intent="DEBUFF";
        sentry.set("Artifact",1);
        sentry.vars.put("dazedAmt",3);
        sentry.vars.put("firstMove",0);
        sentry.vars.put("enemyX",-305);
        sphere.id=sphere.species="SphericGuardian";
        sphere.enemy=new int[]{EnemyCatalog.SPHERIC_GUARDIAN,11,0,0,0};
        sphere.nextMove=2;
        sphere.moves.add(sphere.nextMove);
        sphere.intent="DEFEND";
        sphere.block=40;
        sphere.set("Barricade",-1);
        sphere.set("Artifact",3);
        sphere.vars.put("firstMove",0);
        sphere.vars.put("secondMove",1);
        sphere.vars.put("enemyX",0);

        // Keep the import order, including counters used by the planner's state hash.
        s.vars.put("damageReceivedThisTurn",0);
        s.vars.put("damageReceivedThisCombat",0);
        s.vars.put("damagedThisCombat",0);
        s.vars.put("card.lessons",17);
        String[] hand={"Shrug It Off","Pummel","Bash","Strike_R","Defend_R",
                "AscendersBane","Defend_R","Second Wind","Purity"};
        int[] costs={0,3,2,3,3,-2,1,2,0};
        for(int i=0;i<hand.length;i++) {
            int id=s.create(hand[i],false);
            Face card=s.edit(id);
            card.cost=card.turnCost=costs[i];
            s.hand.add(id);
        }
        // Bottom to top. The last Defend is drawn by the opening Shrug.
        for(String name:new String[]{"Defend_R","Pommel Strike+","Feel No Pain+","Spot Weakness+",
                "Second Wind+","Ghostly Armor","Shrug It Off","Strike_R","Dark Embrace","Disarm",
                "Offering","True Grit+","Double Tap+","Strike_R","Defend_R"})
            s.draw.add(s.create(name.replace("+",""),name.endsWith("+")));
        // Eight Confusion rolls, one opening shuffle and two enemy intents.
        s.cardRandom=new CombatRng(4121673664202519904L,6088594135676960288L,8);
        s.shuffle=new CombatRng(-6068258138833458266L,2907527270400846354L,1);
        s.ai=s.shuffle.copy();
        s.ai.random(99);
        return s;
    }

    private static final Move[] REPORTED={
        play(8,-1,14),play(1,0),END_TURN,
        play(4,-1),play(7,-1),play(7,-1),play(6,0),END_TURN,
        play(0,1),play(3,-1),play(1,0),play(6,1),play(2,-1),play(6,-1),END_TURN,
        play(3,-1,2),END_TURN,
        play(3,-1),play(6,1),play(4,-1),play(4,1),play(3,1)
    };
    private static final Move[] IMPROVED={
        // Shrug, Bash, one-cost Defend, then Purity on Pummel, Strike and the three-cost Defend.
        play(0,-1),play(1,0),play(4,-1),play(5,-1,3),END_TURN,
        play(3,-1),play(6,-1),play(6,-1),play(7,0),play(6,-1),END_TURN,
        play(4,-1),play(6,1),play(1,0),play(2,-1),END_TURN,
        play(3,0),play(1,-1),END_TURN,
        play(5,1),play(0,-1),play(0,1),play(0,1),END_TURN,
        play(0,1),play(1,1),play(2,1),play(4,1)
    };

    private static State replay(Move[] moves,int[] blocks,int[] hp) {
        State s=opening();
        Combat combat=new Combat(s);
        State turnTwo=null;
        for(Move move:moves) {
            int turn=s.turn;
            if(move.kind==Move.END) assert s.player.block==blocks[turn-1] : s;
            combat.step(move,true);
            if(move.kind==Move.END) {
                assert s.player.hp==hp[turn-1] : s;
                if(turn==1) turnTwo=s.copy();
            }
        }
        assert s.won() && s.turn==blocks.length+1 : s;
        assert s.player.hp==hp[hp.length-1] && s.consumed==0 : s;
        return turnTwo;
    }

    // Use a complete initial grant, independent of machine speed. Check the
    // returned moves, not just the score, and accept other winning lines.
    private static int search(State root) {
        State replay=root.copy();
        BattlePlanner planner=new BattlePlanner(root);
        assert planner.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        assert planner.orderWork()<=224*800 : "Order pass exceeded its budget";
        assert planner.invalid()==0 : planner.failure();
        assert root.same(replay) : "Search mutated the opening";
        BattlePlanner.Result result=planner.best();
        assert result!=null : "No win from turn "+root.turn;
        Combat combat=new Combat(replay);
        for(Move move:result.moves) combat.step(move,true);
        assert replay.won() && replay.player.hp==result.hp && replay.turn==result.turn : replay;
        assert result.used==0 && replay.consumed==0 && result.price==0 : "Spent a potion";
        int loss=root.player.hp-replay.player.hp;
        assert result.loss==loss && loss<=6 :
                "From turn "+root.turn+" lost "+loss+" HP, expected at most 6";
        return loss;
    }

    public static void main(String[] args) {
        if(!SentryAndSphereTest.class.desiredAssertionStatus()) throw new AssertionError("Enable -ea");
        // Solve a fresh opening before replaying either reference line.
        int fromStart=search(opening());
        replay(REPORTED,new int[]{0,18,21,6},new int[]{52,43,42,37});
        State turnTwo=replay(IMPROVED,new int[]{13,46,31,12,25},new int[]{52,46,46,46,46});
        int fromSecond=search(turnTwo);
        System.out.println("SentryAndSphereTest passed: HP loss from start="+fromStart+
                ", from turn 2="+fromSecond+", known route=6, no potions");
    }
}
