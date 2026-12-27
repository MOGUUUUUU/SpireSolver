package sts1solver.mirror;

import com.badlogic.gdx.math.CatmullRomSpline;
import com.badlogic.gdx.math.Vector;
import com.badlogic.gdx.math.Vector2;
import com.evacipated.cardcrawl.modthespire.lib.SpireInstrumentPatch;
import com.evacipated.cardcrawl.modthespire.lib.SpirePatch;
import com.megacrit.cardcrawl.cards.Soul;
import com.megacrit.cardcrawl.unlock.UnlockTracker;
import javassist.CannotCompileException;
import javassist.expr.ExprEditor;
import javassist.expr.MethodCall;

/** No mutation of live or cloned spline fields. All trail init and RNG still run. */
public final class TrailGrid {
    private TrailGrid() {}
    // Both patches pass through untouched outside the private window.
    private static final boolean DISABLED=Boolean.getBoolean("sts1solver.nativeTrails");
    private static final class Entry {
        final float t,a,b,c,d;
        final int i;
        Entry(int n, int sample) {
            t=sample/19f;
            int spans=n-3;
            i=1+Math.min(spans-1,(int)(t*spans));
            // Recover the four weights from the actual library. It evaluates
            // the central point first, then left, right, next right.
            Vector2[] p=new Vector2[n];
            for(int k=0;k<n;k++)p[k]=new Vector2();
            CatmullRomSpline<Vector2> s=new CatmullRomSpline<Vector2>(p,false);
            Vector2 out=new Vector2();
            p[i].x=1; p[i-1].y=1;
            s.valueAt(out,t);
            a=out.x; b=out.y;
            p[i].x=0; p[i-1].y=0; p[i+1].x=1; p[i+2].y=1;
            s.valueAt(out,t);
            c=out.x; d=out.y;
        }
    }
    private static final class Table {
        static final Entry[][] values=new Entry[11][20];
        static {
            for(int n=4;n<=10;n++) for(int k=0;k<20;k++) values[n][k]=new Entry(n,k);
        }
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    public static Vector point(CatmullRomSpline s, Vector dst, float t) {
        if (!DISABLED && TrailWindow.active() && !s.continuous && s.getClass()==CatmullRomSpline.class &&
                dst.getClass()==Vector2.class && s.controlPoints.getClass()==Vector2[].class) {
            Vector2[] p=(Vector2[])s.controlPoints;
            int n=p.length;
            int j=(int)(t*19f+.5f);
            if(n>=4 && n<=10 && s.spanCount==n-3 && j>=0 && j<20) {
                Entry e=Table.values[n][j];
                if(t==e.t) {
                    int i=e.i;
                    Vector2 a=p[i],b=p[i-1],c=p[i+1],d=p[i+2];
                    return ((Vector2)dst).set(a.x*e.a+b.x*e.b+c.x*e.c+d.x*e.d,
                            a.y*e.a+b.y*e.b+c.y*e.c+d.y*e.d);
                }
            }
        }
        return s.valueAt(dst,t);
    }

    public static boolean mute(String message) {
        return !DISABLED && TrailWindow.active() && message!=null && message.startsWith("Already seen: ");
    }

    @SpirePatch(clz=Soul.class,method="updateMovement")
    public static final class Sample {
        @SpireInstrumentPatch public static ExprEditor instrument() {
            return new ExprEditor(){
                @Override public void edit(MethodCall call)throws CannotCompileException {
                    if ("com.badlogic.gdx.math.CatmullRomSpline".equals(call.getClassName()) &&
                            "valueAt".equals(call.getMethodName()) &&
                            "(Lcom/badlogic/gdx/math/Vector;F)Lcom/badlogic/gdx/math/Vector;".equals(call.getSignature())) {
                        call.replace("{ $_=sts1solver.mirror.TrailGrid.point($0,$1,$2); }");
                    }
                }
            };
        }
    }

    @SpirePatch(clz=UnlockTracker.class,method="markCardAsSeen",paramtypez={String.class})
    public static final class Seen {
        @SpireInstrumentPatch public static ExprEditor instrument() {
            return new ExprEditor(){
                @Override public void edit(MethodCall call)throws CannotCompileException {
                    if ("org.apache.logging.log4j.Logger".equals(call.getClassName()) &&
                            "info".equals(call.getMethodName()) && "(Ljava/lang/String;)V".equals(call.getSignature())) {
                        call.replace("{ if(!sts1solver.mirror.TrailGrid.mute($1)) $proceed($$); }");
                    }
                }
            };
        }
    }
}
