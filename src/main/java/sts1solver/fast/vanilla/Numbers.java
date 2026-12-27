package sts1solver.fast.vanilla;

import java.util.Arrays;

/** Small ordered map. Zero and negative counters are real values. */
public final class Numbers {
    private static final String[] NONE=new String[0];
    private static final int[] EMPTY=new int[0];
    public String[] keys=NONE;
    public int[] values=EMPTY;
    public int n;

    private void capacity(int count) {
        if(count<=keys.length) return;
        int cap=Math.max(count,Math.max(4,keys.length*2));
        keys=Arrays.copyOf(keys,cap);
        values=Arrays.copyOf(values,cap);
    }
    public int indexOf(String id) {
        for(int i=0;i<n;i++) if(keys[i].equals(id)) return i;
        return -1;
    }
    public boolean has(String id) { return indexOf(id)>=0; }
    public int get(String id) {
        int i=indexOf(id);
        return i<0?0:values[i];
    }
    public int get(String id,int fallback) {
        int i=indexOf(id);
        return i<0?fallback:values[i];
    }
    public void put(String id,int value) {
        int i=indexOf(id);
        if(i<0) {
            if(id==null) throw new NullPointerException("Null key");
            capacity(n+1);
            keys[i=n++]=id;
        }
        values[i]=value;
    }
    public int add(String id,int delta) {
        int i=indexOf(id);
        if(i>=0) return values[i]+=delta;
        put(id,delta);
        return delta;
    }
    public void remove(String id) {
        int i=indexOf(id);
        if(i<0) return;
        if(i<--n) {
            System.arraycopy(keys,i+1,keys,i,n-i);
            System.arraycopy(values,i+1,values,i,n-i);
        }
        keys[n]=null;
    }
    public void clear() {
        Arrays.fill(keys,0,n,null);
        n=0;
    }
    public void copyFrom(Numbers other) {
        capacity(other.n);
        if(n>other.n) Arrays.fill(keys,other.n,n,null);
        n=other.n;
        System.arraycopy(other.keys,0,keys,0,n);
        System.arraycopy(other.values,0,values,0,n);
    }
    public boolean same(Numbers other) {
        if(n!=other.n) return false;
        for(int i=0;i<n;i++) if(values[i]!=other.values[i] || !keys[i].equals(other.keys[i])) return false;
        return true;
    }
    int hash(int h) {
        for(int i=0;i<n;i++) h=h*31+keys[i].hashCode()*17+values[i];
        return h*31+n;
    }
    @Override public String toString() {
        StringBuilder out=new StringBuilder("{");
        for(int i=0;i<n;i++) {
            if(i>0) out.append(", ");
            out.append(keys[i]).append('=').append(values[i]);
        }
        return out.append('}').toString();
    }
}
