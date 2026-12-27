package sts1solver.fast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** Independent ordered play for small duels. The oracle may drink before,
 * between or after cards, even with an empty hand or zero energy. */
public final class OptionalPotionTest {
    private static final int HIT=1, GUARD=2, PLUS=3, WALL=4, WAVE_CARD=5, WOUND=6;
    private static final int NONE=Integer.MAX_VALUE;
    private static final Random random=new Random(467209613L);
    private static int tests, saved, blockWins, strengthWins, deferred, laterBlock, slower, visits;
    private static int belts, injuredBlock, injuredStrength, injuredSaved, oneHp, noWin;
    private static String trial;

    private static void require(boolean ok,String why) {
        if(!ok) throw new AssertionError(trial+" "+why);
    }

    private static final class Board {
        int hp,armor,energy,block,strength,turn,shuffle,loss,drank=-1;
        final List<Integer> hand=new ArrayList<>(), draw=new ArrayList<>(), discard=new ArrayList<>();
        Board(Input in) {
            hp=in.enemyHp; armor=in.frames[0].armor[0]; block=in.block;
            energy=in.energy; strength=in.strength;
            for(int id:in.hand) hand.add(id);
            for(int id:in.draw) draw.add(id);
            for(int id:in.discard) discard.add(id);
        }
        Board(Board b) {
            hp=b.hp; armor=b.armor; energy=b.energy; block=b.block; strength=b.strength;
            turn=b.turn; shuffle=b.shuffle; loss=b.loss; drank=b.drank;
            hand.addAll(b.hand); draw.addAll(b.draw); discard.addAll(b.discard);
        }
        boolean canDrink(Input in) {
            return drank<0 && (in.blockPotion>0 || in.strengthPotion>0);
        }
        void drink(Input in) {
            require(canDrink(in),"illegal or repeated drink");
            drank=turn;
            strength+=in.strengthPotion;
            block+=in.blockPotion;
        }
        void play(Input in,int at) {
            int id=hand.remove(at);
            Card c=in.cards[id];
            require(c.cost>=0 && energy>=c.cost,"unplayable card");
            energy-=c.cost;
            if(c.hit>0) {
                int damage=Math.max(0,c.hit+strength);
                hp-=Math.max(0,damage-armor);
                armor=Math.max(0,armor-damage);
            }
            if(c.block>0) block+=Math.max(0,c.block+in.dexterity);
            discard.add(id);
        }
        int lossAfterPass(Input in) {
            return loss+Math.max(0,in.frames[turn].attacks[0]-block);
        }
        void pass(Input in) {
            loss=lossAfterPass(in);
            require(loss<in.hp,"continued after lethal damage");
            require(in.frames[++turn]!=null,"test forecast truncated a reachable turn");
            block=0; energy=in.recharge; armor=in.frames[turn].armor[0];
            while(!hand.isEmpty()) discard.add(hand.remove(hand.size()-1));
            while(hand.size()<in.handSize) {
                if(draw.isEmpty()) {
                    if(discard.isEmpty()) {
                        if(!hand.isEmpty()) shuffle++; // queued after a partial draw
                        break;
                    }
                    Collections.shuffle(discard,new Random(in.seeds[shuffle++]));
                    draw.addAll(discard);
                    discard.clear();
                }
                hand.add(draw.remove(draw.size()-1));
            }
        }
    }

    // Keep the least loss and then earliest win for each bottle count.
    // Equal HP between tiers always favors keeping the potion.
    private static final class Scores {
        final int[] loss={NONE,NONE}, earliest={NONE,NONE};
        final int maxLoss;
        Scores(int maxLoss) { this.maxLoss=maxLoss; }
        void win(Board b) {
            int used=b.drank<0?0:1;
            if(b.loss<loss[used] || b.loss==loss[used] && b.turn<earliest[used]) {
                loss[used]=b.loss;
                earliest[used]=b.turn;
            }
        }
    }

    // Nothing in this traversal reuses the planner's pruning, ranking or transitions.
    private static void enumerate(Input in,Board b,Scores best) {
        visits++;
        if(b.hp<=0) {
            best.win(b);
            return;
        }
        if(b.canDrink(in)) {
            Board next=new Board(b);
            next.drink(in);
            enumerate(in,next,best);
        }
        for(int i=0;i<b.hand.size();i++) {
            int cost=in.cards[b.hand.get(i)].cost;
            if(cost<0 || cost>b.energy) continue;
            Board next=new Board(b);
            next.play(in,i);
            enumerate(in,next,best);
        }
        if(b.lossAfterPass(in)<=best.maxLoss) {
            Board next=new Board(b);
            next.pass(in);
            enumerate(in,next,best);
        }
    }

    private static int replay(Input in,Route r) {
        Board b=new Board(in);
        State[] trace=checkpoints(in,r);
        for(int i=0;i<r.moves.length;i++) {
            require(b.hp>0,"extra move after victory");
            State s=trace[i];
            require(s.loss()==b.loss && s.round()==b.turn && s.energy()==b.energy && s.block()==b.block
                    && s.strength()==b.strength && s.armor(0)==b.armor && s.enemy(0)==b.hp
                    && s.handCount()==b.hand.size() && s.drawCount()==b.draw.size()
                    && s.discardCount()==b.discard.size() && s.shuffle==b.shuffle,"checkpoint "+i);
            for(int j=0;j<b.hand.size();j++) require(s.hand(j)==b.hand.get(j),"wrong hand");
            for(int j=0;j<b.draw.size();j++) require(s.draw(j)==b.draw.get(j),"wrong draw pile");
            for(int j=0;j<b.discard.size();j++) require(s.discarded(j)==b.discard.get(j),"wrong discard");
            int move=r.moves[i], pos=index(move);
            require(chosen(move)==-1 && face(move)==0,"unexpected discard selection");
            if(pos==END) {
                require(target(move)==-1,"targeted pass");
                b.pass(in);
            } else if(pos==FIRE) {
                require(target(move)==-1,"targeted utility potion");
                b.drink(in);
            } else {
                require(pos<b.hand.size() && b.hand.get(pos)==token(move),"wrong physical card");
                require(target(move)==(in.cards[token(move)].aimed?0:-1),"wrong card target");
                b.play(in,pos);
            }
        }
        require(b.hp<=0 && b.loss==r.loss && b.loss<in.hp && r.round==b.turn
                && r.potions==(b.drank<0?0:1),"terminal mismatch");
        return b.drank;
    }

    private static int check(String name,Input in) {
        trial=name;
        tests++;
        Scores perfect=new Scores(0);
        enumerate(in,new Board(in),perfect);
        int[] best=perfect.earliest;
        Job job=Job.perfect(in,1000000,1000000000L);
        Route r=job.advance(Long.MAX_VALUE);
        require(r!=null && r.settled,"inconclusive search");
        require(job.terminalExample()==null,"absence of a perfect route does not prove defeat");
        if(best[0]==NONE && best[1]==NONE) {
            require(r.moves==null,"expected fallback, got "+Arrays.toString(r.moves));
            deferred++;
            return -2;
        }
        int used=best[0]==NONE?1:0;
        require(r.moves!=null && r.loss==0 && r.potions==used && r.round==best[used],
                "earliest per potion count "+Arrays.toString(best)+" got "+r.loss+"/"+r.potions
                        +"/"+r.round+" moves="+Arrays.toString(r.moves));
        int when=replay(in,r);
        if(when<0) {
            saved++;
            if(best[1]<best[0]) slower++;
        } else if(in.blockPotion>0) {
            blockWins++;
            if(when>0) laterBlock++;
        } else strengthWins++;
        return when;
    }

    private static int[] pile(int... ids) { return ids; }
    private static Input duel(int hp,int block,int strength,int[] hand,int[] draw,int... attacks) {
        Input in=new Input();
        in.cards[HIT]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[GUARD]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[PLUS]=new Card(STRIKE,1,9,0,0,true,false);
        in.cards[WALL]=new Card(DEFEND,1,0,8,0,false,true);
        in.cards[WAVE_CARD]=new Card(WAVE,1,5,5,0,true,false);
        in.cards[WOUND]=new Card(INERT,-2,0,0,0,false,false);
        in.hp=80; in.enemies=1; in.enemyHp=hp; in.energy=in.recharge=in.handSize=1;
        in.blockPotion=block; in.strengthPotion=strength;
        in.hand=hand; in.draw=draw; in.discard=pile();
        // Even the largest guard plus a doubled potion cannot survive this
        // final attack unscathed. There is no artificial cutoff in the oracle.
        for(int i=0;i<=attacks.length;i++) {
            Frame f=in.frames[i]=new Frame();
            f.attacks[0]=i<attacks.length?attacks[i]:200;
        }
        return in;
    }

    private static void examples() {
        require(check("wait for second attack",duel(18,12,0,pile(HIT),pile(HIT,HIT),0,12))==1,"wrong drink turn");
        require(check("guard expires",duel(18,12,0,pile(HIT),pile(HIT,HIT),12,1))==-2,"block carried over");
        Input in=duel(6,12,0,pile(HIT),pile(HIT),15);
        in.energy=0; in.block=3;
        require(check("zero energy",in)==0,"missed potion-only turn");
        in=duel(6,12,0,pile(WALL),pile(HIT),17);
        in.dexterity=-3;
        require(check("guard plus bottle",in)==0,"wrong block sum");
        in.frames[0].attacks[0]++;
        require(check("one damage still wins",in)==-2,"accepted a damaged win");
        in=duel(16,0,2,pile(GUARD,HIT,HIT),pile());
        in.energy=2;
        require(check("skip first guard",in)==0,"strength must precede both attacks");
        require(check("strength survives shuffle",duel(16,0,2,pile(HIT),pile(),0))==0,"lost strength");
        require(check("hold strength",duel(8,0,2,pile(HIT),pile(HIT),0))==-1,"spent for speed");
        require(check("hold block",duel(12,12,0,pile(HIT,GUARD),pile(HIT,HIT),5,0))==-1,"spent for speed");
        require(slower>=2,"missing slower potion-free wins");
        require(check("no bottle",duel(6,0,0,pile(HIT),pile()))==-1,"plain win");
        trial="missing forecast";
        in=duel(8,0,2,pile(HIT),pile(HIT),0);
        in.frames[1]=null;
        Route incomplete=TurnPlanner.Job.perfect(in,1000000,1000000000L).advance(Long.MAX_VALUE);
        require(incomplete!=null && incomplete.moves!=null && incomplete.potions==1 && !incomplete.settled,
                "cannot certify potion win if free win hidden");

        // With Curl Up, playing the first strike before drinking can
        // strip armor without triggering the enemy's block response.
        trial="retaliatory armor";
        in=duel(8,0,2,pile(HIT,HIT),pile());
        in.energy=2;
        in.frames[0].armor[0]=6;
        in.curl=10;
        try {
            Job.perfect(in,1000000,1000000000L);
            throw new AssertionError("must reject Curl Up before hoisting strength");
        } catch (IllegalArgumentException expected) {
            // The live game gate also excludes every louse.
        }
    }

    private static int[] randomPile(int size) {
        int[] ids=new int[size];
        int[] faces={HIT,HIT,GUARD,GUARD,PLUS,WALL,WAVE_CARD,WOUND};
        for(int i=0;i<size;i++) ids[i]=faces[random.nextInt(faces.length)];
        return ids;
    }

    // Optional hand-computed triple: loss, bottles spent, zero-based win turn.
    // Return the turn of the drink, -1 for a saved bottle, -2 for no victory.
    private static int belt(String name,Input in,int... expected) {
        trial=name;
        belts++;
        Scores best=new Scores(in.hp-1);
        enumerate(in,new Board(in),best);
        Job job=Job.belt(in,1000000,1000000000L);
        Route r=job.advance(Long.MAX_VALUE);
        require(r!=null && r.settled,"inconclusive belt search");
        require(job.terminalExample()==null,"belt search must not report a terminal defeat");
        int used=(long)best.loss[1]+in.potionExpectedHp<best.loss[0]?1:0;
        int loss=best.loss[used], turn=best.earliest[used];
        if(expected.length!=0) {
            require(expected.length==3 && loss==expected[0] && used==expected[1] && turn==expected[2],
                    "oracle disagrees with fixture: "+loss+"/"+used+"/"+turn);
        }
        if(loss==NONE) {
            require(r.moves==null,"unexpected win "+Arrays.toString(r.moves));
            noWin++;
            return -2;
        }
        require(r.moves!=null && r.loss==loss && r.potions==used && r.round==turn,
                "opening HP="+in.hp+" loss by tier="+Arrays.toString(best.loss)
                        +" turns="+Arrays.toString(best.earliest)+" got "+r.loss+"/"+r.potions
                        +"/"+r.round+" moves="+Arrays.toString(r.moves));
        if(in.hp-loss==1) oneHp++;
        if(loss>0) {
            if(used==0) injuredSaved++;
            else if(in.blockPotion>0) injuredBlock++;
            else injuredStrength++;
        }
        return replay(in,r);
    }

    private static void rejectBelt(String name,Input in) {
        try {
            Job.belt(in,1000000,1000000000L);
            throw new AssertionError("accepted "+name);
        } catch(IllegalArgumentException expected) {
            // These inputs require a different policy or the native search.
        }
    }

    private static void beltExamples() {
        Input in=duel(18,12,0,pile(HIT),pile(HIT,HIT),3,14);
        in.hp=6;
        require(belt("survive at one HP",in,5,1,2)==1,"must save block for the larger hit");
        in.hp=5;
        require(belt("exactly lethal",in)==-2,"zero HP is not survival");
        in=duel(18,12,0,pile(HIT),pile(HIT,HIT),14,3);
        in.hp=6;
        require(belt("drink before lethal",in,5,1,2)==0,"late block cannot revive");
        in=duel(24,12,0,pile(HIT),pile(),3,4,13);
        in.hp=9;
        require(belt("third turn after reshuffles",in,8,1,3)==2,"wrong late block");
        in=duel(12,12,0,pile(HIT,GUARD),pile(HIT,HIT),18,4);
        in.hp=7;
        // Attack first loses 6 and wins next turn. Guard first loses 1+4.
        require(belt("one HP over speed",in,5,1,2)==0,"must protect the first turn");
        in=duel(6,12,0,pile(WOUND),pile(HIT),15);
        in.hp=2; in.block=2; in.energy=0;
        require(belt("block without playable cards",in,1,1,1)==0,"missed zero energy drink");

        in=duel(16,0,2,pile(HIT),pile(HIT,HIT),3,1);
        in.hp=5;
        // Both routes win. Saving the potion would cost exactly one more HP.
        require(belt("one HP over bottle",in,3,1,1)==0,"strength needed on both hits");
        in.potionExpectedHp=1;
        require(belt("one HP tie",in,4,0,2)==-1,"must save even when drinking wins earlier");
        in.potionExpectedHp=0;
        in.frames[1].attacks[0]=0;
        require(belt("same damage save strength",in,3,0,2)==-1,"spent for speed");
        in.hp=3;
        require(belt("lethal before draw",in)==-2,"continued after dying");
        in=duel(4,0,2,pile(HIT),pile(HIT),2);
        in.hp=3; in.strength=-6;
        require(belt("strength cancels negative stat",in,2,1,1)==0,"wrong attack scaling");
        in=duel(12,0,2,pile(HIT),pile(HIT,HIT),2,0);
        in.hp=3;
        require(belt("earliest saved win",in,2,0,1)==-1,"missed earliest win in same tier");
        in=duel(6,12,0,pile(HIT),pile());
        in.hp=1;
        require(belt("one HP immediate win",in,0,0,0)==-1,"potion unnecessary");

        in=duel(12,12,0,pile(HIT),pile(HIT),9);
        in.potionExpectedHp=9;
        require(belt("exact threshold",in,9,0,1)==-1,"must be strictly greater");
        in.frames[0].attacks[0]=10;
        require(belt("above threshold",in,0,1,1)==0,"saves more than expected");
        in.hp=10; in.potionExpectedHp=99;
        require(belt("only winning line",in,0,1,1)==0,"survival beats high price");

        in=duel(12,0,0,pile(HIT),pile(HIT),9);
        in.fire=20;
        for(int price:new int[]{0,8,9,10,99}) {
            in.potionExpectedHp=price;
            Route fire=TurnPlanner.solve(in,1000000,Long.MAX_VALUE);
            boolean use=price<9;
            require(fire.settled && fire.moves!=null && fire.loss==(use?0:9)
                    && fire.potions==(use?1:0) && fire.round==(use?0:1),"fire price "+price);
        }

        // At 80/80 a nine point hit costs only three HP after Burning Blood.
        in.victoryHeal=6; in.maxHp=80;
        for(int price:new int[]{2,3,4}) {
            in.potionExpectedHp=price;
            Route fire=TurnPlanner.solve(in,1000000,Long.MAX_VALUE);
            require(fire.settled && fire.moves!=null && fire.potions==(price<3?1:0),
                    "capped victory healing and potion price "+price);
        }
        in.hp=70;
        Route wounded=TurnPlanner.solve(in,1000000,Long.MAX_VALUE);
        require(wounded.potions==1,"both routes receive the full heal when wounded");
        in=duel(12,12,0,pile(HIT),pile(HIT),6);
        in.victoryHeal=6; in.maxHp=80;
        Route cappedHeal=Job.belt(in,1000000,1000000000L).advance(Long.MAX_VALUE);
        require(cappedHeal!=null && cappedHeal.moves!=null && cappedHeal.loss==6 && cappedHeal.potions==0,
                "keep a free bottle if the heal already reaches max HP");
        trial="belt limits";
        in=duel(8,0,2,pile(HIT),pile(HIT),0);
        in.frames[1]=null;
        Job partial=Job.belt(in,1000000,1000000000L);
        Route r=partial.advance(Long.MAX_VALUE);
        require(r!=null && !r.settled && partial.terminalExample()==null,
                "missing frame could hide a slower potion-free win");
        in=duel(18,12,0,pile(HIT),pile(HIT,HIT),3,14);
        Job capped=Job.belt(in,1,1000000000L);
        r=capped.advance(Long.MAX_VALUE);
        require(r!=null && !r.settled && capped.terminalExample()==null,"certified truncated search");
        in.blockPotion=0;
        rejectBelt("no modeled potion",in);
        in.strengthPotion=2; in.blockPotion=12;
        rejectBelt("two modeled potions",in);
        in.blockPotion=0; in.curl=10;
        rejectBelt("reactive armor",in);
    }

    private static void beltRandom() {
        random.setSeed(784255193L);
        for(int i=0;i<2048;i++) {
            boolean guard=(i&1)==0;
            int[] attacks=new int[1+random.nextInt(2)];
            for(int j=0;j<attacks.length;j++) attacks[j]=random.nextInt(21);
            Input in=duel(1+random.nextInt(28),guard?(i%8==0?24:12):0,guard?0:(i%8==1?4:2),
                    randomPile(1+random.nextInt(3)),randomPile(random.nextInt(6)),attacks);
            in.hp=1+random.nextInt(i%4<2?6:80);
            in.discard=randomPile(random.nextInt(3));
            in.handSize=1+random.nextInt(3); in.energy=random.nextInt(4); in.recharge=1+random.nextInt(3);
            in.block=random.nextInt(7); in.strength=random.nextInt(9)-5; in.dexterity=random.nextInt(5)-2;
            for(int j=0;j<=attacks.length;j++) in.frames[j].armor[0]=random.nextInt(5);
            for(int j=0;j<attacks.length;j++) in.seeds[j]=random.nextLong();
            in.frames[attacks.length].attacks[0]=300;
            belt("belt random "+i,in);
            in.potionExpectedHp=1+i%18;
            belt("priced belt random "+i,in);
        }
    }
    public static void main(String[] args) {
        examples();
        for(int i=0;i<2048;i++) {
            boolean guard=(i&1)==0;
            int[] attacks=new int[random.nextInt(3)];
            for(int j=0;j<attacks.length;j++) attacks[j]=random.nextInt(16);
            Input in=duel(1+random.nextInt(28),guard?(i%8==0?24:12):0,guard?0:(i%8==1?4:2),
                    randomPile(1+random.nextInt(3)),randomPile(random.nextInt(6)),attacks);
            in.discard=randomPile(random.nextInt(3));
            in.handSize=1+random.nextInt(3); in.energy=random.nextInt(4); in.recharge=1+random.nextInt(3);
            in.block=random.nextInt(7); in.strength=random.nextInt(9)-5; in.dexterity=random.nextInt(5)-2;
            for(int j=0;j<=attacks.length;j++) in.frames[j].armor[0]=random.nextInt(5);
            for(int j=0;j<attacks.length;j++) in.seeds[j]=random.nextLong();
            check("random "+i,in);
        }
        require(saved>0 && laterBlock>0 && strengthWins>0 && deferred>0,"missing classes of outcomes");
        System.out.println("OptionalPotionTest OK: "+tests+" cases, "+visits+" oracle states, "+saved
                +" saved ("+slower+" slower), "+blockWins+" block ("+laterBlock+" delayed), "
                +strengthWins+" strength, "+deferred+" fallback");
        visits=0;
        beltExamples();
        beltRandom();
        require(injuredBlock>0 && injuredStrength>0 && injuredSaved>0 && oneHp>0 && noWin>0,
                "missing belt outcomes");
        System.out.println("OptionalPotionTest belt OK: "+belts+" cases, "+visits+" oracle states, "
                +injuredBlock+" injured block, "+injuredStrength+" injured strength, "+injuredSaved
                +" injured saved, "+oneHp+" at one HP, "+noWin+" no win");
    }
}
