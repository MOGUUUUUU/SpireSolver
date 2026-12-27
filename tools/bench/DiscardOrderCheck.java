package sts1solver.search;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.mirror.CardPrint;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/** Headless only. No launcher, real save, installed mod or ambient game state. */
final class DiscardOrderCheck {
    private static void check(boolean condition,String why) {
        if(!condition) throw new AssertionError(why+" | "+Digest.ofCurrent());
    }

    private static AbstractMonster cultist() {
        return AbstractDungeon.getMonsters().monsters.get(0);
    }

    private static void opening(boolean burn) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=78911L;
        spec.relics=new String[0];
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.Cultist"};
        spec.deck=new String[]{"Strike_R","Wound","Strike_R","Wound","Wound"};
        AbstractPlayer p=ExecutionCheck.room(spec);
        List<AbstractCard> shuffled=new ArrayList<>(p.hand.group);
        p.hand.group.clear();
        for(String id:spec.deck) {
            int i=0;
            while(!id.equals(shuffled.get(i).cardID)) ++i;
            p.hand.group.add(shuffled.remove(i));
        }
        p.currentHealth=1;
        cultist().currentHealth=12;
        EnergyPanel.totalCount=1;
        check(p.drawPile.isEmpty() && p.discardPile.isEmpty() && p.gameHandSize==5
                && GameActionManager.turn==1,"not an opening turn");
        // The next turn deals four inert cards and the first card of a shuffle.
        // Retain the historical Burn case. Also exercise the identical
        // physical choice with all four draw slots inside the allowlist.
        for(String id:new String[]{burn?"Burn":"Wound","Wound","Wound","Wound"})
            p.drawPile.addToTop(CardLibrary.getCopy(id));
        for(long seed=1;seed<=1000;seed++) {
            com.megacrit.cardcrawl.random.Random r=new com.megacrit.cardcrawl.random.Random(seed);
            if(new java.util.Random(r.copy().randomLong()).nextInt(5)==4) {
                AbstractDungeon.shuffleRng=r;
                Log.info("ORDER setup shuffleSeed="+seed+" "+Digest.ofCurrent());
                return;
            }
        }
        throw new AssertionError("Could not create a last-slot shuffle");
    }

    private static Action strike(int slot) {
        AbstractCard c=AbstractDungeon.player.hand.group.get(slot);
        check("Strike_R".equals(c.cardID),"not a Strike at "+slot);
        return Action.boundCard(slot,0,Driver.energyFor(c,AbstractDungeon.player),c.name,
                cultist().name,c.cardID,Legal.uuidOf(c),CardPrint.of(c));
    }

    private static void playBoth() {
        for(int slot:new int[]{0,2}) {
            List<Action> moves=new ArrayList<>(Collections.nCopies(3,(Action)null));
            List<Solver.Step> replay=Solver.replay(World.captureLive(),moves,i->{
                if(i==0) return strike(slot);
                if(i==1) return Action.endTurn();
                check(GameActionManager.turn==2 && cultist().currentHealth==6,"unexpected first turn");
                AbstractPlayer p=AbstractDungeon.player;
                check(p.hand.size()==5,"second turn must draw five cards");
                int strikes=0;
                for(AbstractCard c:p.hand.group) if("Strike_R".equals(c.cardID)) strikes++;
                check(strikes==(slot==2?1:0),"wrong count of Strikes after the shuffle");
                return slot==2 ? strike(4) : Action.endTurn();
            });
            check(Solver.lastReplayFailedAt()<0 && replay.size()==3,
                    "bad branch "+slot+" "+Solver.lastReplayFailure());
            check(replay.get(0).routeLabel().startsWith("手牌 "+(slot+1)+" · "),"wrong slot hint");
            Solver.Step end=replay.get(2);
            Log.info("ORDER physical="+(slot+1)+" win="+end.endsInVictory()+" hp="+end.hp+
                    " turn="+end.turnAfter+" afterDeal="+replay.get(1).digest);
            check(slot==0 ? end.hp==0 && !end.endsInVictory() :
                    end.hp==1 && end.endsInVictory() && end.turnAfter==2,"wrong native result");
        }
    }

    private static List<Integer> indices(String id) {
        List<Integer> indices=new ArrayList<>();
        for(Action a:Legal.actions()) if(a.isCard() && id.equals(a.cardId)) indices.add(a.handIndex);
        return indices;
    }

    private static void checkIndices(boolean old) {
        AbstractPlayer p=AbstractDungeon.player;
        List<AbstractCard> original=new ArrayList<>(p.hand.group);
        try {
            for(String id:new String[]{"Strike_R","Defend_R"}) {
                p.hand.group.clear();
                for(String face:new String[]{id,id,"Wound",id,id})
                    p.hand.group.add(CardLibrary.getCopy(face));
                check(indices(id).equals(old?Arrays.asList(0):Arrays.asList(0,3)),
                        "adjacent vs separated "+id);
                if(!old && id.equals("Strike_R")) {
                    check(Legal.positionHint(strike(3))==4,"missing split-run hint");
                    p.hand.group.remove(2);
                    check(Legal.positionHint(strike(2))==0,"unexpected hint for adjacent copies");
                    p.hand.group.add(2,CardLibrary.getCopy("Wound"));
                }
                // Two adjacent visible faces with different base values remain distinct.
                p.hand.group.get(1).upgrade();
                check(indices(id).equals(old?Arrays.asList(0,1):Arrays.asList(0,1,3)),
                        "upgraded copy "+id);
            }
        } finally {
            p.hand.group.clear();
            p.hand.group.addAll(original);
        }
    }

    private static void checkLookup() {
        AbstractCard left=AbstractDungeon.player.hand.group.get(0);
        AbstractCard right=AbstractDungeon.player.hand.group.get(2);
        Action exact=strike(2), fresh=exact.withCardUuid("absent-uuid");
        check(Gameplay.liveCardFor(exact)==right,"exact UUID lost");
        Action conflict=exact.withCardUuid(Legal.uuidOf(left));
        check(Legal.handCardFor(conflict)==right && Gameplay.liveCardFor(conflict)==right
                && Legal.positionHint(conflict)==3,"conflicting copy changed the replayed slot");
        check(Gameplay.liveCardFor(exact.withCardUuid(""))==right,"missing UUID changed the replayed slot");
        List<AbstractCard> hand=AbstractDungeon.player.hand.group;
        Collections.swap(hand,1,2);
        try {
            check(Legal.handCardFor(exact)==right && Gameplay.liveCardFor(exact)==right,
                    "moved card lost its UUID");
        } finally { Collections.swap(hand,1,2); }
        check(Gameplay.liveCardFor(fresh)==right,"fork-local UUID chose wrong slot");
        check(Gameplay.liveCardFor(fresh.withCardPrint("no-such-print"))==null,"missing print accepted");
        right.baseDamage++;
        try { check(Gameplay.liveCardFor(fresh)==left,"wrong print at original slot accepted"); }
        finally { right.baseDamage--; }
    }

    private static Solver.Result solve(boolean old,boolean plan) {
        List<Integer> offered=indices("Strike_R");
        check(offered.equals(old?Arrays.asList(0):Arrays.asList(0,2)),"legal slots "+offered);
        QuickSession job=new QuickSession(World.captureLive(),20000,false,true,5200,plan);
        for(int i=0;i<500 && !job.finished() && !job.paused();i++) job.advance(40L);
        Solver.Result result=job.result();
        Log.info("ORDER legacy="+old+" planner="+plan+" offered="+offered+" path="+job.searchPath()+
                " nodes="+job.nodes()+" win="+(result!=null && result.win)+
                " verified="+(result!=null && result.planVerified));
        ExecutionCheck.numericResult(job,"verified");
        check(job.finished() && (ExecutionCheck.LEGACY?"beam":"tactical").equals(job.searchPath()),
                "not a complete search");
        if(old) check(result==null || !result.win,"unexpected legacy victory");
        else check(result!=null && result.win && result.planVerified && result.lineFinished &&
                result.endHp()==1 && result.predictedTurns==2 && result.potionsUsed==0 &&
                result.plan.size()==3 && result.plan.get(0).action.handIndex==2 &&
                result.plan.get(1).action.isEndTurn() && result.plan.get(2).action.handIndex==4,
                "native solver missed the third-card win");
        return result;
    }

    private static void checkMarkers(AbstractPlayer player,AbstractCard intended) throws Exception {
        java.lang.reflect.Method sync=Gameplay.class.getDeclaredMethod("syncMarkers");
        sync.setAccessible(true);
        List<AbstractCard> hand=player.hand.group;
        List<AbstractCard> original=new ArrayList<>(hand);
        String uuid=Legal.uuidOf(intended);
        sync.invoke(null);
        check(sts1solver.ui.Hud.markerSnapshotForUuid(uuid).endsWith("marked="+uuid+"/2"),
                "marker and third-card instruction disagree");
        try {
            Collections.swap(hand,1,2);
            sync.invoke(null);
            check(sts1solver.ui.Hud.markerSnapshotForUuid(uuid).endsWith("marked="+uuid+"/1"),
                    "marker did not track a moved card");
            // Keep a real but unrelated card in the old slot. Falling back
            // to the stale index would highlight that Wound.
            hand.removeIf(card->"Strike_R".equals(card.cardID));
            sync.invoke(null);
            check(sts1solver.ui.Hud.markerSnapshot().startsWith("card=none(idx=-1) target=none(idx=-1,"),
                    "unavailable action highlighted a neighbour");
        } finally {
            hand.clear();
            hand.addAll(original);
            sync.invoke(null);
        }
    }

    private static void execute(Solver.Result r) throws Exception {
        // The normal game initializes controller bindings before room updates.
        com.megacrit.cardcrawl.helpers.controller.CInputActionSet.load();
        AbstractPlayer p=AbstractDungeon.player;
        AbstractCard first=p.hand.group.get(0), third=p.hand.group.get(2);
        Gameplay.installPlanForTest(r,0);
        checkMarkers(p,third);
        String label=r.plan.get(0).routeLabel();
        check(label.startsWith("手牌 3 · ") && !r.plan.get(2).routeLabel().startsWith("手牌 "),
                "slot hint missing or retained after shuffle");
        check(!Gameplay.route().isEmpty() && Gameplay.route().get(0).pills.get(0).startsWith(label)
                && PlanClipboard.routeText(Gameplay.route(),0).contains(label),"manual route lost slot hint");
        java.lang.reflect.Method clipboard=Gameplay.class.getDeclaredMethod("planClipboardText",Solver.Result.class);
        clipboard.setAccessible(true);
        String text=(String)clipboard.invoke(null,r);
        check(Gameplay.canCopyPlan() && text.contains("▶ "+label) && text.contains("  能量 1  格挡 ")
                && !text.contains("已算完"),"wrong clipboard slot, energy or verdict");
        sts1solver.ui.NativeRoutePreview.check();
        for(int i=0;i<3;i++) {
            Solver.Step expected=r.plan.get(i);
            check(Gameplay.executeStep(),"live submission "+i);
            Gameplay.stopExecution();
            if(expected.action.isEndTurn()) {
                // The room consumes the player's queued end-turn request.
                // Advancing the action manager alone never presses the button.
                for(int frame=0;frame<900 && Gameplay.pendingForTest();frame++) {
                    AbstractDungeon.getCurrRoom().update();
                    Gameplay.tick();
                }
            }
            ExecutionCheck.settle();
            check(Gameplay.lastDriftStepForTest()==0,"live drift at "+i);
            if(i<2) check(Digest.stable(expected.digest).equals(Digest.stable(Digest.ofCurrent()))
                    && RngStamp.same(expected.rng),"native result differs from prediction at "+i);
            if(i==0) check(p.hand.group.get(0)==first && p.discardPile.group.get(0)==third,
                    "live engine did not play the third physical card");
            if(i==1) check(p.hand.group.get(4)==first,"wrong next Strike after actual shuffle");
        }
        check(cultist().currentHealth<=0 && p.currentHealth==1,"wrong final live HP");
        Log.info("ORDER executed hp="+p.currentHealth+" enemyHp="+cultist().currentHealth+" drift=0");
    }

    private static void verifyOrder(boolean burn) throws Exception {
        opening(burn);
        boolean disabled=Cloner.disableCloneOpt;
        try {
            Cloner.disableCloneOpt=true;
            String board=Digest.ofCurrent(), rng=RngStamp.of();
            NativeOptimalityCheck optimum=NativeOptimalityCheck.requireThirdStrikeOptimum();
            playBoth();
            Cloner.disableCloneOpt=false;
            // Preserve the historic benchmark's choice list. A future
            // baseline change must not silently turn this into a tie.
            Solver.benchmarkMode(true,true);
            checkIndices(true);
            if(ExecutionCheck.LEGACY) solve(true,false);
            Solver.benchmarkMode(true);
            checkLookup();
            checkIndices(false);
            Solver.Result result=solve(false,true);
            check(board.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of())
                    && !World.anyInstalled() && !Driver.isInstalled(),"live search leak");
            execute(result);
            if(burn) optimum.record("slot",ExecutionCheck.LEGACY?"beam":"tactical");
            else Log.info("ORDER inert draw checked: unique third-card victory and live execution");
        } finally {
            Solver.benchmarkMode(true);
            Cloner.disableCloneOpt=disabled;
            Gameplay.reset();
        }
    }

    static void run() throws Exception {
        verifyOrder(true);
        if(!ExecutionCheck.LEGACY) verifyOrder(false);
        Log.info("EXECUTION PASS discard-order");
    }
}
