package sts1solver.fast.vanilla;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import sts1solver.fast.CombatRng;
import sts1solver.fast.TurnPlanner;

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
    private static final class Path {
        final Path prior;
        final Move move;
        final int length;
        Path(Path parent,Move selected) {
            prior=parent; move=selected;
            length=parent==null?1:parent.length+1;
        }
    }
    public static final class Result {
        public final int hp,turns,price,used,loss,turn;
        public final List<Move> moves;
        private Result(State root,State state,Path path) {
            hp=state.player.hp; loss=root.player.hp-hp; turn=state.turn;
            turns=turn-root.turn; price=state.potionPrice; used=state.consumed;
            Move[] route=new Move[path.length];
            for(Path link=path;link!=null;link=link.prior) route[link.length-1]=link.move;
            moves=Collections.unmodifiableList(Arrays.asList(route));
        }
        private boolean worseThan(State s) {
            int cost=Long.compare((long)price-hp,(long)s.potionPrice-s.player.hp);
            if(cost!=0) return cost>0;
            if(used!=s.consumed) return used>s.consumed;
            if(hp!=s.player.hp) return hp<s.player.hp;
            return turn>s.turn;
        }
        public TurnPlanner.Estimate estimate() { return new TurnPlanner.Estimate(loss,used,turns); }
    }

    private static final class Node {
        final State state=new State();
        final Combat legality=new Combat(state);
        Path path;
        long score;
        int hash;
        Node link;
    }
    /** Bounded minimum heap. Hash buckets only filter candidates. We
     * compare all rule data, physical order and stream words on a hit. */
    private static final class Frontier {
        final Node[] heap,buckets;
        int size;
        boolean truncated;
        final boolean diversify;
        Frontier(int width,boolean diversify) {
            this.diversify=diversify;
            heap=new Node[width];
            buckets=new Node[Integer.highestOneBit(width)*4];
        }
        void clear() {
            Arrays.fill(buckets,null);
            for(int i=0;i<size;i++) {
                heap[i].link=null;
                heap[i].path=null;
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
        void offer(State s,Path parent,Move move,int[] ranks,long score) {
            boolean full=size==heap.length;
            if(full && heap[0].score>=score) { truncated=true; return; }
            if(diversify) {
                int similar=0;
                // This is a beam limit for this pass only, never an
                // equality test. The regular passes still consider every
                // physical order, including identical-looking cards.
                for(int i=0;i<size;i++) if(heap[i].score==score && ++similar>2) {
                    truncated=true;
                    return;
                }
            }
            int hash=s.hash(),bucket=hash&(buckets.length-1);
            for(Node old=buckets[bucket];old!=null;old=old.link)
                if(old.hash==hash && old.state.same(s)) return;
            Node item;
            int pos;
            if(full) {
                truncated=true;
                item=heap[0]; unlink(item);
                pos=0;
                for(int left=1;left<size;left=pos*2+1) {
                    int right=left+1;
                    if(right<size && heap[right].score<heap[left].score) left=right;
                    if(heap[left].score>=score) break;
                    heap[pos]=heap[left];
                    pos=left;
                }
            } else {
                pos=size++;
                item=heap[pos];
                if(item==null) item=new Node();
                while(pos!=0) {
                    int up=(pos-1)>>>1;
                    if(heap[up].score<=score) break;
                    heap[pos]=heap[up];
                    pos=up;
                }
            }
            heap[pos]=item;
            item.link=buckets[bucket]; buckets[bucket]=item;
            item.hash=hash;
            item.state.copyFrom(s);
            item.score=score;
            // The selection cursor is owned by the planner. Freeze its
            // current digits only when this state enters the beam.
            item.path=move==null?null:new Path(parent,ranks==null?move:move.with(ranks));
        }
    }
    private final State root,scratch=new State();
    private final boolean canGrow,longFight;
    private boolean setup,rescue,rescued,primaryWin,shorten;
    private int passes,scalingPasses,rescueWork,shortenStart;
    private final Combat apply=new Combat(scratch);
    private final ArrayList<Move> moves=new ArrayList<>();
    private Frontier layer,next,ends;
    private int index,action,depth,round,pass=-1,answers;
    private int[] ranks;
    private boolean truncated,finished,passDone,requested;
    private Result best;
    private int generated,expanded,invalid,deferred,grantStart;
    private long steps;
    private String firstFailure="";
    private int incoming(Unit u) {
        if(u.attack<0 || !u.alive() || u.power("Poison")>=u.hp) return 0;
        return apply.incoming(u,u.attack)*Math.max(1,u.hits);
    }

    public BattlePlanner(State state) {
        if(state==null || state.ended || state.player.hp<=0 ||
                state.enemies.length==0 || state.turn<1) throw new IllegalArgumentException("Invalid combat root");
        root=state.copy();
        boolean growth=false;
        for(int i=1;i<=root.count();i++) if(root.card(i).kind==CardIndex.FEED) growth=true;
        for(int i=0;i<root.potions.length;i++)
            if(root.policy[i]>=0 && "Fruit Juice".equals(root.potions[i])) growth=true;
        canGrow=growth;
        int pool=0;
        for(Unit u:root.enemies) if(u.alive() || u.halfDead) pool+=u.hp;
        longFight=pool>=150;
        begin();
    }
    public int generated() { return generated; }
    public int expanded() { return expanded; }
    public long steps() { return steps; }
    public int invalid() { return invalid; }
    public int deferred() { return deferred; }
    public int pass() { return passes; }
    public int depth() { return round; }
    public String failure() { return firstFailure; }
    public Result best() { return best; }
    public boolean finished() { return finished; }
    public State initial() { return root.copy(); }

    private void begin() { begin(false); }
    private void begin(boolean fasterFinish) {
        // Long fights get a small, independent pass for scaling. Keep
        // the existing frontier schedule and incumbent intact: it is
        // often better not to play a setup power in a short race.
        // Allow both fast passes to finish first. A slower zero-loss
        // victory in the scaling pass must not mask a shorter one.
        shorten=fasterFinish;
        if(shorten) shortenStart=generated;
        setup=!shorten && longFight && pass==1 && scalingPasses<2;
        if(setup) scalingPasses++;
        // Only a failed opening search gets this small extra pass.
        // A wide beam can fill up with permutations of the same
        // all-in play, then have no damage left after a shuffle.
        rescue=!setup && pass==1 && best==null && !rescued;
        if(rescue) rescued=true;
        int width=shorten?WIDTH[2]:rescue?48:setup?28:WIDTH[++pass];
        passes++;
        layer=new Frontier(width,rescue);
        next=new Frontier(width,rescue);
        ends=new Frontier(width,rescue);
        layer.offer(root,null,null,null,0);
        index=layer.size-1; action=depth=round=0;
        truncated=passDone=false;
        moves.clear();
        ranks=null; answers=0;
    }
    public void resume() {
        if(finished) throw new IllegalStateException("Numeric work is exhausted");
        if(passDone) begin();
        requested=true; grantStart=generated; rescueWork=0;
    }

    // The integer heuristic only orders incomplete positions. Every win,
    // even a very expensive one, is ranked by the exact session objective.
    private long rank(boolean boundary) {
        State s=scratch;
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
            threat+=incoming(u);
        }
        int block=p.block+p.power("Metallicize")+p.power("Plated Armor");
        if(s.relic("Orichalcum") && p.block==0) block+=6;
        int orbDamage=0;
        for(int i=0;i<s.orbCount;i++) {
            Orb orb=s.orbs[i];
            if("Frost".equals(orb.id)) block+=Math.max(0,2+p.power("Focus"));
            if("Lightning".equals(orb.id)) orbDamage+=Math.max(0,3+p.power("Focus"))*(p.has("Electro")?live:1);
            if("Dark".equals(orb.id)) orbDamage+=orb.value/4;
        }
        int missing=p.has("IntangiblePlayer")?0:Math.max(0,threat-block);
        int danger=Math.max(0,missing-p.hp+1);
        int growth=6*p.power("Strength")+5*p.power("Dexterity")+7*p.power("Focus")+
                7*p.power("Demon Form")+6*p.power("Noxious Fumes")+4*p.power("After Image")+
                10*p.power("Echo Form")+7*p.power("Buffer")+3*p.power("Ritual")+
                (p.has("Barricade")?Math.min(30,p.block):0)+5*p.power("IntangiblePlayer")+
                3*p.power("Next Turn Block")+3*p.power("Energized")+3*p.power("EnergizedBlue");
        if(setup) {
            int horizon=Math.max(0,Math.min(8,left/45));
            int scaling=Math.min(22,p.power("Strength"))+p.power("Focus")+p.power("Dexterity");
            int repeating=4*p.power("Demon Form")+p.power("Noxious Fumes")+
                    p.power("Echo Form")+p.power("After Image")+p.power("Ritual");
            growth+=horizon*(2*scaling+3*repeating);
            if(s.relic("Ice Cream")) growth+=Math.min(12,s.energy)*3;
            if(live>1) growth-=live*25;
        }
        int value=p.hp-s.potionPrice;
        int required=Integer.bitCount(s.required&~s.used);
        int weight=shorten?16:setup?(scalingPasses==1?16:31):(pass%3==0?16:pass%3==1?31:23);
        int debt=(p.power("Vulnerable")+p.power("Frail")+p.power("Weakened"))*3;
        int position=debuff+growth+orbDamage
                -(live*9+debt+left+defense/3);
        long score=32L*value-8L*s.consumed-130L*required+
                (pass%3==2?9L:5L)*position;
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
        return score;
    }

    private void enumerate(Node parent) {
        expanded++;
        moves.clear(); action=0;
        State s=parent.state;
        if(s.opening!=null) { moves.add(SELECT); return; }
        // Legality reads only this branch, before any sibling is applied.
        Combat c=parent.legality;
        moves.add(Move.END_TURN);
        for(int slot=0;slot<s.hand.n;slot++) {
            Face f=s.card(s.hand.a[slot]);
            if(!f.aimed()) {
                if(c.canPlay(slot,-1)) moves.add(action(PLAYS,slot,-1));
            } else for(int i=0;i<s.enemies.length;i++)
                if(c.canPlay(slot,i)) moves.add(action(PLAYS,slot,i));
        }
        for(int slot=0;slot<s.potions.length;slot++) {
            if(s.potions[slot]==null || s.policy[slot]<0) continue;
            if(!ItemRules.targeted(s.potions[slot])) {
                if(c.canDrink(slot,-1)) moves.add(action(DRINKS,slot,-1));
            } else for(int i=0;i<s.enemies.length;i++)
                if(c.canDrink(slot,i)) moves.add(action(DRINKS,slot,i));
        }
    }
    private void layerDone() {
        truncated|=next.truncated || ends.truncated;
        if(next.size!=0 && depth+1<(setup?18:LENGTH[pass])) {
            Frontier old=layer; layer=next; next=old; next.clear(); depth++;
        } else {
            if(next.size!=0) truncated=true;
            next.clear();
            if(ends.size==0 || ++round>=(setup?26:TURNS[pass])) {
                truncated|=ends.size!=0;
                passDone=true;
                finished=!truncated || pass+1==WIDTH.length;
                return;
            }
            Frontier old=layer; layer=ends; ends=old; ends.clear(); depth=0;
        }
        index=layer.size-1;
        moves.clear();
    }
    private void advanceOne() {
        if(index<0) { layerDone(); return; }
        Node parent=layer.heap[index];
        if(moves.isEmpty()) enumerate(parent);
        Move base=moves.get(action);
        generated++;
        if(rescue) rescueWork++;
        scratch.copyFrom(parent.state);
        try {
            apply.expand(base,ranks);
            if(scratch.won()) {
                if(!rescue) primaryWin=true;
                if(best==null || best.worseThan(scratch))
                    best=new Result(root,scratch,new Path(parent.path,ranks==null?base:base.with(ranks)));
            } else if(!scratch.ended && !scratch.lost()) {
                boolean boundary=scratch.turn!=parent.state.turn;
                (boundary?ends:next).offer(scratch,parent.path,base,ranks,rank(boundary));
            }
        } catch(Combat.Invalid | CombatRng.Unavailable invalidBranch) {
            if(invalid++==0) firstFailure=invalidBranch.getMessage();
            truncated=true;
        } finally { steps+=apply.kernelSteps; }
        ranks=apply.choices.nextCursor(ranks);
        if(ranks!=null && ++answers>=(setup?20:ANSWERS[pass])) {
            deferred++; truncated=true; ranks=null;
        }
        if(ranks==null) {
            answers=0;
            if(++action==moves.size()) {
                index--; action=0;
                moves.clear();
            }
        }
    }
    private boolean highQuality() {
        return !canGrow && best!=null && best.hp>=root.player.maxHp && best.used==Integer.bitCount(root.required)
                && best.price==0;
    }
    private boolean deliver() {
        if(finished) return true;
        if(best==null) return false;
        if(!requested && highQuality()) return true;
        // A rescue win should not end the regular search before the
        // pass which previously produced a stronger line. The elapsed
        // time limit still covers all work, including the rescue.
        int effort=generated-grantStart-(requested?0:rescueWork);
        // Keep the strongest incumbent throughout. The wide attack
        // pass is especially valuable against scaling enemies. A fourth
        // pass gets a better balance of early block and setup. A caller
        // may still suspend between any two candidates.
        int limit=requested?300000:280000;
        return passDone && (requested || primaryWin && pass>=3 || effort>=limit) ||
                effort>=limit && round>=Math.min(best.turns,4);
    }
    /** grantDeadline excludes the reserve for final verification. Each
     * slice can stop in the middle of expanding even a single picker. */
    public boolean advance(long sliceDeadline,long grantDeadline) {
        if(finished) return true;
        while(System.nanoTime()<sliceDeadline) {
            for(int i=0;i<8;i++) {
                if(passDone) {
                    if(deliver()) return true;
                    begin();
                }
                advanceOne();
                // A scaling line can finish at full health but waste turns
                // building up. Reconsider fast attacks with a wider beam,
                // keeping that win and the remaining regular pass schedule.
                if(!requested && setup && best!=null && best.turns>=2 && highQuality()) {
                    begin(true);
                    continue;
                }
                if(shorten) {
                    if(!passDone && round<best.turns && generated-shortenStart<30000) continue;
                    passDone=true;
                    return true;
                }
                if(deliver()) return true;
            }
        }
        return best!=null && grantDeadline!=Long.MAX_VALUE && System.nanoTime()>=grantDeadline;
    }
}
