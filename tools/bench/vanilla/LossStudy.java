package sts1solver.search;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.BattlePlanner;
import sts1solver.fast.vanilla.GrowthPolicy;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.PrefixTrace;
import sts1solver.fast.vanilla.State;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;

/** Fixed-work study of the general numeric planner. Independent of the
 * timed guard scores, player saves and the game's clock. */
public final class LossStudy {
    private static final int LIMIT=Integer.getInteger("sts1bench.candidates",0);
    private static final int REPEATS=Integer.getInteger("sts1bench.repeats",1);
    private static final int OFFSET=Integer.getInteger("sts1bench.seedOffset",0);
    private static final boolean REPLAYS=Boolean.getBoolean("sts1bench.replayChecks");
    private static final boolean STABILITY=Boolean.getBoolean("sts1bench.stability");
    private static final String DISCOVERY=Boolean.getBoolean("sts1bench.discovery")?"installed":"raw";

    private static List<Move> reference(String[] row) {
        if("local".equals(row[1])) return LocalGuards.heartWitness(row[0]);
        List<Move> moves=new ArrayList<>();
        for(String token:row[5].split(" ")) {
            String[] part=token.split(":");
            int kind;
            switch(part[0]) {
                case "play": kind=Move.PLAY; break;
                case "drink": kind=Move.DRINK; break;
                case "end": kind=Move.END; break;
                case "select": kind=Move.SELECT; break;
                default: throw new IllegalArgumentException(token);
            }
            int[] ranks=new int[part.length-3];
            for(int i=0;i<ranks.length;i++) ranks[i]=Integer.parseInt(part[i+3]);
            moves.add(new Move(kind,Integer.parseInt(part[1]),Integer.parseInt(part[2]),ranks));
        }
        return moves;
    }

    private static String solve(BattlePlanner planner,State opening,String before,int limit) {
        long start=System.currentTimeMillis();
        boolean done=planner.advanceTo(limit);
        if(planner.generated()>limit || !done && planner.generated()!=limit || !planner.initial().same(opening))
            throw new AssertionError("Candidate budget or root changed");
        String work=planner.generated()+","+planner.expanded()+","+planner.steps()+","+done+",";
        if(planner.best()==null) return work+"incomplete,,,,,,,,,";
        Solver.clearExpandFailures();
        VanillaReplay replay=new VanillaReplay(planner);
        Solver.Result win=replay.verify(World.captureLive(),start,planner.generated());
        if(World.anyInstalled() || Driver.isInstalled() || !before.equals(LocalGuards.signature()) ||
                VanillaCheck.mismatch(opening)!=null) throw new AssertionError("Opening changed");
        // A rejected proposal has no score. Keep its first discrepancy
        // visible in experiments, and let quick reject the whole batch.
        if(win==null) return work+"mismatch,,,,,,,,,\""+replay.reason().replace("\"","\"\"")+"\"";
        if(!win.planVerified || !win.completeVictory || win.escaped || win.forcedUnsatisfied ||
                !Solver.expandFailures().isEmpty() || win.plan.get(win.plan.size()-1).turnAfter!=win.predictedTurns)
            throw new AssertionError("Invalid verified result");
        int hp=win.endHp()+win.postHeal,loss=opening.player.hp-hp;
        return work+"verified,"+hp+","+loss+","+win.potionsUsed+","+win.potionHpSpent+","+
                (loss+win.potionHpSpent)+","+win.goldDelta+","+win.predictedTurns+",\""+planner.best().moves+"\",";
    }

    private static void study(String[] row,PrintWriter results,PrintWriter detail,PrintWriter phases,
                              String deck,int limit) throws Exception {
        if(limit<=0) throw new IllegalArgumentException("Missing study budget");
        String name=row[0],before=LocalGuards.signature();
        State opening=VanillaSnapshot.forSearch();
        String key=LocalGuards.fingerprint(before,opening);
        if(!STABILITY && OFFSET==0 && !key.equals(row[3]))
            throw new AssertionError("Different opening "+name);
        String expected=null;
        long start=System.nanoTime();
        for(int i=0;i<REPEATS;i++) {
            BattlePlanner planner=STABILITY || (REPLAYS && "standalone".equals(row[1]))
                    ?new BattlePlanner(opening).searchToLimit()
                    :new BattlePlanner(opening);
            String result=solve(planner,opening,before,limit);
            if(expected!=null && !result.equals(expected)) throw new AssertionError("Unstable search "+name);
            expected=result;
        }
        double measuredMs=(System.nanoTime()-start)/1000000.0/REPEATS;
        // Reference actions are first decoded after all independent runs.
        String summary=",";
        if(detail!=null) {
            BattlePlanner shadow=new BattlePlanner(opening);
            PrefixTrace trace=new PrefixTrace(shadow,reference(row),Integer.parseInt(row[4]));
            if(!solve(shadow,opening,before,limit).equals(expected)) throw new AssertionError("Trace changed "+name);
            summary=trace.report(name,detail,phases);
            if(detail.checkError() || phases.checkError()) throw new AssertionError("Trace write failed");
        }
        results.println(name+","+key+","+limit+","+REPEATS+","+row[4]+","+summary+","+expected+","+measuredMs+
                ","+row[2]+","+deck+","+DISCOVERY);
        if(results.checkError()) throw new AssertionError("Result write failed");
    }

    // Use every naturally shuffled opening in file order. Rotate intact
    // decks within a class before filtering so -Only reproduces the batch.
    private static void seeded(Map<String,String[]> fixtures,String only,PrintWriter results) throws Exception {
        List<String[]> rows=new ArrayList<>();
        for(String[] row:fixtures.values()) if(row[14].isEmpty()) rows.add(row);
        if(rows.size()!=140) throw new AssertionError("Incomplete shuffled encounter set");
        boolean vary=Boolean.getBoolean("sts1bench.varyDecks");
        int solved=0;
        for(int i=0;i<rows.size();i++) {
            String[] row=rows.get(i).clone();
            if(!only.isEmpty() && !only.equals(row[0])) continue;
            int j=i;
            if(vary) {
                do { j=(j+1)%rows.size(); } while(!rows.get(j)[1].equals(row[1]));
                if(rows.get(j)[7].equals(row[7])) throw new AssertionError("Unchanged deck "+row[0]);
                row[7]=rows.get(j)[7];
            }
            row[4]=Long.toString(Math.addExact(Long.parseLong(row[4]),OFFSET));
            EncounterGuards.open(row);
            study(new String[]{row[0],row[0],row[4],"","",""},results,null,null,rows.get(j)[0],LIMIT);
            solved++;
        }
        if(solved!=(only.isEmpty()?rows.size():1)) throw new AssertionError("Unknown shuffled encounter "+only);
    }

    public static void run() throws Exception {
        if(REPEATS<=0) throw new IllegalArgumentException("Missing study repeats");
        if(REPLAYS && (OFFSET!=0 || LIMIT!=0 || Boolean.getBoolean("sts1bench.trace") || !"raw".equals(DISCOVERY)))
            throw new IllegalArgumentException("Replay checks require their original budgets and raw engine");
        String only=System.getProperty("sts1bench.only","");
        Map<String,String[]> fixtures=new LinkedHashMap<>();
        for(String line:Files.readAllLines(Paths.get("encounter-guards.tsv"))) {
            String[] row=line.split("\t",-1);
            if(row.length!=15 || fixtures.put(row[0],row)!=null) throw new AssertionError("Invalid fixture");
        }
        if(REPLAYS) {
            List<String> openings=Files.readAllLines(Paths.get("replay-openings.tsv"));
            for(String line:openings.subList(1,openings.size())) {
                // The last two columns are regression scores, never planner input.
                String[] row=line.split("\t",-1);
                if(row.length!=17 || fixtures.put(row[0],java.util.Arrays.copyOf(row,15))!=null)
                    throw new AssertionError("Invalid replay opening");
            }
        }
        ExecutionCheck.room(new Synthetic.Spec(),-1);
        Set<String> names=new HashSet<>();
        try(PrintWriter results=new PrintWriter("loss-study.csv","UTF-8");
            PrintWriter detail=Boolean.getBoolean("sts1bench.trace")?new PrintWriter("prefixes.csv","UTF-8"):null;
            PrintWriter phases=detail!=null?new PrintWriter("phases.csv","UTF-8"):null) {
            results.println("case,rootKey,limit,repeats,referenceHp,prefix,reason,workNodes,expanded,kernelSteps,done,"+
                    "status,victoryHp,hpLoss,resources,price,cost,gold,turn,moves,discrepancy,measuredMs,seed,deckSource,discovery");
            if(STABILITY) {
                // Exercise the same full DFS as timed sessions, without using
                // the timed winner or its score. The batch audit checks roots.
                GrowthPolicy saved=CombatObjective.growth();
                try {
                    CombatObjective.setGrowth(EncounterGuards.zeroBudget());
                    List<String> cases=Files.readAllLines(Paths.get("guard-stability.tsv"));
                    for(String line:cases.subList(1,cases.size())) {
                        String[] spec=line.split("\t",-1);
                        if(spec.length!=2 || !names.add(spec[0])) throw new AssertionError(line);
                        String[] fixture=fixtures.get(spec[0]);
                        EncounterGuards.open(fixture);
                        study(new String[]{spec[0],spec[0],fixture[4],"","",""},results,null,null,
                                spec[0],Integer.parseInt(spec[1]));
                    }
                } finally { CombatObjective.setGrowth(saved); }
                return;
            }
            if(OFFSET!=0) {
                if(detail!=null) throw new IllegalArgumentException("Fresh seeds have no reference");
                seeded(fixtures,only,results);
                return;
            }
            if(detail!=null) {
                detail.println(PrefixTrace.HEADER);
                phases.println(PrefixTrace.PHASES);
            }
            List<String> lines=Files.readAllLines(Paths.get(REPLAYS?"loss-replays.tsv":"loss-study.tsv"));
            for(String line:lines.subList(1,lines.size())) {
                String[] row=line.split("\t",-1);
                if(row.length!=6 || !names.add(row[0])) throw new AssertionError("Invalid study case");
                if(!only.isEmpty() && !only.equals(row[0])) continue;
                String deck=row[1];
                int limit=LIMIT;
                if(REPLAYS && "standalone".equals(row[1])) {
                    // These naturally shuffled decks were discovered with the
                    // full planner and no growth credit, outside the guard pool.
                    GrowthPolicy saved=CombatObjective.growth();
                    try {
                        CombatObjective.setGrowth(EncounterGuards.zeroBudget());
                        String[] fixture=fixtures.get(row[4]);
                        if(!row[2].equals(fixture[4])) throw new AssertionError("Changed replay seed");
                        EncounterGuards.open(fixture);
                        deck=row[4];
                        limit=Integer.parseInt(row[5]);
                        row[4]=row[5]="";
                        study(row,results,null,null,deck,limit);
                    } finally { CombatObjective.setGrowth(saved); }
                    continue;
                }
                if("local".equals(row[1])) LocalGuards.opening(row[0]);
                else {
                    String[] fixture=fixtures.get(row[1]).clone();
                    fixture[4]=row[2];
                    if(REPLAYS) {
                        // These regressions supply a deck and a budget,
                        // never reference moves or a starting solution.
                        deck=row[4];
                        String[] source=fixtures.get(deck);
                        if(!fixture[1].equals(source[1]) || !fixture[14].isEmpty() || !source[14].isEmpty())
                            throw new AssertionError("Invalid shuffled deck "+deck);
                        fixture[7]=source[7];
                        limit=Integer.parseInt(row[5]);
                        row[4]=row[5]="";
                    }
                    EncounterGuards.open(fixture);
                }
                try { study(row,results,detail,phases,deck,limit); }
                catch(Exception | AssertionError e) { throw new AssertionError(row[0],e); }
            }
            if(names.isEmpty() || !REPLAYS && names.size()!=30 || !only.isEmpty() && !names.contains(only))
                throw new AssertionError("Incomplete study");
        }
    }
}
