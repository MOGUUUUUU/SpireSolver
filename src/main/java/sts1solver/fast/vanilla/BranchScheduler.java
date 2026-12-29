package sts1solver.fast.vanilla;

import java.util.Arrays;
import sts1solver.fast.vanilla.BattlePlanner.Path;
import sts1solver.fast.vanilla.SearchMemory.Snapshot;

/**
 * Weighted service of complete DFS tasks. Each FIFO has its own path
 * dictionary and restoration cache. All reservations use one root budget.
 */
final class BranchScheduler {
    static final class Lane {
        final BranchQueue queue;
        final Snapshot[] ancestors;
        final Path[] cachedPaths;
        private final Snapshot[] checkpoints;
        private final SearchMemory memory;
        private final int cost;
        private long service;
        long parked,taken;

        private Lane(SearchMemory memory,int cost,int capacity,int depth) {
            assert Integer.bitCount(capacity)==1;
            this.memory=memory;
            this.cost=cost;
            queue=new BranchQueue(memory);
            checkpoints=new Snapshot[capacity];
            ancestors=new Snapshot[depth];
            cachedPaths=new Path[depth];
        }

        // Only a successfully packed record gets a sequence number. The
        // checkpoint is optional and can never overwrite an unread slot.
        boolean remember(State state) {
            Snapshot hot=null;
            if(parked-taken<checkpoints.length) {
                hot=memory.save(state);
                checkpoints[(int)parked&(checkpoints.length-1)]=hot;
            }
            parked++;
            return hot!=null;
        }
        Snapshot remove() {
            queue.remove();
            int slot=(int)taken&(checkpoints.length-1);
            taken++;
            Snapshot hot=checkpoints[slot];
            checkpoints[slot]=null;
            return hot;
        }
        // Charge replay as well as expansion. Even a task closed at its
        // checkpoint advances the clock, so other lanes cannot starve.
        void charge(long candidates,boolean lowLoss) {
            service+=Math.max(1,candidates)*cost*(lowLoss && cost>1?2:1);
        }
        int compress() {
            Arrays.fill(cachedPaths,null);
            return evict(checkpoints)+evict(ancestors);
        }
        private int evict(Snapshot[] snapshots) {
            int count=0;
            for(int i=0;i<snapshots.length;i++) if(snapshots[i]!=null) {
                memory.recycle(snapshots[i]);
                snapshots[i]=null;
                count++;
            }
            return count;
        }
        void clear() {
            queue.clear();
            Arrays.fill(checkpoints,null);
            Arrays.fill(ancestors,null);
            Arrays.fill(cachedPaths,null);
        }
    }

    final Lane normal,finish,choice;
    final Lane[] lanes;
    private long clock;

    BranchScheduler(SearchMemory memory) {
        // With continuous demand the old backlog retains 12 of 15 work
        // shares. Finish attempts get two shares and alternative picks one.
        // Before a costly win warrants review, protect 24 of 27 instead.
        normal=new Lane(memory,1,512,128);
        finish=new Lane(memory,6,128,64);
        choice=new Lane(memory,12,128,64);
        lanes=new Lane[]{normal,finish,choice};
    }

    Lane next() {
        Lane selected=null;
        for(Lane lane:lanes) {
            if(lane.queue.empty()) continue;
            // Idle lanes receive no credit for time they could not use.
            lane.service=Math.max(clock,lane.service);
            if(selected==null || lane.service<selected.service) selected=lane;
        }
        if(selected==null) throw new IllegalStateException("Missing deferred branch");
        clock=selected.service;
        return selected;
    }

    String counters() {
        long words=0,shared=0;
        for(Lane lane:lanes) {
            words+=lane.queue.words;
            shared+=lane.queue.shared;
        }
        return " packedBytes="+(words*4)+" sharedMoves="+shared+
                " finishQueued="+finish.parked+" finishTaken="+finish.taken+
                " choiceQueued="+choice.parked+" choiceTaken="+choice.taken;
    }
    int compress() {
        int count=0;
        for(Lane lane:lanes) count+=lane.compress();
        return count;
    }
    void clear() {
        for(Lane lane:lanes) lane.clear();
    }
}
