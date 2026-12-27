package sts1solver.mirror;

import com.esotericsoftware.spine.Bone;
import com.esotericsoftware.spine.Skeleton;
import com.megacrit.cardcrawl.core.AbstractCreature;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import java.lang.reflect.Field;
import sts1solver.mirror.SkeletonFingerprint.CreatureImage;

/** Mutate an isolated branch, then check the sibling and the untouched original. */
public final class MirrorCheck {
    private static void require(boolean ok,String what) {
        if(!ok) throw new AssertionError("Creature guard: "+what);
    }

    private static CreatureImage snapshot(AbstractCreature c) {
        CreatureImage s=new CreatureImage(c);
        String expected="hp="+c.currentHealth+"/"+c.maxHealth+" b="+c.currentBlock
                +" dead="+(c.isDead?1:0)+(c.isDying?1:0)+" "+SkeletonFingerprint.spineSignature(c);
        require(expected.equals(s.toString()),expected+" vs "+s);
        return s;
    }

    public static void run() throws Exception {
        AbstractCreature original=AbstractDungeon.player;
        CreatureImage before=snapshot(original);
        Field field=AbstractCreature.class.getDeclaredField("skeleton");
        field.setAccessible(true);
        World root=World.captureLive();
        World first=root.fork(), next=root.fork();
        CreatureImage start;
        first.install();
        try {
            AbstractCreature c=AbstractDungeon.player;
            require(c!=original && c.tint.color!=original.tint.color,"shared creature or tint");
            start=snapshot(c);
            c.currentBlock++;
            require(!start.same(snapshot(c)),"block not detected");
            c.currentBlock--;
            float red=c.tint.color.r;
            c.tint.color.r=-0f;
            CreatureImage negative=snapshot(c);
            c.tint.color.r=0;
            require(!negative.same(snapshot(c)),"lost signed zero");
            c.tint.color.r=red;
            require(c.state!=null && c.state!=original.state,"animation state not isolated");
            float scale=c.state.getTimeScale();
            c.state.setTimeScale(scale+0.5f);
            require(!start.same(snapshot(c)),"speed not detected");
            c.state.setTimeScale(scale);
            Skeleton s=(Skeleton)field.get(c);
            require(s!=null && s!=field.get(original) && s.getBones().size>0,"skeleton not isolated");
            s.setFlipX(!s.getFlipX());
            require(!start.same(snapshot(c)),"flip not detected");
            s.setFlipX(!s.getFlipX());
            require(start.same(snapshot(c)),"unstable pose");
            Bone b=s.getBones().get(0);
            b.setRotation(b.getRotation()+7.0f);
            require(!start.same(snapshot(c)),"bone rotation not detected");
            c.currentHealth--;
            first.readBack();
        } finally { first.uninstall(); }
        for(World w:new World[]{next,root,first,next,first}) {
            w.install();
            try {
                require((w!=first)==start.same(snapshot(AbstractDungeon.player)),"sibling drift");
            } finally { w.uninstall(); }
            require(original==AbstractDungeon.player && before.same(snapshot(original)),"live drift");
        }
    }
}
