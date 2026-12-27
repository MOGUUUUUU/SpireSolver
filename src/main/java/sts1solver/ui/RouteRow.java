package sts1solver.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * One turn of the planned route: a label, the turn stats, and the actions of that turn.
 *
 * <p>STS2's overlay (src\UI\SolverRouteRow.cs) draws a turn as one card: the turn label on the
 * left, the action pills flowing in the middle, and the damage / HP / energy numbers on the right.
 * We used to glue label and stats into a single header *above* the pills, which is exactly what
 * the player saw as overlap ("每个回合的步骤和第几回合挡住了"). Splitting them into
 * {@link #label} and {@link #stats} lets the layout reserve a left column for the label and a
 * right edge for the numbers, so a pill can never be drawn on top of them.
 */
public final class RouteRow {

    /** Left column text, e.g. 第 2 回合. */
    public final String label;

    /** Right-aligned numbers, e.g. HP 55 → 50   能量 3 (may be empty). */
    public final String stats;
    public final String health, resources, potionNames;
    public final int damageDealt, damagePrevented, damageThrough, energySpent, potionsUsed;
    public final boolean damaged;

    /** Legacy single-string header ({@code label + "   " + stats}); kept for older callers. */
    public final String head;

    /** Pill labels, in plan order. */
    public final List<String> pills = new ArrayList<String>();

    /** Plan step index for each pill, same order as {@link #pills}. */
    public final List<Integer> steps = new ArrayList<Integer>();

    /** Number of consecutive plan steps represented by each pill. */
    private final List<Integer> counts = new ArrayList<Integer>();

    public RouteRow(String label, String stats) {
        this(label, stats, "", false, "", -1, 0, 0, -1, 0);
    }

    RouteRow(String label, String health, String resources, boolean damaged, String potionNames,
             int damageDealt, int damagePrevented, int damageThrough, int energySpent, int potionsUsed) {
        this.energySpent=energySpent;
        this.potionsUsed=potionsUsed;
        this.damageDealt=damageDealt;
        this.damagePrevented=damagePrevented;
        this.damageThrough=damageThrough;
        this.damaged = damaged;
        this.potionNames = potionNames;
        this.label = label == null ? "" : label;
        this.health = health == null ? "" : health;
        this.resources = resources == null ? "" : resources;
        this.stats = this.health + (this.resources.isEmpty() ? "" : "   " + this.resources)
                + (potionNames.isEmpty() ? "" : "   用药 " + potionNames);
        this.head = this.stats.isEmpty() ? this.label : this.label + "   " + this.stats;
    }

    /** Header-only row: the whole string becomes the label (used by the layout gates). */
    public RouteRow(String head) {
        this(head, "");
    }

    public void add(String label, int step) {
        add(label, step, 1);
    }

    public void add(String label, int step, int count) {
        if (count < 1) throw new IllegalArgumentException("Empty step group");
        pills.add(label == null ? "" : label);
        steps.add(step);
        counts.add(count);
    }

    public int count(int index) {
        return index < counts.size() ? counts.get(index) : 1;
    }

    public boolean covers(int index, int step) {
        if (index >= steps.size()) return false;
        int first = steps.get(index);
        return first >= 0 && step >= first && step - first < count(index);
    }

    public int size() {
        return pills.size();
    }

    /** First represented step at or after from, or -1 for none. */
    public int firstStepAtOrAfter(int from) {
        for (int i = 0; i < steps.size(); i++) {
            if (covers(i, from)) return from;
            if (steps.get(i) >= from) {
                return steps.get(i);
            }
        }
        return -1;
    }
}
