package sts1solver.search;

import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.AbstractOrb;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import sts1solver.drive.Driver;
import sts1solver.mirror.World;

import java.util.HashSet;
import java.util.Set;

/**
 * Classify the closure of an ordinary fight once, at a settled root. A branch may lose
 * HP to any source and finish at any time (including passive orb or poison damage).
 * No prediction of damage, block, shuffle order, target, or energy is needed.
 *
 * Only explicitly recognized mechanics can be present. Random card/potion generators,
 * resurrection, temporary storage of unknown cards, regeneration, max-HP gains and
 * unknown rules invalidate the classification. Actions with a possible selection
 * screen can still satisfy the HP bound, but cannot safely consume a parent world.
 */
final class ContinuationBound {
    /** Conservative maximum HP gain from any nonterminal descendant, -1 if unknown. */
    final int healAllowance;
    /** True only if all reachable actions, including end turn, are picker-free. */
    final boolean noSelection;
    /** Weaker condition used only for consuming an end-turn edge, never a card. */
    final boolean noEndTurnSelection;

    private static final ContinuationBound UNKNOWN = new ContinuationBound(-1, false, false);

    private ContinuationBound(int healAllowance, boolean noSelection, boolean noEndTurnSelection) {
        this.healAllowance = healAllowance;
        this.noSelection = noSelection;
        this.noEndTurnSelection = noEndTurnSelection;
    }

    private static final String GAME = "com.megacrit.cardcrawl.";
    private static final String BLOOD = GAME + "relics.BurningBlood";
    private static final Set<String> PLAIN = new HashSet<>();
    private static final Set<String> MANUAL_PICKER = new HashSet<>();
    private static final Set<String> PICKER = new HashSet<>();

    private static void add(Set<String> set, String pkg, String names) {
        for (String name : names.split(" ")) set.add(GAME + pkg + "." + name);
    }

    static {
        // Whitelist classes, not translated labels, mutable IDs or superclass matches.
        add(PLAIN, "characters", "Ironclad TheSilent Defect Watcher");
        add(PLAIN, "stances", "NeutralStance CalmStance WrathStance DivinityStance");
        add(PLAIN, "orbs", "EmptyOrbSlot Dark Frost Lightning Plasma");
        add(PLAIN, "cards.red", "Strike_Red Defend_Red Bash Anger Cleave PommelStrike ShrugItOff "
                + "IronWave Inflame BodySlam TwinStrike Clothesline ThunderClap BattleTrance Bloodletting "
                + "Bludgeon Carnage Clash DemonForm Disarm Entrench Evolve FeelNoPain FiendFire FireBreathing "
                + "FlameBarrier Flex GhostlyArmor HeavyBlade Hemokinesis Immolate Impervious Intimidate "
                + "LimitBreak Metallicize Offering PerfectedStrike PowerThrough Pummel Rage Rampage "
                + "RecklessCharge SecondWind SeeingRed Sentinel SeverSoul Shockwave SpotWeakness "
                + "SwordBoomerang Uppercut Whirlwind WildStrike Dropkick");
        add(PLAIN, "cards.green", "Strike_Green Defend_Green Neutralize DeadlyPoison Catalyst Backflip "
                + "DaggerSpray Bane Accuracy Adrenaline AfterImage Backstab BladeDance Blur BouncingFlask "
                + "Caltrops Choke CloakAndDagger CorpseExplosion CripplingPoison Dash Deflect DieDieDie "
                + "DodgeAndRoll Envenom EscapePlan Finisher Flechettes FlyingKnee Footwork GlassKnife "
                + "HeelHook InfiniteBlades LegSweep Malaise NoxiousFumes Outmaneuver PiercingWail "
                + "PoisonedStab Predator QuickSlash RiddleWithHoles Skewer Slice SneakyStrike SuckerPunch Terror");
        add(PLAIN, "cards.blue", "Strike_Blue Defend_Blue Zap Dualcast BallLightning ColdSnap BeamCell "
                + "Barrage BiasedCognition Blizzard BootSequence Buffer Capacitor Chaos Chill Claw "
                + "CompileDriver ConserveBattery Consume Coolheaded CoreSurge Darkness Defragment "
                + "DoomAndGloom DoubleEnergy Electrodynamics Fission FTL Fusion Glacier GoForTheEyes "
                + "Hyperbeam Leap LockOn Loop Melter MeteorStrike MultiCast Overclock Rainbow Recursion "
                + "ReinforcedBody Reprogram RipAndTear Skim Stack StaticDischarge SteamBarrier Storm "
                + "Streamline Sunder SweepingBeam Tempest ThunderStrike Turbo");
        add(PLAIN, "cards.purple", "Strike_Purple Defend_Watcher Eruption Vigilance BowlingBash Brilliance "
                + "Conclude Consecrate CrushJoints DevaForm Devotion EmptyBody EmptyFist EmptyMind Evaluate "
                + "Fasting FearNoEvil FlurryOfBlows FlyingSleeves FollowUp Halt Indignation InnerPeace "
                + "Judgement LikeWater MentalFortress PressurePoints Prostrate Ragnarok Rushdown Sanctity "
                + "SashWhip Scrawl SignatureMove SimmeringFury SpiritShield Study TalkToTheHand Tantrum "
                + "Wallop WaveOfTheHand Weave WheelKick");
        add(PLAIN, "cards.colorless", "Blind DarkShackles DramaticEntrance Finesse FlashOfSteel "
                + "GoodInstincts Impatience MasterOfStrategy MindBlast Panacea Panache SwiftStrike Trip");
        add(PLAIN, "cards.tempCards", "Insight Miracle Shiv");
        add(PLAIN, "cards.status", "Burn Dazed Slimed VoidCard Wound");
        add(PLAIN, "cards.curses", "AscendersBane Clumsy CurseOfTheBell Decay Doubt Injury Normality "
                + "Pain Regret Shame Writhe");

        // Picker status is independent of HP. Examples include both immediate and delayed
        // requests, such as retaining a card on a future end turn.
        // These pickers are opened by playing the card itself, never by drawing,
        // discarding, or retaining it. All automatic player-card sources that
        // could play one at turn boundaries (e.g. Mayhem) are excluded.
        add(MANUAL_PICKER, "cards.green", "Survivor Acrobatics DaggerThrow Prepared Concentrate Setup");
        add(PICKER, "cards.green", "ToolsOfTheTrade WellLaidPlans");
        add(PICKER, "cards.red", "Armaments BurningPact DualWield Exhume Headbutt TrueGrit Warcry");
        add(PICKER, "cards.blue", "Hologram Recycle Seek Equilibrium");
        add(PICKER, "cards.purple", "CutThroughFate JustLucky ThirdEye Meditate Foresight");
        add(PICKER, "powers", "RetainCardPower ToolsOfTheTradePower EquilibriumPower");
        add(PICKER, "powers.watcher", "ForesightPower");
        add(PICKER, "relics", "RunicPyramid GamblingChip");

        add(PLAIN, "relics", "SnakeRing CrackedCore PureWater NeowsLament Vajra OddlySmoothStone Anchor "
                + "Akabeko ArtOfWar BagOfMarbles BagOfPreparation Boot BronzeScales Calipers CaptainsWheel "
                + "CentennialPuzzle ChampionsBelt ClockworkSouvenir Damaru DataDisk DuVuDoll EmptyCage "
                + "FossilizedHelix FrozenCore Ginger Girya GoldPlatedCables GremlinHorn HappyFlower "
                + "HornCleat IceCream IncenseBurner InkBottle Inserter Kunai Lantern LetterOpener "
                + "MercuryHourglass MummifiedHand Nunchaku OddMushroom Orichalcum OrnamentalFan "
                + "PaperCrane PaperFrog PenNib Pocketwatch PreservedInsect RedMask RedSkull "
                + "RingOfTheSerpent RunicCapacitor RunicCube RunicDome SelfFormingClay Shuriken "
                + "SlaversCollar Sling SneckoSkull Sozu StoneCalendar Strawberry StrikeDummy Sundial "
                + "ThreadAndNeedle Torii TungstenRod Turnip TwistedFunnel VelvetChoker VioletLotus");
        add(PLAIN, "powers", "AccuracyPower AfterImagePower AngerPower AngryPower ArtifactPower BarricadePower "
                + "BeatOfDeathPower BerserkPower BiasPower BlurPower BufferPower ChokePower ConfusionPower "
                + "ConstrictedPower CorpseExplosionPower CurlUpPower DarkEmbracePower DemonFormPower "
                + "DexterityPower DoubleDamagePower DrawCardNextTurnPower DrawPower DrawReductionPower "
                + "ElectroPower EnergizedBluePower EnergizedPower EntanglePower EnvenomPower EvolvePower "
                + "FadingPower FeelNoPainPower FireBreathingPower FlameBarrierPower FlightPower FocusPower "
                + "FrailPower GainStrengthPower HexPower InfiniteBladesPower IntangiblePlayerPower "
                + "IntangiblePower InvinciblePower LockOnPower LoopPower LoseDexterityPower LoseStrengthPower "
                + "MalleablePower MetallicizePower MinionPower ModeShiftPower NextTurnBlockPower NoBlockPower "
                + "NoDrawPower NoxiousFumesPower PainfulStabsPower PanachePower PenNibPower PlatedArmorPower "
                + "PoisonPower RagePower ReactivePower RegenerateMonsterPower RitualPower SharpHidePower "
                + "ShiftingPower SlowPower SplitPower SporeCloudPower StaticDischargePower StormPower "
                + "StrengthPower SurroundedPower ThieveryPower ThornsPower TimeWarpPower VulnerablePower WeakPower");
        add(PLAIN, "powers.watcher", "BlockReturnPower DevaPower DevotionPower LikeWaterPower MantraPower "
                + "MarkPower MentalFortressPower RushdownPower StudyPower VigorPower WaveOfTheHandPower WrathNextTurnPower");
        add(PLAIN, "monsters.exordium", "AcidSlime_L AcidSlime_M AcidSlime_S Cultist FungiBeast GremlinFat "
                + "GremlinNob GremlinThief GremlinTsundere GremlinWarrior GremlinWizard Hexaghost JawWorm "
                + "Lagavulin LouseNormal LouseDefensive Sentry SlaverBlue SlaverRed SlimeBoss "
                + "SpikeSlime_L SpikeSlime_M SpikeSlime_S TheGuardian");
        add(PLAIN, "monsters.city", "BanditBear BanditLeader BanditPointy BookOfStabbing Byrd Centurion "
                + "Champ Chosen GremlinLeader Healer ShelledParasite SnakePlant Snecko SphericGuardian "
                + "Taskmaster TheCollector TorchHead");
        add(PLAIN, "monsters.beyond", "Exploder GiantHead Maw Nemesis OrbWalker Reptomancer Repulsor "
                + "SnakeDagger Spiker SpireGrowth Transient");
        add(PLAIN, "monsters.ending", "CorruptHeart SpireShield SpireSpear");
    }

    static boolean eligible(World root) { return healAllowance(root) == 0; }
    static int healAllowance(World root) { return inspect(root).healAllowance; }
    static boolean noSelection(World root) { return inspect(root).noSelection; }

    private static ContinuationBound inspect(World root) {
        if (root == null || World.anyInstalled()) return UNKNOWN;
        try {
            root.install();
            return installed();
        } finally {
            root.uninstall();
        }
    }

    /** Caller already owns an installed, isolated root. Never install from a live callback. */
    static ContinuationBound installed() { return installed(null,false); }

    // Only for last-edge ownership and picker exclusion. A manual potion
    // may still be used normally. Never take a damage bound from this check.
    static ContinuationBound selectionRules() { return installed(null,true); }
    static boolean pickerFreeEndTurn() { return selectionRules().noEndTurnSelection; }

    // Only the first failed category is needed for diagnostics. Never keep
    // references to a live or simulated game object across installations.
    static final class PlannerCheck {
        String stage="rules";
        String missing="";
        boolean chip;
        boolean optional;
        int afterVictory;
    }

    /** Only the planner may override the native potion gate. An optional
     * manual bottle needs either a full supported duel or a no-loss check.
     * Never use this weaker classification to consume an edge in the beam. */
    static ContinuationBound installedForPlanner(PlannerCheck check) {
        check.stage="rules";
        check.optional=false;
        check.afterVictory=0;
        return installed(check,false);
    }

    private static ContinuationBound installed(PlannerCheck check, boolean ownershipOnly) {
        boolean planning=check!=null;
        if (!World.anyInstalled()) return UNKNOWN;
        try {
            if (Loader.MODINFOS == null || Settings.isTrial || Settings.isDailyRun || Settings.isEndless)
                return UNKNOWN;
            for (ModInfo mod : Loader.MODINFOS)
                if (mod == null || !("basemod".equals(mod.ID) || "sts1-battle-solver".equals(mod.ID))) {
                    if(planning) check.missing="Mod "+(mod==null?"未知":mod.ID);
                    return UNKNOWN;
                }
            AbstractPlayer p = AbstractDungeon.player;
            if (p == null || p.currentHealth <= 0 || p.isDead || p.cardInUse != null ||
                    AbstractDungeon.actionManager == null || !(planning && check.chip) && !Driver.settleBlock().isEmpty())
                return UNKNOWN;
            if (planning) check.stage="belt";
            for (int i=0;i<p.potions.size();i++) {
                AbstractPotion pot=p.potions.get(i);
                if (pot==null || pot instanceof PotionSlot ||
                        pot.getClass()==com.megacrit.cardcrawl.potions.FirePotion.class) continue;
                if (ownershipOnly && PassiveInventory.noPicker(pot)) continue;
                if (!planning) return UNKNOWN;
                if (PassiveInventory.disabled(i,pot)) continue;
                if (!PassiveInventory.maySkip(i,pot) && BeltSnapshot.kind(pot)==null) {
                    check.missing="药水 "+pot.ID+"，槽位 "+(i+1);
                    return UNKNOWN;
                }
                check.optional=true;
            }
            // Solver compares only a verified line with the minimum required
            // number of potions. Fire Potion can neither heal nor add a picker.
            if (AbstractDungeon.getMonsters().monsters.isEmpty()) return UNKNOWN;

            if (planning) check.stage="player";
            ContinuationBound out = begin().include(p).include(p.stance);
            if (out.healAllowance<0) return UNKNOWN;
            if (planning) check.stage="relics";
            for (AbstractRelic r : p.relics) {
                ContinuationBound next=out.include(r);
                if ((planning || ownershipOnly) && next.healAllowance<0 && out.healAllowance>=0
                        && PassiveInventory.outsideCombat(r)) continue;
                if (next.healAllowance<0) {
                    if(planning) check.missing="遗物 "+r.relicId;
                    return UNKNOWN;
                }
                // The replay score uses HP on the last combat step. Only
                // vanilla Burning Blood is known to pay out after that step.
                // Keep its conservative ceiling for the native beam.
                if (planning && BLOOD.equals(r.getClass().getName()))
                    check.afterVictory=next.healAllowance-out.healAllowance;
                out=next;
            }
            if (planning) check.stage="powers";
            for (AbstractPower power : p.powers) out = out.include(power);
            for (AbstractOrb orb : p.orbs) out = out.include(orb);
            if (out.healAllowance<0) return UNKNOWN;
            if (planning) check.stage="enemies";
            for (AbstractMonster enemy : AbstractDungeon.getMonsters().monsters) {
                out = out.include(enemy);
                if(planning && out.healAllowance<0) { check.missing="敌人 "+enemy.id; return UNKNOWN; }
                for (AbstractPower power : enemy.powers) out = out.include(power);
            }
            if (out.healAllowance<0) return UNKNOWN;
            if (planning) check.stage="cards";
            for (CardGroup pile : new CardGroup[]{p.hand, p.drawPile, p.discardPile, p.exhaustPile}) {
                for (AbstractCard c : pile.group) {
                    if(planning && (c.getClass()==com.megacrit.cardcrawl.cards.colorless.Madness.class
                            || c.getClass()==com.megacrit.cardcrawl.cards.colorless.Purity.class
                            || c.getClass()==com.megacrit.cardcrawl.cards.colorless.Forethought.class)) {
                        out=out.withPicker();
                    } else out = out.include(c);
                    if(planning && out.healAllowance<0) { check.missing="卡牌 "+c.cardID; return UNKNOWN; }
                    // Passive self-retention is handled by DiscardAtEndOfTurnAction
                    // moving the card to limbo and RestoreRetainedCardsAction putting
                    // it back. It never asks for a card. Keep explicit retention and
                    // all sources of a retention picker behind the original guard.
                    if (out.noEndTurnSelection && (c.retain || c.selfRetain &&
                            c.getClass()!=com.megacrit.cardcrawl.cards.tempCards.Miracle.class &&
                            c.getClass()!=com.megacrit.cardcrawl.cards.tempCards.Insight.class))
                        out = out.withPicker();
                }
            }
            return out;
        } catch (RuntimeException | LinkageError ex) {
            return UNKNOWN;
        }
    }

    private ContinuationBound include(Object o) {
        return o == null ? UNKNOWN : includeClass(o.getClass().getName());
    }

    private ContinuationBound withPicker() {
        return noEndTurnSelection ? new ContinuationBound(healAllowance, false, false) : this;
    }

    static ContinuationBound begin() { return new ContinuationBound(0, true, true); }

    ContinuationBound includeClass(String name) {
        if (healAllowance < 0 || name == null) return UNKNOWN;
        if (BLOOD.equals(name))
            return healAllowance == 0 ? new ContinuationBound(6, noSelection, noEndTurnSelection) : UNKNOWN;
        if (PICKER.contains(name)) return withPicker();
        if (MANUAL_PICKER.contains(name))
            return noSelection ? new ContinuationBound(healAllowance, false, true) : this;
        return PLAIN.contains(name) ? this : UNKNOWN;
    }
}
