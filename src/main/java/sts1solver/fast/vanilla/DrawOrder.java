package sts1solver.fast.vanilla;

import java.util.Random;
import sts1solver.fast.CombatRng;
import static sts1solver.fast.vanilla.CardIndex.*;

/** One optional beam. All predictions are preferences for unfinished
 * positions. The kernel still resolves every draw, cost and shuffle. */
final class DrawOrder {
    static boolean randomized(State s) {
        return s.player.has("Confusion") || s.relic("Snecko Eye");
    }

    static boolean useful(State s) {
        if(randomized(s)) return true;
        // No order to explore in a pile of identical cards. Look only at
        // circulating cards, including those already in the discard pile.
        boolean mixed=false,manipulation=false;
        int first=-1;
        for(Pile pile:new Pile[]{s.hand,s.draw,s.discard}) for(int i=0;i<pile.n;i++) {
            Face f=s.card(pile.a[i]);
            if(first<0) first=face(f);
            mixed|=first!=face(f);
            switch(f.kind) {
                case ACROBATICS: case PREPARED: case CALCULATED_GAMBLE: case DAGGER_THROW:
                case CONCENTRATE: case STORM_OF_STEEL: case TOOLS_OF_THE_TRADE:
                case SECOND_WIND: case SEVER_SOUL: case PURITY: case BURNING_PACT:
                case TRUE_GRIT: case RECYCLE: case DARK_EMBRACE: case CORRUPTION:
                case REBOOT: case DEEP_BREATH: case SCRAPE: case WARCRY: case HEADBUTT:
                case BATTLE_TRANCE: case OFFERING: case ADRENALINE: case SKIM:
                case WHEEL_KICK: case EMPTY_MIND: case CUT_THROUGH_FATE:
                    manipulation=true;
            }
        }
        return mixed && (s.draw.n<=s.handSize || manipulation || s.player.has("Dark Embrace"));
    }

    private static int face(Face f) { return 2*f.kind+(f.upgraded?1:0); }

    // Approximate the end-of-turn discard suffix in reverse hand order.
    // Keep the real draw order after reshuffling. This is a quota key,
    // not state equality (retention, triggers and card instances can differ).
    static long group(State s) {
        long key=31L*s.player.hp+s.used;
        key=31*key+s.draw.n;
        key=31*key+s.discard.n;
        for(int i=0;i<s.discard.n;i++) key=797*key+face(s.card(s.discard.a[i]));
        for(int i=s.hand.n-1;i>=0;i--) {
            Face f=s.card(s.hand.a[i]);
            if(!f.ethereal) key=797*key+face(f);
        }
        for(int i=s.draw.n-1;i>=0;i--) key=797*key+face(s.card(s.draw.a[i]));
        return key;
    }

    private final CombatRng rolls=new CombatRng(0,0,0);
    private final Pile shuffled=new Pile();
    private final Random order=new Random(0);

    // What's accessible to a short draw chain from the new hand? Assume
    // no intervening plays or draw triggers. Never roll a missing stream.
    int preview(State s) {
        boolean confused=s.player.has("Confusion");
        if(confused && s.cardRandom.counter()<0) return 0;
        rolls.copyFrom(s.cardRandom);
        int total=0;
        for(int i=0;i<3;i++) {
            int offset=i-s.draw.n;
            Face f;
            if(offset<0) f=s.card(s.draw.a[-offset-1]);
            else {
                if(offset>=s.discard.n || s.shuffle.counter()<0) break;
                if(offset==0) {
                    shuffled.copyFrom(s.discard);
                    Combat.permute(shuffled,order,s.shuffle.copy().randomLong());
                }
                f=s.card(shuffled.a[shuffled.n-1-offset]);
            }
            if(f.cost<0) continue;
            int cost=confused?rolls.random(3):f.cost;
            total+=24/(cost+1);
        }
        return total;
    }

    long bonus(State s,boolean boundary,int missing,int remaining) {
        // Prefer cycling and thinning. Near lethal, cash in damage instead
        // of building strength or blocking an attack that may never land.
        long score=32L*s.player.hp+48L*s.player.power("Strength")+12L*s.exhaust.n
                +16L*Math.max(0,60-remaining);
        if(boundary) score+=32L*s.player.hp+preview(s);
        else {
            // Offset most of the base reward for unspent energy and hand
            // size. Even excess block can change the next shuffle.
            score+=16L*s.played+24L*Math.max(0,s.handSize-s.draw.n)-14L*s.energy-5L*s.hand.n;
        }
        int attacks=0,guard=0;
        for(int i=0;i<s.hand.n;i++) if(s.card(s.hand.a[i]).type==Face.ATTACK) attacks++;
        for(int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            int cost=f.free?0:f.turnCost;
            if(cost<0 || cost>s.energy) continue;
            int block=Math.max(0,f.block);
            if(f.kind==SECOND_WIND) block*=s.hand.n-attacks-1;
            guard+=block;
            score+=(boundary?60:36)/(1+cost);
        }
        // Optimistic: competing energy costs and Frail are resolved on play.
        if(!boundary) score+=20L*Math.min(missing,guard);
        return score;
    }
}
