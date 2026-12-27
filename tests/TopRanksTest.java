package sts1solver.fast;

import java.util.Arrays;
import java.util.Random;

/** Compare the bounded frontier against a stable full sort of all proposals. */
public final class TopRanksTest {
    public static void main(String[] args) {
        TurnPlanner.TopRanks heap=new TurnPlanner.TopRanks();
        Random rng=new Random(3810351L);
        int candidates=0;
        for(int run=0;run<5000;run++) {
            int width=1+rng.nextInt(run%3==0?160:48);
            heap.reset(width);
            int n=run%11==0?0:run%7==0?width:rng.nextInt(320);
            long[] all=new long[n];
            int[] offered=new int[n];
            int size=0;
            for(int i=0;i<n;i++) {
                int rank;
                switch(run%5) {
                    case 0: rank=0; break;
                    case 1: rank=i; break;
                    case 2: rank=-i; break;
                    case 3: rank=rng.nextInt(9)-4; break;
                    default: rank=i==0?Integer.MIN_VALUE:i==1?Integer.MAX_VALUE:rng.nextInt();
                }
                all[i]=((long)rank<<32)|i;
                if(heap.prefer(rank,size)) offered[size++]=i;
            }
            int keep=Math.min(n,width);
            assert size>=keep && heap.rejected==(n>width);
            Arrays.sort(all);
            Arrays.sort(heap.keys,0,keep);
            for(int i=0;i<keep;i++) {
                long key=heap.keys[i];
                assert (key>>32)==(all[i]>>32);
                assert offered[(int)key]==(int)all[i] : "unstable tie at run "+run;
            }
            candidates+=n;
        }
        System.out.println("TopRanksTest OK: 5000 full sorts, "+candidates+" proposals");
    }
}
