package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.CardIndex.*;
import static sts1solver.fast.vanilla.CardOps.*;

final class CardIronclad {
    private CardIronclad() {}

    static void use(Combat c,Face f,Unit m) {
        State s=c.s;
        Unit p=s.player;
        int d=f.damage,b=f.block,k=f.magic;
        switch (f.kind) {
            case ANGER: {
                c.attack(m,d);
                int copy=s.copyCard(f.serial,false);
                if (p.has("FreeAttackPower")) s.edit(copy).free=true;
                if (p.has("MasterRealityPower")) s.upgrade(copy);
                c.addDiscard(copy);
                break;
            }
            case ARMAMENTS: c.block(b); improve(c,f); break;
            case BARRICADE: c.apply(p,"Barricade",-1); break;
            case BASH: c.attack(m,d); c.debuff(m,"Vulnerable",k); break;
            case BATTLE_TRANCE:
                // The No Draw action is already queued before Evolve
                // appends draws caused by this batch of status cards.
                c.draw(k);
                c.debuff(p,"No Draw",-1);
                break;
            case BERSERK: c.debuff(p,"Vulnerable",k); c.apply(p,"Berserk",1); break;
            case BLOOD_FOR_BLOOD: case BLUDGEON: case CARNAGE: case CLASH:
            case SEARING_BLOW: case STRIKE_R: c.attack(m,d); break;
            case BLOODLETTING: c.loseHp(3); c.energy(k); break;
            case BODY_SLAM:
                if (f.damage!=p.block) s.edit(f.serial).damage=p.block;
                c.attack(m,p.block);
                break;
            case BRUTALITY: c.apply(p,"Brutality",1); break;
            case BURNING_PACT: exhaust(c,1,false); c.draw(k); break;
            case CLEAVE: c.attackAll(d); break;
            case CLOTHESLINE: c.attack(m,d); c.debuff(m,"Weakened",k); break;
            case COMBUST:
                s.vars.put("card.combust",s.vars.get("card.combust")+1);
                c.apply(p,"Combust",k);
                break;
            case CORRUPTION: c.apply(p,"Corruption",-1); break;
            case DARK_EMBRACE: c.apply(p,"Dark Embrace",1); break;
            case DEFEND_R: case GHOSTLY_ARMOR: case IMPERVIOUS: case SENTINEL: c.block(b); break;
            case DEMON_FORM: c.apply(p,"Demon Form",k); break;
            case DISARM: c.debuff(m,"Strength",-k); break;
            case DOUBLE_TAP: c.apply(p,"Double Tap",k); break;
            case DROPKICK: {
                boolean vulnerable=m.has("Vulnerable");
                c.attack(m,d);
                if (vulnerable) { c.energy(1); c.draw(1); }
                break;
            }
            case DUAL_WIELD: improve(c,f); break;
            case ENTRENCH: c.gainBlock(p,p.block); break;
            case EVOLVE: c.apply(p,"Evolve",k); break;
            case EXHUME: exhume(c); break;
            case FEED:
                c.attack(m,d);
                if (m.hp<=0 && !m.halfDead && !m.minion && !m.has("Minion")) {
                    c.maxHp(k);
                    s.award(GrowthPolicy.Source.FEED,f.upgraded);
                }
                break;
            case FEEL_NO_PAIN: c.apply(p,"Feel No Pain",k); break;
            case FIEND_FIRE: {
                int n=s.hand.n,damage=c.damage(d,m);
                // This variant of ExhaustAction has anyNumber set. The last
                // card still consumes a roll even when there is one slot.
                for (int i=0;i<n && s.hand.n>0 && !s.ended;i++)
                    c.exhaust(s.hand.a[s.cardRandom.random(s.hand.n-1)]);
                for (int i=0;i<n && m.alive() && !s.ended;i++) c.hit(p,m,damage,Combat.NORMAL);
                break;
            }
            case FIRE_BREATHING: c.apply(p,"Fire Breathing",k); break;
            case FLAME_BARRIER: c.block(b); c.apply(p,"Flame Barrier",k); break;
            case FLEX: c.apply(p,"Strength",k); c.debuff(p,"Flex",k); break;
            case HAVOC: havoc(c); break;
            case HEADBUTT:
                c.attack(m,d);
                if (c.battleEnding()) break;
                for (int serial:grid(c,s.discard,1)) if (s.discard.remove(serial)) c.addDraw(serial,false);
                break;
            case HEAVY_BLADE: c.attack(m,d,k); break;
            case HEMOKINESIS: {
                int amount=c.damage(d,m);
                c.loseHp(k);
                c.hit(p,m,amount,Combat.NORMAL);
                break;
            }
            case IMMOLATE: c.attackAll(d); c.addDiscard(c.create(id(BURN),false)); break;
            case INFERNAL_BLADE: generate(c,"ATTACK",true); break;
            case INFLAME: c.apply(p,"Strength",k); break;
            case INTIMIDATE: allDebuff(c,"Weakened",k); break;
            case IRON_WAVE: c.block(b); c.attack(m,d); break;
            case JUGGERNAUT: c.apply(p,"Juggernaut",k); break;
            case LIMIT_BREAK:
                if (p.has("Strength")) c.apply(p,"Strength",p.power("Strength"));
                break;
            case METALLICIZE: c.apply(p,"Metallicize",k); break;
            case OFFERING: c.loseHp(6); c.energy(2); c.draw(k); break;
            case PERFECTED_STRIKE:
                c.attack(m,d+k*((c.auto?0:1)+strikes(s,s.hand)+strikes(s,s.draw)+strikes(s,s.discard)));
                break;
            case POMMEL_STRIKE: c.attack(m,d); c.draw(k); break;
            case POWER_THROUGH: make(c,WOUND,false,2); c.block(b); break;
            case PUMMEL: multi(c,m,d,k); break;
            case RAGE: c.apply(p,"Rage",k); break;
            case RAMPAGE: c.attack(m,d); modifyDamage(s,f,k); break;
            case REAPER: {
                int heal=c.attackAll(d);
                if (heal>0) c.reap(heal);
                break;
            }
            case RECKLESS_CHARGE:
                c.attack(m,d);
                if (!s.ended) c.addDraw(c.create(id(DAZED),false),true);
                break;
            case RUPTURE: c.apply(p,"Rupture",k); break;
            case SECOND_WIND: case SEVER_SOUL: {
                int n=0;
                int[] hand=s.hand.array();
                for (int i=hand.length-1;i>=0;i--) if (s.card(hand[i]).type!=Face.ATTACK) {
                    // Second Wind queues all its blocks up front. A lethal
                    // Charon's Ashes cancels the remaining exhaust actions.
                    n++;
                    if (s.ended) continue;
                    c.exhaust(hand[i]);
                    // ExhaustSpecificCardAction clears both one-use flags
                    // after the move. Burning Pact's ExhaustAction does not.
                    if (s.card(hand[i]).free || s.card(hand[i]).exhaustOnce) {
                        Face moved=s.edit(hand[i]);
                        moved.exhaustOnce=moved.free=false;
                    }
                }
                if (f.kind==SEVER_SOUL) c.attack(m,d);
                else for (int i=0;i<n;i++) c.block(b);
                break;
            }
            case SEEING_RED: c.energy(2); break;
            case SHOCKWAVE:
                // Belt and Sadistic Nature enqueue reactions in target order.
                for (Unit enemy:s.enemies) if (enemy.alive()) {
                    c.debuff(enemy,"Weakened",k);
                    c.debuff(enemy,"Vulnerable",k);
                }
                break;
            case SHRUG_IT_OFF: c.block(b); c.draw(1); break;
            case SPOT_WEAKNESS: if (attacking(m)) c.apply(p,"Strength",k); break;
            case SWORD_BOOMERANG: scatter(c,d,k); break;
            case THUNDER_CLAP: c.attackAll(d); allDebuff(c,"Vulnerable",1); break;
            case TRUE_GRIT:
                c.block(b);
                if (f.upgraded) exhaust(c,1,false);
                else exhaustRandom(c,1);
                break;
            case TWIN_STRIKE: multi(c,m,d,2); break;
            case UPPERCUT: c.attack(m,d); c.debuff(m,"Weakened",k); c.debuff(m,"Vulnerable",k); break;
            case WARCRY: c.draw(k); putOnTop(c,false); break;
            case WHIRLWIND: CardRules.queueX(c,null,d,x(c)); break;
            case WILD_STRIKE:
                c.attack(m,d);
                if (!s.ended) c.addDraw(c.create(id(WOUND),false),true);
                break;
            default: c.fail("ironclad "+f.id);
        }
    }

    /** These two hand pickers hide ineligible cards and append them again only
     * if the choice screen opens. Auto-picking the sole match preserves its slot. */
    private static void improve(Combat c,Face f) {
        State s=c.s;
        Pile hand=s.hand;
        boolean armaments=f.kind==ARMAMENTS;
        if (armaments && f.upgraded) {
            for (int i=0;i<hand.n;i++) if (canUpgrade(s.card(hand.a[i]))) s.upgrade(hand.a[i]);
            return;
        }
        Pile eligible=new Pile(),rest=new Pile();
        for (int i=0;i<hand.n;i++) {
            Face h=s.card(hand.a[i]);
            boolean accept=armaments?canUpgrade(h):h.type==Face.ATTACK || h.type==Face.POWER;
            (accept?eligible:rest).add(h.serial);
        }
        if (eligible.n==0) return;
        int chosen=eligible.top();
        if (eligible.n>1) {
            hand.clear();
            for (int i=0;i<eligible.n;i++) hand.add(eligible.a[i]);
            chosen=c.choose("HAND",eligible.array(),1,1)[0];
            hand.remove(chosen);
            if (armaments) hand.add(chosen);
            for (int i=0;i<rest.n;i++) hand.add(rest.a[i]);
        }
        if (armaments) s.upgrade(chosen);
        else for (int i=f.magic+(eligible.n>1?1:0);i>0;i--) c.addCreatedHand(s.copyCard(chosen,false));
    }

    private static void exhume(Combat c) {
        State s=c.s;
        if (s.hand.n>=10 || s.exhaust.n==0) return;
        if (s.exhaust.n==1) {
            if (s.card(s.exhaust.top()).kind!=EXHUME) c.addHandExhumed(s.exhaust.pop());
            return;
        }
        Pile other=new Pile();
        for (int i=0;i<s.exhaust.n;) {
            if (s.card(s.exhaust.a[i]).kind==EXHUME) other.add(s.exhaust.take(i));
            else i++;
        }
        if (s.exhaust.n>0) {
            int pick=c.choose("GRID",s.exhaust.array(),1,1)[0];
            s.exhaust.remove(pick);
            c.addHandExhumed(pick);
        }
        for (int i=0;i<other.n;i++) s.exhaust.add(other.a[i]);
    }
}
