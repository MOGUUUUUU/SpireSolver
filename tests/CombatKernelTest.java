package sts1solver.fast;

import java.util.Arrays;

import static sts1solver.fast.TurnPlanner.*;

/** Exercises the public branch API without a dungeon, player or native driver. */
public final class CombatKernelTest {
    private static Input duel(int hp,int energy,int[] hand,int... draw) {
        Input in=new Input();
        in.energy=energy; in.recharge=3; in.handSize=5;
        in.hp=10; in.enemies=1; in.enemyHp=hp;
        in.hand=hand; in.draw=draw; in.discard=new int[0];
        CombatRng seed=new CombatRng(827821L,727384727871L,182);
        in.cardRandom=seed.start();
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=seed.randomLong();
        for(int i=0;i<in.frames.length;i++) in.frames[i]=new Frame();
        return in;
    }
    private static State play(CombatKernel k,State state,int move) {
        State result=new State();
        if(!k.step(state,result,move)) throw new AssertionError("Invalid move "+move);
        return result;
    }
    private static State replay(Input in,Route route) {
        CombatKernel k=new CombatKernel(in);
        State s=k.root();
        int[] options=new int[CombatKernel.MAX_MOVES];
        for(int m:route.moves) {
            int n=k.moves(s,options);
            int i=0;
            while(i<n && options[i]!=m) i++;
            assert i<n;
            s=play(k,s,m);
        }
        assert s.enemy(0)==0 && s.loss()==route.loss && s.round()==route.round;
        assert s.potionsUsed()==route.potions;
        assert k.moves(s,options)==0 && !k.step(s,new State(),END);
        return s;
    }
    private static void recharge() {
        Input in=duel(24,2,new int[]{1,2},4,3,3,3,3);
        in.cards[1]=new Card(SURVIVOR,1,0,8,0,false,true);
        in.cards[2]=new Card(NEXT_ENERGY,1,8,0,0,true,false);
        in.cards[3]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[4]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.frames[0].armor[0]=8;
        in.frames[1].attacks[0]=9;
        // Discarding Flying Knee with Survivor and playing Flying Knee
        // produce the same piles and damage, but not the same energy.
        CombatKernel k=new CombatKernel(in);
        State root=k.root();
        State a=play(k,play(k,root,code(0,1,-1,1,2)),END);
        State b=play(k,play(k,root,code(1,2,0,-1,0)),END);
        assert a.energy()==3 && b.energy()==4 && a.x0==b.x0 && a.hand==b.hand;
        Route route=solve(in,10000,Long.MAX_VALUE);
        assert route.settled && route.loss==0 && route.round==1;
        replay(in,route);
    }
    private static void pendingEnergy() {
        // The card granting next-turn energy need no longer be in a pile.
        // A fixed one-energy horizon used to prune the only winning line.
        for(int source=0;source<2;source++) {
            Input in=duel(12,2,new int[]{1},2,2);
            in.hp=1; in.recharge=1; in.handSize=2;
            in.energized=source; in.energizedBlue=1-source;
            in.frames[0].attacks[0]=in.frames[1].attacks[0]=1;
            in.cards[1]=new Card(DEFEND,1,0,5,0,false,true);
            in.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
            Route r=solve(in,10000,Long.MAX_VALUE);
            assert r.settled && r.loss==0 && r.round==1 && r.moves.length==4;
            State end=replay(in,r);
            assert end.energy()==0 && end.energized()==0 && end.energizedBlue()==0;
        }
    }
    private static void slam(boolean later) {
        Input in=duel(12,1,new int[]{later?3:1},2,2,2,2,later?1:2);
        in.cards[1]=new Card(SLAM,1,0,0,0,true,false);
        in.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[3]=new Card(INERT,-2,0,0,0,false,false);
        in.blockPotion=12;
        in.frames[later?1:0].attacks[0]=14;
        if(later) in.recharge=1;
        Route route=Job.belt(in,10000,1000000000L).advance(Long.MAX_VALUE);
        assert route.settled && route.loss==0 && route.potions==1 && route.round==(later?1:0);
        replay(in,route);
        assert route.moves[route.round]==code(POTION,0,-1,-1,0);
    }
    private static void artifact() {
        Input in=duel(42,2,new int[]{1,2});
        in.artifact=1;
        in.cards[1]=new Card(CATALYST,1,0,0,3,true,true);
        in.cards[2]=new Card(POISON,1,6,0,3,true,false);
        CombatKernel k=new CombatKernel(in);
        State after=play(k,k.root(),code(0,1,0,-1,0));
        assert after.enemyArtifact(0)==1 && after.enemyPoison(0)==0;
        after=play(k,after,code(0,2,0,-1,0));
        assert after.enemyArtifact(0)==0 && after.enemyPoison(0)==0;
        in.enemyHp=2|Input.pack(24,1);
        in.enemies=2;
        k=new CombatKernel(in);
        after=play(k,k.root(),code(1,2,0,-1,0));
        assert after.enemy(0)==0 && after.enemyArtifact(0)==1;
        in.artifact=0;
        k=new CombatKernel(in);
        after=play(k,k.root(),code(1,2,0,-1,0));
        assert after.enemy(0)==0 && after.enemyPoison(0)==0 && after.enemy(1)==24;
    }
    private static void orbLayout() {
        Input in=duel(8,1,new int[0]);
        in.slots=2;
        for(int invalid:new int[]{LIGHTNING<<2,3,LIGHTNING|(FROST<<2)|(LIGHTNING<<4)}) {
            in.orbs=invalid;
            try {
                new CombatKernel(in).root();
                throw new AssertionError("Invalid orb prefix accepted");
            } catch(IllegalArgumentException expected) {
                assert expected.getMessage().contains("orb");
            }
        }
        in.orbs=FROST|(LIGHTNING<<2);
        CombatKernel k=new CombatKernel(in);
        assert play(k,k.root(),END).enemy(0)==5;
    }
    private static void delayedDefense() {
        Input in=duel(60,5,new int[]{1,2,3,4});
        in.enemies=3;
        in.enemyHp|=Input.pack(15,1)|Input.pack(15,2);
        in.artifact=1|Input.pack(2,1);
        in.cards[1]=new Card(SHOCKWAVE,2,0,0,3,false,true);
        in.cards[2]=new Card(INTIMIDATE,0,0,0,2,false,true);
        in.cards[3]=new Card(FOOTWORK,1,0,0,3,false,false);
        in.cards[4]=new Card(DEFEND,1,0,5,0,false,true);
        in.frames[0].attacks[0]=15;
        CombatKernel k=new CombatKernel(in);
        State s=play(k,k.root(),code(0,1,-1,-1,0));
        assert s.artifact==0 && s.enemyWeak(0)==0 && s.enemyVulnerable(0)==3;
        assert s.enemyWeak(1)==0 && s.enemyVulnerable(1)==0;
        assert s.enemyWeak(2)==3 && s.enemyVulnerable(2)==3;
        for(int i=2;i<=4;i++) s=play(k,s,code(0,i,-1,-1,0));
        assert s.block()==8 && s.discardCount()==1;
        s=play(k,s,END);
        assert s.loss()==3 && s.dexterity()==3 && s.enemyWeak(2)==4;
        assert s.handCount()==1 && s.hand(0)==4;
        in.dexterity=998;
        k=new CombatKernel(in);
        assert play(k,k.root(),code(2,3,-1,-1,0)).dexterity()==999;
    }

    private static void conditionalHits() {
        Input in=duel(40,4,new int[]{1,2,3,4});
        in.enemies=3; in.enemyHp|=Input.pack(9,1)|Input.pack(42,2);
        in.curl=7; in.poison=1;
        in.cards[1]=new Card(BANE,1,7,0,0,true,false);
        in.cards[2]=new Card(BOWLING_BASH,1,7,0,0,true,false);
        in.cards[3]=new Card(GLACIER,2,0,7,2,false,true);
        in.cards[4]=new Card(BARRAGE,1,4,0,0,true,false);
        CombatKernel k=new CombatKernel(in);
        State root=k.root(),s=play(k,root,code(0,1,0,-1,0));
        assert s.enemy(0)==26 && s.armor(0)==7; // Curl Up after both hits
        assert play(k,root,code(0,1,2,-1,0)).enemy(2)==35;
        s=play(k,root,code(1,2,1,-1,0));
        assert s.enemy(1)==0 && s.enemy(0)==40 && s.enemy(2)==42;
        assert play(k,root,code(3,4,0,-1,0)).enemy(0)==40;
        assert play(k,root,code(2,3,-1,-1,0)).orbs()==0;
        in.hand=new int[]{2,2,3,4};
        k=new CombatKernel(in);
        s=play(k,k.root(),code(0,2,1,-1,0));
        s=play(k,s,code(0,2,2,-1,0));
        assert s.enemy(2)==28; // Recount after the middle enemy died.
        in.slots=2; in.orbs=LIGHTNING|(LIGHTNING<<2);
        in.enemies=1; in.enemyHp=40;
        k=new CombatKernel(in);
        root=k.root();
        s=play(k,root,code(2,3,-1,-1,0));
        assert s.enemy(0)==24 && s.curl(0)==7 && s.orbs()==(FROST|(FROST<<2));
        assert s.block()==7 && s.cardRolls()==2;
        s=play(k,s,code(2,4,0,-1,0));
        assert s.enemy(0)==16 && s.armor(0)==7;
        assert root.cardRolls()==0;
    }

    private static void emptyDecisions() {
        Input in=duel(12,0,new int[0]);
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.discard=new int[]{1,1};
        in.frames[0].attacks[0]=3;
        Route r=solve(in,10000,Long.MAX_VALUE);
        assert r.settled && r.moves[0]==END && r.loss==3 && r.round==1;
        replay(in,r);
        in.cards[2]=new Card(EMPTY_MIND,1,0,0,2,false,true);
        in.hand=new int[]{2};
        in.energy=1; in.stance=CALM;
        r=solve(in,10000,Long.MAX_VALUE);
        assert r.settled && r.loss==0 && r.round==0;
        State s=replay(in,r);
        assert s.stance()==NEUTRAL && s.energy()==0 && s.shuffleCount()==1;
        assert s.discarded(0)==2;
    }

    private static void statLimits() {
        Input in=duel(90,4,new int[]{1,2,3});
        in.cards[1]=new Card(EXHAUST,2,0,40,0,false,true);
        in.cards[2]=new Card(INFLAME,1,0,0,3,false,false);
        in.cards[3]=new Card(DEFRAG,1,0,0,2,false,false);
        in.focus=in.strength=in.block=998;
        CombatKernel k=new CombatKernel(in);
        State end=k.root();
        for(int id:in.hand) end=play(k,end,code(0,id,-1,-1,0));
        assert end.block()==999 && end.strength()==999 && end.focus()==999;

        in=duel(60,4,new int[]{1,2});
        in.enemies=2;
        in.enemyHp|=Input.pack(40,1);
        in.poison=Input.pack(341,0)|Input.pack(12,1);
        in.cards[1]=new Card(CATALYST,1,0,0,3,true,true);
        in.cards[2]=new Card(POISON,1,0,0,7,true,true);
        k=new CombatKernel(in);
        State full=play(k,k.root(),code(0,1,0,-1,0));
        assert full.enemyPoison(0)==1023 && full.enemyPoison(1)==12;
        assert !k.step(full,new State(),code(0,2,0,-1,0));
        State sibling=play(k,full,code(0,2,1,-1,0));
        assert sibling.enemyPoison(0)==1023 && sibling.enemyPoison(1)==19;
        assert full.enemyPoison(1)==12;
    }
    private static void choices() {
        int[] ten=new int[10];
        Arrays.fill(ten,1);
        Input in=duel(80,3,ten);
        in.discard=new int[]{2,1,2,2,1};
        in.enemies=3;
        in.enemyHp|=Input.pack(80,1)|Input.pack(80,2);
        in.cards[1]=new Card(DAGGER,1,9,0,1,true,false);
        in.cards[2]=new Card(DEFEND,1,0,5,0,false,true);
        in.fire=20;
        CombatKernel k=new CombatKernel(in);
        State root=k.root(),scratch=new State();
        int[] out=new int[CombatKernel.MAX_MOVES];
        int n=k.moves(root,out);
        assert n==CombatKernel.MAX_MOVES;
        for(int i=0;i<n;i++) {
            for(int j=0;j<i;j++) assert out[i]!=out[j];
            assert k.step(root,scratch,out[i]);
            assert root.n==10 && root.discard==5 && root.shuffleCount()==0;
            if(token(out[i])==1) {
                assert scratch.n==9 && scratch.shuffleCount()==1 && scratch.draw==4;
                assert scratch.discarded(0)==face(out[i]) && scratch.discarded(1)==1;
            }
        }
        assert !k.step(root,root,END);
        assert !k.step(root,scratch,code(0,1,0,0,1));
        assert !k.step(root,scratch,code(0,1,0,5,2));
        assert !k.step(root,scratch,code(0,1,-1,5,1));
        assert !k.step(root,scratch,code(0,2,0,5,1));
        assert !k.step(root,scratch,END|(1<<20));
        assert !k.step(root,scratch,code(POTION,0,-1,-1,0));
        assert k.step(root,scratch,END) && scratch.shuffleCount()==1;
    }
    private static void siblings() {
        Input in=duel(3,3,new int[]{1,2,3},2,1);
        in.enemies=3;
        in.enemyHp|=Input.pack(3,1)|Input.pack(20,2);
        in.cards[1]=new Card(RANDOM_HITS,1,3,0,3,false,false);
        in.cards[2]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[3]=new Card(SCRY,0,3,2,2,true,false);
        in.discard=new int[]{2,2,1,1,2,2,2,2};
        CombatKernel k=new CombatKernel(in);
        State root=k.root();
        int first=code(0,1,-1,-1,0),topFirst=code(2,3,2,2,0),topLast=code(2,3,2,3,0);
        State a=play(k,root,first);
        State b=play(k,root,topFirst),c=play(k,root,topLast);
        assert b.discarded(8)==1 && c.discarded(8)==2;
        assert b.cardRolls()==0 && c.cardRolls()==0 && a.cardRolls()==3;
        State a1=play(k,a,END);
        assert a1.shuffleCount()==1 && a1.cardRolls()==3;
        State b1=play(k,b,END),c1=play(k,c,END);
        assert b1.hand!=c1.hand || b1.d0!=c1.d0;
        assert b1.cardRolls()==0 && c1.cardRolls()==0;
        assert !k.step(c,new State(),code(2,3,2,2,0));
        State a2=play(k,play(k,root,first),END);
        assert a1.hp==a2.hp && a1.hand==a2.hand && a1.d0==a2.d0;
        assert a1.cardRandom()==a2.cardRandom() && root.cardRolls()==0;
        assert root.energy()==3 && root.shuffleCount()==0 && root.drawCount()==2;
        assert root.discardCount()==8 && root.handCount()==3;
    }
    private static void missingRules() {
        Input in=duel(30,3,new int[]{1});
        in.cards[1]=new Card(BLADES,1,0,0,3,false,true);
        in.frames[0].status[0]=1;
        CombatKernel k=new CombatKernel(in);
        State s=k.root(),t=new State();
        assert !k.step(s,t,END);
        assert !k.step(s,t,code(0,1,-1,-1,0));
        assert s.handCount()==1 && s.discardCount()==0 && s.energy()==3;
        Input group=duel(30,3,new int[]{1});
        group.enemies=2; group.enemyHp|=Input.pack(30,1);
        group.slots=1; group.cardRandom=null;
        group.cards[1]=new Card(ZAP,1,0,0,0,false,true);
        k=new CombatKernel(group);
        assert !k.step(k.root(),t,code(0,1,-1,-1,0));
        try {
            solve(group,1000,Long.MAX_VALUE);
            throw new AssertionError("missing target stream");
        } catch(IllegalArgumentException expected) {
            assert expected.getMessage().contains("cardRandomRng");
        }
    }
    private static void lethalSpores() {
        Input in=duel(6,1,new int[]{1},2);
        in.enemies=3; in.hp=20; in.handSize=in.recharge=1;
        in.enemyHp|=Input.pack(8,1)|Input.pack(8,2);
        in.frames[0].spores=1;
        in.frames[0].attacks[0]=8;
        in.frames[0].attacks[1]=in.frames[0].attacks[2]=4;
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[2]=new Card(CLEAVE,1,8,0,0,false,false);
        Route r=solve(in,10000,Long.MAX_VALUE);
        // Killing the front enemy first adds Vulnerable before both attacks.
        assert r.loss==12 && r.round==1;
        replay(in,r);
    }
    public static void main(String[] args) {
        recharge();
        pendingEnergy();
        slam(false); slam(true);
        artifact();
        orbLayout();
        delayedDefense();
        conditionalHits();
        emptyDecisions();
        statLimits();
        choices();
        siblings();
        missingRules();
        lethalSpores();
        System.out.println("CombatKernelTest OK: recharges, potion timing, Artifact, 304 moves, scratch and RNG isolation");
    }
}
