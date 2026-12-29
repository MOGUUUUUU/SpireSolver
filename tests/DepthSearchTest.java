package sts1solver.fast.vanilla;

import java.util.ArrayList;
import java.util.Arrays;
import sts1solver.fast.vanilla.BattlePlanner.Path;

/** Exhaust all one-turn decisions with the public interpreter, including
 * nested picker ranks. An overwhelmingly lethal intent bounds the tree. */
public final class DepthSearchTest {
    private static State fight(int hp,String... hand) {
        State s=new State();
        s.player.hp=5;
        s.player.maxHp=30;
        Unit m=new Unit(hp);
        m.species=m.id="Cultist";
        m.enemy=new int[]{EnemyCatalog.CULTIST,1000};
        m.nextMove=1;
        m.moves.add(1);
        m.attack=1000;
        m.intent="ATTACK";
        s.enemies=new Unit[]{m};
        for(String id:hand) s.hand.add(s.create(id,false));
        return s;
    }

    private int candidates,wins,hp=-1;
    private void exhaust(State s) {
        assert s.turn==1;
        ArrayList<Move> moves=new ArrayList<>();
        BattlePlanner.legalMoves(new Combat(s),moves,false);
        for(Move base:moves) {
            int[] ranks=new int[0];
            do {
                Combat c=new Combat(s.copy());
                c.step(base.with(ranks),true);
                candidates++;
                if(c.s.won()) {
                    wins++;
                    hp=Math.max(hp,ItemRules.victoryHp(c.s));
                } else if(!c.s.ended && !c.s.lost()) exhaust(c.s);
                ranks=c.choices.next();
            } while(ranks!=null);
        }
    }
    private static void coverage(int enemy) {
        State root=fight(enemy,"Survivor","Strike_R","Bite","Flex","Defend_R");
        root.energy=5;
        State original=root.copy();
        DepthSearchTest oracle=new DepthSearchTest();
        oracle.exhaust(root);
        assert oracle.candidates>100;
        assert (oracle.wins==0)==(enemy>20);
        for(long cap:new long[]{0,4096,32768,1<<24}) {
            SearchMemory memory=new SearchMemory(cap);
            BattlePlanner planner=new BattlePlanner(root);
            DepthSearch dfs=planner.startDepth(memory,false);
            assert !planner.advance(System.nanoTime()-1,Long.MAX_VALUE);
            assert planner.generated()==0;
            int limit=1;
            while(!planner.advanceTo(limit)) {
                assert !planner.exhausted() && planner.generated()==limit;
                limit+=17;
                if(limit>100000) throw new AssertionError(dfs.counters());
            }
            assert planner.finished() && planner.exhausted() && !planner.atCeiling():dfs.counters();
            assert dfs.invalid==0 && root.same(original);
            assert dfs.backtracks>0 && memory.highWater<=cap && memory.bytes==0;
            assert dfs.parked==dfs.reopened;
            if(cap==0) assert dfs.rounds>1 && dfs.restored>0;
            if(cap==4096) assert dfs.compressed>0 && dfs.parked>0;
            if(cap==(1<<24)) {
                assert dfs.parked>0 && dfs.rounds==1;
                if(dfs.memory.hits==0) assert dfs.generated==oracle.candidates:dfs.counters()+" vs "+oracle.candidates;
            }
            if(oracle.wins==0) assert planner.best()==null;
            else {
                Combat replay=new Combat(original.copy());
                for(Move move:planner.best().moves) replay.step(move,true);
                assert replay.s.won() && ItemRules.victoryHp(replay.s)==oracle.hp;
            }
        }
    }

    private static void bounds() {
        State s=fight(1,"Strike_R","HandOfGreed");
        BattlePlanner planner=new BattlePlanner(s).searchToLimit();
        assert planner.advanceTo(100);
        assert planner.atCeiling() && planner.best().goldDelta==20;
        s.hand.add(s.create("Armaments",false));
        assert !new VictoryBound(s).excludes(s,planner.best());
        State unknown=fight(1,"Strike_R","Discovery");
        assert !new VictoryBound(unknown).excludes(unknown,planner.best());
        s.enemy(0).enemy[0]=EnemyCatalog.SLIME_BOSS;
        assert VictoryBound.kills(s)==4;
        s.enemy(0).enemy[0]=EnemyCatalog.ACID_SLIME_L;
        assert VictoryBound.kills(s)==2;
        s.enemy(0).minion=true;
        assert VictoryBound.kills(s)==0;

        State a=fight(15,"Feed");
        assert new VictoryBound(a).hp(a,1)==33;
        a.counter("WarpedTongs",0);
        assert new VictoryBound(a).hp(a,1)==34;
        State b=fight(20,"Reaper");
        assert new VictoryBound(b).hp(b,1)==30;
        b.counter("Mark of the Bloom",0);
        assert new VictoryBound(b).hp(b,1)==5;
        State c=fight(15,"Bash");
        c.counter("Meat on the Bone",0);
        c.player.hp=18;
        assert new VictoryBound(c).hp(c,1)==27;
        c.counter("FaceOfCleric",0);
        assert new VictoryBound(c).hp(c,1)==28;
        State d=fight(15,"Bash");
        d.counter("Lizard Tail",-1);
        assert new VictoryBound(d).hp(d,1)==15;
    }

    private static void collision() {
        State s=fight(20,"Strike_R");
        SearchMemory m=new SearchMemory(1<<20);
        State different=s.copy();
        different.misc.random(9);
        assert different.hash()==s.hash();
        m.remember(s,s.hash());
        assert m.closed(s.copy(),s.hash()) && !m.closed(different,different.hash());
        assert m.reserve(m.budget-m.bytes);
        m.poll();
        assert m.compact && m.dropped==1 && !m.closed(s,s.hash());
    }

    private static void interrupted() {
        State s=fight(30,"Survivor","Strike_R","Bite","Flex","Defend_R");
        BattlePlanner combined=new BattlePlanner(s).searchToLimit();
        assert !combined.advanceTo(1) && !combined.exhausted();
        combined.resume();
        assert combined.advanceTo(100000) && combined.exhausted();
        assert combined.best()==null && !combined.atCeiling();
        assert !combined.depthCounters().contains(" dfs=0 ");
        // Unknown rules block proof even if no known action wins.
        State gap=fight(50,"Strike_R");
        gap.enemy(0).enemy[0]=EnemyCatalog.UNKNOWN;
        BattlePlanner unsupported=new BattlePlanner(gap);
        unsupported.startDepth(new SearchMemory(4096),false);
        assert unsupported.advanceTo(100) && unsupported.invalid()>0;
        assert !unsupported.exhausted() && !unsupported.atCeiling() && unsupported.best()==null;
    }

    // Neither a timer yield nor ending a grant in the middle of the
    // opening or a guide block may alter the DFS traversal at equal work.
    private static void interleave(int hp) {
        State root=fight(hp,"Dagger Throw","Strike_G","Strike_G","Strike_G","Strike_G");
        root.player.hp=root.player.maxHp=64;
        root.enemy(0).enemy[1]=root.enemy(0).attack=6;
        root.belt(1);
        root.potions[0]="Strength Potion";
        root.potency[0]=2;
        root.price[0]=4;
        State original=root.copy();
        BattlePlanner whole=new BattlePlanner(root),sliced=new BattlePlanner(root);
        DepthSearch a=whole.startDepth(new SearchMemory(64L<<20),true);
        DepthSearch b=sliced.startDepth(new SearchMemory(64L<<20),true);
        int limit=190003;
        if(whole.advanceTo(limit)) throw new AssertionError("Expected a suspended search");
        while(sliced.generated()<limit) {
            int before=sliced.generated();
            int stop=Math.min(limit,before+997);
            if(b.advance(System.nanoTime()+500000L,Long.MAX_VALUE,stop))
                throw new AssertionError("Expected a suspended slice");
            assert sliced.generated()<=stop;
            // Force a yield even on an already warmed VM.
            int at=sliced.generated();
            assert !sliced.advance(System.nanoTime()-1,Long.MAX_VALUE);
            assert sliced.generated()==at;
            if(at==before && sliced.advanceTo(stop)) throw new AssertionError("Unexpected completion");
        }
        assert whole.generated()==sliced.generated() && whole.steps()==sliced.steps();
        assert a.generated>0 && a.parked>0 && whole.expanded()==sliced.expanded();
        assert whole.depthCounters().equals(sliced.depthCounters()):
                whole.depthCounters()+" vs "+sliced.depthCounters();
        assert a.handoff>0 && a.handoff<=BattlePlanner.REUSE_CANDIDATES;
        if(whole.longFight()) assert a.handoff==a.openingWork;
        else if(whole.guideWin()==null) assert a.handoff==BattlePlanner.REUSE_CANDIDATES;
        assert (whole.best()==null)==(sliced.best()==null);
        if(whole.best()!=null)
            assert whole.best().moves.toString().equals(sliced.best().moves.toString());
        assert root.same(original);
    }

    private static void firstGuideWin() {
        State root=fight(26,"Strike_R","Strike_R","Strike_R","Strike_R","Strike_R");
        root.player.hp=root.player.maxHp=64;
        root.enemy(0).enemy[1]=root.enemy(0).attack=6;
        BattlePlanner planner=new BattlePlanner(root);
        DepthSearch dfs=planner.startDepth(new SearchMemory(1<<24),true);
        while(planner.best()==null) {
            if(planner.generated()>=10000 || planner.advanceTo(planner.generated()+1))
                throw new AssertionError("Expected an early non-terminal win");
        }
        assert dfs.generated==0 && dfs.handoff==planner.generated();
        assert !planner.advanceTo(planner.generated()+1) && dfs.generated==1;
    }

    private static void packedQueue() {
        SearchMemory m=new SearchMemory(1<<16);
        BranchQueue q=new BranchQueue(m);
        Path common=new Path(null,Move.drink(2,-1,0,3,Integer.MAX_VALUE));
        int[][] answers=new int[21][];
        answers[0]=new int[0];
        answers[20]=new int[]{0,2,Integer.MAX_VALUE};
        for(int i=0;i<200;i++) {
            Path p=new Path(common,Move.play(14,6,i));
            q.moves[0]=Move.END_TURN;
            q.moves[1]=Move.select(0x3ffffe);
            q.moves[2]=Move.play(15,7,0x3fffff);
            q.moves[3]=Move.drink(1,-1,Integer.MAX_VALUE,5);
            answers[20][0]=i;
            if(!q.add(p,4,answers.length,answers)) throw new AssertionError();
        }
        // A failed oversized record must not corrupt either dictionary.
        if(q.add(null,0,1,new int[][]{new int[20000]})) throw new AssertionError();
        if(!q.add(common,0,0,new int[0][])) throw new AssertionError();
        assert q.shared==200 && m.bytes>8192 && m.highWater<=m.budget;
        for(int i=0;i<200;i++) {
            q.remove();
            assert q.count==4 && q.slots==21;
            assert q.prefix.length==2 && q.prefix.move.slot==14 && q.prefix.move.target==6;
            assert Arrays.equals(q.prefix.move.ranks,new int[]{i});
            assert Arrays.equals(q.prefix.prior.move.ranks,new int[]{0,3,Integer.MAX_VALUE});
            assert q.moves[0]==Move.END_TURN;
            assert q.moves[1].kind==Move.SELECT && q.moves[1].ranks[0]==0x3ffffe;
            assert q.moves[2].slot==15 && q.moves[2].target==7 && q.moves[2].ranks[0]==0x3fffff;
            assert Arrays.equals(q.moves[3].ranks,new int[]{Integer.MAX_VALUE,5});
            assert q.answers[0].length==0 && q.answers[5]==null;
            assert Arrays.equals(q.answers[20],new int[]{i,2,Integer.MAX_VALUE});
            q.answers[20][1]=-1;
        }
        q.remove();
        assert q.prefix.length==1 && q.count==0 && q.slots==0;
        assert q.empty() && m.bytes==0;
    }

    private static void pool() {
        SearchMemory m=new SearchMemory(1<<20);
        State root=fight(50,"Bite");
        SearchMemory.Snapshot first=m.save(root);
        long charge=m.bytes;
        root.edit(1).damage++;
        assert charge>0 && !first.state.same(root);
        m.recycle(first);
        assert m.bytes==charge;
        SearchMemory.Snapshot next=m.save(root);
        assert next==first && next.state.same(root) && m.bytes==charge;
        next.state.edit(1).damage++;
        assert !next.state.same(root);
        m.recycle(next);
        assert m.reserveCursor(m.budget);
        assert m.bytes==m.budget;
        m.release(m.budget);
        assert m.bytes==0 && m.created==1 && m.reused==1;
    }

    private static void coldReplay() {
        State root=fight(200,"Strike_R","Defend_R","Bite","Strike_R","Defend_R","Bite","Strike_R");
        root.energy=7;
        State original=root.copy();
        DepthSearchTest oracle=new DepthSearchTest();
        oracle.exhaust(root);
        BattlePlanner planner=new BattlePlanner(root);
        SearchMemory memory=new SearchMemory(1<<24);
        DepthSearch dfs=planner.startDepth(memory,false);
        int limit=1;
        while(!planner.advanceTo(limit)) {
            limit+=13;
            if(limit>200000) throw new AssertionError(dfs.counters());
        }
        assert planner.exhausted() && dfs.invalid==0 && planner.best()==null && oracle.wins==0;
        assert dfs.parked>512 && dfs.reopened==dfs.parked && dfs.restored>0:dfs.counters();
        assert memory.reused>memory.created && memory.bytes==0 && root.same(original);
        assert dfs.rounds==1 && dfs.generated-dfs.restored==oracle.candidates:dfs.counters();
    }

    // A live incumbent, a lethal end turn and a discard picker. Enough
    // paths survive to wrap the hot rings and yield during cold replay.
    private static void mixedReplay() {
        State root=fight(24,"Strike_R","Defend_R","Bite","Strike_R","Survivor","Bite","Strike_R");
        root.energy=7;
        State original=root.copy();
        DepthSearchTest oracle=new DepthSearchTest();
        oracle.exhaust(root);
        BattlePlanner whole=new BattlePlanner(root),sliced=new BattlePlanner(root);
        DepthSearch a=whole.startDepth(new SearchMemory(16L<<20),false);
        DepthSearch b=sliced.startDepth(new SearchMemory(16L<<20),false);
        assert whole.advanceTo(1000000);
        for(int limit=1;!sliced.advanceTo(limit);limit+=31) {
            assert sliced.generated()==limit && limit<1000000;
            sliced.resume();
        }
        assert whole.exhausted() && sliced.exhausted() && whole.invalid()==0;
        assert a.parked>512 && a.parked==a.reopened && a.restored>0 && a.rounds==1;
        assert a.memory.highWater<=a.memory.budget && a.memory.bytes==0 && b.memory.bytes==0;
        assert a.counters().equals(b.counters()) && whole.steps()==sliced.steps();
        for(BranchScheduler.Lane lane:a.pending.lanes)
            assert lane.taken>0 && lane.parked==lane.taken:a.counters();
        assert whole.best().moves.toString().equals(sliced.best().moves.toString());
        Combat replay=new Combat(root.copy());
        for(Move move:sliced.best().moves) replay.step(move,true);
        assert replay.s.won() && ItemRules.victoryHp(replay.s)==oracle.hp;
        assert root.same(original);
    }

    private static void lanes(boolean lowLoss) {
        SearchMemory memory=new SearchMemory(8L<<20);
        BranchScheduler scheduler=new BranchScheduler(memory);
        State state=new State();
        int records=800;
        int[] read=new int[scheduler.lanes.length];
        for(int id=0;id<read.length;id++) {
            BranchScheduler.Lane lane=scheduler.lanes[id];
            Path base=new Path(null,Move.select(id,7));
            int[][] cursor={null,{0,id}};
            for(int i=0;i<records;i++) {
                state.gold=id*records+i;
                cursor[1][0]=i;
                lane.queue.moves[0]=Move.play(0,id,i);
                if(!lane.queue.add(new Path(base,Move.select(i,id)),1,2,cursor)) throw new AssertionError();
                lane.remember(state);
            }
        }
        int cycle=lowLoss?27:15;
        BranchScheduler.Lane costly=null;
        for(int n=0;n<read.length*records;n++) {
            if(n==cycle) {
                // All lanes are continuously backlogged. Zero-cost tasks
                // must still yield in the configured proportions.
                assert scheduler.normal.taken==cycle-3;
                assert scheduler.finish.taken==2 && scheduler.choice.taken==1;
                assert scheduler.compress()>0;
            }
            BranchScheduler.Lane lane=scheduler.next();
            if(n>cycle && n<64) assert lane!=costly;
            if(n==cycle) costly=lane;
            SearchMemory.Snapshot hot=lane.remove();
            BranchQueue queue=lane.queue;
            int id=queue.prefix.prior.move.ranks[0],i=read[id]++;
            assert scheduler.lanes[id]==lane && queue.prefix.length==2;
            assert Arrays.equals(queue.prefix.move.ranks,new int[]{i,id});
            assert queue.count==1 && queue.moves[0].target==id && queue.moves[0].ranks[0]==i;
            assert queue.slots==2 && queue.answers[0]==null && Arrays.equals(queue.answers[1],new int[]{i,id});
            if(n<cycle) assert hot!=null && hot.state.gold==id*records+i;
            else assert hot==null;
            memory.recycle(hot);
            // One unusually expensive task yields to cheaper work.
            lane.charge(n==cycle?10000:n<cycle?0:1,lowLoss);
        }
        for(int i=0;i<read.length;i++) assert read[i]==records && scheduler.lanes[i].queue.empty();
        scheduler.clear();
        memory.clear();
        assert memory.bytes==0 && memory.highWater<=memory.budget;
    }

    public static void main(String[] args) {
        lanes(true);
        lanes(false);
        mixedReplay();
        coverage(30);
        coverage(12);
        bounds();
        collision();
        interrupted();
        interleave(120);
        interleave(180);
        firstGuideWin();
        packedQueue();
        pool();
        coldReplay();
    }
}
