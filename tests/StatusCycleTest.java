package sts1solver.fast;

import java.util.Arrays;
import static sts1solver.fast.TurnPlanner.*;

/** Native snapshots where a different discard order before the first
 * shuffle prevents damage much later. No timing assumptions in this test. */
public final class StatusCycleTest {
    private static Input room(int hp,int damage,int added,long... seeds) {
        Input x=new Input();
        x.hp=80; x.energy=x.recharge=3; x.handSize=5; x.enemies=3;
        x.enemyHp=hp; x.artifact=Input.pack(1,0)|Input.pack(1,1)|Input.pack(1,2);
        x.hand=new int[]{1,2,3,4,1};
        x.discard=new int[0];
        System.arraycopy(seeds,0,x.seeds,0,seeds.length);
        for(int r=0;r<10;r++) {
            Frame f=x.frames[r]=new Frame();
            for(int j=0;j<3;j++) {
                if((j&1)!=(r&1)) f.attacks[j]=damage;
                else f.status[j]=added;
            }
        }
        return x;
    }

    private static Input upgraded() {
        Input x=room(Input.pack(45,0)|Input.pack(41,1)|Input.pack(44,2),10,3,
                -4393510353658872012L,-3343352309980314771L,2402661632932406682L,
                -6006824820997695402L,-7851814147046738612L,3528394951977319533L,
                -5856558621244738314L,-4584670686559717021L,-7613392285357305666L);
        x.statusToken=9;
        x.draw=new int[]{1,5,2,6,1,2,1,7,2,8};
        x.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        x.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        x.cards[3]=new Card(CLEAVE,1,8,0,0,false,false);
        x.cards[4]=new Card(SHRUG,1,0,8,0,false,true);
        x.cards[5]=new Card(CLEAVE,1,11,0,0,false,false);
        x.cards[6]=new Card(ETHEREAL,-2,0,0,0,false,false);
        x.cards[7]=new Card(ANGER,0,8,0,0,true,false);
        x.cards[8]=new Card(BASH,2,8,0,2,true,false);
        x.cards[9]=new Card(ETHEREAL,-2,0,0,0,false,false);
        return x;
    }

    private static Input standard() {
        Input x=room(Input.pack(39,0)|Input.pack(40,1)|Input.pack(42,2),9,2,
                -2007413106511851586L,3469003414596122270L,-7559703968343176064L,
                290429698885193669L,-4083225859162712682L,3632363415643702876L,
                5746156016535255165L,-2176330925298724035L,6340103887165091990L);
        x.statusToken=8;
        x.draw=new int[]{5,5,6,2,2,1,7};
        x.cards[1]=new Card(DEFEND,1,0,5,0,false,true);
        x.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
        x.cards[3]=new Card(ANGER,0,6,0,0,true,false);
        x.cards[4]=new Card(SHRUG,1,0,8,0,false,true);
        x.cards[5]=new Card(CLEAVE,1,8,0,0,false,false);
        x.cards[6]=new Card(BASH,2,8,0,2,true,false);
        x.cards[7]=new Card(WAVE,1,5,5,0,true,false);
        x.cards[8]=new Card(ETHEREAL,-2,0,0,0,false,false);
        return x;
    }

    private static Input pairedDefense() {
        Input x=room(Input.pack(39,0)|Input.pack(40,1)|Input.pack(39,2),9,2,
                -2860922131966219391L,-1056560624019916566L,-2714694329787160446L,
                -8219057858888761732L,-4211766353958391833L,-8226630070281543610L,
                8330174117052069185L,2482297690101678875L,6199792518918103622L);
        x.statusToken=8;
        x.hand=new int[]{1,2,3,1,2};
        x.draw=new int[]{4,1,4,5,6,2,7};
        x.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        x.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        x.cards[3]=new Card(BASH,2,8,0,2,true,false);
        x.cards[4]=new Card(CLEAVE,1,8,0,0,false,false);
        x.cards[5]=new Card(WAVE,1,5,5,0,true,false);
        x.cards[6]=new Card(ANGER,0,6,0,0,true,false);
        x.cards[7]=new Card(SHRUG,1,0,8,0,false,true);
        x.cards[8]=new Card(ETHEREAL,-2,0,0,0,false,false);
        return x;
    }

    private static Input focus() {
        Input x=room(Input.pack(41,0)|Input.pack(42,1)|Input.pack(41,2),9,2,
                -2618855478806873606L,7950773734929540405L,-342092585384692825L,
                6469989723892687757L,3237275090611310005L,7029642855466586061L,
                -1435101395935822037L,1369761615839161970L,-7509214158772788954L);
        x.statusToken=8;
        x.hand=new int[]{1,2,1,3,4};
        x.draw=new int[]{3,5,6,7,3,5,1};
        x.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        x.cards[2]=new Card(BASH,2,8,0,2,true,false);
        x.cards[3]=new Card(DEFEND,1,0,5,0,false,true);
        x.cards[4]=new Card(ANGER,0,6,0,0,true,false);
        x.cards[5]=new Card(CLEAVE,1,8,0,0,false,false);
        x.cards[6]=new Card(WAVE,1,5,5,0,true,false);
        x.cards[7]=new Card(SHRUG,1,0,8,0,false,true);
        x.cards[8]=new Card(ETHEREAL,-2,0,0,0,false,false);
        return x;
    }

    private static Input midTurn() {
        Input x=room(Input.pack(37,0)|Input.pack(34,1)|Input.pack(32,2),10,3,
                4797237503552701419L,2775199968722168637L,8650615124107139605L,
                7783212744892619810L,-4304519036494978420L,8586936741154820798L,
                -7677022431181648581L,7142539085666310194L,6964982311930872029L);
        x.hp=63;
        x.statusToken=9;
        x.draw=new int[]{1,5,6,1,1};
        x.discard=new int[]{7,5,8,5,5,9,9,9,9,9,9};
        x.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        x.cards[2]=new Card(BASH,2,8,0,2,true,false);
        x.cards[3]=new Card(ANGER,0,8,0,0,true,false);
        x.cards[4]=new Card(CLEAVE,1,11,0,0,false,false);
        x.cards[5]=new Card(DEFEND,1,0,5,0,false,true);
        x.cards[6]=new Card(ETHEREAL,-2,0,0,0,false,false);
        x.cards[7]=new Card(CLEAVE,1,8,0,0,false,false);
        x.cards[8]=new Card(SHRUG,1,0,8,0,false,true);
        x.cards[9]=new Card(ETHEREAL,-2,0,0,0,false,false);
        // This snapshot starts on turn two, with both flank attacks active.
        for(int i=0;i<10;i+=2) {
            Frame f=x.frames[i]; x.frames[i]=x.frames[i+1]; x.frames[i+1]=f;
        }
        return x;
    }

    private static Route solve(Input x,int limit) {
        return new TurnPlanner.Job(x,limit,Long.MAX_VALUE).advance(Long.MAX_VALUE);
    }

    private static void verify(Input x,int ceiling,int turn,int prefixBudget,int originalLoss) {
        Route full=solve(x,400000);
        if(full==null || full.moves==null || full.loss>ceiling || full.potions!=0 ||
                full.loss==ceiling && full.round+1>turn || full.generated>400000)
            throw new AssertionError("Lost status-cycle improvement");
        // Stopping the search just after the original passes must leave the
        // old winning continuation intact, without a false exact certificate.
        Route capped=solve(x,prefixBudget);
        if(capped==null || capped.moves==null || capped.loss>originalLoss ||
                capped.generated>prefixBudget || capped.generated==prefixBudget && capped.settled)
            throw new AssertionError("Lost incumbent at the node cap");
    }

    private static void sliced(Input x,int prefix,int oldLoss,int oldRound) {
        Route whole=solve(x,400000);
        Job job=new Job(x,400000,Long.MAX_VALUE);
        if(job.advance(Long.MIN_VALUE)!=null || job.generated()!=0)
            throw new AssertionError("Already expired slice did work");
        Route split=null;
        for(int i=0;i<5000 && split==null;i++)
            split=job.advance(System.nanoTime()+100000L);
        if(split==null || !Arrays.equals(whole.moves,split.moves) || whole.generated!=split.generated ||
                whole.expanded!=split.expanded || whole.settled!=split.settled || whole.loss!=split.loss ||
                whole.round!=split.round || whole.potions!=split.potions || job.advance(Long.MIN_VALUE)!=split)
            throw new AssertionError("Slicing changed status-cycle result");
        for(int extra:new int[]{0,1,8,32,64,128,256,512,768,1024}) {
            int cap=prefix+extra;
            Route bounded=solve(x,cap);
            if(bounded==null || bounded.moves==null || bounded.generated>cap || bounded.loss>oldLoss ||
                    bounded.loss==oldLoss && (bounded.potions>0 || bounded.round>oldRound))
                throw new AssertionError("Capped ending lost winner at "+cap);
        }
    }

    public static void main(String[] args) {
        verify(upgraded(),15,7,211206,20);
        verify(standard(),9,7,118834,12);
        verify(pairedDefense(),5,6,247939,6);
        verify(midTurn(),25,4,39428,25);
        verify(focus(),8,7,134210,9);
        sliced(midTurn(),39427,25,4);
        sliced(focus(),134210,9,6);
        System.out.println("Status-cycle wins and capped incumbents OK");
    }
}
