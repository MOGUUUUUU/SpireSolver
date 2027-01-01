package sts1solver.fast.vanilla;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import sts1solver.fast.CombatRng;

/**
 * Reachability of a renewable sequence at a player decision. Independent
 * of the victory objective. No card, deck size or relic enables this search.
 * Only legal card plays and their picker decisions are used, never potions
 * or END. Failing to find a witness within the bounds is inconclusive.
 */
public final class InfiniteSearch {
    private static final int DEPTH=64, PAIRS=3, ORDERS=8;
    private final int width,answerLimit;
    private final boolean seekVictory;
    private final LoopDistance distance;
    int expanded;
    long steps;
    State victory;
    List<Move> winningMoves;

    public static final class Result {
        public final List<Move> setup,loop;
        public final List<String> setupNames,loopNames;
        public final int energyDelta,blockDelta,damage;
        public final boolean conditional;
        // The first rotation used the actual random streams. Never publish
        // a state from a permutation tested by the confirmation pass.
        final State after;
        private final int[] serials;

        /** Physical positions can change after a shuffle. */
        public Move play(State state,int index) {
            return locate(state,loop.get(index),serials[index]);
        }

        private Result(Node anchor,Node end,State repeated) {
            setup=moves(null,anchor);
            loop=moves(anchor,end);
            serials=cards(end,loop.size());
            setupNames=names(null,anchor);
            loopNames=names(anchor,end);
            State first=after=end.state;
            energyDelta=repeated.energy-first.energy;
            blockDelta=repeated.player.block-first.player.block;
            int lost=0;
            for(int i=0;i<first.enemies.length;i++)
                lost+=first.enemy(i).hp-repeated.enemy(i).hp;
            damage=lost;
            conditional=damage!=0 || energyDelta!=0 || blockDelta!=0 ||
                    !first.vars.same(repeated.vars);
        }

        private static List<Move> moves(Node stop,Node last) {
            List<Move> list=new ArrayList<>();
            for(Node n=last;n!=stop && n.parent!=null;n=n.parent) list.add(n.move);
            Collections.reverse(list);
            return Collections.unmodifiableList(list);
        }
        private static List<String> names(Node stop,Node last) {
            List<String> list=new ArrayList<>();
            for(Node n=last;n!=stop && n.parent!=null;n=n.parent) list.add(n.name);
            Collections.reverse(list);
            return Collections.unmodifiableList(list);
        }
    }

    private static final class Node implements Comparable<Node> {
        final Node parent;
        final State state;
        final Move move;
        final String name;
        final int[] picked;
        final int depth,id,score;
        Node(Node parent,State state,Move move,String name,int[] picked,int id,int score) {
            this.parent=parent;
            this.state=state.copy();
            this.move=move;
            this.name=name;
            this.picked=picked;
            this.id=id;
            this.score=score;
            depth=parent==null?0:parent.depth+1;
        }
        public int compareTo(Node other) {
            int order=Integer.compare(other.score,score);
            return order!=0?order:Integer.compare(id,other.id);
        }
    }

    // Keep alternatives at each depth, so a long line of free but
    // unproductive plays cannot starve a different start. Scores only
    // order branches. They have no part in confirming a cycle.
    private TreeSet<Node> layer=new TreeSet<>(), next=new TreeSet<>();
    private final List<Move> moves=new ArrayList<>();
    private final Combat sim=new Combat(new State());
    private final State normalized=new State();
    private Node parent;
    private int action,work,answers,preferred;
    private int[] ranks;
    private boolean truncated,done;
    private Result result;
    private Node anchor,end;
    private Node[] sequence;
    private final List<State> entries=new ArrayList<>();
    private final Shuffles shuffles=new Shuffles();
    private int replay,entry,expected;
    private Result witness;

    // Enumerate both outcomes of every two-card shuffle in a lap,
    // including the real one. A larger unresolved shuffle cannot certify
    // an infinite. No forced order ever reaches the live combat/search.
    private static final class Shuffles implements Combat.PairOrder {
        int count,mask;
        public void visit(Pile p) {
            if((mask & (1<<count++))!=0) {
                int tmp=p.a[0]; p.a[0]=p.a[1]; p.a[1]=tmp;
            }
        }
    }

    public InfiniteSearch(State root) {
        this(root,false,null);
    }
    InfiniteSearch(State root,boolean seekVictory,LoopDistance model) {
        if(root==null || root.ended || !root.playerTurn || root.player.hp<=0 || root.live()==0)
            throw new IllegalArgumentException("Expected a live player decision");
        this.seekVictory=seekVictory;
        distance=model==null?new LoopDistance(root):model;
        width=seekVictory?16:96;
        answerLimit=seekVictory?6:24;
        layer.add(new Node(null,root,null,null,null,0,0));
    }
    public int generated() { return work; }
    public Result result() { return result; }
    /** Only a completely exhausted tree with no omitted edge can rule it out. */
    public boolean impossible() { return done && result==null && victory==null && !truncated; }

    /** Absolute candidate ceiling. One decision, including each extra
     * picker answer and each confirmation play, costs one candidate. */
    public boolean advance(int limit) {
        if(limit<work) throw new IllegalArgumentException("Cannot rewind analysis");
        while(!done && work<limit) {
            if(sequence!=null) { confirm(); steps+=sim.kernelSteps; }
            else if(action<moves.size()) { expand(); steps+=sim.kernelSteps; }
            else {
                if(layer.isEmpty()) {
                    if(next.isEmpty()) { done=true; break; }
                    TreeSet<Node> swap=layer; layer=next; next=swap;
                }
                parent=layer.pollFirst();
                expanded++;
                moves.clear();
                BattlePlanner.legalMoves(new Combat(parent.state),moves,true);
                action=!moves.isEmpty() && moves.get(0).kind==Move.END?1:0;
            }
        }
        return done;
    }

    private static boolean live(State s,int turn) {
        return s.turn==turn && s.playerTurn && !s.ended && !s.lost() && s.live()>0;
    }

    private void expand() {
        Move base=moves.get(action);
        Move move=ranks==null?base:base.with(ranks);
        State s=sim.s;
        s.copyFrom(parent.state);
        work++;
        try {
            sim.step(move,true);
            if(seekVictory && s.won()) {
                victory=s;
                winningMoves=new ArrayList<>(Result.moves(null,parent));
                winningMoves.add(move);
                done=true;
                return;
            }
            if(ranks==null) preferred=selection();
            if(live(s,parent.state.turn)) retain(move);
            // A target dying too early can conceal an otherwise repeatable
            // engine. In that case the absence of a witness proves nothing.
            else if(s.live()==0) truncated=true;
        } catch(Combat.Invalid | CombatRng.Unavailable ex) {
            truncated=true;
            preferred=0;
        }
        ranks=sim.choices.next();
        if(ranks!=null && ++answers>=answerLimit) {
            truncated=true;
            ranks=answers==answerLimit && preferred>=answerLimit?new int[]{preferred}:null;
        }
        if(ranks==null) { action++; answers=0; }
    }
    // Optional hand selections have up to 10! survivor orders. Include
    // one selection of basic cards and statuses even when they are at
    // the back of the hand. Encode it in the actual screen's radix.
    private int selection() {
        if(sim.choices.count()!=1 || sim.choices.windows().size()!=1) return 0;
        Choices.Window w=sim.choices.windows().get(0);
        if(!"HAND".equals(w.screen) || w.picked.length!=0) return 0;
        int n=w.offered.length,permutations=1;
        for(int i=2;i<=n;i++) permutations*=i;
        int counts=sim.choices.limit(0)/permutations;
        int picked=0,order=0,scale=1;
        for(int i=0;i<n && picked<counts-1;i++) {
            Face f=sim.s.card(w.offered[i]);
            if(!f.starterStrike && !f.starterDefend && f.type!=Face.STATUS && f.type!=Face.CURSE) continue;
            order+=(i-picked)*scale;
            scale*=n-picked;
            picked++;
        }
        return order*counts+picked;
    }
    private String label(State s,Move move) {
        String name=move.kind==Move.PLAY?s.name(s.hand.a[move.slot]):"选牌";
        if(move.target>=0 && s.live()>1) name+="→"+(move.target+1);
        for(Choices.Window w:sim.choices.windows()) {
            if(w.picked.length==0) continue;
            StringBuilder selected=new StringBuilder();
            for(int pos:w.picked) {
                if(selected.length()>0) selected.append('、');
                selected.append(sim.s.name(w.offered[pos]));
            }
            name+="（"+selected+"）";
        }
        return name;
    }
    private int[] selected() {
        List<Choices.Window> windows=sim.choices.windows();
        if(windows.isEmpty()) return null;
        int size=windows.size();
        for(Choices.Window w:windows) size+=w.picked.length;
        int[] serials=new int[size];
        int i=0;
        for(Choices.Window w:windows) {
            serials[i++]=w.picked.length;
            for(int pos:w.picked) serials[i++]=w.offered[pos];
        }
        return serials;
    }

    private static int rank(State before,State s) {
        int outside=s.draw.n+s.discard.n,total=outside+s.hand.n,ready=0,returns=0;
        for(int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if(f.turnCost!=-2 && (f.free || f.turnCost<=s.energy)) ready++;
            if(!before.hand.contains(f.serial) && s.playedThisTurn.contains(f.serial)) returns++;
        }
        // Keeping a reusable card in hand costs no more than burning
        // it. Otherwise a short block loop with its finisher exhausted
        // wins every comparison against a line that kept the finisher.
        for(int i=0;i<s.exhaust.n;i++) {
            Face f=s.card(s.exhaust.a[i]);
            if(!f.exhaust && !f.starterStrike && !f.starterDefend && f.type!=Face.STATUS && f.type!=Face.CURSE)
                total++;
        }
        return 300*returns-100*total-60*outside+40*Math.min(6,s.energy)+18*ready+
                40*Math.min(0,s.player.hp-before.player.hp);
    }

    private void retain(Move move) {
        State s=sim.s;
        // A loop closes on a resource state, not on a repeated move
        // suffix. Its length and the startup prefix are both unknown.
        Node match=null;
        if(move.kind==Move.PLAY && s.opening==null) {
            for(Node n=parent;n!=null;n=n.parent) {
                if(n.state.count()!=s.count()) break;
                if(n.state.opening==null && compatible(n.state,s)) { match=n; break; }
                if(n.move!=null && n.move.kind!=Move.PLAY) break;
            }
        }
        distance.observe(parent.state,move,s);
        int score=rank(parent.state,s)+distance.priority(s);
        boolean admit=parent.depth+1<DEPTH && (next.size()<width || score>next.last().score);
        if(!admit) truncated=true;
        if(!admit && match==null) return;
        Node node=new Node(parent,s,move,label(parent.state,move),selected(),work,score);
        if(admit) {
            next.add(node);
            if(next.size()>width) { next.pollLast(); truncated=true; }
        }
        if(match!=null) {
            anchor=match;
            end=node;
            sequence=new Node[end.depth-anchor.depth];
            Node cursor=end;
            for(int i=sequence.length-1;i>=0;i--,cursor=cursor.parent) sequence[i]=cursor;
            replay=entry=shuffles.mask=0;
            entries.clear();
            entries.add(end.state);
        }
    }
    private static int[] cards(Node n,int count) {
        int[] ids=new int[count];
        while(count>0) {
            ids[--count]=n.parent.state.hand.a[n.move.slot];
            n=n.parent;
        }
        return ids;
    }
    private static Move locate(State s,Move move,int serial) {
        int slot=s.hand.indexOf(serial);
        if(slot<0) return null;
        return slot==move.slot?move:Move.play(slot,move.target,move.ranks);
    }
    private static boolean compatible(State a,State b) {
        return a.energy<=b.energy && a.player.hp==b.player.hp && a.player.block<=b.player.block &&
                a.player.powers.same(b.player.powers) &&
                a.stance.equals(b.stance) && a.draw.same(b.draw) && a.discard.same(b.discard) &&
                a.exhaust.same(b.exhaust) && a.relics.same(b.relics) && sameHand(a.hand,b.hand);
    }
    private static boolean sameHand(Pile a,Pile b) {
        if(a.n!=b.n) return false;
        for(int i=0;i<a.n;i++) if(!b.contains(a.a[i])) return false;
        return true;
    }

    // The first return is only a hypothesis. Replay another complete lap
    // from the resulting state. If the cards come back in another order,
    // that order must itself be able to start every possible next lap.
    private void confirm() {
        State s=sim.s;
        State start=entries.get(entry);
        if(replay==0) {
            s.copyFrom(start);
            shuffles.count=0;
        }
        int shuffle=s.shuffle.counter(),target=s.cardRandom.counter();
        int pairs=shuffles.count;
        work++;
        try {
            Node step=sequence[replay];
            int serial=step.parent.state.hand.a[step.move.slot];
            Move play=locate(s,step.move,serial);
            if(play==null) { sim.kernelSteps=0; sequence=null; return; }
            sim.loopShuffles=shuffles;
            sim.step(play,true);
            replay++;
            // Reordering a hand must not silently change what the player
            // is told to select, even when the same answer rank is legal.
            if(!java.util.Arrays.equals(step.picked,selected()) ||
                    !live(s,end.state.turn) || s.opening!=null ||
                    shuffles.count>PAIRS ||
                    s.shuffle.counter()-shuffle!=sim.singletonShuffles+shuffles.count-pairs ||
                    s.cardRandom.counter()-target!=sim.singletonTargets) {
                sequence=null;
                return;
            }
            if(replay<sequence.length) return;
            if(shuffles.mask==0) expected=shuffles.count;
            if(shuffles.count!=expected || !closed(start,s)) { sequence=null; return; }
            if(entry==0 && shuffles.mask==0) witness=new Result(anchor,end,s);
            boolean found=false;
            for(State old:entries) if(s.hand.same(old.hand)) { found=true; break; }
            if(!found) {
                if(entries.size()==ORDERS) { sequence=null; return; }
                entries.add(s.copy());
            }
            replay=0;
            if(++shuffles.mask<(1<<expected)) return;
            shuffles.mask=0;
            if(++entry<entries.size()) return;
            result=witness;
            done=true;
        } catch(Combat.Invalid | CombatRng.Unavailable ex) {
            // The second pass may be illegal even after a physical return.
        } finally {
            sim.loopShuffles=null;
        }
        sequence=null;
    }

    private static boolean sameLast(Pile a,Pile b) {
        return a.n>0 && b.n>0 && a.top()==b.top();
    }

    // Normalize only the portrait of a completed lap. Ordinary combat,
    // state identity, random streams and DFS keys stay exact. The enemy
    // can still die or change phase. This is a resource loop, never a win.
    private boolean closed(State a,State b) {
        if(!compatible(a,b) || a.count()!=b.count() || a.powers!=b.powers ||
                !sameLast(a.playedCards,b.playedCards) || !sameLast(a.playedThisTurn,b.playedThisTurn) ||
                a.enemies.length!=b.enemies.length) return false;
        normalized.copyFrom(b);
        State n=normalized;
        n.hand.copyFrom(a.hand);
        // The draw batch belongs to the completed draw action. Each new
        // draw clears it before any card rule reads it.
        n.drawn.copyFrom(a.drawn);
        // Previously played type and physical identity matter on the next
        // play. Play/discard thresholds must have stopped changing first.
        if(a.player.power("Echo Form")>a.played-a.vars.get("echo.used")) return false;
        if(a.discarded==0 && b.discarded>0) return false;
        n.energy=a.energy;
        n.player.block=a.player.block;
        for(int i=0;i<a.enemies.length;i++) {
            if(a.enemy(i).hp<b.enemy(i).hp) return false;
            n.enemy(i).hp=a.enemy(i).hp;
        }
        // All possible permutations were scheduled above. Target rolls
        // had just one live choice. Other streams must match exactly.
        n.shuffle.copyFrom(a.shuffle);
        n.cardRandom.copyFrom(a.cardRandom);
        n.played=a.played;
        n.attacks=a.attacks;
        n.skills=a.skills;
        n.discarded=a.discarded;
        n.playedCombat=a.playedCombat;
        n.playedCards.copyFrom(a.playedCards);
        n.playedThisTurn.copyFrom(a.playedThisTurn);
        // Resource-independent output counters and displayed attack
        // values may grow. Costs, flags and physical identities may not.
        for(String key:CHANNELS) {
            if(b.vars.get(key)<a.vars.get(key)) return false;
            if(a.vars.has(key)) n.vars.put(key,a.vars.get(key));
            else n.vars.remove(key);
        }
        for(int i=1;i<=a.count();i++) {
            Face f=a.card(i);
            switch(f.kind) {
                case CardIndex.NORMALITY: if(a.played<3) return false; break;
                case CardIndex.FTL: if(a.played<f.magic) return false; break;
                case CardIndex.EVISCERATE:
                    if(b.discarded!=a.discarded && a.discarded<f.cost) return false;
                    break;
                case CardIndex.BODY_SLAM: case CardIndex.BLIZZARD: case CardIndex.THUNDER_STRIKE:
                    if(n.hand.contains(i) && !f.same(n.card(i))) {
                        Face display=n.edit(i);
                        CardRules.refreshCard(n,display,true);
                    }
                    break;
                default: break;
            }
        }
        return a.covers(n,false);
    }
    private static final String[] CHANNELS={"card.Frost","card.Lightning"};
}
