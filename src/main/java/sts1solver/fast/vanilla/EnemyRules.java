package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.EnemyCatalog.*;
import static sts1solver.fast.vanilla.EnemyOps.*;

/** Enemy event boundaries. Numeric state only. In particular, any effects
 * queued by a hit belong to that branch and are copied with the unit. */
public final class EnemyRules {
    private EnemyRules() {}

    public static boolean supports(String species) {
        return species!=null && kindSimple(species)!=UNKNOWN;
    }

    /** RollMoveAction consumes a draw even if the next move is deterministic.
     * SetMoveAction bypasses this entry point entirely. */
    public static void roll(Combat c,Unit m) {
        int k=kind(m),r=c.s.ai.random(99);
        if(k<=THE_GUARDIAN) EnemyExordium.choose(c,m,r);
        else if(k<=TORCH_HEAD) EnemyCity.choose(c,m,r);
        else if(k<=WRITHING_MASS) EnemyBeyond.choose(c,m,r);
        else EnemyEnding.choose(c,m);
    }

    public static void act(Combat c,Unit m) {
        flush(c);
        int k=kind(m);
        int plated=c.player().power("Plated Armor");
        boolean reroll;
        if(k<=THE_GUARDIAN) reroll=EnemyExordium.act(c,m);
        else if(k<=TORCH_HEAD) reroll=EnemyCity.act(c,m);
        else if(k<=WRITHING_MASS) reroll=EnemyBeyond.act(c,m);
        else reroll=EnemyEnding.act(c,m);
        if(c.s.ended) {
            // Plated Armor queues its reductions *behind* this entire
            // attack. A last kill from retaliation clears those actions.
            if(plated>0 && c.player().alive()) c.player().set("Plated Armor",plated);
            return;
        }
        if(reroll) roll(c,m);
        // duringTurn() queues these after takeTurn(), including a roll.
        if(m.alive() && m.has("Explosive")) {
            if(m.power("Explosive")==1) {
                // SuicideAction runs ahead of the 30 THORNS DamageAction, so
                // death triggers (Corpse Explosion, Gremlin Horn, Specimen)
                // queue behind the explosion damage and are skipped if lethal.
                c.turnBatch=true;
                try {
                    suicide(c,m);
                    c.hit(m,c.player(),30,Combat.THORNS);
                    c.checkEnd();
                } finally {
                    c.finishTurnBatch();
                }
            } else m.reduce("Explosive",1);
        }
        if(m.alive() && m.has("Fading")) {
            if(m.power("Fading")==1) suicide(c,m);
            else m.reduce("Fading",1);
        }
    }

    static void cleanse(Combat c,Unit m) {
        c.cleanse(m);
        c.remove(m,"Shackled");
    }

    public static void startTurn(Combat c,Unit m) {
        if(m.has("Flight")) m.set("Flight",value(m,"Flight.max"));
    }

    public static void endTurn(Combat c,Unit m) {
        if(m.has("Malleable")) m.set("Malleable",value(m,"Malleable.base"));
        if(m.has("Slow")) m.set("Slow",0);
        if(m.has("Generic Strength Up Power")) str(c,m,m.power("Generic Strength Up Power"));
    }

    public static void endPlayerTurn(Combat c) {
        if(c.player().has("Constricted")) {
            Unit source=null;
            for(Unit u:c.s.enemies) if(kind(u)==SPIRE_GROWTH) { source=u; break; }
            c.hit(source,c.player(),c.player().power("Constricted"),Combat.THORNS);
        }
        flush(c);
    }

    public static float surrounded(Combat c,Unit m,float base) {
        if(c.player().has("Surrounded") && value(m,"left")!=c.s.vars.get("facingLeft")) return base*1.5f;
        return base;
    }

    public static void onPlay(Combat c,Face f,Unit target) {
        if(c.player().has("Surrounded") && !c.auto && target!=null
                && (f.target==Face.ENEMY || f.target==Face.SELF_AND_ENEMY)) {
            int left=value(target,"left");
            c.s.vars.put("facingLeft",left);
            for(Unit m:c.s.enemies) if(m.alive()) {
                if(value(m,"left")!=left) m.set("BackAttack",-1);
                else m.remove("BackAttack");
            }
        }
        for(Unit m:c.s.enemies) if(m.alive() && f.type==Face.SKILL && m.has("Anger"))
            str(c,m,m.power("Anger"));
    }

    // UseCardAction visits the player's powers before the player's relics
    // (e.g. Ink Bottle), then visits the powers carried by the monsters.
    static void afterPlayerPowers(Combat c,Face f) {
        // A lethal skill (e.g. Coolheaded evoking Lightning) clears the
        // pending MakeTempCardInDrawPileAction before it consumes RNG.
        if(!c.s.ended && f.type!=Face.ATTACK && c.player().has("Hex"))
            intoDraw(c,"Dazed",c.player().power("Hex"),true);
    }

    public static void afterPlay(Combat c,Face f,Unit target,int targetChoke) {
        boolean beat=false;
        for(Unit m:c.s.enemies) {
            if(!m.alive() && !c.s.ended) continue;
            // Sharp Hide triggers onUseCard, Beat of Death onAfterUseCard.
            // The final blow still pays both. Death cleanup retains
            // DamageAction and THORNS ignores the source dying.
            if(f.type==Face.ATTACK && m.has("Sharp Hide")) c.hit(m,c.player(),m.power("Sharp Hide"),Combat.THORNS);
            if(m.has("BeatOfDeath")) beat=true;
            if(!m.alive()) continue;
            if(m.has("Choked")) {
                int hp=m==target?targetChoke:m.power("Choked");
                if(hp>0) c.hit(null,m,hp,Combat.HP_LOSS);
            }
            if(!m.alive()) continue;
            if(f.type==Face.POWER && m.has("Curiosity")) str(c,m,m.power("Curiosity"));
            if(m.has("Slow")) m.add("Slow",1);
            if(m.has("Time Warp") && m.add("Time Warp",1)==12) {
                m.set("Time Warp",0);
                c.forceEnd();
                for(Unit u:c.s.enemies) if(u.alive()) str(c,u,2);
            }
        }
        if(beat) CardRules.enqueueBeat(c);
    }

    // UseCardAction calls onAfterUseCard after the original card has
    // queued its discard reactions, but before it exhausts itself. A
    // lethal attack still leaves Beat of Death's DamageAction in flight.
    static void beatOfDeath(Combat c) {
        for(Unit m:c.s.enemies) if((m.alive() || c.s.ended) && m.has("BeatOfDeath"))
            c.hit(m,c.player(),m.power("BeatOfDeath"),Combat.THORNS);
    }

    public static void onDraw(Combat c,Face f) {
        if(f.cost>=0 && c.player().has("Confusion")) {
            int cost=c.s.cardRandom.random(3);
            Face drawn=c.s.edit(f.serial);
            if(cost!=drawn.cost) drawn.cost=drawn.turnCost=cost;
            drawn.free=false;
        }
    }

    public static void afterEnemyAttack(Combat c,Unit m,int hpDamage) {
        if(hpDamage>0 && m.has("Painful Stabs")) CardRules.enqueuePainfulStabs(c);
    }

    public static void onDebuff(Combat c,Unit m,String id,int amount) {
        // Enemy powers react to the hit, not to the addition of a debuff.
        // Artifact and card/relic onApplyPower hooks run in Combat.apply.
    }

    private static void later(Combat c,Unit m,String key,int n) {
        m.vars.add(key,n);
        c.s.vars.put("enemy.pending",1);
    }

    public static int onDamage(Combat c,Unit m,Unit source,int amount,int type) {
        if(amount<=0) return amount;
        if(m.has("Shifting")) {
            if(!m.has("Artifact")) c.apply(m,m,"Shackled",amount);
            str(c,m,-amount);
        }
        if(source==null || type!=Combat.NORMAL) return amount;
        if(m.has("Angry") && amount<m.hp) str(c,m,m.power("Angry"));
        if(amount>=m.hp) return amount;
        if(m.has("Curl Up") && !m.vars.has("queued.curl"))
            later(c,m,"queued.curl",m.power("Curl Up"));
        if(m.has("Malleable")) {
            later(c,m,"queued.block",m.power("Malleable"));
            m.add("Malleable",1);
        }
        if(m.has("Compulsive")) later(c,m,"queued.roll",1);
        if(m.has("Flight")) later(c,m,"queued.flight",1);
        if(kind(m)==SHELLED_PARASITE && m.power("Plated Armor")==1)
            later(c,m,"queued.stun",1);
        return amount;
    }

    public static void afterDamage(Combat c,Unit m,Unit source,int lost,int type) {
        if(m.hp<=0) return;
        int k=kind(m);
        switch(k) {
            case LAGAVULIN:
                if(lost>0 && !flag(m,"isOutTriggered")) {
                    intent(m,4,"STUN");
                    EnemyExordium.wake(m);
                }
                break;
            case THE_GUARDIAN:
                if(lost>0 && flag(m,"isOpen") && !flag(m,"closeUpTriggered")) {
                    if(m.has("Mode Shift")) m.add("Mode Shift",-lost);
                    if(m.vars.add("dmgTaken",lost)>=value(m,"dmgThreshold")) {
                        set(m,"dmgTaken",0);
                        set(m,"closeUpTriggered",1);
                        later(c,m,"queued.close",1);
                    }
                }
                break;
            case SLIME_BOSS: case ACID_SLIME_L: case SPIKE_SLIME_L:
                if(m.hp*2<=m.maxHp && m.nextMove!=3 && !flag(m,"splitTriggered")) {
                    interrupt(c,m,3);
                    if(k!=SLIME_BOSS) set(m,"splitTriggered",1);
                }
                break;
            default: break;
        }
    }

    // Native interrupts both publish a move now and enqueue SetMoveAction.
    private static void interrupt(Combat c,Unit m,int move) {
        intent(m,move,"UNKNOWN");
        // Thorns or Flame Barrier can trigger during an attack, before
        // the RollMoveAction already in the queue. Publish again after it.
        later(c,m,"queued.intent",move);
    }

    private static int take(Unit m,String key) {
        int n=value(m,key);
        if(n!=0) m.vars.remove(key);
        return n;
    }

    // Spore Cloud adds an ApplyPowerAction to the top of the queue. A
    // DamageAllEnemiesAction finishes its full sweep before that can run.
    // A final sweep clears it, an earlier Whirlwind sweep does not.
    static void endArea(Combat c) {
        if(!c.s.vars.has("enemy.spores")) return;
        c.s.vars.remove("enemy.spores");
        for(int i=c.s.enemies.length-1;i>=0;i--) {
            int amount=take(c.s.enemies[i],"queued.spores");
            if(amount>0) vuln(c,amount);
        }
    }

    /** A card's pre-existing hit sequence precedes addToBottom reactions.
     * Do not let the first hit's Curl Up or Malleable block its siblings. */
    public static void flush(Combat c) {
        endArea(c);
        if(!c.s.vars.has("enemy.pending")) return;
        c.s.vars.remove("enemy.pending");
        boolean escaped=false;
        for(Unit m:c.s.enemies) {
            int curl=take(m,"queued.curl"),block=take(m,"queued.block");
            int flight=take(m,"queued.flight"),stun=take(m,"queued.stun");
            int close=take(m,"queued.close"),rolls=take(m,"queued.roll");
            int move=take(m,"queued.intent");
            boolean flee=take(m,"queued.escape")!=0;
            if(take(m,"queued.surrounded")!=0 && !c.s.ended) {
                c.player().remove("Surrounded");
                c.s.vars.remove("facingLeft");
                for(Unit u:c.s.enemies) if(u.alive()) {
                    u.remove("BackAttack");
                    u.vars.remove("left");
                }
            }
            if(move!=0 && !m.dead) intent(m,move,"UNKNOWN");
            if(!m.alive()) continue;
            if(flee) {
                // super.die() queues the leader's onDeath effects before
                // its EscapeActions. In particular the Specimen can still
                // pick a minion and Gremlin Horn can still draw a card.
                // An unrelated pending discard (e.g. All-Out Attack's
                // Tingsha) must not keep a target alive on its own.
                if(c.current!=0 && c.hasPending()
                        && (c.s.relic("Gremlin Horn") || c.s.relic("The Specimen"))) {
                    later(c,m,"queued.escape",1);
                    continue;
                }
                m.escaped=true;
                escaped=true;
                continue;
            }
            if(curl>0) { c.gainBlock(m,curl); m.remove("Curl Up"); }
            if(block>0) c.gainBlock(m,block);
            if(flight>0) {
                m.reduce("Flight",flight);
                if(!m.has("Flight")) {
                    m.vars.remove("Flight.max");
                    set(m,"isFlying",0);
                    stun=1;
                }
            }
            if(stun>0) intent(m,4,"STUN");
            if(close>0) {
                // The Guardian first queues ChangeStateAction. That
                // action appends its power removal and block behind the
                // discard triggers from this card (including Tingsha).
                // Curl Up and Malleable queue their block directly.
                m.vars.add("dmgThreshold",value(m,"dmgThresholdIncrease"));
                intent(m,1,"BUFF");
                set(m,"isOpen",0);
                // When an end-turn power triggers the change, the appended
                // defense runs after MonsterStartTurnAction clears old block.
                if(c.turnBatch || c.current!=0 && c.hasPending()) {
                    later(c,m,"queued.defense",1);
                    continue;
                }
            }
            if(close>0 || take(m,"queued.defense")!=0) {
                m.remove("Mode Shift");
                c.gainBlock(m,value(m,"DEFENSIVE_BLOCK"));
            }
            while(rolls-->0) roll(c,m);
        }
        if(escaped) {
            // In form two AwakenedOne.damage calls onMonsterDeath a
            // second time after super.die has queued the cultist escapes.
            // Horn's extra draw still runs, but the second Specimen
            // action has no live target and consumes no random draw.
            if(c.s.vars.has("enemy.postEscapeHorn")) {
                c.s.vars.remove("enemy.postEscapeHorn");
                c.energy(1);
                c.draw(1);
            }
            c.checkEnd();
        }
    }

    private static void suicide(Combat c,Unit m) {
        m.hp=0;
        onDeath(c,m,m);
        m.dead=true;
        CardRules.onDeath(c,m);
        c.deathItems(m);
        afterDeath(c,m);
    }

    static void suicideMinions(Combat c) {
        boolean prev=c.deferring;
        c.deferring=true;
        try {
            for(int i=c.s.enemies.length-1;i>=0;i--) {
                Unit u=c.s.enemies[i];
                if(u.alive()) {
                    c.finishAfterQueue();
                    suicide(c,u);
                }
            }
        } finally { c.deferring=prev; }
    }

    // Both queueMonsters and the action manager include halfDead actors
    // after a group kill. REVIVE clears halfDead before rolling (including
    // possible retries), but a dead actor can no longer recover any HP.
    // Only actors still pending in the current enemy round take this turn.
    static void remainingRevives(Combat c,Unit[] actors,int first) {
        if(!c.s.won() || c.s.vars.has("card.skipEnemies")) return;
        for(int i=first;i<actors.length;i++) {
            Unit u=actors[i];
            if(u.dead && u.halfDead && kind(u)==DARKLING) {
                c.monsterStep();
                if(u.nextMove==5) u.halfDead=false;
                roll(c,u);
            }
        }
    }

    public static void onDeath(Combat c,Unit m,Unit source) {
        // VulnerablePower(...,true) is fresh only if the player turn has
        // already ended. A fatal player attack and a poison tick differ.
        if(m.has("Spore Cloud") && allies(c.s,m)>0) {
            if(c.area) {
                c.s.vars.put("enemy.spores",1);
                set(m,"queued.spores",m.power("Spore Cloud"));
            } else vuln(c,m.power("Spore Cloud"));
        }
        if(m.has("Stasis")) {
            int held=value(m,"stasis");
            if(held==0) c.fail("Missing card held in Stasis");
            // The native return is queued behind effects already pending
            // (e.g. a draw following the attack which destroyed this orb).
            c.returnFromStasis(held);
        }
        switch(kind(m)) {
            case MUGGER:
                // Like Mugger's attack sound, its death sound uses aiRng.
                // The first-act Looter instead uses a cosmetic RNG.
                c.s.ai.random(2);
                break;
            case AWAKENED_ONE:
                if(flag(m,"form1")) {
                    m.halfDead=true;
                    c.clearCardQueue();
                    CardRules.onDeath(c,m);
                    c.deathItems(m);
                    cleanse(c,m);
                    m.remove("Curiosity");
                    m.remove("Unawakened");
                    interrupt(c,m,3);
                    set(m,"firstTurn",1);
                    set(m,"form1",0);
                } else for(Unit u:c.s.enemies) if(u.alive() && kind(u)==CULTIST) {
                    later(c,u,"queued.escape",1);
                    if(c.s.relic("Gremlin Horn")) c.s.vars.put("enemy.postEscapeHorn",1);
                }
                break;
            case DARKLING:
                m.halfDead=true;
                CardRules.onDeath(c,m);
                c.deathItems(m);
                m.powers.clear(); m.fresh.clear();
                // A nested Corpse Explosion may already have killed all
                // the others. The first body keeps its halfDead marker.
                if(m.dead) return;
                for(Unit u:c.s.enemies) if(kind(u)==DARKLING && !u.halfDead && !u.dead) {
                    if(m.nextMove!=4) interrupt(c,m,4);
                    return;
                }
                m.halfDead=false;
                for(Unit u:c.s.enemies) u.dead=true;
                break;
            case SPIRE_SHIELD: case SPIRE_SPEAR:
                // A queued RemoveSpecificPowerAction is discarded when
                // the entire pair dies to one sequence of hits or poison.
                if(c.player().has("Surrounded")) later(c,m,"queued.surrounded",1);
                break;
            default: break;
        }
    }

    /** Subclass die() actions queued after super.die() has already run
     * power and relic onMonsterDeath hooks (Gremlin Horn, The Specimen). */
    static void afterDeath(Combat c,Unit m) {
        switch(kind(m)) {
            case GREMLIN_LEADER:
                // The leader queues EscapeAction behind super.die() hooks
                // (Horn, Specimen) and ahead of follow-ups queued later
                // (e.g. The Abacus block from Horn's shuffle draw).
                for(Unit u:c.s.enemies) if(u.alive()) {
                    if(c.deferActive()) CardRules.enqueueEscape(c,c.s.slot(u));
                    else later(c,u,"queued.escape",1);
                }
                break;
            case THE_COLLECTOR: case REPTOMANCER: case BRONZE_AUTOMATON:
                // SuicideAction runs after all targets of the current action
                // have taken damage, including those after the boss in Reaper.
                if(c.area) c.queueSuicides();
                else suicideMinions(c);
                break;
            default: break;
        }
    }
}
