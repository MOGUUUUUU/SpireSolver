package sts1solver.search;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import static sts1solver.search.PotionPolicy.Mode.*;

/** Headless policy tests. No live belt, saved settings or game initialization. */
public final class PotionPolicyTest {
    private static final String FIRE = "Fire Potion";
    private static final String MOD = "pack:sub:Blue Tonic";

    private static void check(boolean pass, String what) {
        if (!pass) throw new AssertionError(what);
    }

    private static Action drink(int slot, String id) {
        return Action.potion(slot, -1, "same display name", id);
    }

    private static boolean accepts(Set<String> required, Action... path) {
        return PotionPolicy.satisfied(required, Arrays.asList(path));
    }

    private static void directives() {
        check(PotionPolicy.directive(FIRE + ":force", FIRE) == FORCE, "Vanilla ID");
        check(PotionPolicy.directive(MOD + ": FORCE ", MOD) == FORCE, "Namespaced ID");
        check(PotionPolicy.directive(MOD + ":disabled", MOD) == DISABLED, "Namespaced ban");
        check(PotionPolicy.directive(MOD + ":OFF", MOD) == DISABLED, "Legacy OFF");
        check(PotionPolicy.directive(MOD + ":BAN", MOD) == DISABLED, "Legacy BAN");
        check(PotionPolicy.directive(MOD + ":FORCE", "pack") == SMART, "Prefix mismatch");
        check(PotionPolicy.directive("pack:FORCE:DISABLED", "pack") == SMART, "Stale mode-like ID");
        check(PotionPolicy.directive("pack:FORCE:DISABLED", "pack:FORCE") == DISABLED, "Embedded mode");
        check(PotionPolicy.directive(FIRE + ":FORCE", MOD) == SMART, "Refilled slot");
        check(PotionPolicy.directive(FIRE + ":FORCE", null) == SMART, "Empty slot");
        check(PotionPolicy.directive(FIRE, FIRE) == SMART, "Missing suffix");
        check(PotionPolicy.directive(null, FIRE) == SMART, "Unset directive");
        check(PotionPolicy.expectation(MOD + ":0", MOD) == 0, "Zero restores raw HP ordering");
        check(PotionPolicy.expectation(MOD + ":13", MOD) == 13, "Namespaced expectation");
        check(PotionPolicy.expectation(MOD + ":13", FIRE) == 9, "Refill resets expectation");
        check(PotionPolicy.expectation(MOD + ":100", MOD) == 9, "Out-of-range setting");
        check(PotionPolicy.expectation(MOD + ":-1", MOD) == 9, "Negative cost");
        check(PotionPolicy.expectation(MOD + ":bad", MOD) == 9, "Corrupt setting");
        check(PotionPolicy.expectation("", "AttackPotion") == 14, "Elevated default");
        check(PotionPolicy.expectation(null, "Ambrosia") == 18, "High default");
    }

    private static void requirements() {
        Set<String> required = new LinkedHashSet<>();
        PotionPolicy.require(required, 0, FIRE, SMART);
        PotionPolicy.require(required, 1, MOD, DISABLED);
        PotionPolicy.require(required, 2, null, FORCE);
        PotionPolicy.require(required, 3, "", FORCE);
        check(required.isEmpty() && accepts(required), "No forced bottles");
        PotionPolicy.require(required, 2, FIRE, FORCE);
        check(!accepts(required, drink(0, FIRE)), "Optional twin cannot satisfy slot 3");
        check(!accepts(required, drink(2, MOD)), "Replacement in a forced slot");
        check(!accepts(required, Action.potion(2, -1, FIRE)), "A label cannot supply a missing ID");
        check(!PotionPolicy.satisfied(required, null), "Missing path");
        check(accepts(required, Action.endTurn(), drink(2, FIRE)), "Empty lower slots stay in place");

        PotionPolicy.require(required, 0, FIRE, FORCE);
        check(required.size() == 2, "Tier floor counts both identical bottles");
        check(!accepts(required, drink(2, FIRE), drink(2, FIRE)), "A refill cannot satisfy slot 1");
        check(!accepts(required, drink(0, FIRE)), "Both forced bottles must be drunk");
        check(accepts(required, drink(2, FIRE), drink(0, FIRE)), "Reverse drink order");
        check(accepts(required, drink(0, FIRE), drink(0, MOD), drink(2, FIRE)), "Refill after use");
        PotionPolicy.require(required, 10, MOD, FORCE);
        check(!accepts(required, drink(0, FIRE), drink(2, FIRE), drink(10, "pack")), "Full mod ID");
        check(accepts(required, null, drink(0, FIRE), drink(10, MOD), drink(2, FIRE)), "Expanded belt");
        check(required.size() == 3, "Testing paths cannot consume root requirements");
    }

    private static void replay() {
        check(!PotionPolicy.matchesBottle(null, FIRE, true)
                && !PotionPolicy.matchesBottle("", "", true), "Unknown potion identity is rejected");
        Action planned = drink(1, MOD);
        check(PotionPolicy.matches(planned, MOD, true), "Same bottle");
        check(!PotionPolicy.matches(planned, FIRE, true), "Stale bottle");
        check(!PotionPolicy.matches(planned, MOD, false), "Disabled since planning");
        check(!PotionPolicy.matches(planned, null, true), "Empty slot");
        check(!PotionPolicy.matches(Action.potion(1, -1, MOD), MOD, true), "Missing engine ID");
        check(!PotionPolicy.matches(Action.endTurn(), MOD, true), "Non-potion action");
    }

    public static void main(String[] args) {
        directives();
        requirements();
        replay();
        System.out.println("PotionPolicyTest OK");
    }
}
