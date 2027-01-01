package sts1solver.fast.vanilla;

/** Find a same-turn resource loop independently of whether a win exists. */
public final class InfiniteSearchTest {
    private static State fight(String... ids) {
        State s=new State();
        s.player.hp=s.player.maxHp=60;
        Unit m=new Unit(600);
        m.species=m.id="Cultist";
        m.enemy=new int[]{EnemyCatalog.CULTIST,12};
        m.nextMove=1;
        m.moves.add(1);
        m.attack=12;
        m.intent="ATTACK";
        s.enemies=new Unit[]{m};
        for(String id:ids) s.hand.add(s.create(id,false));
        return s;
    }

    private static InfiniteSearch.Result find(State s) {
        State original=s.copy();
        InfiniteSearch search=new InfiniteSearch(s);
        boolean done=search.advance(32768);
        assert done && !search.impossible() && search.result()!=null:
                "No witness after "+search.generated()+" for "+s;
        InfiniteSearch.Result r=search.result();
        assert r.loop.size()>0 && r.energyDelta>=0;
        assert r.setup.size()==r.setupNames.size() && r.loop.size()==r.loopNames.size();
        assert s.same(original);
        Combat c=new Combat(s.copy());
        for(Move move:r.setup) c.step(move,true);
        for(int lap=0;lap<6;lap++) {
            int energy=c.s.energy,hp=c.s.player.hp;
            Pile hand=new Pile();
            hand.copyFrom(c.s.hand);
            for(int i=0;i<r.loop.size();i++) {
                Move move=r.play(c.s,i);
                assert move.kind==Move.PLAY;
                c.step(move,true);
            }
            assert c.s.turn==s.turn && !c.s.ended && c.s.player.hp==hp;
            assert c.s.energy>=energy && c.s.hand.n==hand.n;
            for(int i=0;i<hand.n;i++) assert c.s.hand.contains(hand.a[i]);
        }
        InfiniteSearch split=new InfiniteSearch(s);
        for(int i=0;i<search.generated();i++) {
            assert !split.advance(i) && split.generated()==i && split.result()==null;
        }
        assert split.advance(search.generated()) && !split.impossible();
        assert split.result().loop.toString().equals(r.loop.toString());
        assert split.result().setup.toString().equals(r.setup.toString());
        assert s.same(original);
        return r;
    }
    private static void reject(State s) {
        State original=s.copy();
        InfiniteSearch search=new InfiniteSearch(s);
        search.advance(32768);
        assert search.result()==null:s;
        assert s.same(original);
    }
    public static void main(String[] args) {
        // Both loops work with no offensive card, power or relic.
        InfiniteSearch.Result idle=find(fight("Impatience","Impatience"));
        assert idle.damage==0 && idle.energyDelta==0 && !idle.conditional;
        InfiniteSearch.Result armor=find(fight("Finesse","Finesse"));
        assert armor.blockDelta==4 && armor.damage==0;
        find(fight("Finesse","Finesse","Body Slam"));
        State custom=fight("Sanctity","EmptyMind");
        custom.edit(1).turnCost=custom.edit(1).cost=0;
        custom.edit(2).turnCost=custom.edit(2).cost=0;
        find(custom);
        State single=fight("Slice");
        single.counter("Unceasing Top",-1);
        ItemFlags.set(single,ItemFlags.TOP,true);
        assert find(single).loop.size()==1;
        State discard=fight("Prepared","Reflex","Wound");
        discard.upgrade(2);
        InfiniteSearch.Result reflex=find(discard);
        assert reflex.loop.size()==1 && reflex.loopNames.get(0).contains("Reflex");
        State stance=fight("Adaptation","InnerPeace","Eruption");
        stance.upgrade(3);
        find(stance);
        State triple=fight("Swift Strike","Coolheaded","Coolheaded");
        triple.upgrade(2);
        triple.upgrade(3);
        triple.orbSlots=3;
        triple.orbs=new Orb[3];
        triple.counter("Sundial",0);
        assert find(triple).loop.size()==3;
        for(int k=0;k<3;k++) {
            State equal=fight("Pommel Strike","Shrug It Off");
            equal.upgrade(1); equal.counter("Sundial",k);
            InfiniteSearch.Result r=find(equal);
            assert r.energyDelta==0 && r.damage>0;
            State surplus=fight("Backflip","Backflip");
            surplus.counter("Sundial",k);
            r=find(surplus);
            assert r.energyDelta>0 && r.loop.size()>2;
        }
        State activate=fight("Wound","Wound","Wound","Wound","Purity","Master of Strategy","Impatience");
        activate.upgrade(6);
        activate.draw.add(activate.create("Impatience",false));
        for(int i=0;i<5;i++) activate.draw.add(activate.create("Wound",false));
        InfiniteSearch.Result start=find(activate);
        assert start.setupNames.toString().contains("Purity") && start.loopNames.toString().contains("Impatience");
        State cost=fight("Pommel Strike","Shrug It Off");
        cost.counter("Sundial",0); cost.energy=12;
        reject(cost);
        State finite=fight("FTL","FTL");
        finite.upgrade(1); finite.upgrade(2);
        reject(finite);
        State choker=fight("Flash of Steel","Flash of Steel");
        choker.counter("Velvet Choker",0);
        reject(choker);
        State warp=fight("Flash of Steel","Flash of Steel");
        warp.enemy(0).set("Time Warp",0);
        reject(warp);
        State pain=fight("Flash of Steel","Flash of Steel");
        pain.enemy(0).set("BeatOfDeath",1);
        reject(pain);
        State corruption=fight("Finesse","Finesse");
        corruption.player.set("Corruption",-1);
        reject(corruption);
        InfiniteSearch shortRun=new InfiniteSearch(fight("Finesse","Finesse"));
        assert !shortRun.advance(1) && !shortRun.impossible() && shortRun.result()==null;
        InfiniteSearch over=new InfiniteSearch(fight("Strike_R","Strike_R"));
        assert over.advance(100) && over.impossible() && over.result()==null;
        System.out.println("InfiniteSearchTest passed");
    }
}
