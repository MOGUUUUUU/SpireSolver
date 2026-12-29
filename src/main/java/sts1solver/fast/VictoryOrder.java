package sts1solver.fast;

/** Compare legal wins from one root. Gold never changes the reported HP loss. */
public enum VictoryOrder {
    HP_FIRST, GOLD_FIRST;

    /** Extra work on a completed win must also improve the first two
     * fixed-guard criteria. Keep price in the regular objective only. */
    public boolean improvesWin(int loss, int price, int used, int gold,
                               int oldLoss, int oldPrice, int oldUsed, int oldGold) {
        if (loss > oldLoss || loss == oldLoss && used >= oldUsed) return false;
        return compare(loss, price, used, gold, 0, oldLoss, oldPrice, oldUsed, oldGold, 0) < 0;
    }

    public int compare(int loss, int price, int used, int gold, int turn,
                       int otherLoss, int otherPrice, int otherUsed, int otherGold, int otherTurn) {
        return compare(loss,price,used,gold,turn,0,otherLoss,otherPrice,otherUsed,otherGold,otherTurn,0);
    }

    /** Credit only breaks a cost tie after SMART's strict bottle threshold. */
    public int compare(int loss,int price,int used,int gold,int turn,int growth,
                       int otherLoss,int otherPrice,int otherUsed,int otherGold,int otherTurn,int otherGrowth) {
        return compare(loss,price,used,gold,turn,growth,0,
                otherLoss,otherPrice,otherUsed,otherGold,otherTurn,otherGrowth,0);
    }

    /** Negative encounter budgets are included in growth. Even at zero
     * budget avoid a permanent curse when the adjusted costs tie. */
    public int compare(int loss,int price,int used,int gold,int turn,int growth,int curses,
                       int otherLoss,int otherPrice,int otherUsed,int otherGold,int otherTurn,int otherGrowth,int otherCurses) {
        if (this == GOLD_FIRST && gold != otherGold) return Integer.compare(otherGold, gold);
        int cost = Long.compare((long) loss + price - growth, (long) otherLoss + otherPrice - otherGrowth);
        if (cost != 0) return cost;
        if (used != otherUsed) return Integer.compare(used, otherUsed);
        if (curses != otherCurses) return Integer.compare(curses, otherCurses);
        if (growth != otherGrowth) return Integer.compare(otherGrowth, growth);
        if (loss != otherLoss) return Integer.compare(loss, otherLoss);
        // Turns are replay metadata. Equal rewards keep the first verified line.
        return Integer.compare(otherGold, gold);
    }
}
