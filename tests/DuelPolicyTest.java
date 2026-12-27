package sts1solver.fast;

import java.util.Arrays;
import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** Independent no-shuffle oracle for the weak/debuff deck's hand relaxation. */
public final class DuelPolicyTest {
    private static final Card[] CARDS={null,
            new Card(STRIKE,1,6,0,0,true,false),
            new Card(DEFEND,1,0,5,0,false,true),
            new Card(NEUTRALIZE,0,3,0,1,true,false),
            new Card(SURVIVOR,1,0,8,0,false,true),
            new Card(WAVE,2,10,10,0,true,false),
            new Card(POMMEL,1,8,0,1,true,false),
            new Card(POMMEL,1,0,5,2,false,true),
            new Card(SHRUG,1,0,8,0,false,true),
            new Card(DEFEND,0,0,4,0,false,true),
            new Card(STRIKE,0,6,0,0,true,false),
            new Card(ETHEREAL,-2,0,0,0,false,false),
            new Card(DAGGER,1,9,0,0,true,false),
            new Card(BLADES,1,0,0,3,false,true),
            new Card(CLOAK,1,0,6,1,false,true),
            new Card(SHIV,0,4,0,0,true,false)};
    private static int branches;
    private static int explore(Input in,int[] hand,int draw,int energy,int hp,int block,int anger,boolean weak) {
        branches++;
        if(hp<=0) return -1;
        Frame frame=in.frames[0];
        int hit=frame.attacks[0];
        double incoming=hit==0?0:hit+anger;
        if(weak) incoming*=0.75;
        if(frame.vulnerable>0) incoming*=1.5;
        int best=Math.max(0,(int)incoming-block);
        boolean triedShiv=false;
        for(int i=0;i<hand.length;i++) {
            Card c=in.cards[hand[i]];
            if(c.cost<0 || c.cost>energy) continue;
            if(c.kind==SHIV) {
                if(triedShiv) continue;
                triedShiv=true;
            }
            int take=c.kind==SHRUG || c.kind==DAGGER?1:c.kind==POMMEL?c.magic:0;
            if(take>draw) throw new AssertionError("Bound crossed a shuffle");
            int damage=c.hit==0?0:Math.max(0,c.hit+in.strength);
            if(frame.weak>0) damage=damage*3/4;
            int guard=c.block==0?0:Math.max(0,c.block+in.dexterity);
            if(frame.frail>0) guard=guard*3/4;
            int made=c.kind==CLOAK || c.kind==BLADES?Math.min(c.magic,11-hand.length):0;
            int[] offered=new int[hand.length-1+take+made];
            int k=0;
            for(int j=0;j<hand.length;j++) if(j!=i) offered[k++]=hand[j];
            for(int j=0;j<take;j++) offered[k++]=in.draw[draw-j-1];
            for(int j=0;j<made;j++) offered[k++]=in.shivToken;
            boolean discard=(c.kind==SURVIVOR || c.kind==DAGGER) && offered.length>0;
            // A Dagger Throw may discard the card it just drew.
            for(int pick=discard?0:-1;pick<(discard?offered.length:0);pick++) {
                int[] next=offered;
                if(discard) {
                    next=new int[offered.length-1];
                    int n=0;
                    for(int j=0;j<offered.length;j++) if(j!=pick) next[n++]=offered[j];
                }
                int result=explore(in,next,draw-take,energy-c.cost,hp-damage,block+guard,
                        anger+(c.skill?frame.enrage:0),weak || c.kind==NEUTRALIZE);
                best=Math.min(best,result);
            }
        }
        return best;
    }
    private static Input setup() {
        Input in=new Input();
        in.hp=70; in.enemies=1; in.enemyHp=60;
        in.energy=in.recharge=3; in.handSize=5;
        in.frames[0]=new Frame(); in.shivToken=15;
        in.hand=in.draw=in.discard=new int[0];
        System.arraycopy(CARDS,0,in.cards,0,CARDS.length);
        return in;
    }

    private static void openings() {
        Input in=setup();
        in.hand=new int[]{6,3}; in.draw=new int[]{1,1,7};
        in.frames[0].attacks[0]=36;
        DuelPolicy policy=new DuelPolicy(in);
        State s=new Deck(in).root();
        if(policy.floor(s,70)<1) throw new AssertionError("Known draw chain disabled");
        in.draw=new int[]{1,7};
        s=new Deck(in).root();
        if(policy.floor(s,70)!=-1) throw new AssertionError("Should refuse unknown reshuffle");
        in.cards[12]=new Card(MIRACLE,0,0,0,1,false,true);
        if(DuelPolicy.supports(in)) throw new AssertionError("Extra energy invalidates cost bound");
    }

    private static void knifeShuffle() {
        Input in=setup();
        in.enemyHp=42;
        in.hand=new int[]{1,2,3,3,4,4,4};
        in.draw=new int[]{5,3,4,6,4,3,7,8,3};
        Arrays.fill(in.cards,null);
        in.cards[1]=CARDS[4]; in.cards[2]=CARDS[3]; in.cards[3]=CARDS[2]; in.cards[4]=CARDS[1];
        in.cards[5]=CARDS[12]; in.cards[6]=CARDS[13]; in.cards[7]=CARDS[14]; in.cards[8]=CARDS[11];
        in.cards[in.shivToken=9]=CARDS[15];
        in.seeds[0]=8264533247036257859L;
        int[] attacks={12,7,7,12,7,12,7,0,12,12,17,12,17,0};
        int[] armor={0,0,5,5,0,5,0,5,9,5,5,0,5,0};
        for(int i=0;i<attacks.length;i++) {
            Frame f=in.frames[i]=new Frame();
            f.attacks[0]=attacks[i]; f.armor[0]=armor[i];
        }
        // A faster three-turn kill loses one HP. Waiting one more turn
        // preserves all HP and therefore outranks it.
        Route r=new Job(in,260000,5000000000L).advance(Long.MAX_VALUE);
        if(r==null || r.moves==null || !r.settled || r.loss!=0 || r.round>3)
            throw new AssertionError("Missed no-damage line through the shuffle");
    }

    public static void main(String[] args) {
        openings();
        knifeShuffle();
        Random rng=new Random(5032783);
        int tested=0,tight=0;
        for(int trial=0;trial<6000;trial++) {
            Input in=setup();
            in.enemyHp=1+rng.nextInt(75);
            in.strength=rng.nextInt(7)-3;
            in.dexterity=rng.nextInt(7)-3;
            in.block=rng.nextInt(5); in.energy=rng.nextInt(5);
            in.weak=rng.nextInt(3);
            Frame f=in.frames[0];
            f.weak=rng.nextInt(2); f.frail=rng.nextInt(2);
            f.armor[0]=rng.nextInt(10); f.attacks[0]=rng.nextInt(36);
            f.enrage=rng.nextInt(4); f.vulnerable=rng.nextInt(2);
            in.hand=new int[1+rng.nextInt(5)]; in.draw=new int[1+rng.nextInt(6)];
            boolean knives=trial>=4000;
            for(int[] pile:new int[][]{in.hand,in.draw})
                for(int i=0;i<pile.length;i++) pile[i]=1+rng.nextInt(knives?CARDS.length-1:11);
            if(knives) {
                in.hand[0]=12;
                if(in.hand.length>1) in.hand[1]=13+rng.nextInt(2);
            } else in.hand[0]=6+rng.nextInt(3);
            if(!DuelPolicy.supports(in)) throw new AssertionError("Allowed deck rejected");
            DuelPolicy policy=new DuelPolicy(in);
            State s=new Deck(in).root();
            int floor=policy.floor(s,in.hp);
            if(floor<0) continue;
            tested++;
            int exact=explore(in,in.hand,in.draw.length,in.energy,in.enemyHp+f.armor[0],in.block,0,in.weak>0);
            if(floor>exact) throw new AssertionError("Overestimate "+floor+">"+exact+" "+Arrays.toString(in.hand));
            if(floor>0 && floor==exact) tight++;
        }
        if(tested<1000 || tight<300) throw new AssertionError("Trivial bound");
        System.out.println("DuelPolicyTest OK: "+tested+" finite estimates, "+tight+" tight, "+branches+" ordered branches");
    }
}
