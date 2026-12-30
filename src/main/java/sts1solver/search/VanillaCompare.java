package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.AbstractCreature;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.AbstractOrb;
import com.megacrit.cardcrawl.orbs.EmptyOrbSlot;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.random.Random;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.util.IdentityHashMap;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import sts1solver.fast.CombatRng;
import sts1solver.fast.vanilla.*;
import sts1solver.reflect.Reflect;

/** Compare a locked prediction with the disposable native replay.
 * There is no path from the comparator back to the planner. */
public final class VanillaCompare {
    private final StringBuilder diff=new StringBuilder();
    /** Kept only inside one final native fork. Generated serials are bound
     * when they first enter a visible pile. A later equal face cannot take
     * the place of a card we have already observed. */
    static final class Physical {
        final Map<Integer,AbstractCard> actual=new HashMap<>();
        final IdentityHashMap<AbstractCard,Integer> serials=new IdentityHashMap<>();
        private final Pile hand=new Pile(),discard=new Pile();
        private String stance;
        private int turn,played;
        void remember(State s) {
            hand.copyFrom(s.hand);
            discard.copyFrom(s.discard);
            stance=s.stance;
            turn=s.turn;
            played=s.played;
        }
        // DiscardToHandAction refreshes Flurry itself. Spirit Shield can
        // still show the hand size immediately before the return. Require
        // exactly one stance-changing play and the same physical cards.
        boolean beforeFlurry(State s,Face shield,int block) {
            if(stance==null || turn!=s.turn || stance.equals(s.stance) || s.played!=played+1 || hand.n!=s.hand.n ||
                    !hand.contains(shield.serial) || shield.block!=(hand.n-1)*shield.magic ||
                    block!=(hand.n-2)*shield.magic) return false;
            int returned=s.hand.top(),used=s.playedThisTurn.top();
            if(s.card(returned).kind!=CardIndex.FLURRY_OF_BLOWS || !discard.contains(returned)) return false;
            int slot=hand.indexOf(used);
            if(slot<0) return false;
            for(int i=0;i<hand.n-1;i++) if(s.hand.a[i]!=hand.a[i<slot?i:i+1]) return false;
            return true;
        }
        boolean compatible(int serial,AbstractCard card) {
            AbstractCard expected=actual.get(serial);
            Integer previous=serials.get(card);
            return (expected==null || expected==card) && (previous==null || previous==serial);
        }
        boolean bind(int serial,AbstractCard card) {
            if(!compatible(serial,card)) return false;
            actual.put(serial,card);
            serials.put(card,serial);
            return true;
        }
    }
    private final Physical physical;
    private VanillaCompare(Physical physical) { this.physical=physical; }
    private void check(String name,Object expected,Object actual) {
        if(Objects.equals(expected,actual) || diff.length()>1000) return;
        if(diff.length()>0) diff.append(", ");
        diff.append(name).append('=').append(expected).append(" native=").append(actual);
    }
    private void rng(String label,CombatRng predicted,Random actual) {
        check(label,predicted.counter(),actual==null?-1:actual.counter);
        if(actual!=null && actual.random!=null) {
            check(label+".first",predicted.first(),actual.random.getState(0));
            check(label+".second",predicted.second(),actual.random.getState(1));
        }
    }
    private void unit(String name,Unit u,AbstractCreature actual) {
        check(name+".hp",u.hp,actual.currentHealth);
        check(name+".max",u.maxHp,actual.maxHealth);
        check(name+".block",u.block,actual.currentBlock);
        check(name+".halfDead",u.halfDead,actual.halfDead);
        if(!u.alive()) return;
        int nightmares=0,expected=0;
        for(AbstractPower power:actual.powers) {
            String id="Night Terror".equals(power.ID)?CardRules.nightmareKey(nightmares++):power.ID;
            check(name+"."+id,u.has(id)?u.power(id):null,power.amount);
        }
        for(int i=0;i<u.powers.n;i++) {
            String id=u.powers.keys[i];
            if(id.startsWith("Night Terror")) { expected++; continue; }
            if(!actual.hasPower(id)) check(name+"."+id,u.power(id),null);
        }
        if(expected!=nightmares) check(name+".Night Terror count",expected,nightmares);
    }
    private static boolean matchesFace(Face f,AbstractCard a) {
        return f.id.equals(a.cardID) && f.upgrades==a.timesUpgraded && f.cost==a.cost
                && f.turnCost==a.costForTurn && f.free==a.freeToPlayOnce && f.damage==a.baseDamage
                && f.magic==a.baseMagicNumber && f.block==a.baseBlock && f.misc==a.misc;
    }
    private void pile(String name,State s,Pile pile,CardGroup group) {
        check(name+".size",pile.n,group.size());
        boolean[] used=null;
        for(int i=0;i<Math.min(pile.n,group.size());i++) {
            String at=name+'['+i+']';
            Face f=s.card(pile.a[i]);
            AbstractCard a=group.group.get(i);
            if(pile==s.exhaust && f.fadedAt>0) {
                // The game shuffles only this trigger list via the JDK's
                // unseeded Collections.shuffle. Never exchange batches or
                // repair a changed order in the numeric search state.
                if(used==null) used=new boolean[group.size()];
                int j=i;
                while(j>0 && s.card(pile.a[j-1]).fadedAt==f.fadedAt) j--;
                for(;j<group.size() && j<pile.n && s.card(pile.a[j]).fadedAt==f.fadedAt;j++) {
                    AbstractCard actual=group.group.get(j);
                    if(!used[j] && matchesFace(f,actual) && (physical==null || physical.compatible(f.serial,actual))) {
                        a=actual; used[j]=true; break;
                    }
                }
                if(j>=group.size() || j>=pile.n || s.card(pile.a[j]).fadedAt!=f.fadedAt)
                    check(at+".ethereal",f.id,"missing");
            }
            if(physical!=null && !physical.bind(f.serial,a)) check(at+".serial",f.serial,physical.serials.get(a));
            check(at,f.id,a.cardID);
            check(at+".upgrades",f.upgrades,a.timesUpgraded);
            check(at+".cost",f.cost,a.cost);
            // Soul.update may still be animating this transfer. The only
            // other permitted cost is the actual pre-flight value. Once
            // back in hand, matching is unconditional again.
            if(!((pile==s.discard || pile==s.draw) && a.costForTurn==f.flightCost))
                check(at+".turnCost",f.turnCost,a.costForTurn);
            check(at+".free",f.free,a.freeToPlayOnce);
            check(at+".damage",f.damage,a.baseDamage);
            // Reboot drains the discard pile while cards still in hand
            // receive applyPowers. Stack caches the size at its last
            // refresh. Once back in hand the value must match exactly.
            int base=f.upgraded?3:0;
            boolean away=pile==s.draw || pile==s.discard;
            boolean reboot=away && f.kind==CardIndex.STACK && f.shuffleBlock>0 &&
                    a.baseBlock>=base && a.baseBlock<=base+f.shuffleBlock;
            // Meditate can leave Spirit Shield as the very first discarded
            // card after retaining. Only its two recorded caches are valid.
            boolean retained=away && f.kind==CardIndex.SPIRIT_SHIELD && f.priorRetainBlock>0 &&
                    a.baseBlock==f.priorRetainBlock;
            boolean returned=pile==s.hand && f.kind==CardIndex.SPIRIT_SHIELD && a.baseBlock!=f.block &&
                    physical!=null && physical.beforeFlurry(s,f,a.baseBlock);
            if(!reboot && !retained && !returned) check(at+".block",f.block,a.baseBlock);
            check(at+".magic",f.magic,a.baseMagicNumber);
            check(at+".misc",f.misc,a.misc);
            check(at+".retain",f.retain,a.retain);
            check(at+".exhaust",f.exhaust,a.exhaust);
        }
    }
    // Some effects (e.g. Finisher, Force Field and Blood for Blood)
    // depend on events whose effects cannot be inferred from today's HP,
    // the visible powers or the five piles. A history entry can point at
    // the same physical card as an earlier play or one of the live piles.
    private void history(String name,State s,Pile history,List<AbstractCard> actual) {
        check(name+".size",history.n,actual.size());
        for(int i=0;i<Math.min(history.n,actual.size());i++) {
            int serial=history.a[i];
            AbstractCard card=actual.get(i);
            if(!s.card(serial).id.equals(card.cardID)) check(name+'['+i+']',s.card(serial).id,card.cardID);
            if(physical!=null && !physical.bind(serial,card))
                check(name+'['+i+"].serial",serial,physical.serials.get(card));
        }
    }
    private String compare(State s) {
        AbstractPlayer p=AbstractDungeon.player;
        List<AbstractMonster> room=AbstractDungeon.getMonsters().monsters;
        check("hp",s.player.hp,p.currentHealth);
        check("maxHp",s.player.maxHp,p.maxHealth);
        check("gold",s.gold,p.gold);
        int countParasite=0;
        for(AbstractCard f:p.masterDeck.group) if("Parasite".equals(f.cardID)) countParasite++;
        check("master.Parasite",s.vars.get("master.Parasite"),countParasite);
        check("turn",s.turn,GameActionManager.turn);
        rng("cardRandom",s.cardRandom,AbstractDungeon.cardRandomRng);
        rng("shuffle",s.shuffle,AbstractDungeon.shuffleRng);
        rng("ai",s.ai,AbstractDungeon.aiRng);
        rng("misc",s.misc,AbstractDungeon.miscRng);
        rng("monster",s.monster,AbstractDungeon.monsterRng);
        rng("monsterHp",s.monsterHp,AbstractDungeon.monsterHpRng);
        rng("potion",s.potionRng,AbstractDungeon.potionRng);
        rng("card",s.cardRng,AbstractDungeon.cardRng);
        rng("relic",s.relicRng,AbstractDungeon.relicRng);
        check("belt",s.potions.length,p.potions.size());
        for(int i=0;i<Math.min(s.potions.length,p.potions.size());i++) {
            AbstractPotion a=p.potions.get(i);
            check("slot"+i,s.potions[i],a==null || a instanceof PotionSlot?null:a.ID);
        }
        boolean actualEnded=p.currentHealth<=0 || p.isDead
                || AbstractDungeon.getCurrRoom()!=null
                    && (AbstractDungeon.getCurrRoom().isBattleOver || AbstractDungeon.getCurrRoom().smoked)
                || AbstractDungeon.getMonsters().areMonstersBasicallyDead();
        check("ended",s.ended,actualEnded);
        if(!s.ended) {
            check("energy",s.energy,EnergyPanel.totalCount);
            GameActionManager a=AbstractDungeon.actionManager;
            history("played.turn",s,s.playedThisTurn,a.cardsPlayedThisTurn);
            history("played.combat",s,s.playedCards,a.cardsPlayedThisCombat);
            check("played",s.played,a.cardsPlayedThisTurn.size());
            check("playedCombat",s.playedCombat,a.cardsPlayedThisCombat.size());
            check("discarded",s.discarded,GameActionManager.totalDiscardedThisTurn);
            check("damaged",s.vars.get("damagedThisCombat"),p.damagedThisCombat);
            check("damage.turn",s.vars.get("damageReceivedThisTurn"),GameActionManager.damageReceivedThisTurn);
            check("damage.combat",s.vars.get("damageReceivedThisCombat"),GameActionManager.damageReceivedThisCombat);
            check("stance",s.stance,p.stance.ID);
            check("relics",s.relics.n,p.relics.size());
            String flags=VanillaItemSnapshot.mismatch(s,p);
            if(flags!=null) check("inventory",null,flags);
            for(AbstractRelic r:p.relics) check("relic."+r.relicId,s.relic(r.relicId)?s.counter(r.relicId):null,r.counter);
            unit("player",s.player,p);
            check("enemies",s.enemies.length,room.size());
            for(int i=0;i<Math.min(room.size(),s.enemies.length);i++) {
                Unit u=s.enemies[i];
                AbstractMonster m=room.get(i);
                String label="m"+i;
                check(label,u.species,m.getClass().getSimpleName());
                check(label+".escaped",u.escaped,m.escaped || m.isEscaping);
                if(u.escaped) continue;
                unit(label,u,m);
                if(!u.alive()) continue;
                if(u.has("Stasis") && m.hasPower("Stasis")) {
                    AbstractPower effect=m.getPower("Stasis");
                    AbstractCard held=(AbstractCard)Reflect.get(effect.getClass(),"card",effect);
                    int serial=u.vars.get("stasis");
                    if(held==null || serial<=0 || !matchesFace(s.card(serial),held)
                            || physical!=null && !physical.bind(serial,held))
                        check(label+".stasis",serial,held==null?null:held.cardID);
                }
                check(label+".move",u.nextMove,(int)m.nextMove);
                check(label+".intent",u.intent,m.intent.name());
                check(label+".base",u.attack,m.getIntentBaseDmg());
                if(u.attack>=0) check(label+".hits",u.hits,Boolean.TRUE.equals(
                        Reflect.get(AbstractMonster.class,"isMultiDmg",m))?Reflect.get(AbstractMonster.class,"intentMultiAmt",m):1);
            }
            pile("hand",s,s.hand,p.hand); pile("draw",s,s.draw,p.drawPile);
            pile("discard",s,s.discard,p.discardPile); pile("exhaust",s,s.exhaust,p.exhaustPile);
            pile("limbo",s,s.limbo,p.limbo);
            check("slots",s.orbSlots,p.maxOrbs);
            int count=0;
            for(AbstractOrb orb:p.orbs) if(!(orb instanceof EmptyOrbSlot)) {
                if(count<s.orbCount) {
                    check("orb"+count,s.orbs[count].id,orb.ID);
                    if("Dark".equals(orb.ID)) check("dark"+count,s.orbs[count].value,orb.evokeAmount);
                }
                count++;
            }
            check("orbs",s.orbCount,count);
        } else if(!s.escaped && s.player.hp>0) {
            for(AbstractMonster m:room) if(!m.isDeadOrEscaped() && !m.isDying)
                check("living enemy",null,m.id);
        }
        if(diff.length()!=0) return diff.toString();
        if(physical!=null) physical.remember(s);
        return null;
    }
    public static String mismatch(State expected) { return new VanillaCompare(null).compare(expected); }
    static String mismatch(State expected,Physical physical) { return new VanillaCompare(physical).compare(expected); }
}
