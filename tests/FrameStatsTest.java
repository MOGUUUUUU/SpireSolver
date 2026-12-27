package sts1solver.ui;

/** Exercise the real pacing controller using synthetic frames, without sleeping or touching player logs. */
public final class FrameStatsTest {
    private static void expect(FrameStats.SliceBudget budget, int ms) {
        if (budget.millis() != ms) throw new AssertionError("Expected " + ms + "ms, got " + budget.millis());
    }

    public static void main(String[] args) {
        FrameStats.SliceBudget budget = new FrameStats.SliceBudget(60);
        expect(budget, 9);
        for (int i = 0; i < 80; ++i) budget.observe(16666667L);
        expect(budget, 9);
        budget.observe(40000000L);
        expect(budget, 7);
        for (int i = 0; i < 100; ++i) budget.observe(40000000L);
        expect(budget, 4);
        for (int i = 0; i < 11; ++i) budget.observe(16666667L);
        expect(budget, 4);
        budget.observe(16666667L);
        expect(budget, 5);
        for (int i = 0; i < 80; ++i) budget.observe(16666667L);
        expect(budget, 9);

        // A device capped at 30 FPS should not cut the slice every 33 ms.
        FrameStats.SliceBudget slow = new FrameStats.SliceBudget(30);
        for (int i = 0; i < 40; ++i) slow.observe(33333334L);
        expect(slow, 9);
        FrameStats.SliceBudget fast = new FrameStats.SliceBudget(120);
        expect(fast, 5);
        fast.observe(16666667L);
        expect(fast, 4);
        for (int i = 0; i < 80; ++i) fast.observe(8333334L);
        expect(fast, 5);
        expect(new FrameStats.SliceBudget(0), 9);
        expect(new FrameStats.SliceBudget(-1), 9);
        expect(new FrameStats.SliceBudget(240), 4);
        System.out.println("FrameStatsTest OK");
    }
}
