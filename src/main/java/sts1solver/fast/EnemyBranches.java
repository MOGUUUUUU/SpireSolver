package sts1solver.fast;

import java.util.IdentityHashMap;

import static sts1solver.fast.EnemyTurns.Actor;
import static sts1solver.fast.EnemyTurns.Kind;
import static sts1solver.fast.TurnPlanner.*;

/**
 * Numerical histories for mixed groups and a sleeping Lagavulin. Frame.after caches
 * each successor by survivor mask, wake and spore timing. Two histories reaching the
 * same visible intent need not have the same AI state or repeat restrictions.
 */
public final class EnemyBranches implements BranchForecast {
    private static final class History {
        final CombatRng ai;
        final int round,alive,strength,repeated,idle;
        History(CombatRng ai,int round,int alive,int strength,int repeated,int idle) {
            this.ai=ai; this.round=round; this.alive=alive;
            this.strength=strength; this.repeated=repeated; this.idle=idle;
        }
    }

    private final IdentityHashMap<Frame,History> histories=new IdentityHashMap<>();
    private final int ascension,lagavulinHit;
    private final Actor[] actors;

    private EnemyBranches(Frame root,int ascension,int lagavulinHit,Actor[] actors,History start) {
        this.ascension=ascension;
        this.lagavulinHit=lagavulinHit;
        this.actors=actors;
        histories.put(root,start);
    }

    public static EnemyBranches group(Frame root,int ascension,CombatRng ai,Actor... actors) {
        if(root==null || ai==null || root.sleeping || root.enrage!=0 ||
                actors==null || actors.length==0 || actors.length>3 || ascension<0 || ascension>20)
            return null;
        int alive=(1<<actors.length)-1,strength=0,repeated=0,spores=0;
        for(int i=0;i<actors.length;i++) {
            Actor a=actors[i];
            if(a==null || !a.matches(root,i) || !a.kind.mixedGroup() ||
                    a.strength<0 || a.strength>64) return null;
            strength|=Input.pack(a.strength,i);
            if(a.previous==root.moves[i]) repeated|=1<<i;
            if(a.kind==Kind.FUNGI) spores|=1<<i;
        }
        root.spores=spores;
        for(int i=0;i<actors.length;i++) root.status[i]=actors[i].status(root.moves[i],ascension);
        return new EnemyBranches(root,ascension,0,actors.clone(),
                new History(ai.copy(),0,alive,strength,repeated,0));
    }

    public static EnemyBranches sleeping(Frame root,int ascension,CombatRng ai,int hit,int idle) {
        if(root==null || ai==null || !root.sleeping || root.enrage!=0 || root.moves[0]!=5 ||
                root.attacks[0]!=0 || hit<=0 || idle<0 || idle>2 || ascension<0 || ascension>20)
            return null;
        root.wakeMove=4;
        return new EnemyBranches(root,ascension,hit,null,new History(ai.copy(),0,1,0,0,idle));
    }

    public CombatRng aiAfter(Frame frame) {
        History h=histories.get(frame);
        return h==null?null:h.ai.copy();
    }

    @Override public Frame after(Frame from,int round,int survivors,boolean wake) {
        return after(from,round,survivors,wake,false);
    }

    @Override public Frame after(Frame from,int round,int survivors,boolean wake,boolean lateSpores) {
        History h=histories.get(from);
        if(h==null || round!=h.round+1 || round>=MAX_TURNS || survivors==0 ||
                (survivors&~h.alive)!=0 || wake && !from.sleeping) return null;
        Frame next=EnemyTurns.nextFrame(from,survivors);
        if(lateSpores) next.vulnerable++;
        CombatRng rng=h.ai.copy();
        int strength=h.strength,repeated=0,idle=h.idle;
        if(lagavulinHit>0) {
            if(from.sleeping) {
                // A damaging hit changes SLEEP to STUN before takeTurn.
                // Only natural awakening on idle three uses SetMoveAction.
                if(!wake) idle++;
                if(wake || idle<3) rng.random(99);
                if(!wake && idle<3) {
                    next.moves[0]=5; next.armor[0]=8;
                    next.sleeping=true; next.wakeMove=4;
                } else next.moves[0]=3;
            } else {
                rng.random(99);
                next.moves[0]=EnemyTurns.lagavulinMove(next,ascension,from.moves[0],h.repeated!=0);
                if(next.moves[0]==from.moves[0]) repeated=1;
            }
            if(next.moves[0]==3) next.attacks[0]=lagavulinHit;
        } else {
            for(int mask=survivors;mask!=0;mask&=mask-1) {
                int i=Integer.numberOfTrailingZeros(mask),bit=1<<i;
                int move=from.moves[i];
                Actor actor=actors[i];
                strength+=Input.pack(actor.strengthGain(move,ascension),i);
                // Each supported mixed pattern tests only lastMove or
                // lastTwoMoves. A distinct penultimate move can be omitted.
                int previous=(h.repeated&bit)!=0?move:0;
                next.moves[i]=actor.groupMove(move,previous,ascension,next,rng);
                if(move==next.moves[i]) repeated|=bit;
                next.attacks[i]=actor.hit(next.moves[i],at(strength,i));
                next.status[i]=actor.status(next.moves[i],ascension);
            }
        }
        histories.put(next,new History(rng,round,survivors,strength,repeated,idle));
        return next;
    }
}
