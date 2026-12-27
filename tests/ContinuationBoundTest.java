package sts1solver.search;

/** Whitelist tests deliberately avoid constructing engine objects or initializing libGDX. */
public final class ContinuationBoundTest {
    private static final String GAME = "com.megacrit.cardcrawl.";

    private static ContinuationBound classify(String... classes) {
        ContinuationBound rule = ContinuationBound.begin();
        for (String id : classes) rule = rule.includeClass(GAME + id);
        return rule;
    }

    private static void expect(ContinuationBound rule, int gain, boolean plain, String what) {
        expect(rule, gain, plain, plain, what);
    }

    private static void expect(ContinuationBound rule, int gain, boolean plain, boolean endSafe, String what) {
        if (rule.healAllowance != gain || rule.noSelection != plain || rule.noEndTurnSelection != endSafe)
            throw new AssertionError(what + ": " + rule.healAllowance + ", " + rule.noSelection
                    + ", " + rule.noEndTurnSelection);
    }

    public static void main(String[] args) {
        expect(classify("characters.Ironclad", "cards.red.Bash", "cards.red.Defend_Red",
                "relics.BurningBlood", "monsters.exordium.GremlinNob", "powers.AngerPower"),
                6, true, "Allow post-battle heal conservatively");
        expect(classify("characters.Defect", "cards.blue.Dualcast", "orbs.Lightning",
                "relics.CrackedCore", "powers.FrailPower", "powers.VulnerablePower",
                "monsters.exordium.SlimeBoss", "powers.SplitPower", "cards.status.Slimed"),
                0, true, "No incoming damage or timing assumptions");
        expect(classify("characters.Watcher", "cards.purple.Vigilance", "cards.purple.Eruption",
                "stances.WrathStance", "powers.WeakPower"), 0, true, "Stance and weak");
        expect(classify("characters.TheSilent", "cards.green.DeadlyPoison", "cards.green.Survivor",
                "cards.green.Catalyst", "powers.PoisonPower"), 0, false, true, "Manual discard");
        for (String manual : new String[]{"Survivor", "Acrobatics", "DaggerThrow", "Prepared",
                "Concentrate", "Setup"}) {
            expect(classify("cards.green." + manual, "relics.BurningBlood"), 6, false, true, manual);
            expect(classify("cards.green." + manual, "powers.RetainCardPower"), 0, false, manual);
            expect(classify("powers.ToolsOfTheTradePower", "cards.green." + manual), 0, false, manual);
            expect(classify("cards.green." + manual, "powers.MayhemPower"), -1, false, manual);
            expect(classify("powers.StasisPower", "cards.green." + manual), -1, false, manual);
            expect(classify("cards.green." + manual, "potions.SkillPotion"), -1, false, manual);
        }
        for (String picker : new String[]{"cards.green.WellLaidPlans", "powers.RetainCardPower",
                "powers.ToolsOfTheTradePower", "cards.purple.ThirdEye", "cards.red.Armaments",
                "cards.blue.Hologram", "powers.watcher.ForesightPower", "relics.RunicPyramid"}) {
            expect(classify(picker, "relics.BurningBlood", "cards.red.Strike_Red"), 6, false, picker);
            expect(classify("relics.BurningBlood", picker), 6, false, picker);
        }
        for (String unsafe : new String[]{"cards.red.Feed", "cards.red.Reaper", "cards.colorless.Bite",
                "cards.blue.SelfRepair", "cards.colorless.BandageUp", "cards.green.Alchemize",
                "cards.red.InfernalBlade", "cards.blue.CreativeAI", "cards.colorless.Discovery",
                "relics.BirdFacedUrn", "relics.DeadBranch", "relics.LizardTail", "relics.MeatOnTheBone",
                "relics.MagicFlower", "powers.RepairPower", "powers.RegenPower", "powers.NightmarePower",
                "powers.StasisPower", "powers.CreativeAIPower", "cards.green.ModdedAttack"}) {
            expect(classify("cards.red.Strike_Red", unsafe, "relics.BurningBlood"), -1, false, unsafe);
        }
        expect(classify("relics.BurningBlood", "relics.BurningBlood"), -1, false, "Duplicate relics");
        expect(ContinuationBound.begin().includeClass("modded.cards.red.Strike_Red"), -1, false, "Lookalike");
        expect(ContinuationBound.begin().includeClass(null), -1, false, "Missing class");
        System.out.println("ContinuationBoundTest OK");
    }
}
