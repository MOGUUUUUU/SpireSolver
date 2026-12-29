import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.backends.headless.*;
import com.evacipated.cardcrawl.modthespire.*;
import com.megacrit.cardcrawl.potions.FirePotion;
import java.lang.reflect.*;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.mirror.*;
import sts1solver.search.*;
import sts1solver.search.QuickSession.Mode;
import sts1solver.util.Log;
import testcontent.Nova;
import static com.megacrit.cardcrawl.dungeons.AbstractDungeon.*;

public final class HybridCheck extends ApplicationAdapter {
    private static String fixture;
    private static int[] original;
    private static String start;

    private static void require(boolean ok,String reason) {
        if(!ok) throw new AssertionError(reason);
    }
    public static void main(String[] args) throws Exception {
        fixture=args[0];
        javassist.ClassPool pool=javassist.ClassPool.getDefault();
        javassist.CtClass p=pool.get("com.megacrit.cardcrawl.characters.AbstractPlayer");
        p.getDeclaredMethod("damage").instrument(DeathQuiet.Site01.instrument());
        p.toClass();
        require(DeathQuiet.patchedSites()==1,"death hook");
        // Change only a mod counter during verification, keeping the same lethal outcome.
        javassist.CtClass cursor=pool.get("sts1solver.search.Solver$ReplayCursor");
        cursor.getDeclaredMethod("advance").insertBefore(
                "{ if(Boolean.getBoolean(\"hybrid.diverge\")) System.setProperty(\"sharedBox\",\"false\"); }");
        cursor.toClass();
        HeadlessApplicationConfiguration config=new HeadlessApplicationConfiguration();
        config.preferencesDirectory=".prefs";
        new HeadlessApplication(new HybridCheck(),config);
    }
    private static void open(String name,int seed) throws Exception {
        Gameplay.reset();
        Gameplay.setAutoSearch(false);
        WorkshopBench.open(name,seed);
        if(!fixture.equals("vanilla")) {
            player.hand.clear();
            player.drawPile.clear();
            for(int i=0;i<getMonsters().monsters.size();i++) player.hand.addToTop(
                    basemod.BaseMod.getRedCardsToAdd().get(0).makeCopy());
            original=Nova.box;
            Nova.count=7;
            original[0]=11;
        }
        start=WorkshopBench.signature();
    }
    private static void clean() throws Exception {
        require(!World.anyInstalled() && !Driver.isInstalled() && start.equals(WorkshopBench.signature()),"live board changed");
        if(original!=null) require(Nova.box==original && original[0]==11 && Nova.count==7,"mod static leaked");
    }
    private static QuickSession run(Mode mode,long ms,boolean stop) throws Exception {
        QuickSession q=new QuickSession(World.captureLive(),ms,false,mode).background();
        int frames=0;
        if(stop) {
            if(fixture.equals("vanilla")) {
                for(int i=0;i<50 && q.nodes()==0;i++) { q.advance(2); clean(); }
                require(q.nodes()>0 && !q.finished(),"expected a partially explored engine tree");
            }
            int prior=q.nodes();
            q.requestStop();
            while(!q.paused() && !q.finished() && frames++<12) { q.advance(2); clean(); }
            long used=q.elapsedMs();
            Thread.sleep(30);
            require(q.paused() && !q.advance(50) && q.elapsedMs()==used && q.resume(500)
                    && prior==q.nodes() && q.budgetMs()==ms+500 && q.resumeCount()==1,"stop / resume "+q.diagnostic());
        }
        while(!q.finished() && !q.paused()) {
            q.advance(3);
            clean();
            if(++frames>10000) throw new AssertionError("stalled "+q.diagnostic());
            if(q.numericOnly()) Thread.sleep(1);
        }
        System.out.println("CHECK "+fixture+" "+mode+" "+q.planningSummary()+" "+q.diagnostic()+" frames="+frames);
        return q;
    }
    private static void refuse(QuickSession job) {
        require(job.finished() && job.verifiedWinner()==null && job.result().plan.isEmpty()
                && !job.result().planVerified && job.nodes()==0 && job.workNodes()==0
                && job.numericStatus().equals("unsupported"),"unsafe admission "+job.diagnostic());
    }
    private static void victory(QuickSession q,String name,boolean compat) throws Exception {
        Solver.Result r=q.verifiedWinner();
        require(r!=null && r.engineSearch==compat && q.numericOnly()!=compat && (q.nodes()>0)==compat
                && (q.actualMode()==Mode.COMPAT)==compat && r.predictedTurns==r.plan.get(r.plan.size()-1).turnAfter
                && WorkshopBench.replay(name,r).startsWith("won,"),"invalid victory "+q.diagnostic());
        if(original!=null) {
            require(r.plan.stream().filter(s->"TestContent:Nova".equals(s.action.cardId)).count()
                    ==getMonsters().monsters.size(),"wrong card");
            int expected=Boolean.getBoolean("sharedBox")?11+getMonsters().monsters.size():11;
            require(r.plan.get(r.plan.size()-1).digest.contains("Nova#box="+(String.valueOf(expected).length()+2)+":["+expected+"]"),
                    "missing per-branch counter "+r.plan.get(r.plan.size()-1).digest);
        }
        clean();
    }

    // These openings exhausted the first compatibility beam without a win.
    // Keep the same seeds, potion policy and boss width as the workshop run.
    private static void recover(String name,int seed) throws Exception {
        open(name,seed);
        QuickSession q=new QuickSession(World.captureLive(),5000,name.endsWith("boss"),Mode.COMPAT);
        Solver.Result first=null;
        int firstNodes=0;
        while(!q.finished() && !q.paused()) {
            q.advance(10);
            clean();
            Solver.Result current=q.verifiedWinner();
            if(first==null && current!=null) {
                first=current;
                firstNodes=q.nodes();
            }
            if(first!=null) require(current!=null && current.endHp()+current.postHeal>=first.endHp()+first.postHeal,
                    "lost verified incumbent "+seed);
        }
        victory(q,name,true);
        require(q.budgetMs()==5000 && q.resumeCount()==0,"changed search grant");
        require(q.nodes()>firstNodes && q.engineRefills()>0,"stopped at the first beam "+seed);
        System.out.println("RECOVER "+name+" "+seed+" firstHp="+(first.endHp()+first.postHeal)
                +" finalHp="+(q.result().endHp()+q.result().postHeal)+" "+q.planningSummary());
        // A timed job can be parked during an expansion or a prefix replay.
        if(q.paused()) {
            int nodes=q.nodes();
            Solver.Result previous=q.verifiedWinner();
            require(q.resume(150) && q.verifiedWinner()==previous && q.nodes()==nodes,"lost parked plan");
            while(!q.finished() && !q.paused()) { q.advance(3); clean(); }
            victory(q,name,true);
            require(q.result().endHp()+q.result().postHeal>=previous.endHp()+previous.postHeal
                    && q.budgetMs()==5150 && q.resumeCount()==1,"invalid continuation "+seed);
        }
    }

    private static void gameplay() throws Exception {
        open("multi",411);
        Gameplay.setBudgetCapForTest(1500);
        for(int i=0;i<400;i++) {
            Gameplay.tick();
            if(Gameplay.inCombatForTest() && Gameplay.engineSettledForTest()) break;
            actionManager.update();
        }
        for(Mode mode:new Mode[]{Mode.AUTO,Mode.FAST,Mode.COMPAT}) {
            Gameplay.selectMode(mode);
            require(Gameplay.currentPlan()==null && !Gameplay.canExecute() && !Gameplay.canResumeSearch(),"mode retained plan");
            Gameplay.startQuickSolve();
            for(int i=0;i<500 && Gameplay.searching();i++) Gameplay.tick();
            require(!Gameplay.searching(),"gameplay stalled");
            if(mode==Mode.FAST) require(!Gameplay.canExecute() && Gameplay.currentPlan()==null,"cross-mode cache");
            else require(Gameplay.canExecute() && Gameplay.currentPlan().engineSearch
                    && "兼容".equals(Gameplay.modeLabel()),"execution gate "+Gameplay.battleStatus());
        }
        clean();
        Gameplay.executeBattle();
        require(Gameplay.executing() && !Gameplay.selectMode(Mode.FAST),"changed during execution");
        for(int i=0;i<1000 && Nova.count<9;i++) {
            actionManager.update();
            Gameplay.tick();
            Thread.sleep(2);
        }
        require(Nova.count==9 && Nova.box==original && Nova.box[0]==(Boolean.getBoolean("sharedBox")?13:11),
                "real actions did not execute "+Nova.count+" "+Gameplay.battleStatus());
    }

    @Override public void create() {
        try {
            Log.open();
            Constructor<ModInfo> c=ModInfo.class.getDeclaredConstructor();
            c.setAccessible(true);
            ModInfo info=c.newInstance();
            info.ID="TestContent";
            info.jarURL=Nova.class.getProtectionDomain().getCodeSource().getLocation();
            Loader.MODINFOS=fixture.equals("vanilla")?new ModInfo[0]:new ModInfo[]{info};
            BenchBoot.prepare();
            Method subscriptions=basemod.BaseMod.class.getDeclaredMethod("initializeSubscriptions");
            subscriptions.setAccessible(true);
            subscriptions.invoke(null);
            if(!fixture.equals("vanilla")) {
                Method cards=basemod.BaseMod.class.getDeclaredMethod("initializeCardLists");
                cards.setAccessible(true);
                cards.invoke(null);
                testcontent.Pack.initialize();
                basemod.BaseMod.publishEditCards();
                require(basemod.BaseMod.getRedCardsToAdd().size()==1
                        && basemod.BaseMod.getRedCardsToAdd().get(0) instanceof Nova,"BaseMod registration");
            }
            com.megacrit.cardcrawl.helpers.controller.CInputActionSet.load();
            Limits.forcePotionsForTest(null);
            if(fixture.equals("unsafe")) {
                open("starter",17);
                for(Mode mode:Mode.values()) refuse(run(mode,1000,false));
            } else if(fixture.equals("vanilla")) {
                open("starter",17);
                victory(run(Mode.AUTO,4000,false),"starter",false);
                victory(run(Mode.FAST,4000,false),"starter",false);
                victory(run(Mode.COMPAT,4000,true),"starter",true);
                open("boss",202612299);
                QuickSession shortJob=run(Mode.AUTO,1,false);
                require(shortJob.numericOnly() && shortJob.nodes()==0 && shortJob.verifiedWinner()==null,"timeout fallback");
                QuickSession timed=run(Mode.COMPAT,1,false);
                require(timed.paused() && !timed.numericOnly() && timed.verifiedWinner()==null,"engine timeout");
                open("starter",18);
                player.hand.clear();
                player.drawPile.clear();
                player.discardPile.clear();
                start=WorkshopBench.signature();
                QuickSession empty=run(Mode.AUTO,500,false);
                require(empty.numericOnly() && empty.nodes()==0 && empty.verifiedWinner()==null
                        && empty.result().plan.isEmpty(),"no-win fallback");
                recover("purple-elite",202613314);
                recover("purple-elite",202614323);
                recover("purple-nob",202614316);
                recover("red-boss",202614320);
                open("starter",19);
                World.failNextUninstallForTest();
                QuickSession interrupted=run(Mode.COMPAT,1000,false);
                require(interrupted.finished() && interrupted.verifiedWinner()==null
                        && "mismatch".equals(interrupted.numericStatus()),"interrupted restore published a plan");
            } else {
                for(int i=0;i<3;i++) for(String name:new String[]{"starter","multi"}) {
                    open(name,(name.equals("starter")?17:104)+i);
                    refuse(run(Mode.FAST,1000,false));
                    victory(run(Mode.AUTO,1500,i==0),name,true);
                }
                open("forced-fire",301);
                victory(run(Mode.COMPAT,1500,false),"forced-fire",true);
                PotionPolicy.setMode(0,FirePotion.POTION_ID,PotionPolicy.Mode.DISABLED);
                start=WorkshopBench.signature();
                QuickSession disabled=run(Mode.AUTO,1500,false);
                victory(disabled,"potion",true);
                require(disabled.result().potionsUsed==0,"disabled potion");
                if(Boolean.getBoolean("sharedBox")) {
                    open("starter",318);
                    System.setProperty("hybrid.diverge","true");
                    QuickSession failed=run(Mode.AUTO,1000,false);
                    require(failed.finished() && !failed.numericOnly() && "mismatch".equals(failed.numericStatus())
                            && failed.verifiedWinner()==null && failed.result().plan.isEmpty()
                            && !failed.resume(1000),"published divergent replay");
                    System.clearProperty("hybrid.diverge");
                    System.setProperty("sharedBox","true");
                }
                basemod.interfaces.OnCardUseSubscriber listener=card->{};
                basemod.BaseMod.subscribe(listener);
                try {
                    refuse(run(Mode.AUTO,1000,false));
                    refuse(run(Mode.COMPAT,1000,false));
                } finally { basemod.BaseMod.unsubscribe(listener); }
                gameplay();
            }
            System.out.println("HYBRID PASS "+fixture+" sharedBox="+Boolean.getBoolean("sharedBox"));
        } catch(Throwable t) { t.printStackTrace(); System.exit(1); }
        System.exit(0);
    }
}
