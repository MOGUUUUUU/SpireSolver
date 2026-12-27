package sts1solver.search;

import java.util.Random;

public final class VictoryCutTest {
    public static void main(String[] args) {
        Random random=new Random(7313);
        for (int i=0;i<50000;i++) {
            int max=1+random.nextInt(150), start=1+random.nextInt(max);
            int at=1+random.nextInt(start), heal=random.nextInt(9);
            int win=1+random.nextInt(max), t=1+random.nextInt(25), wonAt=1+random.nextInt(25);
            int minLoss=Math.max(start-max,-heal);
            boolean cut=VictoryCut.dominated(start-at,t,minLoss,heal,start-win,wonAt);
            boolean possible=false;
            // Even an unrealistically generous heal at this exact turn
            // must not produce any better line underneath a pruned node.
            for (int gain=0;gain<=heal;gain++) {
                int hp=Math.min(max,at+gain);
                for(int dt=0;dt<=2;dt++) {
                    if (CombatObjective.compare(true,false,start-hp,0,t+dt,
                            true,false,start-win,0,wonAt)<0) possible=true;
                }
            }
            if (possible==cut) throw new AssertionError("Unsound cut "+i);
            if (VictoryCut.dominated(start-at,t,minLoss,-1,start-win,wonAt))
                throw new AssertionError("Unknown healing must disable pruning");
        }
        System.out.println("VictoryCutTest OK: 50000 optimistic HP and turn comparisons");
    }
}
