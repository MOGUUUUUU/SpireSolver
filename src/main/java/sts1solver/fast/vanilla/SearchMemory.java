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
    enum Match { MISS, CLOSED, DEFERRED }
    private static final class Page {
        // Include headers, references and all four parallel arrays.
        static final long OVERHEAD=160L+PAGE*(8L+8+8+4+4);
        final State[] states=new State[PAGE];
        final int[] hashes=new int[PAGE],recent=new int[PAGE];
        final long[] rounds=new long[PAGE],charges=new long[PAGE];
    }
    private final Page[] table;
    boolean monotoneHp;
    long deferredHits,hpHits,deferredWrites;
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
        table=new Page[pages];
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
            int p=hand++&(table.length-1);
            if(table[p]!=null) {
                table[p]=null;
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
        java.util.Arrays.fill(table,null);
        java.util.Arrays.fill(sizes,0);
        bytes=0;
    }

    int hash(State s) { return s.searchHash(monotoneHp); }
    // Round zero is reserved for closed subtrees. A suffix popped from
    // a queue must consult only those entries, never its own reservation.
    boolean closed(State s,int hash) { return lookup(s,hash,0)==Match.CLOSED; }

    Match lookup(State s,int hash,long round) {
        Page page=table[(hash>>>8)&(table.length-1)];
        int slot=hash&(PAGE-1);
        if(page==null || page.hashes[slot]!=hash) return Match.MISS;
        long stamp=page.rounds[slot];
        if(stamp!=0 && stamp!=round) return Match.MISS;
        State old=page.states[slot];
        if(old==null || !old.covers(s,monotoneHp)) return Match.MISS;
        hits++;
        if(old.player.hp>s.player.hp) hpHits++;
        if(stamp==0) return Match.CLOSED;
        deferredHits++;
        return Match.DEFERRED;
    }

    void remember(State s,int hash) { remember(s,hash,0,true); }
    void remember(State s,int hash,long round,boolean expensive) {
        if(compact) return;
        int p=(hash>>>8)&(table.length-1),slot=hash&(PAGE-1);
        Page page=table[p];
        if(page==null) {
            if(!reserve(Page.OVERHEAD)) return;
            sizes[p]=Page.OVERHEAD;
            page=table[p]=new Page();
        }
        // Admit short and split frames on a second sighting instead of
        // copying every pop. This hash alone never suppresses a move.
        if(!expensive && page.recent[slot]!=hash) {
            page.recent[slot]=hash;
            return;
        }
        long charge=estimate(s),delta=charge-page.charges[slot];
        if(delta>0) {
            if(!reserve(delta)) return;
            sizes[p]+=delta;
            page.charges[slot]=charge;
        }
        State old=page.states[slot];
        if(old==null) page.states[slot]=s.copy();
        else old.copyFrom(s);
        page.hashes[slot]=hash;
        page.rounds[slot]=round;
        writes++;
        if(round!=0) deferredWrites++;
    }
}
