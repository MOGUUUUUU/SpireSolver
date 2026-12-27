package sts1solver.search;

import com.megacrit.cardcrawl.potions.*;
import com.megacrit.cardcrawl.relics.*;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Items carried into a settled combat whose effects have already been
 * applied (e.g. max HP, potion slots and energy master), or only affect
 * the map, shops, camps, rewards, etc. An unrecognized subclass may have
 * combat hooks. Neither the displayed name nor a matching ID is enough.
 *
 * These items neither inspect the exhaust pile nor change its order.
 * Use the same checks for the numeric planner and the narrow inert pile
 * comparison. Native search bounds remain independent of slot policy.
 */
final class PassiveInventory {
    private PassiveInventory() {}

    private static final Set<Class<?>> OUTSIDE = new HashSet<Class<?>>(Arrays.asList(
            BustedCrown.class, Circlet.class, CoffeeDripper.class, Courier.class,
            DreamCatcher.class, Ectoplasm.class, EternalFeather.class, FrozenEye.class,
            FusionHammer.class, GoldenIdol.class, JuzuBracelet.class, Mango.class,
            Matryoshka.class, MawBank.class, MealTicket.class, MembershipCard.class,
            NeowsLament.class, NlothsGift.class, NlothsMask.class, OldCoin.class, Pear.class,
            PotionBelt.class, PrayerWheel.class, QuestionCard.class, RedCirclet.class,
            RegalPillow.class, Shovel.class, SmilingMask.class, SpiritPoop.class,
            TinyChest.class, WhiteBeast.class, WingBoots.class));
    private static final Set<Class<?>> MANUAL = new HashSet<Class<?>>(Arrays.asList(
            AncientPotion.class, BlockPotion.class, CultistPotion.class, DexterityPotion.class,
            EnergyPotion.class, EssenceOfSteel.class, ExplosivePotion.class, FearPotion.class,
            FocusPotion.class, LiquidBronze.class, PoisonPotion.class, PotionOfCapacity.class,
            SpeedPotion.class, SteroidPotion.class, StrengthPotion.class, SwiftPotion.class,
            WeakenPotion.class));

    static boolean outsideCombat(AbstractRelic r) {
        return r != null && OUTSIDE.contains(r.getClass());
    }

    // Every member is a direct effect or ordinary draw. No potion in this
    // set creates a new action source, picker, or passive resurrection.
    static boolean noPicker(AbstractPotion p) {
        return p!=null && MANUAL.contains(p.getClass());
    }

    // Only explicitly non-healing manual potions may use the no-loss
    // probe. Never include a generator or automatic trigger here.
    static boolean maySkip(int slot,AbstractPotion p) {
        return p != null && MANUAL.contains(p.getClass()) &&
                PotionPolicy.modeFor(slot,p.ID)==PotionPolicy.Mode.SMART;
    }

    static boolean disabled(int slot,AbstractPotion p) {
        // In particular, Fairy in a Bottle may take effect automatically.
        return p != null && MANUAL.contains(p.getClass()) &&
                PotionPolicy.modeFor(slot,p.ID)==PotionPolicy.Mode.DISABLED;
    }
}
