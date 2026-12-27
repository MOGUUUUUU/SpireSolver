package sts1solver.mirror;

import com.megacrit.cardcrawl.actions.AbstractGameAction;
import com.megacrit.cardcrawl.actions.unique.AddCardToDeckAction;
import com.megacrit.cardcrawl.cards.curses.Parasite;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.characters.Defect;
import com.megacrit.cardcrawl.characters.Ironclad;
import com.megacrit.cardcrawl.characters.TheSilent;
import com.megacrit.cardcrawl.characters.Watcher;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.beyond.WrithingMass;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.vfx.AbstractGameEffect;
import com.megacrit.cardcrawl.vfx.cardManip.ShowCardAndObtainEffect;
import java.util.List;
import sts1solver.fast.vanilla.ItemIndex;
import sts1solver.reflect.Reflect;

/**
 * A Parasite acquired in combat lands in the master deck when its effect
 * finishes. The action itself only enqueues that effect. The headless
 * mirror has no render loop, so finish this particular new effect there.
 * Existing entries in effectList can be shared with the live game.
 */
public final class VanillaRewards {
    private final Object card;
    private final int index;
    private final List<AbstractGameEffect> effects;
    private VanillaRewards(Object card) {
        this.card=card;
        effects=AbstractDungeon.effectList;
        index=effects.size();
    }

    public static VanillaRewards beforeObtain(AbstractGameAction action) {
        if(!World.anyInstalled() || action==null || action.isDone || action.getClass()!=AddCardToDeckAction.class ||
                AbstractDungeon.effectList==null || AbstractDungeon.getMonsters().monsters.size()!=1 ||
                AbstractDungeon.getMonsters().monsters.get(0).getClass()!=WrithingMass.class) return null;
        AbstractPlayer p=AbstractDungeon.player;
        Class<?> hero=p.getClass();
        if(hero!=Ironclad.class && hero!=TheSilent.class && hero!=Defect.class && hero!=Watcher.class) return null;
        for(AbstractRelic r:p.relics) {
            ItemIndex.Relic type=ItemIndex.relic(r.relicId);
            if(type==null || !type.className.equals(r.getClass().getName())) return null;
        }
        Object card=Reflect.get(AddCardToDeckAction.class,"cardToObtain",action);
        return card!=null && card.getClass()==Parasite.class?new VanillaRewards(card):null;
    }

    public void afterObtain() {
        if(!World.anyInstalled() || AbstractDungeon.effectList!=effects) return;
        // Only the one object appended by the action above is eligible.
        // An Omamori charge can finish the effect in its constructor.
        if(effects.size()!=index+1) return;
        AbstractGameEffect effect=effects.get(index);
        if(effect.getClass()!=ShowCardAndObtainEffect.class) return;
        if(Reflect.get(ShowCardAndObtainEffect.class,"card",effect)!=card) return;
        // Run native onObtainCard, SoulGroup.obtain and onMasterDeckChange
        // once. Do not simulate those callbacks or advance unrelated effects.
        for(int i=0;i<256 && !effect.isDone;i++) effect.update();
        if(!effect.isDone) throw new IllegalStateException("Parasite receipt did not settle");
        effects.remove(index);
    }
}
