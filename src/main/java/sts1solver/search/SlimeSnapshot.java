package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.monsters.exordium.*;
import com.megacrit.cardcrawl.powers.AbstractPower;
import sts1solver.fast.CombatRng;
import sts1solver.fast.SlimeTurns;
import sts1solver.fast.TurnPlanner.Input;

import java.util.List;

import static sts1solver.fast.PhasePlanner.*;

/** Re-enter a partially resolved split encounter without resampling the
 * visible moves. A live large slime needs room for two children. The native
 * room may also retain its dead ancestors between player decisions. */
final class SlimeSnapshot {
    final SlimeTurns turns;
    final int maxHp;
    private SlimeSnapshot(SlimeTurns turns,int maxHp) {
        this.turns=turns; this.maxHp=maxHp;
    }

    static boolean required(List<AbstractMonster> room) {
        if(room.size()>3) return true;
        for(AbstractMonster m:room) {
            Class<?> c=m.getClass();
            if(c==SpikeSlime_L.class || c==AcidSlime_L.class ||
                    c==SlimeBoss.class && (m.nextMove==3 || m.isDeadOrEscaped())) return true;
        }
        return false;
    }

    static SlimeSnapshot capture(Input in,List<AbstractMonster> room) {
        AbstractPlayer player=AbstractDungeon.player;
        if(room.size()>7 || !EnemySnapshot.ticking(player)) return null;
        CombatRng ai=EnemySnapshot.snapshot(AbstractDungeon.aiRng);
        if(ai==null) return null;
        Wave visible=new Wave();
        int[] previous=new int[4];
        int max=0;
        for(AbstractMonster m:room) {
            Class<?> c=m.getClass();
            int kind=c==SlimeBoss.class?BOSS:c==SpikeSlime_L.class?SPIKE:c==AcidSlime_L.class?ACID:
                    c==SpikeSlime_M.class?SMALL_SPIKE:c==AcidSlime_M.class?SMALL_ACID:0;
            if(kind==0 || m.halfDead || m.isEscaping || m.escaped || m.escapeNext) return null;
            if(m.isDeadOrEscaped()) {
                if(m.currentHealth>0) return null;
                continue;
            }
            if(visible.n==4 || !EnemySnapshot.ready(m,m.nextMove) || m.intent==null ||
                    m.currentBlock!=0 || m.currentHealth<=0 || m.currentHealth>m.maxHealth || m.maxHealth>255)
                return null;
            boolean large=kind<=ACID;
            if(large!=m.hasPower("Split") || (large && 2*m.currentHealth<=m.maxHealth)!=(m.nextMove==3))
                return null;
            int i=visible.n++,shift=i*8;
            for(AbstractPower p:m.powers) {
                if("Split".equals(p.ID)) continue;
                if(p.amount<0 || p.amount>64) return null;
                if("Vulnerable".equals(p.ID)) in.vulnerable|=p.amount<<shift;
                else if("Weakened".equals(p.ID)) in.weak|=p.amount<<shift;
                else return null;
            }
            max|=m.maxHealth<<shift;
            in.enemyHp|=m.currentHealth<<shift;
            visible.kind[i]=kind;
            visible.move[i]=m.nextMove;
            if(m.intent.name().startsWith("ATTACK")) visible.hit[i]=m.getIntentBaseDmg();
            else if(m.intent!=(m.nextMove==3?AbstractMonster.Intent.UNKNOWN:AbstractMonster.Intent.DEBUFF))
                return null;
            int n=m.moveHistory.size();
            if(n>=2) previous[i]=m.moveHistory.get(n-2);
        }
        in.enemies=visible.n;
        if(in.enemies==0) return null;
        SlimeTurns turns;
        try { turns=new SlimeTurns(AbstractDungeon.ascensionLevel,ai,visible,previous); }
        catch(IllegalArgumentException unsupported) { return null; }
        for(int i=0;i<visible.n;i++) if(visible.hit[i]!=turns.start().hit[i]) return null;
        return new SlimeSnapshot(turns,max);
    }
}
