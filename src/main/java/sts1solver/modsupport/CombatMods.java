package sts1solver.modsupport;

import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import sts1solver.util.Log;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/** Eligibility for vanilla combat rules, independent of render and frame optimizations. */
public final class CombatMods {
    private CombatMods() {}

    // MTS loads a fixed set of jars for the lifetime of the process. Cache the
    // inspection, never the enabled list or the result of a live hook check.
    private static final Map<String,String> inspections=new HashMap<>();

    private static synchronized String inspect(ModInfo mod) {
        if(mod.jarURL==null || !"file".equals(mod.jarURL.getProtocol())) {
            Log.warnEvery("mod-jar-"+mod.ID,60000,"combat rules: "+mod.ID+" blocked: missing local jar");
            return "missing local jar";
        }
        String key=mod.jarURL.toExternalForm();
        String reason=inspections.get(key);
        if(reason==null) {
            try {
                reason=NonCombatJar.inspect(new File(mod.jarURL.toURI()));
            } catch(Exception | LinkageError failure) {
                reason="cannot inspect jar: "+failure;
            }
            inspections.put(key,reason);
            Log.info("combat rules: "+mod.ID+(reason.isEmpty()?" accepted by inspection":" blocked: "+reason));
        }
        return reason;
    }

    /** First incompatible mod for the panel, or null when eligible. */
    public static String unsupportedMod() {
        ModInfo[] mods=Loader.MODINFOS;
        if(mods==null) return "未知";
        boolean automatic=false;
        for(ModInfo mod:mods) {
            if(mod==null || mod.ID==null || mod.ID.isEmpty()) return "未知";
            // These reviewed integrations use instrumentation or reflection.
            if("basemod".equals(mod.ID) || "sts1-battle-solver".equals(mod.ID)
                    || "AchievementEnabler".equals(mod.ID) || "HighlightPath2.0".equals(mod.ID)) continue;
            if(!inspect(mod).isEmpty()) return mod.ID;
            automatic=true;
        }
        if(!automatic) return null;
        String hook=ModHooks.combatHookBlocker();
        if(hook!=null) Log.warnEvery("combat-hook-"+hook,60000,"combat rules: blocked by "+hook);
        return hook;
    }
}
