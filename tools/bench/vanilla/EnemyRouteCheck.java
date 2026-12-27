package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import sts1solver.drive.Driver;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.EnemyCatalog.*;

/** End-to-end solver exercise. Setup is deterministic and never plays an
 * action. Exactly one native winner verification is permitted in a job.
 * An independent check of the returned plan runs after the timer stops. */
public final class EnemyRouteCheck {
    private static final int MS=Integer.getInteger("enemy.ms",1500);
    private static final long SEED=Long.getLong("enemy.seed",71359L);
    private static final String LEVELS=System.getProperty("enemy.levels","0,20");
    private static final String IDS=System.getProperty("vanilla.cases","");
    private static int cases,verified,failed,loss,turns,steps,unordered;
    private static long generated,kernel;
    private static double millis;
    private static PrintWriter file;

    private static int field(String counters,String key) {
        String mark=" "+key+"=";
        int i=counters.indexOf(mark);
        if(i<0) throw new AssertionError("No "+key+" in "+counters);
        int start=i+mark.length();
        return Integer.parseInt(counters.substring(start,counters.indexOf(' ',start)));
    }
    private static void check(boolean ok,String message) {
        if(!ok) throw new AssertionError(message);
    }
    private static void unchanged(AbstractPlayer p,String digest,String rng) {
        check(!World.anyInstalled() && !Driver.isInstalled() && AbstractDungeon.player==p
                && digest.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"Changed root");
    }
    // The Heart can put Dazed and Void into the same hand. The native
    // end-turn action shuffles Ethereal triggers without using a run RNG.
    // Check both cards were in that particular hand and both were appended
    // together. Only this adjacent pair can differ on subsequent steps.
    private static String etherealPair(Solver.Step prev,Solver.Step now) {
        if(prev==null || !now.action.isEndTurn()) return null;
        String digest=prev.digest;
        int h=digest.indexOf(" H="),d=digest.indexOf(" D=",h);
        int e=digest.indexOf(" E=",d),m=digest.indexOf(" | M",e);
        if(h<0 || d<h || e<d || m<e) return null;
        List<String> hand=Arrays.asList(digest.substring(h+3,d).split(","));
        if(!hand.contains("Dazed") || !hand.contains("Void")) return null;
        String prefix=digest.substring(e,m)+(m==e+3?"":",");
        if(now.digest.contains(prefix+"Dazed,Void | M")) return prefix+"Dazed,Void";
        if(now.digest.contains(prefix+"Void,Dazed | M")) return prefix+"Void,Dazed";
        return null;
    }
    private static boolean replay(Solver.Result result) {
        List<Action> path=new ArrayList<>();
        for(Solver.Step step:result.plan) path.add(step.action);
        List<Solver.Step> actual=Solver.replay(World.captureLive(),path);
        if(actual.size()!=path.size() || Solver.lastReplayFailedAt()>=0) return false;
        String from=null,to=null;
        for(int i=0;i<path.size();i++) {
            Solver.Step e=result.plan.get(i),a=actual.get(i);
            if(e.hp!=a.hp || e.block!=a.block || e.energy!=a.energy || e.turnAfter!=a.turnAfter
                    || e.endsInVictory()!=a.endsInVictory() || !e.rng.equals(a.rng)
                    || !Arrays.equals(e.monsterHp,a.monsterHp)) return false;
            if(!ReplayEquivalence.sameStep(e,Digest.stable(e.digest),Digest.stable(a.digest))) return false;
            if(!e.digest.equals(a.digest) && from==null && i>0) {
                from=etherealPair(result.plan.get(i-1),e);
                to=etherealPair(actual.get(i-1),a);
            }
            String digest=from!=null && to!=null?e.digest.replace(from,to):e.digest;
            if(!digest.equals(a.digest)) {
                Log.info("ENEMY digest step="+i+" expected="+e.digest+" actual="+a.digest);
                return false;
            }
        }
        if(from!=null) unordered++;
        return actual.get(actual.size()-1).endsInVictory();
    }

    static Synthetic.Spec setup(int k,int level) {
        Synthetic.Spec s=EnemyCheck.spec(k,level);
        // A single late-game Ironclad fixture, identical for every enemy.
        // Neither monster HP nor the initial intent is changed.
        s.maxHealth=115;
        s.seed=SEED+level*79L+k*191L;
        s.deck=new String[]{"Whirlwind","Whirlwind","Whirlwind","Limit Break","Impervious"};
        s.upgradeIndices=new int[]{0,1,2,3,4};
        s.relics=new String[]{"Vajra","Chemical X","Philosopher's Stone","Lantern",
                "Torii","TungstenRod","ClockworkSouvenir","Ginger","Shuriken",
                "Ornamental Fan","Self Forming Clay"};
        return s;
    }

    private static void trial(int k,int a) throws Exception {
        Synthetic.Spec spec=setup(k,a);
        AbstractPlayer p=ExecutionCheck.room(spec);
        int start=p.currentHealth;
        AbstractMonster monster=AbstractDungeon.getMonsters().monsters.get(EnemyCheck.slot(k));
        check(monster.currentHealth>0 && monster.currentHealth==monster.maxHealth,"Invalid enemy root");
        String digest=Digest.ofCurrent(),rng=RngStamp.of();
        long t=System.nanoTime();
        QuickSession job=new QuickSession(World.captureLive(),MS,false);
        for(int i=0;i<4096 && !job.finished() && !job.paused();i++) job.advance(20L);
        double time=(System.nanoTime()-t)*1e-6;
        unchanged(p,digest,rng);
        String counters=job.tacticalCounters()+" ";
        check(job.finished() || job.paused(),"Did not settle "+counters);
        Solver.Result r=job.result();
        boolean victory=r!=null && r.win && r.planVerified && r.lineFinished && r==job.verifiedWinner()
                && !r.escaped && !r.plan.isEmpty() && !r.forcedUnsatisfied && r.potionsUsed==0;
        int samples=field(counters,"samples"),attempts=field(counters,"attempts");
        int reject=field(counters,"rejected"),actions=field(counters,"kernelSteps"),expanded=field(counters,"rounds");
        boolean numeric=job.numericOnly() && job.nodes()==0 && job.workNodes()>0 && samples==0
                && counters.contains(" numericAI=true ") && attempts==(victory?1:0) && reject==0;
        boolean confirmed=victory && replay(r);
        unchanged(p,digest,rng);
        boolean success=confirmed && numeric && "verified".equals(job.numericStatus()) && "vanilla".equals(job.searchPath());
        int damage=confirmed?start-r.endHp():0;
        cases++;
        if(success) { verified++; loss+=damage; turns+=r.predictedTurns; steps+=r.plan.size(); }
        else failed++;
        millis+=time; generated+=job.workNodes(); kernel+=actions;
        StringBuilder route=new StringBuilder();
        if(victory) for(Solver.Step step:r.plan) route.append(step.action.label).append(" / ");
        file.printf(Locale.ROOT,"%s\t%d\t%d\t%s\t%s\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%.3f\t%b\t%s\t%d\t%d\t%b\t%s\t%s%n",
                species(k),a,spec.seed,job.numericStatus(),job.searchPath(),job.nodes(),samples,attempts,reject,
                job.workNodes(),expanded,actions,time,victory,confirmed?Integer.toString(damage):"",
                victory?r.predictedTurns:0,victory?r.plan.size():0,confirmed,job.diagnostic().replace('\t',' '),route);
        file.flush();
        Log.info("ENEMY ROUTE "+(success?"PASS ":"FAIL ")+species(k)+" A"+a+" "+job.numericStatus()+
                " ms="+(int)time+" work="+job.workNodes()+" loss="+(confirmed?damage:"?")+
                " replay="+confirmed+(success?"":" "+job.diagnostic()+counters));
    }

    public static void run() throws Exception {
        List<String> filter=Arrays.asList(IDS.split(","));
        try(PrintWriter table=new PrintWriter("enemy-routes.tsv","UTF-8")) {
            file=table;
            file.println("species\tascension\tseed\tstatus\tpath\tnative\tsamples\tattempts\trejected\tcandidates\texpanded\tkernelSteps\tms\tvictory\tloss\tturns\tlength\tchecked\tdiagnostic\tline");
            for(String level:LEVELS.split(",")) for(int k=1;k<=COUNT;k++) {
                if(!IDS.isEmpty() && !"all".equals(IDS) && !filter.contains(species(k))) continue;
                trial(k,Integer.parseInt(level.trim()));
            }
        }
        Log.info("ENEMY ROUTES cases="+cases+" verified="+verified+" failed="+failed+" loss="+loss+
                " turns="+turns+" actions="+steps+" candidates="+generated+" kernel="+kernel+" ms="+(int)millis+
                " unorderedEthereal="+unordered);
        check(cases>0 && failed==0,"Unverified enemy routes "+failed+"/"+cases);
    }
}
