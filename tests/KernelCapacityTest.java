package sts1solver.fast;

import java.util.Arrays;

import static sts1solver.fast.TurnPlanner.*;

/** Exercise the physical limits of each pile, independently of the native
 * adapter's smaller limit on the sum of the three starting piles. */
public final class KernelCapacityTest {
    private static final int HIT=1, WOUND=2, SPECIAL=3, KNIFE=4;

    private static int[] copies(int n,int id) {
        int[] cards=new int[n];
        Arrays.fill(cards,id);
        return cards;
    }
    private static Input duel(int discard,int... hand) {
        Input in=new Input();
        in.enemies=1; in.hp=5; in.enemyHp=6;
        in.energy=in.recharge=in.handSize=1;
        in.hand=hand; in.draw=new int[0]; in.discard=copies(discard,HIT);
        in.cards[HIT]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[WOUND]=new Card(INERT,-2,0,0,0,false,false);
        in.frames[0]=new Frame(); in.frames[1]=new Frame();
        in.frames[0].attacks[0]=in.frames[1].attacks[0]=30;
        return in;
    }
    private static State play(CombatKernel k,State from,int move) {
        State s=new State();
        if(!k.step(from,s,move)) throw new AssertionError("unexpected rejection "+move);
        return s;
    }
    private static void rejectRoot(Input in) {
        try {
            new CombatKernel(in).root();
            throw new AssertionError("overfull root accepted");
        } catch(IllegalArgumentException expected) {
            // A 49th nibble would overwrite slot 32 in the last word.
        }
    }
    private static void roots() {
        Input in=duel(48,copies(10,WOUND));
        in.draw=copies(48,HIT);
        in.draw[47]=in.discard[47]=WOUND;
        State s=new CombatKernel(in).root();
        assert s.handCount()==10 && s.drawCount()==48 && s.discardCount()==48;
        assert s.draw(32)==HIT && s.draw(47)==WOUND;
        assert s.discarded(32)==HIT && s.discarded(47)==WOUND;
        rejectRoot(duel(0,copies(11,HIT)));
        rejectRoot(duel(49,HIT));
        in=duel(0,HIT);
        in.draw=copies(49,HIT); in.draw[48]=WOUND;
        rejectRoot(in);
    }
    private static PhasePlanner phase(Input in,int status) {
        PhasePlanner.Wave now=new PhasePlanner.Wave(),next=new PhasePlanner.Wave();
        now.n=next.n=1;
        now.kind[0]=next.kind[0]=PhasePlanner.SMALL_SPIKE;
        now.hit[0]=in.frames[0].attacks[0]; now.status[0]=status;
        next.hit[0]=30;
        return new PhasePlanner(in,(wave,changes)->next,now,6,Long.MAX_VALUE,200,1,false);
    }
    private static void lastSlot() {
        // One Strike needs only one slot. Both planners must find the kill.
        Input in=duel(47,HIT);
        int strike=code(0,HIT,0,-1,0);
        CombatKernel k=new CombatKernel(in);
        assert play(k,k.root(),strike).enemy(0)==0;
        Route r=solve(in,200,Long.MAX_VALUE);
        assert r.settled && r.loss==0 && Arrays.equals(r.moves,new int[]{strike});
        PhasePlanner p=phase(in,0);
        assert p.step(p.root(),new PhasePlanner.Position(),strike);
        PhasePlanner.Proposal line=p.plan(4);
        assert line.win && !line.truncated && Arrays.equals(line.moves,r.moves);
    }
    private static void shivs() {
        Input in=duel(46,SPECIAL);
        in.shivToken=KNIFE;
        in.cards[KNIFE]=new Card(SHIV,0,4,0,0,true,false);
        in.cards[SPECIAL]=new Card(BLADES,1,0,0,3,false,true);
        int make=code(0,SPECIAL,-1,-1,0),stab=code(0,KNIFE,0,-1,0);
        CombatKernel k=new CombatKernel(in);
        State s=play(k,k.root(),make);
        assert s.discardCount()==47 && s.handCount()==3;
        s=play(k,s,stab);
        assert s.discardCount()==47 && s.handCount()==2;
        assert play(k,s,stab).enemy(0)==0;
        Route r=solve(in,200,Long.MAX_VALUE);
        assert r.loss==0 && Arrays.equals(r.moves,new int[]{make,stab,stab});

        // The played card frees one hand slot. Only the excess Shivs
        // enter discard, followed by the card that made them.
        in.hand=copies(10,WOUND); in.hand[0]=SPECIAL;
        in.cards[SPECIAL]=new Card(CLOAK,1,0,6,2,false,true);
        k=new CombatKernel(in);
        s=play(k,k.root(),make);
        assert s.handCount()==10 && s.hand(9)==KNIFE && s.discardCount()==48;
        assert s.discarded(46)==KNIFE && s.discarded(47)==SPECIAL;
        in.discard=copies(47,HIT);
        k=new CombatKernel(in);
        assert !k.step(k.root(),new State(),make);
        in.discard=copies(38,HIT);
        in.cards[SPECIAL]=new Card(BLADES,1,0,0,11,false,true);
        k=new CombatKernel(in);
        assert !k.step(k.root(),new State(),make);
    }
    private static void drawFirst() {
        // Dagger Throw can first empty a full discard pile. Its drawn
        // card and the Dagger then occupy slots zero and one.
        Input in=duel(48,SPECIAL);
        in.enemyHp=20;
        in.cards[SPECIAL]=new Card(DAGGER,1,9,0,1,true,false);
        CombatKernel k=new CombatKernel(in);
        State root=k.root();
        root.shuffle=31;
        State s=play(k,root,code(0,SPECIAL,0,1,HIT));
        assert s.shuffleCount()==32 && s.drawCount()==47 && s.handCount()==0;
        assert s.discardCount()==2 && s.discarded(0)==HIT && s.discarded(1)==SPECIAL;
        assert root.discardCount()==48 && root.shuffleCount()==31;
        root.shuffle=32;
        assert !k.step(root,new State(),code(0,SPECIAL,0,-1,0));

        // Drawing two from a lone discarded card needs both a real
        // shuffle and an empty shuffle. Do not borrow a 33rd seed.
        in.discard=new int[]{HIT};
        in.cards[SPECIAL]=new Card(POMMEL,1,9,0,2,true,false);
        int attack=code(0,SPECIAL,0,-1,0);
        k=new CombatKernel(in);
        root=k.root(); root.shuffle=31;
        assert !k.step(root,new State(),attack);
        assert root.shuffleCount()==31 && root.hand(0)==SPECIAL && root.discarded(0)==HIT;
        root.shuffle=30;
        s=play(k,root,attack);
        assert s.shuffleCount()==32 && s.hand(0)==HIT && s.discarded(0)==SPECIAL;
        in.draw=new int[]{HIT,WOUND}; in.discard=copies(47,HIT);
        k=new CombatKernel(in);
        root=k.root(); root.shuffle=32;
        s=play(k,root,attack);
        assert s.shuffleCount()==32 && s.discardCount()==48 && s.hand(0)==WOUND && s.hand(1)==HIT;
    }
    private static void extraDiscards() {
        Input in=duel(46,SPECIAL);
        in.enemyHp=20;
        in.draw=new int[]{WOUND,HIT};
        in.cards[SPECIAL]=new Card(SCRY,0,3,2,2,true,false);
        CombatKernel k=new CombatKernel(in);
        State root=k.root();
        assert !k.step(root,new State(),code(0,SPECIAL,0,2,0));
        State s=play(k,root,code(0,SPECIAL,0,1,0));
        assert s.drawCount()==1 && s.draw(0)==HIT && s.discardCount()==48;
        assert s.discarded(46)==WOUND && s.discarded(47)==SPECIAL;
        in.cards[SPECIAL]=new Card(ANGER,0,6,0,0,true,false);
        int anger=code(0,SPECIAL,0,-1,0);
        k=new CombatKernel(in);
        s=play(k,k.root(),anger);
        assert s.discardCount()==48 && s.discarded(46)==SPECIAL && s.discarded(47)==SPECIAL;
        in.discard=copies(47,HIT);
        k=new CombatKernel(in);
        assert !k.step(k.root(),new State(),anger);

        // The group search has a separate path for aimed basic attacks.
        // A missing slot for Anger's copy must not produce a settled loss.
        in.enemies=2; in.enemyHp|=Input.pack(20,1);
        in.frames[0].attacks[1]=30;
        Route r=solve(in,1000,Long.MAX_VALUE);
        assert r.moves==null && !r.settled && r.generated<1000;
    }
    private static void status() {
        Input in=duel(47,SPECIAL);
        in.statusToken=SPECIAL;
        in.cards[SPECIAL]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.cards[KNIFE]=new Card(EXHAUST,0,11,0,0,true,false);
        in.frames[0].attacks[0]=0; in.frames[0].status[0]=1;
        in.draw=new int[]{KNIFE};
        CombatKernel k=new CombatKernel(in);
        State s=play(k,k.root(),END);
        assert s.discardCount()==48 && s.discarded(47)==SPECIAL && s.hand(0)==KNIFE;
        Route route=solve(in,200,Long.MAX_VALUE);
        assert route.loss==0 && route.round==1 && route.moves[0]==END;

        // The packed phase path cannot silently append face zero and
        // advertise a winning Strike on a board rejected by step().
        in=duel(0,WOUND);
        in.frames[0].attacks[0]=0;
        in.draw=new int[]{HIT};
        PhasePlanner p=phase(in,1);
        assert !p.step(p.root(),new PhasePlanner.Position(),END);
        PhasePlanner.Proposal r=p.plan(4);
        assert !r.win && r.truncated;
    }
    public static void main(String[] args) {
        roots(); lastSlot(); shivs(); drawFirst(); extraDiscards(); status();
        System.out.println("KernelCapacityTest OK: full piles, generated cards, final shuffle seeds and statuses");
    }
}
