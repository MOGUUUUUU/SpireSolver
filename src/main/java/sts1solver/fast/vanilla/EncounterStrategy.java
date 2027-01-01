package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.EnemyCatalog.*;

/**
 * Preferences for extra beams. Re-evaluate living enemies on every edge:
 * summons, splits and changes of form can change the preferred tactic.
 * These estimates are neither bounds nor part of the victory objective.
 */
final class EncounterStrategy {
    enum Tactic { RACE, FOCUS, PREPARE, GUARD, SPLIT, ENDURE, STANDARD }

    static Tactic tactic(int kind) {
        switch(kind) {
            case GREMLIN_NOB: case CULTIST: case HEXAGHOST: case LOOTER: case MUGGER:
            case CHOSEN: case SNECKO: case ORB_WALKER: case SPIRE_GROWTH:
            case GREMLIN_WIZARD: case MAW: return Tactic.RACE;
            case SENTRY: case SLAVER_BLUE: case SLAVER_RED: case TASKMASTER:
            case LOUSE_DEFENSIVE: case LOUSE_NORMAL: case FUNGI_BEAST:
            case ACID_SLIME_M: case SPIKE_SLIME_M: case ACID_SLIME_S: case SPIKE_SLIME_S:
            case GREMLIN_LEADER: case GREMLIN_FAT: case GREMLIN_THIEF:
            case GREMLIN_TSUNDERE: case GREMLIN_WARRIOR: case BYRD:
            case BANDIT_BEAR: case BANDIT_LEADER: case BANDIT_POINTY:
            case CENTURION: case HEALER: case THE_COLLECTOR: case TORCH_HEAD:
            case BRONZE_ORB: case DECA: case DONU: case REPTOMANCER:
            case SNAKE_DAGGER: case DARKLING: case REPULSOR: case EXPLODER:
            case SPIRE_SHIELD: case SPIRE_SPEAR: return Tactic.FOCUS;
            case LAGAVULIN: case CHAMP: case GIANT_HEAD: case AWAKENED_ONE:
            case BRONZE_AUTOMATON: case SPHERIC_GUARDIAN: return Tactic.PREPARE;
            case JAW_WORM: case BOOK_OF_STABBING: case SNAKE_PLANT: case SHELLED_PARASITE:
            case THE_GUARDIAN: case NEMESIS: case SPIKER: case WRITHING_MASS:
            case TIME_EATER: case CORRUPT_HEART: return Tactic.GUARD;
            case SLIME_BOSS: case ACID_SLIME_L: case SPIKE_SLIME_L: return Tactic.SPLIT;
            case TRANSIENT: return Tactic.ENDURE;
            default: return Tactic.STANDARD;
        }
    }

    final boolean enabled;
    private boolean exhaust,poison,multi,stance,block,shiv,discard;
    private boolean finale,phantasmal;

    boolean doubledFinale() { return finale && phantasmal; }

    EncounterStrategy(State root) {
        boolean important=root.live()>1;
        for(Unit u:root.enemies) if(u.alive() || u.halfDead)
            important|=u.boss || u.elite || tactic(EnemyOps.kind(u))!=Tactic.STANDARD;
        enabled=important;
        if(!enabled) return;
        inspect(root,root.hand);
        inspect(root,root.draw);
        inspect(root,root.discard);
    }

    private void inspect(State s,Pile pile) {
        for(int i=0;i<pile.n;i++) {
            switch(s.card(pile.a[i]).kind) {
                case CardIndex.GRAND_FINALE: finale=true; break;
                case CardIndex.PHANTASMAL_KILLER: phantasmal=true; break;
                case CardIndex.DARK_EMBRACE: case CardIndex.FEEL_NO_PAIN:
                case CardIndex.SECOND_WIND: case CardIndex.CORRUPTION: exhaust=true; break;
                case CardIndex.CATALYST: case CardIndex.DEADLY_POISON:
                case CardIndex.BOUNCING_FLASK: case CardIndex.NOXIOUS_FUMES: poison=true; break;
                case CardIndex.PUMMEL: case CardIndex.HEAVY_BLADE: case CardIndex.SWORD_BOOMERANG:
                case CardIndex.LIMIT_BREAK: case CardIndex.RAGNAROK: multi=true; break;
                case CardIndex.BARRICADE: case CardIndex.BODY_SLAM: case CardIndex.ENTRENCH: block=true; break;
                case CardIndex.BLADE_DANCE: case CardIndex.ACCURACY: case CardIndex.INFINITE_BLADES: shiv=true; break;
                case CardIndex.EVISCERATE: case CardIndex.TACTICIAN: case CardIndex.REFLEX:
                case CardIndex.SNEAKY_STRIKE: discard=true; break;
                case CardIndex.ERUPTION: case CardIndex.TANTRUM:
                case CardIndex.RUSHDOWN: case CardIndex.MENTAL_FORTRESS: stance=true; break;
            }
        }
    }

    // Weight damage and removals separately. Never exclude a target.
    private static int priority(int kind,Unit u) {
        switch(kind) {
            case SLAVER_RED: return u.vars.get("usedEntangle")==0?3:1;
            case DONU: case HEALER: case SPIRE_SPEAR: case SNAKE_DAGGER:
            case GREMLIN_WIZARD: return 3;
            case EXPLODER: return u.power("Explosive")==1?4:2;
            case SENTRY: return u.attack>=0?2:1;
            default: return 1;
        }
    }

    private static long mechanics(Unit u,int kind,boolean boundary) {
        switch(kind) {
            case GREMLIN_NOB: return -60L*u.power("Strength");
            case LAGAVULIN: return "SLEEP".equals(u.intent)?230:0;
            case THE_GUARDIAN: return -8L*u.power("Mode Shift");
            case BYRD: return -70L*u.power("Flight");
            case CHAMP: return u.vars.get("thresholdReached")==0 && u.hp<u.maxHp/2?-240:0;
            case GIANT_HEAD: return 40L*u.power("Slow");
            case AWAKENED_ONE: return -45L*u.power("Strength");
            case TIME_EATER:
                // A turn starting at 11 permits just one more card.
                return -(boundary?155L:25L)*Math.max(0,u.power("Time Warp")-8);
            default: return 0;
        }
    }

    long enemyBonus(State s,boolean boundary,int missing,int growth,int positionWeight) {
        long score=0;
        boolean prepare=false;
        for(Unit u:s.enemies) {
            int kind=EnemyOps.kind(u);
            // The base score already charges half a health bar between forms.
            if(u.halfDead && kind==AWAKENED_ONE) score-=(long)positionWeight*(u.maxHp-u.maxHp/2);
            if(!u.alive()) continue;
            score+=mechanics(u,kind,boundary);
            if(kind==AWAKENED_ONE && u.vars.get("form1")!=0) score-=(long)positionWeight*u.maxHp;
            if(kind==CORRUPT_HEART) {
                // Keep block for the next few card plays, even on a buff turn.
                score+=36L*Math.min(s.player.block,3*u.power("BeatOfDeath"));
                if(u.has("Invincible")) score-=3L*Math.min(u.hp,u.power("Invincible"));
            }
            int hp=Math.max(0,u.hp-u.power("Poison"));
            switch(tactic(kind)) {
                case FOCUS:
                    score-=priority(kind,u)*(120L+3L*Math.min(80,hp));
                    break;
                case RACE: score-=11L*hp; break;
                case SPLIT:
                    // Damage carried into each child matters even after the interrupt.
                    score-=u.nextMove==3?20L*hp:8L*hp+6L*u.maxHp;
                    break;
                case PREPARE: prepare=true; break;
                case GUARD:
                    score-=24L*u.power("Strength")*Math.min(6,Math.max(1,u.hits));
                    score+=70L*u.power("Weakened");
                    break;
                case ENDURE:
                    // Cancel the normal reward for shaving HP off a fading enemy.
                    score+=(long)positionWeight*hp+64L*s.player.hp;
                    break;
                default: break;
            }
        }
        // Price unblocked damage only after the player has had a chance to act.
        return score+(prepare?8L*growth:0)+32L*s.player.hp-(boundary?0:38L*missing);
    }

    long deckBonus(State s) {
        Unit p=s.player;
        long score=50L*p.power("Dexterity")+80L*p.power("IntangiblePlayer");
        if(exhaust) score+=190L*p.power("Dark Embrace")+45L*p.power("Feel No Pain")+
                (p.has("Corruption")?140:0);
        if(multi || shiv) score+=45L*p.power("Strength");
        if(shiv) score+=44L*p.power("Accuracy")+90L*p.power("After Image");
        if(discard && s.discarded>0) score+=80;
        if(block) score+=5L*Math.min(80,p.block)+(p.has("Barricade")?180:0);
        if(poison) for(Unit u:s.enemies) if(u.alive()) score+=18L*Math.min(u.hp,u.power("Poison"));
        if(s.orbSlots>0) score+=54L*p.power("Focus")+45L*s.orbCount;
        if(stance) score+=85L*p.power("Adaptation")+32L*p.power("Controlled")+
                ("Calm".equals(s.stance)?90:0);
        int ready=p.has("Confusion")?60:25;
        for(int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            int cost=f.free?0:f.turnCost;
            if(cost<0 || cost>s.energy) continue;
            int value=ready;
            switch(f.kind) {
                case CardIndex.SECOND_WIND: value+=100; break;
                case CardIndex.PUMMEL: case CardIndex.CATALYST: case CardIndex.BODY_SLAM: value+=70; break;
                case CardIndex.POMMEL_STRIKE: case CardIndex.BACKFLIP: case CardIndex.COOLHEADED:
                case CardIndex.WHEEL_KICK: value+=45; break;
            }
            score+=value/(cost+1);
        }
        return score;
    }
}
