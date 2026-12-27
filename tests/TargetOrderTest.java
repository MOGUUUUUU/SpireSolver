package sts1solver.fast;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import static sts1solver.fast.TurnPlanner.*;

/** Compare all reachable states with and without ordering equal hits. The
 * physical card order is held fixed. Include weak attacks, Curl Up, armor,
 * Artifact, Vulnerable, mid-hand draws and early lethal damage. */
public final class TargetOrderTest {
    private static int full,ordered;

    private static void walk(Input in,Search q,State state,int[] actions,int i,
                             boolean sorted,Set<String> states) {
        if(i==actions.length || state.hp==0) {
            if(sorted) ordered++; else full++;
            states.add(Arrays.toString(new long[]{i,state.hp,state.armor,state.artifact,
                state.curl,state.vulnerable,state.strength,state.block,state.energy,
                state.n,state.hand,state.draw,state.d0,state.discard,state.x0,state.x1,
                state.woke?1:0,state.anger}));
            return;
        }
        int token=state.hand(0);
        Card c=in.cards[token];
        int start=!c.aimed?-1:sorted?Search.firstTarget(in,actions,i,c):0;
        for(int j=start;j<(c.aimed?in.enemies:0);j++) {
            if(j>=0 && state.enemy(j)==0) continue;
            State next=new State();
            q.play(state,next,i,c,0,token,j,-1,0);
            actions[i]=code(0,token,j,-1,0);
            walk(in,q,next,actions,i+1,sorted,states);
        }
    }

    public static void main(String[] args) {
        Random r=new Random(27485);
        for(int trial=0;trial<1200;trial++) {
            Input in=new Input();
            in.hp=60;
            in.enemies=2+r.nextInt(2);
            in.energy=24;
            in.strength=r.nextInt(14)-5;
            in.stance=r.nextBoolean()?NEUTRAL:WRATH;
            Frame f=in.frames[0]=new Frame();
            f.weak=r.nextInt(2);
            f.frail=r.nextInt(2);
            f.enrage=r.nextInt(4);
            for(int k=0;k<in.enemies;k++) {
                in.enemyHp|=Input.pack(1+r.nextInt(42),k);
                in.curl|=Input.pack(r.nextInt(6),k);
                in.vulnerable|=Input.pack(r.nextInt(2),k);
                in.artifact|=Input.pack(r.nextInt(2),k);
                f.armor[k]=r.nextInt(8);
            }
            in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
            in.cards[2]=new Card(ANGER,0,6,0,0,true,false);
            in.cards[3]=new Card(WAVE,1,6,5,0,true,false);
            in.cards[4]=new Card(DEFEND,1,0,5,0,false,true);
            in.cards[5]=new Card(SHRUG,1,0,8,0,false,true);
            in.cards[6]=new Card(BASH,2,8,0,2,true,false);
            in.cards[7]=new Card(STRIKE,1,9,0,0,true,false);
            in.cards[8]=new Card(INFLAME,1,0,0,2,false,false);
            in.cards[9]=new Card(CLEAVE,1,8,0,0,false,false);
            in.hand=new int[3+r.nextInt(5)];
            for(int k=0;k<in.hand.length;k++) in.hand[k]=1+r.nextInt(trial%2==0?5:9);
            in.draw=new int[]{2,1,3,6,1,1,8};
            in.discard=new int[0];
            Search q=new Search(in,0,0);
            q.checking=true;
            Set<String> baseline=new HashSet<>(),reduced=new HashSet<>();
            walk(in,q,q.root(),new int[in.hand.length],0,false,baseline);
            walk(in,q,q.root(),new int[in.hand.length],0,true,reduced);
            assert baseline.equals(reduced):"target states differ at trial "+trial;
        }
        assert ordered<full;
        System.out.println("TargetOrderTest OK: 1200 hands, "+full+" vs "+ordered+" terminal prefixes");
    }
}
