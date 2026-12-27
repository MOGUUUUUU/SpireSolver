package sts1solver.search;

import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.monsters.EnemyMoveInfo;
import com.megacrit.cardcrawl.monsters.exordium.*;
import com.megacrit.cardcrawl.random.Random;
import sts1solver.fast.PhasePlanner;
import sts1solver.mirror.World;
import sts1solver.reflect.Reflect;

import java.lang.reflect.Field;
import static sts1solver.fast.PhasePlanner.*;

/**
 * Only used inside an installed disposable forecast world. Never call from
 * replay or from a live room. Ask the game's own rollMove for every new
 * history. Regular hand variations do not need to roll the enemy AI again.
 */
final class NativeIntents implements PhasePlanner.Forecast {
    private static final Field MOVE=Reflect.find(AbstractMonster.class,"move");
    private static final class Schedule extends Wave {
        final int[] history=new int[4];
        long a,b;
        int step;
    }
    private Schedule firstSplit;
    private final Schedule[] cycle=new Schedule[3];
    private final AbstractMonster[] templates=new AbstractMonster[6];
    private final Random rng;
    int rolls;

    NativeIntents() {
        if(!World.anyInstalled() || MOVE==null) throw new IllegalStateException("no forecast world");
        rng=AbstractDungeon.aiRng;
    }
    void observe(int r,AbstractMonster enemy,int damage,int status) {
        Schedule s=new Schedule();
        s.n=1; s.step=r; s.kind[0]=BOSS; s.hit[0]=damage;
        s.status[0]=status; s.move[0]=enemy.nextMove;
        s.a=rng.random.getState(0); s.b=rng.random.getState(1);
        cycle[r]=s;
    }
    void setAdded(int r,int added) {
        // The boss advances its own three moves without asking the AI RNG.
        // Verify this on every sampled turn before reusing its cycle or
        // sharing the first post-split attack schedule across split timings.
        Schedule first=cycle[0];
        if(rng.random.getState(0)!=first.a || rng.random.getState(1)!=first.b)
            throw new IllegalStateException("Unexpected boss AI stream change");
        cycle[r].status[0]=added;
    }
    Wave start() { return cycle[0]; }

    private AbstractMonster template(int kind) {
        if(templates[kind]==null) {
            switch(kind) {
                case SPIKE: templates[kind]=new SpikeSlime_L(0,0,40,40); break;
                case ACID: templates[kind]=new AcidSlime_L(0,0,40,40); break;
                case SMALL_SPIKE: templates[kind]=new SpikeSlime_M(0,0,20,20); break;
                case SMALL_ACID: templates[kind]=new AcidSlime_M(0,0,20,20); break;
                default: throw new IllegalStateException("unsupported spawn");
            }
        }
        return templates[kind];
    }
    private void roll(Schedule s,int kind,int history) {
        AbstractMonster m=template(kind);
        m.moveHistory.clear();
        // The selected vanilla types inspect at most their last two moves.
        if((history>>>8)!=0) m.moveHistory.add((byte)((history>>>8)-1));
        if((history&255)!=0) m.moveHistory.add((byte)((history&255)-1));
        m.rollMove();
        rolls++;
        EnemyMoveInfo info=(EnemyMoveInfo)Reflect.get(MOVE,m);
        int i=s.n++;
        s.kind[i]=kind; s.move[i]=info.nextMove;
        s.history[i]=((history&255)<<8)+(info.nextMove+1);
        if(info.intent==AbstractMonster.Intent.DEBUFF) {
            switch(kind) {
                case SPIKE:
                    // The large Spike's takeTurn stacks one extra Frail from A17.
                    s.frail[i]=SpikeSlime_L.FRAIL_TURNS+(AbstractDungeon.ascensionLevel>=17?1:0);
                    break;
                case ACID: s.weak[i]=AcidSlime_L.WEAK_TURNS; break;
                case SMALL_SPIKE: s.frail[i]=SpikeSlime_M.FRAIL_TURNS; break;
                case SMALL_ACID: s.weak[i]=AcidSlime_M.WEAK_TURNS; break;
                default: throw new IllegalStateException("unknown debuff");
            }
        } else if(info.intent==AbstractMonster.Intent.ATTACK || info.intent==AbstractMonster.Intent.ATTACK_DEBUFF) {
            s.hit[i]=info.baseDamage;
            if(info.intent==AbstractMonster.Intent.ATTACK_DEBUFF) {
                switch(kind) {
                    case SPIKE: s.status[i]=SpikeSlime_L.WOUND_COUNT; break;
                    case ACID: s.status[i]=AcidSlime_L.WOUND_COUNT; break;
                    case SMALL_SPIKE: s.status[i]=SpikeSlime_M.WOUND_COUNT; break;
                    case SMALL_ACID: s.status[i]=AcidSlime_M.WOUND_COUNT; break;
                    default: throw new IllegalStateException("unknown status card");
                }
            }
        } else throw new IllegalStateException("unsupported intent "+info.intent);
    }

    @Override public Wave after(Wave wave,int changes) {
        Schedule prev=(Schedule)wave;
        if(prev.boss() && changes==0) return cycle[(prev.step+1)%cycle.length];
        if(prev.boss() && changes==SPLIT && firstSplit!=null) return firstSplit;
        Schedule out=new Schedule();
        rng.random.setState(prev.a,prev.b);
        for(int i=0;i<prev.n;i++) {
            int kind=prev.kind[i];
            switch(changes>>>(2*i)&3) {
                case KILL: break;
                case SPLIT:
                    if(kind==BOSS) { roll(out,SPIKE,0); roll(out,ACID,0); }
                    else {
                        int spawned=kind==SPIKE?SMALL_SPIKE:SMALL_ACID;
                        roll(out,spawned,0); roll(out,spawned,0);
                        // Spike L queues one more RollMoveAction after the two
                        // spawns. Its result is discarded but the AI stream advances.
                        if(kind==SPIKE) {
                            AbstractMonster parent=template(SPIKE);
                            parent.moveHistory.clear();
                            parent.moveHistory.add((byte)3);
                            parent.moveHistory.add((byte)3);
                            parent.rollMove();
                            rolls++;
                        }
                    }
                    break;
                default: roll(out,kind,prev.history[i]); break;
            }
        }
        out.a=rng.random.getState(0); out.b=rng.random.getState(1);
        if(prev.boss() && changes==SPLIT) firstSplit=out;
        return out;
    }
}
