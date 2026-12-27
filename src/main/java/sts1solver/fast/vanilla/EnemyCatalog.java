package sts1solver.fast.vanilla;

/** Stable numeric identities for vanilla monsters. A game id is not
 * necessarily a class name, and a simple name is not an import guard. */
public final class EnemyCatalog {
    private EnemyCatalog() {}

    public static final int UNKNOWN=0, COUNT=66;
    public static final int ACID_SLIME_L=1;
    public static final int ACID_SLIME_M=2;
    public static final int ACID_SLIME_S=3;
    public static final int APOLOGY_SLIME=4;
    public static final int CULTIST=5;
    public static final int FUNGI_BEAST=6;
    public static final int GREMLIN_FAT=7;
    public static final int GREMLIN_NOB=8;
    public static final int GREMLIN_THIEF=9;
    public static final int GREMLIN_TSUNDERE=10;
    public static final int GREMLIN_WARRIOR=11;
    public static final int GREMLIN_WIZARD=12;
    public static final int HEXAGHOST=13;
    public static final int JAW_WORM=14;
    public static final int LAGAVULIN=15;
    public static final int LOOTER=16;
    public static final int LOUSE_DEFENSIVE=17;
    public static final int LOUSE_NORMAL=18;
    public static final int SENTRY=19;
    public static final int SLAVER_BLUE=20;
    public static final int SLAVER_RED=21;
    public static final int SLIME_BOSS=22;
    public static final int SPIKE_SLIME_L=23;
    public static final int SPIKE_SLIME_M=24;
    public static final int SPIKE_SLIME_S=25;
    public static final int THE_GUARDIAN=26;
    public static final int BANDIT_BEAR=27;
    public static final int BANDIT_LEADER=28;
    public static final int BANDIT_POINTY=29;
    public static final int BOOK_OF_STABBING=30;
    public static final int BRONZE_AUTOMATON=31;
    public static final int BRONZE_ORB=32;
    public static final int BYRD=33;
    public static final int CENTURION=34;
    public static final int CHAMP=35;
    public static final int CHOSEN=36;
    public static final int GREMLIN_LEADER=37;
    public static final int HEALER=38;
    public static final int MUGGER=39;
    public static final int SHELLED_PARASITE=40;
    public static final int SNAKE_PLANT=41;
    public static final int SNECKO=42;
    public static final int SPHERIC_GUARDIAN=43;
    public static final int TASKMASTER=44;
    public static final int THE_COLLECTOR=45;
    public static final int TORCH_HEAD=46;
    public static final int AWAKENED_ONE=47;
    public static final int DARKLING=48;
    public static final int DECA=49;
    public static final int DONU=50;
    public static final int EXPLODER=51;
    public static final int GIANT_HEAD=52;
    public static final int MAW=53;
    public static final int NEMESIS=54;
    public static final int ORB_WALKER=55;
    public static final int REPTOMANCER=56;
    public static final int REPULSOR=57;
    public static final int SNAKE_DAGGER=58;
    public static final int SPIKER=59;
    public static final int SPIRE_GROWTH=60;
    public static final int TIME_EATER=61;
    public static final int TRANSIENT=62;
    public static final int WRITHING_MASS=63;
    public static final int CORRUPT_HEART=64;
    public static final int SPIRE_SHIELD=65;
    public static final int SPIRE_SPEAR=66;

    private static final String PREFIX="com.megacrit.cardcrawl.monsters.";
    private static final String[] SIMPLE={null,
            "AcidSlime_L", "AcidSlime_M", "AcidSlime_S", "ApologySlime",
            "Cultist", "FungiBeast", "GremlinFat", "GremlinNob",
            "GremlinThief", "GremlinTsundere", "GremlinWarrior", "GremlinWizard",
            "Hexaghost", "JawWorm", "Lagavulin", "Looter",
            "LouseDefensive", "LouseNormal", "Sentry", "SlaverBlue",
            "SlaverRed", "SlimeBoss", "SpikeSlime_L", "SpikeSlime_M",
            "SpikeSlime_S", "TheGuardian", "BanditBear", "BanditLeader",
            "BanditPointy", "BookOfStabbing", "BronzeAutomaton", "BronzeOrb",
            "Byrd", "Centurion", "Champ", "Chosen",
            "GremlinLeader", "Healer", "Mugger", "ShelledParasite",
            "SnakePlant", "Snecko", "SphericGuardian", "Taskmaster",
            "TheCollector", "TorchHead", "AwakenedOne", "Darkling",
            "Deca", "Donu", "Exploder", "GiantHead",
            "Maw", "Nemesis", "OrbWalker", "Reptomancer",
            "Repulsor", "SnakeDagger", "Spiker", "SpireGrowth",
            "TimeEater", "Transient", "WrithingMass", "CorruptHeart",
            "SpireShield", "SpireSpear"
    };
    private static final String[] ID={null,
            "AcidSlime_L", "AcidSlime_M", "AcidSlime_S", "Apology Slime",
            "Cultist", "FungiBeast", "GremlinFat", "GremlinNob",
            "GremlinThief", "GremlinTsundere", "GremlinWarrior", "GremlinWizard",
            "Hexaghost", "JawWorm", "Lagavulin", "Looter",
            "FuzzyLouseDefensive", "FuzzyLouseNormal", "Sentry", "SlaverBlue",
            "SlaverRed", "SlimeBoss", "SpikeSlime_L", "SpikeSlime_M",
            "SpikeSlime_S", "TheGuardian", "BanditBear", "BanditLeader",
            "BanditChild", "BookOfStabbing", "BronzeAutomaton", "BronzeOrb",
            "Byrd", "Centurion", "Champ", "Chosen",
            "GremlinLeader", "Healer", "Mugger", "Shelled Parasite",
            "SnakePlant", "Snecko", "SphericGuardian", "SlaverBoss",
            "TheCollector", "TorchHead", "AwakenedOne", "Darkling",
            "Deca", "Donu", "Exploder", "GiantHead",
            "Maw", "Nemesis", "Orb Walker", "Reptomancer",
            "Repulsor", "Dagger", "Spiker", "Serpent",
            "TimeEater", "Transient", "WrithingMass", "CorruptHeart",
            "SpireShield", "SpireSpear"
    };
    private static final String[] BINARY=new String[COUNT+1];
    static {
        for(int i=1;i<=COUNT;i++) {
            String act=i<=THE_GUARDIAN?"exordium":i<=TORCH_HEAD?"city":i<=WRITHING_MASS?"beyond":"ending";
            BINARY[i]=PREFIX+act+"."+SIMPLE[i];
        }
    }
    public static String species(int kind) { return SIMPLE[kind]; }
    public static String id(int kind) { return ID[kind]; }
    public static String binary(int kind) { return BINARY[kind]; }

    /** Codes handled by the original takeTurn methods. Sparse tables
     * have gaps that jump straight to the default branch. Reject those
     * at import instead of substituting the nearest recognized intent. */
    public static boolean knownMove(int kind,int move) {
        switch(kind) {
            case SPIKE_SLIME_S: case BANDIT_POINTY: case TORCH_HEAD: case TRANSIENT:
                return move==1;
            case ACID_SLIME_S: case APOLOGY_SLIME: case FUNGI_BEAST: case BOOK_OF_STABBING:
            case SNAKE_PLANT: case EXPLODER: case ORB_WALKER: case REPULSOR: case SNAKE_DAGGER: case SPIKER:
                return move==1 || move==2;
            case GREMLIN_NOB: case JAW_WORM: case SLAVER_RED: case BANDIT_BEAR: case BANDIT_LEADER:
            case BRONZE_ORB: case CENTURION: case HEALER: case SNECKO: case GIANT_HEAD:
            case REPTOMANCER: case SPIRE_GROWTH: case SPIRE_SHIELD: case SPIRE_SPEAR:
                return move>=1 && move<=3;
            case ACID_SLIME_L: case LOOTER: case SLIME_BOSS: case MUGGER:
            case SHELLED_PARASITE: case SPHERIC_GUARDIAN: case CORRUPT_HEART:
                return move>=1 && move<=4;
            case BRONZE_AUTOMATON: case CHOSEN: case THE_COLLECTOR: case DARKLING:
                return move>=1 && move<=5;
            case HEXAGHOST: case BYRD: return move>=1 && move<=6;
            case THE_GUARDIAN: case CHAMP: return move>=1 && move<=7;
            case CULTIST: return move==1 || move==3;
            case GREMLIN_THIEF: case GREMLIN_WARRIOR: return move==1 || move==99;
            case GREMLIN_TSUNDERE: case GREMLIN_WIZARD: return move==1 || move==2 || move==99;
            case GREMLIN_FAT: return move==2 || move==99;
            case SLAVER_BLUE: case SPIKE_SLIME_M: return move==1 || move==4;
            case ACID_SLIME_M: return move==1 || move==2 || move==4;
            case SPIKE_SLIME_L: return move==1 || move==3 || move==4;
            case LAGAVULIN: return move==1 || move>=3 && move<=6;
            case LOUSE_DEFENSIVE: case LOUSE_NORMAL: case SENTRY: return move==3 || move==4;
            case GREMLIN_LEADER: case NEMESIS: return move>=2 && move<=4;
            case TASKMASTER: return move==2;
            case AWAKENED_ONE: return move>=1 && move<=3 || move==5 || move==6 || move==8;
            case MAW: case TIME_EATER: return move>=2 && move<=5;
            case DECA: case DONU: return move==0 || move==2;
            case WRITHING_MASS: return move>=0 && move<=4;
            default: return false;
        }
    }

    /** Only for an already validated numeric Unit. */
    public static int kindSimple(String species) {
        if(species==null) return UNKNOWN;
        switch(species) {
            case "AcidSlime_L": return ACID_SLIME_L;
            case "AcidSlime_M": return ACID_SLIME_M;
            case "AcidSlime_S": return ACID_SLIME_S;
            case "ApologySlime": return APOLOGY_SLIME;
            case "Cultist": return CULTIST;
            case "FungiBeast": return FUNGI_BEAST;
            case "GremlinFat": return GREMLIN_FAT;
            case "GremlinNob": return GREMLIN_NOB;
            case "GremlinThief": return GREMLIN_THIEF;
            case "GremlinTsundere": return GREMLIN_TSUNDERE;
            case "GremlinWarrior": return GREMLIN_WARRIOR;
            case "GremlinWizard": return GREMLIN_WIZARD;
            case "Hexaghost": return HEXAGHOST;
            case "JawWorm": return JAW_WORM;
            case "Lagavulin": return LAGAVULIN;
            case "Looter": return LOOTER;
            case "LouseDefensive": return LOUSE_DEFENSIVE;
            case "LouseNormal": return LOUSE_NORMAL;
            case "Sentry": return SENTRY;
            case "SlaverBlue": return SLAVER_BLUE;
            case "SlaverRed": return SLAVER_RED;
            case "SlimeBoss": return SLIME_BOSS;
            case "SpikeSlime_L": return SPIKE_SLIME_L;
            case "SpikeSlime_M": return SPIKE_SLIME_M;
            case "SpikeSlime_S": return SPIKE_SLIME_S;
            case "TheGuardian": return THE_GUARDIAN;
            case "BanditBear": return BANDIT_BEAR;
            case "BanditLeader": return BANDIT_LEADER;
            case "BanditPointy": return BANDIT_POINTY;
            case "BookOfStabbing": return BOOK_OF_STABBING;
            case "BronzeAutomaton": return BRONZE_AUTOMATON;
            case "BronzeOrb": return BRONZE_ORB;
            case "Byrd": return BYRD;
            case "Centurion": return CENTURION;
            case "Champ": return CHAMP;
            case "Chosen": return CHOSEN;
            case "GremlinLeader": return GREMLIN_LEADER;
            case "Healer": return HEALER;
            case "Mugger": return MUGGER;
            case "ShelledParasite": return SHELLED_PARASITE;
            case "SnakePlant": return SNAKE_PLANT;
            case "Snecko": return SNECKO;
            case "SphericGuardian": return SPHERIC_GUARDIAN;
            case "Taskmaster": return TASKMASTER;
            case "TheCollector": return THE_COLLECTOR;
            case "TorchHead": return TORCH_HEAD;
            case "AwakenedOne": return AWAKENED_ONE;
            case "Darkling": return DARKLING;
            case "Deca": return DECA;
            case "Donu": return DONU;
            case "Exploder": return EXPLODER;
            case "GiantHead": return GIANT_HEAD;
            case "Maw": return MAW;
            case "Nemesis": return NEMESIS;
            case "OrbWalker": return ORB_WALKER;
            case "Reptomancer": return REPTOMANCER;
            case "Repulsor": return REPULSOR;
            case "SnakeDagger": return SNAKE_DAGGER;
            case "Spiker": return SPIKER;
            case "SpireGrowth": return SPIRE_GROWTH;
            case "TimeEater": return TIME_EATER;
            case "Transient": return TRANSIENT;
            case "WrithingMass": return WRITHING_MASS;
            case "CorruptHeart": return CORRUPT_HEART;
            case "SpireShield": return SPIRE_SHIELD;
            case "SpireSpear": return SPIRE_SPEAR;
            default: return UNKNOWN;
        }
    }

    /** Exactly the original binary class name, including its act. */
    public static int kind(String binaryClassName) {
        if(binaryClassName==null || !binaryClassName.startsWith(PREFIX)) return UNKNOWN;
        int k=kindSimple(binaryClassName.substring(binaryClassName.lastIndexOf('.')+1));
        return k!=UNKNOWN && BINARY[k].equals(binaryClassName)?k:UNKNOWN;
    }
}
