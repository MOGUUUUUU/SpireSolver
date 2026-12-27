package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static sts1solver.fast.TurnPlanner.*;
import static sts1solver.fast.HandOrderKernel.*;
import sts1solver.fast.SimpleCards;

/**
 * A single native replay owns these references. No game object enters a
 * planner or survives the verification fork. Equal faces can be packed
 * together in the search, but a surviving card must still occupy its exact
 * physical position after a discard, draw, scry or reshuffle.
 */
final class ReplayPiles {
    private final Input in;
    private final AbstractCard[] hand=new AbstractCard[10];
    private final AbstractCard[] draw=new AbstractCard[MAX_PILE];
    private final AbstractCard[] discard=new AbstractCard[MAX_PILE];
    private AbstractCard[] exhaust;
    private int n,d,x,e,priorExhaust;

    ReplayPiles(Input input) { in=input; }

    // A null in the active prefix means a new native instance (Anger, Shiv
    // or a generated status). The numeric checkpoint checks its exact face.
    private static boolean same(AbstractCard[] expected,List<AbstractCard> actual,int count) {
        if(actual.size()!=count) return false;
        for(int i=0;i<count;i++) {
            AbstractCard card=actual.get(i);
            if(expected[i]==null) expected[i]=card;
            else if(expected[i]!=card) return false;
        }
        return true;
    }

    String check() {
        AbstractPlayer p=AbstractDungeon.player;
        if(!p.limbo.isEmpty() || p.cardInUse!=null) return "limbo";
        if(exhaust==null) {
            n=p.hand.size(); d=p.drawPile.size(); x=p.discardPile.size();
            if(n>hand.length || d>draw.length || x>discard.length) return "capacity";
            priorExhaust=e=p.exhaustPile.size();
            exhaust=p.exhaustPile.group.toArray(new AbstractCard[e+10]);
        }
        if(!same(hand,p.hand.group,n)) return "physicalHand";
        if(!same(draw,p.drawPile.group,d)) return "physicalDraw";
        if(!same(discard,p.discardPile.group,x)) return "physicalDiscard";
        List<AbstractCard> actual=p.exhaustPile.group;
        if(e!=actual.size()) return "exhaustSize";
        // The game shuffles the list of ethereal triggers separately from
        // shuffleRng. Only allow permutations *within the new batch*. Check
        // every physical member, then pin the native order for future steps.
        for(int i=0;i<e;i++) if(exhaust[i]!=actual.get(i)) {
            if(i<priorExhaust) return "exhaustPrefix";
            int j=i+1;
            while(j<e && exhaust[j]!=actual.get(i)) j++;
            if(j==e) return "physicalExhaust";
            exhaust[j]=exhaust[i];
            exhaust[i]=actual.get(i);
        }
        priorExhaust=e;
        return null;
    }

    private AbstractCard remove(int i) {
        AbstractCard card=hand[i];
        System.arraycopy(hand,i+1,hand,i,--n-i);
        return card;
    }
    private boolean draw(int count,int cursor) {
        if(count<0 || n+count>10) return false;
        while(count-->0) {
            if(d==0) {
                if(x==0 || cursor>=in.seeds.length) return false;
                // Independent of the planner's cached permutation and packed deal.
                Collections.shuffle(Arrays.asList(discard).subList(0,x),new Random(in.seeds[cursor++]));
                System.arraycopy(discard,0,draw,0,x);
                d=x; x=0;
            }
            hand[n++]=draw[--d];
        }
        return true;
    }

    /** Stage the next decision before the native action starts. Terminal
     * cleanup is checked by the native result, not predicted as a decision. */
    boolean expect(State before,int move,State next) {
        return expect(before,move,next,0L);
    }
    boolean expect(State before,int move,State next,long answer) {
        int slot=index(move);
        if(next==null) return true;
        if(slot==POTION) return draw(next.handCount()-n,before.shuffleCount());
        if(e+11>exhaust.length) exhaust=Arrays.copyOf(exhaust,e+16);
        if(answer!=0) {
            AbstractCard played=move==CHIP?null:remove(slot);
            int kind=move==CHIP?0:in.cards[token(move)].kind;
            if(!draw(size(answer)-n,before.shuffleCount())) return false;
            AbstractCard[] offered=Arrays.copyOf(hand,n);
            for(int i=0;i<moved(answer);i++) {
                AbstractCard card=remove(moveSlot(answer,i));
                if(card!=offered[move(answer,i)]) return false;
                hand[n++]=card;
            }
            for(int i=0;i<picked(answer);i++) {
                AbstractCard card=remove(clickSlot(answer,i));
                if(card!=offered[pick(answer,i)]) return false;
                if(kind==PURITY) exhaust[e++]=card;
                else if(kind==FORETHOUGHT) {
                    System.arraycopy(draw,0,draw,1,d++);
                    draw[0]=card;
                } else discard[x++]=card;
            }
            if(move==CHIP) {
                if(!draw(next.handCount()-n,before.shuffleCount())) return false;
            } else if(kind==PURITY) exhaust[e++]=played;
            else discard[x++]=played;
            return n==next.handCount() && d==next.drawCount() && x==next.discardCount();
        }
        if(slot==END) {
            int retained=0;
            for(int i=0;i<n;i++) if(in.cards[before.hand(i)].kind==BURN) discard[x++]=hand[i];
            for(int i=n-1;i>=0;i--) {
                int kind=in.cards[before.hand(i)].kind;
                if(kind==ETHEREAL) exhaust[e++]=hand[i];
                else if(kind!=MIRACLE && kind!=BURN) discard[x++]=hand[i];
            }
            for(int i=0;i<n;i++) if(in.cards[before.hand(i)].kind==MIRACLE) hand[retained++]=hand[i];
            n=retained;
            int statuses=next.handCount()+next.drawCount()+next.discardCount()-n-d-x;
            if(statuses<0 || statuses>MAX_PILE-x || statuses>0 && in.statusToken==0) return false;
            while(statuses-->0) discard[x++]=null;
            if(!draw(next.handCount()-n,before.shuffleCount())) return false;
        } else {
            AbstractCard played=remove(slot);
            Card c=in.cards[token(move)];
            int pick=chosen(move);
            switch(c.kind) {
                case SimpleCards.DROPKICK: case SimpleCards.HEEL_HOOK: case SimpleCards.COMPILE_DRIVER:
                case POMMEL: case SHRUG: case COOL: case EMPTY_MIND:
                    if(!draw(next.handCount()-n,before.shuffleCount())) return false;
                    break;
                case SimpleCards.TERROR: case MADNESS: case PURITY:
                    exhaust[e++]=played; played=null; break;
                case PREPARED:
                    if(!draw(Math.min(Math.min(10-n,c.magic),d+x),before.shuffleCount())) return false;
                    while(n>0) discard[x++]=remove(n-1);
                    break;
                case FORETHOUGHT:
                    if(n==1) {
                        System.arraycopy(draw,0,draw,1,d++);
                        draw[0]=remove(0);
                    }
                    break;
                case DAGGER: case SURVIVOR:
                    if(c.kind==DAGGER && d+x>0 && !draw(1,before.shuffleCount())) return false;
                    if(pick>=0) discard[x++]=remove(pick>slot?pick-1:pick);
                    else if(n==1) discard[x++]=remove(0);
                    break;
                case SCRY:
                    if(pick>=0) {
                        AbstractCard top=draw[--d];
                        if(pick==0 || pick==2) discard[x++]=top;
                        if(pick>0) discard[x++]=draw[--d];
                        if(pick==1) draw[d++]=top;
                        if(pick==3) discard[x++]=top;
                    }
                    break;
                case BLADES: case CLOAK:
                    for(int i=0;i<c.magic;i++) {
                        if(n<10) hand[n++]=null;
                        else discard[x++]=null;
                    }
                    break;
                case ANGER: discard[x++]=null; break;
                case INFLAME: case DEFRAG: case FOOTWORK: played=null; break;
                case CATALYST: case SHIV: case MIRACLE: case PUMMEL: case ENERGY:
                case SHOCKWAVE: case INTIMIDATE:
                case EXHAUST: case SLIMED: exhaust[e++]=played; played=null; break;
                default: break;
            }
            if(played!=null) discard[x++]=played;
        }
        return n==next.handCount() && d==next.drawCount() && x==next.discardCount();
    }
}
