package sts1solver.fast;

import java.util.Arrays;
import static sts1solver.fast.TurnPlanner.*;

/**
 * Small numerical snapshots from paired field regressions. The native
 * harness remains the authority for legal actions and enemy schedules.
 */
public final class PlannerRegressionTest {
    private static Input start(int life,int enemy,int[] hand,int[] draw,long... seeds) {
        Input in=new Input();
        in.hp=life; in.enemies=1; in.enemyHp=enemy;
        in.energy=in.recharge=3;
        in.handSize=5;
        in.hand=hand; in.draw=draw; in.discard=new int[0];
        System.arraycopy(seeds,0,in.seeds,0,seeds.length);
        return in;
    }

    private static Input discard() {
        Input in=start(70,44,new int[]{1,2,2,3,2,4,1},new int[]{5,6,2,2,1,1,1,7,8},
                2519924878414141469L,1892256606968676527L,4115383909408131376L);
        in.cards[1]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[3]=new Card(BLADES,1,0,0,3,false,true);
        in.cards[4]=new Card(SURVIVOR,1,0,8,0,false,true);
        in.cards[5]=new Card(CLOAK,1,0,6,1,false,true);
        in.cards[6]=new Card(NEUTRALIZE,0,3,0,1,true,false);
        in.cards[7]=new Card(DAGGER,1,9,0,0,true,false);
        in.cards[8]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.cards[in.shivToken=9]=new Card(SHIV,0,4,0,0,true,false);
        int[] hit={12,7,7,0,17,12,0}, guard={0,0,5,5,9,0,5};
        for(int i=0;i<hit.length;i++) {
            Frame f=in.frames[i]=new Frame();
            f.attacks[0]=hit[i]; f.armor[0]=guard[i];
        }
        return in;
    }

    private static Input sleeper(boolean late) {
        Input in=late?start(80,115,new int[]{1,2,2,1,1},new int[]{2,3,4,5,2,6,7,2,8,1},
                7244773284013192937L,-2047203156742353902L,1765564614283799154L):
                start(80,112,new int[]{1,2,3,4,3},new int[]{5,5,5,6,3,3,7,5,3,8},
                        4065001818192262691L,8791395171987669940L,5671084488289359262L);
        int[] id=late?new int[]{7,3,2,8,1,5,6,4}:new int[]{1,2,3,4,5,6,7,8};
        return sleepingDuel(in,id);
    }

    private static Input earlyWake() {
        Input in=start(80,115,new int[]{1,2,1,3,4},new int[]{5,1,6,3,3,1,1,7,3,8},
                -707242317757311453L,-9087965437591800495L,-452146486921325416L);
        return sleepingDuel(in,new int[]{4,2,1,8,3,6,7,5});
    }

    private static Input sleepingDuel(Input in,int[] id) {
        in.cards[id[0]]=new Card(WAVE,1,5,5,0,true,false);
        in.cards[id[1]]=new Card(INFLAME,1,0,0,3,false,false);
        in.cards[id[2]]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[id[3]]=new Card(BASH,2,10,0,3,true,false);
        in.cards[id[4]]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[id[5]]=new Card(ANGER,0,8,0,0,true,false);
        in.cards[id[6]]=new Card(POMMEL,1,9,0,1,true,false);
        in.cards[id[7]]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.attrition=in.branching=true;
        Frame[] sleeping=new Frame[3],awake=new Frame[MAX_TURNS];
        for(int i=0;i<sleeping.length;i++) {
            Frame f=sleeping[i]=new Frame();
            f.sleeping=true; f.armor[0]=8;
        }
        for(int i=0;i<awake.length;i++) {
            Frame f=awake[i]=new Frame();
            f.moves[0]=i;
            f.strength=f.dexterity=-2*(i/3);
            f.attacks[0]=i%3==2?0:20;
        }
        in.frames[0]=sleeping[0];
        in.branch=(prev,r,mask,wake)->prev.sleeping
                ?(!wake && r<sleeping.length?sleeping[r]:awake[0]):awake[prev.moves[0]+1];
        return in;
    }

    private static Input awake() {
        Input in=start(73,108,new int[]{1,2,2,3,4},new int[]{2,5,6,7,8},
                -7155048213561830711L,3872821493804473073L,4684436856483446015L,2069278937848957290L);
        in.discard=new int[]{2,2,9,1,1};
        in.attrition=true;
        in.strength=in.dexterity=-2;
        in.cards[1]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[3]=new Card(BASH,2,8,0,2,true,false);
        in.cards[4]=new Card(DEFEND,1,0,8,0,false,true);
        in.cards[5]=new Card(SHRUG,1,0,11,0,false,true);
        in.cards[6]=new Card(INFLAME,1,0,0,2,false,false);
        in.cards[7]=new Card(WAVE,1,5,5,0,true,false);
        in.cards[8]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.cards[9]=new Card(ANGER,0,6,0,0,true,false);
        for(int i=0;i<MAX_TURNS;i++) {
            Frame f=in.frames[i]=new Frame();
            f.strength=f.dexterity=-2*(1+i/3);
            f.attacks[0]=i%3==2?0:20;
        }
        return in;
    }

    private static Input delayedDraw() {
        // Playing Shrug immediately avoids eight hit points of damage now,
        // but changes when the next Cleave comes back.
        Input in=start(63,34 | (41<<10) | (42<<20),new int[]{1,1,2,3,4},new int[]{1,5,3,6,7},
                5961272627868015178L,6264434505674278244L,-811927997850413009L,-7581766098812934382L);
        in.enemies=3;
        in.artifact=1 | (1<<10) | (1<<20);
        in.discard=new int[]{3,8,3,3,1,9,9,9,9,9,9};
        in.cards[1]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[2]=new Card(SHRUG,1,0,8,0,false,true);
        in.cards[3]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[4]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.cards[5]=new Card(CLEAVE,1,8,0,0,false,false);
        in.cards[6]=new Card(CLEAVE,1,11,0,0,false,false);
        in.cards[7]=new Card(BASH,2,8,0,2,true,false);
        in.cards[8]=new Card(ANGER,0,8,0,0,true,false);
        in.cards[in.statusToken=9]=new Card(ETHEREAL,-2,0,0,0,false,false);
        for(int i=0;i<10;i++) {
            Frame f=in.frames[i]=new Frame();
            for(int j=0;j<3;j++) {
                if((i+j)%2==0) f.attacks[j]=10;
                else f.status[j]=3;
            }
        }
        return in;
    }

    private static Input enrage() {
        Input in=start(72,88,new int[]{1,2,3,4,5,2},new int[]{2,6,5,2,5,7,8,5},
                -617318923020299706L,4021448457708198323L,7293578826834694580L);
        in.cards[1]=new Card(MIRACLE,0,0,0,1,false,true);
        in.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[3]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.cards[4]=new Card(VIGILANCE,2,0,8,0,false,true);
        in.cards[5]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[6]=new Card(ERUPTION,1,9,0,0,true,false);
        in.cards[7]=new Card(STRIKE,1,9,0,0,true,false);
        in.cards[8]=new Card(VIGILANCE,2,0,12,0,false,true);
        in.frames[0]=new Frame();
        for(int i=1;i<MAX_TURNS;i++) {
            Frame f=in.frames[i]=new Frame();
            f.enrage=3;
            f.vulnerable=(4-i%3)%3;
            f.attacks[0]=i%3==1?8:16;
        }
        return in;
    }

    // A greedy t3 Cleave leaves one avoidable point of damage. Altering
    // target allocation and discard order keeps the defence and the t5 kill.
    private static Input sentries() {
        Input in=start(80,42|Input.pack(40,1)|Input.pack(42,2),
                new int[]{1,2,2,3,2},new int[]{3,4,5,3,6,7,7},
                -8846139601447196757L,4846357615888740653L,5307031743829041437L);
        in.enemies=3;
        in.artifact=1|Input.pack(1,1)|Input.pack(1,2);
        in.cards[1]=new Card(ANGER,0,6,0,0,true,false);
        in.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[3]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[4]=new Card(SHRUG,1,0,8,0,false,true);
        in.cards[5]=new Card(BASH,2,8,0,2,true,false);
        in.cards[6]=new Card(WAVE,1,5,5,0,true,false);
        in.cards[7]=new Card(CLEAVE,1,8,0,0,false,false);
        in.cards[in.statusToken=8]=new Card(ETHEREAL,-2,0,0,0,false,false);
        for(int r=0;r<MAX_TURNS;r++) {
            Frame f=in.frames[r]=new Frame();
            for(int i=0;i<in.enemies;i++)
                if((i+r)%2==0) f.status[i]=2;
                else f.attacks[i]=9;
        }
        return in;
    }

    private static Input cultists(Input in) {
        in.enemies=3;
        for(int r=0;r<MAX_TURNS;r++) {
            Frame f=in.frames[r]=new Frame();
            if(r>0) Arrays.fill(f.attacks,1+5*r);
        }
        return in;
    }

    private static Input groupStrength() {
        Input in=start(80,51|Input.pack(54,1)|Input.pack(52,2),
                new int[]{1,2,2,2,3},new int[]{4,2,5,6,7,8,5,5,2,8,9,5},
                -4674179251783985203L,5676763842203707629L,-3601291578414869155L);
        in.cards[1]=new Card(INFLAME,1,0,0,3,false,false);
        in.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[3]=new Card(WAVE,1,5,5,0,true,false);
        in.cards[4]=new Card(CLEAVE,1,11,0,0,false,false);
        in.cards[5]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[6]=new Card(BASH,2,8,0,2,true,false);
        in.cards[7]=new Card(ANGER,0,6,0,0,true,false);
        in.cards[8]=new Card(CLEAVE,1,8,0,0,false,false);
        in.cards[9]=new Card(ETHEREAL,-2,0,0,0,false,false);
        return cultists(in);
    }

    private static Input groupTargets() {
        Input in=start(80,54|Input.pack(56,1)|Input.pack(56,2),
                new int[]{1,2,3,4,5},new int[]{3,6,3,7,7,5,7,8,9,3,7,7},
                8569645250705986334L,-4262111068874497494L,-4034352001048683728L);
        in.cards[1]=new Card(ANGER,0,6,0,0,true,false);
        in.cards[2]=new Card(CLEAVE,1,8,0,0,false,false);
        in.cards[3]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[4]=new Card(BASH,2,8,0,2,true,false);
        in.cards[5]=new Card(CLEAVE,1,11,0,0,false,false);
        in.cards[6]=new Card(WAVE,1,5,5,0,true,false);
        in.cards[7]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[8]=new Card(INFLAME,1,0,0,2,false,false);
        in.cards[9]=new Card(ETHEREAL,-2,0,0,0,false,false);
        return cultists(in);
    }

    private static Input groupWrath() {
        Input in=start(72,52|Input.pack(55,1)|Input.pack(51,2),
                new int[]{1,2,2,3,4,2},new int[]{5,3,3,2,6,7,7,8,3,9},
                7410590584750815625L,-8657334733890886320L,-5678698226213958429L);
        in.cards[1]=new Card(MIRACLE,0,0,0,1,false,true);
        in.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[3]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[4]=new Card(ERUPTION,1,9,0,0,true,false);
        in.cards[5]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.cards[6]=new Card(POMMEL,2,15,0,2,true,false);
        in.cards[7]=new Card(CLEAVE,0,8,0,0,false,false);
        in.cards[8]=new Card(VIGILANCE,2,0,8,0,false,true);
        in.cards[9]=new Card(CLEAVE,0,5,0,0,false,false);
        return cultists(in);
    }

    private static void check(Input in,int damage,int turns) {
        Job one=new Job(in,260000,5000000000L);
        Route result=one.advance(Long.MAX_VALUE);
        assert result!=null && result.moves!=null;
        assert result.potions==0 && result.loss<=damage;
        assert result.loss<damage || result.round+1<=turns : result.round+1;
        Job sliced=new Job(in,260000,5000000000L);
        assert sliced.advance(System.nanoTime()-1)==null && sliced.generated()==0;
        Route resumed=null;
        for(int i=0;i<10000 && resumed==null;i++)
            resumed=sliced.advance(System.nanoTime()+100000L);
        assert resumed!=null && sliced.generated()==one.generated();
        assert Arrays.equals(resumed.moves,result.moves);
        State[] checks=checkpoints(in,result);
        for(int i=0;i<checks.length;i++) {
            int move=result.moves[i];
            if(index(move)==END) continue;
            assert index(move)<checks[i].handCount();
            assert token(move)==checks[i].hand(index(move));
            assert checks[i].loss()<=result.loss;
        }
    }

    private static void budgets() {
        for(int limit:new int[]{0,1,2,1023,1024}) {
            Route partial=solve(sentries(),limit,Long.MAX_VALUE);
            assert partial.generated==limit && !partial.settled;
        }
        Search stopped=new Search(sentries(),1024,0);
        stopped.generated=1023;
        assert !stopped.admit() && stopped.stopped && stopped.generated==1023;
        Search finalSlot=new Search(sentries(),1024,Long.MAX_VALUE);
        finalSlot.generated=1023;
        assert finalSlot.admit() && finalSlot.generated==1024;
        assert !finalSlot.admit() && finalSlot.generated==1024 && finalSlot.stopped;
    }

    public static void main(String[] args) {
        budgets();
        check(discard(),0,3);
        check(delayedDraw(),17,4);
        check(awake(),61,7);
        check(sentries(),12,5);
        check(groupStrength(),25,4);
        check(groupTargets(),34,4);
        check(groupWrath(),0,2);
        check(enrage(),48,5);
        check(sleeper(false),15,6);
        check(sleeper(true),15,7);
        check(earlyWake(),15,5);
        System.out.println("PlannerRegressionTest OK: discard choices, wake timings, stance changes, groups and sliced search");
    }
}
