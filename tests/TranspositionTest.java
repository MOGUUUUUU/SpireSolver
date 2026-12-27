package sts1solver.fast;

import java.util.Arrays;
import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** Split identical faces into distinct tokens to disable duplicate-slot
 * pruning without changing the physical effects or the shuffle stream. */
public final class TranspositionTest {
    private static final Card[] pair={
            new Card(STRIKE,1,6,0,0,true,false),
            new Card(ANGER,0,6,0,0,true,false),
            new Card(POMMEL,1,9,0,1,true,false),
            new Card(SHRUG,1,0,8,0,false,true),
            new Card(DAGGER,1,9,0,0,true,false),
            new Card(SURVIVOR,1,0,8,0,false,true),
            new Card(MIRACLE,0,0,0,1,false,true)
    };

    private static Input sample(Random r,int i) {
        Input in=new Input();
        in.enemies=1;
        in.hp=1+r.nextInt(15);
        in.enemyHp=8+r.nextInt(35);
        in.handSize=3;
        in.energy=in.recharge=2;
        in.cards[1]=in.cards[6]=pair[i%pair.length];
        in.cards[2]=new Card(INERT,-2,0,0,0,false,false);
        in.cards[3]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[4]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[5]=new Card(BASH,2,8,0,2,true,false);
        in.hand=new int[]{1,2,1,4};
        in.draw=new int[]{3+r.nextInt(3),4};
        in.discard=new int[]{3};
        for(int j=0;j<in.seeds.length;j++) in.seeds[j]=r.nextLong();
        for(int j=0;j<3;j++) {
            Frame f=in.frames[j]=new Frame();
            f.attacks[0]=j==2?100:2+r.nextInt(9);
            f.armor[0]=r.nextInt(3);
            f.enrage=i%3==0?1:0;
        }
        return in;
    }

    public static void main(String[] args) {
        Random r=new Random(199791);
        int wins=0,fewer=0,grown=0;
        for(int i=0;i<350;i++) {
            Input in=sample(r,i);
            Search dynamic=new Search(in,500000,Long.MAX_VALUE);
            // Force collisions and repeated growth even on tiny ordered trees.
            dynamic.seen=new State[4];
            Route a=dynamic.run();
            assert a.settled;
            if(a.moves!=null) wins++;
            if(dynamic.seen.length>4) {
                Search wide=new Search(in,500000,Long.MAX_VALUE);
                wide.seen=new State[4096];
                Route b=wide.run();
                assert b.settled && Arrays.equals(a.moves,b.moves);
                assert a.generated==b.generated && a.expanded==b.expanded;
                grown++;
            }
            in.hand[2]=6;
            Route distinct=new Search(in,500000,Long.MAX_VALUE).run();
            assert distinct.settled && a.loss==distinct.loss && a.round==distinct.round
                    && a.potions==distinct.potions && (a.moves==null)==(distinct.moves==null) : i;
            if(a.generated<distinct.generated) fewer++;
        }
        System.out.println("TranspositionTest OK: 350 split-token pairs, "+wins+" wins, "+
                fewer+" smaller trees, "+grown+" table expansions");
        assert wins>0 && wins<350 && fewer>0 && grown>0;
    }
}
