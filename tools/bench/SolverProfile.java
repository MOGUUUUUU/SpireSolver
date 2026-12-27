import jdk.jfr.consumer.*;
import java.util.*;
import java.nio.file.Paths;

/** TLAB sample weights are estimates, unlike ThreadMXBean allocation counters. */
public final class SolverProfile {
    private static final Map<String,Map<String,Long>> sections=new TreeMap<>();
    private static void add(String section,String name,long weight) {
        sections.computeIfAbsent(section,k->new HashMap<>()).merge(name,weight,Long::sum);
    }
    private static void sample(RecordedEvent e) {
        if(e.getStackTrace()==null) return;
        List<String> path=new ArrayList<>();
        for(RecordedFrame f:e.getStackTrace().getFrames()) {
            RecordedMethod m=f.getMethod();
            String type=m.getType().getName();
            path.add(type.substring(type.lastIndexOf('.')+1)+"."+m.getName());
        }
        int q=path.lastIndexOf("QuickSession.advance");
        if(q<0) return;
        String type=e.getEventType().getName();
        boolean allocation=type.contains("Allocation");
        long weight=allocation? e.getLong(type.endsWith("InNewTLAB")?"tlabSize":"allocationSize"):1;
        String kind=allocation?"alloc":"cpu";
        String head=allocation?e.getClass("objectClass").getName():path.get(0);
        add(kind+".all",head,weight);
        String group="other";
        for(String marker:new String[]{"World.fork","World.install","World.uninstall","World.readBack",
                "World.trimPresentation","Legal.apply","Legal.actions","Solver.readChoice","Solver.replay",
                "NativeTactics.pass","PhasePlanner.advance","TurnPlanner$Job.advance","NativeTactics.forecast"}) {
            if(path.contains(marker)) {group=marker; break;}
        }
        add(kind+".cost",group,weight);
        if(!group.equals("other") && (group.contains("Planner") || group.contains("Legal") || group.contains("fork"))) {
            add(kind+"."+group,head+" <- "+String.join(" ",path.subList(allocation?0:1,Math.min(4,path.size()))),weight);
        }
        if(group.equals("other")) add(kind+".misc",head+" <- "+String.join(" ",path.subList(0,Math.min(4,path.size()))),weight);
    }
    public static void main(String[] a) throws Exception {
        try(RecordingFile f=new RecordingFile(Paths.get(a[0]))) {
            while(f.hasMoreEvents()) sample(f.readEvent());
        }
        for(Map.Entry<String,Map<String,Long>> section:sections.entrySet()) {
            Map<String,Long> values=section.getValue();
            System.out.println("## "+section.getKey()+" total="+values.values().stream().mapToLong(x->x).sum());
            values.entrySet().stream().sorted((x,y)->y.getValue().compareTo(x.getValue()))
                    .limit(20).forEach(x->System.out.println(x.getValue()+" "+x.getKey()));
        }
    }
}
