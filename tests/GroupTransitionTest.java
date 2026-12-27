package sts1solver.fast;

import java.util.Arrays;
import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** Compare the indexed group transition with the generic end of turn.
 * Both see the same forecasts. An on-demand source is never assumed fixed. */
public final class GroupTransitionTest {
    private static int[] pile(Random random,int length,int kinds) {
        int[] p=new int[length];
        for(int i=0;i<p.length;i++) p[i]=1+random.nextInt(kinds);
        return p;
    }

    private static Input group(Random rng,int trial) {
        Input in=new Input();
        in.hp=10+rng.nextInt(61);
        in.enemies=3;
        for(int j=0;j<3;j++) {
            in.enemyHp|=Input.pack(5+rng.nextInt(28),j);
            if((trial&7)==1) in.weak|=Input.pack(rng.nextInt(3),j);
            if((trial&7)==2) in.artifact|=Input.pack(1,j);
        }
        in.energy=rng.nextInt(4); in.recharge=3;
        in.fire=trial%11==0?20:0;
        in.forced=in.fire>0 && (trial&1)==0;
        in.block=rng.nextInt(6);
        in.handSize=3+rng.nextInt(4);
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[3]=new Card(BASH,2,8,0,2,true,false);
        in.cards[4]=new Card(CLEAVE,1,8,0,0,false,false);
        in.cards[5]=new Card(POMMEL,1,9,0,1,true,false);
        int kinds=5+trial%3;
        if(kinds>=6) in.cards[6]=new Card(ANGER,0,6,0,0,true,false);
        if(kinds>=7) in.cards[7]=new Card(DEFEND,0,0,3,0,false,true);
        in.cards[in.statusToken=8]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.hand=pile(rng,in.handSize,kinds);
        in.draw=pile(rng,rng.nextInt(20),kinds);
        in.discard=pile(rng,rng.nextInt(5),kinds);
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=rng.nextLong();
        for(int i=0;i<in.frames.length;i++) {
            Frame f=in.frames[i]=new Frame();
            if(i==0 && trial%9==0) f.vulnerable=1;
            for(int j=0;j<3;j++) {
                if((i+j)%2==0) f.attacks[j]=7+rng.nextInt(7);
                else f.status[j]=1+rng.nextInt(3);
            }
        }
        return in;
    }

    public static void main(String[] args) {
        Random r=new Random(41894467L);
        int wins=0,multi=0,generated=0;
        int cases=Integer.getInteger("sts1solver.groupCases",96);
        for(int i=0;i<cases;i++) {
            Input in=group(r,i);
            int limit=i%5==0?1000:30000;
            Route indexed=solve(in,limit,Long.MAX_VALUE);
            in.nextFrame=round->{throw new AssertionError("Unexpected missing frame "+round);};
            Route ordinary=solve(in,limit,Long.MAX_VALUE);
            if(!Arrays.equals(indexed.moves,ordinary.moves) || indexed.round!=ordinary.round ||
                    indexed.potions!=ordinary.potions || indexed.loss!=ordinary.loss ||
                    indexed.settled!=ordinary.settled || indexed.generated!=ordinary.generated ||
                    indexed.expanded!=ordinary.expanded)
                throw new AssertionError("Different group transition at trial "+i);
            generated+=indexed.generated;
            if(indexed.moves!=null) {
                wins++;
                if(indexed.round>0) multi++;
            }
        }
        if(cases>=96 && (multi<8 || wins>=cases)) throw new AssertionError("Insufficient coverage");
        System.out.println("GroupTransitionTest OK: "+cases+" cases, "+wins+" wins, "+
                multi+" multi-round wins, "+generated+" proposals per path");
    }
}
