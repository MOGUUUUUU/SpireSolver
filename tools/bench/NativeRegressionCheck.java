package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import static sts1solver.fast.TurnPlanner.*;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.World;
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

    static void run() throws Exception {
        NativeRegressionCheck test=new NativeRegressionCheck();
        if(Boolean.getBoolean("sts1bench.exactAttrition")) test.exactAttrition();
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
