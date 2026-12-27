package sts1solver.fast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static sts1solver.fast.TurnPlanner.*;

/** Independent list-based end-of-turn oracle, including hash collisions. */
public final class DeckTransitionsTest {
    private static final Random RANDOM=new Random(0x5eedfacedL);

    private static void verify(Deck deck, State s,int added) {
        List<Integer> hand=new ArrayList<>(), draw=new ArrayList<>(), discard=new ArrayList<>();
        for(int i=0;i<s.n;i++) hand.add(s.hand(i));
        for(int i=0;i<s.draw;i++) draw.add(s.draw(i));
        for(int i=0;i<s.discard;i++) discard.add(s.discarded(i));
        int next=s.shuffle;
        for(int i=hand.size()-1;i>=0;i--) {
            int face=hand.get(i);
            if(face==2) continue; // Miracle
            hand.remove(i);
            if(face!=3) discard.add(face); // Ethereal
        }
        for(int i=0;i<added;i++) discard.add(3);
        for(int i=0;i<deck.in.handSize && hand.size()<10;i++) {
            if(draw.isEmpty()) {
                // The initial request stops at two empty piles. If a
                // partial draw has already happened, its queued shuffle
                // still runs even when there is nothing to move.
                if(discard.isEmpty() && i==0) break;
                if(next>=deck.in.seeds.length) {
                    assert deck.afterDraw(s,added)==null;
                    assert deck.afterDraw(s,added)==null;
                    return;
                }
                draw.addAll(discard); discard.clear();
                Collections.shuffle(draw,new Random(deck.in.seeds[next++]));
                if(draw.isEmpty()) break;
            }
            hand.add(draw.remove(draw.size()-1));
        }
        Deal deal=deck.afterDraw(s,added);
        assert deal!=null;
        assert deck.afterDraw(s,added)==deal;
        State result=deal.after;
        assert result.n==hand.size() && result.draw==draw.size() && result.discard==discard.size();
        assert result.shuffle==next;
        for(int i=0;i<hand.size();i++) assert result.hand(i)==hand.get(i);
        for(int i=0;i<draw.size();i++) assert result.draw(i)==draw.get(i);
        for(int i=0;i<discard.size();i++) assert result.discarded(i)==discard.get(i);
        assert result.hand>>>(result.n*4)==0;
        for(int i=result.draw;i<MAX_PILE;i++) assert result.draw(i)==0;
        for(int i=result.discard;i<MAX_PILE;i++) assert result.discarded(i)==0;
    }

    private static void checkSuffixes() {
        for(int size=0;size<=MAX_PILE;size++) {
            for(int added=0;added<=16 && size+added<=MAX_PILE;added++) {
                State before=new State(),after=new State(),replayed=new State();
                before.hp=100;
                for(int i=0;i<size;i++) before.drop(1+RANDOM.nextInt(15));
                after.copy(before);
                for(int i=0;i<added;i++) after.drop(1+RANDOM.nextInt(15));
                TurnCatalog.Entry entry=new TurnCatalog.Entry();
                entry.record(before,after,new int[]{END},1);
                replayed.copy(before);
                entry.list[0].apply(replayed);
                assert replayed.discard==after.discard && replayed.x0==after.x0;
                assert replayed.x1==after.x1 && replayed.x2==after.x2;
            }
        }
    }

    public static void main(String[] args) {
        checkSuffixes();
        Input in=new Input();
        in.statusToken=3;
        for(int i=1;i<16;i++) in.cards[i]=new Card(i==2?MIRACLE:i==3?ETHEREAL:STRIKE,1,6,0,0,false,false);
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=RANDOM.nextLong();
        int count=0;
        for(int size=1;size<=10;size++) {
            in.handSize=size;
            Deck deck=new Deck(in);
            for(int trial=0;trial<2000;trial++) {
                State a=new State();
                int n=RANDOM.nextInt(11);
                int added=RANDOM.nextInt(7);
                for(int i=0;i<n;i++) a.give(1+RANDOM.nextInt(15));
                for(int i=RANDOM.nextInt(49);i>0;i--) a.putDraw(1+RANDOM.nextInt(15));
                for(int i=RANDOM.nextInt(49-n-added);i>0;i--) a.drop(1+RANDOM.nextInt(15));
                a.shuffle=RANDOM.nextInt(in.seeds.length+1);
                verify(deck,a,added);
                // Shuffle count and the high pile words deliberately share a hash slot.
                State b=new State();
                b.copyPiles(a);
                b.shuffle=(a.shuffle+1)%(in.seeds.length+1);
                if(b.draw>=17) { int old=b.takeDraw(); b.putDraw(old%15+1); }
                if(b.discard>32) b.x2=(b.x2 & ~15L)|((b.x2&15L)%15+1);
                verify(deck,b,added);
                verify(deck,a,added);
                count+=3;
            }
        }
        System.out.println("DeckTransitionsTest OK: "+count+" deals with collisions and exhausted shuffle budgets");
    }
}
