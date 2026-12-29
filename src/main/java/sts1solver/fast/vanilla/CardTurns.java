package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.CardIndex.*;
import static sts1solver.fast.vanilla.CardOps.*;

/** Turn-bound card effects. The counters live in State, including the
 * private second amounts of Deva Form, Combust and individual Bomb powers. */
final class CardTurns {
    private CardTurns() {}

    static void start(Combat c) {
        State s=c.s;
        Unit p=s.player;
        // A hit during the enemy turn can draw into the next hand. Eviscerate
        // resets at turn start even when that draw saw last turn's discards.
        for(int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if(f.kind==EVISCERATE && f.turnCost!=f.cost) s.edit(f.serial).turnCost=f.cost;
        }
        if (p.has("Panache")) p.set("Panache",5);
        if (p.has("DevaForm")) {
            c.energy(s.vars.get("card.deva"));
            s.vars.add("card.deva",p.power("DevaForm"));
        }
        if (p.has("Berserk")) c.energy(p.power("Berserk"));
        if (p.has("EnergyDownPower")) c.energy(-p.power("EnergyDownPower"));
        if (p.has("Phantasmal")) {
            c.apply(p,"Double Damage",1);
            p.reduce("Phantasmal",1);
        }
        if (p.has("WrathNextTurnPower")) {
            p.remove("WrathNextTurnPower");
            s.vars.put("card.entering",1);
            c.stance("Wrath");
            s.vars.remove("card.entering");
        }
        // Power listeners enqueue their effects in native insertion order.
        // Card generators choose their IDs while those actions are built,
        // before a Loop-triggered Lightning picks its target.
        for (int i=0;i<p.powers.n;i++) {
            int stacks=p.powers.values[i];
            String key=p.powers.keys[i];
            if (key.startsWith("Night Terror")) {
                int proto=s.vars.get("card."+key);
                if (proto==0) c.fail("missing nightmare card");
                for (int j=0;j<stacks;j++) c.addHand(s.copyCard(proto,false));
                continue;
            }
            switch (key) {
                case "Infinite Blades": make(c,SHIV,false,stacks); break;
                case "BattleHymn": make(c,SMITE,false,stacks); break;
                case "Creative AI": for (int j=0;j<stacks;j++) generate(c,"POWER",false); break;
                case "Hello": for (int j=0;j<stacks;j++) generate(c,"COMMON",false); break;
                case "Magnetism": for (int j=0;j<stacks;j++) generate(c,"COLORLESS",false); break;
                default: break;
            }
        }
        for (int i=0;p.has(CardRules.nightmareKey(i));i++) {
            String key=CardRules.nightmareKey(i);
            p.remove(key);
            s.vars.remove("card."+key);
        }
        for (int i=p.power("Loop");i>0 && s.orbCount>0 && !s.ended;i--) c.orbPassive(0);
        if (p.has("Bias")) c.debuff(p,"Focus",-p.power("Bias"));
        // LoseHPAction and Foresight are queued in power order. A lethal
        // Blasphemy stops both the remaining listeners and the normal draw.
        int death=p.powers.indexOf("EndTurnDeath"),scry=p.powers.indexOf("WireheadingPower");
        if (death>=0 && (scry<0 || death<scry)) {
            blasphemy(c);
            if (!p.alive()) return;
        }
        if (scry>=0) {
            if (s.draw.n==0 && s.discard.n>0) c.shuffle();
            c.scry(p.power("WireheadingPower"));
        }
        if (p.has("EndTurnDeath")) {
            blasphemy(c);
            if (!p.alive()) return;
        }
        // Collect triggers on energy recharge, after atStartOfTurn.
        if (p.has("Collect")) { make(c,MIRACLE,true,1); p.reduce("Collect",1); }
    }

    private static void blasphemy(Combat c) {
        c.player().remove("EndTurnDeath");
        c.loseHp(99999);
    }

    static void afterDraw(Combat c) {
        Unit p=c.player();
        // Mayhem creates a top-card action for each stack. Its random
        // targets are fixed when those actions are queued.
        int amount=p.power("Mayhem");
        Unit[] targets=amount==0?null:new Unit[amount];
        for (int i=0;i<amount;i++) targets[i]=c.randomEnemy();
        // The start-turn Mayhem wrapper adds its PlayTopCardActions
        // behind the powers already queued for after the regular draw.
        if (p.has("Demon Form")) c.apply(p,"Strength",p.power("Demon Form"));
        if (p.has("DevotionPower")) {
            c.s.vars.put("card.entering",1);
            c.apply(p,"Mantra",p.power("DevotionPower"));
            c.s.vars.remove("card.entering");
        }
        if (p.has("Noxious Fumes")) allDebuff(c,"Poison",p.power("Noxious Fumes"));
        if (p.has("Brutality")) {
            c.draw(p.power("Brutality"));
            c.loseHp(p.power("Brutality"));
            if (!p.alive()) return;
        }
        if (p.has("Tools Of The Trade")) {
            int tools=p.power("Tools Of The Trade");
            c.draw(tools);
            discard(c,tools);
        }
        if (amount>0) {
            // Each PlayTopCardAction reserves one card in the queue. A draw
            // from the first automatic play must not take the next one.
            int[] queued=new int[amount];
            for (int i=0;i<amount;i++) {
                if (c.s.draw.n==0 && c.s.discard.n>0) c.shuffle();
                if (c.s.draw.n==0) break;
                queued[i]=c.s.draw.pop();
                // PlayTopCardAction applies powers as it reserves each
                // card. Mind Blast remembers the pile size at this point.
                CardRules.refreshCard(c.s,c.s.card(queued[i]),false);
            }
            int queue=c.queueGeneration;
            for (int i=0;i<amount && queued[i]!=0 && !c.s.ended && queue==c.queueGeneration;i++) {
                c.s.vars.put("card.primed",queued[i]);
                c.playAuto(queued[i],targets[i],true,false);
                c.s.vars.remove("card.primed");
            }
        }
        if (c.s.vars.has("card.weave") || c.s.vars.has("card.flurry"))
            c.s.vars.put("card.returnReady",1);
    }

    static void end(Combat c,int[] hand,int queue) {
        State s=c.s;
        Unit p=s.player;
        if (p.has("LikeWaterPower") && "Calm".equals(s.stance)) c.gainBlock(p,p.power("LikeWaterPower"));
        // Pride creates an action outside the card queue. Regret stores
        // the original hand size even if its automatic play is cancelled.
        for (int serial:hand) {
            if (s.ended) return;
            Face f=s.card(serial);
            if (f.kind==PRIDE) { c.addDraw(c.create(id(PRIDE),false),false); continue; }
            if (f.kind==REGRET) s.edit(serial).magic=hand.length;
            if (queue!=c.queueGeneration) continue;
            switch (f.kind) {
                case REGRET: c.loseHp(hand.length); break;
                case BURN: case DECAY: c.hit(p,p,f.kind==BURN?f.magic:2,Combat.THORNS); break;
                case DOUBT: case SHAME: {
                    String id=f.kind==DOUBT?"Weakened":"Frail";
                    boolean existed=p.has(id);
                    if (c.debuff(p,id,1) && !existed) p.fresh.put(id,1);
                    break;
                }
                default: continue;
            }
            if (s.hand.remove(serial)) c.addDiscard(serial);
        }
        p.remove("Rage");
        p.remove("Rebound");
        if (p.has("Wraith Form v2")) c.debuff(p,"Dexterity",p.power("Wraith Form v2"));
        if (p.has("Combust")) {
            c.loseHp(Math.max(1,s.vars.get("card.combust")));
            if (!s.ended) splash(c,p.power("Combust"));
        }
        if (p.has("OmegaPower") && !s.ended) splash(c,p.power("OmegaPower"));
        for (int i=p.power("Study");i>0;i--) c.addDraw(c.create(id(INSIGHT),false),true);
        for (int i=0;i<p.powers.n && !s.ended;i++) {
            String key=p.powers.keys[i];
            if (!key.startsWith("TheBomb")) continue;
            if (p.power(key)>1) p.reduce(key,1);
            else {
                int damage=s.vars.get("card."+key);
                s.vars.remove("card."+key);
                p.remove(key);
                i--;
                splash(c,damage);
            }
        }
    }
}
