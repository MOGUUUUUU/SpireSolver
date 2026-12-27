package sts1solver.mirror;

import java.util.Random;
import java.util.regex.Pattern;

public final class StableKeyTest {
    private static final Pattern FILTER=Pattern.compile(" (?:ph|q|use|end)=\\S+");
    private static String original(String s) {
        if(s==null) return "";
        StringBuilder b=new StringBuilder(s.length());
        for(String t:s.split("\\|")) {
            String p=t.trim();
            if(p.startsWith("ph=")||p.startsWith("q=")||p.startsWith("use=")||p.startsWith("end=")) continue;
            b.append('|').append(p.startsWith("M")?Digest.monsterStable(p):p);
        }
        return FILTER.matcher(b).replaceAll("");
    }

    private static void check(String s) {
        String expected=original(s);
        assert expected.equals(Digest.stable(s)):s+" -> "+expected+" != "+Digest.stable(s);
        assert (expected+"|rng=s").contentEquals(Digest.stableKey(s,576).append("|rng=s"));
    }

    public static void main(String[] args) {
        check(null);
        check("");
        check("||");
        check("  | |  ||");
        check("t=3 ph=EXECUTING_ACTIONS q=3/0/0 use=0 end=0 | P hp=13/24 b=2 e=3 | M0=Test:9/9 d=00");
        String[] pieces={" ", "    ", "|", "|||", "\n", "\t", "\r", "\f", "\u000b", "\u0010", "\u2003",
            "M0=测试:0/5", ":0/", "M1=蟹:1/5", " b=12", " P hp=1/5", " P", " q=", " ph=", " end=", " use=",
            "ph=", "q=", "use=", "end=", " q=🥑", "1", "0", " A", " q=q=2", "x", " d=11", " d=00", " in=ATTACK",
            " d=11xxx", " dm=23", " pw=Curl Up10", " end=0|", " mv=2", " pw=mod|q=5", " M", " end=X\tq=v"};
        Random r=new Random(514);
        for(int i=0;i<50000;i++) {
            StringBuilder b=new StringBuilder();
            for(int j=r.nextInt(45);j>0;j--) b.append(pieces[r.nextInt(pieces.length)]);
            check(b.toString());
        }
        System.out.println("StableKeyTest OK: 50000 mixed phase, intent, power and delimiter cases");
    }
}
