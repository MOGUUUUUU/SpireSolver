package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.potions.*;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.relics.Orichalcum;
import com.megacrit.cardcrawl.relics.MembershipCard;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import sts1solver.mirror.Cloner;
import java.lang.reflect.Method;
import sts1solver.drive.Driver;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/** Exercise real native items in a settled room. Outside-of-combat events
 * are deliberately excluded. A belt policy is always per physical slot. */
final class InventoryCheck {
    private static final String RELICS =
            " BustedCrown Circlet CoffeeDripper Courier DreamCatcher Ectoplasm EternalFeather"
            + " FrozenEye FusionHammer GoldenIdol JuzuBracelet Mango Matryoshka MawBank"
            + " MealTicket MembershipCard NlothsGift NlothsMask OldCoin Pear PotionBelt"
            + " PrayerWheel QuestionCard RedCirclet RegalPillow Shovel SmilingMask SpiritPoop"
            + " TinyChest WhiteBeast WingBoots";
    private static final String BOTTLES =
            " AncientPotion BlockPotion CultistPotion DexterityPotion EnergyPotion"
            + " EssenceOfSteel ExplosivePotion FearPotion FocusPotion LiquidBronze PoisonPotion"
            + " PotionOfCapacity SpeedPotion SteroidPotion StrengthPotion SwiftPotion"
            + " WeakenPotion";

    private static void require(boolean ok,String message) {
        if(!ok) throw new AssertionError(message);
    }

    private static void belt(int slot,AbstractPlayer p,AbstractPotion bottle,String mode) {
        p.potions.set(slot,bottle);
        bottle.setAsObtained(slot);
        Limits.setPotionDirective(slot,bottle.ID+":"+mode);
    }

    private static void reject(String reason) throws Exception { inspect(reason,false); }

    private static void inspect(String reason,boolean expected) throws Exception {
        World root=World.captureLive();
        root.install();
        try {
            NativeTactics t=new NativeTactics();
            require(t.inspectInstalled()==expected,"Unexpected planner eligibility: "+reason);
            if(expected && !ExecutionCheck.LEGACY && !t.optionalInventory()) {
                // The general numeric belt can represent a forced slot and
                // more SMART effects than the original two duel potions.
                Object belt=field(field(t,"beltSnapshot"),"belt");
                Class<?> type=belt.getClass();
                require(Integer.valueOf(1).equals(type.getMethod("slots").invoke(belt)) &&
                        Boolean.valueOf(reason.startsWith("mandatory ")).equals(
                                type.getMethod("required",int.class).invoke(belt,0)) &&
                        Integer.valueOf(AbstractDungeon.player.potions.get(0).getPotency()).equals(
                                type.getMethod("potency",int.class).invoke(belt,0)),"Wrong numeric belt: "+reason);
            } else if(expected) require(t.optionalInventory() && !reason.startsWith("mandatory "),
                    "Optional potion was disabled or forced slot was skipped: "+reason);
        } finally { root.uninstall(); }
    }

    private static Solver.Result solve(String name, Solver.Result expected) {
        String rng=RngStamp.of(), state=Digest.ofCurrent();
        World root=World.captureLive();
        QuickSession q=new QuickSession(root,8000L,false,true,5200,true);
        for(int i=0;i<100 && !q.finished() && !q.paused();i++) q.advance(40L);
        Solver.Result r=q.result();
        ExecutionCheck.numericResult(q,"verified");
        require(q.finished() && r!=null && r.win && r.planVerified && r.plan!=null
                && !r.plan.isEmpty() && "tactical".equals(q.searchPath()),
                "Missing numeric proposal or native verification: "+name+" "+q.tacticalCounters());
        require(!World.anyInstalled() && !Driver.isInstalled() && rng.equals(RngStamp.of())
                && state.equals(Digest.ofCurrent()),"Leaked room: "+name);
        if(expected!=null) {
            require(r.endHp()==expected.endHp() && r.predictedTurns==expected.predictedTurns
                    && r.potionsUsed==0 && expected.potionsUsed==0 && r.plan.size()==expected.plan.size(),
                    "Passive item changed score: "+name);
            for(int i=0;i<r.plan.size();i++) {
                Solver.Step a=r.plan.get(i), b=expected.plan.get(i);
                require(a.hp==b.hp && a.energy==b.energy && a.turnAfter==b.turnAfter && a.action.label.equals(b.action.label)
                        && a.action.handIndex==b.action.handIndex && a.action.targetIndex==b.action.targetIndex,
                        "Passive item changed action: "+name+" "+i);
            }
        }
        return r;
    }

    private static void replayChecked(String name,Solver.Result r) throws Exception {
        Method check=Class.forName("sts1solver.probe.BattleBench")
                .getDeclaredMethod("check",World.class,Solver.Result.class);
        check.setAccessible(true);
        String rng=RngStamp.of(), state=Digest.ofCurrent();
        boolean prior=Cloner.disableCloneOpt;
        try {
            Cloner.disableCloneOpt=true;
            require((Boolean)check.invoke(null,World.captureLive(),r),"Passive item replay failed: "+name);
        } finally { Cloner.disableCloneOpt=prior; }
        require(!World.anyInstalled() && !Driver.isInstalled() && rng.equals(RngStamp.of())
                && state.equals(Digest.ofCurrent()),"Replay changed the room: "+name);
    }

    // A20 Sentries may independently permute Dazed and Ascender's Bane
    // when multiple end-of-turn triggers fire together. Only an otherwise
    // inert inventory can allow this already recognized equivalence.
    private static void sentries() throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=1873356L;
        Method configure=Class.forName("sts1solver.probe.FieldBattles")
                .getDeclaredMethod("configure",String.class,Synthetic.Spec.class);
        configure.setAccessible(true);
        configure.invoke(null,"red-sentries",spec);
        AbstractPlayer p=ExecutionCheck.room(spec);
        String a="energy=1 E=Dazed,AscendersBane|hp=65",b="energy=1 E=AscendersBane,Dazed|hp=65";
        require(ReplayEquivalence.sameStep(a,b),"Expected stock sentry comparison");
        p.relics.add(new MembershipCard());
        belt(0,p,new BlockPotion(),"DISABLED");
        require(ReplayEquivalence.sameStep(a,b) && !ReplayEquivalence.sameStep(a,b.replace("65","64")),
                "Incorrect passive item comparison");
        Solver.Result r=solve("passive sentry inventory",null);
        replayChecked("passive sentry inventory",r);
        Limits.setPotionDirective(0,"");
        require(!ReplayEquivalence.sameStep(a,b),"Enabled Block Potion accepted");
        belt(0,p,new FairyPotion(),"DISABLED");
        require(!ReplayEquivalence.sameStep(a,b),"Revive accepted");
        belt(0,p,new BlockPotion(),"DISABLED");
        p.relics.add(new Orichalcum());
        require(!ReplayEquivalence.sameStep(a,b),"Other relic accepted");
    }

    // Only the unmodified Ironclad starter vs Jaw Worm is checked here.
    // It cannot win on turn one and has no energy carryover or draw triggers.
    private static void checkRecharge(String name,Solver.Result r,int allowance) throws Exception {
        boolean recharged=false;
        for(Solver.Step s:r.plan) {
            if(s.endsInVictory() || s.turnAfter<=s.turnBefore) continue;
            require(s.energy==allowance,"Wrong recharge "+name+" on turn "+s.turnAfter
                    +": expected "+allowance+", saw "+s.energy);
            recharged=true;
        }
        require(recharged,"No later player turn to check: "+name);
        replayChecked(name,r);
    }

    // Exercise the real equip and recharge hooks. Compare to the very
    // same player and four-energy hand without the relic, preserving
    // the already applied energy gain for the counterfactual run.
    private static void fourEnergy() throws Exception {
        boolean checkedSurplus=false;
        for(String name:new String[]{"BustedCrown","CoffeeDripper","Ectoplasm","FusionHammer"}) {
            Synthetic.Spec spec=new Synthetic.Spec();
            spec.seed=73401L;
            spec.relics=new String[0];
            AbstractPlayer p=ExecutionCheck.room(spec);
            AbstractRelic r=(AbstractRelic)Class.forName("com.megacrit.cardcrawl.relics."+name)
                    .getConstructor().newInstance();
            p.relics.add(r);
            Solver.Result equipped;
            r.onEquip();
            try {
                p.energy.prep();
                p.energy.recharge();
                require(p.energy.energyMaster==4 && p.energy.energy==4 && EnergyPanel.totalCount==4,
                        "Four-energy opening not established: "+name+" "+p.energy.energyMaster+"/"+p.energy.energy+"/"+EnergyPanel.totalCount);
                equipped=solve(name+" equipped",null);
                checkRecharge(name+" equipped",equipped,4);
                p.relics.remove(r);
                solve(name+" energy control",equipped);
            } finally {
                r.onUnequip();
                p.relics.remove(r);
            }
            // Master energy applies to the next combat preparation. Current
            // combat recharge still reads the four-energy allowance.
            require(p.energy.energyMaster==3 && p.energy.energy==4,
                    "Did not separate combat allowance from master");
            checkRecharge(name+" combat allowance",solve(name+" combat allowance",equipped),4);
            String four=Digest.stable(Digest.ofCurrent());
            p.energy.energy=3;
            try {
                require(EnergyPanel.totalCount==4 && !four.equals(Digest.stable(Digest.ofCurrent())),
                        "Current energy masked a different recharge: "+name);
                // Four available now, only three next turn. The same bare
                // room is left by each relic. Check this variant just once.
                if(!checkedSurplus) {
                    checkRecharge("surplus",solve("surplus",null),3);
                    checkedSurplus=true;
                }
            } finally { p.energy.energy=4; }
        }
    }

    // The narrow planner must decline a bottle it cannot represent.
    // The production session must then solve it using the full model.
    private static void checkGeneralPotion(String name,boolean force) throws Exception {
        String live=Digest.ofCurrent()+RngStamp.of();
        QuickSession q=new QuickSession(World.captureLive(),8000L,false);
        while(!q.finished() && !q.paused()) q.advance(40L);
        ExecutionCheck.numericResult(q,"verified");
        Solver.Result r=q.result();
        require(r!=null && r.win && r.planVerified && "vanilla".equals(q.searchPath())
                && (!force || r.potionsUsed==1) && live.equals(Digest.ofCurrent()+RngStamp.of()),
                "Incorrect general potion route "+name+" "+q.tacticalCounters());
        replayChecked(name,r);
    }

    private static void transferCheck(String name,boolean allowed) {
        World root=World.captureLive();
        root.install();
        try {
            require(ContinuationBound.pickerFreeEndTurn()==allowed,"Wrong ownership gate "+name);
        } finally { root.uninstall(); }
    }

    // Directly compare sliced native frontiers. Only transfer eligibility
    // changes; both sides retain identical cuts, budget and game callbacks.
    private static void compareTransfers(String name) throws Exception {
        java.lang.reflect.Field field=Solver.Session.class.getDeclaredField("lastChildMayOwn");
        field.setAccessible(true);
        String live=Digest.ofCurrent()+RngStamp.of(), expected=null;
        for(boolean active:new boolean[]{false,true}) {
            Solver.benchmarkMode(true);
            World root=World.captureLive();
            Solver.Session session=new Solver.Session(root,20,24,20000L,300,0);
            require(field.getBoolean(session),"Transfer unexpectedly disabled "+name);
            if(!active) field.setBoolean(session,false);
            for(int i=0;i<500 && !session.finished() && !session.paused();i++) {
                session.advance(4);
                require(!World.anyInstalled() && !Driver.isInstalled() &&
                        live.equals(Digest.ofCurrent()+RngStamp.of()),"Leak after slice "+name);
            }
            Solver.Result r=session.result();
            require(r!=null && r.planVerified,"No verified beam route "+name);
            replayChecked(name,r);
            StringBuilder trace=new StringBuilder().append(session.nodes()).append('/')
                    .append(session.expansions()).append('/').append(r.win).append('/')
                    .append(r.endHp()).append('/').append(r.potionsUsed);
            for(Solver.Step step:r.plan) trace.append('|').append(step.digest).append(step.rng)
                    .append(step.action.handIndex).append('/').append(step.action.targetIndex)
                    .append('/').append(step.action.potionSlot).append('/').append(step.action.choice);
            if(expected==null) expected=trace.toString();
            else require(expected.equals(trace.toString()),"Native transfer changed the route "+name);
            String stats=Solver.benchmarkCounters();
            require(!active || !stats.contains(" transfers=0 "),"Missing transfer "+name);
            Log.info("Ownership "+name+" active="+active+" nodes="+session.nodes()+stats);
        }
    }

    private static java.lang.reflect.Field attribute(Object target,String name) throws Exception {
        java.lang.reflect.Field f=target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static Object field(Object target,String name) throws Exception {
        return attribute(target,name).get(target);
    }

    // The audit mode executes *all* edges, even those pruned by the beam.
    // Compare both it and delayed materialization against the original tree.
    private static void edges(String name) throws Exception {
        String live=Digest.ofCurrent()+RngStamp.of();
        String expected=null;
        for(int mode=0;mode<3;mode++) {
            Solver.Session s=new Solver.Session(World.captureLive(),20,24,20000L,83,0);
            require((Boolean)field(s,"allowProjection"),"Unexpected gate "+name);
            attribute(s,"allowProjection").setBoolean(s,mode!=0);
            attribute(s,"checkEdges").setBoolean(s,mode==1);
            StringBuilder trace=new StringBuilder();
            for(int pass=0;pass<2;pass++) {
                if(pass==1) {
                    require(s.paused() && s.resume(10000L),"Cannot resume "+name);
                    attribute(s,"maxNodes").setInt(s,560);
                }
                for(int i=0;i<2000 && !s.paused() && !s.finished();i++) {
                    s.advance(4);
                    require(!World.anyInstalled() && !Driver.isInstalled() &&
                            live.equals(Digest.ofCurrent()+RngStamp.of()),"Leak after slice "+name);
                }
                Solver.Result r=s.result();
                require(r!=null && r.planVerified,"Unverified route "+name);
                replayChecked(name,r);
                trace.append(s.nodes()).append('/').append(s.expansions()).append('/')
                    .append(r.win).append('/').append(r.endHp()).append('/').append(r.potionsUsed)
                    .append('/').append(r.predictedTurns);
                for(Solver.Step step:r.plan) trace.append('|').append(step.digest).append(step.rng)
                    .append(step.action.handIndex).append('/').append(step.action.targetIndex)
                    .append('/').append(step.action.potionSlot).append('/').append(step.action.choice)
                    .append('/').append(step.action.cardPrint);
                trace.append(field(s,"seen"));
                for(Object node:(java.util.List<?>)field(s,"frontier"))
                    trace.append(field(node,"positionKey")).append(field(node,"rank"));
                java.util.Map<?,?> next=(java.util.Map<?,?>)field(s,"next");
                if(next!=null) trace.append(next.keySet());
            }
            if(expected==null) expected=trace.toString();
            else require(expected.contentEquals(trace),"Different native tree "+name+" mode="+mode);
            int n=(Integer)field(s,"estimated"), actual=(Integer)field(s,"realized");
            require((mode==0?n==0:n>0) && (mode!=2 || (actual>0 && actual<n)) &&
                    (Integer)field(s,"failed")==0,"Insufficient coverage "+name+" "+n+"/"+actual);
            Log.info("Projection "+name+" mode="+mode+" estimated="+n+" realized="+actual);
        }
    }

    // Corrupt one pending evidence key without changing the production
    // search. The session must detect it before expanding the child.
    private static void faultCheck() throws Exception {
        String live=Digest.ofCurrent()+RngStamp.of();
        Solver.Session s=new Solver.Session(World.captureLive(),20,24,20000L,300,0);
        attribute(s,"checkEdges").setBoolean(s,false);
        Method step=Solver.Session.class.getDeclaredMethod("microStep");
        step.setAccessible(true);
        boolean injected=false;
        Driver.begin();
        try {
            for(int i=0;i<200 && !injected;i++) {
                step.invoke(s);
                for(Object node:(java.util.List<?>)field(s,"frontier")) {
                    if(field(node,"source")==null) continue;
                    attribute(node,"positionKey").set(node,"fault");
                    injected=true;
                    break;
                }
            }
        } finally { Driver.end(); }
        require(injected,"No retained edge to corrupt");
        s.requestStop();
        s.advance(4);
        require(s.paused() && s.resume(10000L),"Cannot resume injected case");
        for(int i=0;i<500 && !s.paused() && !s.finished();i++) s.advance(4);
        require((Integer)field(s,"failed")==1 && !(Boolean)field(s,"allowProjection")
            && !((java.util.Set<?>)field(s,"seen")).contains("fault")
            && s.nodes()==300 && live.equals(Digest.ofCurrent()+RngStamp.of()),
            "Native restart did not clear speculative tree or preserve budget");
        require(s.result()!=null && s.result().planVerified,"No native plan after restart");
        replayChecked("injected projection mismatch",s.result());
    }

    // Probe every root action, independent of winning routes, node rank and
    // resource tiers. Compare the entire raw digest and the RNG/potion key.
    private static void auditRoot(String name,int attacks,int blocks,boolean supported) throws Exception {
        String live=Digest.ofCurrent()+RngStamp.of();
        World w=World.captureLive();
        Solver.Session session=new Solver.Session(w,20,24,20000L,300,0);
        Method expand=Solver.class.getDeclaredMethod("expandCore",World.class,Action.class,
                int.class,boolean.class);
        expand.setAccessible(true);
        Method plan=Solver.Session.class.getDeclaredMethod("planBasic",World.class,java.util.List.class);
        plan.setAccessible(true);
        java.util.List<Action> actions;
        Driver.begin();
        try {
            w.install();
            try {
                actions=Legal.actions();
                if((Boolean)field(session,"allowProjection")) plan.invoke(session,w,actions);
            } finally { w.uninstall(); }
            java.util.Map<?,?> predictions=(java.util.Map<?,?>)field(session,"edges");
            require(supported==!predictions.isEmpty(),"Eligibility "+name);
            if(!supported) return;
            int strikes=0,defends=0;
            for(Action a:actions) {
                Object e=predictions.get(a);
                if(e==null) continue;
                require(a.isCard(),"Projected non-card "+name);
                java.util.List<?> list=(java.util.List<?>)expand.invoke(null,w,a,2,true);
                require(list.size()==1,"Unexpected screen "+name);
                Object actual=list.get(0);
                for(String k:("digest positionKey hp mhp energy block turn powers monsters alive fairies "
                        +"lizardTail autoPlays screenKinds win dead escaped settled").split(" "))
                    require(java.util.Objects.equals(field(e,k),field(actual,k)),
                        name+" "+a.cardId+" "+k+" "+field(e,k)+" != "+field(actual,k));
                if(a.cardId.startsWith("Strike_")) strikes++;
                if(a.cardId.startsWith("Defend_")) defends++;
            }
            require((attacks<0 || attacks==strikes) && (blocks<0 || blocks==defends),
                    name+" strikes="+strikes+" defends="+defends);
        } finally {
            Driver.end();
            require(!World.anyInstalled() && !Driver.isInstalled() &&
                live.equals(Digest.ofCurrent()+RngStamp.of()),"Live leak "+name);
        }
    }

    private static void edgeLimits() throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=73900L;
        spec.relics=new String[0];
        spec.deck=new String[]{"Strike_R","Defend_R","Slimed","Miracle","Bash"};
        spec.upgradeIndices=new int[]{0,1,3};
        AbstractPlayer p=ExecutionCheck.room(spec);
        auditRoot("basic",1,1,true);
        p.addPower(new com.megacrit.cardcrawl.powers.FrailPower(p,2,true));
        p.addPower(new com.megacrit.cardcrawl.powers.WeakPower(p,2,true));
        p.addPower(new com.megacrit.cardcrawl.powers.StrengthPower(p,3));
        p.addPower(new com.megacrit.cardcrawl.powers.DexterityPower(p,3));
        auditRoot("frail-weak",1,1,true);
        java.util.Collections.reverse(p.powers);
        auditRoot("reversed powers",1,1,true);
        p.powers.clear();
        p.addPower(new com.megacrit.cardcrawl.powers.StrengthPower(p,-999));
        p.addPower(new com.megacrit.cardcrawl.powers.DexterityPower(p,-999));
        auditRoot("negative clamp",1,1,true);
        p.powers.clear();
        p.addPower(new com.megacrit.cardcrawl.powers.StrengthPower(p,999));
        p.addPower(new com.megacrit.cardcrawl.powers.DexterityPower(p,999));
        auditRoot("fatal and block overflow",0,0,true);
        p.powers.clear();
        p.currentBlock=991;
        auditRoot("block cap",1,1,true);
        p.currentBlock=992;
        auditRoot("block over cap",1,0,true);
        p.currentBlock=0;
        com.megacrit.cardcrawl.cards.AbstractCard c=p.hand.group.get(0);
        c.retain=true;
        auditRoot("retained",0,0,false);
        c.retain=false;
        c.isInAutoplay=true;
        auditRoot("autoplay",0,0,false);
        c.isInAutoplay=false;
        c.shuffleBackIntoDrawPile=true;
        auditRoot("shuffle on use",0,0,false);
        c.shuffleBackIntoDrawPile=false;
        String id=c.cardID;
        c.cardID="unsupported";
        auditRoot("unknown id",0,0,false);
        c.cardID=id.equals("Strike_R")?"Defend_R":"Strike_R";
        auditRoot("forged id",0,0,false);
        c.cardID=id;
        p.drawPile.addToTop(new com.megacrit.cardcrawl.cards.red.Strike_Red(){});
        auditRoot("unknown subclass",0,0,false);
        p.drawPile.clear();
        belt(0,p,new FairyPotion(),"DISABLED");
        auditRoot("passive revive",0,0,false);
        for(String mode:new String[]{"SMART","DISABLED","FORCE"}) {
            belt(0,p,new StrengthPotion(),mode);
            auditRoot("manual "+mode,1,1,true);
        }
        edges("forced-strength");
        Limits.setPotionDirective(0,"");
        spec.monsters=new String[]{spec.monsters[0],spec.monsters[0]};
        for(String color:new String[]{"R","G","B","P"}) {
            spec.deck=new String[]{"Strike_"+color,"Defend_"+color,"Slimed","Miracle","Bash"};
            p=ExecutionCheck.room(spec);
            p.addPower(new com.megacrit.cardcrawl.powers.WeakPower(p,2,true));
            p.stance=new com.megacrit.cardcrawl.stances.WrathStance();
            com.megacrit.cardcrawl.monsters.AbstractMonster enemy=
                    com.megacrit.cardcrawl.dungeons.AbstractDungeon.getMonsters().monsters.get(0);
            enemy.addPower(new com.megacrit.cardcrawl.powers.VulnerablePower(enemy,2,false));
            auditRoot(color+" wrath asymmetric targets",2,1,true);
            enemy.currentHealth=1;
            auditRoot(color+" lethal left target",1,1,true);
            enemy.currentHealth=enemy.maxHealth;
            enemy.currentBlock=2;
            auditRoot(color+" enemy block",1,1,true);
        }
        Log.info("Basic edges checked power order, bounds, slot policy, auto-play and unknown cards");
    }

    private static void projectionChecks() throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=73401L;
        spec.deck=new String[]{"Strike_R","Defend_R","Slimed","Strike_R","Miracle"};
        spec.relics=new String[0];
        String sentry="com.megacrit.cardcrawl.monsters.exordium.Sentry";
        spec.monsters=new String[]{sentry,sentry};
        AbstractPlayer p=ExecutionCheck.room(spec);
        require(com.megacrit.cardcrawl.dungeons.AbstractDungeon.getMonsters().monsters.get(0)
                .hasPower("Artifact"),"Missing Artifact");
        require(p.drawPile.isEmpty(),"Expected reshuffle");
        auditRoot("custom damage dispatch",0,1,true);
        edges("artifact-multi-exhaust-shuffle");
        faultCheck();
        p.addPower(new com.megacrit.cardcrawl.powers.MayhemPower(p,1));
        Solver.Session auto=new Solver.Session(World.captureLive(),20,24,20000L,140,0);
        require(!(Boolean)field(auto,"allowProjection"),"Mayhem permitted");
        for(int i=0;i<500 && !auto.paused() && !auto.finished();i++) auto.advance(4);
        require((Integer)field(auto,"estimated")==0,"Projected automatic actions");
        p.powers.clear();
        p.addPower(new com.megacrit.cardcrawl.powers.RetainCardPower(p,1));
        require(!(Boolean)field(new Solver.Session(World.captureLive(),20,24,20000L,140,0),
                "allowProjection"),"Retention picker permitted");
        spec=new Synthetic.Spec();
        spec.seed=73421L;
        spec.upgradeIndices=new int[]{0,1,5,6};
        p=ExecutionCheck.room(spec);
        belt(0,p,new FirePotion(),"SMART");
        edges("upgraded-bash-fire");
        belt(0,p,new StrengthPotion(),"SMART");
        edges("upgraded-bash-strength");
        edgeLimits();
    }

    static void run() throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=73401L;
        spec.relics=new String[0];
        AbstractPlayer p=ExecutionCheck.room(spec);
        String first=Limits.potionDirective(0), second=Limits.potionDirective(1);
        int relics=0,bottles=0;
        try {
            Solver.Result plain=solve("empty belt",null);
            // Insert real instances after setup so the HP, cards and energy
            // at the start of the planning decision remain identical.
            for(String name:RELICS.trim().split(" ")) {
                AbstractRelic r=(AbstractRelic)Class.forName("com.megacrit.cardcrawl.relics."+name)
                        .getConstructor().newInstance();
                p.relics.add(r);
                try {
                    require(PassiveInventory.outsideCombat(r),"Missing passive relic "+name);
                    require(ContinuationBound.healAllowance(World.captureLive())<0,"Relaxed native bound "+name);
                    transferCheck(name,true);
                    solve(name,plain);
                    relics++;
                } finally { p.relics.remove(r); }
            }
            p.relics.add(new Orichalcum());
            if(ExecutionCheck.LEGACY) reject("on end-turn block");
            else {
                // This active effect must be modeled, never classified as
                // passive. An unfamiliar implementation can reuse its ID.
                require(!PassiveInventory.outsideCombat(p.relics.get(0)),"Orichalcum treated as passive");
                Solver.Result equipped=solve("stock Orichalcum",null);
                replayChecked("stock Orichalcum",equipped);
                p.relics.clear();
                p.relics.add(new Orichalcum(){});
                reject("modded Orichalcum subclass");
            }
            p.relics.clear();
            for(String name:BOTTLES.trim().split(" ")) {
                AbstractPotion b=(AbstractPotion)Class.forName("com.megacrit.cardcrawl.potions."+name)
                        .getConstructor().newInstance();
                belt(0,p,b,"DISABLED");
                solve(name,plain);
                require(ContinuationBound.healAllowance(World.captureLive())<0,"Relaxed native bound "+name);
                Limits.setPotionDirective(0,b.ID+":SMART");
                boolean broad=b instanceof AncientPotion || b instanceof CultistPotion || b instanceof EssenceOfSteel ||
                        b instanceof LiquidBronze || b instanceof PotionOfCapacity;
                boolean general=false;
                if(broad && !ExecutionCheck.LEGACY) {
                    try { Class.forName("sts1solver.fast.vanilla.BattlePlanner"); general=true; }
                    catch(ClassNotFoundException preview) { /* narrow numeric preview */ }
                }
                inspect("optional "+name,!general);
                if(general) checkGeneralPotion(name,false);
                transferCheck(name,true);
                Limits.setPotionDirective(0,b.ID+":FORCE");
                inspect("mandatory "+name,!ExecutionCheck.LEGACY && !broad);
                if(general) checkGeneralPotion(name,true);
                bottles++;
            }
            belt(0,p,new FairyPotion(),"DISABLED");
            reject("passive revive");
            transferCheck("passive revive",false);
            belt(0,p,new StrengthPotion(),"DISABLED");
            p.potions.set(0,new BlockPotion());
            p.potions.get(0).setAsObtained(0);
            inspect("replaced enabled potion",true);
            belt(0,p,new BloodPotion(),"SMART");
            reject("healing potion");
            transferCheck("healing potion",false);
            belt(0,p,new BlockPotion(),"SMART");
            p.relics.add(new MembershipCard());
            compareTransfers("block-shop");
            p.relics.clear();
            belt(0,p,new SwiftPotion(),"SMART");
            compareTransfers("swift-draw");
            p.hand.addToTop(CardLibrary.getCopy("Miracle"));
            compareTransfers("retained-energy");
            p.hand.group.remove(p.hand.group.size()-1);
            p.addPower(new com.megacrit.cardcrawl.powers.RetainCardPower(p,1));
            transferCheck("retention picker",false);
            p.powers.clear();
            belt(0,p,new StrengthPotion(),"DISABLED");
            belt(1,p,new FirePotion(),"FORCE");
            Solver.Result withFire=solve("mixed belt",null);
            require(withFire.potionsUsed==1 && withFire.plan.stream().anyMatch(
                    step->step.action.isPotion() && step.action.potionSlot==1),"Wrong belt slot");
            Limits.setPotionDirective(0,first);
            Limits.setPotionDirective(1,second);
            fourEnergy();
            sentries();
            projectionChecks();
        } finally {
            Limits.setPotionDirective(0,first);
            Limits.setPotionDirective(1,second);
        }
        require(relics==31 && bottles==17,"Incomplete inventory comparisons");
        Log.info("Passive inventory matched: relics="+relics+" bottles="+bottles);
        Log.info("EXECUTION PASS passive-inventory");
    }
}
