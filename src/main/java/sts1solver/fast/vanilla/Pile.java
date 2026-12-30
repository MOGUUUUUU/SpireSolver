package sts1solver.fast.vanilla;

import java.util.Arrays;

/** Physical card serials in game group order. Index n-1 is the top. */
public final class Pile {
    private static final int[] EMPTY=new int[0];
    public int n;
    public int[] a=EMPTY;
    public Pile() {}
    public Pile(int capacity) { ensure(capacity); }
    public void ensure(int count) {
        if(count>a.length) a=Arrays.copyOf(a,Math.max(8,Math.max(a.length*2,count)));
    }
    public void add(int serial) {
        if(n==a.length) ensure(n+1);
        a[n++]=serial;
    }
    public void addAll(Pile pile) {
        ensure(n+pile.n);
        System.arraycopy(pile.a,0,a,n,pile.n);
        n+=pile.n;
    }
    public void insert(int i,int serial) {
        if(i<0 || i>n) throw new IndexOutOfBoundsException();
        ensure(n+1);
        System.arraycopy(a,i,a,i+1,n-i);
        a[i]=serial;
        n++;
    }
    public int take(int i) {
        if(i<0 || i>=n) throw new IndexOutOfBoundsException();
        int serial=a[i];
        if(i<--n) System.arraycopy(a,i+1,a,i,n-i);
        return serial;
    }
    public int top() { return n==0?0:a[n-1]; }
    public int pop() {
        if(n<=0) throw new IllegalStateException("Empty pile");
        return a[--n];
    }
    public boolean remove(int value) {
        int i=indexOf(value);
        if(i<0) return false;
        take(i);
        return true;
    }
    public int indexOf(int value) {
        for(int i=0;i<n;i++) if(a[i]==value) return i;
        return -1;
    }
    public boolean contains(int value) { return indexOf(value)>=0; }
    public void clear() { n=0; }
    public int[] array() { return n==0?EMPTY:Arrays.copyOf(a,n); }
    public void copyFrom(Pile other) {
        ensure(other.n);
        System.arraycopy(other.a,0,a,0,n=other.n);
    }
    public boolean same(Pile p) {
        if(p.n!=n) return false;
        for(int i=0;i<n;i++) if(a[i]!=p.a[i]) return false;
        return true;
    }
    int hash(int h) {
        for(int i=0;i<n;i++) h=31*h+a[i];
        return 31*h+n;
    }
    @Override public String toString() { return Arrays.toString(array()); }
}
