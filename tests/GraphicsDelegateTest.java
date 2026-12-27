package sts1solver.drive;

import com.badlogic.gdx.Graphics;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;

/** Exercise every method in the locally installed graphics interface. */
public final class GraphicsDelegateTest {
    private static Method observed;
    private static Object[] forwarded;
    private static Object sample(Class<?> type, int index) {
        if(type==int.class) return 700+index;
        if(type==long.class) return 19L;
        if(type==boolean.class) return true;
        if(type==float.class) return 0.25f;
        if(type==String.class) return "graphics";
        return null;
    }
    public static void main(String[] args) throws Exception {
        if(!SandboxGraphics.compatible()) throw new AssertionError("Unsupported interface");
        Graphics real=(Graphics)Proxy.newProxyInstance(Graphics.class.getClassLoader(),
                new Class<?>[]{Graphics.class},(proxy,m,a)->{
                    observed=m;
                    forwarded=a;
                    return sample(m.getReturnType(),0);
                });
        Graphics adapter=new SandboxGraphics(real);
        int methods=0;
        for(Method method:Graphics.class.getMethods()) {
            observed=null;
            Class<?>[] types=method.getParameterTypes();
            Object[] argv=types.length==0?null:new Object[types.length];
            for(int i=0;i<types.length;i++) argv[i]=sample(types[i],i);
            Object result=method.invoke(adapter,argv);
            if(method.getName().equals("getDeltaTime")) {
                if(observed!=null || !Float.valueOf(Driver.frameDelta()).equals(result))
                    throw new AssertionError("Sandbox delta");
            } else if(!method.equals(observed) || !Arrays.equals(argv,forwarded) ||
                    !java.util.Objects.equals(sample(method.getReturnType(),0),result)) {
                throw new AssertionError("Forwarding "+method);
            }
            methods++;
        }
        System.out.println("GraphicsDelegateTest OK: "+methods+" methods");
    }
}
