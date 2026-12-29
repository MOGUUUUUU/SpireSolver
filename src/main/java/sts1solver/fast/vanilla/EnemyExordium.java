package sts1solver.fast.vanilla;

import sts1solver.fast.CombatRng;
import sts1solver.fast.SlimeTurns;

import static sts1solver.fast.vanilla.EnemyCatalog.*;
import static sts1solver.fast.vanilla.EnemyOps.*;

/** Act one. Separate a newly rolled intent from an unconditional setMove:
 * only the former spends the leading aiRng.random(99). */
final class EnemyExordium {
    private EnemyExordium() {}

    static void choose(Combat c,Unit m,int r) {
        int k=kind(m),a=c.s.ascension;
        boolean hard=a>=17;
        CombatRng ai=c.s.ai;
        switch(k) {
            case APOLOGY_SLIME: case ACID_SLIME_S:
                if(k==ACID_SLIME_S && hard ? twice(m,1) : ai.nextBoolean()) attack(m,1,0);
                else intent(m,2,"DEBUFF");
                break;
            case ACID_SLIME_M: case ACID_SLIME_L:
                int acid=SlimeTurns.acid(r,hard,m.nextMove,prior(m),k==ACID_SLIME_L,ai);
                if(acid==4) intent(m,4,"DEBUFF");
                else if(acid==2) attack(m,2,1);
                else debuffAttack(m,1,0);
                break;
            case SPIKE_SLIME_M: case SPIKE_SLIME_L:
                if(SlimeTurns.spike(r,hard,m.nextMove,prior(m))==4) intent(m,4,"DEBUFF");
                else debuffAttack(m,1,0);
                break;
            case SPIKE_SLIME_S: case GREMLIN_THIEF: case GREMLIN_WARRIOR: case LOOTER:
                attack(m,1,0); break;
            case SLIME_BOSS:
                if(flag(m,"firstTurn")) { set(m,"firstTurn",0); intent(m,4,"STRONG_DEBUFF"); }
                break;
            case CULTIST:
                if(flag(m,"firstMove")) { set(m,"firstMove",0); intent(m,3,"BUFF"); }
                else attack(m,1,0);
                break;
            case FUNGI_BEAST:
                if(r<60?!twice(m,1):last(m,2)) attack(m,1,0);
                else intent(m,2,"BUFF");
                break;
            case GREMLIN_FAT: debuffAttack(m,2,0); break;
            case GREMLIN_WIZARD: intent(m,2,"UNKNOWN"); break;
            case GREMLIN_TSUNDERE: intent(m,1,"DEFEND"); break;
            case GREMLIN_NOB:
                if(!flag(m,"usedBellow")) { set(m,"usedBellow",1); intent(m,3,"BUFF"); }
                else if(twice(m,1) || (a>=18?!last(m,2) && prior(m)!=2:r<33)) {
                    if(flag(m,"canVuln")) debuffAttack(m,2,1);
                    else attack(m,2,1);
                } else attack(m,1,0);
                break;
            case JAW_WORM:
                int move;
                if(flag(m,"firstMove")) { set(m,"firstMove",0); move=1; }
                else if(r<25) move=!last(m,1)?1:ai.chance(.5625f)?2:3;
                else if(r<55) move=!twice(m,3)?3:ai.chance(.357f)?1:2;
                else move=!last(m,2)?2:ai.chance(.416f)?1:3;
                if(move==1) attack(m,1,0);
                else if(move==2) intent(m,2,"DEFEND_BUFF");
                else show(m,3,"ATTACK_DEFEND",d(m,1),1);
                break;
            case LAGAVULIN:
                if(!flag(m,"isOut")) intent(m,5,"SLEEP");
                else if(value(m,"debuffTurnCount")>=2 || twice(m,3)) intent(m,1,"STRONG_DEBUFF");
                else attack(m,3,0);
                break;
            case LOUSE_NORMAL: case LOUSE_DEFENSIVE:
                if(r<25?(hard?last(m,4):twice(m,4)):!twice(m,3)) attack(m,3,0);
                else intent(m,4,k==LOUSE_NORMAL?"BUFF":"DEBUFF");
                break;
            case SENTRY:
                boolean status=flag(m,"firstMove")?(c.s.slot(m)&1)==0:last(m,4);
                set(m,"firstMove",0);
                if(status) intent(m,3,"DEBUFF");
                else attack(m,4,0);
                break;
            case SLAVER_BLUE:
                if(r>=40 && !twice(m,1) || (hard?last(m,4):twice(m,4))) attack(m,1,0);
                else debuffAttack(m,4,1);
                break;
            case SLAVER_RED:
                if(flag(m,"firstTurn")) { set(m,"firstTurn",0); attack(m,1,0); }
                else if(r>=75 && !flag(m,"usedEntangle")) intent(m,2,"STRONG_DEBUFF");
                else if(r>=55 && flag(m,"usedEntangle") && !twice(m,1) ||
                        (hard?last(m,3):twice(m,3))) attack(m,1,0);
                else debuffAttack(m,3,1);
                break;
            case THE_GUARDIAN:
                if(flag(m,"isOpen")) intent(m,6,"DEFEND");
                else attack(m,3,1);
                break;
            case HEXAGHOST:
                if(!flag(m,"activated")) { set(m,"activated",1); intent(m,5,"UNKNOWN"); }
                else switch(value(m,"orbActiveCount")) {
                    case 0: case 2: case 5: debuffAttack(m,4,1); break;
                    case 1: case 4: attack(m,2,0,value(m,"fireTackleCount")); break;
                    case 3: intent(m,3,"DEFEND_BUFF"); break;
                    case 6: inferno(m); break;
                    default: c.fail("Hexaghost orb count");
                }
                break;
            default: c.fail("Unknown first-act move "+m.species);
        }
    }

    /** Return true only for a queued RollMoveAction. */
    static boolean act(Combat c,Unit m) {
        int k=kind(m),a=c.s.ascension,v=m.nextMove;
        boolean hard=a>=17;
        if(v==99) { escape(m); return false; }
        switch(k) {
            case APOLOGY_SLIME: case ACID_SLIME_S:
                if(v==1) { hit(c,m,0); intent(m,2,"DEBUFF"); }
                else { weak(c,1); attack(m,1,0); }
                return false;
            case SPIKE_SLIME_S: hit(c,m,0); return true;
            case ACID_SLIME_L: case SPIKE_SLIME_L: case ACID_SLIME_M: case SPIKE_SLIME_M:
                if(v==3) {
                    EnemySpawn.split(c,m);
                    // The large Spike queues an additional roll for itself
                    // after both children have already rolled.
                    return k==SPIKE_SLIME_L;
                }
                if(v==4) {
                    if(k==ACID_SLIME_M || k==ACID_SLIME_L) weak(c,k==ACID_SLIME_L?2:1);
                    else frail(c,k==SPIKE_SLIME_M?1:hard?3:2);
                } else {
                    hit(c,m,v-1);
                    if(v==1) discard(c,"Slimed",k==ACID_SLIME_L || k==SPIKE_SLIME_L?2:1);
                }
                return true;
            case SLIME_BOSS:
                if(v==3) EnemySpawn.split(c,m);
                else if(v==4) { discard(c,"Slimed",a>=19?5:3); intent(m,2,"UNKNOWN"); }
                else if(v==2) attack(m,1,1);
                // takeTurn queues the hit but sets the next intent now.
                // Thorns can subsequently replace it with a split.
                else { intent(m,4,"STRONG_DEBUFF"); hit(c,m,1); }
                return false;
            case CULTIST:
                if(v==3) c.apply(m,"Ritual",value(m,"ritualAmount")+(hard?1:0));
                else hit(c,m,0);
                return true;
            case FUNGI_BEAST:
                if(v==2) str(c,m,value(m,"strAmt")+(hard?1:0));
                else hit(c,m,0);
                return true;
            case GREMLIN_FAT: case GREMLIN_THIEF: case GREMLIN_WARRIOR:
            case GREMLIN_TSUNDERE: case GREMLIN_WIZARD:
                return gremlin(c,m,k,v,hard);
            case GREMLIN_NOB:
                if(v==3) c.apply(m,"Anger",a>=18?3:2);
                else {
                    hit(c,m,v-1);
                    if(v==2 && flag(m,"canVuln")) vuln(c,2);
                }
                return true;
            case JAW_WORM:
                if(v==2) { str(c,m,value(m,"bellowStr")); c.gainBlock(m,value(m,"bellowBlock")); }
                else {
                    hit(c,m,v==1?0:1);
                    if(v==3 && c.player().alive()) c.gainBlock(m,value(m,"thrashBlock"));
                }
                return true;
            case LAGAVULIN:
                if(v==1) {
                    set(m,"debuffTurnCount",0);
                    int delta=value(m,"debuff");
                    c.debuff(c.player(),"Dexterity",delta);
                    c.debuff(c.player(),"Strength",delta);
                } else if(v==3) { m.vars.add("debuffTurnCount",1); hit(c,m,0); }
                else if(v==5) {
                    if(m.vars.add("idleCount",1)>=3) {
                        wake(m); attack(m,3,0);
                        return false;
                    }
                    intent(m,5,"SLEEP");
                } else if(v==6) { wake(m); attack(m,3,0); }
                return true;
            case LOUSE_NORMAL: case LOUSE_DEFENSIVE:
                if(v==3) hit(c,m,0);
                else if(k==LOUSE_NORMAL) str(c,m,hard?4:3);
                else weak(c,2);
                return true;
            case SENTRY:
                if(v==3) discard(c,"Dazed",value(m,"dazedAmt"));
                else hit(c,m,0);
                return true;
            case SLAVER_BLUE:
                hit(c,m,v==1?0:1);
                if(v==4) weak(c,value(m,"weakAmt")+(hard?1:0));
                return true;
            case SLAVER_RED:
                if(v==2) { c.debuff(c.player(),"Entangled",1); set(m,"usedEntangle",1); }
                else {
                    hit(c,m,v==1?0:1);
                    if(v==3) vuln(c,value(m,"VULN_AMT")+(hard?1:0));
                }
                return true;
            case LOOTER: thief(c,m,false); return false;
            case HEXAGHOST: return ghost(c,m,v);
            case THE_GUARDIAN: guardian(c,m,v); return false;
            default: c.fail("Unknown first-act action "+m.species); return false;
        }
    }

    private static boolean gremlin(Combat c,Unit m,int k,int v,boolean hard) {
        if(k==GREMLIN_TSUNDERE && v==1) guardRandom(c,m,value(m,"blockAmt"));
        else if(k==GREMLIN_WIZARD && v==2) m.vars.add("currentCharge",1);
        else {
            hit(c,m,0);
            // The thief, warrior and attacking shield gremlin all append
            // SetMoveAction behind their damage. The wizard sets its next
            // move synchronously during takeTurn().
            if(!c.player().alive() && k!=GREMLIN_WIZARD) return false;
            if(k==GREMLIN_WIZARD) set(m,"currentCharge",0);
            if(k==GREMLIN_FAT) { weak(c,1); if(hard) frail(c,1); }
        }
        if(flag(m,"escapeNext")) intent(m,99,"ESCAPE");
        else if(k==GREMLIN_FAT) return true;
        else if(k==GREMLIN_TSUNDERE) {
            if(v==1 && allies(c.s,m)>0) intent(m,1,"DEFEND");
            else attack(m,2,0);
        } else if(k==GREMLIN_WIZARD && !(v==1?hard:value(m,"currentCharge")==3)) intent(m,2,"UNKNOWN");
        else attack(m,1,0);
        return false;
    }

    static void wake(Unit m) {
        set(m,"isOut",1); set(m,"isOutTriggered",1);
        m.reduce("Metallicize",8);
    }

    static void thief(Combat c,Unit m,boolean mugger) {
        int v=m.nextMove;
        if(v==3) {
            intent(m,3,"ESCAPE");
            m.escaped=true;
            // Charge once for each escaped stash, never for a recoverable hit.
            if(m.vars.get("stolenGold")>0 && !c.s.relic("Ectoplasm"))
                c.s.award(GrowthPolicy.Source.THIEVES,false);
            return;
        }
        if(v==2) {
            c.gainBlock(m,value(m,"escapeDef")+(mugger && c.s.ascension>=17?6:0));
            intent(m,3,"ESCAPE"); return;
        }
        int count=m.vars.add("slashCount",1);
        // Mugger uses aiRng even for the choice of attack sound. Looter
        // uses a cosmetic RNG there. Their voice lines also differ.
        if(mugger) c.s.ai.random(2);
        if(v==1 && count==(mugger?2:1)) c.s.ai.chance(.6f);
        int theft=Math.min(c.s.gold,value(m,"goldAmt"));
        c.s.gold-=theft;
        m.vars.add("stolenGold",theft);
        hit(c,m,v==1?0:1);
        if(v==4 || count==2 && c.s.ai.chance(.5f)) intent(m,2,"DEFEND");
        // DEFEND is assigned immediately in takeTurn. A further attack
        // uses the queued SetMoveAction and can be interrupted by death.
        else if(!c.player().alive()) return;
        else if(count==2) attack(m,4,1);
        else attack(m,1,0);
    }

    private static void inferno(Unit m) {
        show(m,6,"ATTACK_DEBUFF",d(m,3),value(m,"infernoHits"));
    }
    private static void upgradeBurns(State s,Pile pile) {
        // BurnIncreaseAction bypasses AbstractCard.canUpgrade() for statuses.
        for(int i=0;i<pile.n;i++) {
            Face f=s.card(pile.a[i]);
            if(!"Burn".equals(f.id) || f.upgraded) continue;
            f=s.edit(f.serial);
            f.upgraded=true; f.upgrades++; f.magic=4;
        }
    }
    private static boolean ghost(Combat c,Unit m,int v) {
        if(v==5) {
            m.enemy[3]=c.player().hp/12+1;
            set(m,"orbActiveCount",6);
            attack(m,1,2,6);
            return false;
        }
        if(v==6 || v==1) {
            multi(c,m,v==1?2:3,v==1?6:value(m,"infernoHits"));
            if(!c.player().alive()) {
                if(v==6) set(m,"burnUpgraded",1);
                return false;
            }
            if(v==6) {
                upgradeBurns(c.s,c.s.discard);
                upgradeBurns(c.s,c.s.draw);
                discard(c,"Burn",3,true);
                set(m,"burnUpgraded",1);
            }
            set(m,"orbActiveCount",0);
        } else {
            if(v==2) multi(c,m,0,2);
            if(v==3) { c.gainBlock(m,value(m,"strengthenBlockAmt")); str(c,m,value(m,"strAmount")); }
            if(v==4) { hit(c,m,1); discard(c,"Burn",value(m,"searBurnCount"),flag(m,"burnUpgraded")); }
            if(c.player().alive() && m.vars.add("orbActiveCount",1)==6) inferno(m);
        }
        return true;
    }

    private static void guardian(Combat c,Unit m,int v) {
        switch(v) {
            case 1:
                c.apply(m,"Sharp Hide",value(m,"thornsDamage")+(c.s.ascension>=19?1:0));
                attack(m,3,1); break;
            case 2:
                hit(c,m,0); intent(m,7,"STRONG_DEBUFF"); break;
            case 3:
                hit(c,m,1);
                show(m,4,"ATTACK_BUFF",d(m,3),2); break;
            case 4:
                // Offensive Mode flips immediately, but queues the new
                // Mode Shift, threshold reset and block loss behind both
                // Twin Slam hits (including immediate retaliation).
                attack(m,5,2,value(m,"whirlwindCount"));
                set(m,"isOpen",1); set(m,"closeUpTriggered",0);
                multi(c,m,3,2); m.remove("Sharp Hide");
                c.apply(m,"Mode Shift",value(m,"dmgThreshold"));
                m.block=0; set(m,"dmgTaken",0); break;
            case 5:
                multi(c,m,2,value(m,"whirlwindCount"));
                intent(m,6,"DEFEND"); break;
            case 6:
                c.gainBlock(m,value(m,"blockAmount"));
                attack(m,2,0); break;
            case 7:
                weak(c,value(m,"VENT_DEBUFF")); vuln(c,value(m,"VENT_DEBUFF"));
                attack(m,5,2,value(m,"whirlwindCount")); break;
            default: c.fail("Unknown Guardian move");
        }
    }
}
