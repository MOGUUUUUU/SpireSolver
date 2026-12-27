package sts1solver.fast;

import sts1solver.fast.PhasePlanner.Proposal;

/** Additional numerical passes over the same detached fight. The caller
 * owns the deadline, verifies any winner and keeps the verified incumbent.
 * No live game object or native forecast is needed between slices. */
public final class PhaseContinuation {
    private final boolean basic;
    private PhasePlanner planner;
    private Proposal best;
    private int pass,width,generated,expanded;
    private boolean running;

    public PhaseContinuation(PhasePlanner previous,Proposal prior,boolean simplePhase) {
        if(previous==null || !(previous.source instanceof SlimeTurns))
            throw new IllegalArgumentException("detached slime forecast required");
        planner=previous;
        best=prior;
        TurnPlanner.Input in=previous.in;
        basic=simplePhase && in.recharge==3 && in.handSize==5 && in.strength==0 && in.dexterity==0;
    }

    public Proposal best() { return best; }
    public int generated() { return generated+(running?planner.generated():0); }
    public int expanded() { return expanded+(running?planner.expanded():0); }
    public boolean hasNext() { return pass<3; }

    private void start() {
        // First branch from the last single-target hand of the incumbent.
        // Subsequent passes can change the opening and split timing as well.
        int limit=pass==0?140000:pass==1?320000:540000;
        width=pass==0?160:pass==1?320:512;
        planner=planner.nextPass(Long.MAX_VALUE,limit,pass==0?62:pass==1?25:81,pass==2 && !basic);
        if(best!=null && best.win) planner.improve(best);
        if(basic) planner.prepareSplit();
        if(pass<2) planner.varyAttacks(pass==0?8:32);
        else if(basic) planner.concentrate();
        else planner.preferBoardDiversity();
        if(pass==0) planner.revisitSplit(best);
        running=true;
    }

    /** False yields the current hand frontier to the owner. True marks the
     * end of one pass. Another call starts the next unused ordering, if any.
     * Candidate limits are per pass and never reset across UI slices. */
    public boolean advance(long sliceEnd) {
        if(!hasNext()) return true;
        if(System.nanoTime()>=sliceEnd) return false;
        if(!running) start();
        Proposal candidate=planner.advance(width,sliceEnd);
        if(candidate==null) return false;
        if(prefer(candidate)) {
            planner.fillCheckpoints();
            best=candidate;
        }
        generated+=planner.generated();
        expanded+=planner.expanded();
        running=false;
        pass++;
        return true;
    }

    private boolean prefer(Proposal candidate) {
        if(candidate.moves==null) return false;
        if(best==null || best.moves==null) return true;
        if(candidate.win!=best.win) return candidate.win;
        if(!candidate.win) return candidate.remaining<best.remaining ||
                candidate.remaining==best.remaining && candidate.round>best.round;
        return planner.in.preferWin(planner.in.potionExpectedHp,candidate.loss,candidate.used,candidate.round,
                best.loss,best.used,best.round);
    }
}
