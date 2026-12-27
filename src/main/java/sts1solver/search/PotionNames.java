package sts1solver.search;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Preserve each drink's localized name even after a slot is emptied or refilled. */
public final class PotionNames {
    private Map<String, Integer> counts;

    public void add(Action action) {
        if (!action.isPotion()) return;
        String name = action.label;
        if (name == null || name.isEmpty()) name = action.cardId;
        if (name == null || name.isEmpty()) name = "药水槽 " + (action.potionSlot + 1);
        addName(name);
    }

    public void addStep(Solver.Step step) {
        add(step.action);
        if(!step.passiveNames.isEmpty())
            for(String name:step.passiveNames.split("、")) addName(name);
    }

    private void addName(String name) {
        if (counts == null) counts = new LinkedHashMap<>();
        counts.merge(name, 1, Integer::sum);
    }

    public String text() {
        if (counts == null) return "";
        StringBuilder names = new StringBuilder();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (names.length() > 0) names.append("、");
            names.append(entry.getKey());
            if (entry.getValue() > 1) names.append(" ×").append(entry.getValue());
        }
        return names.toString();
    }

    public static String replay(List<Solver.Step> steps) {
        PotionNames names = new PotionNames();
        for (Solver.Step step : steps) names.addStep(step);
        return names.text();
    }
}
