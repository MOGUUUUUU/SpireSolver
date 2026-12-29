package sts1solver.fast.vanilla;

import java.util.ArrayList;
import sts1solver.fast.CombatRng;
import sts1solver.fast.VictoryOrder;
import sts1solver.fast.vanilla.SearchMemory.Match;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;

/** Vary potion timing without changing physical card order. */
public final class DominanceTest {
    private static State fight(int target) {
        State s=new State();
        s.player.hp=29; s.player.maxHp=30;
        s.energy=5;
        Unit m=new Unit(target);
        m.species=m.id="Cultist";
        m.enemy=new int[]{EnemyCatalog.CULTIST,1000}; m.nextMove=1; m.moves.add(1);
        m.attack=1000; m.intent="ATTACK"; s.enemies=new Unit[]{m};
        for(String id:new String[]{"Bloodletting","Strike_R","Flex","Hemokinesis"})
            s.hand.add(s.create(id,false));
        s.belt(2);
        s.potions[0]="BloodPotion"; s.potency[0]=20; s.price[0]=1;
        s.potions[1]="Energy Potion"; s.potency[1]=2;
        return s;
    }
    private static State step(State s,Move move) {
        Combat c=new Combat(s.copy());
        c.step(move,true);
        return c.s;
    }
    private static SearchMemory cache(State root) {
        SearchMemory memory=new SearchMemory(1<<24);
        new BattlePlanner(root).startDepth(memory,false);
        return memory;
    }
    private static void collision() {
        State root=fight(70);
        Move play=Move.play(0,-1),drink=Move.drink(0,-1);
        State low=step(step(root,drink),play),high=step(step(root,play),drink);
        assert low.player.hp==27 && high.player.hp==30;
        assert !low.same(high) && low.hash()!=high.hash();
        SearchMemory m=cache(root);
        int hash=m.hash(low);
        assert m.monotoneHp && hash==m.hash(high);
        m.remember(low,hash);
        assert !m.closed(high,hash);
        m.remember(high,hash);
        assert m.closed(low,hash) && m.hpHits==1;
        assert m.closed(high.copy(),hash) && m.hpHits==1;
        // Even a forced 32-bit collision still needs every other field.
        State s=low.copy(); s.player.block++; assert !m.closed(s,hash);
        s=low.copy(); s.player.maxHp++; assert !m.closed(s,hash);
        s=low.copy(); s.enemy(0).hp--; assert !m.closed(s,hash);
        s=low.copy(); s.misc=new CombatRng(2,1,0); assert !m.closed(s,hash);
        s=low.copy(); s.relicRng.random(9); assert !m.closed(s,hash);
        s=low.copy(); s.counter(PEN_NIB.id,2); assert !m.closed(s,hash);
        s=low.copy(); s.policy[1]=-1; assert !m.closed(s,hash);
        s=low.copy(); s.price[1]++; assert !m.closed(s,hash);
        s=low.copy(); s.used=0; assert !m.closed(s,hash);
        s=low.copy(); s.growthHp++; assert !m.closed(s,hash);
        s=low.copy(); s.growth=s.growth.with("growth.FEED",9); assert !m.closed(s,hash);
        s=low.copy(); s.brewed=2; assert !m.closed(s,hash);
        s=low.copy(); s.playedCards.clear(); assert !m.closed(s,hash);
        s=low.copy(); s.edit(2).name="another"; assert !m.closed(s,hash);
        s=low.copy(); s.edit(2).name=null; assert !m.closed(s,hash);
        s=low.copy(); s.hand.add(s.create("Strike_R",false));
        m.remember(s,hash);
        int last=s.hand.n-1;
        int serial=s.hand.a[0]; s.hand.a[0]=s.hand.a[last]; s.hand.a[last]=serial;
        assert !m.closed(s,hash);
    }
    private static void exactOnly(State s) {
        SearchMemory m=cache(s);
        State low=s.copy();
        low.player.hp--;
        int hash=m.hash(s);
        m.remember(s,hash);
        assert !m.monotoneHp && m.closed(s.copy(),hash) && !m.closed(low,hash);
    }
    private static void thresholds() {
        for(String id:new String[]{RED_SKULL.id,MEAT_ON_THE_BONE.id,LIZARD_TAIL.id,DEAD_BRANCH.id}) {
            State s=fight(25);
            s.counter(id,-1);
            exactOnly(s);
        }
        State s=fight(25); ItemFlags.set(s,ItemFlags.SKULL,true); exactOnly(s);
        s=fight(25); s.potions[0]="FairyPotion"; s.policy[0]=-1; exactOnly(s);
        s=fight(25); s.enemy(0).enemy[0]=EnemyCatalog.HEXAGHOST; exactOnly(s);
        s=fight(25); s.enemy(0).enemy[0]=EnemyCatalog.UNKNOWN; exactOnly(s);
        for(String id:new String[]{"Discovery","Bite","Feed"}) {
            s=fight(25);
            s.hand.add(s.create(id,false));
            exactOnly(s);
        }
    }
    private static void rounds() {
        State s=fight(70);
        SearchMemory m=cache(s);
        int hash=m.hash(s);
        m.remember(s,hash,7,true);
        assert m.lookup(s,hash,7)==Match.DEFERRED && !m.closed(s,hash);
        assert m.lookup(s,hash,8)==Match.MISS;
        m.remember(s,hash);
        assert m.lookup(s,hash,8)==Match.CLOSED && m.closed(s,hash);
        assert m.reserve(m.budget-m.bytes);
        m.poll();
        m.clear();
        assert m.bytes==0 && m.lookup(s,hash,7)==Match.MISS;
    }

    private int candidates,best=-1,used,price;
    // The enemy's first attack is lethal. No picker occurs in this hand.
    private void enumerate(State s) {
        assert s.turn==1;
        ArrayList<Move> moves=new ArrayList<>();
        BattlePlanner.legalMoves(new Combat(s),moves,false);
        for(Move move:moves) {
            State next=step(s,move);
            candidates++;
            if(next.won()) {
                int hp=ItemRules.victoryHp(next);
                if(best<0 || VictoryOrder.HP_FIRST.compare(-hp,next.potionPrice,next.consumed,0,0,
                        -best,price,used,0,0)<0) {
                    best=hp; price=next.potionPrice; used=next.consumed;
                }
            } else if(!next.lost() && !next.ended) enumerate(next);
        }
    }
    private static void coverage(int target) {
        State root=fight(target),original=root.copy();
        DominanceTest oracle=new DominanceTest();
        oracle.enumerate(root);
        for(int cap:new int[]{0,4096,65536,1<<24}) {
            BattlePlanner p=new BattlePlanner(root);
            DepthSearch d=p.startDepth(new SearchMemory(cap),false);
            for(int stop=1;!p.advanceTo(stop);stop+=13) {
                assert !p.exhausted() && p.generated()==stop;
                if(stop>150000) throw new AssertionError(d.counters());
            }
            assert p.exhausted() && d.invalid==0 && d.parked==d.reopened:d.counters();
            assert d.memory.bytes==0 && d.memory.highWater<=cap && root.same(original);
            if(oracle.best<0) {
                assert p.best()==null;
                if(cap==(1<<24)) {
                    assert d.memory.deferredHits>0 && d.memory.hpHits>0:d.counters();
                    assert d.generated-d.restored<oracle.candidates:d.counters();
                }
            } else {
                Combat replay=new Combat(original.copy());
                for(Move move:p.best().moves) replay.step(move,true);
                assert replay.s.won() && ItemRules.victoryHp(replay.s)==oracle.best;
                assert replay.s.consumed==oracle.used && replay.s.potionPrice==oracle.price;
            }
        }
    }
    public static void main(String[] args) {
        collision();
        thresholds();
        rounds();
        coverage(70);
        coverage(15);
        coverage(25);
    }
}
