package sts1solver.search;

import com.evacipated.cardcrawl.modthespire.lib.SpireInstrumentPatch;
import com.evacipated.cardcrawl.modthespire.lib.SpirePatch;
import com.evacipated.cardcrawl.modthespire.lib.SpirePrefixPatch;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import com.megacrit.cardcrawl.cards.DamageInfo;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import javassist.CannotCompileException;
import javassist.expr.ExprEditor;
import javassist.expr.FieldAccess;
import javassist.expr.MethodCall;
import sts1solver.fast.vanilla.ItemRules;

/** Only collect events during a replayed decision, including its queued effects. */
public final class ReplayStats {
    private static final ThreadLocal<ReplayStats> active=new ThreadLocal<>();
    private final boolean tailSpent=DeathSaves.lizardTailSpent();
    private final int charges=omamori();
    private int damage, prevented, incoming, through, energySpent, fairyUsed, count, price;
    private String names="";

    private static int omamori() {
        AbstractRelic r=AbstractDungeon.player.getRelic("Omamori");
        return r==null?0:Math.max(0,r.counter);
    }
    static ReplayStats begin() {
        ReplayStats value=new ReplayStats();
        active.set(value);
        return value;
    }
    static void clear() { active.remove(); }
    private void consume(String name,int cost) {
        names+=(count++==0?"":"、")+name;
        price+=cost;
    }
    void finish(Solver.Step step) {
        clear();
        if(!tailSpent && DeathSaves.lizardTailSpent()) consume("蜥蜴尾巴",ItemRules.TAIL_PRICE);
        for(int i=omamori();i<charges;i++) consume("御守",ItemRules.OMAMORI_PRICE);
        step.passiveUsed=count;
        step.passivePrice=price;
        step.passiveNames=names;
        step.damageDealt=damage;
        step.damagePrevented=prevented;
        step.damageThrough=through;
        step.energySpent=energySpent;
        step.fairyUsed=fairyUsed;
    }
    public static void fairy(AbstractPotion potion) {
        ReplayStats s=active.get();
        if(s!=null && DeathSaves.FAIRY_POTION.equals(potion.ID)) {
            s.fairyUsed++;
            s.consume("瓶中精灵",PotionPolicy.expectedHp(potion.slot,potion.ID));
        }
    }
    public static void incoming(DamageInfo info) {
        ReplayStats s=active.get();
        if(s!=null) s.incoming=info.type==DamageInfo.DamageType.HP_LOSS?-1:Math.max(0,info.output);
    }
    public static void hit(boolean player,int amount,int hpLost) {
        ReplayStats s=active.get();
        if(s==null) return;
        if(!player) s.damage+=Math.max(0,amount);
        else if(s.incoming>=0) {
            s.prevented+=Math.max(0,s.incoming-Math.max(0,amount));
            s.through+=Math.max(0,hpLost);
        }
    }

    // Count payments before the game clamps energy to zero. Refills are separate.
    @SpirePatch(clz=EnergyPanel.class,method="useEnergy",paramtypez={int.class})
    public static class SpendEnergy {
        @SpirePrefixPatch public static void before(int amount) {
            ReplayStats s=active.get();
            if(s!=null) s.energySpent+=Math.max(0,Math.min(amount,EnergyPanel.totalCount));
        }
    }

    // Read each settled hit. End-of-step HP differences lose healing, overkill,
    // replacement monsters and revivals. Player damage is capped at remaining HP
    // by Math.min. Use its input for prevention and its result for HP lost.
    public static ExprEditor editor(final boolean player) {
        return new ExprEditor() {
            @Override public void edit(FieldAccess f) throws CannotCompileException {
                if(!player && f.isWriter() && f.getFieldName().equals("lastDamageTaken"))
                    f.replace("{ sts1solver.search.ReplayStats.hit(false,$1,0); $proceed($$); }");
            }
            @Override public void edit(MethodCall m) throws CannotCompileException {
                if(!player) return;
                if(m.getMethodName().equals("decrementBlock"))
                    m.replace("{ sts1solver.search.ReplayStats.incoming($1); $_=$proceed($$); }");
                else if(m.getClassName().equals("java.lang.Math") && m.getMethodName().equals("min")
                        && m.getSignature().equals("(II)I"))
                    m.replace("{ $_=$proceed($$); sts1solver.search.ReplayStats.hit(true,$1,$_); }");
                else if(m.getClassName().equals("com.megacrit.cardcrawl.potions.AbstractPotion") && m.getMethodName().equals("use"))
                    m.replace("{ sts1solver.search.ReplayStats.fairy($0); $proceed($$); }");
            }
        };
    }
    @SpirePatch(clz=AbstractPlayer.class,method="damage",paramtypez={DamageInfo.class})
    public static class PlayerHit {
        @SpireInstrumentPatch public static ExprEditor instrument() { return editor(true); }
    }
    @SpirePatch(clz=AbstractMonster.class,method="damage",paramtypez={DamageInfo.class})
    public static class MonsterHit {
        @SpireInstrumentPatch public static ExprEditor instrument() { return editor(false); }
    }
}
