package sts1solver.fast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** Small independent list-based search. Check ordered Survivor discards, the
 * ethereal card changing the shuffle size and Weak across enemy block. */
public final class DuelCyclesTest {
    private static final Random RANDOM=new Random(805411);
    private static final Card[] FACES={null,
            new Card(STRIKE,1,6,0,0,true,false),
            new Card(DEFEND,1,0,5,0,false,true),
            new Card(NEUTRALIZE,0,3,0,1,true,false),
            new Card(SURVIVOR,1,0,8,0,false,true),
            new Card(WAVE,2,10,10,0,true,false),
            new Card(NEUTRALIZE,1,8,0,2,true,false),
            new Card(ETHEREAL,-2,0,0,0,false,false)};
    private static int nodes,minimum,turns;
    private static final class Board {
        int hp,energy,loss,round,anger,block,armor,weak,shuffle;
        List<Integer> hand=new ArrayList<>(),draw=new ArrayList<>(),discard=new ArrayList<>();
        Board(Input x) {
            hp=x.enemyHp; energy=x.energy; armor=x.frames[0].armor[0];
            for(int id:x.hand) hand.add(id);
            for(int id:x.draw) draw.add(id);
            for(int id:x.discard) discard.add(id);
        }
        Board(Board b) {
            hp=b.hp; energy=b.energy; loss=b.loss; round=b.round;
            anger=b.anger; block=b.block; armor=b.armor; weak=b.weak; shuffle=b.shuffle;
            hand.addAll(b.hand); draw.addAll(b.draw); discard.addAll(b.discard);
        }
        void next(Input x) {
            Frame f=x.frames[round++];
            int incoming=f.attacks[0];
            if(incoming>0) {
                double hit=incoming+anger;
                if(weak>0) hit*=.75;
                if(f.vulnerable>0) hit*=1.5;
                loss+=Math.max(0,(int)hit-block);
            }
            if(weak>0) weak--;
            armor=x.frames[round].armor[0];
            block=0; energy=x.recharge;
            while(!hand.isEmpty()) {
                int token=hand.remove(hand.size()-1);
                if(x.cards[token].kind!=ETHEREAL) discard.add(token);
            }
            while(hand.size()<x.handSize) {
                if(draw.isEmpty()) {
                    if(discard.isEmpty()) {
                        if(!hand.isEmpty()) shuffle++; // queued after a partial draw
                        break;
                    }
                    Collections.shuffle(discard,new Random(x.seeds[shuffle++]));
                    draw.addAll(discard); discard.clear();
                }
                hand.add(draw.remove(draw.size()-1));
            }
        }
    }
    private static void visit(Input x,Board b,int rounds) {
        nodes++;
        if(b.loss>=x.hp || b.loss>minimum || b.loss==minimum && b.round>=turns) return;
        if(b.hp<=0) { minimum=b.loss; turns=b.round; return; }
        Frame f=x.frames[b.round];
        for(int i=0;i<b.hand.size();i++) {
            int id=b.hand.get(i);
            Card c=x.cards[id];
            if(c.cost<0 || c.cost>b.energy) continue;
            Board a=new Board(b);
            a.hand.remove(i);
            a.energy-=c.cost;
            if(c.skill) a.anger+=f.enrage;
            a.block+=c.block;
            if(c.kind==NEUTRALIZE) a.weak+=c.magic;
            a.hp-=Math.max(0,c.hit-a.armor);
            a.armor=Math.max(0,a.armor-c.hit);
            if(c.kind==SURVIVOR && !a.hand.isEmpty()) {
                for(int j=0;j<a.hand.size();j++) {
                    Board child=new Board(a);
                    child.discard.add(child.hand.remove(j));
                    child.discard.add(id);
                    visit(x,child,rounds);
                }
            } else {
                a.discard.add(id);
                visit(x,a,rounds);
            }
        }
        if(b.round+1<rounds) {
            Board a=new Board(b);
            a.next(x);
            visit(x,a,rounds);
        }
    }

    private static Input input(boolean cycle,int rounds) {
        Input x=new Input();
        x.enemies=1; x.hp=40; x.energy=x.recharge=2; x.handSize=cycle?5:3;
        x.enemyHp=9+RANDOM.nextInt(cycle?23:29);
        x.hand=cycle?new int[]{3,4,5,1,7}:new int[]{1,4,3};
        x.draw=cycle?new int[]{1,6,2}:new int[]{2,1,4,3,7,6};
        x.discard=new int[]{2,1};
        System.arraycopy(FACES,0,x.cards,0,FACES.length);
        for(int[] group:new int[][]{x.hand,x.draw,x.discard}) {
            for(int i=group.length-1;i>0;i--) {
                int j=RANDOM.nextInt(i+1), value=group[i]; group[i]=group[j]; group[j]=value;
            }
        }
        for(int i=0;i<rounds;i++) {
            x.seeds[i]=RANDOM.nextLong();
            Frame f=x.frames[i]=new Frame();
            f.attacks[0]=cycle && i==0?0:6+RANDOM.nextInt(10);
            f.armor[0]=cycle?0:RANDOM.nextInt(5);
            f.enrage=cycle?(i==0?0:3):RANDOM.nextInt(4);
            f.vulnerable=RANDOM.nextInt(2);
        }
        return x;
    }
    private static void randomBattles() {
        int catalog=0,cycles=0;
        for(int i=0;i<300;i++) {
            boolean cycle=i%2==0;
            int rounds=cycle?3:4;
            Input x=input(cycle,rounds);
            minimum=Integer.MAX_VALUE; turns=Integer.MAX_VALUE;
            visit(x,new Board(x),rounds);
            Route result;
            if(cycle) {
                if(!CycleDuel.supports(x)) throw new AssertionError("Expected bounded cycle search");
                result=new Job(x,260000,5000000000L).advance(Long.MAX_VALUE);
                cycles++;
            } else {
                Search search=new Search(x,260000,Long.MAX_VALUE);
                result=search.run();
                if(search.catalog!=null) catalog++;
            }
            if((result.moves!=null)!=(minimum<Integer.MAX_VALUE) ||
                    result.moves!=null && (result.loss!=minimum || result.round!=turns))
                throw new AssertionError("Duel "+i+" expected "+minimum+"/"+turns+
                        ", got "+result.loss+"/"+result.round);
        }
        if(catalog<50 || cycles<50) throw new AssertionError("Missing catalog coverage");
        System.out.println("DuelCyclesTest OK: "+nodes+" ordered branches, "+cycles+" cycles, "+catalog+" catalogs");
    }
    private static void sliced() {
        Input in=new Input();
        in.enemies=1; in.hp=70; in.enemyHp=86;
        in.energy=in.recharge=3; in.handSize=5;
        in.hand=new int[]{1,2,3,4,5,6,5};
        in.draw=new int[]{7,5,5,5,4,4,4,8,9,4};
        in.discard=new int[0];
        in.cards[1]=FACES[4]; in.cards[2]=FACES[7]; in.cards[3]=FACES[3];
        in.cards[4]=FACES[2]; in.cards[5]=FACES[1]; in.cards[6]=FACES[5];
        in.cards[7]=new Card(STRIKE,0,9,0,0,true,false);
        in.cards[8]=new Card(DEFEND,0,0,4,0,false,true);
        in.cards[9]=new Card(NEUTRALIZE,1,9,0,2,true,false);
        in.seeds[0]=-7416217273573230503L;
        in.frames[0]=new Frame();
        for(int i=1;i<MAX_TURNS;i++) {
            Frame f=in.frames[i]=new Frame();
            f.enrage=3; f.attacks[0]=i%3==1?8:16; f.vulnerable=(4-i%3)%3;
        }
        Job job=new Job(in,260000,5000000000L);
        if(job.advance(System.nanoTime()-1)!=null || job.generated()!=0) throw new AssertionError("Expired slice");
        Route a=null;
        for(int i=0;i<10000 && a==null;i++) a=job.advance(System.nanoTime()+200000L);
        Route b=new Job(in,260000,5000000000L).advance(Long.MAX_VALUE);
        if(a==null || a.moves==null || !Arrays.equals(a.moves,b.moves) || a.generated!=b.generated ||
                a.loss>24 || a.round>3 || a.settled) throw new AssertionError("Sliced cycle mismatch");
        State[] path=checkpoints(in,a);
        for(int i=0;i<a.moves.length;i++) {
            int move=a.moves[i],index=index(move);
            if(index!=END && (index>=path[i].handCount() || path[i].hand(index)!=token(move)))
                throw new AssertionError("Invalid replay card");
        }
        in.cards[7]=new Card(POMMEL,0,9,0,1,true,false);
        if(CycleDuel.supports(in)) throw new AssertionError("Draw should disable cycle grouping");
    }
    public static void main(String[] args) {
        randomBattles();
        sliced();
    }
}
