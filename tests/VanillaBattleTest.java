package sts1solver.fast.vanilla;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import sts1solver.fast.CombatRng;
import sts1solver.fast.VictoryOrder;

/** Standalone regressions. No headless bootstrap or game classes. */
public final class VanillaBattleTest {
    private static Unit cultist(int hp) {
        Unit u=new Unit(hp);
        u.species=u.id="Cultist";
        u.enemy=new int[]{EnemyCatalog.CULTIST,6};
        u.nextMove=1; u.moves.add(1); u.intent="ATTACK"; u.attack=6;
        return u;
    }
    private static State room(int hp,String... ids) {
        State s=new State();
        s.player.maxHp=s.player.hp=80;
        s.enemies=new Unit[]{cultist(hp)};
        for(String id:ids) s.hand.add(s.create(id,false));
        s.shuffle=new CombatRng(0x9a1f84652ce0037L,0x7438bc1da3733L,8);
        s.ai=new CombatRng(0x7188283c051L,0x1635fdc465423L,2);
        return s;
    }
    private static void isolation() {
        State s=room(40,"Strike_R","Strike_R","Defend_R");
        int id=s.hand.top();
        s.exhaust.add(s.copyCard(id,true)); s.draw.add(s.copyCard(id,false));
        assert s.card(s.exhaust.top()).uuid==s.card(id).uuid;
        assert s.card(s.draw.top()).uuid!=s.card(id).uuid;
        s.orbs=new Orb[]{new Orb("Dark",17)};
        s.orbCount=s.orbSlots=1;
        s.belt(1); s.potions[0]="Fire Potion"; s.potency[0]=20;
        s.counter("Sundial",0);
        State frozen=s.copy(),a=s.copy(),b=s.copy();
        assert a.same(b) && a.hash()==b.hash();
        a.upgrade(id); a.player.set("Strength",2); a.enemy(0).enemy[1]++;
        a.enemy(0).moves.add(3); a.orbs[0].value++;
        a.policy[0]=-1; a.potions[0]=null; a.counter("Sundial",2);
        a.hand.take(1); a.exhaust.clear(); a.draw.pop(); a.limbo.add(id);
        a.shuffle.randomLong(); a.cardRandom.random(1); a.ai.random(99); a.potionRng.randomLong();
        a.monsterHp.random(4); a.monster.random(8); a.misc.random(2); a.relicRng.randomLong(); a.cardRng.random(9);
        assert !a.same(s) && b.same(s) && s.same(frozen);
        s.edit(id).turnCost=0;
        assert b.card(id).turnCost==1 && a.card(id).upgraded && !b.card(id).upgraded;
        a.copyFrom(b);
        for(int i=0;i<100;i++) {
            a.upgrade(id); a.copyCard(id,false); a.cardRandom.random(100);
            a.copyFrom(b);
            assert a.same(frozen) && a.count()==5;
        }
        State collision=b.copy();
        collision.ai=new CombatRng(5,6,b.ai.counter());
        assert b.hash()==collision.hash() && !b.same(collision);
        assert b.same(frozen);
    }
    private static void shuffle() {
        for(int length=1;length<=30;length++) {
            State s=room(12);
            List<Integer> expected=new ArrayList<>();
            for(int i=0;i<length;i++) {
                int serial=s.create((i&1)==0?"Strike_G":"Defend_G",false);
                if(i%3==1) s.discard.insert(0,serial); else s.discard.add(serial);
            }
            for(int id:s.discard.array()) expected.add(id);
            CombatRng fork=s.shuffle.copy();
            Collections.shuffle(expected,new Random(fork.randomLong()));
            State right=s.copy();
            Combat c=new Combat(s);
            c.shuffle();
            assert s.shuffle.same(fork) && right.shuffle.counter()==8;
            assert s.discard.n==0 && s.draw.n==length;
            for(int i=0;i<length;i++) assert s.draw.a[i]==expected.get(i);
            int n=Math.min(10,length);
            c.draw(n);
            for(int i=0;i<n;i++) assert s.hand.a[i]==expected.get(length-1-i);
            assert s.shuffle.same(fork) && s.ai.same(right.ai) && s.cardRandom.same(right.cardRandom);
            new Combat(right).draw(n);
            assert right.same(s);
        }
    }
    private static void order() {
        // Select-and-cancel moves physical cards, even with ten identical faces.
        for(int count=1;count<=10;count++) {
            State s=room(50);
            for(int i=0;i<count;i++) s.hand.add(s.create("Strike_G",false));
            int[] offer=s.hand.array();
            Combat c=new Combat(s);
            int n=Choices.size(count,1,1,true);
            Set<String> seen=new HashSet<>();
            int samples=count<=7?n:6000;
            for(int i=0;i<samples;i++) {
                int rank=(int)((long)i*(n-1)/Math.max(1,samples-1));
                s.hand.clear();
                for(int serial:offer) s.hand.add(serial);
                c.choices.begin(true,rank);
                int[] picked=c.choose("HAND",offer,1,1);
                Choices.Window w=c.choices.windows().get(0);
                assert picked.length==1 && picked[0]==offer[w.picked[0]];
                assert c.choices.limit(0)==n;
                List<Integer> live=new ArrayList<>();
                for(int serial:offer) live.add(serial);
                for(int index:w.moved) {
                    assert live.remove((Integer)offer[index]);
                    live.add(offer[index]);
                }
                assert live.remove((Integer)picked[0]) && s.hand.remove(picked[0]);
                for(int j=0;j<live.size();j++) assert live.get(j)==s.hand.a[j];
                assert seen.add(picked[0]+Arrays.toString(s.hand.array()));
            }
            s.fastConfirm=true;
            c.choices.begin(true,count-1);
            c.choose("HAND",offer,1,1);
            assert c.choices.limit(0)==count && c.choices.windows().get(0).moved.length==0;
        }
    }
    private static BattlePlanner solve(State s) {
        return solve(s,VictoryOrder.HP_FIRST);
    }
    private static BattlePlanner solve(State s,VictoryOrder order) {
        State copy=s.copy();
        BattlePlanner planner=new BattlePlanner(s,order);
        assert !planner.advance(System.nanoTime()-1,Long.MAX_VALUE);
        assert planner.generated()==0;
        long deadline=System.nanoTime()+5000000000L;
        while(!planner.advance(Math.min(deadline,System.nanoTime()+300000),deadline))
            if(System.nanoTime()>deadline) throw new AssertionError(planner.failure());
        assert s.same(copy) && planner.initial().same(copy);
        assert planner.expanded()>0 && planner.generated()>=planner.expanded();
        assert planner.invalid()==0 : planner.failure();
        assert planner.steps()>planner.generated();
        BattlePlanner.Result best=planner.best();
        if(best!=null) {
            Combat c=new Combat(copy);
            for(Move move:best.moves) c.step(move,true);
            assert copy.won() && copy.player.hp==best.hp && copy.turn==best.turn;
            assert copy.consumed==best.used && copy.potionPrice==best.price;
        }
        return planner;
    }
    private static void victoryHealth() {
        // Self Repair before lethal wins the HP comparison, even though combat HP is identical.
        State s=room(6,"Strike_B","Self Repair");
        s.player.hp=30;
        BattlePlanner.Result win=solve(s).best();
        assert win.hp==30 && win.victoryLoss==-7 && win.moves.size()==2;
        // Deliberately taking six beats a lethal Strike now when it triggers Meat.
        s=room(6,"Strike_R");
        s.player.hp=46;
        s.counter("Meat on the Bone",-1);
        s.counter("Burning Blood",-1);
        s.draw.add(s.create("Strike_R",false));
        win=solve(s).best();
        assert win.hp==40 && win.victoryLoss==-12 : win.hp+" "+win.victoryLoss;
        s.counter("Mark of the Bloom",-1);
        win=solve(s).best();
        assert win.hp==46 && win.victoryLoss==0;
    }

    private static Unit fleeing(int kind,int stolen) {
        Unit m=new Unit(6);
        m.enemy=new int[]{kind,10,12};
        m.id=m.species=EnemyCatalog.species(kind);
        m.vars.put("stolenGold",stolen);
        m.nextMove=3; m.intent="ESCAPE";
        return m;
    }
    private static void avoidCurse() {
        State s=room(6,"Hemokinesis");
        s.player.hp=48;
        Unit m=new Unit(6);
        m.id=m.species="WrithingMass";
        m.enemy=new int[]{EnemyCatalog.WRITHING_MASS,32,7,15,10};
        EnemyOps.intent(m,4,"STRONG_DEBUFF");
        s.enemies=new Unit[]{m};
        s.vars.put("master.Parasite",1);
        s.counter("Darkstone Periapt",-1);
        s.counter("CeramicFish",-1);
        s.draw.add(s.create("Strike_R",false));
        // Waiting would win with more health and gold but another Parasite.
        assert s.growth.hp(GrowthPolicy.Source.MASS,false)==-5;
        assert solve(s).best().curses==1; // 6 actual healing + 2 HP beats the default budget.
        s.growth=s.growth.with("growth.MASS",-8);
        BattlePlanner.Result clean=solve(s).best();
        assert clean.curses==0 && clean.loss==2 && clean.goldDelta==0;
        s.hand.clear();
        BattlePlanner.Result forced=solve(s).best();
        assert forced.curses==1 && forced.estimate().curses==1 && forced.growthHp==-8 && forced.goldDelta==9;
        s.counter("Omamori",1);
        assert solve(s).best().curses==0;
    }
    private static void growth() {
        // Strength kills now. Taking gold instead needs a second Strike after one attack.
        State s=room(9,"Wish","Strike_P");
        s.energy=4;
        s.draw.add(s.create("Strike_P",false));
        s.enemies[0].enemy[1]=s.enemies[0].attack=2;
        BattlePlanner.Result win=solve(s).best();
        assert win.goldDelta==25 && win.loss==2 && win.growthHp==2 : win.goldDelta+" / "+win.hp;
        s.enemies[0].enemy[1]=s.enemies[0].attack=3;
        assert solve(s).best().goldDelta==0;
        s.upgrade(s.hand.a[0]);
        win=solve(s).best();
        assert win.goldDelta==30 && win.loss==3 && win.growthHp==3;
        s.growth=s.growth.with(GrowthPolicy.Source.WISH.key(true),0);
        assert solve(s).best().goldDelta==0;
        java.util.Properties saved=new java.util.Properties();
        s.growth.save(saved);
        GrowthPolicy restored=new GrowthPolicy(saved);
        assert restored.hp(GrowthPolicy.Source.WISH,true)==0 && restored.hp(GrowthPolicy.Source.WISH,false)==2;
        assert restored.hp(GrowthPolicy.Source.FEED,true)==3 && restored.hp(GrowthPolicy.Source.CLERIC,false)==2;
        for(String removed:new String[]{"growth.FISH","growth.PERIAPT","growth.DOLL"})
            assert !saved.containsKey(removed) && restored.with(removed,99)==restored;
        s=room(6,"Strike_B","Genetic Algorithm");
        s.edit(s.hand.a[1]).master=true;
        win=solve(s).best();
        assert win.moves.size()==2 && win.growthHp==2 && win.hp==80;
        s.edit(s.hand.a[1]).master=false;
        assert solve(s).best().growthHp==0;
        s=room(6,"Strike_B","Genetic Algorithm","Wish");
        s.energy=5;
        s.edit(s.hand.a[1]).master=true;
        s.upgrade(s.hand.a[2]);
        win=solve(s).best();
        assert win.growthHp==5 && win.goldDelta==30 && win.hp==80;
        s=room(6,"LessonLearned");
        assert solve(s).best().growthHp==0;
        s.vars.put("card.lessons",1);
        s.vars.put("card.searing.0",1);
        s.counter("FaceOfCleric",-1);
        win=solve(s).best();
        assert win.growthHp==4 && win.victoryLoss==-1 && win.hp==80;
    }
    private static void gold() {
        // Immediate lethal comes first. A full-HP win must leave the
        // search open for both Wishes and their independent choices.
        State s=room(6,"Strike_P","Wish","Wish");
        s.energy=7;
        s.upgrade(s.hand.top());
        BattlePlanner.Result rich=solve(s).best();
        assert rich.goldDelta==55 && rich.hp==80 && rich.turn==1;
        assert rich.estimate().goldDelta==55 && rich.growthHp==5 && rich.estimate().growthHp==5;
        s.counter("Ectoplasm",-1);
        BattlePlanner.Result blocked=solve(s).best();
        assert blocked.goldDelta==0 && blocked.growthHp==0;

        // One physical card, redrawn for the second kill. Each successful hit
        // uses its own price, including an upgrade between the two plays.
        State kills=room(6,"HandOfGreed");
        kills.enemies=new Unit[]{cultist(6),cultist(6)};
        int greed=kills.hand.top();
        kills.upgrade(greed);
        BattlePlanner.Result twice=solve(kills).best();
        assert twice.goldDelta==50 && twice.growthHp==6 && twice.estimate().growthHp==6;
        assert twice.victoryLoss==6 && twice.turn==2;
        kills.growth=kills.growth.with(GrowthPolicy.Source.GREED.key(true),7);
        assert solve(kills).best().growthHp==14;

        State mixed=room(6,"HandOfGreed");
        mixed.enemies=new Unit[]{cultist(6),cultist(6)};
        int card=mixed.hand.top();
        Combat income=new Combat(mixed);
        income.step(Move.play(0,0));
        assert mixed.growthHp==2;
        State first=mixed.copy();
        income.step(Move.END_TURN);
        assert mixed.hand.top()==card;
        mixed.upgrade(card);
        income.step(Move.play(0,1));
        assert mixed.gold==45 && mixed.growthHp==5 && first.growthHp==2;
        // Strength enables immediate lethal. A gold Wish costs a hit.
        s=room(9,"Wish","Strike_P");
        s.energy=4;
        BattlePlanner.Result safe=solve(s,VictoryOrder.GOLD_FIRST).best();
        assert safe.hp==80 && safe.goldDelta==0 && safe.order==VictoryOrder.HP_FIRST;

        s=room(6,"Strike_R");
        s.enemies=new Unit[]{fleeing(EnemyCatalog.LOOTER,15),fleeing(EnemyCatalog.MUGGER,40)};
        s.vars.put("thiefRoomGold",12);
        s.gold=3;
        BattlePlanner.Result split=solve(s).best();
        assert split.growthHp==-5 && split.goldDelta==52 && split.moves.get(0).target==1;
        // Gold stolen during the plan is deducted from the wallet once.
        // Killing the thief returns only that amount plus the room reward.
        s=room(6);
        s.gold=7;
        Unit u=fleeing(EnemyCatalog.LOOTER,0);
        s.enemies=new Unit[]{u};
        u.vars.put("goldAmt",15);
        EnemyOps.attack(u,1,0);
        s.draw.add(s.create("Strike_R",false));
        BattlePlanner.Result refund=solve(s).best();
        assert refund.goldDelta==15 && refund.loss==10;
        s.counter("Ectoplasm",-1);
        assert solve(s).best().goldDelta==-7;

        s=room(6,"Hemokinesis");
        s.enemies=new Unit[]{fleeing(EnemyCatalog.MUGGER,40)};
        assert solve(s).best().goldDelta==55;
        s.growth=s.growth.with("growth.THIEVES",-1);
        BattlePlanner.Result escape=solve(s).best();
        assert escape.goldDelta==0 && escape.loss==0 && escape.growthHp==-1;
        s.growth=s.growth.with("growth.THIEVES",-2);
        assert solve(s).best().goldDelta==55;
        BattlePlanner.Result paid=solve(s,VictoryOrder.GOLD_FIRST).best();
        assert paid.loss==2 && paid.goldDelta==55;
        s.player.hp=2;
        assert solve(s,VictoryOrder.GOLD_FIRST).best().hp==2;
    }
    private static void choicesAndQuality() {
        State s=room(6,"Strike_R","Bandage Up");
        s.player.hp=70;
        BattlePlanner.Result heal=solve(s).best();
        assert heal.hp==74 && heal.loss==-4 && heal.turn==1;
        s=room(12,"Strike_R","Strike_R","Defend_R");
        s.belt(1); s.potions[0]="Fire Potion"; s.potency[0]=20; s.price[0]=9;
        BattlePlanner.Result leave=solve(s).best();
        assert leave.loss==0 && leave.used==0 && leave.turn==1;
        s.required=1; s.policy[0]=1;
        BattlePlanner.Result force=solve(s).best();
        assert force.used==1 && force.price==0 && force.hp==80;
        s.policy[0]=-1;
        // The two strikes still kill, but that cannot satisfy a disabled
        // required bottle. Make an end turn lethal even behind Defend so
        // the assertion does not depend on timing out a long losing beam.
        s.player.hp=1;
        assert solve(s).best()==null;
        s=room(19,"Strike_R","Defend_R","Defend_R","Strike_R","Strike_R");
        BattlePlanner planner=solve(s);
        BattlePlanner.Result first=planner.best();
        assert first!=null && first.turn>1;
        int work=planner.generated();
        if(!planner.finished()) {
            planner.resume();
            while(!planner.advance(System.nanoTime()+20000000L,Long.MAX_VALUE)) { }
            assert planner.generated()>work && planner.best().hp>=first.hp;
        }
        s=room(30,"Strike_R");
        s.player.hp=1;
        assert solve(s).best()==null;
    }
    private static void timings() {
        State s=room(1,"Cleave");
        s.enemies=new Unit[]{s.enemy(0),cultist(1),cultist(40)};
        s.enemy(0).set("Poison",2); s.enemy(1).set("Poison",4);
        s.enemy(2).set("Artifact",1);
        s.counter("Gremlin Horn",-1); s.counter("The Specimen",-1);
        new Combat(s).step(Move.play(0,-1));
        assert s.hand.n==1 && s.discard.n==0 && s.card(s.hand.top()).id.equals("Cleave");
        assert s.enemy(2).power("Poison")==4 && s.cardRandom.counter()==2;
        s=room(40,"ThirdEye");
        s.player.set("Nirvana",3);
        new Combat(s).step(Move.play(0,-1));
        assert s.player.block==10;
        s=room(40,"Strike_R"); s.player.set("Double Tap",1);
        Combat c=new Combat(s);
        c.step(Move.play(0,0));
        assert s.enemy(0).hp==28 && c.kernelSteps==2 && s.discard.n==1;
    }
    private static void simultaneous() {
        // Only the order of the two enemies changes. As in 4 Shapes,
        // both react to the same attack, in reverse slot order.
        for(int pos=0;pos<2;pos++) {
            State s=room(25,"Consecrate");
            s.enemies=new Unit[]{s.enemy(0),cultist(27)};
            s.enemy(pos).set("Thorns",3);
            s.enemy(1-pos).set("BlockReturnPower",2);
            new Combat(s).step(Move.play(0,-1));
            assert s.player.hp==79-2*pos && s.player.block==2*pos : s;
        }
        State s=room(1,"Wallop");
        s.enemy(0).set("Thorns",3);
        new Combat(s).step(Move.play(0,0));
        assert s.won() && s.player.hp==78;
        s=room(32);
        s.player.hp=1;
        s.player.set("Thorns",6);
        new Combat(s).enemyAttack(s.enemy(0),9);
        assert s.lost() && s.enemy(0).hp==32;
    }
    private static void stasis() {
        State s=room(3,"Sever Soul","Defend_R");
        s.enemies=new Unit[]{s.enemy(0),cultist(60)};
        s.player.set("Dark Embrace",1);
        int held=s.create("Anger",false),draw=s.create("Strike_R",true);
        s.enemy(0).set("Stasis",-1);
        s.enemy(0).vars.put("stasis",held);
        s.draw.add(draw);
        new Combat(s).step(Move.play(0,0));
        assert s.hand.n==2 && s.hand.a[0]==draw && s.hand.a[1]!=held : s;
        assert s.card(s.hand.top()).uuid==s.card(held).uuid;
        State parked=room(3,"Neutralize");
        parked.enemies=new Unit[]{parked.enemy(0),cultist(60)};
        int eviscerate=parked.create("Eviscerate",false);
        parked.enemy(0).set("Stasis",-1);
        parked.enemy(0).vars.put("stasis",eviscerate);
        parked.discarded=1;
        State branch=parked.copy();
        new Combat(branch).step(Move.play(0,0));
        assert branch.card(branch.hand.top()).turnCost==2;
        assert branch.card(eviscerate).turnCost==2 && parked.card(eviscerate).turnCost==3;
        // A Combust death occurs before DiscardAtEndOfTurn, but queues
        // the return behind that action. It survives the discard.
        s=room(3,"Defend_R");
        s.enemies=new Unit[]{s.enemy(0),cultist(60)};
        s.player.set("Combust",5);
        s.enemy(0).set("Stasis",-1);
        s.enemy(0).vars.put("stasis",s.create("Offering",false));
        for(int i=0;i<5;i++) s.draw.add(s.create("Strike_R",false));
        new Combat(s).step(Move.END_TURN);
        assert s.hand.n==6 && s.card(s.hand.a[0]).id.equals("Offering") : s;
        assert s.discard.n==1 && s.card(s.discard.top()).id.equals("Defend_R");
    }
    private static void reachHeaven() {
        for(int enemies=1;enemies<=2;enemies++) {
            State s=room(1,"ReachHeaven");
            if(enemies==2) s.enemies=new Unit[]{s.enemy(0),cultist(40)};
            s.draw.add(s.create("Strike_P",false));
            CombatRng expected=s.cardRandom.copy();
            if(enemies==2) expected.random(0);
            new Combat(s).step(Move.play(0,0));
            assert s.won()==(enemies==1) && s.cardRandom.same(expected);
            assert s.draw.n==enemies;
            if(enemies==2) assert "ThroughViolence".equals(s.card(s.draw.a[0]).id);
        }
    }
    private static void randomDiscard() {
        State s=room(50,"All Out Attack","Calculated Gamble","Strike_G","Defend_G","Slice");
        int serial=s.create("Eviscerate",false);
        s.edit(serial).cost=s.edit(serial).turnCost=2;
        // The random discard is picked after removing All Out Attack.
        s.hand.insert(1+s.cardRandom.copy().random(4),serial);
        for(int i=0;i<5;i++) s.draw.add(s.create("Strike_G",false));
        Combat c=new Combat(s);
        c.step(Move.play(0,-1));
        assert s.discard.a[0]==serial && s.card(serial).turnCost==2;
        c.step(Move.play(0,-1));
        assert s.discard.a[0]==serial && s.card(serial).turnCost==0;
    }
    public static void main(String[] args) {
        reachHeaven();
        isolation(); victoryHealth(); shuffle(); order(); timings(); simultaneous(); stasis(); randomDiscard(); choicesAndQuality(); gold(); growth(); avoidCurse();
        System.out.println("VanillaBattleTest passed");
    }
}
