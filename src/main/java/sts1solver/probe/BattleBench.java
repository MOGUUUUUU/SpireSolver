package sts1solver.probe;

import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.FirePotion;
import sts1solver.mirror.Digest;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.search.*;
import sts1solver.util.Log;
import java.util.*;

/** One private JVM, paired runs on the same live snapshot, no PlanCache, no automation. */
public final class BattleBench {
    private static final String MONSTER="com.megacrit.cardcrawl.monsters.exordium.";
    private static final boolean MODERN="v030".equals(System.getProperty("sts1bench.baseline","v030"));
    private static final boolean AUDIT=Boolean.getBoolean("sts1bench.audit");
    private static final boolean TRACE=Boolean.getBoolean("sts1bench.trace");
    private static final boolean RESUME=Boolean.getBoolean("sts1bench.resume");
    private static final boolean TIMED_RESUME=Boolean.getBoolean("sts1bench.timedResume");
    private static final boolean NUMERIC_PAIR=Boolean.getBoolean("sts1bench.numericPair");
    private static final boolean NUMERIC_GUARDS=Boolean.getBoolean("sts1bench.numericGuards");
    private static final boolean EXPECT_NUMERIC=NUMERIC_GUARDS || Boolean.getBoolean("sts1bench.expectNumeric");
    private static final int SLICE=Integer.getInteger("sts1bench.sliceMs",40);
    private final String only=System.getProperty("sts1bench.only","");
    private final boolean guards=Boolean.getBoolean("sts1bench.guards");
    private final boolean complex=Boolean.getBoolean("sts1bench.complex");
    private final boolean mid=Boolean.getBoolean("sts1bench.midfight");
    private final boolean field=mid || Boolean.getBoolean("sts1bench.field");
    private final boolean catalog=Boolean.getBoolean("sts1bench.catalog");
    private final String[] suite=catalog ? CatalogBattles.NAMES : field ? FieldBattles.NAMES : complex ?
            new String[]{"starter","elite","silent","defect","potion","boss",
                    "red-cultist","sentries","purple-nob","forced-fire"} : guards ?
            new String[]{"bash-order","eruption-order","a20-two","neow-pair",
                    "unknown-relic","missing-mod-list","wounded-blood","unknown-potion",
                    "heal-bandage","heal-strength"} :
            new String[]{"lethal-1","lethal-3","two-turn","starter","elite","multi",
            "silent","defect","watcher","potion","boss","healing","mixed-finish","injured","unsafe-feed","armor"};
    private BattleBench() {}

    // One harness is compiled against either JAR. The frozen mixed engine
    // predates this API. Only its absence is an acceptable legacy signal.
    private static String resultStatus(QuickSession job) {
        java.lang.reflect.Method mode;
        try {
            mode=job.getClass().getMethod("numericOnly");
        } catch(NoSuchMethodException legacy) {
            if(EXPECT_NUMERIC) throw new IllegalStateException("Missing numeric-only API",legacy);
            return "mixed";
        }
        try {
            if(!Boolean.TRUE.equals(mode.invoke(job))) {
                if(EXPECT_NUMERIC) throw new IllegalStateException("Mixed engine on numeric side");
                return "mixed";
            }
            if(!EXPECT_NUMERIC) throw new IllegalStateException("Numeric engine on reference side");
            String status=(String)job.getClass().getMethod("numericStatus").invoke(job);
            if(!Arrays.asList("verified","unsupported","incomplete","provenLoss","mismatch").contains(status))
                throw new IllegalStateException("Unknown numeric result "+status);
            return status;
        } catch(ReflectiveOperationException e) {
            throw new IllegalStateException("Numeric status unavailable",e);
        }
    }

    private long seedOf(String name,int rep) {
        int i=Arrays.asList(suite).indexOf(name);
        // Keep the original six case seeds for comparison with 0.2.0.
        if(complex && i>=0) i=new int[]{3,4,6,7,9,10,16,17,18,19}[i];
        return 101L+i+Integer.getInteger("sts1bench.seedOffset",0)
                +(long)rep*Integer.getInteger("sts1bench.seedStep",0);
    }

    // A private headless JVM reuses the dungeon between synthetic rooms.
    // No render loop consumes the previous room's animation queues there.
    // Drop only the previous fixture, before either variant sees this one.
    // Never clear the current opening, any installed world or a live game.
    private static void resetFixture() {
        if(World.anyInstalled()) throw new IllegalStateException("Previous fixture is still installed");
        AbstractDungeon.effectList=new ArrayList<>();
        AbstractDungeon.effectsQueue=new ArrayList<>();
        AbstractDungeon.topLevelEffects=new ArrayList<>();
        AbstractDungeon.topLevelEffectsQueue=new ArrayList<>();
        if(com.megacrit.cardcrawl.helpers.DrawMaster.drawList!=null)
            com.megacrit.cardcrawl.helpers.DrawMaster.drawList.clear();
        AbstractDungeon.relicsToRemoveOnStart=new ArrayList<>();
    }

    private String deckKey;
    private void setup(String name,long seed) {
        resetFixture();
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=seed;
        spec.relics=new String[0];
        if(catalog && !"starter".equals(name)) CatalogBattles.configure(name,spec);
        else if(field && !"starter".equals(name)) FieldBattles.configure(name,spec);
        else switch(name) {
            case "bash-order":
                spec.deck=new String[]{"Bash","Strike_R","Defend_R","Defend_R","Defend_R"};
                break;
            case "eruption-order":
                spec.playerClass="com.megacrit.cardcrawl.characters.Watcher";
                spec.deck=new String[]{"Eruption","Strike_P","Defend_P","Defend_P","Defend_P"};
                break;
            case "a20-two":
                spec.deck=new String[10];
                Arrays.fill(spec.deck,"Strike_R");
                spec.deck[1]="AscendersBane";
                spec.ascension=20;
                spec.relics=new String[]{"Burning Blood"};
                break;
            case "neow-pair":
                spec.monsters=new String[]{MONSTER+"LouseNormal",MONSTER+"LouseDefensive"};
                spec.relics=new String[]{"NeowsBlessing"};
                spec.deck=new String[]{"Strike_R","Strike_R","Defend_R","Bash","Defend_R"};
                break;
            case "wounded-blood":
            case "unknown-relic":
            case "missing-mod-list":
            case "unknown-potion":
                if(name.equals("wounded-blood")) spec.relics=new String[]{"Burning Blood"};
                if(name.equals("unknown-relic")) spec.relics=new String[]{"Orichalcum"};
                spec.deck=new String[]{"Strike_R","Strike_R","Defend_R","Defend_R","Defend_R"};
                break;
            case "lethal-1":
            case "lethal-3":
            case "two-turn":
                spec.deck=new String[10];
                Arrays.fill(spec.deck,"Strike_R");
                break;
            case "starter": spec.relics=new String[]{"Burning Blood"}; break;
            case "elite": spec.monsters=new String[]{MONSTER+"GremlinNob"}; spec.ascension=20; break;
            case "boss": spec.monsters=new String[]{MONSTER+"SlimeBoss"}; spec.ascension=10; break;
            case "multi": spec.monsters=new String[]{MONSTER+"LouseNormal",MONSTER+"LouseDefensive"}; break;
            case "silent":
                spec.playerClass="com.megacrit.cardcrawl.characters.TheSilent";
                spec.deck=new String[]{"Strike_G","Strike_G","Defend_G","Defend_G","Neutralize","Survivor","Deadly Poison","Catalyst"};
                break;
            case "defect":
                spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
                spec.deck=new String[]{"Strike_B","Defend_B","Strike_B","Defend_B","Zap","Dualcast","Ball Lightning","Cold Snap"};
                break;
            case "watcher":
                spec.playerClass="com.megacrit.cardcrawl.characters.Watcher";
                spec.deck=new String[]{"Strike_P","Strike_P","Strike_P","Defend_P","Defend_P","Eruption","Vigilance"};
                break;
            case "red-cultist":
                spec.deck=new String[]{"Bash","Strike_R","Strike_R","Strike_R","Pommel Strike","Anger",
                        "Defend_R","Defend_R","Defend_R","Shrug It Off","Iron Wave","Inflame"};
                spec.monsters=new String[]{MONSTER+"Cultist"};
                spec.relics=new String[]{"Burning Blood"};
                break;
            case "sentries":
                spec.monsters=new String[]{MONSTER+"Sentry",MONSTER+"Sentry",MONSTER+"Sentry"};
                spec.deck=new String[]{"Strike_R","Strike_R","Strike_R","Bash","Cleave","Cleave","Anger",
                        "Defend_R","Defend_R","Defend_R","Shrug It Off","Iron Wave"};
                break;
            case "purple-nob":
                spec.playerClass="com.megacrit.cardcrawl.characters.Watcher";
                spec.deck=new String[]{"Strike_P","Strike_P","Strike_P","Strike_P","Defend_P","Defend_P",
                        "Defend_P","Defend_P","Eruption","Vigilance"};
                spec.monsters=new String[]{MONSTER+"GremlinNob"};
                break;
            case "forced-fire":
            case "potion": break;
            case "mixed-finish":
            case "injured":
            case "armor":
                spec.deck=new String[]{"Strike_R","Strike_R","Strike_R","Defend_R","Bash"};
                break;
            case "unsafe-feed":
                spec.deck=new String[]{"Strike_R","Strike_R","Strike_R","Strike_R","Feed"};
                break;
            case "heal-bandage":
                spec.deck=new String[]{"Bandage Up","Strike_R","Strike_R","Defend_R","Defend_R"};
                break;
            case "heal-strength":
                spec.deck=new String[]{"Flex","Reaper","Strike_R","Strike_R","Defend_R"};
                break;
            case "healing":
                spec.deck=new String[]{"Strike_R","Strike_R","Strike_R","Strike_R","Reaper"};
                break;
            default:throw new IllegalArgumentException(name);
        }
        if(mid && !"starter".equals(name)) FieldBattles.equip(name,spec);
        AbstractPlayer p=Synthetic.build(spec,new Synthetic.SyntheticStep());
        if(p.hand.size()==0) {
            sts1solver.drive.Driver.begin();
            try {
                for(int frame=0;frame<60 && p.hand.isEmpty();frame++) {
                    AbstractDungeon.getCurrRoom().update();
                    sts1solver.drive.Driver.drain(4000,800);
                }
            } finally { sts1solver.drive.Driver.end(); }
        }
        deckKey=null;
        if(field && !"starter".equals(name) && Boolean.getBoolean("sts1bench.varyDecks")) {
            List<String> cards=new ArrayList<>();
            for(com.megacrit.cardcrawl.cards.AbstractCard c:p.masterDeck.group)
                cards.add(c.cardID+"#"+c.timesUpgraded);
            Collections.sort(cards);
            deckKey=rootKey(cards.toString());
        }
        int hand=(field || catalog) && !"starter".equals(name)?FieldBattles.opening(p,spec):5;
        if(p.hand.size()!=hand || com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount!=3
                || p.masterDeck.size()!=spec.deck.length)
            throw new IllegalStateException("Opening failed: "+Digest.ofCurrent());
        for (AbstractMonster enemy:AbstractDungeon.getMonsters().monsters) {
            if (enemy.intent==null || enemy.intent==AbstractMonster.Intent.DEBUG)
                throw new IllegalStateException("Uncommitted first intent: "+enemy.id);
        }
        AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
        if(guards && p.relics.size()!=spec.relics.length) throw new IllegalStateException("Missing test relic");
        switch(name) {
            case "bash-order":m.currentHealth=17;break;
            case "eruption-order":m.currentHealth=21;break;
            case "a20-two":m.currentHealth=26;p.currentBlock=40;break;
            case "neow-pair":
                for(AbstractMonster enemy:AbstractDungeon.getMonsters().monsters) enemy.currentHealth=1;
                break;
            case "wounded-blood":p.currentHealth-=15;m.currentHealth=6;break;
            case "unknown-relic":
            case "missing-mod-list":m.currentHealth=6;break;
            case "unknown-potion":
                p.potions.set(0,new com.megacrit.cardcrawl.potions.StrengthPotion());
                p.potions.get(0).setAsObtained(0);
                m.currentHealth=6;break;
            case "lethal-1":m.currentHealth=6;break;
            case "lethal-3":m.currentHealth=17;break;
            case "two-turn":m.currentHealth=26;p.currentBlock=40;break;
            case "healing":m.currentHealth=10;p.currentHealth-=15;break;
            case "heal-bandage":m.currentHealth=6;p.currentHealth-=15;break;
            case "heal-strength":m.currentHealth=10;p.currentHealth-=15;break;
            case "mixed-finish":m.currentHealth=11;break;
            case "injured":m.currentHealth=17;p.currentHealth=14;break;
            case "unsafe-feed":m.currentHealth=6;break;
            case "armor":m.currentHealth=11;m.currentBlock=8;break;
            case "forced-fire":
            case "disabled-fire":
            case "potion":
                p.potions.set(0,new FirePotion());
                p.potions.get(0).setAsObtained(0);
                if(name.equals("forced-fire")) Limits.setPotionDirective(0,p.potions.get(0).ID+":FORCE");
                if(name.equals("disabled-fire")) Limits.setPotionDirective(0,p.potions.get(0).ID+":DISABLED");
                break;
        }
        if(mid && !"starter".equals(name)) FieldBattles.advance(name,p);
    }
    private static String signature() {
        StringBuilder b=new StringBuilder(Digest.stable(Digest.ofCurrent())).append(RngStamp.of());
        b.append("|asc=").append(AbstractDungeon.ascensionLevel);
        int slot=0;
        for(AbstractPotion p:AbstractDungeon.player.potions)
            b.append('|').append(p.ID).append('/').append(PotionPolicy.modeFor(slot++,p.ID));
        return b.toString();
    }
    // Cross-process regression checks need the opening itself. Matching a
    // case label and seed alone would miss setup or active directive drift.
    private static String rootKey(String signature) {
        try {
            byte[] raw=signature.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    java.security.MessageDigest.getInstance("SHA-256").digest(raw));
        } catch(java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
    private static int inertPermutations;
    // This audit class is also compiled against frozen builds. Ask the
    // selected binary for its own admissible equivalences only on drift.
    private static boolean equalReplay(Solver.Step step,String expected,String observed) {
        if(expected.equals(observed)) return true;
        try {
            return Boolean.TRUE.equals(ReplayEquivalence.class.getMethod("sameStep",Solver.Step.class,
                    String.class,String.class).invoke(null,step,expected,observed));
        } catch(NoSuchMethodException olderBuild) {
            return ReplayEquivalence.sameStep(expected,observed);
        } catch(ReflectiveOperationException failure) {
            throw new IllegalStateException("Replay equivalence check failed",failure);
        }
    }
    private static boolean check(World root,Solver.Result r) {
        return check(root,r,Solver::replay);
    }
    private static boolean check(World root,Solver.Result r,
            java.util.function.BiFunction<World,List<Action>,List<Solver.Step>> play) {
        inertPermutations=0;
        if(r==null || !r.planVerified || r.plan==null || r.plan.isEmpty() || r.forcedUnsatisfied) return false;
        List<Action> path=new ArrayList<>();
        for(Solver.Step st:r.plan) {
            Action copy=st.action.withCardPrint(st.action.cardPrint);
            copy.screenOffered=st.action.screenOffered;
            copy.replayLive=st.action.replayLive;
            path.add(copy);
        }
        List<Solver.Step> replay=play.apply(root,path);
        if(Solver.lastReplayFailedAt()>=0 || replay.size()!=path.size()) return false;
        for(int i=0;i<replay.size();i++) {
            Solver.Step a=r.plan.get(i), b=replay.get(i);
            String recorded=Digest.stable(a.digest), observed=Digest.stable(b.digest);
            boolean same=equalReplay(a,recorded,observed);
            if(same && !recorded.equals(observed)) inertPermutations++;
            if(a.hp!=b.hp || a.block!=b.block || a.energy!=b.energy || a.turn!=b.turn
                || a.turnAfter!=b.turnAfter || a.endsInVictory()!=b.endsInVictory()
                || !Arrays.equals(a.monsterHp,b.monsterHp) || !a.rng.equals(b.rng) || !same) {
                Log.warn("Replay mismatch at "+i+" "+a.action.label);
                Log.warn("Expected "+a.hp+"/"+a.block+"/"+a.energy+" "+a.turn+"->"+a.turnAfter+
                        " "+a.endsInVictory()+" "+Arrays.toString(a.monsterHp)+" "+a.rng+" "+Digest.stable(a.digest));
                Log.warn("Replayed "+b.hp+"/"+b.block+"/"+b.energy+" "+b.turn+"->"+b.turnAfter+
                        " "+b.endsInVictory()+" "+Arrays.toString(b.monsterHp)+" "+b.rng+" "+Digest.stable(b.digest));
                return false;
            }
        }
        return replay.get(replay.size()-1).endsInVictory()==r.win;
    }
    private static void checkContinuation(QuickSession job,String expected) {
        if(job.finished() || !job.paused() || !job.resume(2500L) || !"beam".equals(job.searchPath()))
            throw new IllegalStateException("Could not resume the native search after a split");
        for(int i=0;i<50 && job.nodes()==0;i++) {
            if(job.advance(4L) || job.paused()) break;
        }
        if(job.nodes()==0) throw new IllegalStateException("Continuation expanded no nodes");
        job.requestStop();
        for(int i=0;i<50 && !job.finished() && !job.paused();i++) job.advance(4L);
        if(!job.finished() && !job.paused() || World.anyInstalled() || !expected.equals(signature()))
            throw new IllegalStateException("Continuation did not stop cleanly");
        Log.info("CHECK resumed=beam nodes="+job.nodes());
    }
    private static void checkRefine(Solver.Result winner,String expected,boolean narrow) {
        QuickSession job=QuickSession.refine(World.captureLive(),2500L,narrow,128,winner);
        for(int i=0;i<100 && job.nodes()==0 && !job.finished() && !job.paused();i++) job.advance(2L);
        if(job.nodes()==0 || !"beam".equals(job.searchPath()) || job.planning())
            throw new IllegalStateException("Refinement did not run native search");
        job.requestStop();
        for(int i=0;i<100 && !job.finished() && !job.paused();i++) job.advance(4L);
        Solver.Result chosen=job.result();
        if(!job.finished() && !job.paused() || chosen==null || !chosen.win
                || Solver.bestOf(new Solver.Result[]{chosen,winner})!=chosen
                || !check(World.captureLive(),chosen) || World.anyInstalled() || !expected.equals(signature()))
            throw new IllegalStateException("Stopping refinement lost the incumbent or changed the root");
        Log.info("CHECK resumed=refine nodes="+job.nodes()+" improved="+(chosen!=winner));
    }
    /** All guard baselines are potion-free. Report the turn without ranking it. */
    static String guardQuality(String name,int startHp,int hp,int potions,int turn) {
        int gain=name.equals("heal-bandage")?4:name.equals("heal-strength") || name.equals("wounded-blood")?6:0;
        int baselineHp=startHp+gain;
        if(hp<=0 || potions<0 || turn<1)
            throw new IllegalStateException("Invalid winning score "+name+" "+hp+"/"+potions+"/"+turn);
        if(hp<baselineHp || hp==baselineHp && potions>0)
            throw new IllegalStateException("Guard regression "+name+" baseline="+baselineHp+"/0"+
                    " got="+hp+"/"+potions+" turn="+turn);
        return hp>baselineHp?"improved":"tied";
    }

    /** Guard scores are checked only after an independent replay.
     * "unknown-relic" retains its original name and stock Orichalcum, which
     * now needs a numeric win. A missing mod list must still be refused. */
    private static String numericGuard(String name,QuickSession job,Solver.Result result,
                                       String status,boolean verified,int startHp) {
        String counters=job.tacticalCounters();
        String details=name+" "+job.planningSummary()+" "+counters;
        if(!job.finished() || job.paused() || job.nodes()!=0 || !counters.contains("rejected=0 "))
            throw new IllegalStateException("Incomplete guard "+details);
        if(name.equals("missing-mod-list")) {
            if(!"unsupported".equals(status) || !"unsupported".equals(job.searchPath()) ||
                    verified || result.lineFinished || job.workNodes()!=0 || job.previewPath()!=null ||
                    !counters.contains("attempts=0 ") || job.resume(1000L))
                throw new IllegalStateException("Unsafe guard refusal "+details);
            return "unsupported";
        }
        if(name.equals("unknown-relic") && (AbstractDungeon.player.relics.size()!=1 ||
                AbstractDungeon.player.relics.get(0).getClass()!=com.megacrit.cardcrawl.relics.Orichalcum.class))
            throw new IllegalStateException("Missing stock Orichalcum guard");
        if(!"verified".equals(status) || !verified || !result.win || result.escaped || !result.lineFinished ||
                !counters.contains("attempts=1 ") || !counters.contains("numericAI=true"))
            throw new IllegalStateException("Missing verified numeric victory "+details);
        if(name.equals("unknown-potion") && !counters.contains(" tactics=settled "))
            throw new IllegalStateException("Optional Strength Potion was not safely saved");
        return guardQuality(name,startHp,result.endHp()+result.postHeal,result.potionsUsed,result.predictedTurns);
    }

    private void measure(String name,int rep,int budget,boolean opt,String expected) {
        Solver.clearExpandFailures();
        Solver.benchmarkMode(opt || MODERN, !opt);
        Cloner.disableCloneOpt=!opt && !MODERN;
        int startHp=AbstractDungeon.player.currentHealth;
        long start=System.nanoTime();
        World root=World.captureLive();
        long captured=TIMED_RESUME || NUMERIC_PAIR || NUMERIC_GUARDS ? System.nanoTime()-start : 0;
        long firstPause=0;
        int cap=Integer.getInteger("sts1bench.nodes",0);
        QuickSession job=new QuickSession(root,budget,name.equals("boss") || name.equals("red-boss"),opt || complex || MODERN,cap,opt);
        int slices=0;
        long maxSliceUs=0L;
        boolean tested=false;
        while(true) {
            long before=System.nanoTime();
            boolean done=job.advance(SLICE);
            maxSliceUs=Math.max(maxSliceUs,(System.nanoTime()-before)/1000L);
            slices++;
            if(TIMED_RESUME && !done && job.paused() && job.resumeCount()==0
                    && (NUMERIC_PAIR ? job.verifiedWinner()==null :
                    ("phase".equals(job.searchPath()) || "attrition".equals(job.searchPath())))) {
                firstPause=System.nanoTime()-start;
                if(World.anyInstalled() || !job.resume(budget))
                    throw new IllegalStateException("Cannot resume paused planner");
                continue;
            }
            if(done || job.paused()) break;
            if(RESUME && !tested && job.planning()) {
                job.requestStop();
                if(job.advance(1L) || !job.paused() || World.anyInstalled() || !expected.equals(signature())
                        || !job.resume(500L) || !job.planning())
                    throw new IllegalStateException("Planning slice did not stop and resume cleanly");
                tested=true;
            }
            if((System.nanoTime()-start)/1000000L > (budget+5000L)*2)
                throw new IllegalStateException("advance stalled");
        }
        long us=Math.max(1,(System.nanoTime()-start)/1000);
        Solver.Result r=job.result();
        String status=NUMERIC_PAIR || NUMERIC_GUARDS ? resultStatus(job) : "mixed";
        boolean numeric=!"mixed".equals(status);
        int steps=r==null || r.plan==null ? 0 : r.plan.size();
        if(numeric && (r==null || r.win!="verified".equals(status)
                || !r.win && (steps!=0 || r.planVerified || job.verifiedWinner()!=null)))
            throw new IllegalStateException("Invalid numeric result "+name+" "+status);
        // Audit from a fresh capture using the original object copier. A
        // defect shared by the new capture and its own replay must not pass.
        Cloner.disableCloneOpt=true;
        inertPermutations=0;
        boolean verified=(!numeric || r.win) && check(World.captureLive(),r);
        if (TRACE && r!=null && rep>=0) {
            String trace="TRACE "+name+" "+(opt?"opt":"base")+" "+rep+" ";
            Log.info(trace+"root "+Digest.ofCurrent()+" "+RngStamp.compact());
            for (Solver.Step step:r.plan)
                Log.info(trace+step.action.label+" "+step.action.choice+" "+step.digest);
        }
        if(name.equals("forced-fire") && (r==null || r.potionsUsed<1)) verified=false;
        if(name.equals("disabled-fire") && (r==null || r.potionsUsed>0)) verified=false;
        boolean clean=!World.anyInstalled() && expected.equals(signature());
        if(name.equals("healing") || name.equals("unsafe-feed") || name.equals("potion") || name.equals("boss")) {
            if(job.searchPath().equals("kernel")) throw new IllegalStateException("Unexpected kernel hit: "+name);
        }
        String errors=Solver.expandFailures();
        if(!errors.isEmpty()) Log.warn("Unexpanded branches: "+errors);
        if(rep<0) return;
        if(job.searchPath().equals("recovery") && (!opt || !verified || r==null || !r.win || r.potionsUsed!=0
                || r.endHp()<=AbstractDungeon.player.currentHealth || r.predictedTurns!=com.megacrit.cardcrawl.actions.GameActionManager.turn))
            throw new IllegalStateException("Invalid one-turn recovery");
        String guardScore="";
        if(NUMERIC_GUARDS) guardScore=" guardQuality="+numericGuard(name,job,r,status,verified,startHp)
                +" postHeal="+r.postHeal+" gold="+r.goldDelta;
        else if(opt && guards) {
            String expectedPath=Arrays.asList(suite).indexOf(name)<4?"kernel":
                    (name.equals("wounded-blood") || name.equals("unknown-potion"))?"tactical":
                    name.equals("heal-bandage")?"recovery":"beam";
            if(!expectedPath.equals(job.searchPath()) || !verified || !r.win)
                throw new IllegalStateException("Expected verified "+expectedPath+" victory for "+name+", got "+job.searchPath());
            if(name.equals("wounded-blood") && r.endHp()!=AbstractDungeon.player.currentHealth)
                throw new IllegalStateException("Post-combat healing was credited");
            // Same historical fixture, still carrying an enabled Strength
            // Potion. A mere winning recommendation is not enough.
            if(name.equals("unknown-potion") && (r.endHp()!=AbstractDungeon.player.currentHealth ||
                    r.potionsUsed!=0 || r.predictedTurns!=com.megacrit.cardcrawl.actions.GameActionManager.turn ||
                    !job.tacticalCounters().contains(" tactics=settled ")))
                throw new IllegalStateException("Optional Strength Potion was not safely saved");
        }
        Log.info((AUDIT?"AUDIT":"BENCH")+" case="+name+" rep="+rep+" variant="+(opt?"opt":"base")+" path="+job.searchPath()
                +" us="+us+" nodes="+job.nodes()+" win="+(r!=null && r.win?1:0)
                +" hp="+(r==null?-1:r.endHp())+" potions="+(r==null?0:r.potionsUsed)
                +" turn="+(r==null?-1:r.predictedTurns)+" verified="+(verified?1:0)+" clean="+(clean?1:0)
                +" terminalLine="+(r!=null && r.lineFinished?1:0)+" paused="+(job.paused()?1:0)+" errors="+(errors.isEmpty()?0:1)
                +" budgetMs="+budget+" nodeLimit="+cap+" inertPermutations="+inertPermutations
                +(AUDIT?" startHp="+startHp:"")
                +(NUMERIC_PAIR || NUMERIC_GUARDS?" status="+status+" planSteps="+steps+" workNodes="+job.workNodes():"")
                +(TIMED_RESUME || NUMERIC_PAIR || NUMERIC_GUARDS?" captureUs="+captured/1000+" firstPauseUs="+firstPause/1000
                    +" resumes="+job.resumeCount()+" extraBudgetMs="+job.extraGrantedMs():"")
                +" opening="+(mid?"turn2":"committed")+" baseline="+(MODERN?"v030":"v020")+" rootKey="+rootKey(expected)
                +(deckKey==null?"":" deckKey="+deckKey)
                +" spine="+(Boolean.getBoolean("sts1bench.rawSpine")?"raw":"shared")
                +(Boolean.getBoolean("sts1solver.continueNoWin")?" lossMode=continue":"")
                +" sliceMs="+SLICE+" slices="+slices+" maxSliceUs="+maxSliceUs
                +(catalog?" cards="+CatalogBattles.played(r):"")
                +" seed="+seedOf(name,rep)+" suite="+(catalog?"catalog":mid?"midfight":field?"field":complex?"complex":guards?"guards":"mixed")
                +guardScore+Solver.benchmarkCounters()+job.tacticalCounters());
        if(!clean) throw new IllegalStateException("Root state drift");
        if(RESUME && tested) Log.info("CHECK resumed=planner slices="+slices);
        if(RESUME && r!=null && r.projected>0 && !r.win) checkContinuation(job,expected);
        if(RESUME && verified && r!=null && r.projected>0 && r.win)
            checkRefine(r,expected,name.equals("boss") || name.equals("red-boss"));
        // A numeric miss has no deliverable route. Keep it in the paired
        // report with verified=0. The comparison rejects unsupported cases,
        // mismatches and any lost reference win after writing all raw rows.
        if(AUDIT && ((!numeric || r.win) && !verified || !errors.isEmpty()))
            throw new IllegalStateException("Replay failed: "+name);
    }

    // A fresh configuration per batch. Only the audit harness may change
    // properties between groups. Paired timing always has its own process.
    public static void run() {
        boolean copier=Cloner.disableCloneOpt;
        try { new BattleBench().runGroup(); }
        finally {
            Solver.benchmarkMode(!Boolean.getBoolean("sts1solver.disableSearchOpt"));
            Cloner.disableCloneOpt=copier;
        }
    }

    private void runGroup() {
        int budget=Math.max(300,Integer.getInteger("sts1bench.budgetMs",1000));
        int reps=Math.max(1,Integer.getInteger("sts1bench.repeats",1));
        int pairs=0,failed=0;
        if(!AUDIT) {
            setup("starter",999);
            measure("starter",-1,700,false,signature());
        }
        setup("starter",999);
        measure("starter",-1,700,true,signature());
        for(int rep=0;rep<reps;rep++) {
            for(int index=0;index<suite.length;index++) {
                String name=suite[index];
                if (!only.isEmpty() && !only.equals(name)) continue;
                ModInfo[] mods=Loader.MODINFOS;
                try {
                    setup(name,seedOf(name,rep));
                    if("missing-mod-list".equals(name)) Loader.MODINFOS=null;
                    String expected=signature();
                    boolean reverse=(rep+index)%2!=0;
                    if(AUDIT) measure(name,rep,budget,true,expected);
                    else {
                        measure(name,rep,budget,reverse,expected);
                        measure(name,rep,budget,!reverse,expected);
                    }
                    pairs++;
                } catch(RuntimeException | LinkageError e) {
                    World.forceRestore();
                    Log.error("Scenario failed "+name,e);
                    failed++;
                } finally {
                    if(name.equals("forced-fire") || name.equals("disabled-fire")) Limits.setPotionDirective(0,"");
                    Loader.MODINFOS=mods;
                }
            }
        }
        Log.info((AUDIT?"AUDIT":"BENCH")+" DONE pairs="+pairs+" failures="+failed);
        if(failed!=0) throw new IllegalStateException("Incomplete scenario pairs: "+failed);
    }
}
