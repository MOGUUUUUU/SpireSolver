package sts1solver.fast.vanilla;

import sts1solver.fast.vanilla.ItemIndex.Potion;

/**
 * Independent beam preferences for unfinished positions. Only read the
 * resulting state: slot contents may change during combat and a queued
 * effect need not have come from a bottle. Never change legality, price
 * or the ordering of wins.
 */
enum PotionStrategy {
    SAVE, GROWTH, BURST;

    // In a separate pass explore sustained buffs without spending the
    // rest of the belt. This is a preference for initial slot choices,
    // never a restriction on using generated bottles or required slots.
    static int sustained(State root) {
        int mask=0;
        for(int i=0;i<root.potions.length;i++) {
            Potion p=ItemIndex.potion(root.potions[i]);
            if(root.policy[i]<0 || p==null) continue;
            switch(p) {
                case STRENGTH_POTION: case DEXTERITY_POTION: case FOCUS_POTION:
                case CULTIST_POTION: case HEART_OF_IRON: case ESSENCE_OF_STEEL:
                case LIQUID_BRONZE: case REGEN_POTION:
                    mask|=1<<i;
            }
        }
        return mask;
    }

    static long reserve(State s,int allowed) {
        return s.consumed>Integer.bitCount(s.used&(s.required|allowed))?-(1L<<30):0;
    }

    long bonus(State s,int left,boolean boundary) {
        if(this==SAVE) {
            // Prefer a full reserve in this pass. Count repeated spending
            // in a refilled slot, but exempt required drinks exactly once.
            return reserve(s,0);
        }
        if(this==GROWTH) return growth(s,left);
        // Reward damage already dealt more than estimated damage in hand.
        // A fresh turn has no expiring combo to cash in from the last one.
        return -16L*left+(boundary?0:13L*burst(s,left));
    }

    private static long growth(State s,int left) {
        Unit p=s.player;
        // A bounded estimate of future turns, roughly 16 enemy HP per
        // turn. A point of recurring block is worth about one HP per turn
        // (32 score units). Exclude buffs due to expire at turn end. If
        // Artifact prevented the loss, the increase really is permanent.
        int turns=Math.min(7,(left+15)/16);
        int strength=p.power("Strength")-p.power("Flex")+p.power("Shackled");
        int dexterity=p.power("Dexterity")-p.power("DexLoss");
        int focus=s.orbSlots==0?0:p.power("Focus");
        int repeat=p.power("Ritual")+p.power("Demon Form");
        int armor=p.power("Metallicize")+p.power("Plated Armor");
        long value=30L*turns*(strength+dexterity+focus);
        value+=15L*turns*(turns-1)*repeat+20L*turns*armor;
        int regen=p.power("Regeneration"),ticks=Math.min(turns,regen);
        int healing=ticks*(2*regen-ticks+1)/2;
        return value+24L*Math.min(healing,p.maxHp-p.hp);
    }

    /** Optimistic hand estimate, never a legality test. Discount competing
     * energy costs and avoid rewarding a multiplier with nothing to hit. */
    private static long burst(State s,int left) {
        Unit p=s.player;
        if(p.has("Entangled")) return 0;
        int strength=p.power("Strength"),strongest=0;
        long free=0,paid=0,cost=0;
        for(int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if(f.type!=Face.ATTACK || f.damage<0 || f.turnCost==-2) continue;
            int energy=f.free?0:f.turnCost<0?s.energy:f.turnCost;
            if(energy>s.energy) continue;
            int damage=Math.max(0,f.damage+strength);
            if(energy==0) free+=damage;
            else { paid+=damage; cost+=energy; }
            strongest=Math.max(strongest,damage);
        }
        long damage=free+(cost>s.energy?paid*s.energy/cost:paid);
        if(p.has("DuplicationPower") || p.has("Double Tap")) damage+=strongest;
        if(p.has("Weakened")) damage=damage*3/4;
        if(p.has("Double Damage")) damage*=2;
        if("Divinity".equals(s.stance)) damage*=3;
        else if("Wrath".equals(s.stance)) damage*=2;
        return Math.min(left,damage);
    }
}
