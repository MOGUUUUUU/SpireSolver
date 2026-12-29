package sts1solver.fast.vanilla;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/** Immutable per-search prices for benefits retained beyond this encounter. */
public final class GrowthPolicy {
    public enum Source {
        THIEVES("Looter","盗贼战","保护金币"),
        MASS("WrithingMass","扭曲团块","避免诅咒"),
        FEED(CardIndex.FEED,"狂宴","生命上限"),
        LESSON(CardIndex.LESSON_LEARNED,"勤学精进","永久升级"),
        DAGGER(CardIndex.RITUAL_DAGGER,"仪式匕首","永久伤害"),
        GENETIC(CardIndex.GENETIC_ALGORITHM,"遗传算法","永久格挡"),
        GREED(CardIndex.HAND_OF_GREED,"贪婪之手","斩杀获金"),
        WISH(CardIndex.WISH,"许愿","选择金币"),
        ALCHEMY(CardIndex.ALCHEMIZE,"炼制药水","药水净增"),
        CLERIC(ItemIndex.Relic.FACE_OF_CLERIC,"牧师的脸","胜利加上限");

        public final String id,label,effect;
        public final int kind;
        Source(int kind,String label,String effect) {
            this.kind=kind; this.id=CardIndex.id(kind); this.label=label; this.effect=effect;
        }
        Source(ItemIndex.Relic relic,String label,String effect) {
            this.kind=0; this.id=relic.id; this.label=label; this.effect=effect;
        }
        Source(String enemy,String label,String effect) {
            this.kind=-1; this.id=enemy; this.label=label; this.effect=effect;
        }
        public boolean encounter() { return kind<0; }
        public boolean card() { return kind>0; }
        public String key(boolean plus) { return "growth."+name()+(plus?".plus":""); }
    }
    public static final GrowthPolicy DEFAULT=new GrowthPolicy(new Properties());
    private final int[] prices;

    public GrowthPolicy(Properties p) {
        prices=new int[2*Source.values().length];
        for(Source source:Source.values()) {
            prices[2*source.ordinal()]=read(p,source.key(false),source.encounter()?-5:2);
            if(source.card()) prices[2*source.ordinal()+1]=read(p,source.key(true),3);
        }
    }
    private static int read(Properties p,String key,int fallback) {
        try {
            int value=Integer.parseInt(p.getProperty(key));
            return fallback<0 ? Math.max(-99,Math.min(0,value)) : Math.max(0,Math.min(99,value));
        }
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
        if(value < -99 || value > 99) return this;
        for(Source source:Source.values()) {
            boolean plus=source.card() && source.key(true).equals(key);
            if(!plus && !source.key(false).equals(key)) continue;
            if((source.encounter()?value>0:value<0) || hp(source,plus)==value) return this;
            Properties p=new Properties();
            save(p);
            p.setProperty(key,Integer.toString(value));
            return new GrowthPolicy(p);
        }
        return this;
    }
    public String cacheTag() { return java.util.Arrays.toString(prices); }
    public boolean canGrow(Face f) {
        for(Source source:Source.values()) if(source.card() && source.kind==f.kind)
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

    private static String countLabel(String name,int count) {
        return count>1?name+" ×"+count:name;
    }

    /** Exact card and relic sources that produced retained out-of-combat gains on a winning route. */
    public static List<String> gains(State root,State end,List<Move> moves) {
        boolean cleric=end.won() && end.relic(Source.CLERIC.id);
        boolean any=cleric || end.growthHp>root.growthHp || end.brewed!=0
                || end.player.maxHp>root.player.maxHp || end.gold>root.gold
                || end.vars.get("master.upgrades")>root.vars.get("master.upgrades")
                || end.vars.get("master.dagger")>root.vars.get("master.dagger")
                || end.vars.get("master.genetic")>root.vars.get("master.genetic");
        if(!any) return Collections.emptyList();
        List<String> out=new ArrayList<>();
        if(moves!=null && !moves.isEmpty()) {
            State trace=root.copy();
            trace.gainCounts=new int[2*Source.values().length];
            Combat combat=new Combat(trace);
            for(Move move:moves) {
                if(trace.ended || !trace.playerTurn || !trace.player.alive()) break;
                combat.step(move,false);
            }
            for(Source source:Source.values()) {
                if(!source.card() || source==Source.ALCHEMY) continue;
                int plus=trace.gainCounts[2*source.ordinal()+1];
                int base=trace.gainCounts[2*source.ordinal()];
                if(plus>0) out.add(countLabel(source.label+"+",plus));
                if(base>0) out.add(countLabel(source.label,base));
            }
        }
        if(end.brewed!=0) {
            int net=0;
            for(int i=0;i<end.potions.length;i++)
                net+=(end.potions[i]==null?0:1)-(root.potions[i]==null?0:1);
            if(net>0) {
                int count=Math.min(net,Integer.bitCount(end.brewed));
                int plusAll=Integer.bitCount(end.brewed & end.brewedPlus);
                int baseAll=Integer.bitCount(end.brewed & ~end.brewedPlus);
                int plus=end.growth.hp(Source.ALCHEMY,true)>=end.growth.hp(Source.ALCHEMY,false)
                        ?Math.min(count,plusAll):Math.max(0,count-baseAll);
                int base=count-plus;
                if(plus>0) out.add(countLabel(Source.ALCHEMY.label+"+",plus));
                if(base>0) out.add(countLabel(Source.ALCHEMY.label,base));
            }
        }
        if(cleric) out.add(Source.CLERIC.label);
        return out.isEmpty()?Collections.<String>emptyList():Collections.unmodifiableList(out);
    }
}
