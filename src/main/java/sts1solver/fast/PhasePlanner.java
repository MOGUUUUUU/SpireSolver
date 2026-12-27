package sts1solver.fast;

import java.lang.ref.WeakReference;
import java.util.Arrays;

import static sts1solver.fast.TurnPlanner.*;

/**
 * A phase is an enemy action schedule. HP and hand variations share the schedule
 * up to the next kill or split. SlimeTurns or a native adapter supplies successors.
 * This planner accepts a small, explicit set of attack/defence cards.
 */
public final class PhasePlanner extends PhaseKernel {
    public static final int BOSS=1, SPIKE=2, ACID=3, SMALL_SPIKE=4, SMALL_ACID=5;
    public static final int SURVIVE=0, KILL=1, SPLIT=2;
    private static final int MAX_STEPS=12;
    public interface Forecast {
        Wave after(Wave wave,int changes);
    }
    public static class Wave {
        public int n;
        public final int[] kind=new int[4], move=new int[4], hit=new int[4],
                weak=new int[4], frail=new int[4], status=new int[4];
        public boolean boss() { return kind[0]==BOSS; }
        private Wave[] following;
        // Keep native templates collectible and share one weak identity
        // across the schedule, including cycles and the cached first split.
        private WeakReference<Forecast> followingSource;
        private void bindSource(Forecast source,WeakReference<Forecast> inherited) {
            if(followingSource==null || followingSource.get()!=source) {
                following=null;
                followingSource=inherited!=null?inherited:new WeakReference<>(source);
            }
        }
        final Wave next(int changes,Forecast source) {
            if(source==null) return following==null || changes>=following.length?null:following[changes];
            bindSource(source,null);
            if(following==null) following=new Wave[1<<(n*2)];
            Wave next=following[changes];
            if(next==null) following[changes]=next=source.after(this,changes);
            if(next!=null && next.followingSource!=followingSource) next.bindSource(source,followingSource);
            return next;
        }
    }
    public static final class Position extends State {
        Wave wave;
        Position more;
        int order,slot;
        int maxHp,frail,playerWeak;
        boolean tookSlam;
        @Override public int enemy(int index) { return get(hp,index); }
        public int maximum(int index) { return get(maxHp,index); }
        public int attackBase(int index) { return splitting(index)?0:wave.hit[index]; }
        @Override public int armor(int index) { return 0; }
        @Override public int enemyVulnerable(int index) { return get(vulnerable,index); }
        @Override public int enemyWeak(int index) { return get(weak,index); }
        int incoming(int index) {
            int raw=wave.hit[index];
            return enemyWeak(index)>0?raw*3/4:raw;
        }
        public int count() { return wave.n; }
        public int kind(int index) { return wave.kind[index]; }
        public int move(int index) { return wave.move[index]; }
        public int playerWeak() { return playerWeak; }
        public int playerFrail() { return frail; }
        public boolean splitting(int i) {
            return kind(i)<=ACID && enemy(i)>0 && enemy(i)*2<=get(maxHp,i);
        }
        void copyFrom(Position p) {
            copy(p);
            maxHp=p.maxHp; wave=p.wave; frail=p.frail; playerWeak=p.playerWeak;
            tookSlam=p.tookSlam;
        }
    }
    public static final class Proposal {
        public int generated,expanded;
        public int[] moves;
        public Position[] checkpoints;
        public boolean win, truncated;
        public int loss,round,used,remaining;
    }

    static int get(int packed,int i) { return packed>>>(i*8)&255; }
    static int put(int packed,int i,int v) { return (packed&~(255<<(8*i))) | (v<<(8*i)); }
    private final int hpWeight;
    private final boolean setup;
    private final int minHandCost;
    private final Deal[] previews;
    private final Position[] branch=new Position[MAX_STEPS+1];
    private final int[] moves=new int[MAX_STEPS+1];
    private final Proposal result=new Proposal();
    private long deadline,remainingNanos;
    private Position[] current;
    private int size,cursor;
    private boolean done;
    private final int limit;
    private Position origin;
    private Position[] next;
    private int count;
    private boolean stop;
    private int bestLoss=Integer.MAX_VALUE,bestUsed=2,bestRound=Integer.MAX_VALUE;
    private int leastRemaining=Integer.MAX_VALUE;

    public PhasePlanner(Input input,Forecast source,Wave start,int maxHp,long budgetNanos,int limit,int hpWeight,boolean setup) {
        super(input,source,start,maxHp);
        // Expansion uses the unchecked play path after this one-time gate.
        // Direct callers need the same card whitelist as native imports.
        for(Card c:input.cards) if(c!=null && !supports(c.kind))
            throw new IllegalArgumentException("Unsupported split card kind "+c.kind);
        this.setup=setup;
        this.hpWeight=hpWeight;
        minHandCost=minimumHandCost(input);
        this.remainingNanos=Math.max(0L,budgetNanos); this.limit=limit;
        previews=new Deal[MAX_PILE+1];
        for(int i=0;i<branch.length;i++) branch[i]=new Position();
    }

    /** Continue from the same immutable combat input with an independent
     * beam. Only deterministic hand and shuffle lookups are reused. */
    public PhasePlanner nextPass(long budgetNanos,int limit,int hpWeight,boolean setup) {
        if(!done) throw new IllegalStateException("unfinished pass");
        return new PhasePlanner(this,budgetNanos,limit,hpWeight,setup);
    }

    /** Reuse only the unspent allowance of a completed pass. Neither a
     * truncation nor a clock expired on the last hand grants a fresh budget. */
    public PhasePlanner refineWithinBudget(long budgetNanos,int cap) {
        return nextPass(Math.min(budgetNanos,remainingNanos),
                Math.min(cap,limit-result.generated),hpWeight,setup);
    }

    private PhasePlanner(PhasePlanner previous,long budgetNanos,int limit,int hpWeight,boolean setup) {
        super(previous);
        this.setup=setup;
        this.hpWeight=hpWeight;
        this.remainingNanos=Math.max(0L,budgetNanos);
        this.limit=limit;
        minHandCost=previous.minHandCost;
        previews=previous.previews; packedDeals=previous.packedDeals;
        for(int i=0;i<branch.length;i++) branch[i]=new Position();
    }

    private Position[] guide;
    private int similarLimit=4;
    private boolean focusAcid,splitSetup,earlySplit,shuffleAttacks;
    private boolean concentrate;

    /** A quiet first split leaves a turn to concentrate damage on the
     * enemy that applies Weak. Only used to enable an extra basic-deck
     * pass after both primary searches failed. */
    public static boolean quietSplit(Proposal prior) {
        if(prior==null || prior.win || prior.checkpoints==null) return false;
        boolean boss=false;
        for(Position q:prior.checkpoints) if(q!=null) {
            if(!q.wave.boss()) return boss && q.count()==2 && q.kind(0)==SPIKE && q.kind(1)==ACID
                    && q.wave.hit[0]==0 && q.wave.hit[1]==0;
            boss=true;
        }
        return false;
    }

    public void focusAcid() {
        if(current!=null) throw new IllegalStateException("already started");
        focusAcid=true;
    }

    /** Keep alternatives before and after the split for an attacking
     * Acid with a quiet Spike, or two turns of debuffs from both slimes.
     * Never replace an earlier victory. */
    public void prepareSplit() {
        focusAcid();
        splitSetup=true;
        similarLimit=24;
    }

    /** Secondary search for basic decks. Preserve alternative shuffles
     * that arrive at the same HP and enemy schedule. The caller keeps the
     * primary result and verifies a new winner against the native game. */
    public void preferDeckDiversity() {
        if(current!=null) throw new IllegalStateException("already started");
        similarLimit=40;
    }

    /** A different split can avoid health loss suffered in a later wave.
     * Use this only to trigger an extra search, never as a pruning bound. */
    public static boolean lostAfterSplit(Proposal prior) {
        if(prior==null || !prior.win || prior.loss<=0 || prior.checkpoints==null) return false;
        boolean boss=false;
        for(Position p:prior.checkpoints) if(p!=null) {
            if(!p.wave.boss()) return boss && p.loss<prior.loss;
            boss=true;
        }
        return false;
    }

    /** If the original slam accounted for all the damage but the large
     * slimes still took at least three turns to finish, try other split HP
     * values. This is an optional extra beam, never a dominance rule. */
    public static boolean slowAfterSplit(Proposal prior) {
        if(prior==null || !prior.win || prior.loss<=0 || prior.checkpoints==null) return false;
        for(Position p:prior.checkpoints) if(p!=null && !p.wave.boss())
            return p.tookSlam && p.loss==prior.loss && prior.round-p.round>=2;
        return false;
    }

    /** A costly slam may be avoidable. If the original line already
     * avoided it, try another shuffle for a long multi-enemy finish. */
    public static boolean tryEarlySplit(Proposal prior) {
        if(prior==null || !prior.win || prior.loss==0 || prior.checkpoints==null) return false;
        for(Position p:prior.checkpoints) if(p!=null && !p.wave.boss())
            return p.tookSlam || prior.round-p.round>=2;
        return false;
    }

    /** Explore splitting before the first heavy hit without tying the
     * timing to an existing guide. The caller still owns the old win. */
    public void beforeSlam(Proposal prior) {
        improve(prior);
        earlySplit=true;
        shuffleAttacks=lostAfterSplit(prior);
    }

    /** Prefer distinct enemy boards to alternative shuffles in this pass.
     * The independent earlier passes still retain the actual incumbent. */
    public void preferBoardDiversity() {
        if(current!=null) throw new IllegalStateException("already started");
        similarLimit=1;
    }

    /** Reuse a complete turn boundary from this fight. The parent links
     * already hold the legal prefix, including its original discard order.
     * A loss that never reached a split has no reusable suffix. */
    void revisitSplit(Proposal prior) {
        if(current!=null) throw new IllegalStateException("already started");
        if(prior==null || prior.checkpoints==null || !root.wave.boss()) return;
        for(Position p:prior.checkpoints) {
            if(p==null || p.wave.boss()) continue;
            Position start=(Position)p.parent;
            if(start==null || start==root || !start.wave.boss()) return;
            State ancestor=start;
            while(ancestor.parent!=null) ancestor=ancestor.parent;
            if(ancestor!=root) return;
            current=new Position[]{start};
            size=1;
            return;
        }
    }

    /** Independent of the first-answer rankings. Vary discard ordering
     * while retaining more than one attack distribution per board. */
    void varyAttacks(int perBoard) {
        if(current!=null) throw new IllegalStateException("already started");
        shuffleAttacks=true;
        similarLimit=perBoard;
    }

    void concentrate() {
        if(current!=null) throw new IllegalStateException("already started");
        concentrate=true;
    }

    /** Keep only routes that can beat an existing win. The originating
     * pass retains the incumbent even if this pass has no proposal. */
    public void improve(Proposal prior) {
        if(current!=null || !prior.win) throw new IllegalArgumentException("incumbent");
        bestLoss=prior.loss;
        bestUsed=prior.used;
        bestRound=prior.round;
    }

    /**
     * Optional guided pass. Follow an existing winner until its split,
     * allowing different discards and draws on the way there. Never throw
     * away the original proposal when no better result is found.
     */
    public void followSplit(Proposal prior) {
        if(prior.checkpoints==null) throw new IllegalArgumentException("guide");
        improve(prior);
        guide=new Position[MAX_ROUND];
        for(Position p:prior.checkpoints)
            if(p!=null && guide[p.round]==null) guide[p.round]=p;
    }

    public int generated() { return result.generated; }
    public int expanded() { return result.expanded; }
    public Estimate estimate() {
        return result.win ? new Estimate(result.loss,result.used,result.round) : null;
    }
    public Proposal plan(int width) { return advance(width,Long.MAX_VALUE); }

    /** Finish the current hand before yielding. No heap or parent links are
     * shared with other jobs. The caller reinstalls the forecast world first. */
    public Proposal advance(int width,long sliceEnd) {
        if(done) return result;
        if(width<1) throw new IllegalArgumentException("empty beam");
        long begin=System.nanoTime();
        if(begin>=sliceEnd) return null;
        deadline=begin+Math.min(remainingNanos,Long.MAX_VALUE-begin);
        if(current==null) { current=new Position[]{root}; size=1; }
        while(size>0 && !stop) {
            if(cursor==0) {
                // Reserve more distinct shuffles while setting up the split.
                // Once the leading line has split, focus this extra pass.
                int widthHere=focusAcid && !splitSetup && !current[0].wave.boss()?Math.min(width,24):width;
                next=new Position[widthHere];
                Arrays.fill(groups,null);
                Arrays.fill(fullGroups,null);
                count=0;
            }
            while(cursor<size && !stop) {
                if((cursor&7)==0) {
                    long now=System.nanoTime();
                    if(now>=deadline) { stop=true; break; }
                    if(now>=sliceEnd) {
                        remainingNanos=deadline-now;
                        return null;
                    }
                }
                origin=current[cursor++];
                if(!better(origin.loss,origin.used,origin.round)) continue;
                result.expanded++;
                if(minHandCost>=0 && origin.n<=10 && origin.n+origin.discard<=16) {
                    // A basic play consumes exactly one card and appends at
                    // most one face. Neither depth nor pile bounds can bind.
                    prepareHand();
                    expandHand(origin.hand,origin.x0,origin.discard,origin.hp,
                            origin.vulnerable,origin.energy,origin.block,0);
                } else expand(origin,0);
            }
            size=count;
            // The beam is already a max heap with a strict order. Extracting
            // each worst item at the back gives the same stable traversal.
            while(count>1) {
                Position top=next[0],tail=next[--count];
                next[count]=top;
                reorder(tail,0);
            }
            current=next;
            cursor=0;
        }
        result.truncated|=stop;
        remainingNanos=result.truncated?0:Math.max(0L,deadline-System.nanoTime());
        done=true;
        return result;
    }
    private boolean better(int loss,int used,int round) {
        return TurnPlanner.prefer(in.potionExpectedHp,loss,in.forced?1:used,round,bestLoss,bestUsed,bestRound);
    }
    private static int remaining(Position s) {
        int sum=0;
        for(int i=0;i<s.wave.n;i++) sum+=s.enemy(i)*(s.splitting(i)?2:1);
        return sum;
    }
    private void record(Position s,int depth,boolean win) {
        // A lethal enemy turn completes without dealing another hand.
        // Victories already counted the last attack or potion.
        if(!win) in.kernelSteps++;
        if(in.forced && s.used==0) return;
        int enemies=remaining(s);
        if(win) {
            if(!better(s.loss,s.used,s.round)) return;
            bestLoss=s.loss; bestUsed=s.used; bestRound=s.round;
        } else {
            if(bestLoss!=Integer.MAX_VALUE || enemies>leastRemaining ||
                    enemies==leastRemaining && s.round<=result.round) return;
            leastRemaining=enemies;
        }
        result.win=win; result.round=s.round; result.used=s.used; result.remaining=enemies;
        result.loss=win?s.loss:in.hp;
        int length=depth;
        for(State p=origin;p.parent!=null;p=p.parent) length+=p.actions.length;
        result.moves=new int[length]; result.checkpoints=new Position[length];
        int[] childMoves=moves;
        for(Position p=origin;p!=null;p=(Position)p.parent) {
            length-=depth;
            System.arraycopy(childMoves,0,result.moves,length,depth);
            result.checkpoints[length]=p;
            childMoves=p.actions;
            depth=childMoves==null?0:childMoves.length;
        }
    }

    /** Reconstruct intra-turn positions only on the retained proposal. */
    public void fillCheckpoints() {
        for(int i=1;i<result.moves.length;i++) if(result.checkpoints[i]==null) {
            Position p=new Position();
            if(!play(result.checkpoints[i-1],p,result.moves[i-1])) throw new IllegalStateException("proposal");
            result.checkpoints[i]=p;
        }
    }

    private static int draws(Card c) {
        return c.kind==POMMEL?c.magic:c.kind==SHRUG?1:0;
    }
    // Slimed exhausts without touching the discard pile. If it was played
    // first, check that the other card could have drawn the same number
    // without the extra hand slot. If it was second, a full hand could
    // already have lost a draw. Inflame has no effect on a plain Defend.
    private static boolean commute(Card prior,Card card,int afterPrior) {
        if(prior.kind==SLIMED) return afterPrior+draws(card)<=10;
        if(card.kind==SLIMED) return prior.kind!=ENERGY && (afterPrior<10 || draws(prior)==0);
        return prior.kind==INFLAME && card.kind==DEFEND ||
                prior.kind==DEFEND && card.kind==INFLAME;
    }
    private boolean admit() {
        // Count admitted candidates only. Keep the clock check immediately
        // before candidates 1024, 2048, ... even when a job spans frames.
        if(result.generated>=limit || ((result.generated+1)&1023)==0 && System.nanoTime()>=deadline) {
            stop=true; return false;
        }
        result.generated++;
        return true;
    }
    // Negative disables packed expansion. A free playable card forces
    // us to inspect the hand even with no remaining energy.
    private static int minimumHandCost(Input input) {
        if(input.fire!=0) return -1;
        int cost=Integer.MAX_VALUE;
        for(Card c:input.cards) if(c!=null) {
            switch(c.kind) {
            case STRIKE: case BASH:
                if(!c.aimed || c.hit<=0) return -1;
                break;
            case DEFEND: case SLIMED:
                if(c.aimed || c.hit!=0) return -1;
                break;
            case ETHEREAL: case INERT: continue;
            default: return -1;
            }
            if(c.cost>=0) cost=Math.min(cost,c.cost);
        }
        return cost;
    }
    // Keep card order fixed, but sort the targets of consecutive equal
    // hits. Neither attack can modify Vulnerable. Splits happen after play.
    private int firstTarget(Card c,int prior,int depth) {
        if(!c.aimed) return -1;
        if(prior!=0 && c.hit>0 && c.kind!=BASH && c.kind!=UPPERCUT && c.kind!=NEUTRALIZE) {
            Card last=in.cards[prior];
            if(last.aimed && last.kind!=BASH && last.kind!=UPPERCUT && last.kind!=NEUTRALIZE
                    && last.hit==c.hit && last.strikes()==c.strikes())
                return Math.max(0,target(moves[depth-1]));
        }
        return 0;
    }

    // A normal turn that keeps every enemy has the same incoming hit
    // and debuffs for all descendants of this hand. Compute them once.
    private int noChangeHit,noChangeStatus,noChangeWeak,noChangeFrail,minimumHp,activeBytes;
    private final Deal fixedHand=new Deal();
    private Deal[] packedDeals;
    private boolean hasEthereal,steadyHand;

    private void prepareHand() {
        branch[0].copyFrom(origin);
        Wave w=origin.wave;
        noChangeHit=noChangeStatus=minimumHp=0;
        noChangeWeak=Math.max(0,origin.playerWeak-1);
        noChangeFrail=Math.max(0,origin.frail-1);
        activeBytes=-1>>>(8*(4-w.n));
        for(int i=0;i<w.n;i++) {
            noChangeHit+=origin.incoming(i);
            noChangeStatus+=w.status[i];
            noChangeWeak+=w.weak[i]; noChangeFrail+=w.frail[i];
            int floor=w.kind[i]<=ACID?get(origin.maxHp,i)/2+1:1;
            minimumHp|=floor<<(8*i);
        }
        fixedHand.shield=-1;
        Position steady=branch[2];
        steady.wave=null;
        steady.maxHp=origin.maxHp&activeBytes;
        steady.tookSlam=origin.tookSlam || w.boss() && noChangeHit>0;
        steady.used=origin.used; steady.strength=origin.strength;
        steady.random=origin.random;
        steady.frail=noChangeFrail; steady.playerWeak=noChangeWeak;
        steadyHand=guide==null && !focusAcid && !earlySplit && !shuffleAttacks && origin.n+origin.discard+noChangeStatus<=16
                && in.handSize<=10 && deck.canRedeal(origin,noChangeStatus);
        hasEthereal=false;
        for(long h=origin.hand;h!=0;h>>>=4) if(in.cards[(int)h&15].kind==ETHEREAL) {
            hasEthereal=true; break;
        }
    }

    private boolean allSurvive(int hp) {
        // Each live slot needs at most 128 HP to avoid splitting. Setting
        // the high bit before subtraction prevents borrowing between bytes.
        // Larger HP (original high bit set) always passes the threshold.
        int high=activeBytes&0x80808080;
        return ((((hp|high)-minimumHp)|hp)&high)==high;
    }

    private static int tickStatuses(int packed) {
        if(packed==0) return 0;
        // A nonzero byte has its high bit set already or sets it when
        // adding 127 to its low seven bits. Subtract one only in those slots.
        int positive=((packed&0x7f7f7f7f)+0x7f7f7f7f)|packed;
        return packed-((positive>>>7)&0x01010101);
    }

    // No draw, generated cards, powers or potions. Only the fields below
    // can change mid-hand. Carry them in the call frame instead of copying
    // a full Position on every play. Rebuild the scratch position after
    // the children, in exactly the same action/target/end order as expand.
    private void expandHand(long hand,long pile,int discard,int hp,int vulnerable,
                            int energy,int block,int depth) {
        if(stop || !better(origin.loss,origin.used,origin.round)) return;
        int n=origin.n-depth;
        if(hp!=0) {
            if(!admit()) return;
            int prior=depth==0?0:token(moves[depth-1]),previous=0;
            if(energy>=minHandCost) for(int k=0;k<n && !stop;k++) {
                int id=(int)(hand>>>(4*k))&15;
                if(id==previous) continue;
                previous=id;
                Card c=in.cards[id];
                if(c.cost<0 || c.cost>energy || c.kind==ETHEREAL || c.kind==INERT) continue;
                if(prior!=0 && k<index(moves[depth-1]) && commute(in.cards[prior],c,n)) continue;
                long low=(1L<<(4*k))-1;
                long rest=(hand&low)|(hand>>>4&~low);
                boolean exhaust=c.kind==SLIMED;
                long packed=exhaust?pile:pile|((long)id<<(4*discard));
                int nextDiscard=exhaust?discard:discard+1;
                int guard=Math.min(999,block+shield(origin,c));
                int damage=Math.max(0,c.hit+origin.strength);
                int first=firstTarget(c,prior,depth),last=c.aimed?origin.wave.n:0;
                for(int j=first;j<last;j++) {
                    if(j>=0 && get(hp,j)==0) continue;
                    moves[depth]=code(k,id,j,-1,0);
                    int health=j<0?hp:afterAttack(hp,vulnerable,origin.playerWeak,j,damage);
                    boolean apply=c.kind==BASH && get(health,j)>0;
                    if(apply && c.magic>255-get(vulnerable,j)) { result.truncated=true; continue; }
                    int debuff=apply?vulnerable+(c.magic<<(8*j)):vulnerable;
                    in.kernelSteps++;
                    expandHand(rest,packed,nextDiscard,health,debuff,energy-c.cost,guard,depth+1);
                }
            }
            if(stop) return;
        }
        if(steadyHand && hp!=0 && allSurvive(hp)) {
            steadyEnd(hand,pile,discard,hp,vulnerable,block,depth);
            return;
        }
        Position s=branch[0];
        s.hand=hand; s.n=n; s.x0=pile; s.discard=discard;
        s.hp=hp; s.vulnerable=vulnerable; s.energy=energy; s.block=block;
        if(hp==0) record(s,depth,true);
        else finish(s,branch[1],depth,true);
    }
    // With no kills or splits, only HP, Vulnerable and lost health
    // distinguish boards. Delay writing the piles until they can matter.
    private void steadyEnd(long hand,long pile,int discard,int hp,int vuln,int block,int depth) {
        int loss=origin.loss+Math.max(0,noChangeHit-block);
        moves[depth]=END;
        Position before=branch[0],s=branch[2];
        if(loss>=in.hp) {
            before.hp=hp;
            record(before,depth+1,false);
            return;
        }
        if(!better(loss,origin.used,origin.round+1)) return;
        if(origin.round+1>=MAX_ROUND) { result.truncated=true; return; }
        if(s.wave==null) {
            s.wave=origin.wave.next(0,source);
            if(s.wave.n!=origin.wave.n) throw new IllegalStateException("unexpected spawn count");
            s.weak=tickStatuses(origin.weak&activeBytes);
        }
        s.loss=loss; s.hp=hp&activeBytes; s.vulnerable=tickStatuses(vuln&activeBytes);
        boolean fixed=origin.draw>=in.handSize;
        int score=0;
        if(fixed) {
            score=evaluate(s,fixedDeal());
            if(count==next.length && next[0].rank<=score) return;
        }
        before.hand=hand; before.x0=pile; before.discard=discard; before.n=origin.n-depth;
        Deal deal=fixedHand;
        if(fixed) discardPacked(deal.after,before,noChangeStatus);
        else {
            deal=shuffleDeal(before,noChangeStatus);
            if(deal==null) { result.truncated=true; return; }
            score=evaluate(s,deal);
        }
        keep(origin,s,depth+1,deal,score);
    }

    private void expand(Position s,int depth) {
        if(stop || !better(s.loss,s.used,s.round)) return;
        if(s.hp==0) { record(s,depth,true); return; }
        if(!admit()) return;
        if(depth>=MAX_STEPS) {
            result.truncated=true; return;
        }
        Position child=branch[depth];
        if(in.fire>0 && s.used==0) for(int i=0;i<s.wave.n;i++) if(s.enemy(i)!=0) {
            moves[depth]=code(FIRE,0,i,-1,0);
            if(play(s,child,moves[depth])) expand(child,depth+1);
        }
        int previous=0;
        int prior=depth==0?0:token(moves[depth-1]);
        for(int k=0;k<s.n && !stop;k++) {
            int id=s.hand(k);
            if(id==previous) continue;
            previous=id;
            Card c=in.cards[id];
            if(c.cost<0 || c.cost>s.energy || c.kind==ETHEREAL || c.kind==INERT) continue;
            // A lower index was in the hand before the previous play.
            // Skip only if the inverse order visited earlier is equivalent.
            if(prior!=0 && k<index(moves[depth-1]) && commute(in.cards[prior],c,s.n)) continue;
            int first=firstTarget(c,prior,depth),last=c.aimed?s.wave.n:0;
            boolean applied=false;
            for(int j=first;j<last;j++) {
                if(j>=0 && s.enemy(j)==0) continue;
                moves[depth]=code(k,id,j,-1,0);
                if(!applied) {
                    if(!play(s,child,moves[depth])) { result.truncated=true; continue; }
                    applied=true;
                } else {
                    // Target choice does not affect card movement, even when
                    // the card draws or adds a copy to the discard pile.
                    child.hp=s.hp;
                    child.vulnerable=s.vulnerable;
                    child.weak=s.weak;
                    if(!aimed(s,child,c,j)) { result.truncated=true; continue; }
                    in.kernelSteps++;
                }
                expand(child,depth+1);
            }
        }
        if(!stop) finish(s,child,depth,false);
    }
    private void finish(Position from,Position s,int depth,boolean packed) {
        Wave wave=from.wave;
        // Secondary pass only. Consider blocking the first heavy hit if
        // splitting now would send two almost-full large slimes onto the field.
        if(setup && wave.boss() && !from.tookSlam && from.splitting(0)
                && 3*from.enemy(0)>get(from.maxHp,0)) return;
        if(packed && allSurvive(from.hp)) {
            turn.incoming=noChangeHit; turn.status=noChangeStatus;
            turn.weak=noChangeWeak; turn.frail=noChangeFrail;
            turn.changes=0; turn.slots=wave.n;
            turn.health=from.hp&activeBytes; turn.max=from.maxHp&activeBytes;
            turn.vuln=tickStatuses(from.vulnerable&activeBytes);
            turn.enemyWeak=tickStatuses(from.weak&activeBytes);
        } else if(!turn.resolve(from)) return;
        int incoming=turn.incoming,status=turn.status;
        moves[depth]=END;
        int loss=from.loss+Math.max(0,incoming-from.block);
        if(loss>=in.hp) { record(from,depth+1,false); return; }
        if(!better(loss,from.used,from.round+1)) return;
        if(from.round+1>=MAX_ROUND || turn.slots==0 || !deck.canRedeal(from,status)) {
            result.truncated=true; return;
        }
        // The supplemental search spends its remaining budget on reaching
        // the split before taking a second slam. Keep both original beams.
        if(wave.boss() && incoming>0 && (earlySplit || focusAcid && from.tookSlam)) return;
        if(guide!=null) {
            Position ref=guide[from.round+1];
            boolean keepBoss=ref!=null && ref.wave.boss();
            if(keepBoss!=(wave.boss() && turn.changes==0)) return;
            if(keepBoss && (loss>ref.loss || turn.health>ref.enemy(0) ||
                    turn.vuln<ref.vulnerable || from.strength<ref.strength)) return;
        }
        // The scratch child may still hold a sibling's piles. Score only the
        // new board. Materialize the next hand once it enters the beam.
        beginWave(from,s,loss);
        int score;
        Deal deal;
        if(packed && from.draw>=in.handSize && from.discard+from.n+status<=16) {
            deal=fixedDeal();
            score=evaluate(s,deal);
            if(!focusAcid && guide==null && !shuffleAttacks && count==next.length && next[0].rank<=score) return;
            discardPacked(deal.after,from,status);
        } else if(packed && from.draw<in.handSize && from.draw<=16 && from.discard+from.n+status<=16) {
            deal=shuffleDeal(from,status);
            if(deal==null) { result.truncated=true; return; }
            score=evaluate(s,deal);
        } else if(!focusAcid && guide==null && !shuffleAttacks && from.draw>=in.handSize && count==next.length) {
            score=evaluate(s,preview(from));
            if(next[0].rank<=score) return;
            deal=deck.afterDraw(from,status);
            if(deal==null) { result.truncated=true; return; }
        } else {
            deal=afterDraw(from,status);
            if(deal==null) { result.truncated=true; return; }
            score=evaluate(s,deal);
        }
        if(splitSetup) score=BasicSplit.score(in,s,deal,concentrate);
        else if(focusAcid) {
            if(s.wave.boss()) {
                // Set up Vulnerable for the split and block the first slam.
                if(s.enemyVulnerable(0)>0) score-=100;
                if(s.wave.hit[0]>0 && !s.tookSlam) score-=Math.min(15,deal.shield)*8;
            } else {
                // Slimed dilutes the next reshuffle. Fewer remaining cards
                // mean fewer status cards on a basic deck after the split.
                score+=12*(deal.after.n+deal.after.draw+deal.after.discard);
                if(s.wave.n==2 && s.kind(0)==SPIKE && s.kind(1)==ACID)
                    score+=12*s.enemy(1);
            }
        }
        keep(from,s,depth+1,deal,score);
    }

    // When the draw pile suffices, targets and discard order cannot
    // affect the next hand or draw stack. Compute them once per origin.
    private Deal fixedDeal() {
        if(fixedHand.shield>=0) return fixedHand;
        State d=fixedHand.after;
        d.copyPiles(origin);
        d.hand=d.x0=d.x1=d.x2=0;
        d.n=d.discard=0;
        if(!deck.draw(d,in.handSize)) throw new IllegalStateException("unexpected reshuffle");
        return summarize(fixedHand,d.hand);
    }

    private void discardPacked(State d,Position from,int status) {
        d.discard=from.discard; d.x0=from.x0;
        if(hasEthereal) {
            for(int i=from.n-1;i>=0;i--) {
                int id=from.hand(i);
                if(in.cards[id].kind!=ETHEREAL) d.drop(id);
            }
        } else {
            // End-of-turn discard is right to left. Reverse only the
            // unplayed nibbles and append them to the played cards.
            long h=from.hand;
            h=(h&0x0f0f0f0f0f0f0f0fL)<<4 | (h&0xf0f0f0f0f0f0f0f0L)>>>4;
            d.x0|=Long.reverseBytes(h)>>>(64-4*from.n)<<(4*d.discard);
            d.discard+=from.n;
        }
        while(status-->0) d.drop(in.statusToken);
    }

    // Once a basic hand has been discarded, its route and targets are
    // immaterial. The resulting piles plus the shuffle index determine the
    // next deal. This path is used only when each pile fits in a single word.
    private Deal shuffleDeal(Position from,int status) {
        State temp=fixedHand.after;
        discardPacked(temp,from,status);
        if(packedDeals==null) packedDeals=new Deal[256];
        long tag=temp.x0+from.d0*79+from.shuffle*113;
        int slot=(int)((tag*0x9e3779b97f4a7c15L)>>>56);
        Deal deal=packedDeals[slot];
        if(deal==null) packedDeals[slot]=deal=new Deal();
        else {
            Deal.Key key=deal.before;
            if(key.x0==temp.x0 && key.d0==from.d0 && key.shuffle==from.shuffle
                    && key.discard==temp.discard && key.draw==from.draw) return deal;
        }
        Deal.Key key=deal.before;
        State d=deal.after;
        d.x0=key.x0=temp.x0; d.discard=key.discard=temp.discard;
        d.d0=key.d0=from.d0; d.draw=key.draw=from.draw;
        d.shuffle=key.shuffle=from.shuffle;
        d.hand=0; d.n=0;
        if(!deck.draw(d,in.handSize)) { packedDeals[slot]=null; return null; }
        return summarize(deal,d.hand);
    }

    // The next hand is fixed before a shuffle. Evaluate the score without
    // assembling discards for positions that cannot enter the beam.
    private Deal preview(Position from) {
        Deal d=previews[from.draw];
        if(d==null) previews[from.draw]=d=new Deal();
        else if(d.before.d0==from.d0 && d.before.d1==from.d1 && d.before.d2==from.d2) return d;
        d.before.d0=from.d0; d.before.d1=from.d1; d.before.d2=from.d2;
        long hand=0;
        for(int i=from.draw-in.handSize;i<from.draw;i++) hand=(hand<<4)|from.draw(i);
        return summarize(d,hand);
    }
    private Deal afterDraw(Position from,int status) {
        Deal deal=deck.afterDraw(from,status);
        return deal==null || deal.shield>=0?deal:summarize(deal,deal.after.hand);
    }
    private Deal summarize(Deal deal,long hand) {
        deal.shield=deal.attack=deal.draws=deal.residual=0;
        for(;hand!=0;hand>>>=4) {
            Card c=in.cards[(int)hand&15];
            if(c.kind==POMMEL || c.kind==SHRUG) deal.draws++;
            deal.shield+=c.block;
            deal.attack+=c.hit*c.strikes();
            if(c.kind==SLIMED) deal.residual++;
        }
        return deal;
    }

    private int evaluate(Position s,Deal deal) {
        if(splitSetup) return 0; // Needs the complete discard pile in finish().
        int health=0,threat=0,canDisable=0;
        int protection=deal.shield,burst=deal.attack,draws=deal.draws,residual=deal.residual;
        burst=Math.min(20,burst)*(s.playerWeak>0?3:4)/4;
        protection=Math.min(15,protection)*(s.frail>0?3:4)/4;
        for(int i=0;i<s.wave.n;i++) {
            int hp=s.enemy(i), max=get(s.maxHp,i);
            int progress=hp-(s.kind(i)<=ACID?max/2:0);
            int possible=burst*(get(s.vulnerable,i)>0?3:2)/2;
            int incoming=s.incoming(i);
            if(incoming>0) {
                threat+=incoming;
                if(progress<=possible) canDisable=Math.max(canDisable,incoming);
            }
            // A split exchanges one current body for two copies of its remaining HP.
            // Keep options just above the threshold, particularly with Vulnerable.
            if(s.kind(i)==BOSS) {
                // The setup ranking leaves room for one more turn of burst.
                // Splitting near half health can be worse than blocking and
                // sending much smaller enemies into the following wave.
                health+=setup?hp+max/4:max+progress;
            }
            else if(s.kind(i)<=ACID) health+=hp+Math.max(0,max/2-13);
            else health+=hp;
            if(get(s.vulnerable,i)>0) health-=Math.min(8,possible/3);
        }
        int risk=Math.max(0,threat-canDisable-protection);
        return s.loss*hpWeight+health*10+s.wave.n*126+risk*14+s.playerWeak*38+s.frail*24
                -burst*4-Math.min(threat,protection)*3-draws*47+residual*9-60*s.strength;
    }

    // Candidates are kept in a max heap. The group index limits equivalent
    // boards without scanning the full beam for every permutation. Only equal
    // full states are duplicates. A hash collision just lengthens the chain.
    private final Position[] groups=new Position[512],fullGroups=new Position[512];
    private int serial;

    private static int group(Position s) {
        int h=s.hp*131+s.maxHp*17+s.vulnerable*71+s.loss*347+s.used;
        h*=0x9e3779b9;
        return h>>>23;
    }
    private static boolean worse(Position a,Position b) {
        return a.rank>b.rank || a.rank==b.rank && a.order>b.order;
    }
    private void link(Position p,int slot) {
        next[slot]=p;
        p.slot=slot;
    }
    private void reorder(Position item,int hole) {
        if(hole>0 && worse(item,next[(hole-1)>>>1])) {
            do {
                int parent=(hole-1)>>>1;
                link(next[parent],hole); hole=parent;
            } while(hole>0 && worse(item,next[(hole-1)>>>1]));
        } else {
            while(hole*2+1<count) {
                int child=hole*2+1;
                if(child+1<count && worse(next[child+1],next[child])) child++;
                if(!worse(next[child],item)) break;
                link(next[child],hole); hole=child;
            }
        }
        link(item,hole);
    }
    private void unlink(Position p) {
        int index=group(p);
        fullGroups[index]=null;
        if(groups[index]==p) groups[index]=p.more;
        else {
            Position prev=groups[index];
            while(prev.more!=p) prev=prev.more;
            prev.more=p.more;
        }
    }
    private static boolean sameBoard(Position e,Position s) {
        return e.hp==s.hp && e.wave==s.wave && e.loss==s.loss && e.vulnerable==s.vulnerable &&
                e.maxHp==s.maxHp && e.weak==s.weak && e.strength==s.strength && e.used==s.used &&
                e.tookSlam==s.tookSlam && e.playerWeak==s.playerWeak && e.frail==s.frail &&
                e.random==s.random;
    }
    private void keep(Position from,Position s,int depth,Deal deal,int score) {
        // Both expansion paths have resolved the enemy turn and next deal.
        // A rank preview discarded before the deal is not a completed END.
        in.kernelSteps++;
        if(guide!=null || shuffleAttacks) {
            // Prefer cheap hits and area damage after a split. Vary the
            // tie order by discard order without advancing any game RNG.
            for(long h=deal.after.hand;h!=0;h>>>=4) {
                Card c=in.cards[(int)h&15];
                if(c.areaHit()) score-=s.wave.n>1?200:20;
                if(c.kind==ANGER) score-=90;
                if(c.kind==BASH && s.wave.boss()) score-=60;
            }
            score-=deal.attack*2;
            score+=(int)((deal.after.x0*0x9e3779b97f4a7c15L)>>>58);
        }
        if(count==next.length && next[0].rank<=score) return;
        int similar=0,bucket=group(s);
        // Once a board is full, an equal or lower-priority candidate
        // cannot enter. Invalidate this hint on any eviction in the bucket.
        Position cap=fullGroups[bucket];
        if(cap!=null && cap.rank<=score && sameBoard(cap,s)) return;
        Position worst=null;
        for(Position e=groups[bucket];e!=null;e=e.more) {
            if(!sameBoard(e,s)) continue;
            State d=deal.after;
            if(e.hand==d.hand && e.d0==d.d0 && e.d1==d.d1 && e.d2==d.d2 &&
                    e.x0==d.x0 && e.x1==d.x1 && e.x2==d.x2 && e.shuffle==d.shuffle) return;
            similar++;
            if(worst==null || worse(e,worst)) worst=e;
        }
        Position dest;
        int limit=guide==null?similarLimit:8;
        boolean reachesCap=similar+1==limit;
        if(similar>=limit) {
            if(worst.rank<=score) { fullGroups[bucket]=worst; return; }
            dest=worst;
            unlink(dest);
        } else if(count==next.length) {
            dest=next[0];
            if(reachesCap && sameBoard(dest,s)) reachesCap=false;
            unlink(dest);
        } else {
            dest=new Position();
            // Stance, artifact, focus, etc. never change in the phase model.
            // The piles and dynamic fields below are replaced on every reuse.
            dest.copy(from);
            dest.slot=count++;
        }
        dest.strength=s.strength; dest.used=s.used; dest.random=s.random;
        dest.copyPiles(deal.after);
        dest.round=from.round+1;
        deck.recharge(from,dest);
        dest.loss=s.loss;
        dest.hp=s.hp; dest.maxHp=s.maxHp; dest.vulnerable=s.vulnerable;
        dest.frail=s.frail; dest.playerWeak=s.playerWeak;
        dest.wave=s.wave; dest.weak=s.weak; dest.tookSlam=s.tookSlam;
        dest.rank=score; dest.order=serial++;
        dest.parent=origin;
        if(dest.actions==null || dest.actions.length!=depth) dest.actions=new int[depth];
        System.arraycopy(moves,0,dest.actions,0,depth);
        dest.more=groups[bucket];
        groups[bucket]=dest;
        if(reachesCap) fullGroups[bucket]=worst==null || worse(dest,worst)?dest:worst;
        reorder(dest,dest.slot);
    }
}
