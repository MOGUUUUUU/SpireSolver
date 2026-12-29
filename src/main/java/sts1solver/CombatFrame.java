package sts1solver;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.megacrit.cardcrawl.core.CardCrawlGame;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.controller.CInputAction;
import com.megacrit.cardcrawl.helpers.controller.CInputHelper;
import com.megacrit.cardcrawl.helpers.input.InputHelper;
import com.megacrit.cardcrawl.rooms.AbstractRoom;
import com.megacrit.cardcrawl.vfx.AbstractGameEffect;
import com.megacrit.cardcrawl.vfx.PlayerTurnEffect;
import sts1solver.reflect.Reflect;

import java.lang.reflect.Field;
import java.util.Iterator;
import java.util.List;

/** The combat part of a native dungeon update, without another render, UI
 * dispatch, playtime increment or change to the game's clock. */
final class CombatFrame {
    private static final Field END_TIMER = Reflect.find(AbstractRoom.class, "endBattleTimer");
    private CombatFrame() {}

    // AbstractRoom.update also polls player input. Never repeat a physical
    // gesture, click, hotkey or drag across extra updates.
    static boolean quiet() {
        if (CInputHelper.actions != null) {
            for (CInputAction action : CInputHelper.actions) {
                if (action.justPressed || action.pressed || action.justReleased) return false;
            }
        }
        return !InputHelper.justClickedLeft && !InputHelper.justClickedRight
                && !InputHelper.justReleasedClickLeft && !InputHelper.justReleasedClickRight
                && !InputHelper.isMouseDown && !InputHelper.isMouseDown_R && !Gdx.input.isTouched()
                && !InputHelper.pressedEscape && !InputHelper.scrolledUp && !InputHelper.scrolledDown
                && !AbstractDungeon.player.isDraggingCard && !AbstractDungeon.player.inSingleTargetMode
                && !Gdx.input.isKeyPressed(Input.Keys.ANY_KEY)
                && !Gdx.input.isKeyJustPressed(Input.Keys.ANY_KEY);
    }

    static boolean active(AbstractRoom room) {
        return room != null && AbstractDungeon.getCurrRoom() == room && room.phase == AbstractRoom.RoomPhase.COMBAT
                && !AbstractDungeon.isFadingIn && !AbstractDungeon.isFadingOut
                && !CardCrawlGame.isPopupOpen && AbstractDungeon.player.currentHealth > 0
                && !AbstractDungeon.isScreenUp && AbstractDungeon.screen == AbstractDungeon.CurrentScreen.NONE;
    }

    // Leave the update that generates rewards and saves the game to the
    // normal dungeon loop. Never change the timer or manufacture a victory.
    static boolean beforeRewards(AbstractRoom room) {
        Object remaining = Reflect.get(END_TIMER, room);
        return remaining instanceof Float && (Float) remaining > Gdx.graphics.getDeltaTime();
    }

    static void advance(AbstractRoom room) {
        room.updateObjects();
        room.update();
        // As in AbstractDungeon.update, finish both effect passes before
        // promoting queued effects. Discard, exhaust and death have gameplay
        // consequences, so no effects or actions can simply be cleared.
        AbstractDungeon.turnPhaseEffectActive = false;
        updateEffects(AbstractDungeon.topLevelEffects, false);
        updateEffects(AbstractDungeon.effectList, true);
        promote(AbstractDungeon.effectsQueue, AbstractDungeon.effectList);
        promote(AbstractDungeon.topLevelEffectsQueue, AbstractDungeon.topLevelEffects);
    }

    private static void updateEffects(List<AbstractGameEffect> effects, boolean trackTurn) {
        for (Iterator<AbstractGameEffect> it = effects.iterator(); it.hasNext();) {
            AbstractGameEffect effect = it.next();
            effect.update();
            if (trackTurn && effect instanceof PlayerTurnEffect) AbstractDungeon.turnPhaseEffectActive = true;
            if (effect.isDone) it.remove();
        }
    }

    private static void promote(List<AbstractGameEffect> queue, List<AbstractGameEffect> effects) {
        if (queue.isEmpty()) return;
        effects.addAll(queue);
        queue.clear();
    }
}
