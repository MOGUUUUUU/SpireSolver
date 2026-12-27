package sts1solver.fast;

import java.util.Arrays;
import java.util.Random;

import static sts1solver.fast.PhasePlanner.*;
import static sts1solver.fast.TurnPlanner.*;

/** Re-execute beam proposals from a cold, independent numerical snapshot. */
public final class PhaseKernelTest {
    private static Input input() {
        Input in=new Input();
        in.hp=80; in.energy=in.recharge=3; in.enemies=1; in.enemyHp=80;
        in.handSize=5;
        in.frames[0]=new Frame();
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[3]=new Card(BASH,2,8,0,2,true,false);
        in.cards[4]=new Card(SLIMED,1,0,0,0,false,true);
        in.statusToken=4;
        in.cards[5]=new Card(CLEAVE,1,38,0,0,false,false);
        in.cards[6]=new Card(RANDOM_HITS,1,40,0,4,false,false);
        in.cards[7]=new Card(INERT,-2,0,0,0,false,false);
        in.hand=new int[]{1};
        in.draw=new int[]{7,7,7,1,6,7,7,7,7,5};
        in.discard=new int[0];
        in.cardRandom=new CombatRng(918914L,6123L,15).start();
        return in;
    }
    private static Position play(PhaseKernel kernel,Position p,int move) {
        int[] options=new int[CombatKernel.MAX_MOVES];
        int n=kernel.moves(p,options),i=0;
        while(i<n && options[i]!=move) i++;
        assert i<n;
        Position out=new Position();
        long steps=kernel.in.kernelSteps;
        if(!kernel.step(p,out,move)) throw new AssertionError("Refused "+move);
        assert kernel.in.kernelSteps==steps+1;
        return out;
    }

    /** Both ordinary passes fail on this small synthetic boss. The same
     * last pre-split hand admits another ordering that wins on one HP. */
    private static void continuation() {
        Input in=input();
        in.hp=50; in.enemyHp=105;
        in.cards[5]=in.cards[6]=in.cards[7]=null;
        in.hand=new int[]{1,1,2,2,3}; in.draw=new int[]{1,2,1,2,1};
        Random r=new Random(137918L);
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=r.nextLong();
        CombatRng ai=new CombatRng(r.nextLong(),r.nextLong(),0);
        SlimeTurns turns=new SlimeTurns(10,4,38,ai);
        PhasePlanner basic=new PhasePlanner(in,turns,turns.start(),105,Long.MAX_VALUE,600000,21,false);
        Proposal lost=basic.plan(128);
        assert !lost.win && !lost.truncated;
        basic.fillCheckpoints();
        int[] prior=lost.moves.clone();
        PhasePlanner diverse=basic.nextPass(Long.MAX_VALUE,180000,21,false);
        diverse.preferDeckDiversity();
        Proposal alternative=diverse.plan(80);
        assert !alternative.win && !alternative.truncated;
        PhaseContinuation rest=new PhaseContinuation(diverse,lost,true);
        assert rest.hasNext() && rest.best()==lost && !rest.advance(System.nanoTime()-1);
        assert rest.generated()==0 && rest.expanded()==0;
        long before=in.kernelSteps;
        while(!rest.advance(System.nanoTime()+500000L)) {
            int count=rest.generated();
            assert !rest.advance(System.nanoTime()-1) && rest.generated()==count;
        }
        Proposal win=rest.best();
        assert win.win && win.loss==49 && win.generated==rest.generated();
        assert win.expanded==rest.expanded() && in.kernelSteps>before;
        assert Arrays.equals(prior,lost.moves) && !lost.win;
        SlimeTurns cold=new SlimeTurns(10,4,38,ai);
        PhaseKernel kernel=new PhaseKernel(in,cold,cold.start(),105);
        Position state=kernel.root();
        for(int i=0;i<win.moves.length;i++) {
            equal(win.checkpoints[i],state,turns,cold);
            state=play(kernel,state,win.moves[i]);
        }
        assert state.hp==0 && state.loss==win.loss;
        while(rest.hasNext()) {
            int generated=rest.generated();
            if(!rest.advance(Long.MAX_VALUE)) throw new AssertionError("unexpected yield");
            assert rest.generated()>generated && rest.best().win && rest.best().loss<=win.loss;
        }
        int total=rest.generated();
        assert total<=1000000 && rest.advance(Long.MAX_VALUE) && total==rest.generated();
    }
    private static void energyAndWhitelist() {
        Wave wave=new Wave();
        wave.n=1; wave.kind[0]=SMALL_SPIKE;
        Input in=input();
        in.hand=new int[0]; in.draw=new int[]{1,1,1};
        in.enemyHp=18; in.recharge=1; in.energized=1; in.energizedBlue=1;
        PhasePlanner planner=new PhasePlanner(in,(prior,changes)->wave,wave,18,Long.MAX_VALUE,1000,1,false);
        Proposal win=planner.plan(8);
        assert win.win && win.round==1 && win.moves.length==4 && win.moves[0]==END;
        Position next=play(planner,planner.root(),END);
        assert next.energy()==3 && next.energized()==0 && next.energizedBlue()==0;
        assert play(planner,next,END).energy()==1;
        for(int i=1;i<win.moves.length;i++) next=play(planner,next,win.moves[i]);
        assert next.hp==0;
        in.cards[8]=new Card(BARRAGE,1,4,0,0,true,false);
        in.hand=new int[]{8};
        try {
            new PhasePlanner(in,(prior,changes)->wave,wave,18,Long.MAX_VALUE,1000,1,false);
            throw new AssertionError("unsupported attack treated as an ordinary strike");
        } catch(IllegalArgumentException expected) {
            assert expected.getMessage().contains("Unsupported split card");
        }
    }
    private static void neighboringSlots() {
        Input in=input();
        in.enemies=2;
        in.enemyHp=42 | 42<<8;
        in.hand=new int[]{3,2};
        in.block=998;
        in.vulnerable=254 | 3<<8;
        Wave wave=new Wave();
        wave.n=2; wave.kind[0]=SMALL_ACID; wave.kind[1]=SMALL_SPIKE;
        PhaseKernel kernel=new PhaseKernel(in,(prior,changes)->wave,wave,in.enemyHp);
        Position root=kernel.root();
        assert !kernel.step(root,new Position(),code(0,3,0,-1,0));
        Position second=play(kernel,root,code(0,3,1,-1,0));
        assert second.enemyVulnerable(0)==254 && second.enemyVulnerable(1)==5;
        assert play(kernel,second,code(0,2,-1,-1,0)).block()==999;
        assert root.block()==998 && root.enemyVulnerable(1)==3;
        // The lethal hit removes the target before the debuff could overflow.
        in.enemyHp=3 | 42<<8;
        kernel=new PhaseKernel(in,(prior,changes)->wave,wave,in.enemyHp);
        Position lethal=play(kernel,kernel.root(),code(0,3,0,-1,0));
        assert lethal.enemy(0)==0 && lethal.enemyVulnerable(0)==254 && lethal.enemyVulnerable(1)==3;
    }
    private static void fourSlots() {
        Input in=input();
        SlimeTurns ai=new SlimeTurns(20,4,38,new CombatRng(89121L,8274L,7));
        PhaseKernel k=new PhaseKernel(in,ai,ai.start(),150);
        Position start=k.root();
        assert !k.step(start,start,END) && !k.step(start,new Position(),code(0,1,1,-1,0));
        assert !k.step(start,new Position(),code(0,1,0,0,0));
        assert !k.step(start,new Position(),code(FIRE,0,0,-1,0));
        assert !k.step(start,new Position(),code(0,2,0,-1,0));
        Position hurt=play(k,start,code(0,1,0,-1,0));
        assert hurt.splitting(0) && !start.splitting(0) && hurt.enemy(0)==74;
        Position large=play(k,hurt,END);
        assert large.count()==2 && large.kind(0)==SPIKE && large.kind(1)==ACID;
        assert large.enemy(0)==74 && large.enemy(1)==74 && large.discardCount()==1;
        Position all=play(k,play(k,large,code(0,5,-1,-1,0)),END);
        assert all.count()==4 && all.kind(0)==SMALL_SPIKE && all.kind(3)==SMALL_ACID;
        for(int i=0;i<4;i++) assert all.enemy(i)==36;
        Position right=play(k,all,code(1,1,3,-1,0));
        assert right.enemy(3)==30 && right.enemy(0)==36;
        Position won=play(k,all,code(0,6,-1,-1,0));
        assert won.hp==0 && won.cardRolls()==4 && won.loss()==0 && won.round()==2;
        assert all.cardRolls()==0 && !k.step(won,new Position(),END);
        Position wait=play(k,start,END);
        assert wait.count()==1 && wait.discardCount()==6 && ai.aiAfter(wait).counter()==7;
        assert ai.aiAfter(large).counter()==9 && ai.aiAfter(all).counter()==14;
        assert play(k,hurt,END).wave==large.wave;
    }

    private static void equal(Position a,Position b,SlimeTurns original,SlimeTurns cold) {
        assert a.round()==b.round() && a.loss()==b.loss() && a.energy()==b.energy();
        assert a.used==b.used && a.strength()==b.strength() && a.block()==b.block();
        assert a.hp==b.hp && a.maxHp==b.maxHp && a.vulnerable==b.vulnerable && a.weak==b.weak;
        assert a.playerWeak==b.playerWeak && a.frail==b.frail && a.tookSlam==b.tookSlam;
        assert a.hand==b.hand && a.d0==b.d0 && a.d1==b.d1 && a.d2==b.d2;
        assert a.x0==b.x0 && a.x1==b.x1 && a.x2==b.x2 && a.shuffle==b.shuffle;
        assert a.n==b.n && a.draw==b.draw && a.discard==b.discard && a.count()==b.count();
        assert a.cardRolls()==b.cardRolls() && a.cardRandom().first==b.cardRandom().first &&
                a.cardRandom().second==b.cardRandom().second;
        assert Arrays.equals(a.wave.kind,b.wave.kind) && Arrays.equals(a.wave.move,b.wave.move);
        assert Arrays.equals(a.wave.hit,b.wave.hit) && Arrays.equals(a.wave.status,b.wave.status);
        CombatRng x=original.aiAfter(a),y=cold.aiAfter(b);
        assert x.first()==y.first() && x.second()==y.second() && x.counter()==y.counter();
    }
    private static void resume() {
        Wave w=new Wave();
        w.n=3;
        w.kind[0]=SPIKE; w.move[0]=3;
        w.kind[1]=SMALL_ACID; w.move[1]=2;
        w.kind[2]=SMALL_ACID; w.move[2]=1;
        CombatRng rng=new CombatRng(48932L,8349912L,78);
        SlimeTurns turns=new SlimeTurns(20,rng,w,new int[]{1,2,1});
        Input in=input();
        in.enemies=3; in.strength=3; in.hand=new int[]{8,9};
        in.enemyHp=20 | 24<<8 | 24<<16;
        in.weak=2; in.vulnerable=1;
        in.cards[8]=new Card(LEG_SWEEP,1,0,11,3,true,true);
        in.cards[9]=new Card(UPPERCUT,2,13,0,2,true,false);
        PhaseKernel k=new PhaseKernel(in,turns,turns.start(),40 | 30<<8 | 30<<16);
        Position root=k.root();
        assert turns.aiAfter(root).counter()==78 && root.splitting(0);
        Position leg=play(k,root,code(0,8,1,-1,0));
        assert leg.enemyWeak(1)==3 && leg.block()==11 && leg.enemy(1)==24;
        Position hit=play(k,leg,code(0,9,2,-1,0));
        assert hit.enemyWeak(2)==2 && hit.enemyVulnerable(2)==2 && hit.enemy(2)==8;
        Position wave=play(k,hit,END);
        assert wave.count()==4 && wave.loss()==4 && wave.enemy(3)==8;
        assert wave.enemyWeak(0)==0 && wave.enemyWeak(1)==0 && wave.enemyVulnerable(0)==0;
        assert wave.enemyWeak(2)==2 && wave.enemyWeak(3)==1 && wave.enemyVulnerable(3)==1;
        assert turns.aiAfter(root).counter()==78 && turns.aiAfter(wave).counter()>=83;
        assert root.enemyWeak(1)==0 && root.enemyWeak(2)==0;
        w.kind[1]=ACID;
        try {
            new SlimeTurns(20,rng,w,new int[3]);
            throw new AssertionError("five possible descendants");
        } catch(IllegalArgumentException expected) { /* outside the four-slot model */ }
    }
    private static int steps,shuffles,wins;
    private static void trial(int seed) {
        Random r=new Random(seed*31771L);
        Input in=input();
        in.enemyHp=100;
        int[] deck={1,1,1,1,1,2,2,2,2,3,1,2};
        if((seed&1)!=0) {
            in.cards[5]=new Card(CLEAVE,1,11,0,0,false,false);
            in.cards[6]=new Card(RANDOM_HITS,1,4,0,4,false,false);
            in.cards[8]=new Card(POMMEL,1,9,0,2,true,false);
            in.cards[9]=new Card(ENERGY,0,0,0,2,false,true);
            deck[2]=5; deck[3]=6; deck[7]=8; deck[9]=9;
            if((seed&2)!=0) {
                in.cards[10]=new Card(UPPERCUT,2,13,0,2,true,false);
                in.cards[11]=new Card(NEUTRALIZE,0,3,0,1,true,false);
                deck[0]=10; deck[6]=11;
            }
        } else in.cards[5]=in.cards[6]=null; // Include the packed basic-deck search.
        for(int i=deck.length;i>1;i--) {
            int j=r.nextInt(i),t=deck[j]; deck[j]=deck[i-1]; deck[i-1]=t;
        }
        in.hand=Arrays.copyOf(deck,5);
        in.draw=Arrays.copyOfRange(deck,5,deck.length);
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=r.nextLong();
        CombatRng rng=new CombatRng(r.nextLong(),r.nextLong(),seed);
        SlimeTurns first=new SlimeTurns(seed%21,4,35,rng);
        PhasePlanner p=new PhasePlanner(in,first,first.start(),100,Long.MAX_VALUE,60000,21,false);
        if(seed%4==0) p.prepareSplit();
        Proposal result=p.plan(26);
        assert result.moves!=null;
        p.fillCheckpoints();
        SlimeTurns cold=new SlimeTurns(seed%21,4,35,rng);
        PhaseKernel k=new PhaseKernel(in,cold,cold.start(),100);
        Position state=k.root();
        for(int i=0;i<result.moves.length;i++) {
            equal(result.checkpoints[i],state,first,cold);
            state=play(k,state,result.moves[i]);
            steps++;
        }
        // A lethal attack freezes the native manager during this round.
        // The last decision and the terminal state have the same turn.
        assert state.loss()==result.loss && state.round()==result.round && state.used==result.used;
        if(!result.win) {
            Position prior=result.checkpoints[result.moves.length-1];
            assert state.shuffleCount()==prior.shuffleCount() && state.block()==0;
        }
        assert (state.hp==0)==result.win;
        if(result.win) wins++;
        shuffles+=state.shuffleCount();
    }
    private static void forecastIsolation() {
        Wave start=new Wave(),shared=new Wave(),splitA=new Wave(),splitB=new Wave();
        start.n=shared.n=1;
        splitA.n=splitB.n=2;
        int[] calls=new int[2];
        Forecast a=(from,changes)->{
            calls[0]++;
            return changes==SPLIT?splitA:from==start?shared:start;
        };
        Forecast b=(from,changes)->{
            calls[1]++;
            return changes==SPLIT?splitB:from==start?shared:start;
        };
        assert start.next(SPLIT,null)==null;
        assert start.next(SPLIT,a)==splitA;
        assert start.next(SURVIVE,a)==shared;
        assert shared.next(SPLIT,a)==splitA;
        assert shared.next(SURVIVE,a)==start;
        assert start.next(SPLIT,a)==splitA && shared.next(SPLIT,null)==splitA;
        assert calls[0]==4;

        // Both schedules reuse the same cycle objects. A cached split
        // from the previous schedule must not leak through either wave.
        assert start.next(SPLIT,b)==splitB;
        assert start.next(SURVIVE,null)==null;
        assert start.next(SURVIVE,b)==shared;
        assert shared.next(SPLIT,null)==null;
        assert shared.next(SPLIT,b)==splitB && shared.next(SPLIT,null)==splitB;
        assert start.next(SPLIT,b)==splitB && calls[1]==3;
    }

    public static void main(String[] args) {
        continuation();
        forecastIsolation();
        energyAndWhitelist();
        neighboringSlots();
        fourSlots();
        resume();
        for(int i=0;i<100;i++) trial(i);
        assert steps>1000 && shuffles>100 && wins>0 && wins<100;
        System.out.println("PhaseKernelTest OK: 100 cold replays, "+wins+" wins, "+
                steps+" steps, "+shuffles+" reshuffles");
    }
}
