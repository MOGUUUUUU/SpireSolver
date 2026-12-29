package sts1solver.fast.vanilla;

import sts1solver.fast.CombatRng;
import static sts1solver.fast.vanilla.EnemyCatalog.*;
import static sts1solver.fast.vanilla.EnemyOps.*;

/** Act III monster state machines. A reroll uses the original bounded
 * range, including its upper endpoint, before testing the history again. */
final class EnemyBeyond {
    private EnemyBeyond() {}

    static void choose(Combat c,Unit m,int r) {
        int a=c.s.ascension;
        CombatRng ai=c.s.ai;
        switch(kind(m)) {
            case AWAKENED_ONE:
                if(flag(m,"form1")) {
                    if(flag(m,"firstTurn")) { attack(m,1,0); set(m,"firstTurn",0); }
                    else if(r<25?!last(m,2):twice(m,1)) attack(m,2,1,4);
                    else attack(m,1,0);
                } else if(flag(m,"firstTurn")) attack(m,5,2);
                else if(r<50?!twice(m,6):twice(m,8)) debuffAttack(m,6,3);
                else attack(m,8,4,3);
                break;
            case DARKLING:
                if(m.halfDead) intent(m,5,"BUFF");
                else if(flag(m,"firstMove")) {
                    set(m,"firstMove",0);
                    if(r<50) intent(m,2,a>=17?"DEFEND_BUFF":"DEFEND");
                    else attack(m,3,1);
                } else {
                    for(;;) {
                        if(r<40) {
                            if(!last(m,1) && (c.s.slot(m)&1)==0) { attack(m,1,0,2); break; }
                            r=40+ai.random(59);
                        }
                        if(r<70) {
                            if(!last(m,2)) intent(m,2,a>=17?"DEFEND_BUFF":"DEFEND");
                            else attack(m,3,1);
                            break;
                        }
                        if(!twice(m,3)) { attack(m,3,1); break; }
                        r=ai.random(99);
                    }
                }
                break;
            case DECA:
                if(flag(m,"isAttacking")) show(m,0,"ATTACK_DEBUFF",d(m,0),2);
                else intent(m,2,a>=19?"DEFEND_BUFF":"DEFEND");
                break;
            case DONU:
                if(flag(m,"isAttacking")) attack(m,0,0,2);
                else intent(m,2,"BUFF");
                break;
            case EXPLODER:
                if(value(m,"turnCount")<2) attack(m,1,0); else intent(m,2,"UNKNOWN");
                break;
            case GIANT_HEAD:
                int count=value(m,"count");
                if(count>-6) m.vars.add("count",-1);
                if(count<=1) show(m,2,"ATTACK",value(m,"startingDeathDmg")-value(m,"count")*5,1);
                else if(r<50?!twice(m,1):twice(m,3)) intent(m,1,"DEBUFF");
                else attack(m,3,0);
                break;
            case MAW:
                int t=m.vars.add("turnCount",1);
                if(!flag(m,"roared")) intent(m,2,"STRONG_DEBUFF");
                else if(r<50 && !last(m,5)) attack(m,5,1,Math.max(1,t/2));
                else if(last(m,3) || last(m,5)) intent(m,4,"BUFF");
                else attack(m,3,0);
                break;
            case NEMESIS: nemesis(ai,m,r); break;
            case ORB_WALKER:
                if(r<40?!twice(m,2):twice(m,1)) attack(m,2,1);
                else debuffAttack(m,1,0);
                break;
            case REPTOMANCER:
                if(flag(m,"firstMove")) { set(m,"firstMove",0); intent(m,2,"UNKNOWN"); }
                else {
                    if(r<33 && last(m,1)) r=33+ai.random(66);
                    if(r>=66 && last(m,3)) r=ai.random(65);
                    if(r>=66) attack(m,3,1);
                    else if(r>=33 && !twice(m,2) && allies(c.s,m)<4) intent(m,2,"UNKNOWN");
                    else show(m,1,"ATTACK_DEBUFF",d(m,0),2);
                }
                break;
            case REPULSOR:
                if(r<20 && !last(m,2)) attack(m,2,0);
                else intent(m,1,"DEBUFF");
                break;
            case SNAKE_DAGGER:
                if(flag(m,"firstMove")) { set(m,"firstMove",0); debuffAttack(m,1,0); }
                else attack(m,2,1);
                break;
            case SPIKER:
                if(value(m,"thornsCount")>5 || r<50 && !last(m,1)) attack(m,1,0);
                else intent(m,2,"BUFF");
                break;
            case SPIRE_GROWTH:
                boolean constrict=!c.player().has("Constricted") && !last(m,2);
                if(a>=17 && constrict) intent(m,2,"STRONG_DEBUFF");
                else if(r<50 && !twice(m,1)) attack(m,1,0);
                else if(constrict) intent(m,2,"STRONG_DEBUFF");
                else if(!twice(m,3)) attack(m,3,1);
                else attack(m,1,0);
                break;
            case TIME_EATER:
                if(m.hp<m.maxHp/2 && !flag(m,"usedHaste")) { set(m,"usedHaste",1); intent(m,5,"BUFF"); }
                else {
                    if(r<45 && twice(m,2)) r=50+ai.random(49);
                    if(r>=80 && last(m,3)) r=ai.random(74);
                    if(r<45) attack(m,2,0,3);
                    else if(r<80 && !last(m,4)) debuffAttack(m,4,1);
                    else if(r<80 && ai.chance(.66f)) attack(m,2,0,3);
                    else intent(m,3,"DEFEND_DEBUFF");
                }
                break;
            case TRANSIENT: show(m,1,"ATTACK",value(m,"startingDeathDmg")+10*value(m,"count"),1); break;
            case WRITHING_MASS: writhing(ai,m,r); break;
            default: c.fail("Unknown beyond move "+m.species);
        }
    }

    private static void nemesis(CombatRng ai,Unit m,int r) {
        int cd=m.vars.add("scytheCooldown",-1),v;
        if(flag(m,"firstMove")) { set(m,"firstMove",0); v=r<50?2:4; }
        else if(r<30) {
            if(!last(m,3) && cd<=0) v=3;
            else if(ai.nextBoolean()) v=twice(m,2)?4:2;
            else v=last(m,4)?2:4;
        } else if(r<65) {
            if(!twice(m,2)) v=2;
            else v=ai.nextBoolean() && cd<=0?3:4;
        } else if(!last(m,4)) v=4;
        else v=ai.nextBoolean() && cd<=0?3:2;
        if(v==2) attack(m,2,1,3);
        if(v==3) { attack(m,3,0); set(m,"scytheCooldown",2); }
        if(v==4) intent(m,4,"DEBUFF");
    }

    private static void writhing(CombatRng ai,Unit m,int r) {
        int v;
        if(flag(m,"firstMove")) {
            set(m,"firstMove",0);
            v=r<33?1:r<66?2:3;
        } else for(;;) {
            if(r<10) {
                if(!last(m,0)) { v=0; break; }
                r=10+ai.random(89);
            } else if(r<20) {
                if(!flag(m,"usedMegaDebuff") && !last(m,4)) { v=4; break; }
                if(ai.chance(.1f)) { v=0; break; }
                r=20+ai.random(79);
            } else if(r<40) {
                if(!last(m,3)) { v=3; break; }
                r=ai.chance(.4f)?ai.random(19):40+ai.random(59);
            } else if(r<70) {
                if(!last(m,1)) { v=1; break; }
                if(ai.chance(.3f)) { v=2; break; }
                r=ai.random(39);
            } else {
                if(!last(m,2)) { v=2; break; }
                r=ai.random(69);
            }
        }
        switch(v) {
            case 0: attack(m,0,0); break;
            case 1: attack(m,1,1,3); break;
            case 2: show(m,2,"ATTACK_DEFEND",d(m,2),1); break;
            case 3: debuffAttack(m,3,3); break;
            default: intent(m,4,"STRONG_DEBUFF");
        }
    }

    static boolean act(Combat c,Unit m) {
        int v=m.nextMove,a=c.s.ascension;
        switch(kind(m)) {
            case AWAKENED_ONE:
                if(v==1) hit(c,m,0);
                if(v==2) multi(c,m,1,4);
                if(v==3) { m.maxHp=a>=9?320:300; m.halfDead=false; m.hp=m.maxHp; }
                if(v==5) { set(m,"firstTurn",0); hit(c,m,2); }
                if(v==6) { hit(c,m,3); intoDraw(c,"Void",1,true); }
                if(v==8) multi(c,m,4,3);
                break;
            case DARKLING:
                if(v==1) multi(c,m,0,2);
                if(v==2) { c.gainBlock(m,12); if(a>=17) str(c,m,2); }
                if(v==3) hit(c,m,1);
                if(v==5) {
                    m.hp=m.maxHp/2; m.halfDead=false;
                    c.apply(m,"Life Link",-1);
                    ItemRules.onSpawn(c,m);
                }
                break;
            case DECA: case DONU:
                boolean deca=kind(m)==DECA;
                if(v==0) {
                    multi(c,m,0,2);
                    if(deca) discard(c,"Dazed",2);
                    set(m,"isAttacking",0);
                } else {
                    for(Unit u:c.s.enemies) if(u.alive()) {
                        if(deca) { c.gainBlock(u,16); if(a>=19) c.apply(u,"Plated Armor",3); }
                        else str(c,u,3);
                    }
                    set(m,"isAttacking",1);
                }
                break;
            case EXPLODER:
                m.vars.add("turnCount",1);
                if(v==1) hit(c,m,0);
                break;
            case GIANT_HEAD:
                if(v==1) weak(c,1);
                else hit(c,m,v==3?0:Math.min(7,1-value(m,"count")));
                break;
            case MAW:
                if(v==2) {
                    weak(c,value(m,"terrifyDur")); frail(c,value(m,"terrifyDur"));
                    set(m,"roared",1);
                }
                if(v==3) hit(c,m,0);
                if(v==4) str(c,m,value(m,"strUp"));
                if(v==5) multi(c,m,1,value(m,"turnCount")/2);
                break;
            case NEMESIS:
                if(v==2) multi(c,m,1,3);
                if(v==3) hit(c,m,0);
                if(v==4) discard(c,"Burn",a>=18?5:3);
                if(!c.s.ended && !m.has("Intangible")) c.apply(m,"Intangible",1);
                break;
            case ORB_WALKER:
                if(v==1) { hit(c,m,0); intoDraw(c,"Burn",1,true); discard(c,"Burn",1); }
                else hit(c,m,1);
                break;
            case REPTOMANCER:
                if(v==1) { multi(c,m,0,2); weak(c,1); }
                if(v==2) EnemySpawn.daggers(c,m);
                if(v==3) hit(c,m,1);
                break;
            case REPULSOR:
                if(v==1) intoDraw(c,"Dazed",value(m,"dazeAmt"),true);
                else hit(c,m,0);
                break;
            case SNAKE_DAGGER:
                if(v==1) { hit(c,m,0); discard(c,"Wound",1); }
                else {
                    hit(c,m,1);
                    // LoseHPAction follows the strike. It is never reached
                    // after that strike kills the player.
                    if(c.player().alive()) c.hit(m,m,m.hp,Combat.HP_LOSS);
                }
                break;
            case SPIKER:
                if(v==1) hit(c,m,0);
                else { m.vars.add("thornsCount",1); c.apply(m,"Thorns",2); }
                break;
            case SPIRE_GROWTH:
                if(v==2) c.debuff(c.player(),"Constricted",value(m,"constrictDmg")+(a>=17?2:0));
                else hit(c,m,v==1?0:1);
                break;
            case TIME_EATER:
                set(m,"firstTurn",0);
                if(v==2) multi(c,m,0,3);
                if(v==3) { c.gainBlock(m,20); vuln(c,1); weak(c,1); if(a>=19) frail(c,1); }
                if(v==4) {
                    hit(c,m,1);
                    if(!c.s.ended) c.debuff(c.player(),"Draw Reduction",1);
                    if(a>=19) discard(c,"Slimed",2);
                }
                if(v==5) {
                    EnemyRules.cleanse(c,m);
                    c.heal(m,m.maxHp/2-m.hp);
                    if(a>=19) c.gainBlock(m,d(m,1));
                }
                break;
            case TRANSIENT:
                hit(c,m,value(m,"count"));
                show(m,1,"ATTACK",value(m,"startingDeathDmg")+10*m.vars.add("count",1),1);
                return false;
            case WRITHING_MASS:
                if(v==0) hit(c,m,0);
                if(v==1) multi(c,m,1,3);
                if(v==2) { hit(c,m,2); if(c.player().alive()) c.gainBlock(m,d(m,2)); }
                if(v==3) {
                    hit(c,m,3);
                    weak(c,value(m,"normalDebuffAmt")); vuln(c,value(m,"normalDebuffAmt"));
                }
                if(v==4) {
                    set(m,"usedMegaDebuff",1);
                    if(ItemRules.obtainCurse(c)) {
                        c.s.vars.add("master.Parasite",1);
                        c.s.award(GrowthPolicy.Source.MASS,false);
                    }
                }
                break;
            default: c.fail("Unknown beyond action "+m.species);
        }
        return true;
    }
}
