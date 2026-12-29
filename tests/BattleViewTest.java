package sts1solver.ui;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import sts1solver.Gameplay.Bottle;
import sts1solver.fast.vanilla.GrowthPolicy.Source;
import sts1solver.search.PotionPolicy.Mode;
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
    private static void checkAvatars() throws Exception {
        State s=new State();
        check(s.showAvatar && BattleAvatar.Hero.find("MODDED")==null && BattleAvatar.Hero.find(null)==null,
                "Default on, native characters only");
        check(BattleAvatar.frame(89)==0 && BattleAvatar.frame(90)==1 &&
                BattleAvatar.frame(1799)==19 && BattleAvatar.frame(1800)==0,"Animation loop");
        for(BattleAvatar.Hero hero:BattleAvatar.Hero.values()) {
            check(BattleAvatar.Hero.find(hero.name())==hero,"Live class lookup");
            s.status="搜索中";
            check(hero.clip(s).equals(hero.thinking),"Searching");
            s.status="可执行";
            check(hero.clip(s).equals(hero.thinking),"Ready is not optimal");
            s.status="已最优";
            check(hero.clip(s).equals(hero.victory),"Proven");
            s.status="执行中";
            s.play=true;
            check(hero.clip(s).equals(hero.thinking),"No victory for unverified play");
            s.won=true;
            check(hero.clip(s).equals(hero.victory),"Playing verified winner");
            s.play=s.won=false;
            s.status="求解失败";
            check(hero.clip(s).equals(hero.failed),"Failure");
            s.showAvatar=false;
            check(hero.clip(s)==null,"Hidden");
            s.showAvatar=true;
            s.collapsed=true;
            check(hero.clip(s)==null,"Collapsed");
            s.collapsed=false;
            for(String path:new String[]{hero.failed,hero.thinking,hero.victory}) {
                BufferedImage strip=ImageIO.read(BattleAvatar.class.getResource(path));
                check(strip.getWidth()==1440 && strip.getHeight()==72 && strip.getColorModel().hasAlpha(),path);
            }
        }
        check(BattleAvatar.Hero.DEFECT.failed.endsWith("_question.png") &&
                BattleAvatar.Hero.DEFECT.victory.endsWith("_accept.png") &&
                BattleAvatar.Hero.IRONCLAD.victory.endsWith("_strike.png"),"Revision 3 clips");
    }
    private static void preview(BattleView view,State s,BattleAvatar.Hero hero) throws Exception {
        int x=BattleAvatar.left(s.width), y=BattleAvatar.top(s.height);
        check(x>388 && x+72<s.width-8 && y>s.height-115 && y+72<s.height-20,"Avatar bounds");
        for(int i=x;i<x+72;i++) for(int j=y;j<y+72;j++)
            check("panel".equals(view.at(i,j)),"Avatar is decorative");
        BufferedImage strip=ImageIO.read(BattleAvatar.class.getResource(hero.clip(s)));
        java.awt.Graphics2D g=view.image.createGraphics();
        g.drawImage(strip,x,y,x+72,y+72,0,0,72,72,null);
        g.dispose();
    }
    private static int iconX(BattleView view,int mid,int color) {
        for(int x=550;x<800;x++) for(int y=mid-6;y<=mid+6;y++)
            if((view.image.getRGB(x,y)&0xffffff)==color) return x;
        return -1;
    }
    private static boolean hasRed(BattleView view,int x,int y,int w,int h) {
        return hasColor(view,x,y,w,h,RED);
    }
    private static boolean hasColor(BattleView view,int x,int y,int w,int h,int color) {
        for(int i=x;i<x+w;i++) for(int j=y;j<y+h;j++)
            if((view.image.getRGB(i,j)&0xffffff)==color) return true;
        return false;
    }
    private static void checkFooter() {
        State s=new State();
        s.hasPlan=s.ready=s.refine=s.autoSearch=true;
        s.limit=100;
        for(int w:new int[]{520,560,561,620,700,820,1024}) {
            s.width=w;
            s.collapsed=w==520;
            s.height=s.collapsed?152:354;
            BattleView v=new BattleView(s);
            int mid=s.collapsed?103:s.height-69;
            int last=s.collapsed?w-12:BattleAvatar.left(w);
            int turn=0, battle=0, aux=0, end=0;
            for(int x=0;x<w;x++) {
                if("restart".equals(v.at(x,mid-20))) {
                    check("refine".equals(v.at(x,mid+20)) && x>=128 && turn==0,"Search column");
                    aux++;
                }
                if("turn".equals(v.at(x,mid))) {
                    check(aux>=80 && battle==0 && x<last,"Turn position");
                    turn++;
                    end=x;
                }
                if("battle".equals(v.at(x,mid))) {
                    check(turn>=90 && x>end+6 && x<last,"Battle position");
                    battle++;
                }
            }
            check(turn>=90 && battle>=100,"Both execution labels fit at "+w);
        }
        s.width=560;
        int[] amounts={74,75,89,90,100};
        int[] colors={0x597b96,GOLD,GOLD,RED,RED};
        for(int i=0;i<amounts.length;i++) {
            s.memory=amounts[i];
            BattleView v=new BattleView(s);
            check(hasColor(v,210,335,32,4,colors[i]),"Heap threshold "+amounts[i]);
            check(!hasColor(v,BattleAvatar.left(560),335,72,4,colors[i]),"Heap ends before avatar");
        }
    }
    private static void checkDecorations() {
        State s=new State();
        s.opacity=60;
        s.side="growth";
        s.own("Wish");
        s.summary=RouteMetrics.projected(new sts1solver.fast.TurnPlanner.Estimate(-2,1,1,25,
                sts1solver.fast.VictoryOrder.HP_FIRST),60,"格挡药水");
        BattleView v=new BattleView(s);
        for(int x:new int[]{0,s.width+GAP}) {
            check(v.image.getRGB(x,0)==0,"Top highlight clipped to rounded corners");
            check((v.image.getRGB(x+5,100)>>>24)==153,"Background respects opacity");
        }
        check(hasColor(v,680,22,20,12,GREEN) && !hasColor(v,610,22,20,12,POTION),"Header indicators");
        check(!hasRed(v,96,65,692,36) && hasColor(v,96,65,692,36,0xf0c277),"Healing and gold");
        check(hasColor(v,96,65,692,36,POTION),"Teal summary bottle");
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
        for(String id:new String[]{"hpFirst","goldFirst","hp","slot","hp0","hp-1","slotX","hp9999999999"})
            check(!selector(id),"Unexpected dropdown for "+id);
        check(!selector("hp1") && !selector("growth.FEED") && selector("slot12"),"Only modes use dropdowns");
        checkFit();
        checkFooter();
        checkDecorations();
        checkAvatars();
        // Resolve the game adapter and MTS entry points against the installed libraries.
        for(String name:new String[]{"sts1solver.SolverMod","sts1solver.Gameplay",
                "sts1solver.ui.BattlePanel","sts1solver.ui.BattleInput"}) {
            Class.forName(name,false,BattleViewTest.class.getClassLoader()).getDeclaredMethods();
        }
        State s=new State();
        s.autoSearch=s.won=s.ready=s.hasPlan=s.refine=true;
        s.summary=new RouteMetrics(3,4,1,65,9,"火焰药水");
        s.outcome=s.summary.budget();
        s.status="可执行";
        s.message=RouteMetrics.worldlines(12846,28);
        s.elapsed="已用 0 秒";
        s.memory=846; s.limit=2048;
        s.turns.add(new Turn(new RouteRow("第 1 回合","HP 69 → 67","",true,"",8,5,2,3,0))
            .add("痛击 → 大颚虫",ATTACK,0).add("防御",SKILL,1).add("结束回合",MUTED,2));
        s.turns.add(new Turn(new RouteRow("第 2 回合","HP 67 → 65","",true,"",18,0,2,4,0))
            .add("打击 → 大颚虫  ×2",ATTACK,3).add("防御",SKILL,5).add("结束回合",MUTED,6));
        s.turns.add(new Turn(new RouteRow("第 3 回合","HP 65 → 65","",false,"火焰药水",32,8,0,2,1))
            .add("药水槽 1 · 火焰药水 → 大颚虫",POTION,7).add("打击 → 大颚虫  ×2",ATTACK,8));
        check(s.turns.get(0).columns[3].isEmpty() && s.turns.get(2).columns[3].equals("🧪 1"),"Potions only when used");
        check(s.turns.get(1).columns[2].equals("⚡ 4"),"Show energy payments");
        BattleView view=new BattleView(s);
        check(hasRed(view,128,65,660,36),"Loss in the summary is red");
        check(hasRed(view,620,110,171,23),"Broken shield and lost HP are red");
        check(s.turns.get(0).columns[1].endsWith(" 2") && s.turns.get(2).columns[1].equals("🛡 8"),"Shield values");
        for(int color:new int[]{0xffb76e,GOLD}) {
            int first=iconX(view,132,color);
            check(first>=0 && first==iconX(view,184,color) && first==iconX(view,236,color),"Aligned turn icons");
        }
        check(iconX(view,236,0x60d8b6)>iconX(view,236,GOLD),"Potion follows energy on the same line");
        check((view.image.getRGB(104,130)&0xffffff)==ATTACK,"Active attack border");
        s.current=1;
        BattleView skillView=new BattleView(s);
        boolean skillBorder=false;
        for(int x=104;x<540;x++) if((skillView.image.getRGB(x,118)&0xffffff)==SKILL) skillBorder=true;
        check(skillBorder,"Active skill border");
        s.current=2;
        BattleView ending=new BattleView(s);
        check(hasColor(ending,275,118,165,28,0xaecce1) && hasColor(ending,320,121,76,22,0xffffff),
                "End turn gets a bright outline and white text when next");
        check(hasColor(view,110,122,105,20,0xffffff),"Next attack has white text");
        check(hasColor(view,104,222,30,28,POTION),"Action bottle matches summary");
        s.current=0;
        check(!hasRed(view,20,115,540,35),"No combat stats on the left or inside actions");
        check(!hasRed(view,620,214,171,44),"Unchanged HP is neutral");
        check(view.maxScroll==0,"Three normal turns must fit");
        check("potion".equals(view.at(650,24)),"Header");
        for(int x=0;x<s.width;x++) check(!"relic".equals(view.at(x,25)),"No relic menu");
        check("turn".equals(view.at(450,371)) && "battle".equals(view.at(625,371)),"Execution buttons");
        check("autoSearch".equals(view.at(86,350)) && "autoPlay".equals(view.at(86,393)),"Toggles");
        check("restart".equals(view.at(220,351)),"Restart");
        check("refine".equals(view.at(220,391)),"Continue improving a verified win");
        s.paused=true;
        BattleView paused=new BattleView(s);
        check("search".equals(paused.at(220,351)) && "restart".equals(paused.at(220,391)),"Resume takes priority");
        s.paused=false;
        s.ready=false;
        check(!"refine".equals(new BattleView(s).at(220,391)),"No refinement on a stale board");
        s.ready=true;
        check("size".equals(view.at(812,432)),"Resize");
        check(s.hint().isEmpty(),"Ready status keeps elapsed time inline without a verification hint");
        preview(view,s,BattleAvatar.Hero.IRONCLAD);
        save(view,"battle");
        RouteMetrics origSummary=s.summary;
        s.summary=RouteMetrics.projected(new sts1solver.fast.TurnPlanner.Estimate(4,0,2,20,
                sts1solver.fast.VictoryOrder.HP_FIRST,73,0,5,0,0,
                java.util.Arrays.asList("贪婪之手","狂宴+ ×2","牧师的脸")),69,"");
        s.outcome=s.summary.budget();
        BattleView gainsView=new BattleView(s);
        check(hasColor(gainsView,540,65,260,36,0xf0c277),"Out-of-combat gains show on the right of summary");
        preview(gainsView,s,BattleAvatar.Hero.IRONCLAD);
        save(gainsView,"battle-gains");
        s.summary=origSummary;
        s.outcome=s.summary.budget();
        check(!hasRed(view,420,273,370,35),"Idle status has no turn stats");
        check(hasColor(view,730,275,70,32,0x98a3b5),"Elapsed time aligned right");
        s.play=true; s.elapsed=""; s.details=s.message; s.status="执行中"; s.current=1; s.message="预计获胜     第 2 / 10 步";
        BattleView playing=new BattleView(s);
        check(hasRed(playing,420,273,370,35),"Execution shows current turn's broken shield");
        preview(playing,s,BattleAvatar.Hero.IRONCLAD);
        save(playing,"execution");
        s.current=7;
        BattleView later=new BattleView(s);
        check(!hasRed(later,420,273,370,35) && iconX(later,292,0x60d8b6)>0,"Switch to turn with potion");
        s.width=560; s.height=354; s.scroll=0;
        BattleView scrolled=new BattleView(s);
        check(scrolled.actualScroll==0 && !hasRed(scrolled,320,188,210,35),"Follow execution while scrolled");
        s.width=820; s.height=440; s.current=0; s.play=false; s.status="可执行";
        s.message=RouteMetrics.worldlines(12846,28); s.elapsed="已用 0 秒"; s.details="";
        State failed=new State();
        failed.noWin=failed.hasPlan=true;
        failed.memory=s.memory; failed.limit=s.limit;
        failed.outcome="未找到通过校验的获胜路线";
        failed.status="求解失败";
        failed.message="可调整药水策略或延长搜索时间";
        failed.details="本轮搜索结束    ·    未证明必败";
        BattleView loss=new BattleView(failed);
        check(hasRed(loss,128,65,660,36) && hasRed(loss,22,272,82,25),"No win is red");
        preview(loss,failed,BattleAvatar.Hero.DEFECT);
        save(loss,"no-win");
        State narrow=new State();
        narrow.width=560; narrow.height=354; narrow.search=true;
        narrow.summary=new RouteMetrics(1,0,3,69,27,"火焰药水 ×2、力量药水、测试长名称");
        narrow.status="搜索中";
        narrow.message=RouteMetrics.worldlines(123110,1000);
        narrow.elapsed="已用 12 秒";
        narrow.memory=1600; narrow.limit=2048;
        narrow.outcome=narrow.summary.budget();
        narrow.turns.add(s.turns.get(0));
        BattleView compact=new BattleView(narrow);
        preview(compact,narrow,BattleAvatar.Hero.THE_SILENT);
        save(compact,"battle-narrow");
        check(!hasRed(compact,128,65,410,48),"Zero damage stays neutral");
        check(hasRed(compact,350,124,180,40),"Compact broken shield is red");
        s.hasPotion=true;
        s.bottles.add(new Bottle("火焰药水","Fire Potion",Mode.SMART,9));
        s.bottles.add(new Bottle("格挡药水","Block Potion",Mode.DISABLED,9));
        s.bottles.add(null);
        s.side="potion";
        view=new BattleView(s);
        int left=s.width+GAP;
        check(!selector("slot0") && "potion".equals(view.at(650,24)),"Only per-slot directives");
        check("slot1".equals(view.at(left+40,98)) && "step:hp1:8".equals(view.at(left+180,98))
                && "step:hp1:10".equals(view.at(left+240,98)),"Smart potion buttons");
        check(!view.at(left+240,163).startsWith("step:"),"Disabled potion cannot set estimate");
        preview(view,s,BattleAvatar.Hero.IRONCLAD);
        save(view,"potions");
        s.dropdown="slot1";
        view=new BattleView(s);
        check("pick:slot1:1".equals(view.at(left+42,156)),"Dropdown captures covered controls");
        s.closeMenu();
        s.settling=true;
        view=new BattleView(s);
        check(!"slot1".equals(view.at(left+40,98)) && !"restart".equals(view.at(220,371)),
              "Stopped actions must finish settling before policy changes or a replacement search");
        check(!"autoPlay".equals(view.at(86,393)) && !"turn".equals(view.at(450,371))
              && !"battle".equals(view.at(625,371)) && !"refine".equals(view.at(220,391)),
              "No action or auto-play toggle can bypass an outstanding settlement");
        check("close".equals(view.at(s.width+SIDE-42,28)),"A stopped execution does not lock the sidebar");
        s.side="growth";
        s.own("Wish"); s.own("FaceOfCleric");
        s.enemy("Mugger"); s.enemy("Looter");
        check(s.owns(Source.WISH) && s.owns(Source.CLERIC) && s.owns(Source.THIEVES)
                && Integer.bitCount(s.owned)==3,"Both thieves share one active row");
        view=new BattleView(s);
        check(!view.at(left+112,149).startsWith("step:") && !view.at(left+236,103).startsWith("step:"),
                "No edits while settling");
        s.settling=false;
        view=new BattleView(s);
        check("step:growth.THIEVES:-6".equals(view.at(left+118,103)) &&
                "step:growth.THIEVES:-4".equals(view.at(left+236,103)),"Default thief budget");
        preview(view,s,BattleAvatar.Hero.IRONCLAD);
        save(view,"growth");
        check("step:growth.WISH:1".equals(view.at(left+112,149)) &&
              "step:growth.WISH.plus:4".equals(view.at(left+244,149)),"Owned card has two independent budgets");
        check("step:growth.CLERIC:3".equals(view.at(left+236,195)),"Owned relic has one budget");
        check((view.image.getRGB(left+12,149)&0xffffff)==GREEN,"Highlight before growth");
        s.growth=s.growth.with("growth.WISH",0).with("growth.WISH.plus",99);
        view=new BattleView(s);
        check(!view.at(left+112,149).startsWith("step:") && !view.at(left+244,149).startsWith("step:"),
                "HP bounds disable only the outward direction");
        check("step:growth.WISH:1".equals(view.at(left+164,149)) &&
                "step:growth.WISH.plus:98".equals(view.at(left+194,149)),"Both bounds reversible");
        s.owned=0;
        s.enemy("WrithingMass");
        view=new BattleView(s);
        check(s.owns(Source.MASS) && "step:growth.MASS:-4".equals(view.at(left+236,103)),
                "Active curse budget first");
        check("step:growth.THIEVES:-6".equals(view.at(left+118,149)),"Inactive thief budget");
        s.growth=s.growth.with("growth.MASS",-99).with("growth.THIEVES",0);
        view=new BattleView(s);
        check(!view.at(left+118,103).startsWith("step:") && !view.at(left+236,149).startsWith("step:"),
                "Negative budgets respect bounds");
        s.sideScroll=view.maxSide;
        view=new BattleView(s);
        check("step:growth.CLERIC:3".equals(view.at(left+236,333)),"All growth sources reachable");
        s.sideScroll=0;
        s.side="settings"; s.seconds=10; s.pace=AutoPace.IMMEDIATE;
        view=new BattleView(s);
        preview(view,s,BattleAvatar.Hero.WATCHER);
        save(view,"settings");
        check("repository".equals(view.at(left+136,321)),"Centered star opens GitHub");
        check(view.at(left+136,354).isEmpty(),"No repository URL row below star");
        s.hover="repository";
        BattleView starHover=new BattleView(s);
        preview(starHover,s,BattleAvatar.Hero.WATCHER);
        save(starHover,"settings-star-hover");
        check(hasColor(starHover,left+20,304,230,34,0xffe484) || hasColor(starHover,left+20,304,230,34,0xffe599),
                "Hovering the star lights it up in warm gold");
        s.hover="";
        check("mode".equals(view.at(left+188,77)) && !"mode".equals(view.at(left+130,29)),"Search mode selector");
        s.dropdown="mode";
        BattleView modes=new BattleView(s);
        for(int i=0;i<3;i++) check(("pick:mode:"+i).equals(modes.at(left+188,114+i*28)),
                "Mode selection "+i);
        s.closeMenu();
        s.dropdown="seconds";
        BattleView menu=new BattleView(s,view.image);
        check(menu.image==view.image,"Refresh reuses the full panel bitmap");
        check("pick:seconds:0".equals(menu.at(left+188,161)) &&
                "pick:seconds:600".equals(menu.at(left+188,359)),"Time dropdown bounds");
        check(s.seconds==10,"Opening the menu leaves the value unchanged");
        preview(menu,s,BattleAvatar.Hero.WATCHER);
        save(menu,"dropdown");
        s.closeMenu();
        check("立即".equals(BattleView.choiceLabel("pace",AutoPace.IMMEDIATE))
                && "0 ms".equals(BattleView.choiceLabel("pace",0)),"Distinct immediate profile");
        for(String kind:new String[]{"potion","growth","settings"}) {
            s.side=kind;
            for(int width:new int[]{560,820}) {
                s.width=width;
                s.height=width==560?354:440;
                view=new BattleView(s);
                check(view.image.getWidth()==width+SIDE,"Side width");
                check(view.at(width+6,30).isEmpty(),"The gutter must not capture clicks");
                check("close".equals(view.at(width+SIDE-42,28)),"Close is always on the right");
                check("turn".equals(view.at(width==560?290:450,s.height-69)),"Sidebar leaves combat actions accessible");
                if(kind.equals("settings")) {
                    String[] controls={"mode","seconds","pace","avatar","export"};
                    for(int i=0;i<controls.length;i++) {
                        int y=77+i*48;
                        check(controls[i].equals(view.at(width+SIDE-60,y)),"Settings control "+controls[i]);
                    }
                    check("repository".equals(view.at(width+SIDE-60,322)),"Open GitHub from settings");
                    check(view.at(width+SIDE-60,352).isEmpty(),"Compact settings leave the game clickable");
                    for(String choice:new String[]{"pace","seconds"}) {
                        s.dropdown=choice;
                        BattleView opened=new BattleView(s);
                        check("close".equals(opened.at(width+SIDE-42,28)),"Dropdown never covers close");
                        check(!"repository".equals(opened.at(width+SIDE-60,322)),"Menu hides the external link");
                        check(!"avatar".equals(opened.at(width+SIDE-32,221)),"Menu covers avatar toggle");
                        if(choice.equals("pace")) {
                            check(("pick:pace:"+AutoPace.IMMEDIATE).equals(opened.at(width+SIDE-60,210))
                                    && "pick:pace:0".equals(opened.at(width+SIDE-60,236)),"Immediate and zero hits");
                        }
                        s.closeMenu();
                    }
                }
            }
        }
        s.width=560; s.height=354; s.side="";
        s.turns.get(2).add("测试超长名称及目标 → 目标名称超过可用区域",SKILL,8);
        s.current=8; s.scroll=-1;
        view=new BattleView(s);
        check(view.actualScroll>0 && view.maxScroll>0,"Narrow wrapping and current action follow");
        check(hasColor(view,380,130,150,24,GOLD) && hasColor(view,28,130,70,24,0x7ac0eb),
                "Wrapped turn keeps its title and statistics in view");
        check("battle".equals(view.at(405,285)),"Small panel hit map");
        preview(view,s,BattleAvatar.Hero.THE_SILENT);
        save(view,"battle-wrapped");
        s.play=true; s.ready=false; s.autoSearch=false; s.collapsed=true;
        s.height=152; s.width=520; s.status="执行中";
        view=new BattleView(s);
        check("halt".equals(view.at(380,103)) && !"autoPlay".equals(view.at(92,125)),"Stop, auto-search prerequisite");
        check("fold".equals(view.at(466,27)),"Expand");
        save(view,"battle-collapsed");
        s.collapsed=false; s.width=820; s.height=440; s.play=false; s.search=true;
        view=new BattleView(s);
        check("stop".equals(view.at(220,371)) && !"battle".equals(view.at(625,371)),"Search locks execution");
        System.out.println("BattleViewTest OK");
    }
}
