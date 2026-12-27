package sts1solver.search;

public final class ReplayEquivalenceTest {
    private static String sample(String e) {
        return "|t=4 hp=52 H=A,B D=C,D X=D E="+e+"|M0=Sentry:22 b=0";
    }
    public static void main(String[] args) {
        String a=sample("Dazed,AscendersBane,Dazed");
        String b=sample("AscendersBane,Dazed,Dazed");
        assert ReplayEquivalence.inertPermutation(a,b);
        assert !ReplayEquivalence.inertPermutation(a,b.replace("22","23"));
        assert !ReplayEquivalence.inertPermutation(a,b.replace("A,B","B,A"));
        assert !ReplayEquivalence.inertPermutation(a,b.replace("C,D","D,C"));
        assert !ReplayEquivalence.inertPermutation(a,b.replace("X=D","X=C"));
        assert !ReplayEquivalence.inertPermutation(a,sample("AscendersBane,Dazed"));
        assert !ReplayEquivalence.inertPermutation(a,sample("AscendersBane,Dazed,Dazed+"));
        assert !ReplayEquivalence.inertPermutation(a,sample("AscendersBane,Dazed,Wound"));
        assert !ReplayEquivalence.inertPermutation(sample("Wound,Dazed"),sample("Dazed,Wound"));
        assert !ReplayEquivalence.inertPermutation(sample("Dazed,Dazed"),sample("Dazed,Dazed"));
        assert !ReplayEquivalence.inertPermutation(sample("AscendersBane,Dazed,Shiv"),sample("Shiv,Dazed,AscendersBane"));
        System.out.println("ReplayEquivalenceTest OK");
    }
}
