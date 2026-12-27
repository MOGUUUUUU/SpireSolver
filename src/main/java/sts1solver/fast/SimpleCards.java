package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;

/** Additional card rules using the ordinary combat state. The hand-order
 * planner explores them without the basic-deck damage or draw bounds. */
public final class SimpleCards {
    private SimpleCards() {}

    // 50..53 belong to the hand selection rules in HandOrderKernel.
    public static final int BLIND=54, TRIP=55, DROPKICK=56, HEAVY_BLADE=57,
            HEEL_HOOK=58, OUTMANEUVER=59, TERROR=60, GO_FOR_THE_EYES=61,
            COMPILE_DRIVER=62, FEAR_NO_EVIL=63, INDIGNATION=64;

    public static int kind(String id) {
        switch(id) {
            case "Blind": return BLIND;
            case "Trip": return TRIP;
            case "Dropkick": return DROPKICK;
            case "Heavy Blade": return HEAVY_BLADE;
            case "Heel Hook": return HEEL_HOOK;
            case "Outmaneuver": return OUTMANEUVER;
            case "Terror": return TERROR;
            case "Go for the Eyes": return GO_FOR_THE_EYES;
            case "Compile Driver": return COMPILE_DRIVER;
            case "FearNoEvil": return FEAR_NO_EVIL;
            case "Indignation": return INDIGNATION;
            default: return 0;
        }
    }

    /** Two native use() implementations specify their amount directly. */
    public static int magic(int kind,boolean upgraded,int base) {
        if(kind==OUTMANEUVER) return upgraded?3:2;
        if(kind==TERROR) return 99;
        return base;
    }

    static boolean supports(int kind) { return kind>=BLIND && kind<=INDIGNATION; }

    private static boolean all(CombatKernel core,State s,int kind,int amount) {
        for(int i=0;i<core.in.enemies;i++)
            if(!CombatKernel.debuff(s,i,kind,amount)) return false;
        return true;
    }

    /** The caller has paid, removed the card from hand and dealt its attack.
     * Draw before discarding the played card, even across a shuffle. */
    static boolean finish(CombatKernel core,State from,State s,Card card,int id,int enemy) {
        switch(card.kind) {
            case BLIND: case TRIP:
                int debuff=card.kind==BLIND?NEUTRALIZE:BASH;
                if(!(card.aimed?CombatKernel.debuff(s,enemy,debuff,card.magic):
                        all(core,s,debuff,card.magic))) return false;
                break;
            case TERROR:
                // The card exhausts even when Artifact negates the power.
                return CombatKernel.debuff(s,enemy,BASH,card.magic);
            case HEAVY_BLADE: break;
            case DROPKICK: case HEEL_HOOK:
                if(s.hp==0) return true;
                // The trigger is tested before damage. Killing the marked
                // target in a group still grants the draw and energy.
                if((card.kind==DROPKICK?from.enemyVulnerable(enemy):from.enemyWeak(enemy))>0) {
                    s.energy++;
                    if(!core.draw(s,1)) return false;
                }
                break;
            case OUTMANEUVER:
                s.delayed+=card.magic; // Energized, distinct from EnergizedBlue.
                break;
            case GO_FOR_THE_EYES:
                if(from.intent.attacks[enemy]>0 && !CombatKernel.debuff(s,enemy,NEUTRALIZE,card.magic))
                    return false;
                break;
            case COMPILE_DRIVER:
                if(s.hp==0) return true;
                int types=0;
                for(int slots=s.orbs;slots!=0;slots>>>=2) types|=slots&3;
                // The input gate accepts only Lightning (1) and Frost (2).
                if(types!=0 && !core.draw(s,Integer.bitCount(types)*card.magic)) return false;
                break;
            case FEAR_NO_EVIL:
                if(from.intent.attacks[enemy]>0) s.stance=CALM;
                break;
            case INDIGNATION:
                if(s.stance==WRATH) {
                    if(!all(core,s,BASH,card.magic)) return false;
                } else {
                    if(s.stance==CALM) s.energy+=2;
                    s.stance=WRATH;
                }
                break;
            default: return false;
        }
        return core.finishCard(s,card,id);
    }
}
