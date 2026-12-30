package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.CardIndex.*;
import static sts1solver.fast.vanilla.CardOps.*;

final class CardSilent {
    private CardSilent() {}

    static void use(Combat c,Face f,Unit m) {
        State s=c.s;
        Unit p=s.player;
        int d=f.damage,b=f.block,k=f.magic;
        switch (f.kind) {
            case A_THOUSAND_CUTS: c.apply(p,"Thousand Cuts",k); break;
            case ACCURACY: c.apply(p,"Accuracy",k); break;
            case ACROBATICS: c.draw(k); discard(c,1); break;
            case ADRENALINE: c.energy(f.upgraded?2:1); c.draw(2); break;
            case AFTER_IMAGE: c.apply(p,"After Image",1); break;
            case ALCHEMIZE: ItemPotions.obtain(c,f); break;
            case ALL_OUT_ATTACK:
                c.attackAll(d);
                if (!c.battleEnding() && s.hand.n>0) c.discard(randomHand(s),true);
                break;
            case BACKFLIP: c.block(b); c.draw(2); break;
            case BACKSTAB: case ENDLESS_AGONY: case MASTERFUL_STAB: case SLICE: case STRIKE_G:
                c.attack(m,d); break;
            case BANE: {
                int amount=c.damage(d,m);
                c.hit(p,m,amount,Combat.NORMAL);
                // Envenom can poison the target between the two actions.
                if (m.alive() && m.has("Poison")) c.hit(p,m,amount,Combat.NORMAL);
                break;
            }
            case BLADE_DANCE: make(c,SHIV,false,k); break;
            case BLUR: c.block(b); c.apply(p,"Blur",1); break;
            case BOUNCING_FLASK: {
                Unit target=c.randomEnemy();
                for (int i=1;i<=k && target!=null && !s.ended;i++) {
                    Unit next=i<k?c.randomEnemy():null;
                    c.debuff(target,"Poison",3);
                    target=next;
                }
                break;
            }
            case BULLET_TIME:
                c.debuff(p,"No Draw",-1);
                for (int i=0;i<s.hand.n;i++) {
                    int serial=s.hand.a[i];
                    if (s.card(serial).turnCost>0) s.edit(serial).turnCost=0;
                }
                break;
            case BURST: c.apply(p,"Burst",k); break;
            case CALCULATED_GAMBLE: case STORM_OF_STEEL: {
                int n=s.hand.n;
                discard(c,n);
                if (f.kind==CALCULATED_GAMBLE) c.draw(n);
                else make(c,SHIV,f.upgraded,n);
                break;
            }
            case CALTROPS: c.apply(p,"Thorns",k); break;
            case CATALYST:
                if (m.has("Poison")) c.debuff(m,"Poison",m.power("Poison")*(f.upgraded?2:1));
                break;
            case CHOKE: c.attack(m,d); c.debuff(m,"Choked",k); break;
            case CLOAK_AND_DAGGER: c.block(b); make(c,SHIV,false,k); break;
            case CONCENTRATE: discard(c,k); c.energy(2); break;
            case CORPSE_EXPLOSION: c.debuff(m,"Poison",k); c.debuff(m,"CorpseExplosionPower",1); break;
            case CRIPPLING_POISON:
                for (Unit enemy:s.enemies) if (enemy.alive()) {
                    c.debuff(enemy,"Poison",k);
                    c.debuff(enemy,"Weakened",2);
                }
                break;
            case DAGGER_SPRAY: c.attackAllTimes(d,2); break;
            case DAGGER_THROW: c.attack(m,d); c.draw(1); discard(c,1); break;
            case DASH: c.block(b); c.attack(m,d); break;
            case DEADLY_POISON: c.debuff(m,"Poison",k); break;
            case DEFEND_G: case DEFLECT: c.block(b); break;
            case DIE_DIE_DIE: case GRAND_FINALE: c.attackAll(d); break;
            case DISTRACTION: generate(c,"SKILL",true); break;
            case DODGE_AND_ROLL: {
                int amount=c.blockAmount(b);
                c.block(b);
                if (amount>0) c.apply(p,"Next Turn Block",amount);
                else if (!p.has("Next Turn Block")) p.set("Next Turn Block",0);
                break;
            }
            case DOPPELGANGER: {
                int amount=x(c)+(f.upgraded?1:0);
                if (amount>0) { c.apply(p,"Energized",amount); c.apply(p,"Draw Card",amount); }
                break;
            }
            case ENVENOM: c.apply(p,"Envenom",1); break;
            case ESCAPE_PLAN:
                c.draw(1);
                if (s.drawn.n>0 && s.card(s.drawn.top()).type==Face.SKILL) c.block(b);
                break;
            case EVISCERATE: multi(c,m,d,3); break;
            case EXPERTISE: if (k>s.hand.n) c.draw(k-s.hand.n); break;
            case FINISHER: multi(c,m,d,s.attacks-1); break;
            case FLECHETTES: multi(c,m,d,count(s,s.hand,Face.SKILL)); break;
            case FLYING_KNEE: c.attack(m,d); c.apply(p,"Energized",1); break;
            case FOOTWORK: c.apply(p,"Dexterity",k); break;
            case GLASS_KNIFE: multi(c,m,d,2); modifyDamage(s,f,-2); break;
            case HEEL_HOOK: {
                boolean weak=m.has("Weakened");
                c.attack(m,d);
                if (weak) { c.energy(1); c.draw(1); }
                break;
            }
            case INFINITE_BLADES: c.apply(p,"Infinite Blades",1); break;
            case LEG_SWEEP: c.debuff(m,"Weakened",k); c.block(b); break;
            case MALAISE: {
                int amount=x(c)+(f.upgraded?1:0);
                if (amount>0) { c.debuff(m,"Strength",-amount); c.debuff(m,"Weakened",amount); }
                break;
            }
            case NEUTRALIZE: case SUCKER_PUNCH: c.attack(m,d); c.debuff(m,"Weakened",k); break;
            case NIGHTMARE:
                for (int serial:selectHand(c,1,false)) {
                    if (s.hand.n>1) { s.hand.remove(serial); s.hand.add(serial); }
                    // NightmarePower snapshots a stat-equivalent copy
                    // then resetAttributes clears the temporary price.
                    int occurrence=0;
                    while (p.has(CardRules.nightmareKey(occurrence))) occurrence++;
                    String key=CardRules.nightmareKey(occurrence);
                    int proto=s.copyCard(serial,false);
                    s.edit(proto).turnCost=s.card(proto).cost;
                    s.vars.put("card."+key,proto);
                    c.apply(p,key,k);
                }
                break;
            case NOXIOUS_FUMES: c.apply(p,"Noxious Fumes",k); break;
            case OUTMANEUVER: c.apply(p,"Energized",f.upgraded?3:2); break;
            case PHANTASMAL_KILLER: c.apply(p,"Phantasmal",1); break;
            case PIERCING_WAIL:
                for (Unit enemy:s.enemies) if (enemy.alive()) shackle(c,enemy,k);
                break;
            case POISONED_STAB: c.attack(m,d); c.debuff(m,"Poison",k); break;
            case PREDATOR: c.attack(m,d); c.apply(p,"Draw Card",2); break;
            case PREPARED: c.draw(k); discard(c,k); break;
            case QUICK_SLASH: c.attack(m,d); c.draw(1); break;
            case REFLEX: c.draw(k); break;
            case RIDDLE_WITH_HOLES: multi(c,m,d,5); break;
            case SETUP: putOnTop(c,true); break;
            case SKEWER: CardRules.queueX(c,m,d,x(c)); break;
            case SNEAKY_STRIKE: c.attack(m,d); if (s.discarded>0) c.energy(2); break;
            case SURVIVOR: c.block(b); discard(c,1); break;
            case TACTICIAN: break;
            case TERROR: c.debuff(m,"Vulnerable",99); break;
            case TOOLS_OF_THE_TRADE: c.apply(p,"Tools Of The Trade",1); break;
            case UNLOAD: {
                c.attack(m,d);
                if (!s.ended) {
                    int[] hand=s.hand.array();
                    for (int i=hand.length-1;i>=0;i--)
                        if (s.card(hand[i]).type!=Face.ATTACK) c.discard(hand[i],true);
                }
                break;
            }
            case WELL_LAID_PLANS: c.apply(p,"Retain Cards",k); break;
            case WRAITH_FORM: c.apply(p,"IntangiblePlayer",k); c.debuff(p,"Wraith Form v2",-1); break;
            default: c.fail("silent "+f.id);
        }
    }

    static void shackle(Combat c,Unit m,int k) {
        boolean artifact=m.has("Artifact");
        c.debuff(m,"Strength",-k);
        if (!artifact && m.alive()) c.apply(m,"Shackled",k);
    }
}
