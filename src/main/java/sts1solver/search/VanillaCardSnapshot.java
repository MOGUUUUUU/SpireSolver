package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.Soul;
import com.megacrit.cardcrawl.cards.SoulGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.orbs.AbstractOrb;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.powers.TheBombPower;
import com.megacrit.cardcrawl.rooms.AbstractRoom;
import sts1solver.fast.vanilla.CardIndex;
import sts1solver.fast.vanilla.CardRules;
import sts1solver.fast.vanilla.State;
import sts1solver.reflect.Reflect;

/** Import only the numeric data needed by card-specific listeners.
 * Game objects are read at capture, never retained in a search state. */
public final class VanillaCardSnapshot {
    private VanillaCardSnapshot() {}

    public static void capture(State s,AbstractPlayer p) {
        s.vars.put("damagedThisCombat",p.damagedThisCombat);
        for (AbstractOrb orb:AbstractDungeon.actionManager.orbsChanneledThisCombat) {
            if ("Lightning".equals(orb.ID)) s.vars.add("card.Lightning",1);
            if ("Frost".equals(orb.ID)) s.vars.add("card.Frost",1);
        }
        if (AbstractDungeon.actionManager.mantraGained!=0)
            s.vars.put("card.mantra",AbstractDungeon.actionManager.mantraGained);

        int n=0;
        for (AbstractCard f:p.masterDeck.group) {
            int kind=CardIndex.kind(f.cardID);
            if (kind==CardIndex.SEARING_BLOW) s.vars.put("card.searing."+n,1);
            if (kind==CardIndex.SEARING_BLOW || !f.upgraded && f.type!=AbstractCard.CardType.CURSE
                    && f.type!=AbstractCard.CardType.STATUS) n++;
        }
        if (n>0) s.vars.put("card.lessons",n);
        Object offset=Reflect.get(TheBombPower.class,"bombIdOffset",null);
        if (offset instanceof Integer && (Integer)offset!=0) s.vars.put("card.bombIndex",(Integer)offset);
        int nightmares=0;
        for (AbstractPower power:p.powers) {
            String id=power.ID;
            if ("Combust".equals(id)) s.vars.put("card.combust",value(power,"hpLoss"));
            if ("DevaForm".equals(id)) s.vars.put("card.deva",value(power,"energyGainAmount"));
            if ("Panache".equals(id)) s.vars.put("card.panache",value(power,"damage"));
            if (id.startsWith("TheBomb")) s.vars.put("card."+id,value(power,"damage"));
            if ("Night Terror".equals(id)) {
                Object card=Reflect.get(power.getClass(),"card",power);
                if (!(card instanceof AbstractCard)) throw new IllegalArgumentException("Missing Nightmare template");
                String key=CardRules.nightmareKey(nightmares++);
                s.vars.put("card."+key,VanillaSnapshot.register(s,(AbstractCard)card));
            }
        }
    }

    /** A cost change while a card rests in a pile (e.g. Eviscerate or an
     * Apotheosis upgrade) survives a mid-turn import. Only a pending card
     * transfer still has a Soul that will clear the old per-turn cost. */
    static boolean moving(AbstractCard card) {
        if (!SoulGroup.isActive()) return false;
        for (Object entry:transfers()) {
            Soul soul=(Soul)entry;
            if (!soul.isReadyForReuse && soul.card==card) return true;
        }
        return false;
    }

    /** The queue can empty before Soul clears a transferred card's turn cost.
     * Wait at the same boundary in native replay and live execution. */
    public static boolean pendingCostReset() {
        AbstractPlayer p=AbstractDungeon.player;
        if (p==null || AbstractDungeon.currMapNode==null) return false;
        AbstractRoom room=AbstractDungeon.getCurrRoom();
        if (room==null || room.isBattleOver || room.souls==null || !SoulGroup.isActive()) return false;
        for (Object entry:transfers()) {
            Soul soul=(Soul)entry;
            AbstractCard card=soul.card;
            if (!soul.isReadyForReuse && card!=null && card.costForTurn!=card.cost
                    && (soul.group==p.discardPile || soul.group==p.drawPile)
                    && soul.group.contains(card)) return true;
        }
        return false;
    }

    private static Iterable<?> transfers() {
        Object souls=Reflect.get(SoulGroup.class,"souls",AbstractDungeon.getCurrRoom().souls);
        if (!(souls instanceof Iterable<?>)) throw new IllegalArgumentException("Missing card transfer list");
        return (Iterable<?>)souls;
    }

    private static int value(AbstractPower power,String field) {
        Object value=Reflect.get(power.getClass(),field,power);
        if (!(value instanceof Integer)) throw new IllegalArgumentException("Missing "+power.ID+"."+field);
        return (Integer)value;
    }
}
