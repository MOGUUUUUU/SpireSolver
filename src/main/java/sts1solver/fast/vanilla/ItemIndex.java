package sts1solver.fast.vanilla;

import java.util.HashMap;
import java.util.Map;

/**
 * Stock one-run IDs and concrete class names. A root is imported at a
 * decision, after equipment and opening hooks have already taken effect.
 * The objective stops at the last combat step, before victory rewards.
 */
public final class ItemIndex {
    private ItemIndex() {}

    public enum Scope { ACTIVE, OPENING, VICTORY, OUTSIDE }
    public enum Rarity { COMMON, UNCOMMON, RARE }

    // In RelicLibrary.initialize order. The two fallback circlets can
    // appear in a run but are not in the 178 registered relics.
    public enum Relic {
        ABACUS("TheAbacus", "Abacus", Scope.ACTIVE),
        AKABEKO("Akabeko", "Akabeko", Scope.OPENING),
        ANCHOR("Anchor", "Anchor", Scope.OPENING),
        ANCIENT_TEA_SET("Ancient Tea Set", "AncientTeaSet", Scope.OPENING),
        ART_OF_WAR("Art of War", "ArtOfWar", Scope.ACTIVE),
        ASTROLABE("Astrolabe", "Astrolabe", Scope.OUTSIDE),
        BAG_OF_MARBLES("Bag of Marbles", "BagOfMarbles", Scope.OPENING),
        BAG_OF_PREPARATION("Bag of Preparation", "BagOfPreparation", Scope.OPENING),
        BIRD_FACED_URN("Bird Faced Urn", "BirdFacedUrn", Scope.ACTIVE),
        BLACK_STAR("Black Star", "BlackStar", Scope.OUTSIDE),
        BLOOD_VIAL("Blood Vial", "BloodVial", Scope.OPENING),
        BLOODY_IDOL("Bloody Idol", "BloodyIdol", Scope.ACTIVE),
        BLUE_CANDLE("Blue Candle", "BlueCandle", Scope.ACTIVE),
        BOOT("Boot", "Boot", Scope.ACTIVE),
        BOTTLED_FLAME("Bottled Flame", "BottledFlame", Scope.OPENING),
        BOTTLED_LIGHTNING("Bottled Lightning", "BottledLightning", Scope.OPENING),
        BOTTLED_TORNADO("Bottled Tornado", "BottledTornado", Scope.OPENING),
        BRONZE_SCALES("Bronze Scales", "BronzeScales", Scope.OPENING),
        BUSTED_CROWN("Busted Crown", "BustedCrown", Scope.OPENING),
        CALIPERS("Calipers", "Calipers", Scope.ACTIVE),
        CALLING_BELL("Calling Bell", "CallingBell", Scope.OUTSIDE),
        CAPTAINS_WHEEL("CaptainsWheel", "CaptainsWheel", Scope.ACTIVE),
        CAULDRON("Cauldron", "Cauldron", Scope.OUTSIDE),
        CENTENNIAL_PUZZLE("Centennial Puzzle", "CentennialPuzzle", Scope.ACTIVE),
        CERAMIC_FISH("CeramicFish", "CeramicFish", Scope.ACTIVE),
        CHEMICAL_X("Chemical X", "ChemicalX", Scope.ACTIVE),
        CLOCKWORK_SOUVENIR("ClockworkSouvenir", "ClockworkSouvenir", Scope.OPENING),
        COFFEE_DRIPPER("Coffee Dripper", "CoffeeDripper", Scope.OPENING),
        COURIER("The Courier", "Courier", Scope.OUTSIDE),
        CULTIST_MASK("CultistMask", "CultistMask", Scope.OUTSIDE),
        CURSED_KEY("Cursed Key", "CursedKey", Scope.OPENING),
        DARKSTONE_PERIAPT("Darkstone Periapt", "DarkstonePeriapt", Scope.ACTIVE),
        DEAD_BRANCH("Dead Branch", "DeadBranch", Scope.ACTIVE),
        DOLLYS_MIRROR("DollysMirror", "DollysMirror", Scope.OUTSIDE),
        DREAM_CATCHER("Dream Catcher", "DreamCatcher", Scope.OUTSIDE),
        DU_VU_DOLL("Du-Vu Doll", "DuVuDoll", Scope.ACTIVE),
        ECTOPLASM("Ectoplasm", "Ectoplasm", Scope.ACTIVE),
        EMPTY_CAGE("Empty Cage", "EmptyCage", Scope.OUTSIDE),
        ENCHIRIDION("Enchiridion", "Enchiridion", Scope.OPENING),
        ETERNAL_FEATHER("Eternal Feather", "EternalFeather", Scope.OUTSIDE),
        FACE_OF_CLERIC("FaceOfCleric", "FaceOfCleric", Scope.VICTORY),
        FOSSILIZED_HELIX("FossilizedHelix", "FossilizedHelix", Scope.OPENING),
        FROZEN_EGG2("Frozen Egg 2", "FrozenEgg2", Scope.OUTSIDE),
        FROZEN_EYE("Frozen Eye", "FrozenEye", Scope.OUTSIDE),
        FUSION_HAMMER("Fusion Hammer", "FusionHammer", Scope.OPENING),
        GAMBLING_CHIP("Gambling Chip", "GamblingChip", Scope.ACTIVE),
        GINGER("Ginger", "Ginger", Scope.ACTIVE),
        GIRYA("Girya", "Girya", Scope.OPENING),
        GOLDEN_IDOL("Golden Idol", "GoldenIdol", Scope.OUTSIDE),
        GREMLIN_HORN("Gremlin Horn", "GremlinHorn", Scope.ACTIVE),
        GREMLIN_MASK("GremlinMask", "GremlinMask", Scope.OPENING),
        HAND_DRILL("HandDrill", "HandDrill", Scope.ACTIVE),
        HAPPY_FLOWER("Happy Flower", "HappyFlower", Scope.ACTIVE),
        HORN_CLEAT("HornCleat", "HornCleat", Scope.ACTIVE),
        ICE_CREAM("Ice Cream", "IceCream", Scope.ACTIVE),
        INCENSE_BURNER("Incense Burner", "IncenseBurner", Scope.ACTIVE),
        INK_BOTTLE("InkBottle", "InkBottle", Scope.ACTIVE),
        JUZU_BRACELET("Juzu Bracelet", "JuzuBracelet", Scope.OUTSIDE),
        KUNAI("Kunai", "Kunai", Scope.ACTIVE),
        LANTERN("Lantern", "Lantern", Scope.OPENING),
        LETTER_OPENER("Letter Opener", "LetterOpener", Scope.ACTIVE),
        LIZARD_TAIL("Lizard Tail", "LizardTail", Scope.ACTIVE),
        MANGO("Mango", "Mango", Scope.OUTSIDE),
        MARK_OF_THE_BLOOM("Mark of the Bloom", "MarkOfTheBloom", Scope.ACTIVE),
        MATRYOSHKA("Matryoshka", "Matryoshka", Scope.OUTSIDE),
        MAW_BANK("MawBank", "MawBank", Scope.OUTSIDE),
        MEAL_TICKET("MealTicket", "MealTicket", Scope.OUTSIDE),
        MEAT_ON_THE_BONE("Meat on the Bone", "MeatOnTheBone", Scope.VICTORY),
        MEDICAL_KIT("Medical Kit", "MedicalKit", Scope.ACTIVE),
        MEMBERSHIP_CARD("Membership Card", "MembershipCard", Scope.OUTSIDE),
        MERCURY_HOURGLASS("Mercury Hourglass", "MercuryHourglass", Scope.ACTIVE),
        MOLTEN_EGG2("Molten Egg 2", "MoltenEgg2", Scope.OUTSIDE),
        MUMMIFIED_HAND("Mummified Hand", "MummifiedHand", Scope.ACTIVE),
        MUTAGENIC_STRENGTH("MutagenicStrength", "MutagenicStrength", Scope.OPENING),
        NECRONOMICON("Necronomicon", "Necronomicon", Scope.ACTIVE),
        NEOWS_LAMENT("NeowsBlessing", "NeowsLament", Scope.OPENING),
        NILRYS_CODEX("Nilry's Codex", "NilrysCodex", Scope.ACTIVE),
        NLOTHS_GIFT("Nloth's Gift", "NlothsGift", Scope.OUTSIDE),
        NLOTHS_MASK("NlothsMask", "NlothsMask", Scope.OUTSIDE),
        NUNCHAKU("Nunchaku", "Nunchaku", Scope.ACTIVE),
        ODDLY_SMOOTH_STONE("Oddly Smooth Stone", "OddlySmoothStone", Scope.OPENING),
        ODD_MUSHROOM("Odd Mushroom", "OddMushroom", Scope.ACTIVE),
        OLD_COIN("Old Coin", "OldCoin", Scope.OUTSIDE),
        OMAMORI("Omamori", "Omamori", Scope.ACTIVE),
        ORANGE_PELLETS("OrangePellets", "OrangePellets", Scope.ACTIVE),
        ORICHALCUM("Orichalcum", "Orichalcum", Scope.ACTIVE),
        ORNAMENTAL_FAN("Ornamental Fan", "OrnamentalFan", Scope.ACTIVE),
        ORRERY("Orrery", "Orrery", Scope.OUTSIDE),
        PANDORAS_BOX("Pandora's Box", "PandorasBox", Scope.OUTSIDE),
        PANTOGRAPH("Pantograph", "Pantograph", Scope.OPENING),
        PEACE_PIPE("Peace Pipe", "PeacePipe", Scope.OUTSIDE),
        PEAR("Pear", "Pear", Scope.OUTSIDE),
        PEN_NIB("Pen Nib", "PenNib", Scope.ACTIVE),
        PHILOSOPHER_STONE("Philosopher's Stone", "PhilosopherStone", Scope.ACTIVE),
        POCKETWATCH("Pocketwatch", "Pocketwatch", Scope.ACTIVE),
        POTION_BELT("Potion Belt", "PotionBelt", Scope.OPENING),
        PRAYER_WHEEL("Prayer Wheel", "PrayerWheel", Scope.OUTSIDE),
        PRESERVED_INSECT("PreservedInsect", "PreservedInsect", Scope.OPENING),
        PRISMATIC_SHARD("PrismaticShard", "PrismaticShard", Scope.OPENING),
        QUESTION_CARD("Question Card", "QuestionCard", Scope.OUTSIDE),
        RED_MASK("Red Mask", "RedMask", Scope.OPENING),
        REGAL_PILLOW("Regal Pillow", "RegalPillow", Scope.OUTSIDE),
        RUNIC_DOME("Runic Dome", "RunicDome", Scope.OPENING),
        RUNIC_PYRAMID("Runic Pyramid", "RunicPyramid", Scope.ACTIVE),
        SACRED_BARK("SacredBark", "SacredBark", Scope.ACTIVE),
        SHOVEL("Shovel", "Shovel", Scope.OUTSIDE),
        SHURIKEN("Shuriken", "Shuriken", Scope.ACTIVE),
        SINGING_BOWL("Singing Bowl", "SingingBowl", Scope.OUTSIDE),
        SLAVERS_COLLAR("SlaversCollar", "SlaversCollar", Scope.OPENING),
        SLING("Sling", "Sling", Scope.OPENING),
        SMILING_MASK("Smiling Mask", "SmilingMask", Scope.OUTSIDE),
        SNECKO_EYE("Snecko Eye", "SneckoEye", Scope.OPENING),
        SOZU("Sozu", "Sozu", Scope.ACTIVE),
        SPIRIT_POOP("Spirit Poop", "SpiritPoop", Scope.OUTSIDE),
        SSSERPENT_HEAD("SsserpentHead", "SsserpentHead", Scope.OUTSIDE),
        STONE_CALENDAR("StoneCalendar", "StoneCalendar", Scope.ACTIVE),
        STRANGE_SPOON("Strange Spoon", "StrangeSpoon", Scope.ACTIVE),
        STRAWBERRY("Strawberry", "Strawberry", Scope.OUTSIDE),
        STRIKE_DUMMY("StrikeDummy", "StrikeDummy", Scope.ACTIVE),
        SUNDIAL("Sundial", "Sundial", Scope.ACTIVE),
        THREAD_AND_NEEDLE("Thread and Needle", "ThreadAndNeedle", Scope.OPENING),
        TINY_CHEST("Tiny Chest", "TinyChest", Scope.OUTSIDE),
        TINY_HOUSE("Tiny House", "TinyHouse", Scope.OUTSIDE),
        TOOLBOX("Toolbox", "Toolbox", Scope.OPENING),
        TORII("Torii", "Torii", Scope.ACTIVE),
        TOXIC_EGG2("Toxic Egg 2", "ToxicEgg2", Scope.OUTSIDE),
        TOY_ORNITHOPTER("Toy Ornithopter", "ToyOrnithopter", Scope.ACTIVE),
        TUNGSTEN_ROD("TungstenRod", "TungstenRod", Scope.ACTIVE),
        TURNIP("Turnip", "Turnip", Scope.ACTIVE),
        UNCEASING_TOP("Unceasing Top", "UnceasingTop", Scope.ACTIVE),
        VAJRA("Vajra", "Vajra", Scope.OPENING),
        VELVET_CHOKER("Velvet Choker", "VelvetChoker", Scope.ACTIVE),
        WAFFLE("Lee's Waffle", "Waffle", Scope.OUTSIDE),
        WAR_PAINT("War Paint", "WarPaint", Scope.OUTSIDE),
        WARPED_TONGS("WarpedTongs", "WarpedTongs", Scope.ACTIVE),
        WHETSTONE("Whetstone", "Whetstone", Scope.OUTSIDE),
        WHITE_BEAST("White Beast Statue", "WhiteBeast", Scope.OUTSIDE),
        WING_BOOTS("WingedGreaves", "WingBoots", Scope.OUTSIDE),
        HOVERING_KITE("HoveringKite", "HoveringKite", Scope.ACTIVE),
        NINJA_SCROLL("Ninja Scroll", "NinjaScroll", Scope.OPENING),
        PAPER_CRANE("Paper Crane", "PaperCrane", Scope.ACTIVE),
        RING_OF_THE_SERPENT("Ring of the Serpent", "RingOfTheSerpent", Scope.OPENING),
        SNAKE_RING("Ring of the Snake", "SnakeRing", Scope.OPENING),
        SNECKO_SKULL("Snake Skull", "SneckoSkull", Scope.ACTIVE),
        THE_SPECIMEN("The Specimen", "TheSpecimen", Scope.ACTIVE),
        TINGSHA("Tingsha", "Tingsha", Scope.ACTIVE),
        TOUGH_BANDAGES("Tough Bandages", "ToughBandages", Scope.ACTIVE),
        TWISTED_FUNNEL("TwistedFunnel", "TwistedFunnel", Scope.OPENING),
        WRIST_BLADE("WristBlade", "WristBlade", Scope.ACTIVE),
        BLACK_BLOOD("Black Blood", "BlackBlood", Scope.VICTORY),
        BRIMSTONE("Brimstone", "Brimstone", Scope.ACTIVE),
        BURNING_BLOOD("Burning Blood", "BurningBlood", Scope.VICTORY),
        CHAMPIONS_BELT("Champion Belt", "ChampionsBelt", Scope.ACTIVE),
        CHARONS_ASHES("Charon's Ashes", "CharonsAshes", Scope.ACTIVE),
        MAGIC_FLOWER("Magic Flower", "MagicFlower", Scope.ACTIVE),
        MARK_OF_PAIN("Mark of Pain", "MarkOfPain", Scope.OPENING),
        PAPER_FROG("Paper Frog", "PaperFrog", Scope.ACTIVE),
        RED_SKULL("Red Skull", "RedSkull", Scope.ACTIVE),
        RUNIC_CUBE("Runic Cube", "RunicCube", Scope.ACTIVE),
        SELF_FORMING_CLAY("Self Forming Clay", "SelfFormingClay", Scope.ACTIVE),
        CRACKED_CORE("Cracked Core", "CrackedCore", Scope.OPENING),
        DATA_DISK("DataDisk", "DataDisk", Scope.OPENING),
        EMOTION_CHIP("Emotion Chip", "EmotionChip", Scope.ACTIVE),
        FROZEN_CORE("FrozenCore", "FrozenCore", Scope.ACTIVE),
        GOLD_PLATED_CABLES("Cables", "GoldPlatedCables", Scope.ACTIVE),
        INSERTER("Inserter", "Inserter", Scope.ACTIVE),
        NUCLEAR_BATTERY("Nuclear Battery", "NuclearBattery", Scope.OPENING),
        RUNIC_CAPACITOR("Runic Capacitor", "RunicCapacitor", Scope.OPENING),
        SYMBIOTIC_VIRUS("Symbiotic Virus", "SymbioticVirus", Scope.OPENING),
        CLOAK_CLASP("CloakClasp", "CloakClasp", Scope.ACTIVE),
        DAMARU("Damaru", "Damaru", Scope.ACTIVE),
        GOLDEN_EYE("GoldenEye", "GoldenEye", Scope.ACTIVE),
        HOLY_WATER("HolyWater", "HolyWater", Scope.OPENING),
        MELANGE("Melange", "Melange", Scope.ACTIVE),
        PURE_WATER("PureWater", "PureWater", Scope.OPENING),
        VIOLET_LOTUS("VioletLotus", "VioletLotus", Scope.ACTIVE),
        TEARDROP_LOCKET("TeardropLocket", "TeardropLocket", Scope.OPENING),
        DUALITY("Yang", "Duality", Scope.ACTIVE),
        CIRCLET("Circlet", "Circlet", Scope.OUTSIDE),
        RED_CIRCLET("Red Circlet", "RedCirclet", Scope.OUTSIDE);

        public final String id, className;
        public final Scope scope;
        Relic(String id,String cls,Scope scope) {
            this.id=id;
            this.className="com.megacrit.cardcrawl.relics."+cls;
            this.scope=scope;
        }
        public boolean registered() { return this!=CIRCLET && this!=RED_CIRCLET; }
    }

    // PotionHelper.getPotions(all=true), with the four class triples
    // followed by thirty shared entries. Rarity rejection samples this
    // ordered list, not a partitioned or alphabetized pool.
    public enum Potion {
        BLOOD_POTION("BloodPotion", "BloodPotion", 20, Rarity.COMMON),
        ELIXIR("ElixirPotion", "Elixir", 0, Rarity.UNCOMMON),
        HEART_OF_IRON("HeartOfIron", "HeartOfIron", 6, Rarity.RARE),
        POISON_POTION("Poison Potion", "PoisonPotion", 6, Rarity.COMMON, true),
        CUNNING_POTION("CunningPotion", "CunningPotion", 3, Rarity.UNCOMMON),
        GHOST_IN_AJAR("GhostInAJar", "GhostInAJar", 1, Rarity.RARE),
        FOCUS_POTION("FocusPotion", "FocusPotion", 2, Rarity.COMMON),
        POTION_OF_CAPACITY("PotionOfCapacity", "PotionOfCapacity", 2, Rarity.UNCOMMON),
        ESSENCE_OF_DARKNESS("EssenceOfDarkness", "EssenceOfDarkness", 1, Rarity.RARE),
        BOTTLED_MIRACLE("BottledMiracle", "BottledMiracle", 2, Rarity.COMMON),
        STANCE_POTION("StancePotion", "StancePotion", 0, Rarity.UNCOMMON),
        AMBROSIA("Ambrosia", "Ambrosia", 2, Rarity.RARE),
        BLOCK_POTION("Block Potion", "BlockPotion", 12, Rarity.COMMON),
        DEXTERITY_POTION("Dexterity Potion", "DexterityPotion", 2, Rarity.COMMON),
        ENERGY_POTION("Energy Potion", "EnergyPotion", 2, Rarity.COMMON),
        EXPLOSIVE_POTION("Explosive Potion", "ExplosivePotion", 10, Rarity.COMMON),
        FIRE_POTION("Fire Potion", "FirePotion", 20, Rarity.COMMON, true),
        STRENGTH_POTION("Strength Potion", "StrengthPotion", 2, Rarity.COMMON),
        SWIFT_POTION("Swift Potion", "SwiftPotion", 3, Rarity.COMMON),
        WEAKEN_POTION("Weak Potion", "WeakenPotion", 3, Rarity.COMMON, true),
        FEAR_POTION("FearPotion", "FearPotion", 3, Rarity.COMMON, true),
        ATTACK_POTION("AttackPotion", "AttackPotion", 1, Rarity.COMMON),
        SKILL_POTION("SkillPotion", "SkillPotion", 1, Rarity.COMMON),
        POWER_POTION("PowerPotion", "PowerPotion", 1, Rarity.COMMON),
        COLORLESS_POTION("ColorlessPotion", "ColorlessPotion", 1, Rarity.COMMON),
        STEROID_POTION("SteroidPotion", "SteroidPotion", 5, Rarity.COMMON),
        SPEED_POTION("SpeedPotion", "SpeedPotion", 5, Rarity.COMMON),
        BLESSING_OF_THE_FORGE("BlessingOfTheForge", "BlessingOfTheForge", 0, Rarity.COMMON),
        REGEN_POTION("Regen Potion", "RegenPotion", 5, Rarity.UNCOMMON),
        ANCIENT_POTION("Ancient Potion", "AncientPotion", 1, Rarity.UNCOMMON),
        LIQUID_BRONZE("LiquidBronze", "LiquidBronze", 3, Rarity.UNCOMMON),
        GAMBLERS_BREW("GamblersBrew", "GamblersBrew", 0, Rarity.UNCOMMON),
        ESSENCE_OF_STEEL("EssenceOfSteel", "EssenceOfSteel", 4, Rarity.UNCOMMON),
        DUPLICATION_POTION("DuplicationPotion", "DuplicationPotion", 1, Rarity.UNCOMMON),
        DISTILLED_CHAOS_POTION("DistilledChaos", "DistilledChaosPotion", 3, Rarity.UNCOMMON),
        LIQUID_MEMORIES("LiquidMemories", "LiquidMemories", 1, Rarity.UNCOMMON),
        CULTIST_POTION("CultistPotion", "CultistPotion", 1, Rarity.RARE),
        FRUIT_JUICE("Fruit Juice", "FruitJuice", 5, Rarity.RARE),
        SNECKO_OIL("SneckoOil", "SneckoOil", 5, Rarity.RARE),
        FAIRY_POTION("FairyPotion", "FairyPotion", 30, Rarity.RARE),
        SMOKE_BOMB("SmokeBomb", "SmokeBomb", 0, Rarity.RARE),
        ENTROPIC_BREW("EntropicBrew", "EntropicBrew", -1, Rarity.RARE);

        public final String id,className;
        public final int base;
        public final Rarity rarity;
        public final boolean targeted;
        Potion(String id,String cls,int base,Rarity rarity) { this(id,cls,base,rarity,false); }
        Potion(String id,String cls,int base,Rarity rarity,boolean aimed) {
            this.id=id; this.className="com.megacrit.cardcrawl.potions."+cls;
            this.base=base; this.rarity=rarity; targeted=aimed;
        }
        public int potency(int slots,boolean bark) {
            return (this==ENTROPIC_BREW?slots:base)*(bark?2:1);
        }
    }

    private static final Map<String,Relic> RELICS=new HashMap<>(256);
    private static final Map<String,Potion> POTIONS=new HashMap<>(64);
    static {
        for(Relic item:Relic.values()) if(RELICS.put(item.id,item)!=null)
            throw new IllegalStateException("Duplicate relic "+item.id);
        for(Potion item:Potion.values()) if(POTIONS.put(item.id,item)!=null)
            throw new IllegalStateException("Duplicate potion "+item.id);
    }
    public static Relic relic(String id) { return RELICS.get(id); }
    public static Potion potion(String id) { return POTIONS.get(id); }
}
