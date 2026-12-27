package sts1solver.fast;

import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** Compare the bounded hand policy with the original ordered search over
 * the same moves. Both must finish. The card and replay oracles in the
 * other tests check transitions independently. */
public final class DuelDifferentialTest {
    private static final int HIT=1, GUARD=2, WEAKEN=3, SURVIVE=4, DANCE=5, COVER=6,
            THROW=7, CURSE=8, KNIFE=9, POMMEL_CARD=10, SHRUG_CARD=11, UPGRADED=12;
    private static final Random random=new Random(89450017);

    private static Input setup() {
        Input in=new Input();
        in.enemies=1; in.enemyHp=140; in.hp=100;
        in.energy=in.recharge=3; in.handSize=5; in.shivToken=KNIFE;
        in.frames[0]=new Frame();
        in.hand=in.draw=in.discard=new int[0];
        in.cards[HIT]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[GUARD]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[WEAKEN]=new Card(NEUTRALIZE,0,3,0,1,true,false);
        in.cards[SURVIVE]=new Card(SURVIVOR,1,0,8,0,false,true);
        in.cards[DANCE]=new Card(BLADES,1,0,0,3,false,true);
        in.cards[COVER]=new Card(CLOAK,1,0,6,1,false,true);
        in.cards[THROW]=new Card(DAGGER,1,9,0,0,true,false);
        in.cards[CURSE]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.cards[KNIFE]=new Card(SHIV,0,4,0,0,true,false);
        in.cards[POMMEL_CARD]=new Card(POMMEL,1,8,0,2,true,false);
        in.cards[SHRUG_CARD]=new Card(SHRUG,1,0,8,0,false,true);
        in.cards[UPGRADED]=new Card(BLADES,1,0,0,4,false,true);
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=random.nextLong();
        return in;
    }

    private static int[] pile(int n) {
        int[] p=new int[n];
        int[] cards={HIT,HIT,GUARD,SURVIVE,WEAKEN,CURSE,THROW,COVER,DANCE,KNIFE,POMMEL_CARD,SHRUG_CARD};
        for(int i=0;i<n;i++) p[i]=cards[random.nextInt(cards.length)];
        return p;
    }
    public static void main(String[] args) {
        int total=Integer.getInteger("sts1solver.duelCases",400),active=0,wins=0;
        if(total<=0) throw new IllegalArgumentException("Expected a positive case count");
        long old=0,now=0;
        int dagger=0,drawn=0,survive=0,perfect=0;
        for(int i=0;i<total;i++) {
            Input in=setup();
            in.enemyHp=15+random.nextInt(30);
            in.hand=pile(3+random.nextInt(3));
            in.hand[0]=i%2==0?THROW:SURVIVE;
            in.hand[1]=i%3==0?DANCE:COVER;
            in.draw=pile(random.nextInt(10));
            in.discard=pile(random.nextInt(7));
            in.handSize=3+random.nextInt(2);
            in.energy=1+random.nextInt(2); in.recharge=1+random.nextInt(2);
            in.strength=random.nextInt(7)-3; in.dexterity=random.nextInt(7)-3;
            in.weak=random.nextInt(4); in.vulnerable=random.nextInt(4);
            in.statusToken=CURSE;
            for(int t=0;t<3;t++) {
                Frame f=in.frames[t]=new Frame();
                f.armor[0]=random.nextInt(8);
                f.attacks[0]=t<2?random.nextInt(25):250;
                f.vulnerable=random.nextInt(2); f.weak=random.nextInt(2);
                f.frail=random.nextInt(2); f.enrage=random.nextInt(4);
            }
            Search fast=new Search(in,13000000,Long.MAX_VALUE);
            fast.labelLimit=1300000; Route out=fast.run();
            if(fast.catalog!=null) active++;
            // No pile contains 15. This unreferenced energy source disables
            // DuelPolicy and hand reuse without changing any legal action.
            in.cards[15]=new Card(MIRACLE,0,0,0,1,false,true);
            Search plain=new Search(in,13000000,Long.MAX_VALUE);
            plain.labelLimit=1300000; Route oracle=plain.run();
            in.cards[15]=null;
            if(!oracle.settled || !out.settled)
                throw new AssertionError("Inconclusive duel "+i+" fast "+out.generated+
                        "/"+fast.queued+" ordered "+oracle.generated+"/"+plain.queued);
            if(out.loss!=oracle.loss || out.round!=oracle.round || out.potions!=oracle.potions ||
                    (out.moves==null)!=(oracle.moves==null))
                throw new AssertionError("Mismatch trial "+i+" "+out.loss+" "+out.round+" vs "+oracle.loss+" "+oracle.round);
            // An optional potion may only be set aside for a completed
            // lossless search. Check both absence and earliest winning turn
            // against the unrestricted, non-catalogue ordered search.
            Job guarded=Job.perfect(in,13000000,Long.MAX_VALUE);
            Route exact=guarded.advance(Long.MAX_VALUE);
            boolean safe=oracle.moves!=null && oracle.loss==0;
            if(exact==null || !exact.settled || (exact.moves!=null)!=safe ||
                    safe && (exact.loss!=0 || exact.round!=oracle.round || exact.potions!=0) ||
                    guarded.terminalExample()!=null)
                throw new AssertionError("No-loss search mismatch at "+i);
            if(safe) perfect++;
            if(i==0) {
                Job capped=Job.perfect(in,1,0);
                Route none=capped.advance(Long.MAX_VALUE);
                if(none==null || none.settled || none.moves!=null || capped.terminalExample()!=null)
                    throw new AssertionError("Capped search must defer");
            }
            if(out.moves!=null) {
                wins++;
                State[] path=checkpoints(in,out);
                for(int k=0;k<out.moves.length;k++) {
                    State s=path[k]; int move=out.moves[k], index=index(move), id=token(move);
                    if(index==END) continue;
                    assert s.hand(index)==id && s.energy>=in.cards[id].cost;
                    if(id==THROW) dagger++;
                    if(id==SURVIVE) survive++;
                    if(chosen(move)<0)continue;
                    assert chosen(move)!=index;
                    if(chosen(move)==s.n) {
                        drawn++;
                        assert id==THROW;
                        int reveal=s.draw>0?s.draw(s.draw-1):s.discarded(s.nextDiscardIndex(in));
                        assert reveal==face(move);
                    } else {
                        assert chosen(move)<s.n && s.hand(chosen(move))==face(move);
                    }
                }
            }
            old+=oracle.generated; now+=out.generated;
        }
        if(total>=400 && (active==0 || drawn==0 || survive==0 || now>=old))
            throw new AssertionError("Missing reuse or discard coverage");
        System.out.println("DuelDifferentialTest OK: "+total+" cases, "+perfect+" no-loss, "+wins+" wins, "+active+
                " catalogs, "+dagger+" daggers, "+drawn+" drawn discards, "+survive+" Survivor plays, "+
                old+" vs "+now+" candidates");
    }
}
