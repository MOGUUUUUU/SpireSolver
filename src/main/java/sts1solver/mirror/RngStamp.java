package sts1solver.mirror;

import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.random.Random;

/**
 * B147 (user m12327): where the game's random streams stand, as a string.
 *
 * <p>The sandbox reproduces a fight by cloning these streams (see {@link Statics}: every Megacrit
 * {@link Random} is a clone root), so "the same board" means "the same board AND the same random
 * position". A board digest cannot see that: two fights with identical hands, HP and powers but
 * different {@code cardRandomRng.counter} values will play different cards the moment anything rolls
 * -- 唐 (TangPower) plays a random hand card at the start of every turn, which is exactly how a plan
 * became wrong while every printed state still matched.
 *
 * <p>This class reads the counters and the game streams' states without drawing from them.
 * It is used for three things: the plan cache key (a plan
 * computed at another random position is not the same plan), the step comparison (a step whose
 * counters differ from the plan's is the first place the two worlds parted), and the play trace
 * (each recorded play carries the counters it happened at).
 *
 * <p>The fields are read directly rather than by reflection: they are public statics of
 * {@code AbstractDungeon} and the set has not changed since 2019. An RNG a mod adds somewhere else
 * would not be seen here -- the mod's own random draws still show up through the counters below
 * whenever they go through one of the game's streams, and a mod that keeps its own stream is not
 * mirrorable anyway.
 */
public final class RngStamp {

    private RngStamp() {
    }

    private static final String[] NAMES = {"cardRandom", "shuffle", "ai", "misc", "monster",
            "monsterHp", "relic", "potion", "card", "event", "merchant", "treasure", "map"};

    /**
     * Most actions advance zero or one of these streams. Always sample every
     * counter and both state words, but only format the streams that changed.
     * This stores values only, never an RNG or an installed world's identity.
     * A stamp returned to a Step stays immutable across forks and restorations.
     */
    static final class Recorder {
        private final int[] counters = new int[NAMES.length];
        private final boolean[] present = new boolean[NAMES.length];
        private final long[] first = new long[NAMES.length], second = new long[NAMES.length];
        private final String[] parts = new String[NAMES.length];
        private final StringBuilder text = new StringBuilder(640);
        private String stamp;
        private boolean reading;

        void record(int i, Random rng) {
            int counter = rng == null ? -1 : rng.counter;
            boolean hasState = rng != null && rng.random != null;
            long a = hasState ? rng.random.getState(0) : 0;
            long b = hasState ? rng.random.getState(1) : 0;
            if (parts[i] != null && counters[i] == counter && present[i] == hasState
                    && first[i] == a && second[i] == b) return;
            text.setLength(0);
            text.append(NAMES[i]).append('=').append(counter);
            if (hasState) text.append(':').append(Long.toHexString(a)).append(':').append(Long.toHexString(b));
            stamp = null;
            parts[i] = text.toString();
            counters[i] = counter;
            present[i] = hasState;
            first[i] = a;
            second[i] = b;
        }

        String finish() {
            if (stamp == null) {
                text.setLength(0);
                for (int i = 0; i < parts.length; ++i) {
                    if (i != 0) text.append(',');
                    text.append(parts[i]);
                }
                stamp = text.toString();
            }
            return stamp;
        }
    }

    private static final ThreadLocal<Recorder> RECORDER = new ThreadLocal<Recorder>() {
        @Override protected Recorder initialValue() { return new Recorder(); }
    };

    /** Same draw count need not imply the same game state, e.g. after a different run seed. */
    public static String of() {
        Recorder r = RECORDER.get();
        if (r.reading) r = new Recorder(); // a modded RNG may invoke a callback while sampled
        r.reading = true;
        try {
            r.record(0, AbstractDungeon.cardRandomRng);
            r.record(1, AbstractDungeon.shuffleRng);
            r.record(2, AbstractDungeon.aiRng);
            r.record(3, AbstractDungeon.miscRng);
            r.record(4, AbstractDungeon.monsterRng);
            r.record(5, AbstractDungeon.monsterHpRng);
            r.record(6, AbstractDungeon.relicRng);
            r.record(7, AbstractDungeon.potionRng);
            r.record(8, AbstractDungeon.cardRng);
            r.record(9, AbstractDungeon.eventRng);
            r.record(10, AbstractDungeon.merchantRng);
            r.record(11, AbstractDungeon.treasureRng);
            r.record(12, AbstractDungeon.mapRng);
            return r.finish();
        } finally {
            r.reading = false;
        }
    }

    /** The four streams a card play actually rolls on, short enough to print per play. */
    public static String compact() {
        StringBuilder sb = new StringBuilder(32);
        counter(sb, "c", AbstractDungeon.cardRandomRng);
        counter(sb, "s", AbstractDungeon.shuffleRng);
        counter(sb, "a", AbstractDungeon.aiRng);
        counter(sb, "m", AbstractDungeon.miscRng);
        counter(sb, "h", AbstractDungeon.monsterHpRng);
        return sb.toString();
    }

    /** True when {@code stamp} is unknown (an older plan, a hand-built step) or equal to now. */
    public static boolean same(String stamp) {
        return stamp == null || stamp.isEmpty() || stamp.equals(of());
    }

    /** All streams except cardRandom, shuffle and AI must stay fixed in
     * admitted numeric fights. Compare the counter AND both state words. */
    public static String unchangedTail(String root) {
        String current=of();
        if(current==root) return null;
        int a=root.indexOf(",misc="), b=current.indexOf(",misc=");
        if(a>=0 && b>=0 && root.length()-a==current.length()-b &&
                root.regionMatches(a,current,b,root.length()-a)) return null;
        String[] old=root.split(","), now=current.split(",");
        for(int i=3;i<NAMES.length;i++) if(!old[i].equals(now[i])) return NAMES[i]+"Rng";
        return "RNG";
    }

    static void append(StringBuilder sb, String name, Random rng) {
        counter(sb,name,rng);
        if (rng != null && rng.random != null) {
            sb.append(':').append(Long.toHexString(rng.random.getState(0)))
              .append(':').append(Long.toHexString(rng.random.getState(1)));
        }
    }

    private static void counter(StringBuilder sb, String name, Random rng) {
        if (sb.length() > 0) {
            sb.append(',');
        }
        sb.append(name).append('=').append(rng == null ? -1 : rng.counter);
    }
}
