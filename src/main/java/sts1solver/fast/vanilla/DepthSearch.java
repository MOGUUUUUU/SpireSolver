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
    private final BattlePlanner guide;
    private final BattlePlanner.Revisit revisit;
    private BattlePlanner opening;
    private final State root;
    private final VictoryOrder order;
    private final VictoryBound bound;
    final SearchMemory memory;
    private final Combat simulation=new Combat(new State());
    private final ArrayList<Frame> stack=new ArrayList<>();
    private int top=-1,depthLimit=128,discrepancies=1;
    private int blockLeft=BLOCK;
    private boolean guiding,guideDone,started,restart;
    private long pollAt;
    long handoff;
    private Result priorGuide;
    private final ArrayList<Result> priced;
    boolean priceConflict;
    Result winner;
    boolean done,ceiling,exhausted;
    String failure="";
    long generated,expanded;
    int invalid,openingWork,openingExpanded;
    long steps,pruned,restored,compressed,backtracks,rounds,parked,reopened;
    private final BranchQueue queue;
    // Cache nearby tasks in FIFO order. Distant tasks need only their
    // packed record. Replay retains just one chain of shared ancestors.
    private final Snapshot[] checkpoints=new Snapshot[512],ancestors=new Snapshot[128];
    private final Path[] cachedPaths=new Path[ancestors.length];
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
        boolean cut;

        void open(State s,int hash,Path path,int left,long generated) {
            state.copyFrom(s);
            prefix=path;
            allowance=left;
            this.hash=hash;
            work=generated;
            cut=false;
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
        this.root=root;
        this.order=order;
        this.memory=memory;
        queue=new BranchQueue(memory);
        boolean trade=root.relic(ItemIndex.Relic.LIZARD_TAIL.id) || root.relic(ItemIndex.Relic.OMAMORI.id);
        for(int price:root.price) trade|=price>0;
        priced=guided && trade && order==VictoryOrder.HP_FIRST?new ArrayList<Result>():null;
        if(!guided) started=guideDone=true;
        else if(guide.longFight()) opening=new BattlePlanner(root,order,false);
        bound=new VictoryBound(root);
        simulation.choices.reuseOrders();
    }
    int depth() { return top<0?0:stack.get(top).state.turn-root.turn; }
    String progress() {
        if(!started) return "开局束搜索";
        return "深搜 "+(top+1)+" 层 · 待回溯 "+(parked-reopened)+
                " · 缓存约 "+(memory.bytes>>20)+"/"+(memory.budget>>20)+" MiB";
    }
    String counters() {
        return " opening="+openingWork+" handoff="+handoff+" dfs="+generated+" dfsExpanded="+(expanded-openingExpanded)+" backtracks="+backtracks+
                " bounded="+pruned+" memoHits="+memory.hits+" memoStores="+memory.writes+
                " parked="+parked+" reopened="+reopened+" compressed="+compressed+
                " restored="+restored+" releasedPages="+memory.dropped+
                " packedBytes="+(queue.words*4)+" sharedMoves="+queue.shared+
                " snapshotNew="+memory.created+" snapshotReuse="+memory.reused+
                " hotHits="+hotHits+" prefixHits="+prefixHits+
                " archiveBytes="+memory.bytes+" archivePeak="+memory.highWater+" archiveLimit="+memory.budget+
                " ceiling="+ceiling+" exhausted="+exhausted+" priceConflict="+priceConflict+" dfsRounds="+rounds+
                (revisit==null?"":" reviews="+revisit.reviews+" revisitPasses="+revisit.passes+" revisitSkipped="+revisit.skipped+
                        " revisitWork="+revisit.work+" revisitWins="+revisit.improvements);
    }

    private void push(State s,int hash,Path path,int left) {
        if(++top==stack.size()) stack.add(new Frame());
        stack.get(top).open(s,hash,path,left,generated);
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
        evict(checkpoints);
        evict(ancestors);
        Arrays.fill(cachedPaths,null);
    }
    private void evict(Snapshot[] cached) {
        for(int i=0;i<cached.length;i++) if(cached[i]!=null) {
            memory.recycle(cached[i]);
            cached[i]=null;
            compressed++;
        }
    }

    private void defer(Frame f) {
        f.cut=true;
        if(restart) return;
        int n=f.size-f.take;
        queue.prepare(n);
        for(int i=0;i<n;i++) queue.moves[i]=f.edges[f.take+i].move;
        // A failed reservation leaves the packed FIFO untouched. The
        // next iterative root scan owns the omitted range, never a proof.
        if(!queue.add(f.prefix,n,f.moves.size(),f.answers)) { restart=true; return; }
        Snapshot saved=null;
        if(parked-reopened<checkpoints.length) {
            // The preceding occupant of this slot has already been read.
            saved=memory.save(f.state);
            checkpoints[(int)parked&(checkpoints.length-1)]=saved;
        }
        if(saved==null) compressed++;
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
            if(i<ancestors.length && cachedPaths[i]==p) {
                restoredState.copyFrom(ancestors[i].state);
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
        int slot=(int)reopened&(checkpoints.length-1);
        Snapshot hot=checkpoints[slot];
        if(replayIndex<0) {
            queue.remove();
            if(hot==null) startReplay(queue.prefix);
            else hotHits++;
        }
        if(hot==null && replayIndex<replaySize) {
            generated++; restored++;
            int i=replayIndex++;
            try {
                restore.step(replay[i].move);
                if(i<ancestors.length && replayIndex<replaySize) {
                    memory.recycle(ancestors[i]);
                    ancestors[i]=memory.save(restoredState);
                    cachedPaths[i]=ancestors[i]==null?null:replay[i];
                }
            } catch(Combat.Invalid | CombatRng.Unavailable ex) {
                if(invalid++==0) failure=ex.getMessage();
                done=true; // A replay gap must never close the root.
            } finally { steps+=restore.kernelSteps; }
            return;
        }
        State s=hot==null?restoredState:hot.state;
        replayIndex=-1;
        checkpoints[slot]=null;
        reopened++;
        try {
            if(bound.excludes(s,pruningTarget())) { pruned++; return; }
            int hash=s.hash();
            if(memory.closed(s,hash)) return;
            push(s,hash,queue.prefix,discrepancies);
        } finally { memory.recycle(hot); }
        Frame f=stack.get(top);
        f.cut=true; // This task owns only a suffix, never the entire parent.
        f.index=f.moves.size();
        if(f.index!=queue.slots) throw new IllegalStateException("DFS checkpoint changed");
        System.arraycopy(queue.answers,0,f.answers,0,f.index);
        f.size=queue.count;
        for(int i=0;i<f.size;i++) f.edges[i].move=queue.moves[i];
    }
    private void pop(Frame f) {
        if(!f.cut && generated-f.work>=8) memory.remember(f.state,f.hash);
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
    private boolean better(int loss,int price,int used,int gold,int credit,Result old) {
        return old==null || order.compare(loss,price,used,gold,0,credit,
                old.victoryLoss,old.price,old.used,old.goldDelta,0,old.growthHp)<0;
    }
    private boolean better(Result r,Result old) {
        return better(r.victoryLoss,r.price,r.used,r.goldDelta,r.growthHp,old);
    }
    private int bucket(int price) {
        if(priced!=null) for(int i=0;i<priced.size();i++) if(priced.get(i).price==price) return i;
        return -1;
    }
    private void accept(Result result,int index) {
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
                if(base!=null && r.price<base.price && r.growthHp<=base.growthHp &&
                        (r.victoryLoss>base.victoryLoss || r.victoryLoss==base.victoryLoss && r.used>base.used))
                    continue;
                if(better(r,winner)) winner=r;
            }
            priceConflict=better(unrestricted,winner);
        }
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
    }
    private void win(State s,Path p,Move base,int[] ranks) {
        int gold=guide.goldDelta(s);
        int loss=root.player.hp-ItemRules.victoryHp(s);
        int credit=GrowthPolicy.credit(root,s);
        int index=bucket(s.potionPrice);
        Result incumbent=priced==null?winner:index<0?null:priced.get(index);
        if(!better(loss,s.potionPrice,s.consumed,gold,credit,incumbent)) return;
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
        int hash=s.hash();
        if(memory.closed(s,hash)) return;
        long score=guide.priority(simulation,f.state,base);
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
            push(root,root.hash(),null,discrepancies);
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
                int hash=e.hot==null?s.hash():e.hash;
                if(!memory.closed(s,hash)) push(s,hash,new Path(f.prefix,e.move),f.allowance-penalty);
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

    boolean advance(long slice,long grant,long limit) {
        if(limit<guide.work()) throw new IllegalArgumentException("Cannot rewind search");
        long end=Math.min(slice,grant);
        while(!done && guide.work()<limit && System.nanoTime()<end) {
            for(int i=0;i<16 && !done && guide.work()<limit;i++) {
                if(!started) {
                    // DFS ranks edges with the current regular beam. Hand off
                    // exactly after the two independent opening passes (before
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
                if(guideDone && revisit!=null && revisit.pending(winner)) {
                    Result next=revisit.advance(winner);
                    if(next!=winner) accept(next,bucket(next.price));
                    continue;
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
            queue.clear();
            Arrays.fill(checkpoints,null);
            Arrays.fill(ancestors,null);
            Arrays.fill(cachedPaths,null);
            replay=null;
            opening=null;
            if(revisit!=null) revisit.clear();
            memory.clear();
        }
        return done || winner!=null && grant!=Long.MAX_VALUE && System.nanoTime()>=grant;
    }
}
