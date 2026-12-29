import java.lang.reflect.Proxy;
import com.badlogic.gdx.*;
import com.badlogic.gdx.backends.headless.*;
import com.badlogic.gdx.backends.headless.mock.graphics.MockGraphics;
import com.badlogic.gdx.graphics.GL20;
import com.megacrit.cardcrawl.core.*;
import com.megacrit.cardcrawl.integrations.*;
import com.megacrit.cardcrawl.helpers.*;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.unlock.UnlockTracker;
import com.megacrit.cardcrawl.localization.LocalizedStrings;
import com.megacrit.cardcrawl.audio.*;
import com.megacrit.cardcrawl.characters.CharacterManager;
import sts1solver.util.Log;

/** Minimal battle-only harness. No game launcher, Steam client or publisher services. */
public final class BenchBoot extends ApplicationAdapter {
    private final String mode;
    BenchBoot(String mode) { this.mode = mode; }
    public static void main(String[] args) {
        try {
            if ("numeric-check".equals(args[0])) {
                Class.forName("sts1solver.probe.NumericProbe").getMethod("install").invoke(null);
            }
            if (Boolean.getBoolean("sts1bench.allocations")) {
                Class.forName("sts1solver.probe.AllocationProbe").getMethod("install").invoke(null);
            }
            // Use the solver's own MTS hooks to suppress live presentation and death-screen
            // side effects. Apply in this JVM only, before the engine classes are loaded.
            javassist.ClassPool pool = javassist.ClassPool.getDefault();
            // The installed solver normalizes DiscoveryAction to one set
            // of choices per screen. Match that exact MTS hook in numeric
            // differential runs; unpatched reference mode stays available.
            if (Boolean.getBoolean("sts1bench.discovery")) {
                javassist.CtClass discovery=pool.get("com.megacrit.cardcrawl.actions.unique.DiscoveryAction");
                discovery.getDeclaredMethod("generateCardChoices").insertBefore(
                        "{ if(sts1solver.mirror.DiscoveryRandom$TypedPatch.before($0,$1).isPresent()) return new java.util.ArrayList(); }");
                discovery.getDeclaredMethod("generateColorlessCardChoices").insertBefore(
                        "{ if(sts1solver.mirror.DiscoveryRandom$ColorlessPatch.before($0).isPresent()) return new java.util.ArrayList(); }");
                discovery.toClass();
                // Same declaration as mod initialization. A frozen older JAR
                // may predate the separate raw countdown model.
                try {
                    Class.forName("sts1solver.mirror.DiscoveryRandom").getMethod("markInstalled").invoke(null);
                } catch (NoSuchMethodException legacy) { }
            }
            // Optional scheduling-fault test. Never enabled by timing protocols.
            int pauseAt=Integer.getInteger("sts1bench.pauseAt",0);
            if (pauseAt>0) {
                long ms=Integer.getInteger("sts1bench.pauseMs",90);
                javassist.CtClass search=pool.get("sts1solver.fast.TurnPlanner$Search");
                search.getDeclaredMethod("admit").insertBefore(
                        "{ if(this.generated=="+pauseAt+") { System.err.println(\"PAUSE "+pauseAt+
                        " "+ms+"\"); java.util.concurrent.locks.LockSupport.parkNanos("+(ms*1000000L)+"L); } }");
                search.toClass();
            }
            if (!Boolean.getBoolean("sts1bench.rawSpine")) {
                // Apply the same read-only animation-data cache as the installed
                // mod, identically for both variants. No disk jars are rewritten.
                javassist.CtClass creature=pool.get("com.megacrit.cardcrawl.core.AbstractCreature");
                javassist.CtMethod load=creature.getDeclaredMethod("loadAnimation");
                load.insertBefore("{ if (sts1solver.mirror.SandboxSpineData$LoadPatch.prefix($0,$1,$2,$3).isPresent()) return; }");
                load.insertAfter("{ sts1solver.mirror.SandboxSpineData$LoadPatch.postfix($0,$1,$2,$3); }");
                creature.toClass();
            }
            javassist.CtClass player = pool.get("com.megacrit.cardcrawl.characters.AbstractPlayer");
            player.getDeclaredMethod("damage").instrument(sts1solver.mirror.DeathQuiet.Site01.instrument());
            player.getDeclaredMethod("obtainPotion",new javassist.CtClass[]{
                pool.get("com.megacrit.cardcrawl.potions.AbstractPotion")
            }).instrument(sts1solver.mirror.PotionFlashQuiet.Site01.instrument());
            if(pool.find("sts1solver.search.ReplayStats")!=null) {
                java.lang.reflect.Method editor=Class.forName("sts1solver.search.ReplayStats")
                        .getMethod("editor",boolean.class);
                player.getDeclaredMethod("damage").instrument((javassist.expr.ExprEditor)editor.invoke(null,true));
                javassist.CtClass monster=pool.get("com.megacrit.cardcrawl.monsters.AbstractMonster");
                monster.getDeclaredMethod("damage").instrument((javassist.expr.ExprEditor)editor.invoke(null,false));
                monster.toClass();
            }
            player.toClass();
            // Old solver jars do not ship the optional sampler hooks.
            if (pool.find("sts1solver.mirror.TrailGrid")!=null) {
                javassist.CtClass soul=pool.get("com.megacrit.cardcrawl.cards.Soul");
                soul.getDeclaredMethod("updateMovement").instrument((javassist.expr.ExprEditor)
                        Class.forName("sts1solver.mirror.TrailGrid$Sample").getMethod("instrument").invoke(null));
                soul.toClass();
                javassist.CtClass unlock=pool.get("com.megacrit.cardcrawl.unlock.UnlockTracker");
                unlock.getDeclaredMethod("markCardAsSeen").instrument((javassist.expr.ExprEditor)
                        Class.forName("sts1solver.mirror.TrailGrid$Seen").getMethod("instrument").invoke(null));
                unlock.toClass();
            }
            if (sts1solver.mirror.DeathQuiet.patchedSites() != 1)
                throw new IllegalStateException("Death screen isolation not applied");
        } catch (Exception e) { throw new IllegalStateException("Cannot isolate combat", e); }
        HeadlessApplicationConfiguration config = new HeadlessApplicationConfiguration();
        config.preferencesDirectory = ".prefs";
        new HeadlessApplication(new BenchBoot(args[0]), config);
    }
    static void prepare() {
        Gdx.gl20 = Gdx.gl = (GL20) Proxy.newProxyInstance(BenchBoot.class.getClassLoader(),
            new Class<?>[]{GL20.class}, (proxy, method, args) -> {
                Class<?> t = method.getReturnType();
                if (t == int.class) return 1;
                if (t == boolean.class) return false;
                if (t == String.class) return "";
                return null;
            });
        Gdx.graphics = new MockGraphics() {
            public int getWidth() { return 1920; }
            public int getHeight() { return 1080; }
            public float getDeltaTime() { return 1f/60f; }
            public GL20 getGL20() { return Gdx.gl20; }
        };
        // Keep SaveHelper on a local, empty profile and do not initialize online services.
        CardCrawlGame.publisherIntegration = (PublisherIntegration) Proxy.newProxyInstance(
            BenchBoot.class.getClassLoader(), new Class<?>[]{PublisherIntegration.class},
            (proxy, method, args) -> {
                Class<?> t=method.getReturnType();
                if (t == DistributorFactory.Distributor.class) return DistributorFactory.Distributor.STEAM;
                if (t == boolean.class) return false;
                if (t == long.class) return 0L;
                if (t == int.class) return 0;
                return null;
            });
        CardCrawlGame.preferenceDir = "preferences/";
        CardCrawlGame.saveSlotPref = SaveHelper.getPrefs("STSSaveSlots");
        CardCrawlGame.playerPref = SaveHelper.getPrefs("STSPlayer");
        CardCrawlGame.playerName = "Benchmark";
        CardCrawlGame.metricData = new com.megacrit.cardcrawl.metrics.MetricData();
        Settings.WIDTH = 1920; Settings.HEIGHT = 1080; Settings.scale = Settings.xScale = Settings.yScale = 1;
        Settings.initialize(true);
        Settings.isModded = true;
        Settings.FAST_MODE = false;
        Settings.UPLOAD_DATA = false;
        Settings.displayOptions = new java.util.ArrayList<>();
        Settings.displayOptions.add(new com.megacrit.cardcrawl.screens.DisplayOption(1920,1080));
        Settings.language = Settings.GameLanguage.ENG;
        CardCrawlGame.languagePack = new LocalizedStrings();
        CardCrawlGame.music = new MusicMaster();
        CardCrawlGame.sound = new SoundMaster();
        AbstractCreature.initialize();
        AbstractCard.initialize();
        GameDictionary.initialize();
        ImageMaster.initialize();
        AbstractPower.initialize();
        FontHelper.initialize();
        AbstractCard.initializeDynamicFrameWidths();
        UnlockTracker.initialize();
        CardLibrary.initialize();
        RelicLibrary.initialize();
        TipTracker.initialize();
        TipTracker.disableAllFtues();
        ModHelper.initialize();
        com.megacrit.cardcrawl.helpers.input.InputActionSet.load();
        CardCrawlGame.cursor = new GameCursor();
        CardCrawlGame.characterManager = new CharacterManager();
        CardCrawlGame.mode = CardCrawlGame.GameMode.CHAR_SELECT;
        sts1solver.util.SilentInstance.arm("headless benchmark");
    }
    // Amortize game initialization only for single-variant quality checks.
    // Each entry creates new fixtures and a new BattleBench configuration.
    private static void auditGroups(String groups) throws Exception {
        if(!Boolean.getBoolean("sts1bench.audit")) throw new IllegalArgumentException("Batch timing is not allowed");
        java.lang.reflect.Method run=Class.forName("sts1solver.probe.BattleBench").getMethod("run");
        for(String row:groups.split(";")) {
            String[] v=row.split(",",-1);
            if(v.length!=7) throw new IllegalArgumentException("Bad group "+row);
            for(String flag:new String[]{"field","midfight","complex","catalog","guards"})
                System.setProperty("sts1bench."+flag,Boolean.toString(flag.equals(v[1])));
            System.setProperty("sts1bench.only",v[2]);
            System.setProperty("sts1bench.repeats",v[3]);
            System.setProperty("sts1bench.seedOffset",v[4]);
            System.setProperty("sts1bench.seedStep",v[5]);
            System.setProperty("sts1bench.varyDecks",v[6]);
            Log.info("AUDIT GROUP "+v[0]);
            run.invoke(null);
        }
    }

    @Override public void create() {
        try {
            Log.open();
            // No third-party mods are loaded by this isolated harness.
            com.evacipated.cardcrawl.modthespire.Loader.MODINFOS =
                    new com.evacipated.cardcrawl.modthespire.ModInfo[0];
            prepare();
            Log.info("HARNESS ready " + mode);
            if ("guards".equals(mode)) System.setProperty("sts1bench.guards","true");
            if ("complex".equals(mode)) System.setProperty("sts1bench.complex","true");
            // Paired runs and regression reports use the same zero price as
            // the archived raw-HP scores. Forced/disabled directives still
            // apply. Unpaired audits and execution checks use real defaults.
            if (Boolean.getBoolean("sts1bench.referenceFire"))
                Class.forName("sts1solver.probe.BeltBenchmark")
                        .getMethod("useReferenceObjective",String.class)
                        .invoke(null,com.megacrit.cardcrawl.potions.FirePotion.POTION_ID);
            if ("catalog".equals(mode)) System.setProperty("sts1bench.catalog","true");
            if ("field".equals(mode) || "belt".equals(mode)) System.setProperty("sts1bench.field","true");
            if ("midfight".equals(mode)) System.setProperty("sts1bench.midfight","true");
            String groups=System.getProperty("sts1bench.groups","");
            if (Boolean.getBoolean("sts1bench.allocations"))
                Class.forName("sts1solver.probe.AllocationProbe").getMethod("begin").invoke(null);
            if(!groups.isEmpty()) auditGroups(groups);
            else if ("belt".equals(mode))
                Class.forName("sts1solver.probe.BeltBenchmark").getMethod("run").invoke(null);
            else if ("execution-check".equals(mode))
                Class.forName("sts1solver.search.ExecutionCheck").getMethod("run").invoke(null);
            else if ("local-guards".equals(mode))
                Class.forName("sts1solver.search.LocalGuards").getMethod("run").invoke(null);
            else if ("encounter-guards".equals(mode))
                Class.forName("sts1solver.search.EncounterGuards").getMethod("run").invoke(null);
            else if ("loss-study".equals(mode))
                Class.forName("sts1solver.search.LossStudy").getMethod("run").invoke(null);
            else if ("kernel-check".equals(mode))
                Class.forName("sts1solver.search.ExecutionCheck").getMethod("runKernels").invoke(null);
            else if ("numeric-check".equals(mode))
                Class.forName("sts1solver.probe.NumericCheck").getMethod("run").invoke(null);
            else if ("cost-world".equals(mode))
                Class.forName("sts1solver.probe.WorldCostBench").getMethod("run").invoke(null);
            else if (mode.startsWith("cost-")) sts1solver.probe.CostProbe.run(mode.substring(5));
            else Class.forName("sts1solver.probe.BattleBench").getMethod("run").invoke(null);
            Log.info("HARNESS animation cache "+sts1solver.mirror.SandboxSpineData.describe());
            if (Boolean.getBoolean("sts1bench.allocations"))
                Class.forName("sts1solver.probe.AllocationProbe").getMethod("dump").invoke(null);
            Log.info("HARNESS complete");
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            Log.error("HARNESS failed",e);
            System.exit(1);
        }
    }
}
