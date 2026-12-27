package sts1solver.fast.vanilla;

import sts1solver.fast.CombatRng;
import static sts1solver.fast.vanilla.EnemyCatalog.*;
import static sts1solver.fast.vanilla.EnemyOps.*;

/** City monsters and their summoned minions. */
final class EnemyCity {
    private EnemyCity() {}

    static void choose(Combat c,Unit m,int r) {
        int k=kind(m),a=c.s.ascension;
        boolean hard=a>=17;
        CombatRng ai=c.s.ai;
        switch(k) {
            case BANDIT_BEAR: intent(m,2,"STRONG_DEBUFF"); break;
            case BANDIT_LEADER: intent(m,2,"UNKNOWN"); break;
            case BANDIT_POINTY: attack(m,1,0,2); break;
            case BOOK_OF_STABBING:
                if(r<15?!last(m,2):twice(m,1)) {
                    attack(m,2,1);
                    if(a>=18) m.vars.add("stabCount",1);
                } else attack(m,1,0,m.vars.add("stabCount",1));
                break;
            case BRONZE_AUTOMATON:
                if(flag(m,"firstTurn")) { intent(m,4,"UNKNOWN"); set(m,"firstTurn",0); }
                else if(value(m,"numTurns")==4) { attack(m,2,1); set(m,"numTurns",0); }
                else if(last(m,2)) {
                    if(a>=19) intent(m,5,"DEFEND_BUFF"); else intent(m,3,"STUN");
                } else {
                    if(last(m,3) || last(m,4) || last(m,5)) attack(m,1,0,2);
                    else intent(m,5,"DEFEND_BUFF");
                    m.vars.add("numTurns",1);
                }
                break;
            case BRONZE_ORB:
                if(!flag(m,"usedStasis") && r>=25) { intent(m,3,"STRONG_DEBUFF"); set(m,"usedStasis",1); }
                else if(r>=70 && !twice(m,2) || twice(m,1)) intent(m,2,"DEFEND");
                else attack(m,1,0);
                break;
            case BYRD:
                int move;
                if(flag(m,"firstMove")) { set(m,"firstMove",0); move=ai.chance(.375f)?6:1; }
                else if(!flag(m,"isFlying")) move=5;
                else if(r<50) move=!twice(m,1)?1:ai.chance(.4f)?3:6;
                else if(r<70) move=!last(m,3)?3:ai.chance(.375f)?6:1;
                else move=!last(m,6)?6:ai.chance(.2857f)?3:1;
                if(move==1) attack(m,1,0,value(m,"peckCount"));
                else if(move==6) intent(m,6,"BUFF");
                else attack(m,move,move==3?1:2);
                break;
            case CENTURION:
                if(r>=65 && !twice(m,2) && !twice(m,3) || twice(m,1)) {
                    if(allies(c.s,m)>0) intent(m,2,"DEFEND");
                    else attack(m,3,1,value(m,"furyHits"));
                } else attack(m,1,0);
                break;
            case CHAMP:
                int t=m.vars.add("numTurns",1);
                if(m.hp<m.maxHp/2 && !flag(m,"thresholdReached")) {
                    set(m,"thresholdReached",1); intent(m,7,"BUFF");
                } else if(!last(m,3) && prior(m)!=3 && flag(m,"thresholdReached")) attack(m,3,1,2);
                else if(t==4 && !flag(m,"thresholdReached")) { intent(m,6,"DEBUFF"); set(m,"numTurns",0); }
                else if(!last(m,2) && value(m,"forgeTimes")<value(m,"forgeThreshold") && r<=(a>=19?30:15)) {
                    m.vars.add("forgeTimes",1); intent(m,2,"DEFEND_BUFF");
                } else if(!last(m,5) && !last(m,2) && r<=30) intent(m,5,"BUFF");
                else if(!last(m,4) && r<=55 || last(m,1)) debuffAttack(m,4,2);
                else attack(m,1,0);
                break;
            case CHOSEN:
                if(!hard && flag(m,"firstTurn")) { set(m,"firstTurn",0); attack(m,5,2,2); }
                else if(!flag(m,"usedHex")) { set(m,"usedHex",1); intent(m,4,"STRONG_DEBUFF"); }
                else if(!last(m,3) && !last(m,2)) {
                    if(r<50) debuffAttack(m,3,1); else intent(m,2,"DEBUFF");
                } else if(r<40) attack(m,1,0);
                else attack(m,5,2,2);
                break;
            case GREMLIN_LEADER:
                int count=allies(c.s,m);
                if(count==0) move=(r<75?!last(m,2):last(m,4))?2:4;
                else if(count==1) {
                    // Rerolls are bounded ranges, with 80 included in both.
                    if(r<50 && last(m,2)) r=50+ai.random(49);
                    if(r>=80 && last(m,4)) {
                        do { r=ai.random(80); } while(r>=80);
                    }
                    move=r<50?2:r<80 && !last(m,3)?3:4;
                } else move=(r<66?!last(m,3):last(m,4))?3:4;
                if(move==2) intent(m,2,"UNKNOWN");
                else if(move==3) intent(m,3,"DEFEND_BUFF");
                else attack(m,4,0,3);
                break;
            case HEALER:
                int missing=0;
                for(Unit u:c.s.enemies) if(u.alive()) missing+=u.maxHp-u.hp;
                if(missing>(hard?20:15) && !twice(m,2)) intent(m,2,"BUFF");
                else if(r>=40 && !(hard?last(m,1):twice(m,1)) || twice(m,3)) debuffAttack(m,1,0);
                else intent(m,3,"BUFF");
                break;
            case MUGGER: case TORCH_HEAD: attack(m,1,0); break;
            case SHELLED_PARASITE:
                if(flag(m,"firstMove")) {
                    set(m,"firstMove",0);
                    move=hard?1:ai.nextBoolean()?2:3;
                } else {
                    if(r<20 && last(m,1)) r=20+ai.random(79);
                    move=r<20?1:(r<60?!twice(m,2):twice(m,3))?2:3;
                }
                if(move==1) debuffAttack(m,1,1);
                else if(move==2) attack(m,2,0,2);
                else show(m,3,"ATTACK_BUFF",d(m,2),1);
                break;
            case SNAKE_PLANT:
                if(r<65?!twice(m,1):last(m,2) || hard && prior(m)==2) attack(m,1,0,3);
                else intent(m,2,"STRONG_DEBUFF");
                break;
            case SNECKO:
                if(flag(m,"firstTurn")) { set(m,"firstTurn",0); intent(m,1,"STRONG_DEBUFF"); }
                else if(r<40 || twice(m,2)) debuffAttack(m,3,1);
                else attack(m,2,0);
                break;
            case SPHERIC_GUARDIAN:
                if(flag(m,"firstMove")) { set(m,"firstMove",0); intent(m,2,"DEFEND"); }
                else if(flag(m,"secondMove")) { set(m,"secondMove",0); debuffAttack(m,4,0); }
                else if(last(m,1)) show(m,3,"ATTACK_DEFEND",d(m,0),1);
                else attack(m,1,0,2);
                break;
            case TASKMASTER: show(m,2,"ATTACK_DEBUFF",7,1); break;
            case THE_COLLECTOR:
                if(flag(m,"initialSpawn")) intent(m,1,"UNKNOWN");
                else if(value(m,"turnsTaken")>=3 && !flag(m,"ultUsed")) intent(m,4,"STRONG_DEBUFF");
                else if(r<=25 && !last(m,5) && allies(c.s,m)<2) intent(m,5,"UNKNOWN");
                else if(r<=70 && !twice(m,2) || last(m,3)) attack(m,2,0);
                else intent(m,3,"DEFEND_BUFF");
                break;
            default: c.fail("Unknown city move "+m.species);
        }
    }

    static boolean act(Combat c,Unit m) {
        int k=kind(m),v=m.nextMove,a=c.s.ascension;
        switch(k) {
            case BANDIT_BEAR:
                if(v==2) c.debuff(c.player(),"Dexterity",value(m,"con_reduction"));
                else hit(c,m,v==1?0:1);
                if(!c.player().alive()) return false;
                if(v==3) { c.gainBlock(m,9); attack(m,1,0); }
                else show(m,3,"ATTACK_DEFEND",d(m,1),1);
                return false;
            case BANDIT_LEADER:
                if(v==3) {
                    hit(c,m,1); weak(c,value(m,"weakAmount"));
                    if(c.player().alive()) attack(m,1,0);
                }
                else {
                    if(v==1) hit(c,m,0);
                    if(!c.player().alive()) return false;
                    if(v==1 && a>=17 && !twice(m,1)) attack(m,1,0);
                    else debuffAttack(m,3,1);
                }
                return false;
            case BANDIT_POINTY:
                multi(c,m,0,2);
                if(c.player().alive()) attack(m,1,0,2);
                return false;
            case BOOK_OF_STABBING:
                if(v==1) multi(c,m,0,value(m,"stabCount")); else hit(c,m,1);
                break;
            case BRONZE_AUTOMATON:
                if(v==4) EnemySpawn.bronze(c);
                else if(v==1) multi(c,m,0,2);
                else if(v==5) { c.gainBlock(m,value(m,"blockAmt")); str(c,m,value(m,"strAmt")); }
                else if(v==2) hit(c,m,1);
                break;
            case BRONZE_ORB:
                if(v==1) hit(c,m,0);
                else if(v==3) stasis(c,m);
                else for(Unit u:c.s.enemies) if(kind(u)==BRONZE_AUTOMATON && u.alive()) {
                    c.gainBlock(u,12);
                    break;
                }
                break;
            case BYRD:
                if(v==1) multi(c,m,0,value(m,"peckCount"));
                if(v==3) hit(c,m,1);
                if(v==5) { hit(c,m,2); intent(m,2,"UNKNOWN"); return false; }
                if(v==2) {
                    set(m,"isFlying",1);
                    int flight=value(m,"flightAmt");
                    c.apply(m,"Flight",flight); set(m,"Flight.max",flight);
                }
                if(v==6) str(c,m,1);
                break;
            case CENTURION:
                if(v==1) hit(c,m,0);
                if(v==2) guardRandom(c,m,value(m,"blockAmount"));
                if(v==3) multi(c,m,1,value(m,"furyHits"));
                break;
            case CHAMP:
                set(m,"firstTurn",0);
                switch(v) {
                    case 1: hit(c,m,0); break;
                    case 2: c.gainBlock(m,value(m,"blockAmt")); c.apply(m,"Metallicize",value(m,"forgeAmt")); break;
                    case 3: multi(c,m,1,2); break;
                    case 4: hit(c,m,2); frail(c,2); vuln(c,2); break;
                    case 5: str(c,m,value(m,"strAmt")); break;
                    case 6: weak(c,2); vuln(c,2); break;
                    case 7: EnemyRules.cleanse(c,m); str(c,m,3*value(m,"strAmt")); break;
                    default: c.fail("Champ move");
                }
                break;
            case CHOSEN:
                if(v==1) hit(c,m,0);
                if(v==5) multi(c,m,2,2);
                if(v==2) { weak(c,3); str(c,m,3); }
                if(v==3) { hit(c,m,1); vuln(c,2); }
                if(v==4) c.debuff(c.player(),"Hex",1);
                break;
            case GREMLIN_LEADER:
                if(v==2) EnemySpawn.gremlins(c);
                else if(v==4) multi(c,m,0,3);
                else {
                    c.s.ai.random(2); // getEncourageQuote
                    for(Unit u:c.s.enemies) if(u.alive()) {
                        str(c,u,value(m,"strAmt"));
                        if(u!=m) c.gainBlock(u,value(m,"blockAmt"));
                    }
                }
                break;
            case HEALER:
                if(v==1) { hit(c,m,0); frail(c,2); }
                else for(Unit u:c.s.enemies) if(u.alive()) {
                    if(v==2) c.heal(u,value(m,"healAmt")); else str(c,u,value(m,"strAmt"));
                }
                break;
            case MUGGER: EnemyExordium.thief(c,m,true); return false;
            case SHELLED_PARASITE:
                if(v==1) { hit(c,m,1); frail(c,2); }
                if(v==2) multi(c,m,0,2);
                if(v==3) {
                    int lost=c.enemyAttack(m,d(m,2));
                    if(c.player().alive()) c.heal(m,lost);
                }
                if(v==4) debuffAttack(m,1,1);
                break;
            case SNAKE_PLANT:
                if(v==1) multi(c,m,0,3); else { frail(c,2); weak(c,2); }
                break;
            case SNECKO:
                if(v==1) c.debuff(c.player(),"Confusion",-1);
                if(v==2) hit(c,m,0);
                if(v==3) { hit(c,m,1); if(a>=17) weak(c,2); vuln(c,2); }
                break;
            case SPHERIC_GUARDIAN:
                if(v==1) multi(c,m,0,2);
                if(v==2) c.gainBlock(m,a>=17?35:25);
                if(v==3) { c.gainBlock(m,15); hit(c,m,0); }
                if(v==4) { hit(c,m,0); frail(c,5); }
                break;
            case TASKMASTER:
                hit(c,m,1); discard(c,"Wound",value(m,"woundCount"));
                if(a>=18) str(c,m,1);
                break;
            case THE_COLLECTOR:
                if(v==1 || v==5) { EnemySpawn.torches(c,m); set(m,"initialSpawn",0); }
                if(v==2) hit(c,m,0);
                if(v==3) {
                    c.gainBlock(m,value(m,"blockAmt")+(a>=19?5:0));
                    for(Unit u:c.s.enemies) if(u.alive()) str(c,u,value(m,"strAmt"));
                }
                if(v==4) {
                    int n=value(m,"megaDebuffAmt");
                    weak(c,n); vuln(c,n); frail(c,n);
                    set(m,"ultUsed",1);
                }
                m.vars.add("turnsTaken",1);
                break;
            case TORCH_HEAD:
                hit(c,m,0);
                if(!c.s.ended) attack(m,1,0);
                return false;
            default: c.fail("Unknown city action "+m.species);
        }
        return true;
    }

    private static void stasis(Combat c,Unit m) {
        Pile pile=c.s.draw.n>0?c.s.draw:c.s.discard;
        if(pile.n==0) return;
        int rank=0,count=0;
        for(int i=0;i<pile.n;i++) {
            int r=rarity(c.s.card(pile.a[i]));
            if(r>rank) { count=0; rank=r; }
            if(r==rank) count++;
        }
        int choice=c.s.cardRandom.random(count-1);
        // CardGroup.getRandomCard(rng, rarity) stable-sorts its filtered
        // candidates by cardID. The unfiltered fallback uses pile order.
        // Compute a candidate's rank without sorting or mutating the pile.
        int index=choice;
        if(rank>0) for(int i=0;i<pile.n;i++) {
            Face f=c.s.card(pile.a[i]);
            if(rarity(f)!=rank) continue;
            int prior=0;
            for(int j=0;j<pile.n && prior<=choice;j++) {
                Face other=c.s.card(pile.a[j]);
                if(rarity(other)!=rank) continue;
                int cmp=other.id.compareTo(f.id);
                if(cmp<0 || cmp==0 && j<i) prior++;
            }
            if(prior==choice) { index=i; break; }
        }
        int held=pile.take(index);
        // ApplyStasisAction checks both piles at the start of *each*
        // update. Removing the last card ends the action before the
        // later frame that queues ApplyPowerAction.
        if(c.s.draw.n==0 && c.s.discard.n==0) {
            c.s.limbo.insert(0,held);
            return;
        }
        set(m,"stasis",held);
        m.set("Stasis",-1);
    }
    private static int rarity(Face f) {
        switch(f.rarity) {
            case "RARE": return 3;
            case "UNCOMMON": return 2;
            case "COMMON": return 1;
            default: return 0;
        }
    }
}
