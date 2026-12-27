package sts1solver.mirror;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Random;

public final class NativeCopyCheck {
    public static void main(String[] args) throws Exception {
        for (int i=0; i<256; i++) {
            Random live = new Random(i);
            live.nextGaussian();
            Random[] stream = {live, live, null};
            Object[][] root = new Object[3][];
            root[0] = stream;
            root[1] = root;
            root[2] = stream;
            Cloner c = new Cloner();
            Object[][] copy = c.copy(root);
            assert copy != root && copy[1] == copy;
            assert copy[0] == copy[2] && copy[0] instanceof Random[];
            assert copy[0] != stream && copy[0][0] == copy[0][1] && copy[0][2] == null;
            Random branch = (Random) copy[0][0];
            assert branch != live && branch.nextGaussian() == live.nextGaussian();
            assert branch.nextLong() == live.nextLong() && c.failures() == 0;
        }
        System.out.println("256 cyclic multi-dimensional array, alias and Gaussian cache checks passed");
        Constructor<World> ctor = World.class.getDeclaredConstructor(Statics.Spec[].class);
        ctor.setAccessible(true);
        World parent = ctor.newInstance((Object) new Statics.Spec[0]);
        int initial = Statics.generation();
        Statics.resetDynamicForTest();
        assert Statics.generation() != initial;
        Field stamp = World.class.getDeclaredField("staticsGeneration");
        stamp.setAccessible(true);
        World child = parent.fork().fork();
        assert stamp.getInt(child) == initial : "stale slots received a fresh generation";
        try {
            child.install();
            throw new AssertionError("layout gate did not fire");
        } catch (IllegalStateException expected) {
            assert expected.getMessage().contains("registration");
            assert !child.isInstalled();
        }
        System.out.println("Generation and layout gate preserved across two forks");
    }
}
