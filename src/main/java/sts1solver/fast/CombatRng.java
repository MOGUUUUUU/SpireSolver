package sts1solver.fast;

/**
 * A value copy of one STS1 Random stream at a decision point. The game
 * counts calls to Random, not the number of words drawn by RandomXS128.
 * In particular a rejected bounded sample consumes another word.
 */
public final class CombatRng {
    private long a,b;
    private int calls;

    public CombatRng(long first,long second,int counter) {
        a=first;
        b=second;
        calls=counter;
    }
    public long first() { return a; }
    public long second() { return b; }
    public int counter() { return calls; }
    public CombatRng copy() { return new CombatRng(a,b,calls); }
    public void copyFrom(CombatRng source) {
        a=source.a; b=source.b; calls=source.calls;
    }
    public boolean same(CombatRng other) {
        return a==other.a && b==other.b && calls==other.calls;
    }
    public int random(int min,int max) {
        return min+random(max-min);
    }
    public float randomFloat() {
        return (randomLong()>>>40)*0x1.0p-24f;
    }

    private static long advance(long x,long y) {
        x^=x<<23;
        return x^y^(x>>>17)^(y>>>26);
    }
    private long word() {
        long next=advance(a,b);
        a=b;
        b=next;
        return a+b;
    }
    // A missing optional root stream is represented by a negative
    // counter. Do not synthesize a roll from an uninitialized state.
    public static final class Unavailable extends IllegalStateException {
        private static final long serialVersionUID=1L;
        private Unavailable() { super("Missing combat RNG stream"); }
    }
    private void checkPresent() {
        if(calls<0) throw new Unavailable();
    }
    public long randomLong() {
        checkPresent();
        calls++;
        return word();
    }
    public boolean nextBoolean() { return (randomLong()&1L)!=0; }
    public boolean chance(float probability) {
        return (randomLong()>>>40)*0x1.0p-24f<probability;
    }
    public int random(int inclusiveMax) {
        if(inclusiveMax<0 || inclusiveMax==Integer.MAX_VALUE)
            throw new IllegalArgumentException("Invalid inclusive bound");
        checkPresent();
        calls++;
        int n=inclusiveMax+1;
        long bits,value;
        do {
            bits=word()>>>1;
            value=bits%n;
        } while(bits-value+(n-1)<0);
        return (int)value;
    }

    /**
     * Read-only branch cursor. Siblings normally share the entire prefix:
     * changing the number of targets changes the remainder, not the next
     * XS128 word. The one-entry memo is local to a fight. The rare rejection
     * is handled with the actual bound and must not change other branches.
     */
    public static final class Position {
        public final long first,second;
        public final int calls;
        private Position next;
        private Position(long a,long b,int calls) {
            first=a; second=b; this.calls=calls;
        }
        Position sample(int size) {
            Position p=next;
            if(p==null) next=p=new Position(second,advance(first,second),calls+1);
            long bits=(p.first+p.second)>>>1;
            while(bits-bits%size+(size-1)<0) {
                p=new Position(p.second,advance(p.first,p.second),calls+1);
                bits=(p.first+p.second)>>>1;
            }
            return p;
        }
        int index(int size) { return (int)(((first+second)>>>1)%size); }
    }
    public Position start() { checkPresent(); return new Position(a,b,0); }
}
