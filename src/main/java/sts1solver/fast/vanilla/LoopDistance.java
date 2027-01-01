package sts1solver.fast.vanilla;

/**
 * An optimistic model of how many decisions separate a hand from a
 * repeatable play. Learn effects from already charged transitions only.
 * The relaxation ignores order, targeting and trigger dependencies.
 * It must never prune a branch, certify a loop or manufacture a move.
 */
final class LoopDistance {
    static final int UNKNOWN=-1;
    // A serial in the initial state denotes the same physical card
    // across siblings. Newly created cards do not have that property.
    private final State initial;
    private final int[] draw,refund,discount;
    private final boolean[] self;
    private final Pile sources=new Pile();
    private final Pile reducers=new Pile();
    private int park=1,thin=1,recover=1;

    LoopDistance(State root) {
        initial=root;
        draw=new int[root.count()+1];
        refund=new int[draw.length];
        discount=new int[draw.length];
        self=new boolean[draw.length];
    }

    void observe(State before,Move move,State s) {
        if(move.kind!=Move.PLAY || before.turn!=s.turn || s.ended || s.lost()) return;
        int id=before.hand.a[move.slot];
        int moved=before.draw.n+before.discard.n-s.draw.n-s.discard.n;
        park=Math.max(park,moved);
        thin=Math.max(thin,moved+before.hand.n-s.hand.n);
        int gain=s.energy-before.energy;
        recover=Math.max(recover,gain);
        int entered=0;
        for(int i=0;i<s.hand.n;i++) {
            int card=s.hand.a[i];
            if(!before.hand.contains(card)) {
                if(before.draw.contains(card) || before.discard.contains(card)) entered++;
            } else if(id<discount.length) {
                int cut=before.card(card).turnCost-s.card(card).turnCost;
                if(cut>discount[id]) {
                    if(discount[id]==0) reducers.add(id);
                    discount[id]=cut;
                }
            }
        }
        if(id>=draw.length || !(s.hand.contains(id) || s.draw.contains(id) || s.discard.contains(id))) return;
        if(s.hand.contains(id)) {
            self[id]=true;
            entered++;
        }
        if(entered==0) return;
        if(draw[id]==0) sources.add(id);
        draw[id]=Math.max(draw[id],entered);
        Face f=before.card(id);
        int paid=f.free?0:Math.max(0,f.turnCost);
        refund[id]=Math.max(refund[id],paid+gain);
    }

    private static int steps(int shortage,int rate) {
        return shortage<=0?0:1+(shortage-1)/rate;
    }

    boolean learned() { return sources.n>0; }
    boolean observedDraw(int id) { return id<draw.length && draw[id]>0; }

    // One play can reduce both gaps. Only count the larger of the two
    // in that case. Finite resources can cover startup, but a recurring
    // energy loss still calls for a change of cost or a refund.
    int estimate(State s) {
        if(sources.n==0 || !s.playerTurn || s.ended || s.lost()) return UNKNOWN;
        int away=s.draw.n+s.discard.n,total=away+s.hand.n;
        boolean alone=false;
        int reach=0,available=0,deficit=0,held=0,returned=0;
        for(int i=0;i<sources.n;i++) {
            int id=sources.a[i];
            boolean inHand=s.hand.contains(id);
            if(!inHand && !s.draw.contains(id) && !s.discard.contains(id)) continue;
            Face f=s.card(id);
            if(f.turnCost==-2 || f.exhaust || f.exhaustOnce || f.purge) continue;
            available++;
            alone|=self[id];
            reach=Math.max(reach,draw[id]);
            deficit+=Math.max(0,f.turnCost-refund[id]);
            // In a discount search a card beyond the current energy
            // budget still needs its setup play. Otherwise rank access
            // separately from energy (a refund can arrive mid-rotation).
            if(inHand && (reducers.n==0 || f.free || f.turnCost<=s.energy)) {
                held++;
                if(s.playedThisTurn.contains(id)) returned++;
            }
        }
        // Losing the partner of an observed one-for-one exchange is
        // not progress. Self-returns and larger draws need no such pair.
        if(available==0 || available<2 && !alone && sources.n>1 && reach<=1) return UNKNOWN;
        int space=steps(total-10-reach,thin);
        int access=steps(away-reach,park);
        int energy=steps(deficit,recover);
        int setup=Math.max(space,access)+energy;
        if(reducers.n>0 && deficit>0) {
            // Spending a reducer on a bystander can strand a cycle.
            // Charge for finding another source and bringing it to hand.
            int budget=0;
            for(int i=0;i<reducers.n;i++) {
                int id=reducers.a[i];
                if(s.hand.contains(id) || s.draw.contains(id) || s.discard.contains(id))
                    budget+=discount[id];
            }
            setup+=2*Math.max(0,deficit-budget);
        }
        if(held==0) setup++;
        if(returned==0) setup++;
        // A plausible return is one decision away from confirmation at
        // best. Only a verified InfiniteSearch.Result can have distance 0.
        return Math.max(1,setup);
    }

    // Bound the influence on ordinary play as the estimate becomes
    // less local. Keep the distance itself separate from tactical value.
    static int proximity(int estimate) {
        return estimate==UNKNOWN?0:Math.max(0,9-estimate);
    }

    int priority(State s) {
        int distance=estimate(s);
        if(distance==UNKNOWN) return 0;
        int score=proximity(distance)*(reducers.n>0?450:100);
        // A loop still needs an outlet. Discount lines that exhausted a
        // power or an initially zero-damage scaling attack in the opener.
        for(int i=0;i<s.exhaust.n;i++) {
            int id=s.exhaust.a[i];
            if(id>initial.count()) continue;
            Face f=initial.card(id);
            if(f.type==Face.POWER || f.type==Face.ATTACK && f.damage==0) score-=1800;
        }
        return score;
    }
}
