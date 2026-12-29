package sts1solver.fast.vanilla;

import java.util.Arrays;
import sts1solver.fast.CombatRng;
import sts1solver.fast.VictoryOrder;

/** Compare the same search without reuse and with reuse across time slices. */
public final class PassReuseTest {
    private static State room(int hp,String first) {
        State s=new State();
        s.player.hp=64;
        s.player.maxHp=80;
        Unit u=new Unit(hp);
        u.species=u.id="Cultist";
        u.enemy=new int[]{EnemyCatalog.CULTIST,6};
        u.nextMove=1;
        u.moves.add(1);
        u.intent="ATTACK";
        u.attack=6;
        s.enemies=new Unit[]{u};
        s.hand.add(s.create(first,false));
        for(int i=0;i<4;i++) s.hand.add(s.create("Strike_G",false));
        s.belt(1);
        s.potions[0]="Strength Potion";
        s.potency[0]=2;
        s.price[0]=4;
        s.shuffle=new CombatRng(0x25d3489f,0x7a23f879,8);
        s.ai=new CombatRng(9,11,5);
        return s;
    }

    private static void compare(State root,BattlePlanner plain,BattlePlanner cached) {
        assert plain.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        while(!cached.advance(System.nanoTime()+250000L,Long.MAX_VALUE)) {
            int work=cached.generated(),hits=cached.reuseHits();
            assert !cached.advance(System.nanoTime()-1L,Long.MAX_VALUE);
            assert cached.generated()==work && cached.reuseHits()==hits;
        }
        assert !plain.reuseActive() && plain.reuseAt()==0 && cached.reuseActive();
        assert cached.reuseAt()>0 && cached.reuseAt()<=BattlePlanner.REUSE_CANDIDATES;
        assert plain.reuseHits()==0 && plain.reuseEntries()==0;
        assert plain.scoreHits()==0 && plain.orderHits()==0 && plain.discardHits()==0;
        assert cached.reuseEntries()<=512;
        assert cached.invalid()==0 && plain.invalid()==0;
        assert cached.generated()==plain.generated() && cached.expanded()==plain.expanded();
        assert cached.steps()==plain.steps() && cached.deferred()==plain.deferred();
        assert cached.pass()==plain.pass() && cached.finished()==plain.finished();
        assert cached.orderWork()==plain.orderWork() && cached.potionWork()==plain.potionWork();
        assert plain.initial().same(root) && cached.initial().same(root);

        BattlePlanner.Result a=plain.best(),b=cached.best();
        assert a!=null && b!=null && a.moves.size()==b.moves.size();
        assert a.hp==b.hp && a.victoryLoss==b.victoryLoss && a.turn==b.turn;
        assert a.price==b.price && a.used==b.used && a.goldDelta==b.goldDelta;
        State left=root.copy(),right=root.copy();
        Combat reference=new Combat(left),replay=new Combat(right);
        for(int i=0;i<a.moves.size();i++) {
            Move x=a.moves.get(i),y=b.moves.get(i);
            assert x.kind==y.kind && x.slot==y.slot && x.target==y.target;
            assert Arrays.equals(x.ranks,y.ranks);
            reference.step(x,true);
            replay.step(y,true);
            assert left.same(right) : i;
        }
        assert right.won() && right.player.hp==b.hp && right.turn==b.turn;
        assert right.consumed==b.used && right.potionPrice==b.price;
        assert right.shuffle.counter()>root.shuffle.counter();
    }

    private static void hard(State s,boolean choices) {
        State original=s.copy();
        BattlePlanner plain=new BattlePlanner(s,VictoryOrder.HP_FIRST,false);
        BattlePlanner cached=new BattlePlanner(s,VictoryOrder.HP_FIRST,true);
        compare(original,plain,cached);
        assert cached.reuseHits()>0 && cached.reuseEntries()>0;
        assert cached.scoreHits()>0;
        if(choices) {
            // Alternate between ordinary actions and a discard prompt with
            // several permutations. A stale cursor changes the action count.
            assert cached.deferred()>0;
            assert cached.orderHits()>0;
            assert cached.discardHits()>0;
            assert cached.best().moves.stream().anyMatch(m->m.ranks.length>0);
        }
        int work=cached.generated(),started=cached.reuseAt();
        assert !cached.finished();
        plain.resume();
        cached.resume();
        compare(original,plain,cached);
        assert cached.generated()>work && cached.reuseAt()==started;
        assert s.same(original);
    }

    private static void activation(int hp,int damage) {
        State s=room(12,"Strike_G");
        s.player.hp=hp;
        s.hand.n=1;
        s.enemies[0].enemy[1]=s.enemies[0].attack=damage;
        s.belt(0);
        BattlePlanner p=new BattlePlanner(s,VictoryOrder.HP_FIRST,true);
        assert p.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        assert p.best()!=null && p.best().victoryLoss==damage;
        assert p.reuseActive() && p.reuseAt()>0 && p.reuseAt()<BattlePlanner.REUSE_CANDIDATES;
    }

    private static void withoutWin(int hp,boolean reachesLimit) {
        State s=room(120,"Strike_G");
        s.player.hp=hp;
        BattlePlanner p=new BattlePlanner(s,VictoryOrder.HP_FIRST,true);
        assert p.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        assert p.best()==null && p.finished() && p.invalid()==0;
        assert (p.generated()>=BattlePlanner.REUSE_CANDIDATES)==reachesLimit;
        assert p.reuseActive()==reachesLimit;
        assert p.reuseAt()==(reachesLimit?BattlePlanner.REUSE_CANDIDATES:0);
        if(reachesLimit) {
            assert p.orderWork()>0;
            BattlePlanner sliced=new BattlePlanner(s,VictoryOrder.HP_FIRST,true);
            while(!sliced.advance(System.nanoTime()+250000L,Long.MAX_VALUE)) {
                int work=sliced.generated();
                assert !sliced.advance(System.nanoTime()-1L,Long.MAX_VALUE);
                assert sliced.generated()==work;
            }
            assert sliced.finished() && sliced.best()==null;
            assert sliced.generated()==p.generated() && sliced.orderWork()==p.orderWork();
            assert sliced.steps()==p.steps() && sliced.initial().same(s);
        }
    }

    private static void losslessLongSearch() {
        BattlePlanner p=new BattlePlanner(room(49,"Survivor"),VictoryOrder.HP_FIRST,true);
        assert p.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        assert p.generated()>BattlePlanner.REUSE_CANDIDATES && p.invalid()==0;
        assert p.best()!=null && p.best().victoryLoss==0;
        assert !p.reuseActive() && p.reuseAt()==0;
    }

    private static void potionOnly() {
        State s=room(8,"Strike_G");
        s.player.hp=1;
        s.hand.n=1;
        s.price[0]=20;
        BattlePlanner p=new BattlePlanner(s,VictoryOrder.HP_FIRST,true);
        assert p.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        assert p.best()!=null && p.best().victoryLoss==0 && p.best().price==20;
        assert !p.reuseActive() && p.reuseAt()==0;
    }

    private static void refineLossyWin() {
        // One mandatory attack each turn. The opening pass exhausts
        // its frontier. A non-root beam must retain the complete route.
        State s=room(18,"Strike_G");
        s.player.hp=22;
        s.hand.n=1;
        s.belt(0);
        BattlePlanner plain=new BattlePlanner(s,VictoryOrder.HP_FIRST,false);
        BattlePlanner cached=new BattlePlanner(s,VictoryOrder.HP_FIRST,true);
        compare(s,plain,cached);
        assert cached.pass()==2 && cached.finished();
        assert cached.best().turns==2 && cached.best().loss==12;
        assert cached.best().moves.size()==5;
    }

    private static void candidateBudget() {
        State s=room(49,"Dagger Throw");
        BattlePlanner sliced=new BattlePlanner(s),once=new BattlePlanner(s);
        for(int limit:new int[]{0,1,7,8,17,1001,4096,4097,12123}) {
            assert !sliced.advanceTo(limit) && sliced.generated()==limit;
            int work=sliced.expanded();
            assert !sliced.advanceTo(limit) && sliced.expanded()==work;
        }
        assert !once.advanceTo(12123);
        assert once.generated()==sliced.generated() && once.steps()==sliced.steps();
        assert once.advanceTo(Integer.MAX_VALUE) && sliced.advanceTo(Integer.MAX_VALUE);
        assert once.generated()==sliced.generated() && once.steps()==sliced.steps();
        assert once.best().moves.toString().equals(sliced.best().moves.toString());
        assert once.initial().same(s) && sliced.initial().same(s);
        BattlePlanner easy=new BattlePlanner(room(6,"Strike_G"));
        assert easy.advanceTo(1000) && easy.generated()<1000 && easy.best()!=null;
    }

    private static void orders() {
        State s=room(49,"Dagger Throw");
        while(s.hand.n<10) s.hand.add(s.create("Defend_G",false));
        Combat a=new Combat(s),b=new Combat(s.copy());
        b.choices.reuseOrders();
        // Reuse a permutation with different physical cards and a different
        // selection length. Ranks at and beyond the cap must still decode.
        for(int key:new int[]{0,57,4095,4096,3628799}) {
            int before=b.choices.orderHits();
            int[] offer=s.hand.array();
            for(int len=1;len<=3;len++) {
                int first=offer[0];
                System.arraycopy(offer,1,offer,0,offer.length-1);
                offer[offer.length-1]=first;
                int rank=key*3+len-1;
                a.choices.begin(true,rank);
                b.choices.begin(true,rank);
                assert Arrays.equals(a.choose("HAND",offer,1,3),b.choose("HAND",offer,1,3));
                assert a.s.same(b.s);
                assert Arrays.equals(a.choices.next(),b.choices.next());
                Choices.Window x=a.choices.windows().get(0),y=b.choices.windows().get(0);
                assert Arrays.equals(x.picked,y.picked) && Arrays.equals(x.moved,y.moved);
            }
            assert b.choices.orderHits()-before==(key<4096?2:0);
        }
    }

    private static int discardOrders(State root,Choices.DiscardOrders siblings) {
        Combat plain=new Combat(new State()),cached=new Combat(new State());
        cached.choices.reuseOrders();
        Move play=Move.play(0,0);
        int hits=0,limit=1;
        for(int rank=0;rank<limit;rank++) {
            int[] answer=rank==0?null:new int[]{rank};
            plain.s.copyFrom(root);
            plain.expand(play,answer);
            if(rank==0) limit=plain.choices.limit(0);
            if(siblings.restore(cached,answer)) hits++;
            else {
                cached.s.copyFrom(root);
                cached.expand(play,answer);
                siblings.remember(root,cached);
            }
            assert plain.s.same(cached.s) && plain.s.hash()==cached.s.hash() : rank;
            assert plain.kernelSteps==cached.kernelSteps && plain.choices.count()==cached.choices.count();
            assert Arrays.equals(plain.choices.next(),cached.choices.next());
        }
        return hits;
    }

    private static void discardPermutations() {
        State s=room(49,"Dagger Throw");
        s.hand.n=3;
        for(String id:new String[]{"Tactician","Reflex","Eviscerate"}) s.hand.add(s.create(id,false));
        for(int i=0;i<3;i++) s.draw.add(s.create("Defend_G",i==0));
        s.counter("Tough Bandages",-1);
        s.counter("HoveringKite",-1);
        Choices.DiscardOrders siblings=new Choices.DiscardOrders();
        // Six physical choices including two identical strikes. Reflex
        // draws two more cards so its 120 permutations always run in full.
        assert discardOrders(s,siblings)==5*(120-1);
        s.hand.add(s.hand.take(1));
        assert discardOrders(s,siblings)==5*(120-1);
        s.fastConfirm=true;
        assert discardOrders(s,siblings)==0;
        s.fastConfirm=false;
        s.player.set("Double Tap",1);
        assert discardOrders(s,siblings)==0;
        s.player.remove("Double Tap");
        s.counter("Tingsha",-1);
        s.enemies=new Unit[]{s.enemies[0],room(49,"Strike_G").enemies[0]};
        assert discardOrders(s,siblings)==5*(120-1);
        s.counter("InkBottle",9);
        assert discardOrders(s,siblings)==0;
    }

    public static void main(String[] args) {
        if(!PassReuseTest.class.desiredAssertionStatus()) throw new AssertionError("Enable -ea");
        State easy=room(6,"Strike_G");
        easy.player.hp=easy.player.maxHp;
        BattlePlanner job=new BattlePlanner(easy,VictoryOrder.HP_FIRST,true);
        assert job.advance(Long.MAX_VALUE,Long.MAX_VALUE) && job.pass()==1;
        assert job.best()!=null && !job.reuseActive() && job.reuseHits()==0 && job.reuseEntries()==0;
        assert job.scoreHits()==0 && job.orderHits()==0;
        orders();
        discardPermutations();
        candidateBudget();
        // Three attacks per turn still require two costly enemy turns.
        // Exercise extra rankings and manual continuation with split slices.
        State deep=room(49,"Strike_G");
        deep.player.hp=22;
        deep.player.set("Strength",1);
        deep.hand.n=3;
        deep.belt(0);
        hard(deep,false);
        refineLossyWin();
        potionOnly();
        activation(40,1);
        activation(80,1);
        activation(80,16);
        withoutWin(7,false);
        withoutWin(13,true);
        losslessLongSearch();
        hard(room(72,"Strike_G"),false);
        hard(room(49,"Dagger Throw"),true);
        System.out.println("PassReuseTest passed");
    }
}
