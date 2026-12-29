package sts1solver.fast.vanilla;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import sts1solver.fast.vanilla.BattlePlanner.Admission;

/** Observe a separate search after the autonomous result has been locked.
 * An equivalent full state can preserve a prefix through a different path. */
public final class PrefixTrace implements BattlePlanner.Trace {
    public static final String HEADER="case,beam,stage,mode,width,depth,anchor,prefix,turn,frontier,reason,"+
            "scoreRejected,groupRejected,wins,priceRejected,improvements";
    public static final String PHASES="case,event,beam,victoryHp,price,resources,workNodes,expanded,kernelSteps,"+
            "localLeft,candidatesLeft,millisLeft";
    private final BattlePlanner planner;
    private final List<Move> route;
    private final State[] states;
    private final Map<Integer,Pass> passes=new LinkedHashMap<>();
    private final List<String> checkpoints=new java.util.ArrayList<>();
    private boolean refining;
    private int localStart=-1;
    private BattlePlanner.Result incumbent;

    private static final class Pass {
        final String stage,mode;
        final int width,depth,anchor,turn,start;
        int prefix,scoreRejected,groupRejected,wins,priceRejected,improvements;
        Admission admission;
        String reason;
        Pass(String stage,String mode,int width,int depth,int anchor,int turn,int start) {
            this.stage=stage; this.mode=mode; this.width=width; this.depth=depth;
            this.start=start;
            this.anchor=prefix=anchor; this.turn=turn;
            if(anchor<0) reason="NOT_COVERED";
        }
    }

    public PrefixTrace(BattlePlanner shadow,List<Move> moves,int hp) {
        planner=shadow;
        route=moves;
        states=new State[moves.size()+1];
        Combat combat=new Combat(shadow.initial());
        states[0]=combat.s.copy();
        for(int i=0;i<moves.size();i++) {
            combat.step(moves.get(i));
            states[i+1]=combat.s.copy();
        }
        if(!combat.s.won() || ItemRules.victoryHp(combat.s)!=hp)
            throw new AssertionError("Reference route no longer reproduces");
        shadow.observe(this);
    }

    @Override public void begin(int id,String stage,String mode,int width,int depth,State anchor) {
        int start=-1;
        for(int i=0;i<route.size();i++) if(states[i].same(anchor)) { start=i; break; }
        passes.put(id,new Pass(stage,mode,width,depth,start,anchor.turn,planner.generated()));
    }

    @Override public void checkpoint(String event,int beam,int localLeft,int candidatesLeft,long millisLeft) {
        BattlePlanner.Result best=planner.best();
        // Direct refinement runs alone. Recovery wins use an interleaved
        // allowance, so their global counter includes the other beam.
        if("REFINE".equals(event)) {
            refining=true;
            incumbent=best;
        } else if(refining && ("LOCAL_START".equals(event) || "NO_LOCAL_ANCHOR".equals(event))) {
            // A cutoff can interrupt prefix replay before local work begins.
            localStart=planner.generated();
        }
        if(refining && localStart>=0) {
            int used=planner.generated()-localStart;
            if(localLeft<0 || used+localLeft!=460800)
                throw new AssertionError("Local work drift at "+event+" "+used+" + "+localLeft);
            Pass p=passes.get(beam);
            if(p!=null) {
                int limit=p.depth==26 && ("PROTECT".equals(p.mode) || "BURST".equals(p.mode))?115200:57600;
                if(planner.generated()-p.start>limit) throw new AssertionError("Pass over budget "+beam);
            }
            if(best!=incumbent && (best.victoryLoss>incumbent.victoryLoss ||
                    best.victoryLoss==incumbent.victoryLoss && best.used>=incumbent.used))
                throw new AssertionError("Refinement lost HP or resources at "+event);
            incumbent=best;
        }
        String value=best==null?",,":(states[0].player.hp-best.victoryLoss)+","+best.price+","+best.used;
        checkpoints.add(event+","+beam+","+value+","+planner.generated()+","+planner.expanded()+","+
                planner.steps()+","+localLeft+","+candidatesLeft+","+millisLeft);
    }

    @Override public void candidate(int id,State parent,Move move,int[] ranks,State child,Admission result) {
        Pass p=passes.get(id);
        switch(result) {
            case SCORE: p.scoreRejected++; break;
            case GROUP: p.groupRejected++; break;
            case WIN: p.wins++; p.improvements++; break;
            case PRICE: p.wins++; p.priceRejected++; break;
            case INCUMBENT: p.wins++; break;
            default: break;
        }
        if(p.reason!=null || !states[p.prefix].same(parent)) return;
        Move wanted=route.get(p.prefix);
        if(wanted.kind!=move.kind || wanted.slot!=move.slot || wanted.target!=move.target ||
                !Arrays.equals(wanted.ranks,ranks==null?move.ranks:ranks)) return;
        if(!states[p.prefix+1].same(child)) throw new AssertionError("Reference state drift at "+p.prefix);
        p.admission=result;
        if(child.won()) {
            p.prefix++;
            p.reason=result.name();
        }
    }

    @Override public void layer(int id,boolean endTurn,boolean limited,Predicate<State> retained) {
        Pass p=passes.get(id);
        if(p==null || p.reason!=null) return;
        State child=states[p.prefix+1];
        if((child.turn!=states[p.prefix].turn)!=endTurn) return;
        if(retained.test(child)) {
            if(limited) p.reason=endTurn?"TURN_LIMIT":"DEPTH_LIMIT";
            else { p.prefix++; p.admission=null; }
        } else if(p.admission==null) p.reason="NOT_OFFERED";
        else if(p.admission==Admission.ACCEPTED || p.admission==Admission.DUPLICATE) p.reason="EVICTED";
        else p.reason=p.admission.name();
    }

    public String report(String name,PrintWriter out,PrintWriter phases) {
        for(String row:checkpoints) phases.println(name+","+row);
        Pass longest=null;
        for(Map.Entry<Integer,Pass> e:passes.entrySet()) {
            Pass p=e.getValue();
            if(p.reason==null) p.reason="CUTOFF";
            int turn=p.prefix<0?p.turn:states[p.prefix].turn;
            String frontier=p.prefix<0?"":p.prefix==route.size()?"win":states[p.prefix+1].turn==turn?"action":"turn";
            out.println(name+","+e.getKey()+","+p.stage+","+p.mode+","+p.width+","+p.depth+","+p.anchor+","+
                    p.prefix+","+turn+","+frontier+","+p.reason+","+p.scoreRejected+","+p.groupRejected+","+
                    p.wins+","+p.priceRejected+","+p.improvements);
            if(p.prefix<0) continue;
            if(longest==null || p.prefix>longest.prefix || p.prefix==longest.prefix && p.width>longest.width)
                longest=p;
        }
        return longest==null?"0,NO_BEAM":longest.prefix+","+longest.reason;
    }
}
