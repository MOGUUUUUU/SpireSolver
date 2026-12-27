package fixtures;

import basemod.interfaces.OnCardUseSubscriber;
import com.evacipated.cardcrawl.modthespire.lib.SpirePatch;
import com.evacipated.cardcrawl.modthespire.lib.SpirePatch2;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.map.MapRoomNode;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** Simulate local MTS jars, without requiring Workshop subscriptions. */
public final class ModFixtures {
    public static OnCardUseSubscriber listener() { return new Listener(); }
    public static URL overlay() throws Exception { return jar(MapOverlay.class); }
    public static URL[] unsafe() throws Exception {
        return new URL[]{jar(MapOverlay.class,CardPatch.class),jar(MapOverlay.class,Listener.class),
                jar(MapOverlay.class,Dynamic.class),jar(MapOverlay.class,Container.class,Container.Helper.class),
                jar(MapOverlay.class,InputOverride.class)};
    }

    public static URL jar(Class<?>... types) throws Exception {
        File file=File.createTempFile("mod-fixture-", ".jar");
        file.deleteOnExit();
        try(JarOutputStream out=new JarOutputStream(new FileOutputStream(file))) {
            for(Class<?> type:types) {
                String path=type.getName().replace('.','/')+".class";
                out.putNextEntry(new JarEntry(path));
                try(InputStream in=type.getResourceAsStream("/"+path)) {
                    byte[] buf=new byte[4096];
                    for(int n;(n=in.read(buf))!=-1;) out.write(buf,0,n);
                }
                out.closeEntry();
            }
        }
        return file.toURI().toURL();
    }
}

@SpirePatch(clz=MapRoomNode.class,method="render")
class MapOverlay {
    static { if(shouldFail()) throw new AssertionError("Scanner initialized a mod"); }
    private static boolean shouldFail() { return true; }
    public static void Postfix(MapRoomNode node) {
        if(com.megacrit.cardcrawl.helpers.input.InputHelper.justClickedRight) hovered=node;
    }
    private static MapRoomNode hovered;
}
class InputOverride {
    public static void clear() { com.megacrit.cardcrawl.helpers.input.InputHelper.justClickedRight=false; }
}
@SpirePatch2(cls="com.megacrit.cardcrawl.cards.AbstractCard",method="use")
class CardPatch {}
class Listener implements OnCardUseSubscriber {
    public void receiveCardUsed(AbstractCard card) {}
}
class Dynamic {
    public static Class<?> resolve(String name) throws Exception { return Class.forName(name); }
}
class Container {
    static class Helper {
        public static void change(AbstractCard c) { c.baseDamage++; }
    }
}
