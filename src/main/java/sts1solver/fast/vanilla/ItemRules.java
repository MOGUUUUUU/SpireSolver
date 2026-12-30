package sts1solver.fast.vanilla;

import sts1solver.fast.vanilla.ItemIndex.Potion;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import static sts1solver.fast.vanilla.ItemFlags.get;
import static sts1solver.fast.vanilla.ItemFlags.set;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;

/** Stock item callbacks between combat decisions. Equipment, opening-only
 * buffs and post-victory rewards are outside this interval. In particular
 * Burning Blood must not be added to HP on the last combat action. */
public final class ItemRules {
    public static final int TAIL_PRICE=18, OMAMORI_PRICE=9;

    private ItemRules() {}

    public static boolean relic(String id) { return ItemIndex.relic(id)!=null; }
    public static boolean potion(String id) { return ItemIndex.potion(id)!=null; }
    public static boolean targeted(String id) {
        Potion p=ItemIndex.potion(id);
        return p!=null && p.targeted;
    }

    public static boolean canDrink(Combat c,int slot) { return ItemPotions.canDrink(c,slot); }
    public static void drink(Combat c,int slot,Unit target) { ItemPotions.drink(c,slot,target); }
    public static void obtainPotion(Combat c) { ItemPotions.obtain(c,null); }

    public static boolean canPlay(Combat c,Face f) {
        return c.s.counter(VELVET_CHOKER.id)<6;
    }

    public static boolean unplayableOverride(Combat c,Face f) {
        return f.type==Face.STATUS && c.s.relic(MEDICAL_KIT.id) ||
                f.type==Face.CURSE && c.s.relic(BLUE_CANDLE.id);
    }

    /** Only the exhaust-on-use path rolls Strange Spoon. An exhaust by
     * another effect, e.g. Elixir or ethereal discard, never rolls here. */
    public static boolean shouldExhaust(Combat c,Face f,boolean exhaust) {
        if(!exhaust) return false;
        return f.type==Face.POWER || !c.s.relic(STRANGE_SPOON.id) || !c.s.cardRandom.nextBoolean();
    }

    public static int extraCopies(Combat c,Face f) {
        if(f.type!=Face.ATTACK || !get(c.s,ItemFlags.NECRO)) return 0;
        if(!(f.turnCost>=2 && !f.free || f.cost==-1 && c.x>=2)) return 0;
        set(c.s,ItemFlags.NECRO,false);
        return 1;
    }

    public static float modifyDamage(Combat c,Face f,float damage) {
        if(f==null) return damage;
        if((f.strike || (f.flags&CardIndex.TAG_STRIKE)!=0) && c.s.relic(STRIKE_DUMMY.id)) damage+=3;
        if((f.turnCost==0 || f.free && f.cost!=-1) && c.s.relic(WRIST_BLADE.id)) damage+=4;
        return damage;
    }

    public static int modifyHit(Combat c,Unit source,Unit target,int amount,int type) {
        if(amount<=0) return amount;
        if(target==c.s.player) {
            // Buffer intercepts this hit before onAttacked/onLoseHpLast.
            // Let Combat consume it even for a one-point hit into the Rod.
            if(target.has("Buffer")) return amount;
            if(source!=null && type==Combat.NORMAL && amount>1 && amount<=5 && c.s.relic(TORII.id)) amount=1;
            // onLoseHpLast also reduces HP loss and damage from thorns.
            if(c.s.relic(TUNGSTEN_ROD.id)) amount--;
        } else if(source==c.s.player && type==Combat.NORMAL && amount<5 && c.s.relic(BOOT.id)) amount=5;
        return amount;
    }

    /** Project the room's victory hooks without changing the combat state used for replay. */
    public static int victoryHp(State s) {
        return victoryHp(s,s.player.hp);
    }
    static int victoryHp(State s,int hp) {
        int max=s.player.maxHp;
        if(hp<=0 || s.relic(MARK_OF_THE_BLOOM.id)) return hp;
        boolean flower=s.relic(MAGIC_FLOWER.id);
        if(hp<=max/2 && s.relic(MEAT_ON_THE_BONE.id))
            hp=Math.min(max,hp+(flower?18:12));
        // Meat triggers before onVictory. Other relics retain their acquisition order.
        for(int i=0;i<s.relics.n;i++) {
            String id=s.relics.keys[i];
            if(BURNING_BLOOD.id.equals(id)) hp=Math.min(max,hp+(flower?9:6));
            else if(BLACK_BLOOD.id.equals(id)) hp=Math.min(max,hp+(flower?18:12));
            else if(FACE_OF_CLERIC.id.equals(id)) hp=Math.min(++max,hp+(flower?2:1));
        }
        int repair=Math.max(0,s.player.power("Repair"));
        return Math.min(max,hp+(flower?Math.round(repair*1.5f):repair));
    }

    public static int modifyHeal(Combat c,int amount) {
        if(c.s.relic(MARK_OF_THE_BLOOM.id)) return 0;
        return c.s.relic(MAGIC_FLOWER.id)?Math.round(amount*1.5f):amount;
    }

    public static void afterHeal(Combat c) {
        State s=c.s;
        if(get(s,ItemFlags.SKULL) && s.player.hp*2>s.player.maxHp) {
            set(s,ItemFlags.SKULL,false);
            c.apply(s.player,"Strength",-3);
        }
    }

    public static int modifyPower(Combat c,Unit target,String id,int amount) {
        if(target==c.s.player) {
            if("Weakened".equals(id) && c.s.relic(GINGER.id) ||
                    "Frail".equals(id) && c.s.relic(TURNIP.id)) return 0;
        } else if("Poison".equals(id) && amount>0 && c.s.relic(SNECKO_SKULL.id)) return amount+1;
        return amount;
    }
    public static void onPower(Combat c,Unit target,String id,int amount) {
        if(target!=c.s.player && amount>0 && "Vulnerable".equals(id) && c.s.relic(CHAMPIONS_BELT.id))
            CardRules.enqueueWeak(c,target,1);
    }
    public static void onBreak(Combat c,Unit target) {
        if(target!=c.s.player && c.s.relic(HAND_DRILL.id)) CardRules.enqueueHandDrill(c,target);
    }
    public static void onGold(Combat c,int amount) {
        if(amount>0 && c.s.relic(BLOODY_IDOL.id)) c.heal(5);
    }
    public static void onSpawn(Combat c,Unit m) {
        if(c.s.relic(PHILOSOPHER_STONE.id)) m.add("Strength",1);
    }
    /** A curse added to the permanent deck during combat (Writhing Mass).
     * Temporary curses placed in a combat pile do not use this callback. */
    public static boolean obtainCurse(Combat c) {
        if(c.s.counter(OMAMORI.id)>0) {
            c.s.relics.add(OMAMORI.id,-1);
            c.s.consumed++; c.s.potionPrice+=OMAMORI_PRICE;
            return false;
        }
        for(int i=0;i<c.s.relics.n;i++) switch(ItemIndex.relic(c.s.relics.keys[i])) {
            case DARKSTONE_PERIAPT:
                c.maxHp(6);
                break;
            case CERAMIC_FISH: c.gainGold(9); break;
            case DU_VU_DOLL:
                c.s.counter(DU_VU_DOLL.id,c.s.vars.add(ItemFlags.CURSES,1));
                break;
            default: break;
        }
        return true;
    }

    // onPlayCard and onUseCard are different native callbacks.
    public static void onPlayCard(Combat c,Face f,Unit target) {
        State s=c.s;
        if(s.relic(POCKETWATCH.id)) s.relics.add(POCKETWATCH.id,1);
        if(s.relic(VELVET_CHOKER.id) && s.counter(VELVET_CHOKER.id)<6)
            s.relics.add(VELVET_CHOKER.id,1);
    }

    public static void beforePlay(Combat c,Face f,Unit target) {
        State s=c.s;
        // Mummified Hand applies during onUseCard before queued draws.
        // Corruption is special: the ApplyPowerAction constructor itself
        // has already reduced skill costs when this callback runs.
        if(f.type==Face.POWER && s.relic(MUMMIFIED_HAND.id))
            mummifiedHand(s,f.kind==CardIndex.CORRUPTION && !s.player.has("Corruption"));
        // Ink Bottle increments and queues DrawCardAction at the bottom
        // during onUseCard, behind the card's own actions so a later hit's
        // clearPostCombatActions() can clear it, while still ahead of Choke,
        // Thousand Cuts and X-cost follow-up actions.
        if(s.relic(INK_BOTTLE.id) && cycle(s,INK_BOTTLE,10)) c.inkPending=true;
    }

    static boolean cycle(State s,Relic relic,int every) {
        int next=s.counter(relic.id)+1;
        if(next==0 && (relic==HAPPY_FLOWER || relic==INCENSE_BURNER || relic==INSERTER)) next=1;
        s.counter(relic.id,next==every?0:next);
        return next==every;
    }

    private static boolean periodic(State s,Relic relic,int every) {
        int next=s.counter(relic.id)+1;
        boolean fire=next%every==0;
        s.counter(relic.id,fire?0:next);
        return fire;
    }

    private static boolean discountable(Face f,boolean applyingCorruption) {
        return f.cost>0 && f.turnCost>0 && !f.free && !(applyingCorruption && f.type==Face.SKILL);
    }
    private static void mummifiedHand(State s,boolean applyingCorruption) {
        int count=0;
        for(int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if(discountable(f,applyingCorruption)) count++;
        }
        if(count==0) return;
        int pick=s.cardRandom.random(count-1);
        for(int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if(discountable(f,applyingCorruption) && pick--==0) {
                s.edit(f.serial).turnCost=0;
                return;
            }
        }
    }

    private static void pellets(Combat c,int type,boolean queued) {
        int bit=type==Face.ATTACK?1:type==Face.SKILL?2:type==Face.POWER?4:0;
        if(bit==0) return;
        Numbers vars=c.s.vars;
        int used=vars.get(ItemFlags.PELLETS)|bit;
        if(used==7) {
            vars.remove(ItemFlags.PELLETS);
            if(queued) c.cleanse(c.s.player);
        } else vars.put(ItemFlags.PELLETS,used);
    }

    public static void afterPlay(Combat c,Face f,Unit target) {
        State s=c.s;
        boolean attack=f.type==Face.ATTACK;
        for(int i=0;i<s.relics.n;i++) {
            Relic r=ItemIndex.relic(s.relics.keys[i]);
            // clearPostCombatActions keeps heals and block, while power,
            // draw and energy actions disappear. Counters always advance.
            boolean queued=!s.ended;
            switch(r) {
                case ART_OF_WAR: if(attack) set(s,ItemFlags.WAR,false); break;
                case BIRD_FACED_URN: if(f.type==Face.POWER) c.heal(2); break;
                case BLUE_CANDLE:
                    if(f.type==Face.CURSE) {
                        s.edit(f.serial).exhaust=true;
                        c.loseHp(1);
                    }
                    break;
                case MEDICAL_KIT: if(f.type==Face.STATUS) s.edit(f.serial).exhaust=true; break;
                case INK_BOTTLE:
                    if(c.inkPending) {
                        c.inkPending=false;
                        if(queued) c.draw(1);
                    }
                    break;
                case KUNAI: if(attack && periodic(s,r,3) && queued) c.apply(s.player,"Dexterity",1); break;
                case LETTER_OPENER: if(f.type==Face.SKILL && periodic(s,r,3)) c.hitAll(null,5,Combat.THORNS); break;
                case NUNCHAKU: if(attack && periodic(s,r,10) && queued) c.energy(1); break;
                case ORANGE_PELLETS: pellets(c,f.type,queued); break;
                case ORNAMENTAL_FAN: if(attack && periodic(s,r,3)) c.gainBlock(s.player,4); break;
                case PEN_NIB:
                    if(attack && !cycle(s,r,10) && s.counter(r.id)==9 && queued) c.apply(s.player,"Pen Nib",1);
                    break;
                case SHURIKEN: if(attack && periodic(s,r,3) && queued) c.apply(s.player,"Strength",1); break;
                case DUALITY:
                    if(attack && queued) {
                        c.apply(s.player,"Dexterity",1);
                        c.debuff(s.player,"DexLoss",1);
                    }
                    break;
                default: break;
            }
        }
    }

    public static void onDiscard(Combat c,Face f,boolean manual) {
        if(!manual) return;
        State s=c.s;
        for(int i=0;i<s.relics.n;i++) switch(ItemIndex.relic(s.relics.keys[i])) {
            case HOVERING_KITE:
                if(!get(s,ItemFlags.KITE)) {
                    set(s,ItemFlags.KITE,true);
                    CardRules.enqueueKite(c);
                }
                break;
            case TOUGH_BANDAGES: CardRules.enqueueBandages(c); break;
            case TINGSHA: CardRules.enqueueTingsha(c); break;
            default: break;
        }
    }

    static void hitAshes(Combat c) {
        if(c.s.relic(CHARONS_ASHES.id)) c.hitAll(null,3,Combat.THORNS);
    }

    public static void onExhaust(Combat c,Face f) {
        State s=c.s;
        boolean live=c.liveOrReviving();
        // The ash attack goes to the top of the queue; the Branch samples
        // immediately on exhaust but places the generated card at the bottom.
        int made=live && s.relic(DEAD_BRANCH.id)?c.generate("CLASS"):0;
        if(c.batchExhaust) {
            if(s.relic(CHARONS_ASHES.id)) c.pushTop(1,0);
            if(made!=0) CardRules.queueCreation(c,made);
            return;
        }
        if(made!=0) CardRules.queueCreation(c,made);
    }

    public static void onShuffle(Combat c) { onShuffle(c,false); }
    static void onShuffle(Combat c,boolean immediate) {
        State s=c.s;
        for(int i=0;i<s.relics.n;i++) switch(ItemIndex.relic(s.relics.keys[i])) {
            case ABACUS:
                // Abacus.onShuffle queues GainBlockAction at the bottom of the
                // action queue: ahead of an explicit shuffle card's own actions,
                // or behind an active draw split pushed via addToTop.
                if(!immediate && (c.drawing || c.deferActive())) CardRules.enqueueAbacus(c);
                else c.gainBlock(s.player,6);
                break;
            case SUNDIAL: if(cycle(s,SUNDIAL,3) && !s.ended && c.liveOrReviving()) c.energy(2); break;
            case MELANGE:
                if(!immediate && (c.drawing || c.deferActive())) CardRules.enqueueScry(c);
                else c.scry(3);
                break;
            default: break;
        }
    }
    public static void onStance(Combat c,String previous,String next) {
        if("Calm".equals(previous) && !previous.equals(next) && c.s.relic(VIOLET_LOTUS.id)) c.energy(1);
    }
    public static void onHit(Combat c,Unit source,Unit target,int lost,int type) {
        State s=c.s;
        if(lost<=0 || target!=s.player) return;
        if(s.relic(RED_SKULL.id) && !get(s,ItemFlags.SKULL) && target.hp*2<=target.maxHp) {
            set(s,ItemFlags.SKULL,true);
            if(!s.ended) c.apply(target,"Strength",3);
        }
        // DamageAction clears top-queued draws when the last enemy has
        // gone, even while delayedFinish still allows earlier Horn draws.
        boolean draw=!c.battleEnding() || c.liveOrReviving();
        // These trigger effects use addToTop and resolve in reverse order.
        for(int i=s.relics.n-1;i>=0;i--) switch(ItemIndex.relic(s.relics.keys[i])) {
            case CENTENNIAL_PUZZLE:
                if(!get(s,ItemFlags.PUZZLE)) {
                    set(s,ItemFlags.PUZZLE,true);
                    if(draw) c.draw(3);
                }
                break;
            case RUNIC_CUBE: if(draw) c.draw(1); break;
            case SELF_FORMING_CLAY:
                if(!s.ended) c.apply(target,"Next Turn Block",3);
                break;
            case EMOTION_CHIP: set(s,ItemFlags.EMOTION,true); break;
            default: break;
        }
    }
    public static boolean revive(Combat c) {
        State s=c.s;
        if(s.player.hp>0 || s.relic(MARK_OF_THE_BLOOM.id)) return false;
        // Fairy in a Bottle is automatic, even in a disabled manual slot.
        for(int i=0;i<s.potions.length;i++) if(Potion.FAIRY_POTION.id.equals(s.potions[i])) {
            int n=Math.max(1,(int)(s.player.maxHp*(s.potency[i]/100f)));
            s.player.hp=0;
            c.heal(n);
            s.consumed++; s.potionPrice+=s.price[i];
            s.potions[i]=null;
            s.brewed&=~(1<<i); s.brewedPlus&=~(1<<i);
            s.potency[i]=s.price[i]=s.policy[i]=0;
            return s.player.hp>0;
        }
        if(s.relic(LIZARD_TAIL.id) && s.counter(LIZARD_TAIL.id)==-1) {
            s.player.hp=0;
            c.heal(Math.max(1,s.player.maxHp/2));
            s.counter(LIZARD_TAIL.id,-2);
            s.consumed++; s.potionPrice+=TAIL_PRICE;
            return s.player.hp>0;
        }
        return false;
    }
    public static void onDeath(Combat c,Unit m) {
        State s=c.s;
        if(m==s.player || s.ended) return;
        // A boss waiting to revive keeps combat alive even with no valid
        // target. Gremlin Horn still triggers, The Specimen finds nobody.
        if(s.live()==0) {
            boolean reviving=false;
            for(Unit u:s.enemies) if(u.halfDead && !u.dead && !u.escaped) { reviving=true; break; }
            if(!reviving) return;
        }
        for(int i=0;i<s.relics.n;i++) switch(ItemIndex.relic(s.relics.keys[i])) {
            case GREMLIN_HORN:
                if(m.hp==0) {
                    c.energy(1);
                    c.draw(1);
                }
                break;
            case THE_SPECIMEN:
                if(m.power("Poison")>0) {
                    Unit to=c.randomEnemy();
                    if(to!=null) c.debuff(to,"Poison",m.power("Poison"));
                }
                break;
            default: break;
        }
    }

    public static void refresh(Combat c) {
        State s=c.s;
        if(s.hand.n==0 && s.playerTurn && !s.ended && s.live()>0 &&
                get(s,ItemFlags.TOP) && !get(s,ItemFlags.TOP_DISABLED) &&
                !s.player.has("No Draw") && s.discard.n+s.draw.n>0) c.draw(1);
    }

    public static void startTurn(Combat c) { ItemTurns.start(c); }
    public static void afterDraw(Combat c) { ItemTurns.afterDraw(c); }
    public static void endTurn(Combat c) { ItemTurns.end(c); }

    // Native stock draw, block, scry and channel hooks here are visual only
    // or handled by Combat at their specific rule sites (Golden Eye, Cables).
    public static void onDraw(Combat c,Face f) {}
    public static void onBlock(Combat c,int amount) {}
    public static void onScry(Combat c,int count) {}
    public static void onChannel(Combat c,String orb) {}
}
