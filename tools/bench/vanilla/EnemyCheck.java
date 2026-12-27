package sts1solver.search;

import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.cards.Soul;
import com.megacrit.cardcrawl.cards.SoulGroup;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.powers.ArtifactPower;
import com.megacrit.cardcrawl.powers.IntangiblePlayerPower;
import com.megacrit.cardcrawl.powers.PlatedArmorPower;
import com.megacrit.cardcrawl.powers.PoisonPower;
import com.megacrit.cardcrawl.powers.StrengthPower;
import com.megacrit.cardcrawl.powers.VulnerablePower;
import com.megacrit.cardcrawl.powers.WeakPower;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import sts1solver.drive.Driver;
import sts1solver.fast.CombatRng;
import sts1solver.fast.vanilla.*;
import sts1solver.mirror.World;
import sts1solver.reflect.Reflect;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.EnemyCatalog.*;

/** Native oracle for monster AI, conditional effects and summon order.
 * All native changes happen in a disposable mirror. The numerical engine
 * sees only the initial snapshot. Nothing in the solver calls this class. */
public final class EnemyCheck {
    private static final String MODE=System.getProperty("enemy.mode","all");
    private static final String IDS=System.getProperty("enemy.ids","");
    private static final int ROLLS=Integer.getInteger("enemy.rolls",100);
    private static final int TURNS=Integer.getInteger("enemy.turns",10);
    private static final int SEED=Integer.getInteger("enemy.seed",71359);
    private static final int LO=Integer.getInteger("enemy.from",0);
    private static final int HI=Integer.getInteger("enemy.to",20);
    // This separate pack matrix is keyed by native encounter, not the
    // class index. It also exercises random mixes and minion slot order.
    private static final String[] GROUPS={
            "2 Louse","Small Slimes","Gremlin Gang","Large Slime",
            "Exordium Thugs","Exordium Wildlife","3 Louse","2 Fungi Beasts",
            "Lots of Slimes","Lagavulin Event","The Mushroom Lair","2 Thieves",
            "3 Byrds","Cultist and Chosen","3 Cultists","4 Byrds",
            "Chosen and Byrds","Sentry and Sphere","Centurion and Healer","Shelled Parasite and Fungi",
            "Gremlin Leader","Slavers","Masked Bandits","Colosseum Slavers",
            "Colosseum Nobs","Automaton","Collector","3 Darklings",
            "3 Shapes","Reptomancer","4 Shapes","Sphere and 2 Shapes",
            "Jaw Worm Horde","Snecko and Mystics","2 Orb Walkers","Mysterious Sphere",
            "Awakened One","Donu and Deca","Shield and Spear","Slaver and Parasite",
            "Slime Boss","The Guardian","Hexaghost","The Heart"
    };
    private static int rooms,rolls,turns,hits,failed,steps;
    private static int unordered;
    private static final List<int[]> exhaustBatches=new ArrayList<>();
    private static Combat trace;
    private static VanillaCompare.Physical physical;
    static String step;
    static void resetTrace() {
        exhaustBatches.clear(); step="build";
        trace=null; physical=null;
    }

    static Synthetic.Spec spec(int k,int a) {
        Synthetic.Spec s=new Synthetic.Spec();
        s.ascension=a; s.seed=SEED+a*79L+k*191L;
        s.maxHealth=9999;
        s.relics=new String[0];
        s.monsters=new String[]{binary(k)};
        switch(k) {
            case SENTRY: s.encounterKey="3 Sentries"; break;
            case LAGAVULIN: s.encounterKey="Lagavulin"; break;
            case BRONZE_ORB: s.monsters=new String[]{binary(BRONZE_ORB),binary(BRONZE_AUTOMATON)}; break;
            case GREMLIN_LEADER: s.encounterKey="Gremlin Leader"; break;
            case GREMLIN_TSUNDERE: s.monsters=new String[]{binary(GREMLIN_TSUNDERE),binary(GREMLIN_THIEF)}; break;
            case CENTURION: case HEALER: s.encounterKey="Centurion and Healer"; break;
            case REPTOMANCER: s.encounterKey="Reptomancer"; break;
            case AWAKENED_ONE: s.encounterKey="Awakened One"; break;
            case DECA: case DONU: s.encounterKey="Donu and Deca"; break;
            case DARKLING: s.encounterKey="3 Darklings"; break;
            case SPIRE_SHIELD: case SPIRE_SPEAR: s.encounterKey="Shield and Spear"; break;
            default: break;
        }
        return s;
    }

    private static void eq(String key,Object expected,Object actual) {
        if(!expected.equals(actual)) throw new AssertionError(key+" expected="+expected+" actual="+actual);
    }
    private static void rng(String key,CombatRng e,CombatRng a) {
        eq(key+".counter",e.counter(),a.counter());
        eq(key+".first",e.first(),a.first());
        eq(key+".second",e.second(),a.second());
    }
    private static void numbers(String key,Numbers e,Numbers a) {
        if(e.n!=a.n) eq(key,e.toString(),a.toString());
        for(int i=0;i<e.n;i++) if(!a.has(e.keys[i]) || a.get(e.keys[i])!=e.values[i])
            eq(key,e.toString(),a.toString());
    }
    private static void unit(String key,Unit e,Unit a,boolean enemy) {
        unit(key,e,a,enemy,false);
    }
    private static void unit(String key,Unit e,Unit a,boolean enemy,boolean defeat) {
        eq(key+".species",e.species,a.species);
        eq(key+".hp",e.hp,a.hp); eq(key+".max",e.maxHp,a.maxHp);
        eq(key+".dead",e.dead,a.dead); eq(key+".escaped",e.escaped,a.escaped);
        eq(key+".halfDead",e.halfDead,a.halfDead);
        if(e.dead || e.escaped) return;
        eq(key+".block",e.block,a.block);
        numbers(key+".powers",e.powers,a.powers);
        numbers(key+".fresh",e.fresh,a.fresh);
        if(!enemy) return;
        // DeathScreen can freeze the displayed intent before createIntent
        // refreshes it. The roll, move history and RNG must still agree.
        if(!defeat) {
            eq(key+".move",e.nextMove,a.nextMove);
            eq(key+".intent",e.intent,a.intent);
            eq(key+".attack",e.attack,a.attack);
            if(e.attack>=0) eq(key+".hits",e.hits,a.hits);
        }
        if(!e.moves.same(a.moves)) eq(key+".history",Arrays.toString(e.moves.array()),Arrays.toString(a.moves.array()));
        if(!Arrays.equals(e.enemy,a.enemy)) eq(key+".base",Arrays.toString(e.enemy),Arrays.toString(a.enemy));
        for(int i=0;i<a.vars.n;i++) {
            String id=a.vars.keys[i];
            if(!"stasis".equals(id)) eq(key+"."+id,e.vars.get(id),a.vars.values[i]);
        }
    }
    private static String pile(State s,Pile zone) {
        StringBuilder b=new StringBuilder();
        for(int i=0;i<zone.n;i++) {
            Face f=s.card(zone.a[i]);
            b.append(f.id).append(f.upgraded?"+":"").append('/').append(f.turnCost).append(' ');
        }
        return b.toString();
    }
    // Diagnostic only. Report whether a differing Eviscerate has a
    // matching, still active native animation. Do not relax comparison.
    private static boolean movingDiscount(State e,State a) {
        if(e.discard.n!=a.discard.n) return false;
        CardGroup live=AbstractDungeon.player.discardPile;
        if(live.size()!=a.discard.n) return false;
        boolean moving=false;
        for(int i=0;i<e.discard.n;i++) {
            Face f=e.card(e.discard.a[i]),g=a.card(a.discard.a[i]);
            if(!f.id.equals(g.id) || f.upgrades!=g.upgrades || f.cost!=g.cost) return false;
            if(f.turnCost==g.turnCost) continue;
            if(f.kind!=CardIndex.EVISCERATE || f.turnCost!=f.cost || f.flightCost!=g.turnCost
                    || g.turnCost<0 || g.turnCost>=f.cost) return false;
            Object souls=Reflect.get(SoulGroup.class,"souls",AbstractDungeon.getCurrRoom().souls);
            if(!(souls instanceof List<?>)) return false;
            boolean found=false;
            for(Object value:(List<?>)souls) {
                Soul soul=(Soul)value;
                if(Boolean.getBoolean("enemy.audit") && (soul.card==live.group.get(i) || !soul.isReadyForReuse))
                    Log.info("ENEMY SOUL "+step+" index="+i+" match="+(soul.card==live.group.get(i))
                            +" group="+(soul.group==live)+" ready="+soul.isReadyForReuse
                            +" card="+(soul.card==null?null:soul.card.cardID));
                if(!soul.isReadyForReuse && soul.card==live.group.get(i) && soul.group==live) {
                    found=true;
                    break;
                }
            }
            if(!found) return false;
            if(Boolean.getBoolean("enemy.audit"))
                Log.info("ENEMY MOVING "+step+" discard["+i+"] "+f.id+" cost="+f.cost+" flightCost="+f.flightCost);
            moving=true;
        }
        return moving;
    }
    private static void compare(State e,State a,boolean resume) {
        eq("room",e.enemies.length,a.enemies.length);
        rng("ai",e.ai,a.ai);
        rng("monsterHp",e.monsterHp,a.monsterHp);
        rng("monster",e.monster,a.monster);
        rng("cardRandom",e.cardRandom,a.cardRandom);
        rng("shuffle",e.shuffle,a.shuffle);
        rng("misc",e.misc,a.misc);
        for(int i=0;i<e.enemies.length;i++) {
            Unit m=e.enemies[i],n=a.enemies[i];
            unit(m.species+"["+i+"]",m,n,true,resume && e.ended && e.player.hp<=0);
            int held=m.vars.get("stasis"),other=n.vars.get("stasis");
            if(m.alive() && (held!=0 || other!=0))
                eq("Stasis",held==0?"-":e.card(held).id,other==0?"-":a.card(other).id);
        }
        if(resume && e.ended) {
            // Check all persistent changes and streams on the final
            // action, including a lethal hit before the intent refresh.
            eq("player.hp",e.player.hp,a.player.hp);
            eq("player.max",e.player.maxHp,a.player.maxHp);
            eq("player.species",e.player.species,a.player.species);
            eq("player.block",e.player.block,a.player.block);
            numbers("player.powers",e.player.powers,a.player.powers);
            numbers("player.fresh",e.player.fresh,a.player.fresh);
            if(e.relic("Pen Nib")) eq("Pen Nib",e.counter("Pen Nib"),a.counter("Pen Nib"));
            eq("turn",e.turn,a.turn);
            eq("master.Parasite",e.vars.get("master.Parasite"),a.vars.get("master.Parasite"));
            eq("belt",Arrays.toString(e.potions),Arrays.toString(a.potions));
            rng("potion",e.potionRng,a.potionRng);
            rng("card",e.cardRng,a.cardRng);
            rng("relic",e.relicRng,a.relicRng);
        } else unit("player",e.player,a.player,false);
        eq("gold",e.gold,a.gold);
        if(e.ended) return;
        eq("turn",e.turn,a.turn); eq("energy",e.energy,a.energy);
        eq("hand",pile(e,e.hand),pile(a,a.hand));
        eq("draw",pile(e,e.draw),pile(a,a.draw));
        String expected=pile(e,e.discard),actual=pile(a,a.discard);
        if(!expected.equals(actual) && resume && Boolean.getBoolean("enemy.audit"))
            Log.info("ENEMY DISCARD "+step+" activeTransfer="+movingDiscount(e,a));
        eq("discard",expected,actual);
        eq("exhaust",pile(e,e.exhaust),pile(a,a.exhaust));
        eq("limbo",pile(e,e.limbo),pile(a,a.limbo));
    }

    static int slot(int k) {
        List<AbstractMonster> room=AbstractDungeon.getMonsters().monsters;
        for(int i=0;i<room.size();i++) if(kind(room.get(i).getClass().getName())==k) return i;
        throw new AssertionError("Missing "+species(k));
    }
    private static void roll(int k) {
        int i=slot(k);
        AbstractMonster nativeEnemy=AbstractDungeon.getMonsters().monsters.get(i);
        State s=VanillaSnapshot.capture();
        Unit m=s.enemies[i];
        Combat c=new Combat(s);
        for(int n=1;n<=ROLLS;n++) {
            step="roll "+n+" after "+m.nextMove;
            EnemyRules.roll(c,m);
            nativeEnemy.rollMove();
            nativeEnemy.createIntent();
            rng("ai",s.ai,EnemySnapshot.snapshot(AbstractDungeon.aiRng));
            eq("move",m.nextMove,(int)nativeEnemy.nextMove);
            eq("intent",m.intent,nativeEnemy.intent.name());
            eq("attack",m.attack,nativeEnemy.getIntentBaseDmg());
            eq("history",m.moves.n,nativeEnemy.moveHistory.size());
            rolls++;
        }
        unit("final",m,VanillaSnapshot.capture().enemies[i],true);
    }
    private static void powers() {
        AbstractPlayer p=AbstractDungeon.player;
        int a=AbstractDungeon.ascensionLevel;
        p.addPower(new ArtifactPower(p,1+a%2));
        p.addPower(new PlatedArmorPower(p,4));
        p.addPower(new VulnerablePower(p,2,false));
        if(a%4==3) p.addPower(new IntangiblePlayerPower(p,2));
        // Match ApplyPowerAction.update. AbstractCreature.addPower alone
        // does not sort by priority (Strength must precede Weak).
        java.util.Collections.sort(p.powers);
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) {
            m.addPower(new WeakPower(m,4,false));
            m.addPower(new StrengthPower(m,3));
            m.addPower(new PoisonPower(m,p,5));
            java.util.Collections.sort(m.powers);
            m.applyPowers();
        }
        p.hand.applyPowers();
    }
    private static void trace(World world,int k,String play) {
        int target="groups".equals(MODE)?0:slot(k);
        State s=VanillaSnapshot.capture();
        Combat c=new Combat(s);
        for(int n=1;n<=TURNS && !s.ended;n++) {
            step="round "+n+" after "+s.enemies[target].nextMove;
            if(play!=null) {
                for(Action action:Legal.actions()) if(action.isCard() && (action.targetIndex==target || action.targetIndex<0) && play.equals(action.cardId)) {
                    advance(world,c,action,Move.play(action.handIndex,action.targetIndex));
                    break;
                }
                if(s.ended) break;
            }
            advance(world,c,Action.endTurn(),Move.END_TURN);
        }
    }
    static void advance(World world,Combat c,Action action,Move move) {
        advance(world,c,action,move,false);
    }
    static State advance(World world,Combat c,Action action,Move move,boolean resume) {
        step+=" "+move;
        if(trace!=c) {
            trace=c;
            physical=new VanillaCompare.Physical();
            exhaustBatches.clear();
            String root=VanillaCompare.mismatch(c.s,physical);
            if(root!=null) throw new AssertionError("import "+root);
        }
        State cold=VanillaSnapshot.capture();
        int oldExhaust=cold.exhaust.n;
        c.step(move);
        new Combat(cold).step(move);
        Legal.applyOrRefuse(action);
        Solver.answerForReplay(action);
        world.trimPresentation();
        State live=VanillaSnapshot.capture();
        // DiscardAtEndOfTurnAction uses Collections.shuffle(copy) without
        // a run RNG. Only compare same-turn Dazed/Void exhaust batches as
        // multisets. Leave the predicted state used for later turns intact.
        if(move.kind==Move.END && c.s.exhaust.n-oldExhaust>=2) {
            boolean status=true;
            for(int i=oldExhaust;i<c.s.exhaust.n;i++) {
                Face f=c.s.card(c.s.exhaust.a[i]);
                if(!f.ethereal || !("Dazed".equals(f.id) || "Void".equals(f.id))) status=false;
            }
            if(status) exhaustBatches.add(new int[]{oldExhaust,c.s.exhaust.n});
        }
        State inspected=inspectOrder(c.s,live,oldExhaust);
        compare(inspected,live,resume);
        compare(inspectOrder(cold,live,-1),live,resume);
        eq("ended",c.s.ended,Driver.combatOver() || Driver.playerDead());
        String diff=VanillaCompare.mismatch(c.s,physical);
        if(diff!=null) throw new AssertionError(diff);
        if(move.kind==Move.PLAY) hits++;
        else if(move.kind==Move.END) turns++;
        steps++;
        return live;
    }
    // A branch imported after play began has its own physical serials.
    // Inspect it against the very same native step, without advancing the
    // game, refreshing its values or rebinding the primary branch.
    static void observe(Combat branch,VanillaCompare.Physical binding,State live) {
        compare(inspectOrder(branch.s,live,-1),live,true);
        eq("ended",branch.s.ended,Driver.combatOver() || Driver.playerDead());
        String diff=VanillaCompare.mismatch(branch.s,binding);
        if(diff!=null) throw new AssertionError(diff);
    }
    private static State inspectOrder(State e,State live,int firstNew) {
        State check=e;
        for(int[] batch:exhaustBatches) {
            if(batch[1]>e.exhaust.n || batch[1]>live.exhaust.n) continue;
            boolean changed=false;
            for(int i=batch[0];i<batch[1];i++) {
                String id=live.card(live.exhaust.a[i]).id;
                if(id.equals(check.card(check.exhaust.a[i]).id)) continue;
                int j=i+1;
                while(j<batch[1] && !id.equals(check.card(check.exhaust.a[j]).id)) j++;
                if(j==batch[1]) throw new AssertionError("Ethereal exhaust member "+id);
                if(check==e) check=e.copy();
                int serial=check.exhaust.a[i];
                check.exhaust.a[i]=check.exhaust.a[j]; check.exhaust.a[j]=serial;
                changed=true;
            }
            if(changed && batch[0]==firstNew) unordered++;
        }
        return check;
    }

    private static void check(int k,int a,String mode) throws Exception {
        resetTrace();
        boolean special="special".equals(mode),edge="edge".equals(mode);
        Synthetic.Spec setup=edge?EnemyEdges.room(k,a):special?EnemyMechanics.room(k,a):spec(k,a);
        String play=null;
        if("groups".equals(mode)) {
            setup.encounterKey=GROUPS[k-1];
            setup.relics=new String[]{"Philosopher's Stone","Gremlin Horn","The Specimen"};
            play="Cleave";
            Arrays.fill(setup.deck,play);
        } else if("powers".equals(mode)) {
            play=a%3==0?"Flame Barrier":a%3==1?"Iron Wave":"Disarm";
            Arrays.fill(setup.deck,play);
        } else if("hit".equals(mode)) play="Strike_R";
        ExecutionCheck.room(setup);
        World world=World.captureLive();
        Driver.begin();
        try {
            world.install();
            try {
                step="import";
                if(edge) EnemyEdges.run(world,k);
                else if(special) EnemyMechanics.run(world,k);
                else if("roll".equals(mode)) roll(k);
                else {
                    if("powers".equals(mode)) powers();
                    if("groups".equals(mode) && (a&1)==0) {
                        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) if(!m.hasPower("Artifact")) {
                            m.addPower(new PoisonPower(m,AbstractDungeon.player,3));
                            java.util.Collections.sort(m.powers);
                            m.applyPowers();
                        }
                    }
                    trace(world,k,play);
                }
                rooms++;
            } finally { world.uninstall(); }
        } finally { Driver.end(); }
        if(World.anyInstalled() || Driver.isInstalled()) throw new AssertionError("Leaked enemy mirror");
    }
    private static boolean selected(int k) {
        if(IDS.isEmpty()) return true;
        for(String id:IDS.split(",")) if(id.trim().equals(label(k)) || id.trim().equals(""+k)) return true;
        return false;
    }
    static int groupCount() { return GROUPS.length; }
    static String group(int k) { return GROUPS[k-1]; }
    private static String label(int k) { return "groups".equals(MODE)?group(k):species(k); }
    public static void run() throws Exception {
        int count=0;
        boolean groups="groups".equals(MODE);
        String[] modes=groups?new String[]{"groups"}:new String[]{"roll","turn","hit","special","edge","powers"};
        for(int k=1;k<=(groups?GROUPS.length:COUNT);k++) if(selected(k)) {
            if("special".equals(MODE) && !EnemyMechanics.has(k)) continue;
            if("edge".equals(MODE) && !EnemyEdges.has(k)) continue;
            count++;
            int errors=failed;
            for(String mode:modes)
                if((MODE.equals("all") || MODE.equals(mode)) && (!"special".equals(mode) || EnemyMechanics.has(k))
                        && (!"edge".equals(mode) || EnemyEdges.has(k)))
                for(int a=LO;a<=HI;a++) try {
                    check(k,a,mode);
                } catch(Throwable t) {
                    failed++;
                    Log.info("ENEMY FAIL "+label(k)+" A"+a+" "+mode+" "+step+": "+t);
                    if(t instanceof VirtualMachineError || t.toString().contains("OutOfMemoryError")) throw t;
                    for(StackTraceElement e:t.getStackTrace()) {
                        if(!e.getClassName().equals(EnemyCheck.class.getName())) { Log.info("ENEMY at "+e); break; }
                    }
                    break;
                }
            Log.info("ENEMY "+(failed==errors?"PASS ":"FAILED ")+label(k)+" A"+LO+".."+HI);
        }
        Log.info("ENEMY mode="+MODE+(groups?" groups=":" species=")+count+" rooms="+rooms+" rolls="+rolls+
                " endActions="+turns+" plays="+hits+" comparedSteps="+steps+" unorderedEthereal="+unordered+" failed="+failed);
        if(count==0 || failed!=0) throw new AssertionError("Enemy oracle failed");
    }
}
