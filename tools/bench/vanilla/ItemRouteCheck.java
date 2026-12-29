package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.helpers.controller.CInputActionSet;
import com.megacrit.cardcrawl.random.Random;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.ItemIndex.Potion;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.reflect.Reflect;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.ItemIndex.Potion.*;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import static sts1solver.search.ItemCheck.*;

/**
 * End-to-end inventory routes using the real entry and independently
 * replaying its bound answer afterwards. Test settings live in the isolated
 * JVM profile created by tools/bench/vanilla/check.ps1.
 *
 * Run check.ps1 -Entry ItemRouteCheck -Compiled -Jar path/to/vanilla.jar.
 */
public final class ItemRouteCheck {
    private ItemRouteCheck() {}
    private static final String FILTER=System.getProperty("vanilla.cases","").toLowerCase();
    private static int passed,failed,won,refused,steps,drinks,prices;
    private static int multi,threeOrMore,turnEnds;
    private static String label;
    private static Throwable first;
    private static final int SLOTS=5;
    private static void check(boolean ok,String why) {
        if(!ok) throw new AssertionError(label+" "+why);
    }
    private static void trial(String name,Runnable run) {
        if(!name.toLowerCase().contains(FILTER)) return;
        label=name;
        for(int i=0;i<SLOTS;i++) {
            Limits.setPotionDirective(i,"");
            Limits.setPotionExpectation(i,"");
        }
        try {
            run.run();
            passed++;
        } catch(AssertionError | Exception e) {
            Log.info("ITEM ROUTE FAILED "+label+" "+e);
            failed++;
            if(first==null) first=e;
        }
    }
    private static void equip(AbstractPlayer p,int slot,Potion potion,String directive,int price) {
        bottle(p,slot,potion);
        Limits.setPotionDirective(slot,potion.id+":"+directive);
        Limits.setPotionExpectation(slot,potion.id+":"+price);
        check(PotionPolicy.modeFor(slot,potion.id).name().equals(directive),"directive not set");
        check(PotionPolicy.expectedHp(slot,potion.id)==price,"estimate not set");
    }
    private static AbstractPlayer start(int seed,int hp) {
        AbstractPlayer p=room(seed,1);
        p.currentHealth=p.maxHealth;
        p.isBloodied=false;
        enemy(0).currentHealth=hp;
        cards(p.hand,"Strike_R","Defend_R");
        cards(p.drawPile,"Defend_R","Strike_R","Defend_R","Strike_R","Strike_R");
        cards(p.discardPile,"Defend_R","Bash","Strike_R");
        // An active item outside the old compact whitelist ensures that
        // these tests exercise the general kernel through QuickSession.
        give(p,MUMMIFIED_HAND);
        return p;
    }
    private static void unchanged(AbstractPlayer p,String digest,String rng) {
        check(!World.anyInstalled() && !Driver.isInstalled() && AbstractDungeon.player==p &&
                digest.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"live state changed");
    }
    private static Solver.Result solve(int hp,int count,int price) {
        boolean victory=hp>=0;
        AbstractPlayer p=AbstractDungeon.player;
        Set<String> required=PotionPolicy.mustUse();
        String live=Digest.ofCurrent(),rng=RngStamp.of();
        World root=World.captureLive();
        QuickSession job=new QuickSession(root,1500L,false);
        Solver.Result observed=null;
        int verified=0;
        for(int i=0;i<4096 && !job.finished() && !job.paused();i++) {
            job.advance(16L);
            Solver.Result next=job.verifiedWinner();
            if(next!=null && next!=observed) {
                check(next.planVerified && Solver.better(next,observed),"unverified or regressed publication");
                observed=next;
                verified++;
            }
            check(!World.anyInstalled() && !Driver.isInstalled(),"leaked replay window");
        }
        unchanged(p,live,rng);
        Solver.Result result=job.result();
        if(Boolean.getBoolean("vanilla.itemTrace") && result!=null) {
            StringBuilder trace=new StringBuilder(label);
            for(Solver.Step step:result.plan)
                trace.append(" ").append(step.action.label).append(" hp=").append(step.hp)
                        .append(" foes=").append(java.util.Arrays.toString(step.monsterHp));
            Log.info("ITEM PLAN "+trace);
        }
        String counters=job.tacticalCounters();
        String diagnostic=job.searchPath()+" "+job.numericStatus()+" "+job.diagnostic()+counters;
        check(job.numericOnly() && job.nodes()==0 && job.workNodes()>0 && result!=null &&
                (job.finished() || job.paused()),"not a numeric decision "+diagnostic);
        check(counters.contains("numericAI=true") && counters.contains(" samples=0 ") &&
                (verified>0)==victory && counters.contains(" attempts="+verified+" rejected=0 ") &&
                counters.endsWith(" published="+verified),"unexpected replay counters "+diagnostic);
        if(!victory) {
            check(!result.win && !result.planVerified && result.plan.isEmpty() && job.verifiedWinner()==null &&
                    !"mismatch".equals(job.numericStatus()) && !"unsupported".equals(job.numericStatus()),
                    "infeasible manual requirement "+diagnostic);
            refused++;
            return result;
        }
        check("verified".equals(job.numericStatus()) && "vanilla".equals(job.searchPath()) &&
                job.verifiedWinner()==result && result.win && result.planVerified && result.lineFinished &&
                !result.forcedUnsatisfied && !result.escaped && !result.plan.isEmpty() &&
                result.plan.get(result.plan.size()-1).endsInVictory(),"unverified "+diagnostic);
        check(result.endHp()==hp && result.potionsUsed==count && result.potionHpSpent==price,
                "expected hp/drinks/price="+hp+"/"+count+"/"+price+" actual="+
                        result.endHp()+"/"+result.potionsUsed+"/"+result.potionHpSpent+" "+diagnostic);
        List<Action> path=new ArrayList<>();
        int charged=0,used=0,ends=0;
        for(Solver.Step step:result.plan) {
            Action action=step.action;
            path.add(action);
            used+=step.passiveUsed; charged+=step.passivePrice;
            if(action.isEndTurn()) ends++;
            if(action.isPotion()) {
                used++;
                charged+=PotionPolicy.cost(action);
                check(PotionPolicy.allowsUse(action.potionSlot,action.cardId),"disabled drink");
            }
        }
        check(used==count && charged==price && PotionPolicy.satisfied(required,path),"directive not met");
        // This second replay is test-only. It has no access to the kernel's
        // stored choice ranks and must succeed with the actual returned plan.
        List<Solver.Step> replay=Solver.replay(World.captureLive(),path);
        unchanged(p,live,rng);
        check(replay.size()==path.size() && Solver.lastReplayFailedAt()<0,"answer replay "+Solver.lastReplayFailure());
        for(int i=0;i<replay.size();i++) {
            Solver.Step a=result.plan.get(i),b=replay.get(i);
            check(a.hp==b.hp && a.turnAfter==b.turnAfter && a.endsInVictory()==b.endsInVictory() &&
                    a.block==b.block && a.energy==b.energy && a.rng.equals(b.rng) &&
                    a.digest.equals(b.digest) &&
                    java.util.Arrays.equals(a.monsterHp,b.monsterHp),"replay diverged at "+i);
        }
        won++; steps+=path.size(); drinks+=used; prices+=charged;
        if(ends>0) multi++;
        if(ends>1) threeOrMore++;
        turnEnds+=ends;
        return result;
    }

    private static void requireTurns(Solver.Result answer,int minimum) {
        int ends=0;
        for(Solver.Step step:answer.plan) if(step.action.isEndTurn()) ends++;
        check(ends>=minimum,"expected at least "+minimum+" end turns, got "+ends);
    }

    private static AbstractPlayer cultist(int seed,int hp) {
        AbstractPlayer p=room(seed,1,0,"exordium.Cultist");
        p.currentHealth=p.maxHealth;
        p.isBloodied=false;
        enemy(0).currentHealth=hp;
        cards(p.hand,"Defend_R","Strike_R","Defend_R");
        cards(p.drawPile);
        cards(p.discardPile);
        give(p,MUMMIFIED_HAND);
        return p;
    }

    /** Import an already equipped inventory at a decision. Opening actions
     * are exercised separately, from an actual room start, by ItemOpeningCheck.
     * A full-HP clear exists: one attack, then attack and defend, then attack.
     * The solver must cross a turn boundary even with the stronger relics. */
    private static void carry() {
        for(Relic relic:Relic.values()) if(relic.registered()) trial("Carry."+relic,()->{
            AbstractPlayer p=cultist(79400+relic.ordinal(),18);
            if(relic!=MUMMIFIED_HAND) give(p,relic);
            requireTurns(solve(p.maxHealth,0,0),1);
        });
    }

    /** Known health targets with a forced enemy phase. These use the
     * solver's actual decisions; there is no scripted plan to follow. */
    private static void encounters() {
        trial("Fight.calendar",()->{
            AbstractPlayer p=cultist(79700,58);
            cards(p.hand);
            give(p,STONE_CALENDAR,4); give(p,MERCURY_HOURGLASS);
            give(p,CAPTAINS_WHEEL,1); give(p,ORICHALCUM);
            requireTurns(solve(80,0,0),4);
        });
        trial("Fight.whirlwind",()->{
            AbstractPlayer p=room(79701,2,0,"exordium.Cultist");
            p.currentHealth=p.maxHealth;
            enemy(0).currentHealth=enemy(1).currentHealth=74;
            cards(p.hand,"Whirlwind"); cards(p.drawPile); cards(p.discardPile);
            give(p,CHEMICAL_X); give(p,PEN_NIB,8); give(p,SHURIKEN,2);
            requireTurns(solve(80,0,0),1);
        });
        trial("Fight.cables",()->{
            AbstractPlayer p=cultist(79702,25);
            p.increaseMaxOrbSlots(3,false);
            cards(p.hand,"Zap");
            give(p,GOLD_PLATED_CABLES); give(p,FROZEN_CORE); give(p,INSERTER,1);
            equip(p,0,FOCUS_POTION,"FORCE",2);
            requireTurns(solve(80,1,0),2);
        });
        trial("Fight.watch",()->{
            AbstractPlayer p=cultist(79703,18);
            cards(p.hand);
            cards(p.drawPile,"Strike_R","Strike_R","Strike_R","Wound","Wound","Wound","Wound","Wound");
            give(p,POCKETWATCH).atBattleStart();
            p.getRelic(POCKETWATCH.id).atTurnStartPostDraw();
            requireTurns(solve(80,0,0),1);
        });
        trial("Fight.branch",()->{
            AbstractPlayer p=cultist(79704,24);
            cards(p.hand,"Dazed","Dazed");
            cards(p.drawPile,"Strike_R");
            cards(AbstractDungeon.srcUncommonCardPool);
            cards(AbstractDungeon.srcRareCardPool);
            cards(AbstractDungeon.srcCommonCardPool,"Strike_R");
            p.powers.add(new com.megacrit.cardcrawl.powers.DarkEmbracePower(p,1));
            give(p,DEAD_BRANCH); give(p,CHARONS_ASHES);
            requireTurns(solve(80,0,0),1);
        });
        trial("Fight.replayMetrics",()->{
            AbstractPlayer p=start(79705,12);
            ReplayStats stats=ReplayStats.begin();
            try {
                p.currentBlock=7;
                p.damage(new com.megacrit.cardcrawl.cards.DamageInfo(enemy(0),3));
                p.damage(new com.megacrit.cardcrawl.cards.DamageInfo(enemy(0),6));
                enemy(0).damage(new com.megacrit.cardcrawl.cards.DamageInfo(p,4));
                enemy(0).damage(new com.megacrit.cardcrawl.cards.DamageInfo(p,5));
                Solver.Step step=new Solver.Step(Action.endTurn(),"",1,p.currentHealth,0,0,null,null,null);
                stats.finish(step);
                check(step.damagePrevented==7 && step.damageDealt==9,
                        "Unexpected hit totals "+step.damagePrevented+"/"+step.damageDealt);
            } finally { ReplayStats.clear(); }
        });
        trial("Fight.specimen",()->{
            AbstractPlayer p=room(79705,2,0,"exordium.Cultist");
            p.currentHealth=p.maxHealth;
            enemy(0).currentHealth=8; enemy(1).currentHealth=25;
            cards(p.hand,"Catalyst"); cards(p.drawPile); cards(p.discardPile);
            give(p,SNECKO_SKULL); give(p,THE_SPECIMEN); give(p,GREMLIN_HORN); give(p,ORICHALCUM);
            equip(p,0,POISON_POTION,"FORCE",3);
            requireTurns(solve(80,1,0),3);
        });
        for(boolean rod:new boolean[]{false,true}) trial("Fight.torii."+rod,()->{
            AbstractPlayer p=start(79706,12);
            cards(p.drawPile); cards(p.discardPile);
            p.hand.group.get(1).upgrade();
            give(p,TORII);
            if(rod) give(p,TUNGSTEN_ROD);
            requireTurns(solve(rod?80:79,0,0),1);
        });
        trial("Fight.skull",()->{
            // Hemokinesis snapshots damage before the HP loss. The next
            // Strike gets +3. Heal before the final 6-damage Strike.
            AbstractPlayer p=cultist(79707,30);
            cards(p.hand,"Hemokinesis","Strike_R");
            p.currentHealth=42;
            give(p,RED_SKULL); give(p,MAGIC_FLOWER); give(p,SACRED_BARK);
            equip(p,0,BLOOD_POTION,"FORCE",7);
            requireTurns(solve(80,1,0),1);
        });
        trial("Fight.skullDelay",()->{
            // Healing removes Strength. Let the Cultist cross the half-HP
            // threshold, deal 18, then heal before the final 15 damage.
            AbstractPlayer p=cultist(79707,33);
            cards(p.hand,"Hemokinesis");
            p.currentHealth=42;
            give(p,RED_SKULL); give(p,MAGIC_FLOWER); give(p,SACRED_BARK);
            equip(p,0,BLOOD_POTION,"FORCE",7);
            requireTurns(solve(71,1,0),2);
        });
        trial("Fight.queue",()->{
            AbstractPlayer p=cultist(79708,24);
            cards(p.hand); cards(p.drawPile,"Strike_R","Strike_R");
            cards(p.discardPile,"Strike_R","Strike_R","Defend_R","Strike_R","Strike_R","Strike_R");
            EnergyPanel.totalCount=0;
            give(p,MELANGE); give(p,ABACUS); give(p,SUNDIAL,0); give(p,INK_BOTTLE,9);
            equip(p,0,DISTILLED_CHAOS_POTION,"FORCE",3);
            requireTurns(solve(80,1,0),1);
        });
        for(boolean fairy:new boolean[]{false,true}) trial("Fight.revive."+fairy,()->{
            AbstractPlayer p=start(79709,6);
            p.currentHealth=1;
            p.isBloodied=true;
            cards(p.hand); cards(p.drawPile,"Strike_R"); cards(p.discardPile);
            give(p,LIZARD_TAIL,-1); give(p,MAGIC_FLOWER); give(p,SACRED_BARK);
            if(fairy) equip(p,0,FAIRY_POTION,"DISABLED",9);
            requireTurns(solve(fairy?72:60,1,fairy?9:18),1);
        });
        for(int hp:new int[]{40,54}) trial("Fight.hand."+hp,()->{
            // The discounted Bash does not trigger Necronomicon. The next
            // turn's full-cost Bash hits a vulnerable Cultist twice.
            AbstractPlayer p=cultist(79710,hp);
            cards(p.hand,"Bash","Inflame");
            EnergyPanel.totalCount=1;
            give(p,NECRONOMICON).atTurnStart();
            requireTurns(solve(hp==40?80:74,0,0),hp==40?1:2);
        });
        trial("Fight.noBook",()->{
            AbstractPlayer p=cultist(79710,40);
            cards(p.hand,"Bash","Inflame");
            EnergyPanel.totalCount=1;
            requireTurns(solve(74,0,0),2);
        });
        trial("Fight.evolve",()->{
            AbstractPlayer p=cultist(79711,36);
            cards(p.hand); cards(p.drawPile,"Wound");
            cards(p.discardPile,"Wound","Wound","Dazed","Dazed","Dazed");
            p.powers.add(new com.megacrit.cardcrawl.powers.EvolvePower(p,1));
            p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            give(p,MELANGE); give(p,ABACUS);
            requireTurns(solve(80,0,0),1);
        });
    }

    private static void requireDrinks(Solver.Result answer,Potion... ordered) {
        int index=0;
        for(Solver.Step step:answer.plan) if(step.action.isPotion()) {
            check(index<ordered.length && step.action.cardId.equals(ordered[index].id),"wrong order at "+index);
            index++;
        }
        check(index==ordered.length,"missing drink");
    }

    private static void fireStream(int count) {
        ItemBeltCheck.pool(false);
        for(long seed=120;seed<1000;seed++) {
            Random r=new Random(seed);
            int drawn=0;
            while(drawn<count && r.random(99)<PotionHelper.POTION_COMMON_CHANCE) {
                r.random(2);
                while(r.random(2)!=0) { /* advance to the single common entry */ }
                drawn++;
            }
            if(drawn==count) { AbstractDungeon.potionRng=new Random(seed); return; }
        }
        throw new AssertionError("no common potion stream");
    }

    private static void recipes() {
        for(boolean bark:new boolean[]{false,true}) {
            trial("Recipe.fairy."+bark,()->{
                AbstractPlayer p=start(79800,6);
                p.currentHealth=1; p.isBloodied=true;
                cards(p.hand,"Venomology","Bloodletting","Strike_R");
                cards(p.drawPile); cards(p.discardPile);
                EnergyPanel.totalCount=1;
                give(p,MAGIC_FLOWER);
                if(bark) give(p,SACRED_BARK);
                ItemBeltCheck.pool(true);
                Solver.Result r=solve(bark?72:36,1,18);
                check(r.plan.get(0).action.cardId.equals("Venomology"),"did not brew the fairy");
            });
            trial("Recipe.fire."+bark,()->{
                AbstractPlayer p=start(79801,bark?40:20);
                p.currentHealth=1; p.isBloodied=true;
                cards(p.hand,"Venomology");
                cards(p.drawPile); cards(p.discardPile);
                if(bark) give(p,SACRED_BARK);
                equip(p,0,FIRE_POTION,"DISABLED",1);
                Limits.setPotionExpectation(1,FIRE_POTION.id+":3");
                fireStream(1);
                Solver.Result r=solve(1,1,3);
                requireDrinks(r,FIRE_POTION);
                check(r.plan.get(1).action.potionSlot==1,"used the disabled copy");
            });
        }
        for(boolean duplicate:new boolean[]{true,false}) trial("Recipe.refill."+duplicate,()->{
            int count=duplicate?2:3;
            AbstractPlayer p=room(79802,count);
            p.currentHealth=1; p.isBloodied=true;
            cards(p.hand); cards(p.drawPile); cards(p.discardPile);
            if(duplicate) cards(p.hand,"Venomology");
            give(p,SACRED_BARK); give(p,MUMMIFIED_HAND);
            for(int i=0;i<count;i++) {
                enemy(i).currentHealth=40;
                Limits.setPotionExpectation(i,FIRE_POTION.id+":"+(1+i));
            }
            Potion initial=duplicate?DUPLICATION_POTION:ENTROPIC_BREW;
            equip(p,0,initial,"FORCE",0);
            Limits.setPotionExpectation(0,FIRE_POTION.id+":1");
            fireStream(count);
            Solver.Result r=solve(1,count+1,count*(count+1)/2);
            check(initial.id.equals(r.plan.get(0).action.cardId),"wrong first drink");
            int targets=0,slots=0;
            for(Solver.Step step:r.plan) if(FIRE_POTION.id.equals(step.action.cardId)) {
                targets|=1<<step.action.targetIndex;
                slots|=1<<step.action.potionSlot;
            }
            check(targets==(1<<count)-1 && slots==targets,"did not bind all new slots and targets");
        });
        trial("Recipe.forge",()->{
            AbstractPlayer p=start(79803,10);
            p.currentHealth=1; p.isBloodied=true;
            cards(p.hand); cards(p.drawPile); cards(p.discardPile,"Bash");
            EnergyPanel.totalCount=0;
            equip(p,0,BLESSING_OF_THE_FORGE,"FORCE",2);
            equip(p,1,LIQUID_MEMORIES,"FORCE",2);
            requireDrinks(solve(1,2,0),LIQUID_MEMORIES,BLESSING_OF_THE_FORGE);
        });
        trial("Recipe.preserve",()->{
            AbstractPlayer p=cultist(79804,22);
            p.currentHealth=1; p.isBloodied=true;
            cards(p.hand,"Strike_R");
            equip(p,0,STEROID_POTION,"FORCE",2);
            equip(p,1,ANCIENT_POTION,"FORCE",2);
            Solver.Result r=solve(1,2,0);
            requireTurns(r,1);
            // Both orders work. Artifact can block the delayed effect or
            // the actual loss of Strength at the turn boundary.
            int used=0;
            for(Solver.Step step:r.plan) {
                if(step.action.isEndTurn()) break;
                if(step.action.isPotion()) used|=1<<step.action.potionSlot;
            }
            check(used==3,"failed to preserve Strength on turn one");
        });
        trial("Recipe.chaos",()->{
            AbstractPlayer p=start(79805,15);
            p.currentHealth=79;
            cards(p.hand); cards(p.drawPile,"Hemokinesis"); cards(p.discardPile);
            give(p,TOY_ORNITHOPTER);
            equip(p,0,DISTILLED_CHAOS_POTION,"FORCE",2);
            requireDrinks(solve(78,1,0),DISTILLED_CHAOS_POTION);
        });
        trial("Recipe.targets",()->{
            AbstractPlayer p=room(79806,2);
            p.currentHealth=1; p.isBloodied=true;
            enemy(0).currentHealth=12; enemy(1).currentHealth=20;
            cards(p.hand,"Strike_R"); cards(p.drawPile); cards(p.discardPile);
            give(p,MUMMIFIED_HAND); give(p,CHAMPIONS_BELT);
            equip(p,0,FIRE_POTION,"FORCE",2);
            equip(p,1,FEAR_POTION,"FORCE",2);
            equip(p,2,STRENGTH_POTION,"FORCE",2);
            Solver.Result r=solve(1,3,0);
            for(Solver.Step step:r.plan) if(step.action.isPotion()) {
                int slot=step.action.potionSlot;
                check(step.action.targetIndex==(slot==0?1:slot==1?0:-1),"swapped targets");
            }
        });
    }

    private static void required(Potion type) {
        AbstractPlayer p=start(79000+type.ordinal(),6);
        int hp=p.maxHealth;
        if(type==BLOOD_POTION) p.currentHealth=hp-16;
        if(type==FRUIT_JUICE) hp+=5;
        if(type==ESSENCE_OF_DARKNESS || type==POTION_OF_CAPACITY) p.increaseMaxOrbSlots(3,false);
        boolean impossible=type==SMOKE_BOMB || type==FAIRY_POTION;
        if(impossible) {
            p.currentHealth=1;
            p.isBloodied=true;
            cards(p.drawPile);
            cards(p.discardPile);
            cards(p.hand,"Strike_R");
        }
        equip(p,1,type,"FORCE",7);
        Solver.Result result=solve(impossible?-1:hp,1,0);
        if(!impossible) {
            boolean match=false;
            for(Solver.Step step:result.plan) {
                Action a=step.action;
                if(a.isPotion() && a.potionSlot==1 && type.id.equals(a.cardId)) {
                    check(a.targetIndex==(type.targeted?0:-1),"wrong potion target");
                    match=true;
                }
            }
            check(match,"selected another bottle");
        }
    }
    private static void extras() {
        trial("Route.fairyAutomatic",()->{
            AbstractPlayer p=start(79100,6);
            p.currentHealth=1;
            p.isBloodied=true;
            EnergyPanel.totalCount=0;
            cards(p.hand,"Bloodletting","Strike_R");
            equip(p,0,FAIRY_POTION,"DISABLED",9);
            solve(24,1,9);
        });
        trial("Route.dualForce",()->{
            AbstractPlayer p=start(79101,40);
            cards(p.hand);
            equip(p,0,FIRE_POTION,"FORCE",7);
            equip(p,1,FIRE_POTION,"DISABLED",7);
            equip(p,2,FIRE_POTION,"FORCE",7);
            solve(80,2,0);
        });
        for(int price:new int[]{15,16,17}) trial("Route.smartBlood."+price,()->{
            AbstractPlayer p=start(79102,6);
            p.currentHealth=64;
            equip(p,0,BLOOD_POTION,"SMART",price);
            solve(price<16?80:64,price<16?1:0,price<16?price:0);
        });
        trial("Route.disabled",()->{
            AbstractPlayer p=start(79103,6);
            p.currentHealth=64;
            equip(p,0,BLOOD_POTION,"DISABLED",0);
            solve(64,0,0);
        });
        trial("Route.ornithopter",()->{
            AbstractPlayer p=start(79104,20);
            p.currentHealth=72;
            give(p,MAGIC_FLOWER);
            give(p,TOY_ORNITHOPTER);
            equip(p,0,FIRE_POTION,"SMART",3);
            solve(80,1,3);
        });
        trial("Route.bark",()->{
            AbstractPlayer p=start(79105,40);
            give(p,SACRED_BARK);
            equip(p,0,FIRE_POTION,"FORCE",3);
            solve(80,1,0);
        });
    }
    private static AbstractPlayer lethal(Potion type,int hp,int energy,String... hand) {
        AbstractPlayer p=start(79200+type.ordinal(),hp);
        cards(p.hand,hand);
        cards(p.drawPile);
        cards(p.discardPile);
        p.currentHealth=1;
        p.isBloodied=true;
        EnergyPanel.totalCount=energy;
        equip(p,0,type,"FORCE",7);
        return p;
    }
    private static void choice(Potion potion,String pick) {
        Solver.Result win=solve(1,1,0);
        for(Solver.Step step:win.plan) {
            Action a=step.action;
            if(a.isPotion() && potion.id.equals(a.cardId)) {
                check(a.choice!=null && a.choice.contains(pick),"expected "+pick+" chosen="+a.choice);
                return;
            }
        }
        throw new AssertionError("missing "+potion);
    }
    private static void decisions() {
        trial("Choose.attack",()->{
            lethal(ATTACK_POTION,8,0);
            cards(AbstractDungeon.srcCommonCardPool,"Body Slam","Cleave","Iron Wave");
            cards(AbstractDungeon.srcUncommonCardPool);
            cards(AbstractDungeon.srcRareCardPool);
            choice(ATTACK_POTION,"Cleave");
        });
        trial("Choose.skill",()->{
            lethal(SKILL_POTION,8,1,"Strike_R");
            cards(AbstractDungeon.srcCommonCardPool,"Flex","Defend_R","Shrug It Off");
            cards(AbstractDungeon.srcUncommonCardPool);
            cards(AbstractDungeon.srcRareCardPool);
            choice(SKILL_POTION,"Flex");
        });
        trial("Choose.power",()->{
            lethal(POWER_POTION,8,0,"Strike_R");
            cards(AbstractDungeon.srcCommonCardPool);
            cards(AbstractDungeon.srcUncommonCardPool,"Inflame","Metallicize");
            cards(AbstractDungeon.srcRareCardPool,"Demon Form");
            choice(POWER_POTION,"Inflame");
        });
        trial("Choose.colorless",()->{
            lethal(COLORLESS_POTION,8,0);
            cards(AbstractDungeon.srcColorlessCardPool,"Blind","Dramatic Entrance","Panacea");
            choice(COLORLESS_POTION,"Dramatic Entrance");
        });
        trial("Choose.liquid",()->{
            AbstractPlayer p=lethal(LIQUID_MEMORIES,8,0);
            cards(p.discardPile,"Wound","Bash","Defend_R");
            choice(LIQUID_MEMORIES,"Bash");
        });
        trial("Choose.stance",()->{
            lethal(STANCE_POTION,12,1,"Strike_R");
            choice(STANCE_POTION,"Wrath");
        });
        trial("Choose.gambler",()->{
            AbstractPlayer p=lethal(GAMBLERS_BREW,6,0,"Tactician","Wound");
            cards(p.drawPile,"Strike_R");
            choice(GAMBLERS_BREW,"Tactician");
        });
        trial("Choose.elixir",()->{
            AbstractPlayer p=lethal(ELIXIR,9,0,"Wound","Dazed","Burn");
            give(p,CHARONS_ASHES);
            choice(ELIXIR,"Burn");
        });
    }
    private static void combinations() {
        trial("Chain.bottled",()->{
            lethal(BOTTLED_MIRACLE,6,0,"Strike_R");
            solve(1,1,0);
        });
        trial("Chain.cunning",()->{
            lethal(CUNNING_POTION,18,0);
            solve(1,1,0);
        });
        trial("Chain.poison",()->{
            AbstractPlayer p=lethal(POISON_POTION,15,1,"Catalyst");
            give(p,SNECKO_SKULL);
            solve(1,1,0);
        });
        trial("Chain.copy",()->{
            AbstractPlayer p=lethal(DUPLICATION_POTION,32,2,"Bash");
            give(p,NECRONOMICON).atTurnStart();
            solve(1,1,0);
        });
        trial("Chain.shortdraw",()->{
            AbstractPlayer p=lethal(SWIFT_POTION,8,0);
            cards(p.drawPile,"Defend_R");
            cards(p.discardPile,"Bash");
            give(p,SUNDIAL,1);
            solve(1,1,0);
        });
        trial("Chain.upgrade",()->{
            AbstractPlayer p=start(79310,21);
            cards(p.hand);
            cards(p.drawPile,"Strike_R","Strike_R","Strike_R","Strike_R","Strike_R");
            cards(p.discardPile);
            p.currentHealth=6;
            p.isBloodied=true;
            give(p,WARPED_TONGS);
            give(p,ORICHALCUM);
            solve(1,0,0);
        });
        for(int price:new int[]{10,11,12}) trial("Chain.block."+price,()->{
            AbstractPlayer p=start(79320,6);
            cards(p.hand);
            equip(p,0,BLOCK_POTION,"SMART",price);
            solve(price<11?80:69,price<11?1:0,price<11?price:0);
        });
        trial("Chain.refill",()->{
            AbstractPlayer p=lethal(ENTROPIC_BREW,20,0);
            equip(p,1,FIRE_POTION,"DISABLED",0);
            equip(p,2,FIRE_POTION,"DISABLED",0);
            Limits.setPotionExpectation(0,FIRE_POTION.id+":4");
            PotionHelper.potions=new ArrayList<>(java.util.Arrays.asList(FIRE_POTION.id,REGEN_POTION.id,FAIRY_POTION.id));
            long seed=914L;
            while(new Random(seed).random(99)>=PotionHelper.POTION_COMMON_CHANCE) seed++;
            AbstractDungeon.potionRng=new Random(seed);
            Solver.Result result=solve(1,2,4);
            check(result.plan.size()==2 && result.plan.get(1).action.potionSlot==0,"replacement slot");
        });
    }
    private static void supply() {
        for(boolean bark:new boolean[]{false,true}) {
            for(boolean blocked:new boolean[]{false,true}) trial("Supply.belt."+bark+"."+blocked,()->{
                AbstractPlayer p=start(79830,bark?60:30);
                p.currentHealth=1; p.isBloodied=true;
                cards(p.hand); cards(p.drawPile); cards(p.discardPile);
                give(p,POTION_BELT).onEquip();
                check(p.potions.size()==5 && p.potionSlots==5,"belt expansion");
                if(bark) give(p,SACRED_BARK);
                if(blocked) give(p,SOZU);
                for(int i=0;i<3;i++) equip(p,i,FIRE_POTION,"DISABLED",0);
                equip(p,3,ENTROPIC_BREW,"FORCE",0);
                equip(p,4,EXPLOSIVE_POTION,"FORCE",0);
                Limits.setPotionExpectation(3,FIRE_POTION.id+":2");
                Limits.setPotionExpectation(4,FIRE_POTION.id+":5");
                fireStream(2);
                Solver.Result r=solve(blocked?-1:1,3,2);
                if(!blocked) {
                    int slots=0;
                    for(Solver.Step step:r.plan) {
                        Action a=step.action;
                        if(!a.isPotion()) continue;
                        slots|=1<<a.potionSlot;
                        if(a.cardId.equals(FIRE_POTION.id)) check(a.potionSlot==3,"wrong generated price");
                    }
                    check(slots==24,"missing expanded slots");
                }
            });
            for(boolean force:new boolean[]{false,true}) trial("Supply.fairy."+bark+"."+force,()->{
                AbstractPlayer p=start(79831,bark?40:20);
                p.currentHealth=1; p.isBloodied=true;
                cards(p.hand,"Bloodletting","Venomology");
                cards(p.drawPile); cards(p.discardPile);
                EnergyPanel.totalCount=0;
                if(bark) give(p,SACRED_BARK);
                equip(p,0,FAIRY_POTION,force?"FORCE":"DISABLED",0);
                Limits.setPotionExpectation(0,FIRE_POTION.id+":3");
                fireStream(1);
                // A different bottle in the same physical slot must not
                // discharge an unmet manual requirement on an auto-Fairy.
                Solver.Result r=solve(force?-1:bark?48:24,2,21);
                if(!force) {
                    requireDrinks(r,FIRE_POTION);
                    check(r.plan.get(r.plan.size()-1).action.potionSlot==0,"wrong replacement");
                }
            });
        }
    }

    private static void pending() {
        CInputActionSet.load();
        Relic[][] sets={
            {TOOLBOX, GAMBLING_CHIP, WARPED_TONGS},
            {GAMBLING_CHIP, TOOLBOX, WARPED_TONGS},
            {WARPED_TONGS, GAMBLING_CHIP, TOOLBOX},
            {TOOLBOX, PURE_WATER, BAG_OF_MARBLES, ANCHOR},
            {TOOLBOX, NINJA_SCROLL, GAMBLING_CHIP},
            {GAMBLING_CHIP, BAG_OF_PREPARATION, WARPED_TONGS, TINGSHA, TOUGH_BANDAGES},
            {TOOLBOX, MUTAGENIC_STRENGTH, CLOCKWORK_SOUVENIR, LANTERN},
            {CLOCKWORK_SOUVENIR, TOOLBOX, MUTAGENIC_STRENGTH, LANTERN},
            {TOOLBOX, BAG_OF_PREPARATION, NINJA_SCROLL, HOLY_WATER},
            {TOOLBOX, ENCHIRIDION, BAG_OF_PREPARATION},
            {ENCHIRIDION, TOOLBOX, SNECKO_EYE},
            {TOOLBOX, SNECKO_EYE, WARPED_TONGS},
            {TOOLBOX, SNECKO_EYE, GAMBLING_CHIP},
            {GAMBLING_CHIP, TOOLBOX, HOVERING_KITE, TINGSHA, TOUGH_BANDAGES},
            {TOOLBOX, CRACKED_CORE, NUCLEAR_BATTERY, SYMBIOTIC_VIRUS},
            {RUNIC_CAPACITOR, CRACKED_CORE, NUCLEAR_BATTERY, SYMBIOTIC_VIRUS, TOOLBOX},
            {TOOLBOX, MERCURY_HOURGLASS, PHILOSOPHER_STONE, BRIMSTONE},
            {MERCURY_HOURGLASS, TOOLBOX, BAG_OF_MARBLES, PAPER_FROG},
            {TOOLBOX, DAMARU, TEARDROP_LOCKET, PURE_WATER},
            {TEARDROP_LOCKET, TOOLBOX, HOLY_WATER, NINJA_SCROLL},
            {TOOLBOX, FOSSILIZED_HELIX, AKABEKO, BRONZE_SCALES, ODDLY_SMOOTH_STONE},
            {TOOLBOX, RED_SKULL, DU_VU_DOLL, VAJRA, ORANGE_PELLETS, THREAD_AND_NEEDLE},
            {RED_SKULL, TOOLBOX, MERCURY_HOURGLASS},
            {TOOLBOX, SNECKO_EYE, CLOCKWORK_SOUVENIR, MUTAGENIC_STRENGTH},
            {CLOCKWORK_SOUVENIR, SNECKO_EYE, MUTAGENIC_STRENGTH, TOOLBOX}
        };
        for(Relic[] set:sets) trial("Picker."+java.util.Arrays.toString(set),()->{
            Synthetic.Spec spec=new Synthetic.Spec();
            spec.seed=85223;
            spec.deck=new String[]{"Strike_R","Strike_R","Strike_R","Strike_R",
                    "Strike_R","Strike_R","Strike_R","Strike_R"};
            if(java.util.Arrays.asList(set).contains(CRACKED_CORE)) {
                spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
                java.util.Arrays.fill(spec.deck,"Strike_B");
            }
            if(java.util.Arrays.asList(set).contains(TEARDROP_LOCKET)) {
                spec.playerClass="com.megacrit.cardcrawl.characters.Watcher";
                java.util.Arrays.fill(spec.deck,"Strike_P");
            }
            spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
            spec.relics=new String[set.length+1];
            spec.relics[0]=MUMMIFIED_HAND.id;
            for(int i=0;i<set.length;i++) spec.relics[i+1]=set[i].id;
            pools();
            AbstractPlayer p=ItemOpeningCheck.pending(spec);
            if(set[0]==RED_SKULL) {
                p.currentHealth=p.maxHealth/2;
                p.isBloodied=true;
            }
            PotionHelper.potions=new ArrayList<>();
            PotionHelper.initialize(p.chosenClass);
            equip(p,1,FIRE_POTION,"FORCE",5);
            enemy(0).currentHealth=26;
            Gameplay.tick();
            if(Boolean.getBoolean("vanilla.itemTrace")) {
                StringBuilder queue=new StringBuilder(label);
                for(com.megacrit.cardcrawl.actions.AbstractGameAction a:AbstractDungeon.actionManager.actions) {
                    Class<?> type=a.getClass();
                    queue.append(' ').append(type.getSimpleName()).append('(').append(a.amount).append(')');
                    if(type==com.megacrit.cardcrawl.actions.animations.VFXAction.class)
                        queue.append('/').append(Reflect.get(type,"effect",a).getClass().getName());
                    if(type==com.megacrit.cardcrawl.actions.defect.ChannelAction.class)
                        queue.append('/').append(Reflect.get(type,"orbType",a).getClass().getSimpleName())
                                .append('/').append(Reflect.get(type,"autoEvoke",a));
                }
                Log.info("ITEM QUEUE "+queue);
            }
            Solver.Result r=solve(p.currentHealth,1,0);
            check(r.plan.get(0).action.isSelection(),"missing opening selection");
            requireDrinks(r,FIRE_POTION);
        });
        Gameplay.reset();
    }

    private static AbstractCard twins(CardGroup pile,boolean right) {
        cards(pile,"Strike_R","Wound","Strike_R");
        AbstractCard left=pile.group.get(0),other=pile.group.get(2);
        other.uuid=left.uuid;
        return right?other:left;
    }
    private static void execution() {
        for(boolean quick:new boolean[]{true,false}) trial("Execute.move."+quick,()->{
            boolean previous=Settings.FAST_HAND_CONF;
            try {
                Settings.FAST_HAND_CONF=quick;
                AbstractPlayer p=room(81906,1,0,"exordium.JawWorm","TheSilent");
                enemy(0).currentHealth=25;
                p.currentHealth=1; p.isBloodied=true;
                give(p,MUMMIFIED_HAND);
                cards(p.hand,"Prepared","All Out Attack","Wound","Predator","Tactician");
                p.hand.group.get(0).upgrade();
                cards(p.drawPile,"Tactician","Tactician"); cards(p.discardPile);
                for(AbstractCard card:p.drawPile.group) card.uuid=p.hand.group.get(4).uuid;
                EnergyPanel.totalCount=0;
                long seed=1;
                while(new Random(seed).random(2)!=0) seed++;
                AbstractDungeon.cardRandomRng=new Random(seed);
                Gameplay.tick();
                Solver.Result r=solve(1,0,0);
                Action first=r.plan.get(0).action;
                check(first.choice.equals("Tactician,Tactician") && !first.movedPrints.isEmpty(),
                        "missing reorder and duplicate discard");
                ItemExecutionCheck.execute(label,r);
            } finally { Settings.FAST_HAND_CONF=previous; }
        });
        for(boolean pain:new boolean[]{true,false}) trial("Execute.triple."+pain,()->{
            AbstractPlayer p=ItemBeltCheck.tripleRoot(pain,false);
            equip(p,1,FAIRY_POTION,"DISABLED",7);
            equip(p,4,FAIRY_POTION,"DISABLED",7);
            Gameplay.tick();
            Solver.Result r=pain?solve(4,3,32):solve(2,2,14);
            ItemExecutionCheck.execute(label,r);
            check(p.getRelic(LIZARD_TAIL.id).counter==(pain?-2:-1),"Wrong Tail use");
        });
        for(boolean right:new boolean[]{false,true}) {
            for(boolean free:new boolean[]{false,true}) trial("Execute.twins."+right+"."+free,()->{
                AbstractPlayer p=start(81901,free?6:9);
                p.currentHealth=1; p.isBloodied=true;
                AbstractCard winner=twins(p.hand,right);
                if(free) winner.setCostForTurn(0); else winner.upgrade();
                cards(p.drawPile); cards(p.discardPile);
                EnergyPanel.totalCount=free?0:1;
                Gameplay.tick();
                Solver.Result r=solve(1,0,0);
                check(r.plan.size()==1 && Gameplay.liveCardFor(r.plan.get(0).action)==winner,
                        "wrong shared-UUID copy");
                ItemExecutionCheck.execute(label,r);
            });
            trial("Execute.memory."+right,()->{
                AbstractPlayer p=start(81902,9);
                p.currentHealth=1; p.isBloodied=true;
                cards(p.hand); cards(p.drawPile);
                twins(p.discardPile,right).upgrade();
                EnergyPanel.totalCount=0;
                equip(p,1,LIQUID_MEMORIES,"FORCE",4);
                Gameplay.tick();
                Solver.Result r=solve(1,1,0);
                check("GRID".equals(r.plan.get(0).action.screenKinds),"missing physical picker");
                ItemExecutionCheck.execute(label,r);
            });
            trial("Execute.gamble."+right,()->{
                AbstractPlayer p=start(81903,9);
                p.currentHealth=1; p.isBloodied=true;
                cards(p.hand,"Strike_R","Strike_R");
                p.hand.group.get(1).uuid=p.hand.group.get(0).uuid;
                p.hand.group.get(right?1:0).setCostForTurn(0);
                cards(p.drawPile,"Wound","Wound"); cards(p.discardPile);
                give(p,TINGSHA);
                EnergyPanel.totalCount=0;
                equip(p,2,GAMBLERS_BREW,"FORCE",0);
                Gameplay.tick();
                Solver.Result r=solve(1,1,0);
                requireDrinks(r,GAMBLERS_BREW);
                ItemExecutionCheck.execute(label,r);
            });
        }
        for(boolean bark:new boolean[]{false,true}) trial("Execute.rebrew."+bark,()->{
            AbstractPlayer p=cultist(81904,bark?80:40);
            p.currentHealth=1; p.isBloodied=true;
            cards(p.hand,"Bloodletting","Venomology");
            cards(p.drawPile,"Exhume");
            if(bark) give(p,SACRED_BARK);
            EnergyPanel.totalCount=0;
            equip(p,0,FAIRY_POTION,"DISABLED",0);
            equip(p,1,FIRE_POTION,"DISABLED",0);
            equip(p,2,FIRE_POTION,"DISABLED",0);
            Limits.setPotionExpectation(0,FIRE_POTION.id+":2");
            fireStream(2);
            Gameplay.tick();
            Solver.Result r=solve(bark?48:24,3,22);
            requireTurns(r,1);
            requireDrinks(r,FIRE_POTION,FIRE_POTION);
            for(Solver.Step step:r.plan) if(step.action.isPotion())
                check(step.action.potionSlot==0,"drank a disabled copy");
            ItemExecutionCheck.execute(label,r);
        });
    }

    // Settle the selected route in a disposable game world. Run the real
    // onVictory callbacks independently of either HP projection.
    private static void checkSettlement(Solver.Result result,int expected) {
        World copy=World.captureLive().fork();
        copy.install();
        try {
            for(Solver.Step step:result.plan) {
                Legal.applyOrRefuse(step.action);
                Solver.answerForReplay(step.action);
            }
            AbstractPlayer player=AbstractDungeon.player;
            check(player.currentHealth==result.endHp(),"combat HP changed on replay");
            if(player.hasRelic(MEAT_ON_THE_BONE.id)) player.getRelic(MEAT_ON_THE_BONE.id).onTrigger();
            player.onVictory();
            check(player.currentHealth==expected && expected==result.startHp-Solver.netValueOf(result),
                    "actual victory HP "+player.currentHealth+" vs expected "+expected);
        } finally { copy.uninstall(); }
    }

    private static void rewards() {
        for(int price:new int[]{10,11,12}) trial("Reward.bone."+price,()->{
            AbstractPlayer p=start(79820,6);
            p.currentHealth=51;
            cards(p.hand);
            cards(p.drawPile,"Strike_R");
            cards(p.discardPile);
            give(p,BURNING_BLOOD);
            give(p,MEAT_ON_THE_BONE);
            equip(p,0,BLOCK_POTION,"SMART",price);
            // Drinking ends at 51+6=57. Taking the hit ends at 40+12+6=58.
            Solver.Result r=solve(40,0,0);
            requireTurns(r,1);
            checkSettlement(r,58);
            check(r.hpLoss==11 && Solver.netOf(r)==0 && Solver.netValueOf(r)==-7,
                    "expected 11 combat damage and 7 net healing");
            sts1solver.ui.RouteMetrics summary=sts1solver.ui.RouteMetrics.replay(r,40);
            check(summary.endHp==58 && summary.loss==-7 && summary.budget().contains("HP 变化 -11 / +7"),
                    "wrong half-HP summary: "+summary.budget());
        });
        for(boolean bloom:new boolean[]{false,true}) trial("Reward.reaper."+bloom,()->{
            AbstractPlayer p=start(79821,4);
            p.currentHealth=40; p.isBloodied=true;
            cards(p.hand,"Reaper");
            cards(p.drawPile); cards(p.discardPile);
            give(p,BLACK_BLOOD); give(p,MEAT_ON_THE_BONE);
            give(p,MAGIC_FLOWER); give(p,FACE_OF_CLERIC);
            if(bloom) give(p,MARK_OF_THE_BLOOM);
            // Immediate Reaper ends at 46+18+2=66. After taking 11, Reaper
            // ends at 35 and Meat also fires, giving 35+18+18+2=73.
            Solver.Result r=solve(bloom?40:35,0,0);
            checkSettlement(r,bloom?40:73);
            check(Solver.netValueOf(r)==(bloom?0:-33) && Solver.netOf(r)==0,
                    "lost signed healing on the killing blow");
            sts1solver.ui.RouteMetrics summary=sts1solver.ui.RouteMetrics.replay(r);
            check(summary.endHp==(bloom?40:73) && summary.loss==40-summary.endHp,
                    "killing blow, relics or Bloom counted incorrectly: "+summary.budget());
        });
    }

    private static void gold() {
        // Report 20261227-231057. Use the logged piles, HP and opening intent.
        // The report omits stream words and relic counters. Fix the Madness
        // draw to the observed Wish pick and use synthetic streams thereafter.
        trial("Gold.giantHead",()->{
            AbstractPlayer p=room(79902,1,12,"beyond.GiantHead","Watcher");
            p.maxHealth=84; p.currentHealth=58; p.isBloodied=false;
            enemy(0).maxHealth=enemy(0).currentHealth=520;
            enemy(0).setMove((byte)1,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.DEBUFF);
            enemy(0).createIntent();
            enemy(0).moveHistory.clear(); enemy(0).moveHistory.add((byte)1);
            if(!enemy(0).hasPower("Slow")) enemy(0).powers.add(new com.megacrit.cardcrawl.powers.SlowPower(enemy(0),0));
            for(Relic relic:new Relic[]{PURE_WATER,BOOT,NUNCHAKU,VIOLET_LOTUS,VAJRA,BAG_OF_PREPARATION,
                    SUNDIAL,BLOOD_VIAL,MEMBERSHIP_CARD,RUNIC_PYRAMID,MEAT_ON_THE_BONE,PEN_NIB}) give(p,relic);
            p.powers.add(new com.megacrit.cardcrawl.powers.StrengthPower(p,1));
            cards(p.hand,"Miracle","Defend_P","Tantrum","Madness","Strike_P","Halt","Wish","Strike_P");
            for(int i:new int[]{2,3,6}) p.hand.group.get(i).upgrade();
            cards(p.drawPile,"Wallop","Eruption","Strike_P","Vault","FearNoEvil","Vigilance",
                    "FlurryOfBlows","Master of Strategy","AscendersBane");
            for(int i:new int[]{0,1,3}) p.drawPile.group.get(i).upgrade();
            cards(p.discardPile);
            bottle(p,0,SWIFT_POTION); bottle(p,1,DEXTERITY_POTION);
            EnergyPanel.totalCount=3;
            long seed=1;
            while(new Random(seed).random(6)!=5) seed++;
            AbstractDungeon.cardRandomRng=new Random(seed);
            Solver.Result r=solve(58,0,0);
            check(r.goldDelta==30,"missed zero-loss Wish+ gold");
        });
        for(boolean upgraded:new boolean[]{false,true}) trial("Gold.wish."+upgraded,()->{
            AbstractPlayer p=room(79900,1,0,"exordium.Cultist","Watcher");
            p.currentHealth=p.maxHealth;
            enemy(0).currentHealth=6;
            cards(p.hand,"Strike_P","Wish");
            if(upgraded) p.hand.group.get(1).upgrade();
            cards(p.drawPile); cards(p.discardPile);
            EnergyPanel.totalCount=4;
            int before=p.gold;
            Solver.Result r=solve(p.maxHealth,0,0);
            check(r.goldDelta==(upgraded?30:25) && p.gold==before,"wrong Wish reward");
            check(r.plan.get(0).action.choice.contains("FameAndFortune"),"wrong Wish option");
        });
        trial("Gold.split",()->{
            AbstractPlayer p=room(79903,2,0,"exordium.Looter");
            for(int i=0;i<2;i++) {
                enemy(i).currentHealth=6;
                enemy(i).setMove((byte)3,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.ESCAPE);
                enemy(i).createIntent();
                check(Reflect.set(enemy(i).getClass(),"stolenGold",enemy(i),i==0?15:40),"missing stolenGold");
            }
            cards(p.hand,"Strike_R"); cards(p.drawPile); cards(p.discardPile);
            Solver.Result r=solve(48,0,0);
            check(r.goldDelta>=50 && r.goldDelta<=60 && r.plan.get(0).monsterHp[1]==0,
                    "should collect the larger stolen pile and one room reward");
        });
        for(String species:new String[]{"exordium.Looter","city.Mugger"})
            for(boolean protect:new boolean[]{false,true}) trial("Gold."+species+"."+protect,()->{
                AbstractPlayer p=room(79901,1,0,species);
                p.gold=60;
                enemy(0).currentHealth=10;
                enemy(0).setMove((byte)3,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.ESCAPE);
                enemy(0).createIntent();
                check(Reflect.set(enemy(0).getClass(),"stolenGold",enemy(0),40),"missing stolenGold");
                cards(p.hand,"Hemokinesis"); cards(p.drawPile); cards(p.discardPile);
                sts1solver.fast.vanilla.GrowthPolicy saved=CombatObjective.growth();
                CombatObjective.setGrowth(saved.with("growth.THIEVES",protect?-2:-1));
                try {
                    Solver.Result r=solve(protect?46:48,0,0);
                    check(protect?r.goldDelta>=50 && r.goldDelta<=60:r.goldDelta==0,"gold "+r.goldDelta);
                    check(p.gold==60,"replay leaked gold");
                    Solver.Result compat=QuickSession.solve(World.captureLive(),1500,QuickSession.Mode.COMPAT);
                    check(compat!=null && compat.win && compat.planVerified && compat.endHp()==r.endHp() &&
                            compat.growthHp==r.growthHp && p.gold==60,"compat thief budget "+compat);
                } finally { CombatObjective.setGrowth(saved); }
            });
    }

    private static void group(String name,Runnable checks) {
        int start=passed,errors=failed,win=won,actions=steps,bottles=drinks,ends=turnEnds;
        checks.run();
        if(passed!=start || failed!=errors)
            Log.info("ITEM ROUTE GROUP "+name+" passed="+(passed-start)+" failed="+(failed-errors)+
                    " verified="+(won-win)+" steps="+(steps-actions)+" drinks="+(drinks-bottles)+
                    " endTurns="+(turnEnds-ends));
    }
    public static void run() throws Exception {
        String[] modes=new String[SLOTS],costs=new String[SLOTS];
        for(int i=0;i<SLOTS;i++) {
            modes[i]=Limits.potionDirective(i);
            costs[i]=Limits.potionExpectation(i);
        }
        Limits.forcePotionsForTest(Boolean.TRUE);
        try {
            group("force",()->{
                for(Potion p:Potion.values()) trial("Route.force."+p,()->required(p));
            });
            group("policy",ItemRouteCheck::extras);
            group("choice",ItemRouteCheck::decisions);
            group("chain",ItemRouteCheck::combinations);
            group("carry",ItemRouteCheck::carry);
            group("fight",ItemRouteCheck::encounters);
            group("recipe",ItemRouteCheck::recipes);
            group("reward",ItemRouteCheck::rewards);
            group("gold",ItemRouteCheck::gold);
            group("supply",ItemRouteCheck::supply);
            group("pending",ItemRouteCheck::pending);
            group("execute",ItemRouteCheck::execution);
        } finally {
            for(int i=0;i<SLOTS;i++) {
                Limits.setPotionDirective(i,modes[i]);
                Limits.setPotionExpectation(i,costs[i]);
            }
            Limits.forcePotionsForTest(null);
        }
        Log.info("ITEM ROUTES cases="+(passed+failed)+" passed="+passed+" failed="+failed+
                " verified="+won+" infeasible="+refused+" steps="+steps+" drinks="+drinks+" estimates="+prices+
                " endTurns="+turnEnds+" atLeastOneEnd="+multi+" atLeastTwoEnds="+threeOrMore);
        if(failed>0) throw new AssertionError("Item route failures "+failed,first);
        if(passed==0) throw new AssertionError("No item routes matched "+FILTER);
        if(!new File("completed").createNewFile()) throw new AssertionError("Stale directory");
    }
}
