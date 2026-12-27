package sts1solver.fast;

import static sts1solver.fast.PhasePlanner.*;
import static sts1solver.fast.TurnPlanner.*;

/** A tiny artificial forecast. No game AI or game files are needed here. */
public final class PhasePlannerTest {
    private static Wave wave(int kind,int count) {
        Wave wave=new Wave();
        wave.n=count;
        for(int i=0;i<count;i++) {
            wave.kind[i]=kind;
            wave.hit[i]=1;
        }
        return wave;
    }
    private static final class ForecastStub implements Forecast {
        int calls;
        long trace;
        @Override public Wave after(Wave w,int changes) {
            calls++;
            trace=trace*257+changes;
            for(int i=0;i<w.n;i++) trace=trace*7+w.kind[i];
            if(changes==0) return w;
            Wave child=new Wave();
            for(int i=0;i<w.n;i++) {
                int code=(changes>>>(2*i))&3;
                if(code==KILL) continue;
                if(code==SURVIVE) child.kind[child.n++]=w.kind[i];
                else {
                    assert code==SPLIT && w.kind[i]<=ACID;
                    if(w.kind[i]==BOSS) { child.kind[child.n++]=SPIKE; child.kind[child.n++]=ACID; }
                    else for(int j=0;j<2;j++) child.kind[child.n++]=w.kind[i]==ACID?SMALL_ACID:SMALL_SPIKE;
                }
            }
            for(int i=0;i<child.n;i++) child.hit[i]=1;
            return child;
        }
    }
    private static Input input() {
        Input in=new Input();
        in.hp=24; in.enemies=1; in.enemyHp=30;
        in.energy=in.recharge=in.handSize=1;
        in.cards[1]=new Card(CLEAVE,1,8,0,0,false,false);
        in.hand=new int[]{1};
        in.draw=in.discard=new int[0];
        in.frames[0]=new Frame();
        return in;
    }
    private static PhasePlanner planner(Input in,ForecastStub f,Wave w,int cap) {
        return new PhasePlanner(in,f,w,30,5000000000L,cap,21,false);
    }
    private static void testAreaDraw() {
        // A single non-targeted hit, followed by a draw, must damage every
        // enemy before the newly drawn card is available for the next step.
        Input in=input();
        in.energy=in.recharge=2;
        in.enemyHp=10|(10<<8);
        in.cards[1]=new Card(POMMEL,1,5,0,1,false,false);
        in.cards[2]=new Card(CLEAVE,1,5,0,0,false,false);
        in.cards[3]=new Card(SLIMED,1,0,0,0,false,true);
        in.hand=new int[]{3,1,3};
        in.draw=new int[]{2};
        PhasePlanner p=planner(in,new ForecastStub(),wave(SMALL_SPIKE,2),10000);
        p.preferDeckDiversity();
        Proposal a=p.plan(80);
        assert a.win && a.round==0 && a.loss==0 && a.moves.length==2;
        assert token(a.moves[0])==1 && token(a.moves[1])==2;
        p.fillCheckpoints();
        assert a.checkpoints[1].enemy(0)==5 && a.checkpoints[1].enemy(1)==5;
        assert a.checkpoints[1].hand(2)==2;
        try {
            p.preferDeckDiversity();
            throw new AssertionError("Cannot change a live search");
        } catch(IllegalStateException expected) {}
    }
    private static void testBossWeak() {
        // Keep the same raw boss forecast on consecutive turns. One hit
        // uses Weak, one sees it expired. Offspring always start clean.
        for(int duration:new int[]{0,1,2,7}) {
            Input in=input();
            in.hp=100;
            in.weak=duration;
            in.cards[1]=new Card(CLEAVE,1,6,0,0,false,false);
            Wave w=wave(BOSS,1);
            w.hit[0]=38;
            PhasePlanner p=planner(in,new ForecastStub(),w,200000);
            Proposal a=p.plan(128);
            p.fillCheckpoints();
            assert a.win && a.loss==76-10*Math.min(duration,2);
            for(Position q:a.checkpoints) {
                if(q.kind(0)==BOSS) assert q.enemyWeak(0)==Math.max(0,duration-q.round());
                else for(int j=0;j<q.count();j++) assert q.enemyWeak(j)==0;
            }
        }
    }
    private static void testFullHandOrder() {
        Input in=input();
        in.hp=1; in.enemyHp=10;
        in.energy=in.recharge=2;
        in.cards[1]=new Card(POMMEL,1,1,0,2,true,false);
        in.cards[2]=new Card(SLIMED,1,0,0,0,false,true);
        in.cards[3]=new Card(INERT,-2,0,0,0,false,false);
        in.cards[4]=new Card(CLEAVE,0,10,0,0,false,false);
        in.hand=new int[]{1,2,3,3,3,3,3,3,3,3};
        in.draw=new int[]{4,3};
        PhasePlanner p=planner(in,new ForecastStub(),wave(SMALL_SPIKE,1),20000);
        Proposal a=p.plan(32);
        assert a.win && a.round==0 && a.moves.length==3;
        // Exhaust Slimed before playing the leftmost attack or the full
        // hand would prevent drawing the lethal card in the second slot.
        assert token(a.moves[0])==2 && token(a.moves[1])==1 && token(a.moves[2])==4;
        p.fillCheckpoints();
        assert a.checkpoints[2].handCount()==10;
    }

    private static void testEqualTargetHits() {
        Input in=input();
        in.hp=1; in.enemyHp=6|(6<<8);
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[2]=new Card(ANGER,0,6,0,0,true,false);
        in.hand=new int[]{1,2};
        PhasePlanner p=planner(in,new ForecastStub(),wave(SMALL_SPIKE,2),20000);
        Proposal a=p.plan(32);
        assert a.win && a.round==0 && a.moves.length==2;
        assert target(a.moves[0])==0 && target(a.moves[1])==1;
        p.fillCheckpoints();
        assert a.checkpoints[1].enemy(0)==0 && a.checkpoints[1].enemy(1)==6;
    }
    private static void testRetargetDraw() {
        Input in=input();
        in.hp=1; in.enemyHp=8|(6<<8);
        in.cards[1]=new Card(POMMEL,1,6,0,1,true,false);
        in.cards[2]=new Card(ANGER,0,8,0,0,true,false);
        in.hand=new int[]{1}; in.draw=new int[]{2};
        PhasePlanner p=planner(in,new ForecastStub(),wave(SMALL_SPIKE,2),20000);
        Proposal a=p.plan(32);
        // Only the second target works. Reusing the draw from the first
        // branch must not carry over that target's HP or draw twice.
        assert a.win && a.round==0 && a.moves.length==2;
        assert target(a.moves[0])==1 && target(a.moves[1])==0;
        p.fillCheckpoints();
        Position q=a.checkpoints[1];
        assert q.enemy(0)==8 && q.enemy(1)==0 && q.handCount()==1 && q.hand(0)==2;
        assert q.drawCount()==0 && q.discardCount()==1 && q.discarded(0)==1;
    }

    private static void testPowerOrder() {
        Input in=input();
        in.hp=1; in.enemyHp=8; in.energy=in.recharge=2;
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[2]=new Card(INFLAME,1,0,0,2,false,false);
        in.hand=new int[]{1,2};
        PhasePlanner p=planner(in,new ForecastStub(),wave(SMALL_SPIKE,1),20000);
        Proposal a=p.plan(32);
        // A power cannot be swapped across an attack it affects.
        assert a.win && a.round==0 && a.moves.length==2;
        assert token(a.moves[0])==2 && token(a.moves[1])==1;
        p.fillCheckpoints();
        assert a.checkpoints[1].strength()==2 && a.checkpoints[1].discardCount()==0;
    }
    private static void testDelayedSplit() {
        Input in=input();
        in.handSize=3; in.energy=in.recharge=2;
        in.cards[1]=new Card(CLEAVE,1,6,0,0,false,false);
        in.cards[2]=new Card(STRIKE,1,9,0,0,true,false);
        in.cards[3]=new Card(BASH,2,8,0,2,true,false);
        in.cards[4]=new Card(SLIMED,1,0,0,0,false,true);
        in.statusToken=4;
        in.hand=new int[]{2,3,3}; in.draw=new int[]{4,3,1};
        Wave w=wave(BOSS,1);
        ForecastStub forecast=new ForecastStub();
        PhasePlanner first=new PhasePlanner(in,forecast,w,30,5000000000L,50000,35,false);
        try {
            first.nextPass(5000000000L,120000,150,true);
            throw new AssertionError("A live pass must retain its workspace");
        } catch(IllegalStateException expected) {}
        Proposal a=first.plan(4);
        first.fillCheckpoints();
        assert a.win && a.loss==4 && a.round==4 && lostAfterSplit(a) && !slowAfterSplit(a);
        int[] saved=a.moves.clone();
        PhasePlanner safer=first.nextPass(5000000000L,120000,150,true);
        safer.improve(a);
        assert safer.advance(80,System.nanoTime()-1)==null;
        Proposal b=safer.plan(80);
        assert b.win && b.loss==2 && b.round==3;
        // Cold and reused shuffle/deal lookups must produce identical plays.
        PhasePlanner cold=new PhasePlanner(in,new ForecastStub(),wave(BOSS,1),30,
                5000000000L,120000,150,true);
        cold.improve(a);
        Proposal c=cold.plan(80);
        assert c.win && c.loss==b.loss && c.round==b.round && c.generated==b.generated;
        assert java.util.Arrays.equals(b.moves,c.moves);
        assert java.util.Arrays.equals(saved,a.moves) && a.loss==4;
    }
    private static Input splitDeck() {
        Input in=input();
        in.handSize=3; in.energy=in.recharge=2;
        in.cards[1]=new Card(CLEAVE,1,6,0,0,false,false);
        in.cards[2]=new Card(STRIKE,1,9,0,0,true,false);
        in.cards[3]=new Card(BASH,2,8,0,2,true,false);
        in.cards[4]=new Card(DEFEND,1,0,3,0,false,true);
        in.cards[5]=new Card(SLIMED,1,0,0,0,false,true);
        in.statusToken=5;
        return in;
    }
    private static void testFasterFinish() {
        // The first beam won without further damage after the boss split.
        // Another split HP can save turns at the very same health and cost.
        Input in=splitDeck();
        in.hand=new int[]{3,5,5}; in.draw=new int[]{5,2,4,3,3,1};
        PhasePlanner first=new PhasePlanner(in,new ForecastStub(),wave(BOSS,1),30,
                5000000000L,50000,35,false);
        Proposal a=first.plan(52);
        first.fillCheckpoints();
        assert a.win && a.loss==2 && a.round==6 && slowAfterSplit(a) && !lostAfterSplit(a);
        int[] saved=a.moves.clone();
        PhasePlanner standard=first.nextPass(5000000000L,40000,150,true);
        standard.improve(a);
        Proposal retry=standard.plan(32);
        assert retry.moves==null;
        PhasePlanner finish=standard.nextPass(5000000000L,40000,150,true);
        finish.improve(a);
        finish.preferBoardDiversity();
        Proposal b=finish.plan(32);
        assert b.win && !b.truncated && b.loss==a.loss && b.used==a.used && b.round==4;
        assert !slowAfterSplit(b);
        assert java.util.Arrays.equals(a.moves,saved) && a.round==6;
        try {
            finish.preferBoardDiversity();
            throw new AssertionError("Cannot change a live search");
        } catch(IllegalStateException expected) {}
    }

    private static void testBeforeSlam() {
        // A setup pass deliberately waits through a heavy hit. Preserving
        // that timing prevents even a perfect post-split finish from saving HP.
        Input in=input();
        in.cards[1]=new Card(STRIKE,1,15,0,0,true,false);
        in.cards[2]=new Card(CLEAVE,1,16,0,0,false,false);
        in.draw=new int[]{2,2};
        Wave w=wave(BOSS,1);
        w.hit[0]=10;
        PhasePlanner first=new PhasePlanner(in,new ForecastStub(),w,30,5000000000L,10000,35,true);
        Proposal a=first.plan(32);
        first.fillCheckpoints();
        assert a.win && a.loss==10 && a.round==2 && tryEarlySplit(a);
        int[] saved=a.moves.clone();
        PhasePlanner guided=first.nextPass(5000000000L,10000,35,false);
        guided.followSplit(a);
        assert guided.plan(32).moves==null;
        PhasePlanner capped=guided.nextPass(5000000000L,0,35,false);
        capped.beforeSlam(a);
        Proposal stopped=capped.plan(32);
        assert stopped.truncated && stopped.generated==0 && stopped.moves==null;

        PhasePlanner race=capped.nextPass(5000000000L,10000,35,false);
        race.beforeSlam(a);
        assert race.advance(32,System.nanoTime()-1)==null;
        Proposal b=race.plan(32);
        race.fillCheckpoints();
        assert b.win && b.loss==0 && b.round==1 && !tryEarlySplit(b);
        assert !b.checkpoints[b.moves.length-1].tookSlam;
        assert a.loss==10 && java.util.Arrays.equals(a.moves,saved);
        assert !tryEarlySplit(null) && !tryEarlySplit(stopped);

        // A long cleanup with damage can also qualify. An equally good
        // retry must leave the incumbent alone, including its checkpoints.
        in=input();
        in.hp=12;
        in.cards[1]=new Card(STRIKE,1,15,0,0,true,false);
        in.cards[2]=new Card(CLEAVE,1,4,0,0,false,false);
        in.draw=new int[]{2,2,2,2};
        w=wave(BOSS,1);
        w.hit[0]=20;
        PhasePlanner slow=planner(in,new ForecastStub(),w,10000);
        Proposal cleanup=slow.plan(32);
        slow.fillCheckpoints();
        assert cleanup.win && cleanup.round==4 && cleanup.loss==6;
        assert tryEarlySplit(cleanup) && lostAfterSplit(cleanup);
        PhasePlanner equal=slow.nextPass(5000000000L,10000,35,false);
        equal.beforeSlam(cleanup);
        assert equal.plan(32).moves==null;
        assert cleanup.checkpoints[cleanup.moves.length-1].round()==4;
    }

    private static void testSpareBudget() {
        // When a wide defensive pass finds no improvement, concentrating
        // its unused expansions on distinct boards can still save health.
        Input in=splitDeck();
        in.hand=new int[]{2,5,4}; in.draw=new int[]{3,5,3,3,5,3};
        PhasePlanner first=new PhasePlanner(in,new ForecastStub(),wave(BOSS,1),30,
                5000000000L,50000,35,false);
        Proposal a=first.plan(52);
        first.fillCheckpoints();
        assert a.win && a.loss==4 && lostAfterSplit(a);
        PhasePlanner guard=first.nextPass(5000000000L,120000,150,true);
        guard.improve(a);
        Proposal initial=guard.plan(80);
        assert !initial.win && !initial.truncated && initial.moves==null;
        PhasePlanner alternate=guard.refineWithinBudget(5000000000L,18000);
        alternate.improve(a);
        alternate.preferBoardDiversity();
        Proposal b=alternate.plan(12);
        assert b.win && !b.truncated && b.loss==3 && a.loss==4;
        assert b.generated<=18000 && b.generated+initial.generated<=120000;

        int cap=initial.generated+2;
        PhasePlanner tight=first.nextPass(5000000000L,cap,150,true);
        tight.improve(a);
        Proposal full=tight.plan(80);
        assert !full.truncated && full.generated==initial.generated;
        PhasePlanner last=tight.refineWithinBudget(5000000000L,18000);
        last.improve(a);
        last.preferBoardDiversity();
        Proposal partial=last.plan(12);
        assert partial.truncated && partial.moves==null && partial.generated==2;
        assert partial.generated+full.generated==cap;
    }

    private static void testPackedHands() {
        // The extra unheld draw face disables the packed path without
        // changing any legal move. Both searches must visit exactly the
        // same prefixes, even at a budget cut and across a reshuffle.
        java.util.Random rng=new java.util.Random(216);
        int[] limits={0,1,15,1023,1024,1025,8000,8000};
        for(int i=0;i<96;i++) {
            Input in=input();
            in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
            in.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
            in.cards[3]=new Card(BASH,2,8,0,2,true,false);
            in.cards[4]=new Card(SLIMED,1,0,0,0,false,true);
            in.cards[5]=new Card(ETHEREAL,-2,0,0,0,false,false);
            in.cards[6]=new Card(STRIKE,0,6,0,0,true,false);
            in.statusToken=4;
            in.handSize=5; in.energy=in.recharge=3;
            in.hp=1+rng.nextInt(24);
            in.block=rng.nextInt(5); in.weak=rng.nextInt(4);
            in.vulnerable=rng.nextInt(3);
            in.frames[0].weak=rng.nextInt(3); in.frames[0].frail=rng.nextInt(3);
            in.strength=rng.nextInt(5)-2; in.dexterity=rng.nextInt(5)-2;
            in.hand=new int[i%3==0?10:5];
            in.draw=new int[rng.nextInt(7)];
            in.discard=new int[i%3==0?6:i%3==1?12:0];
            for(int[] pile:new int[][]{in.hand,in.draw,in.discard})
                for(int k=0;k<pile.length;k++) pile[k]=1+rng.nextInt(6);
            for(int k=0;k<in.seeds.length;k++) in.seeds[k]=rng.nextLong();
            Wave a=wave(BOSS,1),b=wave(BOSS,1);
            a.hit[0]=b.hit[0]=1+rng.nextInt(8);
            a.status[0]=b.status[0]=rng.nextInt(3);
            int cap=limits[i%limits.length];
            ForecastStub fa=new ForecastStub(),fb=new ForecastStub();
            PhasePlanner packed=planner(in,fa,a,cap);
            if((i&1)==0) packed.preferDeckDiversity();
            Proposal x=packed.plan(16);
            if(x.moves!=null) packed.fillCheckpoints();
            in.cards[15]=new Card(POMMEL,1,9,0,1,true,false);
            PhasePlanner general=planner(in,fb,b,cap);
            if((i&1)==0) general.preferDeckDiversity();
            Proposal y=general.plan(16);
            if(y.moves!=null) general.fillCheckpoints();
            samePackedResult(x,y,fa,fb,i);
        }
    }

    private static void samePackedResult(Proposal x,Proposal y,ForecastStub fa,ForecastStub fb,int i) {
        assert x.win==y.win && x.loss==y.loss && x.used==y.used && x.round==y.round;
        assert x.truncated==y.truncated && x.remaining==y.remaining && fa.calls==fb.calls;
        assert fa.trace==fb.trace : "different forecasts at trial "+i;
        assert x.generated==y.generated && x.expanded==y.expanded;
        assert java.util.Arrays.equals(x.moves,y.moves) : "different path at trial "+i;
        if(x.moves!=null) for(int k=0;k<x.moves.length;k++) {
            Position u=x.checkpoints[k],v=y.checkpoints[k];
            assert u.hp==v.hp && u.maxHp==v.maxHp && u.vulnerable==v.vulnerable;
            assert u.energy==v.energy && u.block==v.block && u.loss==v.loss;
            assert u.wave.n==v.wave.n && u.weak==v.weak && u.playerWeak==v.playerWeak;
            assert u.frail==v.frail && u.tookSlam==v.tookSlam && u.rank==v.rank;
            for(int j=0;j<u.wave.n;j++) assert u.kind(j)==v.kind(j) && u.move(j)==v.move(j);
            assert u.n==v.n && u.hand==v.hand && u.shuffle==v.shuffle;
            assert u.draw==v.draw && u.d0==v.d0 && u.d1==v.d1 && u.d2==v.d2;
            assert u.discard==v.discard && u.x0==v.x0 && u.x1==v.x1 && u.x2==v.x2;
        }
    }

    private static void testPackedBoundaries() {
        // Include byte values around the sign bit, splits, kills, all four
        // lanes, full single-word discards and draws straddling a word.
        int[] health={255,254,129,127,33,31};
        int[] draws={0,4,5,6,16,17,32};
        int[] vuln={0,1,2,127,128,129};
        java.util.Random r=new java.util.Random(4137);
        for(int trial=0;trial<84;trial++) {
            Input in=input();
            in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
            in.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
            in.cards[3]=new Card(BASH,2,8,0,2,true,false);
            in.cards[4]=new Card(SLIMED,1,0,0,0,false,true);
            in.cards[5]=new Card(ETHEREAL,-2,0,0,0,false,false);
            in.cards[6]=new Card(INERT,-2,0,0,0,false,false);
            in.statusToken=4;
            in.handSize=5; in.energy=in.recharge=3;
            in.hand=new int[]{1,2,1,3,trial%3==0?5:4};
            in.draw=new int[draws[trial%draws.length]];
            in.discard=new int[9+trial%3];
            for(int[] pile:new int[][]{in.draw,in.discard})
                for(int k=0;k<pile.length;k++) pile[k]=1+r.nextInt(6);
            for(int k=0;k<in.seeds.length;k++) in.seeds[k]=r.nextLong();
            int n=1+trial%4, max=0;
            Wave a=wave(BOSS,n),b=wave(BOSS,n);
            in.enemyHp=0; in.hp=10; in.weak=trial%3;
            in.frames[0].frail=trial%2; in.frames[0].weak=(trial/2)%2;
            for(int j=0;j<n;j++) {
                int h=health[(trial/4+j)%health.length];
                int kind=n==1?BOSS:n==2?(j==0?SPIKE:ACID):n==3 && j==2?ACID:SMALL_SPIKE;
                a.kind[j]=b.kind[j]=kind;
                a.hit[j]=b.hit[j]=2+j;
                a.status[j]=b.status[j]=j==0?trial%3:0;
                a.weak[j]=b.weak[j]=j==1?1:0;
                a.frail[j]=b.frail[j]=j==2?1:0;
                int hp=kind>ACID && j==0?6:trial/4%3==0?h:h/2+1;
                max|=h<<(j*8); in.enemyHp|=hp<<(j*8);
                in.vulnerable|=vuln[(trial/4+j)%vuln.length]<<(j*8);
            }
            ForecastStub fa=new ForecastStub(),fb=new ForecastStub();
            PhasePlanner p=new PhasePlanner(in,fa,a,max,5000000000L,4096,21,false);
            if(trial%3==0) p.focusAcid();
            if(trial%3==1) p.preferDeckDiversity();
            Proposal x=p.plan(16);
            if(x.moves!=null) p.fillCheckpoints();
            in.cards[15]=new Card(POMMEL,1,9,0,1,true,false);
            PhasePlanner q=new PhasePlanner(in,fb,b,max,5000000000L,4096,21,false);
            if(trial%3==0) q.focusAcid();
            if(trial%3==1) q.preferDeckDiversity();
            Proposal y=q.plan(16);
            if(y.moves!=null) q.fillCheckpoints();
            samePackedResult(x,y,fa,fb,trial);
        }
    }

    private static final class QuietForecast implements Forecast {
        private final ForecastStub regular=new ForecastStub();
        @Override public Wave after(Wave w,int changes) {
            if(changes==0 && w.boss()) {
                Wave next=wave(BOSS,1);
                next.move[0]=(w.move[0]+1)%3;
                next.hit[0]=next.move[0]==2?12:0;
                return next;
            }
            if(changes==0 && w.kind[0]==SPIKE && w.hit[0]==0) {
                Wave next=wave(SPIKE,2);
                next.kind[1]=ACID;
                next.hit[0]=3; next.hit[1]=5;
                return next;
            }
            Wave next=regular.after(w,changes);
            if(w.boss() && changes==SPLIT) {
                next.hit[0]=next.hit[1]=0;
                next.frail[0]=1;
                next.weak[1]=1;
            } else if(!next.boss())
                for(int j=0;j<next.n;j++) next.hit[j]=next.kind[j]==ACID?5:3;
            return next;
        }
    }
    private static void testQuietSplit() {
        // Both large slimes open with a debuff. The normal and shuffle
        // beams die, but keeping alternative setups to focus Acid can win.
        Input in=input();
        in.hp=6; in.enemyHp=76; in.handSize=4; in.energy=in.recharge=3;
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[3]=new Card(BASH,2,8,0,2,true,false);
        in.cards[4]=new Card(SLIMED,1,0,0,0,false,true);
        in.statusToken=4;
        in.hand=new int[]{4,3,3,2}; in.draw=new int[]{1,1,4,1,4,1};
        PhasePlanner first=new PhasePlanner(in,new QuietForecast(),wave(BOSS,1),76,
                5000000000L,600000,21,false);
        Proposal a=first.plan(128);
        assert !a.win && !a.truncated && quietSplit(a);
        first.fillCheckpoints();
        int[] saved=a.moves.clone();
        PhasePlanner shuffle=first.nextPass(5000000000L,180000,21,false);
        shuffle.preferDeckDiversity();
        Proposal b=shuffle.plan(80);
        assert !b.win && !b.truncated;
        PhasePlanner focus=shuffle.refineWithinBudget(5000000000L,40000);
        focus.focusAcid();
        Proposal win=focus.plan(64);
        assert win.win && !win.truncated && win.loss==2 && win.round==8;
        assert !quietSplit(win) && !quietSplit(null);
        assert win.generated<=40000 && b.generated+win.generated<=180000;
        assert java.util.Arrays.equals(saved,a.moves) && quietSplit(a);
        Proposal ordinary=shuffle.nextPass(5000000000L,40000,21,false).plan(64);
        assert !ordinary.win;
        try {
            focus.focusAcid();
            throw new AssertionError("Cannot change a live search");
        } catch(IllegalStateException expected) {}
    }

    private static void testLimits() {
        Input in=input();
        ForecastStub forecast=new ForecastStub();
        Wave w=wave(BOSS,1);
        for(int cap=0;cap<=2;cap++) {
            PhasePlanner p=planner(in,forecast,w,cap);
            Proposal partial=p.plan(128);
            assert partial.truncated && partial.moves==null;
            assert partial.generated==cap && p.generated()==cap;
            assert p.plan(128)==partial && p.generated()==cap;
            // A later pass has its own budget. It can solve the original
            // position without presenting the truncated result as complete.
            Proposal retry=p.nextPass(5000000000L,100000,35,false).plan(128);
            assert retry.win && !retry.truncated && partial.truncated;
        }
        PhasePlanner deadline=new PhasePlanner(in,forecast,w,30,0L,100000,35,false);
        Proposal stopped=deadline.plan(128);
        assert stopped.truncated && stopped.generated==0 && stopped.moves==null;
        Proposal extra=deadline.refineWithinBudget(5000000000L,18000).plan(12);
        assert extra.truncated && extra.generated==0 && extra.moves==null;
    }
    public static void main(String[] args) {
        testLimits();
        testPackedHands();
        testPackedBoundaries();
        testQuietSplit();
        testDelayedSplit();
        testFasterFinish();
        testSpareBudget();
        testBeforeSlam();
        testRetargetDraw();
        testPowerOrder();
        testFullHandOrder();
        testEqualTargetHits();
        testBossWeak();
        testAreaDraw();
        ForecastStub forecast=new ForecastStub();
        Wave w=wave(BOSS,1);
        Input in=input();
        PhasePlanner planner=planner(in,forecast,w,100000);
        assert planner.advance(128,System.nanoTime()-1)==null;
        assert planner.generated()==0;
        Proposal a=planner.plan(128);
        assert a.win && a.loss==1 && a.round==3 && a.moves.length==7;
        assert !lostAfterSplit(a) && !slowAfterSplit(a); // the only hit landed before the split
        planner.fillCheckpoints();
        assert a.checkpoints[0].enemy(0)==30;
        assert a.checkpoints[3].splitting(0);
        assert a.checkpoints[4].count()==2 && a.checkpoints[4].enemy(1)==14;
        assert a.checkpoints[5].splitting(0) && a.checkpoints[5].splitting(1);
        assert a.checkpoints[6].count()==4 && a.checkpoints[6].enemy(3)==6;
        for(int i=0;i<7;i++) assert index(a.moves[i])==(i%2==0?0:END);
        int calls=forecast.calls;
        assert calls>=2;
        assert planner.plan(128)==a;
        Proposal again=planner(in,forecast,w,100000).plan(128);
        assert again.win && java.util.Arrays.equals(a.moves,again.moves) && calls==forecast.calls;
        PhasePlanner defensive=planner(in,forecast,w,100000);
        defensive.improve(a);
        assert defensive.plan(128).moves==null;
        PhasePlanner reorder=planner(in,forecast,w,100000);
        reorder.followSplit(a);
        assert reorder.advance(32,System.nanoTime()-1)==null;
        assert reorder.plan(32).moves==null; // equal score cannot replace the winner
        assert a.win && a.loss==1 && java.util.Arrays.equals(a.moves,again.moves);
        in.hp=1;
        Proposal loss=planner(in,forecast,w,100000).plan(128);
        assert !lostAfterSplit(null) && !lostAfterSplit(loss);
        assert !slowAfterSplit(null) && !slowAfterSplit(loss);
        assert !quietSplit(loss);
        assert !loss.win && !loss.truncated && loss.loss==1 && index(loss.moves[loss.moves.length-1])==END;
        try {
            planner(in,forecast,w,100000).followSplit(loss);
            throw new AssertionError("A loss cannot constrain the second pass");
        } catch(IllegalArgumentException expected) {}
        in.hp=24; in.fire=35; in.forced=true;
        Proposal pot=planner(in,forecast,w,100000).plan(128);
        assert pot.win && pot.moves.length==1 && index(pot.moves[0])==FIRE && pot.used==1;
        in.forced=false; in.potionExpectedHp=1;
        Proposal save=planner(in,forecast,w,100000).plan(128);
        assert save.win && save.loss==1 && save.used==0 && save.round==3;
        in.potionExpectedHp=0;
        Proposal drink=planner(in,forecast,w,100000).plan(128);
        assert drink.win && drink.loss==0 && drink.used==1 && drink.round==0;
        boolean error=false;
        try { planner(input(),forecast,w,100).plan(0); } catch(IllegalArgumentException e) { error=true; }
        assert error;
        System.out.println("PhasePlannerTest OK: early split, packed hands, quiet split, split safeguards, faster finish, spare budgets, attack order, draw cap, Weak, replay, potion and truncation");
    }
}
