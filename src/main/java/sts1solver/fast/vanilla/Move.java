package sts1solver.fast.vanilla;

import java.util.Arrays;

/** One player decision. Screen ranks are relative to this branch only. */
public final class Move {
    public static final int PLAY=0,DRINK=1,END=2,SELECT=3;
    private static final int[] EMPTY={};
    public static final Move END_TURN=new Move(END,-1,-1);
    public final int kind,slot,target;
    public final int[] ranks;
    public Move(int kind,int slot,int target,int... ranks) {
        this.kind=kind; this.slot=slot; this.target=target;
        this.ranks=ranks.length==0?EMPTY:ranks.clone();
    }
    public static Move play(int slot,int target,int... ranks) { return new Move(PLAY,slot,target,ranks); }
    public static Move drink(int slot,int target,int... ranks) { return new Move(DRINK,slot,target,ranks); }
    public static Move select(int... ranks) { return new Move(SELECT,-1,-1,ranks); }
    public Move with(int[] answers) { return new Move(kind,slot,target,answers); }
    @Override public String toString() {
        return (kind==PLAY?"play":kind==DRINK?"drink":kind==END?"end":"select")+
                "("+slot+","+target+")"+(ranks.length==0?"":Arrays.toString(ranks));
    }
}
