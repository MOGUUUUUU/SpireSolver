package sts1solver.search;

import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import sts1solver.util.Log;

/**
 * m00448 (user m00448 #2): per-slot potion policy, the STS2 {@code SolverPotionDirective} idea.
 *
 * <p>The old switch was one boolean for the whole belt ({@code search.potions=allow|ban}), so a fight
 * could only be solved as "any potion may be drunk" or "no potion may be drunk". STS2 lets the player
 * mark each slot {@code Smart / Force / Disabled} and the search has to honour it; the player asked for
 * the same thing here, on the panel, per bottle.
 *
 * <ul>
 *   <li>{@link Mode#SMART}: a bottle must save more HP than its expectation to improve a win.
 *   <li>{@link Mode#FORCE}: the line must drink this potion at least once. A winning line that never
 *       drinks it is not an answer; when no line satisfies every forced slot the result is reported as
 *       "no solution under the current forced settings" instead of being silently downgraded.
 *   <li>{@link Mode#DISABLED}: the potion is not offered at all (the per-slot version of the old ban).
 * </ul>
 *
 * <p>The directive is stored as {@code potions.directive.<slot>=<potionId>:<MODE>} in settings.txt.
 * The id is part of the value on purpose: a slot is not a potion. When the belt changes under a stale
 * directive (the potion was drunk, a new one picked up) the directive is ignored rather than applied to
 * a different bottle -- applying it blindly is how "force the dexterity potion" would silently start
 * forcing whatever landed in slot 1 next.
 */
public final class PotionPolicy {

    /** The three states of one slot. */
    public enum Mode {
        SMART, FORCE, DISABLED
    }

    private static final int MAX_SLOTS = 9;

    private PotionPolicy() {
    }

    /** The mode that applies to {@code id} sitting in {@code slot} right now. */
    public static Mode modeFor(int slot, String id) {
        if (!Limits.potionsOffered()) {
            return Mode.DISABLED;
        }
        return directive(Limits.potionDirective(slot), id);
    }

    static Mode directive(String raw, String id) {
        if (raw == null || raw.isEmpty()) {
            return Mode.SMART;
        }
        // A mod's potion ID may itself contain one or more colons.
        int separator = raw.lastIndexOf(':');
        if (separator < 0) return Mode.SMART;
        String savedId = raw.substring(0, separator).trim();
        if (!savedId.isEmpty() && !savedId.equals(id)) {
            // Stale: the slot holds a different potion now.
            return Mode.SMART;
        }
        String m = raw.substring(separator + 1).trim().toUpperCase(Locale.ROOT);
        if ("FORCE".equals(m)) {
            return Mode.FORCE;
        }
        if ("DISABLED".equals(m) || "BAN".equals(m) || "OFF".equals(m)) {
            return Mode.DISABLED;
        }
        return Mode.SMART;
    }

    /** May the search offer this potion (by slot, so a per-slot DISABLED is honoured)? */
    public static boolean allowsUse(int slot, String id) {
        return modeFor(slot, id) != Mode.DISABLED;
    }

    public static void setMode(int slot, String id, Mode mode) {
        if (slot < 0 || id == null || id.isEmpty() || mode == null) return;
        Limits.setPotionDirective(slot, id + ":" + mode.name());
        Log.info("potion policy: slot=" + slot + " id=" + id + " mode=" + mode);
    }

    /** Keep the estimate across mode changes. A replacement bottle gets its own default. */
    public static int expectedHp(int slot, String id) {
        return expectation(Limits.potionExpectation(slot), id);
    }

    static int expectation(String raw, String id) {
        int separator = raw == null ? -1 : raw.lastIndexOf(':');
        if (separator > 0 && raw.substring(0, separator).trim().equals(id)) {
            try {
                int hp = Integer.parseInt(raw.substring(separator + 1).trim());
                if (hp >= 0 && hp <= 99) return hp;
            } catch (NumberFormatException ignored) {
                // Keep malformed or old settings from disabling the default.
            }
        }
        return PotionBook.valueForId(id);
    }

    public static void setExpectedHp(int slot, String id, int hp) {
        if (slot < 0 || id == null || id.isEmpty() || hp < 0 || hp > 99) return;
        Limits.setPotionExpectation(slot, id + ":" + hp);
        Log.info("potion policy: slot=" + slot + " id=" + id + " expectedHp=" + hp);
    }

    /** Charge active SMART drinks only. Forced drinks are mandatory in every feasible win. */
    public static int cost(Action action) {
        if (action == null || !action.isPotion()) return 0;
        String id = action.cardId;
        if (id == null || id.isEmpty()) return PotionBook.valueForLabel(action.label);
        return modeFor(action.potionSlot, id) == Mode.SMART ? expectedHp(action.potionSlot, id) : 0;
    }

    /** Cycle one slot SMART -> FORCE -> DISABLED -> SMART and save it. Returns the new mode. */
    public static Mode cycle(int slot, String id) {
        Mode now = modeFor(slot, id);
        Mode next;
        if (now == Mode.SMART) {
            next = Mode.FORCE;
        } else if (now == Mode.FORCE) {
            next = Mode.DISABLED;
        } else {
            next = Mode.SMART;
        }
        setMode(slot, id, next);
        return next;
    }

    // A drink leaves a PotionSlot at the same index. Acquiring another
    // potion can refill that hole, without moving any other requirement.
    // The panel also prints this set, so use its one-based slot labels.
    private static String key(int slot, String id) {
        return "\u69fd" + (slot + 1) + " " + id;
    }

    static void require(Set<String> out, int slot, String id, Mode mode) {
        if (mode == Mode.FORCE && slot >= 0 && id != null && !id.isEmpty()) {
            out.add(key(slot, id));
        }
    }

    /** Shared by native replay and live submission. Never fall back to a display name. */
    public static boolean matchesBottle(String plannedId, String currentId, boolean enabled) {
        return enabled && plannedId != null && !plannedId.isEmpty() && plannedId.equals(currentId);
    }

    static boolean matches(Action action, String currentId, boolean enabled) {
        return action != null && action.isPotion() && matchesBottle(action.cardId, currentId, enabled);
    }

    /**
     * The forced slot and potion ID pairs on the belt right now.
     *
     * <p>Read once per {@link Solver.Session}, never per node: the search expands tens of thousands of
     * nodes and this allocates.
     */
    public static Set<String> mustUse() {
        Set<String> out = new LinkedHashSet<String>();
        try {
            ArrayList<AbstractPotion> belt = AbstractDungeon.player == null ? null
                    : AbstractDungeon.player.potions;
            if (belt == null) {
                return out;
            }
            for (int s = 0; s < belt.size(); ++s) {
                AbstractPotion p = belt.get(s);
                if (p == null || p instanceof PotionSlot) {
                    continue;
                }
                require(out, s, p.ID, modeFor(s, p.ID));
            }
        } catch (Throwable t) {
            Log.warnEvery("potion-mustuse", 30000L, "cannot read the potion belt: " + t);
        }
        return out;
    }

    /** Did {@code path} drink every forced potion? An empty requirement is always satisfied. */
    public static boolean satisfied(Set<String> mustUse, List<Action> path) {
        if (mustUse == null || mustUse.isEmpty()) {
            return true;
        }
        if (path == null) {
            return false;
        }
        Set<String> left = new LinkedHashSet<String>(mustUse);
        for (int i = 0; i < path.size(); ++i) {
            Action a = path.get(i);
            if (a == null || !a.isPotion()) {
                continue;
            }
            if (a.cardId != null && !a.cardId.isEmpty()) {
                left.remove(key(a.potionSlot, a.cardId));
            }
            if (left.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Human text for one mode (panel rows). */
    public static String label(Mode m) {
        if (m == Mode.FORCE) {
            return "\u5f3a\u5236";
        }
        if (m == Mode.DISABLED) {
            return "\u7981\u7528";
        }
        return "\u667a\u80fd";
    }

    /**
     * m00448: the 药水 button label. Three states, one glance: the belt is off, some slot is forced, or
     * the search is free to weigh potions on its own.
     */
    public static String summaryLabel() {
        if (!Limits.potionsOffered()) {
            return "\u836f\u6c34: \u7981\u7528";
        }
        int forced = 0;
        int off = 0;
        try {
            ArrayList<AbstractPotion> belt = AbstractDungeon.player == null ? null
                    : AbstractDungeon.player.potions;
            int n = belt == null ? 0 : belt.size();
            for (int s = 0; s < n; ++s) {
                AbstractPotion p = belt.get(s);
                if (p == null || p instanceof PotionSlot) {
                    continue;
                }
                Mode m = modeFor(s, p.ID);
                if (m == Mode.FORCE) {
                    ++forced;
                } else if (m == Mode.DISABLED) {
                    ++off;
                }
            }
        } catch (Throwable t) {
            return "\u836f\u6c34: \u667a\u80fd";
        }
        if (forced > 0) {
            return "\u836f\u6c34: \u5f3a\u5236 " + forced + " \u74f6";
        }
        if (off > 0) {
            return "\u836f\u6c34: \u9010\u74f6";
        }
        return "\u836f\u6c34: \u667a\u80fd";
    }

    /**
     * Digest fragment for {@link PlanCache}: two different potion policies must never share an entry.
     *
     * <p>Includes the raw directive plus the id the slot holds now, so a stale directive that is being
     * ignored does not change the key (the search result is the same).
     */
    public static String cacheTag() {
        StringBuilder b = new StringBuilder(64);
        b.append(Limits.potionsOffered() ? '1' : '0');
        try {
            ArrayList<AbstractPotion> belt = AbstractDungeon.player == null ? null
                    : AbstractDungeon.player.potions;
            int n = belt == null ? 0 : belt.size();
            for (int s = 0; s < Math.max(MAX_SLOTS, n); ++s) {
                String id = s < n && belt.get(s) != null ? String.valueOf(belt.get(s).ID) : "";
                Mode m = modeFor(s, id);
                b.append('|').append(s).append(':').append(id).append(':').append(m.name());
                if (m == Mode.SMART && s < n && belt.get(s) != null && !(belt.get(s) instanceof PotionSlot))
                    b.append(':').append(expectedHp(s, id));
            }
        } catch (Throwable t) {
            b.append("|err");
        }
        return b.toString();
    }
}
