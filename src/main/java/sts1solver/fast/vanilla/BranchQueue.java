package sts1solver.fast.vanilla;

import java.util.Arrays;
import sts1solver.fast.vanilla.BattlePlanner.Path;

/**
 * FIFO of unvisited siblings. A page contains only ints, no retained
 * per-branch states, paths or move arrays. A record contains the path
 * delta from the preceding record, then the outstanding moves in priority
 * order and sparse picker cursors. The last decoded path is the complete
 * dictionary for the next record, even across a page boundary.
 */
final class BranchQueue {
    private static final class Page {
        final int[] words;
        int read,end;
        Page next;
        Page(int size) { words=new int[size]; }
        static long charge(int size) { return 64L+4L*size; }
    }
    private final SearchMemory memory;
    private final int pageSize;
    private Page first,last;
    private Path previous;
    private Move[] suffix=new Move[16];
    private final Move[] plain=new Move[512];
    private int written;
    long words,shared;

    // Reused scratch for one record. Clients may transfer the individual
    // immutable moves and mutable rank vectors, never the outer arrays.
    Path prefix;
    Move[] moves=new Move[16];
    int[][] answers=new int[16][];
    int count,slots;

    BranchQueue(SearchMemory memory) {
        this.memory=memory;
        pageSize=(int)Math.min(16384,Math.max(16,memory.budget/32));
    }
    boolean empty() { return first==null; }
    void prepare(int size) {
        if(size>moves.length) moves=new Move[size];
    }
    private static int length(Path p) { return p==null?0:p.length; }
    private static Path common(Path a,Path b) {
        while(length(a)>length(b)) a=a.prior;
        while(length(b)>length(a)) b=b.prior;
        while(a!=b) { a=a.prior; b=b.prior; }
        return a;
    }

    // A common move uses 2 bits for kind, 4 for slot+1, 3 for target+1,
    // and 22 for the optional first rank+1. -1 escapes to full-width
    // fields and arbitrarily nested selections. No truncation or hashing.
    private static boolean compact(Move m) {
        return m.kind>=0 && m.kind<4 && m.slot>=-1 && m.slot<15 && m.target>=-1 && m.target<7 &&
            (m.ranks.length==0 || m.ranks.length==1 && m.ranks[0]>=0 && m.ranks[0]<0x3fffff);
    }
    private static long moveSize(Move m) { return compact(m)?1:5L+m.ranks.length; }
    private void put(Move m) {
        int[] a=last.words;
        if(compact(m)) {
            int code=m.kind | (m.slot+1)<<2 | (m.target+1)<<6;
            if(m.ranks.length==0) plain[code]=m;
            else code|=(m.ranks[0]+1)<<9;
            a[written++]=code;
        } else {
            a[written++]=-1;
            a[written++]=m.kind;
            a[written++]=m.slot;
            a[written++]=m.target;
            put(m.ranks);
        }
    }
    private void put(int[] vector) {
        last.words[written++]=vector.length;
        System.arraycopy(vector,0,last.words,written,vector.length);
        written+=vector.length;
    }

    /** Reserve the complete record before mutating the queue or dictionary. */
    boolean add(Path path,int count,int slots,int[][] answers) {
        Path ancestor=common(path,previous);
        int kept=length(ancestor),n=length(path)-kept,active=0;
        long size=5;
        if(n>suffix.length) suffix=new Move[n];
        for(Path p=path;p!=ancestor;p=p.prior) {
            suffix[p.length-kept-1]=p.move;
            size+=moveSize(p.move);
        }
        for(int i=0;i<count;i++) size+=moveSize(moves[i]);
        for(int i=0;i<slots;i++) if(answers[i]!=null) {
            size+=2L+answers[i].length;
            active++;
        }
        if(last==null || size>last.words.length-last.end) {
            if(size>Integer.MAX_VALUE-8) return false;
            // A small fight may alternate between one task and none.
            int capacity=Math.max(last==null?Math.min(256,pageSize):pageSize,(int)size);
            if(!memory.reserveCursor(Page.charge(capacity))) return false;
            Page p=new Page(capacity);
            if(last==null) first=p;
            else last.next=p;
            last=p;
        }
        written=last.end;
        last.words[written++]=kept;
        last.words[written++]=n;
        for(int i=0;i<n;i++) put(suffix[i]);
        last.words[written++]=count;
        for(int i=0;i<count;i++) put(moves[i]);
        last.words[written++]=slots;
        last.words[written++]=active;
        for(int i=0;i<slots;i++) if(answers[i]!=null) {
            last.words[written++]=i;
            put(answers[i]);
        }
        assert written-last.end==size;
        last.end=written;
        previous=path;
        shared+=kept;
        words+=size;
        return true;
    }
    private int get() { return first.words[first.read++]; }
    private int[] vector() {
        int n=get(),start=first.read;
        first.read+=n;
        return Arrays.copyOfRange(first.words,start,start+n);
    }
    private Move move() {
        int code=get();
        if(code==-1) return new Move(get(),get(),get(),vector());
        if(code<plain.length) return plain[code];
        return new Move(code&3,((code>>>2)&15)-1,((code>>>6)&7)-1,(code>>>9)-1);
    }
    void remove() {
        assert !empty();
        int kept=get(),n=get();
        while(length(prefix)>kept) prefix=prefix.prior;
        for(int i=0;i<n;i++) prefix=new Path(prefix,move());
        count=get();
        prepare(count);
        for(int i=0;i<count;i++) moves[i]=move();
        slots=get();
        if(slots>answers.length) answers=new int[slots][];
        else Arrays.fill(answers,null);
        for(int i=get();i>0;i--) {
            int index=get();
            answers[index]=vector();
        }
        if(first.read==first.end) {
            memory.release(Page.charge(first.words.length));
            first=first.next;
            if(first==null) { last=null; previous=null; }
        }
    }
    void clear() {
        first=last=null;
        previous=prefix=null;
        suffix=moves=null;
        answers=null;
    }
}
