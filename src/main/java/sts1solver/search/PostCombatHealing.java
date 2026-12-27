package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.powers.RepairPower;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.relics.BlackBlood;
import com.megacrit.cardcrawl.relics.BurningBlood;
import com.megacrit.cardcrawl.relics.FaceOfCleric;
import com.megacrit.cardcrawl.relics.MagicFlower;
import com.megacrit.cardcrawl.relics.MarkOfTheBloom;
import com.megacrit.cardcrawl.relics.MeatOnTheBone;
import com.megacrit.cardcrawl.rooms.AbstractRoom;

/**
 * Panel-only estimate for the current board. Search stops on the last
 * combat action. The room awards victory HP and max HP later. Read stock
 * effects without invoking game callbacks or mutating the player.
 */
public final class PostCombatHealing {
    private PostCombatHealing() {}

    /** HP actually restored if this board wins now, including the HP cap. */
    public static int bound() {
        return estimate(null);
    }

    public static String describe() {
        StringBuilder sources = new StringBuilder();
        int healed = estimate(sources);
        if (sources.length() == 0) return "";
        return "此刻胜利预计回血 +" + healed + "，不计入战损（" + sources + "）";
    }

    private static int estimate(StringBuilder sources) {
        AbstractPlayer p = AbstractDungeon.player;
        if (p == null || p.currentHealth <= 0 || p.relics == null) return 0;
        boolean blocked = false, flower = false, bone = false;
        for (AbstractRelic relic : p.relics) {
            if (relic == null) continue;
            Class<?> type = relic.getClass();
            if (type == MarkOfTheBloom.class) blocked = true;
            if (type == MagicFlower.class) flower = true;
            if (type == MeatOnTheBone.class) bone = true;
        }
        flower = flower && AbstractDungeon.currMapNode != null &&
                AbstractDungeon.getCurrRoom() != null &&
                AbstractDungeon.getCurrRoom().phase == AbstractRoom.RoomPhase.COMBAT;
        int hp = p.currentHealth, max = p.maxHealth;
        // AbstractRoom.endBattle checks Meat before AbstractPlayer.onVictory
        // iterates relics and then powers. Magic Flower rounds every heal.
        if (bone && hp <= max / 2) {
            hp += healed("带骨肉", 12, max - hp, flower, blocked, sources);
        }
        for (AbstractRelic relic : p.relics) {
            if (relic == null) continue;
            Class<?> type = relic.getClass();
            if (type == BurningBlood.class) {
                hp += healed("燃烧之血", 6, max - hp, flower, blocked, sources);
            } else if (type == BlackBlood.class) {
                hp += healed("黑暗之血", 12, max - hp, flower, blocked, sources);
            } else if (type == FaceOfCleric.class && !(Settings.isEndless && p.hasBlight("FullBelly"))) {
                max++;
                hp += healed("牧师的脸，上限 +1", 1, max - hp, flower, blocked, sources);
            }
        }
        if (p.powers != null) for (AbstractPower power : p.powers) {
            if (power != null && power.getClass() == RepairPower.class && power.amount > 0) {
                hp += healed("自我修复", power.amount, max - hp, flower, blocked, sources);
            }
        }
        if (sources != null && sources.length() > 0) {
            if (blocked) sources.append("，绽放印记禁止回血");
            else if (flower) sources.append("，含魔法花加成");
        }
        return hp - p.currentHealth;
    }

    private static int healed(String name, int amount, int missing, boolean flower,
                              boolean blocked, StringBuilder sources) {
        if (missing <= 0) return 0;
        int gain = blocked ? 0 : Math.min(missing, flower ? Math.round(amount * 1.5f) : amount);
        if (sources != null) {
            if (sources.length() != 0) sources.append("，");
            sources.append(name);
            if (gain > 0) sources.append(" 回血 +").append(gain);
        }
        return gain;
    }
}
