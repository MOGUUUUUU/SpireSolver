package sts1solver.fast;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Offline, fixed-input movement benchmark. Compile against either solver JAR.
 * Each branch starts from the same parent, using one reusable destination.
 * Check full pile contents before measuring. Do not use timing as a unit test.
 */
public final class PileBench {
    private static final int SIZE=512;
    private static final com.sun.management.ThreadMXBean MEMORY=
            (com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
    private static final long THREAD=Thread.currentThread().getId();
    private static volatile long sink;
    private static volatile Deck escaped;

    // Five contiguous ranges: hand, top-first draw, discard, exhaust, in play.
    // This prototype gives the unified layout its best case: no exhaust, no
    // triggers, no shuffle and no token conversion in the timed region.
    private static final class Flat {
        final byte[] cards=new byte[64];
        int hand,draw,discard,exhaust,end;

        Flat(State parent) {
            if(parent==null) return;
            for(int i=0;i<parent.n;i++) cards[end++]=(byte)parent.hand(i);
            hand=end;
            for(int i=parent.draw-1;i>=0;i--) cards[end++]=(byte)parent.draw(i);
            draw=end;
            for(int i=0;i<parent.discard;i++) cards[end++]=(byte)parent.discarded(i);
            discard=exhaust=end;
        }
        void branch(Flat from,int index,int count) {
            hand=from.hand; draw=from.draw; discard=from.discard; exhaust=from.exhaust; end=from.end;
            System.arraycopy(from.cards,0,cards,0,end);
            if(index<0) { hand+=count; return; }
            byte played=cards[index];
            System.arraycopy(cards,index+1,cards,index,end-index-1);
            hand--; draw--; discard--; exhaust--;
            cards[exhaust]=played;
            hand+=count;
            // The in-play card is already at the end of the discard.
            discard++; exhaust++;
        }
        void check(State s) {
            if(hand!=s.n || draw-hand!=s.draw || discard-draw!=s.discard || end!=exhaust || end!=discard)
                throw new AssertionError("size");
            for(int i=0;i<s.n;i++) if(cards[i]!=s.hand(i)) throw new AssertionError("hand");
            for(int i=0;i<s.draw;i++) if(cards[draw-i-1]!=s.draw(i)) throw new AssertionError("draw");
            for(int i=0;i<s.discard;i++) if(cards[draw+i]!=s.discarded(i)) throw new AssertionError("discard");
        }
    }

    private final Input input=new Input();
    private final State[] sources=new State[SIZE];
    private final Flat[] flatSources=new Flat[SIZE];
    private final int[] indices=new int[SIZE], counts=new int[SIZE];
    private final State child=new State();
    private final Flat flatChild=new Flat(null);
    private final Deck deck;

    private enum Set { DRAW, PLAY_DRAW, PLAY_ONE, CROSS, DEAL, SMALL_SHUFFLE, LARGE_SHUFFLE }

    private PileBench(Set set) {
        Random r=new Random(9234771L);
        for(int i=1;i<=15;i++) input.cards[i]=new Card(i==15?ETHEREAL:STRIKE,1,6,0,0,true,false);
        for(int i=0;i<input.seeds.length;i++) input.seeds[i]=r.nextLong();
        input.statusToken=15;
        input.handSize=5;
        deck=new Deck(input);
        for(int i=0;i<SIZE;i++) {
            State s=sources[i]=new State();
            int held=1+r.nextInt(5), draw=5+r.nextInt(12), discard=r.nextInt(9);
            indices[i]=-1;
            counts[i]=1+r.nextInt(5);
            switch(set) {
                case PLAY_DRAW: indices[i]=r.nextInt(held); break;
                case PLAY_ONE: indices[i]=r.nextInt(held); counts[i]=1; break;
                case CROSS: draw=(i%2==0?17:33)+r.nextInt(4); counts[i]=5; break;
                case DEAL: counts[i]=r.nextInt(4); break;
                case SMALL_SHUFFLE: draw=r.nextInt(5); discard=5+r.nextInt(4); counts[i]=r.nextInt(4); break;
                case LARGE_SHUFFLE: draw=r.nextInt(5); discard=17+r.nextInt(21); counts[i]=r.nextInt(7); break;
                default: break;
            }
            for(int j=0;j<held;j++) s.give(1+r.nextInt(15));
            for(int j=0;j<draw;j++) s.putDraw(1+r.nextInt(15));
            for(int j=0;j<discard;j++) s.drop(1+r.nextInt(15));
            s.shuffle=r.nextInt(5);
            if(set==Set.DRAW || set==Set.PLAY_DRAW || set==Set.PLAY_ONE || set==Set.CROSS) {
                flatSources[i]=new Flat(s);
                flatChild.branch(flatSources[i],indices[i],counts[i]);
                packed(i);
                flatChild.check(child);
            }
        }
    }

    private void packed(int i) {
        child.copyPiles(sources[i]);
        int played=indices[i]<0?0:child.take(indices[i]);
        if(!deck.draw(child,counts[i])) throw new AssertionError();
        if(played!=0) child.drop(played);
    }

    private long packedBranches(int n) {
        long sum=0;
        for(int j=0;j<n;j++) {
            packed(j&(SIZE-1));
            sum+=child.hand(child.n-1);
        }
        return sum;
    }

    private long flatBranches(int n) {
        long sum=0;
        for(int j=0;j<n;j++) {
            int i=j&(SIZE-1);
            flatChild.branch(flatSources[i],indices[i],counts[i]);
            sum+=flatChild.cards[flatChild.hand-1];
        }
        return sum;
    }

    private long deals(int n) {
        long sum=0;
        for(int j=0;j<n;j++) {
            int i=j&(SIZE-1);
            child.copyPiles(sources[i]);
            if(!deck.redeal(child,counts[i])) throw new AssertionError();
            sum+=child.hand+child.d0+child.d1+child.d2+child.x0+child.x1+child.x2+child.shuffle;
        }
        return sum;
    }

    private long cold(int n,boolean shuffle) {
        long sum=0;
        for(int j=0;j<n;j++) {
            int i=j&(SIZE-1);
            Deck d=new Deck(input);
            escaped=d;
            if(shuffle) sum+=d.order(0,12)[j%12];
            else sum+=d.in.seeds[i&31];
        }
        return sum;
    }

    private long cacheBuilds(int n) {
        long sum=0;
        for(int j=0;j<n;j++) {
            Deck d=new Deck(input);
            for(int i=0;i<SIZE;i++) {
                State after=d.afterDraw(sources[i],counts[i]).after;
                sum+=after.hand+after.x0+after.d0+after.shuffle;
            }
        }
        return sum;
    }

    private interface Run { long execute(int n); }
    private static void measure(String name,Run run,int iterations) {
        int rounds=Integer.getInteger("pile.rounds",9);
        double[] ns=new double[rounds],bytes=new double[rounds];
        for(int j=0;j<5;j++) sink=run.execute(iterations);
        for(int j=0;j<rounds;j++) {
            long before=MEMORY.getThreadAllocatedBytes(THREAD), start=System.nanoTime();
            long result=run.execute(iterations);
            ns[j]=(System.nanoTime()-start)/(double)iterations;
            bytes[j]=(MEMORY.getThreadAllocatedBytes(THREAD)-before)/(double)iterations;
            if(result!=sink) throw new AssertionError("inconsistent "+name);
        }
        Arrays.sort(ns); Arrays.sort(bytes);
        System.out.printf(Locale.ROOT,"%-24s %8.2f ns/op %8.2f B/op %016x%n",
                name,ns[rounds/2],bytes[rounds/2],sink);
    }

    public static void main(String[] args) {
        MEMORY.setThreadAllocatedMemoryEnabled(true);
        int iterations=Integer.getInteger("pile.iterations",1000000);
        for(Set set:Set.values()) {
            PileBench b=new PileBench(set);
            if(b.flatSources[0]==null) measure(set.toString(),b::deals,iterations);
            else {
                measure(set+" packed",b::packedBranches,iterations);
                measure(set+" flat",b::flatBranches,iterations);
            }
            if(set==Set.DRAW) {
                measure("Deck init",n->b.cold(n,false),iterations/100);
                measure("Deck init + shuffle",n->b.cold(n,true),iterations/100);
            }
            if(set==Set.SMALL_SHUFFLE)
                measure("Deck + 512 lookups",b::cacheBuilds,iterations/4096);
        }
    }
}
