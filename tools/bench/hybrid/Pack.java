package testcontent;

import basemod.BaseMod;
import basemod.interfaces.EditCardsSubscriber;
import com.evacipated.cardcrawl.modthespire.lib.SpireInitializer;

/** Minimal third-party registration. Only card setup subscribes to BaseMod. */
@SpireInitializer
public final class Pack implements EditCardsSubscriber {
    public static void initialize() { BaseMod.subscribe(new Pack()); }
    @Override public void receiveEditCards() { BaseMod.addCard(new Nova()); }
}
