package sts1solver.fast;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Small deterministic turn planner. Inputs are numeric snapshots from a settled world.
 * Enemy schedules normally run on numeric copies of the game RNG streams.
 * A legacy forecast may still request a native frame on the first visit.
 * The output is a proposal, never an executable plan. The owner must replay it.
 */
public final class TurnPlanner {
    private TurnPlanner() {}

    public static final int STRIKE=1, DEFEND=2, BASH=3, NEUTRALIZE=4, SURVIVOR=5,
            POISON=6, CATALYST=7, ERUPTION=8, VIGILANCE=9, ZAP=10, DUALCAST=11,
            BALL=12, SNAP=13, ANGER=14, CLEAVE=15, POMMEL=16, SHRUG=17, WAVE=18,
            INFLAME=19, ETHEREAL=20, INERT=21, SLIMED=22, MIRACLE=23, COOL=24, DEFRAG=25,
            BLADES=26, CLOAK=27, SHIV=28, DAGGER=29,
            MULTI_HIT=30, PUMMEL=31, RANDOM_HITS=32, THUNDERCLAP=33,
            UPPERCUT=34, EXHAUST=35, SLAM=36, ENERGY=37, LEG_SWEEP=38,
            NEXT_ENERGY=39, EXIT_STANCE=40, SCRY=41,
            SHOCKWAVE=42, INTIMIDATE=43, FOOTWORK=44, BANE=45,
            GLACIER=46, BARRAGE=47, BOWLING_BASH=48, EMPTY_MIND=49;
    public static final int NEUTRAL=0, CALM=1, WRATH=2, LIGHTNING=1, FROST=2;
    // A potion uses the reserved index; targeted fire retains its original encoding.
    public static final int END=15, POTION=14, FIRE=POTION, MAX_PILE=48, MAX_TURNS=14;
    private static final int MAX_DEPTH=16;
    private static final int MASK=1023;

    public static final class Card {
        public final int kind, cost, hit, block, magic;
        public final boolean aimed, skill;
        // Some attacks affect the whole room and then draw cards. Their
        // action category alone does not determine their targets.
        public boolean areaHit() { return hit>0 && !aimed && kind!=RANDOM_HITS; }
        int strikes() { return kind==MULTI_HIT || kind==PUMMEL || kind==RANDOM_HITS?magic:1; }
        public Card(int kind,int cost,int hit,int block,int magic,boolean aimed,boolean skill) {
            this.kind=kind; this.cost=cost; this.hit=hit; this.block=block;
            this.magic=magic; this.aimed=aimed; this.skill=skill;
        }
    }

    /** All hit values are before Weak/Vulnerable/stance and include passive enemy Strength. */
    public interface BranchForecast {
        Frame after(Frame from,int round,int survivors,boolean wake);
        default Frame after(Frame from,int round,int survivors,boolean wake,boolean lateSpores) {
            return lateSpores?null:after(from,round,survivors,wake);
        }
    }

    public static final class Frame {
        public final int[] attacks=new int[3], armor=new int[3], status=new int[3], moves=new int[3];
        public int vulnerable, frail, weak, enrage, strength, dexterity;
        public int spores;
        public boolean sleeping;
        public int wakeMove=Integer.MIN_VALUE;
        private Frame[] children;
        // Share one weak identity across descendants. A native forecast can
        // own whole game worlds, which the cached frames must not keep alive.
        private WeakReference<BranchForecast> childSource;
        private void bindSource(BranchForecast source,WeakReference<BranchForecast> inherited) {
            if(childSource==null || childSource.get()!=source) {
                children=null;
                childSource=inherited!=null?inherited:new WeakReference<>(source);
            }
        }
        Frame after(BranchForecast source,int round,int survivors,boolean wake) {
            return after(source,round,survivors,wake,false);
        }
        Frame after(BranchForecast source,int round,int survivors,boolean wake,boolean lateSpores) {
            int k=survivors+(wake?8:0)+(lateSpores?16:0);
            // Replay may have released the forecast. Only follow known edges.
            if(source==null) return children==null || k>=children.length?null:children[k];
            bindSource(source,null);
            if(children==null) children=new Frame[spores==0?16:32];
            Frame next=children[k];
            if(next==null) children[k]=next=source.after(this,round,survivors,wake,lateSpores);
            if(next!=null && next.childSource!=childSource) next.bindSource(source,childSource);
            return next;
        }
    }

    public static final class Input {
        /** Transitions actually evaluated, including numeric checkpoint reconstruction.
         * Search candidates and table lookups have independent counters. */
        public long kernelSteps;
        public final Card[] cards=new Card[16];
        public final Frame[] frames=new Frame[MAX_TURNS];
        public java.util.function.IntFunction<Frame> nextFrame;
        public boolean branching, attrition;
        public BranchForecast branch;
        /** Optional diagnostics. No allocation on production searches. */
        public java.util.function.Consumer<String> report;
        public int curl;
        boolean ensure(int round) {
            if(round>=frames.length) return false;
            if(frames[round]==null && nextFrame!=null) frames[round]=nextFrame.apply(round);
            return frames[round]!=null;
        }
        public final long[] seeds=new long[32];
        public CombatRng.Position cardRandom;
        public int hp, block, energy, recharge, handSize, strength, dexterity, stance;
        public int orbs, slots, focus;
        public int energized,energizedBlue;
        boolean pendingEnergy() { return (energized|energizedBlue)!=0; }
        public int enemies, enemyHp, vulnerable, weak, poison, artifact;
        public int fire, statusToken, shivToken;
        // Single, non-targeted SMART potion in the ordered duel search only.
        public int blockPotion, strengthPotion;
        /** Expected HP saved by the single modeled SMART bottle. Zero compares post-victory HP directly. */
        public int potionExpectedHp;
        // In this compact model only Burning Blood can heal, and only after victory.
        // Keep raw loss in states for survival, replay and dominance checks.
        public int victoryHeal, maxHp;
        public int victoryLoss(int loss) {
            if(victoryHeal==0 || loss==Integer.MAX_VALUE) return loss;
            return Math.max(hp-maxHp,loss-victoryHeal);
        }
        boolean cappedHeal() { return victoryHeal>maxHp-hp && victoryHeal>0; }
        public boolean preferWin(int price,int loss,int used,int round,int priorLoss,int priorUsed,int priorRound) {
            return prefer(price,victoryLoss(loss),used,round,victoryLoss(priorLoss),priorUsed,priorRound);
        }
        public boolean utilityPotion() { return blockPotion>0 || strengthPotion>0; }
        public boolean contains(int kind) {
            for(Card c:cards) if(c!=null && c.kind==kind) return true;
            return false;
        }
        public boolean forced,orichalcum;
        public int[] hand, draw, discard;

        public static int pack(int amount,int index) { return amount << (10*index); }
    }

    /** The compact planners model at most one drink, so its price is constant per fight. */
    public static boolean prefer(int price,int loss,int used,int round,int priorLoss,int priorUsed,int priorRound) {
        if(price!=0 && used!=priorUsed) {
            long delta=(long)loss-priorLoss+(long)price*(used-priorUsed);
            return delta<0 || delta==0 && used<priorUsed;
        }
        if(loss!=priorLoss) return loss<priorLoss;
        return used<priorUsed || used==priorUsed && round<priorRound;
    }

    /** Display-only win seen between slices. Does not expose the mutable move buffer. */
    public static final class Estimate {
        public final int loss, potions, round, goldDelta, growthHp, price, curses;
        public final int maxHp, repair;
        public final List<String> gains;
        public final VictoryOrder order;
        public Estimate(int loss,int potions,int round) {
            this(loss,potions,round,0,VictoryOrder.HP_FIRST);
        }
        public Estimate(int loss,int potions,int round,int goldDelta,VictoryOrder order) {
            this(loss,potions,round,goldDelta,order,-1,-1);
        }
        public Estimate(int loss,int potions,int round,int goldDelta,VictoryOrder order,int maxHp,int repair) {
            this(loss,potions,round,goldDelta,order,maxHp,repair,0,0);
        }
        public Estimate(int loss,int potions,int round,int goldDelta,VictoryOrder order,int maxHp,int repair,
                        int growthHp,int price) {
            this(loss,potions,round,goldDelta,order,maxHp,repair,growthHp,price,0);
        }
        public Estimate(int loss,int potions,int round,int goldDelta,VictoryOrder order,int maxHp,int repair,
                        int growthHp,int price,int curses) {
            this(loss,potions,round,goldDelta,order,maxHp,repair,growthHp,price,curses,Collections.<String>emptyList());
        }
        public Estimate(int loss,int potions,int round,int goldDelta,VictoryOrder order,int maxHp,int repair,
                        int growthHp,int price,int curses,List<String> gains) {
            this.curses=curses;
            this.growthHp=growthHp; this.price=price;
            this.maxHp=maxHp; this.repair=repair;
            this.gains=gains==null || gains.isEmpty()?Collections.<String>emptyList():gains;
            this.loss=loss; this.potions=potions; this.round=round;
            this.goldDelta=goldDelta; this.order=order;
        }
    }

    public static Route orderedRoute(HandOrderPlanner.Plan plan) {
        return new Route(plan.moves,plan.loss,plan.potions,plan.round,plan.generated,plan.expanded,false);
    }

    public static final class Route {
        public final int[] moves;
        public final int loss, potions, round;
        public final int generated, expanded;
        public final boolean settled;
        Route(int[] moves,int loss,int potions,int round,int generated,int expanded,boolean settled) {
            this.moves=moves; this.loss=loss; this.potions=potions; this.round=round;
            this.generated=generated; this.expanded=expanded; this.settled=settled;
        }
    }
    // Every move identifies its index in the current hand and expected face. The
    // adapter resolves physical cards/targets again during replay, including copies.
    public static int index(int move) { return move&15; }
    public static int token(int move) { return (move>>>4)&15; }
    public static int target(int move) { return ((move>>>8)&7)-1; }
    public static int chosen(int move) { return ((move>>>11)&15)-1; }
    public static int face(int move) { return (move>>>15)&15; }
    public static int code(int index,int face,int enemy,int choice,int chosen) {
        return index | face<<4 | (enemy+1)<<8 | (choice+1)<<11 | chosen<<15;
    }
    static int at(int packed,int i) { return packed>>>(i*10)&MASK; }
    static int set(int packed,int index,int amount) {
        int bit=10*index;
        return (packed&~(MASK<<bit)) | amount<<bit;
    }
    static int tick(int v) {
        if(v==0) return 0;
        return v-(at(v,0)>0?1:0)-(at(v,1)>0?1024:0)-(at(v,2)>0?1048576:0);
    }
    private static int total(int v) { return at(v,0)+at(v,1)+at(v,2); }
    private static long remove(long pile,int index) {
        int shift=index*4;
        long low=(1L<<shift)-1;
        return (pile&low) | (pile>>>4&~low);
    }

    // Card faces take four bits each. A pile is stored bottom to top,
    // exactly as in CardGroup.group. Face 0 denotes unused space.
    public static class State implements Comparable<State> {
        public int round() { return round; }
        public int loss() { return loss; }
        public int energy() { return energy; }
        public int strength() { return strength; }
        public int stance() { return stance; }
        public int orbs() { return orbs; }
        public int focus() { return focus; }
        public int dexterity() { return dexterity; }
        public int curl(int i) { return at(curl,i); }
        public Frame forecast() { return intent; }
        public boolean awakened() { return woke; }
        public int anger() { return anger; }
        public int energized() { return delayed&65535; }
        public int energizedBlue() { return delayed>>>16; }
        public int playerVulnerable() {
            if(intent.spores==0) return intent.vulnerable;
            int dead=intent.spores & ~CombatKernel.survivors(hp);
            return intent.vulnerable+2*Integer.bitCount(dead);
        }
        public int enemyVulnerable(int i) { return at(vulnerable,i); }
        public int enemyWeak(int i) { return at(weak,i); }
        public int enemyPoison(int i) { return at(poison,i); }
        public int enemyArtifact(int i) { return at(artifact,i); }
        public int block() { return block; }
        void gainBlock(int amount) { block=Math.min(999,block+amount); }
        void gainStrength(int amount) { strength=Math.max(-999,Math.min(999,strength+amount)); }
        public int enemy(int i) { return at(hp,i); }
        public int armor(int i) { return at(armor,i); }
        public int handCount() { return n; }
        public int hand(int i) { return (int)(hand>>>(4*i))&15; }
        public int drawCount() { return draw; }
        public int draw(int i) { return (int)((i<16?d0:i<32?d1:d2)>>>(i*4))&15; }
        public int discardCount() { return discard; }
        public int shuffleCount() { return shuffle; }
        public int potionsUsed() { return used; }
        public int usedSlots() { return drinks&NumericBelt.MASK; }
        public int temporaryStrength() { return (drinks>>>9)&1023; }
        public int temporaryDexterity() { return drinks>>>19; }
        public int aiRolls() { return aiRolls; }
        public int cardRolls() { return random==null?0:random.calls; }
        public CombatRng.Position cardRandom() { return random; }
        /** A reshuffle swaps its first random slot into the top position. */
        public int nextDiscardIndex(Input in) {
            return discard==0 || shuffle>=in.seeds.length?-1:new Random(in.seeds[shuffle]).nextInt(discard);
        }
        long hand,d0,d1,d2,x0,x1,x2;
        int n,draw,discard,shuffle;
        // Only homogeneous groups need a death-dependent AI cursor.
        // In duels the round's enemy frame owns the AI position.
        int aiRolls,delayed;
        CombatRng.Position random;
        int loss,block,energy,round,hp,armor,vulnerable,weak,poison,artifact;
        int strength,stance,orbs,focus,anger,used,drinks;
        // One optional Block Potion has no effect on the draw or action
        // sequence. Delay its placement until we know the biggest hit.
        int absorbed,drinkRound;
        int dexterity,curl;
        Frame intent;
        boolean woke;
        // Temporary event between resolveEnemies and following only.
        boolean lateSpores;
        State parent, next;
        int[] actions;
        int rank,floor,earliest,boundUsed,tiePeak;
        int moveCount;
        int pathSize() { return moveCount==0?actions.length:moveCount; }
        int remainingHits=Integer.MAX_VALUE;
        boolean stale,visited,fixedDraw;
        void copyPiles(State s) {
            hand=s.hand; d0=s.d0; d1=s.d1; d2=s.d2; x0=s.x0; x1=s.x1; x2=s.x2;
            n=s.n; draw=s.draw; discard=s.discard; shuffle=s.shuffle;
        }
        void copy(State s) {
            copyPiles(s);
            random=s.random; aiRolls=s.aiRolls; delayed=s.delayed;
            loss=s.loss; block=s.block; energy=s.energy; round=s.round;
            hp=s.hp; armor=s.armor; vulnerable=s.vulnerable; weak=s.weak;
            poison=s.poison; artifact=s.artifact;
            strength=s.strength; stance=s.stance; orbs=s.orbs; focus=s.focus; anger=s.anger; used=s.used;
            intent=s.intent; dexterity=s.dexterity; curl=s.curl; woke=s.woke;
            absorbed=s.absorbed; drinkRound=s.drinkRound; drinks=s.drinks;
        }
        void putDraw(int card) {
            long v=(long)card<<(4*draw);
            if(draw<16) d0|=v; else if(draw<32) d1|=v; else d2|=v;
            draw++;
        }
        int takeDraw() {
            int shift=(--draw)*4;
            long v;
            if(draw<16) { v=d0; d0&=~(15L<<shift); }
            else if(draw<32) { v=d1; d1&=~(15L<<shift); }
            else { v=d2; d2&=~(15L<<shift); }
            return (int)(v>>>shift)&15;
        }
        public int discarded(int i) {
            return (int)((i<16?x0:i<32?x1:x2)>>>(i*4))&15;
        }
        void drop(int card) {
            long v=(long)card<<(4*discard);
            if(discard<16) x0|=v; else if(discard<32) x1|=v; else x2|=v;
            discard++;
        }
        int take(int index) {
            int face=(int)(hand>>>(index*4))&15;
            hand=remove(hand,index);
            n--;
            return face;
        }
        void give(int token) { hand|=(long)token<<(n++*4); }
        int bucket() { return bucket(false); }
        private int bucket(boolean fixed) {
            long z=hand+31*d0+113*d1+157*d2+(fixed?0:73*x0+131*x1+211*x2);
            z=(z^(z>>>32))*0x9e3779b97f4a7c15L;
            return (int)(z>>>32) ^ (vulnerable*97+round*17+stance+orbs*53+used*257);
        }
        boolean sameFuture(State s) { return sameFuture(s,false); }
        private boolean sameFuture(State s,boolean fixed) {
            return hand==s.hand && d0==s.d0 && d1==s.d1 && d2==s.d2
                    && (fixed?discard==s.discard:x0==s.x0 && x1==s.x1 && x2==s.x2)
                    && shuffle==s.shuffle && round==s.round && energy==s.energy
                    && random==s.random && delayed==s.delayed
                    && vulnerable==s.vulnerable && weak==s.weak && poison==s.poison
                    && artifact==s.artifact && stance==s.stance && strength==s.strength
                    && intent==s.intent && dexterity==s.dexterity && curl==s.curl && woke==s.woke
                    && anger==s.anger && focus==s.focus && orbs==s.orbs && used==s.used && drinks==s.drinks;
        }
        private boolean dominates(State other) {
            // The best suffix may keep the old saving or replace it with
            // a better one later. Compare net AND pre-potion damage.
            return loss<=other.loss && loss+absorbed<=other.loss+other.absorbed
                    && at(hp,0)<=at(other.hp,0) && at(hp,1)<=at(other.hp,1)
                    && at(hp,2)<=at(other.hp,2);
        }
        @Override public int compareTo(State b) {
            int cmp=Integer.compare(floor,b.floor);
            if(cmp==0) cmp=Integer.compare(boundUsed,b.boundUsed);
            if(cmp==0) cmp=Integer.compare(earliest,b.earliest);
            return cmp!=0?cmp:Integer.compare(rank,b.rank);
        }
    }

    /** Expected state immediately before each proposed move. This never expands siblings. */
    public static State[] checkpoints(Input input,Route route) {
        CombatKernel kernel=new CombatKernel(input);
        State[] out=new State[route.moves.length];
        State current=kernel.root();
        for(int i=0;i<out.length;i++) {
            out[i]=current;
            if(i+1==out.length) break;
            State child=new State();
            if(!kernel.step(current,child,route.moves[i]))
                throw new IllegalStateException("Invalid proposal at step "+i);
            current=child;
        }
        return out;
    }

    private static int[] withDrink(int[] moves,int round) {
        int pos=0;
        while(round>0 && pos<moves.length) {
            if(index(moves[pos++])==END) round--;
        }
        if(round!=0 || pos>=moves.length) throw new IllegalStateException("Missing potion turn");
        int[] result=new int[moves.length+1];
        System.arraycopy(moves,0,result,0,pos);
        result[pos]=code(POTION,0,-1,-1,0);
        System.arraycopy(moves,pos,result,pos+1,moves.length-pos);
        return result;
    }

    /** A settled, bottle-free attrition win has loss L. Any better line
     * after absorbing a full B would have pre-potion loss <= L, so would
     * also survive without that potion. Thus L-B and its winning turn are
     * tight when a single hit can actually absorb B. No claim on partial
     * absorption. The caller checks exact inventory and replays natively. */
    public static Route withFullBlock(Input in,Route original,int potency) {
        if(potency<=0 || original==null || !original.settled || original.moves==null ||
                original.moves.length==0 || original.loss<0 || original.loss>=in.hp ||
                original.potions!=0 || in.enemies!=1 || !in.attrition || in.branching ||
                in.curl!=0 || in.fire!=0 || in.forced || in.blockPotion!=0 || in.strengthPotion!=0 ||
                in.contains(SLAM))
            return null;
        if(in.victoryLoss(original.loss)-in.victoryLoss(Math.max(0,original.loss-potency))<=in.potionExpectedHp)
            return original;
        if(original.loss<potency) return null;
        State[] path=checkpoints(in,original);
        for(int i=0;i+1<path.length;i++) {
            if(index(original.moves[i])==END && path[i+1].loss-path[i].loss>=potency)
                return new Route(withDrink(original.moves,path[i].round),original.loss-potency,
                        1,original.round,original.generated,original.expanded,true);
        }
        return null;
    }

    /** Single-pass search has no optional belt contract. Model a utility
     * potion through Job.belt or Job.perfect, which verify the domain. */
    public static Route solve(Input input,int limit,long deadlineNanos) {
        if(input.utilityPotion()) throw new IllegalArgumentException("Use an ordered duel job");
        Search search=new Search(input,limit,deadlineNanos);
        Route route=search.run();
        search.releaseLabels();
        return route;
    }

    /** Cooperative search. Pause only after a complete hand or a complete action
     * layer. Inter-frame time is not charged against the computation limit. */
    public static final class Job {
        private Search search;
        private long remaining;
        private Route result;
        private Route survival;
        private boolean rescue;
        private final boolean orderedOnly;
        public Job(Input input,int limit,long budgetNanos) {
            this(input,limit,budgetNanos,false,false);
        }

        /** Look for lossless victories, preferring a saved bottle to a faster kill.
         * Only one explicitly modeled non-target potion may be used. No rescue
         * beam or cyclic approximation can certify the turn tie. A null move
         * list here says nothing about other winning routes. */
        public static Job perfect(Input input,int limit,long budgetNanos) {
            return ordered(input,limit,budgetNanos,true);
        }

        /** Compare all surviving wins when every usable bottle is modeled.
         * No heuristic beam, truncated win or losing witness is sufficient. */
        public static Job belt(Input input,int limit,long budgetNanos) {
            if(!input.utilityPotion()) throw new IllegalArgumentException("Missing modeled bottle");
            return ordered(input,limit,budgetNanos,false);
        }

        private static Job ordered(Input input,int limit,long budgetNanos,boolean perfect) {
            // Earlier strength may break armor and trigger Curl Up
            // before a later strike. Such enemies require mid-hand choices.
            if(input.enemies!=1 || input.branching || input.attrition || input.curl!=0 ||
                    input.forced || input.fire!=0 ||
                    input.blockPotion<0 || input.strengthPotion<0 || input.blockPotion>0 && input.strengthPotion>0)
                throw new IllegalArgumentException("Requires a fixed duel with at most one optional potion");
            return new Job(input,limit,budgetNanos,true,perfect);
        }
        private Job(Input input,int limit,long budgetNanos,boolean ordered,boolean perfect) {
            search=new Search(input,limit,0);
            orderedOnly=ordered;
            search.diverse=input.attrition;
            if(ordered) {
                if(!perfect) search.labelLimit=120000;
                search.perfect=perfect;
                if(perfect) search.potionPrice=0; // constrained to actual zero-loss wins
                // Unmodeled items can only be skipped on a zero-loss win.
                // With a complete belt model any surviving win is eligible.
                search.bestLoss=perfect?0:input.hp-1;
                search.bestUsed=input.utilityPotion()?1:0;
            } else if(input.utilityPotion()) throw new IllegalArgumentException("Use an ordered duel job");
            else if(search.duel!=null && CycleDuel.supports(input)) search.cycle=new CycleDuel(search);
            remaining=Math.max(0L,budgetNanos);
        }
        public int generated() { return search.generated; }
        public int expanded() { return search.expanded; }
        public Estimate estimate() {
            // Ordered jobs start with a pruning bound even before the first win.
            return search.best==null ? null : new Estimate(search.bestLoss,search.bestUsed,search.bestRound);
        }

        /** One displaced win, only for a fresh native replay after rejection.
         * A failed leading recommendation invalidates any exact claim. */
        public Route previousWin() {
            return result!=null && result.moves!=null ? search.displaced : null;
        }
        /** Diagnostic only. No branch or time limit may have intervened in
         * the completed ordered search. A separate native replay is required. */
        public Route terminalExample() {
            if(orderedOnly || result==null || result.moves!=null || !result.settled || search.diverse || search.in.fire!=0)
                return null;
            if(!rescue && search.stanceDuel) return search.survival;
            if(!rescue || survival==null || !search.attritionSearch
                    || !search.horizon.lastPossibleTurn(survival.round)) return null;
            return survival;
        }
        public Route advance(long sliceEnd) {
            if(result!=null) return result;
            while(true) {
                long start=System.nanoTime();
                if(start>=sliceEnd) return null;
                if(search.clock==null) search.clock=new PlannerClock();
                search.deadline=search.clock.start(start,remaining);
                boolean finished=search.advance(sliceEnd);
                remaining=search.clock.finish(System.nanoTime());
                if(!finished) return null;
                search.releaseLabels();
                if(orderedOnly || rescue || search.in.enemies!=1) return result=search.result();
                boolean exactRetry=search.diverse && search.in.attrition
                        && (search.best==null || search.attritionSearch && search.lossCeiling()>0);
                if(!exactRetry && (!search.stopped || search.diverse)) return result=search.result();
                // The ordered frontier hit a cap. Preserve its incumbent, then
                // try independent action beams with a separate bounded budget.
                Search prior=search;
                if(exactRetry) survival=prior.survival;
                rescue=true;
                search=new Search(prior.in,prior.generated+(exactRetry?1000000:180000),0);
                if(exactRetry) search.labelLimit=120000;
                search.generated=prior.generated; search.expanded=prior.expanded;
                search.best=prior.best; search.bestUsed=prior.bestUsed;
                search.displaced=prior.displaced;
                search.bestLoss=prior.bestLoss; search.bestRound=prior.bestRound;
                search.diverse=!exactRetry;
                remaining=exactRetry?280000000L:80000000L;
            }
        }
    }

    /** Card movement shared by the single- and multi-target searches. A Deal
     * contains no information about targets, block, damage or intent. It is
     * valid for this one immutable set of card faces and shuffle seeds only. */
    static final class Deal {
        // A lookup needs only the ordered piles. Keep combat effects,
        // ranking and path links out of the 256 lookup keys.
        static final class Key {
            long hand,d0,d1,d2,x0,x1,x2;
            int shuffle,draw,discard;
            void capture(State s) {
                hand=s.hand; d0=s.d0; d1=s.d1; d2=s.d2;
                x0=s.x0; x1=s.x1; x2=s.x2;
                shuffle=s.shuffle; draw=s.draw; discard=s.discard;
            }
        }
        final Key before=new Key();
        final State after=new State();
        int added,shield,attack,draws,residual;
        int active,status,future;
        boolean opening;
    }
    static class Deck {
        final Input in;
        // Most fights use only a few seed positions. Never allocate rows
        // for unvisited shuffles, or any table for a shuffle-free search.
        private byte[][][] orders;
        private Deal[] deals;

        Deck(Input input) { in=input; }

        void frame(State s,Frame f) {
            s.intent=f; s.woke=false;
            s.armor=f.armor[0] | f.armor[1]<<10 | f.armor[2]<<20;
        }
        private static void checkPile(int[] pile,int limit) {
            if(pile==null || pile.length>limit) throw new IllegalArgumentException("Invalid pile size");
            for(int id:pile) if(id<=0 || id>=16) throw new IllegalArgumentException("Invalid card token");
        }
        State root() {
            checkPile(in.hand,10);
            checkPile(in.draw,MAX_PILE);
            checkPile(in.discard,MAX_PILE);
            State s=new State();
            for(int c:in.hand) s.give(c);
            for(int c:in.draw) s.putDraw(c);
            for(int c:in.discard) s.drop(c);
            s.hp=in.enemyHp; s.energy=in.energy; s.block=in.block;
            s.stance=in.stance; s.strength=in.strength; s.orbs=in.orbs; s.focus=in.focus;
            s.vulnerable=in.vulnerable; s.weak=in.weak;
            s.poison=in.poison; s.artifact=in.artifact;
            s.dexterity=in.dexterity; s.curl=in.curl;
            frame(s,in.frames[0]);
            return s;
        }
        byte[] order(int shuffle,int size) {
            if(orders==null) orders=new byte[in.seeds.length][][];
            byte[][] row=orders[shuffle];
            if(row==null) row=orders[shuffle]=new byte[MAX_PILE+1][];
            byte[] perm=row[size];
            if(perm!=null) return perm;
            perm=new byte[size];
            for(int i=0;i<size;i++) perm[i]=(byte)i;
            Random r=new Random(in.seeds[shuffle]);
            for(int i=size;i>1;i--) {
                int j=r.nextInt(i);
                byte tmp=perm[i-1]; perm[i-1]=perm[j]; perm[j]=tmp;
            }
            return row[size]=perm;
        }
        // At most ten cards fit in the hand, so at most two words overlap.
        // Clear every removed nibble: pile equality compares the full words.
        private static void deal(State s,int count) {
            int left=s.draw-count, shift=4*(left&15);
            long mask=(1L<<shift)-1, cards;
            if(left<16) {
                cards=s.d0>>>shift;
                s.d0&=mask;
                if(s.draw>16) { cards|=s.d1<<(64-shift); s.d1=0; }
            } else if(left<32) {
                cards=s.d1>>>shift;
                s.d1&=mask;
                if(s.draw>32) { cards|=s.d2<<(64-shift); s.d2=0; }
            } else {
                cards=s.d2>>>shift;
                s.d2&=mask;
            }
            cards=(cards&0x0f0f0f0f0f0f0f0fL)<<4 | (cards&0xf0f0f0f0f0f0f0f0L)>>>4;
            s.hand|=Long.reverseBytes(cards)>>>(64-4*count)<<(4*s.n);
            s.draw=left;
            s.n+=count;
        }
        private static long gather(State s,byte[] perm,int low,int high) {
            long word=0;
            for(int i=high-1;i>=low;i--) word=word<<4 | s.discarded(perm[i]);
            return word;
        }
        private void reshuffle(State s,int count) {
            byte[] perm=order(s.shuffle,s.discard);
            if(s.discard<=16) {
                // The top of the shuffled stack goes directly to the hand
                // in reverse order. Keep the lower part bottom to top.
                long discard=s.x0, draw=0, hand=0;
                int left=Math.max(0,s.discard-count);
                for(int i=left-1;i>=0;i--) draw=draw<<4 | discard>>>(perm[i]*4)&15;
                for(int i=left;i<perm.length;i++) hand=hand<<4 | discard>>>(perm[i]*4)&15;
                s.d0=draw; s.draw=left;
                s.hand|=hand<<(4*s.n); s.n+=s.discard-left;
            } else {
                s.d0=gather(s,perm,0,16);
                s.d1=gather(s,perm,16,Math.min(32,s.discard));
                if(s.discard>32) s.d2=gather(s,perm,32,s.discard);
                s.draw=s.discard;
                deal(s,count);
            }
            s.discard=0; s.x0=s.x1=s.x2=0;
        }
        // DrawCardAction queues an EmptyDeckShuffleAction when its request
        // exceeds a nonempty draw pile, even with an empty discard. If a
        // nonempty reshuffle is also short, the follow-up queues one more.
        static int afterShuffle(int cursor,int discard,int needed) {
            return cursor+1+(discard>0 && needed>discard?1:0);
        }
        boolean draw(State s,int amount) {
            int count=Math.min(amount,10-s.n);
            if(count<=0) return true;
            if(s.draw>=count) {
                if(count==1) s.give(s.takeDraw()); else deal(s,count);
                return true;
            }
            if(s.draw==0 && s.discard==0) return true;
            count-=s.draw;
            int next=afterShuffle(s.shuffle,s.discard,count);
            if(next>in.seeds.length) return false;
            if(s.draw!=0) deal(s,s.draw);
            if(s.discard!=0) reshuffle(s,count);
            s.shuffle=next;
            return true;
        }

        // Append at most one packed word. A crossing write therefore has
        // a nonzero shift and the next word must be empty.
        private static void append(State s,long cards,int count) {
            int from=s.discard,to=from+count,shift=4*(from&15);
            if(from<16) {
                s.x0|=cards<<shift;
                if(to>16) s.x1=cards>>>(64-shift);
            } else if(from<32) {
                s.x1|=cards<<shift;
                if(to>32) s.x2=cards>>>(64-shift);
            } else s.x2|=cards<<shift;
            s.discard=to;
        }
        void discardHand(State s) {
            // Retained Miracles stay in order. Build a right-to-left
            // discard suffix in a register, then append it in one operation.
            long retained=0, discarded=0;
            int keep=0, drop=0;
            for(long h=s.hand;h!=0;h>>>=4) {
                int token=(int)h&15, kind=in.cards[token].kind;
                if(kind==MIRACLE) retained|=(long)token<<(4*keep++);
                else if(kind!=ETHEREAL) { discarded=discarded<<4|token; drop++; }
            }
            if(drop!=0) append(s,discarded,drop);
            s.hand=retained; s.n=keep;
        }
        final boolean canRedeal(State s,int status) {
            if(status<0 || status>0 && (in.statusToken<=0 || in.statusToken>=16)) return false;
            int space=MAX_PILE-s.discard-status;
            if(space>=s.n) return true;
            if(space<0) return false;
            // Only a near-full pile needs an exact count. Exhausted cards
            // and retained Miracles never enter the discard pile.
            for(long hand=s.hand;hand!=0;hand>>>=4) {
                int kind=in.cards[(int)hand&15].kind;
                if(kind!=ETHEREAL && kind!=MIRACLE) space--;
            }
            return space>=0;
        }
        final boolean discardAndAddStatus(State s,int status) {
            if(!canRedeal(s,status)) return false;
            discardHand(s);
            if(status>0) {
                if(status<=16) append(s,(0x1111111111111111L*in.statusToken)>>>(64-4*status),status);
                else while(status-->0) s.drop(in.statusToken);
            }
            return true;
        }
        boolean redeal(State s,int status) {
            return discardAndAddStatus(s,status) && draw(s,in.handSize);
        }

        // Both searches revisit the same piles with different targets. Treat
        // the hash as a slot only. All nonzero 4-bit tokens and shuffle index
        // must match before we reuse any result, even for a different hand.
        Deal afterDraw(State from,int status) {
            if(deals==null) deals=new Deal[256];
            long tag=from.hand+from.x0*31+from.d0*79+from.x1*71+status*113;
            int index=(int)((tag*0x9e3779b97f4a7c15L)>>>56);
            Deal deal=deals[index];
            if(deal==null) deal=deals[index]=new Deal();
            else {
                Deal.Key key=deal.before;
                if(deal.added==status && key.shuffle==from.shuffle && key.hand==from.hand
                        && key.d0==from.d0 && key.d1==from.d1 && key.d2==from.d2
                        && key.x0==from.x0 && key.x1==from.x1 && key.x2==from.x2) return deal;
            }
            deal.before.capture(from);
            deal.added=status;
            deal.after.copyPiles(from);
            if(!redeal(deal.after,status)) { deals[index]=null; return null; }
            deal.shield=-1;
            return deal;
        }
    }

    // No mid-turn draw, targeting choice, scaling or status effects. A
    // retained Miracle is part of the next hand. Its use may modify Enrage.
    public static boolean stanceDuel(Input in) {
        if(in.enemies!=1 || in.fire!=0 || in.forced || in.attrition || in.branching || in.slots!=0 ||
                in.orbs!=0 || in.curl!=0 || in.poison!=0 || in.artifact!=0 || in.weak!=0) return false;
        boolean stance=false;
        for(Card c:in.cards) if(c!=null) switch(c.kind) {
            case ERUPTION: case VIGILANCE: stance=true; break;
            case MIRACLE: case STRIKE: case DEFEND: case ETHEREAL: case INERT: break;
            default: return false;
        }
        return stance;
    }

    /** A max heap of the K smallest (rank, insertion order) pairs.
     * The largest retained key can only decrease once full. Discarded
     * ties cannot win later, even if the same state is offered again.
     * Only admitted states occupy slots in the reusable object pool. */
    static final class TopRanks {
        long[] keys=new long[64];
        private int width;
        boolean rejected;
        void reset(int width) {
            if(width>keys.length) keys=new long[width];
            this.width=width;
            rejected=false;
        }
        boolean prefer(int score,int index) {
            long key=((long)score<<32) | index;
            if(index<width) {
                while(index>0) {
                    int up=(index-1)>>>1;
                    if(keys[up]>=key) break;
                    keys[index]=keys[up]; index=up;
                }
            } else {
                rejected=true;
                if(key>=keys[0]) return false;
                index=0;
                while(index<width/2) {
                    int down=2*index+1;
                    if(down+1<width && keys[down+1]>keys[down]) down++;
                    if(key>=keys[down]) break;
                    keys[index]=keys[down]; index=down;
                }
            }
            keys[index]=key;
            return true;
        }
    }

    // At most one idle arena. A paused, nested or concurrent job owns its
    // labels exclusively. Only complete paths (copied into Routes) escape.
    private static final class Labels {
        private static final AtomicReference<Labels> idle=new AtomicReference<>();
        private static final int KEEP=40001;
        private State[] labels=new State[64];
        private int size;
        final PriorityQueue<State> heap=new PriorityQueue<>();

        static Labels acquire() {
            Labels pool=idle.getAndSet(null);
            return pool==null?new Labels():pool;
        }
        State take(int[] moves,int count) {
            if(size==labels.length) labels=Arrays.copyOf(labels,size*2);
            State item=labels[size];
            if(item==null) labels[size]=item=new State();
            size++;
            if(item.actions==null || item.actions.length<count)
                item.actions=new int[Math.max(5,count)];
            System.arraycopy(moves,0,item.actions,0,count);
            item.moveCount=count;
            return item;
        }
        void release() {
            if(size>KEEP || idle.get()!=null) return;
            heap.clear();
            for(int i=0;i<size;i++) {
                State item=labels[i];
                item.parent=item.next=null;
                item.random=null;
                item.intent=null;
                item.stale=item.visited=item.lateSpores=false;
                item.tiePeak=0;
            }
            size=0;
            idle.compareAndSet(null,this);
        }
    }

    static final class Search extends CombatKernel {
        final HandResources resources;
        final DrawHorizon horizon;
        // Numeric bounds alone never opt into a different strategy,
        // replay witness, turn catalog, rescue budget or beam schedule.
        private final boolean attritionSearch;
        private final boolean explicitBlock;
        final boolean stanceDuel;
        private final int[] hits,statuses;
        private final int zeroCard;
        int labelLimit=40000;
        private final DuelPolicy duel;
        private final boolean additive;
        private final AdditiveBound additiveBound;
        private CycleDuel cycle;
        final int limit;
        long deadline;
        PlannerClock clock;
        private boolean expired(long now) {
            if(now<deadline) return false;
            if(clock!=null) deadline=clock.check(now);
            return now>=deadline;
        }
        final State[] stack=new State[MAX_DEPTH+2];
        State[] seen;
        private static final int STEP_BUCKETS=256;
        private Labels labels;
        private PriorityQueue<State> frontier;
        private void releaseLabels() {
            if(labels==null) return;
            seen=null;
            origin=leader=null;
            frontier=null;
            labels.release();
            labels=null;
        }
        final int[] actions=new int[MAX_DEPTH+1];

        int expanded,generated,queued;
        State origin,leader;
        int leaderScore;
        boolean perfect;
        int bestLoss=Integer.MAX_VALUE,bestUsed=2,bestRound=Integer.MAX_VALUE;
        int potionPrice;
        int omittedLoss=Integer.MAX_VALUE,omittedUsed=2,omittedRound=Integer.MAX_VALUE;
        int[] best;
        Route survival,displaced;
        int closest=Integer.MAX_VALUE;
        boolean stopped,checking,diverse;

        // The masks are valid only for immutable forecasts. The generic
        // ranker also has a defined order for negative raw intent values.
        private static boolean fixedGroup(Input input) {
            if(input.enemies!=3 || input.branching || input.nextFrame!=null) return false;
            for(Frame frame:input.frames) if(frame!=null && (frame.spores!=0 ||
                    (frame.attacks[0]|frame.attacks[1]|frame.attacks[2])<0)) return false;
            return true;
        }

        Search(Input input,int limit,long deadline) {
            super(input);
            if(input.cardRandom==null && (input.contains(RANDOM_HITS) ||
                    input.enemies>1 && (input.slots>0 || input.orbs!=0)))
                throw new IllegalArgumentException("Missing cardRandomRng for random targets");
            potionPrice=input.forced?0:input.potionExpectedHp;
            // Implicitly absorbing the largest hit would erase a winning line
            // that keeps the potion when the saving is below its price.
            // Even a free bottle can be unnecessary when Burning Blood caps both outcomes.
            explicitBlock=input.blockPotion>0 && (potionPrice>0 || input.contains(SLAM) ||
                    input.cappedHeal());
            horizon=limit==0 && !input.attrition?null:DrawHorizon.inspect(input);
            attritionSearch=input.attrition && horizon!=null;
            resources=new HandResources(input,horizon);
            if(fixedGroup(input)) {
                // One aggregate for each live subset of the three targets.
                hits=new int[8*input.frames.length];
                statuses=new int[hits.length];
                for(int i=0;i<input.frames.length;i++) {
                    Frame f=input.frames[i];
                    if(f==null) continue;
                    for(int mask=1;mask<8;mask++) {
                        int k=i*8+mask;
                        int index=Integer.numberOfTrailingZeros(mask),prev=k-(1<<index);
                        hits[k]=hits[prev]+f.attacks[index];
                        statuses[k]=statuses[prev]+f.status[index];
                    }
                }
            } else hits=statuses=null;
            int free=0;
            for(int i=1;i<input.cards.length;i++) {
                Card c=input.cards[i];
                if(c==null || c.cost!=0 || c.kind==INERT || c.kind==ETHEREAL) continue;
                if(free!=0) { free=-1; break; }
                free=i;
            }
            zeroCard=free;
            stanceDuel=stanceDuel(input);
            additive=DuelPolicy.additive(input);
            additiveBound=additive && !input.pendingEnergy() && input.blockPotion>0 && input.statusToken==0 &&
                    input.handSize>0 && input.handSize<=10 && input.recharge>0 && input.recharge<=6?
                    new AdditiveBound(input):null;
            duel=DuelPolicy.supports(input)?new DuelPolicy(input):null;
            this.limit=limit; this.deadline=deadline;
            // Grow only on ordered frontiers. Checkpoints and narrow passes
            // never need storage proportional to a full search budget.
            seen=new State[STEP_BUCKETS];
            for(int i=0;i<stack.length;i++) stack[i]=new State();
        }

        private State start;
        private int stage;
        private final ArrayDeque<ActionPass> passes=new ArrayDeque<>();
        Route run() {
            advance(Long.MAX_VALUE);
            return result();
        }
        Route result() {
            return new Route(best,bestLoss,bestUsed,bestRound,generated,expanded,
                    !stopped && (omittedLoss==Integer.MAX_VALUE || !competitive(omittedLoss,omittedUsed,omittedRound)));
        }
        boolean advance(long sliceEnd) {
            if(cycle!=null) {
                // A single post-shuffle cycle is only a proposal. If its
                // horizon yields no win, keep the normal ordered search.
                omit(0,0,0);
                if(!cycle.advance(sliceEnd)) return false;
                boolean extend=cycle.mayImprove();
                cycle=null;
                if(stopped || best!=null && !extend) return true;
            }
            if(start==null) {
                start=root();
                if(diverse) {
                    omit(0,0,0);
                    for(int i=0;i<8;i++) schedule(start,i<4?32:20,i);
                } else if(in.enemies==1) {
                    labels=Labels.acquire();
                    frontier=labels.heap;
                    frontier.add(start);
                } else {
                    // A few narrow passes reach distinct reshuffles. Jitter is
                    // deterministic and never consumes either game RNG.
                    schedule(start,20,0);
                    schedule(start,24,1);
                    for(int p=2;p<6;p++) schedule(start,12,p);
                    for(int p=12;p<20;p++) schedule(start,14,p);
                }
            }
            while(!stopped) {
                long now=System.nanoTime();
                if(expired(now)) { stopped=true; break; }
                if(now>=sliceEnd) return false;
                if(in.enemies==1 && !diverse) {
                    if(frontier.isEmpty()) break;
                    // Wide hands can fill the ordered queue before reaching a
                    // single terminal. Follow one promising child first. It
                    // remains a normal dominance label; no sibling is removed.
                    origin=leader!=null && best==null?leader:frontier.remove();
                    leader=null;
                    if(origin.stale || origin.visited) continue;
                    origin.visited=true;
                    if(origin.floor>lossCeiling()) break;
                    if(!competitive(origin.floor,origin.boundUsed,origin.earliest)) continue;
                    // Another branch may have revealed more hands since
                    // insertion. Only a tied score needs a turn comparison.
                    if(additiveBound!=null && origin.earliest>origin.round &&
                            origin.floor==bestLoss && origin.boundUsed==bestUsed &&
                            additiveBound.earliest(origin,origin.tiePeak)>=bestRound) continue;
                    expanded++;
                    if((explicitBlock || in.strengthPotion>0 && origin.round==0) && origin.used==0) {
                        // With Body Slam, block is also damage. Try drinking
                        // before each hand as well as saving it. No supported
                        // effect removes block mid-hand. Permanent strength
                        // only needs to be considered at the initial decision.
                        visit(origin,0);
                        if(!stopped && competitive(origin.loss,1,origin.round)) {
                            // visit(s,d) writes its child into stack[d].
                            State buffed=stack[0];
                            buffed.copy(origin);
                            in.kernelSteps++;
                            buffed.used=1;
                            buffed.gainBlock(in.blockPotion);
                            buffed.gainStrength(in.strengthPotion);
                            actions[0]=code(POTION,0,-1,-1,0);
                            visit(buffed,1);
                        }
                    } else if(!batch()) visit(origin,0);
                } else if(!passes.isEmpty()) {
                    if(step(passes.element())) passes.remove();
                } else if(diverse) {
                    // Keep the action search's incumbent. A whole-turn pass can retain
                    // setups that look poor before the draw or the last card is played.
                    if(!in.attrition) {
                        if(duel==null || stage>=2 || layer==null && lossCeiling()==0 && stage>0) return true;
                    } else if(attritionSearch || stage>=(in.branching?6:2)) return true;
                    // Replay each wake timing once with the incumbent's HP
                    // budget. Finish the current layer even across a yield.
                    if(wakeRetry() && layer==null && (best==null || lossCeiling()==0 || bestRound<4)) return true;
                    policy=offensivePass()?0:wakeRetry()?3:2;
                    wakeAt=in.branching?stage%3:-1;
                    if(roundLayer(sliceEnd)) {
                        roundSeeds=null;
                        stage++;
                    }
                } else {
                    switch(stage) {
                        case 0:
                            if(roundLayer(sliceEnd)) { roundSeeds=null; stage++; }
                            break;
                        case 1: refine(start); stage++; break;
                        case 2: openings(start); stage++; break;
                        case 3:
                            // Once an incumbent exists, seek a faster win in
                            // the remaining HP budget, even after early injury.
                            if(best!=null && bestRound>=3) {
                                schedule(start,48,-3);
                            }
                            stage++;
                            break;
                        case 4:
                            if(in.enemies<3 || layer==null && bestLoss==0 && bestUsed==0 && bestRound<=1) return true;
                            if(roundLayer(sliceEnd)) { roundSeeds=null; stage++; }
                            break;
                        case 5:
                            // A Strength gain changes how many attackers can be
                            // stopped. Revisit the damage/block trade-off with
                            // post-power values without losing the first plan.
                            if(scalingGroup() && lossCeiling()!=0)
                                for(int p=12;p<20;p++) schedule(start,14,p);
                            stage++;
                            break;
                        case 6:
                            if(in.branching || in.enemies<2 || layer==null && lossCeiling()==0 && bestRound<=1) return true;
                            if(in.statusToken!=0) {
                                // Once Dazed enters the deck, target changes
                                // also change which cards survive the shuffle.
                                if(openingPath==null) {
                                    if(best==null) return true;
                                    if(bestRound<3 || lossCeiling()==0) {stage=8;break;}
                                    openingPath=checkpoints(in,new Route(best,0,0,0,0,0,false));
                                }
                                if(layer==null) guide=nextOpening(roundSeeds==null?1:roundSeeds[0].round+1);
                            }
                            if(roundLayer(sliceEnd)) { roundSeeds=null; guide=null; stage++; }
                            break;
                        case 7:
                            // A second reshuffle lets early discard order affect two
                            // cycles of status-heavy draws. Replay the lower pressure
                            // weight at the wider opening width, without a fixed guide.
                            // Keep the incumbent and charge the same job limits.
                            if(openingPath==null || openingPath.length==0 || lossCeiling()==0 ||
                                    openingPath[openingPath.length-1].shuffle<2) {stage++;break;}
                            schedule(start,24,16);
                            // The companion pass uses the original damage/block score
                            // with deterministic offsets. Widen it after the
                            // pressure pass so an existing win stays available.
                            schedule(start,24,2);
                            // A concentrated attack can prevent an entire
                            // enemy phase. Reconsider this only for longer
                            // fights that reach a second shuffle. Keep the
                            // incumbent and share the existing search budget.
                            if(in.draw.length>in.handSize && bestRound>=4)
                                schedule(start,8,FOCUS);
                            stage++;
                            break;
                        case 8:
                            if(endings==null && !startEnding()) return true;
                            if(endings.isEmpty() || best!=fixedOpening || generated>=finishLimit) return true;
                            origin=endings.removeFirst();
                            if(!competitive(origin.loss,origin.used,origin.round)) continue;
                            expanded++;
                            checking=true;
                            try { endingVisit(origin,0); }
                            finally { checking=false; }
                            break;
                        default: return true;
                    }
                }
            }
            return true;
        }
        private ArrayDeque<State> endings;
        private int[] fixedOpening;
        private int finishLimit;

        // A short win is sometimes hidden by how damage is distributed just
        // before a reshuffle. Try all targets for the incumbent's first turn,
        // then explore earlier finishes without a beam score. This optional
        // pass cannot extend the node budget or certify a limited search.
        private boolean startEnding() {
            if(in.enemies<2 || in.branching || in.statusToken==0 || best==null ||
                    in.fire!=0 || in.orbs!=0 || in.poison!=0 || bestRound<2 || bestRound>4 ||
                    in.draw.length>in.handSize || in.discard.length==0 || omittedLoss==Integer.MAX_VALUE ||
                    !competitive(omittedLoss,omittedUsed,omittedRound)) return false;
            // No discard prompts, orb passives or poison. Damage can only
            // finish the fight in a card play, never during the enemy phase.
            for(Card c:in.cards) if(c!=null) switch(c.kind) {
                case STRIKE: case DEFEND: case ANGER: case WAVE: case BASH:
                case SHRUG: case POMMEL: case CLEAVE: case INFLAME:
                case ETHEREAL: case INERT: case SLIMED: break;
                default: return false;
            }
            boolean targeted=false;
            for(int move:best) {
                if(index(move)==END) break;
                if(target(move)>=0) targeted=true;
            }
            if(!targeted) return false;
            fixedOpening=best;
            finishLimit=generated+Math.min(512,limit-generated);
            Arrays.fill(seen,null);
            endings=new ArrayDeque<>();
            endings.add(start);
            return true;
        }

        // A draw may consume two seeds on a short deck. Both play and END
        // must report complete transitions before we retain a successor.
        private void endingVisit(State s,int depth) {
            if(stopped || !competitive(s.loss,s.used,s.round)) return;
            if(s.hp==0) { accept(s,depth); return; }
            if(generated>=finishLimit || !admit() || depth>=MAX_DEPTH) return;
            if(s.energy>0 && lacksBudget(s)) return;
            State child=stack[depth];
            boolean fixed=s.round==0;
            int atIndex=fixed?index(fixedOpening[depth]):-1;
            int prev=0;
            for(int i=0;i<s.n && !stopped && generated<finishLimit;i++) {
                if(fixed && i!=atIndex) continue;
                int id=s.hand(i);
                if(id==prev) continue;
                prev=id;
                Card c=in.cards[id];
                if(c.cost<0 || c.cost>s.energy || c.kind==ETHEREAL || c.kind==INERT) continue;
                if(fixed && token(fixedOpening[depth])!=id) return;
                int first=c.aimed?firstTarget(in,actions,depth,c):-1;
                // Reverse only the opening targets so the stack visits the
                // first live target first. Later hands keep physical order.
                int last=c.aimed?in.enemies-1:-1;
                for(int k=first;k<=last && !stopped && generated<finishLimit;k++) {
                    int j=fixed?first+last-k:k;
                    if(j>=0 && at(s.hp,j)==0) continue;
                    // Only a complete play writes a nonnegative move.
                    actions[depth]=-1;
                    play(s,child,depth,c,i,id,j,-1,0);
                    if(actions[depth]>=0) endingVisit(child,depth+1);
                }
            }
            if(stopped || generated>=finishLimit || fixed && atIndex!=END || s.round+1>=bestRound) return;
            if(in.frames[s.round+1]==null || !step(s,child,END)) return;
            actions[depth]=END;
            if(child.loss>=in.hp || !competitive(child.loss,child.used,child.round)) return;
            if(child.round==bestRound-1 ? resources.lacksResources(child,-1) : lacksBudget(child)) return;
            int key=(child.bucket()^child.hp*61)&(seen.length-1);
            for(State prior=seen[key];prior!=null;prior=prior.next)
                if(prior.hp==child.hp && prior.loss<=child.loss && prior.sameFuture(child)) return;
            State next=new State();
            next.copy(child);
            next.parent=origin;
            next.actions=Arrays.copyOf(actions,depth+1);
            next.next=seen[key]; seen[key]=next;
            endings.addFirst(next);
        }
        boolean competitive(int loss,int used,int round) {
            if(perfect && loss>0) return false;
            return in.preferWin(potionPrice,loss,in.forced?1:used,round,bestLoss,bestUsed,bestRound);
        }
        // Damage bounds operate on actual HP. An incumbent which drank can
        // still be beaten by a bottle-free win taking this much more damage.
        private int lossCeiling() {
            if(best==null || perfect) return bestLoss;
            // Near full HP several raw losses can finish at the cap. A faster
            // win or a saved potion can therefore beat a less injured line.
            return in.victoryLoss(bestLoss)+in.victoryHeal+(bestUsed==0?0:potionPrice);
        }
        void omit(int loss,int used,int round) {
            // A forced potion is owed on every winning continuation, including
            // an omitted prefix that has not yet spent it. Use the same lower
            // bound as competitive(), so a later prefix cannot mask an earlier one.
            if(in.forced) used=1;
            if(in.preferWin(potionPrice,loss,used,round,omittedLoss,omittedUsed,omittedRound)) {
                omittedLoss=loss; omittedUsed=used; omittedRound=round;
            }
        }
        void accept(State s,int depth) {
            if(in.forced && s.used==0 || !competitive(s.loss,s.used,s.round)) return;
            // A completed move array is never edited by search. Keep the
            // previous win when the same forecast covers it. Reactive enemy
            // branches may no longer have the required observation available.
            if(best!=null && !in.branching)
                displaced=new Route(best,bestLoss,bestUsed,bestRound,generated,expanded,false);
            bestLoss=s.loss; bestUsed=s.used; bestRound=s.round;
            best=copyMoves(depth);
            if(s.absorbed>0) best=withDrink(best,s.drinkRound);
        }
        private int[] copyMoves(int depth) {
            int count=depth;
            for(State p=origin;p.parent!=null;p=p.parent) count+=p.pathSize();
            int[] moves=new int[count];
            System.arraycopy(batchMoves!=null?batchMoves:actions,0,moves,count-=depth,depth);
            for(State p=origin;p.parent!=null;p=p.parent) {
                int n=p.pathSize();
                System.arraycopy(p.actions,0,moves,count-=n,n);
            }
            return moves;
        }
        // Three targets can yield hundreds of equivalent continuations per hand.
        // Retain a bounded, diverse set of whole-turn alternatives. Rank never
        // changes victory ordering. A discarded branch invalidates settlement.
        private boolean stepwise;
        // Only the extra whole-turn passes constrain when damage wakes a sleeper.
        private int wakeAt=-1;
        private int policy;
        private State[] pool=new State[128];
        private int poolSize;

        // The first-turn and refinement passes defer action search until
        // their seeds are complete. The scheduler can yield between layers.
        // Keep distinct first-turn trade-offs. An early draw or a few extra
        // block can remove all defence from the following hand. Give each
        // opening a small continuation budget before comparing the survivors.
        private boolean open;
        private boolean scalingGroup() {
            if(in.branching || in.statusToken!=0) return false;
            for(Card c:in.cards) if(c!=null && c.kind==INFLAME) return true;
            return false;
        }
        private void openings(State start) {
            if(stopped || lossCeiling()==0 && bestRound<3) return;
            open=true;
            layer=new State[48]; filled=0;
            origin=start;
            expanded++;
            visit(start,0);
            State[] first=layer;
            int count=filled;
            State[] pool=new State[count*4];
            int n=0;
            open=false;
            for(int i=0;i<count && !stopped;i++) {
                origin=first[i];
                layer=new State[4]; filled=0;
                expanded++;
                visit(origin,0);
                for(int k=0;k<filled;k++) pool[n++]=layer[k];
            }
            layer=null;
            if(n==0 || stopped) return;
            schedule(pool,n,64,0);
            schedule(pool,n,64,17);
        }
        private State guide;
        private State[] openingPath;
        private State nextOpening(int turn) {
            if(turn<=2) for(State state:openingPath) if(state.round==turn) return state;
            return null;
        }
        private void refine(State start) {
            if(best==null || bestRound<2 || stopped) return;
            State[] path=checkpoints(in,new Route(best,0,0,0,0,0,false));
            State[] current={start};
            int size=1;
            for(int i=1;i<path.length && !stopped;i++) {
                if(path[i].round==path[i-1].round) continue;
                if(path[i].round>2) break;
                guide=path[i];
                layer=new State[48]; filled=0;
                for(int j=0;j<size && !stopped;j++) {
                    origin=current[j];
                    expanded++;
                    visit(origin,0);
                }
                size=filled; current=layer;
                if(size==0 || guide.shuffle>0) break;
            }
            guide=null; layer=null;
            if(size<2 || stopped) return;
            for(int mode=0;mode<3 && !stopped;mode++)
                schedule(current,size,44,mode==0?0:mode==1?18:27);
        }

        private static final class ActionPass {
            State[] current;
            int size;
            final int width,variant;
            ActionPass(State[] seeds,int size,int width,int variant) {
                this.current=seeds; this.size=size; this.width=width; this.variant=variant;
            }
        }
        private void schedule(State root,int width,int variant) {
            schedule(new State[]{root},1,width,variant);
        }
        private void schedule(State[] seeds,int size,int width,int variant) {
            passes.add(new ActionPass(seeds,size,width,variant));
        }
        private final TopRanks ranks=new TopRanks();
        private State[] retained=new State[128];
        private int retainedCount;
        private void stageReport(String label) {
            in.report.accept(label+" proposals="+generated+" visits="+expanded+
                    " loss="+bestLoss+" used="+bestUsed+" round="+bestRound);
        }
        private boolean step(ActionPass pass) {
            stepwise=true;
            policy=pass.variant;
            poolSize=0;
            ranks.reset(pass.width);
            Arrays.fill(seen,0,STEP_BUCKETS,null);
            for(int i=0;i<pass.size && !stopped;i++) {
                origin=pass.current[i];
                if(!competitive(origin.loss,origin.used,origin.round)) continue;
                expanded++;
                visit(origin,0);
            }
            stepwise=false;
            int size=Math.min(pass.width,poolSize);
            if(size==0 || stopped) {
                // The winning sequence was copied by accept(). No state from
                // this pass is referenced by a later pass, only the seeds are.
                if(in.report!=null) stageReport("lane="+stage+" width="+pass.width+" policy="+policy);
                retainedCount=0;
                return true;
            }
            // Signed rank in the high word, insertion index in the low word:
            // primitive sort retains exactly the old stable tie ordering.
            Arrays.sort(ranks.keys,0,size);
            if(ranks.rejected) omit(0,0,0);
            if(retainedCount+size>retained.length)
                retained=Arrays.copyOf(retained,Math.max(retained.length*2,retainedCount+size));
            if(retainedCount==0) pass.current=new State[pass.width];
            for(int i=0;i<size;i++) {
                int index=(int)ranks.keys[i];
                State survivor=pool[index];
                pool[index]=retained[retainedCount];
                retained[retainedCount++]=survivor;
                pass.current[i]=survivor;
            }
            pass.size=size;
            return false;
        }

        private int soloRank(State s) {
            Frame f=s.intent;
            int damage=0,guard=0,potential=0;
            for(long cards=s.hand;cards!=0;cards>>>=4) {
                Card c=in.cards[(int)cards&15];
                if(c.cost<0 || c.cost>s.energy) continue;
                if(c.hit>0) damage+=Math.max(0,c.hit+s.strength);
                if(c.block>0) guard+=Math.max(0,c.block+s.dexterity);
                if(c.kind==POMMEL || c.kind==SHRUG || c.kind==DAGGER) potential+=5;
                if(c.kind==BLADES || c.kind==CLOAK) damage+=c.magic*Math.max(0,4+s.strength);
                if(c.kind==INFLAME || c.kind==DEFRAG) potential+=5*c.magic;
            }
            if(s.vulnerable>0) damage=damage*3/2;
            if(s.stance==WRATH) damage*=2;
            int incoming=f.attacks[0]==0?0:(f.attacks[0]+s.anger)*(s.weak>0?3:4)
                    *(f.vulnerable>0?3:2)*(s.stance==WRATH?2:1)/8;
            int exposed=Math.max(0,incoming-s.block);
            int injury=damage+s.poison>=s.hp+s.armor?0:Math.max(0,exposed-guard);
            int harm=(policy&3)==0?55:(policy&3)==1?105:(policy&3)==2?210:400;
            int power=policy<4?460:210;
            int score=(s.hp+s.armor-s.poison*2)*52+(s.loss+injury)*harm
                    +exposed*32-s.strength*power-s.dexterity*140-s.focus*170
                    -s.vulnerable*180-s.energy*170-damage*13-potential*17
                    +s.round*(policy<4?180:410)+s.anger*80;
            if(policy>=4) score+=((s.bucket()*37+s.hp*431)&255)-128;
            return score;
        }
        private static final int FOCUS=-4;

        private int stepRank(State s,int hash) {
            if(diverse) return soloRank(s);
            int active=0,incoming=0;
            Frame f=s.intent;
            if(hits!=null) {
                int hp=s.hp;
                int mask=(at(hp,0)>0?1:0)+(at(hp,1)>0?2:0)+(at(hp,2)>0?4:0);
                active=Integer.bitCount(mask);
                incoming=hits[s.round*8+mask];
            } else for(int i=0;i<in.enemies;i++) if(at(s.hp,i)>0) {
                active++; incoming+=f.attacks[i];
            }
            int cost=s.loss*2000+total(s.hp)*20+active*400-s.block*2-s.energy*40;
            if(policy==0) return cost;
            if(policy==FOCUS) {
                int nearest=total(s.hp);
                for(int i=0;i<in.enemies;i++) {
                    int hp=at(s.hp,i);
                    if(hp>0 && hp<nearest) nearest=hp;
                }
                // Use the same weight for damage taken and the next hit.
                // This only orders candidates, never compares final plans.
                return s.loss*220+resources.projection(s,220)+total(s.hp)*30+
                        nearest*20+active*400-s.block*2-s.energy*40;
            }
            if(policy==-3) return resources.pressure(s,65)+total(s.hp)*5+active*100-s.energy*12;
            int value=0,draws=0;
            if(policy>=12 || (policy&1)!=0) {
                for(long hand=s.hand;hand!=0;hand>>>=4) {
                    Card c=in.cards[(int)hand&15];
                    if(c.cost>s.energy) continue;
                    if(c.kind==SHRUG || c.kind==POMMEL) draws++;
                    value+=resource(c,active);
                }
            }
            int pressure=0;
            if(policy<12 && (policy&1)!=0) {
                int risk=Math.max(0,incoming-s.block);
                pressure=s.loss*1100+total(s.hp)*25+active*420+risk*35-s.energy*80-value*6;
                if(policy==1) return pressure;
            }
            int x=hash+s.hp*41+s.energy*11+s.block*137+policy*0x9e3779b9;
            x=(x^(x>>>16))*0x7feb352d;
            x=(x^(x>>>15))*0x846ca68b;
            int offset=((x^(x>>>16))&511)-256;
            if(policy<12) return ((policy&1)==0?cost:pressure)+offset;
            int riskWeight=(policy&1)==0?105:255;
            int shape=stage==6?resources.projection(s,riskWeight):resources.pressure(s,riskWeight);
            int rank=(riskWeight+45)*s.loss+shape-16*draws+8*active+total(s.hp);
            if((policy&2)!=0) rank+=total(s.hp)*3+active*62;
            if((policy&4)!=0) rank-=s.energy*13+value;
            return rank+offset/((policy&8)==0?5:3);
        }

        // visit and both end-turn paths have already checked competitive().
        private void offer(State s,int depth) {
            int hash=s.bucket();
            // Mix all three packed targets into the low bits. Keep the
            // separate ranking hash unchanged, including its tie order.
            int bucket=(hash ^ (s.hp*0x9e3779b9>>>24) ^ s.block*13 ^ s.energy*5) & (STEP_BUCKETS-1);
            for(State e=seen[bucket];e!=null;e=e.next) {
                if(e.hp==s.hp && e.block==s.block && e.energy==s.energy && e.armor==s.armor
                    && e.loss==s.loss && e.sameFuture(s)) return;
            }
            if(!ranks.prefer(stepRank(s,hash),poolSize)) return;
            if(poolSize==pool.length) pool=Arrays.copyOf(pool,pool.length*2);
            State item=pool[poolSize];
            if(item==null) pool[poolSize]=item=new State();
            poolSize++;
            item.copy(s);
            item.parent=origin;
            if(item.actions==null) item.actions=new int[1];
            item.actions[0]=actions[depth-1];
            item.next=seen[bucket]; seen[bucket]=item;
        }
        private State[] layer;
        private int filled;
        private State[] roundSeeds;
        private int roundCount;
        private int roundCursor;
        private boolean offensivePass() {
            return diverse && !in.branching && stage==1;
        }

        private boolean wakeRetry() {
            return diverse && in.branching && stage>=3;
        }
        private int layerWidth() {
            if(!diverse) return stage==6 || stage==4?32:18;
            if(!in.attrition || wakeRetry()) return 48;
            return offensivePass()?128:96;
        }
        private int similarLimit() {
            if(!diverse) return open?3:5;
            if(wakeRetry()) return 8;
            return offensivePass()?64:32;
        }

        private boolean roundLayer(long sliceEnd) {
            if(roundSeeds==null) { roundSeeds=new State[]{start}; roundCount=1; }
            if(layer==null) {
                layer=new State[layerWidth()];
                filled=0;
                roundCursor=0;
            }
            while(roundCursor<roundCount && !stopped) {
                if((roundCursor&7)==0 && System.nanoTime()>=sliceEnd) return false;
                origin=roundSeeds[roundCursor++];
                if(!competitive(origin.loss,origin.used,origin.round)) continue;
                expanded++;
                visit(origin,0);
            }
            roundSeeds=layer;
            roundCount=filled;
            layer=null;
            if(in.report!=null && roundCount==0)
                stageReport("lane=whole width="+roundSeeds.length+" wake="+wakeAt+" policy="+policy);
            return roundCount==0;
        }
        // All targets with the same number of survivors and added statuses
        // see the same ordered draw. Only share hand features, never a rank:
        // loss, individual HP and intent are evaluated for each target set.
        private void summarize(Deal deal,State s,int active,int status) {
            int block=0,damage=0,draws=0;
            for(long hand=s.hand;hand!=0;hand>>>=4) {
                Card c=in.cards[(int)hand&15];
                block+=c.block;
                damage+=c.hit*c.strikes()*(c.areaHit()?active:1);
                if(c.kind==POMMEL || c.kind==SHRUG) draws++;
            }
            // A turn's damage also depends on how early the discarded cards
            // come back. Value the next hand, including ordered portions of
            // the next shuffle that are already known at this decision.
            int future=0;
            if(s.draw>0 || s.discard>0) {
                int horizon=Math.min(in.handSize+(openingPath!=null?draws:0),s.draw);
                for(int i=0;i<horizon;i++) {
                    int p=s.draw-i-1;
                    future+=resource(in.cards[(int)((p<16?s.d0:p<32?s.d1:s.d2)>>>(p*4))&15],active);
                }
                if(horizon<in.handSize && s.shuffle<in.seeds.length) {
                    int count=s.discard+s.n+status;
                    if(count<=MAX_PILE) {
                        byte[] perm=order(s.shuffle,count);
                        for(int k=count-1;k>=Math.max(0,count-in.handSize+horizon);k--)
                            if(perm[k]<s.discard) future+=resource(in.cards[s.discarded(perm[k])],active);
                    }
                }
            }
            deal.shield=block; deal.attack=damage; deal.draws=draws; deal.future=future;
            deal.active=active; deal.status=status; deal.opening=openingPath!=null;
        }
        private int rank(State s,Deal deal) {
            int active=0,threat=0,exposed=0,status=0;
            Frame f=s.intent;
            for(int j=0;j<in.enemies;j++) if(at(s.hp,j)>0) {
                active++; status+=f.status[j];
                if(f.attacks[j]!=0) {
                    threat+=f.attacks[j];
                    exposed=Math.max(exposed,Math.max(0,12-at(s.hp,j)));
                }
            }
            if(deal.shield<0 || deal.active!=active || deal.status!=status || deal.opening!=(openingPath!=null))
                summarize(deal,s,active,status);
            int block=deal.shield,damage=deal.attack,draws=deal.draws,future=deal.future;
            int danger=Math.max(0,threat-block-exposed);
            if(openingPath!=null) {
                // With few useful cards after a reshuffle, combine this
                // hand's incoming damage with the next deal, including draws.
                return s.loss*320+resources.projection(s,220)+total(s.hp)*3-damage-10*draws
                        -12*future+((s.bucket()*37+s.hp*19)&63);
            }
            if(stage==6) {
                // Spread attacks before an area hit. Focusing everything on
                // one target can waste most of the damage in a later hand.
                // Energy and future draws are estimates used only for ranking.
                int area=0,impact=0;
                for(long cards=s.hand;cards!=0;cards>>>=4) {
                    Card c=in.cards[(int)cards&15];
                    if(c.areaHit()) area+=Math.max(0,c.hit+s.strength);
                    if(c.hit>0) impact+=Math.max(0,c.hit+s.strength);
                }
                if(s.stance==WRATH) area*=2;
                int left=0,shielded=0,max=0;
                for(int i=0;i<in.enemies;i++) {
                    int hp=at(s.hp,i);
                    left+=Math.max(0,hp-area);
                    max=Math.max(max,hp);
                    if(hp>0 && hp<=area) shielded+=f.attacks[i];
                }
                return s.loss*65+total(s.hp)*15+active*70+Math.max(0,danger-shielded)*6-damage*5-40*draws
                        -4*Math.min(block,threat)-s.strength*320-5*future-total(s.vulnerable)*18
                        -(s.stance==WRATH?300:s.stance==CALM?150:0) + ((s.bucket()*37)&63)
                        +left*13+max*18-impact*4;
            }
            if(stage==4) {
                // A second whole-turn pass balances future hand value with
                // enemy HP. Spending one fewer energy on block can eliminate
                // an attacker or leave the next draw unshifted.
                return s.loss*60+resources.pressure(s,60)+total(s.hp)*10+active*50+danger*6
                        -damage*4-32*draws-3*Math.min(block,threat)-s.strength*200-10*future
                        -total(s.vulnerable)*8;
            }
            return 122*s.loss+resources.pressure(s)+total(s.hp)+10*active+4*danger-damage-19*draws
                    -Math.min(block,threat)-4*total(s.vulnerable)+3*total(s.artifact)+3*s.used-3*future;
        }
        private int resource(Card c,int active) {
            return c.hit*c.strikes()*(c.areaHit()?active:1)+c.block+(c.kind==ANGER || c.kind==SHRUG?4:0)
                    +(openingPath!=null && c.cost==0?4:0);
        }
        private boolean guidedAway(int loss,int used,int hp,int vulnerable,int artifact) {
            if(loss>guide.loss || used>guide.used) return true;
            if(loss!=guide.loss) return false;
            if(openingPath!=null) return total(hp)>total(guide.hp);
            return hp!=guide.hp || vulnerable!=guide.vulnerable || artifact!=guide.artifact;
        }
        private void keep(State s,int depth,Deal deal) {
            if(wakeRetry() && lacksBudget(s)) return;
            if(guide!=null && guidedAway(s.loss,s.used,s.hp,s.vulnerable,s.artifact)) return;
            // Vary the ranking by pile order so equal-HP preparations do not
            // all choose the same reshuffle. Never use this hash for equality.
            int score=diverse && !in.attrition?DuelPolicy.rank(in,s,stage,s.bucket()):
                    diverse?soloRank(s)+(s.bucket()*(wakeRetry()?19:39)&511):rank(s,deal)+(guide!=null?s.loss*500:0);
            if(filled==layer.length && score>=layer[filled-1].rank) {
                omit(s.loss,s.used,s.round);
                return;
            }
            int similar=0,replace=-1;
            for(int i=0;i<filled;i++) {
                State e=layer[i];
                if(e.loss!=s.loss || e.used!=s.used) continue;
                if(openingPath!=null) {
                    // Diversify by deal, not by target, in this pass only.
                    // Different target HP means a distinct legal continuation.
                    if(!e.sameFuture(s)) continue;
                    if(e.hp==s.hp) return;
                    if(++similar>=3) { replace=i; break; }
                } else {
                    if(e.hp!=s.hp) continue;
                    if(e.sameFuture(s)) return;
                    if(guide==null && ++similar>=similarLimit()) { replace=i; break; }
                }
            }
            if(replace>=0 && layer[replace].rank<=score) {
                omit(s.loss,s.used,s.round);
                return;
            }
            if(replace<0) replace=filled<layer.length ? filled++ : filled-1;
            State item=layer[replace];
            if(item==null) item=new State();
            else omit(item.loss,item.used,item.round);
            item.copy(s);
            item.rank=score;
            item.parent=origin;
            if(item.actions==null || item.actions.length!=depth) item.actions=new int[depth];
            System.arraycopy(actions,0,item.actions,0,depth);
            while(replace>0 && layer[replace-1].rank>score) {
                layer[replace]=layer[replace-1];
                replace--;
            }
            layer[replace]=item;
        }
        TurnCatalog catalog;
        private TurnCatalog.Entry collecting;
        private int[] batchMoves;
        // earliest > round comes from the optimistic no-lethal bound.
        // Only audited, draw-free hands can be evaluated independently of
        // the piles. The full deal and incoming attack are still per-branch.
        private boolean batch() {
            if(origin.fixedDraw || origin.earliest<=origin.round || in.fire!=0 || origin.n>7 ||
                    origin.discard+2*origin.n+2>MAX_PILE || origin.block!=0 || origin.artifact!=0 ||
                    origin.intent.sleeping) return false;
            boolean independent=additive || duel!=null && duel.reusableShivHand(origin,MAX_DEPTH);
            if(!independent && (origin.armor!=0 || !stanceDuel &&
                    (!attritionSearch || origin.intent.enrage!=0))) return false;
            if(catalog==null) catalog=new TurnCatalog();
            TurnCatalog.Entry e=catalog.get(origin);
            if(e.count==0) {
                collecting=e;
                visit(origin,0);
                collecting=null;
            }
            Frame f=origin.intent;
            Frame next=origin.round+1<in.frames.length?in.frames[origin.round+1]:null;
            // DrawHorizon excludes retain, stance changes, reactive enemies,
            // orbs and poison. For a nonlethal batch with a known next frame
            // we can deal the common prefix once. Keep the generic path for
            // any wider pile, status insertion, or missing frame.
            boolean packed=attritionSearch && !in.utilityPotion() && origin.discard<=16 && f.status[0]==0 &&
                    origin.shuffle<in.seeds.length && next!=null;
            boolean shuffle=origin.draw<in.handSize;
            State prepared=stack[0];
            int attack=0;
            if(packed) {
                attack=f.attacks[0]>0?(f.attacks[0]+origin.anger)*(origin.weak>0?3:4)*(f.vulnerable>0?3:2)/8:0;
                prepared.copy(origin);
                prepared.round++;
                prepared.weak=tick(origin.weak);
                prepared.dexterity+=next.dexterity-f.dexterity;
                prepared.energy=in.recharge;
                frame(prepared,next);
                if(shuffle) catalog.start(origin);
                else {
                    prepared.hand=0;
                    prepared.n=0;
                    draw(prepared,in.handSize);
                }
            }
            for(int i=0;i<e.count && !stopped;i++) {
                if(!admit()) break;
                TurnCatalog.Change change=e.list[i];
                if(origin.hp-change.damage>origin.remainingHits) continue;
                int cards=origin.discard+change.appended;
                if(packed && cards>0 && cards<=16 && change.damage<origin.hp) {
                    int loss=origin.loss+Math.max(0,attack-change.block);
                    if(loss>=in.hp || !competitive(loss,origin.used,prepared.round)) continue;
                    prepared.loss=loss;
                    prepared.hp=origin.hp-change.damage;
                    prepared.vulnerable=tick(change.vulnerable);
                    prepared.strength=change.strength+next.strength-f.strength;
                    if(shuffle) {
                        if(!catalog.shuffled(origin,prepared,change,this,cards)) {
                            omit(loss,origin.used,prepared.round);
                            continue;
                        }
                    } else {
                        prepared.discard=cards;
                        prepared.x0=origin.x0|(change.suffix<<(4*origin.discard));
                    }
                    // queue copies every admitted label and never owns this scratch.
                    batchMoves=change.moves;
                    queue(prepared,batchMoves.length,null);
                    continue;
                }
                State s=stack[1];
                s.copy(origin);
                change.apply(s);
                batchMoves=change.moves;
                // The change already owns a scratch copy of the origin.
                finishTurn(s,batchMoves.length-1);
            }
            batchMoves=null;
            return true;
        }

        // Each ordered bucket holds a Pareto frontier for each exact key.
        // Growing only relinks table entries. Queued states and predecessor
        // chains retain their identities, even for superseded labels.
        private void growTable() {
            State[] enlarged=new State[seen.length*4];
            for(State head:seen) {
                while(head!=null) {
                    State next=head.next;
                    if(!head.stale) {
                        int slot=head.bucket(head.fixedDraw)&(enlarged.length-1);
                        head.next=enlarged[slot];
                        enlarged[slot]=head;
                    }
                    head=next;
                }
            }
            seen=enlarged;
        }

        private void queue(State s,int depth,Deal deal) {
            if(cycle!=null) { cycle.offer(s,depth); return; }
            if(stepwise) { offer(s,depth); return; }
            if(layer!=null) { keep(s,depth,deal); return; }
            // Strength was decided at the root. Block cannot advance a
            // lethal turn, but it can avert this round's incoming damage.
            int ceilingLoss=lossCeiling();
            int floor=duel==null || additiveBound!=null?resources.unavoidable(s,ceilingLoss):duel.floor(s,ceilingLoss);
            // Any strictly positive unavoidable injury requires a Block
            // Potion to attain the adjusted floor. Keep this lexicographic
            // lower bound separate from the bottle actually spent.
            int boundUsed=floor>0 && in.blockPotion>0 && potionPrice==0 && !in.cappedHeal()?1:s.used;
            if(floor>0 && in.blockPotion>0 && (!explicitBlock || s.used==0))
                floor-=Math.max(0,Math.min(in.blockPotion,floor)-s.absorbed);
            int loss=s.loss+Math.max(0,floor);
            int earliest=s.round+(floor<0?0:1);
            int hits=Integer.MAX_VALUE;
            if(floor>=0 && additiveBound!=null && loss<in.hp && competitive(loss,boundUsed,earliest))
                earliest=additiveBound.earliest(s,resources.tiePeak);
            if(floor>=0 && horizon!=null) {
                if(loss>=in.hp || !competitive(loss,s.used,earliest)) return;
                loss=horizon.lowerLoss(s,floor,resources.peakDamage);
                earliest=horizon.earliest;
            }
            if(loss>=in.hp) {
                // At this round start even optimistic defence cannot survive,
                // and there is no lethal play. End the round on this branch
                // to construct a terminal replay. No forecast of the next
                // hand is needed. A limit or a later win voids this witness.
                if(stanceDuel && !checking && best==null && (survival==null || s.round>survival.round ||
                        s.round==survival.round && s.hp<closest)) {
                    int[] path=copyMoves(depth);
                    path=Arrays.copyOf(path,path.length+1);
                    path[path.length-1]=END;
                    closest=s.hp;
                    survival=new Route(path,in.hp,0,s.round,generated,expanded,false);
                }
                return;
            }
            if(!competitive(loss,boundUsed,earliest)) return;
            boolean fixed=horizon!=null && (horizon.beforeShuffle(s,ceilingLoss,bestUsed,bestRound)
                    || horizon.fixedDraw(s,ceilingLoss));
            int bucket=s.bucket(fixed) & (seen.length-1);
            for(State e=seen[bucket];e!=null;e=e.next) {
                if(e.stale || e.fixedDraw!=fixed || !e.sameFuture(s,fixed)) continue;
                if(e.dominates(s)) return;
                if(s.dominates(e)) e.stale=true;
            }
            // Only forecast the last shuffle for a surviving label. A
            // duplicate is already covered. If we discard this label next,
            // the same damage ceiling rules out every state it dominates.
            if(horizon!=null && floor>=0 && !fixed) {
                int ceiling=ceilingLoss>=in.hp?in.hp:ceilingLoss+1;
                hits=horizon.finalDraw(s,floor,this,ceiling,resources);
                if(hits<s.hp-resources.peakDamage) return;
                earliest=Math.max(earliest,horizon.futureEarliest);
                loss=Math.max(loss,s.loss+floor+horizon.futureLoss);
                if(loss>=in.hp || !competitive(loss,s.used,earliest)) return;
            }
            State item=labels.take(batchMoves!=null?batchMoves:actions,depth);
            item.copy(s);
            item.fixedDraw=fixed;
            item.remainingHits=hits;
            if(additiveBound!=null) item.tiePeak=resources.tiePeak;
            item.floor=loss; item.earliest=earliest; item.boundUsed=boundUsed;
            item.rank=total(item.hp)-item.strength*3-total(item.poison)*2;
            item.parent=origin;
            item.next=seen[bucket]; seen[bucket]=item;
            frontier.add(item);
            if(++queued>labelLimit) stopped=true;
            if(queued==seen.length*2 && seen.length<65536) growTable();
            if(queued>=1000 && best==null) {
                int score=item.rank*2+item.armor+item.floor*3+item.anger*2-3*item.vulnerable;
                if(leader==null || score<leaderScore) {
                    leader=item;
                    leaderScore=score;
                }
            }
        }

        // Count only admitted candidates. Check the clock before every
        // 1024th expansion, including catalog changes and cycle transitions.
        boolean admit() {
            if(generated>=limit || ((generated+1)&1023)==0 && expired(System.nanoTime())) {
                stopped=true;
                return false;
            }
            generated++;
            return true;
        }

        private boolean lacksBudget(State s) {
            int ceiling=lossCeiling()-s.used*potionPrice;
            int allowance=ceiling-s.loss;
            if(!competitive(ceiling,s.used,s.round+1)) allowance--;
            return resources.lacksResources(s,allowance);
        }

        void visit(State s,int depth) {
            if(stopped || !competitive(s.loss,s.used,s.round)) return;
            if(s.hp==0) { accept(s,depth); return; }
            if(s.woke && s.round<wakeAt) return;
            if(!admit()) return;
            if(stepwise && depth>0) { offer(s,depth); return; }
            if(depth>=MAX_DEPTH) {
                omit(s.loss,s.used,s.round);
                return;
            }
            if(layer!=null && in.enemies>1 && best!=null && s.energy>0 && lacksBudget(s)) return;
            boolean boundHand=horizon!=null && (!diverse || attritionSearch);
            if(cycle==null && collecting==null && depth>0 && in.enemies==1 && s.energy>0 && (s.loss==bestLoss || boundHand || duel!=null && best!=null && !diverse)) {
                // On a tied HP budget even one unavoidable hit is too much.
                // A zero bound still rules out a tie on the current turn.
                int injury=duel==null?resources.unavoidable(s,lossCeiling()):duel.floor(s,lossCeiling());
                if(injury>=0) {
                    int boundUsed=injury>0 && in.blockPotion>0 && potionPrice==0 && !in.cappedHeal()?1:s.used;
                    if(in.blockPotion>0 && (!explicitBlock || s.used==0))
                        injury-=Math.max(0,Math.min(in.blockPotion,injury)-s.absorbed);
                    int lower=s.loss+injury;
                    int earliest=s.round+1;
                    if(boundHand) {
                        if(origin.remainingHits<s.hp-resources.peakDamage) return;
                        lower=horizon.lowerLoss(s,injury,resources.peakDamage);
                        earliest=horizon.earliest;
                    }
                    if(lower>=in.hp || !competitive(lower,boundUsed,earliest)) return;
                }
            }
            State child=stack[depth];
            if(s.energy==0 && in.enemies>1 && (in.fire==0 || s.used!=0) && zeroCard>=0) {
                // Test for a face in parallel over the four-bit tokens. A zero
                // result is exact, even if subtraction borrows across tokens.
                long v=s.hand^(zeroCard*0x1111111111111111L);
                if(zeroCard==0 || ((v-0x1111111111111111L)&~v&0x8888888888888888L)==0) {
                    endTurn(s,child,depth);
                    return;
                }
            }
            // A fire potion is an independent, targeted hit. It cannot be spent
            // twice. Try it before ordinary cards only when it is required.
            if(in.fire>0 && s.used==0) {
                for(int j=0;j<in.enemies;j++) if(at(s.hp,j)>0) {
                    child.copy(s);
                    in.kernelSteps++;
                    child.used=1;
                    hit(child,j,in.fire);
                    actions[depth]=code(FIRE,0,j,-1,0);
                    visit(child,depth+1);
                }
            }
            boolean ordered=horizon!=null && horizon.ordered && origin.fixedDraw && in.fire==0;
            int lower=ordered && depth>0?horizon.order(token(actions[depth-1])):0;
            int prev=0,usedFaces=0;
            int previous=depth==0?0:actions[depth-1];
            for(int i=0;i<s.n && !stopped;i++) {
                int id=(int)(s.hand>>>(4*i))&15;
                if(id==prev) continue; // only adjacent equal cards have identical residual order
                prev=id;
                Card c=in.cards[id];
                if(c.cost>s.energy || c.cost<0 || c.kind==ETHEREAL || c.kind==INERT) continue;
                // Keep both first choices for separated copies. If both are
                // played consecutively, taking the left copy first reaches
                // the exact same residual hand, draws and ordered discard.
                // New cards append on the right. Targets and effects stay
                // in action order. A second removal would invalidate indices.
                if(token(previous)==id && i<index(previous) && c.kind!=SURVIVOR && c.kind!=DAGGER)
                    continue;
                if(cycle!=null && s.shuffle>0) {
                    // With all remaining hands fixed, additive actions
                    // commute. Put the sole discard skill last so any card
                    // that must still be played remains available.
                    if((usedFaces&(1<<id))!=0 || depth>0 &&
                            (in.cards[token(actions[depth-1])].kind==SURVIVOR ||
                            c.kind!=SURVIVOR && id<token(actions[depth-1]))) continue;
                    usedFaces|=1<<id;
                }
                if(ordered) {
                    if((usedFaces & (1<<id))!=0 || horizon.order(id)<lower) continue;
                    usedFaces|=1<<id;
                }
                if(c.kind==SHIV && depth>0 && in.enemies==1 && in.curl==0 && !in.branching) {
                    // These plays do not draw, add to the hand, change damage
                    // or exhaust another card. A free Shiv can go first with
                    // the same residual hand, discard pile and HP. On a kill
                    // the other play is no longer needed.
                    int prior=token(actions[depth-1]);
                    if(prior!=0) {
                        int k=in.cards[prior].kind;
                        if(k==STRIKE || k==DEFEND || k==NEUTRALIZE || k==WAVE || k==ANGER) continue;
                    }
                }
                if(c.kind==SCRY) {
                    // Scry before damage, including the "discard nothing"
                    // answer. Two cards can enter discard in either order.
                    int choices=scryChoices(s,c);
                    for(int j=0;j<in.enemies;j++) if(at(s.hp,j)>0)
                        for(int k=-1;k<choices;k++) play(s,child,depth,c,i,id,j,k,0);
                } else if(c.kind==DAGGER) {
                    // A pre-existing choice has its old hand index. The drawn
                    // card uses n (one beyond the original hand).
                    int extra=nextCard(s);
                    int count=s.n+(extra==0?0:1);
                    for(int j=0;j<in.enemies;j++) if(at(s.hp,j)>0) {
                        if(count<=2) {
                            int other=count==1?-1:1-i;
                            int face=other<0?0:other==s.n?extra:s.hand(other);
                            play(s,child,depth,c,i,id,j,other,face);
                        } else {
                            int last=0;
                            for(int k=0;k<count;k++) {
                                if(k==i) continue;
                                int f=k==s.n?extra:s.hand(k);
                                if(f==last) continue;
                                last=f;
                                play(s,child,depth,c,i,id,j,k,f);
                            }
                        }
                    }
                } else if(c.kind==SURVIVOR && s.n>1) {
                    int last=0;
                    for(int k=0;k<s.n;k++) {
                        if(k==i) continue;
                        int f=(int)(s.hand>>>(k*4))&15;
                        if(f==last) continue;
                        last=f;
                        play(s,child,depth,c,i,id,-1,k,f);
                        if(cycle!=null && s.shuffle>0) break;
                    }
                } else if(c.aimed) {
                    int first=firstTarget(in,actions,depth,c);
                    if(in.enemies>1 && (c.kind==STRIKE || c.kind==WAVE || c.kind==ANGER || c.kind==BASH))
                        targetChoices(s,child,depth,c,i,id,first);
                    else for(int j=first;j<in.enemies;j++) if(at(s.hp,j)>0)
                        play(s,child,depth,c,i,id,j,-1,0);
                } else play(s,child,depth,c,i,id,-1,-1,0);
            }
            if(!stopped && (stepwise || ordered || cycle!=null || layer!=null || depth+1>=MAX_DEPTH ||
                    in.utilityPotion() || !DrawHorizon.canImprovePass(in,s)))
                endTurn(s,child,depth);
        }
        static int firstTarget(Input in,int[] actions,int depth,Card c) {
            // Target choices for successive equal basic hits commute.
            // Keep the physical card order, including all discard and
            // draw effects. Passive block cards do not break the run.
            if(in.enemies>1 && depth>0 && (c.kind==STRIKE || c.kind==ANGER || c.kind==WAVE)) {
                for(int k=depth-1;k>=0;k--) {
                    int face=token(actions[k]);
                    if(face==0) break;
                    Card last=in.cards[face];
                    if((last.kind==DEFEND || last.kind==SHRUG) && last.hit==0) continue;
                    if(last.aimed && last.hit==c.hit &&
                            (last.kind==STRIKE || last.kind==ANGER || last.kind==WAVE))
                        return target(actions[k]);
                    break;
                }
            }
            return 0;
        }

        // Target-independent work for a physical attack is identical on every
        // live opponent. Keep order, discard and payment once, then restore all
        // mutable combat effects before trying each target. Only descendants
        // use deeper stack frames and any retained candidate owns a copy.
        private void targetChoices(State from,State s,int depth,Card c,int index,int id,int first) {
            if(from.discard>MAX_PILE-(c.kind==ANGER?2:1)) {
                omit(from.loss,from.used,from.round);
                return;
            }
            pay(from,s,c,index);
            if(c.kind==ANGER) s.drop(id);
            s.drop(id);
            int units=attackUnits(s,c);
            for(int j=first;j<in.enemies && !stopped;j++) {
                if(at(from.hp,j)==0) continue;
                s.hp=from.hp; s.armor=from.armor; s.curl=from.curl; s.woke=from.woke;
                if(c.hit>0) attack(s,j,units*(at(from.vulnerable,j)>0?3:2)/8);
                if(c.kind==BASH) {
                    s.vulnerable=from.vulnerable; s.artifact=from.artifact;
                    if(!debuff(s,j,BASH,c.magic)) { omit(s.loss,s.used,s.round); continue; }
                }
                actions[depth]=code(index,id,j,-1,0);
                visit(s,depth+1);
            }
        }
        void play(State from,State s,int depth,Card c,int index,int id,int enemy,int choice,int chosen) {
            if(!playCard(from,s,c,index,id,enemy,choice)) {
                omit(s.loss,s.used,s.round);
                return;
            }
            actions[depth]=code(index,id,enemy,choice,chosen);
            if(!checking) visit(s,depth+1);
        }
        // For a non-reactive group, check the cost of passing before copying
        // piles. There are no end-of-turn kills in this case. The post-deal
        // piles come straight from the same per-search cache as finishTurn.
        private void groupEnd(State from,int depth) {
            Frame f=from.intent;
            int hp=from.hp;
            int key=from.round*8+(at(hp,0)>0?1:0)+(at(hp,1)>0?2:0)+(at(hp,2)>0?4:0);
            int incoming=hits[key], status=statuses[key];
            int loss=from.loss+Math.max(0,incoming-from.block),round=from.round+1;
            if(loss>=in.hp || !competitive(loss,from.used,round)) return;
            if(!in.ensure(round)) {
                omit(loss,from.used,round);
                return;
            }
            if(guide!=null && !stepwise && from.shuffle<in.seeds.length
                    && guidedAway(loss,from.used,hp,tick(from.vulnerable),from.artifact)) return;
            Deal deal=afterDraw(from,status);
            if(deal==null) { omit(loss,from.used,round); return; }
            Frame next=in.frames[round];
            // A deal caches its piles only. The remaining fields are scratch:
            // offer and keep both copy their survivors before the next draw.
            State s=deal.after;
            recharge(from,s);
            s.loss=loss; s.round=round;
            s.hp=hp; s.vulnerable=tick(from.vulnerable); s.weak=s.poison=0;
            s.artifact=from.artifact; s.strength=from.strength+next.strength-f.strength;
            s.stance=from.stance; s.orbs=0; s.focus=from.focus; s.anger=0; s.used=from.used;
            s.random=from.random; s.aiRolls=from.aiRolls+Integer.bitCount(key&7);
            s.dexterity=from.dexterity+next.dexterity-f.dexterity; s.curl=from.curl;
            frame(s,next);
            actions[depth]=END;
            if(stepwise) offer(s,depth+1);
            else keep(s,depth+1,deal);
        }

        void endTurn(State from,State s,int depth) {
            if(hits!=null && (stepwise || layer!=null) && !diverse && !checking
                    && (from.weak|from.poison|from.anger|from.orbs)==0 && from.stance!=WRATH
                    && from.intent.vulnerable<=0) {
                groupEnd(from,depth);
                return;
            }
            s.copy(from);
            finishTurn(s,depth);
        }
        private void finishTurn(State s,int depth) {
            Frame f=s.intent;
            // The last pass also allows the enemy to wake naturally.
            if(wakeAt>=0 && wakeAt<2 && f.sleeping && !s.woke && s.round==wakeAt) return;
            actions[depth]=END;
            if(cycle!=null) {
                if(cycle.collecting) {
                    discardHand(s);
                    cycle.record(s,depth+1);
                    return;
                }
            }
            if(collecting!=null) {
                discardHand(s);
                collecting.record(origin,s,actions,depth+1);
                return;
            }
            int before=s.loss;
            int status=resolveEnemies(s);
            if(s.hp==0) { accept(s,depth+1); return; }
            int damage=s.loss-before;
            if(in.blockPotion>0 && !explicitBlock && !checking && damage>s.absorbed) {
                // For fixed actions, net loss = sum(d) - min(B,max(d)).
                // Nonnegative injuries make each prefix a valid survival
                // bound, even when the best drink moves to a later turn.
                int save=Math.min(damage,in.blockPotion);
                if(save>s.absorbed) {
                    s.loss-=save-s.absorbed;
                    s.absorbed=save;
                    s.drinkRound=s.round;
                    s.used=1;
                }
            }
            if(s.loss>=in.hp && (diverse && attritionSearch || !diverse && stanceDuel && !checking)
                    && in.fire==0 && best==null &&
                    (survival==null || s.round>survival.round || s.round==survival.round && s.hp<closest)) {
                closest=s.hp;
                survival=new Route(copyMoves(depth+1),in.hp,0,s.round,generated,expanded,false);
            }
            s.round++;
            if(s.loss>=in.hp || !competitive(s.loss,s.used,s.round)) return;
            if(cycle!=null && s.shuffle>0 && s.draw<in.handSize) {
                cycle.boundary(s);
                return;
            }
            if(s.round>=in.frames.length) {
                omit(s.loss,s.used,s.round);
                return;
            }
            Frame next=following(s);
            if(next==null) { omit(s.loss,s.used,s.round); return; }
            Deal deal=null;
            if(in.enemies>1 && !checking) {
                deal=afterDraw(s,status);
                if(deal==null) { omit(s.loss,s.used,s.round); return; }
                s.copyPiles(deal.after);
            } else if(!redeal(s,status)) { omit(s.loss,s.used,s.round); return; }
            beginTurn(s,next);
            if(!checking) queue(s,depth+1,deal);
        }
    }
}
