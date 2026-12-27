package sts1solver.fast.vanilla;

/** Check the complete numeric scheduler with no game or replay callback. */
public final class AdaptiveBattleTest {
    private static State fight(int price) {
        State s=new State();
        s.player.hp=64;
        s.player.maxHp=80;
        Unit enemy=new Unit(72);
        enemy.species=enemy.id="Cultist";
        enemy.enemy=new int[]{EnemyCatalog.CULTIST,6};
        enemy.nextMove=1;
        enemy.moves.add(1);
        enemy.intent="ATTACK";
        enemy.attack=6;
        s.enemies=new Unit[]{enemy};
        for(int i=0;i<5;i++) s.hand.add(s.create("Strike_R",false));
        s.belt(1);
        s.potions[0]="Strength Potion";
        s.potency[0]=2;
        s.price[0]=price;
        return s;
    }
    private static BattlePlanner run(State s,boolean sliced) {
        State original=s.copy();
        BattlePlanner job=new BattlePlanner(s);
        assert !job.advance(Long.MAX_VALUE,System.nanoTime()-1);
        assert job.generated()==0;
        BattlePlanner.Result prior=null;
        while(!job.advance(sliced?System.nanoTime()+250000:Long.MAX_VALUE,Long.MAX_VALUE)) {
            int work=job.generated();
            assert !job.advance(System.nanoTime()-1,Long.MAX_VALUE);
            assert job.generated()==work;
            if(prior!=null) assert compare(job.best(),prior)<=0;
            prior=job.best();
        }
        assert job.invalid()==0 : job.failure();
        assert s.same(original) && job.initial().same(original);
        assert job.pass()>4 && job.best()!=null;
        assert job.tacticalPasses()==2;
        Combat replay=new Combat(original);
        for(Move move:job.best().moves) replay.step(move,true);
        assert original.won() && original.player.hp==job.best().hp;
        assert original.consumed==job.best().used && original.potionPrice==job.best().price;
        return job;
    }
    private static int compare(BattlePlanner.Result a,BattlePlanner.Result b) {
        return a.order.compare(a.loss,a.price,a.used,a.goldDelta,a.turn,
                b.loss,b.price,b.used,b.goldDelta,b.turn);
    }
    private static void beforeVictory() {
        // More than 224 physical orders survive the third attack. None
        // can avoid the lethal turn end, even in the additional passes.
        State s=fight(0);
        s.player.hp=1;
        s.belt(0);
        s.enemies=new Unit[]{s.enemy(0),s.enemy(0).copy()};
        State original=s.copy();
        BattlePlanner job=new BattlePlanner(s);
        while(!job.advance(System.nanoTime()+200000,Long.MAX_VALUE)) {
            assert job.best()==null;
        }
        // Eight normal widths plus one rescue cannot account for this
        // many passes. A failed trial must not stop the regular schedule.
        assert job.pass()>9 : job.pass();
        assert job.tacticalPasses()==2;
        assert job.finished() && job.best()==null && job.invalid()==0;
        assert original.same(s);
        BattlePlanner whole=new BattlePlanner(s);
        assert whole.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        assert job.generated()==whole.generated() && job.expanded()==whole.expanded()
                && job.steps()==whole.steps() && job.pass()==whole.pass();
    }
    public static void main(String[] args) {
        beforeVictory();
        // At most three strikes per turn. To kill on turn three, all
        // nine strikes need the strength bonus, saving one six-HP hit.
        BattlePlanner job=run(fight(4),true),whole=run(fight(4),false);
        assert job.orderWork()==0 && whole.orderWork()==0;
        BattlePlanner.Result first=job.best();
        assert first.loss==12 && first.price==4 && first.moves.get(0).kind==Move.DRINK;
        assert first.moves.toString().equals(whole.best().moves.toString());
        assert job.generated()==whole.generated() && job.expanded()==whole.expanded()
                && job.steps()==whole.steps();
        assert !job.finished();
        int count=job.generated();
        job.resume();
        assert job.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        assert job.generated()>count && compare(job.best(),first)<=0;
        assert job.tacticalPasses()==2;
        // Mixed cards in an imminent shuffle get one extra bounded pass.
        State mixed=fight(4);
        mixed.discard.add(mixed.create("Defend_R",false));
        BattlePlanner sliced=run(mixed,true),direct=run(mixed,false);
        int work=sliced.orderWork();
        assert work>0 && work<=96*800 && work==direct.orderWork();
        assert sliced.generated()==direct.generated() && sliced.steps()==direct.steps();
        assert sliced.best().moves.toString().equals(direct.best().moves.toString());
        sliced.resume();
        assert sliced.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        assert sliced.orderWork()==work;
        // Equal adjusted loss must preserve the bottle.
        BattlePlanner.Result saved=run(fight(6),false).best();
        assert saved.loss==18 && saved.used==0;
        State easy=fight(0);
        easy.discard.add(easy.create("Defend_R",false));
        easy.player.hp=easy.player.maxHp;
        easy.enemies[0].hp=6;
        job=new BattlePlanner(easy);
        assert job.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        assert job.pass()==1 && job.best().loss==0 && job.best().used==0;
        assert job.tacticalPasses()==0 && job.orderWork()==0;
        System.out.println("AdaptiveBattleTest passed");
    }
}
