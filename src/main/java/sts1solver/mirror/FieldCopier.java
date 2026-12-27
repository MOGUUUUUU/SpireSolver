package sts1solver.mirror;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import static sts1solver.mirror.Cloner.*;

/**
 * Optional Java 8 field access plan. Like Instantiator this resolves the game
 * JVM's Unsafe through method handles, so --release 8 still works. Offsets
 * always come from actual accessible fields. Never assume an object layout,
 * move raw bytes or bypass the GC's object-reference write barrier.
 */
final class FieldCopier {
    private static final MethodHandle OFFSET;
    private static final MethodHandle GET_OBJECT, PUT_OBJECT;
    private static final MethodHandle GET_BOOLEAN, PUT_BOOLEAN;
    private static final MethodHandle GET_INT, PUT_INT;
    private static final MethodHandle GET_FLOAT, PUT_FLOAT;
    private static final MethodHandle GET_LONG, PUT_LONG;
    private static final MethodHandle GET_DOUBLE, PUT_DOUBLE;
    private static final MethodHandle GET_BYTE, PUT_BYTE;

    private static MethodHandle access(Object u, String name, Class<?>... args)
            throws ReflectiveOperationException {
        return MethodHandles.lookup().unreflect(u.getClass().getMethod(name,args)).bindTo(u);
    }

    static {
        MethodHandle offset = null, go=null, po=null, gb=null, pb=null, gi=null, pi=null;
        MethodHandle gf=null, pf=null, gl=null, pl=null, gd=null, pd=null;
        MethodHandle byteGet=null,bytePut=null;
        try {
            Field f = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
            f.setAccessible(true);
            Object u = f.get(null);
            go = access(u,"getObject",Object.class,long.class);
            po = access(u,"putObject",Object.class,long.class,Object.class);
            gb = access(u,"getBoolean",Object.class,long.class);
            pb = access(u,"putBoolean",Object.class,long.class,boolean.class);
            gi = access(u,"getInt",Object.class,long.class);
            pi = access(u,"putInt",Object.class,long.class,int.class);
            gf = access(u,"getFloat",Object.class,long.class);
            pf = access(u,"putFloat",Object.class,long.class,float.class);
            gl = access(u,"getLong",Object.class,long.class);
            pl = access(u,"putLong",Object.class,long.class,long.class);
            gd = access(u,"getDouble",Object.class,long.class);
            pd = access(u,"putDouble",Object.class,long.class,double.class);
            byteGet=access(u,"getByte",Object.class,long.class);
            bytePut=access(u,"putByte",Object.class,long.class,byte.class);
            offset = access(u,"objectFieldOffset",Field.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Ordinary reflection stays available even when this API does not.
        }
        GET_OBJECT=go; PUT_OBJECT=po; GET_BOOLEAN=gb; PUT_BOOLEAN=pb;
        GET_INT=gi; PUT_INT=pi; GET_FLOAT=gf; PUT_FLOAT=pf;
        GET_LONG=gl; PUT_LONG=pl; GET_DOUBLE=gd; PUT_DOUBLE=pd;
        OFFSET=offset;
        GET_BYTE=byteGet; PUT_BYTE=bytePut;
    }

    static final FieldCopier UNSUPPORTED = new FieldCopier();

    private final Class<?> type;
    private final long[] refs, bools, ints, longs, floats, doubles, bytes;
    private final boolean[] shared;
    final boolean pairAndRef;

    private FieldCopier() {
        type = null;
        refs = bools = ints = longs = floats = doubles = bytes = null;
        shared = null;
        pairAndRef = false;
    }

    private FieldCopier(Class<?> type, long[] offsets, Plan plan) {
        this.type = type;
        // Keep the traversal order of references (including cycles and the depth
        // limit). Primitive writes to a private, uninitialized copy need no walk.
        int[] counts = new int[BYTE + 1];
        for (byte kind : plan.kind) counts[kind]++;
        long[][] bins = new long[counts.length][];
        for (int i = 0; i < bins.length; i++) bins[i] = new long[counts[i]];
        refs = bins[OBJ];
        bools = bins[BOOL];
        ints = bins[INT];
        longs = bins[LONG];
        floats = bins[FLOAT];
        doubles = bins[DOUBLE];
        bytes = bins[BYTE];
        shared = new boolean[refs.length];
        for (int i = offsets.length - 1; i >= 0; --i) {
            byte kind = plan.kind[i];
            int index = --counts[kind];
            bins[kind][index] = offsets[i];
            if (kind == OBJ) shared[index] = plan.share[i];
        }
        pairAndRef = offsets.length == 3 && ints.length == 2 && refs.length == 1 && !shared[0];
    }

    static FieldCopier create(Class<?> type, Plan plan) {
        if (OFFSET == null) return UNSUPPORTED;
        long[] offsets = new long[plan.fields.length];
        try {
            for (int i = 0; i < offsets.length; i++) {
                Field f = plan.fields[i];
                int modifiers = f.getModifiers();
                if (Modifier.isVolatile(modifiers) || Modifier.isStatic(modifiers)
                        || !f.getDeclaringClass().isAssignableFrom(type)
                        || plan.kind[i] != kindOf(f.getType()) || plan.kind[i] > DOUBLE && plan.kind[i]!=BYTE) {
                    return UNSUPPORTED;
                }
                offsets[i] = (long) OFFSET.invokeExact(f);
            }
        } catch (Throwable unavailable) {
            return UNSUPPORTED;
        }
        return new FieldCopier(type, offsets, plan);
    }

    // Exact ArrayList: size, modCount and the full backing array. Discover
    // offsets from this JVM and reject any layout outside that shape.
    void copyPair(Cloner owner, Object src, Object dst, int depth) throws Throwable {
        if (!pairAndRef || src.getClass() != type || dst.getClass() != type)
            throw new IllegalArgumentException("List layout mismatch");
        PUT_INT.invokeExact(dst, ints[0], (int) GET_INT.invokeExact(src, ints[0]));
        PUT_INT.invokeExact(dst, ints[1], (int) GET_INT.invokeExact(src, ints[1]));
        Object v = (Object) GET_OBJECT.invokeExact(src, refs[0]);
        if (v != null) PUT_OBJECT.invokeExact(dst, refs[0], owner.walk(v, depth + 1));
    }

    void copy(Cloner owner, Object src, Object dst, int depth) throws Throwable {
        if (src.getClass() != type || dst.getClass() != type) throw new IllegalArgumentException("Class mismatch");
        primitives(src,dst);
        for (int i = 0; i < refs.length; i++) {
            long off = refs[i];
            Object v = (Object) GET_OBJECT.invokeExact(src, off);
            if (v != null && !shared[i]) v = owner.walk(v, depth + 1);
            PUT_OBJECT.invokeExact(dst, off, v);
        }
    }
    private void primitives(Object src,Object dst) throws Throwable {
        for (long off : bools) PUT_BOOLEAN.invokeExact(dst, off, (boolean) GET_BOOLEAN.invokeExact(src, off));
        for (long off : ints) PUT_INT.invokeExact(dst, off, (int) GET_INT.invokeExact(src, off));
        for (long off : longs) PUT_LONG.invokeExact(dst, off, (long) GET_LONG.invokeExact(src, off));
        for (long off : floats) PUT_FLOAT.invokeExact(dst, off, (float) GET_FLOAT.invokeExact(src, off));
        for (long off : doubles) PUT_DOUBLE.invokeExact(dst, off, (double) GET_DOUBLE.invokeExact(src, off));
        for (long off : bytes) PUT_BYTE.invokeExact(dst, off, (byte) GET_BYTE.invokeExact(src, off));
    }
}
