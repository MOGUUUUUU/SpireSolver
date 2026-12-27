import jdk.jfr.consumer.*;
import java.nio.file.*;
import java.util.*;

/** Offline analysis for bench.ps1 -Flight. Requires a JDK with the JFR consumer API. */
public final class SearchProfile {
    private static final Map<String,Map<String,Long>> counts=new LinkedHashMap<>();

    private static void add(String group,String name,long value) {
        counts.computeIfAbsent(group,k->new HashMap<>()).merge(name,value,Long::sum);
    }

    private static void sample(RecordedEvent e) {
        boolean cpu=e.getEventType().getName().equals("jdk.ExecutionSample");
        boolean tlab=e.getEventType().getName().equals("jdk.ObjectAllocationInNewTLAB");
        if(!cpu && !tlab && !e.getEventType().getName().equals("jdk.ObjectAllocationOutsideTLAB")) return;
        if(e.getStackTrace()==null) return;
        String top=null, planner=null, site=null;
        boolean job=false, replay=false, advance=false;
        for(RecordedFrame frame:e.getStackTrace().getFrames()) {
            if(!frame.isJavaFrame()) continue;
            RecordedMethod m=frame.getMethod();
            String method=m.getType().getName()+"."+m.getName();
            if(method.equals("sts1solver.search.QuickSession.advance")) job=true;
            if(method.equals("sts1solver.search.Solver.replay")) replay=true;
            if(method.equals("sts1solver.fast.TurnPlanner$Job.advance") ||
                    method.equals("sts1solver.fast.PhasePlanner.advance")) advance=true;
            if(top==null) top=method;
            if(planner==null && method.startsWith("sts1solver.fast.")) {
                planner=method.substring("sts1solver.fast.".length());
                site=planner+":"+frame.getLineNumber();
            }
        }
        if(!job || top==null) return;
        long n=cpu?1:e.getLong(tlab?"tlabSize":"allocationSize");
        String prefix=cpu?"samples":"estimatedBytes";
        String region=advance?"planner":replay?"replay":"other";
        add(prefix+".advance",region,n);
        if(!advance || planner==null) return;
        add(prefix+".planner.frame",planner,n);
        add(prefix+".planner.site",site,n);
        add(prefix+".planner.leaf",cpu?top:e.getClass("objectClass").getName(),n);
    }

    public static void main(String[] args)throws Exception {
        for(String path:args) try(RecordingFile input=new RecordingFile(Paths.get(path))) {
            while(input.hasMoreEvents()) sample(input.readEvent());
        }
        for(Map.Entry<String,Map<String,Long>> section:counts.entrySet()) {
            long total=section.getValue().values().stream().mapToLong(v->v).sum();
            System.out.println(section.getKey()+" total="+total);
            section.getValue().entrySet().stream()
                    .sorted(Map.Entry.<String,Long>comparingByValue().reversed()).limit(15)
                    .forEach(e->System.out.printf(Locale.ROOT,"  %5.1f%% %10d  %s%n",100.*e.getValue()/total,e.getValue(),e.getKey()));
        }
        if(!counts.containsKey("samples.advance")) throw new IllegalStateException("Missing search samples");
    }
}
