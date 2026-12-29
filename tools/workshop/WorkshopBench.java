import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.backends.headless.*;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.FirePotion;
import com.megacrit.cardcrawl.random.Random;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import sts1solver.drive.Driver;
import sts1solver.mirror.Digest;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.search.*;
import sts1solver.util.Log;
import static com.megacrit.cardcrawl.dungeons.AbstractDungeon.*;

/** Exercise only the common, synchronous QuickSession API. One mod per JVM. */
public final class WorkshopBench extends ApplicationAdapter {
    private static final String ENEMY="com.megacrit.cardcrawl.monsters.exordium.";
    private static final String HERO="com.megacrit.cardcrawl.characters.";
    private static final String[] CASES={"starter","multi","silent","defect","watcher","cultist",
            "elite","sentries","purple-nob","boss","potion","forced-fire",
            "red-boss","green-knives","blue-nob","purple-elite"};

    public static void main(String[] args) throws Exception {
        // Same death-screen isolation as BenchBoot, no changes to action resolution.
        javassist.ClassPool pool=javassist.ClassPool.getDefault();
        javassist.CtClass p=pool.get("com.megacrit.cardcrawl.characters.AbstractPlayer");
        p.getDeclaredMethod("damage").instrument(sts1solver.mirror.DeathQuiet.Site01.instrument());
        p.toClass();
        if(sts1solver.mirror.DeathQuiet.patchedSites()!=1) throw new IllegalStateException("Death hook");
        HeadlessApplicationConfiguration config=new HeadlessApplicationConfiguration();
        config.preferencesDirectory=".prefs";
        new HeadlessApplication(new WorkshopBench(),config);
    }

    static void open(String name,long seed) {
        if(World.anyInstalled()) throw new IllegalStateException("Leaked world");
        effectList=new ArrayList<>();
        effectsQueue=new ArrayList<>();
        topLevelEffects=new ArrayList<>();
        topLevelEffectsQueue=new ArrayList<>();
        relicsToRemoveOnStart=new ArrayList<>();
        if(com.megacrit.cardcrawl.helpers.DrawMaster.drawList!=null)
            com.megacrit.cardcrawl.helpers.DrawMaster.drawList.clear();
        Synthetic.Spec s=new Synthetic.Spec();
        s.seed=seed;
        s.relics=new String[0];
        switch(name) {
            case "starter": s.relics=new String[]{"Burning Blood"}; break;
            case "multi": s.monsters=new String[]{ENEMY+"LouseNormal",ENEMY+"LouseDefensive"}; break;
            case "silent":
                s.playerClass=HERO+"TheSilent";
                s.deck=new String[]{"Strike_G","Strike_G","Defend_G","Defend_G","Neutralize","Survivor","Deadly Poison","Catalyst"};
                break;
            case "defect":
                s.playerClass=HERO+"Defect";
                s.deck=new String[]{"Strike_B","Defend_B","Strike_B","Defend_B","Zap","Dualcast","Ball Lightning","Cold Snap"};
                break;
            case "watcher":
                s.playerClass=HERO+"Watcher";
                s.deck=new String[]{"Strike_P","Strike_P","Strike_P","Defend_P","Defend_P","Eruption","Vigilance"};
                break;
            case "cultist":
                s.deck=new String[]{"Bash","Strike_R","Strike_R","Strike_R","Pommel Strike","Anger",
                        "Defend_R","Defend_R","Defend_R","Shrug It Off","Iron Wave","Inflame"};
                s.monsters=new String[]{ENEMY+"Cultist"};
                s.relics=new String[]{"Burning Blood"};
                break;
            case "elite": s.monsters=new String[]{ENEMY+"GremlinNob"}; s.ascension=20; break;
            case "sentries":
                s.monsters=new String[]{ENEMY+"Sentry",ENEMY+"Sentry",ENEMY+"Sentry"};
                s.deck=new String[]{"Strike_R","Strike_R","Strike_R","Bash","Cleave","Cleave","Anger",
                        "Defend_R","Defend_R","Defend_R","Shrug It Off","Iron Wave"};
                break;
            case "purple-nob":
                s.playerClass=HERO+"Watcher";
                s.deck=new String[]{"Strike_P","Strike_P","Strike_P","Strike_P","Defend_P","Defend_P",
                        "Defend_P","Defend_P","Eruption","Vigilance"};
                s.monsters=new String[]{ENEMY+"GremlinNob"};
                break;
            case "boss": s.monsters=new String[]{ENEMY+"SlimeBoss"}; s.ascension=10; break;
            case "red-boss":
                s.ascension=20;
                s.monsters=new String[]{ENEMY+"SlimeBoss"};
                s.relics=new String[]{"Burning Blood"};
                s.deck=new String[]{"Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Defend_R","Defend_R",
                        "Defend_R","Defend_R","Bash","Cleave","Anger","Inflame","Pommel Strike","Cleave",
                        "Shrug It Off","Iron Wave","AscendersBane"};
                break;
            case "green-knives":
                s.ascension=20;
                s.playerClass=HERO+"TheSilent";
                s.relics=new String[]{"Ring of the Snake"};
                s.deck=new String[]{"Strike_G","Strike_G","Strike_G","Strike_G","Strike_G","Defend_G","Defend_G",
                        "Defend_G","Defend_G","Defend_G","Neutralize","Survivor","Blade Dance","Dagger Throw",
                        "Cloak And Dagger","AscendersBane"};
                break;
            case "blue-nob":
                s.ascension=20;
                s.playerClass=HERO+"Defect";
                s.relics=new String[]{"Cracked Core"};
                s.monsters=new String[]{ENEMY+"GremlinNob"};
                s.deck=new String[]{"Strike_B","Strike_B","Strike_B","Strike_B","Defend_B","Defend_B",
                        "Defend_B","Defend_B","Zap","Dualcast","Ball Lightning","Cold Snap","AscendersBane"};
                break;
            case "purple-elite":
                s.ascension=20;
                s.playerClass=HERO+"Watcher";
                s.relics=new String[]{"PureWater"};
                s.monsters=new String[]{ENEMY+"GremlinNob"};
                s.deck=new String[]{"Strike_P","Strike_P","Strike_P","Strike_P","Defend_P","Defend_P",
                        "Defend_P","Defend_P","Eruption","Vigilance","AscendersBane"};
                break;
            case "potion": case "forced-fire": break;
            default: throw new IllegalArgumentException(name);
        }
        AbstractPlayer p=Synthetic.build(s,new Synthetic.SyntheticStep());
        if(p.hand.isEmpty()) {
            Driver.begin();
            try {
                for(int i=0;i<60 && p.hand.isEmpty();i++) {
                    AbstractDungeon.getCurrRoom().update();
                    Driver.drain(4000,800);
                }
            } finally { Driver.end(); }
        }
        int hand=name.equals("green-knives")?7:name.equals("purple-elite")?6:5;
        if(p.hand.size()!=hand || EnergyPanel.totalCount!=3 || p.masterDeck.size()!=s.deck.length ||
                p.relics.size()!=s.relics.length || getMonsters().monsters.size()!=s.monsters.length)
            throw new IllegalStateException("Bad fixture "+name);
        // In a normal room the display pass commits the already rolled move.
        for(AbstractMonster enemy:getMonsters().monsters)
            if(enemy.intent==AbstractMonster.Intent.DEBUG) enemy.createIntent();
        Limits.setPotionDirective(0,"");
        if(name.equals("potion") || name.equals("forced-fire")) {
            FirePotion fire=new FirePotion();
            p.potions.set(0,fire);
            fire.setAsObtained(0);
            if(name.equals("forced-fire")) Limits.setPotionDirective(0,fire.ID+":FORCE");
            if(!PotionPolicy.modeFor(0,fire.ID).name().equals(name.equals("forced-fire")?"FORCE":"SMART"))
                throw new IllegalStateException("Wrong policy");
        }
    }

    // Independent of the different mods' digest formats. Include RNG words, not just counters.
    static String signature() throws Exception {
        StringBuilder b=new StringBuilder().append(ascensionLevel).append('|').append(player.chosenClass)
            .append('|').append(player.currentHealth).append('/').append(player.maxHealth)
            .append('|').append(player.currentBlock).append('|').append(EnergyPanel.totalCount)
            .append('|').append(player.stance.ID).append('|').append(com.megacrit.cardcrawl.actions.GameActionManager.turn);
        for(CardGroup g:new CardGroup[]{player.masterDeck,player.hand,player.drawPile,player.discardPile,player.exhaustPile}) {
            b.append('|');
            g.group.forEach(c->b.append(c.cardID).append('#').append(c.timesUpgraded).append('/').append(c.costForTurn).append(','));
        }
        player.relics.forEach(r->b.append('|').append(r.relicId).append('/').append(r.counter));
        player.powers.forEach(a->b.append('|').append(a.ID).append('/').append(a.amount));
        player.orbs.forEach(o->b.append('|').append(o.ID).append('/').append(o.passiveAmount).append('/').append(o.evokeAmount));
        for(int i=0;i<player.potions.size();i++) {
            String id=player.potions.get(i).ID;
            b.append('|').append(id).append('/').append(PotionPolicy.modeFor(i,id));
        }
        getMonsters().monsters.forEach(m->{
            b.append('|').append(m.id).append('/').append(m.currentHealth).append('/').append(m.maxHealth)
                .append('/').append(m.currentBlock).append('/').append(m.nextMove).append('/').append(m.intent)
                .append('/').append(m.getIntentDmg());
            m.powers.forEach(a->b.append('/').append(a.ID).append('/').append(a.amount));
        });
        for(Random r:new Random[]{cardRandomRng,shuffleRng,aiRng,miscRng,monsterRng,monsterHpRng,relicRng,
                potionRng,cardRng,eventRng,merchantRng,treasureRng,mapRng}) {
            b.append('|');
            if(r!=null) b.append(r.counter).append('/').append(r.random.getState(0)).append('/').append(r.random.getState(1));
        }
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(b.toString().getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    }

    static String replay(String name,Solver.Result r) {
        if(r==null || !r.win || r.escaped || r.forcedUnsatisfied || r.plan==null || r.plan.isEmpty()) return "no-win";
        List<Action> path=new ArrayList<>();
        int used=0;
        for(Solver.Step step:r.plan) {
            path.add(step.action);
            if(step.action.potionSlot>=0) used++;
        }
        List<Solver.Step> steps=Solver.replay(World.captureLive(),path);
        if(Solver.lastReplayFailedAt()>=0 || steps.size()!=path.size()) return "short-replay";
        for(int i=0;i<steps.size();i++) {
            Solver.Step a=r.plan.get(i), b=steps.get(i);
            if(a.hp!=b.hp || a.block!=b.block || a.energy!=b.energy || a.turnAfter!=b.turnAfter || a.turn!=b.turn ||
                    !Arrays.equals(a.monsterHp,b.monsterHp) || !a.rng.equals(b.rng) ||
                    !Digest.stable(a.digest).equals(Digest.stable(b.digest))) return "diverged";
        }
        Solver.Step end=steps.get(steps.size()-1);
        if(end.hp<=0 || end.monsterHp.length==0 || Arrays.stream(end.monsterHp).anyMatch(h->h>0)) return "unfinished";
        if(used!=r.potionsUsed || name.equals("forced-fire") && used!=1) return "potion-mismatch";
        // The only postcombat healing in this suite is Burning Blood.
        int heal=player.hasRelic("Burning Blood")?Math.min(6,player.maxHealth-end.hp):0;
        return "won,"+(end.hp+heal)+","+used+","+end.turnAfter+","+steps.size();
    }

    // Keep new API references out of the class loaded by older solver JVMs.
    private static final class Dual {
        static QuickSession force(World root,long budget,boolean boss) {
            return new QuickSession(root,budget,boss,QuickSession.Mode.COMPAT);
        }
        static String check(QuickSession job,boolean force) {
            boolean engine=job.actualMode()==QuickSession.Mode.COMPAT;
            if(engine!=force || job.numericOnly()==engine || (job.nodes()>0)!=engine
                    || engine!=job.searchPath().equals("engine") || job.result()==null
                    || "unsupported".equals(job.numericStatus()) || "mismatch".equals(job.numericStatus())
                    || job.result().win && (job.result().engineSearch!=engine || job.verifiedWinner()!=job.result()))
                throw new IllegalStateException("Wrong path or invalid result: "+job.planningSummary()+" "+job.diagnostic());
            return engine?"engine":"numeric";
        }
    }

    private static void measure(PrintWriter out,String name,long seed,int budget) throws Exception {
        open(name,seed);
        String key=signature();
        String solver=System.getProperty("solver");
        boolean compat="compat".equals(solver);
        long t=System.nanoTime();
        World root=World.captureLive();
        QuickSession job=compat?Dual.force(root,budget,name.endsWith("boss")):
                new QuickSession(root,budget,name.endsWith("boss"));
        while(!job.advance(10L) && !job.paused()) {
            if(System.nanoTime()-t>(budget+10000L)*1000000L) throw new IllegalStateException("Stalled");
        }
        Solver.Result result=job.result();
        long us=(System.nanoTime()-t)/1000;
        String path=compat || "spire".equals(solver)?Dual.check(job,compat):"external";
        if("before".equals(solver)) {
            if(!job.numericOnly() || job.nodes()!=0) throw new IllegalStateException("Expected numeric baseline");
            path="numeric";
        }
        if(World.anyInstalled() || Driver.isInstalled() || !key.equals(signature())) throw new IllegalStateException("Search altered opening");
        String verdict=replay(name,result);
        if(World.anyInstalled() || Driver.isInstalled() || !key.equals(signature())) throw new IllegalStateException("Replay altered opening");
        if(!verdict.startsWith("won,") && !"no-win".equals(verdict)) throw new IllegalStateException(verdict);
        if(!"external".equals(path) && result.win && (!result.planVerified || result.predictedTurns!=
                result.plan.get(result.plan.size()-1).turnAfter)) throw new IllegalStateException("Unverified prediction");
        if(!verdict.startsWith("won,")) verdict+=",,,,";
        out.println(name+","+seed+","+key+","+budget+","+us+","+verdict+","+path);
        out.flush();
        if(out.checkError()) throw new IOException("CSV write failed");
    }

    @Override public void create() {
        try(PrintWriter out=new PrintWriter("cases.csv","UTF-8")) {
            Log.open();
            com.evacipated.cardcrawl.modthespire.Loader.MODINFOS=new com.evacipated.cardcrawl.modthespire.ModInfo[0];
            BenchBoot.prepare();
            Limits.forcePotionsForTest(null);
            int budget=Integer.getInteger("budget"), block=Integer.getInteger("block");
            long base=202612290L+block*1009L;
            out.println("scenario,seed,root,budgetMs,elapsedUs,status,hp,potions,turn,steps,path");
            measure(out,"starter",17,500);
            measure(out,"silent",29,500);
            for(int i=0;i<CASES.length;i++) {
                int k=(i+4*block)%CASES.length;
                measure(out,CASES[k],base+k,budget);
            }
        } catch(Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
        System.exit(0);
    }
}
