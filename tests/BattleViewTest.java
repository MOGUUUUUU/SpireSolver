package sts1solver.ui;

import javax.imageio.ImageIO;
import java.io.File;
import static sts1solver.ui.BattleView.*;

/** Render the same UI the game uploads and verify the input map, without launching Steam. */
public class BattleViewTest {
    private static void check(boolean value,String reason) {
        if(!value) throw new AssertionError(reason);
    }
    private static void save(BattleView view,String name) throws Exception {
        new File("dist").mkdirs();
        ImageIO.write(view.image,"png",new File("dist/"+name+".png"));
    }
    private static void checkFit() {
        BattleBounds b=new BattleBounds();
        b.preferredX=1000;
        b.preferredWidth=820;
        b.fit(1920,1080,false,true);
        check(b.x==1920-SIDE-820-8 && b.preferredX==1000,"Shift left only by the missing room");
        b.beginDrag();
        b.drag("drag",0,25,true);
        b.fit(1920,1080,false,false);
        check(b.x==1000 && b.y==49,"Vertical drag does not persist a temporary shift");
        b.fit(1920,1080,false,true);
        int previous=b.x;
        b.beginDrag();
        b.drag("right",-90,0,true);
        b.fit(1920,1080,false,true);
        check(b.x==previous && b.width==730,"Resizing keeps the left edge in place");
        b.fit(1920,1080,false,false);
        check(b.x==1000 && b.width==730,"Closing restores the preferred position after resize");
        b.fit(1920,1080,false,true);
        previous=b.x;
        b.beginDrag();
        b.drag("drag",-25,-20,true);
        b.fit(1920,1080,false,false);
        check(b.x==previous-25 && b.y==29,"Explicit horizontal drag persists");
        int[][] screens={{640,360},{800,600},{1024,768},{1280,720},{1920,1080},{3840,2160}};
        for(int[] size:screens) for(float uiScale:new float[]{.65f,1,1.5f,2}) {
            float scale=BattleBounds.scale(size[0],size[1],uiScale);
            int w=(int)(size[0]/scale), h=(int)(size[1]/scale);
            for(int px:new int[]{-200,24,500,5000}) for(int pw:new int[]{0,560,820,5000}) {
                b.preferredX=px; b.preferredWidth=pw;
                b.fit(w,h,false,false);
                int closedX=b.x, closedWidth=b.width;
                b.fit(w,h,false,true);
                check(b.x>=8 && b.x+b.width+SIDE<=w-8 && b.width>=560,"Sidebar fits even on narrow screens");
                check(b.y>=8 && b.y+b.height<=h-8,"Vertical fit");
                check(b.x<=closedX && b.width<=closedWidth,"Opening only shifts left or narrows");
                b.fit(w,h,false,false);
                check(b.x==closedX && b.width==closedWidth && b.preferredWidth==pw && b.preferredX==px,
                        "Closing restores the unmodified rectangle");
            }
        }
    }
    public static void main(String[] args) throws Exception {
        checkFit();
        // Resolve the game adapter and MTS entry points against the installed libraries.
        for(String name:new String[]{"sts1solver.SolverMod","sts1solver.Gameplay",
                "sts1solver.ui.BattlePanel","sts1solver.ui.BattleInput"}) {
            Class.forName(name,false,BattleViewTest.class.getClassLoader()).getDeclaredMethods();
        }
        State s=new State();
        s.autoSearch=s.won=s.ready=s.hasPlan=s.refine=s.canCopy=true;
        s.outcome="药水  0 瓶      预计剩余  65 HP      预计战损  4 HP";
        s.status="当前最佳";
        s.message="预计获胜     第 1 / 9 步";
        s.details="12846 个候选 · 已回放    ·    28 ms    ·    未证明全局最优";
        s.memory=846; s.limit=2048;
        s.turns.add(new Turn("第 1 回合","HP 69 → 67   能量 0   格挡 5")
            .add("痛击 → 大颚虫",ATTACK,0).add("防御",SKILL,1).add("结束回合",MUTED,2));
        s.turns.add(new Turn("第 2 回合","HP 67 → 65   能量 0   格挡 5")
            .add("打击 → 大颚虫  ×2",ATTACK,3).add("防御",SKILL,5).add("结束回合",MUTED,6));
        s.turns.add(new Turn("第 3 回合","HP 65 → 65   能量 1")
            .add("打击 → 大颚虫  ×2",ATTACK,7));
        BattleView view=new BattleView(s);
        check(view.maxScroll==0,"Three normal turns must fit");
        check("potion".equals(view.at(512,24)),"Header");
        check("turn".equals(view.at(160,393)) && "battle".equals(view.at(285,393)),"Execution buttons");
        check("autoSearch".equals(view.at(86,350)) && "autoPlay".equals(view.at(86,393)),"Toggles");
        check("restart".equals(view.at(145,345)),"Restart");
        check("refine".equals(view.at(285,345)),"Continue improving a verified win");
        s.paused=true;
        BattleView paused=new BattleView(s);
        check("search".equals(paused.at(145,345)) && "restart".equals(paused.at(285,345)),"Resume takes priority");
        s.paused=false;
        s.ready=false;
        check(!"refine".equals(new BattleView(s).at(285,345)),"No refinement on a stale board");
        s.ready=true;
        check("size".equals(view.at(812,432)),"Resize");
        save(view,"battle");
        s.items.add("全部药水: 允许"); s.items.add("槽1 火焰药水: 智能"); s.items.add("槽2 空");
        s.side="potion";
        view=new BattleView(s);
        check("slot0".equals(view.at(s.width+GAP+34,80)) && "potion".equals(view.at(512,24)),"Right sidebar offset");
        save(view,"potions");
        s.settling=true;
        view=new BattleView(s);
        check(!"slot0".equals(view.at(s.width+GAP+34,80)) && !"restart".equals(view.at(145,345)),
              "Stopped actions must finish settling before policy changes or a replacement search");
        check(!"autoPlay".equals(view.at(86,393)) && !"turn".equals(view.at(160,393))
              && !"battle".equals(view.at(285,393)) && !"refine".equals(view.at(285,345)),
              "No action or auto-play toggle can bypass an outstanding settlement");
        check("close".equals(view.at(s.width+SIDE-42,28)),"A stopped execution does not lock the sidebar");
        s.settling=false;
        s.side="settings"; s.seconds="10s"; s.pace="450 ms";
        view=new BattleView(s);
        save(view,"settings");
        s.search=true;
        check(!"copy".equals(new BattleView(s).at(s.width+SIDE-60,282)),"Preview cannot be copied");
        s.search=false;
        s.canCopy=false;
        s.paused=true;
        check(!"copy".equals(new BattleView(s).at(s.width+SIDE-60,282)),"Paused with no result");
        s.canCopy=true;
        s.paused=false;
        for(String kind:new String[]{"potion","growth","relic","settings"}) {
            s.side=kind;
            for(int width:new int[]{560,820}) {
                s.width=width;
                s.height=width==560?354:440;
                view=new BattleView(s);
                check(view.image.getWidth()==width+SIDE,"Side width");
                check(view.at(width+6,30).isEmpty(),"The gutter must not capture clicks");
                check("close".equals(view.at(width+SIDE-42,28)),"Close is always on the right");
                check("turn".equals(view.at(162,s.height-46)),"Sidebar leaves combat actions accessible");
                if(kind.equals("settings")) {
                    String[] controls={"seconds","pace","opacity","reset","copy","guide"};
                    for(int i=0;i<controls.length;i++) {
                        int y=82+i*(width==560?42:50);
                        check(controls[i].equals(view.at(width+SIDE-60,y)),"Settings control "+controls[i]);
                    }
                }
            }
        }
        s.width=560; s.height=354; s.side="";
        s.turns.get(2).add("测试超长名称及目标 → 目标名称超过可用区域",SKILL,8);
        s.current=8; s.scroll=-1;
        view=new BattleView(s);
        check(view.actualScroll>0 && view.maxScroll>0,"Narrow wrapping and current action follow");
        check("battle".equals(view.at(285,310)),"Small panel hit map");
        s.play=true; s.ready=false; s.autoSearch=false; s.collapsed=true;
        s.height=152; s.width=520;
        view=new BattleView(s);
        check("halt".equals(view.at(175,125)) && !"autoPlay".equals(view.at(92,125)),"Stop, auto-search prerequisite");
        check("fold".equals(view.at(466,27)),"Expand");
        s.collapsed=false; s.width=820; s.height=440; s.play=false; s.search=true;
        view=new BattleView(s);
        check("stop".equals(view.at(158,350)) && !"battle".equals(view.at(285,393)),"Search locks execution");
        System.out.println("BattleViewTest OK");
    }
}
