package sts1solver.modsupport;

import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import sts1solver.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;

/** Eligibility for vanilla combat rules, independent of render and frame optimizations. */
public final class CombatMods {
    private CombatMods() {}

    // MTS loads a fixed set of jars for the lifetime of the process. Cache the
    // inspection, never the enabled list or the result of a live hook check.
    private static final Map<String,String> inspections=new HashMap<>();

    // Workshop 3634195810. Its menu, save and reload patches go beyond the generic UI rules.
    // Accept only the reviewed binary, never trust a self-reported id or version alone.
    private static final String RESTART_SHA256 =
            "c94609b7b50a68f73b2181e22942c98975aa91dd60da9ede27839c2416107b31";

    static boolean reviewedRestart(File file) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(FileInputStream in=new FileInputStream(file)) {
            byte[] buf=new byte[8192];
            for(int n;(n=in.read(buf))!=-1;) digest.update(buf,0,n);
        }
        byte[] hash=digest.digest();
        for(int i=0;i<hash.length;i++) {
            if((hash[i]&255)!=Integer.parseInt(RESTART_SHA256.substring(i*2,i*2+2),16)) return false;
        }
        return true;
    }

    private static synchronized String inspect(ModInfo mod) {
        if(mod.jarURL==null || !"file".equals(mod.jarURL.getProtocol())) {
            Log.warnEvery("mod-jar-"+mod.ID,60000,"combat rules: "+mod.ID+" blocked: missing local jar");
            return "missing local jar";
        }
        String key=mod.ID+"|"+mod.jarURL.toExternalForm();
        String reason=inspections.get(key);
        if(reason==null) {
            try {
                File file=new File(mod.jarURL.toURI());
                if("quickRestart2".equals(mod.ID)) {
                    reason=reviewedRestart(file)?"":"unreviewed Quick Restart Modified build";
                } else {
                    reason=NonCombatJar.inspect(file);
                }
            } catch(Exception | LinkageError failure) {
                reason="cannot inspect jar: "+failure;
            }
            inspections.put(key,reason);
            Log.info("combat rules: "+mod.ID+(reason.isEmpty()?" accepted by inspection":" blocked: "+reason));
        }
        return reason;
    }

    /** Unknown sources and incomplete inspections must also fail in forced mode. */
    public static String engineBlocker() {
        ModInfo[] mods=Loader.MODINFOS;
        if(mods==null) return "无法确认 MOD 列表";
        java.util.Set<Class<?>> classes=new java.util.HashSet<>();
        for(ModInfo mod:mods) {
            if(mod==null || mod.ID==null || mod.ID.isEmpty()) return "未知 MOD";
            if(reviewed(mod) || inspect(mod).isEmpty()) continue;
            if(mod.jarURL==null || !"file".equals(mod.jarURL.getProtocol())) return mod.ID+" 缺少本地包";
            try {
                ContentJar jar=ContentJar.read(new File(mod.jarURL.toURI()));
                String reason=jar.blocker(classes);
                if(reason!=null) return mod.ID+" · "+reason;
            } catch(Exception | LinkageError e) {
                return mod.ID+" · "+e;
            }
        }
        String hook=engineHookBlocker();
        return hook!=null?hook:ContentJar.unaccounted(classes);
    }

    public static String engineHookBlocker() {
        ModInfo[] mods=Loader.MODINFOS;
        if(mods==null) return "未知 MOD";
        return mods.length==0?null:ModHooks.combatHookBlocker();
    }

    private static boolean reviewed(ModInfo mod) {
        return "basemod".equals(mod.ID) || "sts1-battle-solver".equals(mod.ID)
                || "AchievementEnabler".equals(mod.ID) || "HighlightPath2.0".equals(mod.ID);
    }

    /** First incompatible mod for the panel, or null when eligible. */
    public static String unsupportedMod() {
        ModInfo[] mods=Loader.MODINFOS;
        if(mods==null) return "未知";
        boolean automatic=false;
        for(ModInfo mod:mods) {
            if(mod==null || mod.ID==null || mod.ID.isEmpty()) return "未知";
            // These reviewed integrations use instrumentation or reflection.
            if(reviewed(mod)) continue;
            if(!inspect(mod).isEmpty()) return mod.ID;
            automatic=true;
        }
        if(!automatic) return null;
        String hook=ModHooks.combatHookBlocker();
        if(hook!=null) Log.warnEvery("combat-hook-"+hook,60000,"combat rules: blocked by "+hook);
        return hook;
    }
}
