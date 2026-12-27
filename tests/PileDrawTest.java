package sts1solver.fast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static sts1solver.fast.TurnPlanner.*;

/** Direct draws can start mid-hand. Check every word boundary, a full hand,
 * the final available shuffle and reusing the same permutation across siblings. */
public final class PileDrawTest {
    private static void same(State a,State b) {
        if(a.n!=b.n || a.hand!=b.hand || a.draw!=b.draw || a.discard!=b.discard ||
                a.d0!=b.d0 || a.d1!=b.d1 || a.d2!=b.d2 || a.x0!=b.x0 ||
                a.x1!=b.x1 || a.x2!=b.x2 || a.shuffle!=b.shuffle)
            throw new AssertionError("pile order, cleared cells or shuffle cursor changed");
    }

    private static void check(Deck deck,State parent,int amount) {
        List<Integer> draw=new ArrayList<>(),discard=new ArrayList<>();
        for(int i=0;i<parent.draw;i++) draw.add(parent.draw(i));
        for(int i=0;i<parent.discard;i++) discard.add(parent.discarded(i));
        State expected=new State();
        expected.shuffle=parent.shuffle;
        State actual=new State();
        actual.copyPiles(parent);
        boolean complete=deck.draw(actual,amount);
        for(int i=0;i<parent.n;i++) expected.give(parent.hand(i));
        for(int i=0;i<amount && expected.n<10;i++) {
            if(draw.isEmpty()) {
                if(discard.isEmpty() && i==0) break;
                if(expected.shuffle==deck.in.seeds.length) {
                    if(complete) throw new AssertionError("unavailable shuffle accepted");
                    return;
                }
                draw.addAll(discard);
                discard.clear();
                Collections.shuffle(draw,new Random(deck.in.seeds[expected.shuffle++]));
                if(draw.isEmpty()) break;
            }
            expected.give(draw.remove(draw.size()-1));
        }
        for(int id:draw) expected.putDraw(id);
        for(int id:discard) expected.drop(id);
        if(!complete) throw new AssertionError("unexpected budget failure");
        same(expected,actual);
    }

    private static void emptyThenReal(Deck deck) {
        State parent=new State();
        parent.putDraw(1);
        for(int ask:new int[]{1,2,1}) {
            State s=new State();
            s.copyPiles(parent);
            if(!deck.draw(s,ask) || !deck.draw(s,1) || s.n!=1 || s.hand(0)!=1 ||
                    s.shuffle!=ask-1) throw new AssertionError("wrong empty shuffle count");
            // These branches have identical cards and different RNG cursors.
            // Only one requested an extra draw before the discard arrived.
            for(int id:new int[]{2,3,4,2,1,3}) s.drop(id);
            check(deck,s,3);
        }
    }

    public static void main(String[] args) {
        Random random=new Random(429485782L);
        Input in=new Input();
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=random.nextLong();
        Deck deck=new Deck(in);
        emptyThenReal(deck);
        int cases=0;
        for(int size=0;size<=MAX_PILE;size++) {
            for(int held=0;held<=10;held++) {
                for(int i=0;i<2;i++) {
                    State parent=new State();
                    parent.shuffle=i==0?0:in.seeds.length-1;
                    for(int k=0;k<held;k++) parent.give(1+random.nextInt(15));
                    int initial=i==0?size:random.nextInt(5);
                    for(int k=0;k<initial;k++) parent.putDraw(1+random.nextInt(15));
                    int spent=i==0?random.nextInt(MAX_PILE+1):size;
                    for(int k=0;k<spent;k++) parent.drop(1+random.nextInt(15));
                    State saved=new State();
                    saved.copyPiles(parent);
                    for(int count=12;count>=0;count--) { check(deck,parent,count); cases++; }
                    same(saved,parent);
                }
            }
        }
        // Reaching an empty draw pile does not consume the next seed unless
        // a card is actually requested and there is room for it.
        State s=new State();
        s.shuffle=in.seeds.length;
        s.putDraw(4);
        s.drop(3);
        if(!deck.draw(s,1) || deck.draw(s,1) || s.shuffle!=in.seeds.length || s.discarded(0)!=3)
            throw new AssertionError("shuffle availability");
        System.out.println("PileDrawTest OK: "+cases+" direct draws");
    }
}
