package sts1solver.fast.vanilla;

import sts1solver.fast.CombatRng;
import sts1solver.fast.vanilla.ItemIndex.Potion;
import sts1solver.fast.vanilla.ItemIndex.Rarity;

/**
 * Read-only per-combat potion list and physical slot policies. Replacement
 * bottles use their own price and directive, even when the slot was forced.
 */
public final class ItemPool {
    private static final Potion[] ALL=Potion.values();
    public static final int COUNT=ALL.length;
    private final Potion[] pool;
    private final int common,uncommon;
    private final int[] policies,prices;
    private final int rarities;

    public ItemPool(String[] ids,int common,int uncommon,int[] policies,int[] prices) {
        if(common<0 || uncommon<0 || common+uncommon>100 ||
                policies.length!=prices.length || policies.length%COUNT!=0)
            throw new IllegalArgumentException("Malformed potion pool");
        this.common=common;
        this.uncommon=common+uncommon;
        this.policies=policies.clone();
        this.prices=prices.clone();
        pool=new Potion[ids.length];
        int mask=0;
        for(int i=0;i<ids.length;i++) {
            Potion p=ItemIndex.potion(ids[i]);
            if(p==null) throw new IllegalArgumentException("Unknown potion in pool: "+ids[i]);
            pool[i]=p;
            if(p!=Potion.FRUIT_JUICE) mask|=1<<p.rarity.ordinal();
        }
        rarities=mask;
    }

    // Convenience for detached fixtures. The live adapter imports the actual
    // PotionHelper list, including its order, rather than reconstructing it.
    public static ItemPool standard(int hero,int slots) {
        if(hero<0 || hero>=4 || slots<0) throw new IllegalArgumentException("Bad hero or belt");
        String[] ids=new String[COUNT-9];
        for(int i=0;i<ids.length;i++) ids[i]=ALL[i<3?hero*3+i:i+9].id;
        return new ItemPool(ids,65,25,new int[COUNT*slots],new int[COUNT*slots]);
    }

    public int size() { return pool.length; }
    public Potion get(int i) { return pool[i]; }
    public int policy(int slot,Potion p) { return policies[slot*COUNT+p.ordinal()]; }
    public int price(int slot,Potion p) { return prices[slot*COUNT+p.ordinal()]; }

    boolean ready(CombatRng random) {
        if(random==null || random.counter()<0 || (random.first()|random.second())==0) return false;
        int required=(common>0?1<<Rarity.COMMON.ordinal():0) |
                (uncommon>common?1<<Rarity.UNCOMMON.ordinal():0) |
                (uncommon<100?1<<Rarity.RARE.ordinal():0);
        return (rarities&required)==required;
    }

    /** Alchemize and Entropic Brew both call returnRandomPotion(true).
     * The first candidate is always consumed and discarded. Subsequent
     * candidates are rejected until the rarity matches and the item is
     * not Fruit Juice. Every draw advances the actual STS1 potion stream.
     */
    public Potion generate(CombatRng random) {
        if(!ready(random)) throw new IllegalStateException("Incomplete potion pool or unavailable RNG");
        int roll=random.random(99);
        Rarity rarity=roll<common?Rarity.COMMON:roll<uncommon?Rarity.UNCOMMON:Rarity.RARE;
        random.random(pool.length-1);
        for(;;) {
            Potion potion=pool[random.random(pool.length-1)];
            if(potion.rarity==rarity && potion!=Potion.FRUIT_JUICE) return potion;
        }
    }
}
