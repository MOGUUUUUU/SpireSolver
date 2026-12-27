package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.monsters.exordium.SlimeBoss;
import sts1solver.drive.Driver;
import sts1solver.fast.CombatKernel;
import sts1solver.fast.CombatRng;
import sts1solver.fast.PhaseKernel;
import sts1solver.fast.PhasePlanner;
import sts1solver.fast.PhasePlanner.Position;
import sts1solver.fast.PhasePlanner.Proposal;
import sts1solver.fast.SlimeTurns;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static sts1solver.fast.TurnPlanner.*;

/** Plan, execute on an independent cold kernel, then replay on a native fork.
 * No main-search successor cache or native decision is used by the cold run. */
public final class PhaseKernelCheck {
    private static int resumedRoots,resumedActions,resumedWins;
    private final String digest=Digest.ofCurrent(),rng=RngStamp.of();
    private final World root;
    private final NativeTactics tactics=new NativeTactics();
    private final int turn,cardBase;
    private final String start,startRng;
    private final Input in;
    private final int[] offered=new int[CombatKernel.MAX_MOVES];
    private List<Solver.Step> proof;
    private int steps;

    private PhaseKernelCheck() { this(World.captureLive()); }

    private PhaseKernelCheck(World root) {
        this.root=root;
        root.install();
        try {
            turn=GameActionManager.turn;
            cardBase=AbstractDungeon.cardRandomRng.counter;
            start=Digest.ofCurrent();
            startRng=RngStamp.of();
            check(tactics.inspectInstalled(),"inspection "+tactics.stage()+" "+start);
        }
        finally { root.uninstall(); }
        in=tactics.input();
        check(in.frames[0]!=null && tactics.counters().contains("numericAI=true"),"native forecast");
    }

    private static void check(boolean ok,String detail) {
        if(!ok) throw new AssertionError("Phase kernel "+detail);
    }

    private static Synthetic.Spec spec(long seed,int ascension) {
        Synthetic.Spec s=new Synthetic.Spec();
        s.seed=seed;
        s.ascension=ascension;
        s.monsters=new String[]{SlimeBoss.class.getName()};
        s.relics=new String[0];
        return s;
    }

    private void restored() {
        check(!World.anyInstalled() && !Driver.isInstalled() && digest.equals(Digest.ofCurrent()) &&
                rng.equals(RngStamp.of()),"live state changed");
    }

    // The ordinary Legal.actions list may merge adjacent equal cards.
    // Ask the installed game about each physical slot and live target.
    private void targets(PhaseKernel kernel,Position pos,int[] slots) {
        AbstractPlayer player=AbstractDungeon.player;
        List<AbstractMonster> group=AbstractDungeon.getMonsters().monsters;
        for(int j=0;j<pos.count();j++) if(pos.enemy(j)>0) {
            AbstractMonster m=group.get(slots[j]);
            // Boss and both large slime classes use move 3 for Split.
            if(pos.kind(j)<=PhasePlanner.ACID)
                check(pos.splitting(j)==(m.nextMove==3),"split intent "+j);
        }
        long expected=0,actual=0;
        for(int i=0;i<player.hand.size();i++) {
            AbstractCard c=player.hand.group.get(i);
            if(Driver.needsEnemyTarget(c)) {
                for(int j=0;j<pos.count();j++) {
                    AbstractMonster m=group.get(slots[j]);
                    if(!m.isDeadOrEscaped() && Driver.playerCanUse(c,player,m)) expected|=1L<<(5*i+j+1);
                }
            } else if(Driver.playerCanUse(c,player,null)) expected|=1L<<(5*i);
        }
        int n=kernel.moves(pos,offered);
        check(n>0 && offered[n-1]==END,"missing END");
        for(int i=0;i<n-1;i++) {
            int move=offered[i],target=target(move);
            Action action=tactics.bind(move,slots,pos,false);
            check(action!=null && action.targetIndex==(target<0?-1:slots[target]),"unusable "+move);
            actual|=1L<<(5*action.handIndex+target+1);
        }
        check(actual==expected && Long.bitCount(actual)==n-1,"wrong physical targets");
    }

    private Position replay(int[] moves,Position[] planned,boolean win,int... resumeAt) {
        PhaseKernel kernel=tactics.splitKernel();
        check(kernel!=null,"missing split kernel "+start);
        Position[] states=new Position[moves.length+1];
        World[] captures=new World[moves.length];
        states[0]=kernel.root();
        for(int i=0;i<moves.length;i++) {
            Position p=states[i];
            int n=kernel.moves(p,offered),matches=0;
            for(int k=0;k<n;k++) {
                int target=target(offered[k]);
                check(target<0 || target<p.count() && p.enemy(target)>0,"offered dead target");
                if(offered[k]==moves[i]) matches++;
            }
            check(matches==1,"missing/duplicate move="+moves[i]+" step="+i);
            states[i+1]=new Position();
            check(kernel.step(p,states[i+1],moves[i]),"step refused "+i);
        }
        Position end=states[moves.length];
        check(kernel.moves(end,offered)==0 && !kernel.step(end,new Position(),END),"nonterminal");
        check((end.loss()<in.hp)==win,"outcome");
        if(win) for(int i=0;i<end.count();i++) check(end.enemy(i)==0,"survivor");
        restored();

        int[] slots=new int[4];
        ReplayPiles physical=new ReplayPiles(in);
        List<Action> path=new ArrayList<>(Collections.nCopies(moves.length,(Action)null));
        proof=Solver.replay(root,path,i->{
            Position p=states[i];
            // Dead slots stay put until the next wave, even with a gap
            // between two survivors or four children of the same two parents.
            if(i==0 || moves[i-1]==END) {
                int n=0;
                List<AbstractMonster> group=AbstractDungeon.getMonsters().monsters;
                for(int k=0;k<group.size();k++) if(!group.get(k).isDeadOrEscaped()) slots[n++]=k;
                check(n==p.count(),"survivor count at "+i);
            }
            String why=tactics.mismatch(p,slots);
            check(why==null,"cold step="+i+" "+why);
            if(planned!=null) {
                why=tactics.mismatch(planned[i],slots);
                check(why==null,"planner step="+i+" "+why);
            }
            why=physical.check();
            check(why==null,"physical step="+i+" "+why);
            targets(kernel,p,slots);
            for(int at:resumeAt) if(i==at) captures[i]=World.captureLive();
            boolean last=i+1==moves.length;
            check(last || physical.expect(p,moves[i],states[i+1]),"physical transition "+i);
            Action a=tactics.bind(moves[i],slots,p,last);
            check(a!=null,"binding step="+i);
            return a;
        });
        restored();
        check(proof.size()==moves.length && Solver.lastReplayFailedAt()<0,
                "step="+proof.size()+" "+Solver.lastReplayFailure());
        Solver.Step last=proof.get(proof.size()-1);
        check(last.endsInVictory()==win && last.hp==in.hp-end.loss() && last.turnAfter==end.round()+turn,
                "terminal HP/turn");
        if(win) {
            CombatRng.Position card=end.cardRandom();
            String target="cardRandom="+(cardBase+card.calls)+":"+
                    Long.toHexString(card.first)+":"+Long.toHexString(card.second)+",";
            check(last.rng.contains(target),"terminal random targets predicted="+target+" actual="+last.rng);
        }
        steps+=proof.size();
        for(int i:resumeAt) resume(captures[i],states[i],moves,i);
        return end;
    }

    private void resume(World room,Position prior,int[] moves,int first) {
        PhaseKernelCheck mid=new PhaseKernelCheck(room);
        PhaseKernel kernel=mid.tactics.splitKernel();
        check(kernel!=null,"resumed as ordinary fight "+mid.start);
        Position pos=kernel.root();
        int[] tail=new int[moves.length-first];
        // Capture renumbers faces and compacts dead targets. Preserve
        // physical hand positions and the original live enemy order.
        int[] targets=new int[prior.count()];
        int n=0;
        for(int i=0;i<targets.length;i++) if(prior.enemy(i)>0) targets[i]=n++;
        check(pos.count()==n && pos.round()==0 && pos.loss()==0 &&
                mid.in.hp==in.hp-prior.loss(),"wrong resumed root "+mid.start);
        for(int i=0;i<tail.length;i++) {
            int move=moves[first+i];
            if(move==END) tail[i]=END;
            else {
                int hand=index(move),to=target(move);
                if(pos.round()==0 && to>=0) to=targets[to];
                tail[i]=code(hand,pos.hand(hand),to,-1,0);
            }
            Position next=new Position();
            check(kernel.step(pos,next,tail[i]),"resumed step "+i+" at "+mid.start);
            pos=next;
        }
        mid.replay(tail,null,true);
        for(int i=0;i<tail.length;i++) sameStep(proof.get(first+i),mid.proof.get(i));
        if(n==4 && prior.cardRolls()==0 && resumedWins==0) mid.solveFromSplit();
        mid.root.install();
        try {
            check(mid.start.equals(Digest.ofCurrent()) && mid.startRng.equals(RngStamp.of()),
                    "resumed root mutated");
        } finally { mid.root.uninstall(); }
        restored();
        resumedRoots++;
        resumedActions+=tail.length;
    }

    private static void sameStep(Solver.Step a,Solver.Step b) {
        check(a.action.handIndex==b.action.handIndex && a.action.targetIndex==b.action.targetIndex &&
                a.hp==b.hp && a.turn==b.turn && a.turnAfter==b.turnAfter && a.rng.equals(b.rng) &&
                Arrays.equals(a.monsterHp,b.monsterHp) && a.endsInVictory()==b.endsInVictory() &&
                Digest.stable(a.digest).equals(Digest.stable(b.digest)),"resumed route diverged");
    }

    private void solveFromSplit() {
        QuickSession job=new QuickSession(root,10000,true,true,5200,true);
        while(!job.finished() && !job.paused()) job.advance(40L);
        Solver.Result result=job.result();
        ExecutionCheck.numericResult(job,"verified");
        check(job.finished() && result!=null && result.win && result.planVerified && result.lineFinished &&
                result.endHp()==in.hp && "phase".equals(job.searchPath()) &&
                job.tacticalCounters().contains("numericAI=true"),
                "midfight search "+job.planningSummary()+" "+job.tacticalCounters());
        List<Action> path=new ArrayList<>();
        for(Solver.Step step:result.plan) path.add(step.action);
        List<Solver.Step> replay=Solver.replay(root,path);
        check(Solver.lastReplayFailedAt()<0 && replay.size()==path.size() &&
                replay.get(replay.size()-1).endsInVictory(),"midfight plan could not replay");
        for(int i=0;i<path.size();i++) sameStep(result.plan.get(i),replay.get(i));
        restored();
        resumedWins++;
    }

    private void candidate(boolean basic) {
        AbstractMonster boss=AbstractDungeon.getMonsters().monsters.get(0);
        SlimeTurns ai=new SlimeTurns(AbstractDungeon.ascensionLevel,boss.nextMove,boss.damage.get(1).base,
                EnemySnapshot.snapshot(AbstractDungeon.aiRng));
        // The production candidate cap is deterministic. Wall time, JVM
        // warm-up and the UI scheduler must not decide whether this passes.
        PhasePlanner planner=new PhasePlanner(in,ai,ai.start(),boss.maxHealth,Long.MAX_VALUE,
                basic?460000:350000,basic?21:35,false);
        if(basic) {
            check(ai.acidAttacksAlone(),"changed opening for split setup");
            planner.prepareSplit();
        }
        Proposal line=planner.plan(basic?600:52);
        check(line.win && line.used==0,"no winning candidate");
        if(basic) check(line.loss<71 || line.loss==71 && line.round<=13,
                "SPLIT_SETUP loss="+line.loss+" turns="+(line.round+1));
        planner.fillCheckpoints();
        Position end=replay(line.moves,line.checkpoints,true);
        check(end.loss()==line.loss && end.round()==line.round,"planner result differs from cold replay");
        if(!basic) check(end.cardRolls()>0 && end.loss()==0 && end.round()==2,"missed random lethal");
    }

    private static int setupWin() {
        AbstractPlayer p=ExecutionCheck.room(spec(9330983860L,10));
        p.currentHealth=p.maxHealth=80;
        PhaseKernelCheck test=new PhaseKernelCheck();
        test.candidate(true);
        return test.steps;
    }

    private static int opening(long seed,String... cards) {
        Synthetic.Spec s=spec(seed,20);
        s.deck=new String[]{"Bludgeon","Wound","Wound","Wound","Wound"};
        AbstractPlayer p=ExecutionCheck.room(s);
        int blow=0;
        while(!"Bludgeon".equals(p.hand.group.get(blow).cardID)) blow++;
        p.hand.group.get(blow).upgrade();
        p.hand.applyPowers();
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=76;
        for(int i=cards.length-1;i>=0;i--) {
            String name=cards[i];
            boolean plus=name.endsWith("+");
            AbstractCard c=CardLibrary.getCopy(plus?name.substring(0,name.length()-1):name);
            if(plus) c.upgrade();
            p.drawPile.addToTop(c);
        }
        return blow;
    }

    private static int fourTargets() {
        int blow=opening(37821L,"Dagger Spray+","Dagger Spray","Wound","Wound","Wound",
                "Sword Boomerang+","Twin Strike+","Pummel+","Rip and Tear","Dagger Spray+",
                "Dagger Spray+","Dagger Spray+","Wound","Wound","Wound");
        PhaseKernelCheck test=new PhaseKernelCheck();
        test.candidate(false);
        // 76 - 42 = 34 per large slime. Two area attacks leave 14 per
        // child. Real card actions trigger every split on both lines.
        Position[] a=test.script(new int[][]{{blow,0},{END},{0,-1},{0,-1},{END},
                {0,-1},{0,1},{1,-1},{END},{0,-1},{0,-1}},1,2,4,5,6,7);
        Position[] b=test.script(new int[][]{{blow,0},{END},{0,-1},{0,-1},{END},
                {2,3},{3,-1},{0,-1}});
        check(a[5].count()==4 && b[5].count()==4,"expected two simultaneous splits");
        for(int j=0;j<4;j++) check(a[5].enemy(j)==14 && b[5].enemy(j)==14,"child HP");
        check(a[a.length-1].cardRolls()==6 && b[b.length-1].cardRolls()==3,"retarget rolls");
        // The same unmodified opening also permits a fatal third Slam.
        test.replay(new int[]{END,END,END,END,END,END,END,END,END},null,false);
        int original=test.steps;
        // Kill the second child, then target the fourth through the gap.
        // Pummel must still bind to the same physical monster after capture.
        test.script(new int[][]{{blow,0},{END},{0,-1},{0,-1},{END},
                {1,1},{1,3},{2,-1},{END},{0,-1}},6,8);
        return original;
    }

    private Position[] script(int[][] actions,int... resumeAt) {
        PhaseKernel kernel=tactics.splitKernel();
        Position[] states=new Position[actions.length+1];
        states[0]=kernel.root();
        int[] moves=new int[actions.length];
        for(int i=0;i<moves.length;i++) {
            int hand=actions[i][0];
            moves[i]=hand==END?END:code(hand,states[i].hand(hand),actions[i][1],-1,0);
            states[i+1]=new Position();
            check(kernel.step(states[i],states[i+1],moves[i]),"script step="+i);
        }
        replay(moves,states,true,resumeAt);
        return states;
    }

    private static void weakSplit() {
        int blow=opening(37821L,"Seeing Red+","Uppercut+","Neutralize+","Leg Sweep+","Wound",
                "Dagger Spray+","Dagger Spray+","Strike_R+","Wound","Wound",
                "Die Die Die+","Wound","Wound","Wound","Wound");
        // The first parent is weakened and vulnerable before splitting.
        // Its children lose those powers. The second keeps its own Weak
        // as it slides from index 1 to index 2, then back to 0 on capture.
        PhaseKernelCheck test=new PhaseKernelCheck();
        Position[] a=test.script(new int[][]{{blow,0},{END},{0,-1},{0,0},{0,0},{0,1},{END},
                {0,-1},{0,-1},{0,2},{END},{0,-1}},4,5,6,7,9,10);
        check(a[7].count()==3 && a[7].enemyWeak(0)==0 && a[7].enemyWeak(1)==0 &&
                a[7].enemyWeak(2)==2,"parent Weak did not follow surviving slime");
    }

    private static void weakenedPlayer() {
        int blow=opening(37828L,"Leg Sweep+","Wound","Wound","Wound","Wound",
                "Neutralize+","Dagger Spray+","Dagger Spray+","Dagger Spray","Wound",
                "Dagger Spray+","Dagger Spray+","Wound","Wound","Wound");
        PhaseKernelCheck test=new PhaseKernelCheck();
        // Both large slimes debuff the player. Resume with both durations
        // active and check their countdown through the next double split.
        Position[] a=test.script(new int[][]{{blow,0},{END},{0,0},{END},
                {0,0},{0,-1},{0,-1},{0,-1},{END},{0,-1},{0,-1}},4,5,8,9);
        check(a[4].playerWeak()==2 && a[4].playerFrail()==3 &&
                a[9].playerWeak()==1 && a[9].playerFrail()==2,"player debuff countdown");
    }

    public static void run() {
        resumedRoots=resumedActions=resumedWins=0;
        int setup=setupWin(),forks=fourTargets();
        weakSplit();
        weakenedPlayer();
        check(resumedWins>0,"no resumed phase plan verified");
        Log.info("PHASE KERNEL setupSteps="+setup+" branchSteps="+forks+" fourTargets=checked");
        Log.info("RESUMED PHASE roots="+resumedRoots+" actions="+resumedActions);
    }
}
