package sts1solver.fast;

import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** No search limits or transpositions in the small reference traversal. */
public final class StanceProofTest {
    private static final Card[] CARDS={null,
            new Card(MIRACLE,0,0,0,1,false,true),
            new Card(STRIKE,1,6,0,0,true,false),
            new Card(DEFEND,1,0,5,0,false,true),
            new Card(DEFEND,1,0,8,0,false,true),
            new Card(ERUPTION,1,9,0,0,true,false),
            new Card(VIGILANCE,2,0,8,0,false,true),
            new Card(VIGILANCE,2,0,12,0,false,true),
            new Card(ETHEREAL,-2,0,0,0,false,false),
            new Card(ERUPTION,2,9,0,0,true,false),
            new Card(INERT,-2,0,0,0,false,false),
            new Card(STRIKE,1,9,0,0,true,false)};

    private static Input duel() {
        Input in=new Input();
        in.enemies=1;
        in.hp=65;
        in.energy=in.recharge=3;
        in.handSize=5;
        in.stance=CALM;
        System.arraycopy(CARDS,0,in.cards,0,CARDS.length);
        Frame f=in.frames[0]=new Frame();
        f.moves[0]=2; f.attacks[0]=8; f.enrage=3;
        in.nextFrame=EnemyTurns.create(f,20,new CombatRng(11,13,0),
                new EnemyTurns.Actor(EnemyTurns.Kind.NOB,3,16,8,0,0,0));
        return in;
    }

    // Native turn-two snapshots also checked by the independent rules in
    // tools/bench/watcher. Draw is bottom-to-top. Seeds start at the NEXT
    // shuffle, after the opening has already consumed one randomLong().
    private static Input fixture(boolean first) {
        Input in=duel();
        in.enemyHp=first?89:87;
        in.hand=first?new int[]{1,2,3,4,3,5}:new int[]{1,6,2,3,2,3};
        in.draw=first?new int[]{2,3,3,2}:new int[]{4,8,3};
        in.discard=first?new int[]{6,2,4,3}:new int[]{7,2,2,2,5};
        long[] seeds=first?new long[]{-2727541060725343280L,8678760330500250863L}:
                new long[]{7570798719206152859L,-9082163533650951578L};
        System.arraycopy(seeds,0,in.seeds,0,seeds.length);
        return in;
    }

    private static StanceProof proof(Input in) {
        return new StanceProof(in,(EnemyTurns)in.nextFrame);
    }

    private static void thresholds() {
        for(boolean first:new boolean[]{true,false}) {
            Input in=fixture(first);
            EnemyTurns enemy=(EnemyTurns)in.nextFrame;
            // The production verifier releases the lazy provider on replay.
            in.nextFrame=null;
            StanceProof p=new StanceProof(in,enemy);
            assert !p.noWin(1,Long.MAX_VALUE) && p.generated==1;
            assert !p.noWin(Integer.MAX_VALUE,0);
            assert p.noWin(360000,Long.MAX_VALUE);
            assert p.expanded>0 && p.expanded<p.generated && p.generated<360000;
            assert in.frames[1]==null && in.nextFrame==null;
            // The score from the reference traversal is a strict boundary.
            in.enemyHp=first?78:81;
            assert !p.noWin(Integer.MAX_VALUE,Long.MAX_VALUE);
            in.enemyHp++;
            assert p.noWin(Integer.MAX_VALUE,Long.MAX_VALUE);
        }
    }

    private static void refuse() {
        Input in=fixture(true);
        StanceProof p=proof(in);
        in.fire=20;
        assert !p.noWin();
        in.fire=0; in.blockPotion=12;
        assert !p.noWin();
        in.blockPotion=0; in.energizedBlue=1;
        assert !p.noWin();
        in.energizedBlue=0; in.vulnerable=1;
        assert !p.noWin();
        in.vulnerable=0; in.orbs=1;
        assert !p.noWin();
        in.orbs=0; in.hp=500;
        assert !p.noWin() && p.generated==0; // no finite horizon established
        in.hp=65; in.cards[5]=new Card(EMPTY_MIND,1,0,0,2,false,true);
        assert !p.noWin();
        in.cards[5]=CARDS[5]; in.frames[0].weak=1;
        assert !p.noWin();
        in.frames[0].weak=0; in.frames[1]=new Frame();
        assert !p.noWin();
        in.frames[1]=null;
        assert !new StanceProof(in,null).noWin();
        assert !new StanceProof(in,(EnemyTurns)fixture(false).nextFrame).noWin();
    }

    private static final State[] stack=new State[64];
    private static final int[][] moves=new int[64][CombatKernel.MAX_MOVES];
    private static int minEnemy;

    private static void visit(Input in,CombatKernel k,State s,int depth) {
        if(s.loss()>=in.hp || s.enemy(0)==0) {
            minEnemy=Math.min(minEnemy,s.enemy(0));
            return;
        }
        int count=k.moves(s,moves[depth]);
        for(int i=0;i<count;i++) {
            State out=stack[depth];
            if(!k.step(s,out,moves[depth][i])) throw new AssertionError("Incomplete reference");
            visit(in,k,out,depth+1);
        }
    }

    // Exhaust different ordered physical piles, including cases in which a
    // first shuffle consumes the whole discard and a second one follows.
    private static void differential() {
        for(int i=0;i<stack.length;i++) stack[i]=new State();
        Random rng=new Random(2095801);
        int checked=0;
        for(int trial=0;trial<120;trial++) {
            Input in=duel();
            in.hp=1+rng.nextInt(22); in.enemyHp=512;
            in.stance=rng.nextInt(3); in.energy=rng.nextInt(5);
            in.block=rng.nextInt(4);
            int hand=rng.nextInt(6), draw=rng.nextInt(7);
            int discard=Math.max(0,5-hand-draw)+rng.nextInt(3);
            in.hand=new int[hand+(trial%2)];
            in.draw=new int[draw];
            in.discard=new int[discard];
            for(int[] pile:new int[][]{in.hand,in.draw,in.discard})
                for(int i=0;i<pile.length;i++) pile[i]=2+rng.nextInt(6);
            if(in.draw.length>1 && trial%3==0) in.draw[0]=8;
            if(in.hand.length>0 && trial%2==1) in.hand[0]=1;
            if(in.discard.length>0 && trial%3==1) in.discard[0]=11;
            if(in.draw.length>=3 && trial%4==0) in.draw[1]=9;
            if(in.hand.length>=2 && trial%5==0) in.hand[1]=10;
            for(int i=0;i<in.seeds.length;i++) in.seeds[i]=rng.nextLong();
            CombatKernel kernel=new CombatKernel(in);
            minEnemy=in.enemyHp;
            visit(in,kernel,kernel.root(),0);
            int maximum=in.enemyHp-minEnemy;
            if(maximum==0) continue;
            in.enemyHp=maximum;
            assert !proof(in).noWin(Integer.MAX_VALUE,Long.MAX_VALUE):"false defeat "+trial;
            in.enemyHp++;
            if(proof(in).noWin(Integer.MAX_VALUE,Long.MAX_VALUE)) checked++;
        }
        assert checked>=50:"insufficient reference coverage "+checked;
    }

    public static void main(String[] args) {
        thresholds();
        refuse();
        differential();
        System.out.println("StanceProofTest OK");
    }
}
