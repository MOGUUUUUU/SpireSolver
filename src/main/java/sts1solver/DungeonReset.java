package sts1solver;

import com.evacipated.cardcrawl.modthespire.lib.SpirePatch;
import com.evacipated.cardcrawl.modthespire.lib.SpirePrefixPatch;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;

@SpirePatch(clz=AbstractDungeon.class, method="reset")
public final class DungeonReset {
    @SpirePrefixPatch
    public static void beforeReset() {
        Gameplay.beforeDungeonReset();
    }
}
