package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.helpers.controller.CInputActionSet;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AttackPotion;
import com.megacrit.cardcrawl.random.Random;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.util.ArrayList;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.ui.AutoPace;
import sts1solver.util.Log;

/** Feed a locked numeric route through the real executor in a disposable,
 * headless game. No game objects from the final replay are reused here. */
public final class VanillaExecution {
    private static int wins,steps,pickers;
    private static String name;
    private static void check(boolean ok,String why) {
        if(!ok) throw new AssertionError(name+" "+why+" "+Gameplay.planStateForTest());
    }
    private static AbstractMonster enemy() { return AbstractDungeon.getMonsters().monsters.get(0); }
    private static AbstractCard card(String id) {
        boolean plus=id.endsWith("+");
        AbstractCard f=CardLibrary.getCopy(plus?id.substring(0,id.length()-1):id);
        if(plus) f.upgrade();
        return f;
    }
    private static AbstractPlayer room(String hero,String hand,String draw,int hp) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=841993L;
        spec.playerClass="com.megacrit.cardcrawl.characters."+hero;
        spec.deck=new String[]{"Strike_R","Strike_R","Defend_R","Defend_R","Bash"};
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
        spec.relics=new String[0];
        AbstractPlayer p=ExecutionCheck.room(spec);
        PotionHelper.potions=new ArrayList<>();
        PotionHelper.initialize(p.chosenClass);
        p.hand.clear(); p.drawPile.clear();
        for(String id:hand.split(",")) p.hand.addToTop(card(id));
        if(!draw.isEmpty()) for(String id:draw.split(",")) p.drawPile.addToTop(card(id));
        enemy().currentHealth=hp;
        p.currentHealth=1;
        p.hand.applyPowers();
        return p;
    }
    private static Solver.Result solve() throws Exception {
        String board=Digest.ofCurrent(),rng=RngStamp.of();
        World root=World.captureLive();
        if(Boolean.getBoolean("vanilla.panel")) {
            Gameplay.setBudgetCapForTest(3000L);
            Gameplay.startQuickSolve();
            for(int i=0;i<800 && Gameplay.searching();i++) Gameplay.tick();
            Solver.Result ui=Gameplay.currentPlan();
            check(ui!=null && ui.win && ui.planVerified && Gameplay.canExecute(),"panel blocked");
            check(board.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"panel mutated root");
            return ui;
        }
        QuickSession job=new QuickSession(root,3000,false);
        while(!job.finished() && !job.paused()) job.advance(15);
        Solver.Result r=job.result();
        check(r!=null && r.win && r.planVerified && r.lineFinished && !r.plan.isEmpty() &&
                "vanilla".equals(job.searchPath()) && job.nodes()==0 && job.numericOnly(),
                "route "+job.searchPath()+" "+job.diagnostic()+" "+job.tacticalCounters());
        check(!World.anyInstalled() && !Driver.isInstalled() && board.equals(Digest.ofCurrent())
                && rng.equals(RngStamp.of()),"search changed the live root");
        java.lang.reflect.Method judge=Class.forName("sts1solver.probe.BattleBench")
                .getDeclaredMethod("check",World.class,Solver.Result.class);
        judge.setAccessible(true);
        check(Boolean.TRUE.equals(judge.invoke(null,root,r)),"independent replay");
        Gameplay.installPlanForTest(r,0);
        // The probe hook arms continuous playback. Use the ordinary
        // step button so each intermediate board remains observable.
        Gameplay.stopExecution();
        return r;
    }
    private static void execute(Solver.Result r) throws Exception {
        for(int i=0;i<r.plan.size();i++) {
            Solver.Step next=r.plan.get(i);
            boolean submitted=Gameplay.executeStep();
            if(next.action.isSelection()) {
                pickers++;
                if(!submitted && Driver.isAwaitingSelection()) {
                    Thread.sleep(AutoPace.selectMinOpenMs()+15L);
                    submitted=Gameplay.executeStep();
                }
            }
            check(submitted,"refused "+next.routeLabel());
            boolean seen=false;
            for(int j=0;j<1400 && Gameplay.pendingForTest();j++) {
                if(!AbstractDungeon.isScreenUp) {
                    AbstractDungeon.getCurrRoom().souls.update();
                    AbstractDungeon.actionManager.update();
                }
                Gameplay.tick();
                if(Driver.isAwaitingSelection()) {
                    if(!seen) { pickers++; seen=true; }
                    Thread.sleep(AutoPace.selectMinOpenMs()+15L);
                    Gameplay.tick();
                    check(!Driver.isAwaitingSelection(),"executor left a picker open "+next.routeLabel());
                } else seen=false;
            }
            check(!Gameplay.pendingForTest() && !Gameplay.awaitingSettlement() &&
                    Gameplay.lastDriftStepForTest()==0,"pending/drift step "+i);
            if(!next.endsInVictory()) {
                check(Digest.stable(next.digest).equals(Digest.stable(Digest.ofCurrent())),
                        "live board differs from replay "+next.routeLabel());
                check(RngStamp.same(next.rng),"random drift step "+i);
            }
            steps++;
        }
        check(enemy().currentHealth==0 && AbstractDungeon.player.currentHealth==r.endHp(),
                "final health");
        wins++;
        Log.info("VANILLA EXECUTE PASS "+name+" steps="+r.plan.size());
    }
    private static void prepared(boolean quick) throws Exception {
        name="prepared-"+quick;
        Settings.FAST_HAND_CONF=quick;
        room("TheSilent","Prepared+,All Out Attack,Wound,Predator,Tactician",
                "Tactician,Tactician",25);
        // Need all three energy from three different Tacticians. Prepared+
        // must discard two and put the last one in front of Wound and
        // Predator. Only All-Out Attack can discard the third Tactician.
        // Playing Predator first leaves zero energy and the enemy alive.
        EnergyPanel.totalCount=0;
        long seed=1;
        while(new Random(seed).random(2)!=0) seed++;
        AbstractDungeon.cardRandomRng=new Random(seed);
        int counter=AbstractDungeon.cardRandomRng.counter;
        Solver.Result r=solve();
        Action first=r.plan.get(0).action;
        check(r.plan.size()==3 && first.cardId.equals("Prepared") &&
                first.choice.equals("Tactician,Tactician") && !first.moved.isEmpty() &&
                !first.movedPrints.isEmpty() && !first.movedDisplay.isEmpty() &&
                "All Out Attack".equals(r.plan.get(1).action.cardId) &&
                "Predator".equals(r.plan.get(2).action.cardId),"not a reorder win "+first.label);
        Log.info("VANILLA PREPARED forced "+first.moved+" "+first.movedDisplay+" "+first.choiceDisplay);
        execute(r);
        check(AbstractDungeon.cardRandomRng.counter==counter+1,"reorder consumed extra random calls");
    }
    private static void opening(String relic) throws Exception {
        name=relic;
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=45247;
        spec.deck=new String[]{"Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R"};
        spec.relics=("Pen Nib,"+relic).split(",");
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
        Gameplay.reset();
        AbstractDungeon.effectList=new ArrayList<>();
        AbstractDungeon.effectsQueue=new ArrayList<>();
        AbstractDungeon.topLevelEffects=new ArrayList<>();
        AbstractDungeon.topLevelEffectsQueue=new ArrayList<>();
        AbstractPlayer p=Synthetic.build(spec,new Synthetic.SyntheticStep());
        Driver.begin();
        try {
            for(int i=0;i<60 && !AbstractDungeon.isScreenUp && p.hand.isEmpty();i++) {
                AbstractDungeon.getCurrRoom().update();
                Driver.drain(4000,800);
            }
        } finally { Driver.end(); }
        check(AbstractDungeon.isScreenUp && Driver.isAwaitingSelection(),"no open picker");
        enemy().currentHealth=6;
        Gameplay.tick();
        com.megacrit.cardcrawl.actions.GameActionManager a=AbstractDungeon.actionManager;
        StringBuilder q=new StringBuilder();
        for(com.megacrit.cardcrawl.actions.AbstractGameAction act:a.actions)
            q.append(' ').append(act.getClass().getSimpleName()).append('(').append(act.amount).append(')');
        Log.info("VANILLA OPEN "+name+" current="+a.currentAction+" queue="+q+" screen="+Driver.selectionState()
                +" turn="+com.megacrit.cardcrawl.actions.GameActionManager.turn+" hand="+p.hand.size()+
                " ready="+Driver.readyChip()+" energy="+EnergyPanel.totalCount);
        if(Boolean.getBoolean("vanilla.inspect")) return;
        Solver.Result r=solve();
        check(r.plan.get(0).action.isSelection(),"missing initial pick");
        execute(r);
    }
    private static void grid() throws Exception {
        name="seek";
        room("Defect","Seek,Wound,Wound,Wound,Wound","Wound,Strike_B,Wound",6);
        Solver.Result r=solve();
        check("GRID".equals(r.plan.get(0).action.screenKinds),"missing draw pile picker");
        execute(r);
    }
    private static void reward() throws Exception {
        name="attack-potion";
        AbstractPlayer p=room("Ironclad","Strike_R,Wound,Wound,Wound,Wound","",6);
        AttackPotion item=new AttackPotion();
        p.potions.set(0,item); item.setAsObtained(0);
        PotionPolicy.setMode(0,item.ID,PotionPolicy.Mode.FORCE);
        Solver.Result r=solve();
        check(r.potionsUsed==1 && "REWARD".equals(r.plan.get(0).action.screenKinds),
                "missing potion reward");
        execute(r);
    }
    public static void run() throws Exception {
        CInputActionSet.load();
        boolean quick=Settings.FAST_HAND_CONF;
        try {
            if(Boolean.getBoolean("vanilla.inspect")) {
                for(String relic:System.getProperty("vanilla.cases").split(";")) opening(relic);
                return;
            }
            prepared(false);
            prepared(true);
            grid();
            reward();
            opening("Gambling Chip");
            opening("Toolbox");
            opening("Toolbox,Gambling Chip");
            opening("Toolbox,Anchor,Bag of Preparation,Lantern");
            opening("Toolbox,PureWater");
            opening("Gambling Chip,WarpedTongs");
            opening("Toolbox,Bag of Marbles");
            Log.info("VANILLA EXECUTE complete wins="+wins+" steps="+steps+" screens="+pickers);
        } finally {
            Settings.FAST_HAND_CONF=quick;
            Gameplay.reset();
        }
    }
}
