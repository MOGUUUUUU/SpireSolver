package sts1solver.search;

import com.megacrit.cardcrawl.cards.DamageInfo;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import sts1solver.drive.Driver;
import sts1solver.fast.TurnPlanner;
import sts1solver.fast.TurnPlanner.Frame;
import sts1solver.mirror.World;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.IntFunction;

/**
 * An isolated enemy turn for each distinct survival / wake history. Numerical
 * siblings share this history only when enemy AI sees the same events. The
 * forks are disposable and are never replay roots. Only enabled for louses
 * and for the vanilla sleeping Lagavulin with no other enemies.
 */
final class ReactiveFrames implements TurnPlanner.BranchForecast {
    private final IdentityHashMap<Frame,World> worlds=new IdentityHashMap<>();
    private final IntFunction<Frame> observe;
    long nanos;
    boolean invalid;

    ReactiveFrames(Frame first,World snapshot,IntFunction<Frame> observe) {
        this.observe=observe;
        worlds.put(first,snapshot);
    }

    @Override public Frame after(Frame previous,int round,int survivors,boolean wake) {
        if(invalid || worlds.size()>=96) return null;
        if(World.anyInstalled()) throw new IllegalStateException("nested forecast");
        long start=System.nanoTime();
        World child=worlds.get(previous).fork();
        try {
            child.install();
            try {
                List<AbstractMonster> enemies=AbstractDungeon.getMonsters().monsters;
                boolean changed=false;
                for(int i=0;i<enemies.size();i++) {
                    AbstractMonster m=enemies.get(i);
                    boolean alive=(survivors&(1<<i))!=0;
                    if(m.isDeadOrEscaped()) {
                        if(alive) throw new IllegalStateException("invalid survivor mask");
                        continue;
                    }
                    if(!alive || wake) {
                        // Trigger the actual game callbacks. Use one point of
                        // unblocked damage to ask for the wake transition.
                        int amount=m.currentBlock+(alive?1:m.currentHealth);
                        m.damage(new DamageInfo(AbstractDungeon.player,amount,DamageInfo.DamageType.NORMAL));
                        if(wake) previous.wakeMove=m.nextMove;
                        changed=true;
                    }
                }
                if(changed) Driver.drain(4000,800);
                Legal.applyOrRefuse(Action.endTurn());
                child.trimPresentation();
                child.readBack();
                Frame result=observe.apply(round);
                if(result==null) invalid=true;
                else worlds.put(result,child);
                return result;
            } finally { child.uninstall(); }
        } finally { nanos+=System.nanoTime()-start; }
    }
}
