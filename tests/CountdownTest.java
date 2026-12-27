package sts1solver.drive;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.headless.mock.graphics.MockGraphics;
import com.megacrit.cardcrawl.actions.AbstractGameAction;
import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.actions.utility.WaitAction;
import java.lang.reflect.Field;
import java.util.Random;

/** Compare the ending float bits, completion and manager state with each native tick. */
public final class CountdownTest {
    public static void main(String[] args) throws Exception {
        Gdx.graphics=new MockGraphics(){
            @Override public float getDeltaTime(){return Driver.frameDelta();}
        };
        Driver.setSimDelta(0.05f);
        FramePlan.setEnabledForTest(Boolean.TRUE);
        GameActionManager gam=new GameActionManager();
        gam.phase=GameActionManager.Phase.EXECUTING_ACTIONS;
        Field timer=AbstractGameAction.class.getDeclaredField("duration");
        timer.setAccessible(true);
        Random random=new Random(173110321L);
        int merged=0,completed=0;
        for(int i=0;i<120000;i++){
            float d=i%3==0?random.nextFloat()*3f:(i%37)*0.05f;
            if(i%3==1)d=Math.nextAfter(d,random.nextBoolean()?Double.NEGATIVE_INFINITY:Double.POSITIVE_INFINITY);
            int limit=1+random.nextInt(4);
            WaitAction compressed=new WaitAction(d),plain=new WaitAction(d);
            timer.setFloat(compressed,d);
            timer.setFloat(plain,d);
            gam.currentAction=compressed;
            int n=FramePlan.countdown(gam,limit);
            if(n<1 || n>limit || gam.currentAction!=compressed || FramePlan.planned())
                throw new AssertionError("manager");
            if(n>1)merged++;
            gam.currentAction=plain;
            for(int f=0;f<n;f++){
                if(plain.isDone)throw new AssertionError("crossed completion");
                gam.update();
            }
            if(plain.isDone)completed++;
            if(compressed.isDone!=plain.isDone || Float.floatToRawIntBits(timer.getFloat(compressed))!=
                    Float.floatToRawIntBits(timer.getFloat(plain)))throw new AssertionError("duration "+d+" "+n);
        }
        if(merged==0 || completed==0)throw new AssertionError("coverage");
        FramePlan.setEnabledForTest(Boolean.FALSE);
        if(FramePlan.quietTail(new WaitAction(0.5f)))throw new AssertionError("disabled");
        System.out.println("CountdownTest OK: 120000 cases, "+merged+" merged, "+completed+" completions");
    }
}
