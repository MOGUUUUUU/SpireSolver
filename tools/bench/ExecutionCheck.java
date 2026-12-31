package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.DrawMaster;
import com.megacrit.cardcrawl.helpers.Prefs;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.FirePotion;
import com.megacrit.cardcrawl.potions.PoisonPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.rooms.AbstractRoom;
import com.megacrit.cardcrawl.vfx.AbstractGameEffect;
import com.megacrit.cardcrawl.vfx.cardManip.ExhaustCardEffect;
import com.megacrit.cardcrawl.vfx.combat.BattleStartEffect;
import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import sts1solver.fast.PhasePlanner.Proposal;
import sts1solver.Gameplay;
import sts1solver.SolverMod;
import sts1solver.drive.Driver;
import sts1solver.mirror.Digest;
import sts1solver.mirror.PlayerPrefs;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.Statics;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.ui.AutoPace;
import sts1solver.util.Log;
import sts1solver.util.SilentInstance;

/**
 * Isolated BenchBoot checks, never packaged in the mod. The reference steps come
 * from a sandbox replay. Submission, stop, manual takeover and verification run
 * on the synthetic room itself, with the real action manager and no installed fork.
 */
public final class ExecutionCheck {
    static final boolean LEGACY=Boolean.getBoolean("sts1bench.legacy");

    static void numericResult(QuickSession job,String status) {
        if(LEGACY) return;
        try {
            require(Boolean.TRUE.equals(QuickSession.class.getMethod("numericOnly").invoke(job)) &&
                    status.equals(QuickSession.class.getMethod("numericStatus").invoke(job)) &&
                    job.nodes()==0 && !"beam".equals(job.searchPath()),
                    "Numeric search contract failed: "+job.planningSummary()+" "+job.tacticalCounters());
        } catch(ReflectiveOperationException e) {
            throw new AssertionError("Missing numeric solver API",e);
        }
    }

    static void noRoute(QuickSession job,String status) {
        numericResult(job,status);
        Solver.Result r=job.result();
        require(!LEGACY && (job.finished() || job.paused()) && !job.planning() &&
                r!=null && !r.win && !r.lineFinished && !r.planVerified && r.plan.isEmpty() &&
                job.previewPath()==null && job.verifiedWinner()==null,"Refused position exposed actions");
        if(!"incomplete".equals(status))
            require(job.finished() && !job.paused() && !job.resume(1000L) && status.equals(job.searchPath()),
                    "Rejected search was resumable: "+job.planningSummary());
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message + " | " + Gameplay.planStateForTest());
    }

    private static AbstractPlayer room() {
        return room("Survivor", "Strike_G", "Defend_G", "Neutralize", "Backflip");
    }

    private static AbstractPlayer room(String... deck) {
        Synthetic.Spec spec = new Synthetic.Spec();
        spec.seed = 73405L;
        spec.playerClass = "com.megacrit.cardcrawl.characters.TheSilent";
        spec.relics = new String[0];
        spec.deck = deck;
        return room(spec);
    }

    static AbstractPlayer room(Synthetic.Spec spec) {
        return room(spec,5);
    }

    static AbstractPlayer room(Synthetic.Spec spec,int expectedHand) {
        require(!World.anyInstalled() && !Driver.isInstalled(), "Leaked sandbox");
        Gameplay.reset();
        // As in BattleBench, there is no renderer to clear the previous room.
        AbstractDungeon.effectList = new ArrayList<>();
        AbstractDungeon.effectsQueue = new ArrayList<>();
        AbstractDungeon.topLevelEffects = new ArrayList<>();
        AbstractDungeon.topLevelEffectsQueue = new ArrayList<>();
        AbstractDungeon.relicsToRemoveOnStart = new ArrayList<>();
        if (DrawMaster.drawList != null) DrawMaster.drawList.clear();
        AbstractPlayer p = Synthetic.build(spec, new Synthetic.SyntheticStep());
        if (p.hand.isEmpty()) {
            Driver.begin();
            try {
                for (int i = 0; i < 60 && p.hand.isEmpty(); i++) {
                    AbstractDungeon.getCurrRoom().update();
                    Driver.drain(4000, 800);
                }
            } finally { Driver.end(); }
        }
        for (int i = 0; i < 400; i++) {
            Gameplay.tick();
            if (Gameplay.inCombatForTest() && Gameplay.engineSettledForTest()) break;
            AbstractDungeon.actionManager.update();
        }
        require((expectedHand==-1?p.hand.size()>=1 && p.hand.size()<=10:p.hand.size()==expectedHand)
                && Gameplay.inCombatForTest() && Gameplay.engineSettledForTest(),
                "Room must be ready, expected "+expectedHand+" cards, got "+p.hand.size());
        return p;
    }

    private static AbstractMonster enemy() {
        return AbstractDungeon.getMonsters().monsters.get(0);
    }

    private static Action offered(String id, int slot) {
        for (Action a : Legal.actions()) {
            if (id.equals(a.cardId) && (slot < 0 ? a.isCard() : a.isPotion() && a.potionSlot == slot)) return a;
        }
        throw new AssertionError("Missing legal action " + id + " slot=" + slot);
    }

    private static void plan(Action... actions) {
        List<Solver.Step> steps = Solver.replay(World.captureLive(), Arrays.asList(actions));
        require(Solver.lastReplayFailedAt() < 0 && steps.size() == actions.length,
                "Unreplayable fixture " + Solver.lastReplayFailure());
        require(!World.anyInstalled() && !Driver.isInstalled(), "Replay leaked into live test");
        // Supply a fixed path to isolate executor behaviour from route ranking.
        Solver.Result r = Solver.resultForTest(Collections.<Action>emptyList(), new int[0], new int[0]);
        r.plan.addAll(steps);
        Gameplay.installPlanForTest(r, 0);
    }

    static void settle() {
        for (int i = 0; i < 600 && Gameplay.pendingForTest(); i++) {
            // DrawCardAction waits for the previous discard's Soul to finish.
            // In the game AbstractRoom advances this once per action frame.
            AbstractDungeon.getCurrRoom().souls.update();
            AbstractDungeon.actionManager.update();
            Gameplay.tick();
        }
        require(!Gameplay.pendingForTest() && !Gameplay.awaitingSettlement(),
                "Settlement lock remained: " + Driver.settleBlock() + " " + AbstractDungeon.actionManager.currentAction);
    }

    private static void discard(String name, boolean stopQueued, boolean stopOpen) throws Exception {
        AbstractPlayer p = room();
        int hp = enemy().currentHealth;
        Action survivor = offered("Survivor", -1).withChoice("Defend_G");
        if (stopQueued || stopOpen) plan(survivor, offered("Strike_G", -1));
        else plan(survivor);
        require(Gameplay.executeStep() && Gameplay.pendingForTest()
                && !Driver.isAwaitingSelection(), "Survivor was not queued");
        if (stopQueued) Gameplay.stopExecution();
        for (int i = 0; i < 400 && !Driver.isAwaitingSelection(); i++) AbstractDungeon.actionManager.update();
        require(Driver.isAwaitingSelection() && p.hand.size() == 4, "No native Survivor discard prompt");
        Gameplay.tick();
        if (stopOpen) Gameplay.stopExecution();
        if (stopOpen || stopQueued) {
            require(Gameplay.awaitingSettlement() && !Gameplay.executing()
                    && Gameplay.pendingChoiceForTest().isEmpty(), "Stop left an answer armed");
            Gameplay.startQuickSolve();
            Gameplay.executeBattle();
            require(!Gameplay.executing() && !Gameplay.searching() && Gameplay.pendingForTest(),
                    "Search or playback displaced the in-flight step");
        }
        // Give the normal click delay ample time to expire, including the
        // stopped path. A test that checks only the first frame can pass by accident.
        Thread.sleep(AutoPace.selectMinOpenMs() + 40L);
        Gameplay.tick();
        if (stopOpen || stopQueued) {
            require(Driver.isAwaitingSelection() && p.hand.size() == 4 && Gameplay.awaitingSettlement(),
                    "The stopped executor answered the native prompt");
            String manual = stopOpen ? "Neutralize" : "Defend_G";
            require(Driver.resolveSelectionLive(manual), "Manual discard rejected: " + manual);
        }
        require(!Driver.isAwaitingSelection(), "Native prompt was not answered");
        settle();
        require(Gameplay.stepForTest() == 1 && Gameplay.verifiedSteps() == (stopOpen ? 0 : 1)
                && Gameplay.lastDriftStepForTest() == (stopOpen ? 1 : 0), "Wrong settlement verdict");
        for (int i = 0; i < 6; i++) {
            Gameplay.tick();
            AbstractDungeon.actionManager.update();
        }
        require(!Gameplay.executing() && !Gameplay.pendingForTest() && enemy().currentHealth == hp
                && p.hand.size() == 3 && p.currentBlock == 8, "Unexpected action after discard");
        Log.info("EXECUTION PASS " + name);
    }

    private static void discountedAttack(int discarded, boolean drift) {
        AbstractPlayer p = room("Eviscerate", "Deadly Poison", "Wound", "Wound", "Wound");
        enemy().maxHealth = enemy().currentHealth = 60;
        GameActionManager.totalDiscardedThisTurn = discarded;
        AbstractCard card = p.hand.findCardById("Eviscerate");
        card.setCostForTurn(3 - discarded);
        plan(offered("Eviscerate", -1), offered("Deadly Poison", -1));
        require(Gameplay.executeStep(), "Discounted Eviscerate was not queued");
        // Let the queue drain while the discard animation is still in flight.
        for (int i = 0; i < 400 && !p.discardPile.contains(card); i++)
            AbstractDungeon.actionManager.update();
        for (int i = 0; i < 8; i++) {
            AbstractDungeon.actionManager.update();
            Gameplay.tick();
        }
        require(p.discardPile.contains(card) && card.costForTurn == 3 - discarded
                && com.megacrit.cardcrawl.cards.SoulGroup.isActive(), "Missing discounted transfer");
        require(Gameplay.pendingForTest() && Gameplay.stepForTest() == 0 && Gameplay.lastDriftStepForTest() == 0,
                "Judged Eviscerate before the discard animation finished");
        if (drift) enemy().currentHealth--;
        settle();
        require(card.costForTurn == card.cost && Gameplay.verifiedSteps() == (drift ? 0 : 2)
                && Gameplay.lastDriftStepForTest() == (drift ? 1 : 0), "Wrong post-transfer verdict");
        require(enemy().hasPower("Poison") != drift, "Wrong follow-up after Eviscerate");
        Log.info("Eviscerate transfer checked discarded=" + discarded + " drift=" + drift);
    }

    private static void exhaustReturn(boolean recover) {
        String next = recover ? "Exhume" : "Strike_G";
        AbstractPlayer p = room("Impervious", next, "Wound", "Wound", "Wound");
        AbstractCard card = p.hand.findCardById("Impervious");
        card.setCostForTurn(0);
        plan(offered("Impervious", -1), offered(next, -1));
        require(Gameplay.executeStep(), "Discounted Impervious was not queued");
        boolean observed = false;
        for (int i = 0; i < 400 && Gameplay.executing(); i++) {
            AbstractDungeon.getCurrRoom().souls.update();
            AbstractDungeon.actionManager.update();
            for (AbstractGameEffect fx : AbstractDungeon.effectList) {
                if (recover && fx instanceof ExhaustCardEffect && !fx.isDone) fx.update();
            }
            if (p.exhaustPile.contains(card) && card.costForTurn == 0) observed = true;
            Gameplay.tick();
        }
        require(observed && Gameplay.verifiedSteps() == 2 && Gameplay.lastDriftStepForTest() == 0,
                "Discounted exhaust interfered with " + next);
        if (recover) {
            require(p.hand.contains(card) && card.costForTurn == card.cost,
                    "Exhume retrieved a card before its turn cost reset");
        } else {
            require(p.exhaustPile.contains(card) && card.costForTurn == 0,
                    "An unrelated attack must not need the exhaust animation to finish");
        }
        Log.info("Discounted exhaust followed by " + next + " verified");
    }

    private static void drawPileTransfer() {
        AbstractPlayer p = room();
        AbstractCard card = p.hand.findCardById("Strike_G");
        card.setCostForTurn(0);
        p.hand.moveToDeck(card, false);
        require(p.drawPile.contains(card) && !Gameplay.engineSettledForTest(), "Early draw pile verdict");
        for (int i = 0; i < 400 && !Gameplay.engineSettledForTest(); i++)
            AbstractDungeon.getCurrRoom().souls.update();
        require(card.costForTurn == card.cost && Gameplay.engineSettledForTest(), "Draw pile transfer stalled");
        card.setCostForTurn(0);
        require(Gameplay.engineSettledForTest(), "Resting discount mistaken for a pending transfer");
        Log.info("Draw pile transfer verified");
    }

    private static void openingIntent() {
        room();
        AbstractMonster m = enemy();
        AbstractMonster.Intent rolled = m.intent;
        m.intent = AbstractMonster.Intent.DEBUG;
        BattleStartEffect effect = new BattleStartEffect(false);
        AbstractDungeon.topLevelEffects.add(effect);
        require(!Gameplay.engineSettledForTest(), "Search could capture an uncommitted intent");
        Gameplay.startQuickSolve();
        require(Gameplay.solveQueuedForTest(), "Manual search ran before the intent reveal");
        for (int i = 0; i < 300 && m.intent == AbstractMonster.Intent.DEBUG; i++) effect.update();
        require(m.intent == rolled && !effect.isDone && Gameplay.engineSettledForTest(),
                "Opening did not become ready when the game revealed its intent");
        Log.info("Opening intent verified");
    }

    private static void equip(int slot, AbstractPotion potion) {
        AbstractDungeon.player.potions.set(slot, potion);
        potion.setAsObtained(slot);
    }

    private static void refusePotion(boolean replace) {
        AbstractPlayer p = room();
        FirePotion fire = new FirePotion();
        equip(0, fire);
        Action drink = offered(fire.ID, 0);
        plan(drink);
        if (replace) equip(0, new PoisonPotion());
        else Limits.setPotionDirective(0, fire.ID + ":DISABLED");
        AbstractPotion held = p.potions.get(0);
        int hp = enemy().currentHealth;
        require(!Gameplay.executeStep() && !Gameplay.executing() && !Gameplay.pendingForTest(),
                "Invalid potion was submitted");
        List<Solver.Step> replay = Solver.replay(World.captureLive(), Collections.singletonList(drink));
        require(replay.isEmpty() && Solver.lastReplayFailedAt() == 0, "Replay accepted the stale potion");
        require(p.potions.get(0) == held && hp == enemy().currentHealth && Gameplay.engineSettledForTest(),
                "Refused potion changed the room");
        Log.info("EXECUTION PASS " + (replace ? "potion-replaced" : "potion-disabled"));
    }

    private static void duplicatePotion() {
        AbstractPlayer p = room();
        equip(0, new FirePotion());
        equip(1, new FirePotion());
        String id = p.potions.get(0).ID;
        Limits.setPotionDirective(0, id + ":SMART");
        Limits.setPotionDirective(1, id + ":FORCE");
        Action a = offered(id, 0), b = offered(id, 1);
        Set<String> forced = PotionPolicy.mustUse();
        require(forced.size() == 1 && !PotionPolicy.satisfied(forced, Collections.singletonList(a))
                && PotionPolicy.satisfied(forced, Collections.singletonList(b)), "Wrong duplicate satisfied slot 2");
        Limits.setPotionDirective(0, id + ":FORCE");
        forced = PotionPolicy.mustUse();
        require(forced.size() == 2 && !PotionPolicy.satisfied(forced, Arrays.asList(a, a))
                && PotionPolicy.satisfied(forced, Arrays.asList(a, b)), "Duplicate force collapsed");
        int hp = 41;
        enemy().maxHealth = enemy().currentHealth = hp;
        plan(a, b);
        String route=PlanClipboard.routeText(Gameplay.route(),1);
        require(Gameplay.canCopyPlan() && Gameplay.route().size()==1 && Gameplay.route().get(0).size()==2
                && !a.targetName.isEmpty() && !b.targetName.isEmpty()
                && route.contains("药水槽 1 · "+a.label+" → "+a.targetName)
                && route.contains("▶ 药水槽 2 · "+b.label+" → "+b.targetName)
                && route.substring(0,route.indexOf('\n')).contains("用药 "+a.label+" ×2")
                && !route.substring(route.indexOf('\n')).contains("×2"),"Copied potion summary, slots or targets lost");
        require(Gameplay.executeStep(), "First drink refused");
        Gameplay.stopExecution();
        settle();
        require(p.potions.get(0) instanceof PotionSlot && p.potions.get(1) instanceof FirePotion
                && enemy().currentHealth == hp - 20 && Gameplay.verifiedSteps() == 1
                && PotionPolicy.mustUse().size() == 1 && !Gameplay.executing(),
                "Stopping after first potion did not preserve slot 2");
        plan(b);
        require(Gameplay.executeStep(), "Second drink refused");
        settle();
        require(p.potions.get(1) instanceof PotionSlot && enemy().currentHealth == hp - 40
                && Gameplay.verifiedSteps() == 2 && PotionPolicy.mustUse().isEmpty(),
                "Second slot not actually consumed");
        Log.info("EXECUTION PASS potion-duplicate");
    }

    private static Solver.Result solve() {
        Gameplay.setBudgetCapForTest(1500L);
        Gameplay.startQuickSolve();
        for (int i = 0; i < 500 && Gameplay.searching(); i++) Gameplay.tick();
        Solver.Result solved = Gameplay.currentPlan();
        require(solved != null && solved.win && solved.planVerified && !solved.forcedUnsatisfied
                && solved.plan.size() == 2 && Gameplay.canExecute(), "Expected executable two-step win");
        return solved;
    }

    static void playFirstStep() throws InterruptedException {
        Gameplay.executeBattle();
        require(Gameplay.executing(), "Battle did not start");
        Thread.sleep(AutoPace.delayMs() + 40L);
        Gameplay.tick();
        require(Gameplay.pendingForTest(), "First step did not reach the native action manager");
    }

    // Both protocols require a discard and a drawn Strike before the
    // incoming lethal. Only the hybrid solver can trigger Reflex.
    private static void guardedDiscard() throws Exception {
        String card=LEGACY?"Survivor":"Dagger Throw",choice=LEGACY?"Reflex":"Wound";
        AbstractPlayer p = room(card, choice, "Wound", "Wound", "Wound");
        p.currentHealth = 1;
        enemy().currentHealth = LEGACY?6:15;
        require(enemy().getIntentDmg() > 8, "Expected a lethal opening attack");
        if(LEGACY) p.drawPile.addToTop(CardLibrary.getCopy("Defend_G"));
        p.drawPile.addToTop(CardLibrary.getCopy("Strike_G"));
        Solver.Result solved = solve();
        Action first = solved.plan.get(0).action;
        require(card.equals(first.cardId) && first.choice.contains(choice)
                && "Strike_G".equals(solved.plan.get(1).action.cardId), "Wrong discard proposal");
        playFirstStep();
        Gameplay.stopExecution();
        for (int i = 0; i < 400 && !Driver.isAwaitingSelection(); i++) {
            AbstractDungeon.actionManager.update();
            Gameplay.tick();
        }
        require(Driver.isAwaitingSelection() && Gameplay.awaitingSettlement(), "Expected a manual discard");
        Thread.sleep(AutoPace.selectMinOpenMs() + 40L);
        Gameplay.tick();
        require(Driver.isAwaitingSelection() && Driver.resolveSelectionLive(choice),
                "Player could not take over the solver's discard");
        settle();
        Thread.sleep(AutoPace.delayMs() + 40L);
        Gameplay.tick();
        require(!Gameplay.executing() && !Gameplay.pendingForTest() && Gameplay.verifiedSteps() == 1
                        && Gameplay.canExecute() && enemy().currentHealth == 6 && p.drawPile.isEmpty(),
                "The manual discard failed verification or allowed another play");
        Log.info("EXECUTION PASS guarded-discard");
    }

    // Deliberately do not drive the room between ticks. Only immediate
    // execution may advance the native manager on its own.
    private static void immediatePlayback() throws Exception {
        int saved = AutoPace.delayMs();
        boolean fade = AbstractDungeon.isFadingIn;
        try {
            com.megacrit.cardcrawl.helpers.controller.CInputActionSet.load();
            AbstractPlayer p = room("Dagger Throw", "Wound", "Wound", "Wound", "Wound");
            p.currentHealth = 1;
            enemy().currentHealth = 15;
            p.drawPile.addToTop(CardLibrary.getCopy("Strike_G"));
            Solver.Result win = solve();
            AutoPace.write(0);
            Gameplay.executeBattle();
            for (int i=0;i<4;i++) Gameplay.tick();
            require(Gameplay.pendingForTest() && enemy().currentHealth == 15
                    && !AbstractDungeon.actionManager.cardQueue.isEmpty(),"0 ms advanced the engine");
            AutoPace.write(AutoPace.class.getField("IMMEDIATE").getInt(null));
            AutoPace.invalidate();
            require(AutoPace.delayMs()==0 && AutoPace.label().contains("立即"),"Immediate profile not saved");
            int frames=0;
            // A synthetic dungeon has no renderer to complete its opening fade.
            AbstractDungeon.isFadingIn=true;
            Gameplay.tick();
            require(!AbstractDungeon.actionManager.cardQueue.isEmpty(),"Advanced through a fade");
            AbstractDungeon.isFadingIn=false;
            AbstractDungeon.screen=AbstractDungeon.CurrentScreen.SETTINGS;
            AbstractDungeon.isScreenUp=true;
            Gameplay.tick();
            require(Gameplay.pausedByMenu() && !AbstractDungeon.actionManager.cardQueue.isEmpty(),
                    "Advanced through the pause menu");
            AbstractDungeon.screen=AbstractDungeon.CurrentScreen.NONE;
            AbstractDungeon.isScreenUp=false;
            while (frames<30 && Gameplay.executing()) {
                Gameplay.tick();
                frames++;
            }
            AbstractRoom room=AbstractDungeon.getCurrRoom();
            float remaining=(Float)sts1solver.reflect.Reflect.get(AbstractRoom.class,"endBattleTimer",room);
            require(enemy().currentHealth==0 && p.currentHealth==win.endHp() && p.drawPile.isEmpty()
                    && Gameplay.verifiedSteps()==2 && !Gameplay.executing() && !AbstractDungeon.isScreenUp
                    && room.isBattleOver && remaining>=0 && remaining<=com.badlogic.gdx.Gdx.graphics.getDeltaTime()
                    && !World.anyInstalled() && !Driver.isInstalled(),"Immediate discard and strike failed");
            Log.info("IMMEDIATE discard and strike frames="+frames);

            p = room("Wound","Wound","Wound","Wound","Wound");
            AbstractDungeon.isFadingIn=false;
            for(int i=0;i<5;i++) p.drawPile.addToTop(CardLibrary.getCopy("Strike_G"));
            enemy().currentHealth=6;
            int turn=GameActionManager.turn, hp=p.currentHealth;
            win=solve();
            require(win.plan.get(0).action.isEndTurn(),"Expected a forced end turn");
            Gameplay.executeTurn();
            for(int i=0;i<50 && Gameplay.executing();i++) Gameplay.tick();
            require(!Gameplay.executing() && Gameplay.verifiedSteps()==1 && Gameplay.canExecute()
                    && GameActionManager.turn==turn+1 && p.currentHealth<hp && enemy().currentHealth==6,
                    "Turn boundary was missed");
            Gameplay.executeBattle();
            Gameplay.stopExecution();
            Gameplay.tick();
            require(enemy().currentHealth==6 && Gameplay.canExecute(),"Stopped playback continued");
            Gameplay.executeBattle();
            for(int i=0;i<30 && enemy().currentHealth>0;i++) Gameplay.tick();
            require(enemy().currentHealth==0 && p.currentHealth==win.endHp(),"Immediate resume failed");
            Log.info("IMMEDIATE turn, stop and resume passed");
        } finally {
            AbstractDungeon.isFadingIn=fade;
            AutoPace.write(saved);
        }
    }

    // With no playable cards and two forced Fire Potions the only one-turn
    // victory needs both slots.
    private static void guardedBattle() throws Exception {
        AbstractPlayer p = room("Wound", "Wound", "Wound", "Wound", "Wound");
        enemy().currentHealth = 35;
        for (int slot = 0; slot < 2; slot++) {
            equip(slot, new FirePotion());
            Limits.setPotionDirective(slot, p.potions.get(slot).ID + ":FORCE");
        }
        Solver.Result solved = solve();
        Action first = solved.plan.get(0).action, second = solved.plan.get(1).action;
        require(first.isPotion() && second.isPotion() && first.potionSlot != second.potionSlot
                && PotionPolicy.satisfied(PotionPolicy.mustUse(), Arrays.asList(first, second)),
                "Solver did not satisfy both forced slots");
        playFirstStep();
        require(Gameplay.pendingForTest() && p.potions.get(first.potionSlot) instanceof PotionSlot,
                "First potion did not reach native action manager");
        Gameplay.stopExecution();
        settle();
        Thread.sleep(AutoPace.delayMs() + 40L);
        Gameplay.tick();
        require(!Gameplay.executing() && !Gameplay.pendingForTest() && Gameplay.stepForTest() == 1
                && Gameplay.verifiedSteps() == 1 && enemy().currentHealth == 15
                && p.potions.get(second.potionSlot) instanceof FirePotion && Gameplay.canExecute(),
                "Stop failed to preserve a verified continuation");
        // An explicit restart is allowed, but a replacement between arming
        // the execution and its next frame must invalidate the old route.
        Gameplay.executeBattle();
        require(Gameplay.executing(), "Explicit continuation refused");
        equip(second.potionSlot, new PoisonPotion());
        Thread.sleep(AutoPace.delayMs() + 40L);
        Gameplay.tick();
        require(!Gameplay.executing() && !Gameplay.pendingForTest() && !Gameplay.canExecute()
                && p.potions.get(second.potionSlot) instanceof PoisonPotion && enemy().currentHealth == 15,
                "Replacement consumed after explicit continuation");
        Log.info("EXECUTION PASS guarded-battle");
    }

    /** Retain references as well as values. Two identical clones can have the same digest. */
    private static final class WorldBaseline {
        final AbstractPlayer player = AbstractDungeon.player;
        final Object node = AbstractDungeon.currMapNode, manager = AbstractDungeon.actionManager;
        final Object actions = AbstractDungeon.actionManager.actions, cards = AbstractDungeon.actionManager.cardQueue;
        final Object ai = AbstractDungeon.aiRng, shuffle = AbstractDungeon.shuffleRng, card = AbstractDungeon.cardRandomRng;
        final String digest = Digest.ofCurrent(), rng = RngStamp.of();
        final int leaks = PlayerPrefs.redirectLeaks();
        final Prefs character = player.getPrefs();
        final String characterPath = character.filepath;
        final Object characterData = character.data;
        final Field saveField;
        final Prefs save;
        final String savePath;
        final Object saveData;

        WorldBaseline() throws IllegalAccessException {
            require(ai != null && shuffle != null && card != null && !digest.contains(" | unreadable:"),
                    "Incomplete rollback fixture");
            // Synthetic characters stay redirected for the session. Also exercise a real
            // install-scoped redirect, using a Prefs from this private headless home.
            for (Statics.Spec s : Statics.specs()) {
                if (s.kind != Statics.Kind.PREF) continue;
                Prefs p = (Prefs) s.field.get(null);
                if (p == null || p == character || p.filepath == null) continue;
                saveField = s.field;
                save = p;
                savePath = p.filepath;
                saveData = p.data;
                return;
            }
            throw new AssertionError("Missing headless unlock preferences");
        }

        void restored(World world) throws IllegalAccessException {
            require(!world.isInstalled() && !World.anyInstalled() && !Driver.isInstalled(), "Leaked world");
            require(AbstractDungeon.player == player && AbstractDungeon.currMapNode == node,
                    "Player or room was replaced");
            require(AbstractDungeon.actionManager == manager && AbstractDungeon.actionManager.actions == actions
                    && AbstractDungeon.actionManager.cardQueue == cards, "Action queues were replaced");
            require(AbstractDungeon.aiRng == ai && AbstractDungeon.shuffleRng == shuffle
                    && AbstractDungeon.cardRandomRng == card && rng.equals(RngStamp.of()), "RNG changed");
            require(player.getPrefs() == character && character.data == characterData
                    && Objects.equals(character.filepath, characterPath) && saveField.get(null) == save
                    && save.data == saveData && savePath.equals(save.filepath)
                    && PlayerPrefs.installScopeCountForTest() == 0 && PlayerPrefs.redirectLeaks() == leaks,
                    "Save target or data leaked");
            require(digest.equals(Digest.ofCurrent()), "Combat changed on rollback");
        }

        void cycle(World world, boolean interrupt) {
            world.install();
            try {
                require(world.isInstalled() && World.anyInstalled() && AbstractDungeon.player != player
                        && AbstractDungeon.actionManager != manager && AbstractDungeon.actionManager.actions != actions
                        && AbstractDungeon.actionManager.cardQueue != cards && AbstractDungeon.aiRng != ai,
                        "Did not install a private combat copy");
                require(save.data != saveData && !savePath.equals(save.filepath), "Save was not redirected");
                if (interrupt) {
                    AbstractDungeon.player.currentBlock++;
                    AbstractDungeon.aiRng.random(10);
                    require(!rng.equals(RngStamp.of()), "Sandbox RNG did not advance");
                    World.failNextUninstallForTest();
                }
            } finally {
                world.uninstall();
            }
        }
    }

    private static void partialInstall(World world) throws ReflectiveOperationException {
        // Corrupt only this capture. Player and actions have already been swapped at
        // aiRng, whereas the later shuffle and card streams have not even been saved.
        Field field = World.class.getDeclaredField("cells");
        field.setAccessible(true);
        Object[] cells = (Object[]) field.get(world);
        Statics.Spec[] specs = Statics.specs();
        int slot = -1, actions = -1, shuffle = -1;
        for (int i = 0; i < specs.length; i++) {
            if (specs[i].owner != AbstractDungeon.class || specs[i].kind != Statics.Kind.CLONE) continue;
            if ("actionManager".equals(specs[i].name)) actions = i;
            if ("aiRng".equals(specs[i].name)) slot = i;
            if ("shuffleRng".equals(specs[i].name)) shuffle = i;
        }
        require(cells.length == specs.length && actions >= 0 && slot > actions && slot < shuffle
                && specs[slot].field.getType().isInstance(cells[slot]), "Missing mid-install RNG slot");
        Object original = cells[slot];
        cells[slot] = new Object();
        try {
            world.install();
            throw new AssertionError("Install accepted incompatible aiRng");
        } catch (RuntimeException expected) {
            if (!(expected.getCause() instanceof IllegalArgumentException)
                    || !String.valueOf(expected.getMessage()).contains(specs[slot].label())) throw expected;
        } finally {
            cells[slot] = original;
        }
    }

    private static void worldFailure(boolean partial) throws ReflectiveOperationException {
        room();
        WorldBaseline live = new WorldBaseline();
        World world = World.captureLive();
        try {
            if (partial) partialInstall(world);
            else live.cycle(world, true);
            // No recovery call before these checks. A second install could hide a leak.
            live.restored(world);
            live.cycle(world, false);
            live.restored(world);
        } finally {
            if (World.anyInstalled()) World.forceRestore();
        }
        Log.info("EXECUTION PASS " + (partial ? "world-partial-install" : "world-interrupted-uninstall"));
    }

    private static void checkBudget(boolean narrow, boolean unlimited) throws Exception {
        // Noxious Fumes is deliberately outside the narrow card table.
        // Recovery from an expired grant must enter the detached planner.
        require(NativeTactics.kind("Noxious Fumes")==0,"Expected a general power");
        room("Strike_G", "Defend_G", "Noxious Fumes", "Neutralize", "Backflip");
        WorldBaseline live = new WorldBaseline();
        World root = World.captureLive();
        long budget = unlimited ? sts1solver.ui.DeepBudget.UNLIMITED : 6000L;
        QuickSession job = new QuickSession(root, budget, narrow, true, 5200);
        Field start = QuickSession.class.getDeclaredField(LEGACY?"startedAt":"spent");
        start.setAccessible(true);
        // Charge 6.5 seconds without a sleep or a dependence on JVM speed.
        start.setLong(job, LEGACY?System.currentTimeMillis()-6500L:6500000000L);
        if (!unlimited) {
            require(!job.advance(4L) && job.paused() && job.nodes()==0 && !job.finished(),
                    "Expired budget started a new search");
            live.restored(root);
            require(job.resume(5000L) && !job.paused(), "Root could not resume after expiry");
        }
        if(!LEGACY) {
            for(int i=0;i<1250 && !job.finished() && !job.paused();i++) job.advance(4L);
            numericResult(job,"verified");
            require("vanilla".equals(job.searchPath()) && job.verifiedWinner()!=null &&
                    job.result().hpLoss==0 && job.result().potionsUsed==0 && job.finished() &&
                    job.elapsedMs()>=6500L && job.budgetMs()==budget+(unlimited?0:5000L) &&
                    job.resumeCount()==(unlimited?0:1) && job.workNodes()>0 &&
                    job.tacticalCounters().contains("attempts=1 ") &&
                    job.tacticalCounters().contains("rejected=0 "),"Numeric resumption failed");
            live.restored(root);
            return;
        }
        Field child = QuickSession.class.getDeclaredField(narrow ? "session" : "portfolio");
        child.setAccessible(true);
        for (int i=0; i<60 && child.get(job)==null && !job.paused() && !job.finished(); i++)
            job.advance(4L);
        Object beam = child.get(job);
        require(beam!=null && !job.planning(), "Missing fallback search");
        Field limit = beam.getClass().getDeclaredField("budgetMs");
        limit.setAccessible(true);
        long granted = limit.getLong(beam);
        require(unlimited ? sts1solver.ui.DeepBudget.unlimited(granted) : granted>0 && granted<=4500L,
                "Wrong fallback budget " + granted);
        job.requestStop();
        for (int i=0; i<60 && !job.finished() && !job.paused(); i++) job.advance(4L);
        require(job.finished() || job.paused(), "Fallback would not stop");
        live.restored(root);
    }

    private static Object accessField(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static NativeTactics preparedCandidates(World root) throws Exception {
        NativeTactics t = new NativeTactics();
        if(!LEGACY) {
            root.install();
            try { require(t.inspectInstalled(),"Numeric rejection fixture unsupported"); }
            finally { root.uninstall(); }
            java.lang.reflect.Method plan;
            Object[] args;
            try {
                plan=NativeTactics.class.getDeclaredMethod("plan",long.class,long.class,boolean.class);
                args=new Object[]{Long.MAX_VALUE,Long.MAX_VALUE,false}; // blocking rejection fixture
            } catch(NoSuchMethodException previousNumericJar) {
                plan=NativeTactics.class.getDeclaredMethod("plan",long.class,long.class);
                args=new Object[]{Long.MAX_VALUE,Long.MAX_VALUE};
            }
            plan.setAccessible(true);
            require((Boolean)plan.invoke(t,args),"Numeric rejection fixture did not finish");
            Field ready=NativeTactics.class.getDeclaredField("ready");
            ready.setAccessible(true);
            ready.setBoolean(t,true);
            return t;
        }
        java.lang.reflect.Method forecast = NativeTactics.class.getDeclaredMethod("forecast", World.class, long.class);
        forecast.setAccessible(true);
        forecast.invoke(t, root, Long.MAX_VALUE);
        return t;
    }

    // Legacy JARs predate Mode. Keep these checks compilable against them.
    static QuickSession fastOnly(World root,long budget) throws Exception {
        Class<?> mode=Class.forName("sts1solver.search.QuickSession$Mode");
        return QuickSession.class.getConstructor(World.class,long.class,boolean.class,mode)
                .newInstance(root,budget,false,mode.getField("FAST").get(null));
    }

    /** A corrupted candidate must never leak actions or be retried.
     * Auto may continue only with a separate isolated game search. */
    private static void rejectCandidate(World root,NativeTactics tactics) throws Exception {
        QuickSession job=new QuickSession(root,5000L,false,true,20,true);
        Field field=QuickSession.class.getDeclaredField("tactics");
        field.setAccessible(true);
        field.set(job,tactics);
        require(!job.advance(1000L) && "engine".equals(job.searchPath()) &&
                job.result()==null && job.previewPath()==null && job.verifiedWinner()==null &&
                !tactics.pending && tactics.attempts==1 && tactics.rejected==1,
                "Auto failed to discard a rejected candidate: "+job.planningSummary());
        for(int i=0;i<10 && job.nodes()==0 && !job.finished() && !job.paused();i++) job.advance(50L);
        require(job.nodes()>0 && tactics.attempts==1 && (job.verifiedWinner()==null ||
                job.verifiedWinner().planVerified),"Rejected plan was retried or exposed");
    }

    /** The caller has just checked an opening where retargeting shaved one
     * turn off an existing winner. Corrupt the last action, after a real
     * native replay prefix, first in the leader and then in both routes. */
    static void turnRetry() throws Exception {
        WorldBaseline live = new WorldBaseline();
        World root = World.captureLive();
        for (int faults=1; faults<=2; faults++) {
            NativeTactics t=preparedCandidates(root);
            sts1solver.fast.TurnPlanner.Route lead=(sts1solver.fast.TurnPlanner.Route)accessField(t,"route");
            if(!LEGACY) {
                require(lead!=null && lead.moves!=null && lead.moves.length>1,"Missing numeric turn plan");
                lead.moves[lead.moves.length-1]=sts1solver.fast.TurnPlanner.END;
                rejectCandidate(root,t);
                live.restored(root);
                Log.info("Turn mismatch attempts="+t.attempts+" rejected="+t.rejected);
                return;
            }
            sts1solver.fast.TurnPlanner.Job search=(sts1solver.fast.TurnPlanner.Job)accessField(t,"turnSearch");
            sts1solver.fast.TurnPlanner.Route older=search.previousWin();
            require(lead!=null && older!=null && !older.settled && lead.round<older.round
                    && lead.moves!=older.moves,"Missing displaced normal win");
            lead.moves[lead.moves.length-1]=sts1solver.fast.TurnPlanner.END;
            if(faults==2) older.moves[older.moves.length-1]=sts1solver.fast.TurnPlanner.END;
            QuickSession job=new QuickSession(root,5000L,false,true,20,true);
            Field field=QuickSession.class.getDeclaredField("tactics");
            field.setAccessible(true);
            field.set(job,t);
            require(!job.advance(1000) && job.planning() && t.attempts==1 && t.rejected==1
                    && job.result()==null && accessField(t,"route")==older
                    && accessField(job,"portfolio")==null,"Did not yield to previous win");
            live.restored(root);
            require(t.advance(root,System.currentTimeMillis(),System.nanoTime()-1L)==null
                    && t.pending && t.attempts==1,"Replayed in an expired slice");
            if(faults==1) {
                require(job.advance(1000) && job.finished(),"Previous win did not finish");
                Solver.Result r=job.result();
                require(r!=null && r.win && r.planVerified && "tactical".equals(r.reason)
                        && "limited".equals(t.outcome) && r.hpLoss==older.loss && r.potionsUsed==older.potions
                        && r.plan.size()==older.moves.length && r.plan.get(r.plan.size()-1).endsInVictory()
                        && Solver.lastReplayFailedAt()<0 && !t.pending && t.attempts==2 && t.rejected==1
                        && accessField(job,"portfolio")==null,"Incorrect previous win");
            } else {
                for(int i=0;i<5 && !job.finished() && accessField(job,"portfolio")==null;i++)
                    job.advance(100);
                require(!t.pending && t.attempts==2 && t.rejected==2
                        && accessField(job,"portfolio")!=null && job.nodes()>0,
                        "Rejected routes did not fall back to native search");
            }
            live.restored(root);
            Log.info("Turn retry faults="+faults+" attempts="+t.attempts+" rejected="+t.rejected);
        }
    }

    private static void phaseRetry() throws Exception {
        Synthetic.Spec spec = new Synthetic.Spec();
        spec.seed = 106L;
        java.lang.reflect.Method fixture = Class.forName("sts1solver.probe.FieldBattles")
                .getDeclaredMethod("configure", String.class, Synthetic.Spec.class);
        fixture.setAccessible(true);
        fixture.invoke(null, "red-boss", spec);
        room(spec);
        WorldBaseline live = new WorldBaseline();
        World root = World.captureLive();
        for (int faults = 0; faults <= 2; faults++) {
            NativeTactics t = preparedCandidates(root);
            Proposal first = (Proposal) accessField(t, "phasePlan");
            if(!LEGACY) {
                require(first!=null && first.win && first.moves.length>1,"Missing numeric phase plan");
                first.checkpoints[first.moves.length-1]=first.checkpoints[0];
                rejectCandidate(root,t);
                live.restored(root);
                Log.info("EXECUTION PASS phase-mismatch");
                return;
            }
            Object backups = accessField(t, "phaseBackups");
            require(first != null && first.win && backups != null, "Missing real boss candidates");
            java.util.Deque<?> wins = (java.util.Deque<?>) accessField(backups, "wins");
            Proposal second = (Proposal) wins.peekFirst();
            require(second != null && second.win && !Arrays.equals(first.moves, second.moves), "Missing distinct backup");
            int total = 1 + wins.size();
            // Make the last checkpoint disagree with the turn after a real replay prefix.
            if (faults > 0) first.checkpoints[first.moves.length - 1] = first.checkpoints[0];
            if (faults == 2) for (Object obj : wins) {
                Proposal p = (Proposal) obj;
                p.checkpoints[p.moves.length - 1] = p.checkpoints[0];
            }
            QuickSession job = new QuickSession(root, 5000L, false, true, 20, true);
            Field field = QuickSession.class.getDeclaredField("tactics");
            field.setAccessible(true);
            field.set(job, t);
            if (faults > 0) {
                require(!job.advance(1000) && job.planning() && t.attempts == 1 && t.rejected == 1
                        && Solver.lastReplayFailedAt() < 0 && job.result() == null
                        && accessField(t, "phasePlan") == second && accessField(job, "portfolio") == null,
                        "First refusal must yield to the next candidate");
                live.restored(root);
                require(t.advance(root, System.currentTimeMillis(), System.nanoTime() - 1L) == null
                        && t.pending && t.attempts == 1, "Expired slice replayed a backup");
            }
            if (faults < 2) {
                Proposal expected = faults == 0 ? first : second;
                require(job.advance(1000), "Boss candidate did not finish");
                Solver.Result r = job.result();
                require(r != null && r.win && r.planVerified && "phase".equals(r.reason)
                        && r.hpLoss == expected.loss && r.potionsUsed == expected.used
                        && r.plan.size() == expected.moves.length && r.plan.get(r.plan.size() - 1).endsInVictory()
                        && Solver.lastReplayFailedAt() < 0 && !t.pending && t.attempts == faults + 1
                        && t.rejected == faults && accessField(job, "portfolio") == null,
                        "Wrong native boss winner");
            } else {
                for (int i = 0; i < total + 2 && !job.finished() && accessField(job, "portfolio") == null; i++)
                    job.advance(100);
                require(!t.pending && t.attempts == total && t.rejected == total
                        && accessField(job, "portfolio") != null && job.nodes() > 0,
                        "Exhausted boss candidates did not resume native search");
            }
            live.restored(root);
            Log.info("Boss retry faults=" + faults + " attempts=" + t.attempts + " rejected=" + t.rejected
                    + " nodes=" + job.nodes());
        }
        Log.info("EXECUTION PASS phase-retry");
    }

    // Drive a single partial expansion across explicit yield points. Each
    // step must put the live game back, even between two picker answers.
    private static void finalAnswerOwnership() throws Exception {
        AbstractPlayer p=room();
        p.hand.group.clear();
        p.drawPile.group.clear();
        p.discardPile.group.clear();
        for(String id:new String[]{"Strike_R","Defend_R","Bash"})
            p.discardPile.addToTop(CardLibrary.getCopy(id));
        for(String id:new String[]{"Anger","Cleave","Headbutt"})
            p.drawPile.addToTop(CardLibrary.getCopy(id));
        AbstractDungeon.actionManager.addToBottom(new sts1solver.probe.TwoScreenProbeAction(p));
        World root=World.captureLive();
        String live=Digest.ofCurrent()+RngStamp.of();
        Class<?> type=Class.forName("sts1solver.search.Solver$ExpandRun");
        java.lang.reflect.Constructor<?> ctor=type.getDeclaredConstructor(World.class,Action.class,int.class,boolean.class);
        ctor.setAccessible(true);
        Field owner=type.getDeclaredField("ownFinalAnswer");
        owner.setAccessible(true);
        java.lang.reflect.Method advance=type.getDeclaredMethod("step");
        advance.setAccessible(true);
        List<String> reference=null;
        for(boolean own:new boolean[]{false,true}) {
            World parent=root.fork();
            Object run=ctor.newInstance(parent,null,3,false);
            owner.setBoolean(run,own);
            boolean done=false;
            for(int i=0;i<100 && !done;i++) {
                done=(Boolean)advance.invoke(run);
                require(!World.anyInstalled() && AbstractDungeon.player==p &&
                        live.equals(Digest.ofCurrent()+RngStamp.of()),"Ownership changed the live game");
            }
            List<?> choices=(List<?>)accessField(run,"out");
            require(done && choices.size()>=2,"Incomplete two-screen branches");
            List<String> actual=new ArrayList<>();
            for(Object choice:choices) {
                require(accessField(choice,"screenKinds").toString().contains("|"),"Missing second picker");
                require((accessField(choice,"child")==parent)==(own && choice==choices.get(choices.size()-1)),
                        "Unexpected parent ownership");
                for(String key:new String[]{"choice","choicePrints","choiceUuids","screenKinds",
                        "screenOffered","autoPlays","digest","positionKey"})
                    actual.add(key+"="+accessField(choice,key));
            }
            if(reference==null) reference=actual;
            else require(actual.equals(reference),"Transferring the final picker changed an answer");
            Log.info("Two-screen ownership transfer="+own+" choices="+choices.size());
        }
        Gameplay.reset();
    }

    private static void checkHarness() throws Exception {
        boolean numeric;
        try {
            QuickSession.class.getMethod("numericOnly");
            numeric=true;
        } catch(NoSuchMethodException absent) { numeric=false; }
        require(LEGACY!=numeric,"Wrong solver binary for the requested verification protocol");
        // The directive fixture belongs only to the new private BenchBoot home.
        File config = new File(SolverMod.dir()).getCanonicalFile();
        if (!SilentInstance.isArmed() || !new File("run.json").isFile()
                || !new File("home/sts1-battle-solver").getCanonicalFile().equals(config)
                || new File(config, "settings.txt").exists())
            throw new IllegalStateException("Execution checks require a fresh isolated harness directory");
    }

    public static void runKernels() throws Exception {
        checkHarness();
        // The full suite loads the pad bindings in DiscardOrderCheck.
        // Standalone room.update() uses the same native input handlers.
        com.megacrit.cardcrawl.helpers.controller.CInputActionSet.load();
        kernels();
    }

    private static void kernels() throws Exception {
        KernelCheck.run();
        SlimeScheduleCheck.run();
        PhaseKernelCheck.run();
        require(!World.anyInstalled() && !Driver.isInstalled(), "Final sandbox leak");
    }

    public static void run() throws Exception {
        checkHarness();
        finalAnswerOwnership();
        discard("discard-auto", false, false);
        discard("discard-stop-queued", true, false);
        discard("discard-stop-open", false, true);
        if (!LEGACY) {
            immediatePlayback();
            discountedAttack(1, false);
            discountedAttack(2, false);
            discountedAttack(3, false);
            discountedAttack(1, true);
            exhaustReturn(true);
            exhaustReturn(false);
            drawPileTransfer();
            openingIntent();
        }
        guardedDiscard();
        // The executor fixtures change the policy for two physical slots.
        // Later searches must see the original independent, optional belt.
        String first=Limits.potionDirective(0), second=Limits.potionDirective(1);
        try {
            refusePotion(true);
            refusePotion(false);
            duplicatePotion();
            guardedBattle();
        } finally {
            Limits.setPotionDirective(0,first);
            Limits.setPotionDirective(1,second);
        }
        worldFailure(true);
        worldFailure(false);
        sts1solver.mirror.MirrorCheck.run();
        Log.info("EXECUTION PASS world-fingerprint");
        for (boolean narrow : new boolean[]{false,true}) {
            checkBudget(narrow,false);
            checkBudget(narrow,true);
        }
        Log.info("EXECUTION PASS shared-budget");
        phaseRetry();
        NativeOptimalityCheck.run();
        if(LEGACY) ForecastCheck.run();
        InventoryCheck.run();
        LiveProfileCheck.run();
        Log.info("EXECUTION PASS live-profile");
        OptionalBeltCheck.run();
        Log.info("EXECUTION PASS optional-belt");
        NativeRegressionCheck.run();
        DiscardOrderCheck.run();
        kernels();
        Log.info("EXECUTION DONE cases="+(LEGACY?20:19));
    }
}
