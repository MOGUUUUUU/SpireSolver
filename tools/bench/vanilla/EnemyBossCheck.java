package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.OverlayMenu;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.MonsterHelper;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.map.MapRoomNode;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.powers.PoisonPower;
import com.megacrit.cardcrawl.rooms.AbstractRoom;
import com.megacrit.cardcrawl.rooms.MonsterRoomBoss;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import sts1solver.fast.vanilla.Unit;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.reflect.Reflect;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.EnemyCatalog.*;

/** A20 uses two separate searches. Only the test advances beyond the
 * first victory and sets up the next boss room, carrying the same hero,
 * deck, relics and random streams. Never request a second plan up front. */
public final class EnemyBossCheck {
    private static final List<String> FILTER=Arrays.asList(System.getProperty("vanilla.cases","all").split(","));
    private static final int[] TRIO={AWAKENED_ONE,DONU,TIME_EATER};
    private static final int[] BOSSES={SLIME_BOSS,HEXAGHOST,THE_GUARDIAN,BRONZE_AUTOMATON,
            CHAMP,THE_COLLECTOR,AWAKENED_ONE,DONU,TIME_EATER,CORRUPT_HEART};
    private static int cases,failures,verified,actions,halves,drinks,powers;
    private static Throwable first;
    private static String label;
    private static void require(boolean ok,String message) {
        if(!ok) throw new AssertionError(label+" "+message);
    }
    private static String key(int k) {
        return k==AWAKENED_ONE?"Awakened One":k==TIME_EATER?"Time Eater":"Donu and Deca";
    }
    private static void trial(String name,Runnable work) {
        if(!FILTER.contains("all") && !FILTER.contains(name) && !FILTER.contains(name.split("\\.")[0])) return;
        label=name;
        cases++;
        EnemyCheck.resetTrace();
        try {
            work.run();
            require(!World.anyInstalled() && !Driver.isInstalled(),"Leaked mirror");
            Log.info("ENEMY BOSS PASS "+name);
        } catch(Exception | AssertionError t) {
            failures++;
            if(first==null) first=t;
            Log.info("ENEMY BOSS FAIL "+name+" "+EnemyCheck.step+" "+t);
        } finally {
            BossSplit.reset();
        }
    }
    private static void setRoom(AbstractRoom room) {
        AbstractDungeon.currMapNode=new MapRoomNode(-1,15);
        AbstractDungeon.currMapNode.room=room;
    }
    // Start the test at a settled decision. Synthetic has already called
    // the native pre-battle and opening hooks on the first encounter.
    private static World firstRoom(int a,int b) {
        Synthetic.Spec spec=EnemyRouteCheck.setup(a,20);
        spec.encounterKey=key(a);
        spec.maxHealth=160;
        spec.relics=Arrays.copyOf(spec.relics,spec.relics.length+2);
        spec.relics[spec.relics.length-2]="MutagenicStrength";
        spec.relics[spec.relics.length-1]="Akabeko";
        ExecutionCheck.room(spec);
        AbstractRoom original=AbstractDungeon.getCurrRoom();
        MonsterRoomBoss room=new MonsterRoomBoss();
        room.monsters=original.monsters;
        room.phase=original.phase;
        room.cannotLose=original.cannotLose;
        setRoom(room);
        AbstractDungeon.actNum=3;
        AbstractDungeon.bossCount=2;
        AbstractDungeon.bossKey=key(a);
        AbstractDungeon.bossList=new ArrayList<>();
        AbstractDungeon.bossList.add(key(b));
        for(int k:TRIO) if(k!=a && k!=b) AbstractDungeon.bossList.add(key(k));
        BossSplit.noteFightStart();
        require(!BossSplit.describe().isEmpty() && !BossSplit.reached(),"First room not armed");
        return World.captureLive();
    }
    private static World nextRoom(int k) {
        // Headless equivalent of the battle portion of goToDoubleBoss /
        // onPlayerEntry. Map animation, rewards and non-combat UI are absent.
        AbstractPlayer p=AbstractDungeon.player;
        int hp=p.currentHealth;
        require(key(k).equals(AbstractDungeon.bossList.get(0)),"Wrong second key");
        AbstractDungeon.bossKey=key(k);
        AbstractDungeon.bossList=new ArrayList<>(AbstractDungeon.bossList.subList(1,2));
        MonsterRoomBoss room=new MonsterRoomBoss();
        setRoom(room);
        AbstractDungeon.lastCombatMetricKey=key(k);
        AbstractDungeon.actionManager=new GameActionManager();
        AbstractDungeon.overlayMenu=new OverlayMenu(p);
        room.monsters=MonsterHelper.getEncounter(key(k));
        room.monsters.init();
        for(AbstractMonster m:room.monsters.monsters) m.usePreBattleAction();
        p.preBattlePrep();
        AbstractRoom.waitTimer=.1f;
        for(int i=0;i<80 && p.hand.isEmpty();i++) {
            room.update();
            Driver.drain(4000,800);
        }
        Driver.drain(4000,800);
        for(AbstractMonster m:room.monsters.monsters) if(m.intent==AbstractMonster.Intent.DEBUG) m.createIntent();
        require(GameActionManager.turn==1 && p.hand.size()==5 && p.currentHealth==hp,"Unsettled second room");
        require(BossSplit.reached(),"Previous line must have stopped");
        // Do not re-arm the detector manually. A fresh search must import
        // the newly installed boss even without a UI fight-start callback.
        return World.captureLive();
    }
    private static Solver.Result solve(World root) {
        String live=Digest.ofCurrent(),rng=RngStamp.of();
        QuickSession job=new QuickSession(root,2000L,false);
        for(int i=0;i<4096 && !job.finished() && !job.paused();i++) job.advance(20L);
        String stats=job.tacticalCounters()+" ";
        Solver.Result result=job.verifiedWinner();
        require(job.numericOnly() && job.nodes()==0 && "vanilla".equals(job.searchPath())
                && stats.contains(" samples=0 ") && stats.contains(" attempts=1 ")
                && stats.contains(" rejected=0 ") && result!=null && !result.escaped && !result.plan.isEmpty(),
                job.diagnostic()+" "+stats);
        require(live.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"Changed live state");
        verified++;
        return result;
    }
    private static World play(World root,Solver.Result r,int k,int next) {
        World mirror=root.fork();
        mirror.install();
        Driver.begin();
        try {
            EnemyCheck.resetTrace();
            Combat c=new Combat(VanillaSnapshot.capture());
            int before=AbstractDungeon.bossCount;
            require(!BossSplit.reached(),"Fresh room treated as finished");
            boolean phase=false;
            for(int i=0;i<r.plan.size();i++) {
                Solver.Step step=r.plan.get(i);
                Action a=step.action;
                EnemyCheck.step="step "+i+" "+a.label;
                Move m=a.isEndTurn()?Move.END_TURN:Move.play(a.handIndex,a.targetIndex);
                EnemyCheck.advance(mirror,c,a,m);
                actions++;
                require(step.hp==c.player().hp && step.rng.equals(RngStamp.of())
                        && step.digest.equals(Digest.ofCurrent()),"Independent replay at "+i);
                if(k==AWAKENED_ONE && c.s.enemies[EnemyCheck.slot(k)].halfDead) {
                    require(!Driver.combatOver() && !BossSplit.reached() && AbstractDungeon.bossCount==before,
                            "First form of Awakened One ended the fight");
                    phase=true;
                }
                require(BossSplit.reached()==(i+1==r.plan.size()),"Wrong boss boundary at "+i);
            }
            require(c.s.won() && r.endHp()==c.player().hp && AbstractDungeon.bossCount==before+1,
                    "Final victory not counted exactly once");
            if(k==AWAKENED_ONE) {
                require(phase,"No first form transition");
                halves++;
            }
            return next==UNKNOWN?null:nextRoom(next);
        } finally { Driver.end(); mirror.uninstall(); }
    }
    private static void pair(int a,int b) {
        int act=AbstractDungeon.actNum,count=AbstractDungeon.bossCount;
        String previous=AbstractDungeon.bossKey;
        ArrayList<String> bosses=AbstractDungeon.bossList;
        try {
            World one=firstRoom(a,b);
            Solver.Result r=solve(one);
            World two=play(one,r,a,b);
            Solver.Result other=solve(two);
            require(r.endHp()==other.startHp,"Health reset between encounters");
            play(two,other,b,UNKNOWN);
        } finally {
            AbstractDungeon.actNum=act; AbstractDungeon.bossCount=count;
            AbstractDungeon.bossKey=previous; AbstractDungeon.bossList=bosses;
        }
    }
    private static void bottle(AbstractPlayer p,int index,String id) {
        AbstractPotion bottle=PotionHelper.getPotion(id);
        require(bottle!=null && id.equals(bottle.ID),"Potion "+id);
        bottle.slot=index;
        p.potions.set(index,bottle);
    }
    private static final class Trace {
        final World world;
        final Combat c;
        Trace(World world) { this.world=world; c=new Combat(VanillaSnapshot.capture()); }
        void step(Action a,Move m) {
            EnemyCheck.step="round "+c.s.turn+" "+a.label;
            String start=Digest.ofCurrent();
            try { EnemyCheck.advance(world,c,a,m); }
            catch(AssertionError failure) {
                Log.info("ENEMY BOSS DIFF "+label+" from="+start+" to="+Digest.ofCurrent()+" terminal="+c.s.ended);
                throw failure;
            }
            actions++;
        }
        boolean card(String id,int target) {
            if(c.s.ended) return false;
            for(Action a:Legal.actions()) if(a.isCard() && a.targetIndex==target && id.equals(a.cardId)) {
                if(c.s.card(c.s.hand.a[a.handIndex]).type==sts1solver.fast.vanilla.Face.POWER) powers++;
                step(a,Move.play(a.handIndex,target));
                return true;
            }
            return false;
        }
        void drink(int slot) { drink(slot,-1); }
        void drink(int slot,int target) {
            for(Action a:Legal.actions()) if(a.isPotion() && a.potionSlot==slot && a.targetIndex==target) {
                step(a,Move.drink(slot,target)); drinks++; return;
            }
            throw new AssertionError("No potion in slot "+slot);
        }
        void end() { if(!c.s.ended) step(Action.endTurn(),Move.END_TURN); }
        void power(int k) {
            Unit boss=c.s.enemies[EnemyCheck.slot(k)];
            int initial=boss.power("Strength");
            drink(0); drink(1);
            require(card("Inflame",-1),"Inflame not playable");
            if(k==AWAKENED_ONE)
                require(boss.power("Strength")>initial,"Curiosity not triggered");
            require(card("Metallicize",-1),"Metallicize not playable");
            card("Demon Form",-1);
            card("Flame Barrier",-1);
            card("Whirlwind",-1);
            end();
            for(int i=0;i<9 && !c.s.ended;i++) {
                int turn=c.s.turn;
                card("Demon Form",-1);
                if(turn==c.s.turn) card("Flame Barrier",-1);
                if(turn==c.s.turn) card("Whirlwind",-1);
                if(turn==c.s.turn) end();
            }
        }
        void shield() {
            drink(0); drink(1);
            require(card("Defragment",-1),"Defragment not playable");
            for(int i=0;i<8 && !c.s.ended;i++) {
                int target=EnemyCheck.slot(i%2==0?SPIRE_SHIELD:SPIRE_SPEAR);
                card("Ball Lightning",target);
                card("Cold Snap",target);
                card("Glacier",-1);
                end();
            }
        }
    }
    private static void effects(int k,int level) {
        Synthetic.Spec s=EnemyCheck.spec(k,level);
        boolean shield=k==SPIRE_SHIELD;
        if(shield) {
            s.playerClass="com.megacrit.cardcrawl.characters.Defect";
            s.playerClassEnum=AbstractPlayer.PlayerClass.DEFECT;
            s.deck=new String[]{"Defragment","Ball Lightning","Cold Snap","Glacier","Barrage"};
            s.relics=new String[]{"Cracked Core","DataDisk","Cables","Lantern","Philosopher's Stone"};
        } else {
            s.deck=new String[]{"Inflame","Metallicize","Flame Barrier","Whirlwind","Demon Form"};
            s.relics=new String[]{"Bird Faced Urn","Mummified Hand","OrangePellets","Toy Ornithopter",
                    "SacredBark","Lantern","Chemical X"};
        }
        s.upgradeIndices=new int[]{0,1,2,3,4};
        s.maxHealth=350;
        AbstractPlayer p=ExecutionCheck.room(s);
        p.currentHealth-=35;
        bottle(p,0,shield?"PotionOfCapacity":"LiquidBronze");
        bottle(p,1,shield?"FocusPotion":"DuplicationPotion");
        World mirror=World.captureLive();
        mirror.install(); Driver.begin();
        try {
            Trace trace=new Trace(mirror);
            if(shield) trace.shield(); else trace.power(k);
        } finally { Driver.end(); mirror.uninstall(); }
    }
    private static void lastHit(int boss,int level,String strike) {
        Synthetic.Spec s=EnemyCheck.spec(boss,level);
        s.deck=new String[]{"Bludgeon","Pommel Strike","Strike_R","Whirlwind","Twin Strike"};
        s.upgradeIndices=new int[]{0};
        s.maxHealth=80;
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            boolean guard=boss==THE_GUARDIAN;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
            m.currentHealth=guard?43:1;
            Trace trace=new Trace(w);
            if(guard) {
                require(trace.card("Bludgeon",0),"Cannot trigger Mode Shift");
                trace.end();
                require(m.currentHealth==1 && m.hasPower("Sharp Hide"),"Wrong defensive state");
            }
            require(trace.card(strike,"Whirlwind".equals(strike)?-1:0),"No "+strike);
            require(trace.c.s.won(),"Lethal hit failed");
        } finally { Driver.end(); w.uninstall(); }
    }
    // GainBlockAction survives clearPostCombatActions. Temporary block
    // is relevant here because a damage reaction follows the lethal hit.
    private static void reactiveLastHit(int boss,int level,String listener) {
        Synthetic.Spec s=EnemyCheck.spec(boss,level);
        s.deck=new String[]{"Bludgeon",listener,"Strike_R","Defend_R","Defend_R"};
        s.upgradeIndices=new int[]{0};
        s.maxHealth=80;
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            boolean guard=boss==THE_GUARDIAN;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
            m.currentHealth=guard?43:1;
            Trace trace=new Trace(w);
            if(guard) {
                require(trace.card("Bludgeon",0),"Cannot trigger Mode Shift");
                trace.end();
                require(m.currentHealth==1 && m.hasPower("Sharp Hide"),"Wrong defensive state");
            }
            require(trace.card(listener,-1),"Cannot play "+listener);
            require(trace.card("Strike_R",0),"No strike");
            require(trace.c.s.won(),"Reactive final hit failed");
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void constriction(int level,boolean frost) {
        Synthetic.Spec s=EnemyCheck.spec(SPIRE_GROWTH,level);
        s.playerClass="com.megacrit.cardcrawl.characters.Defect";
        s.playerClassEnum=AbstractPlayer.PlayerClass.DEFECT;
        s.deck=new String[]{"Glacier","Defend_B","Defend_B","Defend_B","Defend_B"};
        s.relics=new String[]{"Cracked Core"};
        s.maxHealth=80;
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            // On A17+ the Growth always opens with Constrict. The first
            // Lightning leaves it alive and the second one kills it.
            AbstractDungeon.getMonsters().monsters.get(0).currentHealth=6;
            Trace trace=new Trace(w);
            if(frost) require(trace.card("Glacier",-1),"No Glacier");
            trace.end();
            require(trace.c.player().has("Constricted") && !trace.c.s.ended,"No constriction");
            trace.end();
            require(trace.c.s.won() && trace.c.player().hp<s.maxHealth,"Missing final constriction");
        } finally { Driver.end(); w.uninstall(); }
    }
    // The last live Darkling can die before queueMonsters, as a result of
    // poison, or between two half-dead actors. Compare both halves of its
    // two-turn cycle in every physical slot, including the final RNG.
    private static void darklings(int level,int victim,boolean revive,boolean thorns) {
        Synthetic.Spec spec=EnemyCheck.spec(DARKLING,level);
        Arrays.fill(spec.deck,"Strike_R");
        spec.relics=thorns?new String[]{"Bronze Scales"}:new String[0];
        ExecutionCheck.room(spec);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            List<AbstractMonster> room=AbstractDungeon.getMonsters().monsters;
            for(int i=0;i<room.size();i++) if(i!=victim) room.get(i).currentHealth=1;
            Trace t=new Trace(w);
            for(int i=0;i<room.size();i++) if(i!=victim)
                require(t.card("Strike_R",i),"No Strike for "+i);
            if(revive) t.end();
            AbstractMonster last=room.get(victim);
            last.currentHealth=1;
            last.currentBlock=0;
            last.setMove((byte)3,AbstractMonster.Intent.ATTACK,last.damage.get(1).base);
            last.createIntent();
            if(!thorns) last.addPower(new PoisonPower(last,AbstractDungeon.player,2));
            // Import from the middle of the action history. Both the
            // dead and live actors must retain their current intents.
            t=new Trace(w);
            t.end();
            // Already-revived bodies to the left prevent a total wipe.
            boolean saved=revive && thorns && victim>0;
            require(saved?t.c.s.enemies[victim].halfDead && t.c.s.live()==2:t.c.s.won(),
                    "Darkling revival order");
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void reptoReaper() {
        Synthetic.Spec spec=EnemyCheck.spec(REPTOMANCER,20);
        Arrays.fill(spec.deck,"Reaper");
        spec.relics=new String[]{"Magic Flower"};
        ExecutionCheck.room(spec);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractDungeon.player.currentHealth=10;
            AbstractDungeon.getMonsters().monsters.get(EnemyCheck.slot(REPTOMANCER)).currentHealth=4;
            Trace t=new Trace(w);
            require(t.card("Reaper",-1) && t.c.s.won(),"Reaper should kill Reptomancer");
            require(t.c.player().hp==28,"Reaper must drain both daggers before they die");
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void reptoThorns(boolean dagger,int move,int hp) {
        Synthetic.Spec spec=EnemyCheck.spec(REPTOMANCER,20);
        spec.relics=new String[]{"Bronze Scales"};
        ExecutionCheck.room(spec);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            List<AbstractMonster> room=AbstractDungeon.getMonsters().monsters;
            AbstractMonster m=room.get(EnemyCheck.slot(REPTOMANCER));
            room.remove(0);
            if(!dagger) room.remove(1);
            m.currentHealth=hp;
            if(move==1) m.setMove((byte)1,AbstractMonster.Intent.ATTACK_DEBUFF,m.damage.get(0).base,2,true);
            else m.setMove((byte)3,AbstractMonster.Intent.ATTACK,m.damage.get(1).base);
            m.createIntent();
            Trace t=new Trace(w);
            t.end();
            require(t.c.s.won(),"Thorns should kill Reptomancer");
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void escape(int level,int k) {
        Synthetic.Spec spec=EnemyCheck.spec(k,level);
        Arrays.fill(spec.deck,"Strike_R");
        spec.relics=new String[]{"Gremlin Horn","The Specimen"};
        ExecutionCheck.room(spec);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            int slot=EnemyCheck.slot(k);
            AbstractMonster leader=AbstractDungeon.getMonsters().monsters.get(slot);
            leader.currentHealth=1;
            Trace t=new Trace(w);
            if(k==AWAKENED_ONE) {
                require(t.card("Strike_R",slot),"No Strike for form 1");
                t.end();
                require(!leader.halfDead && leader.currentHealth>0,"No second form");
                leader.currentHealth=1;
            }
            leader.addPower(new PoisonPower(leader,AbstractDungeon.player,3));
            t=new Trace(w);
            require(t.card("Strike_R",slot),"No final Strike");
            require(t.c.s.won(),"Minions did not escape");
            require(t.c.s.hand.n==AbstractDungeon.player.hand.size(),"Gremlin Horn draw "+
                    t.c.s.hand.n+" native="+AbstractDungeon.player.hand.size());
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void endTurnQueue(int level,int hp) {
        Synthetic.Spec spec=EnemyCheck.spec(AWAKENED_ONE,level);
        spec.relics=new String[]{"StoneCalendar"};
        ExecutionCheck.room(spec);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            AbstractMonster target=AbstractDungeon.getMonsters().monsters.get(EnemyCheck.slot(AWAKENED_ONE));
            target.currentHealth=hp;
            p.getRelic("StoneCalendar").counter=7;
            p.hand.clear();
            for(String id:new String[]{"Burn","Strike_R","Regret","Burn","Defend_R"})
                p.hand.addToTop(CardLibrary.getCard(id).makeCopy());
            p.hand.applyPowers();
            Trace t=new Trace(w);
            t.end();
            require(t.c.s.turn==2 && t.c.s.discard.n==5,"Missing end-turn cards");
            // Calendar kills form one before any queued status can play.
            require(t.c.s.card(t.c.s.discard.top()).id.equals(hp==52?"Burn":"Strike_R"),
                    "Unexpected order after the queued plays");
        } finally { Driver.end(); w.uninstall(); }
    }
    // The last allowed play draws a card and discards it without
    // returning to a player decision in between.
    private static void queuedDraw(int level) {
        ExecutionCheck.room(EnemyCheck.spec(TIME_EATER,level));
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractDungeon.getMonsters().monsters.get(0).getPower("Time Warp").amount=11;
            AbstractPlayer p=AbstractDungeon.player;
            p.currentBlock=16;
            p.hand.clear();
            p.hand.addToTop(CardLibrary.getCard("Finesse").makeCopy());
            p.hand.applyPowers();
            p.drawPile.clear();
            for(int i=0;i<8;i++) p.drawPile.addToTop(CardLibrary.getCard("Strike_R").makeCopy());
            p.drawPile.addToTop(CardLibrary.getCard("Body Slam").makeCopy());
            Trace t=new Trace(w);
            int drawn=t.c.s.draw.top();
            require(t.card("Finesse",-1),"No Finesse");
            State s=t.c.s;
            // The monster can add more cards to the discard pile afterwards.
            require(s.turn==2 && s.discard.contains(drawn) && "Body Slam".equals(s.card(drawn).id) &&
                    s.card(drawn).damage==18,"Missing block on forced discard");
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void burst(int n,int level) {
        Synthetic.Spec s=EnemyCheck.spec(TIME_EATER,level);
        s.playerClass="com.megacrit.cardcrawl.characters.TheSilent";
        s.playerClassEnum=AbstractPlayer.PlayerClass.THE_SILENT;
        s.deck=new String[]{"Burst","Leg Sweep","Defend_G","Defend_G","Strike_G"};
        s.upgradeIndices=new int[]{0,1};
        s.maxHealth=80;
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractDungeon.getMonsters().monsters.get(0).getPower("Time Warp").amount=n;
            Trace t=new Trace(w);
            require(t.card("Burst",-1),"No Burst");
            if(n<11) require(t.card("Leg Sweep",0),"No Leg Sweep");
            require(t.c.s.turn==2 && t.c.s.enemies[0].power("Time Warp")==0,
                    "Time Warp did not reset at 12 cards");
        } finally { Driver.end(); w.uninstall(); }
    }
    private static AbstractCard held(int slot) {
        Object power=AbstractDungeon.getMonsters().monsters.get(slot).getPower("Stasis");
        require(power!=null,"Missing Stasis at "+slot);
        return (AbstractCard)Reflect.get(power.getClass(),"card",power);
    }
    private static void stasis(int a,boolean draw) {
        Synthetic.Spec s=EnemyCheck.spec(BRONZE_AUTOMATON,a);
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            new Trace(w).end(); // let Automaton create its actual two orbs
            AbstractPlayer p=AbstractDungeon.player;
            p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
            bottle(p,0,"Fire Potion"); bottle(p,1,"Fire Potion");
            for(int i:new int[]{0,2}) {
                AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(i);
                m.setMove((byte)3,AbstractMonster.Intent.STRONG_DEBUFF);
                m.createIntent();
                m.currentHealth=1;
            }
            CardGroup source=draw?p.drawPile:p.discardPile;
            String[] pool=a%3==0?new String[]{"Reaper","Feed","Immolate","Reaper","Bludgeon","Whirlwind"}:
                    a%3==1?new String[]{"Whirlwind","Inflame","Metallicize","Whirlwind","Rampage","Cleave"}:
                            new String[]{"Strike_R","Defend_R","Strike_R","Bash","Defend_R","Strike_R"};
            for(int i=0;i<12;i++) {
                AbstractCard card=CardLibrary.getCard(pool[i%pool.length]).makeCopy();
                if((i&1)==0) card.upgrade();
                source.addToTop(card);
            }
            List<AbstractCard> original=new ArrayList<>(source.group);
            Trace t=new Trace(w);
            int[] order=(draw?t.c.s.draw:t.c.s.discard).array();
            t.end();
            for(int i:new int[]{0,2}) {
                int serial=t.c.s.enemies[i].vars.get("stasis");
                int position=-1;
                for(int j=0;j<order.length;j++) if(order[j]==serial) position=j;
                require(position>=0 && original.get(position)==held(i),"Wrong physical card for slot "+i);
            }
            // Make the second release go to discard, keeping native UUIDs.
            while(p.hand.size()<9 && !p.drawPile.isEmpty()) p.hand.addToTop(p.drawPile.group.remove(p.drawPile.size()-1));
            require(p.hand.size()==9,"Need one open hand slot");
            t=new Trace(w);
            for(int i:new int[]{0,2}) {
                int serial=t.c.s.enemies[i].vars.get("stasis");
                AbstractCard was=held(i);
                t.drink(i/2,i);
                int now=(i==0?t.c.s.hand:t.c.s.discard).top();
                AbstractCard actual=(i==0?p.hand:p.discardPile).getTopCard();
                require(serial!=now && t.c.s.card(serial).uuid==t.c.s.card(now).uuid
                        && was!=actual && was.uuid.equals(actual.uuid),"Stasis copy slot "+i);
            }
        } finally { Driver.end(); w.uninstall(); }
    }
    public static void run() {
        trial("Queue.Repto.Reaper",EnemyBossCheck::reptoReaper);
        for(boolean dagger:new boolean[]{false,true}) {
            for(int hp:new int[]{3,6})
                trial("Queue.Repto."+dagger+"."+hp,()->reptoThorns(dagger,1,hp));
            trial("Queue.Repto."+dagger+".single",()->reptoThorns(dagger,3,3));
        }
        for(int a:TRIO) for(int b:TRIO) if(a!=b) trial("Pair."+species(a)+"."+species(b),()->pair(a,b));
        for(String level:System.getProperty("enemy.levels","0,4,9,17,18,19,20").split(",")) {
            int a=Integer.parseInt(level);
            for(int k:BOSSES) trial("Power."+species(k)+".A"+a,()->effects(k,a));
            trial("Shield.A"+a,()->effects(SPIRE_SHIELD,a));
            for(int k:new int[]{GREMLIN_LEADER,AWAKENED_ONE})
                trial("Escape."+species(k)+".A"+a,()->escape(a,k));
            for(int hp:new int[]{52,53}) trial("Queue."+hp+".A"+a,()->endTurnQueue(a,hp));
            trial("Queue.Draw.A"+a,()->queuedDraw(a));
            for(int slot:new int[]{0,1,2}) for(boolean revive:new boolean[]{false,true})
                for(boolean thorns:new boolean[]{false,true})
                    trial("Darkling."+slot+"."+(revive?"Revive":"Wait")+"."+
                            (thorns?"Thorns":"Poison")+".A"+a,()->darklings(a,slot,revive,thorns));
            if(a>=17) for(boolean frost:new boolean[]{false,true})
                trial("Constricted."+(frost?"Frost":"Lightning")+".A"+a,()->constriction(a,frost));
            for(int n:new int[]{9,10,11}) trial("Burst."+n+".A"+a,()->burst(n,a));
            trial("Stasis.Draw.A"+a,()->stasis(a,true));
            trial("Stasis.Discard.A"+a,()->stasis(a,false));
            for(int k:new int[]{THE_GUARDIAN,CORRUPT_HEART})
                for(String card:new String[]{"Whirlwind","Strike_R","Twin Strike","Pommel Strike"})
                    trial("Lethal."+species(k)+"."+card.replace(" ","")+".A"+a,()->lastHit(k,a,card));
            for(int k:new int[]{THE_GUARDIAN,CORRUPT_HEART})
                for(String power:new String[]{"After Image","Rage"})
                    trial("Reactive."+species(k)+"."+power.replace(" ","")+".A"+a,()->reactiveLastHit(k,a,power));
        }
        Log.info("ENEMY BOSS cases="+cases+" verified="+verified+" actions="+actions+" halves="+halves+
                " drinks="+drinks+" powers="+powers+" failed="+failures);
        if(cases==0 || failures!=0) throw new AssertionError("Boss check failed",first);
    }
}
