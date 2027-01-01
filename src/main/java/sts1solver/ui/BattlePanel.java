package sts1solver.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.ImageMaster;
import com.megacrit.cardcrawl.helpers.input.InputHelper;
import sts1solver.Gameplay;
import sts1solver.SolverMod;
import sts1solver.diag.BugReport;
import sts1solver.search.Action;
import sts1solver.search.CombatObjective;
import sts1solver.fast.vanilla.GrowthPolicy;
import sts1solver.fast.vanilla.GrowthPolicy.Source;
import sts1solver.search.Solver;
import sts1solver.util.Log;

import java.awt.image.DataBufferInt;
import java.io.*;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Properties;

/** Adapts the current verified engine route and the live controls to the STS1 overlay. */
public final class BattlePanel {
    private static final BattleView.State s=new BattleView.State();
    private static final BattleAvatar avatar=new BattleAvatar();
    private static BattleView view;
    private static Texture texture;
    private static Pixmap pixels;
    private static final BattleBounds geometry=new BattleBounds();
    private static int mouseX, mouseY;
    private static String drag="", queued="";
    private static long noticeUntil, nextRefresh, nextOwnershipCheck, starAnimAt;
    private static String changedPolicy="";
    private static boolean loaded, changed=true, captured;
    private static Solver.Result lastPlan, lastVerified, displayed;
    private static int lastStep=-1, lastPreview;
    private static float scale=1;

    private BattlePanel() {}
    private static long retryAt;
    public static boolean collapsed() { return s.collapsed; }
    public static void clearCaches() {
        drag=queued=s.hover="";
        noticeUntil=0;
        starAnimAt=0;
        s.starGlow=0f;
        s.scroll=-1;
        s.closeMenu();
        lastPlan=lastVerified=displayed=null;
        view=null;
        changed=true;
    }
    public static boolean guiding() { return s.guide && s.ready && view!=null; }
    static boolean hovered() { return !s.hover.isEmpty(); }
    private static File prefs() { return new File(SolverMod.dir(),"panel.properties"); }
    private static int clamp(int i,int min,int max) { return Math.max(min,Math.min(max,i)); }
    private static int number(Properties p,String key,int def) {
        try { return Integer.parseInt(p.getProperty(key)); }
        catch(NumberFormatException e) { return def; }
    }
    private static void load() {
        loaded=true;
        if(!prefs().isFile()) return;
        Properties p=new Properties();
        try(InputStream in=new FileInputStream(prefs())) {
            p.load(in);
            CombatObjective.setGrowth(new GrowthPolicy(p));
            Gameplay.selectMode(sts1solver.search.QuickSession.Mode.values()[clamp(number(p,"mode",0),0,2)]);
            geometry.preferredX=number(p,"x",24); geometry.preferredY=number(p,"y",24);
            geometry.preferredWidth=number(p,"width",0); geometry.preferredHeight=number(p,"height",440);
            s.opacity=clamp(number(p,"opacity",96),60,100);
            s.guide=Boolean.parseBoolean(p.getProperty("guide"));
            s.showAvatar=Boolean.parseBoolean(p.getProperty("showAvatar","true"));
            s.collapsed=Boolean.parseBoolean(p.getProperty("collapsed"));
            Gameplay.setAutoSearch(Boolean.parseBoolean(p.getProperty("autoSearch","true")));
            Gameplay.setAutoExecute(Boolean.parseBoolean(p.getProperty("autoExecute","false")));
        } catch(IOException | IllegalArgumentException e) { Log.warn("panel settings: "+e); }
    }
    private static void save() {
        Properties p=new Properties();
        p.setProperty("x",""+geometry.preferredX); p.setProperty("y",""+geometry.preferredY);
        p.setProperty("width",""+geometry.preferredWidth); p.setProperty("height",""+geometry.preferredHeight);
        p.setProperty("opacity",""+s.opacity);
        CombatObjective.growth().save(p);
        p.setProperty("mode",""+Gameplay.mode().ordinal());
        p.setProperty("guide",""+s.guide);
        p.setProperty("showAvatar",""+s.showAvatar);
        p.setProperty("collapsed",""+s.collapsed);
        p.setProperty("autoSearch",""+Gameplay.autoSearch());
        p.setProperty("autoExecute",""+Gameplay.autoExecute());
        try(OutputStream out=new FileOutputStream(prefs())) { p.store(out,"SpireSolver"); }
        catch(IOException e) { Log.warn("panel save: "+e); }
    }
    private static void bounds() {
        scale=BattleBounds.scale(Settings.WIDTH,Settings.HEIGHT,Settings.scale);
        if(s.collapsed) { s.side=""; s.closeMenu(); }
        geometry.fit((int)(Settings.WIDTH/scale),(int)(Settings.HEIGHT/scale),s.collapsed,!s.side.isEmpty());
        changed|=geometry.width!=s.width || geometry.height!=s.height;
        s.width=geometry.width;
        s.height=geometry.height;
    }
    private static int mx() { return (int)(InputHelper.mX/scale); }
    private static int my() { return (int)((Settings.HEIGHT-InputHelper.mY)/scale); }
    private static String hit() {
        return view==null?"":view.at(mx()-geometry.x,my()-geometry.y);
    }
    // InputHelper.updateFirst runs before the room sees a click. Only dispatch commands
    // on post-update, after STS has finished its own actions and the mirror is detached.
    static void capture() {
        if(captured && InputHelper.justReleasedClickLeft) {
            captured=false;
            InputHelper.justReleasedClickLeft=false;
        }
        if(view==null || !PhaseGate.hot() ||
                !Gameplay.showBattlePanel()) return;
        String id=hit();
        if(!s.dropdown.isEmpty() && id.isEmpty()) id="dismiss";
        if(!id.isEmpty() && InputHelper.justClickedLeft) {
            queued=id;
            captured=true;
            InputHelper.justClickedLeft=false;
        }
    }
    public static void scroll(int rows) {
        if(view==null) return;
        s.scroll=clamp((s.scroll<0?view.actualScroll:s.scroll)+rows*52,0,view.maxScroll);
        changed=true;
    }
    public static void follow() { s.scroll=-1; changed=true; }
    public static void update() {
        if(System.currentTimeMillis()<retryAt) return;
        try {
            if(!loaded) load();
            if(!Gameplay.showBattlePanel()) {
                drag=queued="";
                noticeUntil=0;
                s.closeMenu();
                if(texture!=null || pixels!=null || view!=null) { dispose(); view=null; lastPlan=lastVerified=displayed=null; changed=true; }
                return;
            }
            bounds();
            String id=hit();
            if(!id.equals(s.hover)) {s.hover=id;changed=true;}
            if(!drag.isEmpty()) {
                geometry.drag(drag,mx()-mouseX,my()-mouseY,!s.side.isEmpty());
                bounds();
                if(!InputHelper.isMouseDown) { drag=""; save(); }
            }
            if(id.equals("routes") || id.equals("sidebar") || BattleView.selector(id) ||
                    id.startsWith("step:") || !s.dropdown.isEmpty()) {
                int delta=InputHelper.scrolledDown?1:InputHelper.scrolledUp?-1:0;
                if(delta!=0) {
                    if(!s.dropdown.isEmpty()) s.menuScroll=clamp(view.menuStart+delta*3,0,view.maxMenu);
                    else if(id.equals("routes")) scroll(delta);
                    else s.sideScroll=clamp(s.sideScroll+delta,0,view.maxSide);
                    InputHelper.scrolledDown=InputHelper.scrolledUp=false;
                    changed=true;
                }
            }
            if(!queued.isEmpty() || (!id.isEmpty() && InputHelper.justClickedLeft)) {
                String action=queued.isEmpty()?id:queued;
                queued="";
                InputHelper.justClickedLeft=false;
                activate(action);
                bounds();
                changed=true;
            }
        } catch(Throwable t) { fail(t); }
    }
    private static String bottleId(String id) {
        if(!BattleView.bottleSelector(id)) return "";
        int i=Integer.parseInt(id.substring(id.startsWith("hp")?2:4))-1;
        if(i<0 || i>=s.bottles.size() || s.bottles.get(i)==null) return "";
        return s.bottles.get(i).id;
    }
    private static void choose(String id,String expectedId,int value) {
        switch(id) {
            case "mode":
                if(Gameplay.selectMode(sts1solver.search.QuickSession.Mode.values()[value])) {
                    changedPolicy="求解模式";
                    noticeUntil=System.currentTimeMillis()+3500;
                    save();
                }
                break;
            case "seconds": Budget.write(value,Budget.nodes()); break;
            case "pace": AutoPace.write(value); break;
            default:
                if(id.startsWith("growth.")) {
                    if(Gameplay.selectGrowth(id,value)) {
                        changedPolicy="成长预算";
                        noticeUntil=System.currentTimeMillis()+3500;
                        save();
                    }
                    break;
                }
                boolean hp=id.startsWith("hp");
                int row=Integer.parseInt(id.substring(hp?2:4));
                if(Gameplay.selectPotion(row,expectedId,hp,value)) {
                    changedPolicy="药水策略";
                    noticeUntil=System.currentTimeMillis()+3500;
                }
        }
    }
    private static void activate(String id) {
        String open=s.dropdown, expectedId=s.menuBottle;
        s.closeMenu();
        if(BattleView.selector(id)) {
            if(!id.equals(open)) {
                s.dropdown=id;
                s.menuBottle=bottleId(id);
            }
            return;
        }
        if(id.startsWith("step:")) {
            String[] parts=id.split(":");
            if(parts.length==3 && open.isEmpty() && !s.play && !s.settling)
                choose(parts[1],bottleId(parts[1]),Integer.parseInt(parts[2]));
            return;
        }
        if(id.startsWith("pick:")) {
            String[] parts=id.split(":");
            if(parts.length==3 && parts[1].equals(open)) choose(open,expectedId,Integer.parseInt(parts[2]));
            return;
        }
        switch(id) {
            case "drag": case "right": case "bottom": case "size":
                drag=id; mouseX=mx(); mouseY=my(); geometry.beginDrag();
                break;
            case "potion": case "growth": case "settings": case "close":
                s.side=id.equals("close") || id.equals(s.side)?"":id;
                s.sideScroll=0;
                s.collapsed=false; break;
            case "fold": s.collapsed=!s.collapsed; s.side=""; save(); break;
            case "export": BugReport.export(); break;
            case "repository":
                if(!open.isEmpty()) break;
                try {
                    s.linkFailed=!Gdx.net.openURI("https://"+BattleView.REPOSITORY);
                } catch(RuntimeException e) {
                    s.linkFailed=true;
                    Log.warn("Cannot open repository: "+e);
                }
                break;
            case "autoSearch": Gameplay.setAutoSearch(!Gameplay.autoSearch()); save(); break;
            case "avatar": s.showAvatar=!s.showAvatar; save(); break;
            case "autoPlay": Gameplay.setAutoExecute(!Gameplay.autoExecute()); save(); break;
            case "turn": case "battle":
                // Input can be queued before the game thread publishes a new
                // win. Never apply the click to a route we haven't drawn.
                if(displayed==null || displayed!=visibleResult()) break;
                if(id.equals("turn")) Gameplay.executeTurn();
                else Gameplay.executeBattle();
                break;
            case "halt": Gameplay.stopExecution(); save(); break;
            case "stop": Gameplay.stopSearch(); break;
            case "search": Gameplay.startQuickSolve(); follow(); break;
            case "restart": Gameplay.recompute(); follow(); break;
            case "refine": Gameplay.refinePlan(); follow(); break;
        }
    }
    private static int marker(Action a) {
        if(a==null || a.isEndTurn()) return BattleView.MUTED;
        if(a.potionSlot>=0) return BattleView.POTION;
        if("sel".equals(a.kind)) return BattleView.CHOICE;
        AbstractCard card=a.cardId.isEmpty()?null:CardLibrary.getCard(a.cardId);
        if(card==null) return BattleView.BLUE;
        switch(card.type) {
            case ATTACK:return BattleView.ATTACK;
            case POWER:return BattleView.POWER;
            case SKILL:return BattleView.SKILL;
            default:return BattleView.MUTED;
        }
    }
    private static void route(Solver.Result r) {
        s.turns.clear();
        for(RouteRow row:Gameplay.route()) {
            BattleView.Turn t=new BattleView.Turn(row);
            for(int i=0;i<row.size();i++) {
                int step=row.steps.get(i);
                if(r==null || step<0 || step+row.count(i)>r.plan.size()) {
                    t.add(row.pills.get(i),marker(null),step);
                    continue;
                }
                for(int k=step;k<step+row.count(i);k++) {
                    Solver.Step st=r.plan.get(k);
                    String label=st.routeLabel()+Gameplay.autoPlaySuffix(st.action);
                    if(st.action.rngNormalized) label+=" *";
                    t.add(label,marker(st.action),k);
                }
            }
            s.turns.add(t);
        }
    }
    private static void refreshOwnership() {
        s.owned=0;
        com.megacrit.cardcrawl.characters.AbstractPlayer p=com.megacrit.cardcrawl.dungeons.AbstractDungeon.player;
        if(p==null) return;
        for(Source source:Source.values())
            if(!source.encounter() && !source.card() && p.hasRelic(source.id)) s.own(source.id);
        if(AbstractDungeon.getCurrRoom()!=null && AbstractDungeon.getMonsters()!=null)
            for(com.megacrit.cardcrawl.monsters.AbstractMonster enemy:AbstractDungeon.getMonsters().monsters)
                if(!enemy.isDeadOrEscaped()) s.enemy(enemy.id);
        // Include generated cards while they exist. Exhausting a card never
        // removes its permanent copy or makes the highlight depend on success.
        for(com.megacrit.cardcrawl.cards.CardGroup pile:new com.megacrit.cardcrawl.cards.CardGroup[]{
                p.masterDeck,p.hand,p.drawPile,p.discardPile,p.exhaustPile,p.limbo})
            for(AbstractCard card:pile.group) s.own(card.cardID);
    }
    private static Solver.Result visibleResult() {
        return Gameplay.searching()?Gameplay.previewReplay():Gameplay.currentPlan();
    }
    private static void refresh(long now) {
        Solver.Result r=Gameplay.currentPlan();
        Gameplay.SearchFailure failure=Gameplay.searchFailure();
        s.mode=Gameplay.mode().ordinal();
        s.search=Gameplay.searching(); s.play=Gameplay.executing();
        s.settling=Gameplay.awaitingSettlement();
        s.autoSearch=Gameplay.autoSearch(); s.autoPlay=Gameplay.autoExecute();
        s.ready=Gameplay.canExecute();
        s.paused=Gameplay.canResumeSearch();
        s.hasPlan=r!=null || s.paused;
        s.won=!s.search && r!=null && r.win && !r.escaped && r.planVerified && !r.forcedUnsatisfied;
        s.current=s.search?0:Gameplay.currentStep();
        s.refine=s.won && !r.engineSearch && s.current==0 && r.projected>0;
        if(r!=null) noticeUntil=0;
        s.notice=Gameplay.editingPotions()?"调整药水中，稍后继续搜索":
                now>=noticeUntil?"":changedPolicy+(s.search?"已更新，搜索中":s.paused?"已更新，可继续搜索":"已更新，请开始搜索");
        s.noWin=!s.search && r!=null && !s.won;
        s.summary=null; s.outcome=""; s.details=""; s.elapsed="";
        if(s.search) {
            s.status=s.ready?"可执行":"搜索中";
            s.message=Gameplay.searchWorldlines();
            boolean retained=Gameplay.refiningPlan() && r!=null && r.win;
            s.summary=Gameplay.previewSummary();
            s.elapsed="已用 "+Math.max(0,Gameplay.searchElapsed())/1000+" 秒";
            s.details=s.ready?"":Gameplay.previewReplay()!=null || retained && !Gameplay.previewActive()?"已保留校验通过的胜局，继续优化中":
                    s.summary!=null?"当前最佳候选，尚未回放校验":"搜索完成并校验后可执行";
            if(s.summary==null && retained) s.summary=RouteMetrics.replay(r);
            s.outcome=s.summary!=null?s.summary.budget():"正在比较出牌与用药方案";
        } else if(r!=null) {
            s.status=s.play?"执行中":s.ready?(r.provenOptimal?"已最优":"可执行"):
                    s.paused?"已暂停":s.won?"待确认":"求解失败";
            if(s.won) {
                com.megacrit.cardcrawl.characters.AbstractPlayer player=com.megacrit.cardcrawl.dungeons.AbstractDungeon.player;
                s.summary=RouteMetrics.replay(r,player==null?r.startHp:player.currentHealth);
            }
            s.outcome=s.won?s.summary.budget():
                r.escaped?"逃离战斗不计胜利":r.forcedUnsatisfied?"未满足用药策略":"未找到通过校验的获胜路线";
            s.message=s.won?"预计获胜     第 "+Math.min(s.current+1,r.plan.size())+" / "+r.plan.size()+" 步":
                "可调整药水策略或延长搜索时间";
            if(s.paused && r.projected>0 && !s.won)
                s.message="本轮未找到胜局，点「继续搜索」保留进度";
            double ms=r.searchMillis>=0?r.searchMillis:r.millis;
            long nodes=r.searchWork>=0?r.searchWork:Math.max(r.totalNodes,r.nodes)+(long)r.projected;
            String stats=RouteMetrics.worldlines(nodes,ms);
            s.elapsed="已用 "+(long)(Math.max(0,ms)/1000)+" 秒";
            if(s.play) {
                s.details=stats+"    ·    "+s.elapsed;
                s.elapsed="";
            } else {
                if(!s.ready) s.details=s.message;
                s.message=stats;
            }
            if(!s.ready && !s.play && s.won) {
                String status=Gameplay.battleStatus();
                s.message=status.contains("偏离") || status.contains("已变化") ? status : "路线暂不可执行，请等待结算或重新搜索";
            }
            if(!Solver.expandFailures().isEmpty()) s.details+=(s.details.isEmpty()?"":"    ·    ")+"部分分支未展开";
        } else if(failure!=null && !s.paused) {
            s.status="求解失败";
            s.noWin=true;
            s.outcome="未找到通过校验的获胜路线";
            s.message=failure.worldlines;
            s.elapsed=failure.elapsed;
            s.details=failure.message;
        } else {
            s.status=s.paused?"已暂停":"等待搜索";
            s.message=Gameplay.battleStatus().replace("计算","搜索");
            if(s.message.isEmpty()) s.message="从当前局面搜索整场战斗";
            s.details="优先获胜，按局外收益和用药策略比较战损";
        }
        if(s.settling) {
            s.status="等待结算";
            s.message="已停止执行，请手动处理选牌。结算后会核对局面。";
        }
        Solver.Result verified=visibleResult();
        int preview=s.search && verified==null && Gameplay.previewActive()?Gameplay.route().hashCode():0;
        if(r!=lastPlan || verified!=lastVerified || lastStep!=s.current || preview!=lastPreview || s.search!=wasSearching) {
            if(lastPlan!=r || lastStep!=s.current || verified!=lastVerified) s.scroll=-1;
            if(verified!=null || preview!=0) route(verified);
            else s.turns.clear();
            lastVerified=verified;
            lastPlan=r; lastStep=s.current; lastPreview=preview; wasSearching=s.search;
        }
        if(s.side.equals("settings")) {
            s.seconds=Budget.seconds();
            s.pace=AutoPace.profile();
            s.export=BugReport.label();
        }
        s.bottles.clear();
        s.hasPotion=false;
        for(int i=0;i<Gameplay.potionMenuRows();i++) {
            Gameplay.Bottle bottle=Gameplay.bottle(i);
            if(bottle!=null && bottle.mode!=sts1solver.search.PotionPolicy.Mode.DISABLED) s.hasPotion=true;
            if(s.side.equals("potion")) s.bottles.add(bottle);
        }
        // Keep the header indicator current without scanning piles on every hover.
        if(view==null || s.side.equals("growth") || now>=nextOwnershipCheck) {
            refreshOwnership();
            nextOwnershipCheck=now+750;
        }
        switch(s.side) {
            case "growth":
                s.growth=CombatObjective.growth();
                if(s.play || s.settling) s.closeMenu();
                break;
            case "potion":
                if(s.play || s.settling || !s.menuBottle.equals(bottleId(s.dropdown))) s.closeMenu();
                break;
        }
        Runtime rt=Runtime.getRuntime();
        s.memory=(int)((rt.totalMemory()-rt.freeMemory())>>20);
        s.limit=(int)(rt.maxMemory()>>20);
    }
    private static boolean wasSearching;
    private static void upload() {
        int w=view.image.getWidth(),h=view.image.getHeight();
        if(texture==null || texture.getWidth()!=w || texture.getHeight()!=h) {
            dispose();
            pixels=new Pixmap(w,h,Pixmap.Format.RGBA8888);
            texture=new Texture(w,h,Pixmap.Format.RGBA8888);
            texture.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        }
        int[] data=((DataBufferInt)view.image.getRaster().getDataBuffer()).getData();
        for(int i=0;i<data.length;i++) data[i]=Integer.rotateLeft(data[i],8);
        IntBuffer target=pixels.getPixels().order(ByteOrder.BIG_ENDIAN).asIntBuffer();
        target.put(data);
        texture.draw(pixels,0,0);
    }
    private static void dispose() {
        avatar.dispose();
        if(texture!=null) texture.dispose();
        if(pixels!=null) pixels.dispose();
        texture=null; pixels=null;
    }
    static void render(SpriteBatch sb) {
        if(!Gameplay.showBattlePanel() || System.currentTimeMillis()<retryAt) return;
        try {
            bounds();
            long now=System.currentTimeMillis();
            if(s.starGlow<0f) s.starGlow=0f;
            float starTarget="settings".equals(s.side) && "repository".equals(s.hover) && s.dropdown.isEmpty()?1f:0f;
            if(s.starGlow!=starTarget) {
                float dt=starAnimAt==0?0.016f:Math.min(0.05f,Math.max(0.001f,(now-starAnimAt)/1000f));
                float step=dt*(starTarget>s.starGlow?5.5f:6.5f);
                s.starGlow=starTarget>s.starGlow?Math.min(1f,s.starGlow+step):Math.max(0f,s.starGlow-step);
                starAnimAt=now;
                changed=true;
            } else {
                starAnimAt=0;
            }
            if(view==null || changed || now>=nextRefresh || Gameplay.currentPlan()!=lastPlan || visibleResult()!=lastVerified
                    || !s.search && Gameplay.currentStep()!=lastStep || Gameplay.searching()!=s.search || Gameplay.executing()!=s.play
                    || Gameplay.awaitingSettlement()!=s.settling) {
                refresh(now);
                view=new BattleView(s,view==null?null:view.image);
                upload();
                AbstractPlayer player=AbstractDungeon.player;
                BattleAvatar.Hero hero=BattleAvatar.Hero.find(
                        player==null || player.chosenClass==null?null:player.chosenClass.name());
                avatar.select(hero==null?null:hero.clip(s),now);
                nextRefresh=now+(s.search || s.play?180:750);
                changed=false;
            }
            boolean begin=!sb.isDrawing();
            Color old=new Color(sb.getColor());
            if(begin) sb.begin();
            try {
                sb.setColor(Color.WHITE);
                sb.draw(texture,geometry.x*scale,Settings.HEIGHT-(geometry.y+s.height)*scale,
                        texture.getWidth()*scale,texture.getHeight()*scale);
                avatar.draw(sb,(geometry.x+BattleAvatar.left(s.width))*scale,
                        Settings.HEIGHT-(geometry.y+BattleAvatar.top(s.height)+BattleAvatar.SIZE)*scale,scale,now);
                displayed=lastVerified;
            } finally {
                sb.setColor(old);
                if(begin) sb.end();
            }
            if(hovered()) drawCursorRing(sb);
        } catch(Throwable t) { fail(t); }
    }
    private static void fail(Throwable t) {
        retryAt=System.currentTimeMillis()+2000L;
        clearCaches();
        try { Gameplay.stopExecution(); }
        catch(Throwable stopFailure) { Log.error("Battle panel shutdown",stopFailure); }
        Log.error("Battle panel error, execution stopped. Retrying in 2 seconds",t);
    }

    private static void drawCursorRing(SpriteBatch sb) {
        if (ImageMaster.WHITE_SQUARE_IMG == null) {
            return;
        }
        boolean started = false;
        Color old = new Color(sb.getColor());
        try {
            if (!sb.isDrawing()) {
                sb.begin();
                started = true;
            }
            float scale = Settings.scale;
            float size = 3.0f * scale;
            float gap = 9.0f * scale;
            sb.setColor(1.0f, 0.95f, 0.35f, 0.95f);
            for (int i = 0; i < 8; i++) {
                double a = Math.PI * 2.0 * i / 8.0;
                float px = InputHelper.mX + (float) Math.cos(a) * gap;
                float py = InputHelper.mY + (float) Math.sin(a) * gap;
                sb.draw(ImageMaster.WHITE_SQUARE_IMG, px - size * 0.5f, py - size * 0.5f, size, size);
            }
        } catch (Throwable ignored) {
            // a missing ring must never break the frame
        } finally {
            sb.setColor(old);
            if (started) {
                sb.end();
            }
        }
    }
}
