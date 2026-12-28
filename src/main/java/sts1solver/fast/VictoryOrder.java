package sts1solver.fast;

/** Compare legal wins from one root. Gold never changes the reported HP loss. */
public enum VictoryOrder {
    HP_FIRST, GOLD_FIRST;

    public int compare(int loss, int price, int used, int gold, int turn,
                       int otherLoss, int otherPrice, int otherUsed, int otherGold, int otherTurn) {
        return compare(loss,price,used,gold,turn,0,otherLoss,otherPrice,otherUsed,otherGold,otherTurn,0);
    }

    /** Credit only breaks a cost tie after SMART's strict bottle threshold. */
    public int compare(int loss,int price,int used,int gold,int turn,int growth,
                       int otherLoss,int otherPrice,int otherUsed,int otherGold,int otherTurn,int otherGrowth) {
        if (this == GOLD_FIRST && gold != otherGold) return Integer.compare(otherGold, gold);
        int cost = Long.compare((long) loss + price - growth, (long) otherLoss + otherPrice - otherGrowth);
        if (cost != 0) return cost;
        if (used != otherUsed) return Integer.compare(used, otherUsed);
        if (growth != otherGrowth) return Integer.compare(otherGrowth, growth);
        if (loss != otherLoss) return Integer.compare(loss, otherLoss);
        if (gold != otherGold) return Integer.compare(otherGold, gold);
        return Integer.compare(turn, otherTurn);
    }
}
