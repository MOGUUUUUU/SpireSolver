package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.*;
import com.megacrit.cardcrawl.relics.BurningBlood;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/** Private settled battles only, invoked by the headless execution check. */
final class OptionalBeltCheck {
    private static void check(boolean ok,String why) {
        if(!ok) throw new AssertionError("Optional belt "+why);
    }

    private static AbstractPotion[] bottles() {
        return new AbstractPotion[]{
                new AncientPotion(),new BlockPotion(),new CultistPotion(),new DexterityPotion(),
                new EnergyPotion(),new EssenceOfSteel(),new ExplosivePotion(),new FearPotion(),
                new FocusPotion(),new LiquidBronze(),new PoisonPotion(),new PotionOfCapacity(),
                new SpeedPotion(),new SteroidPotion(),new StrengthPotion(),new SwiftPotion(),new WeakenPotion()};
    }

    // Four hits are needed. Three energy and no card draw prevent a first-turn
    // card-only win. The Cultist opens with Ritual, the Jaw Worm attacks.
    private static AbstractPlayer room(boolean incoming) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=73401L;
        spec.relics=new String[0];
        spec.deck=new String[10];
        Arrays.fill(spec.deck,"Strike_R");
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium."+(incoming?"JawWorm":"Cultist")};
        AbstractPlayer p=ExecutionCheck.room(spec);
        AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
        m.currentHealth=24;
        check(GameActionManager.turn==1 && p.currentHealth==p.maxHealth && p.currentBlock==0
                && p.hand.size()==5 && p.drawPile.size()==5 && p.potions.size()>=2
                && p.energy.energy==3 && EnergyPanel.totalCount==3 && m.currentBlock==0,"bad opening");
        check(incoming ? m.getIntentDmg()>0 && m.getIntentDmg()<=new BlockPotion().getPotency()
                : m.intent==AbstractMonster.Intent.BUFF,"wrong opening intent");
        for(AbstractCard c:p.hand.group)
            check("Strike_R".equals(c.cardID) && c.costForTurn==1 && c.baseDamage==6,"unexpected attack");
        return p;
    }

    private static void equip(AbstractPlayer p,int slot,AbstractPotion bottle,PotionPolicy.Mode mode) {
        p.potions.set(slot,bottle);
        bottle.setAsObtained(slot);
        Limits.setPotionDirective(slot,bottle.ID+":"+mode.name());
        check(PotionPolicy.modeFor(slot,bottle.ID)==mode,"policy mismatch at "+slot);
    }

    private static void unchanged(String name,AbstractPlayer p,GameActionManager queue,
                                  List<AbstractPotion> belt,String live,String rng) {
        check(!World.anyInstalled() && !Driver.isInstalled() && AbstractDungeon.player==p
                && AbstractDungeon.actionManager==queue && p.potions.size()==belt.size()
                && live.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"room drift "+name);
        for(int i=0;i<belt.size();i++) check(p.potions.get(i)==belt.get(i),"slot changed "+name+"/"+i);
    }

    private static Solver.Result runCase(String name,boolean tactical,int hp,int turn,int usedSlot) {
        return runCase(name,tactical,hp,turn,usedSlot,1);
    }

    private static Solver.Result runCase(String name,boolean tactical,int hp,int turn,int usedSlot,int drinkTurn) {
        AbstractPlayer p=AbstractDungeon.player;
        GameActionManager queue=AbstractDungeon.actionManager;
        List<AbstractPotion> belt=new ArrayList<>(p.potions);
        String live=Digest.ofCurrent(),rng=RngStamp.of();
        boolean prior=Cloner.disableCloneOpt;
        try {
            Cloner.disableCloneOpt=false;
            QuickSession q=new QuickSession(World.captureLive(),20000L,false,true,5200,true);
            for(int i=0;i<1000 && !q.finished() && !q.paused();i++) q.advance(40L);
            Solver.Result r=q.result();
            String details=name+" "+q.searchPath()+q.tacticalCounters()+" "+q.planningSummary();
            if(!ExecutionCheck.LEGACY) {
                if("passive revival".equals(name)) {
                    check(!tactical && "vanilla".equals(q.searchPath()) && q.tacticalCounters().contains("attempts=1 ") &&
                            q.tacticalCounters().contains("rejected=0 "),"unexpected passive revival route "+details);
                }
                ExecutionCheck.numericResult(q,"verified");
            }
            boolean probe=q.planningSummary().startsWith("gate=no-loss ");
            boolean vanilla=!ExecutionCheck.LEGACY && q.planningSummary().startsWith("gate=vanilla ");
            boolean general=!ExecutionCheck.LEGACY && (vanilla || q.planningSummary().startsWith("gate=accepted "));
            if(ExecutionCheck.LEGACY && ("explosive fallback".equals(name) || "temporary strength fallback".equals(name)
                    || "both optional".equals(name)))
                check(probe && q.tacticalCounters().contains("tactics=miss"),"expected missed no-loss probe "+details);
            if(tactical && !"disabled block control".equals(name))
                check(probe || general || q.planningSummary().startsWith("gate=belt-duel "),"expected belt planner "+details);
            check((q.finished() || !tactical && q.paused()) && r!=null && r.win && r.planVerified
                    && r.lineFinished && !r.forcedUnsatisfied && !r.escaped
                    && r.plan!=null && !r.plan.isEmpty(),"missing verified win "+details);
            if(general) {
                check((vanilla?"vanilla":"tactical").equals(q.searchPath()) && q.tacticalCounters().contains("attempts=1 ") &&
                        q.tacticalCounters().contains("rejected=0 ") && r.projected>0,"missing numeric belt route "+details);
            } else if(tactical) {
                String outcome=r.hpLoss>0 && !name.equals("disabled block control")?"belt":"settled";
                check("tactical".equals(q.searchPath()) && q.tacticalCounters().contains("tactics="+outcome)
                        && r.projected>0 && r.potionsUsed==(usedSlot<0?0:1),"missing settled route "+details);
            } else if(ExecutionCheck.LEGACY) check("beam".equals(q.searchPath()) && q.nodes()>0,"missing native fallback "+details);
            check(r.endHp()==hp && r.predictedTurns==turn && r.potionsUsed==(usedSlot<0?0:1),
                    "score "+r.endHp()+"/"+r.predictedTurns+"/"+r.potionsUsed+" "+details);
            unchanged(name,p,queue,belt,live,rng);

            List<Action> actions=new ArrayList<>();
            int drinks=0,hits=0,ends=0;
            for(Solver.Step step:r.plan) {
                Action a=step.action.withCardPrint(step.action.cardPrint);
                a.screenOffered=step.action.screenOffered;
                a.replayLive=step.action.replayLive;
                actions.add(a);
                if(a.isPotion()) {
                    check(usedSlot>=0 && a.potionSlot==usedSlot && belt.get(usedSlot).ID.equals(a.cardId),
                            "wrong bottle "+details);
                    AbstractPotion bottle=belt.get(usedSlot);
                    check(step.turn==drinkTurn && a.targetIndex==(bottle.targetRequired?0:-1),"wrong use "+details);
                    if(bottle instanceof BlockPotion)
                        check(step.block==bottle.getPotency(),"missing block "+details);
                    // Against 24 HP, 6+8+8 is insufficient. All three strikes need the buff.
                    if(bottle instanceof StrengthPotion) check(hits==0,"late strength "+details);
                    drinks++;
                } else if(a.isEndTurn()) ends++;
                else {
                    check(a.isCard() && "Strike_R".equals(a.cardId) && a.targetIndex==0,"wrong action "+details);
                    hits++;
                }
            }
            check(drinks==r.potionsUsed && ends==turn-1 && (drinks!=0 || hits==4)
                    && PotionPolicy.satisfied(PotionPolicy.mustUse(),actions),"wrong action counts "+details);

            // Capture the original live room again using the old copier.
            Cloner.disableCloneOpt=true;
            List<Solver.Step> proof=Solver.replay(World.captureLive(),actions);
            check(Solver.lastReplayFailedAt()<0 && proof.size()==r.plan.size(),"partial replay "+details);
            for(int i=0;i<proof.size();i++) {
                Solver.Step a=r.plan.get(i),b=proof.get(i);
                check(a.hp==b.hp && a.turn==b.turn && a.turnAfter==b.turnAfter && a.block==b.block
                        && a.energy==b.energy && a.endsInVictory()==b.endsInVictory()
                        && Arrays.equals(a.monsterHp,b.monsterHp) && a.rng.equals(b.rng)
                        && Digest.stable(a.digest).equals(Digest.stable(b.digest)),"replay "+details+" step="+i);
            }
            Solver.Step last=proof.get(proof.size()-1);
            check(last.endsInVictory() && last.hp==hp && last.turnAfter==turn && last.monsterHp!=null
                    && last.monsterHp.length==1 && last.monsterHp[0]<=0,"wrong terminal state "+details);
            unchanged(name,p,queue,belt,live,rng);
            if(!ExecutionCheck.LEGACY) Log.info("BELT VERIFIED case="+name);
            return r;
        } finally { Cloner.disableCloneOpt=prior; }
    }

    // Use the ordinary entry to bind the plan to the exact live board.
    // Submit the selected potion and all three strikes through the executor.
    private static void liveStrength() throws Exception {
        AbstractPlayer p=room(true);
        p.currentHealth-=8;
        int opening=p.currentHealth;
        p.relics.add(new BurningBlood());
        equip(p,0,new StrengthPotion(),PotionPolicy.Mode.DISABLED);
        equip(p,1,new StrengthPotion(),PotionPolicy.Mode.SMART);
        AbstractPotion held=p.potions.get(0);
        AbstractMonster enemy=AbstractDungeon.getMonsters().monsters.get(0);
        runCase("wounded with victory relic and strength",true,opening,1,1);
        Gameplay.startQuickSolve(false);
        for(int i=0;i<200 && Gameplay.searching();i++) Gameplay.advanceQuickForTest(40L);
        Solver.Result r=Gameplay.currentPlan();
        check(Gameplay.canExecute() && r!=null && r.win && r.planVerified
                && "tactical".equals(r.reason) && r.endHp()==opening && r.potionsUsed==1
                && r.plan.size()==4 && r.plan.get(0).action.potionSlot==1,"unplayable native route");
        sts1solver.ui.NativeRoutePreview.checkBelt();
        for(int i=0;i<4;i++) {
            ExecutionCheck.playFirstStep();
            Gameplay.stopExecution();
            ExecutionCheck.settle();
            check(Gameplay.lastDriftStepForTest()==0 && p.potions.get(0)==held
                    && p.potions.get(1) instanceof PotionSlot && enemy.currentHealth==24-8*i,
                    "live step mismatch "+i);
            if(i<3) check(Gameplay.canExecute() && Gameplay.currentStep()==i+1
                    && p.currentHealth==opening,"no verified continuation "+i);
        }
        check(enemy.currentHealth==0,"live kill missing");
        Log.info("BELT executed slot=2 strikes=3 enemyHp=0 drift=0");
    }

    // Simulate elapsed time without sleeping or depending on native transition speed.
    private static void tierBudget() throws Exception {
        AbstractPlayer p=room(true);
        equip(p,0,new ExplosivePotion(),PotionPolicy.Mode.SMART);
        World root=World.captureLive();
        PotionTieredSession shortJob=new PotionTieredSession(root,new int[]{10,20,30,40},24,1000L,0);
        check(shortJob.tiers()==1 && shortJob.curLimit()>0,"short budget disabled every drink");
        Method start=PotionTieredSession.class.getDeclaredMethod("startTier");
        start.setAccessible(true);
        Field live=PotionTieredSession.class.getDeclaredField("current");
        live.setAccessible(true);
        Field childStart=Solver.Session.class.getDeclaredField("startedAt");
        childStart.setAccessible(true);
        Field jobStart=PotionTieredSession.class.getDeclaredField("startedAt");
        jobStart.setAccessible(true);
        for(String reason:new String[]{"share","stopped","total","nodes"}) {
            PotionTieredSession job=new PotionTieredSession(root,new int[]{10},24,60000L,0);
            check(job.tiers()>1 && job.curLimit()==0,"missing zero-bottle baseline");
            start.invoke(job);
            Solver.Session child=(Solver.Session)live.get(job);
            long now=System.currentTimeMillis();
            if("nodes".equals(reason)) {
                Field cap=Solver.Session.class.getDeclaredField("maxNodes");
                cap.setAccessible(true);
                cap.setInt(child,1);
            } else {
                childStart.setLong(child,now-job.cellBudgetMs()-1L);
                if("total".equals(reason)) jobStart.setLong(job,now-60001L);
                if("stopped".equals(reason)) job.requestStop();
            }
            for(int slice=0;slice<50 && !job.paused() && job.tierIndex()==0;slice++)
                job.advance(4L);
            if("share".equals(reason)) {
                check(!job.paused() && job.tierIndex()==1 && !job.tierConverged(0)
                        && job.tierMergedResult(0)!=null && job.nodes()==child.nodes(),
                        "local timeout paused the job or lost the baseline");
                for(int slice=0;slice<500 && !job.finished() && !job.paused();slice++) job.advance(40L);
                Solver.Result win=job.result();
                check(job.finished() && win!=null && win.win && win.planVerified
                        && win.potionsUsed==1 && win.hpLoss==0 && !win.terminal,
                        "later tiers missed the win or cached a partial run");
            } else {
                check(job.paused() && job.tierPaused(0) && live.get(job)==child
                        && job.resume(1000L) && !child.paused(),"lost resumable tier after "+reason);
            }
        }
        check(!World.anyInstalled() && AbstractDungeon.player==p,"budget check leaked state");
    }

    static void run() throws Exception {
        AbstractPlayer p=room(false);
        String[] saved=new String[p.potions.size()];
        for(int i=0;i<saved.length;i++) saved[i]=Limits.potionDirective(i);
        String firstPrice=Limits.potionExpectation(0), secondPrice=Limits.potionExpectation(1);
        int count=0;
        try {
            if(ExecutionCheck.LEGACY) tierBudget();
            p=room(false);
            for(int i=0;i<saved.length;i++) {
                AbstractPotion empty=p.potions.get(i);
                check(empty instanceof PotionSlot,"opening belt occupied");
                for(AbstractPotion b:bottles()) {
                    equip(p,i,b,PotionPolicy.Mode.SMART);
                    runCase(b.ID+"/"+i,true,p.currentHealth,2,-1);
                    count++;
                }
                p.potions.set(i,empty);
                Limits.setPotionDirective(i,saved[i]);
            }
            check(count==17*saved.length,"incomplete item matrix");
            equip(p,0,new StrengthPotion(),PotionPolicy.Mode.DISABLED);
            equip(p,1,new StrengthPotion(),PotionPolicy.Mode.SMART);
            runCase("same ID mixed slots",true,p.currentHealth,2,-1);
            p.currentHealth-=7;
            runCase("wounded without healing",true,p.currentHealth,2,-1);
            p.relics.add(new BurningBlood());
            runCase("wounded with postcombat healing",true,p.currentHealth,2,-1);
            p.currentHealth=p.maxHealth;
            runCase("full with recovery relic",true,p.currentHealth,2,-1);

            p=room(false);
            equip(p,0,new StrengthPotion(),PotionPolicy.Mode.DISABLED);
            equip(p,1,new StrengthPotion(),PotionPolicy.Mode.FORCE);
            runCase("mandatory second copy",false,p.currentHealth,1,1);
            equip(p,0,new FairyPotion(),PotionPolicy.Mode.DISABLED);
            equip(p,1,new BlockPotion(),PotionPolicy.Mode.SMART);
            runCase("passive revival",false,p.currentHealth,2,-1);

            p=room(false);
            AbstractDungeon.getMonsters().monsters.get(0).currentHealth=42;
            equip(p,0,new BlockPotion(),PotionPolicy.Mode.SMART);
            // This historical fixture saves only six HP. Keep its zero-threshold coverage.
            PotionPolicy.setExpectedHp(0,p.potions.get(0).ID,0);
            runCase("delayed block",true,p.currentHealth,3,0,2);
            Limits.setPotionExpectation(0,firstPrice);

            p=room(true);
            int attack=AbstractDungeon.getMonsters().monsters.get(0).getIntentDmg();
            equip(p,0,new BlockPotion(),PotionPolicy.Mode.DISABLED);
            runCase("disabled block control",true,p.currentHealth-attack,2,-1);
            equip(p,0,new BlockPotion(),PotionPolicy.Mode.SMART);
            runCase("prevent damage",true,p.currentHealth,2,0);
            String original=PotionPolicy.cacheTag();
            String block=p.potions.get(0).ID;
            PotionPolicy.setExpectedHp(0,block,attack);
            Limits.resetCache();
            check(PotionPolicy.expectedHp(0,block)==attack && !original.equals(PotionPolicy.cacheTag()),
                    "threshold was not persisted or cache key did not change");
            runCase("exact block threshold",true,p.currentHealth-attack,2,-1);
            PotionPolicy.setExpectedHp(0,block,attack-1);
            Solver.Result savedHp=runCase("above block threshold",true,p.currentHealth,2,0);
            check(savedHp.potionHpSpent==attack-1 && savedHp.hpLoss==0,"price mixed into actual HP");
            equip(p,0,new StrengthPotion(),PotionPolicy.Mode.SMART);
            check(PotionPolicy.expectedHp(0,p.potions.get(0).ID)==9,"stale block threshold");
            runCase("kill before attack",true,p.currentHealth,1,0);
            PotionPolicy.setExpectedHp(0,p.potions.get(0).ID,attack);
            runCase("faster kill at exact threshold",true,p.currentHealth-attack,2,-1);
            equip(p,0,new StrengthPotion(),PotionPolicy.Mode.DISABLED);
            equip(p,1,new StrengthPotion(),PotionPolicy.Mode.SMART);
            runCase("kill with second copy",true,p.currentHealth,1,1);
            // The legacy no-loss probe must miss. The new engine models
            // these drinks directly without handing the room to a beam.
            equip(p,1,new ExplosivePotion(),PotionPolicy.Mode.SMART);
            runCase("explosive fallback",false,p.currentHealth,1,1);
            PotionPolicy.setExpectedHp(1,p.potions.get(1).ID,attack);
            runCase("native threshold tie",false,p.currentHealth-attack,2,-1);
            PotionPolicy.setExpectedHp(1,p.potions.get(1).ID,attack-1);
            runCase("native above threshold",false,p.currentHealth,1,1);
            equip(p,1,new SteroidPotion(),PotionPolicy.Mode.SMART);
            runCase("temporary strength fallback",false,p.currentHealth,1,1);
            equip(p,0,new BlockPotion(),PotionPolicy.Mode.SMART);
            equip(p,1,new StrengthPotion(),PotionPolicy.Mode.SMART);
            runCase("both optional",false,p.currentHealth,1,1);
            equip(p,1,new FirePotion(),PotionPolicy.Mode.SMART);
            runCase("optional live fire",false,p.currentHealth,1,1);
            liveStrength();
        } finally {
            for(int i=0;i<saved.length;i++) Limits.setPotionDirective(i,saved[i]);
            Limits.setPotionExpectation(0,firstPrice);
            Limits.setPotionExpectation(1,secondPrice);
        }
        NativeOptimalityCheck.runBelt();
        Log.info("Optional belt checked SMART="+count+" physicalSlots="+saved.length+
                (ExecutionCheck.LEGACY?" fallback=8":" numeric=true"));
    }
}
