package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.RelicLibrary;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import static sts1solver.fast.TurnPlanner.*;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.BattlePlanner;
import sts1solver.fast.vanilla.State;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/**
 * Fast regression checks before the long paired run. Freeze previously
 * verified scores and the actual opening fingerprint, never a move list.
 * No fixture, score or seed in this file is part of the solver JAR.
 */
final class NativeRegressionCheck {
    private final Constructor<?> create;
    private final Method setup,signature,key,replay;

    private NativeRegressionCheck() throws Exception {
        Class<?> type=Class.forName("sts1solver.probe.BattleBench");
        create=type.getDeclaredConstructor();
        setup=type.getDeclaredMethod("setup",String.class,long.class);
        signature=type.getDeclaredMethod("signature");
        key=type.getDeclaredMethod("rootKey",String.class);
        replay=type.getDeclaredMethod("check",World.class,Solver.Result.class);
        create.setAccessible(true);
        for(Method m:new Method[]{setup,signature,key,replay}) m.setAccessible(true);
    }

    private void solve(String mode,String name,long seed,String expected,int hp,int baselineTurn) throws Exception {
        String prop="sts1bench."+mode;
        String old=System.setProperty(prop,"true");
        boolean legacy=Cloner.disableCloneOpt;
        String which=mode+" "+name+" seed="+seed;
        try {
            Gameplay.reset();
            Cloner.disableCloneOpt=false;
            setup.invoke(create.newInstance(),name,seed);
            String start=(String)signature.invoke(null);
            Object actual=key.invoke(null,start);
            if(!expected.equals(actual))
                throw new AssertionError("Opening mismatch "+which+" saw "+actual);
            int openingTurn=GameActionManager.turn;
            QuickSession q=new QuickSession(World.captureLive(),20000L,name.equals("red-boss"),true,5200,true);
            for(int i=0;i<600 && !q.finished() && !q.paused();i++) q.advance(40L);
            Solver.Result r=q.result();
            ExecutionCheck.numericResult(q,"verified");
            if((!q.finished() && !q.paused()) || r==null || !r.win || !r.planVerified || !Solver.expandFailures().isEmpty())
                throw new AssertionError("No verified win "+which+" "+q.tacticalCounters());
            checkTurns(r,openingTurn,which);
            if(seed==3118L && name.equals("sentries")) sentryFixture(q,r,expected,openingTurn);
            // Numeric runs compare settled victories in guard_baselines.py.
            if(Boolean.getBoolean("sts1bench.legacy") && (r.endHp()<hp || r.endHp()==hp && r.potionsUsed!=0))
                throw new AssertionError("Worse score "+which+" got "+r.endHp()+"/"+r.potionsUsed
                        +"/"+r.predictedTurns+" "+q.tacticalCounters());
            Cloner.disableCloneOpt=true;
            if(!(Boolean)replay.invoke(null,World.captureLive(),r) || World.anyInstalled()
                    || Driver.isInstalled() || !start.equals(signature.invoke(null)))
                throw new AssertionError("Replay or restore failed "+which);
            Log.info("Native regression case="+mode+"-"+name+"-"+seed+" rootKey="+actual
                    +" hp="+r.endHp()+" potions="+r.potionsUsed+" postHeal="+r.postHeal+" gold="+r.goldDelta
                    +" verified=1 turn="+r.predictedTurns+" baselineTurn="+baselineTurn+" via="+q.searchPath());
        } finally {
            Cloner.disableCloneOpt=legacy;
            if(old==null) System.clearProperty(prop); else System.setProperty(prop,old);
        }
    }

    // Use the actual opening (including midfight) and the native transition
    // recorded on each action. A kill during end turn need not start a new turn.
    private static void checkTurns(Solver.Result r,int turn,String which) {
        if(turn<1 || r.plan==null || r.plan.isEmpty())
            throw new AssertionError("Missing opening or winning steps "+which);
        for(int i=0;i<r.plan.size();i++) {
            Solver.Step s=r.plan.get(i);
            if(s.turn!=turn || s.turnBefore!=turn || s.turnAfter<turn)
                throw new AssertionError("Broken turn sequence "+which+" step="+i+" expected="+turn+
                        " got="+s.turn+"/"+s.turnBefore+"->"+s.turnAfter);
            turn=s.turnAfter;
        }
        if(r.predictedTurns!=turn || !r.plan.get(r.plan.size()-1).endsInVictory())
            throw new AssertionError("Incorrect victory turn "+which+" expected="+turn+" got="+r.predictedTurns);
    }

    private static String faces(Input in,int[] pile) {
        StringBuilder cards=new StringBuilder();
        for(int id:pile) {
            Card c=in.cards[id];
            char face;
            switch(c.kind) {
                case STRIKE: face='S'; break;
                case BASH: face='B'; break;
                case DEFEND: face='D'; break;
                case ANGER: face='A'; break;
                case CLEAVE: face='C'; break;
                case WAVE: face='I'; break;
                case SHRUG: face='R'; break;
                default: throw new AssertionError("Unexpected three-target card kind "+c.kind);
            }
            if(c.cost!=(face=='A'?0:face=='B'?2:1)
                    || c.hit!=("SA".indexOf(face)>=0?6:"BC".indexOf(face)>=0?8:face=='I'?5:0)
                    || c.block!=(face=='R'?8:face=='D'||face=='I'?5:0)
                    || c.magic!=(face=='B'?2:0) || c.aimed!=("SBAI".indexOf(face)>=0))
                throw new AssertionError("Unexpected three-target card values "+face);
            cards.append(face);
        }
        return cards.toString();
    }

    private static void sentryFixture(QuickSession q,Solver.Result result,String key,int turn) throws Exception {
        Field job=QuickSession.class.getDeclaredField("tactics");
        Field snapshot=NativeTactics.class.getDeclaredField("in");
        job.setAccessible(true);
        snapshot.setAccessible(true);
        Input in=(Input)snapshot.get(job.get(q));
        if(turn!=1 || in.enemies!=3 || in.hp!=80 || in.energy!=3 || in.recharge!=3 || in.handSize!=5
                || in.block!=0 || in.discard.length!=0 || in.stance!=NEUTRAL || in.orbs!=0
                || in.dexterity!=0 || in.strength!=0 || in.fire!=0 || in.forced || in.curl!=0
                || in.poison!=0 || in.weak!=0 || in.vulnerable!=0 || in.branching || in.attrition
                || in.enemyHp!=(Input.pack(41,0)|Input.pack(42,1)|Input.pack(41,2))
                || in.artifact!=(Input.pack(1,0)|Input.pack(1,1)|Input.pack(1,2))
                || in.statusToken==0 || in.cards[in.statusToken].kind!=ETHEREAL)
            throw new AssertionError("Unexpected three-target fixture");
        for(int round=0;round<10;round++) {
            Frame f=in.frames[round];
            if(f==null || f.vulnerable!=0 || f.frail!=0 || f.weak!=0 || f.strength!=0 ||
                    f.dexterity!=0 || f.enrage!=0 || f.sleeping)
                throw new AssertionError("Unexpected three-target forecast "+round);
            for(int i=0;i<3;i++) {
                boolean attack=((round+i)&1)!=0;
                if(f.attacks[i]!=(attack?9:0) || f.status[i]!=(attack?0:2) || f.armor[i]!=0)
                    throw new AssertionError("Unexpected intent "+round+"/"+i);
            }
        }
        Sentry3118.matchOpening(key,faces(in,in.hand),faces(in,in.draw),in.seeds);
        // The independent bound rules out a 72 HP win before turn seven.
        // A later victory at the same HP is equally good for this regression.
        if(result.endHp()!=72 || result.predictedTurns<7 || result.potionsUsed!=0)
            throw new AssertionError("Score disagrees with the independent fixture, inspect the witness");
        Log.info("SENTRY fixture matched seed=3118 hp=72 potions=0 turn="+result.predictedTurns);
    }

    private void exactAttrition() throws Exception {
        String[] keys={
                "12MZdt230Q2pPT2a4HAYp5LFgRt_EGrqSG02JG8zJuA",
                "T2q1ubfzhitJWM7gyUTUfzRToQmEGOWHJ3Mp0lN8sFQ",
                "GThELSnJwcGkUUN8QwokawJgWzoMH1fGAdq81WwTfXA",
                "5AimGNrknA1aqQtdGv2k7Gg4eiphLmAtSvqW01_MVLI",
                "cIwMw8FgZVN-Tbvk5czr1_JPagh7f6UOgbPnOnhuVvM",
                "YTdgOuWZ34pKafwnlsBp0oON_D1hfGCyRx1dEv8xuas"
        };
        String prop="sts1bench.midfight";
        String old=System.setProperty(prop,"true");
        boolean legacy=Cloner.disableCloneOpt;
        try {
            for(int i=0;i<keys.length;i++) {
                long seed=2514647L+9013L*i;
                Gameplay.reset();
                Solver.clearExpandFailures();
                Cloner.disableCloneOpt=false;
                setup.invoke(create.newInstance(),"red-lagavulin",seed);
                String start=(String)signature.invoke(null);
                if(!keys[i].equals(key.invoke(null,start)) || GameActionManager.turn!=2)
                    throw new AssertionError("Unexpected second-turn snapshot "+seed);
                QuickSession q=new QuickSession(World.captureLive(),20000L,false,true,5200,true);
                for(int n=0;n<600 && !q.finished() && !q.paused();n++) q.advance(40L);
                Solver.Result r=q.result();
                if((!q.finished() && !q.paused()) || r==null || !r.planVerified
                        || !Solver.expandFailures().isEmpty())
                    throw new AssertionError("Missing verified terminal route "+seed);
                if(r.win) checkTurns(r,GameActionManager.turn,"red-lagavulin "+seed);
                Cloner.disableCloneOpt=true;
                if(!(Boolean)replay.invoke(null,World.captureLive(),r) || World.anyInstalled()
                        || Driver.isInstalled() || !start.equals(signature.invoke(null)))
                    throw new AssertionError("Replay or restore failed "+seed);
                AttritionOracle.check(q,r,seed,GameActionManager.turn);
            }
        } finally {
            Cloner.disableCloneOpt=legacy;
            if(old==null) System.clearProperty(prop); else System.setProperty(prop,old);
        }
    }

    // Exercise both the compact-planner routing decision and a line longer
    // than the widest ordinary beam. Replay the returned clicks independently.
    private void repeatedDraws(String encounter,int hp,boolean compress) throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=73405L;
        spec.encounterKey=encounter;
        spec.relics=new String[0];
        spec.deck=new String[]{"Flash of Steel","Flash of Steel"};
        AbstractPlayer player=ExecutionCheck.room(spec,2);
        if(compress) {
            // Twelve live cards. Make room for the draw while keeping
            // the two attacks at the front of the selection screen.
            player.hand.addToTop(CardLibrary.getCopy("Purity"));
            player.hand.addToTop(CardLibrary.getCopy("Backflip"));
            for(int i=0;i<6;i++) player.hand.addToTop(CardLibrary.getCopy("Wound"));
            for(int i=0;i<2;i++) player.drawPile.addToTop(CardLibrary.getCopy("Wound"));
        } else if(encounter==null) {
            // A full hand still has a free draw slot once Flash is played.
            player.discardPile.addToTop(player.hand.group.remove(0));
            for(int i=0;i<9;i++) player.hand.addToTop(CardLibrary.getCopy("Wound"));
        }
        AbstractMonster enemy=AbstractDungeon.getMonsters().monsters.get(0);
        enemy.currentHealth=enemy.maxHealth=hp;
        int turn=GameActionManager.turn;
        String start=(String)signature.invoke(null);
        QuickSession job=ExecutionCheck.fastOnly(World.captureLive(),5000L);
        while(!job.advance(40L) && !job.paused()) { }
        ExecutionCheck.numericResult(job,"verified");
        Solver.Result r=job.result();
        if(r==null || !r.win || !r.planVerified || r.predictedTurns!=turn || r.endHp()!=spec.maxHealth ||
                r.potionsUsed!=0)
            throw new AssertionError("Missing repeated draw win "+job.tacticalCounters());
        int attacks=(hp+2)/3;
        if(compress?r.plan.size()<=attacks:r.plan.size()!=attacks)
            throw new AssertionError("Unexpected repeated draw plan length "+r.plan.size());
        checkTurns(r,turn,"repeated draws");
        if(!(Boolean)replay.invoke(null,World.captureLive(),r) || World.anyInstalled() ||
                Driver.isInstalled() || !start.equals(signature.invoke(null)))
            throw new AssertionError("Repeated draw replay or restore failed");
        Log.info("Repeated draws verified enemy="+enemy.id+" hp="+hp+" plays="+r.plan.size());
    }

    private enum CycleGoal { VICTORY, OPENING_LOOP, LOOP }

    // Natural deals, no fixed line. Check both fast starts and the two
    // openings that lost a verified victory with an overly long/short pass.
    private void cycleSetup(boolean watcher,long seed,int hash,int limit,int hp,String... deck) throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        if(watcher) {
            spec.playerClass="com.megacrit.cardcrawl.characters.Watcher";
            spec.maxHealth=72;
        }
        spec.relics=watcher?new String[]{"Bag of Preparation"}:
                new String[]{"Bag of Marbles","Lantern","Bag of Preparation"};
        cycleSetup(spec,CycleGoal.VICTORY,seed,hash,limit,hp,deck);
    }

    // One deal starts with the two draw cards but needs to find Purity.
    // The other starts with Purity and must draw the block finisher.
    private void cycleDraws(long seed,int hash,String first,String second,String last,String... relics) throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.playerClass="com.megacrit.cardcrawl.characters.Ironclad";
        spec.relics=relics;
        cycleSetup(spec,CycleGoal.OPENING_LOOP,seed,hash,8192,80,first,second,"Purity+","Master of Strategy+","Swift Strike",
                "Good Instincts","Defend_R","Strike_R","Defend_R","Strike_R","Master of Strategy+",
                "Defend_R","Strike_R","Defend_R",last);
    }

    private void watcherDraws(long seed,int hash,String first,String second,String last,String... relics) throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.playerClass="com.megacrit.cardcrawl.characters.Watcher";
        spec.maxHealth=72;
        spec.relics=relics;
        cycleSetup(spec,CycleGoal.OPENING_LOOP,seed,hash,8192,72,first,second,"Purity+","Master of Strategy+","Swift Strike",
                "Good Instincts","Defend_P","Strike_P","Defend_P","Strike_P","Master of Strategy+",
                "Defend_P","Strike_P","Defend_P",last);
    }

    // The last card in both draw piles is Purity. Spending both draws
    // to reach it leaves two cards outside the next five-card hand.
    private void delayedDraws() throws Exception {
        Synthetic.Spec ironclad=new Synthetic.Spec();
        ironclad.playerClass="com.megacrit.cardcrawl.characters.Ironclad";
        ironclad.relics=new String[]{"Bag of Preparation"};
        cycleSetup(ironclad,CycleGoal.LOOP,14,121987082,8192,50,"Finesse","Body Slam","Purity+",
                "Master of Strategy+","Swift Strike","Good Instincts","Defend_R","Strike_R","Defend_R",
                "Strike_R","Master of Strategy+","Defend_R","Strike_R","Defend_R","Finesse");
        Synthetic.Spec silent=new Synthetic.Spec();
        silent.playerClass="com.megacrit.cardcrawl.characters.TheSilent";
        silent.maxHealth=70;
        silent.relics=new String[]{"Letter Opener","Bag of Preparation"};
        cycleSetup(silent,CycleGoal.LOOP,14,919492340,8192,47,"Escape Plan","Strike_G","Purity+",
                "Master of Strategy+","Swift Strike","Good Instincts","Defend_G","Strike_G","Defend_G",
                "Strike_G","Master of Strategy+","Defend_G","Strike_G","Defend_G","Escape Plan");
    }

    // No target, discount outcome or action sequence is supplied. The
    // same budget includes finding the engine and turning it into a win.
    private void learnedDraws() throws Exception {
        Synthetic.Spec attacks=new Synthetic.Spec();
        attacks.playerClass="com.megacrit.cardcrawl.characters.Ironclad";
        attacks.relics=new String[]{"Bag of Preparation"};
        cycleSetup(attacks,CycleGoal.OPENING_LOOP,13,2030948402,8192,80,"Pommel Strike","Strike_R",
                "Purity+","Master of Strategy+","Swift Strike","Good Instincts","Good Instincts",
                "Madness+","Madness+","Strike_R","Master of Strategy+","Swift Strike",
                "Strike_R","Defend_R","Pommel Strike");
        Synthetic.Spec armor=new Synthetic.Spec();
        armor.playerClass="com.megacrit.cardcrawl.characters.Ironclad";
        armor.relics=new String[]{"Bag of Preparation"};
        cycleSetup(armor,CycleGoal.LOOP,13,924321203,8192,80,"Master of Strategy+","Madness+","Madness+",
                "Body Slam+","Shrug It Off","Shrug It Off","Good Instincts","Swift Strike","Swift Strike",
                "Swift Strike","Good Instincts","Purity+","Master of Strategy+","Defend_R","Strike_R");
        Synthetic.Spec refill=new Synthetic.Spec();
        refill.playerClass="com.megacrit.cardcrawl.characters.TheSilent";
        refill.maxHealth=70;
        refill.relics=new String[]{"Sundial","Bag of Preparation"};
        cycleSetup(refill,CycleGoal.OPENING_LOOP,12,636979061,8192,70,"Expertise+","Panache+","Purity+",
                "Master of Strategy+","Swift Strike","Good Instincts","Defend_G","Strike_G","Defend_G",
                "Strike_G","Master of Strategy+","Defend_G","Strike_G","Defend_G","Expertise+");
    }

    private void cycleSetup(Synthetic.Spec spec,CycleGoal goal,long seed,int hash,int limit,int hp,String... deck) throws Exception {
        spec.seed=seed;
        spec.encounterKey="Hexaghost";
        spec.deck=deck;
        for(int i=0;i<deck.length;i++) if(deck[i].endsWith("+")) {
            deck[i]=deck[i].substring(0,deck[i].length()-1);
            int n=spec.upgradeIndices.length;
            spec.upgradeIndices=java.util.Arrays.copyOf(spec.upgradeIndices,n+1);
            spec.upgradeIndices[n]=i;
        }
        RelicLibrary.resetForReload();
        RelicLibrary.initialize();
        ExecutionCheck.room(spec,7);
        String start=(String)signature.invoke(null);
        int turn=GameActionManager.turn;
        State initial=VanillaSnapshot.forSearch();
        if(initial.hash()!=hash) throw new AssertionError("Cycle opening changed "+seed+" "+initial.hash());
        World root=World.captureLive();
        BattlePlanner planner=new BattlePlanner(initial).searchToLimit();
        boolean done=planner.advanceTo(limit);
        // Other benchmark modes compile this class against older frozen
        // JARs too. Require the new metric only when running this check.
        int setupSteps=(int)BattlePlanner.class.getMethod("loopSetupSteps").invoke(planner);
        if(goal!=CycleGoal.VICTORY && (planner.loopWins()==0 || setupSteps<0 || planner.best()==null ||
                goal==CycleGoal.OPENING_LOOP && planner.best().turn!=turn ||
                !start.equals(signature.invoke(null)) || VanillaCompare.mismatch(initial)!=null))
            throw new AssertionError("No automatic loop win "+hash+" "+planner.depthCounters());
        if(planner.generated()>limit || !done && planner.generated()!=limit ||
                planner.best()==null || planner.invalid()!=0 || !initial.same(planner.initial()))
            throw new AssertionError("Cycle setup failed "+seed+" "+planner.depthCounters());
        Solver.Result r=new VanillaReplay(planner).verify(root,System.currentTimeMillis(),planner.generated());
        if(r==null || !r.win || !r.planVerified || r.potionsUsed!=0 || r.endHp()+r.postHeal<hp ||
                r.predictedTurns!=planner.best().turn || World.anyInstalled() || Driver.isInstalled() ||
                !start.equals(signature.invoke(null)))
            throw new AssertionError("Cycle setup replay or restore failed "+seed);
        checkTurns(r,turn,"cycle setup "+seed);
        Log.info("Cycle setup seed="+seed+" candidates="+planner.generated()+" loops="+planner.confirmedLoops()+" done="+done+
                " hp="+r.endHp()+" turn="+r.predictedTurns+" initial="+hash+" loopSetupSteps="+setupSteps);
    }

    static void run() throws Exception {
        NativeRegressionCheck test=new NativeRegressionCheck();
        if(Boolean.getBoolean("sts1bench.exactAttrition")) test.exactAttrition();
        if(!ExecutionCheck.LEGACY) {
            test.repeatedDraws(null,120,false);
            test.repeatedDraws(null,120,true);
            test.repeatedDraws("Hexaghost",600,false);
            test.cycleSetup(false,2,1947669613,8192,80,"Corruption+","Dark Embrace+","Burning Pact+",
                    "Strike_R","Dropkick","Swift Strike","Anger","Defend_R","Burning Pact+","Strike_R","Rage",
                    "Defend_R","Defend_R","Defend_R","Bash","Strike_R","Shrug It Off","True Grit+","Dropkick");
            test.cycleSetup(true,4,-1009278649,8192,72,"Purity+","Scrawl+","Adaptation+","Defend_P","Strike_P",
                    "Consecrate","Swift Strike","Strike_P","Strike_P","Strike_P","Defend_P","Defend_P","Defend_P",
                    "Master of Strategy+","Halt","InnerPeace","Eruption+");
            test.cycleSetup(true,16,711819422,32768,52,"Adaptation+","Scrawl+","MentalFortress","Halt",
                    "Defend_P","Swift Strike","Consecrate","Strike_P","Strike_P","Strike_P","Defend_P","InnerPeace","Eruption+");
            test.cycleSetup(false,6,586616972,32768,55,"Corruption+","Dark Embrace+","True Grit+","Strike_R",
                    "Dropkick","Swift Strike","Anger","Shrug It Off","Defend_R","True Grit+","Strike_R","Defend_R",
                    "Defend_R","Shrug It Off","Defend_R","Bash","Dropkick");
            test.cycleDraws(6,1286365927,"Pommel Strike+","Strike_R","Shrug It Off","Sundial","Bag of Preparation");
            test.cycleDraws(2,-430823971,"Finesse","Body Slam","Finesse","Bag of Preparation");
            // Spending the setup pass on permutations of the same Purity
            // selection used to leave too little work to find the discards.
            Synthetic.Spec discard=new Synthetic.Spec();
            discard.playerClass="com.megacrit.cardcrawl.characters.TheSilent";
            discard.maxHealth=70;
            discard.relics=new String[]{"Tingsha","Bag of Preparation"};
            test.cycleSetup(discard,CycleGoal.OPENING_LOOP,7,537620102,8192,70,"Prepared","Reflex+","Purity+","Master of Strategy+",
                    "Swift Strike","Good Instincts","Defend_G","Strike_G","Defend_G","Strike_G",
                    "Master of Strategy+","Defend_G","Strike_G","Defend_G","Prepared");
            // Detect the cycle after a draw, without any of the opening
            // pass's known pairs. One of the loops builds only block.
            test.watcherDraws(2,-1084393709,"EmptyMind","Strike_P","CutThroughFate","Sundial","Bag of Preparation");
            String[] shard={"Sundial","Bag of Preparation","PrismaticShard"};
            test.watcherDraws(2,778312220,"Sanctity","Body Slam+","Sanctity",shard);
            test.watcherDraws(2,-1012238147,"Sanctity","Body Slam+","EmptyMind",shard);
            // The five-card exhaust can destroy the only block finisher.
            // Keep it even when it starts ahead of the basic cards.
            test.watcherDraws(12,-265281336,"Sanctity","Body Slam+","Sanctity",shard);
            test.watcherDraws(13,1750081896,"Sanctity","Body Slam+","Sanctity",shard);
            test.delayedDraws();
            test.learnedDraws();
        }
        test.solve("complex","sentries",3118L,"wzyyZJZM5VrevKTeQxHo84j4kSMQYvs8GTu3wr3XvAA",72,7);
        test.solve("complex","sentries",77213988L,"Bs1FyICLsV5vPT4nsVVJrmgEYBCNiQYfVNXovF0nDZY",68,5);
        test.solve("field","red-boss",77118928L,"tI2fbG9N5DOWd4IVZXymRLFrm1LrWHf7GlcByvKN3jU",57,9);
        test.solve("field","green-knives",77213985L,"s2XVI4KSR3Uw6RUD99iwWa5oKym6H4d6KnhFgqxxTkA",70,4);
        test.solve("field","red-sentries",80377179L,"4wiJSMQCtx7k-PtdZIBupVUefhsgd811-76nrByfJ38",65,7);
        test.solve("field","red-boss",81042509L,"dTmqVUujs0C1G2_h7361NiGcQk6m5XdeB8oOXrjl8uA",65,7);
        test.solve("midfight","red-boss",80472227L,"3YvEtjeZ8MAz9bZZCtRJ3YCBTwURuqU4OJ5jWq1qunY",51,9);
        test.solve("complex","sentries",141891022L,"VrpyEKCC1wRjEvMLZAXPeGxmrfyaLm3hirbr6_qTD34",75,6);
        test.solve("midfight","red-sentries",142366243L,"OAIJ5YQJYRlzsu0BCzJQPzNQDeVBFwy4zS_emdhby6E",38,5);
        // The last call left this exact midfight room live and unchanged.
        ExecutionCheck.turnRetry();
        Log.info("EXECUTION PASS native-regressions");
    }
}
