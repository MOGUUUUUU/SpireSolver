package sts1solver.probe;

import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.BlockPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.potions.StrengthPotion;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.Supplier;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.World;
import sts1solver.search.PotionBook;
import sts1solver.search.PotionPolicy;
import sts1solver.search.Solver;
import sts1solver.util.Log;

/** Headless harness only. Use the supplied JAR's own fixtures, timed loop and native replay. */
public final class BeltBenchmark {
    private static final class Fixture {
        final String name;
        final int baseSeed;
        final Supplier<AbstractPotion> bottle;
        Fixture(String name, int baseSeed, Supplier<AbstractPotion> bottle) {
            this.name = name;
            this.baseSeed = baseSeed;
            this.bottle = bottle;
        }
    }

    // Original field seeds, including gaps. Each potion gets two AB and two BA
    // pairs per repetition. Keep the Lagavulin fallback even when neither wins.
    private static final Fixture[] CASES = {
        new Fixture("red-bag",       103, StrengthPotion::new),
        new Fixture("red-lagavulin", 114, BlockPotion::new),
        new Fixture("green-start",   107, BlockPotion::new),
        new Fixture("green-poison",  108, StrengthPotion::new),
        new Fixture("blue-start",    109, StrengthPotion::new),
        new Fixture("blue-powers",   116, BlockPotion::new),
        new Fixture("purple-start",  111, BlockPotion::new),
        new Fixture("purple-elite",  112, StrengthPotion::new)
    };

    private final boolean audit = Boolean.getBoolean("sts1bench.audit");
    private final String only = System.getProperty("sts1bench.only", "");
    private final BattleBench bench;
    private final Method setup, seedOf, signature, measure;

    private BeltBenchmark() throws ReflectiveOperationException {
        Constructor<BattleBench> ctor = BattleBench.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        bench = ctor.newInstance();
        setup = method("setup", String.class, long.class);
        seedOf = method("seedOf", String.class, int.class);
        signature = method("signature");
        measure = method("measure", String.class, int.class, int.class, boolean.class, String.class);
    }

    private static Method method(String name, Class<?>... types) throws NoSuchMethodException {
        Method method = BattleBench.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }

    private static ModInfo mod(String id) throws ReflectiveOperationException {
        Constructor<ModInfo> ctor = ModInfo.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        ModInfo info = ctor.newInstance();
        info.ID = id;
        return info;
    }

    private static void checkBelt(AbstractPlayer player, GameActionManager queue, AbstractPotion bottle) {
        if (World.anyInstalled() || AbstractDungeon.player != player || AbstractDungeon.actionManager != queue
                || player.potions.get(0) != bottle || !PotionBook.usable(bottle)
                || PotionPolicy.modeFor(0, bottle.ID) != PotionPolicy.Mode.SMART)
            throw new IllegalStateException("Expected an unchanged, usable SMART potion in slot 0");
    }

    /** The historical reports compare raw HP first. Pin that same objective in the
     * private benchmark home, outside the timed work. Older JARs already use it. */
    public static void useReferenceObjective(String id) throws ReflectiveOperationException {
        Method set;
        try {
            set = PotionPolicy.class.getMethod("setExpectedHp", int.class, String.class, int.class);
        } catch (NoSuchMethodException legacy) {
            return;
        }
        set.invoke(null, 0, id, 0);
        Method read = PotionPolicy.class.getMethod("expectedHp", int.class, String.class);
        if (!Integer.valueOf(0).equals(read.invoke(null, 0, id)))
            throw new IllegalStateException("Could not apply the zero-HP reference policy");
    }

    private void pair(Fixture fixture, int rep, int budget, boolean optFirst) throws ReflectiveOperationException {
        long seed = (Long) seedOf.invoke(bench, fixture.name, rep);
        long expectedSeed = fixture.baseSeed + (long) Integer.getInteger("sts1bench.seedOffset", 0)
                + (long) rep * Integer.getInteger("sts1bench.seedStep", 0);
        if (seed != expectedSeed) throw new IllegalStateException("Field seed changed for " + fixture.name);
        setup.invoke(bench, fixture.name, seed);
        AbstractPlayer player = AbstractDungeon.player;
        GameActionManager queue = AbstractDungeon.actionManager;
        if (AbstractDungeon.getMonsters().monsters.size() != 1 || GameActionManager.turn != 1
                || player.potions.isEmpty())
            throw new IllegalStateException("Unexpected field opening for " + fixture.name);
        for (AbstractPotion item : player.potions)
            if (!(item instanceof PotionSlot)) throw new IllegalStateException("Opening belt already occupied");

        AbstractPotion bottle = fixture.bottle.get();
        player.potions.set(0, bottle);
        bottle.setAsObtained(0);
        useReferenceObjective(bottle.ID);
        checkBelt(player, queue, bottle);
        String root = (String) signature.invoke(null);
        Log.info("BELT case=" + fixture.name + " rep=" + rep + " seed=" + seed
                + " potion=" + bottle.getClass().getSimpleName() + " hp=" + player.currentHealth);
        // measure reads sts1bench.nodes and sliceMs inside BattleBench, emits
        // BENCH suite=field and checks the same root after each native replay.
        measure.invoke(bench, fixture.name, rep, budget, audit || optFirst, root);
        if (audit) {
            checkBelt(player, queue, bottle);
            return;
        }
        checkBelt(player, queue, bottle);
        measure.invoke(bench, fixture.name, rep, budget, !optFirst, root);
        checkBelt(player, queue, bottle);
    }

    private void runGroup() throws ReflectiveOperationException {
        int budget = Math.max(300, Integer.getInteger("sts1bench.budgetMs", 1000));
        int repeats = Math.max(1, Integer.getInteger("sts1bench.repeats", 1));
        // Same untimed starter warm-ups as BattleBench.runGroup. Negative reps
        // run through the original replay checker without emitting results.
        for (boolean opt : new boolean[]{false, true}) {
            setup.invoke(bench, "starter", 999L);
            measure.invoke(bench, "starter", -1, 700, opt, signature.invoke(null));
        }
        int pairs = 0, failed = 0;
        for (int rep = 0; rep < repeats; rep++) {
            for (int i = 0; i < CASES.length; i++) {
                if (!only.isEmpty() && !only.equals(CASES[i].name)) continue;
                try {
                    pair(CASES[i], rep, budget, (rep + i) % 2 != 0);
                    pairs++;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    World.forceRestore();
                    Log.error("Belt scenario failed " + CASES[i].name + " rep=" + rep, e);
                    failed++;
                }
            }
        }
        Log.info((audit ? "AUDIT" : "BENCH") + " DONE pairs=" + pairs + " failures=" + failed);
        if (failed != 0 || pairs==0) throw new IllegalStateException("Incomplete belt benchmark");
    }

    public static void run() throws ReflectiveOperationException {
        if (!Boolean.getBoolean("sts1bench.field")
                || !Boolean.getBoolean("sts1bench.audit") && !System.getProperty("sts1bench.only", "").isEmpty()
                || !"v030".equals(System.getProperty("sts1bench.baseline", "v030")))
            throw new IllegalArgumentException("Belt requires all eight paired v030 field fixtures");
        for (String flag : new String[]{"midfight", "complex", "catalog", "guards", "varyDecks"})
            if (Boolean.getBoolean("sts1bench." + flag))
                throw new IllegalArgumentException("Incompatible belt flag: " + flag);
        ModInfo[] mods = Loader.MODINFOS;
        boolean copier = Cloner.disableCloneOpt;
        try {
            Loader.MODINFOS = new ModInfo[]{mod("basemod"), mod("sts1-battle-solver")};
            new BeltBenchmark().runGroup();
        } finally {
            Solver.benchmarkMode(!Boolean.getBoolean("sts1solver.disableSearchOpt"));
            Cloner.disableCloneOpt = copier;
            Loader.MODINFOS = mods;
        }
    }
}
