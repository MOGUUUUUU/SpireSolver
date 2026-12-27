package sts1solver.fast;

import java.util.Arrays;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Prove that a potion-free stance duel has no winning line. False includes
 * unknown, unsupported, and a winning branch. The caller must have checked
 * the native rules and independently replayed a complete terminal route.
 */
public final class StanceProof {
    private static final int CACHE_BITS=12;
    private static final int ROUNDS=7;
    private final Input in;
    private final EnemyTurns forecast;
    private CombatKernel kernel;
    private State[] stack;
    private long[] table;
    private int last,limit;
    private long started,nanos;
    private final Frame[] frames=new Frame[ROUNDS];
    /** Attempted actions (including END) and expanded decision states. */
    public int generated,expanded;

    public StanceProof(Input in,EnemyTurns forecast) {
        this.in=in;
        this.forecast=forecast;
    }

    private boolean supports() {
        if(in==null || forecast==null || !stanceDuel(in) || in.blockPotion!=0 || in.strengthPotion!=0 ||
                in.pendingEnergy() || in.branch!=null || in.nextFrame!=null && in.nextFrame!=forecast ||
                in.hp<1 || in.hp>512 || in.enemyHp<1 || in.enemyHp>512 ||
                in.energy<0 || in.energy>6 || in.block<0 || in.block>999 || in.recharge!=3 ||
                in.handSize!=5 || in.vulnerable!=0 || in.strength!=0 || in.dexterity!=0 ||
                in.hand==null || in.draw==null || in.discard==null || in.hand.length>6 ||
                in.hand.length+in.draw.length+in.discard.length>16 ||
                in.stance<NEUTRAL || in.stance>WRATH || in.frames[0]==null ||
                forecast.apply(0)!=in.frames[0]) return false;
        int miracle=0,normal=0;
        for(int[] pile:new int[][]{in.hand,in.draw,in.discard}) for(int id:pile) {
            if(id<=0 || id>=16 || in.cards[id]==null) return false;
            Card c=in.cards[id];
            switch(c.kind) {
                case MIRACLE:
                    if(++miracle>1 || pile!=in.hand || c.magic<1 || c.magic>2 || c.cost!=0 ||
                            c.hit!=0 || c.block!=0 || !c.skill || c.aimed) return false;
                    continue;
                case ETHEREAL: case INERT:
                    if(c.cost>=0) return false;
                    if(c.kind==ETHEREAL) continue;
                    break;
                case DEFEND: case VIGILANCE:
                    if(!c.skill || c.aimed || c.block<1 || c.block>32 || c.hit!=0 || c.cost<1 || c.cost>3)
                        return false;
                    break;
                case STRIKE: case ERUPTION:
                    if(c.skill || !c.aimed || c.hit<=0 || c.hit>100 || c.block!=0 || c.cost<1 || c.cost>3)
                        return false;
                    break;
                default: return false;
            }
            normal++;
        }
        return normal>=5;
    }

    public boolean noWin() {
        return noWin(360000,60000000L);
    }

    public boolean noWin(int maxActions,long budgetNanos) {
        started=System.nanoTime();
        nanos=budgetNanos;
        limit=maxActions;
        generated=expanded=0;
        if(limit<=0 || nanos<=0 || !supports() || (last=horizon())<0) return false;
        table=new long[4<<CACHE_BITS];
        kernel=new CombatKernel(in);
        stack=new State[ROUNDS*7+1];
        for(int i=1;i<stack.length;i++) stack[i]=new State();
        return prove(kernel.root(),0) && System.nanoTime()-started<nanos;
    }

    // Find a forced last decision round. Every turn grant the best k shields
    // in the entire deck, even if they cannot be drawn together or afforded.
    // Every real shield incurs Enrage, while we waive all other Enrage and
    // the extra damage for ending in Wrath. Track the least possible loss at
    // each cumulative shield count. Failure to force death proves nothing.
    private int horizon() {
        int[] shields=new int[16];
        int n=0;
        for(int[] pile:new int[][]{in.hand,in.draw,in.discard})
            for(int id:pile) if(in.cards[id].block>0) shields[n++]=in.cards[id].block;
        Arrays.sort(shields);
        int[] now=new int[frames.length*6+1],next=new int[now.length];
        int limit=0;
        for(int r=0;r<frames.length;r++) {
            Frame f=frames[r]=frame(r);
            if(f==null || f.enrage!=frames[0].enrage) return -1;
            Arrays.fill(next,in.hp);
            int cap=Math.min(n,r==0?in.hand.length:5),best=in.hp;
            for(int prior=0;prior<=limit;prior++) if(now[prior]<in.hp) {
                int block=r==0?in.block:0;
                for(int k=0;k<=cap;k++) {
                    if(k>0) block+=shields[16-k];
                    int raw=f.attacks[0]+(prior+k)*f.enrage;
                    int cost=now[prior]+Math.max(0,raw*(f.vulnerable>0?3:2)/2-block);
                    if(cost<next[prior+k]) next[prior+k]=cost;
                    best=Math.min(best,cost);
                }
            }
            if(best>=in.hp) return r;
            int[] swap=now; now=next; next=swap;
            limit+=cap;
        }
        return -1;
    }

    // At a round boundary block and energy have reset. AI, intent and
    // player powers depend only on the round. Equal card faces are kept in
    // their physical order until that order can no longer affect a draw.
    // If a healthier player facing a weaker enemy cannot win, this branch
    // cannot win either. Siblings reach the same round only after returning
    // from the earlier proof. A limit or an unknown stops the whole traversal.
    private boolean dominated(State s) {
        long piles=s.hand,first=0,second=0;
        int need=(last-s.round)*5;
        int size=s.discard;
        for(long h=s.hand;h!=0;h>>>=4) {
            int kind=in.cards[(int)h&15].kind;
            if(kind!=MIRACLE && kind!=ETHEREAL) size++;
        }
        if(need>10 || need>s.draw+size || s.draw>=5 && need>s.draw) {
            piles|=s.d0<<(4*s.n) | s.x0<<(4*(s.n+s.draw));
        } else {
            // Either no shuffle or a single one at the end of THIS turn.
            // A later shuffle would also depend on the next turn's plays.
            // Group cards already fixed by their future hand. The empty
            // slots in those hands refer to the same remaining permutation
            // indices, filled identically by playing this ordered hand alike.
            byte[] order=need>s.draw?kernel.order(s.shuffle,size):null;
            for(int i=0;i<need;i++) {
                int id;
                if(i<s.draw) id=s.draw(s.draw-1-i);
                else {
                    int index=order[size-1+s.draw-i];
                    if(index>=s.discard) continue;
                    id=s.discarded(index);
                }
                if(i<5) first+=1L<<(4*id);
                else second+=1L<<(4*id);
            }
            if(order==null) {
                piles=0;
                for(long h=s.hand;h!=0;h>>>=4) piles+=1L<<(4*(h&15));
            }
        }
        // At least five cards in hand, at most sixteen active, six prior
        // shuffles and 6*6*3 extra Strength. Each field fits its slot.
        long key=s.n | s.draw<<4 | s.discard<<8 | s.shuffle<<12 | s.round<<16 | s.stance<<20 | s.anger<<22;
        long z=(piles+first*37+second*137)*0x9e3779b97f4a7c15L+key;
        int i=(int)(((z^(z>>>29))*0xbf58476d1ce4e5b9L)>>>(64-CACHE_BITS))*4;
        long old=table[i+3];
        if((old&0xffffffffL)==key && table[i]==piles && table[i+1]==first && table[i+2]==second &&
                (old>>>48)<=s.loss &&
                (old>>>32&0xffff)<=s.hp) return true;
        table[i]=piles;
        table[i+1]=first; table[i+2]=second;
        table[i+3]=key | (long)s.loss<<48 | (long)s.hp<<32;
        return false;
    }

    private Frame frame(int round) {
        if(round>=MAX_TURNS) return null;
        Frame f=forecast.apply(round);
        if(f==null || in.frames[round]!=null && f!=in.frames[round] || f.sleeping || f.spores!=0 ||
                f.status[0]!=0 || f.armor[0]!=0 || f.weak!=0 || f.frail!=0 || f.strength!=0 ||
                f.dexterity!=0 || f.enrage<1 || f.enrage>3 || f.attacks[0]<=0 || f.attacks[0]>128)
            return null;
        return f;
    }

    // Grant every remaining attack and block for free, in the best order,
    // even when those plays cannot coexist. Do not carry the extra Enrage
    // into later turns. Outside a known draw prefix we cannot conclude.
    private boolean doomed(State s) {
        int player=in.hp-s.loss,enemy=s.hp,block=s.block,draw=s.draw;
        boolean canWrath=s.stance==WRATH,mustWrath=canWrath;
        long hand=s.hand;
        for(int r=s.round;;r++) {
            Frame f=frames[r];
            int attacks=0,eruption=0;
            boolean vigilance=false;
            int vuln=f.vulnerable>0?3:2;
            for(long h=hand;h!=0;h>>>=4) {
                Card c=in.cards[(int)h&15];
                if(c.kind==VIGILANCE) vigilance=true;
                if(c.kind==ERUPTION && (eruption==0 || c.hit<eruption)) eruption=c.hit;
                if(c.kind==STRIKE || c.kind==ERUPTION) attacks+=c.hit;
            }
            if(vigilance) mustWrath=false;
            int mult=vuln*(mustWrath?2:1);
            // floor(base + sum) >= floor(base) + sum(floor(delta)).
            // Thus each skill's optimistic net block can subtract at least
            // the rounded-down Enrage cost without excluding a real play.
            for(long h=hand;h!=0;h>>>=4) {
                Card c=in.cards[(int)h&15];
                if(c.block>0) block+=Math.max(0,c.block-f.enrage*mult/2);
            }
            if(!canWrath && eruption>0) { canWrath=true; enemy+=eruption; }
            enemy-=attacks*(canWrath?2:1);
            if(enemy<=0) return false;
            player-=Math.max(0,(f.attacks[0]+s.anger)*mult/2-block);
            if(player<=0 || r==last) return true;
            if(draw<5) return false;
            draw-=5;
            hand=(s.d0>>>(draw*4))&0xfffffL;
            block=0;
        }
    }

    private boolean spend() {
        return generated<limit && (++generated%1024!=0 || System.nanoTime()-started<nanos);
    }

    private boolean prove(State s,int depth) {
        if(s.hp==0) return false;
        if(doomed(s)) return true;
        expanded++;
        State t=stack[depth+1];
        int prior=0;
        for(int i=0;i<s.n;i++) {
            int id=s.hand(i);
            if(id==prior) continue;
            prior=id;
            Card c=in.cards[id];
            if(c.cost<0 || c.cost>s.energy) continue;
            if(!spend() || !kernel.playCard(s,t,c,i,id,c.aimed?0:-1,-1) || !prove(t,depth+1))
                return false;
        }
        if(!spend()) return false;
        t.copy(s);
        kernel.resolveEnemies(t);
        if(t.loss>=in.hp) return true;
        if(++t.round>last || !kernel.redeal(t,0)) return false;
        Frame next=frames[t.round];
        kernel.beginTurn(t,next);
        return dominated(t) || prove(t,depth+1);
    }
}
