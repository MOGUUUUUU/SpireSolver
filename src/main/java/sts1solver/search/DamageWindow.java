package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.AbstractOrb;
import com.megacrit.cardcrawl.orbs.EmptyOrbSlot;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import sts1solver.fast.AttackOrder;
import java.util.*;

/**
 * Lower bound on the turn of a zero-potion kill. This is a relaxation, never
 * a transition engine. Use only behind the root rules check in ContinuationBound.
 * Only a fully replayed maximum-HP win can end the search at this bound.
 */
final class DamageWindow {
    static final DamageWindow UNKNOWN = new DamageWindow(0,false);
    final int earliest;
    final boolean noPassiveKill;

    private DamageWindow(int earliest,boolean noPassiveKill) {
        this.earliest=earliest;
        this.noPassiveKill=noPassiveKill;
    }

    private static final Set<String> DIRECT = new HashSet<>(Arrays.asList(
        "Strike_R","Defend_R","Bash","Strike_P","Defend_P","Eruption","Vigilance",
        "Pommel Strike","Shrug It Off","Anger","Cleave","Iron Wave","Inflame",
        "AscendersBane","Slimed","Dazed","Wound"));
    private static final Set<String> FIGHTS = new HashSet<>(Arrays.asList(
        "JawWorm","Cultist","GremlinNob","Sentry"));

    static DamageWindow installed() {
        AbstractPlayer p=AbstractDungeon.player;
        if (!p.powers.isEmpty() || !"Neutral".equals(p.stance.ID)
                || p.hand.size()>10 || EnergyPanel.totalCount<0 || EnergyPanel.totalCount>30)
            return UNKNOWN;
        for (AbstractOrb orb:p.orbs) if (!(orb instanceof EmptyOrbSlot)) return UNKNOWN;
        for (AbstractRelic r:p.relics) if (!"Burning Blood".equals(r.relicId)) return UNKNOWN;
        int hp=0;
        for (AbstractMonster m:AbstractDungeon.getMonsters().monsters) {
            if (!FIGHTS.contains(m.getClass().getSimpleName()) || m.currentHealth<=0) return UNKNOWN;
            for (com.megacrit.cardcrawl.powers.AbstractPower power:m.powers)
                if (!"Anger".equals(power.ID) && !"Artifact".equals(power.ID)
                        && !"Strength".equals(power.ID) && !"Ritual".equals(power.ID)) return UNKNOWN;
            hp+=m.currentHealth;
        }
        boolean direct=true, starter=true;
        for (CardGroup pile:new CardGroup[]{p.hand,p.discardPile,p.drawPile,p.exhaustPile}) {
            for (AbstractCard c:pile.group) {
                if (!DIRECT.contains(c.cardID)) direct=false;
                if (!("Strike_R".equals(c.cardID) || "Bash".equals(c.cardID) || "Defend_R".equals(c.cardID))
                        || c.cost!=c.costForTurn || c.cost<=0 || c.cost>3 || c.freeToPlayOnce
                        || c.isInAutoplay || c.retain || c.selfRetain) starter=false;
            }
        }
        int turn=GameActionManager.turn;
        AttackOrder.Result first=BoundedFinish.firstTurn(p.hand.group, EnergyPanel.totalCount);
        int current=first==null ? orbCeiling(p.hand.group, EnergyPanel.totalCount) : first.damage;
        if (current>=hp) return new DamageWindow(turn,direct);
        // For a plain Ironclad deck the next five cards are fixed before
        // reshuffle. Give every attack the full Vulnerable bonus for free.
        if (starter && p.gameHandSize==5 && p.drawPile.size()>=5 && p.energy.energyMaster==3) {
            int next=0;
            for (int j=0;j<5;j++) {
                AbstractCard c=p.drawPile.group.get(p.drawPile.size()-1-j);
                if (c.baseDamage>0) next+=(c.baseDamage*3+1)/2;
            }
            if (current+next<hp) return new DamageWindow(turn+2,true);
        }
        return new DamageWindow(turn+1,direct);
    }

    // With empty slots and no focus, each lightning can contribute at most
    // one 8-damage evoke OR a passive on turn one. Charge a further 8 for
    // every Dualcast, including casts that might hit an empty slot or frost.
    static int orbCeiling(List<AbstractCard> hand,int energy) {
        int[] damage=new int[hand.size()], cost=new int[hand.size()];
        for (int i=0;i<hand.size();i++) {
            AbstractCard c=hand.get(i);
            if (c.freeToPlayOnce || c.isInAutoplay || c.costForTurn<0 || c.costForTurn>3)
                return Integer.MAX_VALUE;
            int d=Math.max(0,c.baseDamage);
            switch(c.cardID) {
                case "Defend_B": break;
                case "Strike_B": case "Cold Snap": damage[i]=d; break;
                case "Ball Lightning": damage[i]=d+8; break;
                case "Dualcast": case "Zap": damage[i]=8; break;
                default: return Integer.MAX_VALUE;
            }
            if (damage[i]>50) return Integer.MAX_VALUE;
            cost[i]=c.costForTurn;
        }
        return AttackOrder.solve(energy,damage,cost,0,0).damage;
    }
}
