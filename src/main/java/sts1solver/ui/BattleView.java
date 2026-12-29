package sts1solver.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import sts1solver.Gameplay.Bottle;
import sts1solver.search.PotionPolicy;
import sts1solver.fast.vanilla.GrowthPolicy;
import sts1solver.fast.vanilla.GrowthPolicy.Source;

/**
 * Game-independent renderer. Positions and hit regions are both in top-left pixels.
 * Geometry and palette adapted from rank-Yu/sts2-solver, SolverUiTokens and SolverActionBar.
 * See THIRD-PARTY-NOTICES.md for the MIT notices.
 */
final class BattleView {
    static final int BG=0x101216, SURFACE=0x191c22, RAISED=0x23272f, HOVER=0x2b3039,
        BORDER=0x3a404a, LINE=0x2a2f38, BLUE=0x5c9fc7, WHITE=0xeef1f6, SOFT=0xb8c0cc,
        MUTED=0x858f9f, GOLD=0xd6a34c, RED=0xe26666, GREEN=0x69b77d,
        ATTACK=0xd96363, SKILL=0x5b91d1, POWER=0xd7a84f, POTION=0x55b9a5, CHOICE=0xff8533;
    static final int GAP=12, SIDE=272+GAP;
    static final String REPOSITORY="github.com/MOGUUUUUU/SpireSolver";
    private static final Source[] SOURCES=Source.values();
    static class State {
        GrowthPolicy growth=GrowthPolicy.DEFAULT;
        int owned;
        void own(String id) {
            for(Source source:SOURCES) if(source.id.equals(id)) owned|=1<<source.ordinal();
        }
        boolean owns(Source source) { return (owned & (1<<source.ordinal()))!=0; }
        int width=820, height=440, scroll, sideScroll, current, memory, limit, opacity=96;
        boolean collapsed, search, play, settling, ready, autoSearch, autoPlay, won, paused, refine, hasPlan, guide;
        String side="", hover="", outcome="", status="", message="", details="", notice="", speed="";
        String export="导出日志", dropdown="", menuBottle="";
        boolean linkFailed;
        String engine="自动";
        int mode;
        int seconds, pace, menuScroll=-1;
        boolean potionsAllowed=true;
        boolean noWin;
        RouteMetrics summary;
        List<Bottle> bottles = new ArrayList<>();
        List<Turn> turns = new ArrayList<>();
        boolean goldFirst;
        void closeMenu() { dropdown=menuBottle=""; menuScroll=-1; }
    }
    private static final String BROKEN_SHIELD="\uE000";
    static final class Turn {
        final String title;
        final String[] columns;
        final List<Pill> pills = new ArrayList<>();
        Turn(RouteRow row) {
            title=row.label;
            columns=new String[]{
                row.damageDealt<0?"":"⚔ "+row.damageDealt,
                row.damageDealt<0?"":row.damageThrough>0?BROKEN_SHIELD+" "+row.damageThrough:"🛡 "+row.damagePrevented,
                row.energySpent<0?"":"⚡ "+row.energySpent,
                row.potionsUsed==0?"":"🧪 "+row.potionsUsed
            };
        }
        Turn add(String text,int color,int step) {
            pills.add(new Pill(text,color,step));
            return this;
        }
    }
    private static final class Pill {
        final String text;
        final int color, step;
        int x,y,w;
        Pill(String text,int color,int step) {
            this.text=text;
            this.color=color;
            this.step=step;
        }
    }
    private static final class Area extends Rectangle {
        final String name;
        Area(String name,int x,int y,int w,int h) { super(x,y,w,h); this.name=name; }
    }
    private final List<Area> areas=new ArrayList<>();
    private final State s;
    private final Graphics2D g;
    private final Font font = new Font("Microsoft YaHei UI", Font.PLAIN,14);
    final BufferedImage image;
    int maxScroll, maxSide, actualScroll, menuStart, maxMenu;
    private int origin;
    BattleView(State state) {
        this(state,null);
    }
    BattleView(State state, BufferedImage reuse) {
        s=state;
        int w=s.width, h=s.height;
        int fullWidth=w+(s.side.isEmpty()?0:SIDE);
        image=reuse!=null && reuse.getWidth()==fullWidth && reuse.getHeight()==h
                ?reuse:new BufferedImage(fullWidth,h,BufferedImage.TYPE_INT_ARGB);
        g=image.createGraphics();
        if(image==reuse) {
            g.setComposite(AlphaComposite.Clear);
            g.fillRect(0,0,fullWidth,h);
            g.setComposite(AlphaComposite.SrcOver);
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        panel(w,h);
        header(w);
        if (!s.collapsed) body(w,h);
        footer(w,h);
        if (!s.collapsed) {
            for(int i=0;i<3;i++) {
                g.setColor(color(MUTED));
                g.drawLine(w-6-i*4,h-6,w-6,h-6-i*4);
            }
            hit("right",w-8,54,8,h-54);
            hit("bottom",0,h-8,w,8);
            hit("size",w-20,h-20,20,20);
        }
        if (!s.side.isEmpty()) {
            origin=w+GAP;
            g.translate(origin,0);
            sidebar(SIDE-GAP,s.side.equals("settings")?Math.min(h,322):h);
            if(menu!=null) dropdown(h);
        }
        g.dispose();
    }
    String at(int x,int y) {
        for(int i=areas.size()-1;i>=0;i--) if(areas.get(i).contains(x,y)) return areas.get(i).name;
        return "";
    }
    private Color color(int rgb) { return new Color(rgb); }
    private void hit(String name,int x,int y,int w,int h) { areas.add(new Area(name,x+origin,y,w,h)); }
    private void panel(int w,int h) {
        g.setColor(new Color(16,18,22,255*s.opacity/100));
        g.fillRoundRect(0,0,w,h,16,16);
        g.setColor(color(BORDER));
        g.drawRoundRect(0,0,w-1,h-1,16,16);
        hit("panel",0,0,w,h);
    }
    private void box(int x,int y,int w,int h,int radius,int fill,int stroke) {
        g.setColor(color(fill));
        g.fillRoundRect(x,y,w,h,radius*2,radius*2);
        if(stroke!=fill) {
            g.setColor(color(stroke));
            g.drawRoundRect(x,y,w-1,h-1,radius*2,radius*2);
        }
    }
    private FontMetrics metrics(int size) {
        g.setFont(font.deriveFont(size==16?Font.BOLD:Font.PLAIN,(float)size));
        return g.getFontMetrics();
    }
    // Reserve one full-width space per icon. Java 8 cannot mix emoji and Chinese
    // glyphs reliably in a single physical font.
    private static final Font EMOJI=new Font("Segoe UI Emoji",Font.PLAIN,14);
    private static final String[] ICONS={"⚔","🛡","🧪","⚡",BROKEN_SHIELD};
    private static final int[] ICON_COLORS={0xffb76e,0x83bfff,0x60d8b6,GOLD,RED};
    private static final String[] FALLBACK={"攻","防","药","能","破"};
    private static String iconSpaces(String value) {
        for(String icon:ICONS) if(value.contains(icon)) value=value.replace(icon,"　");
        return value;
    }
    private void icons(String value,int left,int cy,FontMetrics fm) {
        int size=fm.getFont().getSize();
        Font emoji=EMOJI.deriveFont((float)size);
        for(int k=0;k<ICONS.length;k++) {
            String icon=ICONS[k];
            for(int i=value.indexOf(icon);i>=0;i=value.indexOf(icon,i+icon.length())) {
                int x=left+fm.stringWidth(iconSpaces(value.substring(0,i)));
                if(icon.equals(BROKEN_SHIELD)) {
                    // Two shield fragments with a transparent zigzag crack.
                    Graphics2D shield=(Graphics2D)g.create();
                    shield.translate(x,cy-size/2);
                    shield.scale(size/14.0,size/14.0);
                    shield.setColor(color(RED));
                    shield.fillPolygon(new int[]{1,7,5,7,4,2,1},new int[]{2,0,7,7,12,9,6},7);
                    shield.fillPolygon(new int[]{9,13,13,11,7,6,10,7},new int[]{1,2,6,10,14,13,5,5},8);
                    shield.dispose();
                    continue;
                }
                boolean available=emoji.canDisplay(icon.codePointAt(0));
                g.setFont(available?emoji:fm.getFont());
                g.setColor(color(ICON_COLORS[k]));
                String glyph=available?icon:FALLBACK[k];
                Rectangle bounds=g.getFont().createGlyphVector(g.getFontRenderContext(),glyph).getPixelBounds(null,0,0);
                g.drawString(glyph,x+(size-bounds.width)/2-bounds.x,cy-bounds.height/2-bounds.y);
            }
        }
        g.setFont(fm.getFont());
    }
    private void text(String str,int x,int cy,int w,int size,int tint,int align) {
        text(str,x,cy,w,size,tint,align,"");
    }
    private void text(String str,int x,int cy,int w,int size,int tint,int align,String damage) {
        if(str.isEmpty() || w<10) return;
        FontMetrics fm=metrics(size);
        String original=str;
        str=iconSpaces(str);
        boolean hasIcons=!original.equals(str);
        int visible=str.length();
        if(fm.stringWidth(str)>w) {
            int i=0;
            while(i<str.length() && fm.stringWidth(str.substring(0,i+1)+"…")<=w) i++;
            visible=i;
            str=str.substring(0,i)+"…";
        }
        int left=x+(w-fm.stringWidth(str))*align/2, base=cy+(fm.getAscent()-fm.getDescent())/2;
        if(hasIcons) {
            int count=str.codePointCount(0,visible);
            icons(original.substring(0,original.offsetByCodePoints(0,count)),left,cy,fm);
        }
        damage=iconSpaces(damage);
        int mark=damage.isEmpty()?-1:str.indexOf(damage);
        g.setColor(color(tint));
        if(mark<0) {
            g.drawString(str,left,base);
            return;
        }
        String prefix=str.substring(0,mark);
        g.drawString(prefix,left,base);
        left+=fm.stringWidth(prefix);
        g.setColor(color(RED));
        g.drawString(damage,left,base);
        g.setColor(color(tint));
        g.drawString(str.substring(mark+damage.length()),left+fm.stringWidth(damage),base);
    }
    private void button(String id,String name,int x,int y,int w,boolean enabled) {
        boolean selected=id.equals(s.side) || id.equals(s.goldFirst?"goldFirst":"hpFirst");
        boolean hover=enabled && id.equals(s.hover);
        boolean stop=id.equals("stop") || id.equals("halt");
        box(x,y,w,34,6,!enabled?SURFACE:hover?HOVER:selected?0x233949:RAISED,
            !enabled?LINE:stop?RED:hover||selected?BLUE:BORDER);
        text(name,x+4,y+17,w-8,14,!enabled?MUTED:stop?RED:selected?BLUE:WHITE,1);
        if(enabled) hit(id,x,y,w,34);
    }
    private void header(int w) {
        hit("drag",0,0,w,54);
        text("尖塔求解",14,29,90,16,WHITE,0);
        text(s.engine,94,29,40,14,BLUE,0);
        text(s.speed,134,29,w-408,13,SOFT,0);
        button("potion","药水",w-262,12,54,true);
        button("growth","成长",w-200,12,54,true);
        button("settings","设置",w-138,12,54,true);
        button("fold",s.collapsed?"展开":"收起",w-76,12,64,true);
        box(12,55,w-24,1,0,BORDER,BORDER);
    }
    private void body(int w,int h) {
        int size=w<620?13:14;
        boolean wrap=s.summary!=null && !s.summary.potionNames.isEmpty() &&
                metrics(size).stringWidth(s.outcome)>w-150;
        int extra=wrap?14:0;
        box(12,65,w-24,36+extra,6,SURFACE,LINE);
        text("当前路线摘要",22,83+extra/2,105,14,WHITE,0);
        String damage=s.summary!=null && s.summary.loss>0?s.summary.lossText():"";
        text(wrap?s.summary.budget(false):s.outcome,128,wrap?79:83,w-150,size,
                s.noWin?RED:s.won?GREEN:s.search?SOFT:GOLD,2,damage);
        if(wrap) text(s.summary.potionNames,128,100,w-150,13,POTION,2);
        Turn active=routes(w,h-292-extra,110+extra);
        int y=h-174;
        box(12,y,w-24,51,6,SURFACE,LINE);
        box(22,y+7,82,23,4,RAISED,LINE);
        text(s.status,22,y+18,82,13,s.noWin?RED:s.search?BLUE:s.won?GREEN:GOLD,1);
        int edge=w-24;
        if(s.play && !s.search && !s.settling && active!=null)
            edge=executionStats(active,w,y);
        text(s.message,116,y+18,edge-118,15,s.noWin && s.message.contains("未找到胜局")?RED:WHITE,0);
        text(s.notice.isEmpty()?s.details:s.notice,24,y+38,edge-24,13,s.notice.isEmpty()?SOFT:GOLD,0);
        box(12,h-115,w-24,1,0,BORDER,BORDER);
    }
    // Keep the executing turn visible even when the route is scrolled elsewhere.
    private int executionStats(Turn turn,int w,int y) {
        int size=w<660?14:17, gap=w<660?10:20;
        int x=w-28;
        FontMetrics fm=metrics(size);
        for(int j=turn.columns.length-1;j>=0;j--) {
            String cell=turn.columns[j];
            if(cell.isEmpty()) continue;
            int width=fm.stringWidth(iconSpaces(cell));
            x-=width;
            text(cell,x,y+26,width,size,cell.startsWith(BROKEN_SHIELD)?RED:WHITE,0);
            x-=gap;
        }
        int titleWidth=metrics(14).stringWidth(turn.title);
        if(x-titleWidth>=340) {
            x-=titleWidth;
            text(turn.title,x,y+26,titleWidth,14,BLUE,0);
            x-=gap;
        }
        box(x,y+10,1,31,0,BORDER,BORDER);
        return x-10;
    }
    private Turn routes(int w,int view,int top) {
        int y=0;
        hit("routes",12,top,w-24,view);
        if(s.turns.isEmpty()) {
            text(s.noWin?"本轮未找到胜局":s.search?"正在搜索整场路线…":"等待搜索结果",
                    12,top+view/2,w-24,14,s.noWin?RED:MUTED,1);
            return null;
        }
        int n=s.turns.size(), active=-1;
        int[] heights=new int[n];
        // Measure the full route so scrolling and empty potion cells never shift icons.
        int left=104, gap=w<700?8:14;
        int[] widths=new int[4];
        FontMetrics statsFont=metrics(13);
        for(Turn t:s.turns) {
            for(int j=0;j<widths.length;j++)
                widths[j]=Math.max(widths[j],statsFont.stringWidth(iconSpaces(t.columns[j])));
        }
        int end=w-32;
        for(int width:widths) if(width>0) end-=width+gap;
        int focus=0;
        FontMetrics fm=metrics(14);
        for(int i=0;i<n;i++) {
            Turn row=s.turns.get(i);
            int x=left, py=8;
            int line=34;
            for(Pill p:row.pills) {
                p.w=Math.min(end-left,fm.stringWidth(p.text)+26);
                if(x+p.w>end) {x=left;py+=line;}
                p.x=x; p.y=py; x+=p.w+6;
                if(p.step>=0 && p.step<=s.current) {
                    active=i;
                    focus=y+py;
                }
            }
            heights[i]=py+line+2;
            y+=heights[i]+8;
        }
        maxScroll=Math.max(0,y-8-view);
        int scroll=Math.max(0,Math.min(maxScroll,s.scroll<0?focus-16:s.scroll));
        actualScroll=scroll;
        Shape clip=g.getClip();
        g.clipRect(12,top,w-24,view);
        y=top-scroll;
        for(int i=0;i<n;i++) {
            int rh=heights[i];
            if(y+rh>top && y<top+view) {
                boolean current=i==active;
                Turn t=s.turns.get(i);
                if(i<active) g.setComposite(AlphaComposite.SrcOver.derive(.55f));
                box(12,y,w-32,rh,6,current?RAISED:SURFACE,current?0x395363:LINE);
                if(current) box(20,y+8,3,rh-16,1,BLUE,BLUE);
                int mid=y+rh/2;
                text(t.title,32,mid,left-40,14,current?BLUE:WHITE,0);
                int x=end;
                for(int j=0;j<widths.length;j++) {
                    if(widths[j]==0) continue;
                    x+=gap;
                    String cell=t.columns[j];
                    text(cell,x,mid,widths[j],13,cell.startsWith(BROKEN_SHIELD)?RED:WHITE,0);
                    x+=widths[j];
                }
                for(Pill p:t.pills) {
                    boolean next=p.step==s.current && current;
                    boolean past=p.step>=0 && p.step<s.current;
                    int py=y+p.y;
                    int ph=28;
                    box(p.x,py,p.w,ph,4,next?BG:RAISED,next?p.color:current?BORDER:LINE);
                    box(p.x+8,py+7,3,ph-14,0,past?MUTED:p.color,past?MUTED:p.color);
                    text(p.text,p.x+16,py+14,p.w-21,14,next?p.color:past?MUTED:WHITE,0);
                }
                g.setComposite(AlphaComposite.SrcOver);
            }
            y+=rh+8;
        }
        g.setClip(clip);
        if(maxScroll>0) {
            int knob=Math.max(14,view*view/(view+maxScroll));
            box(w-16,top,4,view,2,RAISED,RAISED);
            box(w-16,top+(view-knob)*scroll/maxScroll,4,knob,2,MUTED,MUTED);
        }
        return active<0?null:s.turns.get(active);
    }
    private void toggle(String id,String label,int y,boolean on,boolean enabled) {
        text(label,14,y+17,64,14,enabled?WHITE:MUTED,0);
        box(80,y+7,38,20,10,on?BLUE:BORDER,enabled && s.hover.equals(id)?WHITE:BORDER);
        box(on?101:83,y+10,14,14,7,enabled?WHITE:MUTED,enabled?WHITE:MUTED);
        if(enabled) hit(id,12,y,110,34);
    }
    private void footer(int w,int h) {
        int y=s.collapsed?65:h-105;
        toggle("autoSearch","自动搜索",y,s.autoSearch,true);
        toggle("autoPlay","自动执行",y+42,s.autoPlay,s.autoSearch && !s.settling);
        if(s.search) button("stop","停止搜索",136,y,112,true);
        else {
            if(!s.hasPlan || s.paused) button("search",s.paused?"继续搜索":"开始搜索",136,y,112,!s.play && !s.settling);
            if(s.hasPlan) button("restart","重新搜索",s.paused?256:136,y,112,!s.play && !s.settling);
            if(s.refine && !s.paused && s.ready && !s.play && !s.settling) button("refine","继续优化",256,y,132,true);
        }
        if(s.play) button("halt","停止执行",136,y+42,112,true);
        else {
            button("turn","执行本回合",136,y+42,112,s.ready && !s.settling);
            button("battle","执行本场战斗",256,y+42,132,s.ready && !s.settling);
        }
        if(s.collapsed) {
            text(s.status,396,y+16,w-412,13,s.noWin?RED:s.won?GREEN:BLUE,2);
            return;
        }
        int used=Math.min(w-254,(int)((long)(w-254)*s.memory/Math.max(1,s.limit)));
        text("游戏堆内存   "+s.memory+" / "+s.limit+" MB",14,h-16,216,13,SOFT,0);
        box(230,h-20,w-254,8,4,RAISED,RAISED);
        if(used>0) box(230,h-20,used,8,4,BLUE,BLUE);
    }
    private static final int[] SECONDS=Budget.secondsOptions();
    private static final int[] ALLOWED={1,0}, MODES={0,1,2}, HP=new int[100];
    static { for(int i=0;i<HP.length;i++) HP[i]=i; }
    private String menu;
    private int[] choices;
    private int selected, anchorX, anchorY, menuWidth;
    static boolean bottleSelector(String id) {
        int start=id.startsWith("hp")?2:id.startsWith("slot")?4:-1;
        if(start<0 || id.length()<=start || id.length()>start+9 || id.charAt(start)=='0') return false;
        for(int i=start;i<id.length();i++) if(id.charAt(i)<'0' || id.charAt(i)>'9') return false;
        return true;
    }
    static boolean selector(String id) {
        return id.equals("mode") || id.equals("seconds") || id.equals("pace")
                || id.startsWith("growth.") || bottleSelector(id);
    }
    static String choiceLabel(String id,int value) {
        if(id.startsWith("growth.")) {
            for(Source source:SOURCES) if(!source.card() && source.key(false).equals(id)) return "遗物   "+value+" HP";
        }
        if(id.equals("mode")) return sts1solver.search.QuickSession.Mode.values()[value].label;
        if(id.equals("seconds")) return value==0?"不限":value+" 秒";
        if(id.equals("pace")) return value==AutoPace.IMMEDIATE?"立即":value+" ms";
        if(id.equals("slot0")) return value==1?"允许":"禁用";
        if(id.startsWith("slot")) return PotionPolicy.label(PotionPolicy.Mode.values()[value]);
        return value+" HP";
    }
    private void select(String id,int value,int[] options,int x,int y,int w,boolean enabled) {
        boolean active=enabled && id.equals(s.dropdown);
        int ink=enabled?WHITE:MUTED;
        box(x,y,w,34,6,!enabled?SURFACE:active?0x233949:id.equals(s.hover)?HOVER:RAISED,
                !enabled?LINE:active||id.equals(s.hover)?BLUE:BORDER);
        text(choiceLabel(id,value),x+6,y+17,w-26,14,ink,1);
        int right=x+w-12;
        g.setColor(color(active?BLUE:ink));
        int d=active?-2:2;
        g.drawLine(right-4,y+17-d,right,y+17+d);
        g.drawLine(right,y+17+d,right+4,y+17-d);
        if(enabled) hit(id,x,y,w,34);
        if(active) {
            menu=id; choices=options; selected=value;
            anchorX=x; anchorY=y; menuWidth=w;
        }
    }
    // Draw last so the option list owns all covered hits, including the padding.
    private void dropdown(int h) {
        int n=Math.min(8,choices.length), stride=28;
        int height=n*stride+8, top=anchorY+36;
        if(top+height>h-8) top=anchorY-height-2;
        if(top<8) {
            // Compact panels can fit all presets when the list opens beside the control.
            top=Math.max(8,Math.min(h-height-8,anchorY-height/2));
            if(anchorX>=menuWidth+16) anchorX-=menuWidth+5;
            else if(anchorX+2*menuWidth+5<=SIDE-GAP-8) anchorX+=menuWidth+5;
            // A wide relic menu can overlap its selector, but must stay inside the sidebar.
        }
        int index=0;
        for(int i=0;i<choices.length;i++) if(choices[i]==selected) index=i;
        maxMenu=choices.length-n;
        menuStart=Math.max(0,Math.min(maxMenu,s.menuScroll<0?index-n/2:s.menuScroll));
        box(anchorX,top,menuWidth,height,6,RAISED,BLUE);
        hit("menu",anchorX,top,menuWidth,height);
        for(int i=0;i<n;i++) {
            int value=choices[i+menuStart], y=top+4+i*stride;
            String id="pick:"+menu+":"+value;
            boolean current=value==selected, hover=id.equals(s.hover);
            if(current || hover)
                box(anchorX+4,y,menuWidth-8,stride,4,hover?BORDER:0x233949,hover?BORDER:0x233949);
            text(choiceLabel(menu,value),anchorX+4,y+stride/2,menuWidth-10,14,current?BLUE:WHITE,1);
            hit(id,anchorX+3,y,menuWidth-6,stride);
        }
        if(maxMenu>0) {
            int track=height-12, knob=Math.max(14,track*n/choices.length);
            box(anchorX+menuWidth-5,top+6+(track-knob)*menuStart/maxMenu,3,knob,1,MUTED,MUTED);
        }
    }
    private void settings(int w,int h) {
        int x=w-126;
        text("搜索时限",16,77,w-148,14,WHITE,0);
        select("seconds",s.seconds,SECONDS,x,60,110,true);
        text("出牌间隔",16,125,w-148,14,WHITE,0);
        select("pace",s.pace,AutoPace.PROFILE_MS,x,108,110,true);
        text("诊断日志",16,173,w-148,14,WHITE,0);
        button("export",s.export,x,156,110,!s.export.equals("导出中…"));
        box(14,201,w-28,1,0,LINE,LINE);
        text(s.linkFailed?"请手动访问下方地址":"喜欢的话，点个 Star 吧",14,226,w-125,13,s.linkFailed?GOLD:WHITE,0);
        button("repository","打开 GitHub",w-110,209,94,true);
        text(REPOSITORY,14,257,w-28,12,BLUE,0);
        text("时限下次搜索生效，首领战翻倍。",14,h-40,w-28,13,SOFT,0);
        text("「立即」加速结算，0 ms 仅取消间隔。",14,h-18,w-28,13,SOFT,0);
    }
    private void potions(int w,int h) {
        boolean editable=!s.play && !s.settling;
        text("全部药水",16,80,114,14,WHITE,0);
        select("slot0",s.potionsAllowed?1:0,ALLOWED,w-126,63,110,editable);
        int rows=Math.max(1,(h-153)/65);
        maxSide=Math.max(0,s.bottles.size()-rows);
        int start=Math.min(s.sideScroll,maxSide);
        for(int i=start;i<Math.min(s.bottles.size(),start+rows);i++) {
            int y=104+(i-start)*65;
            Bottle bottle=s.bottles.get(i);
            box(12,y,w-24,61,6,SURFACE,LINE);
            text("槽 "+(i+1)+"   "+(bottle==null?"空":bottle.name),20,y+(bottle==null?30:13),
                    w-40,14,bottle==null?MUTED:WHITE,0);
            if(bottle==null) continue;
            boolean active=editable && s.potionsAllowed;
            boolean smart=bottle.mode==PotionPolicy.Mode.SMART;
            select("slot"+(i+1),bottle.mode.ordinal(),MODES,18,y+23,80,active);
            text("预期省血",104,y+40,60,13,smart?SOFT:MUTED,0);
            select("hp"+(i+1),bottle.hp,HP,168,y+23,86,active && smart);
        }
        text(s.goldFirst?"盗贼战可能用药追回金币，胜利优先。":"智能仅在省血超过预期时用药，胜利优先。",14,h-33,w-28,12,SOFT,0);
        text(s.dropdown.startsWith("hp")?"滚轮选择 0 至 99 HP":maxSide>0?
                "滚轮查看更多药水    "+(start+1)+" / "+s.bottles.size():"修改后请重新搜索。",14,h-15,w-28,13,MUTED,0);
    }
    private void growth(int w,int h) {
        boolean editable=!s.play && !s.settling;
        int count=Integer.bitCount(s.owned);
        text("已持有 "+count+" / "+SOURCES.length,96,29,103,13,count>0?GREEN:MUTED,1);
        text("盗贼战优先级",16,74,w-32,14,WHITE,0);
        button("hpFirst","血量优先",16,92,115,editable);
        button("goldFirst","金币优先",w-131,92,115,editable);
        text("成长来源",16,148,90,13,SOFT,0);
        text("普通",105,148,72,13,SOFT,1);
        text("升级 +",183,148,72,13,SOFT,1);
        int rows=Math.max(1,(h-206)/46);
        maxSide=Math.max(0,SOURCES.length-rows);
        int start=Math.min(s.sideScroll,maxSide),index=0;
        // Keep owned cards and relics visible first, without binding settings to row indices.
        for(int group=0;group<2;group++) for(Source source:SOURCES) {
            boolean owned=s.owns(source);
            if(owned!=(group==0)) continue;
            int row=index++-start;
            if(row<0 || row>=rows) continue;
            int y=162+row*46;
            box(10,y,w-22,43,6,owned?0x192f2a:SURFACE,owned?0x38634e:LINE);
            if(owned) box(11,y+6,3,31,1,GREEN,GREEN);
            text(source.label,19,y+13,84,14,owned?0x91e0ad:SOFT,0);
            text(source.effect,19,y+31,84,11,owned?0x9bbfac:MUTED,0);
            if(source.card()) {
                select(source.key(false),s.growth.hp(source,false),HP,105,y+5,72,editable);
                select(source.key(true),s.growth.hp(source,true),HP,183,y+5,72,editable);
            } else {
                select(source.key(false),s.growth.hp(source,false),HP,105,y+5,150,editable);
            }
        }
        if(maxSide>0) {
            int track=rows*46-3,thumb=track*rows/SOURCES.length;
            box(w-7,162,3,track,1,LINE,LINE);
            box(w-7,162+(track-thumb)*start/maxSide,3,thumb,1,MUTED,MUTED);
        }
        text("每次成长都累加预算，包括重复触发。",14,h-31,w-28,12,SOFT,0);
        text(!s.dropdown.isEmpty()?"滚轮选择 0 至 99 HP":maxSide>0?
                "绿色为已持有   ·   滚轮查看更多":"绿色为已持有",14,h-13,w-28,12,MUTED,0);
    }
    private void sidebar(int w,int h) {
        panel(w,h);
        hit("sidebar",0,0,w,h);
        boolean pot=s.side.equals("potion");
        boolean config=s.side.equals("settings");
        text(config?"求解模式":pot?"药水策略":"局外成长",14,29,172,16,WHITE,0);
        if(config) select("mode",s.mode,MODES,92,12,104,!s.play && !s.settling);
        button("close","关闭",w-66,12,54,true);
        box(12,55,w-24,1,0,BORDER,BORDER);
        if(config) settings(w,h);
        else if(pot) potions(w,h);
        else growth(w,h);
    }
}
