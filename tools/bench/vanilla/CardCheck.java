package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import java.io.File;
import java.lang.reflect.Field;
import sts1solver.fast.vanilla.CardIndex;
import sts1solver.fast.vanilla.Face;
import sts1solver.util.Log;

/** Compare the pure registry to actual constructions, including unusual
 * upgrade paths normally unavailable at a campfire. */
public final class CardCheck {
    private static Field multi;
    private static int checked;

    private static void check(AbstractCard c,Face f) throws Exception {
        int type=Face.class.getField(c.type.name()).getInt(null);
        int target=Face.class.getField(c.target.name()).getInt(null);
        if(!c.cardID.equals(f.id) || !c.color.name().equals(f.color) || !c.rarity.name().equals(f.rarity) ||
                c.upgraded!=f.upgraded || c.timesUpgraded!=f.upgrades || c.canUpgrade()!=CardIndex.canUpgrade(f) ||
                type!=f.type || target!=f.target || c.cost!=f.cost || c.costForTurn!=f.turnCost ||
                c.baseDamage!=f.damage || c.baseBlock!=f.block || c.baseMagicNumber!=f.magic || c.misc!=f.misc ||
                c.exhaust!=f.exhaust || c.isEthereal!=f.ethereal || c.selfRetain!=f.selfRetain || c.isInnate!=f.innate ||
                c.purgeOnUse!=f.purge || multi.getBoolean(c)!=((f.flags&CardIndex.MULTI)!=0) ||
                c.hasTag(AbstractCard.CardTags.STRIKE)!=f.strike || c.hasTag(AbstractCard.CardTags.HEALING)!=f.healing ||
                c.hasTag(AbstractCard.CardTags.STARTER_STRIKE)!=f.starterStrike ||
                c.hasTag(AbstractCard.CardTags.STARTER_DEFEND)!=f.starterDefend ||
                c.hasTag(AbstractCard.CardTags.EMPTY)!=((f.flags&CardIndex.TAG_EMPTY)!=0))
            throw new AssertionError("face mismatch "+c.cardID+" x"+c.timesUpgraded+" versus "+f);
        checked++;
    }
    static void run() throws Exception {
        multi=AbstractCard.class.getDeclaredField("isMultiDamage");
        multi.setAccessible(true);
        if(CardLibrary.cards.size()!=CardIndex.COUNT) throw new AssertionError("registry size");
        for(String id:CardIndex.ids()) {
            AbstractCard c=CardLibrary.getCopy(id);
            Face f=CardIndex.create(id,false);
            check(c,f);
            if(c.canUpgrade() || id.equals("Burn")) {
                c.upgrade();
                check(c,CardIndex.create(id,true));
                if(!id.equals("Burn")) {
                    CardIndex.upgrade(f);
                    check(c,f);
                }
                if(id.equals("Searing Blow")) for(int i=0;i<9;i++) {
                    CardIndex.upgrade(f);
                    c.upgrade();
                    check(c,f);
                }
            }
        }
        Log.info("CARDS registry="+CardIndex.COUNT+" checked="+checked);
        if(!new File("completed").createNewFile()) throw new AssertionError("stale directory");
    }
}
