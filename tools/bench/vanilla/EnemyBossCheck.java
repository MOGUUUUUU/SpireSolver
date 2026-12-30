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
import sts1solver.fast.vanilla.BattlePlanner;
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
    private static final java.util.Map<String,Integer> groupPassed=new java.util.LinkedHashMap<>();
    private static final java.util.Map<String,Integer> groupFailed=new java.util.LinkedHashMap<>();
    private static Throwable first;
    private static String label;
    private static void require(boolean ok,String message) {
        if(!ok) throw new AssertionError(label+" "+message);
    }
    private static String key(int k) {
        return k==AWAKENED_ONE?"Awakened One":k==TIME_EATER?"Time Eater":"Donu and Deca";
    }
    private static void trial(String name,Runnable work) {
        String group=name.split("\\.")[0];
        if(!FILTER.contains("all") && !FILTER.contains(name) && !FILTER.contains(group)) return;
        label=name;
        cases++;
        EnemyCheck.resetTrace();
        try {
            work.run();
            require(!World.anyInstalled() && !Driver.isInstalled(),"Leaked mirror");
            groupPassed.put(group,groupPassed.getOrDefault(group,0)+1);
            Log.info("ENEMY BOSS PASS "+name);
        } catch(Exception | AssertionError t) {
            failures++;
            groupFailed.put(group,groupFailed.getOrDefault(group,0)+1);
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
            // Lightning kills Spire Growth during callEndOfTurnActions(), before
            // room.endTurn() is entered, so Constricted never queues.
            require(trace.c.s.won() && trace.c.player().hp==s.maxHealth,"Lethal Lightning must skip Constricted");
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
    private static void darklingEndTurnKill(boolean lightning) {
        Synthetic.Spec spec=EnemyCheck.spec(DARKLING,20);
        Arrays.fill(spec.deck,"Strike_R");
        spec.relics=lightning?new String[0]:new String[]{"StoneCalendar"};
        if(lightning) {
            spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
            spec.playerClassEnum=AbstractPlayer.PlayerClass.DEFECT;
        }
        ExecutionCheck.room(spec);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            if(lightning) {
                p.powers.add(new com.megacrit.cardcrawl.powers.ElectroPower(p));
                p.channelOrb(new com.megacrit.cardcrawl.orbs.Lightning());
            } else p.getRelic("StoneCalendar").counter=7;
            for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) {
                m.currentHealth=lightning?1:52;
                m.currentBlock=0;
            }
            Trace t=new Trace(w);
            require(t.c.s.live()==3,"Expected three live Darklings");
            int rolls=t.c.s.ai.counter();
            t.end();
            require(t.c.s.won() && t.c.s.ai.counter()==rolls,"Early kill queued Darkling moves");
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
    private static void sadisticShifting() {
        Synthetic.Spec s=EnemyCheck.spec(TRANSIENT,0);
        s.deck=new String[]{"Strike_R","Defend_R","Defend_R","Defend_R","Defend_R"};
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            p.powers.add(new com.megacrit.cardcrawl.powers.SadisticPower(p,5));
            p.hand.clear();
            p.hand.addToTop(CardLibrary.getCard("Strike_R").makeCopy());
            Trace t=new Trace(w);
            int hpBefore=t.c.s.enemies[0].hp;
            require(t.card("Strike_R",0),"No Strike_R");
            require(t.c.s.enemies[0].hp==hpBefore-6 && t.c.s.enemies[0].power("Strength")==-6,
                    "Unexpected Transient state: hp="+t.c.s.enemies[0].hp+" str="+t.c.s.enemies[0].power("Strength"));
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void parasiteSuck(boolean flameBarrier) {
        Synthetic.Spec s=EnemyCheck.spec(SHELLED_PARASITE,0);
        s.maxHealth=80;
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
            m.maxHealth=70;
            m.currentHealth=flameBarrier?70:3;
            m.setMove((byte)3,AbstractMonster.Intent.ATTACK_BUFF,10);
            m.createIntent();
            if(flameBarrier) p.powers.add(new com.megacrit.cardcrawl.powers.FlameBarrierPower(p,4));
            else p.powers.add(new com.megacrit.cardcrawl.powers.ThornsPower(p,3));
            Trace t=new Trace(w);
            t.end();
            int expected=flameBarrier?66:10;
            require(t.c.s.enemies[0].alive() && t.c.s.enemies[0].hp==expected,
                    "Expected Parasite HP "+expected+" got "+t.c.s.enemies[0].hp);
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void exploderOrder(boolean lethalPlayer) {
        Synthetic.Spec s=EnemyCheck.spec(EXPLODER,0);
        s.encounterKey="3 Shapes";
        s.maxHealth=80;
        s.relics=new String[]{"Gremlin Horn","Centennial Puzzle"};
        s.deck=new String[]{"Strike_R","Defend_R","Bash","Anger","Cleave","Pommel Strike","Shrug It Off","Clash"};
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            p.currentHealth=lethalPlayer?20:60;
            List<AbstractMonster> list=AbstractDungeon.getMonsters().monsters;
            list.clear();
            AbstractMonster exploder=new com.megacrit.cardcrawl.monsters.beyond.Exploder(-200f,0f);
            AbstractMonster repulsor=new com.megacrit.cardcrawl.monsters.beyond.Repulsor(100f,0f);
            exploder.init(); repulsor.init();
            exploder.powers.add(new com.megacrit.cardcrawl.powers.ExplosivePower(exploder,1));
            exploder.powers.add(new com.megacrit.cardcrawl.powers.CorpseExplosionPower(exploder));
            exploder.setMove((byte)2,AbstractMonster.Intent.UNKNOWN); exploder.createIntent();
            repulsor.setMove((byte)1,AbstractMonster.Intent.DEBUFF); repulsor.createIntent();
            list.add(exploder); list.add(repulsor);
            Trace t=new Trace(w);
            t.end();
            if(lethalPlayer) require(!t.c.s.player.alive() && t.c.s.enemies[1].hp==repulsor.maxHealth,
                    "Lethal explosion should skip Corpse Explosion");
            else require(t.c.s.player.alive() && t.c.s.enemies[1].hp<repulsor.maxHealth,
                    "Surviving explosion should trigger Corpse Explosion");
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void constrictedLethal(boolean stoneCalendar) {
        Synthetic.Spec s=EnemyCheck.spec(SPIRE_GROWTH,0);
        s.maxHealth=80;
        if(stoneCalendar) s.relics=new String[]{"StoneCalendar"};
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
            p.currentHealth=50;
            m.currentHealth=5;
            p.powers.add(new com.megacrit.cardcrawl.powers.ConstrictedPower(p,m,10));
            if(stoneCalendar) p.getRelic("StoneCalendar").counter=7;
            else p.powers.add(new com.megacrit.cardcrawl.powers.CombustPower(p,1,5));
            Trace t=new Trace(w);
            t.end();
            // Stone Calendar kills before room.endTurn() (no Constricted);
            // Combust kills inside room.endTurn() after Constricted is queued.
            require(t.c.s.ended && t.c.s.player.hp==(stoneCalendar?50:39),
                    "Unexpected Constricted HP, hp="+t.c.s.player.hp);
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void constrictedCalendarMetallicize() {
        Synthetic.Spec s=EnemyCheck.spec(SPIRE_GROWTH,0);
        s.maxHealth=80;
        s.relics=new String[]{"StoneCalendar"};
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
            p.currentHealth=50;
            m.currentHealth=5;
            p.powers.add(new com.megacrit.cardcrawl.powers.ConstrictedPower(p,m,10));
            p.powers.add(new com.megacrit.cardcrawl.powers.MetallicizePower(p,4));
            p.getRelic("StoneCalendar").counter=7;
            Trace t=new Trace(w);
            t.end();
            require(t.c.s.ended && t.c.s.player.hp==50 && t.c.s.player.block==4,
                    "Calendar + Metallicize must keep block and skip Constricted: hp="+t.c.s.player.hp+" block="+t.c.s.player.block);
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void constrictedRoomPower(boolean omega) {
        for(int order=0;order<2;order++) {
            Synthetic.Spec s=EnemyCheck.spec(SPIRE_GROWTH,0);
            s.maxHealth=80;
            ExecutionCheck.room(s);
            World w=World.captureLive();
            w.install(); Driver.begin();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
                p.currentHealth=50;
                m.currentHealth=5;
                if(order==0) p.powers.add(new com.megacrit.cardcrawl.powers.ConstrictedPower(p,m,10));
                if(omega) p.powers.add(new com.megacrit.cardcrawl.powers.watcher.OmegaPower(p,50));
                else p.powers.add(new com.megacrit.cardcrawl.powers.TheBombPower(p,1,40));
                if(order==1) p.powers.add(new com.megacrit.cardcrawl.powers.ConstrictedPower(p,m,10));
                Trace t=new Trace(w);
                t.end();
                require(t.c.s.ended && t.c.s.player.hp==40,
                        "Constricted must still hit after lethal "+(omega?"Omega":"Bomb")+", hp="+t.c.s.player.hp);
            } finally { Driver.end(); w.uninstall(); }
        }
    }
    private static void constrictedJuggernaut() {
        Synthetic.Spec s=EnemyCheck.spec(SPIRE_GROWTH,0);
        s.maxHealth=80;
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
            p.currentHealth=50;
            m.currentHealth=5;
            p.powers.add(new com.megacrit.cardcrawl.powers.ConstrictedPower(p,m,10));
            p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,5));
            p.powers.add(new com.megacrit.cardcrawl.powers.MetallicizePower(p,1));
            Trace t=new Trace(w);
            t.end();
            require(t.c.s.ended && t.c.s.player.hp==50 && t.c.s.player.block==1,
                    "Lethal Metallicize+Juggernaut must skip Constricted: hp="+t.c.s.player.hp+" block="+t.c.s.player.block);
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void constrictedButtonControls() {
        // 0: Calendar, 1: Calendar+Metallicize 4, 2: Combust, 3: Omega, 4: Bomb, 5: Juggernaut, 6: Lightning
        int[] expectedHp={50,50,39,40,40,50,50};
        int[] expectedBlock={0,4,0,0,0,1,0};
        for(int mode=0;mode<expectedHp.length;mode++) {
            Synthetic.Spec s=EnemyCheck.spec(SPIRE_GROWTH,0);
            s.maxHealth=80;
            if(mode==0 || mode==1) s.relics=new String[]{"StoneCalendar"};
            if(mode==6) {
                s.playerClass="com.megacrit.cardcrawl.characters.Defect";
                s.playerClassEnum=AbstractPlayer.PlayerClass.DEFECT;
            }
            ExecutionCheck.room(s);
            World w=World.captureLive();
            w.install(); Driver.begin();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
                p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
                p.currentHealth=50;
                m.currentHealth=mode==6?3:5;
                p.powers.add(new com.megacrit.cardcrawl.powers.ConstrictedPower(p,m,10));
                if(mode==0 || mode==1) p.getRelic("StoneCalendar").counter=7;
                if(mode==1) p.powers.add(new com.megacrit.cardcrawl.powers.MetallicizePower(p,4));
                if(mode==2) p.powers.add(new com.megacrit.cardcrawl.powers.CombustPower(p,1,5));
                if(mode==3) p.powers.add(new com.megacrit.cardcrawl.powers.watcher.OmegaPower(p,50));
                if(mode==4) p.powers.add(new com.megacrit.cardcrawl.powers.TheBombPower(p,1,40));
                if(mode==5) {
                    p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,5));
                    p.powers.add(new com.megacrit.cardcrawl.powers.MetallicizePower(p,1));
                }
                if(mode==6) p.channelOrb(new com.megacrit.cardcrawl.orbs.Lightning());
                Driver.pressEndTurnButton();
                Driver.drain(5000,3000);
                require(Driver.combatOver() && p.currentHealth==expectedHp[mode] && p.currentBlock==expectedBlock[mode],
                        "Button-path mode "+mode+" expected hp="+expectedHp[mode]+" block="+expectedBlock[mode]
                                +" got hp="+p.currentHealth+" block="+p.currentBlock);
            } finally { Driver.end(); w.uninstall(); }
        }
    }
    private static void bookCubeOneHitEvolve() {
        Synthetic.Spec s=EnemyCheck.spec(BOOK_OF_STABBING,0);
        s.relics=new String[]{"Runic Cube"};
        s.maxHealth=80;
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
            if(!m.hasPower("Painful Stabs")) m.powers.add(new com.megacrit.cardcrawl.powers.PainfulStabsPower(m));
            m.setMove((byte)2,AbstractMonster.Intent.ATTACK,m.damage.get(1).base);
            m.createIntent();
            p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
            p.drawPile.addToTop(CardLibrary.getCard("Wound").makeCopy());
            p.gameHandSize=0;
            p.powers.add(new com.megacrit.cardcrawl.powers.EvolvePower(p,1));
            Trace t=new Trace(w);
            t.end();
            require(t.c.s.hand.n==2 && t.c.s.discard.n==0,
                    "1-hit Painful Stabs Wound must land before Evolve draws: hand="+t.c.s.hand.n+" discard="+t.c.s.discard.n);
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void parasiteDischargeOrder() {
        for(int order=0;order<2;order++) {
            Synthetic.Spec s=EnemyCheck.spec(SHELLED_PARASITE,0);
            s.playerClass="com.megacrit.cardcrawl.characters.Defect";
            s.playerClassEnum=AbstractPlayer.PlayerClass.DEFECT;
            s.maxHealth=80;
            ExecutionCheck.room(s);
            World w=World.captureLive();
            w.install(); Driver.begin();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                List<AbstractMonster> list=AbstractDungeon.getMonsters().monsters;
                AbstractMonster m0=list.get(0);
                AbstractMonster m1=new com.megacrit.cardcrawl.monsters.city.ShelledParasite(100f,0f);
                m1.init();
                m1.maxHealth=m1.currentHealth=180;
                m1.setMove((byte)4,AbstractMonster.Intent.STUN); m1.createIntent();
                list.add(m1);
                m0.currentHealth=1;
                m0.setMove((byte)3,AbstractMonster.Intent.ATTACK_BUFF,10); m0.createIntent();
                p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
                p.currentBlock=9;
                p.channelOrb(new com.megacrit.cardcrawl.orbs.Dark());
                p.channelOrb(new com.megacrit.cardcrawl.orbs.Plasma());
                p.channelOrb(new com.megacrit.cardcrawl.orbs.Plasma());
                if(order==0) p.powers.add(new com.megacrit.cardcrawl.powers.StaticDischargePower(p,1));
                p.powers.add(new com.megacrit.cardcrawl.powers.ThornsPower(p,3));
                if(order==1) p.powers.add(new com.megacrit.cardcrawl.powers.StaticDischargePower(p,1));
                Trace t=new Trace(w);
                t.end();
                int expectedOther=order==0?168:180;
                require(t.c.s.enemies[0].hp==0 && t.c.s.enemies[1].hp==expectedOther,
                        "Parasite retaliation order "+order+" expected other="+expectedOther+" got "+t.c.s.enemies[1].hp);
            } finally { Driver.end(); w.uninstall(); }
        }
    }
    private static void sporeCloudCombust() {
        Synthetic.Spec s=EnemyCheck.spec(FUNGI_BEAST,0);
        s.encounterKey="2 Fungi Beasts";
        s.maxHealth=80;
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            p.powers.add(new com.megacrit.cardcrawl.powers.CombustPower(p,1,5));
            AbstractDungeon.getMonsters().monsters.get(0).currentHealth=5;
            AbstractDungeon.getMonsters().monsters.get(1).currentHealth=40;
            Trace t=new Trace(w);
            t.end();
            require(t.c.s.player.power("Vulnerable")==1,
                    "Expected Vulnerable 1 after Combust Spore Cloud, got "+t.c.s.player.power("Vulnerable"));
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void bookCube() {
        Synthetic.Spec s=EnemyCheck.spec(BOOK_OF_STABBING,0);
        s.relics=new String[]{"Runic Cube"};
        s.maxHealth=80;
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
            if(!m.hasPower("Painful Stabs")) m.powers.add(new com.megacrit.cardcrawl.powers.PainfulStabsPower(m));
            Reflect.set(m.getClass(),"stabCount",m,2);
            m.setMove((byte)1,AbstractMonster.Intent.ATTACK,m.damage.get(0).base,2,true);
            m.createIntent();
            p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
            p.drawPile.addToTop(CardLibrary.getCard("Strike_R").makeCopy());
            p.gameHandSize=0;
            Trace t=new Trace(w);
            t.end();
            require(t.c.s.hand.n==1 && t.c.s.discard.n==2,
                    "Painful Stabs Wounds must queue behind Book hits: hand="+t.c.s.hand.n+" discard="+t.c.s.discard.n);
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void staticDischargeRod(boolean buffer) {
        Synthetic.Spec s=EnemyCheck.spec(JAW_WORM,0);
        s.playerClass="com.megacrit.cardcrawl.characters.Defect";
        s.playerClassEnum=AbstractPlayer.PlayerClass.DEFECT;
        s.relics=new String[]{"TungstenRod"};
        s.maxHealth=80;
        ExecutionCheck.room(s);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
            p.hand.clear();
            p.currentBlock=m.getIntentBaseDmg()-1;
            p.powers.add(new com.megacrit.cardcrawl.powers.StaticDischargePower(p,1));
            if(buffer) p.powers.add(new com.megacrit.cardcrawl.powers.BufferPower(p,1));
            Trace t=new Trace(w);
            t.end();
            require(t.c.s.orbCount==(buffer?0:1),
                    "Static Discharge + Rod"+(buffer?"+Buffer":"")+" orbCount="+t.c.s.orbCount);
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void turnStartBoundary(boolean juggernaut) {
        com.megacrit.cardcrawl.helpers.controller.CInputActionSet.select=
                new com.megacrit.cardcrawl.helpers.controller.CInputAction(0);
        for(boolean button:new boolean[]{false,true}) {
            Synthetic.Spec spec=EnemyCheck.spec(SPIRE_GROWTH,0);
            spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
            spec.playerClassEnum=AbstractPlayer.PlayerClass.DEFECT;
            spec.maxHealth=50;
            if(!juggernaut) spec.relics=new String[]{"Runic Cube"};
            ExecutionCheck.room(spec);
            World w=World.captureLive();
            w.install(); Driver.begin();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
                p.currentHealth=50; m.currentHealth=5;
                p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
                p.powers.add(new com.megacrit.cardcrawl.powers.ConstrictedPower(p,m,10));
                if(juggernaut) {
                    p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,5));
                    p.powers.add(new com.megacrit.cardcrawl.powers.MetallicizePower(p,1));
                    p.channelOrb(new com.megacrit.cardcrawl.orbs.Frost());
                } else {
                    p.hand.addToTop(CardLibrary.getCopy("Burn"));
                    p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
                    p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
                }
                State s=VanillaCheck.capture();
                if(!button) {
                    VanillaCheck.run(s,Move.END_TURN);
                    String diff=VanillaCheck.mismatch(s);
                    require(diff==null,"direct mismatch: "+diff);
                } else {
                    new Combat(s).step(Move.END_TURN);
                    require(Driver.pressEndTurnButton(),"button press failed");
                    GameActionManager gam=AbstractDungeon.actionManager;
                    for(int i=0;i<500;i++) {
                        AbstractDungeon.getCurrRoom().update();
                        if(m.currentHealth==0 && gam.actions.isEmpty() && gam.currentAction==null) break;
                    }
                    require(m.currentHealth==0 && gam.actions.isEmpty() && gam.currentAction==null,"button unsettled");
                }
                int expectedHp=juggernaut?50:48;
                int expectedBlock=juggernaut?3:0;
                require(s.player.hp==expectedHp && p.currentHealth==expectedHp
                        && s.player.block==expectedBlock && p.currentBlock==expectedBlock,
                        (juggernaut?"Frost":"Burn")+" "+(button?"button":"direct")
                                +" hp="+s.player.hp+"/"+p.currentHealth+" block="+s.player.block+"/"+p.currentBlock);
            } finally { Driver.end(); w.uninstall(); }
        }
    }
    private static void endTurnOrbOrder() {
        Synthetic.Spec spec=EnemyCheck.spec(JAW_WORM,0);
        spec.seed=80561L;
        spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
        spec.playerClassEnum=AbstractPlayer.PlayerClass.DEFECT;
        spec.relics=new String[]{"Gremlin Horn"};
        spec.maxHealth=50;
        ExecutionCheck.room(spec);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            ArrayList<AbstractMonster> list=AbstractDungeon.getMonsters().monsters;
            while(list.size()<3) {
                AbstractMonster extra=new com.megacrit.cardcrawl.monsters.exordium.JawWorm(200f*list.size(),0f);
                extra.init(); extra.createIntent();
                list.add(extra);
            }
            p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
            p.drawPile.addToTop(CardLibrary.getCopy("Defend_R"));
            p.currentHealth=50;
            list.get(0).currentHealth=5; list.get(1).currentHealth=3; list.get(2).currentHealth=6;
            p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,5));
            p.powers.add(new com.megacrit.cardcrawl.powers.MetallicizePower(p,1));
            p.powers.add(new com.megacrit.cardcrawl.powers.ConfusionPower(p));
            p.channelOrb(new com.megacrit.cardcrawl.orbs.Lightning());
            AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
            State s=VanillaCheck.capture();
            s.vars.put("card.skipEnemies",1);
            VanillaCheck.run(s,Move.END_TURN);
            String diff=VanillaCheck.mismatch(s);
            require(diff==null,"orb order mismatch: "+diff);
            require(s.enemies[0].hp==0 && s.enemies[1].hp==0 && s.enemies[2].hp==6,
                    "Expected enemy HP 0,0,6 got "+s.enemies[0].hp+","+s.enemies[1].hp+","+s.enemies[2].hp);
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void lightningCorpseExplosion() {
        com.megacrit.cardcrawl.helpers.controller.CInputActionSet.select=
                new com.megacrit.cardcrawl.helpers.controller.CInputAction(0);
        for(boolean button:new boolean[]{false,true}) {
            Synthetic.Spec spec=EnemyCheck.spec(JAW_WORM,0);
            spec.seed=80561L;
            spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
            spec.playerClassEnum=AbstractPlayer.PlayerClass.DEFECT;
            spec.maxHealth=80;
            ExecutionCheck.room(spec);
            World w=World.captureLive();
            w.install(); Driver.begin();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                ArrayList<AbstractMonster> list=AbstractDungeon.getMonsters().monsters;
                while(list.size()<3) {
                    AbstractMonster extra=new com.megacrit.cardcrawl.monsters.exordium.JawWorm(200f*list.size(),0f);
                    extra.init(); extra.createIntent();
                    list.add(extra);
                }
                p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
                p.currentHealth=48;
                list.get(0).currentHealth=3; list.get(0).maxHealth=40;
                list.get(1).currentHealth=list.get(1).maxHealth=39;
                list.get(2).currentHealth=list.get(2).maxHealth=42;
                list.get(0).powers.add(new com.megacrit.cardcrawl.powers.CorpseExplosionPower(list.get(0)));
                p.channelOrb(new com.megacrit.cardcrawl.orbs.Lightning());
                p.channelOrb(new com.megacrit.cardcrawl.orbs.Lightning());
                State s=VanillaCheck.capture();
                if(!button) {
                    VanillaCheck.run(s,Move.END_TURN);
                    String diff=VanillaCheck.mismatch(s);
                    require(diff==null,"Lightning+Corpse direct mismatch: "+diff);
                } else {
                    new Combat(s).step(Move.END_TURN);
                    require(Driver.pressEndTurnButton(),"Lightning+Corpse button press failed");
                    GameActionManager gam=AbstractDungeon.actionManager;
                    int i=0;
                    for(;i<2000;i++) {
                        AbstractDungeon.getCurrRoom().update();
                        if(GameActionManager.turn>=2 && gam.actions.isEmpty() && gam.currentAction==null
                                && !p.endTurnQueued && !p.isEndingTurn) break;
                    }
                    require(i<2000,"Lightning+Corpse button did not settle");
                }
                require(!s.won() && s.turn==2 && GameActionManager.turn==2
                        && s.player.hp==37 && p.currentHealth==37
                        && s.enemies[2].hp==2 && list.get(2).currentHealth==2,
                        "Lightning+Corpse "+(button?"button":"direct")+" hp="+s.player.hp+"/"+p.currentHealth
                                +" m2="+s.enemies[2].hp+"/"+list.get(2).currentHealth+" turn="+s.turn+"/"+GameActionManager.turn);
            } finally { Driver.end(); w.uninstall(); }
        }
    }
    private static void constrictedFullBurnAndEvolve(boolean burn) {
        com.megacrit.cardcrawl.helpers.controller.CInputActionSet.select=
                new com.megacrit.cardcrawl.helpers.controller.CInputAction(0);
        for(boolean button:new boolean[]{false,true}) {
            Synthetic.Spec spec=EnemyCheck.spec(SPIRE_GROWTH,0);
            spec.seed=80561L;
            spec.relics=new String[]{"Runic Cube"};
            spec.maxHealth=80;
            ExecutionCheck.room(spec);
            World w=World.captureLive();
            w.install(); Driver.begin();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
                p.currentHealth=50;
                p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
                p.powers.add(new com.megacrit.cardcrawl.powers.ConstrictedPower(p,m,10));
                if(burn) {
                    p.hand.addToTop(CardLibrary.getCopy("Burn"));
                    for(int i=0;i<9;i++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
                    p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
                    m.currentHealth=5;
                    p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
                } else {
                    for(String id:new String[]{"Bash","Strike_R","Defend_R","Strike_R","Defend_R","Bash","Defend_R","Strike_R","Wound"})
                        p.drawPile.addToTop(CardLibrary.getCopy(id));
                    p.powers.add(new com.megacrit.cardcrawl.powers.EvolvePower(p,1));
                }
                State s=VanillaCheck.capture();
                if(!button) {
                    VanillaCheck.run(s,Move.END_TURN);
                    String diff=VanillaCheck.mismatch(s);
                    require(diff==null,(burn?"Burn10":"CubeEvolve")+" direct mismatch: "+diff);
                } else {
                    new Combat(s).step(Move.END_TURN);
                    require(Driver.pressEndTurnButton(),"button press failed");
                    GameActionManager gam=AbstractDungeon.actionManager;
                    int i=0;
                    for(;i<2000;i++) {
                        if(!burn && i==25) {
                            Driver.Drain d=Driver.drain(4000,3000);
                            if(d.settled && GameActionManager.turn>=2) break;
                        }
                        AbstractDungeon.getCurrRoom().update();
                        if((m.currentHealth==0 || GameActionManager.turn>=2 && !p.endTurnQueued && !p.isEndingTurn)
                                && gam.actions.isEmpty() && gam.currentAction==null) break;
                    }
                    require(i<2000,"button did not settle");
                }
                if(burn) {
                    require(s.player.hp==48 && p.currentHealth==48 && s.enemies[0].hp==0 && m.currentHealth==0,
                            "Burn10 "+(button?"button":"direct")+" hp="+s.player.hp+"/"+p.currentHealth);
                } else {
                    require(s.player.hp==24 && p.currentHealth==24 && s.hand.n==7 && p.hand.size()==7,
                            "CubeEvolve "+(button?"button":"direct")+" hp="+s.player.hp+"/"+p.currentHealth
                                    +" hand="+s.hand.n+"/"+p.hand.size());
                }
            } finally { Driver.end(); w.uninstall(); }
        }
    }

    private static void endTurnBoundaryCase(int variant) {
        com.megacrit.cardcrawl.helpers.controller.CInputActionSet.select=
                new com.megacrit.cardcrawl.helpers.controller.CInputAction(0);
        for(boolean button:new boolean[]{false,true}) {
            Synthetic.Spec spec;
            if(variant==0) {
                spec=EnemyCheck.spec(SPIRE_GROWTH,0);
                spec.relics=new String[]{"Runic Cube","Runic Pyramid","Dead Branch"};
            } else if(variant==1) {
                spec=new Synthetic.Spec();
                spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.JawWorm","com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
                spec.relics=new String[]{"Charon's Ashes","Gremlin Horn","Runic Pyramid","Dead Branch"};
            } else {
                spec=new Synthetic.Spec();
                spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
                spec.relics=new String[]{"Runic Cube"};
            }
            spec.seed=80561L;
            spec.maxHealth=80;
            ExecutionCheck.room(spec);
            World w=World.captureLive();
            w.install(); Driver.begin();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                java.util.List<AbstractMonster> ms=AbstractDungeon.getMonsters().monsters;
                p.currentHealth=50;
                p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
                com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=5;
                if(variant==0) {
                    ms.get(0).currentHealth=18;
                    p.powers.add(new com.megacrit.cardcrawl.powers.ConstrictedPower(p,ms.get(0),10));
                    p.powers.add(new com.megacrit.cardcrawl.powers.EvolvePower(p,1));
                    p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
                    p.hand.addToTop(CardLibrary.getCopy("Dazed"));
                    for(int i=0;i<7;i++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
                    for(int i=0;i<3;i++) p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
                } else if(variant==1) {
                    ms.get(0).currentHealth=3; ms.get(1).currentHealth=9;
                    p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
                    p.hand.addToTop(CardLibrary.getCopy("Dazed"));
                    for(int i=0;i<9;i++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
                    p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
                } else {
                    ms.get(0).currentHealth=6; ms.get(0).currentBlock=12;
                    p.powers.add(new com.megacrit.cardcrawl.powers.CombustPower(p,1,5));
                    p.powers.add(new com.megacrit.cardcrawl.powers.EvolvePower(p,1));
                    p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
                    for(String id:new String[]{"Bash","Strike_R","Defend_R","Strike_R","Defend_R","Bash","Defend_R","Strike_R","Wound","Wound"})
                        p.drawPile.addToTop(CardLibrary.getCopy(id));
                }
                State s=VanillaCheck.capture();
                int last=s.enemies.length-1;
                if(!button) {
                    VanillaCheck.run(s,Move.END_TURN);
                    String diff=VanillaCheck.mismatch(s);
                    require(diff==null,"endTurnBoundary variant="+variant+" direct mismatch: "+diff);
                } else {
                    new Combat(s).step(Move.END_TURN);
                    require(Driver.pressEndTurnButton(),"end turn button failed");
                    GameActionManager gam=AbstractDungeon.actionManager;
                    int i=0;
                    for(;i<2000;i++) {
                        if(i==150) {
                            Driver.Drain d=Driver.drain(4000,3000);
                            if(d.settled && GameActionManager.turn>=2) break;
                        }
                        AbstractDungeon.getCurrRoom().update();
                        if((ms.get(last).currentHealth==0 || GameActionManager.turn>=2 && !p.endTurnQueued && !p.isEndingTurn)
                                && gam.actions.isEmpty() && gam.currentAction==null) break;
                    }
                    require(i<2000,"button did not settle");
                    String diff=VanillaCheck.mismatch(s);
                    require(diff==null,"endTurnBoundary variant="+variant+" button mismatch: "+diff);
                }
                if(variant==0) require(!s.won() && s.player.hp==24 && s.enemies[0].hp==6 && s.draw.n==1 && !"Wound".equals(s.card(s.hand.top()).id),"CubeBranchBoundary");
                else if(variant==1) require(!s.won() && s.player.hp==39 && s.enemies[1].hp==6 && s.draw.n==1 && !"Wound".equals(s.card(s.hand.top()).id),"EtherealAshesHorn");
                else require(s.won() && s.player.hp==49 && s.turn==1,"CombustCubeBlock");
            } finally { Driver.end(); w.uninstall(); }
        }
    }
    private static void specimenEvolvePoison() {
        com.megacrit.cardcrawl.helpers.controller.CInputActionSet.select=
                new com.megacrit.cardcrawl.helpers.controller.CInputAction(0);
        for(boolean button:new boolean[]{false,true}) {
            Synthetic.Spec spec=new Synthetic.Spec();
            spec.seed=80561L; spec.maxHealth=80;
            spec.monsters=new String[]{
                    "com.megacrit.cardcrawl.monsters.exordium.JawWorm",
                    "com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
            spec.relics=new String[]{"The Specimen","Runic Cube"};
            ExecutionCheck.room(spec);
            World w=World.captureLive();
            w.install(); Driver.begin();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                java.util.List<AbstractMonster> ms=AbstractDungeon.getMonsters().monsters;
                p.currentHealth=50;
                p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
                com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=5;
                ms.get(0).currentHealth=3; ms.get(0).currentBlock=15;
                ms.get(0).powers.add(new PoisonPower(ms.get(0),p,2));
                ms.get(1).currentHealth=8; ms.get(1).currentBlock=11;
                p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
                p.powers.add(new com.megacrit.cardcrawl.powers.CombustPower(p,1,5));
                p.powers.add(new com.megacrit.cardcrawl.powers.EvolvePower(p,1));
                for(int i=0;i<7;i++) p.drawPile.addToTop(CardLibrary.getCopy("Strike_R"));
                p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
                p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
                State s=VanillaCheck.capture();
                if(!button) {
                    World root=World.captureLive();
                    BattlePlanner bp=new BattlePlanner(s.copy());
                    bp.advanceTo(2000);
                    require(bp.best()!=null && bp.best().hp==38 && bp.best().turn==2,
                            "Specimen+Evolve planner must find 38 HP turn-2 win");
                    VanillaReplay vr=new VanillaReplay(bp);
                    Solver.Result res=vr.verify(root,System.currentTimeMillis(),bp.generated());
                    require(res!=null,"Specimen+Evolve plan must verify: "+vr.reason());
                    root.install();
                    try {
                        VanillaCheck.run(s,Move.END_TURN);
                        String diff=VanillaCheck.mismatch(s);
                        require(diff==null,"Specimen direct mismatch: "+diff);
                    } finally { root.uninstall(); }
                } else {
                    new Combat(s).step(Move.END_TURN);
                    require(Driver.pressEndTurnButton(),"Specimen end turn button failed");
                    GameActionManager gam=AbstractDungeon.actionManager;
                    int i=0;
                    for(;i<2000;i++) {
                        if(i==150) {
                            Driver.Drain d=Driver.drain(4000,3000);
                            if(d.settled && GameActionManager.turn>=2) break;
                        }
                        AbstractDungeon.getCurrRoom().update();
                        if((ms.get(1).currentHealth==0 || GameActionManager.turn>=2 && !p.endTurnQueued && !p.isEndingTurn)
                                && gam.actions.isEmpty() && gam.currentAction==null) break;
                    }
                    require(i<2000,"Specimen button did not settle");
                    String diff=VanillaCheck.mismatch(s);
                    require(diff==null,"Specimen button mismatch: "+diff);
                }
                require(!s.won() && s.player.hp==38 && s.turn==2 && s.enemies[1].hp==2 && s.enemies[1].power("Poison")==2,
                        "Specimen transfer must not tick poison on same turn");
            } finally { Driver.end(); w.uninstall(); }
        }
    }
    private static void darkEmbraceFeelNoPainOrder() {
        for(boolean deFirst:new boolean[]{false,true}) {
            Synthetic.Spec spec=new Synthetic.Spec();
            spec.seed=80560L; spec.maxHealth=80;
            spec.monsters=new String[]{
                    "com.megacrit.cardcrawl.monsters.exordium.JawWorm",
                    "com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
            ExecutionCheck.room(spec);
            World w=World.captureLive();
            w.install(); Driver.begin();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                java.util.List<AbstractMonster> ms=AbstractDungeon.getMonsters().monsters;
                p.currentHealth=50;
                ms.get(0).currentHealth=6; ms.get(1).currentHealth=12;
                p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
                p.hand.addToTop(CardLibrary.getCopy("Dazed"));
                p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
                if(deFirst) {
                    p.powers.add(new com.megacrit.cardcrawl.powers.DarkEmbracePower(p,1));
                    p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,6));
                    p.powers.add(new com.megacrit.cardcrawl.powers.FeelNoPainPower(p,3));
                } else {
                    p.powers.add(new com.megacrit.cardcrawl.powers.FeelNoPainPower(p,3));
                    p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,6));
                    p.powers.add(new com.megacrit.cardcrawl.powers.DarkEmbracePower(p,1));
                }
                p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
                State s=VanillaCheck.capture();
                VanillaCheck.run(s,Move.END_TURN);
                String diff=VanillaCheck.mismatch(s);
                require(diff==null,"DE/FNP order deFirst="+deFirst+" mismatch: "+diff);
                if(deFirst) require(s.won() && s.player.hp==50 && s.turn==1,"DE before FNP must win at 50 HP");
                else require(!s.won() && s.player.hp==42 && s.turn==2 && s.enemies[1].hp==6,"FNP before DE must leave 42 HP");
            } finally { Driver.end(); w.uninstall(); }
        }
    }
    private static void darkEmbraceAbacus() {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=80560L; spec.maxHealth=80;
        spec.monsters=new String[]{
                "com.megacrit.cardcrawl.monsters.exordium.JawWorm",
                "com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
        spec.relics=new String[]{"TheAbacus"};
        ExecutionCheck.room(spec);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            java.util.List<AbstractMonster> ms=AbstractDungeon.getMonsters().monsters;
            p.currentHealth=50;
            ms.get(0).currentHealth=6; ms.get(1).currentHealth=12;
            p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
            p.hand.addToTop(CardLibrary.getCopy("Dazed"));
            p.discardPile.addToTop(CardLibrary.getCopy("Wound"));
            p.powers.add(new com.megacrit.cardcrawl.powers.DarkEmbracePower(p,1));
            p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,6));
            p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            State s=VanillaCheck.capture();
            VanillaCheck.run(s,Move.END_TURN);
            String diff=VanillaCheck.mismatch(s);
            require(diff==null,"DE+Abacus mismatch: "+diff);
            require(s.won() && s.player.hp==50 && s.turn==1,"DE+Abacus must win at 50 HP");
        } finally { Driver.end(); w.uninstall(); }
    }
    private static void poisonReptoHorn() {
        for(boolean daggerPoison:new boolean[]{false,true}) {
            Synthetic.Spec spec=new Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
            spec.relics=new String[]{"Gremlin Horn"};
            ExecutionCheck.room(spec);
            World w=World.captureLive();
            w.install(); Driver.begin();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                java.util.List<AbstractMonster> ms=AbstractDungeon.getMonsters().monsters;
                p.currentHealth=50;
                ms.get(0).currentHealth=22;
                ms.get(1).currentHealth=3; ms.get(1).powers.add(new PoisonPower(ms.get(1),p,4));
                ms.get(2).currentHealth=23;
                if(daggerPoison) ms.get(2).powers.add(new PoisonPower(ms.get(2),p,2));
                p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
                p.discardPile.addToTop(CardLibrary.getCopy("Strike_R"));
                p.discardPile.addToTop(CardLibrary.getCopy("Strike_R"));
                p.discardPile.addToTop(CardLibrary.getCopy("Defend_R"));
                State s=VanillaCheck.capture();
                VanillaCheck.run(s,Move.END_TURN);
                String diff=VanillaCheck.mismatch(s);
                require(diff==null,"Repto poison Horn daggerPoison="+daggerPoison+" mismatch: "+diff);
                require(s.won() && s.player.hp==50 && s.hand.n==(daggerPoison?0:2),
                        "Repto poison Horn daggerPoison="+daggerPoison+" hand="+s.hand.n);
            } finally { Driver.end(); w.uninstall(); }
        }
    }
    private static void poisonGremlinLeaderAbacusJuggernaut() {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Gremlin Leader"; spec.maxHealth=80;
        spec.relics=new String[]{"Gremlin Horn","TheAbacus"};
        ExecutionCheck.room(spec);
        World w=World.captureLive();
        w.install(); Driver.begin();
        try {
            AbstractPlayer p=AbstractDungeon.player;
            java.util.List<AbstractMonster> ms=AbstractDungeon.getMonsters().monsters;
            p.currentHealth=50;
            ms.get(0).currentHealth=24; ms.get(1).currentHealth=13;
            ms.get(2).currentHealth=3; ms.get(2).powers.add(new PoisonPower(ms.get(2),p,4));
            p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,5));
            p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
            p.discardPile.addToTop(CardLibrary.getCopy("Strike_R"));
            p.discardPile.addToTop(CardLibrary.getCopy("Strike_R"));
            p.discardPile.addToTop(CardLibrary.getCopy("Defend_R"));
            State s=VanillaCheck.capture();
            VanillaCheck.run(s,Move.END_TURN);
            String diff=VanillaCheck.mismatch(s);
            require(diff==null,"GremlinLeader poison Horn+Abacus+Jugg mismatch: "+diff);
            require(s.won() && s.player.hp==50 && s.cardRandom.counter()==0,
                    "Minions must escape before Abacus triggers Juggernaut");
        } finally { Driver.end(); w.uninstall(); }
    }
    public static void run() {
        trial("Parity.SadisticShifting",EnemyBossCheck::sadisticShifting);
        trial("Parity.ParasiteSuck.Thorns",()->parasiteSuck(false));
        trial("Parity.ParasiteSuck.FlameBarrier",()->parasiteSuck(true));
        trial("Parity.Exploder.Survive",()->exploderOrder(false));
        trial("Parity.Exploder.Lethal",()->exploderOrder(true));
        trial("Parity.Constricted.Combust",()->constrictedLethal(false));
        trial("Parity.Constricted.Calendar",()->constrictedLethal(true));
        trial("Parity.Constricted.CalendarMetallicize",EnemyBossCheck::constrictedCalendarMetallicize);
        trial("Parity.Constricted.Omega",()->constrictedRoomPower(true));
        trial("Parity.Constricted.Bomb",()->constrictedRoomPower(false));
        trial("Parity.Constricted.Juggernaut",EnemyBossCheck::constrictedJuggernaut);
        trial("Parity.Constricted.ButtonPath",EnemyBossCheck::constrictedButtonControls);
        trial("Parity.Constricted.BurnCube",()->turnStartBoundary(false));
        trial("Parity.Constricted.FrostJuggernaut",()->turnStartBoundary(true));
        trial("Parity.EndTurn.OrbOrder",EnemyBossCheck::endTurnOrbOrder);
        trial("Parity.EndTurn.LightningCorpse",EnemyBossCheck::lightningCorpseExplosion);
        trial("Parity.Constricted.BurnFullHand",()->constrictedFullBurnAndEvolve(true));
        trial("Parity.Constricted.CubeEvolve",()->constrictedFullBurnAndEvolve(false));
        trial("Parity.EndTurn.CubeBranchBoundary",()->endTurnBoundaryCase(0));
        trial("Parity.EndTurn.EtherealAshesHorn",()->endTurnBoundaryCase(1));
        trial("Parity.EndTurn.CombustCubeBlock",()->endTurnBoundaryCase(2));
        trial("Parity.EndTurn.SpecimenEvolvePoison",EnemyBossCheck::specimenEvolvePoison);
        trial("Parity.EndTurn.DarkEmbraceFeelNoPainOrder",EnemyBossCheck::darkEmbraceFeelNoPainOrder);
        trial("Parity.EndTurn.DarkEmbraceAbacus",EnemyBossCheck::darkEmbraceAbacus);
        trial("Parity.EndTurn.PoisonReptoHorn",EnemyBossCheck::poisonReptoHorn);
        trial("Parity.EndTurn.PoisonGremlinLeaderAbacusJuggernaut",EnemyBossCheck::poisonGremlinLeaderAbacusJuggernaut);
        trial("Parity.SporeCloud.Combust",EnemyBossCheck::sporeCloudCombust);
        trial("Parity.BookCube.TwoHits",EnemyBossCheck::bookCube);
        trial("Parity.BookCube.OneHitEvolve",EnemyBossCheck::bookCubeOneHitEvolve);
        trial("Parity.ParasiteSuck.DischargeOrder",EnemyBossCheck::parasiteDischargeOrder);
        trial("Parity.StaticDischarge.Rod",()->staticDischargeRod(false));
        trial("Parity.StaticDischarge.Buffer",()->staticDischargeRod(true));
        trial("Queue.Repto.Reaper",EnemyBossCheck::reptoReaper);
        for(boolean dagger:new boolean[]{false,true}) {
            for(int hp:new int[]{3,6})
                trial("Queue.Repto."+dagger+"."+hp,()->reptoThorns(dagger,1,hp));
            trial("Queue.Repto."+dagger+".single",()->reptoThorns(dagger,3,3));
        }
        trial("Queue.Repto.EmptyDraw",EnemyBossCheck::reptoEmptyDraw);
        trial("Queue.Repto.SprayClear",EnemyBossCheck::reptoSprayClear);
        trial("Queue.Repto.ExplosiveSuicide",EnemyBossCheck::reptoExplosiveSuicide);
        for(boolean leader:new boolean[]{false,true}) {
            String boss=leader?"Leader":"Repto";
            for(String power:new String[]{"Control","Combust","Regen"})
                trial("Parity."+boss+".SecondBurn."+power,()->secondBurn(leader,power));
            for(String attack:new String[]{"Cleave","Thunderclap","All Out Attack","Die Die Die"})
                trial("Queue."+boss+".Envenom."+attack,()->envenomHorn(leader,attack));
        }
        for(boolean waveFirst:new boolean[]{false,true}) for(boolean leaderTarget:new boolean[]{false,true}) {
            String order=waveFirst?"WaveFirst":"JuggernautFirst";
            trial("Queue.Leader.Envenom."+order+"."+(leaderTarget?"Cleave":"Spray"),
                    ()->envenomBlockOrder(waveFirst,leaderTarget));
        }
        trial("Queue.Darkling.Calendar",()->darklingEndTurnKill(false));
        trial("Queue.Darkling.Lightning",()->darklingEndTurnKill(true));
        trial("Queue.Repto.CubePowers",EnemyBossCheck::reptoCubePowers);
        trial("Queue.Leader.WhirlwindHorn",EnemyBossCheck::leaderWhirlwindHorn);
        trial("Queue.Repto.SadisticAndFeed",EnemyBossCheck::reptoSadisticAndFeed);
        trial("Queue.Repto.PoisonSpecimenAndScry",EnemyBossCheck::reptoPoisonSpecimenAndScry);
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
        java.util.Set<String> groups=new java.util.LinkedHashSet<>();
        groups.addAll(groupPassed.keySet());
        groups.addAll(groupFailed.keySet());
        for(String g:groups) {
            Log.info("ENEMY BOSS GROUP "+g+" passed="+groupPassed.getOrDefault(g,0)
                    +" failed="+groupFailed.getOrDefault(g,0));
        }
        Log.info("ENEMY BOSS cases="+cases+" verified="+verified+" actions="+actions+" halves="+halves+
                " drinks="+drinks+" powers="+powers+" failed="+failures);
        if(cases==0 || failures!=0) throw new AssertionError("Boss check failed",first);
    }

    private static void reptoEmptyDraw() {
        for(boolean hourglass:new boolean[]{false,true}) {
            Synthetic.Spec spec=new Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
            spec.relics=hourglass?new String[]{"Mercury Hourglass"}:new String[0];
            AbstractPlayer p=ExecutionCheck.room(spec);
            p.currentHealth=1; p.currentBlock=60;
            p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
            p.drawPile.addToTop(CardLibrary.getCopy(hourglass?"Defend_R":"Burn"));
            com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=3;
            AbstractDungeon.getMonsters().monsters.get(1).currentHealth=3;
            p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            p.hand.applyPowers();
            State s=VanillaCheck.capture();
            VanillaCheck.requireStep(s,Move.END_TURN);
            require(s.ended && s.won() && s.live()==0 && s.player.hp==1,
                    "Reptomancer empty draw hourglass="+hourglass+" must settle victory in 1 End Turn");
            verified++; actions++;
        }
    }

    private static void reptoSprayClear() {
        for(int bossHp:new int[]{3,7}) {
            Synthetic.Spec spec=new Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
            spec.relics=new String[]{"Gremlin Horn"};
            AbstractPlayer p=ExecutionCheck.room(spec);
            p.currentHealth=1;
            p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
            p.hand.addToTop(CardLibrary.getCopy("Dagger Spray"));
            for(int i=0;i<3;i++) p.discardPile.addToTop(CardLibrary.getCopy("Defend_R"));
            com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=1;
            AbstractDungeon.getMonsters().monsters.get(1).currentHealth=bossHp;
            p.hand.applyPowers();
            State s=VanillaCheck.capture();
            VanillaCheck.requireStep(s,Move.play(0,-1));
            require(s.ended && s.won() && s.hand.n==(bossHp==3?0:2),
                    "Reptomancer Dagger Spray bossHp="+bossHp+" post-combat clear mismatch");
            verified++; actions++;
        }
    }

    private static void reptoExplosiveSuicide() {
        for(boolean corpse:new boolean[]{false,true}) {
            Synthetic.Spec spec=new Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
            spec.relics=new String[]{"Gremlin Horn","The Specimen","TheAbacus"};
            AbstractPlayer p=ExecutionCheck.room(spec);
            com.megacrit.cardcrawl.potions.AbstractPotion pot=
                    com.megacrit.cardcrawl.helpers.PotionHelper.getPotion("Explosive Potion");
            pot.setAsObtained(0);
            p.potions.set(0,pot);
            p.currentHealth=1;
            p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
            for(int i=0;i<3;i++) p.discardPile.addToTop(CardLibrary.getCopy("Defend_R"));
            com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=3;
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(1);
            m.currentHealth=3;
            m.powers.add(new PoisonPower(m,p,1));
            p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,5));
            if(corpse) m.powers.add(new com.megacrit.cardcrawl.powers.CorpseExplosionPower(m));
            p.hand.applyPowers();
            State s=VanillaCheck.capture();
            int beforeCardRng=s.cardRandom.counter();
            VanillaCheck.requireStep(s,Move.drink(0,-1));
            require(s.ended && s.won() && s.cardRandom.counter()==beforeCardRng
                            && s.hand.n==(corpse?0:2),
                    "Reptomancer Explosive suicide corpse="+corpse+" mismatch");
            verified++; actions++; drinks++;
        }
    }

    private static AbstractPlayer hornRoom(boolean leader,boolean silent,String relic) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey=leader?"Gremlin Leader":"Reptomancer"; spec.maxHealth=80;
        if(silent) spec.playerClass="com.megacrit.cardcrawl.characters.TheSilent";
        spec.relics=new String[]{relic};
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
        com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=3;
        AbstractDungeon.getMonsters().monsters.get(leader?2:1).currentHealth=3;
        return p;
    }

    private static void secondBurn(boolean leader,String power) {
        AbstractPlayer p=hornRoom(leader,false,"Runic Cube");
        p.currentHealth=5;
        p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
        p.hand.addToTop(CardLibrary.getCopy("Fire Breathing"));
        if(power.equals("Combust")) p.hand.addToTop(CardLibrary.getCopy("Combust"));
        if(power.equals("Regen")) p.powers.add(new com.megacrit.cardcrawl.powers.RegenPower(p,5));
        p.hand.addToTop(CardLibrary.getCopy("Burn"));
        p.hand.addToTop(CardLibrary.getCopy("Burn"));
        p.hand.applyPowers();
        State s=VanillaCheck.capture();
        while(p.hand.size()>2) { VanillaCheck.requireStep(s,Move.play(0,-1)); actions++; }
        int shuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,Move.END_TURN);
        require(s.won() && s.player.hp==1 && s.hand.n==1 && p.hand.size()==1 && s.shuffle.counter()==shuffle,
                "Second Burn must deal damage without drawing after Fire Breathing");
        verified++; actions++;
    }

    private static void envenomBlockOrder(boolean waveFirst,boolean leaderTarget) {
        AbstractPlayer p=hornRoom(true,true,"Gremlin Horn");
        p.currentHealth=1;
        ArrayList<AbstractMonster> enemies=AbstractDungeon.getMonsters().monsters;
        if(leaderTarget) {
            enemies.get(0).currentHealth=15;
            enemies.get(1).currentHealth=3;
            enemies.get(2).currentHealth=15;
        } else {
            enemies.get(1).currentBlock=5;
            enemies.get(2).currentHealth=10;
        }
        com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=7;
        p.drawPile.addToTop(CardLibrary.getCopy("Defend_G"));
        for(int i=0;i<3;i++) p.discardPile.addToTop(CardLibrary.getCopy("Defend_G"));
        for(String id:new String[]{"TalkToTheHand",waveFirst?"WaveOfTheHand":"Juggernaut",
                waveFirst?"Juggernaut":"WaveOfTheHand","Envenom","Sadistic Nature",leaderTarget?"Cleave":"Dagger Spray"})
            p.hand.addToTop(CardLibrary.getCopy(id));
        p.hand.applyPowers();
        State s=VanillaCheck.capture();
        VanillaCheck.requireStep(s,Move.play(0,leaderTarget?2:1));
        for(int i=0;i<4;i++) VanillaCheck.requireStep(s,Move.play(0,-1));
        int shuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,Move.play(0,-1));
        int draws=waveFirst?1:2;
        require(s.won() && s.hand.n==draws && p.hand.size()==draws && s.shuffle.counter()==shuffle+draws-1,
                "Talk to the Hand must trigger block powers in acquisition order");
        verified++; actions+=6;
    }

    private static void envenomHorn(boolean leader,String attack) {
        boolean silent=attack.equals("All Out Attack") || attack.equals("Die Die Die");
        AbstractPlayer p=hornRoom(leader,silent,"Gremlin Horn");
        p.currentHealth=1;
        String defend=silent?"Defend_G":"Defend_R";
        if(leader) p.drawPile.addToTop(CardLibrary.getCopy(defend));
        for(int i=0;i<3;i++) p.discardPile.addToTop(CardLibrary.getCopy(defend));
        p.hand.addToTop(CardLibrary.getCopy(attack));
        if(silent) {
            p.hand.addToTop(CardLibrary.getCopy("Envenom"));
            p.hand.addToTop(CardLibrary.getCopy("Sadistic Nature"));
        } else {
            p.powers.add(new com.megacrit.cardcrawl.powers.SadisticPower(p,5));
            p.powers.add(new com.megacrit.cardcrawl.powers.EnvenomPower(p,1));
        }
        p.hand.applyPowers();
        State s=VanillaCheck.capture();
        if(silent) {
            VanillaCheck.requireStep(s,Move.play(1,-1));
            VanillaCheck.requireStep(s,Move.play(1,-1));
            actions+=2;
        }
        int shuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,Move.play(0,-1));
        int draws=leader && attack.equals("Die Die Die")?2:1;
        require(s.won() && s.hand.n==draws && p.hand.size()==draws
                        && s.shuffle.counter()==shuffle+(!leader || draws>1?1:0),
                "Envenom, leader death and Horn actions out of order");
        verified++; actions++;
    }

    private static void reptoCubePowers() {
        for(int mode=0;mode<3;mode++) {
            Synthetic.Spec spec=new Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
            spec.relics=new String[]{"Runic Cube"};
            AbstractPlayer p=ExecutionCheck.room(spec);
            p.currentHealth=3;
            p.hand.clear(); p.discardPile.clear(); p.drawPile.clear();
            p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
            p.hand.addToTop(CardLibrary.getCopy("Burn"));
            if(mode==2) p.hand.addToTop(CardLibrary.getCopy("Burn"));
            com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=3;
            AbstractDungeon.getMonsters().monsters.get(1).currentHealth=3;
            p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            if(mode==1) p.powers.add(new com.megacrit.cardcrawl.powers.RegenPower(p,5));
            else p.powers.add(new com.megacrit.cardcrawl.powers.CombustPower(p,1,5));
            p.hand.applyPowers();
            State s=VanillaCheck.capture();
            VanillaCheck.requireStep(s,Move.END_TURN);
            if(mode<2) require(s.ended && s.won() && s.player.hp==1,"Repto CubePowers mode="+mode+" mismatch");
            else require(s.ended && !s.won() && s.player.hp==0,"Repto two-Burn loss mismatch");
            verified++; actions++;
        }
    }

    private static void leaderWhirlwindHorn() {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Gremlin Leader"; spec.maxHealth=80;
        spec.relics=new String[]{"Gremlin Horn"};
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.currentHealth=1;
        p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
        p.hand.addToTop(CardLibrary.getCopy("Whirlwind"));
        p.drawPile.addToTop(CardLibrary.getCopy("Defend_R"));
        for(int i=0;i<3;i++) p.discardPile.addToTop(CardLibrary.getCopy("Defend_R"));
        com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=3;
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters)
            if("GremlinLeader".equals(m.id)) m.currentHealth=3;
        p.hand.applyPowers();
        State s=VanillaCheck.capture();
        int beforeShuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,Move.play(0,-1));
        require(s.ended && s.won() && s.hand.n==2 && s.shuffle.counter()==beforeShuffle+1,
                "Gremlin Leader Whirlwind+Horn queued draw mismatch");
        verified++; actions++;
    }

    private static void reptoSadisticAndFeed() {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
        spec.relics=new String[]{"Gremlin Horn"};
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.currentHealth=1;
        p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
        p.hand.addToTop(CardLibrary.getCopy("Intimidate"));
        for(int i=0;i<3;i++) p.discardPile.addToTop(CardLibrary.getCopy("Defend_R"));
        com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=1;
        AbstractDungeon.getMonsters().monsters.get(1).currentHealth=3;
        p.powers.add(new com.megacrit.cardcrawl.powers.SadisticPower(p,5));
        p.hand.applyPowers();
        State s=VanillaCheck.capture();
        int beforeShuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,Move.play(0,-1));
        require(s.ended && s.won() && s.hand.n==0 && s.shuffle.counter()==beforeShuffle,
                "Intimidate+Sadistic+Horn dead target must clear post-combat draw");
        verified++; actions++;

        spec=new Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
        spec.relics=new String[]{"Gremlin Horn","Charon's Ashes"};
        p=ExecutionCheck.room(spec);
        p.currentHealth=1;
        p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
        p.hand.addToTop(CardLibrary.getCopy("Feed"));
        for(int i=0;i<3;i++) p.discardPile.addToTop(CardLibrary.getCopy("Defend_R"));
        com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=1;
        AbstractDungeon.getMonsters().monsters.get(1).currentHealth=3;
        p.powers.add(new com.megacrit.cardcrawl.powers.DarkEmbracePower(p,1));
        p.hand.applyPowers();
        s=VanillaCheck.capture();
        beforeShuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,Move.play(0,1));
        require(s.ended && s.won() && s.player.hp==4 && s.hand.n==0 && s.shuffle.counter()==beforeShuffle,
                "Feed+Ashes+DarkEmbrace+Horn must skip Dark Embrace and clear Horn");
        verified++; actions++;
    }

    private static void reptoPoisonSpecimenAndScry() {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
        spec.relics=new String[]{"Gremlin Horn","The Specimen"};
        AbstractPlayer p=ExecutionCheck.room(spec);
        com.megacrit.cardcrawl.potions.AbstractPotion pot=
                com.megacrit.cardcrawl.helpers.PotionHelper.getPotion("Poison Potion");
        pot.setAsObtained(0); p.potions.set(0,pot);
        p.currentHealth=1;
        p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
        for(int i=0;i<3;i++) p.discardPile.addToTop(CardLibrary.getCopy("Defend_R"));
        com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=3;
        AbstractDungeon.getMonsters().monsters.get(1).currentHealth=3;
        p.powers.add(new com.megacrit.cardcrawl.powers.SadisticPower(p,5));
        p.hand.applyPowers();
        State s=VanillaCheck.capture();
        int beforeCardRng=s.cardRandom.counter();
        VanillaCheck.requireStep(s,Move.drink(0,1));
        require(s.ended && s.won() && s.cardRandom.counter()==beforeCardRng && s.hand.n==2,
                "Poison Potion+Sadistic+Specimen+Horn mismatch");
        verified++; actions++; drinks++;

        spec=new Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
        spec.relics=new String[]{"Mercury Hourglass"};
        p=ExecutionCheck.room(spec);
        p.currentHealth=1; p.currentBlock=60;
        p.hand.clear(); p.drawPile.clear(); p.discardPile.clear();
        p.drawPile.addToTop(CardLibrary.getCopy("Defend_R"));
        com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=3;
        AbstractDungeon.getMonsters().monsters.get(1).currentHealth=3;
        p.powers.add(new com.megacrit.cardcrawl.powers.watcher.ForesightPower(p,3));
        p.hand.applyPowers();
        s=VanillaCheck.capture();
        VanillaCheck.requireStep(s,Move.END_TURN);
        require(s.ended && s.won() && s.player.hp==1,
                "Hourglass+Foresight Reptomancer must skip scry during delayed victory");
        verified++; actions++;
    }
}
