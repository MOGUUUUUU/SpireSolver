package sts1solver.mirror;

import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Pool;
import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import com.megacrit.cardcrawl.cards.Soul;
import com.megacrit.cardcrawl.vfx.CardTrailEffect;
import java.lang.reflect.Field;
import java.util.Arrays;
import sts1solver.reflect.Reflect;

/**
 * The renderer normally returns trails to Soul's pool. A simulation
 * constructs and initializes the same effects but never renders them.
 * Isolate the pool's stack while a World is installed. Never borrow a
 * live effect, or harvest references out of a potentially shared list.
 */
final class TrailWindow {
    private static final int CAP=2048;
    private static final Field FREE=Reflect.find(Pool.class,"freeObjects");
    private static final Object[] reserve=new Object[CAP], stack=new Object[CAP];
    private static int count;
    private static Pool<?> pool;
    private static Array<Object> free;
    private static Object[] live;
    private static int size, peak;
    private static boolean unavailable;
    private TrailWindow() {}
    private static Thread owner;
    static boolean active() {
        return free!=null && owner==Thread.currentThread() && !Cloner.disableCloneOpt;
    }

    @SuppressWarnings("unchecked")
    static void begin() {
        if (unavailable || FREE==null || free!=null) return;
        try {
            if (Loader.MODINFOS==null) return;
            for (ModInfo mod:Loader.MODINFOS) if (mod==null ||
                    !("basemod".equals(mod.ID) || "sts1-battle-solver".equals(mod.ID))) return;
            Pool<?> p=Soul.trailEffectPool;
            if (!"com.megacrit.cardcrawl.cards.Soul$1".equals(p.getClass().getName())) return;
            Array<Object> a=(Array<Object>) FREE.get(p);
            if (a.getClass()!=Array.class || a.items.getClass()!=Object[].class || a.ordered) return;
            pool=p;
            live=a.items;
            size=a.size;
            peak=p.peak;
            owner=Thread.currentThread();
            free=a;
            a.items=stack;
            a.size=count;
        } catch (Throwable unsupported) {
            end();
            unavailable=true;
        }
    }

    // A capture or readBack can preserve an effect by reference. Retire
    // every checked-out identity before that reference could escape.
    static void snapshot() {
        if (free!=null) retire(free.size);
    }

    private static void retire(int remaining) {
        if (remaining<count) {
            Arrays.fill(reserve,remaining,count,null);
            count=remaining;
        }
    }

    static void end() {
        if (free==null) return;
        int remaining=free.size;
        free.items=live;
        free.size=size;
        pool.peak=peak;
        free=null;
        owner=null;
        pool=null;
        live=null;
        retire(remaining);
    }

    // Called only after every effect list was settled and cleared.
    // New instances use the same constructor as Soul$1.newObject().
    // No randomness or callbacks occur in this constructor or reset().
    // The real init(x,y), including getCardTrailColor(), runs on each use.
    static void cleared(int trails) {
        if (free==null) return;
        int wanted=Math.min(CAP,trails);
        while (count<wanted) {
            reserve[count]=new CardTrailEffect();
            count++;
        }
        if (free.size<count) {
            System.arraycopy(reserve,free.size,stack,free.size,count-free.size);
            free.size=count;
        }
    }
}
