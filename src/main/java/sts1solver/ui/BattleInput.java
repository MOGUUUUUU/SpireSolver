package sts1solver.ui;

import com.evacipated.cardcrawl.modthespire.lib.SpirePatch;
import com.evacipated.cardcrawl.modthespire.lib.SpirePostfixPatch;
import com.megacrit.cardcrawl.helpers.input.InputHelper;

@SpirePatch(clz=InputHelper.class,method="updateFirst")
public final class BattleInput {
    @SpirePostfixPatch
    public static void afterInput() {
        BattlePanel.capture();
    }
}
