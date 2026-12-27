package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Alternate decision boundary for fights with a hand picker. A move still
 * identifies the played slot, face and target. Its answer describes one
 * physical outcome of the picker, including the order of the cards left
 * behind. Choices are unranked on demand, never materialized as an n! list.
 *
 * The kernel owns the input's unused card slots. Keep the same kernel when
 * decoding a route. The adapter must exclude unmodelled discard, exhaust and
 * card-movement triggers and temporary costs other than freeToPlayOnce.
 */
public final class HandOrderKernel {
    public static final int PREPARED=50, PURITY=51, MADNESS=52, FORETHOUGHT=53;
    public static final int CHIP=13, BURN=65;
    public static final int MAX_MOVES=CombatKernel.MAX_MOVES+3*NumericBelt.SLOTS;
    private static final int[] FACT={1,1,2,6,24,120,720,5040,40320,362880,3628800};
    private static final int FREE=1<<12, OPEN=1<<13;
    private static final long MARK=1L<<48;
    final Input in;
    private final CombatKernel core;
    final NumericBelt belt;
    private final boolean fastConfirm,chip,burns;
    private final int[] variants=new int[64], attributes=new int[16];
    private final State scratch=new State(), fading=new State();
    private static final class ChipRoot extends State {}

    public HandOrderKernel(Input in,boolean fastConfirm,boolean gamblingChip) {
        this(in,fastConfirm,gamblingChip,null);
    }
    public HandOrderKernel(Input in,boolean fastConfirm,boolean gamblingChip,NumericBelt belt) {
        this.belt=belt;
        burns=in.contains(BURN);
        this.in=in;
        core=new CombatKernel(in);
        this.fastConfirm=fastConfirm;
        chip=gamblingChip;
        for(int i=1;i<16;i++) if(in.cards[i]!=null) attributes[i]=variants[i]=i;
    }
    public int base(int id) { return attributes[id]&15; }
    public boolean mad(int id) { return (attributes[id]&16)!=0; }
    public boolean once(int id) { return (attributes[id]&32)!=0; }

    /** A permanent cost reduction and a one-use waiver are independent.
     * Exhaustion of the token space rejects just this transition. */
    public int variant(int id,boolean mad,boolean once) {
        int base=base(id);
        if(base==0) return 0;
        int key=base | (mad?16:0) | (once?32:0);
        if(variants[key]!=0) return variants[key];
        Card c=in.cards[base];
        if(c.cost<=0) return 0;
        for(int i=15;i>0;i--) if(in.cards[i]==null) {
            in.cards[i]=new Card(c.kind,0,c.hit,c.block,c.magic,c.aimed,c.skill);
            attributes[i]=key;
            return variants[key]=i;
        }
        return 0;
    }

    public State root() {
        State s=core.root();
        if(!chip) return s;
        State start=new ChipRoot();
        start.copy(s);
        return start;
    }
    public int moves(State s,int[] out) {
        if(out.length<MAX_MOVES) throw new IllegalArgumentException("Short move buffer");
        if(s.hp==0 || s.loss>=in.hp) return 0;
        if(s instanceof ChipRoot) { out[0]=CHIP; return 1; }
        int n=0;
        if(belt!=null) n=belt.moves(s,in.enemies,out);
        else if(s.used==0) {
            if(in.utilityPotion()) out[n++]=code(POTION,0,-1,-1,0);
            else if(in.fire>0) for(int j=0;j<in.enemies;j++)
                if(s.enemy(j)>0) out[n++]=code(POTION,0,j,-1,0);
        }
        for(int i=0;i<s.n;i++) {
            int id=s.hand(i);
            Card c=in.cards[id];
            if(!playable(c,s.energy)) continue;
            int last=c.kind==SCRY?CombatKernel.scryChoices(s,c):0;
            for(int j=c.aimed?0:-1;j<(c.aimed?in.enemies:0);j++) {
                if(j>=0 && s.enemy(j)==0) continue;
                for(int k=-1;k<last;k++) out[n++]=code(i,id,j,k,0);
            }
        }
        out[n++]=END;
        return n;
    }
    private static boolean playable(Card c,int energy) {
        return CombatKernel.playable(c,energy) || c!=null && c.kind>=PREPARED && c.kind<=FORETHOUGHT
                && c.cost>=0 && c.cost<=energy && c.skill && !c.aimed;
    }

    /** Offset zero is the next card. A negative index -1-i identifies
     * discard slot i, even when adjacent cards have identical faces. */
    public int drawIndex(State from,int offset) {
        if(offset<0) return Integer.MIN_VALUE;
        if(offset<from.draw) return from.draw-1-offset;
        offset-=from.draw;
        if(offset>=from.discard || from.shuffle>=in.seeds.length) return Integer.MIN_VALUE;
        return -1-core.order(from.shuffle,from.discard)[from.discard-1-offset];
    }
    /** Physical sources in the window before any clicks. Slots >=0 refer
     * to the old hand. -1 is the first new draw, -2 the second. */
    public int offered(State from,int move,int[] out) {
        if(prepare(from,scratch,move)<=0) return 0;
        int n=0;
        for(int i=0;i<from.n;i++) if(i!=index(move)) out[n++]=i;
        for(int i=1;n<scratch.n;i++) out[n++]=-i;
        return n;
    }

    // Packed descriptor for a single window. A zero descriptor is an
    // ordinary action or an automatic choice. Negative means invalid.
    private int window(int n,int min,int max) {
        boolean auto=fastConfirm && min==1 && max==1;
        return OPEN | (auto?0:FREE) | n | min<<4 | Math.min(max,n)<<8;
    }
    public int choices(State from,int move) { return count(prepare(from,scratch,move)); }
    public long answer(State from,int move,int rank) {
        return answer(prepare(from,scratch,move),rank);
    }
    static int count(int w) {
        if(w<=0) return w+1;
        int n=w&15;
        if((w&FREE)==0) return n;
        return FACT[n]*(((w>>>8)&15)-((w>>>4)&15)+1);
    }
    static long answer(int w,int rank) {
        if(rank<0 || rank>=count(w)) throw new IndexOutOfBoundsException("Invalid picker rank");
        if(w==0) return 0;
        int n=w&15,min=(w>>>4)&15,range=((w>>>8)&15)-min+1;
        int picked=min+rank%range;
        rank/=range;
        // Least significant digit is the first pick. Every ordered pick
        // sequence with the untouched remainder precedes its permutations.
        long order=MARK | (long)n<<44 | (long)picked<<40;
        long slots=0x9876543210L;
        for(int i=0;i<n;i++) {
            int pos=rank%(n-i);
            rank/=n-i;
            long low=(1L<<(4*pos))-1;
            order|=(slots>>>(4*pos)&15)<<(4*i);
            slots=(slots&low) | (slots>>>4&~low);
        }
        return order;
    }
    public static int size(long a) { return (int)(a>>>44)&15; }
    public static int picked(long a) { return (int)(a>>>40)&15; }
    private static int atSlot(long a,int i) { return (int)(a>>>(4*i))&15; }
    /** Index in the original window, prior to any reorder clicks. */
    public static int pick(long a,int i) { return atSlot(a,i); }
    /** Keep the longest increasing prefix of survivors. Selecting and
     * cancelling each later survivor once appends it to the hand. */
    public static int moved(long a) {
        int n=size(a);
        for(int i=picked(a)+1;i<n;i++) if(atSlot(a,i)<atSlot(a,i-1)) return n-i;
        return 0;
    }
    public static int move(long a,int i) { return atSlot(a,size(a)-moved(a)+i); }
    /** Current click position of a card to select and cancel. */
    public static int moveSlot(long a,int i) {
        int k=move(a,i),pos=k;
        for(int j=0;j<i;j++) if(move(a,j)<k) pos--;
        return pos;
    }
    /** Slot after all cancellations and before the first final pick. */
    public static int slot(long a,int i) {
        int k=pick(a,i),pos=k;
        for(int j=size(a)-moved(a);j<size(a);j++) if(atSlot(a,j)<k) pos--;
        return pos;
    }
    /** Slot at the instant of this final pick, after earlier picks. */
    public static int clickSlot(long a,int i) {
        int pos=slot(a,i);
        for(int j=0;j<i;j++) if(pick(a,j)<pick(a,i)) pos--;
        return pos;
    }
    private static boolean valid(int w,long a) {
        int n=w&15,p=picked(a);
        if(size(a)!=n || a>>>48!=1 || p<((w>>>4)&15) || p>((w>>>8)&15)
                || ((a&((1L<<40)-1))>>>(4*n))!=0 || (w&FREE)==0 && moved(a)!=0) return false;
        int mask=0;
        for(int i=0;i<n;i++) mask|=1<<atSlot(a,i);
        return mask==(1<<n)-1;
    }

    public boolean step(State from,State out,int move,long a) {
        int w=prepare(from,out,move);
        if(w<=0) return w==0 && a==0;
        return valid(w,a) && finish(out,move,a);
    }
    /** Resolve everything before a choice once per parent and move. */
    int prepare(State from,State s,int move) {
        if(from==s || from instanceof PhasePlanner.Position || s instanceof PhasePlanner.Position
                || s instanceof ChipRoot || move>>>19!=0 || from.hp==0 || from.loss>=in.hp
                || in.enemies>1 && from.random==null && (from.orbs!=0 || in.slots>0)) return -1;
        if(from instanceof ChipRoot) {
            if(move!=CHIP || !chip) return -1;
            s.copy(from);
            in.kernelSteps++;
            return window(s.n,0,99);
        }
        if(index(move)==POTION && belt!=null) return belt.drink(core,from,s,move)?0:-1;
        if(move==END && (burns || in.orichalcum || (from.drinks>>>9)!=0)) {
            fading.copy(from);
            if(in.orichalcum && fading.block==0) fading.gainBlock(6);
            if(burns) {
                // TriggerEndOfTurnOrbsAction precedes the card queue. A
                // lethal Lightning ends combat before any self damage.
                core.passiveOrbs(fading);
                if(fading.hp!=0) for(int i=0;i<fading.n;) {
                    Card card=in.cards[fading.hand(i)];
                    if(card.kind!=BURN) { i++; continue; }
                    if(fading.discard>=MAX_PILE) return -1;
                    fading.drop(fading.take(i));
                    fading.loss+=Math.max(0,card.magic-fading.block);
                    fading.block=Math.max(0,fading.block-card.magic);
                    if(fading.loss>=in.hp) break;
                }
                if(fading.hp==0 || fading.loss>=in.hp) {
                    in.kernelSteps++;
                    s.copy(fading);
                    s.loss=Math.min(s.loss,in.hp);
                    return 0;
                }
            }
            NumericBelt.expire(fading);
            return core.endTurn(fading,s,burns)?0:-1;
        }
        if(move==END || index(move)==POTION) return core.step(from,s,move)?0:-1;
        int slot=index(move),id=token(move),enemy=target(move);
        if(slot>=from.n || id==0 || from.hand(slot)!=id || face(move)!=0
                || enemy>=in.enemies || enemy>=0 && from.enemy(enemy)==0) return -1;
        Card c=in.cards[id];
        if(!playable(c,from.energy) || c.aimed!=(enemy>=0) ||
                chosen(move)>=(c.kind==SCRY?CombatKernel.scryChoices(from,c):0)) return -1;
        int spent=once(id)?variant(id,mad(id),false):id;
        if(spent==0) return -1;
        switch(c.kind) {
            case PREPARED: case DAGGER: case SURVIVOR:
                in.kernelSteps++;
                CombatKernel.pay(from,s,c,slot);
                if(c.kind==DAGGER) {
                    int units=CombatKernel.attackUnits(s,c);
                    CombatKernel.attack(s,enemy,units*(at(s.vulnerable,enemy)>0?3:2)/8);
                    if(s.hp==0) return 0;
                }
                int required=c.kind==PREPARED?c.magic:1;
                if(required<1 || required>2 || c.kind!=SURVIVOR && !core.draw(s,required)) return -1;
                if(s.n>required) return window(s.n,required,required);
                // DiscardAction automatically takes the top (rightmost)
                // card until empty. There is no picker in this case.
                if(s.discard+s.n>=MAX_PILE) return -1;
                while(s.n>0) s.drop(s.take(s.n-1));
                s.drop(spent);
                return 0;
            case PURITY:
                if(c.magic!=3 && c.magic!=5) return -1;
                in.kernelSteps++;
                CombatKernel.pay(from,s,c,slot);
                return s.n==0?0:window(s.n,0,c.magic);
            case FORETHOUGHT:
                if(c.magic!=1 && c.magic!=99) return -1;
                in.kernelSteps++;
                CombatKernel.pay(from,s,c,slot);
                if(s.n>0 && c.magic==99) return window(s.n,0,99);
                if(s.n>1) return window(s.n,1,1);
                if(s.discard>=MAX_PILE || s.n==1 && !bottom(s,s.take(0))) return -1;
                s.drop(spent);
                return 0;
            case MADNESS:
                in.kernelSteps++;
                CombatKernel.pay(from,s,c,slot);
                return reduce(s)?0:-1;
            default:
                return core.playCard(from,s,c,slot,spent,enemy,chosen(move))?0:-1;
        }
    }
    private boolean reduce(State s) {
        int eligible=0;
        for(int i=0;i<s.n;i++) {
            int id=s.hand(i);
            if(!mad(id) && in.cards[base(id)].cost>0) eligible|=1<<i;
        }
        if(eligible==0) return true;
        if(s.random==null) return false;
        // MadnessAction repeatedly samples the WHOLE hand. A waived
        // positive-cost card is still a candidate. Fail closed on a
        // malformed/degenerate stream instead of looping indefinitely.
        for(int tries=0;tries<4096;tries++) {
            s.random=s.random.sample(s.n);
            int i=s.random.index(s.n);
            if((eligible&(1<<i))==0) continue;
            int id=s.hand(i),zero=variant(id,true,once(id));
            if(zero==0) return false;
            s.hand^=(long)(id^zero)<<(4*i);
            return true;
        }
        return false;
    }
    private boolean bottom(State s,int id) {
        if(s.draw>=MAX_PILE) return false;
        if(in.cards[id].cost>0) id=variant(id,false,true);
        if(id==0) return false;
        s.d2=s.d2<<4 | s.d1>>>60;
        s.d1=s.d1<<4 | s.d0>>>60;
        s.d0=s.d0<<4 | id;
        s.draw++;
        return true;
    }
    /** Complete a validated answer against the already prepared state. */
    boolean finish(State s,int move,long a) {
        in.kernelSteps++;
        int n=s.n,p=picked(a),id=token(move);
        int kind=move==CHIP?0:in.cards[id].kind;
        if(kind==FORETHOUGHT) {
            for(int i=0;i<p;i++) if(!bottom(s,s.hand(pick(a,i)))) return false;
        } else if(kind!=PURITY) {
            if(s.discard+p>MAX_PILE) return false;
            for(int i=0;i<p;i++) s.drop(s.hand(pick(a,i)));
        }
        long hand=0;
        for(int i=n-1;i>=p;i--) hand=hand<<4 | s.hand(atSlot(a,i));
        s.hand=hand;
        s.n=n-p;
        if(move==CHIP) return core.draw(s,p);
        if(kind==PURITY) return true;
        if(s.discard>=MAX_PILE) return false;
        s.drop(once(id)?variant(id,mad(id),false):id);
        return true;
    }
}
