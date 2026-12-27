package sts1solver.mirror;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Vector2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Random;

/** A prior visit order must never substitute for an identity comparison. */
public final class ForkOrderTest {
    private static final class Vector extends Vector2 {
        byte tag = -123;
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) {
        boolean lists = !sts1solver.reflect.Reflect.instanceFields(ArrayList.class).isEmpty();
        Random r = new Random(87003L);
        Object[] values = new Object[2400];
        for (int i = 0; i < values.length; i++) {
            if (i % 4 == 0 && lists) {
                ArrayList<Object> list = new ArrayList<>();
                list.add(list);
                values[i] = list;
            } else if (i % 4 == 1) values[i] = new Vector2();
            else if (i % 4 == 2) values[i] = new Color();
            else values[i] = i % 13 == 0 ? new Vector() : new Vector2();
        }
        Cloner c = new Cloner(null);
        values = c.copy(values);
        for (int round = 0; round < 256; round++) {
            Cloner.Order prior = c.order();
            assert prior != null;
            if (round%3 == 0) Collections.shuffle(Arrays.asList(values),r);
            for (int i = 0; i < 120; i++) {
                int at = r.nextInt(values.length);
                values[at] = i%2 == 0 ? values[r.nextInt(values.length)]
                        : i%3 == 0 ? new Color() : new Vector2();
            }
            c = new Cloner(prior);
            Object[] next = c.copy(values);
            Cloner sibling = new Cloner(prior);
            Object[] other = sibling.copy(values);
            Cloner plain = new Cloner();
            plain.copy(values);
            assert c.failures() == 0 && c.objects() == plain.objects();
            IdentityHashMap<Object,Object> match = new IdentityHashMap<>();
            for (int j = 0; j < values.length; j++) {
                Object v = values[j], copy = next[j];
                assert copy != v && copy != other[j] && copy.getClass() == v.getClass();
                Object earlier = match.put(v,copy);
                assert earlier == null || earlier == copy;
                if (copy instanceof ArrayList) assert ((ArrayList<?>)copy).get(0) == copy;
                if (copy instanceof Vector) assert ((Vector)copy).tag == -123;
            }
            IdentityHashMap<Object,Object> all = sibling.identity();
            assert all.size() == sibling.objects();
            for (int j=0; j<values.length; j++) assert all.get(values[j]) == other[j];
            values = next;
        }
        System.out.println("ForkOrderTest OK: 256 permuted graphs, cycles, replacements and sibling identity");
    }
}
