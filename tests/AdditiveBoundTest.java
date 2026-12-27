package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;
import java.util.Random;

/** An unreferenced Miracle disables only additive reuse and the future bound. */
public final class AdditiveBoundTest {
    static Random rng=new Random(98762035L);
    static int n(int m) { return rng.nextInt(m); }
    static int[] pile(int size) {
        int[] a=new int[size];
        for(int i=0;i<size;i++) a[i]=n(7)+1;
        return a;
    }
    static Input make() {
        Input x=new Input();x.enemies=1;x.hp=1+n(45);x.enemyHp=3+n(48);
        x.recharge=1+n(4);x.energy=n(4);x.block=n(9);
        x.strength=n(8)-4;x.dexterity=n(8)-4;
        x.vulnerable=n(5);x.weak=n(4);
        x.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        x.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        x.cards[3]=new Card(NEUTRALIZE,n(2),3,0,1+n(2),true,false);
        x.cards[4]=new Card(SURVIVOR,1,0,8,0,false,true);
        x.cards[5]=new Card(ETHEREAL,-2,0,0,0,false,false);
        x.cards[6]=new Card(WAVE,n(3),5,5,0,true,false);
        x.cards[7]=new Card(STRIKE,n(3),8,0,0,true,false);
        x.hand=pile(2+n(3));x.draw=pile(n(12));x.discard=pile(n(7));x.handSize=1+n(3);
        for(int j=0;j<x.seeds.length;j++) x.seeds[j]=rng.nextLong();
        x.blockPotion=1+n(20);
        int end=2+n(3);
        for(int j=0;j<=end;j++) {
            Frame f=x.frames[j]=new Frame(); f.attacks[0]=j==end?300:n(20);
            f.armor[0]=n(9);f.weak=n(2);f.vulnerable=n(2);f.frail=n(2);
            f.strength=n(7)-3;f.dexterity=n(7)-3;f.enrage=n(4);
        }
        return x;
    }
    static Route run(Input x) {
        Route r=Job.belt(x,3000000,Long.MAX_VALUE).advance(Long.MAX_VALUE);
        if(!r.settled) throw new AssertionError("inconclusive");
        return r;
    }
    static void lazyForecast() {
        Input x=new Input();
        x.enemies=x.recharge=x.handSize=1; x.enemyHp=12;
        x.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        x.hand=x.discard=new int[0]; x.draw=new int[]{1,1};
        x.frames[0]=new Frame();
        x.nextFrame=r->{ throw new AssertionError("Speculative native forecast"); };
        State s=new Deck(x).root();
        AdditiveBound bound=new AdditiveBound(x);
        if(bound.earliest(s,0)!=1) throw new AssertionError("Missing frame");
        x.frames[1]=new Frame();
        if(bound.earliest(s,0)!=2) throw new AssertionError("First cached hand");
        x.frames[2]=new Frame();
        if(bound.earliest(s,0)!=2) throw new AssertionError("Cached lethal");
    }
    public static void main(String[] args) {
        lazyForecast();
        int total=Integer.getInteger("sts1solver.additiveCases",2000),win=0,saved=0;
        long old=0,now=0;
        for(int i=0;i<total;i++) {
            Input x=make(); Route a=run(x);
            x.cards[15]=new Card(MIRACLE,0,0,0,1,false,false);
            Route b=run(x);
            if((a.moves==null)!=(b.moves==null) || a.loss!=b.loss || a.potions!=b.potions || a.round!=b.round)
                throw new AssertionError("mismatch at "+i+" A="+a.loss+"/"+a.potions+"/"+a.round+" b="+b.loss+"/"+b.potions+"/"+b.round);
            if(a.moves!=null) {
                win++;
                if(a.potions==0) saved++;
            }
            old+=b.generated;now+=a.generated;
            if(Boolean.getBoolean("sts1solver.dumpAdditive")) System.out.println(i+" "+a.loss+" "+a.potions+" "+a.round+" "+(a.moves==null));
        }
        if(win==0 || saved==0 || win==saved || total==win) throw new AssertionError("coverage");
        System.out.println("AdditiveBoundTest "+total+" cases "+win+" wins "+saved+" saved "+old+" -> "+now+" candidates");
    }
}
