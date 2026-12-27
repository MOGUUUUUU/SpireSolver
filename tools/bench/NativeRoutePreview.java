package sts1solver.ui;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import javax.imageio.ImageIO;

/** Exercise the installed plan through the actual route adapter and panel
 * in the private execution-check process, without a game window or input. */
public final class NativeRoutePreview {
    private NativeRoutePreview() {}

    public static void check() throws Exception { render(false); }

    public static void checkBelt() throws Exception { render(true); }

    private static void render(boolean belt) throws Exception {
        Field state=BattlePanel.class.getDeclaredField("s");
        state.setAccessible(true);
        BattleView.State s=(BattleView.State)state.get(null);
        Method refresh=BattlePanel.class.getDeclaredMethod("refresh",long.class);
        refresh.setAccessible(true);
        String previous=s.side;
        try {
            s.side=belt?"potion":"settings";
            refresh.invoke(null,System.currentTimeMillis());
            BattleView view=new BattleView(s);
            if(!s.won || !s.canCopy || s.turns.size()!=(belt?1:2) || s.turns.get(0).pills.size()!=2 ||
                    !belt && s.turns.get(1).pills.size()!=1 || view.maxScroll!=0 ||
                    !"close".equals(view.at(s.width+BattleView.SIDE-42,28)))
                throw new AssertionError("Incorrect live plan or right-side layout");
            if(belt) {
                RouteRow row=sts1solver.Gameplay.route().get(0);
                if(!s.ready || !row.pills.get(0).startsWith("药水槽 2 · ") || row.count(1)!=3 ||
                        !row.pills.get(1).contains("×3  敌 0/") || s.items.size()<3 ||
                        !s.items.get(1).endsWith("禁用") || !s.items.get(2).endsWith("智能") ||
                        !"slot2".equals(view.at(s.width+BattleView.SIDE-54,165)))
                    throw new AssertionError("Wrong belt, stack or final target HP "+row.pills+" "+s.items);
            }
            if(!ImageIO.write(view.image,"png",new File(belt?"verified-belt.png":"verified-route.png")))
                throw new AssertionError("No PNG encoder");
        } finally {
            s.side=previous;
        }
    }
}
