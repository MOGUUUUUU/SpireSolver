package sts1solver.fast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static sts1solver.fast.HandOrderKernel.*;
import static sts1solver.fast.TurnPlanner.*;

/** No game jar required. Physical indices in an answer are checked with
 * independent remove/append lists, including an all-identical hand. */
public final class HandOrderKernelTest {
    private static Input input(int... hand) {
        Input in=new Input();
        in.hand=hand;
        in.discard=in.draw=new int[0];
        in.hp=20; in.energy=0; in.recharge=3; in.handSize=5;
        in.enemies=1; in.enemyHp=12;
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[3]=new Card(PREPARED,0,0,0,2,false,true);
        in.cards[4]=new Card(PURITY,0,0,0,3,false,true);
        in.cards[5]=new Card(MADNESS,0,0,0,0,false,true);
        in.cards[6]=new Card(FORETHOUGHT,0,0,0,99,false,true);
        in.cards[7]=new Card(INERT,-2,0,0,0,false,false);
        in.cards[8]=new Card(SURVIVOR,1,0,8,0,false,true);
        in.cards[9]=new Card(DAGGER,1,9,0,0,true,false);
        in.cards[10]=new Card(PREPARED,0,0,0,1,false,true);
        in.cards[11]=new Card(FORETHOUGHT,0,0,0,1,false,true);
        in.cards[12]=new Card(PURITY,0,0,0,5,false,true);
        for(int i=0;i<in.frames.length;i++) in.frames[i]=new Frame();
        in.frames[0].attacks[0]=6;
        in.frames[1].attacks[0]=9;
        in.cardRandom=new CombatRng(123,127,0).start();
        in.seeds[0]=73405;
        return in;
    }
    private static State play(HandOrderKernel k,State s,int move,long a) {
        State next=new State();
        if(!k.step(s,next,move,a)) throw new AssertionError("Invalid move "+move+" answer "+a);
        return next;
    }
    private static int card(State s,int i) {
        int id=s.hand(i);
        // The only waived or reduced card played in these fixtures is Strike.
        return code(i,id,id==9 || id==1 || id>12?0:-1,-1,0);
    }
    private static void clicks(long a) {
        List<Integer> h=new ArrayList<>();
        for(int i=0;i<size(a);i++) h.add(i);
        for(int i=0;i<moved(a);i++) {
            Integer id=h.remove(moveSlot(a,i));
            assert id==move(a,i);
            h.add(id);
        }
        for(int i=0;i<picked(a);i++) assert h.get(slot(a,i))==pick(a,i);
        for(int i=0;i<picked(a);i++) assert h.remove(clickSlot(a,i))==pick(a,i);
        int prefix=0;
        for(int i=0;i<h.size();i++) {
            assert h.get(i)==((a>>>(4*(i+picked(a))))&15);
            if(prefix==i && (i==0 || h.get(i-1)<h.get(i))) prefix++;
        }
        assert moved(a)==h.size()-prefix;
    }
    private static void prepared() {
        Input in=input(7,3,7,7);
        in.draw=new int[]{7,7};
        HandOrderKernel k=new HandOrderKernel(in,true,false);
        State s=k.root();
        int m=card(s,1);
        int[] sources=new int[5];
        assert k.offered(s,m,sources)==5 && Arrays.equals(sources,new int[]{0,2,3,-1,-2});
        assert k.choices(s,m)==120;
        Set<Long> answers=new HashSet<>();
        Set<Integer> untouched=new HashSet<>();
        for(int i=0;i<120;i++) {
            long a=k.answer(s,m,i);
            assert answers.add(a) && picked(a)==2 && size(a)==5;
            clicks(a);
            if(moved(a)==0) assert untouched.add(pick(a,0)*10+pick(a,1));
            State next=play(k,s,m,a);
            assert next.handCount()==3 && next.discardCount()==3 && next.discarded(2)==3;
            assert s.handCount()==4 && s.drawCount()==2 && s.discardCount()==0;
        }
        assert untouched.size()==20;
        long a=k.answer(s,m,0);
        assert !k.step(s,new State(),m,a&~0xf0L);
        assert !k.step(s,new State(),m,0);
        assert !k.step(s,new State(),m,a | 1L<<49);
        assert !k.step(s,s,m,a);
        in=input(3,1,2);
        k=new HandOrderKernel(in,false,false);
        s=k.root(); m=card(s,0);
        assert k.choices(s,m)==1 && k.answer(s,m,0)==0;
        State out=play(k,s,m,0);
        assert out.n==0 && out.discard==3 && out.x0==0x312L;
    }
    private static void prompt() {
        for(int id:new int[]{8,9,10,11}) {
            Input in=input(id,1,2,7);
            in.energy=1;
            HandOrderKernel slow=new HandOrderKernel(in,false,false);
            Input second=input(id,1,2,7);
            second.energy=1;
            HandOrderKernel fast=new HandOrderKernel(second,true,false);
            State s=slow.root();
            int m=card(s,0);
            assert slow.choices(s,m)==6 && fast.choices(s,m)==3;
            for(int i=0;i<6;i++) {
                long a=slow.answer(s,m,i);
                State out=play(slow,s,m,a);
                assert out.block()==(id==8?8:0);
                assert out.enemy(0)==(id==9?3:12);
                assert fast.step(fast.root(),new State(),m,a)==(moved(a)==0);
            }
        }
        Input fatal=input(9,2,1);
        fatal.energy=1; fatal.enemyHp=9; fatal.discard=new int[]{1,7,7};
        HandOrderKernel k=new HandOrderKernel(fatal,false,false);
        State s=k.root(),out=play(k,s,card(s,0),0);
        assert out.enemy(0)==0 && out.shuffle==0 && out.discard==3;
        for(int id:new int[]{4,12}) {
            Input in=input(id,1,2,7,2,5);
            k=new HandOrderKernel(in,true,false);
            s=k.root();
            int m=card(s,0),total=k.choices(s,m);
            assert total==120*(id==4?4:6);
            for(int i=0;i<total;i++) {
                long a=k.answer(s,m,i);
                clicks(a);
                out=play(k,s,m,a);
                assert out.n==5-picked(a) && out.discard==0;
            }
        }
        Input large=input(3,1,1,1,1,1,1,1,1,1);
        large.draw=new int[]{2,2};
        k=new HandOrderKernel(large,true,false);
        s=k.root();
        int m=card(s,0);
        assert k.choices(s,m)==3628800;
        long a=k.answer(s,m,3628799);
        clicks(a);
        assert play(k,s,m,a).drawCount()==1;
    }
    private static void random() {
        // The first two rolls hit an ineligible slot, then the Strike.
        Input in=input(5,7,1,7,7);
        CombatRng r=null;
        for(int i=1;i<500;i++) {
            r=new CombatRng(i,2387,0);
            if(r.random(3)!=1 && r.random(3)!=1 && r.random(3)==1) {
                in.cardRandom=new CombatRng(i,2387,0).start();
                break;
            }
        }
        HandOrderKernel k=new HandOrderKernel(in,false,false);
        State s=k.root();
        State out=play(k,s,card(s,0),0);
        assert out.cardRolls()==3 && out.random.first==r.first() && out.random.second==r.second();
        int reduced=out.hand(1);
        assert k.base(reduced)==1 && k.mad(reduced) && !k.once(reduced);
        assert play(k,out,card(out,1),0).discarded(0)==reduced;
        assert play(k,s,card(s,0),0).hand==out.hand && s.cardRolls()==0;
        in=input(5,1);
        k=new HandOrderKernel(in,true,false);
        s=k.root();
        assert play(k,s,card(s,0),0).cardRolls()==1;
        in=input(5,7,7);
        k=new HandOrderKernel(in,true,false);
        s=k.root();
        assert play(k,s,card(s,0),0).cardRolls()==0;
        in=input(5,1);
        for(int i=13;i<=15;i++) in.cards[i]=in.cards[1];
        k=new HandOrderKernel(in,true,false);
        s=k.root();
        assert !k.step(s,new State(),card(s,0),0) && s.cardRolls()==0;
    }
    private static void forethought() {
        Input in=input(6,1,2,7);
        in.draw=new int[33];
        Arrays.fill(in.draw,7);
        HandOrderKernel k=new HandOrderKernel(in,true,false);
        State s=k.root();
        int m=card(s,0);
        State out=play(k,s,m,k.answer(s,m,2));
        assert out.draw==35 && k.base(out.draw(0))==2 && k.base(out.draw(1))==1;
        assert k.once(out.draw(0)) && k.once(out.draw(1));
        for(int i=2;i<35;i++) assert out.draw(i)==7;
        in=input(11,1);
        in.handSize=1;
        k=new HandOrderKernel(in,true,false);
        s=k.root();
        out=play(k,s,card(s,0),0);
        out=play(k,out,END,0);
        assert k.once(out.hand(0));
        out=play(k,out,card(out,0),0);
        assert out.energy==3 && out.discarded(1)==1;
        in=input(5,1);
        k=new HandOrderKernel(in,true,false);
        in.hand[1]=k.variant(1,false,true);
        s=k.root();
        out=play(k,s,card(s,0),0);
        assert k.once(out.hand(0)) && k.mad(out.hand(0));
        out=play(k,out,card(out,0),0);
        assert k.mad(out.discarded(0)) && !k.once(out.discarded(0));
    }
    private static void chipAndShuffle() {
        Input in=input(1,2,7);
        in.draw=new int[]{4}; in.discard=new int[]{5,6,3};
        HandOrderKernel k=new HandOrderKernel(in,true,true);
        State s=k.root();
        int[] choices=new int[HandOrderKernel.MAX_MOVES];
        assert k.moves(s,choices)==1 && choices[0]==CHIP && k.choices(s,CHIP)==24;
        assert !k.step(s,new State(),END,0);
        long zero=k.answer(s,CHIP,0);
        assert zero!=0 && picked(zero)==0;
        State out=play(k,s,CHIP,zero);
        assert s.sameFuture(out) && !k.step(out,new State(),CHIP,zero);
        long a=k.answer(s,CHIP,2);
        out=play(k,s,CHIP,a);
        List<Integer> expected=new ArrayList<>(Arrays.asList(5,6,3,1,2));
        Collections.shuffle(expected,new Random(in.seeds[0]));
        assert out.n==3 && out.hand(0)==7 && out.hand(1)==4 && out.hand(2)==expected.remove(4);
        assert out.shuffle==1 && out.discard==0 && out.draw==4;
        for(int i=0;i<4;i++) assert out.draw(i)==expected.get(i);
        in=input(3,7,7);
        in.draw=new int[]{2}; in.discard=new int[]{5,6,1,1,4};
        k=new HandOrderKernel(in,true,false);
        s=k.root();
        int m=card(s,0);
        int[] offered=new int[4];
        assert k.offered(s,m,offered)==4 && Arrays.equals(offered,new int[]{1,2,-1,-2});
        List<Integer> physical=new ArrayList<>(Arrays.asList(0,1,2,3,4));
        Collections.shuffle(physical,new Random(in.seeds[0]));
        assert k.drawIndex(s,0)==0 && k.drawIndex(s,1)==-1-physical.get(4);
        out=play(k,s,m,k.answer(s,m,0));
        assert out.hand(1)==s.discarded(physical.get(4)) && out.discarded(2)==3 && out.shuffle==1;
    }
    private static void solve(boolean two) {
        Input in=input(1,2,5,4);
        in.draw=two?new int[]{1,1,1,1,7,7,7,7,1,1}:new int[]{1,1,1,1,1,7,7,7,7,1};
        HandOrderKernel k=new HandOrderKernel(in,true,false);
        HandOrderPlanner one=new HandOrderPlanner(k);
        assert one.route().moves==null;
        for(int i=0;i<10000 && !one.finished();i++) one.advance(1);
        HandOrderPlanner bulk=new HandOrderPlanner(k);
        bulk.advance(10000);
        HandOrderPlanner.Plan result=one.route(),other=bulk.route();
        assert one.finished() && bulk.finished() && result.loss==(two?1:6);
        assert result.generated==other.generated && result.expanded==other.expanded;
        assert Arrays.equals(result.moves,other.moves) && Arrays.equals(result.answers,other.answers);
        State s=k.root();
        for(int i=0;i<result.moves.length;i++) s=play(k,s,result.moves[i],result.answers[i]);
        assert s.loss==result.loss && s.hp==0 && s.round==result.round && in.kernelSteps>0;
    }
    public static void main(String[] args) {
        prepared(); prompt(); random(); forethought(); chipAndShuffle();
        solve(false); solve(true);
        System.out.println("HandOrderKernelTest passed");
    }
}
