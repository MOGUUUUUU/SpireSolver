package sts1solver.search;

import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.powers.AbstractPower;
import java.util.List;
import java.util.Map;
import sts1solver.fast.vanilla.EnemyCatalog;
import sts1solver.fast.vanilla.State;
import sts1solver.fast.vanilla.Unit;
import sts1solver.reflect.Reflect;

import static sts1solver.fast.vanilla.EnemyCatalog.*;

/** Read the current monster once. No native turn, draw, intent roll or
 * reference to a game object is retained by a branch. */
public final class VanillaEnemySnapshot {
    private VanillaEnemySnapshot() {}
    private static final String[][] FIELDS=new String[COUNT+1][];
    static {
        FIELDS[ACID_SLIME_L]="splitTriggered".split(" ");
        FIELDS[CULTIST]="firstMove ritualAmount".split(" ");
        FIELDS[FUNGI_BEAST]="strAmt".split(" ");
        FIELDS[GREMLIN_NOB]="usedBellow canVuln".split(" ");
        FIELDS[GREMLIN_TSUNDERE]="blockAmt".split(" ");
        FIELDS[GREMLIN_WIZARD]="currentCharge".split(" ");
        FIELDS[HEXAGHOST]="strengthenBlockAmt strAmount searBurnCount fireTackleCount infernoHits activated burnUpgraded orbActiveCount".split(" ");
        FIELDS[JAW_WORM]="bellowBlock thrashBlock bellowStr firstMove".split(" ");
        FIELDS[LAGAVULIN]="debuff isOut isOutTriggered idleCount debuffTurnCount".split(" ");
        FIELDS[LOOTER]="escapeDef goldAmt slashCount".split(" ");
        FIELDS[SENTRY]="dazedAmt firstMove".split(" ");
        FIELDS[SLAVER_BLUE]="weakAmt".split(" ");
        FIELDS[SLAVER_RED]="VULN_AMT usedEntangle firstTurn".split(" ");
        FIELDS[SLIME_BOSS]="firstTurn".split(" ");
        FIELDS[SPIKE_SLIME_L]="splitTriggered".split(" ");
        FIELDS[THE_GUARDIAN]="dmgThreshold dmgThresholdIncrease dmgTaken whirlwindDamage twinSlamDamage whirlwindCount DEFENSIVE_BLOCK blockAmount thornsDamage VENT_DEBUFF isOpen closeUpTriggered".split(" ");
        FIELDS[BANDIT_BEAR]="con_reduction".split(" ");
        FIELDS[BANDIT_LEADER]="weakAmount".split(" ");
        FIELDS[BOOK_OF_STABBING]="stabCount".split(" ");
        FIELDS[BRONZE_AUTOMATON]="strAmt blockAmt numTurns firstTurn".split(" ");
        FIELDS[BRONZE_ORB]="usedStasis".split(" ");
        FIELDS[BYRD]="peckCount flightAmt firstMove isFlying".split(" ");
        FIELDS[CENTURION]="furyHits blockAmount".split(" ");
        FIELDS[CHAMP]="blockAmt strAmt forgeAmt numTurns forgeTimes forgeThreshold thresholdReached firstTurn".split(" ");
        FIELDS[CHOSEN]="firstTurn usedHex".split(" ");
        FIELDS[GREMLIN_LEADER]="strAmt blockAmt".split(" ");
        FIELDS[HEALER]="strAmt healAmt".split(" ");
        FIELDS[MUGGER]="goldAmt escapeDef slashCount".split(" ");
        FIELDS[SHELLED_PARASITE]="firstMove".split(" ");
        FIELDS[SNECKO]="firstTurn".split(" ");
        FIELDS[SPHERIC_GUARDIAN]="firstMove secondMove".split(" ");
        FIELDS[TASKMASTER]="woundCount".split(" ");
        FIELDS[THE_COLLECTOR]="strAmt blockAmt megaDebuffAmt turnsTaken ultUsed initialSpawn spawnX".split(" ");
        FIELDS[AWAKENED_ONE]="form1 firstTurn".split(" ");
        FIELDS[DARKLING]="firstMove".split(" ");
        FIELDS[DECA]="isAttacking".split(" ");
        FIELDS[DONU]="isAttacking".split(" ");
        FIELDS[EXPLODER]="turnCount".split(" ");
        FIELDS[GIANT_HEAD]="startingDeathDmg count".split(" ");
        FIELDS[MAW]="roared turnCount strUp terrifyDur".split(" ");
        FIELDS[NEMESIS]="scytheCooldown firstMove".split(" ");
        FIELDS[REPTOMANCER]="daggersPerSpawn firstMove".split(" ");
        FIELDS[REPULSOR]="dazeAmt".split(" ");
        FIELDS[SNAKE_DAGGER]="firstMove".split(" ");
        FIELDS[SPIKER]="thornsCount".split(" ");
        FIELDS[SPIRE_GROWTH]="constrictDmg".split(" ");
        FIELDS[TIME_EATER]="usedHaste firstTurn".split(" ");
        FIELDS[TRANSIENT]="count startingDeathDmg".split(" ");
        FIELDS[WRITHING_MASS]="firstMove usedMegaDebuff normalDebuffAmt".split(" ");
        FIELDS[CORRUPT_HEART]="bloodHitCount isFirstMove moveCount buffCount".split(" ");
        FIELDS[SPIRE_SHIELD]="moveCount".split(" ");
        FIELDS[SPIRE_SPEAR]="moveCount skewerCount".split(" ");
    }

    private static int scalar(Object owner,String field) {
        Object value=Reflect.get(owner.getClass(),field,owner);
        if(value instanceof Boolean) return (Boolean)value?1:0;
        if(value instanceof Float) return Math.round((Float)value);
        if(value instanceof Number) return ((Number)value).intValue();
        throw new IllegalArgumentException(owner.getClass().getSimpleName()+"."+field);
    }

    private static void ownerSlot(Unit u,AbstractMonster m) {
        List<AbstractMonster> room=AbstractDungeon.getMonsters().monsters;
        for(AbstractMonster other:room) {
            int kind=EnemyCatalog.kind(other.getClass().getName());
            String key=kind==GREMLIN_LEADER?"gremlins":kind==REPTOMANCER?"daggers":null;
            if(key!=null) {
                AbstractMonster[] slots=(AbstractMonster[])Reflect.get(other.getClass(),key,other);
                if(slots!=null) for(int i=0;i<slots.length;i++)
                    if(slots[i]==m) u.vars.put("spawnSlot",i+1);
            } else if(kind==THE_COLLECTOR) {
                Object slots=Reflect.get(other.getClass(),"enemySlots",other);
                if(slots instanceof Map) for(Map.Entry<?,?> slot:((Map<?,?>)slots).entrySet())
                    if(slot.getValue()==m) u.vars.put("spawnSlot",(Integer)slot.getKey());
            }
        }
    }

    public static void capture(VanillaSnapshot reader,State s,Unit u,AbstractMonster m) {
        int k=EnemyCatalog.kind(m.getClass().getName());
        if(k==UNKNOWN) throw new IllegalArgumentException("Unknown enemy "+m.getClass().getName());
        // Once the last Darkling falls the earlier bodies keep halfDead
        // but die() sets isDead as well. These bodies cannot regrow.
        if(k==DARKLING && (m.isDead || m.isDying) && m.halfDead) u.dead=true;
        // A newly spawned enemy can still display -1 when DeathScreen
        // freezes the frame. There is no next decision in such a snapshot.
        // forSearch() rejects dead players before this diagnostic import.
        boolean frozenSpawn=s.player.hp<=0 && m.nextMove==-1;
        if(!frozenSpawn && !u.dead && !u.escaped && !knownMove(k,m.nextMove))
            throw new IllegalArgumentException("Unknown move "+m.getClass().getName()+" "+m.nextMove);
        u.enemy=new int[Math.max(5,m.damage.size()+1)];
        u.enemy[0]=k;
        for(int i=0;i<m.damage.size();i++) u.enemy[i+1]=m.damage.get(i).base;
        if(FIELDS[k]!=null) for(String field:FIELDS[k]) u.vars.put(field,scalar(m,field));
        if(k==LOOTER || k==MUGGER) u.vars.put("stolenGold",scalar(m,"stolenGold"));
        if(m.escapeNext) u.vars.put("escapeNext",1);
        if(m.cannotEscape) u.vars.put("cannotEscape",1);
        // Only relative horizontal positions affect combat. SpawnMonsterAction
        // inserts *before* another creature at the same x, including a corpse.
        // Large slimes use the original unscaled constructor argument for
        // both children, independently of their displayed x coordinate.
        u.vars.put("enemyX",k==ACID_SLIME_L || k==SPIKE_SLIME_L?scalar(m,"saveX"):
                Math.round((m.drawX-Settings.WIDTH*0.75f)/Settings.xScale));
        if(AbstractDungeon.player.hasPower("Surrounded")) {
            s.vars.put("facingLeft",AbstractDungeon.player.flipHorizontal?1:0);
            if(m.drawX<AbstractDungeon.player.drawX) u.vars.put("left",1);
        }
        ownerSlot(u,m);
        for(AbstractPower power:m.powers) {
            if("Invincible".equals(power.ID)) u.vars.put("Invincible.max",scalar(power,"maxAmt"));
            if("Flight".equals(power.ID)) u.vars.put("Flight.max",scalar(power,"storedAmount"));
            if("Malleable".equals(power.ID)) u.vars.put("Malleable.base",scalar(power,"basePower"));
            if("Stasis".equals(power.ID)) {
                Object card=Reflect.get(power.getClass(),"card",power);
                if(!(card instanceof AbstractCard)) throw new IllegalArgumentException("Missing Stasis card");
                // A card removed from discard can still be referenced by
                // the played-card history. Keep that exact serial.
                u.vars.put("stasis",reader.add((AbstractCard)card));
            }
        }
    }
}
