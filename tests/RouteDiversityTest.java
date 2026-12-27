package sts1solver.fast.vanilla;

import java.util.Random;
import sts1solver.fast.CombatRng;

public final class RouteDiversityTest {
    // Compare the quota table to the old linear scan over live beam entries,
    // including evictions, repeated scores and keys with nonzero high words.
    private static void quota(int width) {
        RouteDiversity groups=new RouteDiversity(width);
        long[] live=new long[width];
        int size=0;
        Random r=new Random(width);
        for(int step=0;step<10000;step++) {
            if(step%997==0) {
                groups.clear();
                for(int i=0;i<size;i++) assert !groups.crowded(live[i]);
                size=0;
            }
            long key=r.nextInt(width+1)-width/2;
            if(step%5==0) key=Long.MIN_VALUE;
            else if(step%7==0) key<<=32;
            int count=0;
            for(int i=0;i<size;i++) if(live[i]==key) count++;
            assert groups.crowded(key)==(count>=3);
            if(count>=3) continue;
            if(size==width) {
                int index=r.nextInt(size);
                groups.remove(live[index]);
                live[index]=live[--size];
            }
            groups.add(key);
            live[size++]=key;
        }
    }
    private static void grouping() {
        State s=new State();
        s.enemies=new Unit[]{new Unit(30),new Unit(30)};
        s.hand.add(s.create("Strike_R",false));
        s.hand.add(s.create("Strike_R",false));
        State original=s.copy();
        long key=RouteDiversity.group(s,100);
        s.hand.add(s.hand.take(0));
        assert RouteDiversity.group(s,100)==key;
        assert !s.same(original);
        State a=s.copy(),b=s.copy();
        a.enemies[0].hp-=6;
        b.enemies[1].hp-=6;
        assert RouteDiversity.group(a,100)!=RouteDiversity.group(b,100);
        a=s.copy(); a.used=1;
        assert RouteDiversity.group(a,100)!=key;
        a=s.copy(); a.stance="Calm";
        assert RouteDiversity.group(a,100)!=key;
        a=s.copy(); a.energy++;
        assert RouteDiversity.group(a,100)!=key;
        a=s.copy(); a.shuffle=new CombatRng(137,512,0);
        assert RouteDiversity.group(a,100)==key && !a.same(s);
        State frozen=a.copy();
        long score=RouteDiversity.scatter(100,a.hash());
        assert score==RouteDiversity.scatter(100,frozen.hash());
        assert Math.abs(score-100)<350 && a.same(frozen);
    }
    public static void main(String[] args) {
        quota(3); quota(48); quota(224);
        grouping();
    }
}
