package sts1solver.fast;

import static sts1solver.fast.EnemyTurns.Actor;
import static sts1solver.fast.EnemyTurns.Kind;
import static sts1solver.fast.TurnPlanner.*;

/** Independent fixed traces plus simultaneous queries into the same fight. */
public final class EnemyTurnsTest {
    private static void same(CombatRng a,CombatRng b) {
        assert a.counter()==b.counter() && a.first()==b.first() && a.second()==b.second();
    }

    private static Frame root(int move,int attack) {
        Frame f=new Frame();
        f.moves[0]=move; f.attacks[0]=attack;
        return f;
    }

    // Recorded by passing with a large HP pool in local desktop-1.0.
    // These seeds are Synthetic.Spec.seed, before its per-stream offsets.
    private static void nativeTraces() {
        // Jaw Worm, A20, seed 74071. First intent already consumed one call.
        CombatRng rng=new CombatRng(7519035219165644219L,3525328611594572128L,1);
        EnemyTurns worm=EnemyTurns.create(root(1,12),20,rng,new Actor(Kind.JAW_WORM,0,12,7,0,0,0));
        int[] attacks={12,7,0,12,0,22,17,0,22,22,0,27,0,37};
        int[] armor={0,0,5,9,5,9,0,5,9,5,5,9,5,9};
        // A deep request for the RNG must not advance the source, expose
        // mutable cursors or make a shallower lookup roll the fight again.
        CombatRng last=worm.aiAfter(13);
        same(last,new CombatRng(-1038407808123268272L,-241257336400433917L,15));
        last.randomLong();
        assert rng.counter()==1 && worm.aiAfter(13).counter()==15;
        for(int r=13;r>=0;r--) {
            Frame f=worm.apply(r);
            assert f.moves[0]=="13232132332321".charAt(r)-'0';
            assert f.armor[0]==armor[r] && f.attacks[0]==attacks[r];
            assert worm.aiAfter(r).counter()==r+(r<6?1:2);
        }
        assert worm.apply(-1)==null && worm.aiAfter(MAX_TURNS)==null;

        // Medium Acid Slime, A0, seed 71091. Two extra tie-breaks and
        // several applications of Weak interleave with Slimed inserts.
        CombatRng ai=new CombatRng(-6636365205566685505L,3587731539642409895L,1);
        EnemyTurns acid=EnemyTurns.create(root(1,7),0,ai,new Actor(Kind.ACID_M,0,7,10,0,0,0));
        for(int r=0;r<14;r++) {
            Frame f=acid.apply(r);
            assert f.moves[0]=="12421211421241".charAt(r)-'0';
            assert f.status[0]==(f.moves[0]==1?1:0);
            assert f.weak==(r==3 || r==9 || r==13?1:0);
        }
        same(acid.aiAfter(13),new CombatRng(5977266375452716192L,2639459955317770064L,16));
    }

    private static void groups() {
        CombatRng rng=new CombatRng(7,9,20);
        Frame start=root(3,0);
        start.moves[1]=1; start.attacks[1]=8;
        Actor calling=new Actor(Kind.CULTIST,0,6,0,0,0,0);
        Actor chanting=new Actor(Kind.CULTIST,1,6,0,2,4,0);
        EnemyTurns cultists=EnemyTurns.create(start,20,rng,calling,chanting);
        assert cultists.apply(1).attacks[0]==6 && cultists.apply(1).attacks[1]==12;
        assert cultists.apply(2).attacks[0]==11 && cultists.apply(2).attacks[1]==16;
        assert cultists.aiAfter(2).counter()==24;
        Actor sentry=new Actor(Kind.SENTRY,0,10,0,0,0,0);
        assert EnemyTurns.create(root(3,0),20,rng,calling,sentry)==null;
        assert EnemyTurns.create(root(4,9),20,rng,sentry)==null;
        Frame first=root(3,0);
        first.moves[1]=4; first.attacks[1]=10; first.moves[2]=3;
        EnemyTurns sentries=EnemyTurns.create(first,18,rng,sentry,sentry,sentry);
        assert first.status[0]==3 && first.status[1]==0 && first.status[2]==3;
        assert sentries.apply(1).status[1]==3 && sentries.apply(2).attacks[1]==10;
        assert sentries.aiAfter(2).counter()==26;
        assert EnemyTurns.create(root(5,0),20,rng,new Actor(Kind.LAGAVULIN,0,20,0,0,0,0))==null;
    }

    private static void sleeping() {
        CombatRng ai=new CombatRng(13,17,2);
        Frame first=root(5,0);
        first.sleeping=true; first.armor[0]=8;
        EnemyBranches b=EnemyBranches.sleeping(first,20,ai,20,0);
        Frame immediate=first.after(b,1,1,true);
        Frame idle1=first.after(b,1,1,false);
        Frame idle2=idle1.after(b,2,1,false);
        Frame natural=idle2.after(b,3,1,false);
        Frame struck=idle2.after(b,3,1,true);
        assert first.wakeMove==4 && idle2.wakeMove==4 && idle2.armor[0]==8;
        assert immediate.attacks[0]==20 && !immediate.sleeping && immediate.armor[0]==0;
        assert natural.attacks[0]==20 && struck.attacks[0]==20 && natural!=struck;
        assert b.aiAfter(immediate).counter()==3;
        assert b.aiAfter(natural).counter()==4 && b.aiAfter(struck).counter()==5;
        Frame two=immediate.after(b,2,1,false);
        Frame siphon=two.after(b,3,1,false);
        Frame after=siphon.after(b,4,1,false);
        assert two.moves[0]==3 && siphon.moves[0]==1 && after.moves[0]==3;
        assert after.strength==-2 && after.dexterity==-2;
        assert first.after(b,1,1,true)==immediate && first.sleeping;
        assert b.after(immediate,2,1,true)==null;
        same(ai,b.aiAfter(first));
    }

    private static void lice() {
        CombatRng ai=new CombatRng(3,11,7);
        Frame first=root(4,0);
        first.moves[1]=4; first.moves[2]=3; first.attacks[2]=8;
        EnemyBranches b=EnemyBranches.group(first,20,ai,
                new Actor(Kind.RED_LOUSE,0,6,0,0,0,0),new Actor(Kind.GREEN_LOUSE,0,7,0,0,0,0),
                new Actor(Kind.RED_LOUSE,3,8,0,0,0,0));
        Frame onlyLast=first.after(b,1,4,false);
        Frame all=first.after(b,1,7,false);
        assert onlyLast.weak==0 && onlyLast.moves[2]==4;
        assert all.weak==2 && all.attacks[0]==10 && all.attacks[1]==7 && all.moves[2]==4;
        Frame survivor=onlyLast.after(b,2,4,false);
        assert survivor.attacks[2]==12 && survivor.moves[0]==0;
        assert b.after(onlyLast,2,7,false)==null;
        assert b.aiAfter(new Frame())==null;
        ai.random(99);
        same(ai,b.aiAfter(onlyLast));
        ai.random(99); ai.random(99);
        same(ai,b.aiAfter(all));
        assert first.after(b,1,4,false)==onlyLast && b.aiAfter(first).counter()==7;
    }

    private static void mixed() {
        CombatRng ai=new CombatRng(3,11,7);
        Frame first=root(2,0);
        first.moves[1]=first.moves[2]=1;
        first.attacks[1]=5; first.attacks[2]=10;
        EnemyBranches group=EnemyBranches.group(first,20,ai,
                new Actor(Kind.ACID_S,0,4,0,0,0,0),new Actor(Kind.SPIKE_S,0,5,0,0,0,0),
                new Actor(Kind.THIEF,0,10,0,0,0,0));
        // The middle actor is the only one who requests a random intent.
        Frame pair=first.after(group,1,5,false);
        assert pair.weak==1 && pair.attacks[0]==4 && pair.attacks[2]==10;
        same(ai,group.aiAfter(pair));
        assert group.aiAfter(first.after(group,1,7,false)).counter()==8;
        assert first.after(group,1,6,false).weak==0;

        Input in=new Input();
        in.hp=20; in.enemies=2; in.enemyHp=Input.pack(6,0)|Input.pack(20,1);
        in.handSize=in.energy=in.recharge=1;
        in.hand=new int[]{1}; in.draw=in.discard=new int[0];
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.branching=true;
        Frame start=in.frames[0]=root(1,6);
        start.moves[1]=2; start.attacks[1]=5;
        in.branch=EnemyBranches.group(start,20,ai,new Actor(Kind.FUNGI,0,6,0,0,0,0),
                new Actor(Kind.FAT,0,5,0,0,0,0));
        CombatKernel kernel=new CombatKernel(in);
        State source=kernel.root(),kill=new State(),second=new State(),third=new State();
        assert kernel.step(source,kill,code(0,1,0,-1,0));
        assert source.playerVulnerable()==0 && kill.playerVulnerable()==2;
        assert kernel.step(kill,second,END);
        assert second.loss()==7 && second.playerVulnerable()==1;
        assert second.forecast().weak==1 && second.forecast().frail==1;
        assert kernel.step(second,third,END);
        assert third.loss()==14 && third.playerVulnerable()==0;
        State pass=new State();
        assert kernel.step(source,pass,END);
        assert pass.loss()==11 && pass.playerVulnerable()==0;
        assert source.forecast().spores==1 && second.forecast().spores==0;
    }

    // Recorded from single-monster rooms, including import partway through
    // Wizard's charge and Romeo's consecutive high-ascension attacks.
    private static void directMoves() {
        CombatRng ai=new CombatRng(1003,4119,7);
        for(int asc:new int[]{0,2,6,7,16,17,20}) {
            boolean hard=asc>=17;
            int blast=asc>=2?30:25;
            EnemyTurns wizard=EnemyTurns.create(root(2,0),asc,ai,new Actor(Kind.WIZARD,0,blast,0,0,0,1));
            EnemyTurns shield=EnemyTurns.create(root(1,0),asc,ai,new Actor(Kind.SHIELD,0,asc>=2?8:6,0,0,0,0));
            EnemyTurns bear=EnemyTurns.create(root(2,0),asc,ai,new Actor(Kind.BEAR,0,20,10,0,0,0));
            EnemyTurns romeo=EnemyTurns.create(root(2,0),asc,ai,new Actor(Kind.ROMEO,0,17,12,0,0,0));
            EnemyTurns torch=EnemyTurns.create(root(1,7),asc,ai,new Actor(Kind.TORCH,0,7,0,0,0,0));
            for(int i=1;i<MAX_TURNS;i++) {
                assert wizard.apply(i).attacks[0]==(i==2 || i>2 && (hard || i%4==2)?blast:0);
                assert shield.apply(i).armor[0]==(i==1?(hard?11:asc>=7?8:7):0);
                assert shield.apply(i).attacks[0]==(asc>=2?8:6);
                assert bear.apply(i).dexterity==(hard?-4:-2);
                assert bear.apply(i).armor[0]==(i%2==0?9:0);
                assert bear.apply(i).attacks[0]==(i%2==0?20:10);
                int cycle=hard?3:2;
                assert romeo.apply(i).attacks[0]==(i%cycle==1?12:17);
                assert romeo.apply(i).weak==(i==1?0:cycle-(i-2)%cycle);
                assert torch.apply(i).attacks[0]==7;
            }
            for(EnemyTurns turns:new EnemyTurns[]{wizard,shield,bear,romeo,torch})
                same(ai,turns.aiAfter(MAX_TURNS-1));
        }
        Actor charged=new Actor(Kind.WIZARD,2,30,0,0,0,2);
        assert EnemyTurns.create(root(2,0),20,ai,charged).apply(1).attacks[0]==30;
        assert EnemyTurns.create(root(1,30),20,ai,charged)==null;
        Actor repeated=new Actor(Kind.ROMEO,1,17,12,0,0,0);
        assert EnemyTurns.create(root(1,17),17,ai,repeated).apply(1).moves[0]==3;
        assert EnemyTurns.create(root(1,17),17,ai,repeated,repeated)==null;
    }

    private static void forecastIsolation() {
        Frame first=root(1,6);
        first.moves[1]=2;
        first.attacks[1]=5;
        Actor fungus=new Actor(Kind.FUNGI,0,6,0,0,0,0);
        Actor fat=new Actor(Kind.FAT,0,5,0,0,0,0);
        CombatRng seedA=new CombatRng(3,11,7),seedB=new CombatRng(17,29,41);
        EnemyBranches a=EnemyBranches.group(first,20,seedA,fungus,fat);
        assert first.after(null,1,2,false)==null;
        Frame early=first.after(a,1,2,false);
        Frame late=first.after(a,1,2,false,true);
        assert early.vulnerable==1 && late.vulnerable==2;
        assert first.after(null,1,2,false,true)==late;
        assert first.after(a,1,2,false)==early;

        // The visible moves and survivor mask agree, but the AI cursor
        // belongs to another fight. Invalidate the sibling timing as well.
        EnemyBranches b=EnemyBranches.group(first,20,seedB,fungus,fat);
        Frame other=first.after(b,1,2,false);
        assert other!=early && b.aiAfter(early)==null && a.aiAfter(other)==null;
        assert first.after(null,1,2,false)==other;
        assert first.after(null,1,2,false,true)==null;
        Frame child=other.after(b,2,2,false);
        assert other.after(null,2,2,false)==child;
        seedB.random(99);
        same(seedB,b.aiAfter(other));
        seedA.random(99);
        same(seedA,a.aiAfter(first.after(a,1,2,false)));
    }

    public static void main(String[] args) {
        nativeTraces(); directMoves(); groups(); sleeping(); lice(); mixed(); forecastIsolation();
        System.out.println("EnemyTurnsTest OK");
    }
}
