package sts1solver.mirror;

import sts1solver.reflect.Instantiator;
import sts1solver.reflect.Reflect;
import sts1solver.util.Log;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Vector2;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deep-copies an object graph without running any constructor.
 *
 * <p>This is the mechanism the whole project rests on: instead of re-implementing Slay the Spire's
 * cards and monsters (which is how a solver drifts from the game), it copies the real objects and
 * lets the real methods run on the copies.
 *
 * <p>Identity is preserved with a single identity table per copy, so a card that appears in
 * both the hand and an action's captured state stays ONE object in the copy, exactly as in the live
 * graph. Cycles therefore terminate, and cross-root aliasing survives.
 *
 * <p>Arrays are copied element-wise; containers ({@code ArrayList}, {@code HashMap}, libGDX
 * {@code Array}) have all their internal fields copied, including backing arrays and aliased
 * elements. Sharing decisions live in {@link ClonePolicy}.
 */
public final class Cloner {

    /** For paired measurements. Sampled once per Cloner, before copying its first root. */
    public static volatile boolean disableCloneOpt = Boolean.getBoolean("sts1solver.disableCloneOpt");

    /**
     * Diagnostic switch (P1-2d-2): true keeps the reflective {@code Array.get/set} array copy. The
     * cost-fork probe flips this to price the two array strategies in one JVM; nothing else sets it.
     */
    public static volatile boolean arrayLegacy = Boolean.getBoolean("sts1solver.clone.legacy");

    /**
     * Every AbstractGameEffect this cloner ever allocated.
     *
     * <p>It should always be empty: effects are SHARED by ClonePolicy, because a
     * constructor-less effect has default fields and rendering one crashes the game
     * (MoveNameEffect with a null message throws inside libGDX). This tag is how VfxGuard can
     * remove ONLY such objects -- an earlier guard inferred it from field values
     * (duration == 0) and deleted 30 REAL effects, because StrikeEffect and DeckPoofEffect
     * legitimately have no duration.
     */
    public static final java.util.Set<Object> EFFECT_CLONES =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());

    /** Deeper than any real card/power graph; a guard against a pathological mod, not a design limit. */
    static final int MAX_DEPTH = 24;

    private final boolean optimize = !disableCloneOpt && !fieldLegacy && !arrayLegacy && !ClonePolicy.legacy;
    // General identity table across all roots. Keys occupy even slots and values
    // the following odd slots. World forks can additionally index three exact
    // classes by prior allocation order. Identity checks stay mandatory.
    private IdentityHashMap<Object, Object> map = optimize ? null : new IdentityHashMap<Object, Object>();
    private Object[] entries;
    private Lane colors, lists, vectors;
    private int hashed;
    public Cloner() { if (optimize) entries = new Object[4096]; }
    Cloner(Order prior) {
        if (!optimize) return;
        entries = new Object[prior == null ? 4096 : 2048];
        colors = new Lane(prior == null ? null : prior.colors, 512);
        lists = new Lane(prior == null ? null : prior.lists, 256);
        vectors = new Lane(prior == null ? null : prior.vectors, 128);
    }

    static final class Order {
        private final Object[] colors, lists, vectors;
        private Order(Cloner c) {
            colors = c.colors.output;
            lists = c.lists.output;
            vectors = c.vectors.output;
        }
    }

    Order order() {
        if (failures != 0 || colors == null || lists == null || vectors == null) return null;
        if (colors.size + lists.size + vectors.size > 8192) return null;
        return new Order(this);
    }

    // Output contains each newly allocated object exactly once in visit order.
    // No source index or parent pointer escapes the walk. While the next input
    // matches the unique sequence, its slot cannot have been visited. At the
    // first mismatch map the already copied prefix explicitly. A full identity
    // search distinguishes a moved object from a genuinely new object, which
    // uses the general table. Register before descending to handle list cycles.
    private static final class Lane {
        Object[] prior, output, mapped;
        int size, next, misses;
        int[] bins;

        Lane(Object[] prior, int capacity) {
            this.prior = prior;
            output = new Object[prior == null ? capacity : prior.length];
        }

        int find(Object src) {
            if (prior == null) return -1;
            if (next < prior.length && prior[next] == src) {
                if(mapped!=null && mapped[next]!=null) return next;
                return next++;
            }
            if (mapped == null) mapped = output.clone();
            for(int i=next-1,stop=Math.max(next-12,0);i>=stop;i--) if(prior[i]==src) {
                if(mapped[i]==null) next=i+1;
                return i;
            }
            for(int i=next+1,stop=Math.min(next+8,prior.length);i<stop;i++) if(prior[i]==src) {
                if(mapped[i]==null) next=i+1;
                return i;
            }
            if(++misses>24) return lookup(src);
            for (int i=0; i<prior.length && prior[i]!=null; i++) if (prior[i] == src) {
                if(mapped[i]==null) next = i + 1;
                return i;
            }
            return -1;
        }

        private int lookup(Object src) {
            // All lane capacities start at a power of two and only double.
            // A hash locates a candidate. Only reference identity accepts it.
            if (bins==null) {
                bins=new int[prior.length*2];
                for(int i=0;i<prior.length && prior[i]!=null;i++) {
                    int j=System.identityHashCode(prior[i]) & (bins.length-1);
                    while(bins[j]!=0) j=(j+1)&(bins.length-1);
                    bins[j]=i+1;
                }
            }
            int j=System.identityHashCode(src)&(bins.length-1);
            while(bins[j]!=0) {
                int i=bins[j]-1;
                if(prior[i]==src) {
                    if(mapped[i]==null) next=i+1;
                    return i;
                }
                j=(j+1)&(bins.length-1);
            }
            return -1;
        }

        void add(int at, Object dst) {
            if (size == output.length) output = java.util.Arrays.copyOf(output, size * 2);
            output[size++] = dst;
            if (mapped != null && at >= 0) mapped[at] = dst;
        }

        void flush(IdentityHashMap<Object,Object> map) {
            if (prior == null) return;
            Object[] all = mapped == null ? output : mapped;
            for (int i=0; i<prior.length; i++) if (all[i]!=null) map.put(prior[i], all[i]);
        }
    }
    private int objects;
    private int shared;
    private int failures;

    /** Field kinds, so the hot copy loop can use typed getters/setters and skip boxing entirely. */
    static final byte OBJ = 0;
    static final byte BOOL = 1;
    static final byte INT = 2;
    static final byte LONG = 3;
    static final byte FLOAT = 4;
    static final byte DOUBLE = 5;
    static final byte SHORT = 6;
    static final byte BYTE = 7;
    static final byte CHAR = 8;

    /**
     * The copy recipe for one class: its instance fields, whether each one is shared by reference,
     * and each one's primitive kind. Built once per class; a fork copies thousands of objects and
     * would otherwise redo the shareField lookup and the boxing getter/setter for every field.
     */
    static final class Plan {
        final Field[] fields;
        final boolean[] share;
        final byte[] kind;
        final FieldCopier fast;

        Plan(Class<?> type, Field[] fields, boolean[] share, byte[] kind) {
            this.fields = fields;
            this.share = share;
            this.kind = kind;
            this.fast = FieldCopier.create(type, this);
        }
    }

    private static final ClassValue<Plan> PLANS = new ClassValue<Plan>() {
        @Override
        protected Plan computeValue(Class<?> c) {
            List<Field> list = Reflect.instanceFields(c);
            int n = list.size();
            Field[] fields = new Field[n];
            boolean[] share = new boolean[n];
            byte[] kind = new byte[n];
            for (int i = 0; i < n; i++) {
                Field f = list.get(i);
                fields[i] = f;
                share[i] = ClonePolicy.shareField(f);
                kind[i] = kindOf(f.getType());
            }
            return new Plan(c, fields, share, kind);
        }
    };

    // One dispatch per object in the hot walk. Never build a field plan for a
    // shared resource or denied root. Sentinels preserve the distinction between
    // unconditional sharing and a depth/identity check before denying recursion.
    private static final Object SHARE = new Object(), DENY = new Object(), SPECIAL = new Object();
    private static final ClassValue<Object> ROUTES = new ClassValue<Object>() {
        @Override protected Object computeValue(Class<?> type) {
            if (ClonePolicy.share(null, type)) return SHARE;
            if (type.isArray() || type == java.util.Random.class) return SPECIAL;
            if (ClonePolicy.denyRecurse(type)) return DENY;
            return PLANS.get(type);
        }
    };

    /** Resolve common copy recipes without reading any combat instances. */
    static void prepare() {
        for (Class<?> type : new Class<?>[]{Color.class, Vector2.class, java.util.ArrayList.class,
                com.megacrit.cardcrawl.cards.CardGroup.class,
                com.megacrit.cardcrawl.actions.GameActionManager.class,
                com.megacrit.cardcrawl.helpers.Hitbox.class}) {
            ROUTES.get(type);
        }
        // Exercise the allocation and typed copy paths, including the JDK's
        // lazy method handles, on private values only.
        java.util.ArrayList<Object> sample=new java.util.ArrayList<>();
        sample.add(new Color());
        sample.add(new Vector2());
        new Cloner(null).copy(sample);
    }

    // The normal game has hundreds of Color instances per fork. Copy the
    // exact four-channel layout directly, never clamp or use Color.set().
    // If a patch adds any field, retain it through the ordinary plan.
    private static final class Colors {
        static final boolean DIRECT = direct();
        private static boolean direct() {
            try {
                if (!Instantiator.available() || !(ROUTES.get(Color.class) instanceof Plan)) return false;
                if (Color.class.getSuperclass() != Object.class) return false;
                int n = 0;
                for (Field f : Color.class.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    if (f.getType() != float.class || f.getModifiers() != Modifier.PUBLIC
                            || f.getName().length() != 1 || !"rgba".contains(f.getName())) return false;
                    n++;
                }
                return n == 4;
            } catch (RuntimeException | LinkageError unavailable) { return false; }
        }
    }

    private static final class Lists {
        static final Object ROUTE = Instantiator.available() ? ROUTES.get(java.util.ArrayList.class) : null;
    }
    private static final class Vectors {
        static final boolean DIRECT = direct();
        private static boolean direct() {
            try {
                if (!Instantiator.available() || !(ROUTES.get(Vector2.class) instanceof Plan)) return false;
                if (Vector2.class.getSuperclass() != Object.class) return false;
                int n = 0;
                for (Field f : Vector2.class.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    if (f.getType() != float.class || f.getModifiers() != Modifier.PUBLIC
                            || f.getName().length() != 1 || !"xy".contains(f.getName())) return false;
                    n++;
                }
                return n == 2;
            } catch (RuntimeException | LinkageError unavailable) { return false; }
        }
    }

    static byte kindOf(Class<?> t) {
        if (t == boolean.class) {
            return BOOL;
        }
        if (t == int.class) {
            return INT;
        }
        if (t == long.class) {
            return LONG;
        }
        if (t == float.class) {
            return FLOAT;
        }
        if (t == double.class) {
            return DOUBLE;
        }
        if (t == short.class) {
            return SHORT;
        }
        if (t == byte.class) {
            return BYTE;
        }
        if (t == char.class) {
            return CHAR;
        }
        return OBJ;
    }

    /**
     * Diagnostic switch (P1-2d-2): true restores the pre-optimisation copy loop, which read every
     * field through the boxed {@code Field.get}/{@code set}. Only the cost-fork probe flips it.
     */
    public static volatile boolean fieldLegacy = Boolean.getBoolean("sts1solver.clone.legacy");
    public int objects() {
        return objects;
    }

    public int shared() {
        return shared;
    }

    public int failures() {
        return failures;
    }

    public IdentityHashMap<Object, Object> identity() {
        if (map == null) {
            map = new IdentityHashMap<Object, Object>(objects + 1);
            for (int i = 0; i < entries.length; i += 2) {
                if (entries[i] != null) map.put(entries[i], entries[i+1]);
            }
            if (colors != null) colors.flush(map);
            if (lists != null) lists.flush(map);
            if (vectors != null) vectors.flush(map);
            colors = lists = vectors = null;
            entries = null;
        }
        return map;
    }

    // Only the initial lookup probes the table. No nested walk may occur
    // before remember(), so that the slot is still free on registration.
    private void remember(Object src, Object dst, int slot) {
        if (entries == null) {
            map.put(src, dst);
        } else {
            entries[slot] = src;
            entries[slot+1] = dst;
        }
        objects++;
        if (entries != null && ++hashed >= 3 * entries.length / 8) grow();
    }

    private void grow() {
        if (entries.length >= 65536) {
            identity();
            return;
        }
        Object[] old = entries;
        entries = new Object[old.length * 2];
        for (int i = 0; i < old.length; i += 2) {
            Object key = old[i];
            if (key == null) continue;
            int slot = slotOf(key);
            entries[slot] = key;
            entries[slot+1] = old[i+1];
        }
    }

    @SuppressWarnings("unchecked")
    public <T> T copy(T root) {
        return (T) walk(root, 0);
    }

    Object walk(Object o, int depth) {
        if (o == null) {
            return null;
        }
        Class<?> c = o.getClass();
        if (optimize && (c == String.class || o instanceof Enum<?>)) {
            shared++;
            return o;
        }
        if (optimize && depth > MAX_DEPTH && colors != null) identity();
        if (optimize && depth <= MAX_DEPTH && entries != null) {
            if (c == Color.class && Colors.DIRECT) return copyColor((Color) o);
            if (c == Vector2.class && Vectors.DIRECT) return copyVector((Vector2) o);
            if (c == java.util.ArrayList.class && Lists.ROUTE instanceof Plan
                    && ((Plan) Lists.ROUTE).fast.pairAndRef) return copyList(o, depth);
        }
        Object route = optimize ? ROUTES.get(c) : null;
        if (optimize ? route == SHARE : ClonePolicy.share(o, c)) {
            shared++;
            return o;
        }
        int slot = -1;
        if (entries != null) {
            slot = slotOf(o);
            if (entries[slot] != null) return entries[slot+1];
        } else {
            Object got = map.get(o);
            if (got != null) return got;
        }
        // A plain java.util.Random is copied by POSITION IN ITS STREAM, not field by field, because
        // field-by-field silently shared the stream: the seed lives in an AtomicLong (Java 8:
        // Random.seed), ClonePolicy shares java.util.concurrent.* by reference, and the copy
        // therefore pointed at the LIVE AtomicLong. Every simulated draw then advanced the real
        // game's RNG -- a search on one node changed the numbers the player's next card would roll --
        // and two sibling forks shared one stream, so "the same action" scored differently depending
        // on which node was evaluated first. Serialization is the only position-preserving copy that
        // works on both the bundled Java 8 and a modern JVM (java.util is not open to reflection).
        if (c == java.util.Random.class) {
            Object snapshot = copyRandomState((java.util.Random) o);
            if (snapshot != null) {
                remember(o, snapshot, slot);
                return snapshot;
            }
        }
        if (depth > MAX_DEPTH) {
            failures++;
            return o;
        }
        if (c.isArray()) {
            return copyArray(o, c, depth, slot);
        }
        if (optimize ? route == DENY : ClonePolicy.denyRecurse(c)) {
            shared++;
            return o;
        }
        Object copy;
        try {
            copy = Instantiator.allocate(c);
        } catch (Throwable t) {
            failures++;
            if (failures < 20) {
                Log.warn("clone: cannot allocate " + c.getName() + " (" + t.getMessage() + "), sharing");
            }
            return o;
        }
        remember(o, copy, slot);
        if (copy instanceof com.megacrit.cardcrawl.vfx.AbstractGameEffect) {
            EFFECT_CLONES.add(copy);
            if (EFFECT_CLONES.size() < 10) {
                Log.warn("clone: an EFFECT was copied (" + c.getName()
                        + "); effects must be shared -- VfxGuard will drop it");
            }
        }
        if (fieldLegacy) {
            List<Field> fields = Reflect.instanceFields(c);
            for (int i = 0; i < fields.size(); i++) {
                Field f = fields.get(i);
                Object v;
                try {
                    v = f.get(o);
                } catch (Throwable t) {
                    continue;
                }
                if (ClonePolicy.shareField(f)) {
                    try {
                        f.set(copy, v);
                    } catch (Throwable t) {
                        failures++;
                    }
                    continue;
                }
                Object cv = walk(v, depth + 1);
                try {
                    f.set(copy, cv);
                } catch (Throwable t) {
                    failures++;
                }
            }
            // B192 round 5: the spine fields were just copied as SHARED references (ClonePolicy
            // keeps the whole com.esotericsoftware.spine package), so the clone would advance the
            // live game's animation clock and pose. Give the clone its own before returning.
            if (copy instanceof com.megacrit.cardcrawl.core.AbstractCreature) {
                SpineIsolation.isolate((com.megacrit.cardcrawl.core.AbstractCreature) copy);
            }
            return copy;
        }
        Plan plan = route instanceof Plan ? (Plan) route : PLANS.get(c);
        if (optimize && plan.fast != FieldCopier.UNSUPPORTED) {
            try {
                plan.fast.copy(this, o, copy, depth);
                if (copy instanceof com.megacrit.cardcrawl.core.AbstractCreature) {
                    SpineIsolation.isolate((com.megacrit.cardcrawl.core.AbstractCreature) copy);
                }
                return copy;
            } catch (Throwable t) {
                // Retry all fields with the ordinary implementation. The
                // identity map already contains any descendants copied so far.
                Log.warnEvery("clone-fields", 30000L, "Retrying reflective copy of " + c.getName() + ": " + t);
            }
        }
        return reflectFields(o, copy, depth, plan);
    }

    private Object reflectFields(Object o, Object copy, int depth, Plan plan) {
        Field[] fs = plan.fields;
        for (int i = 0; i < fs.length; i++) {
            Field f = fs[i];
            try {
                // Primitives are copied with typed getters/setters. Reading them through Field.get
                // allocates a box for every int/boolean/float on every fork -- thousands of short-
                // lived objects per node, and the value is written straight back anyway.
                switch (plan.kind[i]) {
                    case OBJ: {
                        Object v = f.get(o);
                        if (plan.share[i]) {
                            f.set(copy, v);
                        } else {
                            // ALWAYS write, even when the copy walk returns the same reference: a
                            // skipped write leaves a null/zero behind, which produced a player with
                            // 0/0 HP and empty piles whose digest looked almost right.
                            f.set(copy, walk(v, depth + 1));
                        }
                        break;
                    }
                    case BOOL:
                        f.setBoolean(copy, f.getBoolean(o));
                        break;
                    case INT:
                        f.setInt(copy, f.getInt(o));
                        break;
                    case LONG:
                        f.setLong(copy, f.getLong(o));
                        break;
                    case FLOAT:
                        f.setFloat(copy, f.getFloat(o));
                        break;
                    case DOUBLE:
                        f.setDouble(copy, f.getDouble(o));
                        break;
                    case SHORT:
                        f.setShort(copy, f.getShort(o));
                        break;
                    case BYTE:
                        f.setByte(copy, f.getByte(o));
                        break;
                    default:
                        f.setChar(copy, f.getChar(o));
                        break;
                }
            } catch (Throwable t) {
                failures++;
                if (failures < 20) {
                    Log.warn("clone: cannot copy " + o.getClass().getName() + "." + f.getName() + ": " + t);
                }
            }
        }
        if (copy instanceof com.megacrit.cardcrawl.core.AbstractCreature) {
            SpineIsolation.isolate((com.megacrit.cardcrawl.core.AbstractCreature) copy);
        }
        return copy;
    }

    private int slotOf(Object o) {
        Object[] table = entries;
        int mask = table.length - 1;
        int slot = (System.identityHashCode(o) << 1) & mask;
        while (table[slot] != null && table[slot] != o) slot = (slot + 2) & mask;
        return slot;
    }

    private Object copyColor(Color src) {
        int at = colors == null ? -1 : colors.find(src), slot = -1;
        if (at < 0) {
            slot = slotOf(src);
            if (entries[slot] != null) return entries[slot+1];
        } else if (colors.mapped != null && colors.mapped[at] != null) {
            return colors.mapped[at];
        }
        Color dst = (Color) Instantiator.allocate(Color.class);
        dst.r = src.r;
        dst.g = src.g;
        dst.b = src.b;
        dst.a = src.a;
        if (colors != null) colors.add(at,dst);
        if (at < 0) remember(src, dst, slot);
        else objects++;
        return dst;
    }

    private Object copyList(Object src, int depth) {
        int at = lists == null ? -1 : lists.find(src), slot = -1;
        if (at < 0) {
            slot = slotOf(src);
            if (entries[slot] != null) return entries[slot+1];
        } else if (lists.mapped != null && lists.mapped[at] != null) {
            return lists.mapped[at];
        }
        Object dst = Instantiator.allocate(java.util.ArrayList.class);
        if (lists != null) lists.add(at,dst);
        if (at < 0) remember(src, dst, slot);
        else objects++;
        Plan plan = (Plan) Lists.ROUTE;
        try {
            plan.fast.copyPair(this, src, dst, depth);
        } catch (Throwable ex) {
            Log.warnEvery("clone-list", 30000L, "Retrying reflective ArrayList copy: " + ex);
            return reflectFields(src, dst, depth, plan);
        }
        return dst;
    }

    private Object copyVector(Vector2 src) {
        int at = vectors == null ? -1 : vectors.find(src), slot = -1;
        if (at < 0) {
            slot = slotOf(src);
            if (entries[slot] != null) return entries[slot+1];
        } else if (vectors.mapped != null && vectors.mapped[at] != null) {
            return vectors.mapped[at];
        }
        Vector2 dst = (Vector2) Instantiator.allocate(Vector2.class);
        dst.x = src.x;
        dst.y = src.y;
        if (vectors != null) vectors.add(at,dst);
        if (at < 0) remember(src, dst, slot);
        else objects++;
        return dst;
    }

    /** A {@link java.util.Random} sitting at the same position in its stream, or null. */
    private static Object copyRandomState(java.util.Random r) {
        try {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream(256);
            java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(bytes);
            out.writeObject(r);
            out.close();
            java.io.ObjectInputStream in = new java.io.ObjectInputStream(
                    new java.io.ByteArrayInputStream(bytes.toByteArray()));
            Object copy = in.readObject();
            in.close();
            return copy;
        } catch (Throwable t) {
            // A random that cannot be position-copied is still usable if it is shared; say so once
            // instead of pretending the streams are independent.
            Log.warnEvery("clone-random", 30000L,
                    "cannot copy a java.util.Random by stream position (" + t + "); "
                            + "sandbox draws will advance the live stream");
            return null;
        }
    }

    private Object copyArray(Object o, Class<?> c, int depth, int slot) {
        Class<?> comp = c.getComponentType();
        if (optimize && !comp.isPrimitive()) {
            // clone() retains the exact component type. Register before walking
            // elements (including self references) and patch only private copies.
            Object[] dst = ((Object[]) o).clone();
            remember(o, dst, slot);
            for (int i = 0; i < dst.length; i++) {
                Object v = dst[i];
                if (v != null) {
                    Object child = walk(v, depth + 1);
                    if (child != v) dst[i] = child;
                }
            }
            return dst;
        }
        int len = Array.getLength(o);
        Object copy = Array.newInstance(comp, len);
        remember(o, copy, slot);
        if (comp.isPrimitive()) {
            System.arraycopy(o, 0, copy, 0, len);
            return copy;
        }
        // Reference arrays are read and written as Object[] instead of through Array.get/set. Every
        // Java reference-array type is an Object[] subtype, so the cast is always legal, and plain
        // indexing is a handful of instructions where Array.get/set are reflective calls with type
        // checks -- stack sampling put them at ~60% of the whole fork cost (P1-2d-2).
        if (arrayLegacy) {
            for (int i = 0; i < len; i++) {
                Array.set(copy, i, walk(Array.get(o, i), depth + 1));
            }
            return copy;
        }
        Object[] src = (Object[]) o;
        Object[] dst = (Object[]) copy;
        for (int i = 0; i < len; i++) {
            // Unconditional, for the same reason as the field loop: a shared element (Byte, String,
            // Texture) would otherwise leave a null hole in the copy. A monster's moveHistory is
            // ArrayList<Byte>, and "[null]" is not a subtle difference -- the monster AI NPEs on it.
            dst[i] = walk(src[i], depth + 1);
        }
        return copy;
    }

    /** True when {@code a} and {@code b} are the same object or both null. */
    static boolean same(Object a, Object b) {
        return a == b;
    }

    @SuppressWarnings("unused")
    private static boolean isContainer(Object o) {
        return o instanceof List || o instanceof Map;
    }
}


