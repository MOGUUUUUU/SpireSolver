package sts1solver.search;

import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.Lightning;
import com.megacrit.cardcrawl.potions.StrengthPotion;
import com.megacrit.cardcrawl.relics.NeowsLament;
import fixtures.ModFixtures;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/** Exercise the ordinary gameplay entry with explicit Steam mod lists. */
final class LiveProfileCheck {
    private static void require(boolean ok,String name) {
        if(!ok) throw new AssertionError(name+" | "+Gameplay.planStateForTest());
    }

    private static ModInfo mod(String id) throws Exception {
        Constructor<ModInfo> create=ModInfo.class.getDeclaredConstructor();
        create.setAccessible(true);
        ModInfo info=create.newInstance();
        info.ID=id;
        return info;
    }

    private static void rejectExtraMod() throws Exception {
        ModInfo[] enabled=Loader.MODINFOS;
        try {
            Loader.MODINFOS=java.util.Arrays.copyOf(enabled,enabled.length+1);
            Loader.MODINFOS[enabled.length]=mod("extra-combat-mod");
            require(!BoundedFinish.safeMods(),"Unknown mod passed the opening gate");
            World root=World.captureLive();
            root.install();
            try {
                ContinuationBound.PlannerCheck check=new ContinuationBound.PlannerCheck();
                require(ContinuationBound.installedForPlanner(check).healAllowance<0
                        && !new NativeTactics().inspectInstalled(),"Unknown mod passed planner inspection");
                if(!ExecutionCheck.LEGACY) require("Mod extra-combat-mod".equals(check.missing),"Wrong mod reported");
            } finally { root.uninstall(); }
            QuickSession q=new QuickSession(root,3000L,false,true,8,true);
            for(int i=0;i<60 && !q.finished() && !q.paused();i++) q.advance(20L);
            if(!ExecutionCheck.LEGACY) ExecutionCheck.noRoute(q,"unsupported");
            else require(q.nodes()>0 && "beam".equals(q.searchPath()) && q.tacticalCounters().isEmpty()
                    && !q.planning() && q.planningSummary().startsWith("gate=mods "),"Third mod did not use native fallback");
        } finally { Loader.MODINFOS=enabled; }
    }

    private static void inspectMods() throws Exception {
        ModInfo extra=mod("previously-unseen");
        ModInfo[] enabled=Loader.MODINFOS;
        Loader.MODINFOS=java.util.Arrays.copyOf(enabled,enabled.length+1);
        Loader.MODINFOS[enabled.length]=extra;
        try {
            // BenchBoot does not run ModTheSpire's initializer pass.
            extra.jarURL=ModFixtures.overlay();
            require(!BoundedFinish.safeMods(),"Accepted unreadable hook registries");
            Method initialize=basemod.BaseMod.class.getDeclaredMethod("initializeSubscriptions");
            initialize.setAccessible(true);
            initialize.invoke(null);
            for(java.net.URL risk:ModFixtures.unsafe()) {
                extra.jarURL=risk;
                require(!BoundedFinish.safeMods(),"Accepted "+risk);
            }
            extra.jarURL=ModFixtures.jar();
            require(!BoundedFinish.safeMods(),"Accepted empty jar");
            extra.jarURL=ModFixtures.overlay();
            require(BoundedFinish.safeMods(),"Rejected a new map overlay");
            VanillaSnapshot.forSearch();
            QuickSession job=new QuickSession(World.captureLive(),3000L,false);
            for(int i=0;i<60 && !job.finished() && !job.paused();i++) job.advance(20L);
            ExecutionCheck.numericResult(job,"verified");
            require(job.verifiedWinner()!=null,"No verified result with auto-detected overlay");
            basemod.interfaces.OnCardUseSubscriber listener=ModFixtures.listener();
            basemod.BaseMod.subscribe(listener);
            try { require(!BoundedFinish.safeMods(),"Late combat hook was ignored"); }
            finally { basemod.BaseMod.unsubscribe(listener); }
            require(BoundedFinish.safeMods(),"Stale hook result");
            Log.info("Live profile matched: automatic map overlay, combat patch, hook and reflection checks");
        } finally { Loader.MODINFOS=enabled; }
    }

    private static void silentOpening(Method configure) throws Exception {
        Loader.MODINFOS=new ModInfo[]{mod("basemod"),mod("AchievementEnabler"),
                mod("HighlightPath2.0"),mod("sts1-battle-solver")};
        Synthetic.Spec spec=new Synthetic.Spec();
        configure.invoke(null,"green-start",spec);
        spec.ascension=19;
        spec.maxHealth=66;
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.Cultist"};
        AbstractPlayer p=ExecutionCheck.room(spec,7);
        p.currentHealth=59;
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=1;
        String digest=Digest.ofCurrent(), rng=RngStamp.of();
        Gameplay.startQuickSolve(false);
        for(int i=0;i<200 && Gameplay.searching();i++) Gameplay.advanceQuickForTest(50L);
        Solver.Result r=Gameplay.currentPlan();
        require(r!=null && r.win && r.planVerified && Gameplay.canExecute() && "tactical".equals(r.reason)
                && r.endHp()==59 && r.potionsUsed==0 && r.plan.size()==1 && r.plan.get(0).endsInVictory()
                && r.plan.get(0).damageDealt==1,
                "Silent opening rejected with achievement and map mods");
        VanillaSnapshot.forSearch();
        rejectExtraMod();
        inspectMods();
        require(digest.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"Silent opening changed live state");
        Log.info("Live profile matched: A19 Silent vs 1 HP Cultist, achievement and map mods enabled");
    }

    private static void profile(boolean blue,boolean active,Method configure,Method check) throws Exception {
        String hero=blue?"blue-start":"red-start";
        String name=hero+(active?" charged":" spent");
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=73401L;
        configure.invoke(null,hero,spec);
        AbstractPlayer p=ExecutionCheck.room(spec);
        if(!blue) p.currentHealth-=8;
        require(blue ? p.hasRelic("Cracked Core") && !p.orbs.isEmpty() && p.orbs.get(0) instanceof Lightning
                : p.hasRelic("Burning Blood") && p.currentHealth<p.maxHealth,"Starter missing "+name);

        // RelicLibrary.getRelic returns the shared prototype. Use an independent
        // copy and fire its native opening hook after the starter has settled.
        NeowsLament lament=new NeowsLament();
        if(!active) lament.setCounter(-2);
        p.relics.add(lament);
        AbstractMonster enemy=AbstractDungeon.getMonsters().monsters.get(0);
        int full=enemy.currentHealth;
        lament.atBattleStart();
        Driver.begin();
        try { Driver.drain(4000,800); }
        finally { Driver.end(); }
        Gameplay.tick();
        int counter=lament.counter;
        require(full>1 && enemy.currentHealth==(active?1:full) && counter==(active?2:-2)
                && lament.usedUp==!active && PassiveInventory.outsideCombat(lament)
                && Gameplay.engineSettledForTest(),"Bad native opening "+name);

        // A common run opening is wounded, carrying Burning Blood and
        // a usable SMART potion. A 1 HP fight must not consume it.
        StrengthPotion optional=null;
        if(!blue && active) {
            optional=new StrengthPotion();
            p.potions.set(0,optional);
            optional.setAsObtained(0);
            require(PotionPolicy.modeFor(0,optional.ID)==PotionPolicy.Mode.SMART
                    && optional.canUse(),"Default SMART missing");
        }
        Object manager=AbstractDungeon.actionManager, room=AbstractDungeon.getCurrRoom();
        String digest=Digest.ofCurrent(), rng=RngStamp.of();
        if(!blue && active) rejectExtraMod();
        require(BoundedFinish.safeMods(),"Default mod pair rejected");
        Gameplay.startQuickSolve(false);
        require(Gameplay.searching() && !Gameplay.canCopyPlan(),"Expected fresh gameplay solve "+name);
        for(int i=0;i<200 && Gameplay.searching();i++) Gameplay.advanceQuickForTest(50L);
        Solver.Result r=Gameplay.currentPlan();
        require(!Gameplay.searching() && r!=null && r.win && r.planVerified && !r.forcedUnsatisfied
                && "tactical".equals(r.reason) && r.potionsUsed==0 && Gameplay.canExecute()
                && !r.plan.isEmpty() && r.plan.get(r.plan.size()-1).endsInVictory(),
                "No playable numeric win "+name+" path="+(r==null?"none":r.reason));
        require(active ? r.endHp()==p.currentHealth : r.predictedTurns>1,
                "Unexpected outcome "+name);
        require(!World.anyInstalled() && !Driver.isInstalled() && digest.equals(Digest.ofCurrent())
                && rng.equals(RngStamp.of()),"Gameplay search changed live combat "+name);

        boolean prior=Cloner.disableCloneOpt;
        try {
            Cloner.disableCloneOpt=true;
            require((Boolean)check.invoke(null,World.captureLive(),r),"Native replay failed "+name);
        } finally { Cloner.disableCloneOpt=prior; }
        require(!World.anyInstalled() && !Driver.isInstalled() && p==AbstractDungeon.player
                && room==AbstractDungeon.getCurrRoom() && manager==AbstractDungeon.actionManager
                && (optional==null || p.potions.get(0)==optional && optional.canUse())
                && p.getRelic(NeowsLament.ID)==lament && lament.counter==counter && lament.usedUp==!active
                && digest.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),
                "Native replay changed live combat "+name);
        require(Gameplay.canCopyPlan(),"Finished route unavailable "+name);
        Gameplay.setPreviewPathForTest(java.util.Collections.singletonList(Action.endTurn()));
        require(Gameplay.previewActive() && !Gameplay.canCopyPlan(),"Preview mixed with retained result "+name);
    }

    static void run() throws Exception {
        ModInfo[] mods=Loader.MODINFOS;
        long cap=Gameplay.budgetCapForTest();
        Long seed=Settings.seed;
        boolean trial=Settings.isTrial, daily=Settings.isDailyRun, endless=Settings.isEndless;
        try {
            Loader.MODINFOS=new ModInfo[]{mod("basemod"),mod("sts1-battle-solver")};
            Settings.isTrial=Settings.isDailyRun=Settings.isEndless=false;
            Gameplay.setBudgetCapForTest(0L);
            Method configure=Class.forName("sts1solver.probe.FieldBattles")
                    .getDeclaredMethod("configure",String.class,Synthetic.Spec.class);
            Method check=Class.forName("sts1solver.probe.BattleBench")
                    .getDeclaredMethod("check",World.class,Solver.Result.class);
            configure.setAccessible(true);
            check.setAccessible(true);
            for(boolean blue:new boolean[]{false,true})
                for(boolean active:new boolean[]{true,false}) profile(blue,active,configure,check);
            if(!ExecutionCheck.LEGACY) silentOpening(configure);
            require(!PassiveInventory.outsideCombat(new NeowsLament(){}),"Accepted modded Neow subclass");
        } finally {
            Loader.MODINFOS=mods;
            Settings.isTrial=trial;
            Settings.isDailyRun=daily;
            Settings.isEndless=endless;
            Settings.seed=seed;
            Gameplay.setBudgetCapForTest(cap);
            Gameplay.reset();
        }
        Log.info("Live profile matched: four verified Neow openings, unknown mod rejected");
    }
}
