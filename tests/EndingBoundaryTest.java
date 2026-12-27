package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;

/** Verify the single-reshuffle precondition used by the short finish pass. */
public final class EndingBoundaryTest {
    private static void verify(boolean hasSeed) {
        Input in=new Input();
        in.hp=60;
        in.enemies=3;
        in.enemyHp=Input.pack(20,0)|Input.pack(20,1)|Input.pack(20,2);
        in.energy=in.recharge=3;
        in.handSize=5;
        in.statusToken=3;
        in.hand=new int[]{1};
        in.draw=new int[0];
        in.discard=new int[]{2};
        in.cards[1]=new Card(POMMEL,1,9,0,2,true,false);
        in.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[3]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.frames[0]=new Frame();
        in.frames[1]=new Frame();
        Search search=new Search(in,512,Long.MAX_VALUE);
        search.checking=true;
        State start=search.root(),after=new State();
        start.shuffle=in.seeds.length-(hasSeed?1:0);

        // Two cards requested, one available. The played card only enters
        // discard after the draw completes. No second seed is needed.
        search.actions[0]=-1;
        search.play(start,after,0,in.cards[1],0,1,0,-1,0);
        if((search.actions[0]>=0)!=hasSeed)
            throw new AssertionError("Incomplete play marked as available");
        if(hasSeed && (after.shuffle!=in.seeds.length || after.n!=1 ||
                after.hand(0)!=2 || after.discard!=1 || after.discarded(0)!=1))
            throw new AssertionError("Last shuffle did not yield a complete play");

        // Ethereal leaves the hand before the deal. The single discarded
        // card is the only card that can be drawn from the final shuffle.
        start.hand=3;
        search.endTurn(start,after,0);
        if((after.intent==in.frames[1])!=hasSeed)
            throw new AssertionError("Turn did not require exactly one seed");
        if(hasSeed && (after.shuffle!=in.seeds.length || after.n!=1 ||
                after.hand(0)!=2 || after.discard!=0))
            throw new AssertionError("Turn reused an empty discard pile");
    }

    public static void main(String[] args) {
        verify(true);
        verify(false);
        System.out.println("Last shuffle and exhausted seed checks OK");
    }
}
