package sts1solver.fast.vanilla;

/** Non-counter state kept by stock items, including the two static
 * trigger latches that must be copied from the installed mirror. */
public final class ItemFlags {
    private ItemFlags() {}
    public static final String TEA="item.tea.first", WAR="item.war.next", WAR_FIRST="item.war.first",
            PUZZLE="item.puzzle.used", CHIP="item.chip.used", LANTERN="item.lantern.first",
            NECRO="item.necro.ready", PELLETS="item.pellets", ORICHALCUM="item.orichalcum.trigger",
            WATCH="item.watch.first", TOP="item.top.enabled", TOP_DISABLED="item.top.disabled",
            KITE="item.kite.triggered", SKULL="item.skull.active", EMOTION="item.emotion.pulse",
            CAPACITOR="item.capacitor.first", WHEEL="item.wheel.used", CLEAT="item.cleat.used",
            CURSES="item.doll.curses";
    public static void set(State s,String key,boolean value) {
        set(s.vars,key,value);
    }
    public static void set(Numbers vars,String key,boolean value) {
        if(value) vars.put(key,1);
        else vars.remove(key);
    }
    static boolean get(State s,String key) { return s.vars.get(key)!=0; }
}
