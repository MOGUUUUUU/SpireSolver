package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Bounds and a secondary turn-end beam for single-target decks
 * applying Weak. The action beam may discard a useful order too early,
 * especially when skills increase the attacker's strength. Ranking scores
 * only order candidates. Pruning and replay use real state transitions.
 */
final class DuelPolicy {
    private final Input in;
    private final State exposed=new State();
    private final HandResources bound;
    // Replace each draw with its hit/guard in the relaxed copy only. A
    // reachable draw is granted up front in floor(), including chained draws.
    // No permitted action gains energy, so an unaffordable draw stays so.
    DuelPolicy(Input original) {
        in=original;
        Input relaxed=new Input();
        relaxed.enemies=1; relaxed.hp=original.hp; relaxed.fire=original.fire;
        // Let HandResources grant every generated Shiv, whether or not
        // there is space to receive it in the real hand.
        relaxed.shivToken=original.shivToken;
        for(int i=1;i<original.cards.length;i++) {
            Card c=original.cards[i];
            if(c==null) continue;
            relaxed.cards[i]=c.kind==POMMEL || c.kind==SHRUG || c.kind==DAGGER?
                    new Card(WAVE,c.cost,c.hit,c.block,c.magic,c.aimed,c.skill):c;
        }
        bound=new HandResources(relaxed);
    }
    // The relaxed hand can only be better than the actual hand, even if
    // Survivor would have to discard one of these cards first. A shuffle,
    // an unknown card or too many cards disables the estimate entirely.
    int floor(State s,int ceiling) {
        State hand=s;
        int added=0;
        for(int i=0;i<hand.n;i++) {
            Card c=in.cards[hand.hand(i)];
            if(c.cost>s.energy || c.kind!=POMMEL && c.kind!=SHRUG && c.kind!=DAGGER) continue;
            if(hand==s) { exposed.copy(s); hand=exposed; }
            // Dagger Throw draws one before discarding. Ignore the forced
            // discard for this estimate, but never guess a future shuffle.
            int extra=c.kind==POMMEL?c.magic:1;
            if(added+extra>s.draw || hand.n+extra>7 || extra<0) return -1;
            for(int j=0;j<extra;j++) hand.give(s.draw(s.draw-1-added++));
        }
        return bound.unavoidable(hand,ceiling);
    }

    // Reuse ordered discards only when all hand effects are additive and
    // no card changes the available draw pile or hits a reactive target.
    static boolean additive(Input in) {
        if(in.enemies!=1 || in.attrition || in.branching || in.fire!=0 || in.forced || in.orbs!=0 ||
                in.slots!=0 || in.poison!=0 || in.curl!=0 || in.stance!=NEUTRAL || in.artifact!=0) return false;
        boolean weak=false;
        for(Card c:in.cards) if(c!=null) switch(c.kind) {
            case STRIKE: case DEFEND: case WAVE: case ETHEREAL: case INERT: case SURVIVOR: break;
            case NEUTRALIZE: weak=true; break;
            default: return false;
        }
        return weak;
    }

    // With no energy gain, a draw unaffordable at the start of the turn
    // stays so. Survivor can still discard it. End-turn effects and the
    // exact ordered suffix must be independent of the draw/discard piles.
    boolean reusableShivHand(State s,int depthLimit) {
        int token=in.shivToken;
        if(token<1 || token>=in.cards.length || in.cards[token]==null || in.cards[token].kind!=SHIV ||
                in.forced || in.curl!=0 || s.curl!=0 || s.poison!=0 || s.intent.status[0]!=0)
            return false;
        int suffix=s.n,plays=0;
        for(long cards=s.hand;cards!=0;cards>>>=4) {
            Card c=in.cards[(int)cards&15];
            if(c.cost<0 || c.cost>s.energy) continue;
            plays++;
            switch(c.kind) {
                case DAGGER: case POMMEL: case SHRUG: return false;
                case BLADES: case CLOAK:
                    // Even a Shiv that overflows a full hand can reach the
                    // discard pile. Count every possible spawn. The catalog
                    // stores one 4-bit token per position in a long.
                    if(c.magic<0 || c.magic>Long.SIZE/4-suffix) return false;
                    suffix+=c.magic;
                    plays+=c.magic;
                    break;
                default: break;
            }
        }
        // A truncated traversal must never become a reusable hand.
        return plays<depthLimit && s.discard+suffix+2<=MAX_PILE;
    }

    static boolean supports(Input in) {
        if(in.enemies!=1 || in.attrition || in.branching || in.orbs!=0 || in.slots!=0 || in.stance!=NEUTRAL)
            return false;
        boolean weak=false,hybrid=false;
        for(Card c:in.cards) if(c!=null) switch(c.kind) {
            case NEUTRALIZE: weak=true; break;
            case WAVE: case POMMEL: case SHRUG: case DAGGER:
            case CLOAK: case BLADES: hybrid=true; break;
            case SHIV: case STRIKE: case DEFEND: case SURVIVOR: case INERT: case ETHEREAL: break;
            default: return false;
        }
        return weak && hybrid;
    }

    // First prefer damage and one fewer incoming attack. The second pass
    // doubles the penalty for damage already taken. Vary the order on ties.
    static int rank(Input in,State s,int stage,int order) {
        return score(in,s,stage==0?60:120)+(order*63&255);
    }

    static int score(Input in,State s,int lossWeight) {
        int damage=0,block=0,weak=0;
        for(long h=s.hand;h!=0;h>>>=4) {
            Card c=in.cards[(int)h&15];
            damage+=c.hit;
            block+=c.block;
            if(c.kind==NEUTRALIZE) weak+=c.magic;
        }
        Frame f=s.intent;
        int incoming=f.attacks[0]==0?0:(f.attacks[0]+s.anger)*(s.weak+weak>0?3:4)*(f.vulnerable>0?3:2)/8;
        int danger=damage>=s.hp?0:Math.max(0,incoming-block);
        return lossWeight*s.loss+s.hp*54+s.anger*225-s.weak*150
                -damage*22-block*6-weak*110+danger*45;
    }
}
