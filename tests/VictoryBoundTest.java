package sts1solver.fast.vanilla;

import java.util.ArrayList;
import sts1solver.fast.VictoryOrder;
import sts1solver.fast.vanilla.BattlePlanner.Path;
import sts1solver.fast.vanilla.BattlePlanner.Result;

/** Witnesses here come from the interpreter without pruning or a search cache. */
public final class VictoryBoundTest {
    private static State room(int hp,String... hand) {
        State s=new State();
        s.player.hp=8;
        s.player.maxHp=30;
        s.energy=6;
        Unit m=new Unit(hp);
        m.species=m.id="Cultist";
        m.enemy=new int[]{EnemyCatalog.CULTIST,1000};
        m.nextMove=1;
        m.moves.add(1);
        m.attack=1000;
        m.intent="ATTACK";
        s.enemies=new Unit[]{m};
        for(String id:hand) s.hand.add(s.create(id,false));
        return s;
    }
    private static State step(State s,Move m) {
        Combat c=new Combat(s.copy());
        c.step(m,true);
        return c.s;
    }
    private static void cards() {
        State root=room(50,"Reaper");
        VictoryBound b=new VictoryBound(root);
        State post=step(root,Move.play(0,-1));
        assert post.exhaust.n==1 && post.player.hp==12 && b.hp(post,1)==12;
        post.discard.add(post.exhaust.pop());
        assert b.hp(post,1)==30;
        post.exhaust.add(post.discard.pop());
        int copy=post.copyCard(1,false);
        post.limbo.add(copy);
        assert b.hp(post,1)==30;
        post.exhaust.add(post.limbo.pop());
        assert b.hp(post,1)==12;

        root=room(50,"Reaper","Exhume");
        b=new VictoryBound(root);
        post=step(root,Move.play(0,-1));
        assert post.exhaust.n==1 && b.hp(post,1)==30;
        post=step(post,Move.play(0,-1));
        assert post.hand.n==1 && b.hp(post,1)==30;
        post=step(post,Move.play(0,-1));
        assert post.player.hp==16 && b.hp(post,1)==16;

        root=room(50,"Reaper","Night Terror");
        b=new VictoryBound(root);
        post=step(step(root,Move.play(1,-1)),Move.play(0,-1));
        assert post.exhaust.contains(1) && post.player.has("Night Terror") && b.hp(post,1)==30;

        root=room(50,"Inflame");
        root.counter("Bird Faced Urn",0);
        b=new VictoryBound(root);
        assert b.hp(root,1)==30;
        post=step(root,Move.play(0,-1));
        assert post.player.hp==10 && b.hp(post,1)==10;
        root=room(50,"Self Repair");
        post=step(root,Move.play(0,-1));
        assert post.player.hp==8 && post.player.power("Repair")==7;
        assert new VictoryBound(root).hp(post,1)==15;
        root=room(50,"Feed");
        assert new VictoryBound(root).hp(root,3)==33;
        root.hand.add(root.create("HandOfGreed",false));
        assert new VictoryBound(root).hp(root,3)==33;
        root.counter("Strange Spoon",0);
        assert new VictoryBound(root).hp(root,3)==39;
        root=room(50,"Feed","Double Tap");
        assert new VictoryBound(root).hp(root,3)==39;
        post=step(root,Move.play(0,0));
        assert new VictoryBound(root).hp(post,3)==8;
    }
    private static void healing() {
        State s=room(30);
        s.player.maxHp=80;
        s.player.set("Regeneration",2);
        s.belt(2);
        s.potions[0]="Regen Potion"; s.potency[0]=3;
        s.potions[1]="BloodPotion"; s.potency[1]=10;
        s.counter("Magic Flower",0);
        s.counter("Toy Ornithopter",0);
        VictoryBound b=new VictoryBound(s);
        // Regeneration heals 8+6+5+3+2 after the stacks combine.
        assert b.hp(s,1)==8+24+12+16;
        State post=step(step(s,Move.drink(0,-1)),Move.drink(1,-1));
        assert post.player.hp==36 && b.hp(post,1)==60;
        post.player.remove("Regeneration");
        assert b.hp(post,1)==36;
        s.policy[0]=-1;
        assert new VictoryBound(s).hp(s,1)==8+5+12+8;

        s=room(30);
        s.player.maxHp=60;
        s.counter("Lizard Tail",-1);
        s.belt(1);
        s.potions[0]="FairyPotion"; s.policy[0]=-1; s.potency[0]=30;
        b=new VictoryBound(s);
        assert b.hp(s,1)==30;
        post=s.copy();
        post.counter("Lizard Tail",-2);
        assert b.hp(post,1)==18;
        post.potions[0]=null;
        assert b.hp(post,1)==8;
        s.counter("Mark of the Bloom",0);
        assert new VictoryBound(s).hp(s,1)==8;
    }
    private static void price() {
        State s=room(6,"Strike_R");
        s.belt(1);
        s.potions[0]="BloodPotion"; s.potency[0]=20;
        Move kill=Move.play(0,0);
        Result dry=new Result(s,step(s,kill),new Path(null,kill),0,VictoryOrder.HP_FIRST);
        assert dry.hp==8 && dry.used==0;
        s.price[0]=6;
        assert new VictoryBound(s).excludes(s,dry);
        s.price[0]=5;
        assert !new VictoryBound(s).excludes(s,dry);
        s.price[0]=9;
        s.policy[0]=1; s.required=1;
        assert !new VictoryBound(s).excludes(s,dry);
        State drank=step(s,Move.drink(0,-1));
        assert drank.used==1 && drank.potionPrice==0;
        Result forced=new Result(s,step(drank,kill),new Path(new Path(null,Move.drink(0,-1)),kill),
                0,VictoryOrder.HP_FIRST);
        assert forced.hp==14 && forced.used==1 && new VictoryBound(s).excludes(s,forced);
        s.enemy(0).enemy[0]=EnemyCatalog.UNKNOWN;
        assert !new VictoryBound(s).excludes(s,forced);
    }

    private final State root;
    private final VictoryBound bound;
    private final VictoryOrder order;
    private final ArrayList<Result> wins=new ArrayList<>();
    private final ArrayList<State> ancestors=new ArrayList<>();
    private int checks;

    private VictoryBoundTest(State s,VictoryOrder order) {
        this.order=order;
        root=s;
        bound=new VictoryBound(s);
    }

    // Enumerate one-turn continuations. Each win witnesses a reachable
    // score at every ancestor, even at the last picker on a given action.
    private void enumerate(State s,Path path) {
        if(s.won()) {
            Result win=new Result(root,s,path,s.gold-root.gold,order);
            for(State a:ancestors) {
                assert bound.hp(a,VictoryBound.kills(a))>=root.player.hp-win.victoryLoss:a;
                for(Result old:wins) {
                    if(win.order.compare(win.victoryLoss,win.price,win.used,win.goldDelta,0,win.growthHp,
                            old.victoryLoss,old.price,old.used,old.goldDelta,0,old.growthHp)>=0) continue;
                    assert !bound.excludes(a,old):a+" reachable via "+win.moves+" better than "+old.moves;
                    checks++;
                }
            }
            for(Result old:wins) if(old.victoryLoss==win.victoryLoss && old.price==win.price &&
                    old.used==win.used && old.goldDelta==win.goldDelta && old.growthHp==win.growthHp) return;
            wins.add(win);
            return;
        }
        if(s.ended || s.lost() || s.turn!=root.turn) return;
        ancestors.add(s);
        ArrayList<Move> moves=new ArrayList<>();
        BattlePlanner.legalMoves(new Combat(s),moves,false);
        for(Move base:moves) {
            int[] ranks=new int[0];
            do {
                Combat c=new Combat(s.copy());
                Move action=base.with(ranks);
                c.step(action,true);
                enumerate(c.s,new Path(path,action));
                ranks=c.choices.next();
            } while(ranks!=null);
        }
        ancestors.remove(ancestors.size()-1);
    }
    private static int witnesses(State s) {
        return witnesses(s,VictoryOrder.HP_FIRST)+witnesses(s,VictoryOrder.GOLD_FIRST);
    }
    private static int witnesses(State s,VictoryOrder order) {
        State copy=s.copy();
        VictoryBoundTest proof=new VictoryBoundTest(s,order);
        proof.enumerate(s,null);
        // Compare against the complete set of achievable incumbent scores,
        // including those first encountered after a promising continuation.
        proof.checks=0;
        proof.enumerate(s,null);
        assert s.same(copy) && proof.wins.size()>1:s;
        return proof.checks;
    }
    public static void main(String[] args) {
        cards();
        healing();
        price();
        State s=room(6,"Strike_R","Feed","HandOfGreed","Reaper","Exhume");
        s.enemies=new Unit[]{s.enemy(0),s.enemy(0).copy()};
        s.counter("Bloody Idol",0);
        int checks=witnesses(s);
        s=room(6,"Strike_R","Self Repair","Bandage Up","Bite");
        s.belt(2);
        s.potions[0]="BloodPotion"; s.potency[0]=20; s.price[0]=5;
        s.potions[1]="Fruit Juice"; s.potency[1]=5; s.price[1]=8;
        s.counter("Meat on the Bone",0);
        s.counter("FaceOfCleric",0);
        checks+=witnesses(s);
        s=room(7,"Strike_R","Reaper","True Grit","Bandage Up","Exhume");
        s.upgrade(3);
        s.counter("Magic Flower",0);
        checks+=witnesses(s);
        s=room(6,"Strike_R","Bloodletting","Offering","Bite");
        s.player.hp=3;
        s.player.maxHp=60;
        s.counter("Lizard Tail",-1);
        s.belt(1);
        s.potions[0]="FairyPotion"; s.potency[0]=30; s.policy[0]=-1; s.price[0]=7;
        checks+=witnesses(s);
        assert checks>20000:checks;
    }
}
