package sts1solver.mirror;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Vector2;
import com.megacrit.cardcrawl.helpers.Hitbox;
import java.util.Random;

/** Differential coverage for the optimized object graph copier and reflective fallback. */
public final class ClonerTest {
    private static class Base {
        private final long stamp;
        protected boolean flag;
        Base(Random random) {
            stamp = random.nextLong();
            flag = random.nextBoolean();
        }
    }

    private static final class Node extends Base {
        private static int constructors;
        final int key;
        final float scale;
        double value;
        final String label;
        Node parent;
        Object[] refs;
        int[] data;
        Color tint = new Color();
        Vector2 velocity = new Vector2();
        Hitbox bounds = new Hitbox(10f, 20f);

        Node(Random r) {
            super(r);
            constructors++;
            key = r.nextInt();
            scale = Float.intBitsToFloat(r.nextInt());
            value = Double.longBitsToDouble(r.nextLong());
            label = Integer.toHexString(key);
            data = new int[]{key, ~key};
            tint.r = -1.25f;
            tint.g = 2.75f;
            tint.b = -0.0f;
            tint.a = scale;
            velocity.x = 8f;
            velocity.y = -9f;
            bounds.clickStarted = true;
        }
    }

    /** Unsupported fields deliberately force the regular reflection plan. */
    private static final class Mixed {
        byte a = -5;
        char b = 'X';
        short c = -1200;
        volatile Node link;
    }

    private static Node copy(Node root, boolean fast) {
        Cloner.disableCloneOpt = !fast;
        Cloner c = new Cloner();
        Node n = c.copy(root);
        assert n != root && c.copy(root) == n;
        assert n.parent != root.parent && n.parent.parent == n;
        assert c.copy(root.parent) == n.parent;
        assert c.copy(root.refs) == n.refs;
        assert n.refs != root.refs && n.refs[0] == n.refs;
        assert n.refs[1] == n.parent && n.refs[2] == n && n.refs[3] == null;
        assert n.refs == n.parent.refs && n.data == n.parent.data;
        assert n.data != root.data && n.data[0] == root.key && n.data[1] == ~root.key;
        Mixed mixed = (Mixed)n.refs[4];
        assert mixed != root.refs[4] && mixed.link == n;
        assert mixed.a == -5 && mixed.b == 'X' && mixed.c == -1200;
        assert c.failures() == 0 && c.identity().size() == c.objects();
        assert c.copy(root.tint) == n.tint && n.tint == n.parent.tint;
        assert n.tint != root.tint && n.tint.r == -1.25f && n.tint.g == 2.75f;
        assert Float.floatToRawIntBits(n.tint.b) == Float.floatToRawIntBits(-0.0f);
        assert n.velocity != root.velocity && n.velocity.x == 8f && n.velocity.y == -9f;
        assert n.bounds != root.bounds && n.bounds.clickStarted && n.bounds.height == 20f;
        return n;
    }

    private static void compare(Node a, Node b) {
        assert a.key == b.key && ((Base)a).stamp == ((Base)b).stamp && a.flag == b.flag;
        assert a.label == b.label;
        assert Float.floatToRawIntBits(a.scale) == Float.floatToRawIntBits(b.scale);
        assert Float.floatToRawIntBits(a.tint.a) == Float.floatToRawIntBits(b.tint.a);
        assert Double.doubleToRawLongBits(a.value) == Double.doubleToRawLongBits(b.value);
    }

    public static void main(String[] args) {
        boolean original = Cloner.disableCloneOpt;
        try {
            Random r = new Random(1234567L);
            for (int i = 0; i < 512; i++) {
                Node root = new Node(r), other = new Node(r);
                root.parent = other;
                other.parent = root;
                other.tint = root.tint;
                other.data = root.data;
                Mixed m = new Mixed();
                m.link = root;
                Object[] a = {null, other, root, null, m};
                a[0] = a;
                root.refs = other.refs = a;
                int constructors = Node.constructors;
                Node base = copy(root, false), opt = copy(root, true);
                assert Node.constructors == constructors;
                compare(root, opt);
                compare(base, opt);
                compare(other, opt.parent);
                compare(base.parent, opt.parent);
                opt.data[0]++;
                opt.tint.r++;
                opt.bounds.clickStarted = false;
                assert base.data[0] == root.key && root.data[0] == root.key;
                assert root.bounds.clickStarted && base.bounds.clickStarted;
                assert opt.parent.tint.r == -0.25f && base.tint.r == -1.25f && root.tint.r == -1.25f;
            }
        } finally {
            Cloner.disableCloneOpt = original;
        }
        System.out.println("ClonerTest OK: 512 paired cyclic graphs, aliases, primitive fields, sibling isolation");
    }
}
