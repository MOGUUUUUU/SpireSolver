package sts1solver.fast.vanilla;

/** Ordering evidence from the incumbent lines of one battle. A collision
 * can displace a hint. No lookup discards an action or proves a win. */
final class ActionHistory {
    private static final int BITS=11;
    private final long[] keys=new long[1<<BITS];
    private final byte[] weight=new byte[keys.length];
    private final int[] seen=new int[keys.length];
    private int line;
    long hits;

    // Count a feature at most once per replay, even for long card loops.
    void begin() { line++; }
    private int feature(int id,int context,boolean add) {
        long key=((long)id<<32)|(context&0xffffffffL);
        int slot=(id*0x9e3779b9+context*0x85ebca6b)>>>(32-BITS);
        if(add) {
            if(keys[slot]!=key) {
                keys[slot]=key;
                seen[slot]=0;
                weight[slot]=0;
            }
            if(seen[slot]!=line) {
                seen[slot]=line;
                weight[slot]=(byte)Math.min(4,weight[slot]+1);
            }
        }
        return keys[slot]==key?weight[slot]:0;
    }
    void remember(State s,Move m) { value(s,m,true); }
    int bonus(State s,Move m) {
        int score=value(s,m,false);
        if(score>0) hits++;
        return score;
    }
    // Use card or bottle identity, independent of hand and belt order.
    // End turn learns only its predecessor. Picker ranks are branch-local.
    private int value(State s,Move m,boolean add) {
        int kind;
        boolean setup=false;
        if(m.kind==Move.PLAY) {
            Face f=s.card(s.hand.a[m.slot]);
            kind=f.kind;
            setup=f.type==Face.POWER;
        } else if(m.kind==Move.DRINK) {
            ItemIndex.Potion p=ItemIndex.potion(s.potions[m.slot]);
            if(p==null) return 0;
            kind=-(1+p.ordinal());
            setup=true;
        } else if(m.kind==Move.END) kind=0;
        else return 0;
        // Adjacent plays transfer across turns. A matching target or turn
        // adds evidence. Powers and potions are more sensitive to timing.
        Face last=s.card(s.playedThisTurn.top());
        int pair=feature(4*kind+1,last==null?0:last.kind,add);
        int target=m.target<0?0:feature(4*kind+2,m.target,add);
        int exact=kind==0?0:feature(4*kind+3,s.turn,add);
        return (last==null?1:2)*pair+target+(setup?4:2)*exact;
    }
}
