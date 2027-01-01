package sts1solver.search;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import sts1solver.search.Solver.Result;
import sts1solver.search.Solver.Step;

/** Numeric victories for one live root. Keep routes, never a second search tree. */
public final class PotionWins {
    private final LinkedHashMap<List<String>,Result> wins=new LinkedHashMap<>();

    public void clear() { wins.clear(); }

    public void remember(Result win) {
        if(win==null || win.engineSearch || !win.completeVictory || !win.planVerified ||
                win.forcedUnsatisfied || !win.plan.get(win.plan.size()-1).endsInVictory()) return;
        List<String> drinks=new ArrayList<>();
        for(Step step:win.plan) {
            Action a=step.action;
            if(a.isPotion()) drinks.add(a.potionSlot+":"+a.cardId);
        }
        Collections.sort(drinks);
        // Equal sets of drinks have the same active cost under every policy.
        Result old=wins.get(drinks);
        if(old==win || old!=null && !better(win,reprice(old))) return;
        wins.put(drinks,win);
        if(wins.size()>32) wins.remove(wins.keySet().iterator().next());
        sts1solver.util.Log.info("potion comparison: verified drinks="+drinks+" hp="+win.endHp()
                +" postHeal="+win.postHeal+" price="+win.potionHpSpent+" growth="+win.growthHp);
    }

    // A replay records the total passive price, not the slot of each fairy.
    public void forgetFairyUses() {
        wins.values().removeIf(win -> {
            for(Step step:win.plan) if(step.fairyUsed>0) return true;
            return false;
        });
    }

    public Result best() {
        return best(PotionPolicy.mustUse());
    }

    Result best(Set<String> required) {
        Result best=null;
        for(Result win:wins.values()) {
            List<Action> path=new ArrayList<>();
            boolean allowed=true;
            for(Step step:win.plan) {
                Action a=step.action;
                if(!a.isPotion()) continue;
                if(a.cardId==null || a.cardId.isEmpty() || !PotionPolicy.allowsUse(a.potionSlot,a.cardId)) {
                    allowed=false;
                    break;
                }
                path.add(a);
            }
            if(!allowed || !PotionPolicy.satisfied(required,path)) continue;
            Result candidate=reprice(win);
            if(best==null || better(candidate,best)) best=candidate;
        }
        return best;
    }

    private static boolean better(Result a,Result b) {
        return a.order.compare(Solver.netValueOf(a),a.potionHpSpent,a.potionsUsed,a.goldDelta,0,a.growthHp,a.curses,
                Solver.netValueOf(b),b.potionHpSpent,b.potionsUsed,b.goldDelta,0,b.growthHp,b.curses)<0;
    }

    // The constructor prices the verified actions using the current directives.
    // Never mutate the old policy's cache entry or copy its optimality claims.
    private static Result reprice(Result r) {
        Result copy=new Result(r.plan,true,r.hpLoss,r.predictedTurns,0,0,0L,r.reason,0,0,
                r.promptCards,false,0,0,0,0,r.deathSaves,r.deepestRoute);
        copy.startHp=r.startHp;
        copy.netHpValue=r.netHpValue;
        copy.netHpLoss=r.netHpLoss;
        copy.postHeal=r.postHeal;
        copy.order=r.order;
        copy.goldDelta=r.goldDelta;
        copy.growthHp=r.growthHp;
        copy.curses=r.curses;
        copy.gains=r.gains;
        copy.loot=r.loot;
        copy.verifiedMoves=r.verifiedMoves;
        copy.verifiedRoute=r.verifiedRoute;
        copy.lineFinished=true;
        copy.planRequested=r.plan.size();
        copy.compareBeltWins=true;
        return copy;
    }
}
