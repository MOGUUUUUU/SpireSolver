package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.CardIndex.*;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import sts1solver.fast.vanilla.GrowthPolicy.Source;
import sts1solver.fast.vanilla.ItemIndex.Potion;

/**
 * Component-wise optimistic settlement from a decision. Independent maxima
 * may be mutually incompatible. That only makes the bound looser. Unsupported
 * reward producers disable comparisons for the whole root.
 */
final class VictoryBound {
    private static final int FEED_BIT=1,GREED_BIT=2,LESSON_BIT=4,DAGGER_BIT=8,
            FATAL=FEED_BIT|GREED_BIT|LESSON_BIT|DAGGER_BIT,
            HEAL_BIT=16,EXHUME_BIT=32;
    private final State root;
    private final int[] credit=new int[FATAL+1];
    private final int[] tracked;
    private final boolean flower,meat,bloom,idol,toy,urn,tail,cleric;
    private boolean settle,regeneration;
    private int feed,greed,clericCredit,sources,size,repeatable;
    private boolean known=true,optional;

    VictoryBound(State r) {
        root=r;
        flower=r.relic(MAGIC_FLOWER.id);
        meat=r.relic(MEAT_ON_THE_BONE.id);
        bloom=r.relic(MARK_OF_THE_BLOOM.id);
        idol=r.relic(BLOODY_IDOL.id);
        toy=r.relic(TOY_ORNITHOPTER.id);
        urn=r.relic(BIRD_FACED_URN.id);
        tail=r.relic(LIZARD_TAIL.id);
        cleric=r.relic(FACE_OF_CLERIC.id);
        settle=meat || cleric || r.relic(BURNING_BLOOD.id) || r.relic(BLACK_BLOOD.id) || r.player.has("Repair");
        regeneration=r.player.has("Regeneration");
        optional=tail;
        if(cleric) clericCredit=r.growth.hp(Source.CLERIC,false);
        if(r.opening!=null || r.relic(DEAD_BRANCH.id) || r.relic(NILRYS_CODEX.id)
                || r.player.has("Creative AI") || r.player.has("Hello") || r.player.has("Magnetism"))
            known=false;
        if(r.relic(STRANGE_SPOON.id) || r.relic(NECRONOMICON.id) || ItemFlags.get(r,ItemFlags.NECRO)
                || r.player.has("Double Tap") || r.player.has("Echo Form") || r.player.has("DuplicationPower"))
            repeatable=FATAL;
        for(int i=0;i<r.player.powers.n;i++)
            if(r.player.powers.keys[i].startsWith("Night Terror")) repeatable=FATAL;
        boolean upgrade=r.relic(WARPED_TONGS.id) || r.player.has("MasterRealityPower");
        for(int i=0;i<r.potions.length;i++) {
            if(r.price[i]<0 || r.potency[i]<0) known=false;
            if(r.potions[i]==null) continue;
            Potion p=ItemIndex.potion(r.potions[i]);
            if(p==Potion.FAIRY_POTION) optional=true; // automatic even in a disabled slot
            if(p==null) { known=false; continue; }
            if(r.policy[i]<0) continue;
            if(toy) optional=true;
            switch(p) {
                case REGEN_POTION: regeneration=optional=true; break;
                case BLOOD_POTION: case FRUIT_JUICE: optional=true; break;
                case DUPLICATION_POTION: repeatable=FATAL; break;
                case BLESSING_OF_THE_FORGE: upgrade=true; break;
                case ATTACK_POTION: case SKILL_POTION: case POWER_POTION:
                case COLORLESS_POTION: case ENTROPIC_BREW: known=false; break;
                default: break;
            }
        }
        for(int i=1;i<=r.count();i++) {
            int kind=r.card(i).kind;
            if(kind<=0 || kind>CardIndex.COUNT) known=false;
            if(kind==ARMAMENTS || kind==APOTHEOSIS || kind==MASTER_REALITY) upgrade=true;
        }
        tracked=new int[r.count()];
        for(int i=1;i<=r.count();i++) {
            Face card=r.card(i);
            int bit=source(card);
            if(bit!=0) tracked[size++]=i;
            if(bit!=EXHUME_BIT) sources|=bit;
            if(!card.exhaust) repeatable|=bit&FATAL;
            boolean canUpgrade=upgrade && !card.upgraded;
            switch(card.kind) {
                case FEED:
                    feed=Math.max(feed,card.magic+(canUpgrade?1:0));
                    fatal(Source.FEED,bit,card,canUpgrade); break;
                case HAND_OF_GREED:
                    if(!r.relic(ECTOPLASM.id)) {
                        greed=Math.max(greed,card.magic+(canUpgrade?5:0));
                        fatal(Source.GREED,bit,card,canUpgrade);
                    }
                    break;
                case LESSON_LEARNED: fatal(Source.LESSON,bit,card,canUpgrade); break;
                case RITUAL_DAGGER: fatal(Source.DAGGER,bit,card,canUpgrade); break;
                case SELF_REPAIR: settle=true; break;
                case DUAL_WIELD: case NIGHTMARE: case OMNISCIENCE: case EXHUME:
                case DOUBLE_TAP: case ECHO_FORM: repeatable=FATAL; break;
                // Repeatable growth, arbitrary cards and potion generation
                // cannot be bounded by the opening deck's multiplicities.
                case GENETIC_ALGORITHM: case WISH: case FAME_AND_FORTUNE: case ALCHEMIZE:
                case DISCOVERY: case MAGNETISM: case FOREIGN_INFLUENCE: case WHITE_NOISE:
                case CREATIVE_AI: case HELLO_WORLD: case DISTRACTION: case INFERNAL_BLADE:
                case JACK_OF_ALL_TRADES: case TRANSMUTATION: case CHRYSALIS: case METAMORPHOSIS:
                    known=false; break;
                default: break;
            }
        }
        for(Unit m:r.enemies) {
            int kind=EnemyOps.kind(m);
            if(kind<=EnemyCatalog.UNKNOWN || kind>EnemyCatalog.COUNT || m.thief() ||
                    kind==EnemyCatalog.WRITHING_MASS ||
                    kind==EnemyCatalog.DARKLING && (sources&FATAL)!=0) known=false;
        }
    }

    // With the same block, powers and hit counters, every nonlethal hit
    // on a winning line costs both players the same amount. Capped heals
    // and ordinary settlement preserve HP order. Do not extrapolate across
    // thresholds, revives, variable intents or unbounded reward generators.
    boolean monotoneHp() {
        if(!known || meat || tail || urn || idol || root.relic(RED_SKULL.id)
                || ItemFlags.get(root,ItemFlags.SKULL)) return false;
        // These attacks can heal in the same action as a lethal reaction.
        for(int i=0;i<size;i++) {
            int kind=root.card(tracked[i]).kind;
            if(kind==BITE || kind==FEED) return false;
        }
        for(String id:root.potions) if(Potion.FAIRY_POTION.id.equals(id)) return false;
        for(Unit m:root.enemies) if(EnemyOps.kind(m)==EnemyCatalog.HEXAGHOST) return false;
        return true;
    }

    private void fatal(Source effect,int bit,Face card,boolean upgrade) {
        int gain=root.growth.hp(effect,card.upgraded);
        if(upgrade) gain=Math.max(gain,root.growth.hp(effect,true));
        if(gain==0 && effect!=Source.GREED) known=false;
        for(int i=1;i<credit.length;i++) if((i&bit)!=0) credit[i]=Math.max(credit[i],gain);
    }

    private int source(Face card) {
        // Alpha and Beta can produce a power even with no powers in play.
        if(urn && (card.type==Face.POWER || card.kind==ALPHA || card.kind==BETA)) return HEAL_BIT;
        switch(card.kind) {
            case FEED: return FEED_BIT;
            case HAND_OF_GREED: return GREED_BIT;
            case LESSON_LEARNED: return LESSON_BIT;
            case RITUAL_DAGGER: return DAGGER_BIT;
            case BITE: case BANDAGE_UP: case REAPER: case SELF_REPAIR: return HEAL_BIT;
            case EXHUME: return EXHUME_BIT;
            default: return 0;
        }
    }

    // Only drop a physical source that cannot be replayed. Limbo, Stasis
    // and unplayed Nightmare templates remain possible. A live Exhume
    // makes even exhausted cards possible again. Check later copies too.
    private static boolean spent(State s,Face card) {
        int id=card.serial;
        if(s.exhaust.contains(id)) return true;
        return (card.type==Face.POWER || card.purge) && s.playedCards.contains(id)
                && !s.hand.contains(id) && !s.draw.contains(id)
                && !s.discard.contains(id) && !s.limbo.contains(id);
    }
    private int remaining(State s) {
        if(sources==0) return 0;
        int live=0;
        for(int i=0;i<size;i++) {
            Face card=s.card(tracked[i]);
            if(spent(s,card)) continue;
            int bit=source(card);
            if(bit==EXHUME_BIT) return sources;
            live|=bit;
            if(live==sources) return live;
        }
        for(int i=root.count()+1;i<=s.count();i++) {
            Face card=s.card(i);
            int bit=source(card);
            if(bit==0 || spent(s,card)) continue;
            if(bit==EXHUME_BIT) return sources;
            live|=bit;
        }
        return live;
    }

    // A split removes the parent without a fatal reward. Spawned minions
    // are ineligible, and the Awakened One's first death is halfDead.
    static int kills(State s) {
        int n=0;
        for(Unit m:s.enemies) if(!m.minion && !m.dead && !m.escaped) {
            switch(EnemyOps.kind(m)) {
                case EnemyCatalog.SLIME_BOSS: n+=4; break;
                case EnemyCatalog.ACID_SLIME_L: case EnemyCatalog.SPIKE_SLIME_L: n+=2; break;
                default: n++;
            }
        }
        return n;
    }

    // Only count individual cards when all relevant plays must exhaust
    // and no stock mechanism can duplicate, retain or recover them.
    private int opportunities(State s,int mask,int count) {
        if(mask==0) return 0;
        if(count<=1 || (mask&repeatable)!=0) return count;
        int available=0;
        for(int i=0;i<size;i++) {
            Face f=s.card(tracked[i]);
            if((source(f)&mask)!=0 && !spent(s,f)) available++;
        }
        for(int i=root.count()+1;i<=s.count() && available<count;i++) {
            Face f=s.card(i);
            if((source(f)&mask)!=0 && !spent(s,f)) available++;
        }
        return Math.min(count,available);
    }
    private int heal(int n) { return flower?Math.round(n*1.5f):n; }

    int hp(State s,int count) {
        return hp(s,count,remaining(s),true);
    }
    private int hp(State s,int count,int live,boolean spend) {
        if(bloom) return s.player.hp;
        long extra=(long)feed*opportunities(s,live&FEED_BIT,count);
        int max=s.player.maxHp;
        int hp=s.player.hp;
        long gain=idol && (live&GREED_BIT)!=0?count*(long)heal(5):0;
        long regen=regeneration?Math.max(0,s.player.power("Regeneration")):0;
        if(spend && tail && s.counter(LIZARD_TAIL.id)==-1)
            hp=Math.max(hp,heal(Math.max(1,max/2)));
        for(int i=0;i<s.potions.length;i++) {
            if(s.potions[i]==null || !spend && !required(s,i)) continue;
            int n=s.potency[i];
            if(Potion.FAIRY_POTION.id.equals(s.potions[i])) {
                hp=Math.max(hp,heal(Math.max(1,(int)(max*(n/100f)))));
                continue;
            }
            if(s.policy[i]<0) continue;
            if(toy) gain+=heal(5);
            if(Potion.FRUIT_JUICE.id.equals(s.potions[i])) extra+=n;
            if(Potion.BLOOD_POTION.id.equals(s.potions[i])) gain+=heal((int)(max*(n/100f)));
            if(Potion.REGEN_POTION.id.equals(s.potions[i])) regen+=n;
        }
        // Reaper, Bite and cap increases may heal to the future ceiling.
        if((live&HEAL_BIT)!=0 || extra>0) return (int)Math.min(Integer.MAX_VALUE,max+extra+(cleric?1:0));
        // Stacking all Regeneration immediately maximizes future ticks.
        // Flower rounds each odd tick up, not just their combined amount.
        if(regen>0) {
            long ticks=regen>=65536?Integer.MAX_VALUE:regen*(regen+1)/2;
            gain+=ticks+(flower?(ticks+(regen+1)/2)/2:0);
        }
        hp=(int)Math.min(max,hp+gain);
        if(!settle) return hp;
        // Settlement is monotone on each side of the Meat threshold.
        int value=ItemRules.victoryHp(s,hp);
        if(meat && hp>max/2) value=Math.max(value,ItemRules.victoryHp(s,max/2));
        return value;
    }

    private static boolean required(State s,int slot) {
        return (s.required&~s.used&(1<<slot))!=0;
    }
    private int minimumPrice(State s) {
        int price=tail && s.counter(LIZARD_TAIL.id)==-1?ItemRules.TAIL_PRICE:Integer.MAX_VALUE;
        for(int i=0;i<s.potions.length;i++) {
            String id=s.potions[i];
            if(id==null || required(s,i)) continue;
            boolean fairy=Potion.FAIRY_POTION.id.equals(id);
            if(fairy || s.policy[i]>=0 && (toy || Potion.FRUIT_JUICE.id.equals(id)
                    || Potion.BLOOD_POTION.id.equals(id) || Potion.REGEN_POTION.id.equals(id)))
                price=Math.min(price,fairy || s.policy[i]==0?s.price[i]:0);
        }
        return price;
    }

    private boolean beats(BattlePlanner.Result best,int hp,int price,int used,int gold,int gain) {
        return best.order.compare(root.player.hp-hp,price,used,gold,0,gain,
                best.victoryLoss,best.price,best.used,best.goldDelta,0,best.growthHp)<0;
    }

    boolean excludes(State s,BattlePlanner.Result best) {
        if(best==null || !known) return false;
        int live=remaining(s),fatal=live&FATAL;
        int count=fatal==0?0:kills(s);
        int gain=s.growthHp-root.growthHp+clericCredit+opportunities(s,fatal,count)*credit[fatal];
        int gold=Math.min(99999,s.gold+((live&GREED_BIT)!=0?count*greed:0))-root.gold;
        int used=s.consumed+Integer.bitCount(s.required&~s.used);
        int full=hp(s,count,live,true);
        if(!beats(best,full,s.potionPrice,used,gold,gain)) return true;
        if(!optional || bloom) return false;
        // A route either gets by without optional healing or pays for at
        // least one extra resource. Give the latter all healing at the
        // cheapest possible price. Never charge a forced slot twice.
        int price=minimumPrice(s);
        if(price==Integer.MAX_VALUE || beats(best,full,s.potionPrice+price,used+1,gold,gain)) return false;
        return !beats(best,hp(s,count,live,false),s.potionPrice,used,gold,gain);
    }
}
