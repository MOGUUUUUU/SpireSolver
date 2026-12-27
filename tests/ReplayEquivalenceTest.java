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
        int[] batches={0,1,1,2,2};
        String heart=sample("Shiv,Dazed,Void,AscendersBane,Dazed");
        String flipped=sample("Shiv,Void,Dazed,Dazed,AscendersBane");
        assert ReplayEquivalence.sameBatches(heart,flipped,batches);
        assert !ReplayEquivalence.sameBatches(heart,sample("Shiv,Dazed,AscendersBane,Void,Dazed"),batches);
        assert !ReplayEquivalence.sameBatches(heart,sample("Dazed,Shiv,Void,AscendersBane,Dazed"),batches);
        assert !ReplayEquivalence.sameBatches(heart,flipped.replace("52","51"),batches);
        assert !ReplayEquivalence.sameBatches(heart,flipped.replace("Void","Daze"),batches);
        assert !ReplayEquivalence.sameBatches(heart,flipped,new int[]{1,1});
        System.out.println("ReplayEquivalenceTest OK");
    }
}
