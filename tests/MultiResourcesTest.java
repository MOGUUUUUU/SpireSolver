package sts1solver.fast;

import java.util.Arrays;
import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** Enumerate every order and every individual target. This oracle uses
 * plain arrays and performs neither dominance checks nor subset pruning. */
public final class MultiResourcesTest {
    private static final Random random=new Random(4958271);
    private static final Card[] FACES={null,
            new Card(STRIKE,1,6,0,0,true,false),
            new Card(DEFEND,1,0,5,0,false,true),
            new Card(ANGER,0,6,0,0,true,false),
            new Card(WAVE,1,5,5,0,true,false),
            new Card(CLEAVE,1,11,0,0,false,false),
            new Card(BASH,2,10,0,3,true,false),
            new Card(INFLAME,1,0,0,3,false,false),
            new Card(SHRUG,1,0,8,0,false,true),
            new Card(POMMEL,1,10,0,2,true,false),
            new Card(ETHEREAL,-2,0,0,0,false,false)};
    private static final Card[] EXTENDED={null,
            new Card(STRIKE,1,6,0,0,true,false),
            new Card(DEFEND,1,0,5,0,false,true),
            new Card(POMMEL,1,6,0,1,false,false), // Sweeping Beam
            new Card(POMMEL,1,9,0,1,false,false),
            new Card(POMMEL,1,0,0,4,false,true), // Skim+
            new Card(POMMEL,1,0,8,2,false,true), // Backflip+
            new Card(POMMEL,0,3,0,1,true,false), // Flash of Steel
            new Card(SHRUG,0,0,4,0,false,true), // Finesse+
            new Card(BASH,0,3,0,1,true,false),
            new Card(CLEAVE,0,5,0,0,false,false),
            new Card(STRIKE,0,6,0,0,true,false),
            new Card(DEFEND,0,0,4,0,false,true),
            new Card(WAVE,2,10,10,0,true,false),
            new Card(INFLAME,1,0,0,2,false,false),
            new Card(ETHEREAL,-2,0,0,0,false,false)};
    private static int visits;
    private static final class Hand {
        int energy,strength,shield,count,drawn;
        int[] hp,vulnerable,cards;
        Hand(Input x) {
            energy=x.energy; strength=x.strength; shield=x.block;
            count=x.hand.length; cards=Arrays.copyOf(x.hand,10);
            hp=new int[x.enemies]; vulnerable=new int[x.enemies];
            for(int i=0;i<x.enemies;i++) {
                hp[i]=at(x.enemyHp,i);
                vulnerable[i]=at(x.vulnerable,i);
            }
        }
        Hand(Hand a) {
            energy=a.energy; strength=a.strength; shield=a.shield;
            count=a.count; drawn=a.drawn;
            hp=a.hp.clone(); vulnerable=a.vulnerable.clone(); cards=a.cards.clone();
        }
        void play(Input x,int slot,int target) {
            Card card=x.cards[cards[slot]];
            count--;
            System.arraycopy(cards,slot+1,cards,slot,count-slot);
            energy-=card.cost;
            Frame f=x.frames[0];
            if(card.hit>0) for(int j=0;j<hp.length;j++) {
                if(target>=0 && target!=j) continue;
                double hit=Math.max(0,card.hit+strength);
                if(f.weak>0) hit*=.75;
                if(vulnerable[j]>0) hit*=1.5;
                hp[j]-=(int)hit;
            }
            if(card.kind==BASH) vulnerable[target]+=card.magic;
            if(card.kind==INFLAME) strength+=card.magic;
            if(card.block>0) shield+=(int)(Math.max(0,card.block+x.dexterity)*(f.frail>0?.75:1));
            int amount=card.kind==SHRUG?1:card.kind==POMMEL?card.magic:0;
            for(int i=0;i<amount && count<10;i++) cards[count++]=x.draw[x.draw.length-1-drawn++];
        }
        int injury(Input x) {
            int incoming=0,alive=0;
            Frame f=x.frames[0];
            for(int i=0;i<hp.length;i++) if(hp[i]>0) {
                alive++;
                double hit=f.attacks[i];
                if(at(x.weak,i)>0) hit*=.75;
                if(f.vulnerable>0) hit*=1.5;
                incoming+=(int)hit;
            }
            return alive==0?-1:Math.max(0,incoming-shield);
        }
    }
    private static int enumerate(Input x,Hand h) {
        visits++;
        int best=h.injury(x);
        for(int i=0;i<h.count && best!=-1;i++) {
            Card c=x.cards[h.cards[i]];
            if(c.cost<0 || c.cost>h.energy) continue;
            for(int j=c.aimed?0:-1;j<(c.aimed?x.enemies:0);j++) {
                if(j>=0 && h.hp[j]<=0) continue;
                Hand next=new Hand(h);
                next.play(x,i,j);
                best=Math.min(best,enumerate(x,next));
            }
        }
        return best;
    }
    private static int[] cards(int n,int types) {
        int[] result=new int[n];
        for(int i=0;i<n;i++) result[i]=1+random.nextInt(types-1);
        return result;
    }
    private static void sweepingBeam() {
        Input x=new Input();
        System.arraycopy(EXTENDED,0,x.cards,0,EXTENDED.length);
        x.energy=1; x.hand=new int[]{3}; x.draw=new int[]{2}; x.discard=new int[0];
        Frame f=x.frames[0]=new Frame();
        Arrays.fill(f.attacks,10);
        x.enemies=2;
        x.enemyHp=Input.pack(6,0)|Input.pack(6,1);
        HandResources bounds=new HandResources(x);
        Deck deck=new Deck(x);
        if(enumerate(x,new Hand(x))!=-1 || bounds.lacksResources(deck.root(),-1))
            throw new AssertionError("Sweeping Beam kills both opponents");
        x.enemies=3;
        x.enemyHp|=Input.pack(12,2);
        if(enumerate(x,new Hand(x))!=10 || bounds.lacksResources(deck.root(),10))
            throw new AssertionError("Sweeping Beam prevents two attacks");
    }
    private static int[] examine(Card[] faces,int trials) {
        int cuts=0,kills=0;
        Input x=new Input();
        System.arraycopy(faces,0,x.cards,0,faces.length);
        HandResources bounds=new HandResources(x);
        Deck deck=new Deck(x);
        for(int i=0;i<trials;i++) {
            x.enemies=2+random.nextInt(2);
            Frame f=x.frames[0]=new Frame();
            f.vulnerable=random.nextInt(2); f.weak=random.nextInt(2); f.frail=random.nextInt(2);
            x.enemyHp=x.vulnerable=x.weak=0;
            for(int j=0;j<x.enemies;j++) {
                f.attacks[j]=random.nextInt(3)>0?6+random.nextInt(16):0;
                x.enemyHp|=Input.pack(1+random.nextInt(34),j);
                x.vulnerable|=Input.pack(random.nextInt(3)==0?1:0,j);
                x.weak|=Input.pack(random.nextInt(4)==0?1:0,j);
            }
            x.energy=1+random.nextInt(faces==FACES?4:3);
            x.block=random.nextInt(7);
            x.strength=random.nextInt(9)-4;
            x.dexterity=random.nextInt(9)-4;
            x.hand=cards(1+random.nextInt(faces==FACES?5:4),faces.length);
            if(faces==FACES) {
                x.draw=cards(8,faces.length); // no four-energy sequence draws more than eight
            } else {
                // Allow draw chains without a shuffle. Three Skims plus six
                // free cantrips cannot draw more than the supplied 18 cards.
                x.draw=new int[18];
                for(int j=0;j<x.draw.length;j++)
                    x.draw[j]=1+random.nextInt(j<16?2:faces.length-1);
                if(i%3==0) x.hand[0]=3+(i&1);
            }
            x.discard=new int[0];
            int exact=enumerate(x,new Hand(x));
            State start=deck.root();
            if(bounds.lacksResources(start,exact)) throw new AssertionError("Pruned feasible hand "+i);
            if(exact>=0 && bounds.lacksResources(start,exact-1)) cuts++;
            if(exact<0) kills++;
        }
        if(cuts<=(faces==FACES?500:150) || kills<=(faces==FACES?50:20))
            throw new AssertionError("Trivial bounds");
        x.hand=new int[]{8,1}; x.energy=2; x.draw=new int[0];
        x.discard=new int[]{5}; x.block=0;
        assert !bounds.lacksResources(deck.root(),-1);
        return new int[]{kills,cuts};
    }
    public static void main(String[] args) {
        sweepingBeam();
        int[] a=examine(FACES,8000),b=examine(EXTENDED,3000);
        System.out.println("MultiResourcesTest OK: "+visits+" ordered targets, "+(a[0]+b[0])+
                " lethal hands, "+(a[1]+b[1])+" tight cuts");
    }
}
