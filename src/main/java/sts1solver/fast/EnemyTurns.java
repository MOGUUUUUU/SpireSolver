package sts1solver.fast;

import java.util.function.IntFunction;

import static sts1solver.fast.TurnPlanner.Frame;
import static sts1solver.fast.TurnPlanner.MAX_TURNS;

/**
 * A lazy, fight-local enemy schedule. Only use this for a duel or a group
 * whose surviving members act independently of the AI rolls. Death in such
 * a group changes the RNG position, but never a survivor's intent.
 *
 * Frame zero is already rolled. At each boundary the current moves resolve
 * before the next intents become visible. The planner handles injury,
 * player-applied debuffs, skill-triggered Enrage and actual status inserts
 * per branch. No game object or action queue is needed after capture.
 */
public final class EnemyTurns implements IntFunction<Frame> {
    /** Move IDs for the first and second entries of damage[], then a nonattack.
     * A zero means the slot is absent. */
    public enum Kind {
        JAW_WORM(1,3,2), BLUE_SLAVER(1,4,0), NOB(1,2,3),
        CULTIST(1,0,3), SENTRY(4,0,3), FUNGI(1,0,2), LAGAVULIN(3,0,1),
        ACID_S(1,0,2), SPIKE_S(1,0,0), ACID_M(1,2,4), SPIKE_M(1,0,4),
        FAT(2,0,0), THIEF(1,0,0), RED_LOUSE(3,0,4), GREEN_LOUSE(3,0,4),
        WIZARD(1,0,2), SHIELD(2,0,1), BEAR(1,3,2), ROMEO(1,3,2), TORCH(1,0,0);

        private final int primary, secondary, other;
        Kind(int primary,int secondary,int other) {
            this.primary=primary; this.secondary=secondary; this.other=other;
        }

        public boolean mixedGroup() {
            switch(this) {
                case FAT: case THIEF: case FUNGI: case RED_LOUSE: case GREEN_LOUSE:
                case ACID_S: case SPIKE_S: case ACID_M: case SPIKE_M: return true;
                default: return false;
            }
        }
    }

    /** Unmodified attack values and the extra history needed at a mid-fight
     * root. Previous means the move immediately BEFORE the visible intent. */
    public static final class Actor {
        final Kind kind;
        final int previous,strength;
        private final int primary,secondary,ritual,counter;

        public Actor(Kind kind,int previous,int primary,int secondary,int strength,
                     int ritual,int counter) {
            this.kind=kind; this.previous=previous;
            this.primary=primary; this.secondary=secondary;
            this.strength=strength; this.ritual=ritual;
            this.counter=counter;
        }

        int hit(int move,int bonus) {
            if(move==kind.primary) return primary+bonus;
            if(move==kind.secondary) return secondary+bonus;
            return 0;
        }
        boolean matches(Frame first,int i) {
            int move=first.moves[i];
            boolean stunned=kind==Kind.LAGAVULIN && move==4;
            if(kind==null || move<=0 || !stunned && move!=kind.primary && move!=kind.secondary && move!=kind.other ||
                    primary<=0 || kind.secondary!=0 && secondary<=0 ||
                    first.attacks[i]!=hit(move,strength)) return false;
            if(ritual!=0 && (kind!=Kind.CULTIST || move!=1)) return false;
            return kind==Kind.NOB || first.enrage==0;
        }

        int status(int move,int ascension) {
            if(kind==Kind.SENTRY && move==3) return ascension>=18?3:2;
            return (kind==Kind.ACID_M || kind==Kind.SPIKE_M) && move==1?1:0;
        }

        int strengthGain(int move,int ascension) {
            if(kind==Kind.FUNGI && move==2) return ascension>=17?5:ascension>=2?4:3;
            if(kind==Kind.RED_LOUSE && move==4) return ascension>=17?4:3;
            return 0;
        }

        // Each surviving enemy is resolved in room order from the same AI
        // cursor. Small Acid Slime and Sneaky Gremlin set a move directly.
        int groupMove(int move,int previous,int ascension,Frame next,CombatRng rng) {
            if(kind==Kind.ACID_S) {
                if(move==2) next.weak++;
                return move==1?2:1;
            }
            if(kind==Kind.THIEF) return 1;
            int roll=rng.random(99);
            boolean hard=ascension>=17;
            boolean repeated=move==previous;
            switch(kind) {
                case SPIKE_S: return 1;
                case FUNGI:
                    if(roll<60) return move==1 && repeated?2:1;
                    return move==2?1:2;
                case FAT:
                    next.weak++;
                    if(hard) next.frail++;
                    return 2;
                case SPIKE_M:
                    if(move==4) next.frail++;
                    return SlimeTurns.spike(roll,hard,move,previous);
                case ACID_M:
                    if(move==4) next.weak++;
                    return SlimeTurns.acid(roll,hard,move,previous,false,rng);
                case RED_LOUSE: case GREEN_LOUSE:
                    if(move==4 && kind==Kind.GREEN_LOUSE) next.weak+=2;
                    if(roll<25) return move==4 && (hard || repeated)?3:4;
                    return move==3 && repeated?4:3;
                default: throw new IllegalStateException("Unexpected grouped enemy "+kind);
            }
        }
    }

    private final Actor[] actors;
    private final int ascension;
    private final int[] strength,ritual;
    // The only two actors with a private counter are restricted to duels.
    // Lagavulin counts attacks since Siphon. Wizard counts charge ticks.
    private int counter;
    // Only the newest frontier advances. Earlier frames and both words of
    // every RNG snapshot remain available even after exploring a deep child.
    private final Frame[] frames=new Frame[MAX_TURNS];
    private final CombatRng[] ai=new CombatRng[MAX_TURNS];
    private int frontier;

    public static EnemyTurns create(Frame first,int ascension,CombatRng rng,Actor... actors) {
        if(first==null || first.sleeping || rng==null || actors==null || actors.length==0 ||
                actors.length>3 || ascension<0 || ascension>20) return null;
        for(int i=0;i<actors.length;i++) {
            if(actors[i]==null || !actors[i].matches(first,i)) return null;
            Kind kind=actors[i].kind;
            if(kind==Kind.WIZARD) {
                int n=actors[i].counter;
                if(first.moves[i]==2 ? n<0 || n>=3 : n!=3 && !(ascension>=17 && n==0)) return null;
            }
            if(actors.length>1 && (kind!=actors[0].kind ||
                    kind!=Kind.CULTIST && kind!=Kind.SENTRY && kind!=Kind.SPIKE_S)) return null;
        }
        return new EnemyTurns(first,ascension,rng,actors);
    }
    private EnemyTurns(Frame first,int ascension,CombatRng rng,Actor[] actors) {
        this.actors=actors.clone();
        this.ascension=ascension;
        frames[0]=first; ai[0]=rng.copy();
        strength=new int[actors.length]; ritual=new int[actors.length];
        counter=actors[0].counter;
        for(int i=0;i<actors.length;i++) {
            strength[i]=actors[i].strength; ritual[i]=actors[i].ritual;
            first.status[i]=actors[i].status(first.moves[i],ascension);
        }
    }

    /** Exact stream for a duel or a group in which every actor has acted
     * each round. A replay with casualties must roll just the survivors. */
    public CombatRng aiAfter(int completedRounds) {
        return apply(completedRounds)==null?null:ai[completedRounds].copy();
    }

    @Override public Frame apply(int round) {
        if(round<0 || round>=frames.length) return null;
        while(frontier<round) {
            Frame now=frames[frontier],next=nextFrame(now,7);
            CombatRng rng=ai[frontier].copy();
            for(int i=0;i<actors.length;i++) {
                Actor actor=actors[i];
                int previous=frontier==0?actor.previous:frames[frontier-1].moves[i];
                int move=advance(actor.kind,i,now.moves[i],previous,next,rng);
                next.moves[i]=move;
                next.attacks[i]=actor.hit(move,strength[i]);
                next.status[i]=actor.status(move,ascension);
            }
            frames[++frontier]=next; ai[frontier]=rng;
        }
        return frames[round];
    }

    static Frame nextFrame(Frame from,int survivors) {
        Frame next=new Frame();
        next.strength=from.strength; next.dexterity=from.dexterity; next.enrage=from.enrage;
        next.weak=Math.max(0,from.weak-1); next.frail=Math.max(0,from.frail-1);
        // A Spore Cloud applied in the player's turn already counts down
        // this round. Enemy-turn applications are added after the countdown.
        next.spores=from.spores&survivors;
        int released=Integer.bitCount(from.spores&~survivors);
        next.vulnerable=Math.max(0,from.vulnerable+2*released-1);
        return next;
    }

    static int lagavulinMove(Frame next,int ascension,int move,boolean due) {
        if(move==1) {
            int drain=ascension>=18?2:1;
            next.strength-=drain; next.dexterity-=drain;
        }
        return due?1:3;
    }

    private int advance(Kind kind,int i,int move,int previous,Frame next,CombatRng rng) {
        if(kind.mixedGroup()) {
            strength[i]+=actors[i].strengthGain(move,ascension);
            return actors[i].groupMove(move,previous,ascension,next,rng);
        }
        boolean hard=ascension>=17;
        boolean repeated=previous==move;
        // These enemies set the next move directly. In particular an
        // initial rollMove during room creation does not imply another roll.
        switch(kind) {
            case WIZARD:
                if(move==2) return ++counter==3?1:2;
                counter=0;
                return hard?1:2;
            case SHIELD:
                // With no living ally the shield targets its owner.
                if(move==1) next.armor[i]=hard?11:ascension>=7?8:7;
                return 2;
            case BEAR:
                if(move==2) next.dexterity-=hard?4:2;
                if(move==3) next.armor[i]=9;
                return move==3?1:3;
            case ROMEO:
                if(move==3) next.weak+=hard?3:2;
                return move==3 || move==1 && hard && !repeated ? 1 : 3;
            case TORCH: return 1;
            default: break;
        }
        int roll=rng.random(99);
        int bonus=hard?5:ascension>=2?4:3;
        switch(kind) {
            case CULTIST:
                // The newly applied Ritual skips this first end of round.
                if(move==3) ritual[i]=bonus;
                else strength[i]+=ritual[i];
                return 1;
            case SENTRY: return move==3?4:3;
            case JAW_WORM:
                if(move==2) { strength[i]+=bonus; next.armor[i]=hard?9:6; }
                else if(move==3) next.armor[i]=5;
                if(roll<25) return move!=1?1:rng.chance(.5625f)?2:3;
                if(roll<55) return move!=3 || !repeated?3:rng.chance(.357f)?1:2;
                return move!=2?2:rng.chance(.416f)?1:3;
            case BLUE_SLAVER:
                if(move==4) next.weak+=hard?2:1;
                if(roll>=40 && !(move==1 && repeated)) return 1;
                return move==4 && (hard || repeated)?1:4;
            case NOB:
                if(move==3) next.enrage=ascension>=18?3:2;
                if(move==2) next.vulnerable+=2;
                if(move==1 && repeated) return 2;
                if(ascension>=18) return move!=2 && previous!=2?2:1;
                return roll<33?2:1;
            case LAGAVULIN:
                counter=move==3?counter+1:0;
                return lagavulinMove(next,ascension,move,counter>=2 || move==3 && repeated);
            default: throw new IllegalStateException("Unexpected enemy "+kind);
        }
    }
}
