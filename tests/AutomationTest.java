package sts1solver;

/** Pure state-machine tests, no game runtime needed. */
public final class AutomationTest {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static void stoppedChoices() {
        CombatAutomation a = new CombatAutomation();
        a.setExecute(true);
        a.observed("before");
        a.limitTo(2);
        check(!a.canAnswer(2), "Starting play must not adopt an unrelated picker");
        a.submitted();
        check(a.canAnswer(2), "The submitted action may open more than one picker");
        check(!a.canAnswer(3), "A turn-limited end turn cannot answer next turn's picker");
        a.hold();
        check(!a.canAnswer(2) && !a.canAnswer(3), "Stop before the picker opens cancels every choice");
        a.solved();
        check(!a.takeExecution(), "Late completion after a stop cannot play another card");
        a.setExecute(false);
        a.setExecute(true);
        check(!a.canAnswer(2), "A preference toggle cannot restore permission for the canceled action");
        a.observed("player-finished-the-picker");
        check(a.matches("player-finished-the-picker") && !a.takeExecution() && !a.canAnswer(2),
                "Settlement can be observed without authorizing further input");
        a.limitTo(-1);
        a.limitThrough(3);
        check(!a.finishedSteps(3) && a.finishedSteps(4), "Fallback controls honor the requested final step");
        a.submitted();
        check(a.canAnswer(2) && a.canAnswer(3), "A fresh full-fight submission can cross the turn boundary");
        a.setExecute(false);
        a.hold();
        check(!a.autoExecute() && !a.canAnswer(2), "Explicit stop also disables automatic execution");
        a.limitTo(-1);
        check(!a.finishedSteps(4) && !a.canAnswer(3), "A fresh route cannot inherit old bounds or answers");
        a.submitted();
        a.resetFight();
        check(!a.canAnswer(1), "A picker from a previous room is never authorized");
    }

    public static void main(String[] args) {
        stoppedChoices();
        CombatAutomation a = new CombatAutomation();
        check(a.autoSearch() && !a.autoExecute(), "Defaults");
        check(!a.shouldSearch("initial", 0), "Wait for stable state");
        check(!a.shouldSearch("initial", 149), "Debounce");
        check(a.shouldSearch("initial", 150), "Start once");
        a.observed("initial");
        a.solved();
        check(!a.takeExecution(), "Calculation alone cannot play");
        check(!a.shouldSearch("initial", 300), "Never restart on identical board");
        check(!a.shouldSearch("changed", 450), "Changed position must settle");
        a.unsteady();
        check(!a.shouldSearch("changed", 600), "An animation resets the wait");
        check(a.shouldSearch("changed", 750), "Recalculate after manual play");
        a.setExecute(true);
        a.observed("changed");
        a.solved();
        check(a.takeExecution() && !a.takeExecution(), "Execute a fresh result once");
        a.limitTo(2);
        check(!a.finishedTurn(2, 2), "Play through the end turn action");
        check(a.finishedTurn(2, 3) && a.finishedTurn(3, 2), "Stop at either turn boundary");
        a.hold();
        a.solved();
        check(!a.takeExecution(), "Stop prevents late results from executing");
        a.resetFight();
        a.solved();
        check(a.takeExecution(), "The next fight may run again");
        a.setSearch(false);
        check(!a.autoExecute(), "Disabling search also disables execution");
        a.setExecute(true);
        check(!a.autoExecute() && !a.due(1000), "Auto play requires auto search");
        for (int bits = 0; bits < 16; ++bits) {
            boolean play = CombatAutomation.allowed((bits & 1) != 0, (bits & 2) != 0,
                    (bits & 4) != 0, (bits & 8) != 0);
            check(play == (bits == 5), "Only a verified, compliant, non-escape win may play");
        }
        System.out.println("AutomationTest OK");
    }
}
