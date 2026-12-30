package sts1solver.fast.vanilla;

import java.util.Random;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import static sts1solver.fast.vanilla.ItemFlags.get;
import static sts1solver.fast.vanilla.ItemFlags.set;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;

/** Relic actions on turn boundaries. A card upgrade shuffles a temporary
 * group, so it consumes shuffleRng without firing onShuffle callbacks. */
final class ItemTurns {
    private ItemTurns() {}

    private static void wheel(Combat c,Relic r,String used,int turn,int block) {
        State s=c.s;
        if(!get(s,used) && s.relics.add(r.id,1)==turn) {
            s.counter(r.id,-1);
            set(s,used,true);
            c.gainBlock(s.player,block);
        }
    }

    static void start(Combat c) {
        State s=c.s;
        // These callbacks push to the top of the native action queue.
        for(int i=s.relics.n-1;i>=0;i--) switch(ItemIndex.relic(s.relics.keys[i])) {
            case ANCIENT_TEA_SET:
                if(get(s,ItemFlags.TEA)) {
                    if(s.counter(ANCIENT_TEA_SET.id)==-2) {
                        s.counter(ANCIENT_TEA_SET.id,-1);
                        c.energy(2);
                    }
                    set(s,ItemFlags.TEA,false);
                }
                break;
            case LANTERN:
                if(get(s,ItemFlags.LANTERN)) {
                    set(s,ItemFlags.LANTERN,false);
                    c.energy(1);
                }
                break;
            case BRIMSTONE:
                for(int j=s.enemies.length-1;j>=0;j--) {
                    Unit m=s.enemies[j];
                    if(m.alive()) c.apply(m,"Strength",1);
                }
                c.apply(s.player,"Strength",2);
                break;
            default: break;
        }
        for(int i=0;i<s.relics.n;i++) {
            Relic r=ItemIndex.relic(s.relics.keys[i]);
            switch(r) {
                case ART_OF_WAR:
                    if(get(s,ItemFlags.WAR) && !get(s,ItemFlags.WAR_FIRST)) c.energy(1);
                    set(s,ItemFlags.WAR_FIRST,false);
                    set(s,ItemFlags.WAR,true);
                    break;
                case CAPTAINS_WHEEL: wheel(c,r,ItemFlags.WHEEL,3,18); break;
                case HORN_CLEAT: wheel(c,r,ItemFlags.CLEAT,2,14); break;
                case HAPPY_FLOWER: if(ItemRules.cycle(s,r,3)) c.energy(1); break;
                case INCENSE_BURNER:
                    // The counter ticks even if lethal Hourglass clears the queued power.
                    if(ItemRules.cycle(s,r,6) && !s.ended) c.apply(s.player,"IntangiblePlayer",1);
                    break;
                case INSERTER: if(ItemRules.cycle(s,r,2)) c.addSlots(1); break;
                case KUNAI: case SHURIKEN: case LETTER_OPENER: case ORNAMENTAL_FAN: case VELVET_CHOKER:
                    s.counter(r.id,0); break;
                case MERCURY_HOURGLASS: c.hitAll(null,3,Combat.THORNS); break;
                case NECRONOMICON: set(s,ItemFlags.NECRO,true); break;
                case ORANGE_PELLETS: s.vars.remove(ItemFlags.PELLETS); break;
                case ORICHALCUM: set(s,ItemFlags.ORICHALCUM,false); break;
                case STONE_CALENDAR: s.relics.add(r.id,1); break;
                case UNCEASING_TOP:
                    set(s,ItemFlags.TOP,true);
                    set(s,ItemFlags.TOP_DISABLED,false);
                    break;
                case HOVERING_KITE: set(s,ItemFlags.KITE,false); break;
                case EMOTION_CHIP:
                    if(get(s,ItemFlags.EMOTION)) {
                        set(s,ItemFlags.EMOTION,false);
                        c.impulse();
                    }
                    break;
                case RUNIC_CAPACITOR:
                    if(get(s,ItemFlags.CAPACITOR)) {
                        set(s,ItemFlags.CAPACITOR,false);
                        c.addSlots(3);
                    }
                    break;
                case DAMARU:
                    // Crossing ten Mantra here queues Flurry of Blows
                    // behind the turn's normal draw.
                    s.vars.put("card.entering",1);
                    c.apply(s.player,"Mantra",1);
                    s.vars.remove("card.entering");
                    break;
                default: break;
            }
        }
    }

    static void afterDraw(Combat c) {
        State s=c.s;
        for(int i=0;i<s.relics.n;i++) switch(ItemIndex.relic(s.relics.keys[i])) {
            case WARPED_TONGS: upgradeRandom(s); break;
            case GAMBLING_CHIP:
                if(!get(s,ItemFlags.CHIP)) {
                    set(s,ItemFlags.CHIP,true);
                    ItemPotions.gamble(c);
                }
                break;
            case POCKETWATCH:
                if(!get(s,ItemFlags.WATCH) && s.counter(POCKETWATCH.id)<=3) c.draw(3);
                set(s,ItemFlags.WATCH,false);
                s.counter(POCKETWATCH.id,0);
                break;
            default: break;
        }
    }

    static void upgradeRandom(State s) {
        int[] hand=s.hand.array();
        int n=0;
        for(int serial:hand) {
            Face f=s.card(serial);
            if(f.type!=Face.STATUS && CardIndex.canUpgrade(f)) hand[n++]=serial;
        }
        if(n==0) return;
        Random r=new Random(s.shuffle.randomLong());
        // Collections.shuffle, on this eligible subset in physical order.
        // Frozen suffix entries are never read again.
        for(int i=n;i>1;i--) hand[r.nextInt(i)]=hand[i-1];
        s.upgrade(hand[0]);
    }

    static void end(Combat c) {
        State s=c.s;
        int cards=s.hand.n;
        if(s.relic(FROZEN_CORE.id) && s.orbCount<s.orbSlots) c.channel("Frost");
        if(s.relic(ORICHALCUM.id) && (s.player.block==0 || get(s,ItemFlags.ORICHALCUM))) {
            set(s,ItemFlags.ORICHALCUM,false);
            c.gainBlock(s.player,6);
        }
        for(int i=0;i<s.relics.n;i++) switch(ItemIndex.relic(s.relics.keys[i])) {
            case CLOAK_CLASP: if(cards!=0) c.gainBlock(s.player,cards); break;
            case NILRYS_CODEX:
                if(s.live()>0) {
                    int[] chosen=c.choose("REWARD",c.offer("CLASS",3),0,1);
                    if(chosen.length!=0) c.addDraw(c.create(s.card(chosen[0]).id,false),true);
                }
                break;
            case STONE_CALENDAR: if(s.counter(STONE_CALENDAR.id)==7) c.hitAll(null,52,Combat.THORNS); break;
            default: break;
        }
    }
}
