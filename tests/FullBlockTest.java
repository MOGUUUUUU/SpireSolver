package sts1solver.fast;

import java.util.Arrays;
import static sts1solver.fast.TurnPlanner.*;

/** Small fixed duels with known damage, independent of the game's clock or RNG. */
public final class FullBlockTest {
    private static final int HIT=1, WAVE_CARD=2, GUARD=3;
    private static int checks;

    private static void require(boolean ok,String why) {
        if(!ok) throw new AssertionError(why);
    }

    // One strike per turn. The last one kills before the otherwise fatal hit.
    private static Input duel(int... attacks) {
        Input in=new Input();
        in.attrition=true;
        in.enemies=1; in.hp=80; in.enemyHp=6*(attacks.length+1);
        in.energy=in.recharge=in.handSize=1;
        in.cards[HIT]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[WAVE_CARD]=new Card(WAVE,1,5,5,0,true,false);
        in.cards[GUARD]=new Card(DEFEND,1,0,5,0,false,true);
        in.hand=new int[]{HIT}; in.discard=new int[0];
        in.draw=new int[attacks.length];
        Arrays.fill(in.draw,HIT);
        for(int i=0;i<=attacks.length;i++) {
            Frame f=in.frames[i]=new Frame();
            f.attacks[0]=i<attacks.length?attacks[i]:200;
        }
        return in;
    }

    private static Route win(Input in,int loss,int round) {
        Route r=TurnPlanner.solve(in,10000,Long.MAX_VALUE);
        require(r.settled && r.moves!=null && r.loss==loss && r.round==round && r.potions==0,
                "wrong unassisted result "+r.loss+"/"+r.round+" "+Arrays.toString(r.moves));
        return r;
    }

    private static String snapshot(Input in) {
        int[] stats={in.hp,in.block,in.energy,in.recharge,in.handSize,in.strength,in.dexterity,
                in.stance,in.orbs,in.slots,in.focus,in.enemies,in.enemyHp,in.vulnerable,in.weak,
                in.poison,in.artifact,in.fire,in.blockPotion,in.strengthPotion,in.curl,
                in.statusToken,in.shivToken};
        StringBuilder text=new StringBuilder(Arrays.toString(stats)).append(in.attrition)
                .append(in.branching).append(in.forced).append(Arrays.toString(in.hand))
                .append(Arrays.toString(in.draw)).append(Arrays.toString(in.discard))
                .append(Arrays.toString(in.seeds)).append(Arrays.toString(in.cards))
                .append(Arrays.toString(in.frames));
        for(Frame f:in.frames) if(f!=null)
            text.append(Arrays.toString(f.attacks)).append(Arrays.toString(f.armor))
                    .append(Arrays.toString(f.status)).append(Arrays.toString(f.moves))
                    .append(Arrays.toString(new int[]{f.strength,f.dexterity,f.enrage,
                            f.weak,f.frail,f.vulnerable,f.wakeMove})).append(f.sleeping);
        return text.toString();
    }

    private static Route apply(Input in,Route original,int potency) {
        String before=snapshot(in);
        int[] moves=original==null || original.moves==null?null:original.moves.clone();
        Route r=TurnPlanner.withFullBlock(in,original,potency);
        require(before.equals(snapshot(in)),"mutated input");
        require(original==null || Arrays.equals(moves,original.moves),"mutated original route");
        checks++;
        return r;
    }

    private static Route insert(Input in,Route original,int potency,int position) {
        Route r=apply(in,original,potency);
        require(r!=null && r!=original && r.settled && r.potions==1 && r.loss==original.loss-potency
                && r.round==original.round && r.generated==original.generated
                && r.expanded==original.expanded,"wrong converted result");
        require(r.moves.length==original.moves.length+1 && (position==0 || index(r.moves[position-1])==END),
                "drink must open the chosen hand");
        for(int i=0;i<r.moves.length;i++) {
            int m=r.moves[i];
            if(i==position) {
                require(index(m)==POTION && target(m)==-1 && token(m)==0 && chosen(m)==-1 && face(m)==0,
                        "wrong drink at "+i);
            } else require(m==original.moves[i<position?i:i-1],"changed action at "+i);
        }
        return r;
    }

    private static void reject(Input in,Route r,int potency,String name) {
        require(apply(in,r,potency)==null,"should defer "+name);
    }

    private static void optionalBoundary() {
        // At one energy, four attacks kill. Without a Block Potion the
        // third hit is fatal and a potion-free bound could hide the win.
        Input in=duel(0,0,5);
        in.hp=5; in.enemyHp=36; in.vulnerable=4;
        in.handSize=2; in.hand=new int[]{HIT,GUARD}; in.draw=new int[]{HIT,HIT};
        in.blockPotion=12;
        require(DrawHorizon.inspect(in)==null,"unmodeled absorption in horizon");
        try {
            TurnPlanner.solve(in,50000,Long.MAX_VALUE);
            throw new AssertionError("unchecked potion entry");
        } catch(IllegalArgumentException expected) {
            require(expected.getMessage().contains("ordered"),"unexpected rejection");
        }
        in.attrition=false;
        Route win=Job.belt(in,50000,1000000000L).advance(Long.MAX_VALUE);
        require(win!=null && win.settled && win.moves!=null && win.loss==0 && win.potions==1
                && win.round==3,"supported duel should preserve the potion win");
    }

    public static void main(String[] args) {
        optionalBoundary();
        Input in=duel(0);
        Route raw=win(in,0,1);
        require(apply(in,raw,12)==raw,"spending on a lossless route");
        reject(in,raw,0,"zero potency even on a lossless route");

        in=duel(20);
        in.block=3; in.hand[0]=WAVE_CARD; in.enemyHp--;
        raw=win(in,12,1); // 20 minus 3 existing block and 5 from Iron Wave.
        Route protectedWin=insert(in,raw,12,0);
        in.potionExpectedHp=12;
        require(apply(in,raw,12)==raw,"keep block at exact threshold");
        in.potionExpectedHp=11;
        insert(in,raw,12,0);
        in.potionExpectedHp=0;
        reject(in,protectedWin,12,"second bottle");
        reject(in,raw,13,"partial absorption");
        reject(in,raw,-1,"negative potency");
        reject(in,null,12,"absent proposal");

        in=duel(16,20);
        in.hand[0]=WAVE_CARD; in.enemyHp--;
        // First hit looks sufficient but Iron Wave reduces it to 11. The
        // second hit absorbs the entire bottle, leaving 11+8 damage.
        insert(in,win(in,31,2),12,2);
        in=duel(6,6);
        reject(in,win(in,12,2),12,"spread over two hits");
        in=duel(24);
        in.energy=0; in.enemyHp=6;
        insert(in,win(in,24,1),24,0);

        in=duel(20);
        in.hp=20;
        Route dead=TurnPlanner.solve(in,10000,Long.MAX_VALUE);
        require(dead.settled && dead.moves==null,"expected no unassisted win");
        reject(in,dead,12,"unassisted death");
        // Striking wins next turn. Defending takes less damage, but we
        // have no forecast for its third turn, so the win is not settled.
        in=duel(12);
        in.hand=new int[]{HIT,GUARD};
        in.frames[1].attacks[0]=0;
        Route incomplete=TurnPlanner.solve(in,10000,Long.MAX_VALUE);
        require(!incomplete.settled && incomplete.moves!=null && incomplete.loss==12,
                "expected an unresolved competing line");
        reject(in,incomplete,12,"unsettled win");

        in=duel(20);
        raw=win(in,20,1);
        in.enemies=2; reject(in,raw,12,"multiple enemies"); in.enemies=1;
        in.attrition=false; reject(in,raw,12,"ordinary duel"); in.attrition=true;
        in.branching=true; reject(in,raw,12,"branching"); in.branching=false;
        in.curl=5; reject(in,raw,12,"Curl Up"); in.curl=0;
        in.forced=true; reject(in,raw,12,"forced"); in.forced=false;
        in.fire=20; reject(in,raw,12,"fire"); in.fire=0;
        in.strengthPotion=2; reject(in,raw,12,"strength"); in.strengthPotion=0;
        in.blockPotion=12; reject(in,raw,12,"block"); in.blockPotion=0;
        insert(in,raw,12,0);
        System.out.println("FullBlockTest OK "+checks+" cases");
    }
}
