package sts1solver.fast.vanilla;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import sts1solver.fast.CombatRng;
import sts1solver.fast.TurnPlanner;
import sts1solver.fast.VictoryOrder;

/**
 * Resumable search for the full rule set. Action depth and turn depth
 * have separate frontiers. An end-turn action competes with all other
 * ends of this turn, not with a player who still has energy and cards.
 * The planner can be stepped without a running game or a replay callback.
 */
public final class BattlePlanner {
    private static final int[] WIDTH={10,32,96,224,448,896,1536,2304};
    private static final int[] TURNS={10,16,23,32,48,72,100,128};
    private static final int[] LENGTH={12,18,26,40,64,96,128,192};
    private static final int[] ANSWERS={12,32,80,180,480,1440,5040,40320};
    private static final int GOLD_LIMIT=150000;
    private static final int TACTICAL_WORK_PER_SLOT=800;
    static final int REUSE_CANDIDATES=131072;
    private static final int REUSE_LIMIT=512;
    private static final boolean REUSE=Boolean.parseBoolean(System.getProperty("sts1solver.reuse","true"));
    // Common unranked actions are immutable and can be shared across
    // every branch. Only explicit choices need a separate rank vector.
    private static final Move[][] PLAYS=new Move[10][7],DRINKS=new Move[6][7];
    private static final Move SELECT=Move.select();
    static {
        for(Move[][] cache:new Move[][][]{PLAYS,DRINKS})
            for(int i=0;i<cache.length;i++) for(int j=0;j<cache[i].length;j++)
                cache[i][j]=cache==PLAYS?Move.play(i,j-1):Move.drink(i,j-1);
    }
    private static Move action(Move[][] cache,int slot,int target) {
        if(slot<cache.length && target+1<cache[slot].length) return cache[slot][target+1];
        return cache==PLAYS?Move.play(slot,target):Move.drink(slot,target);
    }
    static final class Path {
        final Path prior;
        final Move move;
        final int length;
        Path(Path parent,Move selected) {
            prior=parent; move=selected;
            length=parent==null?1:parent.length+1;
        }
    }
    public static final class Result {
        // hp/loss describe the replayed combat action. victoryLoss includes room healing.
        public final int hp,turns,price,used,loss,victoryLoss,turn,goldDelta,growthHp,curses;
        final int smartSlots;
        public final List<String> gains;
        private final int maxHp,repair,upgrades,dagger,genetic,bottles;
        public final VictoryOrder order;
        public final List<Move> moves;
        Result(State root,State state,Path path,int goldDelta,VictoryOrder order) {
            curses=state.addedCurses(root);
            growthHp=GrowthPolicy.credit(root,state);
            this.goldDelta=goldDelta; this.order=order;
            hp=state.player.hp; loss=root.player.hp-hp; turn=state.turn;
            victoryLoss=root.player.hp-ItemRules.victoryHp(state);
            maxHp=state.player.maxHp; repair=state.player.power("Repair");
            upgrades=state.vars.get("master.upgrades");
            dagger=state.vars.get("master.dagger");
            genetic=state.vars.get("master.genetic");
            bottles=occupied(state);
            turns=turn-root.turn; price=state.potionPrice; used=state.consumed;
            Move[] route=new Move[path.length];
            int drinks=0;
            for(Path link=path;link!=null;link=link.prior) {
                Move move=route[link.length-1]=link.move;
                if(move.kind==Move.DRINK && root.policy[move.slot]==0 && root.price[move.slot]>0)
                    drinks|=1<<move.slot;
            }
            smartSlots=drinks;
            moves=Collections.unmodifiableList(Arrays.asList(route));
            gains=GrowthPolicy.gains(root,state,moves);
        }
        private static int occupied(State state) {
            int n=0;
            for(String bottle:state.potions) if(bottle!=null) n++;
            return n;
        }
        private static int compareRetained(int maxHp,int upgrades,int dagger,int genetic,int bottles,Result old) {
            if(maxHp!=old.maxHp) return Integer.compare(maxHp,old.maxHp);
            if(upgrades!=old.upgrades) return Integer.compare(upgrades,old.upgrades);
            if(dagger!=old.dagger) return Integer.compare(dagger,old.dagger);
            if(genetic!=old.genetic) return Integer.compare(genetic,old.genetic);
            return Integer.compare(bottles,old.bottles);
        }
        /** Positive when permanent rewards break an otherwise exact tie. */
        public int compareRetained(Result old) {
            return compareRetained(maxHp,upgrades,dagger,genetic,bottles,old);
        }
        // Compare already reached leaves before allocating a path. A permanent gain
        // can still break a tie when its configured HP allowance is zero.
        boolean beatenBy(State end,int loss,int gold,int growth,int addedCurses,boolean refine) {
            int comparison=order.compare(loss,end.potionPrice,end.consumed,gold,end.turn,growth,addedCurses,
                    victoryLoss,price,used,goldDelta,turn,growthHp,curses);
            if(comparison==0)
                return compareRetained(end.player.maxHp,end.vars.get("master.upgrades"),end.vars.get("master.dagger"),
                        end.vars.get("master.genetic"),occupied(end),this)>0;
            if(refine && growth==growthHp && addedCurses==curses)
                return order.improvesWin(loss,end.potionPrice,end.consumed,gold,victoryLoss,price,used,goldDelta);
            return comparison<0;
        }
        public TurnPlanner.Estimate estimate() {
            return new TurnPlanner.Estimate(loss,used,turns,goldDelta,order,maxHp,repair,growthHp,price,curses,gains);
        }
    }

    // A prefix belongs to one immutable combat root. Children are indexed by
    // the legal move's position, with the move itself checked on every hit.
    // An action with a choice never gets a child, even for its first answer.
    private static final class Prefix {
        final Move move;
        final State after;
        final int steps;
        Prefix[] children;
        Prefix(Move move,State after,int steps) {
            this.move=move; this.after=after; this.steps=steps;
        }
        Prefix find(int action,Move base) {
            if(children==null || action>=children.length) return null;
            Prefix p=children[action];
            if(p==null) return null;
            Move m=p.move;
            return m.kind==base.kind && m.slot==base.slot && m.target==base.target?p:null;
        }
        void add(int action,int count,Prefix child) {
            // An early SAVE beam can omit the trailing potion actions.
            if(children==null) children=new Prefix[count];
            else if(children.length<count) children=Arrays.copyOf(children,count);
            children[action]=child;
        }
    }
    // The contribution of ongoing powers is common to every ranking.
    // Current block (Barricade) and the setup horizon stay outside the table.
    private static int growth(Unit p) {
        return 6*p.power("Strength")+5*p.power("Dexterity")+7*p.power("Focus")+
                7*p.power("Demon Form")+6*p.power("Noxious Fumes")+4*p.power("After Image")+
                10*p.power("Echo Form")+7*p.power("Buffer")+3*p.power("Ritual")+
                5*p.power("IntangiblePlayer")+3*p.power("Next Turn Block")+
                3*p.power("Energized")+3*p.power("EnergizedBlue");
    }
    private static final class PowerScore {
        static final PowerScore EMPTY=new PowerScore();
        final Numbers powers=new Numbers();
        int growth,block,debt;
        boolean barricade,intangible,repair;
        void set(Unit p) {
            powers.copyFrom(p.powers);
            growth=growth(p);
            block=passiveBlock(p);
            debt=debt(p);
            barricade=p.has("Barricade");
            intangible=p.has("IntangiblePlayer");
            repair=p.has("Repair");
        }
    }
    private static int passiveBlock(Unit p) { return p.power("Metallicize")+p.power("Plated Armor"); }
    private static int debt(Unit p) { return (p.power("Vulnerable")+p.power("Frail")+p.power("Weakened"))*3; }
    private static final class PowerTable {
        private final PowerScore[] table=new PowerScore[256];
        private PowerScore prior;
        int hits;
        PowerScore get(Unit p) {
            Numbers powers=p.powers;
            PowerScore score=prior;
            if(score==null || !score.powers.same(powers)) {
                int index=powers.hash(0)&(table.length-1);
                score=table[index];
                if(score==null || !score.powers.same(powers)) {
                    if(score==null) table[index]=score=new PowerScore();
                    score.set(p);
                    return prior=score;
                }
                prior=score;
            }
            hits++;
            return score;
        }
    }
    private static final class Node {
        final State state=new State();
        final Combat legality=new Combat(state);
        Path path;
        Prefix prefix;
        long score,group;
        int hash,slot;
        Node link;
    }
    // A repeated suffix is only an ordering hint. Keep the original beam
    // parked and try one legal play per tick on a private continuation.
    private static final class Cycle {
        private static final int MAX_PERIOD=10, MAX_PLAYS=1024;
        final Node cursor=new Node();
        final int start,period;
        final Move[] pattern;
        final InfiniteSearch.Result confirmed;
        // Compare energy at the same place in the sequence and at the
        // same point in Sundial's refund cycle. Never borrow the refund.
        final int[] energyAtPhase={-1,-1,-1};
        int plays,remaining,lastDamage,lastGain,guard,reserve,attack,threat;
        boolean charged;
        Move next;

        static int period(State s,int depth) {
            Pile h=s.playedThisTurn;
            if(h.n<2) return 0;
            // A B A with the same physical B back in hand is enough to
            // try B A. A single-card cycle still needs two actual plays.
            int limit=Math.min(MAX_PERIOD,(Math.min(h.n,depth)+1)/2);
            for(int n=1;n<=limit;n++) {
                int matched=0,needed=Math.max(1,n-1);
                while(matched<needed && h.a[h.n-1-matched]==h.a[h.n-1-matched-n]) matched++;
                if(matched==needed && s.hand.contains(h.a[h.n-n])) return n;
            }
            return 0;
        }
        Cycle(Node from,int period) {
            confirmed=null;
            this.period=period;
            cursor.state.copyFrom(from.state);
            cursor.path=from.path;
            start=from.state.playedThisTurn.n-period;
            pattern=new Move[period];
            Path p=from.path;
            for(int i=period-1;i>=0;i--,p=p.prior) {
                if(p.move.kind!=Move.PLAY) return;
                pattern[i]=p.move;
            }
            begin(from.state);
        }
        Cycle(Path prefix,InfiniteSearch.Result loop) {
            confirmed=loop;
            period=loop.loop.size();
            start=0;
            pattern=null;
            cursor.state.copyFrom(loop.after);
            cursor.path=prefix;
            begin(loop.after);
        }
        private void begin(State s) {
            remaining=health(s);
            energyAtPhase[phase(s)]=reserve=s.energy;
            guard=s.player.block;
            attack=attackInHand(s);
            for(Unit u:s.enemies) threat+=incoming(cursor.legality,u);
            if(remaining>0) next=suggest(cursor.legality);
            else if(confirmed!=null) next=Move.END_TURN;
        }
        private static int phase(State s) {
            return s.relic("Sundial")?Math.floorMod(s.counter("Sundial"),3):0;
        }
        // A growing attack can be held outside the rotation. Its printed
        // damage is an ordering hint only. Play it through normal search.
        private static int attackInHand(State s) {
            int best=0;
            for(int i=0;i<s.hand.n;i++) {
                Face f=s.card(s.hand.a[i]);
                if(f.type!=Face.ATTACK || !f.free && f.turnCost>s.energy) continue;
                int damage=f.damage+s.player.power("Strength");
                if(f.turnCost==-1) damage*=s.energy;
                best=Math.max(best,damage);
            }
            return best;
        }
        private static int health(State s) {
            int left=0;
            for(Unit u:s.enemies) if(u.alive() && !(u.has("Invincible") && u.power("Invincible")==0))
                left+=u.hp+u.block;
            return left;
        }
        private Move suggest(Combat legality) {
            State s=legality.s;
            int i=plays%period;
            Move prior=confirmed==null?pattern[i]:confirmed.play(s,i);
            if(prior==null) return null;
            int slot=confirmed==null?s.hand.indexOf(s.playedThisTurn.a[start+i]):prior.slot;
            if(slot<0 || s.opening!=null) return null;
            // Automatic plays can shift the action history. Targets and
            // picker answers are suggestions too, never assumed valid.
            int target=prior.target;
            if(!legality.canPlay(slot,target)) {
                if(!s.card(s.hand.a[slot]).aimed()) return null;
                target=0;
                while(target<s.enemies.length && !legality.canPlay(slot,target)) target++;
                if(target==s.enemies.length) return null;
            }
            Move move=action(PLAYS,slot,target);
            return prior.ranks.length==0?move:move.with(prior.ranks);
        }
        // Return a charged position to the beam, with all its real
        // decisions, so the next play need not be part of the loop.
        boolean handoff(Combat combat) {
            State s=combat.s;
            plays++;
            if(s.opening!=null) { next=null; return false; }
            int left=health(s);
            if(left<remaining) { remaining=left; lastDamage=plays; }
            // Damage may be delayed (Panache), or entirely separate from
            // the loop. Keep finite attacks even if they spend energy.
            boolean dealing=plays-lastDamage<Math.max(5,period);
            boolean more=left>0 && plays<MAX_PLAYS;
            if(plays%period==0) {
                int phase=phase(s),prior=energyAtPhase[phase];
                energyAtPhase[phase]=s.energy;
                if(prior>=0 && s.energy>=prior) {
                    int hit=attackInHand(s);
                    // Cap spare energy at a hand's worth of one-cost
                    // plays. An X-cost finisher can keep growing beyond it.
                    if(hit>attack || s.energy>reserve && reserve<10) {
                        lastGain=plays;
                        charged=true;
                    } else if(s.player.block>guard && guard<threat) lastGain=plays;
                    attack=Math.max(attack,hit);
                    reserve=Math.max(reserve,s.energy);
                    guard=Math.max(guard,s.player.block);
                    if(!dealing && (attack>=left || plays-lastGain>=3*period)) more=false;
                } else if(!dealing && prior>=0) more=false;
            }
            Move follow=more?suggest(combat):null;
            if(follow==null && (confirmed!=null || charged && lastGain>lastDamage)) return true;
            next=follow==null?Move.END_TURN:follow;
            return false;
        }
    }
    // Offline only. The observer never chooses a move or supplies a state.
    enum Admission { ACCEPTED, DUPLICATE, SCORE, GROUP, DRAW_ORDER, WIN, PRICE, INCUMBENT }
    interface Trace {
        void begin(int beam,String stage,String mode,int width,int depth,State anchor);
        void candidate(int beam,State parent,Move move,int[] ranks,State child,Admission admission);
        void layer(int beam,boolean endTurn,boolean limited,java.util.function.Predicate<State> retained);
        void checkpoint(String event,int beam,int localLeft,int candidatesLeft,long millisLeft);
    }
    private Trace trace;
    private int traceLimit;
    private long traceDeadline;
    void observe(Trace observer) {
        if(generated!=0 || trace!=null) throw new IllegalStateException("Observe a fresh planner");
        trace=observer;
        regular.observe(root);
    }
    private void record(String event,Beam beam,int localLeft) {
        if(trace!=null) trace.checkpoint(event,beam==null?0:beam.beamId,localLeft,
                traceLimit<0?-1:traceLimit-generated,
                traceDeadline==Long.MAX_VALUE?-1:Math.max(0,traceDeadline-System.nanoTime())/1000000);
    }
    private void cutoff(String reason) {
        Beam active=extension!=null?extension.branch:trial!=null?trial:regular;
        record(reason,active,extension instanceof Refinement?((Refinement)extension).remaining():-1);
    }

    /** Bounded minimum heap. Hash buckets only filter candidates. We
     * compare all rule data, physical order and stream words on a hit. */
    private static final class Frontier {
        final Node[] heap,buckets;
        int size;
        boolean truncated;
        final RouteDiversity diversity;
        final Mode mode;
        Frontier(int width,Mode mode) {
            this.mode=mode;
            diversity=mode==Mode.RESCUE || mode==Mode.GOLD || mode==Mode.PROTECT || mode==Mode.FOCUS_FIRE ||
                    mode==Mode.GROWTH || mode==Mode.BURST || mode==Mode.ENCOUNTER || mode.opening()?new RouteDiversity(width):null;
            heap=new Node[width];
            buckets=new Node[Integer.highestOneBit(width)*4];
        }
        void clear() {
            Arrays.fill(buckets,null);
            if(diversity!=null) diversity.clear();
            for(int i=0;i<size;i++) {
                heap[i].link=null;
                heap[i].path=null;
                heap[i].prefix=null;
            }
            size=0;
        }
        private void unlink(Node old) {
            int bucket=old.hash&(buckets.length-1);
            Node next=buckets[bucket];
            if(next==old) buckets[bucket]=old.link;
            else {
                while(next.link!=old) next=next.link;
                next.link=old.link;
            }
        }
        private void place(int pos,Node node) {
            heap[pos]=node;
            node.slot=pos;
        }
        boolean contains(State s) {
            for(int i=0;i<size;i++) if(heap[i].state.same(s)) return true;
            return false;
        }
        Admission offer(State s,Path parent,Move move,int[] ranks,long score,Prefix prefix) {
            boolean full=size==heap.length;
            int hash=0;
            boolean scatter=mode==Mode.SAVE || mode==Mode.SYNERGY || mode==Mode.WARP;
            if(scatter) {
                hash=s.tacticalHash();
                score=RouteDiversity.scatter(score,hash);
            }
            if(full && heap[0].score>=score) { truncated=true; return Admission.SCORE; }
            long group=mode==Mode.BURST || mode==Mode.ENCOUNTER || mode.opening()?RouteDiversity.group(s,score):score;
            if(diversity!=null && diversity.crowded(group)) { truncated=true; return Admission.GROUP; }
            if(mode==Mode.DRAW_ORDER) {
                group=DrawOrder.group(s);
                hash=Long.hashCode(group);
            } else if(!scatter) hash=s.hash();
            int bucket=hash&(buckets.length-1);
            Node replace=null;
            for(Node old=buckets[bucket];old!=null;old=old.link) {
                if(old.hash==hash && old.state.same(s)) return Admission.DUPLICATE;
                // One representative per order. A later, stronger line can
                // improve it even when the frontier isn't full yet.
                if(mode==Mode.DRAW_ORDER && old.group==group) {
                    truncated=true;
                    if(old.score>=score) return Admission.DRAW_ORDER;
                    replace=old;
                    break;
                }
            }
            Node item;
            int pos;
            if(full || replace!=null) {
                truncated=true;
                item=replace==null?heap[0]:replace;
                unlink(item);
                if(diversity!=null) diversity.remove(item.group);
                // Both replacements strictly increase the old score.
                pos=item.slot;
                for(int left=pos*2+1;left<size;left=pos*2+1) {
                    int right=left+1;
                    if(right<size && heap[right].score<heap[left].score) left=right;
                    if(heap[left].score>=score) break;
                    place(pos,heap[left]);
                    pos=left;
                }
            } else {
                pos=size++;
                item=heap[pos];
                if(item==null) item=new Node();
                while(pos!=0) {
                    int up=(pos-1)>>>1;
                    if(heap[up].score<=score) break;
                    place(pos,heap[up]);
                    pos=up;
                }
            }
            place(pos,item);
            item.link=buckets[bucket]; buckets[bucket]=item;
            item.hash=hash;
            item.state.copyFrom(s);
            item.prefix=prefix;
            item.score=score; item.group=group;
            if(diversity!=null) diversity.add(group);
            // The selection cursor is owned by the planner. Freeze its
            // current digits only when this state enters the beam.
            item.path=move==null?parent:new Path(parent,ranks==null?move:move.with(ranks));
            return Admission.ACCEPTED;
        }
    }
    private final State root,scratch=new State();
    final LoopTrial loops=new LoopTrial();
    private final LoopDistance loopDistance;
    private final int openingHeal;
    private final boolean canGrow,longFight;
    private final boolean canEarn,thieves,canCollect;
    private final VictoryOrder order;
    private final int roomGold,alreadyRecovered;
    private enum Mode { NORMAL, SETUP, RESCUE, GOLD, SHORTEN, PROTECT, GROWTH, SAVE, BURST, FOCUS_FIRE,
        ENCOUNTER, SYNERGY, DRAW_ORDER, NEXT_HAND, FLEXIBLE, WARP, FINALE, CYCLE;
        boolean opening() { return this==NEXT_HAND || this==FLEXIBLE || this==WARP || this==CYCLE; }
    }
    private static final Mode[] EXPLORE={Mode.GROWTH,Mode.SAVE,Mode.PROTECT,Mode.BURST};
    private final int sustained,preferred;
    private boolean savedEarly,focusedEarly;
    private int potionWork;
    private final EncounterStrategy encounter;
    private int tacticalPasses,orderWork;
    private boolean orderExplored;
    private boolean rescued,goldExplored,primaryWin,finished,requested;
    private int passes,scalingPasses,rescueWork,goldWork,pass=-1;
    private final Combat apply=new Combat(scratch);
    private Beam regular,trial;
    private int tier=1,strategy,extensionStart,stale;
    private Mode improved;
    private boolean explored;
    private Result best;
    private int generated,expanded,invalid,deferred,grantStart;
    private final boolean reuseEnabled;
    private Prefix prefixes;
    private PowerTable powerScores;
    private int reuseHits,reuseEntries,reuseAt,discardHits;
    private long steps;
    private String firstFailure="";
    private static int incoming(Combat combat,Unit u) {
        if(u.attack<0 || !u.alive() || u.power("Poison")>=u.hp) return 0;
        return combat.incoming(u,u.attack)*Math.max(1,u.hits);
    }

    public BattlePlanner(State state) {
        this(state,VictoryOrder.HP_FIRST);
    }
    public BattlePlanner(State state,VictoryOrder preference) {
        this(state,preference,REUSE);
    }
    BattlePlanner(State state,VictoryOrder preference,boolean reuseEnabled) {
        this.reuseEnabled=reuseEnabled;
        if(state==null || state.ended || state.player.hp<=0 ||
                state.enemies.length==0 || state.turn<1) throw new IllegalArgumentException("Invalid combat root");
        root=state.copy();
        loopDistance=new LoopDistance(root);
        openingHeal=ItemRules.victoryHp(root)-root.player.hp;
        boolean growth=false,earn=false;
        for(int i=1;i<=root.count();i++) {
            int kind=root.card(i).kind;
            if(kind==CardIndex.FEED || root.growth.canGrow(root.card(i))) growth=true;
            if(kind==CardIndex.WISH || kind==CardIndex.HAND_OF_GREED) earn=true;
        }
        for(int i=0;i<root.potions.length;i++)
            if(root.policy[i]>=0 && "Fruit Juice".equals(root.potions[i])) growth=true;
        canGrow=growth;
        int pool=0;
        boolean theft=false;
        for(Unit u:root.enemies) if(u.alive() || u.halfDead) {
            pool+=u.hp;
            if(u.thief()) theft=true;
        }
        thieves=theft;
        canCollect=!root.relic("Ectoplasm");
        canEarn=earn && canCollect;
        order=thieves?preference:VictoryOrder.HP_FIRST;
        roomGold=thieves && canCollect?root.vars.get("thiefRoomGold",15):0;
        alreadyRecovered=thieves && canCollect?recovered(root):0;
        longFight=pool>=150;
        sustained=PotionStrategy.sustained(root);
        // Long encounters already get two early stat-scaling passes.
        // They do not account for the persistent card upgrades from Forge.
        preferred=root.required==0?PotionStrategy.preferred(root,longFight?0:sustained):-1;
        encounter=new EncounterStrategy(root);
        cycleSetupTurns=CycleSetup.setupTurns(root);
        openingModes=root.enemies.length==1 && root.enemy(0).has("Time Warp")?WARP_MODES:OPENING_MODES;
        begin();
    }
    private DepthSearch dfs;
    /** Game sessions keep searching past the first portfolio delivery point.
     * The single-grant API remains available for isolated beam experiments. */
    public BattlePlanner searchToLimit() {
        startDepth(new SearchMemory(),true);
        return this;
    }
    DepthSearch startDepth(SearchMemory memory,boolean guided) {
        if(generated!=0 || dfs!=null) throw new IllegalStateException("Expected a fresh search");
        // The independent opener owns this pass for long encounters.
        if(guided && longFight) cycleSetupTurns=0;
        return dfs=new DepthSearch(this,root,order,memory,guided);
    }
    public int generated() { return (int)Math.min(Integer.MAX_VALUE,work()); }
    long work() { return generated+(dfs==null?0L:dfs.generated+dfs.openingWork+dfs.beltWork); }
    public boolean reuseActive() { return prefixes!=null; }
    public int reuseAt() { return reuseAt; }
    public int reuseHits() { return reuseHits; }
    public int reuseEntries() { return reuseEntries; }
    public int scoreHits() { return powerScores==null?0:powerScores.hits; }
    public int orderHits() { return apply.choices.orderHits(); }
    int discardHits() { return discardHits; }
    public int expanded() { return (int)Math.min(Integer.MAX_VALUE,expanded+(dfs==null?0L:dfs.expanded)); }
    public long steps() { return steps+(dfs==null?0:dfs.steps); }
    public int invalid() { return invalid+(dfs==null?0:dfs.invalid); }
    public int deferred() { return deferred; }
    public int pass() { return passes; }
    public int tacticalPasses() { return tacticalPasses; }
    public int orderWork() { return orderWork; }
    public int potionWork() { return potionWork; }
    public int depth() {
        if(dfs!=null && dfs.expanded>0) return dfs.depth();
        if(extension!=null && extension.branch!=null) return extension.branch.round;
        return trial==null?regular.round:trial.round;
    }
    public String failure() { return firstFailure.isEmpty() && dfs!=null?dfs.failure:firstFailure; }
    public Result best() { return dfs==null?best:dfs.winner; }
    public boolean finished() { return dfs==null?finished && extension==null:dfs.done; }
    public boolean atCeiling() { return dfs!=null && dfs.ceiling; }
    public boolean priceConflict() { return dfs!=null && dfs.priceConflict; }
    public boolean exhausted() { return dfs!=null && dfs.exhausted; }
    public String depthCounters() { return (dfs==null?"":dfs.counters())+loops.counters(); }
    public int confirmedLoops() { return loops.confirmed+(dfs==null?0:dfs.openingLoops); }
    /** Winning continuations reached by following a verified rotation. */
    public int loopWins() { return loops.wins+(dfs==null?0:dfs.openingLoopWins); }
    /** Shortest witnessed prefix from this root, counting all decisions
     * including turn boundaries. An upper bound, or -1 if still unknown. */
    public int loopSetupSteps() {
        int length=loops.shortest;
        if(dfs!=null) length=Math.min(length,dfs.openingSetup);
        return length==Integer.MAX_VALUE?LoopDistance.UNKNOWN:length;
    }
    public String progress() { return dfs==null?"束搜索":dfs.progress(); }
    Result guideWin() { return best; }
    // Long fights get short, independent rankings. Their counters and
    // incumbent cannot change the suspended guide's widening schedule.
    private static final Mode[] OPENING_MODES={Mode.NEXT_HAND,Mode.FLEXIBLE};
    private static final Mode[] WARP_MODES={Mode.NEXT_HAND,Mode.FLEXIBLE,Mode.WARP};
    private final Mode[] openingModes;
    private static final int OPENING_LIMIT=61440;
    private int openingPass;
    private Beam opening;
    private int cycleSetupTurns,cycleSetupStart;
    private static final int SETUP_WORK=16384;
    // Short fights and standalone searches share the same start as the
    // independent opener. Charge every play and picker to the normal grant.
    private void cycleSetupStep() {
        if(opening==null) {
            cycleSetupStart=generated;
            opening=new Beam(new CycleSetup(root),WIDTH[1]);
        }
        opening.advanceOne();
        boolean complete=opening.passDone || opening.round>=cycleSetupTurns;
        if(complete || generated-cycleSetupStart>=SETUP_WORK || highQuality()) {
            // Retry only a failed short opener that saw both ways of
            // spending the draw. Both rankings share the original cap.
            if(complete && best==null && generated-cycleSetupStart<8192 && opening.cycleSetup.retryWithReserve()) {
                // A narrower beam leaves room for the next shuffle,
                // the draw itself and a verified winning continuation.
                opening=new Beam(opening.cycleSetup,12);
                cycleSetupTurns=5;
                return;
            }
            opening=null;
            cycleSetupTurns=0;
        }
    }
    private TurnReview finaleReview;
    boolean openingStep() {
        if(loops.pending()) { best=loops.advance(best); return highQuality(); }
        if(cycleSetupTurns>0) { cycleSetupStep(); return false; }
        if(openingPass==openingModes.length) return finaleStep();
        if(opening==null) {
            // The twelfth card ends a turn even if the draw loop could
            // continue. Explore more orders within the same work cap.
            Mode mode=openingModes[openingPass];
            opening=new Beam(mode,3,mode==Mode.WARP?WIDTH[4]:128);
        }
        opening.advanceOne();
        if(!opening.passDone && generated-opening.start<OPENING_LIMIT) return false;
        opening=null;
        return ++openingPass==openingModes.length && (root.required!=0 || !encounter.doubledFinale());
    }

    // Try lining up an empty draw pile with Double Damage while saving the
    // belt. Reopen one turn before the largest loss to vary the next draw.
    // The normal guide and DFS still consider all legal potion choices.
    private boolean finaleStep() {
        if(opening==null) {
            if(finaleReview==null) opening=new Beam(Mode.FINALE,1,WIDTH[2]);
            else {
                if(!finaleReview.complete()) return !finaleReview.step();
                TurnStart anchor=finaleReview.previous;
                if(anchor==null || anchor.prefix==null) return true;
                opening=new Beam(Mode.FINALE,2,WIDTH[1],anchor);
            }
        }
        opening.advanceOne();
        int limit=finaleReview==null?2*OPENING_LIMIT:OPENING_LIMIT;
        if(!opening.passDone && generated-opening.start<limit) return false;
        opening=null;
        if(finaleReview!=null || best==null || best.victoryLoss<=0) return true;
        finaleReview=new TurnReview(best,TURNS[2]);
        return false;
    }
    boolean longFight() { return longFight; }
    long priority(Combat combat,State before,Move move) {
        return regular.rank(combat.s.turn!=before.turn,before,move,combat);
    }
    public State initial() { return root.copy(); }

    // Stolen gold is paid on the reward screen. Never add it to the combat
    // wallet, where it could be stolen again or trigger Bloody Idol early.
    private static int recovered(State s) {
        int total=0;
        for(Unit u:s.enemies) if(u.dead && !u.escaped && u.thief()) total+=u.vars.get("stolenGold");
        return total;
    }
    int goldDelta(State s) {
        int delta=s.gold-root.gold;
        if(!thieves || !canCollect) return delta;
        delta+=recovered(s)-alreadyRecovered;
        for(Unit u:s.enemies) if(!u.escaped) return delta+roomGold;
        return delta;
    }

    private void begin() {
        // Preserve the old passes and their order, including setup, rescue
        // and the independent gold beam. Only a regular width advances pass.
        if(longFight && pass==1 && scalingPasses<2) {
            scalingPasses++;
            regular=new Beam(Mode.SETUP,pass,28);
        } else if(pass==1 && !primaryWin && !rescued) {
            // A victory found only by a potion trial should not suppress
            // the rescue pass that the ordinary beams would have needed.
            rescued=true;
            regular=new Beam(Mode.RESCUE,pass,48);
        } else if(pass==2 && !goldExplored && (canEarn || thieves)) {
            goldExplored=true;
            regular=new Beam(Mode.GOLD,pass,WIDTH[3]);
        } else {
            pass++;
            regular=new Beam(Mode.NORMAL,pass,WIDTH[pass]);
        }
    }
    public void resume() {
        if(finished()) throw new IllegalStateException("Numeric work is exhausted");
        if(dfs!=null) return; // Every stack already has its next unvisited edge.
        requested=true;
        grantStart=generated;
    }

    // A regular pass may be parked in the middle of a choice. Only the
    // immutable root, deterministic evaluations, scratch space, counters and
    // winner are shared. Each beam retains its own cursor and ranking.
    private final class Beam {
        final Mode mode;
        final boolean setup,rescue,shorten,goldPass,tactical;
        final DrawOrder drawOrder;
        CycleSetup cycleSetup;
        final int pass,width,start=generated;
        final Result incumbent=best;
        // The DFS follow-up compares against the live winner, without
        // replacing the ordinary beam's independent SMART price reference.
        Result localBest;
        ActionHistory hints;
        int historyScale;
        boolean early;
        final ArrayList<Move> moves=new ArrayList<>();
        Frontier layer,next,ends;
        int index,action,depth,round,answers;
        Cycle cycle;
        int cycleTrials,nextCycleDepth=2;
        int[] ranks;
        // A suspended beam can be in the middle of a picker. Its sibling
        // results must never be shared with another beam's interpreter.
        Choices.DiscardOrders discards;
        final long[] discardScores=new long[10];
        int scoredDiscards;
        boolean truncated,passDone,isolated;

        final int beamId;
        final boolean trackProgress;
        long progress=Long.MIN_VALUE;
        Beam(CycleSetup strategy,int width) {
            this(Mode.CYCLE,2,width);
            cycleSetup=strategy;
        }
        Beam(Mode mode,int pass,int width) { this(mode,pass,width,null); }
        Beam(Mode mode,int pass,int width,TurnStart anchor) {
            trackProgress=extension!=null && anchor==null && pass==PILOT_PASS;
            this.mode=mode;
            this.pass=pass;
            this.width=width;
            setup=mode==Mode.SETUP;
            rescue=mode==Mode.RESCUE;
            shorten=mode==Mode.SHORTEN;
            goldPass=mode==Mode.GOLD;
            drawOrder=mode==Mode.DRAW_ORDER?new DrawOrder():null;
            tactical=mode==Mode.ENCOUNTER || mode==Mode.SYNERGY || mode.opening() || drawOrder!=null;
            // Trying to start a loop must not suppress the later
            // encounter, synergy and draw-order passes in ordinaryStep.
            if(tactical && drawOrder==null && mode!=Mode.CYCLE) tacticalPasses++;
            beamId=++passes;
            layer=new Frontier(width,mode);
            next=new Frontier(width,mode);
            ends=new Frontier(width,mode);
            if(anchor==null) layer.offer(root,null,null,null,0,prefixes);
            else {
                // An exact non-root state has its own history. The global
                // cache only represents the literal opening.
                round=anchor.state.turn-root.turn;
                layer.offer(anchor.state,anchor.prefix,null,null,0,null);
            }
            if(trace!=null) observe(anchor==null?root:anchor.state);
        }
        private void observe(State anchor) {
            String stage=extension==null?"ordinary":anchor!=root?"local":
                    extension instanceof Refinement?"restart":"recovery";
            trace.begin(beamId,stage,mode.name(),width,setup?18:LENGTH[pass],anchor);
        }
        // The integer heuristic only orders incomplete positions. Every win,
        // even a very expensive one, is ranked by the exact session objective.
        private long rank(boolean boundary,State before,Move move,Combat combat) {
            State s=combat.s;
            Unit p=s.player;
            int left=0,threat=0,live=0,debuff=0,defense=0;
            for(Unit u:s.enemies) {
                if(u.halfDead && !u.dead) { left+=Math.max(1,u.maxHp/2); live++; }
                // Charge the second health bar before the first one falls,
                // so forcing the transition never looks like enemy healing.
                if(setup && "AwakenedOne".equals(u.id) && !u.dead) {
                    if(u.vars.get("form1")!=0) left+=u.maxHp;
                    else if(u.halfDead) left+=u.maxHp-u.maxHp/2;
                }
                if(!u.alive()) continue;
                live++;
                int poison=u.power("Poison");
                left+=Math.max(0,u.hp-Math.min(poison,u.hp));
                defense+=u.block;
                debuff+=Math.min(12,Math.max(0,poison))*2+Math.min(2,u.power("Vulnerable"))*5
                        + Math.min(2,u.power("Weakened"))*4-3*u.power("Strength");
                threat+=incoming(combat,u);
            }
            if(mode==Mode.FINALE) return HandScore.finale(s,threat,left,boundary,pass==2);
            if(trackProgress) {
                // Rank the most promising *live* position seen by this pilot.
                // The value is only comparable across beams of the same root.
                long evidence=-(long)left*32-8L*defense+4L*p.hp-Math.max(0,threat-p.block);
                progress=Math.max(progress,evidence);
            }
            PowerScore power=p.powers.n==0?PowerScore.EMPTY:powerScores==null?null:powerScores.get(p);
            int block=p.block,growth,debt;
            boolean intangible,repair,barricade;
            if(power!=null) {
                block+=power.block;
                growth=power.growth;
                debt=power.debt;
                intangible=power.intangible;
                repair=power.repair;
                barricade=power.barricade;
            } else {
                block+=passiveBlock(p);
                growth=growth(p);
                debt=debt(p);
                intangible=p.has("IntangiblePlayer");
                repair=p.has("Repair");
                barricade=p.has("Barricade");
            }
            if(s.relic("Orichalcum") && p.block==0) block+=6;
            int orbDamage=0;
            for(int i=0;i<s.orbCount;i++) {
                Orb orb=s.orbs[i];
                if("Frost".equals(orb.id)) block+=Math.max(0,2+p.power("Focus"));
                if("Lightning".equals(orb.id)) orbDamage+=Math.max(0,3+p.power("Focus"))*(p.has("Electro")?live:1);
                if("Dark".equals(orb.id)) orbDamage+=orb.value/4;
            }
            int missing=intangible?0:Math.max(0,threat-block);
            int danger=Math.max(0,missing-p.hp+1);
            if(barricade) growth+=Math.min(30,p.block);
            if(setup) {
                int horizon=Math.max(0,Math.min(8,left/45));
                int scaling=Math.min(22,p.power("Strength"))+p.power("Focus")+p.power("Dexterity");
                int repeating=4*p.power("Demon Form")+p.power("Noxious Fumes")+
                        p.power("Echo Form")+p.power("After Image")+p.power("Ritual");
                growth+=horizon*(2*scaling+3*repeating);
                // Dead Branch can replenish block cards beyond those
                // visible in the piles. Estimate just one extra trigger.
                if(p.has("Juggernaut") && s.relic("Dead Branch")) growth+=p.power("Juggernaut");
                if(s.relic("Ice Cream")) growth+=Math.min(12,s.energy)*3;
                if(live>1) growth-=live*25;
            }
            // Reward setting up Repair and crossing the Meat threshold. Keep danger
            // and survival checks on current HP: a dead player cannot collect healing.
            int value=(repair || s.relic("Meat on the Bone") ? ItemRules.victoryHp(s) : p.hp)-s.potionPrice
                    +GrowthPolicy.credit(root,s);
            int required=Integer.bitCount(s.required&~s.used);
            int weight=shorten || goldPass?16:setup?(scalingPasses==1?16:31):(pass%3==0?16:pass%3==1?31:23);
            int position=debuff+growth+orbDamage
                    -(live*9+debt+left+defense/3);
            if(cycleSetup!=null) {
                cycleSetup.observe(before,move,s);
                // Repeated exhaust changes the available engine every
                // shuffle. Keep the multi-turn thinning pass independent.
                if(cycleSetup.thinning) return cycleSetup.rank(s,boundary,value,missing,left);
                loopDistance.observe(before,move,s);
                return cycleSetup.rank(s,boundary,value,missing,left)+loopDistance.priority(s);
            }
            // A regular opening or DFS successor can reveal a draw or
            // cost change even if no setup pass was scheduled.
            if((mode.opening() || mode==Mode.NORMAL) && !isolated && work()<SETUP_WORK)
                loopDistance.observe(before,move,s);
            if(mode.opening()) return HandScore.rank(combat,mode==Mode.NEXT_HAND,mode==Mode.WARP,boundary,
                    value,position,required,threat,block,missing);
            int positionWeight=!goldPass && pass%3==2?9:5;
            long score=32L*value-8L*s.consumed-130L*required+(long)positionWeight*position;
            // Protect gold picks from Strength and faster kills. Within that
            // beam, retain lines that avoid spending HP and optional potions.
            if(goldPass) score+=1024L*goldDelta(s)+192L*value;
            if(boundary) {
                // New threats can still be blocked. Avoid pricing the next
                // intent as a loss before a single card has been played.
                score-=missing*2L;
                score+=Math.min(20,s.hand.n+s.energy*2)*5L;
            } else {
                score-=missing*(long)weight+danger*48L;
                score+=Math.min(threat,block)*2L+Math.min(32,s.energy)*16L+s.hand.n*5L;
                if("Calm".equals(s.stance)) score+=20;
                if("Wrath".equals(s.stance) && s.energy>0) score+=14;
            }
            if(rescue) {
                int ongoing=0;
                for(Unit u:s.enemies) if(u.alive()) {
                    int poison=Math.max(0,u.power("Poison"));
                    ongoing+=Math.min(u.hp,Math.min(poison,200)*3);
                }
                int lost=0;
                // Keep repeatable sources of damage in rotation. A full
                // hand exhausted now may leave only buffs and status cards.
                for(int i=0;i<s.exhaust.n;i++) {
                    Face f=s.card(s.exhaust.a[i]);
                    if(f.type==Face.ATTACK && !f.exhaust)
                        lost+=Math.max(0,f.damage)*(f.target==Face.ALL_ENEMY?2:1);
                    // The multiplier pays off once the accumulated poison
                    // can outrun the enemy's remaining health.
                    if(f.kind==CardIndex.CATALYST) lost+=Math.min(left,90);
                }
                score+=3L*ongoing-19L*lost;
                score+=120L*p.power("Dark Embrace")+65L*p.power("Feel No Pain");
            }
            switch(mode) {
                case DRAW_ORDER: return score+drawOrder.bonus(s,boundary,missing,left+defense);
                case ENCOUNTER: return score+encounter.enemyBonus(s,boundary,missing,growth,positionWeight);
                case SYNERGY: return score+encounter.deckBonus(s);
                // One fewer attacker is often worth taking a hit now.
                case FOCUS_FIRE: return score+80L*p.hp-256L*live;
                case PROTECT:
                    if(early) score+=PotionStrategy.preference(root,s,preferred);
                    else if(!boundary && move.kind==Move.DRINK &&
                            ItemIndex.potion(before.potions[move.slot])==ItemIndex.Potion.BLOCK_POTION)
                        score+=32L*PotionStrategy.covered(before,s,threat,block);
                    return score+80L*p.hp;
                case SAVE: return score+PotionStrategy.SAVE.bonus(s,left,boundary);
                case GROWTH: return score+PotionStrategy.GROWTH.bonus(s,left,boundary)
                        +PotionStrategy.reserve(s,sustained);
                case BURST: return score+PotionStrategy.BURST.bonus(s,left,boundary);
                default: return score;
            }
        }

        private void enumerate(Node parent) {
            expanded++;
            moves.clear(); action=0;
            legalMoves(parent.legality,moves,mode==Mode.FINALE || early && mode==Mode.SAVE);
        }
        private void tryCycle() {
            Node pick=null;
            int length=0,left=Integer.MAX_VALUE;
            boolean flow=cycleSetup!=null && !cycleSetup.conditional;
            for(int i=0;i<layer.size;i++) {
                Node node=layer.heap[i];
                int period=Cycle.period(node.state,depth);
                if(period==0) continue;
                // During setup, rank actual returns and available energy
                // ahead of incidental damage. Other beams keep racing HP.
                int hp=Cycle.health(node.state);
                if(hp==0) continue;
                if(pick!=null && (flow || hp==left ? node.score<=pick.score : hp>left)) continue;
                pick=node; length=period; left=hp;
            }
            if(pick!=null) {
                Cycle trial=new Cycle(pick,length);
                if(trial.next!=null) {
                    cycle=trial;
                    cycleTrials++;
                    // Let the beam try another full rotation before
                    // spending a second probe on a shifted copy.
                    nextCycleDepth=depth+Math.max(2,length);
                }
            }
        }
        private void layerDone() {
            if(trace!=null) {
                boolean limit=depth+1>=(setup?18:LENGTH[pass]);
                trace.layer(beamId,false,limit,next::contains);
                if(next.size==0 || limit)
                    trace.layer(beamId,true,round+1>=(setup?26:TURNS[pass]),ends::contains);
            }
            truncated|=next.truncated || ends.truncated;
            if(next.size!=0 && depth+1<(setup?18:LENGTH[pass])) {
                Frontier old=layer; layer=next; next=old; next.clear(); depth++;
            } else {
                if(next.size!=0) truncated=true;
                next.clear();
                if(ends.size==0 || ++round>=(setup?26:TURNS[pass])) {
                    truncated|=ends.size!=0;
                    passDone=true;
                    if(this==regular) finished=!truncated || pass+1==WIDTH.length;
                    return;
                }
                Frontier old=layer; layer=ends; ends=old; ends.clear(); depth=0;
            }
            index=layer.size-1;
            moves.clear();
            if(!isolated && extension==null && (mode==Mode.NORMAL || mode.opening() || setup)
                    && !highQuality())
                loops.consider(layer,cycleSetup!=null && cycleSetup.saving);
            if(depth==0) { cycleTrials=0; nextCycleDepth=2; }
            else if(depth>=nextCycleDepth && cycleTrials<3 && (mode==Mode.NORMAL || mode.opening()) && !highQuality())
                tryCycle();
        }
        private void advanceOne() {
            if(index<0) { layerDone(); return; }
            Cycle attempt=cycle;
            Node parent=attempt==null?layer.heap[index]:attempt.cursor;
            if(attempt!=null) expanded++;
            else if(moves.isEmpty()) enumerate(parent);
            Move base=attempt==null?moves.get(action):attempt.next;
            generated++;
            if(early) potionWork++;
            if(drawOrder!=null) orderWork++;
            if(rescue) rescueWork++;
            if(goldPass) goldWork++;
            Prefix prefix=parent.prefix;
            Prefix child=prefix==null || ranks!=null?null:prefix.find(action,base);
            boolean hit=child!=null;
            int discard=-1;
            if(ranks==null) scoredDiscards=0;
            try {
                if(attempt!=null) {
                    cycle=null;
                    scratch.copyFrom(parent.state);
                    apply.step(base);
                } else if(hit) {
                    scratch.copyFrom(child.after);
                    reuseHits++;
                } else if(discards!=null && discards.restore(apply,ranks)) {
                    discardHits++;
                    if(mode==Mode.NORMAL) discard=discards.pick(ranks[0]);
                } else {
                    scratch.copyFrom(parent.state);
                    apply.expand(base,ranks);
                    if(base.kind==Move.PLAY && apply.choices.singleDiscard()) {
                        if(discards==null) discards=new Choices.DiscardOrders();
                        discards.remember(parent.state,apply);
                    }
                    if(prefix!=null && reuseEntries<REUSE_LIMIT && ranks==null && apply.choices.count()==0) {
                        child=new Prefix(base,scratch.copy(),apply.kernelSteps);
                        prefix.add(action,moves.size(),child);
                        reuseEntries++;
                    }
                }
                if(scratch.won()) {
                    if(this==regular && !rescue) primaryWin=true;
                    int gold=goldDelta(scratch);
                    int loss=root.player.hp-ItemRules.victoryHp(scratch);
                    Result current=isolated || localBest!=null?localBest:best;
                    boolean refine=!isolated && (localBest!=null || extension instanceof Refinement || extension instanceof FollowUp);
                    int credit=GrowthPolicy.credit(root,scratch);
                    int curses=scratch.addedCurses(root);
                    boolean better=current==null || current.beatenBy(scratch,loss,gold,credit,curses,refine);
                    if(trace!=null) {
                        boolean saved=!better && (loss<current.victoryLoss ||
                                loss==current.victoryLoss && scratch.consumed<current.used);
                        boolean priced=saved && scratch.potionPrice>current.price &&
                                (order!=VictoryOrder.GOLD_FIRST || gold==current.goldDelta);
                        trace.candidate(beamId,parent.state,base,ranks,scratch,
                                better?Admission.WIN:priced?Admission.PRICE:Admission.INCUMBENT);
                    }
                    if(better) {
                        Result win=new Result(root,scratch,new Path(parent.path,ranks==null?base:base.with(ranks)),gold,order);
                        if(isolated || localBest!=null) localBest=win;
                        else {
                            best=win;
                            if(avoidableLoss()>0) enableReuse();
                        }
                    }
                } else if(attempt!=null && !scratch.ended && !scratch.lost() && scratch.turn==parent.state.turn) {
                    if(attempt.handoff(apply)) {
                        long score=rank(false,parent.state,base,apply);
                        Admission admission=next.offer(scratch,parent.path,base,null,score,null);
                        if(trace!=null) trace.candidate(beamId,parent.state,base,null,scratch,admission);
                    } else {
                        if(trace!=null) trace.candidate(beamId,parent.state,base,null,scratch,Admission.ACCEPTED);
                        // Leave short turn endings to the parked beam. Offering
                        // them out of order can crowd out stronger next turns.
                        if(attempt.next!=null && (attempt.next!=Move.END_TURN || depth+attempt.plays>=LENGTH[pass])) {
                            parent.path=new Path(parent.path,base);
                            parent.state.copyFrom(scratch);
                            cycle=attempt;
                        }
                    }
                } else if(!scratch.ended && !scratch.lost() && (attempt==null || isolated || depth+attempt.plays>=LENGTH[pass])) {
                    boolean boundary=scratch.turn!=parent.state.turn;
                    // Only the ordinary ranking is reused. Restored
                    // permutations of one physical discard differ solely
                    // in hand order, which NORMAL does not score. Each
                    // order still competes as its own complete state.
                    long score;
                    if(discard>=0 && (scoredDiscards & (1<<discard))!=0) score=discardScores[discard];
                    else {
                        score=rank(boundary,parent.state,base,apply);
                        if(discard>=0) {
                            discardScores[discard]=score;
                            scoredDiscards|=1<<discard;
                        }
                    }
                    if(hints!=null) score+=historyScale*hints.bonus(parent.state,base);
                    Admission admission=(boundary?ends:next).offer(scratch,parent.path,base,ranks,score,child);
                    if(trace!=null) trace.candidate(beamId,parent.state,base,ranks,scratch,admission);
                }
            } catch(Combat.Invalid | CombatRng.Unavailable invalidBranch) {
                // A stale picker suggestion does not invalidate any ordinary
                // edge. The original frontier still owns all its choices.
                if(attempt==null) {
                    if(invalid++==0) firstFailure=invalidBranch.getMessage();
                    truncated=true;
                }
            } finally { steps+=hit?child.steps:apply.kernelSteps; }
            // A lossless win on the threshold candidate also suppresses the fallback.
            if(generated==REUSE_CANDIDATES && best==null) enableReuse();
            if(attempt!=null) return;
            ranks=hit?null:apply.choices.nextCursor(ranks);
            // In short exploratory passes, spend the beam on different
            // actions before trying many permutations of one selection.
            // The original passes retain their full answer schedules.
            int limit=mode==Mode.FINALE?ANSWERS[pass-1]:
                    mode==Mode.FOCUS_FIRE || tactical?ANSWERS[0]:setup?20:ANSWERS[pass];
            if(cycleSetup!=null && ranks!=null) limit=cycleSetup.answerLimit(parent.state,base,limit);
            if(ranks!=null && ++answers>=limit) {
                deferred++; truncated=true; ranks=null;
                if(cycleSetup!=null && answers==limit && apply.choices.count()==1) {
                    int pick=cycleSetup.purgeRank(parent.state,base,loopDistance);
                    if(pick>=limit && pick<apply.choices.limit(0)) ranks=new int[]{pick};
                }
            }
            if(ranks==null) {
                answers=0;
                if(++action==moves.size()) {
                    index--; action=0;
                    moves.clear();
                }
            }
        }
    }
    // Activate on a lossy incumbent or a long search with no win yet.
    // Start scoring now and seed paths from the root of the next pass.
    private void enableReuse() {
        if(!reuseEnabled || prefixes!=null) return;
        reuseAt=generated;
        prefixes=new Prefix(null,root,0);
        powerScores=new PowerTable();
        apply.choices.reuseOrders();
    }
    private boolean highQuality() {
        return !canGrow && !canEarn && !thieves && best!=null && best.curses==0 &&
                root.player.hp-best.victoryLoss>=root.player.maxHp+(root.relic("FaceOfCleric")?1:0) &&
                best.used==Integer.bitCount(root.required) && best.price==0;
    }
    // Compare against immediately winning at the opening HP. A guaranteed
    // heal common to every route must not shorten the search budget.
    private int avoidableLoss() { return best.victoryLoss+openingHeal; }
    private boolean lowCost() {
        return best.growthHp>=0 && avoidableLoss()<=Math.min(6,root.player.hp/12) && best.price==0 &&
                best.used==Integer.bitCount(root.required);
    }
    private long resourceLoss(Result line) {
        return (long)line.victoryLoss+openingHeal+line.price-Math.min(0,line.growthHp);
    }
    private long resourceLoss() { return resourceLoss(best); }
    private boolean costly() { return resourceLoss()>=Math.max(10,root.player.hp/5); }
    private boolean highResourceLoss() { return highResourceLoss(best); }
    private boolean highResourceLoss(Result line) {
        long loss=resourceLoss(line);
        return loss>=10 && 2*loss>=root.player.hp;
    }
    private boolean critical() {
        return 2L*avoidableLoss()>=root.player.hp;
    }

    // The old delivery point is a checkpoint. Keep every win that would
    // have been delivered there, including one found partway through a turn.
    private boolean checkpoint() {
        int effort=generated-rescueWork-goldWork;
        return regular.passDone && (primaryWin && pass>=3 || effort>=280000) ||
                effort>=280000 && regular.round>=Math.min(best.turns,4);
    }

    private boolean nextTrial() {
        while(tier<=3) {
            if(strategy==EXPLORE.length) {
                strategy=0;
                tier++;
                // No gain in the pilot beams on a modest loss. A more
                // expensive incumbent gets all the distinct preferences.
                if(tier==3 && best!=null && !costly() && improved==null) break;
                continue;
            }
            Mode mode=EXPLORE[strategy++];
            if(tier==1 && (mode==Mode.SAVE && savedEarly || mode==Mode.PROTECT && focusedEarly)) continue;
            if(mode==Mode.GROWTH && sustained==0) continue;
            trial=new Beam(mode,tier,WIDTH[tier]);
            return true;
        }
        // If only a trial has won, give the next wide pass to the
        // original ranking first, unless the loss is still critical.
        if(tier==4 && best!=null && improved!=null && costly() && (critical() || primaryWin && pass<5)) {
            trial=new Beam(improved,tier,WIDTH[tier]);
            tier++;
            return true;
        }
        explored=true;
        extensionStart=generated;
        return false;
    }

    private boolean worthExploring() {
        return best==null || avoidableLoss()>1 || !lowCost();
    }

    // Bounded independent searches. Preserve the original
    // delivery point and cursor, including when a grant ends mid-picker.
    // With no incumbent, run before the largest ordinary beams instead.
    private boolean ordinaryStep(int limit) {
        if(trial!=null && trial.tactical) {
            trial.advanceOne();
            if(!trial.passDone && generated-trial.start<trial.width*TACTICAL_WORK_PER_SLOT) return false;
            if(trial.mode==Mode.ENCOUNTER && worthExploring()) {
                trial=new Beam(Mode.SYNERGY,trial.pass,trial.width);
                return false;
            }
            trial=null;
            if(startOrder()) return false;
            return best!=null;
        }
        boolean done=standardStep(limit);
        if(tacticalPasses==0 && !orderExplored && !finished && trial==null &&
                (best==null?explored:done && worthExploring())) {
            if(encounter.enabled) {
                int level=best==null || costly()?3:lowCost()?1:2;
                trial=new Beam(Mode.ENCOUNTER,level,WIDTH[level]);
                return false;
            }
            if(startOrder()) return false;
        }
        return done;
    }

    private boolean startOrder() {
        if(orderExplored) return false;
        orderExplored=true;
        if(!worthExploring() || !DrawOrder.useful(root)) return false;
        // Random costs multiply the possible hands. Other fights get a
        // smaller pilot even when the preceding tactical beams were wide.
        int level=DrawOrder.randomized(root)?3:best==null || costly()?2:1;
        trial=new Beam(Mode.DRAW_ORDER,level,WIDTH[level]);
        return true;
    }

    // Move the existing width-32 SAVE and PROTECT trials ahead of wide
    // hand permutations. Both share the usual counter, deadline and best.
    // Never change potion policy or the actual price of a winning path.
    private boolean startPotionTrial() {
        if(preferred<0 || pass!=1 || regular.mode!=Mode.NORMAL || requested ||
                best!=null && lowCost()) return false;
        if(!savedEarly) {
            savedEarly=true;
            trial=new Beam(Mode.SAVE,1,WIDTH[1]);
        } else if(!focusedEarly) {
            focusedEarly=true;
            trial=new Beam(Mode.PROTECT,1,WIDTH[1]);
        } else return false;
        trial.early=true;
        return true;
    }

    private boolean standardStep(int limit) {
        if(trial!=null) {
            trial.advanceOne();
            // Limit each *additional* pass so that a large choice tree
            // cannot take all the time intended for the other preferences.
            if(!trial.passDone && generated-trial.start<trial.width*1200) return false;
            if(trial.early) {
                trial=null;
                return false;
            }
            if(best!=trial.incumbent) improved=trial.mode;
            trial=null;
            if(best!=null && lowCost()) { explored=true; return true; }
            if(nextTrial()) return false;
            // A failed set of trials is never a reason to deliver or
            // abandon the wider regular passes.
            if(best!=null && !critical() && (!costly() || pass>=5)) return true;
            // A trial and the parked regular beam can both advance in
            // one scheduler tick. Do not charge a second candidate at the cap.
            if(generated>=limit) return false;
        }
        if(regular.passDone) {
            if(startPotionTrial()) return false;
            begin();
        }
        regular.advanceOne();
        if(regular.goldPass && goldWork>=GOLD_LIMIT && !regular.passDone)
            regular.truncated=regular.passDone=true;
        if(finished) return true;
        if(best==null) {
            // A wider version of the same ranking can keep losing the
            // same promising lines. Try the independent rankings once,
            // before the largest regular beams and choice limits.
            if(!explored && regular.passDone && pass==3) {
                if(root.live()>1) trial=new Beam(Mode.FOCUS_FIRE,pass,(WIDTH[pass-1]+WIDTH[pass])/2);
                else nextTrial();
            }
            return false;
        }
        if(regular.shorten) {
            if(!regular.passDone && regular.round<best.turns && generated-regular.start<30000) return false;
            regular.passDone=true;
            return true;
        }
        if(!requested && highQuality()) {
            if(regular.setup && best.turns>=2) {
                regular=new Beam(Mode.SHORTEN,pass,WIDTH[2]);
                return false;
            }
            return true;
        }
        if(!explored && !lowCost()) {
            if(!checkpoint()) return false;
            return !nextTrial();
        }
        if(requested) return regular.passDone ||
                generated-grantStart>=300000 && regular.round>=Math.min(best.turns,4);
        if(!explored) return checkpoint();
        // Give the unmodified beam a wider/deeper attempt as well. Park
        // its exact cursor for manual optimization on a large picker.
        if(!critical()) return lowCost() || regular.passDone || generated-extensionStart>=400000;
        // When at least half the opening HP is still at risk, keep
        // increasing depth until two regular widths in a row stall.
        if(regular.passDone) stale=best==regular.incumbent?stale+1:0;
        return stale>=2;
    }

    /**
     * A short, interruptible search from an actual retained position. The
     * ordinary frontiers and DFS frames stay parked. A cycle is only a way
     * to reach more decisions, never a bound or a winning leaf.
     */
    final class LoopTrial {
        private static final int TRIALS=12, FINISH=512;
        private int attempts,confirmed,wins,spent,limit,finishAt;
        private int shortest=Integer.MAX_VALUE;
        private long retryAt;
        private boolean retriedCompactHand;
        private InfiniteSearch search;
        private Path prefix;
        private Beam branch;
        boolean pending() { return search!=null || branch!=null; }
        boolean available() { return attempts<TRIALS && !pending() && work()>=retryAt; }
        String counters() {
            return " loopProbes="+attempts+" loops="+confirmed+" loopWork="+spent+" loopWins="+wins+
                    " loopSetupSteps="+loopSetupSteps();
        }

        // No list of cycle cards. A previously played physical card in
        // hand, or a newly compacted deck, justifies spending extra work
        // before the attack/defence ranking discards the opportunity.
        private int potential(State s) {
            int outside=s.draw.n+s.discard.n;
            int removed=root.draw.n+root.discard.n+root.hand.n-outside-s.hand.n;
            Pile history=s.playedThisTurn;
            if(outside>5 && (history.n<2 || s.discard.n!=0 && s.draw.n!=0)) return 0;
            if(s.hand.n==0 || !s.playerTurn || s.opening!=null || (s.required&~s.used)!=0 ||
                    s.relic("Velvet Choker")) return 0;
            int returned=0,ready=0;
            for(int i=0;i<s.hand.n;i++) {
                int id=s.hand.a[i];
                Face f=s.card(id);
                if(f.turnCost==-2 || !f.free && f.turnCost>s.energy) continue;
                ready++;
                for(int j=history.n-1;j>=Math.max(0,history.n-12);j--)
                    if(history.a[j]==id) { returned++; break; }
            }
            if(ready==0 || returned==0 && (outside>5 || removed<2 &&
                    !(removed>0 && s.hand.n>root.hand.n) &&
                    !((s.turn>root.turn || s.hand.n>root.hand.n) && outside<=1 && ready>=2))) return 0;
            if(Cycle.health(s)==0) return 0;
            for(Unit m:s.enemies) if(m.alive() && m.has("Time Warp")) return 0;
            return 100+100*Math.min(2,returned)+10*Math.max(0,5-outside)+
                    5*Math.min(6,removed)+Math.min(4,ready)+Math.min(4,s.energy);
        }

        private void start(State s,Path path,int score) {
            if(score<=0) return;
            prefix=path;
            search=new InfiniteSearch(s,true,loopDistance);
            // Returning cards need a short confirmation. When the deck
            // is still being thinned, allow room to choose the survivors.
            limit=score>=200?512:1536;
            attempts++;
        }
        void consider(Frontier layer,boolean saving) {
            // An expensive failed probe can otherwise suppress the
            // first compact hand. Share one early retry between delayed
            // draw and actual card returns close to the estimated goal.
            boolean early=!available();
            if(early && (retriedCompactHand || attempts>=TRIALS || pending() || confirmed>0 ||
                    !saving && (work()>=SETUP_WORK || !loopDistance.learned()))) return;
            Node pick=null;
            int highest=0,bestRank=0;
            for(int i=0;i<layer.size;i++) {
                Node n=layer.heap[i];
                if(early && (saving && n.state.turn<=root.turn || n.state.draw.n+n.state.discard.n>1)) continue;
                int score=potential(n.state);
                if(score<=0) continue;
                int distance=loopDistance.estimate(n.state);
                if(early && !saving && (distance!=1 || score<200)) continue;
                int rank=score+LoopDistance.proximity(distance);
                if(rank>bestRank || rank==bestRank && n.score>pick.score) {
                    pick=n; highest=score; bestRank=rank;
                }
            }
            if(pick!=null) {
                if(early) retriedCompactHand=true;
                start(pick.state,pick.path,highest);
            }
        }
        void consider(State state,Path path) {
            if(path!=null) start(state,path,potential(state));
        }

        private Path append(List<Move> moves) {
            for(Move m:moves) prefix=new Path(prefix,m);
            return prefix;
        }

        // Charge every selection and confirmation roll, even when a
        // shuffle fails certification. Only ordinary RNG paths may win.
        Result advance(Result incumbent) {
            Result next=incumbent;
            int before=generated;
            if(search!=null) {
                int work=search.generated(),nodes=search.expanded;
                long stepsBefore=search.steps;
                boolean done=search.advance(work+1);
                generated+=search.generated()-work;
                expanded+=search.expanded-nodes;
                steps+=search.steps-stepsBefore;
                if(done || search.generated()>=limit) {
                    InfiniteSearch.Result loop=search.result();
                    if(search.victory!=null) {
                        State s=search.victory;
                        int gold=goldDelta(s);
                        if(incumbent==null || incumbent.beatenBy(s,root.player.hp-ItemRules.victoryHp(s),
                                gold,GrowthPolicy.credit(root,s),s.addedCurses(root),false))
                            next=new Result(root,s,append(search.winningMoves),gold,order);
                    } else if(loop!=null) {
                        confirmed++;
                        append(loop.setup);
                        shortest=Math.min(shortest,prefix==null?0:prefix.length);
                        append(loop.loop);
                        // Begin at the end of the first real rotation.
                        // The hypothetical permutations only verified it.
                        branch=new Beam(Mode.NORMAL,1,WIDTH[0],new TurnStart(loop.after,prefix));
                        branch.isolated=true;
                        branch.cycle=new Cycle(prefix,loop);
                        if(branch.cycle.next==null) branch.cycle=null;
                        finishAt=branch.cycle==null?generated+FINISH:0;
                    }
                    // Neighbouring beam layers often differ by only one
                    // play. A large failed probe must leave the ordinary
                    // search enough work to reach a different position.
                    retryAt=work()+Math.max(2048,64*search.generated());
                    search=null;
                    prefix=null;
                }
            } else {
                branch.localBest=incumbent;
                boolean rotating=branch.cycle!=null;
                branch.advanceOne();
                next=branch.localBest;
                if(rotating && branch.cycle==null && finishAt==0) {
                    // Only continue from the charged position. Never
                    // expand the anchor a second time to look for a loop.
                    branch.index=-1;
                    finishAt=generated+FINISH;
                }
                if(next!=incumbent) wins++;
                if(branch.passDone || next!=incumbent || finishAt>0 && generated>=finishAt) branch=null;
            }
            spent+=generated-before;
            return next;
        }
    }

    private static final class TurnStart {
        final State state;
        final Path prefix;
        TurnStart(State s,Path p) { state=s.copy(); prefix=p; }
    }
    private boolean refined;

    // Optional work is scheduled only after the ordinary stopping point.
    // The regular beam and its cursor stay intact for a later manual grant.
    private Extension extension;
    private abstract class Extension {
        Beam branch;
        private int branchWork;

        // Two extensions can take turns. Charge each only for its own
        // candidates, including across pauses in the middle of a picker.
        final boolean runBranch(int limit) {
            int before=generated;
            branch.advanceOne();
            branchWork+=generated-before;
            if(!branch.passDone && branchWork<limit) return false;
            branchWork=0;
            return true;
        }
        abstract boolean advance();
    }

    // Rebuild exact decision points from the selected line, including
    // picker ranks and RNG. Each call consumes one candidate and can yield.
    private final class TurnReview {
        final Result original;
        final Combat replay=new Combat(root.copy());
        private final int horizon;
        TurnStart lossTurn,previous,earlier,second;
        private TurnStart prior,prior2,now=new TurnStart(root,null);
        private Path path;
        private int offset;
        private long maxTurnCost,secondCost;

        TurnReview(Result line,int horizon) { original=line; this.horizon=horizon; }
        boolean complete() { return offset==original.moves.size(); }
        boolean step() {
            Move m=original.moves.get(offset++);
            generated++;
            try { replay.step(m); }
            catch(Combat.Invalid | CombatRng.Unavailable ex) {
                if(invalid++==0) firstFailure=ex.getMessage();
                record("REPLAY_FAILED",null,-1);
                return false;
            } finally { steps+=replay.kernelSteps; }
            path=new Path(path,m);
            State s=replay.s;
            if(s.turn!=now.state.turn || s.ended || s.won()) {
                long cost=(long)now.state.player.hp-s.player.hp+s.potionPrice-now.state.potionPrice;
                cost+=Math.max(0,now.state.growthHp-s.growthHp);
                if(cost>secondCost && now.prefix!=null && now.state.turn-root.turn<horizon) {
                    if(cost>maxTurnCost) {
                        second=lossTurn;
                        secondCost=maxTurnCost;
                        lossTurn=now;
                        previous=prior;
                        earlier=prior2;
                        maxTurnCost=cost;
                    } else {
                        second=now;
                        secondCost=cost;
                    }
                }
                prior2=prior;
                prior=now;
                if(!s.ended && !s.won()) now=new TurnStart(s,path);
            }
            if(complete() && (!s.won() || s.player.hp!=original.hp || s.turn!=original.turn ||
                    s.consumed!=original.used || s.potionPrice!=original.price ||
                    root.player.hp-ItemRules.victoryHp(s)!=original.victoryLoss ||
                    s.addedCurses(root)!=original.curses || goldDelta(s)!=original.goldDelta || GrowthPolicy.credit(root,s)!=original.growthHp))
                throw new IllegalStateException("Replayed prefix does not match winner");
            return true;
        }
    }
    private final class Refinement extends Extension {
        final TurnReview review=new TurnReview(best,TURNS[2]);
        private int phase,localStart=-1,limit;
        private int remaining() {
            // Prefix replay precedes the local budget. Interleaved recovery
            // has an independent counter and does not use this allowance.
            if(extension!=this) return -1;
            return localStart<0?LOCAL_BUDGET:LOCAL_BUDGET-(generated-localStart);
        }
        private boolean stop(String reason) {
            record(reason,null,remaining());
            return true;
        }
        @Override boolean advance() {
            if(!review.complete()) {
                if(!review.step()) return true;
                if(review.complete()) {
                    localStart=generated;
                    record(review.lossTurn==null?"NO_LOCAL_ANCHOR":"LOCAL_START",null,remaining());
                }
                return false;
            }
            while(branch==null) {
                if(resourceLoss()<=0) return stop("NO_LOSS");
                if(review.lossTurn==null || phase==REFINE_MODES.length) {
                    // A fixed prefix can already have spent the item. Use only
                    // leftover local work for one wider attempt from the root.
                    if(extension!=this) return stop("FOLLOW_UP");
                    if(!highResourceLoss()) return stop("BELOW_THRESHOLD");
                    if(!encounter.enabled) return stop("NO_ENCOUNTER");
                    if(finished && !regular.truncated) return stop("EXHAUSTED");
                    limit=Math.min(LOCAL_LIMIT/2,remaining());
                    if(limit<=0) return stop("NO_BUDGET");
                    if(best.growthHp>=0 && best.price==0) return stop("NO_PRICE");
                    branch=new Beam(Mode.ENCOUNTER,3,WIDTH[3]+WIDTH[3]/10);
                    record("RESTART",branch,remaining());
                    break;
                }
                // Keep the two existing passes. If the incumbent is still
                // costly, vary the ordering at the same decision points.
                // FollowUp already splits its allowance with a restart.
                if(phase==2) {
                    if(extension!=this) return stop("FOLLOW_UP");
                    if(finished && !regular.truncated) return stop("EXHAUSTED");
                    if(!highResourceLoss()) return stop("BELOW_THRESHOLD");
                }
                int slot=phase++;
                TurnStart anchor=slot==1 || slot>=4?review.previous:review.lossTurn;
                if(anchor==null || anchor.prefix==null) continue;
                limit=slot<2?LOCAL_LIMIT:LOCAL_LIMIT/2;
                branch=new Beam(REFINE_MODES[slot],2,WIDTH[2],anchor);
            }
            if(runBranch(limit)) {
                record(branch.passDone?"BEAM_DONE":"BUDGET_LIMIT",branch,remaining());
                if(branch.mode==Mode.ENCOUNTER) return true;
                branch=null;
            }
            return false;
        }
    }

    // Failed wide beams can still have pruned all winning lines. Try
    // different rankings, then widen them in order of observed progress.
    // Finish the first winning beam. Keep partial improvements if the
    // grant ends while this beam is still running.
    private static final int PILOT_PASS=4,WIDE_PASS=6;
    private static final Mode[] RECOVERY_MODES={Mode.DRAW_ORDER,Mode.BURST,Mode.SAVE,
            Mode.SYNERGY,Mode.PROTECT,Mode.ENCOUNTER,Mode.RESCUE};
    private final class Recovery extends Extension {
        private final long[] progress=new long[RECOVERY_MODES.length];
        private int attempt;

        private int strongest() {
            int bestIndex=-1;
            for(int i=0;i<progress.length;i++) {
                if(progress[i]!=Long.MIN_VALUE && (bestIndex<0 || progress[i]>progress[bestIndex]))
                    bestIndex=i;
            }
            if(bestIndex>=0) progress[bestIndex]=Long.MIN_VALUE;
            return bestIndex;
        }
        @Override boolean advance() {
            boolean pilot=attempt<RECOVERY_MODES.length;
            if(branch==null) {
                int slot=pilot?attempt:strongest();
                if(slot<0) return true;
                int level=pilot?PILOT_PASS:WIDE_PASS;
                branch=new Beam(RECOVERY_MODES[slot],level,WIDTH[level]);
            }
            if(!runBranch(branch.width*TACTICAL_WORK_PER_SLOT)) return false;
            if(pilot) progress[attempt]=branch.progress;
            branch=null;
            attempt++;
            return (best!=null && extension==this) || attempt==RECOVERY_MODES.length*2;
        }
    }

    private static final Mode[] REFINE_MODES={
        Mode.PROTECT,Mode.BURST,      // Original pair at the loss turn and its predecessor.
        Mode.SAVE,Mode.SYNERGY,       // Alternate orderings on the loss turn.
        Mode.SAVE,Mode.SYNERGY        // Same orderings one turn earlier.
    };
    private static final int LOCAL_LIMIT=WIDTH[2]*1200;
    // Two full local passes, then four half-size passes. Prefix replay
    // is counted separately in generated, as before.
    private static final int LOCAL_BUDGET=2*LOCAL_LIMIT+(REFINE_MODES.length-2)*(LOCAL_LIMIT/2);
    private static final int FOLLOW_BLOCK=4096;

    // Try the most expensive turn and progressively earlier decisions.
    // If that loss proves hard to avoid, try the next largest one as well.
    private enum Anchor { LOSS, PREVIOUS, EARLIER, OPENING, SECOND }
    private static final class Retry {
        final Anchor anchor;
        final Mode mode;
        final int width,scale;
        Retry(Anchor anchor,Mode mode,int width) { this(anchor,mode,width,0); }
        Retry(Anchor anchor,Mode mode,int width,int scale) {
            this.scale=scale;
            this.anchor=anchor;
            this.mode=mode;
            this.width=width;
        }
    }
    private static final Retry[] RETRIES={
        new Retry(Anchor.LOSS,Mode.NEXT_HAND,96),
        new Retry(Anchor.PREVIOUS,Mode.FLEXIBLE,96),
        new Retry(Anchor.EARLIER,Mode.PROTECT,96),
        new Retry(Anchor.OPENING,Mode.SAVE,96),
        new Retry(Anchor.LOSS,Mode.FLEXIBLE,96),
        new Retry(Anchor.PREVIOUS,Mode.NEXT_HAND,96),
        new Retry(Anchor.EARLIER,Mode.BURST,96),
        new Retry(Anchor.OPENING,Mode.SYNERGY,96),
        new Retry(Anchor.LOSS,Mode.ENCOUNTER,32),
        new Retry(Anchor.PREVIOUS,Mode.FOCUS_FIRE,32),
        new Retry(Anchor.EARLIER,Mode.NEXT_HAND,32),
        new Retry(Anchor.OPENING,Mode.FLEXIBLE,32),
        new Retry(Anchor.LOSS,Mode.NORMAL,32),
        new Retry(Anchor.PREVIOUS,Mode.GROWTH,32),
        new Retry(Anchor.EARLIER,Mode.FLEXIBLE,32),
        new Retry(Anchor.OPENING,Mode.NEXT_HAND,32),
        new Retry(Anchor.OPENING,Mode.NEXT_HAND,192),
        new Retry(Anchor.OPENING,Mode.FLEXIBLE,192),
        new Retry(Anchor.SECOND,Mode.NEXT_HAND,128),
        new Retry(Anchor.LOSS,Mode.GROWTH,192)
    };

    // Combine light, medium and strong action bonuses with complementary
    // rankings. Keep a full independent DFS cursor for all displaced moves.
    private static final Retry[] HISTORY_RETRIES={
        new Retry(Anchor.OPENING,Mode.NEXT_HAND,96,128),
        new Retry(Anchor.PREVIOUS,Mode.FLEXIBLE,96,16),
        new Retry(Anchor.LOSS,Mode.BURST,96,48),
        new Retry(Anchor.EARLIER,Mode.FLEXIBLE,32,128),
        new Retry(Anchor.OPENING,Mode.PROTECT,96,48),
        new Retry(Anchor.PREVIOUS,Mode.NEXT_HAND,32,128),
        new Retry(Anchor.SECOND,Mode.PROTECT,96,16),
        new Retry(Anchor.OPENING,Mode.PROTECT,96,128),
        new Retry(Anchor.LOSS,Mode.FLEXIBLE,32,48),
        new Retry(Anchor.OPENING,Mode.FLEXIBLE,32,48),
        new Retry(Anchor.PREVIOUS,Mode.SYNERGY,32,48),
        new Retry(Anchor.SECOND,Mode.FLEXIBLE,32,128),
        new Retry(Anchor.LOSS,Mode.BURST,96,16),
        new Retry(Anchor.PREVIOUS,Mode.BURST,96,128),
        new Retry(Anchor.OPENING,Mode.SYNERGY,96,16),
        new Retry(Anchor.OPENING,Mode.NEXT_HAND,96,16),
        new Retry(Anchor.EARLIER,Mode.FLEXIBLE,96,16),
        new Retry(Anchor.LOSS,Mode.NEXT_HAND,96,128),
        new Retry(Anchor.PREVIOUS,Mode.PROTECT,96,128),
        new Retry(Anchor.OPENING,Mode.NEXT_HAND,32,48)
    };

    // The guide has stopped. Review the combined winner (including DFS)
    // at beam boundaries. Each sweep shares one cap across all its winners,
    // including the work of replaying their exact prefixes.
    final class Revisit {
        final ActionHistory history;
        private final Retry[] retries;
        private final State[] tried;
        private TurnReview review;
        private Result completed;
        private Beam branch;
        private int phase,limit;
        int work,reviews,passes,skipped,improvements;

        Revisit() { this(null); }
        Revisit(ActionHistory history) {
            this.history=history;
            retries=history==null?RETRIES:HISTORY_RETRIES;
            // A new winner changes the learned ranking even at an identical
            // opening. Only the ordinary retries can skip repeated anchors.
            tried=history==null?new State[retries.length]:null;
        }

        boolean pending(Result line) {
            return line!=null && line!=completed && work<LOCAL_BUDGET;
        }
        private void finish(Result line) {
            completed=line;
            review=null;
            branch=null;
            if(tried!=null && (work==LOCAL_BUDGET || line==null)) Arrays.fill(tried,null);
        }
        void clear() {
            finish(null);
        }
        private TurnStart anchor(Anchor point) {
            switch(point) {
                case LOSS: return review.lossTurn;
                case PREVIOUS: return review.previous;
                case EARLIER: return review.earlier;
                case SECOND: return review.second;
                default: return null; // Opening, no prefix.
            }
        }
        private boolean nextBeam() {
            while(phase<retries.length) {
                int slot=phase++;
                Retry retry=retries[slot];
                if(!longFight && retry.width>WIDTH[2] && retry.anchor==Anchor.OPENING) continue;
                TurnStart start=anchor(retry.anchor);
                if(start==null && retry.anchor!=Anchor.OPENING) continue;
                if(tried!=null) {
                    State state=start==null?root:start.state;
                    if(state.same(tried[slot])) { skipped++; continue; }
                    tried[slot]=state;
                }
                branch=new Beam(retry.mode,2,retry.width,start);
                branch.hints=history;
                branch.historyScale=retry.scale;
                limit=Math.min(OPENING_LIMIT,retry.width*600);
                // A late loss may still require several turns to recover.
                branch.round=0;
                passes++;
                return true;
            }
            return false;
        }
        private boolean eligible(Result line) {
            if(line.turns==0 || resourceLoss(line)<=0) return false;
            if(history==null) return reviews>0 || highResourceLoss(line);
            // Leave room for a full training line. Smaller losses can also
            // justify a learned pass after the initial DFS exploration.
            if(line.moves.size()>LOCAL_BUDGET-work) return false;
            int threshold=Math.min(10,Math.max(4,root.player.hp/4));
            return reviews>0 || resourceLoss(line)>=threshold;
        }
        Result advance(Result line) {
            if(branch==null && (review==null || review.original!=line)) {
                if(!eligible(line)) {
                    finish(line);
                    return line;
                }
                if(history!=null) history.begin();
                review=new TurnReview(line,Integer.MAX_VALUE);
                reviews++;
                phase=0;
            }
            if(!review.complete()) {
                if(history!=null) history.remember(review.replay.s,review.original.moves.get(review.offset));
                work++;
                if(!review.step() || work==LOCAL_BUDGET) finish(line);
                return line;
            }
            if(branch==null && !nextBeam()) {
                finish(line);
                return line;
            }
            // Return an improvement immediately, even from a partial beam.
            branch.localBest=line;
            int before=generated;
            branch.advanceOne();
            work+=generated-before;
            Result next=branch.localBest;
            if(next!=line) improvements++;
            if(branch.passDone || generated-branch.start>=limit) branch=null;
            if(work==LOCAL_BUDGET) finish(next);
            return next;
        }
    }

    // After a recovery win, preserve its winning prefix in one search
    // while continuing the remaining rankings from the root in the other.
    private final class FollowUp extends Extension {
        private final Refinement local=new Refinement();
        private final Recovery restart;
        private int localWork,restartWork;

        FollowUp(Recovery saved) {
            restart=saved;
            if(saved.attempt==RECOVERY_MODES.length*2) restartWork=LOCAL_LIMIT;
        }
        @Override boolean advance() {
            boolean useLocal=localWork<LOCAL_LIMIT && (restartWork>=LOCAL_LIMIT ||
                    localWork/FOLLOW_BLOCK<=restartWork/FOLLOW_BLOCK);
            Extension task=useLocal?local:restart;
            int before=generated;
            boolean done=task.advance();
            // An exhausted search leaves its remaining budget unused.
            int used=generated-before;
            if(useLocal) localWork=done?LOCAL_LIMIT:localWork+used;
            else restartWork=done?LOCAL_LIMIT:restartWork+used;
            branch=task.branch;
            return resourceLoss()<=0 || localWork>=LOCAL_LIMIT && restartWork>=LOCAL_LIMIT;
        }
    }

    private boolean shouldRefine() {
        return !refined && !requested && best!=null && best.turns>0 && highResourceLoss();
    }

    static void legalMoves(Combat c,List<Move> moves,boolean saveBottles) {
        State s=c.s;
        if(s.opening!=null) { moves.add(SELECT); return; }
        moves.add(Move.END_TURN);
        for(int slot=0;slot<s.hand.n;slot++) {
            Face f=s.card(s.hand.a[slot]);
            if(!f.aimed()) {
                if(c.canPlay(slot,-1)) moves.add(action(PLAYS,slot,-1));
            } else for(int i=0;i<s.enemies.length;i++)
                if(c.canPlay(slot,i)) moves.add(action(PLAYS,slot,i));
        }
        if(saveBottles) return;
        for(int slot=0;slot<s.potions.length;slot++) {
            if(s.potions[slot]==null || s.policy[slot]<0) continue;
            if(!ItemRules.targeted(s.potions[slot])) {
                if(c.canDrink(slot,-1)) moves.add(action(DRINKS,slot,-1));
            } else for(int i=0;i<s.enemies.length;i++)
                if(c.canDrink(slot,i)) moves.add(action(DRINKS,slot,i));
        }
    }

    // Allow at most one candidate per guide tick even when a trial
    // completes and hands control back to the regular beam. Otherwise a
    // caller's work boundary can advance the DFS interleave by one tick.
    boolean guideStep() { return step(generated+1); }
    private boolean step(int limit) {
        if(loops.pending()) { best=loops.advance(best); return highQuality(); }
        if(cycleSetupTurns>0) { cycleSetupStep(); return highQuality(); }
        if(extension!=null) {
            if(!extension.advance()) return false;
            if(extension instanceof Recovery && shouldRefine()) {
                refined=true;
                extension=new FollowUp((Recovery)extension);
                return false;
            }
            extension=null;
            return true;
        }
        if(!ordinaryStep(limit)) return false;
        if(trace!=null) record(best==null?"NO_WIN":refined || requested?"CONTINUATION":
                best.turns==0?"SINGLE_TURN":!highResourceLoss()?"BELOW_THRESHOLD":"REFINE",null,-1);
        if(best==null) {
            if(!finished || !regular.truncated || generated<REUSE_CANDIDATES) return true;
            extension=new Recovery();
        } else {
            if(!shouldRefine()) return true;
            refined=true;
            extension=new Refinement();
        }
        return false;
    }
    /** Offline experiments use an absolute candidate ceiling. A false
     * return means the ceiling was reached, never a proof of defeat. */
    public boolean advanceTo(int limit) {
        if(dfs!=null) return dfs.advance(Long.MAX_VALUE,Long.MAX_VALUE,limit);
        if(limit<generated) throw new IllegalArgumentException("Cannot rewind search");
        if(trace!=null) { traceLimit=limit; traceDeadline=Long.MAX_VALUE; }
        if(finished()) return true;
        while(generated<limit) if(step(limit)) return true;
        if(trace!=null) cutoff("CANDIDATE_LIMIT");
        return false;
    }
    /** grantDeadline excludes the reserve for final verification. Each
     * slice can stop in the middle of expanding even a single picker. */
    public boolean advance(long sliceDeadline,long grantDeadline) {
        if(dfs!=null) return dfs.advance(sliceDeadline,grantDeadline,Long.MAX_VALUE);
        if(finished()) return true;
        if(trace!=null) { traceLimit=-1; traceDeadline=grantDeadline; }
        long end=Math.min(sliceDeadline,grantDeadline);
        while(System.nanoTime()<end) {
            for(int i=0;i<8;i++) if(step(Integer.MAX_VALUE)) return true;
        }
        boolean elapsed=grantDeadline!=Long.MAX_VALUE && System.nanoTime()>=grantDeadline;
        if(trace!=null && elapsed) cutoff("DEADLINE");
        return best!=null && elapsed;
    }
}
