package sts1solver.search;

import com.badlogic.gdx.math.RandomXS128;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardQueueItem;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.DrawMaster;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.ui.AutoPace;
import sts1solver.util.Log;

/** Optional headless comparison against an archived jar. This class uses
 * only public game/session operations common to both versions. */
final class OrderBench {
    private static final String S="Strike_G",D="Defend_G",W="Wound";
    private static void require(boolean ok,String text) {
        if(!ok) throw new AssertionError(text);
    }
    private static AbstractCard card(String id) {
        boolean up=id.endsWith("+");
        AbstractCard c=CardLibrary.getCopy(up?id.substring(0,id.length()-1):id);
        if(up) c.upgrade();
        return c;
    }
    private static void hand(AbstractPlayer p,String... ids) {
        for(String id:ids) p.hand.addToTop(card(id));
    }
    private static void draw(AbstractPlayer p,String... ids) {
        for(int i=ids.length-1;i>=0;i--) p.drawPile.addToTop(card(ids[i]));
    }
    private static int topSlots(long seed,int n,int count,int start) {
        List<Integer> slots=new ArrayList<>();
        for(int i=0;i<n;i++) slots.add(i);
        Collections.shuffle(slots,new Random(seed));
        int mask=0;
        for(int i=n-count;i<n;i++) if(slots.get(i)>=start) mask|=1<<(slots.get(i)-start);
        return mask;
    }
    private static int priorDiscards(AbstractPlayer p,boolean remainder) {
        RandomXS128 r=AbstractDungeon.shuffleRng.random;
        long seed=new RandomXS128(r.getState(0),r.getState(1)).nextLong();
        // After Prepared+ the suffix is (pick 1, pick 2, Prepared+,
        // rightmost survivor, middle, leftmost). Put the only Strike
        // in a specific slot or the Cultist's second hit is lethal.
        // Passing must miss both Strike and Prepared+ too.
        for(int d=4;d<=40;d++) for(int hold=0;hold<=4;hold++) {
            if(topSlots(seed,d+6,5-hold,d)==(remainder?8:2) &&
                    (topSlots(seed,d+4,Math.max(0,3-hold),d)&12)==0) {
                while(hold-->0) p.drawPile.addToBottom(card(W));
                return d;
            }
        }
        throw new AssertionError("No suitable discard suffix");
    }
    private static AbstractPlayer chip(Synthetic.Spec spec) {
        Gameplay.reset();
        AbstractDungeon.effectList=new ArrayList<>();
        AbstractDungeon.effectsQueue=new ArrayList<>();
        AbstractDungeon.topLevelEffects=new ArrayList<>();
        AbstractDungeon.topLevelEffectsQueue=new ArrayList<>();
        AbstractDungeon.relicsToRemoveOnStart=new ArrayList<>();
        if(DrawMaster.drawList!=null) DrawMaster.drawList.clear();
        spec.relics=new String[]{"Gambling Chip"};
        spec.deck=new String[]{W,W,W,W,W,S};
        AbstractPlayer p=Synthetic.build(spec,new Synthetic.SyntheticStep());
        Driver.begin();
        try {
            for(int i=0;i<60 && !Driver.isAwaitingSelection();i++) {
                if(p.hand.isEmpty()) AbstractDungeon.getCurrRoom().update();
                Driver.drain(4000,800L);
            }
        } finally { Driver.end(); }
        Gameplay.tick();
        Log.info("CHIP screen="+AbstractDungeon.screen+" current="+AbstractDungeon.actionManager.currentAction+
                " queue="+AbstractDungeon.actionManager.actions+" cardQueue="+AbstractDungeon.actionManager.cardQueue+
                " phase="+AbstractDungeon.actionManager.phase+" active="+Gameplay.inCombatForTest()+" "+Digest.ofCurrent());
        require(Driver.isAwaitingSelection() && p.hand.size()==5,"Gambling Chip failed to open");
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=6;
        if(p.drawPile.getTopCard().cardID.equals(W)) for(int i=0;i<5;i++) if(p.hand.group.get(i).cardID.equals(S)) {
            AbstractCard c=p.hand.group.set(i,p.drawPile.getTopCard());
            p.drawPile.group.set(0,c);
            break;
        }
        return p;
    }
    private static AbstractPlayer setup(String kind) {
        Settings.FAST_HAND_CONF=true;
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=73405L;
        spec.playerClass="com.megacrit.cardcrawl.characters.TheSilent";
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.Cultist"};
        spec.relics=new String[0];
        spec.deck=new String[]{S,D,"Madness","Purity",W};
        if(kind.equals("chip")) return chip(spec);
        AbstractPlayer p=ExecutionCheck.room(spec);
        Driver.begin();
        try { require(Driver.endTurn().turnAdvanced,"end opening"); }
        finally { Driver.end(); }
        AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
        require(m.getIntentDmg()==6,"Cultist setup");
        p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
        p.currentHealth=7; p.currentBlock=0; m.currentHealth=6; EnergyPanel.totalCount=0;
        if(kind.equals("purity1") || kind.equals("purity2")) {
            p.currentHealth=20; m.currentHealth=12;
            hand(p,S,D,"Madness+","Purity");
            if(kind.equals("purity1")) draw(p,S,W,W,W,W,S,S,S,S,S);
            else draw(p,S,S,W,W,W,W,S,S,S,S);
        } else if(kind.equals("ordered") || kind.equals("reordered")) {
            hand(p,"Prepared+",S,W,W);
            draw(p,W,W);
            for(int i=priorDiscards(p,kind.equals("reordered"));i>0;i--) p.discardPile.addToTop(card(W));
        } else if(kind.equals("samezero")) {
            hand(p,S,D,S,W,"Purity");
        } else if(kind.equals("confirmation")) {
            hand(p,S,D,W,"Prepared");
            draw(p,W);
        } else if(kind.equals("forethought")) {
            hand(p,"Forethought+",S,S,S,S);
            m.currentHealth=24;
        } else throw new IllegalArgumentException(kind);
        p.hand.refreshHandLayout(); p.hand.applyPowers();
        return p;
    }
    private static void check(String kind,int rep,PrintWriter out) {
        AbstractPlayer p=setup(kind);
        String digest=Digest.ofCurrent(),rng=RngStamp.of();
        int hp=p.currentHealth;
        World root=World.captureLive();
        long start=System.nanoTime();
        QuickSession q=new QuickSession(root,Integer.getInteger("order.ms",1500),false);
        while(!q.finished() && !q.paused()) q.advance(40L);
        double ms=(System.nanoTime()-start)/1e6;
        Solver.Result result=q.result();
        boolean win=result!=null && result.win && result.planVerified && result.lineFinished;
        List<Action> actions=new ArrayList<>();
        StringBuilder text=new StringBuilder();
        if(win) {
            for(Solver.Step step:result.plan) {
                Action a=step.action;
                actions.add(a);
                if(text.length()>0) text.append(" > ");
                if(a.isEndTurn()) text.append("END");
                else text.append(a.cardId).append('@').append(a.handIndex);
                if(a.moved!=null && !a.moved.isEmpty()) text.append(" move=").append(a.moved);
                if(a.choice!=null && !a.choice.isEmpty()) text.append(" pick=").append(a.choice);
            }
            List<Solver.Step> check=Solver.replay(World.captureLive(),actions);
            require(check.size()==actions.size() && check.get(check.size()-1).endsInVictory() &&
                    check.get(check.size()-1).hp==result.endHp(),"fresh native replay "+kind+" "+text);
        }
        require(!World.anyInstalled() && !Driver.isInstalled() && p==AbstractDungeon.player &&
                digest.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"live drift "+kind);
        out.printf(Locale.ROOT,"%s\t%d\t%d\t%d\t%s\t%d\t%d\t%.3f\t%s\t%d\t%d\t%s\t%s\t%s\t%s%n",
                kind,rep,digest.hashCode(),rng.hashCode(),win,win?hp-result.endHp():-1,actions.size(),ms,
                q.searchPath(),q.nodes(),q.workNodes(),text,q.tacticalCounters(),q.planningSummary(),p.discardPile.size());
        out.flush();
    }
    private static void frame() {
        if(!Driver.isAwaitingSelection()) {
            AbstractDungeon.getCurrRoom().souls.update();
            AbstractDungeon.actionManager.update();
            // In a rendered game the room polls the player's end-turn
            // button and calls endTurn after the queue sentinel runs.
            if(AbstractDungeon.player.endTurnQueued) AbstractDungeon.player.updateInput();
            if(AbstractDungeon.player.isEndingTurn) AbstractDungeon.getCurrRoom().endTurn();
        }
        Gameplay.tick();
    }
    private static void single() throws Exception {
        AbstractPlayer p=setup("samezero");
        AbstractCard left=p.hand.group.get(0),right=p.hand.group.get(2);
        AbstractCard defend=p.hand.group.get(1),wound=p.hand.group.get(3);
        Action a=null;
        for(Action c:Legal.actions()) if("Purity".equals(c.cardId)) a=c;
        require(a!=null && !left.uuid.equals(right.uuid),"two distinct strikes");
        a.moved=Driver.namesOf(Collections.singletonList(right));
        a.movedUuids=Driver.uuidsOf(Collections.singletonList(right));
        a.movedDisplay="3";
        a=a.withChoice("","","","","HAND");
        List<Solver.Step> replay=Solver.replay(World.captureLive(),Collections.singletonList(a));
        require(replay.size()==1 && !a.moved.isEmpty() && a.choice.isEmpty(),"zero pick replay");
        Solver.Result r=Solver.resultForTest(Collections.<Action>emptyList(),new int[0],new int[0]);
        r.plan.addAll(replay);
        Gameplay.installPlanForTest(r,0);
        require(Gameplay.executeStep(),"Purity submit "+Gameplay.planStateForTest());
        for(int i=0;i<400 && !Driver.isAwaitingSelection();i++) frame();
        require(Driver.isAwaitingSelection(),"Purity screen");
        Gameplay.tick();
        Thread.sleep(AutoPace.selectMinOpenMs()+40L);
        Gameplay.tick();
        for(int i=0;i<600 && Gameplay.pendingForTest();i++) frame();
        require(!Driver.isAwaitingSelection() && !Gameplay.pendingForTest() && Gameplay.verifiedSteps()==1 &&
                Gameplay.lastDriftStepForTest()==0,"Purity step "+Gameplay.planStateForTest()+" "+Digest.ofCurrent()+
                " block="+Driver.settleBlock()+" reason="+Driver.lastSelectionFailure());
        require(p.hand.size()==4 && p.hand.group.get(0)==left && p.hand.group.get(1)==defend &&
                p.hand.group.get(2)==wound && p.hand.group.get(3)==right,"wrong physical Strike "+Digest.ofCurrent());
        Log.info("ORDER STEP checked Purity moved second Strike and picked zero");
    }
    private static void confirmation() {
        AbstractPlayer p=setup("confirmation");
        Settings.FAST_HAND_CONF=false;
        try {
            AbstractDungeon.actionManager.addCardQueueItem(new CardQueueItem(p.hand.getTopCard(),null,0));
            for(int i=0;i<400 && !Driver.isAwaitingSelection();i++) frame();
            require(Driver.isAwaitingSelection(),"Prepared screen");
            List<AbstractCard> original=new ArrayList<>(p.hand.group);
            String move=original.get(0).uuid.toString();
            Settings.FAST_HAND_CONF=true;
            require(!Driver.resolveSelectionLive(D,null,null,null,S,move) && p.hand.group.equals(original)
                    && Driver.isAwaitingSelection(),"mandatory single-pick reordering");
            Settings.FAST_HAND_CONF=false;
            require(Driver.resolveSelectionLive(D,null,null,null,S,move),"reorder disabled after setting restored");
            for(int i=0;i<400 && !Driver.settled();i++) frame();
            require(p.hand.size()==3 && p.hand.getTopCard()==original.get(0),"wrong Prepared survivor");
            Log.info("ORDER STEP checked fast confirmation setting change");
        } finally { Settings.FAST_HAND_CONF=true; }
    }
    private static void automatic(String kind) throws Exception {
        AbstractPlayer p=setup(kind);
        Gameplay.setBudgetCapForTest(1500L);
        Gameplay.startQuickSolve();
        for(int i=0;i<1000 && Gameplay.searching();i++) Gameplay.tick();
        Solver.Result r=Gameplay.currentPlan();
        require(r!=null && r.win && r.planVerified && Gameplay.canExecute(),
                "no autoplay "+kind+" "+Gameplay.planStateForTest());
        if(kind.equals("chip")) {
            com.megacrit.cardcrawl.actions.AbstractGameAction extra=
                    new com.megacrit.cardcrawl.actions.common.GainBlockAction(p,p,1);
            AbstractDungeon.actionManager.actions.add(extra);
            try { require(!Gameplay.canExecute(),"accepted queued game effect"); }
            finally { AbstractDungeon.actionManager.actions.remove(extra); }
            AbstractDungeon.handCardSelectScreen.selectedCards.group.add(p.hand.getTopCard());
            try { require(!Gameplay.canExecute(),"accepted partially answered chip"); }
            finally { AbstractDungeon.handCardSelectScreen.selectedCards.group.clear(); }
            require(Gameplay.canExecute(),"valid chip rejected after controls");
        }
        Gameplay.executeBattle();
        AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
        long deadline=System.nanoTime()+15000000000L;
        for(int i=0;i<2000 && System.nanoTime()<deadline;i++) {
            frame();
            if(!Gameplay.executing() && !Gameplay.pendingForTest()) break;
            if(Driver.isAwaitingSelection()) Thread.sleep(AutoPace.selectMinOpenMs()+20L);
            else if(!Gameplay.pendingForTest()) Thread.sleep(AutoPace.delayMs()+20L);
        }
        require(m.currentHealth<=0 && p.currentHealth==r.endHp() && Gameplay.lastDriftStepForTest()==0 &&
                Gameplay.verifiedSteps()==r.plan.size(),
                "autoplay "+kind+" "+Gameplay.planStateForTest()+" "+Digest.ofCurrent());
        Log.info("ORDER AUTO "+kind+" hp="+p.currentHealth+" verified="+Gameplay.verifiedSteps());
    }
    public static void run() throws Exception {
        try(PrintWriter out=new PrintWriter("order.tsv","UTF-8")) {
            out.println("case\trep\tdigest\trng\twin\tloss\tactions\tms\tpath\tnativeNodes\twork\tline\tcounters\tstatus\tpriorDiscard");
            for(int i=0;i<Integer.getInteger("order.repeat",2);i++)
                for(String c:System.getProperty("order.cases").split(",")) check(c,i,out);
        }
        if(Boolean.getBoolean("order.execute")) {
            com.megacrit.cardcrawl.helpers.controller.CInputActionSet.load();
            single();
            confirmation();
            for(String c:System.getProperty("order.cases").split(",")) automatic(c);
        }
        require(new java.io.File("completed").createNewFile(),"completion marker");
    }
}
