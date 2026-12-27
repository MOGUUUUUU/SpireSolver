package sts1solver.fast;

import java.util.Arrays;
import java.util.Random;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Check search pruning against every physical move and every potion timing.
 * Both paths use CombatKernel for card rules. Native differential tests cover
 * those rules separately. There is no beam, deduplication or bound in the
 * reference traversal, including after a winning line has already been found.
 */
public final class KernelSearchTest {
    private static final int DUELS=256, GROUPS=32, INTERACTIONS=256;
    private static final long SEED=1918152L;
    private final Random random=new Random(SEED);
    private final State[] stack=new State[32];
    private final int[][] choices=new int[stack.length][CombatKernel.MAX_MOVES];
    private final int[] path=new int[stack.length];
    private int[] best;
    private int loss,potions,round,visits,wins;
    private String trial;

    private KernelSearchTest() {
        for(int i=0;i<stack.length;i++) stack[i]=new State();
    }

    private Input duel(int number) {
        Input in=new Input();
        in.enemies=1; in.enemyHp=4+random.nextInt(34); in.hp=20;
        in.energy=1+random.nextInt(3); in.recharge=1+random.nextInt(3);
        in.handSize=2+random.nextInt(2);
        in.hand=new int[2+random.nextInt(2)];
        in.draw=new int[in.handSize]; in.discard=new int[0];
        in.frames[0]=new Frame(); in.frames[1]=new Frame();
        in.frames[0].attacks[0]=random.nextInt(20);
        // Even with Weak, full block and a potion, any surviving enemy
        // ends the fight here. A missing forecast must never cut a branch.
        in.frames[1].attacks[0]=200;
        in.frames[0].armor[0]=random.nextInt(9);
        in.strength=random.nextInt(5)-1;
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[3]=new Card(SLAM,0,0,0,0,true,false);
        in.cards[4]=new Card(ENERGY,1,0,0,2,false,true);
        in.cards[5]=new Card(SCRY,0,3,2,2,true,false);
        in.cards[6]=new Card(THUNDERCLAP,1,4,0,1,false,false);
        in.cards[7]=new Card(UPPERCUT,2,13,0,2,true,false);
        in.cards[8]=new Card(NEXT_ENERGY,1,8,0,1,true,false);
        in.cards[9]=new Card(NEXT_ENERGY,1,0,7,1,false,true);
        in.cards[10]=new Card(RANDOM_HITS,1,3,0,3,false,false);
        in.cards[11]=new Card(DAGGER,1,9,0,0,true,false);
        in.cards[12]=new Card(SURVIVOR,1,0,8,0,false,true);
        in.cards[13]=new Card(EXIT_STANCE,1,9,0,0,true,false);
        in.cards[14]=new Card(MULTI_HIT,1,5,0,2,true,false);
        in.cards[15]=new Card(EXHAUST,2,0,30,0,false,true);
        in.cardRandom=new CombatRng(random.nextLong(),random.nextLong(),0).start();
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=random.nextLong();
        for(int i=0;i<in.hand.length;i++) in.hand[i]=1+random.nextInt(15);
        for(int i=0;i<in.draw.length;i++) in.draw[i]=1+random.nextInt(15);
        switch(number%4) {
            case 0: in.blockPotion=12; in.hand[0]=3; break;
            case 1: in.strengthPotion=2; break;
            case 2: in.fire=20; break;
        }
        in.stance=random.nextInt(3);
        in.artifact=random.nextInt(2);
        return in;
    }

    // Keep the number of physical targets and hand permutations small
    // enough to require an exact result from the group search as well.
    private Input group(int number) {
        Input in=duel(number);
        in.blockPotion=in.strengthPotion=in.fire=0;
        in.enemies=2; in.branching=true; in.artifact=0;
        in.enemyHp=Input.pack(3+random.nextInt(7),0) | Input.pack(3+random.nextInt(7),1);
        in.energy=2; in.hand=new int[]{10,number%2==0?14:6};
        in.curl=Input.pack(5,1);
        in.frames[0].spores=1;
        in.frames[0].armor[0]=0;
        in.frames[0].attacks[0]=in.frames[0].attacks[1]=200;
        return in;
    }

    private Input interactions(int number) {
        Input in=duel(number);
        in.cards[5]=new Card(SHOCKWAVE,2,0,0,3,false,true);
        in.cards[6]=new Card(INTIMIDATE,0,0,0,1,false,true);
        in.cards[7]=new Card(FOOTWORK,1,0,0,2,false,false);
        in.cards[8]=new Card(BANE,1,7,0,0,true,false);
        in.cards[9]=new Card(GLACIER,2,0,7,2,false,true);
        in.cards[10]=new Card(BARRAGE,1,4,0,0,true,false);
        in.cards[11]=new Card(BOWLING_BASH,1,7,0,0,true,false);
        in.cards[12]=new Card(EMPTY_MIND,1,0,0,2,false,true);
        in.cards[13]=new Card(POISON,1,6,0,3,true,false);
        in.poison=random.nextInt(4);
        in.slots=random.nextInt(4);
        for(int i=0;i<in.slots;i++) in.orbs|=(random.nextBoolean()?FROST:LIGHTNING)<<(2*i);
        if(number%5==0) {
            in.discard=in.hand;
            in.hand=new int[0];
            in.energy=0;
        }
        return in;
    }

    private void enumerate(CombatKernel kernel,int depth) {
        visits++;
        State s=stack[depth];
        if(s.hp==0) {
            if(best==null || s.loss<loss || s.loss==loss && (s.used<potions ||
                    s.used==potions && s.round<round)) {
                best=Arrays.copyOf(path,depth);
                loss=s.loss; potions=s.used; round=s.round;
            }
            return;
        }
        int[] moves=choices[depth];
        int n=kernel.moves(s,moves);
        if((n==0)!=(s.loss>=kernel.in.hp))
            throw new AssertionError(trial+" missing or unexpected terminal decision");
        for(int i=0;i<n;i++) {
            path[depth]=moves[i];
            if(depth+1==stack.length || !kernel.step(s,stack[depth+1],moves[i]))
                throw new AssertionError(trial+" incomplete enumeration "+Arrays.toString(Arrays.copyOf(path,depth+1)));
            enumerate(kernel,depth+1);
        }
    }

    private void check(Input in,int number) {
        trial="case "+number+" hand="+Arrays.toString(in.hand)+" draw="+Arrays.toString(in.draw);
        CombatKernel kernel=new CombatKernel(in);
        best=null;
        stack[0]=kernel.root();
        enumerate(kernel,0);
        Route r=in.utilityPotion()?Job.belt(in,30000,Long.MAX_VALUE).advance(Long.MAX_VALUE):
                solve(in,30000,Long.MAX_VALUE);
        if(!r.settled || (r.moves==null)!=(best==null) ||
                best!=null && (r.loss!=loss || r.potions!=potions || r.round!=round))
            throw new AssertionError(trial+" settled="+r.settled+" loss/potions/round expected="+
                    (best==null?"no win":loss+"/"+potions+"/"+round+" "+Arrays.toString(best))+
                    " got="+(r.moves==null?"no win":r.loss+"/"+r.potions+"/"+r.round+" "+Arrays.toString(r.moves)));
        if(best==null) return;
        wins++;
        // Ties need not use the same moves. Replay the chosen line from
        // a fresh instance so the enumerator's pile caches cannot help it.
        kernel=new CombatKernel(in);
        State s=kernel.root();
        for(int move:r.moves) {
            State next=new State();
            if(!kernel.step(s,next,move)) throw new AssertionError(trial+" illegal route move "+move);
            s=next;
        }
        if(s.hp!=0 || s.loss!=loss || s.used!=potions || s.round!=round)
            throw new AssertionError(trial+" replay changed the outcome");
    }

    private static void slimed(int seeingRed) {
        // With one energy the reverse order cannot be played. Seed 3 puts
        // a non-attack in the next hand unless BOTH cards are exhausted.
        Input in=new Input();
        in.enemies=1; in.enemyHp=12; in.hp=8; in.energy=1; in.recharge=3; in.handSize=2;
        in.cards[1]=new Card(SLIMED,1,0,0,0,false,false);
        in.cards[2]=new Card(ENERGY,1,0,0,2,false,true);
        in.cards[3]=new Card(STRIKE,1,6,0,0,true,false);
        in.hand=seeingRed==0?new int[]{2,1}:new int[]{1,2};
        in.draw=new int[0]; in.discard=new int[]{3,3}; in.seeds[0]=3;
        in.frames[0]=new Frame();
        PhasePlanner.Wave now=new PhasePlanner.Wave(),next=new PhasePlanner.Wave();
        now.n=next.n=1;
        now.kind[0]=next.kind[0]=PhasePlanner.SMALL_SPIKE;
        now.move[0]=4; now.frail[0]=1;
        next.move[0]=1; next.hit[0]=10;
        PhasePlanner planner=new PhasePlanner(in,(wave,changes)->next,now,12,Long.MAX_VALUE,100,1,false);
        PhasePlanner.Proposal p=planner.plan(50);
        if(!p.win || p.truncated || p.loss!=0 || p.round!=1 || p.moves.length!=5 ||
                p.moves[0]!=code(seeingRed,2,-1,-1,0) || p.moves[1]!=code(0,1,-1,-1,0) ||
                p.moves[2]!=END || token(p.moves[3])!=3 || token(p.moves[4])!=3)
            throw new AssertionError("Seeing Red at "+seeingRed+" path="+Arrays.toString(p.moves));
    }

    public static void main(String[] args) {
        KernelSearchTest test=new KernelSearchTest();
        for(int i=0;i<DUELS;i++) test.check(test.duel(i),i);
        for(int i=0;i<GROUPS;i++) test.check(test.group(i),DUELS+i);
        for(int i=0;i<INTERACTIONS;i++) test.check(test.interactions(i),DUELS+GROUPS+i);
        slimed(0); slimed(1);
        System.out.println("KernelSearchTest OK: "+DUELS+" duels, "+GROUPS+" groups, "+
                INTERACTIONS+" interactions, "+
                test.wins+" wins, "+test.visits+" states and both Slimed orders");
    }
}
