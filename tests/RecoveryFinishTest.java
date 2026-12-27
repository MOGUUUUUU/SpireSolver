package sts1solver.fast;

import static sts1solver.fast.RecoveryFinish.*;

/** Pure one-turn rules, physical slots and the bounded search contract. */
public final class RecoveryFinishTest {
    private static final Card STRIKE=new Card(ATTACK,1,6,0,0);
    private static final Card EAT=new Card(FEED,1,10,0,3);
    private static final Card DRAIN=new Card(REAPER,2,4,0,0);
    private static final Card HEAL=new Card(BANDAGE,0,0,0,4);

    private static RecoveryFinish room(int gain,int[] health,Card... hand) {
        return new RecoveryFinish(50,65,3,0,50+gain,hand,health,
                new int[health.length],new int[health.length]);
    }

    public static void main(String[] args) {
        RecoveryFinish feed=room(7,new int[]{16},HEAL,STRIKE,EAT);
        assert feed.solve() && feed.length()==3;
        assert feed.original(0)==0 && feed.original(1)==1 && feed.original(2)==2;
        assert feed.slot(0)==0 && feed.slot(1)==0 && feed.slot(2)==0;
        assert feed.at(0).hand==7 && feed.at(3).hand==0;
        assert feed.at(1).hp==54 && feed.at(3).hp==57 && feed.at(3).maxHp==68;
        assert feed.at(3).energy==1 && feed.at(3).enemy(0)==0;
        int work=feed.generated;
        assert feed.solve() && feed.generated==work;
        // Killing with Strike is possible, but the optimistic HP target
        // includes an unavailable recovery card. No route may be returned.
        assert !room(4,new int[]{6},STRIKE).solve();
        RecoveryFinish bash=room(3,new int[]{23},EAT,new Card(BASH,2,8,0,2));
        assert bash.solve() && bash.at(1).vulnerable(0)==2 && bash.at(2).hp==53;
        assert bash.original(0)==1 && bash.original(1)==0;

        RecoveryFinish drain=room(4,new int[]{1,3},DRAIN);
        assert drain.solve() && drain.length()==1 && drain.target(0)==-1;
        assert drain.at(1).hp==54 && drain.at(1).maxHp==65;
        assert !room(8,new int[]{1,3},DRAIN).solve();
        RecoveryFinish unarmor=new RecoveryFinish(50,65,3,0,54,new Card[]{DRAIN,STRIKE},
                new int[]{9},new int[]{1},new int[]{0});
        assert unarmor.solve() && unarmor.original(0)==1;
        assert unarmor.at(1).armor(0)==0 && unarmor.at(1).enemy(0)==4;
        RecoveryFinish strength=room(6,new int[]{10},DRAIN,new Card(FLEX,0,0,0,2),STRIKE);
        assert strength.solve() && strength.original(0)==1 && strength.at(1).strength==2;
        RecoveryFinish louse=new RecoveryFinish(50,65,3,0,53,new Card[]{STRIKE,EAT},
                new int[]{11},new int[]{0},new int[]{5});
        assert louse.solve() && louse.at(1).curl(0)==0 && louse.at(1).armor(0)==5;
        assert louse.at(1).enemy(0)==5 && louse.at(2).maxHp==68;

        RecoveryFinish pair=room(0,new int[]{1,1},STRIKE,STRIKE);
        assert pair.solve() && pair.target(0)==0 && pair.target(1)==1;
        assert pair.slot(0)==0 && pair.slot(1)==0 && pair.original(1)==1;
        RecoveryFinish swarm=room(0,new int[]{1,1,1,1,1},STRIKE,STRIKE,new Card(CLEAVE,1,8,0,0));
        assert swarm.solve() && swarm.length()==1 && swarm.original(0)==2;
        Card[] ten=new Card[10];
        for(int i=0;i<ten.length;i++) ten[i]=new Card(ATTACK,0,i+1,0,0);
        RecoveryFinish hard=room(0,new int[]{300,300,300,300,300},ten);
        assert !hard.solve() && hard.generated==LIMIT && hard.expanded<=hard.generated;
        assert hard.length()==0 && !hard.solve() && hard.generated==LIMIT;
        System.out.println("RecoveryFinishTest OK");
    }
}
