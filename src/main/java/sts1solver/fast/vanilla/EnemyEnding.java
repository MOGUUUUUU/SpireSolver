package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.EnemyCatalog.*;
import static sts1solver.fast.vanilla.EnemyOps.*;

/** Act IV. Each roll consumes the initial 0..99 draw even for actions
 * determined solely by the move counter and an extra coin toss. */
final class EnemyEnding {
    private EnemyEnding() {}

    static void choose(Combat c,Unit m) {
        int t=value(m,"moveCount")%3;
        switch(kind(m)) {
            case CORRUPT_HEART:
                if(flag(m,"isFirstMove")) {
                    intent(m,3,"STRONG_DEBUFF");
                    set(m,"isFirstMove",0);
                    return;
                }
                if(t==2) intent(m,4,"BUFF");
                else if(t==0?c.s.ai.nextBoolean():last(m,2)) attack(m,1,1,value(m,"bloodHitCount"));
                else attack(m,2,0);
                break;
            case SPIRE_SHIELD:
                if(t==2) show(m,3,"ATTACK_DEFEND",d(m,1),1);
                else if(t==0?c.s.ai.nextBoolean():last(m,1)) intent(m,2,"DEFEND");
                else debuffAttack(m,1,0);
                break;
            case SPIRE_SPEAR:
                if(t==1) attack(m,3,1,value(m,"skewerCount"));
                else if(t==0?last(m,1):c.s.ai.nextBoolean()) intent(m,2,"BUFF");
                else show(m,1,"ATTACK_DEBUFF",d(m,0),2);
                break;
            default: c.fail("Unknown ending move "+m.species);
        }
        m.vars.add("moveCount",1);
    }

    private static void heart(Combat c,Unit m,int move) {
        switch(move) {
            case 1: multi(c,m,1,value(m,"bloodHitCount")); break;
            case 2: hit(c,m,0); break;
            case 3:
                vuln(c,2);
                weak(c,2);
                frail(c,2);
                intoDraw(c,"Dazed",1,true);
                intoDraw(c,"Slimed",1,true);
                intoDraw(c,"Wound",1,true);
                intoDraw(c,"Burn",1,true);
                intoDraw(c,"Void",1,true);
                break;
            case 4:
                str(c,m,2-Math.min(0,m.power("Strength")));
                switch(value(m,"buffCount")) {
                    case 0: c.apply(m,"Artifact",2); break;
                    case 1: c.apply(m,"BeatOfDeath",1); break;
                    case 2: c.apply(m,"Painful Stabs",-1); break;
                    case 3: str(c,m,10); break;
                    default: str(c,m,50);
                }
                m.vars.add("buffCount",1);
                break;
            default: c.fail("Heart move "+move);
        }
    }

    static boolean act(Combat c,Unit m) {
        int move=m.nextMove;
        boolean hard=c.s.ascension>=18;
        switch(kind(m)) {
            case CORRUPT_HEART: heart(c,m,move); break;
            case SPIRE_SHIELD:
                if(move==1) {
                    hit(c,m,0);
                    boolean focus=c.s.orbSlots>0 && c.s.ai.nextBoolean();
                    if(!c.s.ended) c.debuff(c.player(),focus?"Focus":"Strength",-1);
                } else if(move==2) {
                    for(Unit u:c.s.enemies) if(u.alive()) c.gainBlock(u,30);
                } else if(move==3) {
                    int block=hard?99:c.incoming(m,d(m,1));
                    hit(c,m,1);
                    // DeathScreen freezes the queue before GainBlockAction.
                    if(c.player().alive()) c.gainBlock(m,block);
                } else c.fail("Shield move "+move);
                break;
            case SPIRE_SPEAR:
                if(move==1) {
                    multi(c,m,0,2);
                    if(hard) intoDraw(c,"Burn",2,false);
                    else discard(c,"Burn",2);
                } else if(move==2) {
                    for(Unit u:c.s.enemies) if(u.alive()) str(c,u,2);
                } else if(move==3) multi(c,m,1,value(m,"skewerCount"));
                else c.fail("Spear move "+move);
                break;
            default: c.fail("Unknown ending enemy "+m.species);
        }
        return true;
    }
}
