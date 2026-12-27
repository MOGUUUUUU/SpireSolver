package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Determines when the order of discarded cards can no longer affect a win.
 * Only an order comparison is skipped. The actual piles still travel with
 * the retained state and are reconstructed in full for native replay.
 */
final class DrawHorizon {
    private final Input in;
    private final int guard, bonus, attackCard;
    private final int[] normal=new int[16*MAX_TURNS], exposed=new int[16*MAX_TURNS],
            shields=new int[16*MAX_TURNS];
    private final int bashMask;
    private final int[] hits=new int[MAX_TURNS];
    // Unknown slots range from zero to ten, with zero to five energy.
    // free assumes normal hits, active grants Vulnerable on every hit,
    // start charges the unboosted hit of the first Bash in that group.
    private static final int MISSING=11*6, ALL_FACES=0xfffe;
    // This sentinel only limits a possible deduction, never attack damage.
    private static final int NO_SETUP=1<<20;
    private final int[] free=new int[MAX_TURNS*MISSING],active=new int[MAX_TURNS*MISSING],
            start=new int[MAX_TURNS*MISSING];
    int earliest;
    final boolean ordered;
    private DrawHorizon(Input in,int guard) {
        this.in=in; this.guard=guard;
        int total=0;
        for(int[] pile:new int[][]{in.hand,in.draw,in.discard})
            for(int face:pile) if(in.cards[face].kind==INFLAME) total+=in.cards[face].magic;
        bonus=total+in.strength-in.frames[0].strength;
        int hit=0,mask=0;
        for(int id=1;id<in.cards.length;id++) {
            Card c=in.cards[id];
            if(c==null) continue;
            hit=Math.max(hit,c.hit);
            if(c.kind==BASH) mask|=1<<id;
        }
        // Distinct Vulnerable sources can have different damage. Which
        // attack receives the multiplier depends on their relative order.
        bashMask=mask;
        ordered=Integer.bitCount(mask)<=1;
        attackCard=hit;
        java.util.Arrays.fill(hits,-1);
    }

    static DrawHorizon inspect(Input in) {
        // Only use a schedule that is independent of damage and card order.
        // A bonus can already be pending at a mid-turn root, even if its
        // source is no longer in the active piles. The cap assumes fixed energy.
        if(in.utilityPotion() || in.pendingEnergy() || in.branching || in.enemies!=1 || in.stance!=NEUTRAL || in.slots!=0 ||
                in.statusToken!=0 || in.frames[0]==null || in.frames[0].sleeping ||
                in.orbs!=0 || in.poison!=0 || in.curl!=0 || in.handSize<=0 || in.handSize>10 || in.recharge<=0
                || in.recharge>=6) return null;
        int max=0;
        for(Card c:in.cards) if(c!=null) {
            if(c.hit>0 && c.cost<0) return null;
            // Only these two card families contribute to the guard cap.
            if(c.block>0 && c.kind!=DEFEND && c.kind!=WAVE) return null;
            switch(c.kind) {
                case DEFEND: case WAVE:
                    if(c.cost<=0) return null;
                    max=Math.max(max,c.block);
                    break;
                case INFLAME: case BASH:
                    if(c.magic<0) return null;
                    break;
                case STRIKE: case ANGER: case CLEAVE:
                case INERT: case ETHEREAL: case SLIMED: break;
                default: return null; // draws, extra energy, retain, debuffs, healing...
            }
        }
        return new DrawHorizon(in,max);
    }

    // A forecast can itself require a full native turn. Ordinary searches
    // consume only frames already obtained by another branch. The existing
    // long-fight strategy may still pay for lookahead. A missing frame
    // invalidates any proof that depends on it, never a playable branch.
    private boolean known(int r) {
        return r<MAX_TURNS && (in.frames[r]!=null || in.attrition && in.ensure(r))
                && !in.frames[r].sleeping && in.frames[r].status[0]==0;
    }

    // Give a future hand every Strength increase in the deck, perpetual
    // Vulnerable and unlimited copies of the best attacks. Cap only by the
    // actual hand size and energy. End-turn and card-based extra draws,
    // orb slots, debuffs and extra energy are excluded by inspect().
    private int peak(int round,Frame f) {
        if(hits[round]>=0) return hits[round];
        // Future turns share the same forecast and the same optimistic
        // strength. Each individual hit and shield is still rounded separately.
        int row=round<<4;
        for(int i=1;i<in.cards.length;i++) {
            Card c=in.cards[i];
            if(c==null) continue;
            if(c.hit>0) {
                normal[row+i]=Math.max(0,c.hit+f.strength+bonus);
                exposed[row+i]=normal[row+i]*3/2;
            }
            if(c.block>0) shields[row+i]=Math.max(0,c.block+f.dexterity);
        }
        int base=round*MISSING;
        buildWild(row,ALL_FACES,free,active,start,base);
        return hits[round]=active[base+in.handSize*6+in.recharge];
    }
    private void buildWild(int row,int mask,int[] free,int[] active,int[] start,int base) {
        for(int n=0;n<in.handSize;n++) for(int e=0;e<=in.recharge;e++) {
            int p=base+n*6+e;
            int a=0,b=0,c=Integer.MIN_VALUE/2;
            for(int bits=mask;bits!=0;bits&=bits-1) {
                int id=Integer.numberOfTrailingZeros(bits);
                Card card=in.cards[id];
                if(card==null || card.cost<0 || card.cost>e || card.hit<=0 && card.kind!=BASH) continue;
                int q=p-card.cost;
                a=Math.max(a,free[q]+normal[row+id]);
                b=Math.max(b,active[q]+exposed[row+id]);
                if(card.kind==BASH) c=Math.max(c,active[q]+normal[row+id]);
            }
            free[p+6]=a; active[p+6]=b; start[p+6]=c;
        }
    }
    // The first shuffle can move only the cards in the discard prefix
    // and its possible suffix. Recompute a small table for the allowed
    // suffix faces, always checking both the round and the whole mask.
    private static final class Wild {
        int key;
        final int[] free=new int[MISSING],active=new int[MISSING],start=new int[MISSING];
    }
    private final Wild[] wild=new Wild[128];
    private Wild wild(int r,int mask) {
        int key=r<<16|mask;
        int i=(key*0x9e3779b9)>>>25;
        Wild w=wild[i];
        if(w==null) wild[i]=w=new Wild();
        else if(w.key==key) return w;
        w.key=key;
        buildWild(r<<4,mask,w.free,w.active,w.start,0);
        return w;
    }

    // Given an optimistic maximum attack this turn, how much HP must
    // already be gone before the first possible winning turn? Never use
    // damage and defence as competing resources here. Grant both in full.
    int lowerLoss(State s,int injury,int damage) {
        int loss=s.loss+injury;
        earliest=s.round+1;
        if(in.fire!=0 || s.strength>s.intent.strength+bonus || s.dexterity!=s.intent.dexterity)
            return loss;
        int left=s.hp-damage;
        int drawn=0,vulnerable=s.vulnerable;
        if(s.draw>0 && bashMask!=0) {
            for(long hand=s.hand;hand!=0;hand>>>=4) {
                int face=(int)hand&15;
                if((bashMask&(1<<face))!=0) vulnerable+=in.cards[face].magic;
            }
        }
        for(int r=s.round+1;r<MAX_TURNS && left>0 && loss<in.hp;r++) {
            if(!known(r)) break;
            Frame f=in.frames[r];
            int attack=peak(r,f);
            int block=Math.max(0,guard+f.dexterity)*in.recharge;
            if(drawn<s.draw && s.draw<=16) {
                int known=Math.min(s.draw-drawn,in.handSize);
                drawn+=known;
                long key=(s.d0>>>((s.draw-drawn)*4))&((1L<<(known*4))-1);
                int slot=estimate(key,r,in.handSize-known);
                if(vulnerable>0) vulnerable--;
                attack=Math.min(attack,vulnerable>0 ? boosted[slot] : regular[slot]);
                vulnerable+=duration[slot];
                block=Math.min(block,defense[slot]);
            } else if(drawn<s.draw) {
                int known=Math.min(in.handSize,s.draw-drawn);
                int hit=(in.handSize-known)*Math.max(0,attackCard+f.strength+bonus)*3/2;
                int shield=(in.handSize-known)*Math.max(0,guard+f.dexterity);
                for(int j=0;j<known;j++) {
                    int index=(r<<4)+s.draw(s.draw-1-drawn++);
                    hit+=exposed[index];
                    shield+=shields[index];
                }
                attack=Math.min(attack,hit);
                block=Math.min(block,shield);
            }
            left-=attack;
            if(left<=0) break;
            int incoming=Math.max(0,f.attacks[0]);
            if(s.weak>r-s.round) incoming=incoming*3/4;
            loss+=Math.max(0,incoming-block);
            earliest=r+1;
        }
        return loss;
    }

    // Every face uses a nonzero nibble. The packed cards determine the
    // number of missing slots. Split energy between the known subset and
    // the wildcards, allowing the first Bash to come from either group.
    private static final int CACHE=512;
    private final long[] hands=new long[CACHE];
    private final int[] rows=new int[CACHE], regular=new int[CACHE], boosted=new int[CACHE],
            duration=new int[CACHE], defense=new int[CACHE];
    private final int[] dp=new int[6],dpPlus=new int[6],dpSetup=new int[6];
    private int estimate(long key,int r,int missing) {
        return estimate(key,r,missing,ALL_FACES);
    }
    private int estimate(long key,int r,int missing,int mask) {
        int signature=missing==0?r:(r<<16)|mask;
        int slot=(int)(((key+137L*signature)*0x9e3779b97f4a7c15L)>>>55);
        if(rows[slot]==signature && hands[slot]==key) return slot;
        int emax=in.recharge,offset=r<<4;
        rows[slot]=signature; hands[slot]=key;
        java.util.Arrays.fill(dp,0);
        java.util.Arrays.fill(dpPlus,0);
        java.util.Arrays.fill(dpSetup,Integer.MIN_VALUE/2);
        int turns=0,shield=0;
        while(key!=0) {
            int id=(int)key&15;
            key>>>=4;
            Card card=in.cards[id];
            int cost=card.cost;
            if(cost<0 || cost>emax) continue;
            int guard=shields[offset+id];
            shield+=guard;
            if(card.hit<=0 && card.kind!=BASH) continue;
            int a=normal[offset+id], b=exposed[offset+id];
            boolean bash=card.kind==BASH && card.magic>0;
            if(bash) turns+=card.magic;
            for(int e=emax;e>=cost;e--) {
                int q=e-cost;
                int hit=dpSetup[q]+b;
                if(bash) hit=Math.max(hit,dpPlus[q]+a);
                dpSetup[e]=Math.max(dpSetup[e],hit);
                dpPlus[e]=Math.max(dpPlus[e],dpPlus[q]+b);
                dp[e]=Math.max(dp[e],dp[q]+a);
            }
        }
        int cap=Math.max(dp[emax],dpSetup[emax]),boost=dpPlus[emax];
        if(missing>0) {
            Wild w=mask==ALL_FACES?null:wild(r,mask);
            int[] free=w==null?this.free:w.free, active=w==null?this.active:w.active, start=w==null?this.start:w.start;
            int end=(w==null?r*MISSING:0)+missing*6+emax;
            for(int e=0;e<=emax;e++) {
                int idx=end-e;
                cap=Math.max(cap,Math.max(dp[e]+free[idx],Math.max(dpSetup[e]+active[idx],dpPlus[e]+start[idx])));
                boost=Math.max(boost,dpPlus[e]+active[idx]);
            }
            shield+=missing*Math.max(0,guard+in.frames[r].dexterity);
        }
        regular[slot]=cap; boosted[slot]=boost;
        duration[slot]=turns; defense[slot]=shield;
        return slot;
    }

    // For any nonnegative energy value P and block value L, an action's
    // damage + L * block is at most P * cost + max(0, damage + L * block
    // - P * cost). Sum the first term over available energy and the second
    // over available copies. Do this once for damage alone and once with
    // block. These estimates can overstate both, including on a killing turn.
    private static final class Prices {
        int perEnergy,guardPrice,maxHit,maxShield;
        final int[] rate=new int[MAX_TURNS],firstBash=new int[MAX_TURNS];
        final int[] base=new int[16],paid=new int[16];
    }
    private final Prices[] prices=new Prices[MAX_TURNS];
    private Prices prices(int r) {
        Prices p=prices[r];
        if(p!=null) return p;
        p=prices[r]=new Prices();
        Frame f=in.frames[r];
        peak(r,f);
        int shift=r<<4;
        for(int id=1;id<16;id++) {
            Card c=in.cards[id];
            if(c!=null && c.cost>0) p.perEnergy=Math.max(p.perEnergy,(exposed[shift+id]+c.cost-1)/c.cost);
        }
        int shield=Math.max(0,guard+f.dexterity);
        if(shield>0) p.guardPrice=Math.max(1,p.perEnergy/shield);
        for(int id=1;id<16;id++) {
            Card c=in.cards[id];
            if(c==null || c.cost<0) continue;
            int left=exposed[shift+id]-c.cost*p.perEnergy;
            p.base[id]=Math.max(0,left);
            p.paid[id]=Math.max(0,left+shields[shift+id]*p.guardPrice);
            p.maxHit=Math.max(p.maxHit,p.base[id]);
            p.maxShield=Math.max(p.maxShield,p.paid[id]);
        }
        return p;
    }
    // Reuse the first round's per-copy allowance, charging each later
    // round the energy rate still needed to cover its paid attacks.
    // Free attacks are covered because both stats must be nonincreasing
    // relative to the first round.
    private int rate(Prices p,int r) {
        if(p.rate[r]!=0) return p.rate[r]-1;
        peak(r,in.frames[r]);
        int rate=0,off=r<<4;
        for(int id=1;id<16;id++) {
            Card c=in.cards[id];
            if(c==null || c.cost<=0) continue;
            int hit=exposed[off+id], amount=Math.max(hit-p.base[id],hit+shields[off+id]*p.guardPrice-p.paid[id]);
            if(amount>0) rate=Math.max(rate,(amount+c.cost-1)/c.cost);
        }
        // The first Bash is unboosted. Its full price allowance exceeds
        // its actual damage by at least this much in either estimate.
        int debt=NO_SETUP;
        for(int mask=bashMask;mask!=0;mask&=mask-1) {
            int id=Integer.numberOfTrailingZeros(mask);
            Card c=in.cards[id];
            if(c.cost<0 || c.cost>in.recharge || c.magic==0) continue;
            int allowance=Math.min(p.base[id],p.paid[id]-p.guardPrice*shields[off+id]);
            debt=Math.min(debt,rate*c.cost+allowance-normal[off+id]);
        }
        p.firstBash[r]=debt;
        p.rate[r]=rate+1;
        return rate;
    }
    // Additional loss beyond the minimum injury of the current hand.
    int futureLoss,futureEarliest;
    private int stock(State s,int end,int room,HandResources current) {
        int first=s.round+1;
        int before=s.draw/in.handSize*in.handSize;
        int count=s.discard+s.draw,hit=0,paid=0,extraHit=0,extraPaid=0;
        Prices p=prices(first);
        int required=current==null?0:s.hp-current.peakDamage;
        int weighted=current==null || p.guardPrice==0?required:
                Math.max(required,s.hp-current.pricedDamage(s,p.guardPrice));
        // Bound the number of slots before the second shuffle from below.
        // Count all existing attacks, even if they cannot be used. A card
        // drawn in a complete hand before the first reshuffle can return.
        // Include Anger's extra damage but never rely on the extra slot.
        for(int i=0;i<s.discard;i++) {
            int id=s.discarded(i);
            hit+=p.base[id]; paid+=p.paid[id];
        }
        for(int i=0;i<s.draw;i++) {
            int id=s.draw(i);
            hit+=p.base[id]; paid+=p.paid[id];
        }
        int debt=s.vulnerable>1?0:NO_SETUP;
        for(int i=-s.n;i<before;i++) {
            int id=i<0?s.hand(-i-1):s.draw(s.draw-1-i);
            int kind=in.cards[id].kind;
            if(i<0 && kind==BASH && in.cards[id].cost<=s.energy) debt=0;
            if(kind!=ETHEREAL && kind!=INFLAME && kind!=SLIMED)count++;
            hit+=p.base[id]; paid+=p.paid[id];
            if(kind==ANGER) {
                extraHit+=p.base[id]; extraPaid+=p.paid[id];
            }
        }
        int upper=0,prior=0,attacks=0,charges=0,paidLoss=0,best=Integer.MAX_VALUE;
        Frame init=in.frames[first];
        for(int r=first;r<=end;r++) {
            Frame f=in.frames[r];
            if(f.strength>init.strength || f.dexterity>init.dexterity) return Integer.MAX_VALUE;
            int missing=Math.max(0,(r-s.round)*in.handSize-count);
            int need=Math.max(0,attacks-room);
            int priorDebt=debt;
            if(missing>=in.handSize) {
                // For wholly unknown hands grant attack and block in full.
                charges+=peak(r,f);
                debt=Math.min(debt,hits[r]-start[r*MISSING+in.handSize*6+in.recharge]);
                if(r<end) paid+=p.guardPrice*Math.max(0,guard+f.dexterity)*in.recharge;
            } else {
                charges+=in.recharge*rate(p,r);
                debt=Math.min(debt,p.firstBash[r]);
                // If k extra Angers exist, they displace k unknown slots.
                // For k >= missing grant all copies. Otherwise all copies
                // and remaining unknowns fit in missing wildcard slots.
                extraHit=Math.max(extraHit,missing*p.maxHit);
                extraPaid=Math.max(extraPaid,missing*p.maxShield);
            }
            int cap=charges+Math.min(hit+extraHit,paid+extraPaid-p.guardPrice*need);
            // Without Bash, actual damage D in N slots would have cost at
            // least (3*D-N)/2 under perpetual Vulnerable, rounding per hit.
            // With Bash, pay at least the cheapest first Bash in the prefix.
            int slots=(r-s.round)*in.handSize;
            int activation=debt,extra=debt;
            if(debt<priorDebt) {
                // To pay a newly cheaper Bash cost, earlier hands must be
                // unboosted. Subtract the largest possible last hand first.
                int late=slots-in.handSize+Math.max(0,start[r*MISSING+in.handSize*6+in.recharge]);
                activation=Math.min(priorDebt,debt+Math.max(0,(required-late+1)/2));
                extra=Math.min(priorDebt,debt+Math.max(0,(cap-debt-late+2)/3));
            }
            activation=Math.min(activation,Math.max(0,(required-slots+1)/2));
            if(cap>slots) cap-=Math.min(extra,(cap-slots+2)/3);
            prior=Math.min(prior+peak(r,f),cap);
            upper=Math.max(upper,prior);
            if(prior>=required) {
                // Try every possible winning turn. On a win, the unused
                // weighted damage budget must cover all prevented harm.
                // The residual budget can be negative. Floor division
                // rounds the required loss up, even in that case.
                int penalty=paidLoss;
                if(p.guardPrice>0) penalty=Math.max(penalty,attacks-Math.floorDiv(charges+paid+extraPaid-weighted-activation,p.guardPrice));
                best=Math.min(penalty,best);
            }
            int incoming=Math.max(0,f.attacks[0]);
            if(s.weak>r-s.round) incoming=incoming*3/4;
            attacks+=incoming;
            paidLoss+=Math.max(0,incoming-in.recharge*Math.max(0,guard+f.dexterity));
        }
        futureLoss=best==Integer.MAX_VALUE?in.hp:best;
        return upper;
    }

    int finalDraw(State s,int injury,TurnPlanner.Deck deck,int ceiling) {
        return finalDraw(s,injury,deck,ceiling,null);
    }

    // Intersect the resource bound with the damage possible from each
    // candidate shuffle length. Retain known cards and use wildcards only
    // for the unknown suffix and for draws beyond that first permutation.
    int finalDraw(State s,int injury,TurnPlanner.Deck deck,int ceiling,HandResources current) {
        futureLoss=0;
        futureEarliest=s.round+1;
        if(in.fire!=0 || s.shuffle>=in.seeds.length ||
                s.strength>s.intent.strength+bonus ||
                s.dexterity!=s.intent.dexterity || s.intent.status[0]!=0) return Integer.MAX_VALUE;
        int life=ceiling-s.loss-injury;
        int end=s.round, before=s.draw/in.handSize;
        while(life>0) {
            if(!known(++end)) return Integer.MAX_VALUE;
            Frame f=in.frames[end];
            int hit=Math.max(0,f.attacks[0]);
            if(s.weak>end-s.round) hit=hit*3/4;
            life-=Math.max(0,hit-Math.max(0,guard+f.dexterity)*in.recharge);
            if(f.status[0]!=0) return Integer.MAX_VALUE;
        }
        if(end<=s.round+before) return Integer.MAX_VALUE;
        int stock=stock(s,end,ceiling-s.loss-injury-1,current);
        if(current!=null && (stock<s.hp-current.peakDamage || s.loss+injury+futureLoss>=ceiling)) return stock;
        // All cards in hand, and every complete hand above the partial
        // deal, must leave the hand before the next shuffle. Powers and
        // Slimed may exhaust, Anger may create one extra copy.
        // Ignore exact suffix multiplicities. Each unknown slot may use
        // any attacking face that can still enter this shuffle.
        int count=s.discard,low=0,high=0,mask=0;
        for(int i=-s.n;i<before*in.handSize;i++) {
            int id=i<0?s.hand(-i-1):s.draw(s.draw-1-i);
            Card c=in.cards[id];
            if(c.kind==ETHEREAL) continue;
            high++;
            if(c.kind!=INFLAME && c.kind!=SLIMED) low++;
            if(c.kind==ANGER) high++;
            if(c.hit>0 || c.kind==BASH) mask|=1<<id;
        }
        if(count+high>MAX_PILE || count+low==0) return stock;
        int potential=0;
        int minLoss=in.hp,firstWin=MAX_TURNS;
        int required=current==null?0:s.hp-current.peakDamage;
        int available=s.vulnerable;
        if(bashMask!=0) for(int i=0;i<s.n;i++) {
            int id=s.hand(i);
            if((bashMask&(1<<id))!=0) available+=in.cards[id].magic;
        }
        for(int n=count+low;n<=count+high;n++) {
            byte[] perm=deck.order(s.shuffle,n);
            int points=0,index=0,loss=0;
            int durationLeft=available;
            for(int r=s.round+1;r<=end;r++) {
                peak(r,in.frames[r]);
                int missing=0,allowed=mask;
                long key=0;
                for(int j=0;j<in.handSize;j++,index++) {
                    int id;
                    if(index<s.draw) id=s.draw(s.draw-1-index);
                    else if(index<s.draw+n) {
                        int k=perm[n-1-index+s.draw];
                        id=k<count?s.discarded(k):0;
                    } else {
                        id=0; allowed=ALL_FACES;
                    }
                    if(id==0) missing++;
                    else key=(key<<4)|id;
                }
                int slot=estimate(key,r,missing,allowed);
                if(durationLeft>0) durationLeft--;
                points+=durationLeft>0?boosted[slot]:regular[slot];
                if(points>=required) {
                    minLoss=Math.min(minLoss,loss);
                    firstWin=Math.min(firstWin,r);
                } else {
                    Frame f=in.frames[r];
                    int hit=Math.max(0,f.attacks[0]);
                    if(s.weak>r-s.round) hit=hit*3/4;
                    int block=Math.min(defense[slot],Math.max(0,guard+f.dexterity)*in.recharge);
                    loss+=Math.max(0,hit-block);
                }
                if(missing>0 && (allowed&bashMask)!=0) durationLeft=MAX_TURNS;
                durationLeft+=duration[slot];
            }
            potential=Math.max(points,potential);
        }
        if(current!=null) {
            futureLoss=Math.max(futureLoss,minLoss);
            futureEarliest=firstWin;
        }
        return Math.min(potential,stock);
    }

    // With no reachable shuffle, nonnegative Strength and Vulnerable
    // effects can be moved to the front. The remaining hits and shields
    // commute. Retain multiple copies but only a single physical order.
    int order(int face) {
        if(face==0) return 0;
        int kind=in.cards[face].kind;
        return (kind==INFLAME?0:kind==BASH?16:32)+face;
    }

    // Before the final reshuffle, only a much narrower rule holds. If
    // playing the rightmost ordinary card is harmless, playing it and
    // ending immediately has exactly the same discard order as passing.
    static boolean canImprovePass(Input in,State s) {
        // Playing the last card then passing pays no future energy. A
        // single nonreactive target loses only HP or armor. The caller keeps
        // passes in utility-potion searches to preserve incumbent order. Do not
        // change the outcome of a forced drink, a wake or a Curl Up.
        if(in.enemies!=1 || in.branching || in.fire!=0 || in.forced || s.curl!=0 ||
                s.intent.sleeping || s.n==0 || s.discard+3>MAX_PILE) return false;
        Card c=in.cards[s.hand(s.n-1)];
        if(c.cost<0 || c.cost>s.energy || c.skill && s.intent.enrage!=0) return false;
        return c.kind==STRIKE || c.kind==DEFEND || c.kind==WAVE || c.kind==CLEAVE;
    }

    // At equal loss and bottle count only a strictly earlier win helps.
    // Even an empty first shuffle cannot affect a turn before it occurs.
    boolean beforeShuffle(State s,int loss,int used,int turn) {
        return s.loss==loss && s.used==used && turn<=s.round+1+s.draw/in.handSize;
    }

    // Check a completed survival line against the most optimistic possible
    // defence. Only inspect frames already observed by the native adapter.
    boolean lastPossibleTurn(int round) {
        int life=in.hp;
        for(int r=0;r<=round;r++) {
            Frame f=in.frames[r];
            if(f==null || f.sleeping || f.enrage!=0) return false;
            int block=Math.max(0,guard+f.dexterity)*(r==0?in.energy:in.recharge);
            if(r==0) block+=in.block;
            int attack=Math.max(0,f.attacks[0]);
            if(in.weak>r) attack=attack*3/4;
            life-=Math.max(0,attack-block);
            if(life<=0) return r==round;
        }
        return false;
    }

    // A round-start label only. Even granting the best block card for
    // every point of energy, no competitive line can see another shuffle.
    boolean fixedDraw(State s) { return fixedDraw(s,in.hp); }
    boolean fixedDraw(State s,int cap) {
        if(s.dexterity!=s.intent.dexterity || s.energy!=in.recharge || s.block!=0) return false;
        int life=(cap>=in.hp?in.hp:cap+1)-s.loss;
        int last=s.round+s.draw/in.handSize;
        for(int r=s.round;r<=last;r++) {
            if(!known(r)) return false;
            Frame f=in.frames[r];
            int incoming=Math.max(0,f.attacks[0]);
            if(s.weak>r-s.round) incoming=incoming*3/4;
            int shield=Math.max(0,guard+f.dexterity)*in.recharge;
            life-=Math.max(0,incoming-shield);
            if(life<=0) return true;
        }
        return false;
    }
}
