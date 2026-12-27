package sts1solver.fast;

import static sts1solver.fast.PhasePlanner.*;

/**
 * Slime Boss's three-move cycle consumes no AI rolls. Once it splits,
 * the branch's survivor order, last two moves and exact RNG position
 * determine all subsequent intentions. HP and player effects stay in
 * PhasePlanner.Position and can share the same schedule across siblings.
 */
public final class SlimeTurns implements Forecast {
    private static final class Schedule extends Wave {
        final CombatRng ai;
        final int[] previous=new int[4];
        Schedule(CombatRng ai) { this.ai=ai; }
    }

    private final Schedule[] cycle=new Schedule[5];
    private final boolean strong,hard;
    private Schedule split;
    private final Schedule first;
    private int rolls;

    public SlimeTurns(int ascension,int initialMove,int slamDamage,CombatRng rng) {
        if(ascension<0 || ascension>20 || initialMove!=1 && initialMove!=2 && initialMove!=4
                || slamDamage<=0) throw new IllegalArgumentException("Invalid Slime Boss");
        strong=ascension>=2;
        hard=ascension>=17;
        for(int move=1;move<=4;move*=2) {
            Schedule s=cycle[move]=new Schedule(rng.copy());
            s.n=1;
            s.kind[0]=BOSS;
            s.move[0]=move;
            if(move==1) s.hit[0]=slamDamage;
            if(move==4) s.status[0]=ascension>=19?5:3;
        }
        first=cycle[initialMove];
    }
    /** Resume at a pending boss split or among its descendants. The visible
     * intents are already rolled. The penultimate move constrains the next
     * roll, and killed slots have already been removed by the caller. */
    public SlimeTurns(int ascension,CombatRng rng,Wave visible,int[] previous) {
        if(ascension<0 || ascension>20 || visible.n<1 || visible.n>4 || previous.length<visible.n)
            throw new IllegalArgumentException("Invalid slime group");
        strong=ascension>=2;
        hard=ascension>=17;
        first=new Schedule(rng.copy());
        int slots=0;
        for(int i=0;i<visible.n;i++) {
            int kind=visible.kind[i],move=visible.move[i];
            boolean valid=kind==BOSS?move==3 && visible.n==1:
                    kind>=SPIKE && kind<=SMALL_ACID && (move==1 || move==4 ||
                    move==2 && (kind==ACID || kind==SMALL_ACID) || move==3 && kind<=ACID);
            slots+=kind==BOSS?4:kind<=ACID?2:1;
            if(!valid || slots>4) throw new IllegalArgumentException("Invalid visible slime move");
            describe(first,kind,move,previous[i]);
        }
    }
    public Wave start() { return first; }
    /** The boss never consumes aiRng while waiting to split. */
    public boolean acidAttacksAlone() {
        if(!first.boss()) return false;
        Wave opening=after(first,SPLIT);
        return opening.hit[0]==0 && opening.hit[1]>0;
    }
    /** Two uninterrupted debuff turns give a basic deck time to set up
     * a burst. This only selects a search pass. Actual kills and splits
     * still use the branch's own schedule and RNG. */
    public boolean quietPair() {
        if(!first.boss() || hard) return false;
        Wave opening=after(first,SPLIT);
        if(opening.hit[0]!=0 || opening.hit[1]!=0) return false;
        Wave following=opening.next(SURVIVE,this);
        return following.hit[0]==0 && following.hit[1]==0;
    }
    public int rolls() { return rolls; }
    public CombatRng aiAfter(Position p) { return aiAfter(p.wave); }
    public CombatRng aiAfter(Wave wave) { return ((Schedule)wave).ai.copy(); }

    public static int spike(int roll,boolean hard,int move,int previous) {
        if(roll<30) return move==1 && previous==1?4:1;
        return move==4 && (hard || previous==4)?1:4;
    }

    public static int acid(int roll,boolean hard,int move,int previous,boolean large,CombatRng rng) {
        if(roll<(hard?40:30)) {
            if(move!=1 || previous!=1) return 1;
            // One tie uses the low bit of nextLong, the other the high
            // 24 bits. An equal nominal probability need not give equal rolls.
            return (large && hard?rng.chance(.6f):rng.nextBoolean())?2:4;
        }
        if(roll<(hard && !large?80:70)) {
            if(move!=2 || hard && previous!=2) return 2;
            return rng.chance(hard?(large?.6f:.5f):.4f)?1:4;
        }
        if(move!=4 || !hard && previous!=4) return 4;
        return rng.chance(.4f)?1:2;
    }

    private void roll(Schedule s,int kind,int move,int previous) {
        int r=s.ai.random(99);
        rolls++;
        int next=kind==SPIKE || kind==SMALL_SPIKE?spike(r,hard,move,previous)
                :acid(r,hard,move,previous,kind==ACID,s.ai);
        describe(s,kind,next,move);
    }
    private void describe(Schedule s,int kind,int next,int previous) {
        int i=s.n++;
        s.kind[i]=kind;
        s.previous[i]=previous;
        s.move[i]=next;
        if(next==3) return;
        boolean spiky=kind==SPIKE || kind==SMALL_SPIKE;
        boolean large=kind==SPIKE || kind==ACID;
        if(next==4) {
            if(spiky) s.frail[i]=large?(hard?3:2):1;
            else s.weak[i]=large?2:1;
        } else {
            if(next==1) s.status[i]=large?2:1;
            if(large) s.hit[i]=spiky || next==2?(strong?18:16):(strong?12:11);
            else if(spiky) s.hit[i]=strong?10:8;
            else s.hit[i]=next==2?(strong?12:10):(strong?8:7);
        }
    }

    @Override public Wave after(Wave wave,int changes) {
        Schedule prev=(Schedule)wave;
        if(prev.boss()) {
            if(changes==SURVIVE) return cycle[prev.move[0]==1?4:prev.move[0]/2];
            if(changes==SPLIT && split!=null) return split;
        }
        Schedule out=new Schedule(prev.ai.copy());
        for(int i=0;i<prev.n;i++) {
            int kind=prev.kind[i];
            switch(changes>>>(2*i)&3) {
                case KILL: break;
                case SURVIVE: roll(out,kind,prev.move[i],prev.previous[i]); break;
                case SPLIT:
                    if(kind==BOSS) {
                        roll(out,SPIKE,0,0);
                        roll(out,ACID,0,0);
                        split=out;
                    } else {
                        int child=kind==SPIKE?SMALL_SPIKE:SMALL_ACID;
                        roll(out,child,0,0);
                        roll(out,child,0,0);
                        // Large Spike appends a roll even after spawning
                        // both children. Only the RNG consumption survives.
                        if(kind==SPIKE) { out.ai.random(99); rolls++; }
                    }
                    break;
                default: throw new IllegalArgumentException("Unknown split event");
            }
        }
        return out;
    }
}
