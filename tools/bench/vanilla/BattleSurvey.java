package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.*;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/** Same fixtures on the frozen numeric preview and the full solver.
 * The independent reference replay is explicitly OUTSIDE the timer. */
public final class BattleSurvey {
    private static final String[] HERO={"Ironclad","TheSilent","Defect","Watcher"};
    private static final String[] DEFAULT={"Strike_R,Defend_R,Bash,Strike_R,Defend_R",
            "Strike_G,Defend_G,Neutralize,Strike_G,Defend_G","Strike_B,Defend_B,Zap,Strike_B,Defend_B",
            "Strike_P,Defend_P,Eruption,Strike_P,Defend_P"};
    private static final String FILTER=System.getProperty("vanilla.cases","");
    private static final int MS=Integer.getInteger("vanilla.ms",1200);
    private static final boolean CHALLENGE="challenge".equals(System.getProperty("vanilla.set","basic"));
    private static final int EXTEND=Integer.getInteger("vanilla.extend",0);
    private static int checked,won,bad;
    private static int round;
    private static PrintWriter table;
    private static VanillaSampling sampling;
    private static Method replay;

    private static String[] list(String text) { return text.isEmpty()?new String[0]:text.split(","); }
    private static String signature() throws Exception {
        String text=AbstractDungeon.player.chosenClass+" A"+AbstractDungeon.ascensionLevel+" "+
                Digest.stable(Digest.ofCurrent())+" "+RngStamp.of()+" "+PotionPolicy.cacheTag();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
                java.security.MessageDigest.getInstance("SHA-256").digest(text.getBytes("UTF-8")));
    }
    private static long field(QuickSession job,String name) {
        String value=job.tacticalCounters()+" ";
        int i=value.indexOf(" "+name+"=");
        if(i<0) return 0;
        i+=name.length()+2;
        return Long.parseLong(value.substring(i,value.indexOf(' ',i)));
    }
    private static void trial(String label,int hero,String monster,String deck,String relics,String potion,long seed) throws Exception {
        if(!FILTER.isEmpty() && !FILTER.equals("all") && !Arrays.asList(list(FILTER)).contains(label)) return;
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.playerClass="com.megacrit.cardcrawl.characters."+HERO[hero];
        spec.seed=seed; spec.deck=list(deck); spec.relics=list(relics);
        spec.ascension=Integer.getInteger("vanilla.asc",0);
        for(int i=0;i<spec.deck.length;i++) {
            String id=spec.deck[i];
            if(id.endsWith("+")) {
                id=spec.deck[i]=id.substring(0,id.length()-1);
                int n=spec.upgradeIndices.length;
                spec.upgradeIndices=Arrays.copyOf(spec.upgradeIndices,n+1);
                spec.upgradeIndices[n]=i;
            }
            if(!CardLibrary.cards.containsKey(id)) throw new AssertionError("Missing "+id);
        }
        spec.monsters=list(monster);
        for(int i=0;i<spec.monsters.length;i++) spec.monsters[i]="com.megacrit.cardcrawl.monsters."+spec.monsters[i];
        AbstractPlayer p=ExecutionCheck.room(spec,CHALLENGE || "omniscience".equals(label)?-1:5);
        PotionHelper.potions=new ArrayList<>();
        PotionHelper.initialize(p.chosenClass);
        int slot=0;
        for(String bottle:list(potion)) {
            boolean force=bottle.startsWith("!");
            String type=force?bottle.substring(1):bottle;
            AbstractPotion item=(AbstractPotion)Class.forName("com.megacrit.cardcrawl.potions."+type).newInstance();
            p.potions.set(slot,item);
            item.setAsObtained(slot);
            PotionPolicy.setMode(slot,item.ID,force?PotionPolicy.Mode.FORCE:PotionPolicy.Mode.SMART);
            slot++;
        }
        String key=signature();
        if(sampling!=null) sampling.begin();
        long t=System.nanoTime();
        World root=World.captureLive();
        QuickSession job=new QuickSession(root,MS,false);
        while(!job.finished() && !job.paused()) job.advance(20L);
        for(int i=0;i<EXTEND;i++) {
            Solver.Result old=job.result();
            if(!(job.paused()?job.resume(MS):job.optimize(old,MS))) break;
            while(!job.finished() && !job.paused()) job.advance(20L);
            if(old.win && job.result()!=old && !Solver.betterForTest(job.result(),old))
                throw new AssertionError("Optimizing replaced a stronger route "+label);
        }
        double ms=(System.nanoTime()-t)*1e-6;
        if(sampling!=null) sampling.finish(label,job.workNodes());
        Solver.Result result=job.result();
        if(result==null || job.nodes()!=0 || !job.numericOnly() || World.anyInstalled() ||
                sts1solver.drive.Driver.isInstalled() || !key.equals(signature()))
            throw new AssertionError("Search altered root "+label);
        boolean victory=result.win && result.planVerified && !result.plan.isEmpty();
        boolean confirmed=victory && Boolean.TRUE.equals(replay.invoke(null,root,result));
        if(!key.equals(signature()) || World.anyInstalled() || sts1solver.drive.Driver.isInstalled())
            throw new AssertionError("Validation altered root "+label);
        if(victory!=result.win || !victory && (!result.plan.isEmpty() || result.planVerified)
                || victory && (result.escaped || result.forcedUnsatisfied ||
                Solver.netValueOf(result)!=p.currentHealth-result.endHp()-result.postHeal))
            throw new AssertionError("Incorrect result or exposed prefix "+label);
        boolean mismatch="mismatch".equals(job.numericStatus()) || victory!=confirmed;
        if(field(job,"samples")>1 || field(job,"attempts")>EXTEND+1 ||
                (!mismatch && field(job,"attempts")!=(victory?1:0) && EXTEND==0))
            throw new AssertionError("Native work "+label+" "+job.tacticalCounters());
        if(mismatch) bad++;
        if(confirmed) won++;
        checked++;
        String hp=confirmed?String.valueOf(Solver.netValueOf(result)):"";
        StringBuilder line=new StringBuilder();
        for(Solver.Step step:result.plan) line.append(step.action.label).append(" ");
        table.printf(Locale.ROOT,"%d\t%s\t%d\t%s\t%s\t%s\t%d\t%d\t%d\t%d\t%.3f\t%b\t%s\t%d\t%d\t%d\t%b\t%s\t%s\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d%n",
                round,label,seed,key,job.numericStatus(),job.searchPath(),job.nodes(),job.workNodes(),
                field(job,"rounds"),field(job,"kernelSteps"),ms,victory,hp,result.potionsUsed,
                result.predictedTurns,result.plan.size(),confirmed,job.diagnostic().replace('\t',' '),line,
                p.currentHealth,result.potionHpSpent,field(job,"attempts"),field(job,"samples"),
                field(job,"inspectUs"),field(job,"planUs"),field(job,"replayUs"),field(job,"invalid"),
                field(job,"deferred"),field(job,"vanillaPass"),MS,spec.ascension);
        table.flush();
        Log.info("VANILLA CASE "+label+" status="+job.numericStatus()+" path="+job.searchPath()+
                " work="+job.workNodes()+" loss="+hp+" potions="+result.potionsUsed+" turns="+
                result.predictedTurns+" checked="+confirmed+" ms="+(int)ms+" "+job.diagnostic());
    }
    private static void challenges(long seed) throws Exception {
        String red="Demon Form+,Offering+,Limit Break+,Whirlwind+,Heavy Blade+,Reaper,Disarm+,Shrug It Off+,Impervious,Uppercut+,Pommel Strike+,Strike_R,Defend_R";
        String poison="Catalyst+,Deadly Poison+,Bouncing Flask+,Footwork+,Wraith Form v2+,Leg Sweep+,Burst+,Adrenaline+,Backflip+,Noxious Fumes+,Neutralize+,Survivor+,Defend_G";
        String orb="Biased Cognition+,Core Surge+,Defragment+,Glacier+,Electrodynamics+,Ball Lightning+,Coolheaded+,Seek+,Echo Form+,Fission+,Cold Snap+,Dualcast+,Zap+";
        String stance="TalkToTheHand+,Adaptation+,FlurryOfBlows+,EmptyFist+,Crescendo+,Eruption+,Vigilance+,Wallop+,Tantrum+,WheelKick+,Vault+,Ragnarok+,Scrawl+";
        String r="Pen Nib,Lantern,Ice Cream,Chemical X,Bag of Marbles";
        String g="Snake Skull,Orichalcum,Paper Crane,Lantern";
        String b="Cables,Cracked Core,DataDisk,Bird Faced Urn,Lantern";
        String w="VioletLotus,PureWater,Ornamental Fan,Shuriken,Kunai";
        trial("guardian",0,"exordium.TheGuardian",red,r,"",seed);
        trial("hexaghost",1,"exordium.Hexaghost",poison,g,"",seed);
        trial("slime",2,"exordium.SlimeBoss",orb,b,"",seed);
        trial("book",3,"city.BookOfStabbing",stance,w,"",seed);
        trial("champ",0,"city.Champ",red,r,"",seed);
        trial("automaton",2,"city.BronzeAutomaton",orb,b,"",seed);
        trial("collector",3,"city.TheCollector",stance,w,"",seed);
        trial("time",1,"beyond.TimeEater",poison,g,"",seed);
        trial("awakened",0,"exordium.Cultist,exordium.Cultist,beyond.AwakenedOne",red,r,"",seed);
        trial("donu",2,"beyond.Deca,beyond.Donu",orb,b,"",seed);
        trial("spear",3,"ending.SpireShield,ending.SpireSpear",stance,w,"",seed);
        trial("heart",1,"ending.CorruptHeart",poison,g+",TungstenRod,Thread and Needle","",seed);
        trial("discard",1,"exordium.SlaverBlue,city.Taskmaster,exordium.SlaverRed",
                "Prepared+,Calculated Gamble+,Tactician+,Reflex+,Eviscerate+,Underhanded Strike+,Dagger Spray+,Deflect+,Acrobatics+,Survivor+,Neutralize+,Backflip+,Die Die Die+",
                "Tingsha,Tough Bandages,Ornamental Fan,InkBottle","",seed);
        trial("exhume",0,"city.Centurion,city.Healer",
                "Corruption+,Dark Embrace+,Feel No Pain+,Second Wind+,Power Through+,Exhume+,Fiend Fire+,Shrug It Off+,Impervious+,Immolate+,Strike_R,Defend_R",
                "Charon's Ashes,Medical Kit,InkBottle","",seed);
        trial("tome",0,"beyond.Nemesis",red,"Necronomicon,Brimstone,Pen Nib,Ice Cream","",seed);
        trial("chaos-orb",2,"beyond.Reptomancer",orb,b,"!DistilledChaosPotion",seed);
    }
    private static void potions(long seed) throws Exception {
        String red=DEFAULT[0]+",Strike_R,Strike_R,Defend_R,Defend_R,Shrug It Off,Pommel Strike,Uppercut";
        String green=DEFAULT[1]+",Survivor,Strike_G,Strike_G,Strike_G,Defend_G,Defend_G,Deadly Poison,Acrobatics,Acrobatics,Reflex";
        String blue=DEFAULT[2]+",Dualcast,Cold Snap,Ball Lightning,Defend_B,Glacier,Compile Driver";
        String purple=DEFAULT[3]+",Vigilance,Strike_P,Defend_P,EmptyFist,CrushJoints,ThirdEye";
        String nob="exordium.GremlinNob",cult="exordium.Cultist",plant="city.SnakePlant",book="city.BookOfStabbing";
        trial("forge-discard",1,nob,green,"","BlessingOfTheForge,SteroidPotion",seed);
        trial("forge-poison",1,plant,green,"Snake Skull","BlessingOfTheForge,BlockPotion",seed);
        trial("forge-red",0,book,red,"Burning Blood","BlessingOfTheForge,StrengthPotion",seed);
        trial("forge-stance",3,nob,purple,"","BlessingOfTheForge,EnergyPotion",seed);
        trial("strength",0,nob,red,"","StrengthPotion,BlockPotion",seed);
        trial("strength-scaling",0,book,red+",Heavy Blade,Limit Break","Pen Nib","StrengthPotion,SteroidPotion",seed);
        trial("dexterity",1,plant,green,"Orichalcum","DexterityPotion,BlockPotion",seed);
        trial("focus",2,book,blue,"Cracked Core","FocusPotion,BlockPotion",seed);
        trial("focus-forge",2,plant,blue,"Cracked Core","FocusPotion,BlessingOfTheForge",seed);
        trial("ritual",0,"exordium.TheGuardian",red,"","CultistPotion,FirePotion",seed);
        trial("plated",3,plant,purple,"","EssenceOfSteel,StrengthPotion",seed);
        trial("regen",1,cult,green,"","RegenPotion,DexterityPotion",seed);
        trial("block",0,nob,red,"","BlockPotion,SteroidPotion",seed);
        trial("body-slam",0,cult,red+",Body Slam,Entrench","","BlockPotion",seed);
        trial("forced",1,cult,green,"","!BlessingOfTheForge,SteroidPotion",seed);
        trial("no-belt",2,plant,blue,"Cracked Core","",seed);
    }
    private static void cases(long seed) throws Exception {
        if("potions".equals(System.getProperty("vanilla.set"))) { potions(seed); return; }
        if(CHALLENGE) { challenges(seed); return; }
        String jaw="exordium.JawWorm",cult="exordium.Cultist";
        trial("starter",0,jaw,DEFAULT[0]+","+DEFAULT[0],"Burning Blood","",seed);
        trial("shiv",1,jaw,"Blade Dance,Cloak And Dagger,Accuracy,Finisher,After Image,"+DEFAULT[1],"Shuriken","",seed);
        trial("fumes",1,jaw,"Noxious Fumes,Neutralize,Defend_G,Strike_G,Backflip","","",seed);
        trial("poison",1,"city.SnakePlant","Catalyst,Deadly Poison,Bouncing Flask,Leg Sweep,Noxious Fumes,"+DEFAULT[1],"Snake Skull","",seed);
        trial("prepared",1,cult,"Prepared,Prepared,Survivor,Underhanded Strike,Eviscerate,"+DEFAULT[1],"Tough Bandages","",seed);
        trial("daggers",1,"exordium.LouseNormal,exordium.LouseDefensive","Die Die Die,Dagger Spray,Backflip,Neutralize,Predator,"+DEFAULT[1],"Kunai","",seed);
        trial("corruption",0,jaw,"Corruption,Dark Embrace,Feel No Pain,Shockwave,Fiend Fire,"+DEFAULT[0],"Charon's Ashes","",seed);
        trial("strength",0,"exordium.GremlinNob","Flex,Limit Break,Heavy Blade,Double Tap,Whirlwind,"+DEFAULT[0],"Pen Nib","",seed);
        trial("barricade",0,cult,"Barricade,Body Slam,Entrench,Impervious,Metallicize,"+DEFAULT[0],"TheAbacus","",seed);
        trial("double",0,jaw,"Double Tap,Rampage,Pommel Strike,Headbutt,Armaments,"+DEFAULT[0],"Necronomicon","",seed);
        trial("ice",2,jaw,"Glacier,Cold Snap,Blizzard,Defragment,Compile Driver,"+DEFAULT[2],"Cables","",seed);
        trial("dark",2,cult,"Darkness,Doom and Gloom,Loop,Dualcast,Redo,"+DEFAULT[2],"DataDisk","",seed);
        trial("echo",2,"city.Byrd,city.Byrd","Echo Form,Ball Lightning,Electrodynamics,Double Energy,Seek,"+DEFAULT[2],"Cracked Core","",seed);
        trial("claw",2,"city.Byrd","Gash,Gash,Scrape,Go for the Eyes,All For One,"+DEFAULT[2],"Nuclear Battery","",seed);
        trial("stance",3,jaw,"Crescendo,EmptyFist,FlurryOfBlows,Adaptation,Vigilance,"+DEFAULT[3],"VioletLotus","",seed);
        trial("scry",3,"exordium.GremlinNob","Nirvana,Weave,ThirdEye,CutThroughFate,JustLucky,"+DEFAULT[3],"GoldenEye","",seed);
        trial("vault",3,cult,"Vault,WheelKick,Tantrum,Wallop,Meditate,"+DEFAULT[3],"","",seed);
        trial("omniscience",3,cult,"Omniscience,DeusExMachina,Ragnarok,Pray,Prostrate,"+DEFAULT[3],"","",seed);
        trial("power-drink",0,jaw,DEFAULT[0]+","+DEFAULT[0],"Mummified Hand","!PowerPotion",seed);
        trial("attack-drink",0,jaw,DEFAULT[0]+","+DEFAULT[0],"","!AttackPotion",seed);
        trial("chaos",0,jaw,DEFAULT[0]+","+DEFAULT[0],"","!DistilledChaosPotion",seed);
        trial("abacus",2,jaw,"Skim,Cold Snap,Beam Cell,Sweeping Beam,Reinforced Body","TheAbacus","",seed);
        trial("mixed",1,"city.Chosen","PiercingWail,Footwork,Leg Sweep,Deadly Poison,Catalyst,"+DEFAULT[1],"Orichalcum","WeakenPotion",seed);
        trial("fast",0,"exordium.LouseNormal",DEFAULT[0],"","",seed);
    }
    public static void run() throws Exception {
        replay=Class.forName("sts1solver.probe.BattleBench").getDeclaredMethod("check",World.class,Solver.Result.class);
        replay.setAccessible(true);
        try(PrintWriter out=new PrintWriter("survey.tsv","UTF-8");
                VanillaSampling sampler=Boolean.getBoolean("vanilla.profile")?new VanillaSampling():null) {
            table=out;
            sampling=sampler;
            table.println("round\tcase\tseed\troot\tstatus\tpath\tnative\tcandidates\texpanded\tsteps\tms\tvictory\tloss\tpotions\tturn\tlength\tchecked\tdiagnostic\tline\tstartHp\tprice\tchecks\tsamples\tinspectUs\tplanUs\treplayUs\tinvalid\tdeferred\tpass\tbudgetMs\tascension");
            int rounds=Integer.getInteger("vanilla.rounds",1),count=Integer.getInteger("vanilla.seeds",1);
            long first=Long.getLong("vanilla.first",73405L);
            for(round=0;round<rounds;round++) for(long i=0;i<count;i++) cases(first+i);
        }
        Log.info("VANILLA SURVEY cases="+checked+" wins="+won+" mismatch="+bad);
        if(bad>0 && !Boolean.getBoolean("vanilla.audit")) throw new AssertionError("Divergent routes "+bad);
    }
}
