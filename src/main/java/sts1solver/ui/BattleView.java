package sts1solver.ui;

import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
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
    static final int BG=0x101217, SURFACE=0x191c22, RAISED=0x23272f, HOVER=0x2b3039,
        BORDER=0x343b47, LINE=0x2a2f38, BLUE=0x5c9fc7, WHITE=0xeef1f6, SOFT=0xb8c0cc,
        MUTED=0x858f9f, GOLD=0xd6a34c, RED=0xe26666, GREEN=0x69b77d,
        ATTACK=0xd96363, SKILL=0x5b91d1, POWER=0xd7a84f, POTION=0x55b9a5, CHOICE=0xff8533;
    static final int GAP=12, SIDE=272+GAP;
    static final String REPOSITORY="github.com/MOGUUUUUU/SpireSolver";
    private static final Source[] SOURCES=Source.values();
    static class State {
        GrowthPolicy growth=GrowthPolicy.DEFAULT;
        int owned;
        void enemy(String id) {
            if("Mugger".equals(id)) id=Source.THIEVES.id;
            for(Source source:SOURCES) if(source.encounter() && source.id.equals(id)) owned|=1<<source.ordinal();
        }
        void own(String id) {
            for(Source source:SOURCES) if(!source.encounter() && source.id.equals(id)) owned|=1<<source.ordinal();
        }
        boolean owns(Source source) { return (owned & (1<<source.ordinal()))!=0; }
        int width=820, height=440, scroll, sideScroll, current, memory, limit, opacity=96;
        boolean collapsed, search, play, settling, ready, autoSearch, autoPlay, won, paused, refine, hasPlan, guide;
        String side="", hover="", outcome="", status="", message="", details="", elapsed="", notice="";
        String export="导出日志", dropdown="", menuBottle="";
        boolean linkFailed;
        float starGlow=-1f;
        int mode;
        int seconds, pace, menuScroll=-1;
        boolean hasPotion, showAvatar=true;
        boolean noWin;
        RouteMetrics summary;
        List<Bottle> bottles = new ArrayList<>();
        List<Turn> turns = new ArrayList<>();
        String hint() { return notice.isEmpty()?details:notice; }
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
        final boolean end;
        int x,y,w,h;
        List<String> lines;
        Pill(String text,int color,int step) {
            int split=text.startsWith("药水槽 ")?text.indexOf(" · "):-1;
            this.text=split>4?text.substring(4,split)+"号"+text.substring(split):text;
            this.color=split>4?POTION:color;
            this.end=text.equals("结束回合");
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
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,RenderingHints.VALUE_FRACTIONALMETRICS_ON);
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
            int settingsHeight=s.dropdown.equals("seconds")?384:s.dropdown.equals("pace")?376:350;
            sidebar(SIDE-GAP,s.side.equals("settings")?Math.min(h,settingsHeight):h);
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
    private static Color alpha(int rgb,int a) { return new Color((a<<24)|rgb,true); }
    private void panel(int w,int h) {
        int opacity=255*s.opacity/100;
        g.setPaint(new GradientPaint(0,0,alpha(0x161920,opacity),0,h,alpha(BG,opacity)));
        g.fillRoundRect(0,0,w,h,20,20);
        Shape clip=g.getClip();
        g.clip(new RoundRectangle2D.Float(1,1,w-2,h-2,18,18));
        g.setColor(alpha(0xffffff,4));
        g.fillRect(1,1,w-2,52);
        g.setPaint(new LinearGradientPaint(0,0,w,0,new float[]{0,.4f,1},
                new Color[]{alpha(BLUE,140),alpha(0xffffff,41),alpha(0xffffff,8)}));
        g.fillRect(1,1,w-2,2);
        g.setColor(alpha(0xffffff,20));
        g.fillRect(0,53,w,1);
        g.setClip(clip);
        g.setColor(color(BORDER));
        g.drawRoundRect(0,0,w-1,h-1,20,20);
        hit("panel",0,0,w,h);
    }
    private void box(int x,int y,int w,int h,int radius,int fill,int stroke) {
        box(x,y,w,h,radius,color(fill),stroke==fill?null:color(stroke));
    }
    private void box(int x,int y,int w,int h,int radius,Paint fill,Color stroke) {
        if(fill!=null) {
            g.setPaint(fill);
            g.fillRoundRect(x,y,w,h,radius*2,radius*2);
        }
        if(stroke!=null) {
            g.setColor(stroke);
            g.drawRoundRect(x,y,w-1,h-1,radius*2,radius*2);
        }
    }
    private void surface(int x,int y,int w,int h) {
        box(x,y,w,h,8,alpha(0xffffff,6),alpha(0xffffff,18));
    }
    private static final Font MONO=numberFont();
    private static Font numberFont() {
        for(String name:new String[]{"Consolas","Cascadia Mono","JetBrains Mono"}) {
            Font candidate=new Font(name,Font.PLAIN,14);
            if(candidate.getFamily().equalsIgnoreCase(name)) return candidate;
        }
        return new Font(Font.MONOSPACED,Font.PLAIN,14);
    }
    private FontMetrics metrics(int size,boolean bold) {
        return g.getFontMetrics(font.deriveFont(bold?Font.BOLD:Font.PLAIN,(float)size));
    }
    private static boolean digit(char c) { return c>='0' && c<='9'; }
    private static boolean numeric(String str,int i) {
        char c=str.charAt(i);
        return digit(c) || ((c=='.' || c==',' || c=='+' || c=='-') &&
                i+1<str.length() && digit(str.charAt(i+1)));
    }

    // Use the same font runs for measuring and painting. Keep Chinese units in YaHei.
    private int runs(String str,FontMetrics fm,int x,int cy,int tint,int number) {
        int start=x;
        for(int i=0;i<str.length();) {
            boolean numeric=numeric(str,i);
            int end=i+1;
            while(end<str.length() && numeric(str,end)==numeric) end++;
            String run=str.substring(i,end);
            FontMetrics face=numeric?g.getFontMetrics(MONO.deriveFont(fm.getFont().getStyle(),fm.getFont().getSize2D()+1)):fm;
            if(tint>=0) {
                g.setFont(face.getFont());
                g.setColor(color(numeric?number:tint));
                g.drawString(run,x,cy+(fm.getAscent()-fm.getDescent())/2);
            }
            x+=face.stringWidth(run);
            i=end;
        }
        return x-start;
    }
    private int width(String str,FontMetrics fm) {
        return runs(str,fm,0,0,-1,-1);
    }
    private void text(String str,int x,int cy,int w,int size,int tint,int align) {
        label(str,x,cy,w,metrics(size,size==16),tint,tint,align);
    }
    private int fittingPrefix(String str,int room,FontMetrics fm) {
        int lo=0, hi=str.codePointCount(0,str.length());
        while(lo<hi) {
            int mid=(lo+hi+1)/2;
            if(width(str.substring(0,str.offsetByCodePoints(0,mid)),fm)<=room) lo=mid;
            else hi=mid-1;
        }
        return str.offsetByCodePoints(0,lo);
    }
    private void label(String str,int x,int cy,int w,FontMetrics fm,int tint,int number,int align) {
        if(str.isEmpty() || w<10) return;
        int length=width(str,fm);
        if(length>w) {
            str=str.substring(0,fittingPrefix(str,w-fm.stringWidth("…"),fm))+"…";
            length=width(str,fm);
        }
        runs(str,fm,x+(w-length)*align/2,cy,tint,number);
    }

    // Java 8 emoji support varies by installation. Draw the four columns in a 14px grid.
    private void bottle(int x,int cy,int ink) {
        g.setColor(color(ink));
        g.fillRoundRect(x+4,cy-7,6,2,2,2);
        g.fillRect(x+5,cy-5,4,4);
        g.fillOval(x+2,cy-3,10,10);
        g.setColor(color(0x16433e));
        g.fillArc(x+3,cy-2,8,8,0,180);
        g.setColor(color(0xb1f3de));
        g.fillOval(x+4,cy+2,2,2);
    }
    private void stat(String cell,int x,int cy,FontMetrics fm) {
        if(cell.isEmpty()) {
            g.setColor(alpha(0xffffff,48));
            g.fillOval(x+10,cy-1,3,3);
            return;
        }
        boolean broken=cell.startsWith(BROKEN_SHIELD);
        Graphics2D icon=(Graphics2D)g.create();
        icon.translate(x,cy-7);
        if(broken) {
            icon.setColor(color(RED));
            icon.fillPolygon(new int[]{1,7,5,7,4,2,1},new int[]{2,0,7,7,12,9,6},7);
            icon.fillPolygon(new int[]{9,13,13,11,7,6,10,7},new int[]{1,2,6,10,14,13,5,5},8);
        } else if(cell.startsWith("🛡")) {
            icon.setColor(color(0x83bfff));
            icon.fillPolygon(new int[]{1,7,13,12,7,2},new int[]{2,0,2,9,14,9},6);
        } else if(cell.startsWith("⚡")) {
            icon.setColor(color(GOLD));
            icon.fillPolygon(new int[]{6,12,8,13,3,6,1},new int[]{0,0,5,5,14,8,8},7);
        } else if(cell.startsWith("⚔")) {
            icon.setColor(color(0xffb76e));
            for(int i=0;i<2;i++) {
                icon.fillPolygon(new int[]{0,4,11,9,1},new int[]{0,1,9,11,4},5);
                icon.setStroke(new BasicStroke(1.7f));
                icon.drawLine(8,12,12,8);
                icon.drawLine(10,10,13,13);
                icon.translate(14,0);
                icon.scale(-1,1);
            }
        } else {
            bottle(x,cy,0x60d8b6);
        }
        icon.dispose();
        int ink=broken?RED:WHITE;
        runs(cell.substring(cell.indexOf(' ')+1),fm,x+18,cy,ink,ink);
    }
    private int statWidth(String cell,FontMetrics fm) {
        return cell.isEmpty()?0:18+width(cell.substring(cell.indexOf(' ')+1),fm);
    }
    private void button(String id,String name,int x,int y,int w,boolean enabled) {
        boolean selected=id.equals(s.side);
        boolean hover=enabled && id.equals(s.hover);
        box(x,y,w,34,6,!enabled?SURFACE:hover?HOVER:selected?0x233949:RAISED,
            !enabled?LINE:hover||selected?BLUE:BORDER);
        text(name,x+4,y+17,w-8,14,!enabled?MUTED:selected?BLUE:WHITE,1);
        if(enabled) hit(id,x,y,w,34);
    }
    private void tool(String id,String name,int x,int w,int dot) {
        boolean active=id.equals(s.side), hover=id.equals(s.hover);
        box(x,13,w,30,7,active?alpha(BLUE,hover?70:48):alpha(0xffffff,hover?22:8),
                active?color(BLUE):alpha(0xffffff,hover?52:26));
        if(dot!=0) {
            g.setColor(color(dot));
            g.fillOval(x+11,25,6,6);
        }
        text(name,x+(dot==0?0:11),28,w-(dot==0?0:11),13,active?0xb3e2ff:0xc7d0dd,1);
        hit(id,x,13,w,30);
    }
    private void header(int w) {
        hit("drag",0,0,w,54);
        box(16,20,4,16,2,BLUE,BLUE);
        text("尖塔求解",30,28,90,16,0xf4f6fa,0);
        int right=w-14;
        if(s.collapsed) {
            text(s.status,112,28,106,13,s.noWin?RED:s.won?GREEN:BLUE,0);
            tool("fold","展开",right-54,54,0);
            right-=62;
        }
        tool("potion","药水",right-202,64,s.hasPotion?POTION:0);
        tool("growth","成长",right-130,64,s.owned!=0?GREEN:0);
        tool("settings","设置",right-58,58,0);
    }

    private final class Chip {
        final String caption;
        final int accent, ink, w;
        final FontMetrics fm;
        Chip(String caption,int accent,int ink,FontMetrics fm) {
            this.caption=caption;
            this.accent=accent;
            this.ink=ink;
            this.fm=fm;
            w=width(caption,fm)+(accent==POTION?34:18);
        }
        int draw(int right,int cy,int available) {
            int span=Math.min(available,w), x=right-span;
            box(x,cy-11,span,22,6,alpha(accent,accent==0xffffff?13:accent==GREEN?33:31),
                    accent==0xffffff?null:alpha(accent,76));
            if(accent==POTION) bottle(x+8,cy,POTION);
            int offset=accent==POTION?25:9;
            label(caption,x+offset,cy,span-offset-8,fm,ink,accent==0xffffff?0xffffff:ink,0);
            return x-7;
        }
    }
    private int summary(int w) {
        RouteMetrics m=s.summary;
        int size=w<620?12:13, right=w-23, room=right-92;
        FontMetrics fm=metrics(size,true);
        List<Chip> chips=new ArrayList<>();
        Chip potion=null;
        if(m!=null) {
            chips.add(new Chip(m.turns+" 回合",0xffffff,0xdce2ec,fm));
            chips.add(new Chip(m.lossText(),m.loss>0?RED:GREEN,m.loss>0?RED:0x99dfb0,fm));
            if(m.curses>0) chips.add(new Chip("诅咒 +"+m.curses,RED,RED,fm));
            if(m.potions>0) {
                String names=m.potionNames;
                String count=m.potions+(m.hasPassiveUse()?" 次":" 瓶");
                String caption=names.isEmpty()?"用药 "+count:
                        m.potions==1?names+" ×1":count+" · "+names;
                potion=new Chip(caption,POTION,0x86e2cf,fm);
                chips.add(potion);
            }
            if(m.endHp>=0) chips.add(new Chip("剩余 "+m.endHp+" HP",GREEN,0xbaf0c5,fm));
            int gold=m.goldDelta();
            if(gold<0 || (gold>0 && !m.hasGoldCardGain()))
                chips.add(new Chip("金币 "+(gold>0?"+":"")+gold,gold>0?GOLD:RED,gold>0?0xf0c277:RED,fm));
            for(String gain:m.gains()) chips.add(new Chip(gain,GOLD,0xf0c277,fm));
        }
        int total=-7;
        for(Chip chip:chips) total+=chip.w+7;
        // Keep core combat metrics on line 1 when long potion lists or multiple meta-gains wrap.
        List<Chip> second=new ArrayList<>();
        if(total>room && potion!=null && potion.w>110) {
            chips.remove(potion);
            second.add(potion);
            total-=potion.w+7;
        }
        while(total>room && chips.size()>1) {
            Chip moved=chips.remove(chips.size()-1);
            second.add(0,moved);
            total-=moved.w+7;
        }
        boolean wrap=!second.isEmpty();
        int cy=wrap?77:83;
        surface(12,wrap?60:65,w-24,wrap?58:36);
        text("路线摘要",23,cy,65,13,0x8e99ab,0);
        if(m==null) text(s.outcome,92,cy,room,size+1,s.noWin?RED:s.won?GREEN:s.search?SOFT:GOLD,2);
        int edge=right;
        for(int i=second.size()-1;i>=0;i--) edge=second.get(i).draw(edge,cy+24,Math.max(24,edge-23));
        for(int i=chips.size()-1;i>=0;i--) right=chips.get(i).draw(right,cy,Math.max(24,right-92));
        return wrap?124:110;
    }
    private void body(int w,int h) {
        int top=summary(w);
        Turn active=routes(w,h-182-top,top);
        int y=h-174;
        surface(12,y,w-24,51);
        int ink="求解失败".equals(s.status)?RED:"已最优".equals(s.status)?GREEN:
                "可执行".equals(s.status)?0xffd568:BLUE;
        String hint=s.hint();
        int mid=y+(hint.isEmpty()?25:16);
        int badge=width(s.status,metrics(14,false))+38;
        g.setColor(new Color(ink | 0x18000000,true));
        g.fillRoundRect(22,mid-13,badge,26,24,24);
        g.setColor(new Color(ink | 0x50000000,true));
        g.drawRoundRect(22,mid-13,badge-1,25,24,24);
        g.setColor(color(ink));
        g.fillOval(33,mid-4,8,8);
        text(s.status,48,mid,badge-38,14,ink,0);
        int edge=w-24;
        if(s.play && !s.search && !s.settling && active!=null)
            edge=executionStats(active,w,y);
        int x=22+badge+(w<660?14:20);
        int split=s.message.indexOf(" · ");
        boolean stats=s.message.startsWith("已遍历 ") && split>0;
        String first=stats?s.message.substring(0,split):s.message;
        String rate=stats?s.message.substring(split+3):"";
        int gap=w<660?10:19;
        FontMetrics fm=metrics(15,false);
        for(int size=15;size>12;size--) {
            int needed=width(first,fm)+(stats?2*gap+width(rate,fm):0)
                    +(s.elapsed.isEmpty()?0:gap+width(s.elapsed,fm));
            if(needed<=edge-x) break;
            fm=metrics(size-1,false);
        }
        int right=edge;
        if(!s.elapsed.isEmpty()) {
            int time=width(s.elapsed,fm);
            label(s.elapsed,edge-time,mid,time,fm,0x98a3b5,0xd2dae6,2);
            right-=time+gap;
        }
        if(stats) {
            int rateWidth=width(rate,fm);
            int divider=Math.min(x+width(first,fm)+gap,right-rateWidth-gap);
            label(first,x,mid,divider-gap-x,fm,SOFT,WHITE,0);
            box(divider,mid-7,1,14,0,BORDER,BORDER);
            label(rate,divider+gap,mid,rateWidth,fm,SOFT,WHITE,0);
        } else {
            int messageInk=s.noWin && s.message.contains("未找到胜局")?RED:WHITE;
            label(first,x,mid,right-x,fm,messageInk,messageInk,0);
        }
        int hintSize=width(hint,metrics(13,false))>edge-24?12:13;
        text(hint,24,y+39,edge-24,hintSize,s.notice.isEmpty()?SOFT:GOLD,0);
        g.setColor(alpha(0xffffff,20));
        g.fillRect(12,h-115,w-24,1);
    }
    // Keep the executing turn visible even when the route is scrolled elsewhere.
    private int executionStats(Turn turn,int w,int y) {
        int size=w<660?14:17, gap=w<660?10:20;
        int x=w-28;
        FontMetrics fm=metrics(size,true);
        for(int j=turn.columns.length-1;j>=0;j--) {
            String cell=turn.columns[j];
            if(cell.isEmpty()) continue;
            x-=statWidth(cell,fm);
            stat(cell,x,y+26,fm);
            x-=gap;
        }
        int titleWidth=width(turn.title,metrics(14,false));
        if(x-titleWidth>=340) {
            x-=titleWidth;
            text(turn.title,x,y+26,titleWidth,14,0x7ac0eb,0);
            x-=gap;
        }
        box(x,y+10,1,31,0,BORDER,BORDER);
        return x-10;
    }
    private static final BasicStroke DASHED=new BasicStroke(1,BasicStroke.CAP_ROUND,
            BasicStroke.JOIN_ROUND,1,new float[]{4,4},0);
    private void measureAction(Pill p,int size,int room) {
        boolean next=p.step==s.current;
        int pad=p.end?31:p.color==POTION?(next?41:32):26;
        FontMetrics fm=metrics(size,next);
        p.w=width(p.text,fm)+pad;
        p.h=28;
        p.lines=null;
        if(p.w<=room) return;
        // A single unusually long card and target can exceed the entire actions column.
        p.w=room;
        p.lines=new ArrayList<>();
        String rest=p.text;
        while(!rest.isEmpty()) {
            int end=fittingPrefix(rest,room-pad,fm);
            if(end==0) break;
            int target=rest.indexOf(" → ");
            if(end<rest.length() && target>0 && target+2<=end) end=target+2;
            p.lines.add(rest.substring(0,end));
            rest=rest.substring(end).trim();
        }
        p.h+=Math.max(0,p.lines.size()-1)*18;
    }
    private void action(Pill p,int y,int size,boolean next) {
        boolean past=p.step>=0 && p.step<s.current;
        int x=p.x, top=y+p.y, cy=top+p.h/2;
        int accent=p.end?0xaecce1:p.color;
        int ink=next?0xffffff:past?MUTED:p.end?0x9ca6b6:p.color==POTION?0xd7f5ee:WHITE;
        if(next) {
            box(x-2,top-2,p.w+4,p.h+4,8,alpha(accent,18),null);
            box(x,top,p.w,p.h,6,alpha(accent,56),color(accent));
        } else if(p.end) {
            Stroke before=g.getStroke();
            g.setStroke(DASHED);
            box(x,cy-13,p.w,26,6,null,alpha(MUTED,100));
            g.setStroke(before);
        } else if(p.color==POTION) {
            box(x,top,p.w,p.h,6,alpha(POTION,23),alpha(POTION,76));
        } else {
            box(x,top,p.w,p.h,6,alpha(0xffffff,11),alpha(0xffffff,24));
        }
        int offset=16;
        if(next) {
            g.setColor(color(accent));
            g.fillPolygon(new int[]{x+7,x+13,x+7},new int[]{cy-5,cy,cy+5},3);
            offset=18;
        } else if(p.end) {
            // Return arrow without relying on a font-specific glyph.
            g.setColor(color(ink));
            g.drawPolyline(new int[]{x+18,x+18,x+8,x+11,x+8,x+11},
                    new int[]{cy-4,cy+1,cy+1,cy-2,cy+1,cy+4},6);
            offset=23;
        } else if(p.color!=POTION) {
            int bar=past?MUTED:p.color;
            box(x+7,cy-7,3,14,2,bar,bar);
        }
        if(p.color==POTION) {
            bottle(x+(next?16:7),cy,POTION);
            offset=next?33:24;
        }
        FontMetrics fm=metrics(size,next);
        if(p.lines==null) runs(p.text,fm,x+offset,cy,ink,ink);
        else for(int i=0;i<p.lines.size();i++) runs(p.lines.get(i),fm,x+offset,top+14+18*i,ink,ink);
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
        int size=w<700?13:14, flow=w<700?10:16;
        int left=104, gap=w<700?8:15;
        int[] widths=new int[4];
        FontMetrics statsFont=metrics(14,true), titleFont=metrics(size,true);
        for(Turn t:s.turns) {
            left=Math.max(left,40+width(t.title,titleFont));
            for(int j=0;j<widths.length;j++)
                widths[j]=Math.max(widths[j],statWidth(t.columns[j],statsFont));
        }
        int statsRight=w-30, statsLeft=statsRight;
        for(int width:widths) if(width>0) statsLeft-=width+gap;
        boolean hasStats=statsLeft!=statsRight;
        if(hasStats) statsLeft-=6;
        int end=statsLeft-(hasStats?10:0);
        int focus=0, focusHeight=28;
        for(int i=0;i<n;i++) {
            Turn row=s.turns.get(i);
            int x=left, py=8, lineHeight=28;
            for(Pill p:row.pills) {
                measureAction(p,size,end-left);
                if(x+p.w>end) {
                    x=left;
                    py+=lineHeight+6;
                }
                lineHeight=p.h;
                p.x=x; p.y=py; x+=p.w+flow;
                if(p.step>=0 && p.step<=s.current) {
                    active=i;
                    focus=y+py;
                    focusHeight=p.h;
                }
            }
            heights[i]=py+lineHeight+8;
            y+=heights[i]+8;
        }
        maxScroll=Math.max(0,y-8-view);
        int margin=Math.max(0,Math.min(16,(view-focusHeight)/2));
        int scroll=Math.max(0,Math.min(maxScroll,s.scroll<0?focus-margin:s.scroll));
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
                if(current) {
                    box(12,y,w-32,rh,8,new GradientPaint(12,y,alpha(BLUE,36),w-20,y,color(0x1b1f27)),
                            color(0x3a566b));
                    box(20,y+9,3,rh-18,2,BLUE,BLUE);
                } else surface(12,y,w-32,rh);
                // A wrapped turn may be taller than the viewport. Keep its label
                // and statistics alongside the visible actions as the user scrolls.
                int visibleTop=Math.max(y,top), visibleBottom=Math.min(y+rh,top+view);
                int mid=visibleBottom-visibleTop>=36?(visibleTop+visibleBottom)/2:y+rh/2;
                int titleInk=current?0x7ac0eb:0xc4ccd8;
                label(t.title,32,mid,left-40,metrics(size,current),titleInk,titleInk,0);
                if(hasStats) {
                    box(statsLeft,mid-14,statsRight-statsLeft,28,6,alpha(0,51),alpha(0xffffff,13));
                    int x=statsLeft+gap/2+3;
                    for(int j=0;j<widths.length;j++) {
                        if(widths[j]==0) continue;
                        stat(t.columns[j],x,mid,statsFont);
                        x+=widths[j]+gap;
                    }
                }
                for(Pill p:t.pills) {
                    if(y+p.y+p.h<=top+4 || y+p.y>=top+view-4) continue;
                    if(p.x>left) {
                        int cx=p.x-flow/2, cy=y+p.y+14;
                        g.setColor(color(0x556070));
                        g.drawPolyline(new int[]{cx-2,cx+1,cx-2},new int[]{cy-3,cy,cy+3},3);
                    }
                    action(p,y,size,p.step==s.current && current);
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
        toggle(id,label,y,on,enabled,80);
    }
    private void toggle(String id,String label,int y,boolean on,boolean enabled,int x) {
        text(label,14,y+17,64,14,enabled?WHITE:MUTED,0);
        box(x,y+7,38,20,10,on?BLUE:BORDER,enabled && s.hover.equals(id)?WHITE:BORDER);
        box(x+(on?21:3),y+10,14,14,7,enabled?WHITE:MUTED,enabled?WHITE:MUTED);
        if(enabled) hit(id,12,y,x+30,34);
    }
    private void command(String id,String name,int x,int cy,int w,boolean enabled) {
        boolean turn=id.equals("turn"), battle=id.equals("battle");
        boolean warning=id.equals("halt") || id.equals("stop");
        boolean primary=turn || battle || id.equals("halt");
        boolean hover=enabled && id.equals(s.hover);
        int h=primary?40:32;
        int ink=warning?0xff9898:turn?0xc9f7e8:battle?0xd0ecff:0xd8dee8;
        int fill=warning?RED:turn?0x48a88c:battle?BLUE:0xffffff;
        int opacity=warning?39:turn?46:battle?41:13;
        Color border=warning?alpha(RED,165):turn?alpha(0x60ccaa,133):
                battle?alpha(0x6eb3de,122):alpha(0xffffff,28);
        box(x,cy-h/2,w,h,8,enabled?alpha(fill,opacity+(hover?23:0)):color(SURFACE),
                enabled?border:color(LINE));
        if(!enabled) ink=MUTED;
        label(name,x+4,cy,w-8,metrics(14,primary && enabled),ink,ink,1);
        if(enabled) hit(id,x,cy-h/2,w,h);
    }
    private void footer(int w,int h) {
        int cy=s.collapsed?103:h-69;
        // Reserve the sprite's full footprint even while it is hidden.
        int right=s.collapsed?w-14:BattleAvatar.left(w)-12;
        int pad=Math.min(32,12+Math.max(0,right-464)/12);
        int aux=118+2*pad;
        int searchWidth=Math.min(132,88+Math.max(0,right-464)/5);
        int execute=aux+searchWidth+2*pad;
        int span=Math.min(352,right-execute);
        g.setColor(alpha(0xffffff,20));
        g.fillRect(118+pad,cy-31,1,62);
        g.fillRect(execute-pad,cy-31,1,62);
        toggle("autoSearch","自动搜索",cy-37,s.autoSearch,true);
        toggle("autoPlay","自动执行",cy+3,s.autoPlay,s.autoSearch && !s.settling);
        boolean refine=s.hasPlan && s.refine && !s.paused && s.ready && !s.play && !s.settling;
        boolean editable=!s.play && !s.settling;
        if(s.search) command("stop","停止搜索",aux,cy,searchWidth,true);
        else {
            boolean two=s.hasPlan && (s.paused || refine);
            int first=two?cy-20:cy;
            if(!s.hasPlan || s.paused)
                command("search",s.paused?"继续搜索":"开始搜索",aux,first,searchWidth,editable);
            if(s.hasPlan) command("restart","重新搜索",aux,s.paused?cy+20:first,searchWidth,editable);
            if(refine) command("refine","继续优化",aux,cy+20,searchWidth,true);
        }
        if(s.play) command("halt","停止执行",execute,cy,span,true);
        else {
            int turnWidth=(span-10)/2-7;
            command("turn","执行本回合",execute,cy,turnWidth,s.ready && !s.settling);
            command("battle","执行本场战斗",execute+turnWidth+10,cy,span-turnWidth-10,s.ready && !s.settling);
        }
        if(s.collapsed) return;
        String heap="堆内存  "+s.memory+" / "+s.limit+" MB";
        FontMetrics fm=metrics(13,false);
        int start=26+runs(heap,fm,14,h-17,0x8e99ab,0xb5c2d2);
        int track=Math.min(300,right-start);
        double ratio=Math.min(1.0,(double)s.memory/Math.max(1,s.limit));
        int used=(int)Math.round(track*ratio);
        int fill=ratio>=.9?RED:ratio>=.75?GOLD:0x597b96;
        box(start,h-19,track,4,2,alpha(0xffffff,23),null);
        if(used>0) box(start,h-19,used,4,2,fill,fill);
        if(s.showAvatar) {
            int x=BattleAvatar.left(w)+BattleAvatar.SIZE/2, y=BattleAvatar.top(h)+44;
            g.setPaint(new RadialGradientPaint(x,y,46,new float[]{0,1},
                    new Color[]{alpha(BLUE,41),alpha(BLUE,0)}));
            g.fillRect(x-46,y-46,92,92);
        }
    }
    private static final int[] SECONDS=Budget.secondsOptions();
    private static final int[] MODES={0,1,2};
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
                || id.startsWith("slot") && bottleSelector(id);
    }
    static String choiceLabel(String id,int value) {
        if(id.equals("mode")) return sts1solver.search.QuickSession.Mode.values()[value].label;
        if(id.equals("seconds")) return value==0?"不限":value+" 秒";
        if(id.equals("pace")) return value==AutoPace.IMMEDIATE?"立即":value+" ms";
        if(id.startsWith("slot")) return PotionPolicy.label(PotionPolicy.Mode.values()[value]);
        return value+" HP";
    }
    private void budget(String id,int value,int x,int y,int w,boolean enabled,boolean negative) {
        int side=Math.min(32,(w-24)/2);
        box(x,y,w,34,6,enabled?RAISED:SURFACE,enabled?BORDER:LINE);
        text(Integer.toString(value),x+side,y+17,w-2*side,14,enabled?WHITE:MUTED,1);
        for(int delta:new int[]{-1,1}) {
            int next=value+delta;
            boolean active=enabled && (negative ? next>=-99 && next<=0 : next>=0 && next<=99);
            int left=delta<0?x:x+w-side;
            String key="step:"+id+":"+next;
            if(active) {
                hit(key,left,y,side,34);
                if(key.equals(s.hover)) box(left,y,side,34,6,HOVER,BLUE);
            }
            int cx=left+side/2;
            g.setColor(color(active?BLUE:LINE));
            g.fillRect(cx-5,y+16,10,2);
            if(delta>0) g.fillRect(cx-1,y+12,2,10);
        }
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
        int n=Math.min(8,choices.length), stride=h<384?24:28;
        int height=n*stride+8, top=anchorY+36;
        if(top+height>h-8) top=anchorY-height-2;
        if(top<8) {
            // Compact panels can fit all presets when the list opens beside the control.
            top=Math.max(8,Math.min(h-height-8,anchorY-height/2));
            if(anchorX>=menuWidth+16) anchorX-=menuWidth+5;
            else if(anchorX+2*menuWidth+5<=SIDE-GAP-8) anchorX+=menuWidth+5;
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
        text("求解模式",16,77,w-148,14,WHITE,0);
        select("mode",s.mode,MODES,x,60,110,!s.play && !s.settling);
        text("搜索时限",16,125,w-148,14,WHITE,0);
        select("seconds",s.seconds,SECONDS,x,108,110,true);
        text("出牌间隔",16,173,w-148,14,WHITE,0);
        select("pace",s.pace,AutoPace.PROFILE_MS,x,156,110,true);
        toggle("avatar","显示头像",204,s.showAvatar,true,w-54);
        text("诊断日志",16,269,w-148,14,WHITE,0);
        button("export",s.export,x,252,110,!s.export.equals("导出中…"));
        // The time menus would leave the bottom control clipped behind them.
        if("seconds".equals(menu) || "pace".equals(menu)) return;
        g.setColor(alpha(0xffffff,18));
        g.fillRect(14,296,w-28,1);
        starButton(w);
    }
    private static int mix(int a,int b,float t) {
        return Math.round(a+(b-a)*t);
    }
    private static Color blend(int from,int to,float t,int alphaValue) {
        int r=mix((from>>16)&0xff,(to>>16)&0xff,t);
        int gr=mix((from>>8)&0xff,(to>>8)&0xff,t);
        int b=mix(from&0xff,to&0xff,t);
        return new Color(r,gr,b,Math.max(0,Math.min(255,alphaValue)));
    }
    private void starButton(int w) {
        boolean hover="repository".equals(s.hover) && s.dropdown.isEmpty();
        float raw=s.starGlow>=0f?Math.max(0f,Math.min(1f,s.starGlow)):(hover?1f:0f);
        float p=1f-(1f-raw)*(1f-raw)*(1f-raw);
        int bx=14, by=304, bw=w-28, bh=34, cy=by+bh/2;
        Color fill=p<=0.01f?alpha(0xffffff,6):blend(0x1f242d,0x3a3019,p,Math.round(140+50*p));
        Color stroke=p<=0.01f?alpha(0xffffff,22):blend(0x3b4350,0xffd568,p,Math.round(90+110*p));
        box(bx,by,bw,bh,8,fill,stroke);
        hit("repository",bx,by,bw,bh);
        String prompt=s.linkFailed?"无法打开浏览器":"喜欢的话，点个 Star 吧";
        FontMetrics fm=metrics(13,false);
        int textW=fm.stringWidth(prompt);
        float centerX=bx+bw/2f;
        float targetStarX=bx+(bw-(22+textW))/2f+8f;
        float shift=s.linkFailed?1f:p;
        float starX=centerX+(targetStarX-centerX)*shift;
        float outer=8.2f+1.5f*p, inner=outer*0.44f;
        if(p>0.01f) {
            float halo=15f+11f*p;
            g.setPaint(new RadialGradientPaint(starX,cy,halo,new float[]{0f,0.55f,1f},
                    new Color[]{alpha(0xffdf78,Math.round(96*p)),alpha(0xd6a34c,Math.round(32*p)),alpha(0xd6a34c,0)}));
            g.fillOval(Math.round(starX-halo),Math.round(cy-halo),Math.round(halo*2),Math.round(halo*2));
        }
        Path2D.Double star=new Path2D.Double();
        for(int i=0;i<10;i++) {
            double rad=Math.toRadians(-90+i*36);
            double r=(i&1)==0?outer:inner;
            double px=starX+Math.cos(rad)*r, py=cy+Math.sin(rad)*r;
            if(i==0) star.moveTo(px,py); else star.lineTo(px,py);
        }
        star.closePath();
        if(p>0.01f) {
            int fillA=Math.round(255*p);
            g.setPaint(new GradientPaint(starX,cy-outer,alpha(0xfff2ad,fillA),starX,cy+outer,alpha(0xe0a236,fillA)));
            g.fill(star);
        }
        Stroke prev=g.getStroke();
        g.setStroke(new BasicStroke(1.45f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        g.setColor(blend(0x8e99ab,0xffe484,p,255));
        g.draw(star);
        if(p>0.12f) {
            float sp=(p-0.12f)/0.88f;
            g.setStroke(new BasicStroke(1.2f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            g.setColor(alpha(0xffe894,Math.round(210*sp)));
            for(int i=0;i<4;i++) {
                double rad=Math.toRadians(45+i*90);
                double r0=outer+2.2+1.2*sp, r1=r0+2.8*sp;
                g.drawLine((int)Math.round(starX+Math.cos(rad)*r0),(int)Math.round(cy+Math.sin(rad)*r0),
                        (int)Math.round(starX+Math.cos(rad)*r1),(int)Math.round(cy+Math.sin(rad)*r1));
            }
        }
        g.setStroke(prev);
        float textAlpha=s.linkFailed?1f:Math.max(0f,(p-0.15f)/0.85f);
        if(textAlpha>0.02f) {
            int tx=Math.round(starX+outer+7f);
            int base=cy+(fm.getAscent()-fm.getDescent())/2;
            g.setFont(fm.getFont());
            g.setColor(alpha(s.linkFailed?GOLD:0xffe599,Math.round(245*textAlpha)));
            g.drawString(prompt,tx,base);
        }
    }
    private void potions(int w,int h) {
        boolean editable=!s.play && !s.settling;
        int rows=Math.max(1,(h-90)/65);
        maxSide=Math.max(0,s.bottles.size()-rows);
        int start=Math.min(s.sideScroll,maxSide);
        for(int i=start;i<Math.min(s.bottles.size(),start+rows);i++) {
            int y=58+(i-start)*65;
            Bottle bottle=s.bottles.get(i);
            box(12,y,w-24,61,6,SURFACE,LINE);
            text("槽 "+(i+1)+"   "+(bottle==null?"空":bottle.name),20,y+(bottle==null?30:13),
                    w-40,14,bottle==null?MUTED:WHITE,0);
            if(bottle==null) continue;
            boolean smart=bottle.mode==PotionPolicy.Mode.SMART;
            select("slot"+(i+1),bottle.mode.ordinal(),MODES,18,y+23,80,editable);
            text("预期省血",104,y+40,60,13,smart?SOFT:MUTED,0);
            budget("hp"+(i+1),bottle.hp,168,y+23,86,editable && smart,false);
        }
        if(maxSide>0)
            text("滚轮查看更多药水    "+(start+1)+" / "+s.bottles.size(),14,h-15,w-28,13,MUTED,0);
    }
    private void growth(int w,int h) {
        boolean editable=!s.play && !s.settling;
        int count=Integer.bitCount(s.owned);
        text("本场相关 "+count+" / "+SOURCES.length,92,29,110,13,count>0?GREEN:MUTED,1);
        text("收益来源",16,69,86,13,SOFT,0);
        text("普通",101,69,76,13,SOFT,1);
        text("升级 +",183,69,76,13,SOFT,1);
        int rows=Math.max(1,(h-126)/46);
        maxSide=Math.max(0,SOURCES.length-rows);
        int start=Math.min(s.sideScroll,maxSide),index=0;
        // Active encounters, cards and relics share one scrollable list.
        for(int group=0;group<2;group++) for(Source source:SOURCES) {
            boolean owned=s.owns(source);
            if(owned!=(group==0)) continue;
            int row=index++-start;
            if(row<0 || row>=rows) continue;
            int y=82+row*46;
            box(10,y,w-22,43,6,owned?0x192f2a:SURFACE,owned?0x38634e:LINE);
            if(owned) box(11,y+6,3,31,1,GREEN,GREEN);
            text(source.label,19,y+13,84,14,owned?0x91e0ad:SOFT,0);
            text(source.effect,19,y+31,84,11,owned?0x9bbfac:MUTED,0);
            budget(source.key(false),s.growth.hp(source,false),101,y+5,source.card()?74:154,editable,source.encounter());
            if(source.card()) budget(source.key(true),s.growth.hp(source,true),181,y+5,74,editable,false);
        }
        if(maxSide>0) {
            int track=rows*46-3,thumb=track*rows/SOURCES.length;
            box(w-7,82,3,track,1,LINE,LINE);
            box(w-7,82+(track-thumb)*start/maxSide,3,thumb,1,MUTED,MUTED);
        }
        text("−5 表示愿多付 5 HP 避免该损失",14,h-31,w-28,12,SOFT,0);
        text(maxSide>0?"绿色为本场相关   ·   滚轮查看更多":"绿色为本场相关",14,h-13,w-28,12,MUTED,0);
    }
    private void sidebar(int w,int h) {
        panel(w,h);
        hit("sidebar",0,0,w,h);
        boolean pot=s.side.equals("potion");
        boolean config=s.side.equals("settings");
        text(config?"设置":pot?"药水策略":"局外收益",14,29,172,16,WHITE,0);
        tool("close","关闭",w-66,54,0);
        if(config) settings(w,h);
        else if(pot) potions(w,h);
        else growth(w,h);
    }
}
