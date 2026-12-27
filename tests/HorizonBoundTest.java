package sts1solver.fast;

import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** Differential check of the mixed known/wildcard attack bound.
 * Enumerate actual play orders. A wildcard can be any face, including a
 * duplicate. A free slot is consumed even when the card costs zero.
 */
public final class HorizonBoundTest {
    private static final Random RNG=new Random(3293984L);
    private static int maximum,guard,visits,full,partial,checks;
    private static final int[] FACES={1,2,3,4,5,6,7,15};

    private static void visit(Input in,int[] known,int left,int wild,int energy,
                              boolean vulnerable,int hit,int block) {
        visits++;
        maximum=Math.max(hit,maximum);
        guard=Math.max(block,guard);
        for(int i=0;i<known.length+(wild>0?FACES.length:0);i++) {
            boolean unknown=i>=known.length;
            if(!unknown && (left&(1<<i))==0) continue;
            Card c=in.cards[unknown?FACES[i-known.length]:known[i]];
            if(c.cost<0 || c.cost>energy) continue;
            Frame f=in.frames[1];
            int raw=c.hit==0?0:Math.max(0,c.hit+f.strength);
            int shield=c.block==0?0:Math.max(0,c.block+f.dexterity);
            visit(in,known,unknown?left:left^(1<<i),unknown?wild-1:wild,energy-c.cost,
                    vulnerable || c.kind==BASH && c.magic>0,
                    hit+(vulnerable?raw*3/2:raw),block+shield);
        }
    }

    private static Input input(int size,int energy) {
        Input in=new Input();
        in.attrition=true; in.enemies=1; in.hp=100; in.handSize=size; in.recharge=energy;
        in.hand=in.draw=in.discard=new int[0];
        in.cards[1]=new Card(STRIKE,1,7,0,0,true,false);
        in.cards[2]=new Card(ANGER,0,4,0,0,true,false);
        in.cards[3]=new Card(BASH,2,8,0,3,true,false);
        in.cards[4]=new Card(WAVE,2,6,6,0,true,false);
        in.cards[5]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[6]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.cards[7]=new Card(BASH,RNG.nextInt(3),RNG.nextInt(5),0,2,true,false);
        in.cards[15]=new Card(CLEAVE,3,14,0,0,false,false);
        in.frames[0]=new Frame();
        Frame f=in.frames[1]=new Frame();
        f.attacks[0]=90;
        f.strength=RNG.nextInt(12)-8; f.dexterity=RNG.nextInt(7)-4;
        return in;
    }

    private static void probe(Input in, DrawHorizon bounds,int missing) {
        int[] known=new int[in.handSize-missing];
        State s=new State();
        s.intent=in.frames[0];
        s.vulnerable=RNG.nextInt(3);
        int extra=RNG.nextInt(5)==0?3:0;
        if(extra>0) s.give(3);
        if(missing==0) {
            full++;
            int filler=in.handSize==10?16-known.length:RNG.nextInt(17-known.length);
            while(filler-->0) s.putDraw(15);
        } else partial++;
        for(int i=0;i<known.length;i++) {
            known[i]=in.handSize==10?(i==0?15:i==1?7:i==2?2:i==3?5:6):FACES[RNG.nextInt(FACES.length)];
            s.putDraw(known[i]);
        }
        maximum=guard=0;
        visit(in,known,(1<<known.length)-1,missing,in.recharge,s.vulnerable+extra>1,0,0);
        if(maximum>0) {
            s.hp=maximum;
            int floor=bounds.lowerLoss(s,0,0);
            if(floor!=0 || bounds.earliest!=1)
                throw new AssertionError("pruned legal kill in case "+checks+" hit="+maximum);
        }
        s.hp=maximum+1;
        int loss=bounds.lowerLoss(s,0,0);
        if(loss<=0 || loss>90-guard || bounds.earliest!=2)
            throw new AssertionError("wrong attack or defense in case "+checks+" hit="+maximum+" loss="+loss+" maxShield="+guard);
        checks++;
    }

    public static void main(String[] args) {
        for(int n=1;n<=5;n++) for(int energy=1;energy<=5;energy++) {
            Input in=input(n,energy);
            DrawHorizon bounds=DrawHorizon.inspect(in);
            for(int trial=0;trial<900;trial++)
                probe(in,bounds,RNG.nextInt(Math.min(n,3)));
        }
        for(int energy=1;energy<=5;energy++) {
            Input in=input(10,energy);
            in.cards[7]=new Card(BASH,0,0,0,2,true,false);
            DrawHorizon bounds=DrawHorizon.inspect(in);
            for(int missing=0;missing<=2;missing++) probe(in,bounds,missing);
        }
        System.out.println("HorizonBoundTest OK: "+checks+" cases, "+full+" known hands, "+
                partial+" partially known, "+visits+" physical orders and partial plays");
    }
}
