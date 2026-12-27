package sts1solver.mirror;

import com.badlogic.gdx.graphics.Color;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Random;
import static sts1solver.mirror.Statics.Kind.*;

public final class StaticLayoutTest {
    private static boolean flag;
    private static int count;
    private static float value;
    private static Color color = new Color();
    private static Color alias = color;
    private static Color absent;
    private static volatile int external;
    private static final boolean constant = true;
    private static int discard;
    private static long wide;
    private static Object ref;

    private static Statics.Spec spec(String name,Statics.Kind kind) throws Exception {
        Field field=StaticLayoutTest.class.getDeclaredField(name);
        field.setAccessible(true);
        return new Statics.Spec(StaticLayoutTest.class,name,field,kind);
    }

    private static int raw(float v) {return Float.floatToRawIntBits(v);}

    private static void check(float[] saved) {
        assert raw(color.r)==raw(saved[0]) && raw(color.g)==raw(saved[1]);
        assert raw(color.b)==raw(saved[2]) && raw(color.a)==raw(saved[3]);
    }

    public static void main(String[] args) throws Throwable {
        World.WindowBackup outer=World.WindowBackup.take(32,56);
        World.WindowBackup inner=World.WindowBackup.take(32,56);
        assert outer!=inner;
        outer.refs[31]=inner;
        outer.undo[7]=outer;
        inner.refs[1]=outer;
        World.WindowBackup.recycle(outer);
        assert inner.refs[1]==outer;
        World.WindowBackup reuse=World.WindowBackup.take(32,56);
        assert reuse==outer && reuse.refs[31]==null && reuse.undo[7]==null;
        World.WindowBackup.recycle(inner);
        World.WindowBackup.recycle(reuse);
        World.WindowBackup different=World.WindowBackup.take(33,56);
        assert different!=reuse && different.refs.length==33;
        World.WindowBackup.recycle(different);
        assert World.WindowBackup.take(33,57).data.length==57;
        Statics.Spec[] slots={spec("flag",VALUE),spec("count",VALUE),spec("value",VALUE),
                spec("color",COLOR),spec("alias",COLOR),spec("absent",COLOR),
                spec("external",VALUE),spec("constant",VALUE),spec("discard",VALUE),
                spec("wide",VALUE),spec("ref",VALUE)};
        slots[8].discardOnReadBack=true;
        Object[] cells=new Object[slots.length];
        for (int i=0;i<slots.length;i++) cells[i]=slots[i].field.get(null);
        StaticLayout access=StaticLayout.forCapture(slots,cells);
        assert access==StaticLayout.cached(slots);
        assert StaticLayout.cached(slots.clone())==null;
        for (int i=6;i<slots.length;i++) assert access.kind[i]==0;
        assert access.forks.length==0;
        Random rng=new Random(71);
        for(int n=0;n<5000;n++) {
            boolean a=flag=rng.nextBoolean();
            int b=count=rng.nextInt();
            float c=value=Float.intBitsToFloat(rng.nextInt());
            float[] first={Float.intBitsToFloat(rng.nextInt()),-0f,1.2f,-3f};
            float[] second={-1f,Float.intBitsToFloat(0x7fc00127),0.25f,Float.POSITIVE_INFINITY};
            float[] original={color.r,color.g,color.b,color.a};
            Object[] src={a,b,c,first,second,null,0,true,0,0L,null};
            Object[] test=src.clone();
            int[] image=access.pack(test);
            access.unpack(test,image);
            assert Arrays.deepEquals(src,test) && raw((Float)test[2])==raw(c);
            flag=!a; count=~b; value=-c;
            int[] live=new int[access.words];
            Object[] refs=new Object[slots.length];
            for(int i=0;i<6;i++) if(access.kind[i]!=0) {
                access.save(i,live,refs);
                access.load(i,image,refs);
                if(i==3) check(first);
                if(i==4) check(second);
            }
            if(access.kind[0]!=0) assert flag==a;
            if(access.kind[1]!=0) assert count==b;
            if(access.kind[2]!=0) assert raw(value)==raw(c);
            assert color==alias && absent==null;
            color.r=n; color.a=0.1f;
            for(int i=5;i>=0;i--) if(access.kind[i]!=0) {
                access.load(i,live,refs);
                if(i==4) check(first);
            }
            check(original);
            assert flag!=a && count==~b && raw(value)==raw(-c);
        }
        System.out.println("StaticLayoutTest OK: 5000 reverse restores, aliases and raw IEEE-754, packed="
                + Arrays.toString(access.kind));
    }
}
