package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import java.io.File;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import sts1solver.util.Log;

/** Development census of the live registry. No game class is loaded by
 * the numeric search, including when it builds a generated card. */
final class CardCatalog {
    private static String hooks(AbstractCard card) {
        TreeSet<String> hooks=new TreeSet<>();
        for(Method m:card.getClass().getDeclaredMethods()) {
            String name=m.getName();
            if(!name.equals("use") && !name.equals("upgrade") && !name.equals("makeCopy"))
                hooks.add(name);
        }
        return String.join(",",hooks);
    }
    private static void write(PrintWriter out,AbstractCard c,int level) throws Exception {
        java.lang.reflect.Field multi=AbstractCard.class.getDeclaredField("isMultiDamage");
        multi.setAccessible(true);
        String flags=(c.exhaust?"E":"")+(c.isEthereal?"X":"")+(c.selfRetain?"R":"")+
                (c.isInnate?"I":"")+(multi.getBoolean(c)?"M":"")+(c.purgeOnUse?"P":"");
        out.println(c.cardID+"\t"+c.getClass().getName().substring("com.megacrit.cardcrawl.cards.".length())+
                "\t"+level+"\t"+c.color+"\t"+c.type+"\t"+c.rarity+"\t"+c.target+"\t"+
                c.cost+"\t"+c.baseDamage+"\t"+c.baseBlock+"\t"+c.baseMagicNumber+"\t"+c.misc+"\t"+
                flags+"\t"+c.tags+"\t"+hooks(c));
    }
    static void run() throws Exception {
        List<AbstractCard> all=new ArrayList<>(CardLibrary.cards.values());
        all.sort(Comparator.comparing(c->c.getClass().getName()));
        int upgraded=0;
        try(PrintWriter out=new PrintWriter("faces.tsv","UTF-8")) {
            out.println("id\tclass\tlevel\tcolor\ttype\trarity\ttarget\tcost\tdamage\tblock\tmagic\tmisc\tflags\ttags\thooks");
            for(AbstractCard original:all) {
                AbstractCard c=original.makeCopy();
                write(out,c,0);
                if(c.canUpgrade()) {
                    c.upgrade();
                    write(out,c,1);
                    upgraded++;
                }
            }
        }
        Log.info("CARDS registry="+all.size()+" upgrades="+upgraded);
        if(!new File("completed").createNewFile()) throw new AssertionError("stale directory");
    }
}
