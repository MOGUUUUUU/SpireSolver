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
    private final State root;
    private int feed,greed,fatalCredit,cleric;
    private boolean heal,known=true;

    VictoryBound(State r) {
        root=r;
        if(r.opening!=null || r.relic(DEAD_BRANCH.id) || r.relic(NILRYS_CODEX.id)
                || r.player.has("Creative AI") || r.player.has("Hello") || r.player.has("Magnetism"))
            known=false;
        heal=r.relic(BIRD_FACED_URN.id) || r.relic(TOY_ORNITHOPTER.id) ||
                r.relic(BLOODY_IDOL.id) || r.player.has("Regeneration");
        if(r.relic(FACE_OF_CLERIC.id)) cleric=r.growth.hp(Source.CLERIC,false);
        boolean upgrade=r.relic(WARPED_TONGS.id) || r.player.has("MasterRealityPower");
        for(int i=0;i<r.potions.length;i++)
            if(Potion.BLESSING_OF_THE_FORGE.id.equals(r.potions[i]) && r.policy[i]>=0) upgrade=true;
        for(int i=1;i<=r.count();i++) {
            int kind=r.card(i).kind;
            if(kind==ARMAMENTS || kind==APOTHEOSIS || kind==MASTER_REALITY) upgrade=true;
        }
        for(int i=1;i<=r.count();i++) {
            Face card=r.card(i);
            boolean canUpgrade=upgrade && !card.upgraded;
            switch(card.kind) {
                case FEED:
                    feed=Math.max(feed,card.magic+(canUpgrade?1:0));
                    fatal(Source.FEED,card,canUpgrade); break;
                case HAND_OF_GREED:
                    if(!r.relic(ECTOPLASM.id)) {
                        greed=Math.max(greed,card.magic+(canUpgrade?5:0));
                        fatal(Source.GREED,card,canUpgrade);
                    }
                    break;
                case LESSON_LEARNED: fatal(Source.LESSON,card,canUpgrade); break;
                case RITUAL_DAGGER: fatal(Source.DAGGER,card,canUpgrade); break;
                case BITE: case BANDAGE_UP: case REAPER: case SELF_REPAIR:
                    heal=true; break;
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
            if(m.thief() || kind==EnemyCatalog.WRITHING_MASS ||
                    kind==EnemyCatalog.DARKLING && (feed>0 || greed>0 || fatalCredit>0)) known=false;
        }
        for(int i=0;i<r.potions.length;i++) {
            if(r.price[i]<0) known=false;
            if(r.potions[i]==null || r.policy[i]<0) continue;
            Potion p=ItemIndex.potion(r.potions[i]);
            if(p==null) { known=false; continue; }
            switch(p) {
                case BLOOD_POTION: case REGEN_POTION: heal=true; break;
                case ATTACK_POTION: case SKILL_POTION: case POWER_POTION:
                case COLORLESS_POTION: case ENTROPIC_BREW: known=false; break;
                default: break;
            }
        }
    }

    private void fatal(Source source,Face card,boolean upgrade) {
        int credit=root.growth.hp(source,card.upgraded);
        if(upgrade) credit=Math.max(credit,root.growth.hp(source,true));
        if(credit==0 && source!=Source.GREED) known=false;
        fatalCredit=Math.max(fatalCredit,credit);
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

    int hp(State s,int kills) {
        if(s.relic(MARK_OF_THE_BLOOM.id)) return s.player.hp;
        int extra=feed*kills;
        int hp=s.player.hp;
        if(s.relic(LIZARD_TAIL.id) && s.counter(LIZARD_TAIL.id)==-1)
            hp=Math.max(hp,Math.round(Math.max(1,s.player.maxHp/2)*(s.relic(MAGIC_FLOWER.id)?1.5f:1f)));
        for(int i=0;i<s.potions.length;i++) {
            if(Potion.FRUIT_JUICE.id.equals(s.potions[i]) && s.policy[i]>=0) extra+=s.potency[i];
            if(Potion.FAIRY_POTION.id.equals(s.potions[i])) {
                int revive=Math.max(1,(int)(s.player.maxHp*(s.potency[i]/100f)));
                hp=Math.max(hp,Math.round(revive*(s.relic(MAGIC_FLOWER.id)?1.5f:1f)));
            }
        }
        if(heal || extra>0) return s.player.maxHp+extra+(s.relic(FACE_OF_CLERIC.id)?1:0);
        // With no future healing except revival and settlement, maximum
        // healing occurs at either the HP ceiling or the Meat threshold.
        hp=Math.min(hp,s.player.maxHp);
        int value=ItemRules.victoryHp(s,hp);
        if(s.relic(MEAT_ON_THE_BONE.id) && hp>s.player.maxHp/2)
            value=Math.max(value,ItemRules.victoryHp(s,s.player.maxHp/2));
        return value;
    }

    boolean excludes(State s,BattlePlanner.Result best) {
        if(best==null || !known) return false;
        int count=feed==0 && greed==0 && fatalCredit==0?0:kills(s);
        int gain=s.growthHp-root.growthHp+cleric+count*fatalCredit;
        int gold=Math.min(99999,s.gold+count*greed)-root.gold;
        int used=s.consumed+Integer.bitCount(s.required&~s.used);
        return best.order.compare(root.player.hp-hp(s,count),s.potionPrice,used,gold,0,gain,
                best.victoryLoss,best.price,best.used,best.goldDelta,0,best.growthHp)>=0;
    }
}
