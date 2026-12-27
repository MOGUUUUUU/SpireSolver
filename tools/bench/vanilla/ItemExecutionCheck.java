package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.ui.AutoPace;
import sts1solver.util.Log;

/** Drive the public step button on the original disposable room, after both
 * mirror replays have uninstalled. No card or potion is taken from a fork. */
final class ItemExecutionCheck {
    private ItemExecutionCheck() {}
    private static void check(boolean ok,String reason) {
        if(!ok) throw new AssertionError(reason+" "+Gameplay.planStateForTest());
    }
    private static void allowSelection() {
        try { Thread.sleep(AutoPace.selectMinOpenMs()+15L); }
        catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("selection interrupted",e);
        }
    }
    static void execute(String label,Solver.Result result) {
        check(!World.anyInstalled() && !Driver.isInstalled(),"still on mirror");
        Gameplay.installPlanForTest(result,0);
        Gameplay.stopExecution();
        int screens=0;
        try {
            for(int i=0;i<result.plan.size();i++) {
                Solver.Step step=result.plan.get(i);
                Action a=step.action;
                if(a.isCard()) {
                    AbstractCard bound=Gameplay.liveCardFor(a);
                    check(bound!=null && bound==AbstractDungeon.player.hand.group.get(a.handIndex),
                            "resolved another physical card at step "+i);
                }
                if(a.isPotion()) {
                    check(AbstractDungeon.player.potions.get(a.potionSlot).ID.equals(a.cardId),
                            "resolved another potion at step "+i);
                }
                boolean submitted=Gameplay.executeStep();
                if(!submitted && a.isSelection() && Driver.isAwaitingSelection()) {
                    allowSelection();
                    submitted=Gameplay.executeStep();
                }
                check(submitted,"step refused "+i+" "+a.label);
                for(int frames=0;frames<1800 && Gameplay.pendingForTest();frames++) {
                    if(!AbstractDungeon.isScreenUp) {
                        AbstractDungeon.getCurrRoom().souls.update();
                        AbstractDungeon.actionManager.update();
                        if(AbstractDungeon.player.endTurnQueued) AbstractDungeon.player.updateInput();
                        if(AbstractDungeon.player.isEndingTurn) AbstractDungeon.getCurrRoom().endTurn();
                    }
                    Gameplay.tick();
                    if(Driver.isAwaitingSelection()) {
                        check(++screens<=24,"stalled selection "+i);
                        allowSelection();
                        Gameplay.tick();
                    }
                }
                check(!Gameplay.pendingForTest() && !Gameplay.awaitingSettlement() &&
                        Gameplay.lastDriftStepForTest()==0,"drift or unresolved action "+i);
                if(!step.endsInVictory()) {
                    check(Digest.stable(step.digest).equals(Digest.stable(Digest.ofCurrent())),
                            "live board differs at step "+i);
                    check(RngStamp.same(step.rng),"live random streams differ at step "+i);
                }
                check(step.hp==AbstractDungeon.player.currentHealth,"wrong live HP after "+i);
            }
            for(AbstractMonster enemy:AbstractDungeon.getMonsters().monsters)
                check(enemy.currentHealth==0,"enemy survived");
            Log.info("ITEM EXECUTE "+label+" steps="+result.plan.size()+" screens="+screens+
                    " hp="+AbstractDungeon.player.currentHealth);
        } finally { Gameplay.reset(); }
    }
}
