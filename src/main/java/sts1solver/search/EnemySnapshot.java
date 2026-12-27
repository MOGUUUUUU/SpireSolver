package sts1solver.search;

import com.badlogic.gdx.math.RandomXS128;
import com.megacrit.cardcrawl.core.AbstractCreature;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.monsters.city.BanditBear;
import com.megacrit.cardcrawl.monsters.city.BanditLeader;
import com.megacrit.cardcrawl.monsters.city.TorchHead;
import com.megacrit.cardcrawl.monsters.exordium.*;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.random.Random;
import sts1solver.fast.CombatRng;
import sts1solver.fast.EnemyBranches;
import sts1solver.fast.EnemyTurns;
import sts1solver.fast.EnemyTurns.Actor;
import sts1solver.fast.EnemyTurns.Kind;
import sts1solver.fast.TurnPlanner.Frame;
import sts1solver.fast.TurnPlanner.Input;
import sts1solver.mirror.World;
import sts1solver.reflect.Reflect;

import java.util.List;

/** Read once in the installed, settled root after NativeTactics has checked
 * powers, relics, cards and mods. No reference to that world escapes. */
final class EnemySnapshot {
    private EnemySnapshot() {}

    private static Kind kind(AbstractMonster m) {
        Class<?> type=m.getClass();
        if(type==JawWorm.class) return Kind.JAW_WORM;
        if(type==Cultist.class) return Kind.CULTIST;
        if(type==SlaverBlue.class) return Kind.BLUE_SLAVER;
        if(type==Sentry.class) return Kind.SENTRY;
        if(type==FungiBeast.class) return Kind.FUNGI;
        if(type==GremlinNob.class && Boolean.TRUE.equals(Reflect.get(type,"canVuln",m))) return Kind.NOB;
        if(type==Lagavulin.class && !m.hasPower("Metallicize") &&
                Boolean.TRUE.equals(Reflect.get(type,"isOut",m))) return Kind.LAGAVULIN;
        if(type==AcidSlime_S.class) return Kind.ACID_S;
        if(type==SpikeSlime_S.class) return Kind.SPIKE_S;
        if(type==AcidSlime_M.class) return Kind.ACID_M;
        if(type==SpikeSlime_M.class) return Kind.SPIKE_M;
        if(type==GremlinFat.class) return Kind.FAT;
        if(type==GremlinThief.class) return Kind.THIEF;
        if(type==GremlinWizard.class) return Kind.WIZARD;
        if(type==GremlinTsundere.class) return Kind.SHIELD;
        if(type==BanditBear.class) return Kind.BEAR;
        if(type==BanditLeader.class) return Kind.ROMEO;
        if(type==TorchHead.class) return Kind.TORCH;
        if(type==LouseNormal.class) return Kind.RED_LOUSE;
        if(type==LouseDefensive.class) return Kind.GREEN_LOUSE;
        return null;
    }

    /** Only ordinary, non-reviving members of a supported group can be
     * skipped. Escape, half-death, summoning and splitting need other rules. */
    static boolean eliminated(AbstractMonster m) {
        if(m.currentHealth>0 || !m.isDeadOrEscaped() || m.halfDead || m.isEscaping ||
                m.escaped || m.escapeNext) return false;
        Kind k=kind(m);
        return k==Kind.SENTRY || k==Kind.CULTIST || k!=null && k.mixedGroup();
    }

    static boolean ticking(AbstractCreature target) {
        for(AbstractPower p:target.powers) {
            switch(p.ID) {
                case "Frail": case "Vulnerable": case "Weakened":
                    if(!Boolean.FALSE.equals(Reflect.get(p.getClass(),"justApplied",p))) return false;
                    break;
                case "Ritual":
                    if(!Boolean.FALSE.equals(Reflect.get(p.getClass(),"skipFirst",p))) return false;
                    break;
                case "Curl Up":
                    if(!Boolean.FALSE.equals(Reflect.get(p.getClass(),"triggered",p))) return false;
                    break;
                default: break;
            }
        }
        return true;
    }
    private static int amount(AbstractMonster m,String id) {
        AbstractPower power=m.getPower(id);
        return power==null?0:power.amount;
    }

    static CombatRng snapshot(Random rng) {
        if(rng==null || rng.getClass()!=Random.class || rng.random==null ||
                rng.random.getClass()!=RandomXS128.class) return null;
        return new CombatRng(rng.random.getState(0),rng.random.getState(1),rng.counter);
    }

    static boolean ready(AbstractMonster m,int move) {
        return !m.escapeNext && !m.isDeadOrEscaped() && ticking(m) &&
                m.damage!=null && !m.damage.isEmpty() && m.damage.size()<=2 &&
                m.moveHistory!=null && !m.moveHistory.isEmpty() &&
                m.moveHistory.get(m.moveHistory.size()-1)==m.nextMove && m.nextMove==move;
    }

    private static Actor[] actors(Input in,Frame first,List<AbstractMonster> enemies) {
        if(enemies.size()!=in.enemies || in.enemies<1 || in.enemies>3) return null;
        Actor[] actors=new Actor[in.enemies];
        for(int i=0;i<actors.length;i++) {
            AbstractMonster m=enemies.get(i);
            Kind kind=kind(m);
            if(kind==null || !ready(m,first.moves[i])) return null;
            if((kind==Kind.SENTRY || kind==Kind.ACID_M || kind==Kind.SPIKE_M) && in.statusToken==0) return null;
            if(kind==Kind.FUNGI && in.enemies>1 && amount(m,"Spore Cloud")!=2) return null;
            // setMove appends the current intent, not just executed actions.
            int last=m.moveHistory.size()-1;
            int previous=last>0?m.moveHistory.get(last-1):0;
            int counter=0;
            if(kind==Kind.LAGAVULIN) {
                Object count=Reflect.get(Lagavulin.class,"debuffTurnCount",m);
                if(!(count instanceof Integer)) return null;
                counter=(Integer)count;
                if(counter<0 || counter>2) return null;
            } else if(kind==Kind.WIZARD) {
                Object charge=Reflect.get(GremlinWizard.class,"currentCharge",m);
                if(!(charge instanceof Integer)) return null;
                counter=(Integer)charge;
            }
            actors[i]=new Actor(kind,previous,m.damage.get(0).base,
                    m.damage.size()>1?m.damage.get(1).base:0,
                    amount(m,"Strength"),amount(m,"Ritual"),counter);
        }
        return actors;
    }

    static EnemyTurns capture(Input in,Frame first,List<AbstractMonster> enemies) {
        if(!World.anyInstalled() || first==null || in.branching || !ticking(AbstractDungeon.player)) return null;
        Actor[] actors=actors(in,first,enemies);
        return EnemyTurns.create(first,AbstractDungeon.ascensionLevel,snapshot(AbstractDungeon.aiRng),actors);
    }

    static EnemyBranches captureBranches(Input in,Frame first,List<AbstractMonster> enemies) {
        if(!World.anyInstalled() || first==null || !in.branching || !ticking(AbstractDungeon.player)) return null;
        int ascension=AbstractDungeon.ascensionLevel;
        CombatRng ai=snapshot(AbstractDungeon.aiRng);
        if(!first.sleeping) return EnemyBranches.group(first,ascension,ai,actors(in,first,enemies));
        if(enemies.size()!=1 || in.enemies!=1) return null;
        AbstractMonster m=enemies.get(0);
        Class<?> type=m.getClass();
        if(type!=Lagavulin.class || !ready(m,first.moves[0]) || m.hasPower("Ritual") ||
                m.intent!=AbstractMonster.Intent.SLEEP || amount(m,"Metallicize")!=8 ||
                !Boolean.FALSE.equals(Reflect.get(type,"isOut",m)) ||
                !Boolean.FALSE.equals(Reflect.get(type,"isOutTriggered",m))) return null;
        Object idle=Reflect.get(type,"idleCount",m);
        if(!(idle instanceof Integer)) return null;
        int hit=m.damage.get(0).base+amount(m,"Strength");
        return EnemyBranches.sleeping(first,ascension,ai,hit,(Integer)idle);
    }
}
