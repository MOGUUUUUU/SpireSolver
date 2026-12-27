package sts1solver.fast;
import java.util.*;
import static sts1solver.fast.TurnPlanner.*;
/** Compare TurnCatalog.shuffled to physically appending the suffix and
 * using Deck.draw, including permutation reuse and invalidation. */
public final class PackedDealTest {
    public static void main(String[] args){
        Random random=new Random(81797221L);
        int count=0;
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
                                State expected=new State();
                                expected.copy(origin);
                                change.apply(expected);
                                if(!deck.draw(expected,in.handSize)) throw new AssertionError("bad reference");
                                State result=new State();
                                result.copy(origin);
                                catalog.start(origin);
                                catalog.shuffled(origin,result,change,deck,n);
                                if(result.n!=expected.n || result.hand!=expected.hand ||
                                        result.draw!=expected.draw || result.d0!=expected.d0 ||
                                        result.d1!=expected.d1 || result.d2!=expected.d2 ||
                                        result.discard!=0 || result.x0!=0 || result.x1!=0 || result.x2!=0 ||
                                        result.shuffle!=expected.shuffle)
                                    throw new AssertionError("mismatch at "+count);
                                count++;
                            }
                        }
                    }
                }
            }
        }
        System.out.println("PackedDealTest matched "+count+" physical deals");
    }
}