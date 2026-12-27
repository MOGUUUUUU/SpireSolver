package sts1solver.fast;
import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;
/** Compare TurnCatalog.shuffled to physically appending the suffix and
 * using Deck.draw, including permutation reuse and invalidation. */
public final class PackedDealTest {
    private static boolean verify(Deck deck,TurnCatalog catalog,TurnCatalog.Change change,
                                  State origin,int n) {
        State expected=new State(),result=new State();
        expected.copy(origin);
        change.apply(expected);
        int missing=deck.in.handSize-origin.draw;
        int next=origin.shuffle+(missing>n?2:1);
        boolean complete=deck.draw(expected,deck.in.handSize);
        if(complete!=(next<=deck.in.seeds.length))
            throw new AssertionError("incorrect shuffle budget");
        result.copy(origin);
        catalog.start(origin);
        if(catalog.shuffled(origin,result,change,deck,n)!=complete)
            throw new AssertionError("packed budget mismatch");
        if(!complete) return false;
        if(result.n!=expected.n || result.hand!=expected.hand ||
                result.draw!=expected.draw || result.d0!=expected.d0 ||
                result.d1!=expected.d1 || result.d2!=expected.d2 ||
                result.discard!=0 || result.x0!=0 || result.x1!=0 || result.x2!=0 ||
                result.shuffle!=next || expected.shuffle!=next)
            throw new AssertionError("mismatch for "+n+" cards at shuffle "+origin.shuffle);
        return true;
    }

    public static void main(String[] args){
        Random random=new Random(81797221L);
        int count=0,refused=0;
        Input in=new Input();
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=random.nextLong();
        Deck deck=new Deck(in);
        TurnCatalog catalog=new TurnCatalog();
        for(int appended=0;appended<=14;appended++){
            TurnCatalog.Change change=new TurnCatalog.Change();
            change.appended=appended;
            for(int i=0;i<appended;i++) change.suffix|=(1L+random.nextInt(15))<<(4*i);
            for(int n=Math.max(1,appended);n<=16;n++) {
                for(int drawn=0;drawn<10;drawn++) {
                    for(int need=1;need<=10-drawn;need++){
                        in.handSize=drawn+need;
                        for(int index:new int[]{0,1,31,0}) {
                            for(int repeat=0;repeat<3;repeat++) {
                                State origin=new State();
                                origin.shuffle=index;
                                for(int i=0;i<drawn;i++) origin.putDraw(1+random.nextInt(15));
                                for(int i=0;i<n-appended;i++) origin.drop(1+random.nextInt(15));
                                if(verify(deck,catalog,change,origin,n)) count++;
                                else refused++;
                                if(index==31) {
                                    // Keep the original fixtures and repeat
                                    // each last-seed case with two remaining.
                                    origin.shuffle--;
                                    if(!verify(deck,catalog,change,origin,n))
                                        throw new AssertionError("missing final pair of seeds");
                                    count++;
                                }
                            }
                        }
                    }
                }
            }
        }
        if(refused!=1980 || count!=120945) throw new AssertionError("lost shuffle coverage");
        System.out.println("PackedDealTest matched "+count+" physical deals and "+refused+" exhausted budgets");
    }
}
