package sts1solver.search;

import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.powers.CorpseExplosionPower;
import java.util.Arrays;
import java.util.List;
import sts1solver.fast.vanilla.*;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import static sts1solver.fast.vanilla.EnemyCatalog.*;

/** Boundary fixtures: import the chosen HP/power threshold once, then
 * compare real cards and complete rounds, including a fresh import before
 * each action. The native actions never choose a numerical branch. */
final class EnemyMechanics {
    private final World world;
    private final Combat c;
    private final State s;
    private final int kind;
    private int actions;

    private EnemyMechanics(World world,int kind) {
        this.world=world; this.kind=kind;
        this.s=VanillaSnapshot.capture();
        this.c=new Combat(s);
    }

    private static String card(int kind) {
        switch(kind) {
            case ACID_SLIME_L: case SPIKE_SLIME_L: case SLIME_BOSS:
            case FUNGI_BEAST: case DARKLING: case AWAKENED_ONE:
            case TIME_EATER: case REPTOMANCER: case THE_COLLECTOR: return "Strike_R";
            case BYRD: case SHELLED_PARASITE: case WRITHING_MASS: case SPIKER:
            case GREMLIN_WARRIOR: case TRANSIENT: case GIANT_HEAD: return "Pummel";
            case LOUSE_NORMAL: case LOUSE_DEFENSIVE: case SNAKE_PLANT: case LAGAVULIN: return "Twin Strike";
            case GREMLIN_LEADER: return "Cleave";
            case GREMLIN_NOB: case CHOSEN: case CORRUPT_HEART: return "Defend_R";
            case THE_GUARDIAN: case BRONZE_AUTOMATON: case CHAMP: return "Bludgeon";
            default: return null;
        }
    }
    static boolean has(int kind) { return card(kind)!=null; }

    static Synthetic.Spec room(int k,int a) {
        Synthetic.Spec spec=EnemyCheck.spec(k,a);
        spec.deck=new String[10];
        Arrays.fill(spec.deck,card(k));
        if(k==THE_GUARDIAN || k==BRONZE_AUTOMATON) spec.upgradeIndices=new int[]{0,1,2,3,4,5,6,7,8,9};
        if(k==FUNGI_BEAST) spec.monsters=new String[]{binary(FUNGI_BEAST),binary(GREMLIN_FAT)};
        return spec;
    }

    static void run(World world,int k) {
        List<AbstractMonster> group=AbstractDungeon.getMonsters().monsters;
        AbstractMonster m=group.get(EnemyCheck.slot(k));
        switch(k) {
            case ACID_SLIME_L: case SPIKE_SLIME_L: case SLIME_BOSS: m.currentHealth=18; break;
            case AWAKENED_ONE: case DARKLING: case FUNGI_BEAST: m.currentHealth=3; break;
            case GREMLIN_LEADER: for(AbstractMonster u:group) if(u!=m) u.currentHealth=1; break;
            case SHELLED_PARASITE: m.getPower("Plated Armor").amount=1; m.currentBlock=0; break;
            case TIME_EATER:
                m.getPower("Time Warp").amount=11;
                m.currentHealth=m.maxHealth/2;
                break;
            case CHAMP: m.currentHealth=m.maxHealth/2; break;
            case THE_COLLECTOR: case REPTOMANCER: m.currentHealth=3; break;
            default: break;
        }
        if((k==DARKLING || k==AWAKENED_ONE) && (AbstractDungeon.ascensionLevel&1)!=0) {
            // Death powers fire on entering halfDead. The first and second
            // thresholds leave the other Darklings alive, or kill them all.
            if(k==DARKLING) m.maxHealth=AbstractDungeon.ascensionLevel%4==1?40:65;
            m.addPower(new CorpseExplosionPower(m));
        }
        new EnemyMechanics(world,k).trace();
    }

    private void play(int target) {
        for(Action a:Legal.actions()) if(a.isCard() && a.targetIndex==target && card(kind).equals(a.cardId)) {
            EnemyCheck.step="action "+(++actions)+" "+a.cardId;
            EnemyCheck.advance(world,c,a,Move.play(a.handIndex,target));
            return;
        }
        throw new AssertionError("Card not offered "+card(kind)+" target="+target);
    }
    private void end() {
        EnemyCheck.step="action "+(++actions);
        EnemyCheck.advance(world,c,Action.endTurn(),Move.END_TURN);
    }
    private void waitTurns(int n) { while(n-->0 && !s.ended) end(); }
    private void require(boolean condition,String reason) {
        if(!condition) throw new AssertionError(reason);
    }
    private void trace() {
        int slot=EnemyCheck.slot(kind);
        Unit m=s.enemies[slot];
        switch(kind) {
            case SLIME_BOSS:
                play(slot); end();
                require(s.live()==2,"No large wave");
                play(EnemyCheck.slot(SPIKE_SLIME_L));
                play(EnemyCheck.slot(ACID_SLIME_L));
                end();
                require(s.live()==4,"No medium wave");
                waitTurns(5);
                break;
            case ACID_SLIME_L: case SPIKE_SLIME_L:
                play(slot); end();
                require(s.live()==2,"No medium wave");
                waitTurns(4);
                break;
            case GREMLIN_LEADER:
                play(-1); require(s.live()==1,"Minions survived");
                waitTurns(7); require(s.live()>1,"No gremlins summoned");
                break;
            case THE_GUARDIAN:
                play(slot); end();
                require(m.has("Sharp Hide"),"Still in offensive mode");
                play(slot); waitTurns(4);
                break;
            case DARKLING: case AWAKENED_ONE:
                play(slot);
                if(kind==DARKLING && s.ascension%4==3) {
                    require(s.ended,"Darklings did not fall together");
                    break;
                }
                require(m.halfDead,"Not half-dead");
                waitTurns(kind==DARKLING?2:1);
                require(m.alive(),"Not revived");
                waitTurns(6);
                break;
            case CHAMP:
                play(slot); waitTurns(5);
                require(m.vars.get("thresholdReached")==1,"No second phase");
                break;
            case TIME_EATER:
                play(slot);
                require(s.turn>1,"Time Warp failed");
                waitTurns(4);
                require(m.vars.get("usedHaste")==1,"Haste failed");
                break;
            case THE_COLLECTOR: case REPTOMANCER:
                end(); play(EnemyCheck.slot(kind));
                require(s.ended,"Surviving minions");
                break;
            case BRONZE_AUTOMATON:
                end(); end();
                int orb=EnemyCheck.slot(BRONZE_ORB);
                play(orb); end();
                if(s.enemies[orb].alive()) play(orb);
                waitTurns(3);
                break;
            case GREMLIN_NOB: case CHOSEN:
                waitTurns(2); play(-1); waitTurns(2); break;
            case CORRUPT_HEART:
                play(-1); play(-1); waitTurns(14); break;
            case GIANT_HEAD:
                play(slot); play(slot); end(); break;
            default:
                play(slot); waitTurns(3);
        }
    }
}
