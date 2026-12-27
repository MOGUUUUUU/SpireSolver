package sts1solver;

/** Per-session preferences and per-fight gates. Only the game thread drives this state. */
final class CombatAutomation {
    private boolean search = true;
    private boolean execute;
    private String searched, candidate;
    private long nextSample;
    private boolean playReady;
    private boolean suspended;
    private int turnLimit = -1;
    private int lastStep = -1;
    // Belongs to an action actually submitted to the game, not to a preference.
    // Turning automatic play back on cannot authorize an old screen after Stop.
    private boolean mayAnswer;

    boolean autoSearch() { return search; }
    boolean autoExecute() { return execute; }

    void setSearch(boolean value) {
        search = value;
        if (!search) setExecute(false);
    }

    void setExecute(boolean value) {
        execute = value && search;
        suspended = false;
        playReady = execute;
    }

    void resetFight() {
        searched = null;
        suspended = false;
        playReady = false;
        turnLimit = -1;
        lastStep = -1;
        mayAnswer = false;
        unsteady();
    }

    void unsteady() {
        candidate = null;
        nextSample = 0;
    }

    boolean due(long time) { return search && time >= nextSample; }

    // Require the same changed position twice. Never retry a failed or stopped search
    // on the same position, and avoid hashing the full game on every rendered frame.
    boolean shouldSearch(String position, long time) {
        if (!due(time)) return false;
        nextSample = time + 150;
        boolean ready = position.equals(candidate) && !position.equals(searched);
        candidate = position;
        return ready;
    }

    void observed(String position) {
        searched = position;
        playReady = false;
        unsteady();
    }

    boolean matches(String position) { return position.equals(searched); }

    void solved() { playReady = execute && !suspended; }

    boolean takeExecution() {
        boolean play = playReady && !suspended;
        playReady = false;
        return play;
    }

    void hold() {
        playReady = false;
        suspended = true;
        turnLimit = -1;
        lastStep = -1;
        mayAnswer = false;
    }

    void limitTo(int turn) {
        turnLimit = turn;
        lastStep = -1;
        mayAnswer = false;
    }

    void limitThrough(int step) { lastStep = step; }
    boolean finishedSteps(int next) { return lastStep >= 0 && next > lastStep; }

    void submitted() { mayAnswer = true; }
    boolean canAnswer(int liveTurn) {
        return mayAnswer && (turnLimit < 0 || liveTurn == turnLimit);
    }

    boolean finishedTurn(int liveTurn, int nextTurn) {
        return turnLimit >= 0 && (liveTurn != turnLimit || nextTurn != turnLimit);
    }

    static boolean allowed(boolean won, boolean escaped, boolean verified, boolean forcedUnsatisfied) {
        return won && !escaped && verified && !forcedUnsatisfied;
    }

}
