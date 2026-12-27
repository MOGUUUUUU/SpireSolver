package sts1solver.fast;

import java.util.Arrays;
import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** Independent small resource tables and legal zero-energy finishes. */
public final class ResourceGuardTest {
    private static Input room(int a,int b,int c) {
        Input x=new Input();
        x.hp=20; x.enemies=3; x.recharge=3; x.handSize=1;
        x.enemyHp=Input.pack(a,0)|Input.pack(b,1)|Input.pack(c,2);
        x.hand=x.draw=x.discard=new int[0];
        x.frames[0]=new Frame();
        return x;
    }

    private static void negativeIntent() {
        Input x=room(2,2,2);
        x.frames[0].attacks[0]=8; x.frames[0].attacks[1]=-2;
        x.frames[1]=new Frame();
        x.cards[1]=new Card(CLEAVE,0,2,0,0,false,false);
        x.draw=new int[]{1};
        State s=new Deck(x).root();
        HandResources h=new HandResources(x);
        assert h.lacksResources(s,6) && h.lacksResources(s,7) && !h.lacksResources(s,8);
        Route r=solve(x,2000,Long.MAX_VALUE);
        assert r.moves!=null && r.moves.length==2 && r.moves[0]==END && r.loss==8 && r.round==1
                : "Negative raw attack must not cancel another enemy's hit";
    }

    // Enumerate subsets without using the production option cache or dominance.
    // Recompute the previous generic rank. Separately enumerate every subset
    // of kills in the optimistic model, where targeted damage can be divided.
    private static void resources() {
        Input x=room(0,0,0);
        x.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        x.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        x.cards[3]=new Card(CLEAVE,1,5,0,0,false,false);
        x.cards[4]=new Card(WAVE,1,5,5,0,true,false);
        x.cards[5]=new Card(STRIKE,0,3,0,0,true,false);
        HandResources h=new HandResources(x);
        Deck deck=new Deck(x);
        Random random=new Random(9815351);
        int[][] intents={{8,0,8},{0,7,12},{9,12,0},{11,0,-3},{7,7,7},{-1,0,0}};
        int[] hp=new int[3], cost=new int[3];
        for(int t=0;t<2400;t++) {
            Frame frame=x.frames[0]=new Frame();
            int[] hits=intents[t%intents.length];
            x.enemyHp=0;
            for(int j=0;j<3;j++) {
                frame.attacks[j]=hits[j];
                hp[j]=((t/6)%7&(1<<j))!=0?0:1+random.nextInt(24);
                x.enemyHp|=Input.pack(hp[j],j);
            }
            x.energy=random.nextInt(4); x.block=random.nextInt(10);
            x.strength=random.nextInt(12)-7; x.dexterity=random.nextInt(9)-5;
            x.hand=new int[random.nextInt(8)];
            for(int j=0;j<x.hand.length;j++) x.hand[j]=1+random.nextInt(5);
            int weight=1+random.nextInt(255), rank=Integer.MAX_VALUE, lower=Integer.MAX_VALUE;
            for(int mask=0;mask<(1<<x.hand.length);mask++) {
                int paid=0,hit=0,area=0,block=x.block;
                for(int k=0;k<x.hand.length;k++) if((mask&(1<<k))!=0) {
                    Card c=x.cards[x.hand[k]];
                    paid+=c.cost;
                    if(c.block>0) block+=Math.max(0,c.block+x.dexterity);
                    if(c.hit>0) {
                        int amount=Math.max(0,c.hit+x.strength);
                        if(c.aimed) hit+=amount; else area+=amount;
                    }
                }
                if(paid>x.energy) continue;
                int total=0,alive=0,nearest=Integer.MAX_VALUE,threat=0,need=0,save=0;
                for(int j=0;j<3;j++) {
                    cost[j]=Math.max(0,hp[j]-area);
                    if(cost[j]==0) continue;
                    total+=cost[j]; alive++; nearest=Math.min(nearest,cost[j]);
                    if(hits[j]<=0) continue;
                    threat+=hits[j]; need+=cost[j];
                    if(hit>=cost[j]) save=Math.max(save,hits[j]);
                }
                if(hit>=need) save=threat;
                rank=Math.min(rank,Math.max(0,threat-save-block)*weight+
                        7*Math.max(0,total-hit)+43*(alive-(nearest<=hit?1:0)));
                for(int kills=0;kills<8;kills++) {
                    int spent=0,damage=0;
                    for(int j=0;j<3;j++) {
                        if((kills&(1<<j))!=0) spent+=cost[j];
                        else if(cost[j]!=0) damage+=Math.max(0,hits[j]);
                    }
                    if(spent<=hit) lower=Math.min(lower,kills==7?-1:Math.max(0,damage-block));
                }
            }
            State s=deck.root();
            assert h.projection(s,weight)==rank : "rank "+t;
            assert !h.lacksResources(s,lower) : "feasible hand pruned "+t;
            if(lower>=0) assert h.lacksResources(s,lower-1) : "loose cut "+t;
        }
    }

    private static void trio() {
        Input x=room(6,6,6);
        Arrays.fill(x.frames[0].attacks,10);
        x.energy=1;
        x.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        x.hand=new int[]{1,1};
        HandResources h=new HandResources(x);
        Deck deck=new Deck(x);
        assert h.lacksResources(deck.root(),19) && !h.lacksResources(deck.root(),20);
        x.energy=2;
        assert h.lacksResources(deck.root(),9) && !h.lacksResources(deck.root(),10);
        // Two cheaper targets are weaker together than the strongest single one.
        x.enemyHp=Input.pack(9,0)|Input.pack(6,1)|Input.pack(6,2);
        int[] attacks=x.frames[0].attacks;
        attacks[0]=24; attacks[1]=9; attacks[2]=10;
        assert h.lacksResources(deck.root(),18) && !h.lacksResources(deck.root(),19);
        // Weak flips the optimal allocation in the relaxation.
        x.weak=Input.pack(1,0);
        assert h.lacksResources(deck.root(),17) && !h.lacksResources(deck.root(),18);
    }

    private static void freeCards() {
        for(int id=1;id<=15;id++) for(int at=0;at<10;at++) {
            Input x=room(4,4,4);
            int paid=id%15+1,second=paid%15+1;
            x.cards[paid]=new Card(DEFEND,1,0,5,0,false,true);
            x.cards[id]=new Card(CLEAVE,0,4,0,0,false,false);
            x.hand=new int[10];
            Arrays.fill(x.hand,paid);
            x.hand[at]=id;
            Route a=solve(x,2000,Long.MAX_VALUE);
            assert a.moves!=null && a.moves.length==1 && index(a.moves[0])==at && token(a.moves[0])==id;
            // An unheld free face forces the generic scan without changing the hand.
            x.cards[second]=new Card(STRIKE,0,6,0,0,true,false);
            Route b=solve(x,2000,Long.MAX_VALUE);
            assert Arrays.equals(a.moves,b.moves) && a.generated==b.generated && a.expanded==b.expanded;
            x.enemyHp=Input.pack(10,0)|Input.pack(4,1)|Input.pack(4,2);
            x.hand[(at+3)%10]=second;
            Route both=solve(x,2000,Long.MAX_VALUE);
            assert both.moves!=null && both.moves.length==2 && both.round==0 && both.loss==0;
            assert token(both.moves[0])!=token(both.moves[1]);
            int[] remaining=x.hand.clone();
            int n=remaining.length;
            for(int move:both.moves) {
                int k=index(move),face=token(move);
                assert k<n && remaining[k]==face && (face==id?target(move)==-1:face==second && target(move)==0);
                n--;
                System.arraycopy(remaining,k+1,remaining,k,n-k);
            }
        }
    }

    public static void main(String[] args) {
        trio();
        negativeIntent();
        resources();
        freeCards();
        System.out.println("ResourceGuardTest OK: negative intent, 2400 hand tables, 150 zero-cost placements");
    }
}
