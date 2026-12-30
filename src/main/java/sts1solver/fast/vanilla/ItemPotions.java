package sts1solver.fast.vanilla;

import sts1solver.fast.vanilla.ItemIndex.Potion;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;

/** Numerical equivalents of stock potion uses and their queued actions. */
final class ItemPotions {
    private ItemPotions() {}

    static boolean canDrink(Combat c,int slot) {
        State s=c.s;
        if(s.ended || !s.playerTurn || slot<0 || slot>=s.potions.length || s.policy[slot]<0) return false;
        Potion p=ItemIndex.potion(s.potions[slot]);
        if(p==null || p==Potion.FAIRY_POTION) return false;
        if(p==Potion.SMOKE_BOMB)
            for(Unit m:s.enemies) if(m.boss || m.has("BackAttack")) return false;
        return true;
    }

    static void drink(Combat c,int slot,Unit target) {
        State s=c.s;
        Unit player=s.player;
        Potion p=ItemIndex.potion(s.potions[slot]);
        int n=s.potency[slot];
        // The real popup destroys the bottle after use() enqueues its actions
        // but before the first action executes. In particular Distilled Chaos
        // can play Alchemize and immediately refill this very slot.
        s.potions[slot]=null;
        s.brewed&=~(1<<slot); s.brewedPlus&=~(1<<slot);
        s.potency[slot]=s.price[slot]=s.policy[slot]=0;
        switch(p) {
            case BLOOD_POTION: c.heal((int)(player.maxHp*(n/100f))); break;
            case ELIXIR:
                if(s.hand.n>0) {
                    int[] selected=c.choose("HAND",s.hand.array(),0,s.hand.n);
                    // The selection screen has already removed the entire
                    // selection before the first card triggers its relics.
                    for(int serial:selected) s.hand.remove(serial);
                    c.batchExhaust=true;
                    try {
                        for(int serial:selected) c.exhaust(serial);
                        c.flushTop();
                    } finally { c.batchExhaust=false; }
                }
                afterDrink(c);
                CardRules.afterDrawAction(c);
                return;
            case HEART_OF_IRON: c.apply(player,"Metallicize",n); break;
            case POISON_POTION: debuffPotion(c,target,"Poison",n); return;
            case CUNNING_POTION:
                for(int i=0;i<n;i++) c.addCreatedHand(c.create("Shiv",true));
                break;
            case GHOST_IN_AJAR: c.apply(player,"IntangiblePlayer",n); break;
            case FOCUS_POTION: c.apply(player,"Focus",n); break;
            case POTION_OF_CAPACITY: c.addSlots(n); break;
            case ESSENCE_OF_DARKNESS:
                for(int i=0,count=s.orbSlots*n;i<count;i++) c.channel("Dark");
                break;
            case BOTTLED_MIRACLE:
                for(int i=0;i<n;i++) c.addCreatedHand(c.create("Miracle",false));
                break;
            case STANCE_POTION:
                int[] options={c.option("Wrath"),c.option("Calm")};
                c.stance(s.card(c.choose("REWARD",options,1,1)[0]).id);
                break;
            case AMBROSIA: c.stance("Divinity"); break;
            case BLOCK_POTION: c.gainBlock(player,n); break;
            case DEXTERITY_POTION: c.apply(player,"Dexterity",n); break;
            case ENERGY_POTION: c.energy(n); break;
            case EXPLOSIVE_POTION:
                // createDamageMatrix(n,true) is constant. Source is null,
                // even though the native DamageType is NORMAL.
                c.hitAll(null,n,Combat.NORMAL);
                break;
            case FIRE_POTION: {
                boolean was=c.deferring;
                c.deferring=true;
                try { c.hit(player,target,n,Combat.THORNS); }
                finally { c.deferring=was; }
                afterDrink(c);
                c.settleQueue();
                return;
            }
            case STRENGTH_POTION: c.apply(player,"Strength",n); break;
            case SWIFT_POTION: c.draw(n); break;
            case WEAKEN_POTION: debuffPotion(c,target,"Weakened",n); return;
            case FEAR_POTION: debuffPotion(c,target,"Vulnerable",n); return;
            case ATTACK_POTION: discover(c,"ATTACK",n); break;
            case SKILL_POTION: discover(c,"SKILL",n); break;
            case POWER_POTION: discover(c,"POWER",n); break;
            case COLORLESS_POTION: discover(c,"COLORLESS",n); break;
            case STEROID_POTION: c.apply(player,"Strength",n); c.debuff(player,"Flex",n); break;
            case SPEED_POTION: c.apply(player,"Dexterity",n); c.debuff(player,"DexLoss",n); break;
            case BLESSING_OF_THE_FORGE:
                for(int i=0;i<s.hand.n;i++) {
                    int id=s.hand.a[i];
                    if(CardIndex.canUpgrade(s.card(id))) s.upgrade(id);
                }
                break;
            case REGEN_POTION: c.apply(player,"Regeneration",n); break;
            case ANCIENT_POTION: c.apply(player,"Artifact",n); break;
            case LIQUID_BRONZE: c.apply(player,"Thorns",n); break;
            case GAMBLERS_BREW: gamble(c); break;
            case ESSENCE_OF_STEEL: c.apply(player,"Plated Armor",n); break;
            case DUPLICATION_POTION: c.apply(player,"DuplicationPower",n); break;
            case DISTILLED_CHAOS_POTION: chaos(c,n); return;
            case LIQUID_MEMORIES: memories(c,n); break;
            case CULTIST_POTION: c.apply(player,"Ritual",n); break;
            case FRUIT_JUICE: c.maxHp(n); break;
            case SNECKO_OIL: {
                boolean prior=c.holdDraw;
                c.holdDraw=true;
                try { c.draw(n); }
                finally { c.holdDraw=prior; }
                if(!s.ended) randomize(s);
                afterDrink(c);
                if(!prior) CardRules.afterDrawAction(c);
                return;
            }
            case SMOKE_BOMB: s.escaped=s.ended=true; break;
            case ENTROPIC_BREW:
                // This loop uses the physical belt length, even with Sacred
                // Bark or a partially occupied belt. Full slots still roll.
                for(int i=0;i<s.potions.length;i++) obtain(c,null);
                break;
            case FAIRY_POTION: default: c.fail("Not a manually usable potion: "+p);
        }
        afterDrink(c);
    }

    private static void debuffPotion(Combat c,Unit target,String power,int n) {
        boolean was=c.deferring;
        c.deferring=true;
        try { c.debuff(target,power,n); }
        finally { c.deferring=was; }
        afterDrink(c);
        c.settleQueue();
    }

    private static void afterDrink(Combat c) {
        if(c.s.player.hp>0 && c.s.relic(TOY_ORNITHOPTER.id)) c.heal(5);
    }

    static void obtain(Combat c,Face source) {
        State s=c.s;
        ItemPool pool=s.itemPool;
        if(pool==null || !pool.ready(s.potionRng)) c.fail("Missing potion pool or stream");
        Potion p=pool.generate(s.potionRng);
        if(s.relic(SOZU.id)) return;
        for(int i=0;i<s.potions.length;i++) if(s.potions[i]==null) {
            s.potions[i]=p.id;
            if(source!=null) {
                s.brewed|=1<<i;
                if(source.upgraded) s.brewedPlus|=1<<i;
            }
            s.potency[i]=p.potency(s.potions.length,s.relic(SACRED_BARK.id));
            s.policy[i]=pool.policy(i,p);
            s.price[i]=pool.price(i,p);
            return;
        }
    }

    private static void chaos(Combat c,int count) {
        State s=c.s;
        // use() rolls every target first. All the PlayTopCardActions and
        // UnlimboActions finish before GameActionManager reads cardQueue.
        // Draw-on-play and a kill therefore cannot replace a queued card.
        Unit[] targets=new Unit[count];
        for(int i=0;i<count;i++) targets[i]=c.randomEnemy();
        boolean prior=c.drawing;
        c.drawing=true;
        try {
            for(Unit target:targets) CardOps.queueTop(c,target,false);
        } finally { c.drawing=prior; }
        // Toy Ornithopter queues HealAction immediately after the potion's
        // actions. It runs before cardQueue can start playing the cards.
        afterDrink(c);
        // A Melange scry goes behind all the PlayTopCardActions, but is
        // still an action and runs before the first queued card is used.
        if(!prior) CardRules.afterDrawAction(c);
        c.playQueuedCards();
    }

    private static void randomize(State s) {
        for(int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if(f.cost<0) continue;
            int n=s.cardRandom.random(3);
            // An equal roll preserves an existing this-turn discount.
            if(f.cost!=n) {
                f=s.edit(f.serial);
                f.cost=f.turnCost=n;
            }
        }
    }

    static void gamble(Combat c) {
        if(c.s.hand.n==0) return;
        int[] cards=c.choose("HAND",c.s.hand.array(),0,c.s.hand.n);
        if(cards.length==0) return;
        for(int id:cards) c.s.hand.remove(id);
        // GamblingChipAction puts its draw on top. Manual-discard
        // reactions such as Reflex and Tingsha are at the bottom.
        c.gambling=true;
        try { for(int id:cards) c.discard(id,true); }
        finally { c.gambling=false; }
        c.draw(cards.length);
        CardRules.flush(c);
    }

    private static void memories(Combat c,int n) {
        State s=c.s;
        if(s.discard.n==0 || n<=0) return;
        int[] chosen=s.discard.n<=n?s.discard.array():c.choose("GRID",s.discard.array(),n,n);
        for(int id:chosen) {
            if(s.hand.n>=10) break;
            s.discard.remove(id);
            if(s.card(id).turnCost>0) s.edit(id).turnCost=0;
            c.addHand(id);
        }
    }

    private static void discover(Combat c,String pool,int n) {
        State s=c.s;
        int selected=c.discovery(pool);
        for(int i=0;i<n;i++) {
            int id=c.create(s.card(selected).id,false);
            if(s.card(id).turnCost>0) s.edit(id).turnCost=0;
            // DiscoveryAction upgrades its copy. Both ShowCardAndAdd...
            // effects repeat that hook, observable on Searing Blow.
            if(s.player.has("MasterRealityPower")) s.upgrade(id);
            c.addCreatedHand(id);
        }
    }
}
