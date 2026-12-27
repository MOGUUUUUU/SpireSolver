package sts1solver.fast;

import com.megacrit.cardcrawl.random.Random;

/** Compare operations and stream positions to the installed STS1 implementation. */
public final class CombatRngTest {
    private static void same(CombatRng r,Random game) {
        assert r.first()==game.random.getState(0) && r.second()==game.random.getState(1);
        assert r.counter()==game.counter;
    }

    private static void rejectedBound() {
        // Invert the two xorshifts for y=0 to force nextLong()==-1.
        // For a three-way bound the top two positive samples must be retried.
        long x=-1L;
        x^=x>>>17; x^=x>>>34;
        x^=x<<23; x^=x<<46;
        Random nativeStream=new Random(1L);
        nativeStream.random.setState(x,0L);
        CombatRng r=new CombatRng(x,0L,0);
        CombatRng.Position before=r.start();
        assert r.copy().randomLong()==-1L;
        CombatRng.Position three=before.sample(3);
        CombatRng.Position two=before.sample(2);
        assert r.random(2)==nativeStream.random(2);
        same(r,nativeStream);
        assert r.counter()==1 && three.calls==1 && two.calls==1;
        assert three.first==r.first() && three.second==r.second();
        assert two.first==0 && two.second==-1 && two.index(2)==1;
        assert three.first!=two.first;
        assert before.first==x && before.second==0 && before.calls==0;
        assert before.sample(3).second==three.second;
    }

    public static void main(String[] args) {
        java.util.Random chooser=new java.util.Random(930471L);
        int operations=0;
        for(int i=0;i<512;i++) {
            Random game=new Random(chooser.nextLong(),i&31);
            CombatRng r=new CombatRng(game.random.getState(0),game.random.getState(1),game.counter);
            CombatRng snapshot=r.copy();
            CombatRng.Position cursor=snapshot.start();
            for(int j=0;j<512;j++) {
                int size=j%4+1;
                cursor=cursor.sample(size);
                int selected=game.random(size-1);
                assert cursor.index(size)==selected && r.random(size-1)==selected;
                same(r,game);
                assert cursor.first==r.first() && cursor.second==r.second() && cursor.calls==j+1;
                operations++;
            }
            assert snapshot.counter()==(i&31);
            for(int j=0;j<512;j++) {
                switch(chooser.nextInt(4)) {
                    case 0: assert r.randomLong()==game.randomLong(); break;
                    case 1: assert r.nextBoolean()==game.randomBoolean(); break;
                    case 2:
                        float probability=chooser.nextFloat();
                        assert r.chance(probability)==game.randomBoolean(probability);
                        break;
                    default:
                        int max=chooser.nextInt(Integer.MAX_VALUE);
                        assert r.random(max)==game.random(max);
                }
                same(r,game);
                operations++;
            }
        }
        rejectedBound();
        CombatRng absent=new CombatRng(0,0,-1);
        try { absent.random(2); throw new AssertionError(); } catch(CombatRng.Unavailable ok) {}
        try { absent.randomLong(); throw new AssertionError(); } catch(CombatRng.Unavailable ok) {}
        try { absent.start(); throw new AssertionError(); } catch(CombatRng.Unavailable ok) {}
        assert absent.counter()==-1;
        System.out.println("CombatRngTest OK: "+operations+" game draws plus forced rejection");
    }
}
