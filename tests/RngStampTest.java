package sts1solver.mirror;

import com.megacrit.cardcrawl.random.Random;

/** Exercise the installed game's RNG without starting a run or loading player files. */
public final class RngStampTest {
    private static final String[] STREAMS = {"cardRandom", "shuffle", "ai", "misc", "monster",
            "monsterHp", "relic", "potion", "card", "event", "merchant", "treasure", "map"};

    private static String check(RngStamp.Recorder recorder, Random[] streams) {
        StringBuilder original = new StringBuilder();
        for (int i = 0; i < streams.length; i++) {
            RngStamp.append(original, STREAMS[i], streams[i]);
            recorder.record(i, streams[i]);
        }
        String stamp = recorder.finish();
        assert original.toString().equals(stamp) : "A stream was omitted, stale or reformatted";
        return stamp;
    }

    private static void replayEvidence() {
        RngStamp.Recorder recorder = new RngStamp.Recorder();
        Random[] streams = new Random[STREAMS.length];
        String empty = check(recorder, streams);
        for (int i = 0; i < streams.length; i++) {
            Random r = streams[i] = new Random(1003L + i);
            String first = check(recorder, streams);
            assert first == check(recorder, streams) : "Unchanged stamp was rebuilt";
            long a = r.random.getState(0), b = r.random.getState(1);
            r.random.setState(a ^ Long.MIN_VALUE, b);
            assert !first.equals(check(recorder, streams));
            r.random.setState(a, b ^ 1);
            assert !first.equals(check(recorder, streams));
            r.random.setState(a, b);
            assert first.equals(check(recorder, streams)) : "Restored stream changed";
            r.random(3);
            r.random.setState(a, b);
            assert !first.equals(check(recorder, streams)) : "Missed counter-only change";
            streams[i] = new Random(1003L + i);
            assert first.equals(check(recorder, streams)) : "A fresh clone must read identically";
        }
        java.util.Random select = new java.util.Random(8713L);
        for (int i = 0; i < 2000; ++i) {
            int k = select.nextInt(streams.length);
            if (streams[k] == null) streams[k] = new Random(select.nextLong());
            else if (i % 11 == 0) streams[k] = null;
            else if (i % 3 == 0) streams[k].random.nextLong();
            else streams[k].random(10);
            check(recorder, streams);
        }
        java.util.Arrays.fill(streams, null);
        assert empty.equals(check(recorder, streams));
    }

    static String read(Random r) {
        StringBuilder b = new StringBuilder();
        RngStamp.append(b, "ai", r);
        return b.toString();
    }

    public static void main(String[] args) {
        Random left = new Random(100L), right = new Random(100L);
        String start=read(left);
        assert start.equals(read(right));
        assert !start.equals(read(new Random(101L))) : "Equal counter with a different state";
        assert left.random(10)==right.random(10) : "Stamp changed the stream";
        assert !start.equals(read(left)) && read(left).equals(read(right));
        left.random.nextLong();
        assert left.counter==right.counter && !read(left).equals(read(right)) : "Uncounted engine draw";
        replayEvidence();
        System.out.println("RngStampTest OK");
    }
}
