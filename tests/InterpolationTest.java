package sts1solver.mirror;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.CatmullRomSpline;
import com.badlogic.gdx.utils.Array;
import java.util.Random;

public final class InterpolationTest {
    private static float random(Random r,int k) {
        switch(k) {
            case 0: return (r.nextFloat()-.5f)*16384;
            case 1: return Float.intBitsToFloat((r.nextInt()&0x807fffff)|((r.nextInt(252)+1)<<23));
            case 2: return r.nextBoolean()?0f:-0f;
            default:return Float.intBitsToFloat(r.nextInt()&0x807fffff);
        }
    }
    public static void main(String[] args) throws Exception {
        java.lang.reflect.Field f=TrailWindow.class.getDeclaredField("free");
        f.setAccessible(true);
        f.set(null,new Array<Object>());
        java.lang.reflect.Field owner=TrailWindow.class.getDeclaredField("owner");
        owner.setAccessible(true);
        owner.set(null,Thread.currentThread());
        assert TrailGrid.mute("Already seen: Defend_R");
        assert !TrailGrid.mute("Something else");
        Cloner.disableCloneOpt=true;
        assert !TrailGrid.mute("Already seen: Defend_R");
        Cloner.disableCloneOpt=false;
        Random r=new Random(50719);
        int cases=0;
        for(int n=4;n<=10;n++){
            Vector2[] p=new Vector2[n];
            for(int k=0;k<n;k++)p[k]=new Vector2();
            CatmullRomSpline<Vector2> s=new CatmullRomSpline<Vector2>(p,false);
            Vector2 a=new Vector2(),b=new Vector2();
            for(int q=0;q<20000;q++){
                for(int i=0;i<n;i++)p[i].set(random(r,q%4),random(r,q%4));
                for(int j=0;j<=20;j++) {
                    float t=j<20?j/19f:r.nextFloat();
                    s.valueAt(a,t);
                    TrailGrid.point(s,b,t);
                    cases++;
                    if(Float.floatToRawIntBits(a.x)!=Float.floatToRawIntBits(b.x)||Float.floatToRawIntBits(a.y)!=Float.floatToRawIntBits(b.y)) {
                        throw new AssertionError(n+" "+j+" "+a+" "+b+" "+java.util.Arrays.toString(p));
                    }
                }
            }
        }
        f.set(null,null);
        owner.set(null,null);
        assert !TrailGrid.mute("Already seen: Defend_R");
        System.out.println("Raw float comparison passed "+cases+" pairs");
    }
}
