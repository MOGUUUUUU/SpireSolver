package sts1solver.mirror;

import com.badlogic.gdx.graphics.Color;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;

/**
 * Shape of a fully initialized, ordered Statics table. Packed values belong to
 * Worlds, never to this shared layout. No object references or RNG fields are
 * written through offsets. Unknown fields retain the original reflective path.
 */
final class StaticLayout {
    private static final byte INT=1, FLOAT=2, BOOL=3, COLOR=4;
    private static final MethodHandle BASE, OFFSET, READ_INT, WRITE_INT, READ_FLOAT, WRITE_FLOAT,
            READ_BOOL, WRITE_BOOL;
    private static MethodHandle method(Object instance,String name,Class<?>... args)
            throws ReflectiveOperationException {
        return MethodHandles.lookup().unreflect(instance.getClass().getMethod(name,args)).bindTo(instance);
    }

    static {
        MethodHandle base=null, offset=null, ri=null, wi=null, rf=null, wf=null, rb=null, wb=null;
        try {
            Field field=Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
            field.setAccessible(true);
            Object u=field.get(null);
            ri=method(u,"getInt",Object.class,long.class);
            wi=method(u,"putInt",Object.class,long.class,int.class);
            rb=method(u,"getBoolean",Object.class,long.class);
            wb=method(u,"putBoolean",Object.class,long.class,boolean.class);
            rf=method(u,"getFloat",Object.class,long.class);
            wf=method(u,"putFloat",Object.class,long.class,float.class);
            base=method(u,"staticFieldBase",Field.class);
            offset=method(u,"staticFieldOffset",Field.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Colors can still be stored contiguously without fast scalar access.
        }
        BASE=base; OFFSET=offset;
        READ_INT=ri; WRITE_INT=wi; READ_BOOL=rb; WRITE_BOOL=wb; READ_FLOAT=rf; WRITE_FLOAT=wf;
    }

    private final Statics.Spec[] specs;
    private final Object[] bases;
    private final long[] offsets;
    final byte[] kind;
    final int[] forks;
    final int words;
    private static StaticLayout recent;

    static synchronized StaticLayout cached(Statics.Spec[] specs) {
        return recent!=null && recent.specs==specs ? recent : null;
    }

    // The FIRST capture is always reflective, in the original order. In
    // particular we cannot use an offset before its class has initialized.
    static synchronized StaticLayout forCapture(Statics.Spec[] specs,Object[] captured) {
        if(recent==null || recent.specs!=specs) recent=new StaticLayout(specs,captured);
        return recent;
    }

    private StaticLayout(Statics.Spec[] specs,Object[] captured) {
        this.specs=specs;
        bases=new Object[specs.length];
        offsets=new long[specs.length];
        kind=new byte[specs.length];
        int[] mutable=new int[specs.length];
        int count=0, size=specs.length;
        for(int i=0;i<specs.length;i++) {
            Statics.Spec s=specs[i];
            if(s.kind==Statics.Kind.COLOR) {
                kind[i]=COLOR;
                offsets[i]=size;
                size+=4;
            } else if(s.kind==Statics.Kind.VALUE) {
                Field f=s.field;
                int mods=f.getModifiers();
                if(OFFSET==null || captured[i]==null || !f.isAccessible() || !Modifier.isStatic(mods)
                        || Modifier.isVolatile(mods) || Modifier.isFinal(mods) || s.discardOnReadBack) continue;
                Class<?> t=f.getType();
                byte k=t==int.class?INT:t==float.class?FLOAT:t==boolean.class?BOOL:0;
                if(k==0) continue;
                try {
                    Object base=(Object)BASE.invokeExact(f);
                    long off=(long)OFFSET.invokeExact(f);
                    if(base==null || off<0) continue;
                    bases[i]=base;
                    offsets[i]=off;
                    // Check exact type-specific reads and the reflective view
                    // before admitting the slot. Never write during discovery.
                    if(read(i,k)==bits(captured[i],k)) kind[i]=k;
                } catch(Throwable unsupported) {
                    // No fast path for this slot.
                }
            } else if(s.kind!=Statics.Kind.PREF) {
                mutable[count++]=i;
            }
        }
        forks=Arrays.copyOf(mutable,count);
        words=size;
    }

    private static int bits(Object value,byte k) {
        if(k==BOOL) return (Boolean)value?1:0;
        if(k==FLOAT) return Float.floatToRawIntBits((Float)value);
        return (Integer)value;
    }

    int[] pack(Object[] cells) {
        int[] data=new int[words];
        for(int i=0;i<kind.length;i++) {
            if(kind[i]==0) continue;
            Object v=cells[i];
            if(kind[i]==COLOR) {
                if(v!=null) {
                    float[] rgba=(float[])v;
                    data[i]=1;
                    int p=(int)offsets[i];
                    for(int j=0;j<4;j++) data[p+j]=Float.floatToRawIntBits(rgba[j]);
                }
            } else data[i]=bits(v,kind[i]);
            cells[i]=null;
        }
        return data;
    }

    void unpack(Object[] cells,int[] data) {
        for(int i=0;i<kind.length;i++) {
            switch(kind[i]) {
                case INT: cells[i]=data[i]; break;
                case FLOAT: cells[i]=Float.intBitsToFloat(data[i]); break;
                case BOOL: cells[i]=data[i]!=0; break;
                case COLOR:
                    if(data[i]!=0) {
                        int p=(int)offsets[i];
                        float[] rgba=new float[4];
                        for(int j=0;j<4;j++) rgba[j]=Float.intBitsToFloat(data[p+j]);
                        cells[i]=rgba;
                    }
                    break;
                default: break;
            }
        }
    }

    private int read(int i,byte k) throws Throwable {
        Object base=bases[i];
        long offset=offsets[i];
        if(k==INT) return (int)READ_INT.invokeExact(base,offset);
        if(k==FLOAT) return Float.floatToRawIntBits((float)READ_FLOAT.invokeExact(base,offset));
        if(k==BOOL) return (boolean)READ_BOOL.invokeExact(base,offset)?1:0;
        throw new AssertionError("Unknown scalar type");
    }

    void readBack(int i,int[] data) {
        try {
            save(i,data,null);
        } catch(Throwable t) {
            throw new IllegalStateException("readBack "+specs[i].label(),t);
        }
    }

    void save(int i,int[] data,Object[] refs) throws Throwable {
        byte k=kind[i];
        if(k!=COLOR) {
            data[i]=read(i,k);
            return;
        }
        Object value=specs[i].field.get(null);
        if(refs!=null) refs[i]=value;
        if(value instanceof Color) {
            Color c=(Color)value;
            int p=(int)offsets[i];
            data[i]=1;
            data[p]=Float.floatToRawIntBits(c.r);
            data[p+1]=Float.floatToRawIntBits(c.g);
            data[p+2]=Float.floatToRawIntBits(c.b);
            data[p+3]=Float.floatToRawIntBits(c.a);
        } else data[i]=0;
    }

    void load(int i,int[] data,Object[] refs) throws Throwable {
        Object base=bases[i];
        long offset=offsets[i];
        int v=data[i];
        switch(kind[i]) {
            case INT: WRITE_INT.invokeExact(base,offset,v); break;
            case BOOL: WRITE_BOOL.invokeExact(base,offset,v!=0); break;
            case FLOAT: WRITE_FLOAT.invokeExact(base,offset,Float.intBitsToFloat(v)); break;
            case COLOR:
                if(v!=0 && refs[i] instanceof Color) {
                    Color c=(Color)refs[i];
                    int p=(int)offset;
                    c.r=Float.intBitsToFloat(data[p]);
                    c.g=Float.intBitsToFloat(data[p+1]);
                    c.b=Float.intBitsToFloat(data[p+2]);
                    c.a=Float.intBitsToFloat(data[p+3]);
                }
                break;
            default: throw new AssertionError("Unknown scalar type");
        }
    }
}
