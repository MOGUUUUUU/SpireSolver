package sts1solver.mirror;

import com.badlogic.gdx.graphics.Color;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/** Check cycle termination and live diagnostic-map semantics across table migration. */
public final class CloneTableTest {
    private static final class Tinted extends Color {
        int[] extra = {42};
    }

    public static void main(String[] args) {
        for (int size : new int[]{0, 1, 1534, 1535, 1536, 1537, 4096, 65536}) {
            Object[] graph = new Object[size + 2];
            for (int i = 0; i < size; i++) {
                Color c = new Color();
                c.r = -i;
                c.g = Float.intBitsToFloat(0x7fc00000 | i);
                graph[i] = c;
            }
            graph[size] = graph;
            graph[size + 1] = graph[0];
            Cloner cloner = new Cloner();
            Object[] fork = cloner.copy(graph);
            assert fork[size] == fork && fork[size + 1] == fork[0];
            IdentityHashMap<Object,Object> table = cloner.identity();
            assert table.size() == size + 1;
            for (int i = 0; i < size; i++) {
                assert table.get(graph[i]) == fork[i] && fork[i] != graph[i];
                Color c = (Color)fork[i];
                assert c.r == -i && Float.floatToRawIntBits(c.g) == (0x7fc00000 | i);
            }
            Tinted tint = new Tinted();
            Tinted owned = cloner.copy(tint);
            assert cloner.identity() == table && table.get(tint) == owned;
            assert owned != tint && owned.extra != tint.extra && owned.extra[0] == 42;
            assert cloner.failures() == 0;
        }
        // JDK 9+ can deny reflective field access to java.util. Exercise
        // the backing-array path only where the normal plan can see it.
        if (!sts1solver.reflect.Reflect.instanceFields(ArrayList.class).isEmpty()) {
            ArrayList<Object> list = new ArrayList<>(120);
            list.add(list);
            list.add(new Color());
            list.add(list.get(1));
            Cloner cloner = new Cloner();
            ArrayList<?> fork = cloner.copy(list);
            assert fork != list && fork.get(0) == fork;
            assert fork.get(1) == fork.get(2) && fork.get(1) != list.get(1);
            assert cloner.failures() == 0;
        }
        System.out.println("CloneTableTest OK: migration, cycles, typed aliases and subclass fields");
    }
}
