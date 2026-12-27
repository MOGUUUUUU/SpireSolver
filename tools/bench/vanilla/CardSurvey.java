package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.tempCards.Expunger;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.CardCrawlGame;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.Frost;
import com.megacrit.cardcrawl.orbs.Lightning;
import com.megacrit.cardcrawl.powers.PoisonPower;
import com.megacrit.cardcrawl.powers.StrengthPower;
import com.megacrit.cardcrawl.powers.VulnerablePower;
import com.megacrit.cardcrawl.powers.WeakPower;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.io.File;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.*;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.CardIndex.*;

/** Exercise the actual session, locked verifier and an independent replay.
 * One fixture per ID. An ID's presence is not evidence that it was played.
 * The three Wish option cards exist only on a generated choice screen. */
public final class CardSurvey {
    private static final String[] HERO={"Ironclad","TheSilent","Defect","Watcher"};
    private static final int[] STRIKE={STRIKE_R,STRIKE_G,STRIKE_B,STRIKE_P};
    private static final int[] DEFEND={DEFEND_R,DEFEND_G,DEFEND_B,DEFEND_P};
    private static final long SEED=Long.getLong("cards.seed",73405L);
    private static final int MS=Integer.getInteger("vanilla.ms",400);
    private static final boolean PLUS=Boolean.getBoolean("cards.plus");
    private static final String FILTER=System.getProperty("vanilla.cases","");
    private static Method replay;
    private static int roots,verified,clicked,selected,failed,unsupported,mismatch,incomplete;
    private static int actions,windows,multi;

    private static boolean accept(int kind) {
        return FILTER.isEmpty() || FILTER.equals("all") || Arrays.asList(FILTER.split(",")).contains(""+kind) ||
                Arrays.asList(FILTER.split(",")).contains(id(kind));
    }

    private static int group(int k) {
        if (k<=WREATH_OF_FLAME) return (k-1)/75;
        if (k==SHIV) return 1;
        if (k==VOID_CARD) return 2;
        if (k>=BECOME_ALMIGHTY && k<=LIVE_FOREVER || k>=BETA && k<=THROUGH_VIOLENCE) return 3;
        return 0;
    }

    private static AbstractCard room(int k) {
        int g=group(k),strike=STRIKE[g],defend=DEFEND[g];
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=SEED;
        spec.playerClass="com.megacrit.cardcrawl.characters."+HERO[g];
        spec.relics=new String[0];
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
        spec.deck=new String[]{id(strike),id(defend),id(strike),id(defend),id(strike),
                id(defend),id(strike),id(defend),id(strike),id(defend)};
        AbstractPlayer p=ExecutionCheck.room(spec);
        CardCrawlGame.dungeon.initializeCardPools();
        PotionHelper.potions=new ArrayList<>();
        PotionHelper.initialize(p.chosenClass);
        p.hand.clear(); p.drawPile.clear(); p.discardPile.clear(); p.exhaustPile.clear();
        boolean option=k>=BECOME_ALMIGHTY && k<=LIVE_FOREVER;
        boolean trigger=k==DEUS_EX_MACHINA || k==VOID_CARD;
        int subject=option?WISH:k;
        AbstractCard first=CardProbe.add(trigger?p.drawPile:p.hand,subject,PLUS);
        if (first instanceof Expunger) ((Expunger)first).setX(3);
        int support=trigger?(g==3?EMPTY_MIND:SKIM):k==TACTICIAN || k==REFLEX?SURVIVOR:
                k==IMPATIENCE || k==SIGNATURE_MOVE?defend:strike;
        CardProbe.add(p.hand,support,false);
        int filler=k==CLASH?strike:defend;
        for (int i=0;i<3;i++) CardProbe.add(p.hand,filler,false);
        if (k==EXHUME) {
            CardProbe.add(p.exhaustPile,BLUDGEON,false);
            CardProbe.add(p.exhaustPile,STRIKE_R,false);
        }
        if (trigger) p.drawPile.clear();
        for (int type:new int[]{defend,strike,defend,strike,strike}) {
            if (k==GRAND_FINALE) CardProbe.add(p.discardPile,type,false);
            else CardProbe.add(p.drawPile,type,false);
        }
        if (trigger) p.drawPile.addToTop(first);
        if (k==HEADBUTT || k==HOLOGRAM || k==ALL_FOR_ONE || k==DEEP_BREATH) {
            CardProbe.add(p.discardPile,strike,true);
            CardProbe.add(p.discardPile,g==2?CLAW:defend,false);
        }
        EnergyPanel.totalCount=3;
        if (k==WISH || option) {
            // Wish can be played, and all three option IDs can be
            // presented. Never preselect an answer for the solver.
            p.hand.clear();
            p.hand.addToTop(first);
        }
        AbstractMonster enemy=AbstractDungeon.getMonsters().monsters.get(0);
        enemy.currentHealth=18;
        if (k==BANE || k==CATALYST) enemy.powers.add(new PoisonPower(enemy,p,3));
        if (k==DROPKICK) enemy.powers.add(new VulnerablePower(enemy,2,false));
        if (k==HEEL_HOOK) enemy.powers.add(new WeakPower(enemy,2,false));
        if (k==LIMIT_BREAK || k==HEAVY_BLADE) p.powers.add(new StrengthPower(p,3));
        if (k==BODY_SLAM || k==ENTRENCH) p.currentBlock=9;
        if (g==2) {
            p.orbs.set(0,new Lightning()); p.orbs.set(1,new Frost());
            AbstractDungeon.actionManager.orbsChanneledThisCombat.add(p.orbs.get(0));
            AbstractDungeon.actionManager.orbsChanneledThisCombat.add(p.orbs.get(1));
        }
        p.hand.applyPowers(); enemy.applyPowers();
        return first;
    }
    private static String key() { return Digest.stable(Digest.ofCurrent())+" "+RngStamp.of(); }

    private static void trial(PrintWriter table,int k) throws Exception {
        roots++;
        AbstractCard subject=room(k);
        String uuid=Legal.uuidOf(subject);
        boolean option=k>=BECOME_ALMIGHTY && k<=LIVE_FOREVER;
        State start=VanillaSnapshot.forSearch();
        String init=VanillaCompare.mismatch(start);
        if (init!=null) throw new AssertionError("capture "+init);
        String before=key();
        World root=World.captureLive();
        QuickSession job=new QuickSession(root,MS,false);
        while (!job.finished() && !job.paused()) job.advance(20L);
        Solver.Result result=job.result();
        if (!job.numericOnly() || job.nodes()!=0 || result==null || !before.equals(key()))
            throw new AssertionError("search changed live state");
        String status=job.numericStatus();
        boolean won=result.win && result.planVerified && !result.plan.isEmpty();
        boolean replayed=won && Boolean.TRUE.equals(replay.invoke(null,root,result));
        if (!before.equals(key()) || World.anyInstalled() || Driver.isInstalled())
            throw new AssertionError("replay changed live state");
        boolean played=false,choice=false,offered=false;
        int screens=0;
        StringBuilder route=new StringBuilder();
        for (Solver.Step step:result.plan) {
            Action a=step.action;
            if (!option && uuid.equals(a.cardUuid) && id(k).equals(a.cardId)) played=true;
            if (option && id(WISH).equals(a.cardId) && uuid.equals(a.cardUuid) &&
                    (a.screenOffered.contains(id(k)+"|c=") || a.screenOffered.contains(id(k)+"+|c="))) offered=true;
            if (option && Arrays.asList(a.choice.split(",")).contains(id(k))) choice=true;
            if (!a.screenKinds.isEmpty()) screens+=a.screenKinds.split("[|]").length;
            if (route.length()>0) route.append(' ');
            route.append(a.cardId.isEmpty()?a.kind:a.cardId);
            if (!a.choice.isEmpty()) route.append('[').append(a.choice).append(']');
        }
        if (replayed) {
            verified++;
            if (played) clicked++;
            if (choice) selected++;
            if (result.predictedTurns>1) multi++;
            actions+=result.plan.size();
            windows+=screens;
        }
        if ("unsupported".equals(status)) unsupported++;
        if ("mismatch".equals(status) || won!=replayed) mismatch++;
        if ("incomplete".equals(status)) incomplete++;
        if (!replayed || !"verified".equals(status) || option && !offered) {
            failed++;
            Log.info("CARD FAIL "+k+" "+id(k)+" "+status+" replay="+replayed+" "+job.diagnostic());
        }
        table.printf(Locale.ROOT,"%d\t%s\t%s\t%b\t%s\t%s\t%d\t%d\t%.3f\t%d\t%d\t%d\t%b\t%b\t%b\t%b\t%s\t%s\t%d\t%s%n",
                k,id(k),HERO[group(k)],subject.upgraded,status,job.searchPath(),job.nodes(),job.workNodes(),
                job.measuredMs(),result.predictedTurns,result.plan.size(),screens,replayed,played,offered,choice,
                route,job.diagnostic().replace('\t',' '),SEED,PLUS?"plus":"base");
        table.flush();
    }

    public static void run() throws Exception {
        replay=Class.forName("sts1solver.probe.BattleBench").getDeclaredMethod("check",World.class,Solver.Result.class);
        replay.setAccessible(true);
        try (PrintWriter out=new PrintWriter("survey-cards.tsv","UTF-8")) {
            out.println("kind\tid\thero\tupgraded\tstatus\tpath\tnative\twork\tms\tturns\tactions\twindows\tverified\tclicked\twishOffered\twishSelected\troute\tdiagnostic\tseed\tbatch");
            for (int k=1;k<=COUNT;k++) if (accept(k)) {
                try { trial(out,k); }
                catch (RuntimeException|AssertionError error) {
                    failed++;
                    Log.info("CARD FAIL "+k+" "+id(k)+" "+error);
                    if (Boolean.getBoolean("cards.trace")) error.printStackTrace();
                    if (World.anyInstalled() || Driver.isInstalled()) throw error;
                }
            }
        }
        Log.info("CARD SURVEY roots="+roots+" verified="+verified+" clicked="+clicked+
                " selected="+selected+" multi="+multi+" actions="+actions+" windows="+windows+
                " unsupported="+unsupported+" mismatch="+mismatch+" incomplete="+incomplete+" failures="+failed);
        if (roots==0 || failed>0) throw new AssertionError("CARD SURVEY failed "+failed+"/"+roots);
        if (!new File("completed").createNewFile()) throw new AssertionError("stale directory");
    }
}
