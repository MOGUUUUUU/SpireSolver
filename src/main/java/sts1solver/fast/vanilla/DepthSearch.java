package sts1solver.fast.vanilla;

import java.util.ArrayList;
import java.util.Arrays;
import sts1solver.fast.CombatRng;
import sts1solver.fast.VictoryOrder;
import sts1solver.fast.vanilla.BattlePlanner.Path;
import sts1solver.fast.vanilla.BattlePlanner.Result;
import sts1solver.fast.vanilla.SearchMemory.Snapshot;

/**
 * Ordered, resumable depth-first branch and bound. The root cursor owns
 * coverage independently of every heuristic pass. Beam rejections, evictions
 * and abandoned pickers therefore require no individual archive records.
 */
final class DepthSearch {
    private static final int WARM_WORK=BattlePlanner.REUSE_CANDIDATES, BLOCK=2048;
    private static final int HISTORY_WARMUP=1<<20;
    private final BattlePlanner guide;
    private final BattlePlanner.Revisit revisit,recall;
    private BattlePlanner opening;
    private BattlePlanner beltTrial;
    private int remainingSlots;
    long beltWork;
    private final State root;
    private final VictoryOrder order;
    private final VictoryBound bound;
    final SearchMemory memory;
    private final Combat simulation=new Combat(new State());
    private final ArrayList<Frame> stack=new ArrayList<>();
    private int top=-1,depthLimit=128,discrepancies=1;
    private int blockLeft=BLOCK;
    private boolean guiding,guideDone,started,restart,improved;
    private long pollAt;
    long handoff;
    private Result priorGuide;
    private final ArrayList<Result> priced;
    boolean priceConflict;
    Result winner;
    boolean done,ceiling,exhausted;
    String failure="";
    long generated,expanded;
    int invalid,openingWork,openingExpanded,openingLoops,openingLoopWins;
    int openingSetup=Integer.MAX_VALUE;
    long steps,pruned,restored,compressed,backtracks,rounds,parked,reopened;
    final BranchScheduler pending;
    private BranchScheduler.Lane active;
    private long taskStart;
    private final int finishHp;
    private Path[] replay=new Path[16];
    private int replayIndex=-1,replaySize;
    private long prefixHits,hotHits;
    private final State restoredState=new State();
    private final Combat restore=new Combat(restoredState);

    // Every legal action has its own mixed-radix answer cursor. The cursor
    // survives other actions, time slicing, and snapshot eviction.
    private static final class Edge {
        Move move;
        Snapshot hot;
        int hash;
        long score;
    }
    private static final class Frame {
        final State state=new State();
        final Combat legality=new Combat(state);
        final ArrayList<Move> moves=new ArrayList<>();
        Path prefix;
        Edge[] edges=new Edge[0];
        int[][] answers=new int[0][];
        int index,size,take,page,allowance,hash;
        long work;
        boolean cut,suffix;

        void open(State s,int hash,Path path,int left,long generated) {
            state.copyFrom(s);
            prefix=path;
            allowance=left;
            this.hash=hash;
            work=generated;
            cut=suffix=false;
            page=index=size=take=0;
            moves.clear();
            BattlePlanner.legalMoves(legality,moves,false);
            if(edges.length<moves.size()) {
                int old=edges.length;
                edges=Arrays.copyOf(edges,moves.size());
                for(int i=old;i<edges.length;i++) edges[i]=new Edge();
                answers=new int[edges.length][];
            } else Arrays.fill(answers,null);
        }
    }

    DepthSearch(BattlePlanner guide,State root,VictoryOrder order,SearchMemory memory,boolean guided) {
        this.guide=guide;
        revisit=guided?guide.new Revisit():null;
        recall=guided?guide.new Revisit(new ActionHistory()):null;
        this.root=root;
        this.order=order;
        this.memory=memory;
        pending=new BranchScheduler(memory);
        finishHp=Math.max(18,enemyHp(root)/4);
        boolean trade=root.relic(ItemIndex.Relic.LIZARD_TAIL.id) || root.relic(ItemIndex.Relic.OMAMORI.id);
        for(int price:root.price) trade|=price>0;
        priced=guided && trade && order==VictoryOrder.HP_FIRST?new ArrayList<Result>():null;
        if(!guided) started=guideDone=true;
        else if(guide.longFight()) opening=new BattlePlanner(root,order,false);
        bound=new VictoryBound(root);
        memory.monotoneHp=bound.monotoneHp();
        simulation.choices.reuseOrders();
    }
    int depth() { return top<0?0:stack.get(top).state.turn-root.turn; }
    String progress() {
        if(!started) return "开局束搜索";
        return "深搜 "+(top+1)+" 层 · 待回溯 "+(parked-reopened)+
                " · 缓存约 "+(memory.bytes>>20)+"/"+(memory.budget>>20)+" MiB";
    }
    String counters() {
        return " opening="+openingWork+" openingLoops="+openingLoops+" openingLoopWins="+openingLoopWins+
                " handoff="+handoff+" beltWork="+beltWork+" dfs="+generated+" dfsExpanded="+(expanded-openingExpanded)+" backtracks="+backtracks+
                " bounded="+pruned+" memoHits="+memory.hits+" memoStores="+memory.writes+
                " memoDeferred="+memory.deferredHits+" memoDeferredStores="+memory.deferredWrites+
                " memoDominated="+memory.hpHits+" parked="+parked+" reopened="+reopened+" compressed="+compressed+
                " restored="+restored+" releasedPages="+memory.dropped+
                pending.counters()+
                " snapshotNew="+memory.created+" snapshotReuse="+memory.reused+
                " hotHits="+hotHits+" prefixHits="+prefixHits+
                " archiveBytes="+memory.bytes+" archivePeak="+memory.highWater+" archiveLimit="+memory.budget+
                " ceiling="+ceiling+" exhausted="+exhausted+" priceConflict="+priceConflict+" dfsRounds="+rounds+
                (revisit==null?"":" reviews="+revisit.reviews+" revisitPasses="+revisit.passes+" revisitSkipped="+revisit.skipped+
                        " revisitWork="+revisit.work+" revisitWins="+revisit.improvements+
                        " historyLines="+recall.reviews+" historyPasses="+recall.passes+" historyHits="+recall.history.hits+
                        " historyWork="+recall.work+" historyWins="+recall.improvements);
    }

    private void push(State s,int hash,Path path,int left) {
        if(++top==stack.size()) stack.add(new Frame());
        stack.get(top).open(s,hash,path,left,generated);
        if(revisit!=null && guide.loops.available()) guide.loops.consider(s,path);
        expanded++;
    }
    private void drop(Edge e) {
        memory.recycle(e.hot);
        e.hot=null;
    }
    private void compress() {
        for(int i=0;i<=top;i++) {
            Frame f=stack.get(i);
            for(int j=f.take;j<f.size;j++) {
                Edge e=f.edges[j];
                if(e.hot!=null) { drop(e); compressed++; }
            }
        }
        compressed+=pending.compress();
    }

    private static int enemyHp(State s) {
        int hp=0;
        for(Unit enemy:s.enemies) if(enemy.alive()) hp+=enemy.hp;
        return hp;
    }
    private boolean winningPrefix(Path p) {
        if(p==null || p.length>=winner.moves.size()) return false;
        for(;p!=null;p=p.prior) {
            Move m=p.move,other=winner.moves.get(p.length-1);
            if(m!=other && (m.kind!=other.kind || m.slot!=other.slot || m.target!=other.target ||
                    !Arrays.equals(m.ranks,other.ranks))) return false;
        }
        return true;
    }
    private static boolean alternative(Frame f) {
        // With no ranked edge left this task exists solely for its next
        // picker page. Otherwise classify the first unvisited edge only.
        if(f.take==f.size) return true;
        Move first=f.edges[0].move,next=f.edges[f.take].move;
        return next.kind==Move.DRINK || next.ranks.length!=0 ||
                first.target>=0 && next.target>=0 && first.target!=next.target;
    }
    // These estimates affect order only. Keep the initial handoff and
    // first win search in FIFO order. Never move an already packed task.
    private BranchScheduler.Lane priority(Frame f) {
        if(!guideDone || winner==null) return pending.normal;
        State s=f.state;
        if(s.player.hp>=winner.hp && (enemyHp(s)<=finishHp || winningPrefix(f.prefix))) return pending.finish;
        return alternative(f)?pending.choice:pending.normal;
    }

    private void defer(Frame f) {
        f.cut=true;
        if(restart) return;
        int n=f.size-f.take;
        BranchScheduler.Lane lane=priority(f);
        BranchQueue queue=lane.queue;
        queue.prepare(n);
        for(int i=0;i<n;i++) queue.moves[i]=f.edges[f.take+i].move;
        // A failed reservation leaves the packed FIFO untouched. The
        // next iterative root scan owns the omitted range, never a proof.
        if(!queue.add(f.prefix,n,f.moves.size(),f.answers)) { restart=true; return; }
        if(!lane.remember(f.state)) compressed++;
        parked++;
    }

    private void startReplay(Path path) {
        int length=path==null?0:path.length;
        if(length>replay.length) replay=new Path[length];
        else if(length<replaySize) Arrays.fill(replay,length,replaySize,null);
        replaySize=length;
        for(Path p=path;p!=null;p=p.prior) {
            int i=p.length-1;
            // Identity is sufficient: only a decoded common prefix can
            // match, never two different moves with a colliding hash.
            if(i<active.ancestors.length && active.cachedPaths[i]==p) {
                restoredState.copyFrom(active.ancestors[i].state);
                replayIndex=i+1;
                prefixHits++;
                return;
            }
            replay[i]=p;
        }
        replayIndex=0;
        restoredState.copyFrom(root);
    }

    // Restoration is charged one action per scheduling step. It can be
    // suspended at the same granularity as the original expansion.
    private void reopen() {
        Snapshot hot=null;
        if(replayIndex<0) {
            active=pending.next();
            taskStart=generated;
            hot=active.remove();
            if(hot==null) startReplay(active.queue.prefix);
            else hotHits++;
        }
        BranchQueue queue=active.queue;
        if(hot==null && replayIndex<replaySize) {
            generated++; restored++;
            int i=replayIndex++;
            try {
                restore.step(replay[i].move);
                if(i<active.ancestors.length && replayIndex<replaySize) {
                    memory.recycle(active.ancestors[i]);
                    active.ancestors[i]=memory.save(restoredState);
                    active.cachedPaths[i]=active.ancestors[i]==null?null:replay[i];
                }
            } catch(Combat.Invalid | CombatRng.Unavailable ex) {
                if(invalid++==0) failure=ex.getMessage();
                done=true; // A replay gap must never close the root.
            } finally { steps+=restore.kernelSteps; }
            return;
        }
        State s=hot==null?restoredState:hot.state;
        replayIndex=-1;
        reopened++;
        try {
            if(bound.excludes(s,pruningTarget())) { pruned++; return; }
            int hash=memory.hash(s);
            if(memory.closed(s,hash)) return;
            push(s,hash,queue.prefix,discrepancies);
        } finally { memory.recycle(hot); }
        Frame f=stack.get(top);
        f.cut=f.suffix=true; // This task owns only a suffix, never the entire parent.
        f.index=f.moves.size();
        if(f.index!=queue.slots) throw new IllegalStateException("DFS checkpoint changed");
        System.arraycopy(queue.answers,0,f.answers,0,f.index);
        f.size=queue.count;
        for(int i=0;i<f.size;i++) f.edges[i].move=queue.moves[i];
    }
    private boolean covered(Frame f,State s,int hash) {
        SearchMemory.Match match=memory.lookup(s,hash,restart?0:rounds);
        // A dependency on a queued suffix also prevents closing its parent.
        if(match==SearchMemory.Match.DEFERRED) f.cut=true;
        return match!=SearchMemory.Match.MISS;
    }
    private void pop(Frame f) {
        // A complete frame may have delegated work to the pending queues.
        // Reuse that coverage within this round only. Never promote a
        // resumed suffix to a complete frame, even when all its edges ran.
        long work=generated-f.work;
        if(work>=2 && !f.suffix) {
            if(!f.cut) memory.remember(f.state,f.hash,0,work>=8);
            else if(!restart && invalid==0) memory.remember(f.state,f.hash,rounds,false);
        }
        for(int j=f.take;j<f.size;j++) drop(f.edges[j]);
        f.prefix=null;
        top--; backtracks++;
        if(top>=0) stack.get(top).cut|=f.cut;
    }
    // The ordinary search establishes the SMART price trade. Additional
    // work may not replace it with lower settlement HP just to save a
    // bottle. Keep separate incumbents so the order in which the searches
    // deliver candidates cannot lose a better route at the original price.
    private Result pruningTarget() {
        // Use the monotone reference for all future price choices. Until
        // it settles a branch that misses the cheapest win may still help.
        if(priced!=null && (!guideDone || guide.guideWin()!=null)) return guide.guideWin();
        return winner;
    }
    private boolean better(Result r,Result old) {
        if(old==null) return true;
        int comparison=order.compare(r.victoryLoss,r.price,r.used,r.goldDelta,0,r.growthHp,r.curses,
                old.victoryLoss,old.price,old.used,old.goldDelta,0,old.growthHp,old.curses);
        return comparison<0 || comparison==0 && r.compareRetained(old)>0;
    }
    private int bucket(int price) {
        if(priced!=null) for(int i=0;i<priced.size();i++) if(priced.get(i).price==price) return i;
        return -1;
    }
    private void accept(Result result,int index) {
        Result previous=winner;
        if(priced==null) {
            if(!better(result,winner)) return;
            winner=result;
        } else {
            if(index<0) priced.add(result);
            else if(better(result,priced.get(index))) priced.set(index,result);
            Result base=guide.guideWin();
            winner=base;
            Result unrestricted=base;
            for(Result r:priced) {
                if(better(r,unrestricted)) unrestricted=r;
                // A multi-bottle win cannot set an HP floor for its own
                // subsets. The marginal price decides whether each drink pays.
                if(base!=null && Integer.bitCount(base.smartSlots)<2 && r.price<base.price && r.growthHp<=base.growthHp &&
                        (r.victoryLoss>base.victoryLoss || r.victoryLoss==base.victoryLoss && r.used>base.used))
                    continue;
                if(better(r,winner)) winner=r;
            }
            priceConflict=better(unrestricted,winner);
        }
        if(started && previous!=null && winner!=previous && better(winner,previous)) improved=true;
        if(bound.excludes(root,winner)) done=ceiling=true;
    }
    private void guideStep() {
        Result next;
        if(opening!=null) {
            long before=opening.steps();
            int nodes=opening.expanded();
            boolean finished=opening.openingStep();
            steps+=opening.steps()-before;
            expanded+=opening.expanded()-nodes;
            openingExpanded=opening.expanded();
            openingWork=opening.generated();
            openingLoops=opening.confirmedLoops();
            if(openingLoops>0) openingSetup=opening.loopSetupSteps();
            openingLoopWins=opening.loopWins();
            next=opening.guideWin();
            if(finished) opening=null;
        } else {
            guideDone=guide.guideStep();
            next=guide.guideWin();
        }
        if(next!=null && next!=priorGuide) {
            priorGuide=next;
            accept(next,bucket(next.price));
        }
        // Only supplement a shared multi-drink choice. When DFS has
        // already beaten that combination, keep improving its own line
        // instead of spending the grant on the displaced guide's slots.
        if(guideDone && next!=null && Integer.bitCount(next.smartSlots)>1 &&
                winner.smartSlots==next.smartSlots) remainingSlots=next.smartSlots;
    }

    // The main beam can fill entirely with lines using the same combination.
    // Try saving each paid bottle once, most expensive first. Each trial is a
    // plain guide (no nested DFS), sliced and charged against the same grant.
    private void compareDrinks() {
        if(beltTrial==null) {
            int slot=Integer.numberOfTrailingZeros(remainingSlots);
            for(int i=slot+1;i<root.price.length;i++)
                if((remainingSlots&(1<<i))!=0 && root.price[i]>root.price[slot]) slot=i;
            remainingSlots&=~(1<<slot);
            State trial=root.copy();
            trial.policy[slot]=-1;
            trial.price[slot]=0;
            beltTrial=new BattlePlanner(trial,order);
        }
        long before=beltTrial.steps();
        int nodes=beltTrial.expanded(),work=beltTrial.generated();
        boolean finished=beltTrial.guideStep();
        beltWork+=beltTrial.generated()-work;
        steps+=beltTrial.steps()-before;
        expanded+=beltTrial.expanded()-nodes;
        Result next=beltTrial.guideWin();
        if(next!=null && better(next,winner)) accept(next,bucket(next.price));
        if(finished) {
            invalid+=beltTrial.invalid();
            if(failure.isEmpty()) failure=beltTrial.failure();
            beltTrial=null;
        }
    }
    private void win(State s,Path p,Move base,int[] ranks) {
        int gold=guide.goldDelta(s);
        int loss=root.player.hp-ItemRules.victoryHp(s);
        int credit=GrowthPolicy.credit(root,s);
        int index=bucket(s.potionPrice);
        Result incumbent=priced==null?winner:index<0?null:priced.get(index);
        if(incumbent!=null && !incumbent.beatenBy(s,loss,gold,credit,s.addedCurses(root),false)) return;
        accept(new Result(root,s,new Path(p,ranks==null?base:base.with(ranks)),gold,order),index);
    }

    private boolean simulate(Frame f,Move move,int[] ranks,boolean replay) {
        generated++;
        try {
            simulation.s.copyFrom(f.state);
            if(replay) simulation.step(move);
            else simulation.expand(move,ranks);
            return true;
        } catch(Combat.Invalid | CombatRng.Unavailable unsupported) {
            if(invalid++==0) failure=unsupported.getMessage();
            f.cut=true;
            return false;
        } finally { steps+=simulation.kernelSteps; }
    }

    private void rank(Frame f,Move base,int[] ranks) {
        State s=simulation.s;
        if(bound.excludes(s,pruningTarget())) { pruned++; return; }
        int hash=memory.hash(s);
        if(covered(f,s,hash)) return;
        long score=guide.priority(simulation,f.state,base);
        // Transfer the ordering to finishing tasks only after a learned
        // beam has actually improved a line. Keep ordinary DFS independent.
        if(recall!=null && recall.improvements>0 && active==pending.finish)
            score+=20L*recall.history.bonus(f.state,base);
        int at=f.size;
        Edge e=f.edges[f.size++];
        while(at>0 && f.edges[at-1].score<score) {
            f.edges[at]=f.edges[at-1];
            at--;
        }
        f.edges[at]=e;
        e.move=ranks==null?base:base.with(ranks);
        e.hash=hash;
        e.score=score;
        // With no discrepancy left only the highest scoring
        // successor can be visited before deferral.
        if(f.allowance==0 && at==0 && f.size>1) drop(f.edges[1]);
        if(top+1<depthLimit && (f.allowance>0 || at==0 && f.page==0))
            e.hot=memory.save(s);
        if(e.hot==null) compressed++;
    }
    private void offer(Frame f,int slot) {
        Move base=f.moves.get(slot);
        int[] ranks=f.answers[slot];
        if(simulate(f,base,ranks,false)) {
            State s=simulation.s;
            if(s.won()) win(s,f.prefix,base,ranks);
            else if(!s.ended && !s.lost()) rank(f,base,ranks);
        }
        // Move.with clones before nextCursor mutates its scratch array.
        f.answers[slot]=simulation.choices.nextCursor(ranks);
    }

    /** One transition at most. Empty control steps also yield to the clock. */
    private void descend() {
        if(top<0) {
            // The same lane owns a partially decoded path across slices.
            // Charge only after its entire DFS subtree has unwound.
            if(active!=null && replayIndex<0) {
                active.charge(generated-taskStart,revisit!=null && revisit.reviews==0);
                active=null;
            }
            if(parked!=reopened) { reopen(); return; }
            if(rounds!=0 && !restart) {
                exhausted=invalid==0 && !priceConflict;
                done=true;
                return;
            }
            if(restart) {
                discrepancies++;
                if(discrepancies%4==0 && depthLimit<4096) depthLimit*=2;
                restart=false;
            }
            rounds++;
            push(root,memory.hash(root),null,discrepancies);
            return;
        }
        Frame f=stack.get(top);
        if(f.index<f.moves.size()) {
            int i=f.index++;
            if(f.page==0 || f.answers[i]!=null) offer(f,i);
            return;
        }
        if(f.take<f.size) {
            Edge e=f.edges[f.take];
            int penalty=f.take==0 && f.page==0?0:1;
            if(penalty>f.allowance || top+1>=depthLimit) {
                defer(f);
                pop(f);
                return;
            }
            f.take++;
            State s=e.hot==null?null:e.hot.state;
            if(s==null) {
                restored++;
                if(!simulate(f,e.move,null,true)) return;
                s=simulation.s;
            }
            if(bound.excludes(s,pruningTarget())) pruned++;
            else {
                // Hot states are immutable copies of the exact offer. Packed
                // queue edges have no cached hash, so hash their replay.
                int hash=e.hot==null?memory.hash(s):e.hash;
                if(!covered(f,s,hash)) push(s,hash,new Path(f.prefix,e.move),f.allowance-penalty);
            }
            drop(e);
            return;
        }
        for(int i=0;i<f.moves.size();i++) if(f.answers[i]!=null) {
            if(f.allowance==0 || f.page>=8 && discrepancies==1 && !restart) {
                defer(f);
                break;
            }
            f.page++;
            f.index=f.take=f.size=0;
            return;
        }
        pop(f);
    }

    private boolean historyReady() {
        // Wins from the opener alone are weak evidence. Give DFS more
        // time if there has been no improvement since the handoff.
        return generated>=(improved || revisit.reviews>0?HISTORY_WARMUP:4*HISTORY_WARMUP);
    }

    boolean advance(long slice,long grant,long limit) {
        if(limit<guide.work()) throw new IllegalArgumentException("Cannot rewind search");
        long end=Math.min(slice,grant);
        while(!done && guide.work()<limit && System.nanoTime()<end) {
            for(int i=0;i<16 && !done && guide.work()<limit;i++) {
                if(!started) {
                    // DFS ranks edges with the current regular beam. Hand off
                    // exactly after the independent opening passes (before
                    // that beam changes). Without a dedicated opener, use
                    // the first win or a fixed work cap. JIT speed and slice
                    // boundaries must not choose the order of the deferred FIFO.
                    guideStep();
                    if(opening==null && (guide.longFight() || guideDone || winner!=null || guide.work()>=WARM_WORK)) {
                        started=true;
                        handoff=guide.work();
                    }
                    continue;
                }
                if(guide.loops.pending()) {
                    Result next=guide.loops.advance(winner);
                    if(next!=winner) accept(next,bucket(next.price));
                    continue;
                }
                if(guideDone && revisit!=null) {
                    if(beltTrial!=null || remainingSlots!=0) {
                        compareDrinks();
                        continue;
                    }
                    BattlePlanner.Revisit pass=revisit.pending(winner)?revisit:
                            historyReady() && recall.pending(winner)?recall:null;
                    if(pass!=null) {
                        Result next=pass.advance(winner);
                        if(next!=winner) accept(next,bucket(next.price));
                        continue;
                    }
                }
                if(guiding) {
                    guideStep();
                    if(guideDone) { guiding=false; blockLeft=BLOCK; break; }
                } else {
                    if(generated>=pollAt) {
                        pollAt=generated+1024;
                        memory.poll();
                        if(memory.compact) compress();
                    }
                    descend();
                }
                if(!guideDone && --blockLeft==0) {
                    guiding=!guiding;
                    blockLeft=guiding && (winner==null || guide.deferred()>5000)?BLOCK*4:BLOCK;
                }
            }
        }
        if(done) {
            stack.clear();
            top=-1;
            pending.clear();
            active=null;
            replay=null;
            opening=null;
            beltTrial=null;
            if(revisit!=null) { revisit.clear(); recall.clear(); }
            memory.clear();
        }
        return done || winner!=null && grant!=Long.MAX_VALUE && System.nanoTime()>=grant;
    }
}
