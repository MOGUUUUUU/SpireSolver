package sts1solver.search;

import java.util.Arrays;
import java.util.List;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import sts1solver.fast.vanilla.Unit;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.EnemyCatalog.*;

/** Play one native line against multiple independently imported branches.
 * Only this oracle reads native legal actions. All branches predict the
 * same physical hand index / target before that action is executed once. */
public final class EnemyResumeCheck {
    private static final List<String> FILTER=Arrays.asList(System.getProperty("vanilla.cases","all").split(","));
    private static final String SUITE=System.getProperty("enemy.deck","core");
    private static final boolean GROUPS=Boolean.getBoolean("enemy.groups");
    private static final boolean EYE=Boolean.getBoolean("enemy.eye");
    private static final String[] HERO={"Ironclad","TheSilent","Defect","Watcher"};
    private static final String[][] DECK={
            {"Inflame","Shockwave","Disarm","Uppercut","Flame Barrier","Thunderclap","Twin Strike",
                    "Shrug It Off","Pommel Strike","Iron Wave","Sword Boomerang","Impervious","Whirlwind"},
            {"Noxious Fumes","Footwork","After Image","Crippling Poison","Bouncing Flask","Deadly Poison",
                    "Poisoned Stab","Leg Sweep","Neutralize","Backflip","Corpse Explosion","Deflect","Catalyst","Dagger Spray"},
            {"Defragment","Core Surge","Biased Cognition","Electrodynamics","Glacier","Ball Lightning","Cold Snap",
                    "Zap","Dualcast","Barrage","Coolheaded","Rainbow","Compile Driver","Sweeping Beam"},
            {"MentalFortress","TalkToTheHand","WaveOfTheHand","Tantrum","Eruption","CrushJoints","FlyingSleeves",
                    "Wallop","FlurryOfBlows","Consecrate","SashWhip","EmptyFist","Vigilance","FearNoEvil","EmptyMind"}
    };
    private static final String[][] RELICS={
            {"Lantern","Philosopher's Stone","Pen Nib","Ice Cream","Chemical X","Paper Frog"},
            {"Lantern","Snake Skull","Paper Crane","Gremlin Horn","The Specimen"},
            {"Lantern","Cracked Core","Cables","DataDisk","Emotion Chip"},
            {"Lantern","TeardropLocket","VioletLotus","Kunai","Damaru"}
    };
    // Same-ID copies have different upgrades. This set exercises play
    // history, moving a previous play between piles, manual discards,
    // previous HP losses, channeled orb counts and queued duplicates.
    private static final String[][] HISTORY_DECK={
            {"Rupture","Bloodletting","Offering","Hemokinesis","Blood for Blood","Blood for Blood","Pommel Strike",
                  "Combust","Reckless Charge","Evolve","Whirlwind","Pummel","Anger","Shrug It Off"},
            {"All Out Attack","Calculated Gamble","Eviscerate","Underhanded Strike","All Out Attack","Tactician",
                  "Reflex","Endless Agony","Finisher","Quick Slash","Heel Hook","Neutralize","Slice","Dagger Spray"},
            {"Echo Form","Static Discharge","Defragment","Electrodynamics","Force Field","Ball Lightning",
                  "Ball Lightning","Coolheaded","Thunder Strike","Stack","Reboot","Blizzard","Cold Snap","Conserve Battery"},
            {"TalkToTheHand","WaveOfTheHand","CrushJoints","EmptyMind","SashWhip","FollowUp","FlurryOfBlows",
                  "Sanctity","CrushJoints","Wallop","SashWhip","FearNoEvil","EmptyFist","Protect","Vigilance"}
    };
    private static final String[][] HISTORY_RELICS={
            {"Lantern","Centennial Puzzle","Self Forming Clay","Red Skull","Paper Frog"},
            {"Lantern","Tingsha","Tough Bandages","HoveringKite","Paper Crane"},
            {"Lantern","Cracked Core","Cables","DataDisk","Emotion Chip"},
            {"Lantern","TeardropLocket","VioletLotus","Kunai","Damaru"}
    };
    // Recurring effects deliberately combine a moving pile with either
    // reactive damage, delayed block, generated cards or retained cards.
    private static final String[][] TRIGGER_DECK={
            {"Corruption","Dark Embrace","Feel No Pain","Second Wind","Sentinel","Power Through",
                    "Wild Strike","Immolate","Pummel","Iron Wave","Impervious","Shockwave","Seeing Red","Sever Soul","Body Slam"},
            {"Burst","After Image","Caltrops","Envenom","Blade Dance","Footwork","Infinite Blades",
                    "Slice","Neutralize","Poisoned Stab","Dagger Spray","Choke","Finisher","Bouncing Flask","Leg Sweep","Cloak And Dagger"},
            {"Buffer","Loop","Capacitor","Defragment","Electrodynamics","Doom and Gloom","Darkness","Dualcast",
                    "Cold Snap","Zap","Ball Lightning","Compile Driver","Sunder","Go for the Eyes","Blizzard","Barrage"},
            {"Devotion","Establishment","BattleHymn","CarveReality","DeceiveReality","SpiritShield","FlurryOfBlows",
                    "FollowUp","EmptyMind","Protect","SandsOfTime","WindmillStrike","Prostrate","EmptyFist","Vigilance"}
    };
    private static final String[][] TRIGGER_RELICS={
            {"Lantern","Charon's Ashes","Medical Kit","Letter Opener","Ornamental Fan","Art of War"},
            {"Lantern","Shuriken","Ornamental Fan","Kunai","WristBlade","Boot"},
            {"Lantern","Cracked Core","Cables","Symbiotic Virus","Runic Capacitor"},
            {"Lantern","Damaru","Strange Spoon","TeardropLocket","Thread and Needle","Orichalcum"}
    };
    private static final int TURNS=Integer.getInteger("enemy.turns",8);
    private static final boolean AUDIT=Boolean.getBoolean("enemy.audit");
    private static final String[] FLAGS={"isOut","form1","thresholdReached","usedHaste","splitTriggered",
            "usedStasis","isFlying","isOpen","buffCount","ultUsed","usedHex","usedMegaDebuff","usedEntangle"};
    private static int cases,failed,steps,ends,branches,longBranches,branchSteps,maxDepth,changes;
    private static int victory,loss;
    private static Throwable first;
    private static String label;

    private static class Branch {
        final Combat c=new Combat(VanillaSnapshot.forSearch());
        final VanillaCompare.Physical binding=new VanillaCompare.Physical();
        final int at;
        int depth;
        Branch(int start) {
            at=start;
            String diff=VanillaCompare.mismatch(c.s,binding);
            if(diff!=null) throw new AssertionError("resume import "+diff);
            branches++;
        }
        void check(State live) {
            try {
                EnemyCheck.observe(c,binding,live);
            } catch(AssertionError e) {
                throw new AssertionError("branch from "+at+" depth "+(depth+1)+" "+e,e);
            }
            depth++;
            branchSteps++;
            if(depth==3) longBranches++;
            maxDepth=Math.max(maxDepth,depth);
        }
    }
    private static String phase(State s) {
        StringBuilder b=new StringBuilder();
        for(Unit m:s.enemies) {
            b.append(m.species).append(m.halfDead?'H':m.alive()?'A':'D');
            for(String key:FLAGS) b.append('/').append(m.vars.get(key));
        }
        return b.toString();
    }
    private static String summary(State s) {
        StringBuilder b=new StringBuilder().append(s.player);
        for(Unit m:s.enemies) b.append(' ').append(m).append(m.halfDead?"half":"").append(m.dead?"dead":"")
                .append('#').append(m.nextMove).append(Arrays.toString(m.moves.array()));
        return b.toString();
    }
    private static String costs(State s) {
        StringBuilder b=new StringBuilder("discarded=").append(s.discarded);
        for(sts1solver.fast.vanilla.Pile p:new sts1solver.fast.vanilla.Pile[]{s.hand,s.draw,s.discard}) {
            b.append(p==s.hand?" hand":p==s.draw?" draw":" discard");
            for(int i=0;i<p.n;i++) {
                sts1solver.fast.vanilla.Face f=s.card(p.a[i]);
                b.append(" [").append(f.id).append('/').append(f.cost).append('/').append(f.turnCost);
                if(f.flightCost!=Integer.MIN_VALUE) b.append("/moving=").append(f.flightCost);
                b.append(']');
            }
        }
        return b.toString();
    }
    private static Action pick(State s,List<String> priority,int count) {
        Action best=Action.endTurn();
        int bestScore=Integer.MAX_VALUE;
        int width=s.enemies.length;
        if(count<5) for(Action a:Legal.actions()) if(a.isCard()) {
            int order=priority.indexOf(a.cardId);
            if(order<0) continue;
            int distance=a.targetIndex<0?0:Math.floorMod(a.targetIndex-s.turn-count,width);
            int score=order*width+distance;
            if(score<bestScore) { best=a; bestScore=score; }
        }
        return best;
    }
    private static void play(World w,List<String> priority) {
        Combat main=new Combat(VanillaSnapshot.forSearch());
        State s=main.s;
        String previous=phase(s);
        // One line from the first card to the end, a periodic checkpoint
        // and a line starting immediately after a phase or roster change.
        Branch[] active=new Branch[3];
        int count=0;
        for(int i=0;s.turn<=TURNS && !s.ended;i++) {
            if(i>8*TURNS) throw new AssertionError("no turn advance");
            EnemyCheck.step="step="+i+" turn="+s.turn;
            if(i==1) active[0]=new Branch(i);
            if(i>=4 && i%5==4) active[1]=new Branch(i);
            String current=phase(s);
            if(!previous.equals(current)) {
                active[2]=new Branch(i);
                changes++;
                previous=current;
            }
            Action a=pick(s,priority,count);
            Move move=a.isEndTurn()?Move.END_TURN:Move.play(a.handIndex,a.targetIndex);
            EnemyCheck.step+=" "+a.label;
            if(AUDIT) Log.info("ENEMY RESUME STEP "+label+" "+EnemyCheck.step+" "+summary(s));
            int before=s.turn;
            for(Branch b:active) if(b!=null) b.c.step(move);
            State live;
            try {
                live=EnemyCheck.advance(w,main,a,move,true);
            } catch(AssertionError | RuntimeException e) {
                live=VanillaSnapshot.capture();
                EnemyCheck.step+=" ended="+s.ended+"/"+(Driver.combatOver() || Driver.playerDead())+
                        " hp="+s.player.hp+"/"+live.player.hp+" turn="+s.turn+"/"+live.turn;
                if(AUDIT) {
                    Log.info("ENEMY RESUME PREDICT "+summary(s)+" LIVE "+summary(live));
                    Log.info("ENEMY RESUME COSTS "+label+" "+costs(s)+" LIVE "+costs(live)
                            +" compare="+VanillaCompare.mismatch(s));
                }
                throw e;
            }
            for(Branch b:active) if(b!=null) b.check(live);
            if(s.ended) {
                if(s.won()) victory++;
                if(s.lost()) loss++;
            }
            steps++;
            if(a.isEndTurn()) ends++;
            count=s.turn==before?count+1:0;
        }
    }
    private static void trial(int kind,int asc,int hero) {
        Synthetic.Spec spec=EnemyCheck.spec(kind,asc);
        if(GROUPS) spec.encounterKey=EnemyCheck.group(kind);
        spec.playerClass="com.megacrit.cardcrawl.characters."+HERO[hero];
        spec.seed+=1009L*hero;
        spec.maxHealth=Integer.getInteger("enemy.hp",350);
        switch(SUITE) {
            case "core": spec.deck=DECK[hero].clone(); spec.relics=RELICS[hero].clone(); break;
            case "history": spec.deck=HISTORY_DECK[hero].clone(); spec.relics=HISTORY_RELICS[hero].clone(); break;
            case "triggers": spec.deck=TRIGGER_DECK[hero].clone(); spec.relics=TRIGGER_RELICS[hero].clone(); break;
            default: throw new IllegalArgumentException("Unknown enemy.deck "+SUITE);
        }
        if(EYE) {
            spec.relics=Arrays.copyOf(spec.relics,spec.relics.length+1);
            spec.relics[spec.relics.length-1]="Snecko Eye";
        }
        spec.upgradeIndices=new int[]{0,3,6,9,12};
        label=(GROUPS?spec.encounterKey:species(kind))+" A"+asc+" "+HERO[hero]+" seed="+spec.seed;
        cases++;
        EnemyCheck.resetTrace();
        try {
            ExecutionCheck.room(spec,-1);
            World w=World.captureLive();
            w.install();
            Driver.begin();
            List<String> priority=new java.util.ArrayList<>(Arrays.asList(spec.deck));
            if("triggers".equals(SUITE)) priority.addAll(Arrays.asList("Shiv","Smite","Safety","Wound","Burn","Dazed"));
            try { play(w,priority); }
            finally { Driver.end(); w.uninstall(); }
            if(World.anyInstalled() || Driver.isInstalled()) throw new AssertionError("Leaked mirror");
            Log.info("ENEMY RESUME PASS "+label);
        } catch(Exception | AssertionError e) {
            if(first==null) first=e;
            failed++;
            Log.info("ENEMY RESUME FAIL "+label+" "+EnemyCheck.step+" "+e);
        }
    }
    public static void run() {
        for(String level:System.getProperty("enemy.levels","0,20").split(","))
            for(String hero:System.getProperty("enemy.heroes","0,1,2,3").split(","))
                for(int k=1;k<=(GROUPS?EnemyCheck.groupCount():COUNT);k++)
                    if(FILTER.contains("all") || FILTER.contains(GROUPS?EnemyCheck.group(k):species(k)))
                        trial(k,Integer.parseInt(level),Integer.parseInt(hero));
        Log.info("ENEMY RESUME cases="+cases+" steps="+steps+" ends="+ends+" resumed="+branches+
                " phaseChanges="+changes+" depth3Plus="+longBranches+" maxDepth="+maxDepth+
                " branchSteps="+branchSteps+" victories="+victory+" defeats="+loss+
                " unfinished="+(cases-failed-victory-loss)+" deck="+SUITE+" groups="+GROUPS+" eye="+EYE+" failed="+failed);
        if(failed>0 || cases==0) throw new AssertionError("Resume checks failed",first);
    }
}
