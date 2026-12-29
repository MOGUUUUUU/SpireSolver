package sts1solver.fast.vanilla;

/**
 * Per-root memory controller. Optional snapshots have an estimated byte
 * budget as well as a shared-heap guard. A cache miss costs only extra work.
 */
final class SearchMemory {
    static final int DEFAULT_MB=8192;
    private static final long MIB=1L<<20;
    private static final int PAGE=256;
    // Keep the random-access memo working set small. Beyond this point
    // use heap for the primitive pending queue, not millions of pointer-
    // rich State graphs which the collector has to traverse at each GC.
    private static final int MEMO_PAGES=32, FREE_LIMIT=512;
    private final Runtime runtime=Runtime.getRuntime();
    private final long high=runtime.maxMemory()*4/5,low=runtime.maxMemory()*2/3;
    private final State[][] closed;
    private final long[] sizes;
    private int hand;
    final long budget;
    long bytes,highWater,hits,writes,dropped;
    boolean compact;
    private boolean pressure;
    static final class Snapshot {
        final State state=new State();
        private long charge;
        private Snapshot next;
    }
    private Snapshot free;
    private int available;
    private long spare;
    long created,reused;

    SearchMemory() {
        this(Math.max(1,Integer.getInteger("sts1solver.searchMemoryMb",DEFAULT_MB))*MIB);
    }
    SearchMemory(long requested) {
        budget=Math.min(requested,runtime.maxMemory()*3/5);
        int pages=Integer.highestOneBit((int)Math.min(MEMO_PAGES,Math.max(1,budget/(PAGE*4096L))));
        closed=new State[pages][];
        sizes=new long[pages];
        poll();
    }

    // Includes arrays of entity references and a reserve for edited faces.
    // The heap guard also covers native replay, other mods and GC lag.
    static long estimate(State s) {
        return 2048L+1024L*s.enemies.length+96L*s.count()+16L*(s.playedCards.n+s.drawn.n)
                +128L*s.orbCount+64L*(s.relics.n+s.vars.n);
    }
    void poll() {
        long used=runtime.totalMemory()-runtime.freeMemory();
        if(used>=high) pressure=true;
        else if(used<=low) pressure=false;
        if(pressure || bytes>=budget*9/10) compact=true;
        else if(bytes<budget*2/3) compact=false;
        // Release pages incrementally. Neither a collection nor a full
        // scan of the table belongs in a game frame.
        if(!compact) return;
        releasePool();
        for(int i=0;i<8;i++) {
            int p=hand++&(closed.length-1);
            if(closed[p]!=null) {
                closed[p]=null;
                bytes-=sizes[p];
                sizes[p]=0;
                dropped++;
            }
        }
    }
    boolean reserve(long amount) {
        return !compact && charge(amount);
    }
    boolean reserveCursor(long amount) {
        if(amount>budget-bytes && free!=null) releasePool();
        return charge(amount);
    }
    private boolean charge(long amount) {
        if(pressure || amount>budget-bytes) return false;
        bytes+=amount;
        highWater=Math.max(bytes,highWater);
        return true;
    }
    void release(long amount) { bytes-=amount; }

    // Each returned snapshot is exclusively owned until recycle(). Idle
    // states retain their backing arrays, so keep their high-water charge.
    Snapshot save(State source) {
        if(compact) return null;
        long charge=estimate(source);
        Snapshot s=free;
        if(s==null) {
            if(!reserve(charge)) return null;
            s=new Snapshot();
            created++;
        } else {
            if(charge>s.charge && !reserve(charge-s.charge)) return null;
            free=s.next;
            s.next=null;
            spare-=s.charge;
            available--;
            reused++;
        }
        s.charge=Math.max(s.charge,charge);
        s.state.copyFrom(source);
        return s;
    }
    void recycle(Snapshot s) {
        if(s==null) return;
        if(compact || available>=FREE_LIMIT) {
            release(s.charge);
            return;
        }
        s.next=free;
        free=s;
        available++;
        spare+=s.charge;
    }
    private void releasePool() {
        free=null;
        available=0;
        release(spare);
        spare=0;
    }
    void clear() {
        releasePool();
        java.util.Arrays.fill(closed,null);
        java.util.Arrays.fill(sizes,0);
        bytes=0;
    }

    /** Only fully searched or rigorously bounded subtrees enter the table.
     * A later incumbent must be at least as good as the one used to prune. */
    boolean closed(State s,int hash) {
        State[] page=closed[(hash>>>8)&(closed.length-1)];
        if(page==null) return false;
        State old=page[hash&(PAGE-1)];
        if(old==null || !old.same(s)) return false;
        hits++;
        return true;
    }
    void remember(State s,int hash) {
        if(compact) return;
        int p=(hash>>>8)&(closed.length-1),slot=hash&(PAGE-1);
        State[] page=closed[p];
        if(page==null) {
            if(!reserve(16L+8L*PAGE)) return;
            sizes[p]=16L+8L*PAGE;
            page=closed[p]=new State[PAGE];
        }
        State old=page[slot];
        long delta=estimate(s)-(old==null?0:estimate(old));
        if(delta>0 && !reserve(delta)) return;
        if(delta<0) release(-delta);
        sizes[p]+=delta;
        if(old==null) page[slot]=s.copy();
        else old.copyFrom(s);
        writes++;
    }
}
