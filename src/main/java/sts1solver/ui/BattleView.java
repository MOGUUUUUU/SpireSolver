package sts1solver.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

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
    static class State {
        int width=820, height=440, scroll, sideScroll, current, memory, limit, opacity=96;
        boolean collapsed, search, play, settling, ready, autoSearch, autoPlay, won, paused, refine, hasPlan, canCopy, copied, guide;
        String side="", hover="", outcome="", status="", message="", details="", seconds="", pace="", notice="";
        List<Turn> turns = new ArrayList<>();
        List<String> items = new ArrayList<>();
    }
    static final class Turn {
        final String title, stats;
        final List<Pill> pills = new ArrayList<>();
        Turn(String title, String stats) { this.title=title; this.stats=stats; }
        Turn add(String text, int color, int step) {
            pills.add(new Pill(text,color,step));
            return this;
        }
    }
    private static final class Pill {
        final String text;
        final int color, step;
        int x,y,w;
        Pill(String text,int color,int step) { this.text=text; this.color=color; this.step=step; }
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
    int maxScroll, maxSide, actualScroll;
    private int origin;
    BattleView(State state) {
        s=state;
        int w=s.width, h=s.height;
        image=new BufferedImage(w+(s.side.isEmpty()?0:SIDE),h,BufferedImage.TYPE_INT_ARGB);
        g=image.createGraphics();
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
            sidebar(SIDE-GAP,h);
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
    private void text(String str,int x,int cy,int w,int size,int tint,int align) {
        if(str.isEmpty() || w<10) return;
        FontMetrics fm=metrics(size);
        if(fm.stringWidth(str)>w) {
            int i=0;
            while(i<str.length() && fm.stringWidth(str.substring(0,i+1)+"…")<=w) i++;
            str=str.substring(0,i)+"…";
        }
        g.setColor(color(tint));
        g.drawString(str,x+(w-fm.stringWidth(str))*align/2,cy+(fm.getAscent()-fm.getDescent())/2);
    }
    private void button(String id,String name,int x,int y,int w,boolean enabled) {
        boolean selected=id.equals(s.side);
        boolean hover=enabled && id.equals(s.hover);
        boolean stop=id.equals("stop") || id.equals("halt");
        box(x,y,w,34,6,!enabled?SURFACE:hover?HOVER:selected?0x233949:RAISED,
            !enabled?LINE:stop?RED:hover||selected?BLUE:BORDER);
        text(name,x+4,y+17,w-8,14,!enabled?MUTED:stop?RED:selected?BLUE:WHITE,1);
        if(enabled) hit(id,x,y,w,34);
    }
    private void header(int w) {
        hit("drag",0,0,w,54);
        text("尖塔求解",14,29,w-340,16,WHITE,0);
        button("potion","药水",w-324,12,54,true);
        button("growth","成长",w-262,12,54,true);
        button("relic","遗物",w-200,12,54,true);
        button("settings","设置",w-138,12,54,true);
        button("fold",s.collapsed?"展开":"收起",w-76,12,64,true);
        box(12,55,w-24,1,0,BORDER,BORDER);
    }
    private void body(int w,int h) {
        box(12,65,w-24,36,6,SURFACE,LINE);
        text("当前路线摘要",22,83,120,14,WHITE,0);
        text(s.outcome,142,83,w-166,14,s.won?GREEN:s.search?SOFT:GOLD,2);
        routes(w,h-292);
        int y=h-174;
        box(12,y,w-24,51,6,SURFACE,LINE);
        box(22,y+7,82,23,4,RAISED,LINE);
        text(s.status,22,y+18,82,13,s.search?BLUE:s.won?GREEN:GOLD,1);
        text(s.message,116,y+18,w-142,15,WHITE,0);
        text(s.notice.isEmpty()?s.details:s.notice,24,y+38,w-48,13,s.notice.isEmpty()?SOFT:GOLD,0);
        box(12,h-115,w-24,1,0,BORDER,BORDER);
    }
    private void routes(int w,int view) {
        int top=110, end=w-(w>=700?238:182), y=0;
        hit("routes",12,top,w-24,view);
        if(s.turns.isEmpty()) {
            text(s.search?"正在搜索整场路线…":"等待搜索结果",12,top+view/2,w-24,14,MUTED,1);
            return;
        }
        int n=s.turns.size(), active=-1;
        int[] heights=new int[n];
        int focus=0;
        FontMetrics fm=metrics(14);
        for(int i=0;i<n;i++) {
            Turn row=s.turns.get(i);
            int x=104, py=8;
            for(Pill p:row.pills) {
                p.w=Math.min(end-104,fm.stringWidth(p.text)+26);
                if(x+p.w>end) {x=104;py+=34;}
                p.x=x; p.y=py; x+=p.w+6;
                if(p.step>=0 && p.step<=s.current) {
                    active=i;
                    focus=y+py;
                }
            }
            heights[i]=py+36;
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
                text(t.title,32,y+rh/2,70,14,current?BLUE:WHITE,0);
                text(t.stats,end+5,y+rh/2,w-end-35,13,SOFT,2);
                for(Pill p:t.pills) {
                    boolean next=p.step==s.current && current;
                    boolean past=p.step>=0 && p.step<s.current;
                    int py=y+p.y;
                    box(p.x,py,p.w,28,4,next?0x343133:RAISED,next?GOLD:current?BORDER:LINE);
                    box(p.x+8,py+7,3,14,0,past?MUTED:p.color,past?MUTED:p.color);
                    text(p.text,p.x+16,py+14,p.w-21,14,next?0xffdf7a:past?MUTED:WHITE,0);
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
            text(s.status,396,y+16,w-412,13,s.won?GREEN:BLUE,2);
            return;
        }
        int used=Math.min(w-254,(int)((long)(w-254)*s.memory/Math.max(1,s.limit)));
        text("游戏堆内存   "+s.memory+" / "+s.limit+" MB",14,h-16,216,13,SOFT,0);
        box(230,h-20,w-254,8,4,RAISED,RAISED);
        if(used>0) box(230,h-20,used,8,4,BLUE,BLUE);
    }
    private void settings(int w,int h) {
        String[] titles={"搜索时限","出牌间隔","面板不透明度","面板位置及尺寸","当前路线","游戏内出牌指引"};
        String[] labels={s.seconds,s.pace,s.opacity+"%","恢复默认",s.copied?"已复制":"复制路线",s.guide?"已开启":"已关闭"};
        String[] ids={"seconds","pace","opacity","reset","copy","guide"};
        int stride=Math.min(50,(h-102)/ids.length);
        for(int i=0;i<ids.length;i++) {
            int y=62+i*stride;
            box(12,y,w-24,40,6,SURFACE,LINE);
            text(titles[i],20,y+20,w-150,14,WHITE,0);
            button(ids[i],labels[i],w-126,y+3,110,i!=4 || s.canCopy && !s.search);
        }
        text("点击数值切换档位。",14,h-30,w-28,13,SOFT,0);
        text("时限从下次搜索生效，首领战翻倍。",14,h-13,w-28,13,SOFT,0);
    }
    private void sidebar(int w,int h) {
        panel(w,h);
        hit("sidebar",0,0,w,h);
        boolean pot=s.side.equals("potion");
        boolean config=s.side.equals("settings");
        text(config?"设置":pot?"药水策略":s.side.equals("relic")?"当前遗物":"成长收益",14,29,172,16,WHITE,0);
        button("close","关闭",w-66,12,54,true);
        box(12,55,w-24,1,0,BORDER,BORDER);
        if(config) {
            settings(w,h);
            return;
        }
        int rows=(h-100)/42;
        maxSide=Math.max(0,s.items.size()-rows);
        int start=Math.min(s.sideScroll,maxSide);
        for(int i=start;i<Math.min(s.items.size(),start+rows);i++) {
            int y=66+(i-start)*42;
            if(pot) button("slot"+i,s.items.get(i),12,y,w-24,!s.play && !s.settling);
            else text(s.items.get(i),16,y+17,w-32,14,SOFT,0);
        }
        text(maxSide>0?"滚轮查看更多  "+(start+1)+" / "+s.items.size():pot?"点击切换策略，重新搜索后生效":"",14,h-20,w-28,13,MUTED,0);
    }
}
