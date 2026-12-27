package sts1solver.fast;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static sts1solver.fast.TurnPlanner.*;

/** Independent one-hand enumeration: an optimistic injury bound may never
 * prune a cheaper finish, even with negative Focus and overlapping evokes. */
public final class HandResourcesTest {
    private static final Random RNG=new Random(2190071);
    private static final Card[] TYPES={null,
        new Card(STRIKE,1,6,0,0,true,false),
        new Card(DEFEND,1,0,5,0,false,true),
        new Card(NEUTRALIZE,0,3,0,1,true,false),
        new Card(SURVIVOR,1,0,8,0,false,true),
        new Card(ZAP,1,0,0,0,false,true),
        new Card(ZAP,0,0,0,0,false,true),
        new Card(SNAP,1,6,0,0,true,false),
        new Card(BALL,1,7,0,0,true,false),
        new Card(DUALCAST,0,0,0,0,false,true),
        new Card(DUALCAST,1,0,0,0,false,true),
        new Card(MIRACLE,0,0,0,1,false,true),
        new Card(ETHEREAL,-2,0,0,0,false,false),
        new Card(SHIV,0,4,0,0,true,false),
        new Card(BLADES,1,0,0,3,false,true),
        new Card(CLOAK,1,0,6,2,false,true)};
    // Include vulnerable sources with unequal damage. An attack reduced
    // to zero by Strength still applies its debuff.
    private static final Card[] EXTENDED={null,
        new Card(BASH,0,3,0,1,true,false),
        new Card(BASH,0,4,0,2,true,false),
        new Card(BASH,2,8,0,2,true,false),
        new Card(BASH,2,10,0,3,true,false),
        new Card(STRIKE,3,32,0,0,true,false),
        new Card(STRIKE,1,6,0,0,true,false),
        new Card(WAVE,2,10,10,0,true,false),
        new Card(NEUTRALIZE,1,7,0,1,true,false),
        new Card(NEUTRALIZE,2,12,0,2,true,false),
        new Card(DEFEND,0,0,6,0,false,true),
        new Card(DEFEND,1,0,9,0,false,true),
        new Card(CLEAVE,0,5,0,0,false,false),
        new Card(ERUPTION,1,9,0,0,true,false),
        new Card(VIGILANCE,2,0,8,0,false,true),
        new Card(MIRACLE,0,0,0,1,false,true)};
    private static int nodes;
    private static final class Hand {
        int energy,hp,block,anger,stance;
        boolean weak,vulnerable;
        List<Integer> orbs=new ArrayList<>();
        List<Card> cards=new ArrayList<>();
        Hand(Input in) {
            energy=in.energy;
            hp=in.enemyHp+in.frames[0].armor[0];
            block=in.block;
            stance=in.stance; weak=in.weak>0; vulnerable=in.vulnerable>0;
            for(int o=in.orbs;o!=0;o>>>=2) orbs.add(o&3);
            for(int token:in.hand) cards.add(in.cards[token]);
        }
        Hand(Hand b) {
            energy=b.energy; hp=b.hp; block=b.block; anger=b.anger; weak=b.weak;
            stance=b.stance; vulnerable=b.vulnerable;
            orbs.addAll(b.orbs); cards.addAll(b.cards);
        }
        void evoke(Input in,int times) {
            if(orbs.isEmpty()) return;
            if(orbs.remove(0)==LIGHTNING) hp-=times*Math.max(0,8+in.focus);
            else block+=times*Math.max(0,5+in.focus);
        }
        void play(Input in,int index) {
            Card c=cards.remove(index);
            energy-=c.cost;
            if(c.skill) anger+=in.frames[0].enrage;
            if(c.hit>0) {
                double hit=Math.max(0,c.hit+in.strength);
                if(in.frames[0].weak>0) hit*=.75;
                if(stance==WRATH) hit*=2;
                if(vulnerable) hit*=1.5;
                hp-=(int)hit;
            }
            if(c.block>0) block+=(int)(Math.max(0,c.block+in.dexterity)*(in.frames[0].frail>0?.75:1));
            if(c.kind==BASH) vulnerable=true;
            if(c.kind==ERUPTION) {
                if(stance==CALM) energy+=2;
                stance=WRATH;
            }
            if(c.kind==VIGILANCE) stance=CALM;
            if(c.kind==NEUTRALIZE) weak=true;
            if(c.kind==CLOAK || c.kind==BLADES)
                for(int i=0;i<c.magic && cards.size()<10;i++) cards.add(in.cards[in.shivToken]);
            if(c.kind==MIRACLE) energy+=c.magic;
            if(c.kind==DUALCAST) evoke(in,2);
            if((c.kind==ZAP || c.kind==BALL || c.kind==SNAP) && in.slots!=0) {
                if(orbs.size()==in.slots) evoke(in,1);
                orbs.add(c.kind==SNAP?FROST:LIGHTNING);
            }
        }
        int finish(Input in) {
            int target=hp,defense=block;
            for(int type:orbs) {
                if(type==LIGHTNING) target-=Math.max(0,3+in.focus);
                else defense+=Math.max(0,2+in.focus);
            }
            if(target<=0) return -1;
            int hit=in.frames[0].attacks[0];
            double total=hit==0?0:hit+anger;
            if(weak) total*=.75;
            if(stance==WRATH) total*=2;
            if(in.frames[0].vulnerable>0) total*=1.5;
            return Math.max(0,(int)total-defense);
        }
    }
    private static int dfs(Input in,Hand h) {
        nodes++;
        int best=h.finish(in);
        if(best==-1) return best;
        for(int i=0;i<h.cards.size();i++) {
            Card c=h.cards.get(i);
            // The oracle has no draws or future piles. Equal Shivs are interchangeable.
            if(c.kind==SHIV && h.cards.indexOf(c)!=i) continue;
            if(c.cost<0 || c.cost>h.energy) continue;
            Hand next=new Hand(h);
            next.play(in,i);
            if(c.kind==SURVIVOR && !next.cards.isEmpty()) {
                for(int j=0;j<next.cards.size();j++) {
                    Hand child=new Hand(next);
                    child.cards.remove(j);
                    best=Math.min(best,dfs(in,child));
                }
            } else best=Math.min(best,dfs(in,next));
        }
        return best;
    }
    private static int mixedAttacks() {
        Input in=new Input();
        in.hp=70; in.enemies=1; in.enemyHp=9; in.energy=3; in.strength=-4;
        in.hand=new int[]{1,3,6}; in.draw=in.discard=new int[0];
        System.arraycopy(EXTENDED,0,in.cards,0,EXTENDED.length);
        Frame f=in.frames[0]=new Frame();
        f.attacks[0]=15;
        HandResources bound=new HandResources(in);
        Deck deck=new Deck(in);
        // Beam Cell (0) -> Bash (6) -> Strike (3). Replacing the first
        // zero with the later Bash would predict only seven damage.
        for(int[] hand:new int[][]{{1,3,6},{3,6,1},{6,1,3}}) {
            in.hand=hand;
            if(dfs(in,new Hand(in))!=-1 || bound.unavoidable(deck.root())!=-1)
                throw new AssertionError("Zero-damage Beam Cell must not hide lethal");
        }
        int tight=0;
        for(int i=0;i<4000;i++) {
            in.enemyHp=1+RNG.nextInt(70); in.energy=1+RNG.nextInt(5);
            in.strength=RNG.nextInt(11)-6; in.dexterity=RNG.nextInt(9)-4;
            in.block=RNG.nextInt(6); in.stance=RNG.nextInt(3);
            in.weak=RNG.nextInt(2); in.vulnerable=RNG.nextInt(2);
            f.weak=RNG.nextInt(2); f.frail=RNG.nextInt(2); f.vulnerable=RNG.nextInt(2);
            f.enrage=RNG.nextInt(4); f.attacks[0]=RNG.nextInt(32); f.armor[0]=RNG.nextInt(8);
            in.hand=new int[1+RNG.nextInt(6)];
            for(int j=0;j<in.hand.length;j++) in.hand[j]=1+RNG.nextInt(EXTENDED.length-1);
            int floor=bound.unavoidable(deck.root());
            int exact=dfs(in,new Hand(in));
            if(floor>exact) throw new AssertionError("Mixed hand "+i+" overestimated "+floor+" > "+exact);
            if(floor>0 && floor==exact) tight++;
        }
        if(tight<100) throw new AssertionError("Trivial mixed-attack estimate");
        return tight;
    }
    public static void main(String[] args) {
        int tight=0;
        for(int trial=0;trial<6000;trial++) {
            Input in=new Input();
            in.hp=70; in.enemies=1; in.enemyHp=1+RNG.nextInt(85);
            in.energy=1+RNG.nextInt(4); in.block=RNG.nextInt(6);
            in.strength=RNG.nextInt(7)-3; in.dexterity=RNG.nextInt(7)-3;
            in.focus=RNG.nextInt(16)-9; in.slots=RNG.nextInt(5);
            int orbCount=RNG.nextInt(in.slots+1);
            for(int i=0;i<orbCount;i++) in.orbs|=(1+RNG.nextInt(2))<<(2*i);
            Frame f=in.frames[0]=new Frame();
            f.attacks[0]=RNG.nextInt(32); f.armor[0]=RNG.nextInt(12);
            f.enrage=RNG.nextInt(4); f.vulnerable=RNG.nextInt(2);
            in.hand=new int[1+RNG.nextInt(6)]; in.draw=in.discard=new int[0];
            System.arraycopy(TYPES,0,in.cards,0,TYPES.length);
            in.shivToken=13;
            for(int i=0;i<in.hand.length;i++) in.hand[i]=1+RNG.nextInt(trial<4000?12:13);
            if(trial>=4000) in.hand[0]=14+RNG.nextInt(2);
            Search search=new Search(in,0,0);
            int floor=search.resources.unavoidable(search.root());
            int exact=dfs(in,new Hand(in));
            if(floor>exact) throw new AssertionError(trial+" overestimated "+floor+" > "+exact);
            if(floor>0 && floor==exact) tight++;
        }
        if(tight<500) throw new AssertionError("trivial estimate");
        tight+=mixedAttacks();
        System.out.println("HandResourcesTest OK: "+nodes+" ordered branches, "+tight+" tight positive bounds");
    }
}
