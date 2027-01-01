package sts1solver.probe;

import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.relics.Orichalcum;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collections;
import sts1solver.drive.Driver;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.World;
import sts1solver.search.Action;
import sts1solver.search.Legal;
import sts1solver.search.PotionPolicy;
import sts1solver.search.QuickSession;
import sts1solver.search.Solver;
import sts1solver.util.Log;

/** Count calls independently of QuickSession's own counters. Run in a
 * separate diagnostic JVM. The additional legacy-copy replay stays
 * outside the measured region, just as in the paired benchmark. */
public final class NumericCheck {
    private final BattleBench bench;
    private final Method setup, signature, check;

    private NumericCheck() throws Exception {
        Constructor<BattleBench> ctor=BattleBench.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        bench=ctor.newInstance();
        setup=BattleBench.class.getDeclaredMethod("setup",String.class,long.class);
        signature=BattleBench.class.getDeclaredMethod("signature");
        check=BattleBench.class.getDeclaredMethod("check",World.class,Solver.Result.class);
        setup.setAccessible(true);
        signature.setAccessible(true);
        check.setAccessible(true);
    }

    private static void require(boolean ok,String issue) {
        if(!ok) throw new AssertionError(issue+NumericProbe.counters());
    }

    private String state() throws Exception { return (String)signature.invoke(null); }

    private void unchanged(String before) throws Exception {
        require(!World.anyInstalled() && !Driver.isInstalled() && before.equals(state()),"Live state drift");
    }

    private void calibration() throws Exception {
        setup.invoke(bench,"starter",104L);
        String before=state();
        World root=World.captureLive();
        NumericProbe.start();
        try {
            World child=root.fork();
            Driver.begin();
            try {
                child.install();
                try { Legal.applyOrRefuse(Action.endTurn()); }
                finally { child.uninstall(); }
            } finally { Driver.end(); }
            require(Solver.replay(root,Collections.singletonList(Action.endTurn())).size()==1,"Calibration replay");
        } finally { NumericProbe.stop(); }
        unchanged(before);
        require(NumericProbe.installs==1 && NumericProbe.forks==1 && NumericProbe.actions==1
                && NumericProbe.frames>0 && NumericProbe.drains>0 && NumericProbe.replays==1
                && NumericProbe.replaySteps==1 && NumericProbe.replayActions==1
                && NumericProbe.replayFrames>0 && NumericProbe.replayInstalls==1
                && NumericProbe.replayForks==1,"Inactive counters");
        Log.info("NUMERIC PASS calibration"+NumericProbe.counters());
    }

    private void blocking(String name,boolean portfolio,String fixture,long seed) throws Exception {
        setup.invoke(bench,fixture,seed);
        int startHp=AbstractDungeon.player.currentHealth;
        String before=state();
        World root=World.captureLive();
        Solver.Result answer;
        NumericProbe.start();
        try {
            answer=portfolio ? Solver.solvePortfolio(root,12000L) : Solver.solve(root,24,30,12000L);
        } finally { NumericProbe.stop(); }
        unchanged(before);
        require(answer!=null && answer.win && answer.lineFinished && answer.planVerified &&
                !answer.forcedUnsatisfied && !answer.escaped && !answer.plan.isEmpty() &&
                answer.plan.get(answer.plan.size()-1).endsInVictory(),name+" incorrect winner");
        require(NumericProbe.sessions==0 && NumericProbe.forks==0 && NumericProbe.installs==1 &&
                NumericProbe.samples==0 && NumericProbe.previews==0 && NumericProbe.actions==0 &&
                NumericProbe.drains==0 && NumericProbe.frames==0 && NumericProbe.replays==1 &&
                NumericProbe.replayInstalls==1 && NumericProbe.replayForks==1 &&
                NumericProbe.replaySteps==answer.plan.size() && NumericProbe.replayActions==answer.plan.size(),
                name+" unaccounted native work");
        boolean saved=Cloner.disableCloneOpt;
        try {
            Cloner.disableCloneOpt=true;
            require(Boolean.TRUE.equals(check.invoke(null,World.captureLive(),answer)),name+" independent replay");
        } finally { Cloner.disableCloneOpt=saved; }
        unchanged(before);
        String quality=BattleBench.guardQuality(fixture,startHp,answer.endHp()+answer.postHeal,
                answer.potionsUsed,answer.predictedTurns);
        Log.info("NUMERIC PASS "+name+" path="+answer.reason+" hp="+answer.endHp()+
                " guardQuality="+quality+NumericProbe.counters());
    }

    // A deliberately rejected replay must stay numeric. ExecutionCheck
    // covers AUTO fallback. Older numeric JARs predate mode selection.
    private static QuickSession session(World root,boolean reject) throws Exception {
        if(reject) {
            try {
                Class<?> mode=Class.forName("sts1solver.search.QuickSession$Mode");
                return QuickSession.class.getConstructor(World.class,long.class,boolean.class,mode)
                        .newInstance(root,12000L,false,mode.getField("FAST").get(null));
            } catch(ClassNotFoundException legacy) { /* Numeric only. */ }
        }
        return new QuickSession(root,12000L,false);
    }

    private Solver.Result examine(String label,Solver.Result prior,boolean pause,boolean unsupported) throws Exception {
        String before=state();
        World root=World.captureLive();
        QuickSession job;
        Solver.Result answer;
        String status;
        long pausedAt=0;
        Solver.Result published=prior;
        int deliveries=0,deliveredSteps=0;
        boolean mismatch=label.endsWith("mismatch");
        NumericProbe.start();
        try {
            NumericProbe.failReplay=mismatch;
            job=prior==null ? session(root,mismatch)
                    : QuickSession.refine(root,12000L,false,5200,prior);
            require(Boolean.TRUE.equals(QuickSession.class.getMethod("numericOnly").invoke(job)),label+" mixed path");
            if(pause) {
                for(int i=0;i<100 && job.workNodes()==0;i++)
                    require(!job.advance(1L) && !job.paused(),"Fixture completed before stop");
                require(job.workNodes()>0,"No numeric progress before stop");
                job.requestStop();
                require(!job.advance(1L) && job.paused() && !job.finished(),"Stop did not pause");
                pausedAt=job.workNodes();
                require(job.result()!=null && !job.result().win && !job.result().planVerified
                        && job.result().plan.isEmpty() && job.verifiedWinner()==null && NumericProbe.replays==0,
                        "Unverified pause was exposed as a plan");
                unchanged(before);
                require(job.resume(2000L) && job.resumeCount()==1 && job.extraGrantedMs()==2000L
                        && job.workNodes()>=pausedAt && !job.paused(),"Resume lost work");
            }
            for(int i=0;i<4096 && !job.finished() && !job.paused();i++) {
                job.advance(8L);
                require(!World.anyInstalled() && !Driver.isInstalled(),label+" leaked window");
                require(job.nodes()==0 && !"beam".equals(job.searchPath()),label+" native search");
                // Every replay must correspond to a distinct, visible delivery.
                // Count actions across all of them, even if a later plan is shorter.
                if(!unsupported && !mismatch) {
                    Solver.Result current=job.verifiedWinner();
                    if(current!=published) {
                        require(current!=null && current==job.result() && current.completeVictory &&
                                current.planVerified && current.lineFinished && !current.forcedUnsatisfied &&
                                current.plan.get(current.plan.size()-1).endsInVictory() &&
                                current.predictedTurns==current.plan.get(current.plan.size()-1).turnAfter &&
                                (published==null || Solver.betterForTest(current,published)),
                                label+" invalid replacement");
                        deliveredSteps+=current.plan.size();
                        deliveries++;
                        published=current;
                        unchanged(before);
                    }
                    require(NumericProbe.replays==deliveries && NumericProbe.replayInstalls==deliveries &&
                            NumericProbe.replayForks==deliveries && NumericProbe.replaySteps==deliveredSteps &&
                            NumericProbe.replayActions==deliveredSteps,label+" extra or partial replay");
                }
            }
            require(job.finished() || job.paused(),label+" stalled");
            answer=job.result();
            status=(String)QuickSession.class.getMethod("numericStatus").invoke(job);
        } finally { NumericProbe.stop(); }
        unchanged(before);
        require(NumericProbe.sessions==0 && NumericProbe.forks==0 && NumericProbe.installs<=1
                && NumericProbe.samples==0 && NumericProbe.previews==0 && NumericProbe.actions==0
                && NumericProbe.drains==0 && NumericProbe.frames==0,label+" native work");
        require(answer!=null,label+" missing result");
        if(label.startsWith("vanilla-")) {
            require(NumericProbe.installs==1 && job.planningSummary().startsWith("gate=vanilla ")
                    && job.workNodes()>0,label+" did not use generic numeric search "+job.planningSummary());
        }
        if(unsupported || mismatch) {
            require((mismatch?"mismatch":"unsupported").equals(status) && job.finished() && !job.paused() && !answer.win
                    && !answer.planVerified && answer.plan.isEmpty() && job.verifiedWinner()==null
                    && !job.resume(2000L) && NumericProbe.replays==(mismatch?1:0)
                    && NumericProbe.replayActions==(mismatch?2:0),label+" status="+status+" win="+answer.win
                    +" verified="+answer.planVerified+" steps="+answer.plan.size());
        } else {
            require("verified".equals(status) && answer.win && answer.planVerified
                    && !answer.escaped && !answer.forcedUnsatisfied && !answer.plan.isEmpty()
                    && answer.plan.get(answer.plan.size()-1).endsInVictory(),label+" missing verified win "+status);
            require(answer==published && (deliveries>0 || answer==prior),label+" unpublished answer");
            if(prior!=null && prior!=answer)
                require(Solver.betterForTest(answer,prior),"Non-improving replacement");
            boolean saved=Cloner.disableCloneOpt;
            try {
                Cloner.disableCloneOpt=true;
                require(Boolean.TRUE.equals(check.invoke(null,World.captureLive(),answer)),label+" independent replay");
            } finally { Cloner.disableCloneOpt=saved; }
            unchanged(before);
        }
        Log.info("NUMERIC PASS "+label+" path="+job.searchPath()+" status="+status
                +" pausedAt="+pausedAt+" nodes="+job.nodes()+" work="+job.workNodes()+NumericProbe.counters());
        return answer;
    }

    // Exercise the actual frame pump contract independently of CPU speed.
    // Pause with the first action committed only to the detached fork, then
    // resume that fork. A refusal on the next frame must leave no plan.
    private void frameReplay(boolean reject) throws Exception {
        String before=state();
        QuickSession job=session(World.captureLive(),reject).background();
        long end=System.nanoTime()+20000000000L;
        boolean parked=false;
        NumericProbe.start();
        try {
            NumericProbe.failReplay=reject;
            NumericProbe.oneAction=true;
            while(!job.finished() && job.verifiedWinner()==null && System.nanoTime()<end) {
                int prior=NumericProbe.replayActions;
                job.advance(5L);
                unchanged(before);
                require(NumericProbe.replayActions<=prior+1 && NumericProbe.replays<=1 &&
                        NumericProbe.replayForks<=1 && NumericProbe.replayInstalls==NumericProbe.replayActions,
                        "Repeated native action or fork");
                if(!parked && NumericProbe.replayActions==1) {
                    require(job.verifiedWinner()==null && job.result()==null,"Partial plan was exposed");
                    job.requestStop();
                    require(!job.advance(5) && job.paused() && job.verifiedWinner()==null,"Partial stop");
                    double time=job.measuredMs();
                    require(!job.advance(5) && time==job.measuredMs() && NumericProbe.replayActions==1,
                            "Stopped replay advanced");
                    unchanged(before);
                    require(job.resume(1000),"Cannot resume suspended replay");
                    parked=true;
                }
                if(NumericProbe.replays==0) Thread.sleep(1L);
            }
        } finally { NumericProbe.stop(); }
        unchanged(before);
        require(parked && NumericProbe.installs==1 && NumericProbe.forks==0 &&
                NumericProbe.actions==0 && NumericProbe.drains==0 && NumericProbe.frames==0 &&
                NumericProbe.replayForks==1 && NumericProbe.replays==1,"Missing frame coverage");
        Solver.Result win=job.verifiedWinner();
        if(reject) {
            require(job.finished() && "mismatch".equals(job.numericStatus()) && win==null &&
                    job.result().plan.isEmpty() && NumericProbe.replayActions==2,"Accepted partial replay");
        } else {
            require(win!=null && win.completeVictory && win.lineFinished && win.potionsUsed==1 &&
                    win.plan.size()==NumericProbe.replaySteps && win.plan.size()==NumericProbe.replayActions &&
                    win.predictedTurns==win.plan.get(win.plan.size()-1).turnAfter,"Incorrect frame result");
            boolean saved=Cloner.disableCloneOpt;
            try {
                Cloner.disableCloneOpt=true;
                require(Boolean.TRUE.equals(check.invoke(null,World.captureLive(),win)),"Frame independent replay");
            } finally { Cloner.disableCloneOpt=saved; }
            unchanged(before);
        }
        Log.info("FRAME REPLAY PASS reject="+reject+NumericProbe.counters());
    }

    private void general() throws Exception {
        setup.invoke(bench,"starter",104L);
        AbstractDungeon.player.hand.addToTop(new com.megacrit.cardcrawl.cards.green.NoxiousFumes());
        AbstractDungeon.player.hand.addToTop(new com.megacrit.cardcrawl.cards.green.Prepared());
        // Use a chooser and a forced potion, so a second native probe
        // for screen options or potion effects is observable.
        com.megacrit.cardcrawl.potions.AbstractPotion bottle=new com.megacrit.cardcrawl.potions.GamblersBrew();
        AbstractDungeon.player.potions.set(0,bottle);
        bottle.setAsObtained(0);
        PotionPolicy.setMode(0,bottle.ID,PotionPolicy.Mode.FORCE);
        try {
            Solver.Result winner=examine("vanilla-resume",null,true,false);
            require("vanilla".equals(winner.reason) && winner.potionsUsed==1,
                    "Forced potion/choice did not reach verified route");
            examine("vanilla-refine",winner,false,false);
            examine("vanilla-mismatch",null,false,false);
            if(NumericProbe.sliced) {
                frameReplay(false);
                frameReplay(true);
            }
        } finally { PotionPolicy.setMode(0,bottle.ID,PotionPolicy.Mode.SMART); }
    }

    public static void run() throws Exception {
        NumericCheck audit=new NumericCheck();
        ModInfo[] original=Loader.MODINFOS;
        try {
            audit.calibration();
            audit.setup.invoke(audit.bench,"starter",104L);
            Solver.Result first=audit.examine("quick",null,false,false);
            audit.examine("refine",first,false,false);
            audit.setup.invoke(audit.bench,"sentries",118L);
            audit.examine("resume",null,true,false);
            audit.setup.invoke(audit.bench,"boss",59111L);
            require("phase".equals(audit.examine("phase",null,false,false).reason),"Expected split boss");
            audit.blocking("solve",false,"a20-two",103L);
            audit.blocking("portfolio",true,"heal-strength",110L);
            audit.setup.invoke(audit.bench,"starter",104L);
            audit.examine("mismatch",null,false,false);
            audit.general();
            audit.setup.invoke(audit.bench,"starter",104L);
            AbstractDungeon.player.relics.add(new Orichalcum(){});
            audit.examine("unsupported",null,false,true);
            audit.setup.invoke(audit.bench,"starter",104L);
            Constructor<ModInfo> ctor=ModInfo.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            ModInfo extra=ctor.newInstance();
            extra.ID="unrecognized-test-mod";
            Loader.MODINFOS=new ModInfo[]{extra};
            audit.examine("third-party",null,false,true);
        } finally {
            Loader.MODINFOS=original;
            World.forceRestore();
        }
    }
}
