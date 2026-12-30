package sts1solver.fast.vanilla;

import java.util.Random;

import static sts1solver.fast.vanilla.CardIndex.*;
import static sts1solver.fast.vanilla.CardOps.*;

final class CardColorless {
    private CardColorless() {}

    static void use(Combat c,Face f,Unit m) {
        State s=c.s;
        Unit p=s.player;
        int d=f.damage,b=f.block,k=f.magic;
        switch (f.kind) {
            case APOTHEOSIS:
                upgrade(s,s.hand); upgrade(s,s.draw); upgrade(s,s.discard); upgrade(s,s.exhaust);
                break;
            case APPARITION: c.apply(p,"IntangiblePlayer",1); break;
            case BANDAGE_UP: c.heal(k); break;
            case BITE: c.attack(m,d); c.heal(k); break;
            case BLIND: case TRIP: {
                String power=f.kind==BLIND?"Weakened":"Vulnerable";
                if (f.upgraded) allDebuff(c,power,k);
                else c.debuff(m,power,k);
                break;
            }
            case CHRYSALIS: case METAMORPHOSIS: {
                // Draw all generated IDs before consuming random insertion positions.
                int[] cards=new int[k];
                for (int i=0;i<k;i++) {
                    int id=c.generateBase(f.kind==CHRYSALIS?"SKILL":"ATTACK");
                    Face card=s.edit(id);
                    if (card.cost>0) card.cost=card.turnCost=0;
                    if (p.has("MasterRealityPower")) s.upgrade(id);
                    cards[i]=id;
                }
                for (int id:cards) c.addDraw(id,true);
                break;
            }
            case DARK_SHACKLES: CardSilent.shackle(c,m,k); break;
            case DEEP_BREATH:
                if (s.discard.n>0) { c.shuffleExplicit(true); c.shuffleDraw(); }
                c.draw(k);
                break;
            case DISCOVERY: CardWatcher.discover(c,"CLASS",true); break;
            case DRAMATIC_ENTRANCE: c.attackAll(d); break;
            case ENLIGHTENMENT:
                for (int i=0;i<s.hand.n;i++) {
                    int id=s.hand.a[i];
                    if (s.card(id).turnCost>1) s.edit(id).turnCost=1;
                    if (f.upgraded && s.card(id).cost>1) s.edit(id).cost=1;
                }
                break;
            case FINESSE: c.block(b); c.draw(1); break;
            case FLASH_OF_STEEL: c.attack(m,d); c.draw(1); break;
            case FORETHOUGHT:
                for (int id:selectHand(c,f.upgraded?10:1,f.upgraded)) {
                    s.hand.remove(id);
                    if (s.card(id).cost>0) s.edit(id).free=true;
                    c.addDraw(id,false);
                    s.draw.insert(0,s.draw.pop());
                }
                break;
            case GOOD_INSTINCTS: case SAFETY: c.block(b); break;
            case HAND_OF_GREED: case RITUAL_DAGGER:
                c.attack(m,d);
                if (m.hp<=0 && !m.halfDead && !m.minion && !m.has("Minion")) {
                    if (f.kind==HAND_OF_GREED) c.gainGold(k,GrowthPolicy.Source.GREED,f.upgraded);
                    else increaseMisc(s,f,k);
                }
                break;
            case IMPATIENCE: if (count(s,s.hand,Face.ATTACK)==0) c.draw(k); break;
            case JAX: c.loseHp(3); c.apply(p,"Strength",k); break;
            case JACK_OF_ALL_TRADES: for (int i=0;i<k;i++) generate(c,"COLORLESS",false); break;
            case MADNESS: madness(c); break;
            case MAGNETISM: c.apply(p,"Magnetism",k); break;
            case MASTER_OF_STRATEGY: c.draw(k); break;
            case MAYHEM: c.apply(p,"Mayhem",k); break;
            case MIND_BLAST: c.attack(m,c.auto?s.card(f.serial).damage:s.draw.n); break;
            case PANACEA: c.apply(p,"Artifact",k); break;
            case PANACHE:
                s.vars.add("card.panache",k);
                if (!p.has("Panache")) c.apply(p,"Panache",5);
                break;
            case PANIC_BUTTON: c.block(b); c.debuff(p,"NoBlockPower",k); break;
            case PURITY: exhaust(c,k,true); break;
            case SADISTIC_NATURE: c.apply(p,"Sadistic",k); break;
            case SECRET_TECHNIQUE: case SECRET_WEAPON: case VIOLENCE:
                fromDeck(c,f.kind==SECRET_TECHNIQUE?Face.SKILL:Face.ATTACK,f.kind==VIOLENCE?k:0);
                break;
            case SWIFT_STRIKE: case SHIV: case SMITE: case THROUGH_VIOLENCE: c.attack(m,d); break;
            case THE_BOMB: {
                int next=s.vars.get("card.bombIndex");
                String power="TheBomb"+next;
                while (p.has(power)) power="TheBomb"+(++next);
                s.vars.put("card.bombIndex",next+1);
                s.vars.put("card."+power,k);
                c.apply(p,power,3);
                break;
            }
            case THINKING_AHEAD: c.draw(2); putOnTop(c,false); break;
            case TRANSMUTATION: {
                int count=Math.max(c.x,s.energy)+(s.relic("Chemical X")?2:0);
                for (int i=count;i>0;i--) {
                    int id=c.generate("COLORLESS");
                    if (f.upgraded && canUpgrade(s.card(id))) s.upgrade(id);
                    if (s.card(id).turnCost>0) s.edit(id).turnCost=0;
                    CardRules.queueCreation(c,id);
                }
                break;
            }
            case BECOME_ALMIGHTY: c.apply(p,"Strength",k); break;
            case FAME_AND_FORTUNE: c.gainGold(k,GrowthPolicy.Source.WISH,f.upgraded); break;
            case LIVE_FOREVER: c.apply(p,"Plated Armor",k); break;
            case BETA: c.addDraw(c.create(id(OMEGA),false),true); break;
            case EXPUNGER: multi(c,m,d,k); break;
            case INSIGHT: c.draw(k); break;
            case MIRACLE: c.energy(f.upgraded?2:1); break;
            case OMEGA: c.apply(p,"OmegaPower",k); break;
            // Direct status/curse play via Medical Kit or Blue Candle does not
            // use the automatic end-of-turn branch of Burn, Regret, etc.
            case BURN: case DAZED: case SLIMED: case VOID_CARD: case WOUND:
            case ASCENDERS_BANE: case CLUMSY: case CURSE_OF_THE_BELL: case DECAY:
            case DOUBT: case INJURY: case NECRONOMICURSE: case NORMALITY: case PAIN:
            case PARASITE: case PRIDE: case REGRET: case SHAME: case WRITHE: break;
            default: c.fail("colorless "+f.id);
        }
    }

    private static void upgrade(State s,Pile pile) {
        for (int i=0;i<pile.n;i++) {
            int serial=pile.a[i];
            if (canUpgrade(s.card(serial))) {
                s.upgrade(serial);
                if (pile==s.exhaust) s.edit(serial).turnCost=s.card(serial).cost;
                CardRules.refreshCard(s,s.card(serial),pile==s.hand);
            }
        }
    }

    private static void madness(Combat c) {
        State s=c.s;
        boolean turn=false,base=false;
        for (int i=0;i<s.hand.n;i++) {
            Face h=s.card(s.hand.a[i]);
            turn|=h.turnCost>0;
            base|=h.cost>0;
        }
        if (!turn && !base) return;
        // The game samples from all physical slots, including ineligible cards.
        for (;;) {
            int serial=s.hand.a[s.cardRandom.random(s.hand.n-1)];
            Face h=s.card(serial);
            if ((turn?h.turnCost:h.cost)>0) {
                h=s.edit(serial);
                h.cost=h.turnCost=0;
                return;
            }
        }
    }

    private static void fromDeck(Combat c,int type,int randomCount) {
        State s=c.s;
        Pile pool=new Pile();
        for (int i=0;i<s.draw.n;i++) {
            int id=s.draw.a[i];
            if (s.card(id).type==type) pool.insert(pool.n==0?0:s.cardRandom.random(pool.n-1),id);
        }
        if (randomCount==0) {
            for (int id:grid(c,pool,1)) if (s.draw.remove(id)) c.addHand(id);
            return;
        }
        // Violence shuffles this temporary group afresh before each pick.
        Random random=new Random(0);
        while (randomCount-->0 && pool.n>0) {
            random.setSeed(s.shuffle.randomLong());
            for (int i=pool.n;i>1;i--) {
                int j=random.nextInt(i),v=pool.a[j];
                pool.a[j]=pool.a[i-1];
                pool.a[i-1]=v;
            }
            int serial=pool.take(0);
            if (s.draw.remove(serial)) c.addHand(serial);
        }
    }
}
