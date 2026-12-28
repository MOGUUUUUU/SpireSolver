package sts1solver.fast.vanilla;

import java.util.Properties;

/** Immutable per-search prices for benefits retained beyond this encounter. */
public final class GrowthPolicy {
    public enum Source {
        FEED(CardIndex.FEED,"狂宴","生命上限"),
        LESSON(CardIndex.LESSON_LEARNED,"勤学精进","永久升级"),
        DAGGER(CardIndex.RITUAL_DAGGER,"仪式匕首","永久伤害"),
        GENETIC(CardIndex.GENETIC_ALGORITHM,"遗传算法","永久格挡"),
        GREED(CardIndex.HAND_OF_GREED,"贪婪之手","斩杀获金"),
        WISH(CardIndex.WISH,"许愿","选择金币"),
        ALCHEMY(CardIndex.ALCHEMIZE,"炼制药水","药水净增"),
        CLERIC(ItemIndex.Relic.FACE_OF_CLERIC,"牧师的脸","胜利加上限"),
        PERIAPT(ItemIndex.Relic.DARKSTONE_PERIAPT,"黑石护符","诅咒加上限"),
        FISH(ItemIndex.Relic.CERAMIC_FISH,"陶瓷小鱼","入牌组获金"),
        DOLL(ItemIndex.Relic.DU_VU_DOLL,"毒巫娃娃","诅咒加初始力量");

        public final String id,label,effect;
        public final int kind;
        Source(int kind,String label,String effect) {
            this.kind=kind; this.id=CardIndex.id(kind); this.label=label; this.effect=effect;
        }
        Source(ItemIndex.Relic relic,String label,String effect) {
            this.kind=0; this.id=relic.id; this.label=label; this.effect=effect;
        }
        public boolean card() { return kind!=0; }
        public String key(boolean plus) { return "growth."+name()+(plus?".plus":""); }
    }
    public static final GrowthPolicy DEFAULT=new GrowthPolicy(new Properties());
    private final int[] prices;

    public GrowthPolicy(Properties p) {
        prices=new int[2*Source.values().length];
        for(Source source:Source.values()) {
            prices[2*source.ordinal()]=read(p,source.key(false),2);
            if(source.card()) prices[2*source.ordinal()+1]=read(p,source.key(true),3);
        }
    }
    private static int read(Properties p,String key,int fallback) {
        try { return Math.max(0,Math.min(99,Integer.parseInt(p.getProperty(key)))); }
        catch(NumberFormatException ignored) { return fallback; }
    }
    public void save(Properties p) {
        for(Source source:Source.values()) {
            p.setProperty(source.key(false),""+hp(source,false));
            if(source.card()) p.setProperty(source.key(true),""+hp(source,true));
        }
    }
    public int hp(Source source,boolean plus) {
        return prices[2*source.ordinal()+(plus && source.card()?1:0)];
    }
    public GrowthPolicy with(String key,int value) {
        Properties p=new Properties();
        save(p);
        if(!p.containsKey(key) || value<0 || value>99 || Integer.toString(value).equals(p.getProperty(key)))
            return this;
        p.setProperty(key,Integer.toString(value));
        return new GrowthPolicy(p);
    }
    public boolean canGrow(Face f) {
        for(Source source:Source.values()) if(source.kind==f.kind)
            return hp(source,f.upgraded)>0 || !f.upgraded && hp(source,true)>0;
        return false;
    }

    // Count each retained Alchemize bottle up to the net increase in occupied slots.
    // If another drink offsets a gain, keep the higher priced survivors first.
    static int bottles(State root,State s) {
        if(s.brewed==0) return 0;
        int net=0;
        for(int i=0;i<s.potions.length;i++)
            net+=(s.potions[i]==null?0:1)-(root.potions[i]==null?0:1);
        if(net<=0) return 0;
        int base=s.growth.hp(Source.ALCHEMY,false),plus=s.growth.hp(Source.ALCHEMY,true);
        int count=Math.min(net,Integer.bitCount(s.brewed));
        int higher=Integer.bitCount(s.brewed & (plus>base?s.brewedPlus:~s.brewedPlus));
        return count*Math.min(base,plus)+Math.min(count,higher)*Math.abs(plus-base);
    }
    public static int credit(State root,State s) {
        int amount=s.growthHp-root.growthHp+bottles(root,s);
        // This victory hook is identical across all wins and never changes actual HP here.
        if(s.won() && s.relic(Source.CLERIC.id)) amount+=s.growth.hp(Source.CLERIC,false);
        return amount;
    }
}
