package sts1solver.fast.vanilla;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Lazy mixed-radix decisions. Siblings replay only this one transition.
 * A hand order records original physical positions, never just card ids.
 * A select / cancel moves a card to the right edge in STS1. */
public final class Choices {
    private static final int[] EMPTY={};
    private int[] ranks=EMPTY,scratchOrder=EMPTY,free=EMPTY;
    private static final int ORDER_LIMIT=4096;
    private int orderHits;
    private int[][][] orders;
    private int[] limits=new int[4];
    private int n;
    private boolean tracing;
    private final List<Window> windows=new ArrayList<>();
    public static final class Window {
        public final String screen;
        public final int[] offered,picked,moved;
        public final String[] ids;
        public final int[] upgrades;
        Window(String type,State s,int[] original,int[] pick,int[] back) {
            screen=type; offered=original.clone(); picked=pick; moved=back;
            ids=new String[original.length]; upgrades=new int[ids.length];
            for(int i=0;i<ids.length;i++) {
                Face f=s.card(original[i]);
                ids[i]=f.id; upgrades[i]=f.upgrades;
            }
        }
    }
    public void begin(boolean trace,int... answers) {
        n=0; windows.clear(); tracing=trace; ranks=answers;
    }
    public int count() { return n; }
    public int limit(int i) { return limits[i]; }
    public int rank(int i) { return i<ranks.length?ranks[i]:0; }
    public List<Window> windows() { return windows; }
    public boolean complete() { return n>=ranks.length; }
    /** Lexicographic successor of this branch including nested screens.
     * A new outer choice may lead to different inner screens. */
    public int[] next() { return nextCursor(null); }
    // Only the planner's private interpreter carries this table across passes.
    // Cache permutations of positions, never the card serials or a selection.
    void reuseOrders() { orders=new int[11][][]; }
    int orderHits() { return orderHits; }
    private int[] decode(int count,int needed,int rank,boolean hand) {
        int[][] saved=null;
        int key=rank;
        if(hand && orders!=null && rank<ORDER_LIMIT) {
            saved=orders[count];
            if(saved==null) orders[count]=saved=new int[Math.min(ORDER_LIMIT,variations(count,count))][];
            if(saved[key]!=null) {
                orderHits++;
                return saved[key];
            }
        }
        if(scratchOrder.length<count) {
            int cap=Math.max(count,10);
            scratchOrder=new int[cap]; free=new int[cap];
        }
        for(int i=0;i<count;i++) free[i]=i;
        for(int i=0;i<needed;i++) {
            int left=count-i,index=rank%left;
            rank/=left;
            scratchOrder[i]=free[index];
            if(index+1<left) System.arraycopy(free,index+1,free,index,left-index-1);
        }
        if(saved!=null) saved[key]=Arrays.copyOf(scratchOrder,count);
        return scratchOrder;
    }
    int[] nextCursor(int[] scratch) {
        for(int i=n-1;i>=0;i--) if(rank(i)<limits[i]-1) {
            int[] answer=scratch==ranks && scratch.length==i+1?scratch:Arrays.copyOf(ranks,i+1);
            answer[i]++;
            return answer;
        }
        return null;
    }
    static int variations(int n,int len) {
        int count=1;
        for(int i=0;i<len;i++) {
            if(count>Integer.MAX_VALUE/(n-i)) return Integer.MAX_VALUE;
            count*=n-i;
        }
        return count;
    }
    public static int size(int n,int min,int max,boolean hand) {
        if(min<0 || max<min || max>n) throw new IllegalArgumentException("Invalid selection range");
        if(hand) return Math.multiplyExact(variations(n,n),max-min+1);
        long count=0;
        for(int i=min;i<=max;i++) count+=variations(n,i);
        return (int)Math.min(Integer.MAX_VALUE,count);
    }
    int[] choose(Combat c,String screen,int[] offered,int min,int max) {
        int count=offered.length;
        max=Math.min(count,max); min=Math.min(min,max);
        boolean hand="HAND".equals(screen) && !(c.s.fastConfirm && min==1 && max==1);
        if(hand && count>10) c.fail("hand overflow");
        int limit=size(count,min,max,hand),rank=rank(n);
        if(rank<0 || rank>=limit) c.fail("selection out of range");
        if(n==limits.length) limits=Arrays.copyOf(limits,n*2);
        limits[n++]=limit;
        int len=min;
        if(hand) {
            len+=rank%(max-min+1);
            rank/=max-min+1;
        } else {
            while(len<max) {
                int choices=variations(count,len);
                if(rank<choices) break;
                rank-=choices;
                len++;
            }
        }
        if(!hand && !tracing) {
            if(len==0) return EMPTY;
            if(len==1) return new int[]{offered[rank]};
        }
        int[] order=decode(count,hand?count:len,rank,hand);
        int first=count;
        if(hand) {
            for(int i=len+1;i<count;i++) if(order[i-1]>order[i]) { first=i; break; }
            for(int i=first;i<count;i++) {
                int id=offered[order[i]];
                if(!c.s.hand.remove(id)) c.fail("offered card absent");
                c.s.hand.add(id);
            }
        }
        if(tracing) windows.add(new Window(screen,c.s,offered,Arrays.copyOf(order,len),
                first==count?EMPTY:Arrays.copyOfRange(order,first,count)));
        int[] result=len==0?EMPTY:new int[len];
        for(int i=0;i<len;i++) result[i]=offered[order[i]];
        return result;
    }
}
