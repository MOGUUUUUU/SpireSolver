package sts1solver.ui;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import javax.imageio.ImageIO;
import sts1solver.Gameplay;
import sts1solver.search.Limits;
import sts1solver.search.PotionPolicy;
import sts1solver.search.PotionPolicy.Mode;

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
            if(!s.won || !Gameplay.canCopyPlan() || s.turns.size()!=(belt?1:2) || s.turns.get(0).pills.size()!=(belt?4:2) ||
                    !s.outcome.contains((belt?1:2)+" 回合") || !s.outcome.contains("HP 变化") || s.outcome.contains("用药")!=belt ||
                    !s.speed.endsWith("节点/秒") || !s.turns.get(0).columns[0].matches("⚔ \\d+") ||
                    !s.turns.get(0).columns[2].matches("⚡ \\d+") ||
                    !belt && s.turns.get(1).pills.size()!=1  ||
                    !"close".equals(view.at(s.width+BattleView.SIDE-42,28)))
                throw new AssertionError("Incorrect live plan or right-side layout");
            if(belt) {
                RouteRow row=sts1solver.Gameplay.route().get(0);
                if(!s.ready || !row.pills.get(0).startsWith("药水槽 2 · ") || row.count(1)!=3 ||
                        !row.pills.get(1).contains("×3  敌 0/") || s.bottles.size()<2 ||
                        !row.potionNames.equals(s.bottles.get(1).name) || !s.outcome.contains(row.potionNames) ||
                        !s.turns.get(0).columns[3].equals("🧪 1") || row.damaged ||
                        s.bottles.get(0).mode!=Mode.DISABLED || s.bottles.get(1).mode!=Mode.SMART ||
                        !"slot2".equals(view.at(s.width+BattleView.GAP+56,209)) ||
                        !"hp2".equals(view.at(s.width+BattleView.SIDE-54,209)))
                    throw new AssertionError("Wrong belt, stack or final target HP "+row.pills+" "+s.bottles);
            }
            if(!ImageIO.write(view.image,"png",new File(belt?"verified-belt.png":"verified-route.png")))
                throw new AssertionError("No PNG encoder");
            if(belt) verifySelection(s,refresh);
        } finally {
            s.side=previous;
        }
    }

    // The second Strength Potion in this fixture avoids 11 damage.
    // Exercise real hit regions, persistence and stale-route invalidation.
    private static void verifySelection(BattleView.State s,Method refresh) throws Exception {
        Method click=BattlePanel.class.getDeclaredMethod("activate",String.class);
        click.setAccessible(true);
        String id=s.bottles.get(1).id;
        int original=s.bottles.get(1).hp;
        if(Gameplay.selectPotion(2,"replaced",true,0) || !Gameplay.canExecute())
            throw new AssertionError("Stale menu changed a replacement bottle");
        for(int hp:new int[]{11,original}) {
            BattleView view=new BattleView(s);
            click.invoke(null,view.at(s.width+BattleView.SIDE-54,209));
            if(!s.dropdown.equals("hp2") || !Gameplay.canExecute())
                throw new AssertionError("Opening the dropdown changed the plan");
            view=new BattleView(s);
            int x=s.width+BattleView.GAP;
            String wanted="pick:hp2:"+hp, found="";
            for(int y=0;y<s.height && found.isEmpty();y+=8) {
                for(int i=12;i<260;i+=16) if(wanted.equals(view.at(x+i,y))) {
                    found=view.at(x+i,y);
                    break;
                }
            }
            click.invoke(null,found);
            Limits.resetCache();
            if(found.isEmpty() || !s.dropdown.isEmpty() || Gameplay.canExecute() ||
                    Gameplay.currentPlan()!=null || !Gameplay.route().isEmpty() ||
                    PotionPolicy.expectedHp(1,id)!=hp)
                throw new AssertionError("Selecting "+hp+" did not replace the obsolete policy");
            Gameplay.startQuickSolve(false);
            for(int i=0;i<200 && Gameplay.searching();i++) Gameplay.advanceQuickForTest(40);
            refresh.invoke(null,System.currentTimeMillis());
            if(!s.ready || !s.won || !s.notice.isEmpty() || s.bottles.get(1).hp!=hp || Gameplay.currentPlan().potionsUsed!=(hp==11?0:1))
                throw new AssertionError("Wrong plan under the selected expectation "+hp);
        }
    }
}
