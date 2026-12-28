package sts1solver.modsupport;

import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import sts1solver.DungeonReset;
import sts1solver.Gameplay;
import sts1solver.search.QuickSession;
import sts1solver.search.Solver;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;

public final class RestartCompatibilityTest {
    public static void main(String[] args) throws Exception {
        File other=File.createTempFile("quickRestart2", ".jar");
        try {
            Files.write(other.toPath(),new byte[]{1,2,3});
            if(CombatMods.reviewedRestart(other)) throw new AssertionError("Unreviewed jar accepted");
        } finally {
            Files.deleteIfExists(other.toPath());
        }
        // A search stopped by the normal button can still publish on the next tick.
        // A dungeon reset must instead detach it immediately, even with autoplay armed.
        for(String name:new String[]{"quick","deep"}) {
            // Avoid installPlanForTest, which formats the route using live dungeon state.
            Field plan=Gameplay.class.getDeclaredField("plan");
            plan.setAccessible(true);
            plan.set(null,Solver.resultWithLossForTest(1));
            Gameplay.autopilotOnForTest();
            Field job=Gameplay.class.getDeclaredField(name);
            job.setAccessible(true);
            job.set(null,new QuickSession(null,100,false));
            if(!Gameplay.searching() || !Gameplay.executing()) throw new AssertionError("Invalid setup");
            DungeonReset.beforeReset();
            if(Gameplay.currentPlan()!=null || Gameplay.searching() || Gameplay.executing()
                    || Gameplay.stepTarget()!=-1 || Gameplay.awaitingSettlement())
                throw new AssertionError("Stale state after "+name+" reset");
        }

        // Optional integration check with the actual workshop artifact, without launching Steam.
        if(args.length>0) {
            Method init=basemod.BaseMod.class.getDeclaredMethod("initializeSubscriptions");
            init.setAccessible(true);
            init.invoke(null);
            ModInfo restart=ModInfo.ReadModInfo(new File(args[0]));
            Loader.MODINFOS=new ModInfo[]{restart};
            if(!"quickRestart2".equals(restart.ID) || CombatMods.unsupportedMod()!=null)
                throw new AssertionError("Reviewed workshop jar rejected");
            restart.jarURL=new File("tests/RestartCompatibilityTest.java").toURI().toURL();
            if(!"quickRestart2".equals(CombatMods.unsupportedMod()))
                throw new AssertionError("Unreviewed replacement accepted");
        }
        System.out.println("RestartCompatibilityTest OK");
    }
}
