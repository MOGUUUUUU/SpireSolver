package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.CardIndex.*;
import static sts1solver.fast.vanilla.CardOps.*;

final class CardDefect {
    private CardDefect() {}
    private static final String[] ORBS={"Dark","Frost","Lightning","Plasma"};

    static void use(Combat c,Face f,Unit m) {
        State s=c.s;
        Unit p=s.player;
        int d=f.damage,b=f.block,k=f.magic;
        switch (f.kind) {
            case AGGREGATE: c.energy(s.draw.n/k); break;
            case ALL_FOR_ONE: {
                c.attack(m,d);
                // AllCostToHandAction queues the physical cards now.
                // Earlier actions (e.g. Ink Bottle) get hand space first.
                for (int i=0;i<s.discard.n;i++) {
                    int id=s.discard.a[i];
                    if (s.card(id).cost==0 || s.card(id).free) CardRules.queueReturn(c,id);
                }
                break;
            }
            case AMPLIFY: c.apply(p,"Amplify",k); break;
            case AUTO_SHIELDS: if (p.block==0) c.block(b); break;
            case BALL_LIGHTNING: attackAndChannel(c,m,d,"Lightning"); break;
            case BARRAGE: multi(c,m,d,s.orbCount); break;
            case BEAM_CELL: c.attack(m,d); c.debuff(m,"Vulnerable",k); break;
            case BIASED_COGNITION: c.apply(p,"Focus",k); c.debuff(p,"Bias",1); break;
            case BLIZZARD:
                CardRules.refreshCard(s,f,false);
                c.attackAll(s.card(f.serial).damage);
                break;
            case BOOT_SEQUENCE: case DEFEND_B: case FORCE_FIELD: case LEAP: c.block(b); break;
            case BUFFER: c.apply(p,"Buffer",k); break;
            case CAPACITOR: c.addSlots(k); break;
            case CHAOS: {
                // Both choices precede any random target consumed by channeling.
                int first=s.cardRandom.random(3),second=f.upgraded?s.cardRandom.random(3):-1;
                c.channel(ORBS[first]);
                if (second>=0) c.channel(ORBS[second]);
                break;
            }
            case CHILL: channel(c,"Frost",s.live()); break;
            case CLAW:
                c.attack(m,d);
                // GashAction visits this instance and the three piles,
                // excluding queued duplicates, which still hit at their
                // pre-attack strength.
                if (!f.purge) s.edit(f.serial).damage+=k;
                claws(s,s.hand,k); claws(s,s.draw,k); claws(s,s.discard,k);
                break;
            case COLD_SNAP: attackAndChannel(c,m,d,"Frost"); break;
            case COMPILE_DRIVER: {
                c.attack(m,d);
                int distinct=0;
                for (String orb:ORBS)
                    for (int i=0;i<s.orbCount;i++) if (orb.equals(s.orbs[i].id)) { distinct++; break; }
                if (distinct>0) c.draw(distinct);
                break;
            }
            case CONSERVE_BATTERY: c.block(b); c.apply(p,"EnergizedBlue",1); break;
            case CONSUME: c.apply(p,"Focus",k); c.addSlots(-1); break;
            case COOLHEADED: c.channel("Frost"); c.draw(k); break;
            case CORE_SURGE: c.attack(m,d); if (!s.ended) c.apply(p,"Artifact",k); break;
            case CREATIVE_AI: c.apply(p,"Creative AI",k); break;
            case DARKNESS:
                c.channel("Dark");
                if (f.upgraded) {
                    for (int i=0;i<s.orbCount;i++) if ("Dark".equals(s.orbs[i].id)) c.orbPassive(i);
                    if (s.relic("Cables") && s.orbCount>0 && "Dark".equals(s.orbs[0].id)) c.orbPassive(0);
                }
                break;
            case DEFRAGMENT: c.apply(p,"Focus",k); break;
            case DOOM_AND_GLOOM: c.attackAll(d); c.channel("Dark"); break;
            case DOUBLE_ENERGY: c.energy(s.energy); break;
            case DUALCAST: c.evoke(2); break;
            case ECHO_FORM: c.apply(p,"Echo Form",1); break;
            case ELECTRODYNAMICS: c.apply(p,"Electro",-1); channel(c,"Lightning",k); break;
            case EQUILIBRIUM: c.block(b); c.apply(p,"Equilibrium",k); break;
            case FTL: {
                int amount=c.damage(d,m);
                if (s.played-1<k) c.draw(1);
                c.hit(p,m,amount,Combat.NORMAL);
                break;
            }
            case FISSION: {
                int n=s.orbCount;
                if (f.upgraded) for (int i=0;i<n;i++) c.evoke(1);
                else {
                    for (int i=0;i<n;i++) s.orbs[i]=null;
                    s.orbCount=0;
                }
                if (n>0) { c.energy(n); c.draw(n); }
                break;
            }
            case FUSION: c.channel("Plasma"); break;
            case GENETIC_ALGORITHM: {
                increaseMisc(s,f,k);
                c.block(b);
                break;
            }
            case GLACIER: c.block(b); channel(c,"Frost",k); break;
            case GO_FOR_THE_EYES: c.attack(m,d); if (attacking(m)) c.debuff(m,"Weakened",k); break;
            case HEATSINKS: c.apply(p,"Heatsink",k); break;
            case HELLO_WORLD: c.apply(p,"Hello",1); break;
            case HOLOGRAM: c.block(b); fromPile(c,s.discard,1); break;
            case HYPERBEAM: c.attackAll(d); c.debuff(p,"Focus",-k); break;
            case LOCK_ON: c.attack(m,d); c.debuff(m,"Lockon",k); break;
            case LOOP: c.apply(p,"Loop",k); break;
            case MACHINE_LEARNING: c.apply(p,"Draw",k); break;
            case MELTER: m.block=0; c.attack(m,d); break;
            case METEOR_STRIKE: c.attack(m,d); channel(c,"Plasma",k); break;
            case MULTI_CAST: {
                if (s.orbCount==0) {
                    if (!c.auto && !f.free) c.energy(c.x);
                    break;
                }
                int times=x(c)+(f.upgraded?1:0);
                if (times>0) c.evoke(times);
                break;
            }
            case OVERCLOCK: c.draw(k); c.addDiscard(c.create(id(BURN),false)); break;
            case RAINBOW: c.channel("Lightning"); c.channel("Frost"); c.channel("Dark"); break;
            case REBOOT:
                c.shuffleExplicit(false);
                for (int i=0;i<s.hand.n;i++) {
                    int serial=s.hand.a[i];
                    if (s.card(serial).kind==STACK) s.edit(serial).shuffleBlock=s.discard.n;
                }
                if (s.discard.n==0) s.shuffle.randomLong();
                else c.shuffle(true);
                while (s.hand.n>0) c.addDraw(s.hand.take(s.cardRandom.random(s.hand.n-1)),false);
                c.shuffleDraw();
                c.draw(k);
                break;
            case REBOUND: c.attack(m,d); c.apply(p,"Rebound",1); break;
            case RECURSION:
                if (s.orbCount>0) {
                    Orb orb=s.orbs[0];
                    c.evoke(1);
                    c.channel(orb.id);
                    if (s.orbCount>0 && "Dark".equals(orb.id)) s.orbs[s.orbCount-1].value=orb.value;
                }
                break;
            case RECYCLE:
                for (int serial:selectHand(c,1,false)) {
                    int cost=s.card(serial).turnCost;
                    int energy=cost==-1?s.energy:Math.max(0,cost);
                    c.exhaust(serial);
                    c.energy(energy);
                }
                break;
            case REINFORCED_BODY: for (int i=x(c);i>0;i--) c.block(b); break;
            case REPROGRAM: c.debuff(p,"Focus",-k); c.apply(p,"Strength",k); c.apply(p,"Dexterity",k); break;
            case RIP_AND_TEAR: scatter(c,d,k); break;
            case SCRAPE:
                c.attack(m,d);
                c.draw(k);
                CardRules.refresh(c);
                for (int serial:s.drawn.array()) {
                    Face card=s.card(serial);
                    if (card.turnCost!=0 && !card.free && s.hand.indexOf(serial)>=0) c.discard(serial,true);
                }
                break;
            case SEEK: {
                int[] selected=s.draw.n<=k?s.draw.array():c.choose("GRID",sortedDraw(s),k,k);
                for (int serial:selected) if (s.draw.remove(serial)) c.addHand(serial);
                break;
            }
            case SELF_REPAIR: c.apply(p,"Repair",k); break;
            case SKIM: c.draw(k); break;
            case STACK: c.block(c.duplicate && f.uuid!=f.serial?b:s.discard.n+(f.upgraded?3:0)); break;
            case STATIC_DISCHARGE: c.apply(p,"StaticDischarge",k); break;
            case STEAM_BARRIER:
                c.block(b);
                // ModifyBlockAction subtracts from baseBlock but clamps
                // baseDamage. The latter is initially -1 on this skill.
                // GetAllInBattleInstances also sees queued Echo Form copies.
                for (int i=1;i<=s.count();i++) if (s.card(i).uuid==f.uuid) {
                    Face same=s.edit(i);
                    same.block--;
                    same.damage=Math.max(0,same.damage);
                }
                break;
            case STORM: c.apply(p,"Storm",k); break;
            case STREAMLINE:
                c.attack(m,d);
                for (int i=1;i<=s.count();i++) if (s.card(i).uuid==f.uuid) reduceCost(s.edit(i),k);
                break;
            case STRIKE_B: c.attack(m,d); break;
            case SUNDER:
                c.attack(m,d);
                if (m.hp<=0 && !m.halfDead) c.energy(3);
                break;
            case SWEEPING_BEAM: c.attackAll(d); c.draw(k); break;
            case TEMPEST: channel(c,"Lightning",x(c)+(f.upgraded?1:0)); break;
            case THUNDER_STRIKE:
                CardRules.refreshCard(s,f,false);
                scatter(c,d,s.card(f.serial).magic);
                break;
            case TURBO: c.energy(k); c.addDiscard(c.create(id(VOID_CARD),false)); break;
            case WHITE_NOISE: generate(c,"POWER",true); break;
            case ZAP: c.channel("Lightning"); break;
            default: c.fail("defect "+f.id);
        }
    }

    private static void attackAndChannel(Combat c,Unit m,int damage,String orb) {
        boolean plated=m.has("Plated Armor");
        int lost=c.attack(m,damage);
        if (c.s.ended) return;
        c.channel(orb);
        // PlatedArmorPower.wasHPLost appends ReducePowerAction after
        // the queued channel, refreshing the player's hand once more.
        if (plated && lost>0) c.s.vars.remove("card.cachedOrbs");
    }

    static void channel(Combat c,String id,int n) {
        for (int i=0;i<n && !c.s.ended;i++) c.channel(id);
    }

    private static void claws(State s,Pile p,int amount) {
        for (int i=0;i<p.n;i++) if (s.card(p.a[i]).kind==CLAW) s.edit(p.a[i]).damage+=amount;
    }
}
