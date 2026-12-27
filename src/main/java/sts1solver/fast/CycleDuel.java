package sts1solver.fast;

import java.util.Arrays;
import static sts1solver.fast.TurnPlanner.*;

/**
 * One-reshuffle beam for additive hands. The first cycle keeps distinct
 * discard orders whenever they feed different hands into the shuffle.
 * After that shuffle all remaining hands are independent of discard order.
 * Stop before a second shuffle. The caller treats every result as bounded.
 */
final class CycleDuel {
    private static final int WIDTH=1024, MAX_CARDS=32, TARGET=1023;

    // Called only after DuelPolicy.supports. No mid-turn draw, retention,
    // energy change, status generation, scaling, or non-additive attacks.
    static boolean supports(Input in) {
        if(in.fire!=0 || in.forced || in.poison!=0 || in.artifact!=0 || in.curl!=0 || in.pendingEnergy() ||
                in.statusToken!=0 || in.handSize!=5 || in.hand.length<1 || in.hand.length>7 ||
                in.hand.length+in.draw.length+in.discard.length>MAX_CARDS) return false;
        int survivor=0;
        for(int[] pile:new int[][]{in.hand,in.draw,in.discard}) for(int id:pile) {
            switch(in.cards[id].kind) {
                case STRIKE: case DEFEND: case NEUTRALIZE: case WAVE: case ETHEREAL: case INERT: break;
                case SURVIVOR: if(++survivor>1) return false; break;
                default: return false;
            }
        }
        // Use this bounded horizon on enrage fights. Long, low-damage
        // duels are better served by the regular ordered search.
        Frame first=in.frames[0];
        return first!=null && (first.enrage>0 ||
                first.attacks[0]==0 && in.ensure(1) && in.frames[1].enrage>0);
    }

    private final Search search;
    private final Input in;
    private static final class Node extends State {
        long lo,hi;
        int slot;
        Node other;
    }
    private final Node[] seen=new Node[2048];
    private final Node[] children=new Node[2*WIDTH];
    private final Node[] current=new Node[WIDTH];
    private int count,cursor,size,ceiling=Integer.MAX_VALUE;
    private long lo,hi;
    private final int[] cards=new int[MAX_CARDS];

    CycleDuel(Search search) {
        this.search=search;
        in=search.in;
        current[0]=new Node();
        current[0].copy(search.root());
        size=1;
    }

    private static final class Change {
        int damage,block,anger,weak;
        long suffix,key;
        int[] actions;
        Change next;
    }
    private static final class Hand {
        long tokens;
        int discard;
        Change head;
        boolean exact;
    }
    private final Hand[] hands=new Hand[MAX_CARDS+1];
    private final State canonical=new State();
    private Hand hand;
    private int[] currentMoves;
    boolean collecting;
    private int nextLoss=Integer.MAX_VALUE,nextRound=Integer.MAX_VALUE;

    // A discarded ethereal card changes the deck size. Some branches reach
    // their second shuffle earlier than others. Keep a lower bound for every
    // such continuation after the enemy attack, before the next draw.
    void boundary(State s) {
        if(s.loss<nextLoss || s.loss==nextLoss && s.round<nextRound) {
            nextLoss=s.loss;
            nextRound=s.round;
        }
    }
    boolean mayImprove() {
        return nextLoss!=Integer.MAX_VALUE && search.competitive(nextLoss,0,nextRound);
    }

    // In the first cycle all branches at the same depth have the same
    // hand, forecast and remaining draw pile. A discarded ethereal curse
    // may change the shuffle size, so keep separate tables per pile size.
    void record(State after,int depth) {
        int start=hand.discard;
        long suffix=0;
        for(int j=after.discard-1;j>=start;j--) suffix=(suffix<<4)|after.discarded(j);
        long key=suffix;
        if(!hand.exact) {
            // At most seven tokens in this suffix. The number of known
            // slots per future hand is fixed by the start and end offsets.
            projectDiscard(after,start);
            key=lo;
        }
        int damage=TARGET-after.hp;
        Change replace=null;
        for(Change m=hand.head;m!=null;m=m.next) {
            if(m.key!=key) continue;
            if(m.damage>=damage && m.block>=after.block && m.anger<=after.anger && m.weak>=after.weak) return;
            if(m.damage<=damage && m.block<=after.block && m.anger>=after.anger && m.weak<=after.weak) replace=m;
        }
        Change m=replace;
        if(m==null) {
            m=new Change();
            m.next=hand.head;
            hand.head=m;
        }
        m.damage=damage; m.block=after.block;
        m.weak=after.weak; m.anger=after.anger;
        m.suffix=suffix; m.key=key;
        m.actions=Arrays.copyOf(search.actions,depth);
    }

    private void expand(State s) {
        if(s.shuffle>0 || s.armor!=0) {
            search.visit(s,0);
            return;
        }
        hand=hands[s.discard];
        if(hand==null || hand.tokens!=s.hand) {
            // Make the scratch target nonlethal. Actual damage and skill
            // triggers come from the same visit()/play() as the normal search.
            int max=0;
            for(int i=0;i<s.n;i++) {
                Card c=in.cards[s.hand(i)];
                if(c.hit>0) max+=Math.max(0,c.hit+s.strength)*3/2;
            }
            if(max>=TARGET) {
                search.visit(s,0);
                return;
            }
            hand=hands[s.discard]=new Hand();
            hand.discard=s.discard;
            hand.tokens=s.hand;
            hand.exact=drawMayExhaust(s);
            canonical.copy(s);
            canonical.hp=TARGET;
            canonical.block=canonical.loss=canonical.weak=canonical.anger=0;
            collecting=true;
            search.visit(canonical,0);
            collecting=false;
        }

        State x=search.stack[0];
        for(Change m=hand.head;m!=null && !search.stopped;m=m.next) {
            if(!search.admit()) break;
            if(m.damage>=s.hp) {
                // A real lethal line must end immediately, before a possible
                // overkill or forced discard in the stored suffix.
                currentMoves=null;
                search.visit(s,0);
                break;
            }
            x.copy(s);
            x.hp-=m.damage; x.anger+=m.anger;
            x.weak+=m.weak; x.block+=m.block;
            x.n=0; x.hand=0; x.energy=0;
            for(long k=m.suffix;k!=0;k>>>=4) x.drop((int)k&15);
            currentMoves=m.actions;
            search.endTurn(x,search.stack[1],m.actions.length-1);
        }
        currentMoves=null;
    }

    private boolean drawMayExhaust(State s) {
        for(int i=0;i<s.draw;i++) if(in.cards[s.draw(i)].kind==ETHEREAL) return true;
        return false;
    }
    private void insert(int first,int next,int token) {
        while(next>first && cards[next-1]>token) {
            cards[next]=cards[next-1];
            next--;
        }
        cards[next]=token;
    }
    private void pack(int n) {
        lo=hi=0;
        for(int i=0;i<n;i++) {
            if(i<16) lo|=(long)cards[i]<<(4*i);
            else hi|=(long)cards[i]<<(4*(i-16));
        }
    }
    // Sort within each known future hand independently. Preserve the real
    // piles on every node for the shuffle, card indices and full replay.
    private void projectDiscard(State s,int start) {
        int left=s.draw%in.handSize;
        int size=s.discard+s.n+s.draw-left;
        byte[] order=search.order(0,size);
        int n=0,right=size;
        while(right>0) {
            int first=n,end=Math.max(0,right-in.handSize+left);
            for(int i=right-1;i>=end;i--) {
                int index=order[i];
                if(index>=start && index<s.discard) insert(first,n++,s.discarded(index));
            }
            right=end; left=0;
        }
        pack(n);
    }
    private void project(State s) {
        if(s.shuffle==0) {
            boolean exact=drawMayExhaust(s);
            for(int i=0;i<s.n;i++) if(in.cards[s.hand(i)].kind==ETHEREAL) exact=true;
            if(exact) { lo=s.x0; hi=s.x1; }
            else projectDiscard(s,0);
            return;
        }
        for(int j=0;j<s.n+s.draw;j++) {
            int id=j<s.n?s.hand(j):s.draw(s.draw+s.n-j-1);
            insert(j-j%in.handSize,j,id);
        }
        pack(s.n+s.draw);
    }
    private static boolean dominates(State a,State b) {
        return a.hp<=b.hp && a.loss<=b.loss && a.anger<=b.anger && a.weak>=b.weak;
    }

    void offer(State s,int depth) {
        int cost=DuelPolicy.score(in,s,75);
        if(cost>=ceiling) return;
        project(s);
        int slot=(int)(((lo+117*hi+s.discard)*0x9e3779b97f4a7c15L)>>>53);
        for(Node e=seen[slot];e!=null;e=e.other) {
            if(e.stale || e.lo!=lo || e.hi!=hi || e.draw!=s.draw || e.discard!=s.discard) continue;
            if(dominates(e,s)) return;
            if(dominates(s,e)) e.stale=true;
        }
        Node out=children[count];
        if(out==null) children[count]=out=new Node();
        count++;
        out.copy(s);
        out.lo=lo; out.hi=hi; out.stale=false;
        out.other=seen[slot]; seen[slot]=out;
        out.parent=search.origin;
        out.actions=currentMoves!=null?currentMoves:Arrays.copyOf(search.actions,depth);
        out.rank=cost; out.slot=slot;
        if(count==children.length) {
            count=compact();
            if(count==WIDTH) ceiling=children[count-1].rank;
            Arrays.fill(seen,null);
            for(int i=0;i<count;i++) {
                Node v=children[i];
                v.other=seen[v.slot]; seen[v.slot]=v;
            }
        }
    }

    private int compact() {
        int left=0;
        for(int i=0;i<count;i++) if(!children[i].stale) {
            Node e=children[i];
            children[i]=children[left];
            children[left++]=e;
        }
        if(left>=WIDTH) Arrays.sort(children,0,left,(a,b)->Integer.compare(a.rank,b.rank));
        return Math.min(left,WIDTH);
    }

    boolean advance(long slice) {
        while(size>0) {
            while(cursor<size) {
                if(search.stopped) return true;
                if(System.nanoTime()>=slice) return false;
                State s=search.origin=current[cursor++];
                if(!search.competitive(s.loss,s.used,s.round)) continue;
                search.expanded++;
                expand(s);
            }
            Arrays.fill(seen,null);
            Arrays.fill(hands,null);
            size=compact();
            ceiling=Integer.MAX_VALUE;
            for(int i=0;i<size;i++) {
                current[i]=children[i];
                current[i].other=null;
                children[i]=null;
            }
            count=cursor=0;
        }
        return true;
    }
}
