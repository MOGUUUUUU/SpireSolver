package sts1solver.probe;

import java.util.Arrays;
import java.util.TreeSet;
import sts1solver.scenario.Synthetic;
import sts1solver.search.Solver;

/** Independent fixtures, compiled only by bench.ps1 -CoreHoldout. */
final class CatalogBattles {
    static final String[] NAMES = {"red-spores","green-spores","blue-spores","purple-spores",
            "red-fat","green-fat","blue-fat","purple-fat","green-mixed","red-mixed"};
    private static final String MON = "com.megacrit.cardcrawl.monsters.exordium.";

    static void configure(String name, Synthetic.Spec s) {
        String color = name.substring(0,name.indexOf('-'));
        FieldBattles.configure(color+"-start",s);
        String[] extra;
        switch (color) {
            case "red": extra = new String[]{"Shrug It Off","Twin Strike","Iron Wave","Cleave"}; break;
            case "green": extra = new String[]{"Flying Knee","Blade Dance","Dagger Throw","Backflip"}; break;
            case "blue": extra = new String[]{"Cold Snap","Conserve Battery","Sweeping Beam","Leap"}; break;
            case "purple": extra = new String[]{"EmptyFist","Consecrate","WheelKick","JustLucky"}; break;
            default: throw new IllegalArgumentException(name);
        }
        int first = s.deck.length;
        s.deck = Arrays.copyOf(s.deck,first+extra.length);
        System.arraycopy(extra,0,s.deck,first,extra.length);
        s.upgradeIndices = new int[]{first,first+2};
        s.monsters = name.endsWith("-mixed") ? new String[]{MON+"FungiBeast",MON+"GremlinFat"}
                : new String[]{MON+(name.endsWith("-fat") ? "GremlinFat" : "FungiBeast")};
    }

    static String played(Solver.Result result) {
        TreeSet<String> cards = new TreeSet<>();
        if (result!=null && result.plan!=null) for (Solver.Step step : result.plan)
            if ("card".equals(step.action.kind) && step.action.cardId!=null)
                cards.add(step.action.cardId.replace(' ','_'));
        return cards.isEmpty() ? "-" : String.join(",",cards);
    }
}

