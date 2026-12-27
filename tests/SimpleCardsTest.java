package sts1solver.fast;

import static sts1solver.fast.SimpleCards.*;
import static sts1solver.fast.TurnPlanner.*;

/** Game-free checks for the cards routed through the hand-order planner. */
public final class SimpleCardsTest {
    private static Input fight(int kind,int cost,int hit,int magic,boolean aimed) {
        Input in=new Input();
        in.hp=60; in.energy=in.recharge=3; in.handSize=5;
        in.enemies=2; in.enemyHp=Input.pack(50,0)|Input.pack(50,1);
        in.hand=new int[]{1,2}; in.draw=new int[0]; in.discard=new int[]{3,2};
        in.cards[1]=new Card(kind,cost,hit,0,magic,aimed,hit==0);
        in.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[3]=new Card(DEFEND,1,0,5,0,false,true);
        in.frames[0]=new Frame(); in.frames[1]=new Frame();
        in.frames[0].attacks[0]=6;
        return in;
    }

    private static State play(Input in) {
        HandOrderKernel kernel=new HandOrderKernel(in,false,false);
        State before=kernel.root(),out=new State();
        int move=code(0,1,in.cards[1].aimed?0:-1,-1,0);
        assert kernel.step(before,out,move,0);
        assert before.handCount()==2 && before.energy()==3 && before.shuffleCount()==0;
        return out;
    }

    public static void main(String[] args) {
        assert kind("Blind")==BLIND && kind("Go for the Eyes")==GO_FOR_THE_EYES;
        assert kind("FearNoEvil")==FEAR_NO_EVIL && kind("unmapped")==0;
        for(int kind:new int[]{BLIND,TRIP}) {
            Input in=fight(kind,0,0,2,false);
            in.artifact=Input.pack(1,0);
            State out=play(in);
            assert out.enemyArtifact(0)==0 && out.enemyWeak(0)==0 && out.enemyVulnerable(0)==0;
            assert out.enemyWeak(1)+out.enemyVulnerable(1)==2;
        }
        for(int kind:new int[]{DROPKICK,HEEL_HOOK}) {
            Input in=fight(kind,1,5,0,true);
            assert play(in).handCount()==1 && play(in).energy()==2;
            if(kind==DROPKICK) in.vulnerable=2; else in.weak=2;
            in.enemyHp=Input.pack(1,0)|Input.pack(50,1);
            State out=play(in);
            assert out.enemy(0)==0 && out.energy()==3 && out.handCount()==2;
            assert out.shuffleCount()==1 && out.discardCount()==1 && out.discarded(0)==1;
            assert out.hand(1)!=1;
        }
        Input in=fight(HEAVY_BLADE,2,14,5,true);
        in.strength=-2;
        assert play(in).enemy(0)==46;
        in.strength=3;
        assert play(in).enemy(0)==21;
        in=fight(OUTMANEUVER,1,0,magic(OUTMANEUVER,true,0),false);
        in.energizedBlue=2;
        State out=play(in),next=new State();
        assert out.energized()==3 && out.energizedBlue()==2;
        assert new CombatKernel(in).step(out,next,END);
        assert next.energy()==8 && next.energized()==0 && next.energizedBlue()==0;
        in=fight(TERROR,1,0,magic(TERROR,false,0),true);
        assert play(in).enemyVulnerable(0)==99;
        in.artifact=1;
        out=play(in);
        assert out.enemyArtifact(0)==0 && out.enemyVulnerable(0)==0 && out.discardCount()==2;
        in=fight(GO_FOR_THE_EYES,0,3,1,true);
        assert play(in).enemyWeak(0)==1;
        in.frames[0].attacks[0]=0;
        assert play(in).enemyWeak(0)==0;
        in=fight(COMPILE_DRIVER,1,7,1,true);
        in.enemies=1; in.enemyHp=50; in.slots=3;
        assert play(in).handCount()==1;
        in.orbs=LIGHTNING|(LIGHTNING<<2);
        assert play(in).handCount()==2;
        in.orbs|=FROST<<4;
        assert play(in).handCount()==3;
        in=fight(FEAR_NO_EVIL,1,8,0,true);
        in.stance=WRATH;
        out=play(in);
        assert out.stance()==CALM && out.enemy(0)==34;
        in.frames[0].attacks[0]=0;
        assert play(in).stance()==WRATH;
        in=fight(INDIGNATION,1,0,3,false);
        in.stance=CALM;
        out=play(in);
        assert out.stance()==WRATH && out.energy()==4 && out.enemyVulnerable(1)==0;
        in.stance=WRATH;
        out=play(in);
        assert out.stance()==WRATH && out.enemyVulnerable(0)==3 && out.enemyVulnerable(1)==3;
        System.out.println("SimpleCardsTest OK");
    }
}
