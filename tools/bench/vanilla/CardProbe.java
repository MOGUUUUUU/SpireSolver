package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.cards.tempCards.Expunger;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.CardCrawlGame;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.Frost;
import com.megacrit.cardcrawl.orbs.Lightning;
import com.megacrit.cardcrawl.powers.PoisonPower;
import com.megacrit.cardcrawl.powers.DexterityPower;
import com.megacrit.cardcrawl.powers.ArtifactPower;
import com.megacrit.cardcrawl.powers.FrailPower;
import com.megacrit.cardcrawl.powers.StrengthPower;
import com.megacrit.cardcrawl.powers.VulnerablePower;
import com.megacrit.cardcrawl.powers.WeakPower;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.io.File;
import java.util.ArrayList;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.*;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

import static sts1solver.fast.vanilla.CardIndex.*;

/** Exhaustive ID sweep against one-step native mirror transitions. The
 * structural cases for unplayable cards use a real draw/discard/end-turn
 * action rather than pretending these cards can be played from the hand. */
public final class CardProbe {
    private static final String CASES=System.getProperty("vanilla.cases","");
    private static final String[] GROUPS={"red","green","blue","purple","colorless"};
    private static final String[] CLASSES={"Ironclad","TheSilent","Defect","Watcher","Ironclad"};
    private static final int[] ENDS={WILD_STRIKE,WRAITH_FORM,ZAP,WREATH_OF_FLAME,WRITHE};
    private static int tested,passed,checked,errors;
    private static String step;
    static World root;
    private static VanillaCompare.Physical physical;

    static void setup(int group) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=Long.getLong("cards.seed",73405L)+group*7577L;
        spec.playerClass="com.megacrit.cardcrawl.characters."+CLASSES[group];
        spec.relics=new String[0];
        spec.maxHealth=240;
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.JawWorm",
                "com.megacrit.cardcrawl.monsters.exordium.Cultist"};
        AbstractPlayer p=ExecutionCheck.room(spec);
        // Synthetic reuses the first dungeon shell across a batch. Refresh
        // its class pools when changing hero unless explicitly exercising
        // cross-color generation in a previously captured dungeon.
        if (!Boolean.getBoolean("cards.crossColor")) CardCrawlGame.dungeon.initializeCardPools();
        p.currentHealth=190;
        for (AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.currentHealth=m.maxHealth=400;
        EnergyPanel.totalCount=5;
        PotionHelper.potions=new ArrayList<>();
        PotionHelper.initialize(p.chosenClass);
        root=World.captureLive();
    }

    static AbstractCard add(CardGroup pile,int kind,boolean plus) {
        AbstractCard card=CardLibrary.getCopy(id(kind));
        if (plus) card.upgrade();
        pile.addToTop(card);
        return card;
    }

    private static void prepare(int kind,boolean plus) {
        AbstractPlayer p=AbstractDungeon.player;
        AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
        p.hand.clear();
        p.drawPile.clear();
        p.discardPile.clear();
        p.exhaustPile.clear();
        AbstractCard first=add(p.hand,kind,plus);
        if (first instanceof Expunger) ((Expunger)first).setX(3);
        if (first.cost==-1 && Boolean.getBoolean("cards.zeroX")) EnergyPanel.totalCount=0;
        if (first.cost==-1 && Boolean.getBoolean("cards.chemical"))
            p.relics.add(new com.megacrit.cardcrawl.relics.ChemicalX());
        if (!Boolean.getBoolean("cards.solo")) for (int i:new int[]{STRIKE_R,DEFEND_R,BASH,SHRUG_IT_OFF})
            add(p.hand,kind==CLASH && CardIndex.create(id(i),false).type!=Face.ATTACK?ANGER:
                    kind==SIGNATURE_MOVE || kind==IMPATIENCE?DEFEND_R:i,false);
        if (kind!=GRAND_FINALE) for (int i:new int[]{STRIKE_R,BASH,DEFEND_R,ANGER,DEFEND_G,
                QUICK_SLASH,STRIKE_G,DEFEND_B,STRIKE_P,SHRUG_IT_OFF}) add(p.drawPile,i,false);
        for (int i:new int[]{NEUTRALIZE,DEFEND_G,ANGER}) add(p.discardPile,i,false);
        if (kind==EXHUME) for (int i:new int[]{STRIKE_B,EXHUME,DEFEND_B}) add(p.exhaustPile,i,false);
        if (kind==BANE || kind==CATALYST) m.powers.add(new PoisonPower(m,p,3));
        if (kind==DROPKICK) m.powers.add(new VulnerablePower(m,2,false));
        if (kind==HEEL_HOOK) m.powers.add(new WeakPower(m,2,false));
        if (kind==LIMIT_BREAK || kind==HEAVY_BLADE) p.powers.add(new StrengthPower(p,3));
        if (kind==BODY_SLAM || kind==ENTRENCH) p.currentBlock=9;
        if (Boolean.getBoolean("cards.thin")) {
            p.drawPile.clear();
            for (int extra:new int[]{STRIKE_B,DEFEND_B}) add(p.discardPile,extra,false);
        }
        if (Boolean.getBoolean("cards.modifiers")) {
            if (!p.hasPower("Strength")) p.powers.add(new StrengthPower(p,2));
            p.powers.add(new DexterityPower(p,3));
            p.powers.add(new WeakPower(p,2,false));
            p.powers.add(new FrailPower(p,2,false));
            if (!m.hasPower("Vulnerable")) m.powers.add(new VulnerablePower(m,2,false));
        }
        if (Boolean.getBoolean("cards.artifact")) {
            m.powers.add(new ArtifactPower(m,1));
            p.powers.add(new ArtifactPower(p,1));
        }
        if (kind==HAND_OF_GREED || kind==JUDGEMENT || kind==LESSON_LEARNED || kind==FEED ||
                kind==RITUAL_DAGGER || kind==SUNDER) m.currentHealth=5;
        if (Boolean.getBoolean("cards.fatal"))
            for (AbstractMonster enemy:AbstractDungeon.getMonsters().monsters) enemy.currentHealth=1;
        if (kind>WRAITH_FORM && kind<=ZAP) {
            p.orbs.set(0,new Lightning()); p.orbs.set(1,new Frost());
            AbstractDungeon.actionManager.orbsChanneledThisCombat.add(p.orbs.get(0));
            AbstractDungeon.actionManager.orbsChanneledThisCombat.add(p.orbs.get(1));
        }
        if (kind==DEUS_EX_MACHINA || kind==VOID_CARD) {
            p.drawPile.addToTop(p.hand.group.remove(0));
            p.hand.group.add(0,CardLibrary.getCopy(id(SKIM)));
        } else if (kind==REFLEX || kind==TACTICIAN) {
            p.hand.group.add(0,CardLibrary.getCopy(id(SURVIVOR)));
        } else if (kind==LIVE_FOREVER || kind==BECOME_ALMIGHTY || kind==FAME_AND_FORTUNE) {
            p.hand.group.set(0,CardLibrary.getCopy(id(WISH)));
            if (plus) p.hand.group.get(0).upgrade();
        }
        p.hand.applyPowers();
        m.applyPowers();
    }

    private static void compare(World w,State state,Move move) {
        step=move.toString();
        VanillaCheck.run(state,move);
        w.trimPresentation();
        String error=VanillaCompare.mismatch(state,physical);
        if (error!=null) throw new AssertionError(error);
        checked++;
    }

    private static void probe(World w,int kind,boolean plus) {
        prepare(kind,plus);
        State state=VanillaCheck.capture();
        physical=new VanillaCompare.Physical();
        String initial=VanillaCompare.mismatch(state,physical);
        if (initial!=null) throw new AssertionError("import: "+initial);
        Face f=state.card(state.hand.a[0]);
        if (state.draw.n==0 && (f.kind==SECRET_TECHNIQUE || f.kind==SECRET_WEAPON)) {
            if (new Combat(state).canPlay(0,-1) || AbstractDungeon.player.hand.group.get(0).canUse(AbstractDungeon.player,null))
                throw new AssertionError("empty deck made secret card playable");
            compare(w,state,Move.END_TURN);
            return;
        }
        if (f.cost==-2) {
            if (new Combat(state).canPlay(0,-1)) throw new AssertionError("unplayable card");
            compare(w,state,Move.END_TURN);
            return;
        }
        int[] answers=kind>=BECOME_ALMIGHTY && kind<=LIVE_FOREVER?new int[]{kind-BECOME_ALMIGHTY}:new int[0];
        if (Boolean.getBoolean("cards.lastChoice")) {
            Combat alternate=new Combat(state.copy());
            alternate.step(Move.play(0,f.aimed()?0:-1));
            if (alternate.choices.count()>0) answers=new int[]{alternate.choices.limit(0)-1};
        }
        compare(w,state,Move.play(0,f.aimed()?0:-1,answers));
        if (!Boolean.getBoolean("cards.onlyPlay") && !state.ended) compare(w,state,Move.END_TURN);
    }

    private static void test(int kind,boolean plus) {
        tested++;
        World w=root.fork();
        step="setup";
        Driver.begin();
        try {
            w.install();
            try { probe(w,kind,plus); passed++; }
            catch (RuntimeException|AssertionError failure) {
                errors++;
                Log.info("CARD FAIL #"+kind+" "+id(kind)+(plus?"+":"")+" "+step+" "+failure);
                if (Boolean.getBoolean("cards.trace")) failure.printStackTrace();
            } finally { w.uninstall(); }
        } finally { Driver.end(); }
        if (World.anyInstalled() || Driver.isInstalled()) throw new AssertionError("world leaked");
    }

    private static boolean selected(int group,int kind) {
        if (CASES.isEmpty() || CASES.equals("all")) return true;
        for (String arg:CASES.split(",")) if (arg.equalsIgnoreCase(GROUPS[group]) || arg.equals(""+kind)
                || arg.equals(id(kind))) return true;
        return false;
    }

    public static void run() throws Exception {
        for (int group=0;group<GROUPS.length;group++) {
            root=null;
            for (int k=group==0?1:ENDS[group-1]+1;k<=ENDS[group];k++) if (selected(group,k)) {
                if (root==null) setup(group);
                test(k,false);
                if (CardIndex.canUpgrade(CardIndex.create(id(k),false)) || k==BURN) test(k,true);
            }
            if (root!=null) Log.info("CARD GROUP "+GROUPS[group]+" cumulative "+passed+"/"+tested+" steps="+checked);
        }
        Log.info("CARD SUMMARY roots="+tested+" passed="+passed+" checked="+checked+" errors="+errors);
        if (errors>0 || tested==0) throw new AssertionError("CARD FAIL "+errors+" of "+tested);
        if (!new File("completed").createNewFile()) throw new AssertionError("stale directory");
    }
}
