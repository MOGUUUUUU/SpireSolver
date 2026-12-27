package sts1solver.probe;

import java.util.Arrays;
import java.util.TreeSet;
import sts1solver.scenario.Synthetic;
import sts1solver.search.Solver;

/** Both benchmark JARs get exactly these A20 fixtures. Never part of the mod. */
final class CatalogBattles {
    static final String[] NAMES = {
        "red-repeat", "red-armor", "red-acid", "red-spike", "green-debuff",
        "blue-recharge", "green-group", "red-random", "purple-scry", "red-phase",
        "red-shockwave", "green-footwork", "blue-glacier", "purple-bowling", "purple-empty"
    };
    private static final String MON = "com.megacrit.cardcrawl.monsters.exordium.";

    static void configure(String name,Synthetic.Spec s) {
        FieldBattles.configure(name.substring(0,name.indexOf('-'))+"-start",s);
        switch (name) {
            case "red-repeat":
                enemies(s,"JawWorm");
                cards(s,"Pummel","Sword Boomerang","Twin Strike","Inflame");
                break;
            case "red-armor":
                enemies(s,"GremlinNob");
                cards(s,"Uppercut","Body Slam","Impervious","Seeing Red");
                break;
            case "red-acid":
                enemies(s,"AcidSlime_M");
                cards(s,"Pommel Strike","Iron Wave","Thunderclap","Anger");
                break;
            case "red-spike":
                enemies(s,"SpikeSlime_M");
                cards(s,"Twin Strike","Shrug It Off","Iron Wave","Body Slam");
                break;
            case "green-debuff":
                enemies(s,"Cultist");
                cards(s,"Poisoned Stab","Leg Sweep","Catalyst","Flying Knee");
                break;
            case "blue-recharge":
                enemies(s,"SlaverBlue");
                cards(s,"Conserve Battery","Rip and Tear","Cold Snap","Ball Lightning");
                break;
            case "green-group":
                enemies(s,"Cultist","Cultist");
                cards(s,"Dagger Spray","Backstab","Die Die Die","Riddle With Holes");
                break;
            case "red-random":
                enemies(s,"LouseNormal","LouseDefensive","LouseNormal");
                cards(s,"Sword Boomerang","Thunderclap","Cleave","Twin Strike");
                break;
            case "purple-scry":
                enemies(s,"AcidSlime_S","SpikeSlime_S","GremlinThief");
                cards(s,"JustLucky","EmptyFist","Consecrate","EmptyBody");
                break;
            case "red-phase":
                enemies(s,"SlimeBoss");
                cards(s,"Sword Boomerang","Thunderclap","Cleave","Inflame","Iron Wave","Twin Strike");
                break;
            case "red-shockwave":
                enemies(s,"Sentry","Sentry","Sentry");
                cards(s,"Shockwave","Intimidate","Cleave","Twin Strike");
                break;
            case "green-footwork":
                enemies(s,"FungiBeast");
                cards(s,"Footwork","Poisoned Stab","Bane","Deadly Poison");
                break;
            case "blue-glacier":
                enemies(s,"GremlinNob");
                cards(s,"Glacier","Ball Lightning","Barrage","Cold Snap");
                break;
            case "purple-bowling":
                enemies(s,"Cultist","Cultist","Cultist");
                cards(s,"BowlingBash","EmptyFist","Consecrate","BowlingBash");
                break;
            case "purple-empty":
                enemies(s,"LouseNormal","LouseDefensive");
                cards(s,"EmptyMind","Vigilance","Eruption","BowlingBash");
                break;
            default: throw new IllegalArgumentException(name);
        }
    }

    private static void enemies(Synthetic.Spec s,String... monsters) {
        s.monsters=new String[monsters.length];
        for(int i=0;i<monsters.length;i++) s.monsters[i]=MON+monsters[i];
    }
    private static void cards(Synthetic.Spec s,String... cards) {
        int first=s.deck.length;
        s.deck=Arrays.copyOf(s.deck,first+cards.length);
        System.arraycopy(cards,0,s.deck,first,cards.length);
        s.upgradeIndices=new int[]{first,first+2};
    }
    static String played(Solver.Result result) {
        TreeSet<String> cards=new TreeSet<>();
        if(result!=null && result.plan!=null) for(Solver.Step step:result.plan)
            if("card".equals(step.action.kind) && step.action.cardId!=null)
                cards.add(step.action.cardId.replace(' ','_'));
        return cards.isEmpty()?"-":String.join(",",cards);
    }
}
