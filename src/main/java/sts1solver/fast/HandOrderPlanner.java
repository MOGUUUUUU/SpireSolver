package sts1solver.fast;

import java.util.PriorityQueue;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Resumable best-first proposal search. An open hand picker is a queued
 * continuation with its own post-draw snapshot and next permutation rank.
 * Only completed choices enter the state table. A missing proposal is
 * never a proof of defeat, even if the bounded frontier has drained.
 */
public final class HandOrderPlanner {
    public static final class Plan {
        public final int[] moves;
        public final long[] answers;
        public final int loss,potions,round,generated,expanded,slots;
        private Plan(Node win,int generated,int expanded) {
            this.generated=generated;
            this.expanded=expanded;
            slots=win==null?0:win.usedSlots();
            if(win==null) {
                moves=null;
                answers=null;
                loss=potions=round=Integer.MAX_VALUE;
                return;
            }
            loss=win.loss;
            potions=win.used;
            round=win.round;
            moves=new int[win.depth];
            answers=new long[win.depth];
            for(int i=win.depth-1;i>=0;i--) {
                moves[i]=win.move;
                answers[i]=win.answer;
                win=(Node)win.parent;
            }
        }
    }
    private static final int MAX_STATES=65536, CHUNK=8;
    private static final class Node extends State {
        int move,depth,window,cursor,serial;
        long answer;
        @Override public int compareTo(State other) {
            int d=Integer.compare(rank,other.rank);
            return d!=0?d:Integer.compare(serial,((Node)other).serial);
        }
    }
    private final HandOrderKernel kernel;
    private final Input in;
    private final State root;
    private final PriorityQueue<Node> open=new PriorityQueue<>();
    private final int[] moves=new int[HandOrderKernel.MAX_MOVES];
    private final Node[] seen=new Node[16384];
    private Node active,win,scratch=new Node();
    private int generated,expanded,states,sequence,stop;
    private boolean truncated,capped;

    public HandOrderPlanner(HandOrderKernel kernel) {
        this.kernel=kernel;
        in=kernel.in;
        root=kernel.root();
        Node n=new Node();
        n.copy(root);
        n.rank=rank(n);
        enqueue(n);
    }
    public int generated() { return generated; }
    public int expanded() { return expanded; }
    public boolean finished() { return capped || active==null && open.isEmpty(); }
    public boolean truncated() { return truncated; }
    public Plan route() { return new Plan(win,generated,expanded); }

    private void enqueue(Node n) {
        n.serial=sequence++;
        open.add(n);
    }
    private int price(State n) {
        return kernel.belt==null?in.potionExpectedHp*n.used:kernel.belt.price(n.drinks);
    }
    private boolean improves(State n) {
        if(win==null) return true;
        return VictoryOrder.HP_FIRST.compare(in.victoryLoss(n.loss),price(n),n.used,0,n.round,
                in.victoryLoss(win.loss),price(win),win.used,0,win.round)<0;
    }
    private boolean duplicate(Node n) {
        int k=(n.bucket() ^ n.hp ^ n.armor*31 ^ n.block*127 ^ n.energy*47)&(seen.length-1);
        for(Node p=seen[k];p!=null;p=(Node)p.next) {
            if(p.hp==n.hp && p.armor==n.armor && p.loss==n.loss && p.block==n.block
                    && p.aiRolls==n.aiRolls && p.sameFuture(n)) return true;
        }
        n.next=seen[k];
        seen[k]=n;
        return false;
    }
    // A hint only. No branch is ruled out by projected incoming damage,
    // future strength, enemy HP, the hand's contents or the queue score.
    private int rank(State s) {
        int hp=0,incoming=0;
        for(int j=0;j<in.enemies;j++) if(s.enemy(j)>0) {
            hp+=s.enemy(j);
            int hit=s.intent.attacks[j];
            if(hit>0) incoming+=(hit+s.anger)*(s.enemyWeak(j)>0?3:4)*
                    (s.playerVulnerable()>0?3:2)*(s.stance==WRATH?2:1)/8;
        }
        int damage=Math.max(0,incoming-s.block);
        // Consider the damage already affordable in hand. This gives a
        // strength drink followed by several hits a chance before spending
        // the energy on unbuffed attacks. Only a hint, even for one enemy.
        if(kernel.belt!=null && kernel.belt.satisfied(s.drinks)) {
            int energy=s.energy,available=0;
            for(int i=0;i<s.n;i++) {
                Card card=in.cards[s.hand(i)];
                if(card.hit<=0 || card.cost<0 || card.cost>energy) continue;
                energy-=card.cost;
                available+=CombatKernel.attackUnits(s,card)/4;
            }
            if(available>=hp) return (s.loss+price(s))*16+hp-512;
        }
        if(kernel.belt!=null && Integer.bitCount(kernel.belt.slots())>1) {
            if(in.orichalcum && s.block==0) damage=Math.max(0,damage-6);
            // Multiple drink orders compete with the first few attacks in
            // the bounded queue. Credit recurring stats for up to four
            // turns and let damage dealt compete with already sunk HP.
            // Keep temporary stats out of this credit. Only improves()
            // compares completed routes, using the full configured price.
            int turns=Math.min(4,(hp+15)/16);
            int growth=0;
            for(int mask=s.usedSlots();mask!=0;mask&=mask-1) {
                int slot=Integer.numberOfTrailingZeros(mask);
                NumericBelt.Kind kind=kernel.belt.kind(slot);
                if(kind==NumericBelt.Kind.STRENGTH || kind==NumericBelt.Kind.DEXTERITY ||
                        kind==NumericBelt.Kind.FOCUS && in.slots>0)
                    growth+=Math.min(kernel.belt.price(1<<slot),turns*kernel.belt.potency(slot));
            }
            return hp*24+(s.loss+price(s)-growth)*16+damage*12+
                    s.round*8-Math.min(5,s.energy)*6-s.n;
        }
        return hp*12+(s.loss+price(s))*40+damage*7+
                s.round*8-Math.min(5,s.energy)*6-s.n;
    }
    private void accept(Node from,int move,long answer) {
        Node n=scratch;
        if(n.loss>=in.hp || !improves(n)) return;
        if(n.hp==0) {
            if(in.forced && n.used==0 || kernel.belt!=null && !kernel.belt.satisfied(n.drinks)) return;
            win=n;
        } else {
            if(duplicate(n)) return;
            n.rank=rank(n);
            enqueue(n);
            states++;
        }
        n.parent=from;
        n.depth=from.depth+1;
        n.move=move;
        n.answer=answer;
        scratch=new Node();
    }
    private State source() { return active.depth==0?root:active; }
    private void beginMove() {
        int move=moves[active.cursor++];
        int window=kernel.prepare(source(),scratch,move);
        if(window<0) { truncated=true; return; }
        if(window==0) { accept(active,move,0); return; }
        Node choice=scratch;
        scratch=new Node();
        choice.parent=active;
        choice.depth=active.depth+1;
        choice.move=move;
        choice.window=window;
        choice.rank=active.rank+1;
        enqueue(choice);
    }
    private void choose() {
        long answer=HandOrderKernel.answer(active.window,active.cursor++);
        scratch.copy(active);
        if(kernel.finish(scratch,active.move,answer)) accept((Node)active.parent,active.move,answer);
        else truncated=true;
    }

    /**
     * Charge one unit per attempted move or picker result. A true return
     * means a better proposal is ready or no more work can be scheduled.
     * Calling again continues with the same frontier and incumbent.
     */
    public boolean advance(int work) {
        Node prior=win;
        while(work>0 && !finished()) {
            if(active==null) {
                active=open.remove();
                if(!improves(active)) { active=null; continue; }
                if(active.window==0) {
                    expanded++;
                    stop=kernel.moves(source(),moves);
                } else stop=Math.min(HandOrderKernel.count(active.window),active.cursor+CHUNK);
            }
            while(work>0 && active.cursor<stop) {
                if(active.window==0) beginMove(); else choose();
                generated++;
                work--;
                if(states+open.size()>=MAX_STATES) { truncated=capped=true; return true; }
            }
            if(active.cursor==stop) {
                if(active.window!=0 && active.cursor<HandOrderKernel.count(active.window)) {
                    // Give the first few choices and their successors a
                    // chance before revisiting an enormous answer space.
                    active.rank+=CHUNK;
                    enqueue(active);
                }
                active=null;
            }
        }
        return prior!=win || finished();
    }
}
