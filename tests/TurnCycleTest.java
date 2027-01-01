package sts1solver.fast.vanilla;

/** The large lethal intent makes an early end of turn fail. Every proposed
 * continuation must replay as individual legal decisions on the original root. */
public final class TurnCycleTest {
    private static State fight(String... cards) {
        State s=new State();
        s.player.hp=s.player.maxHp=60;
        Unit m=new Unit(600);
        m.species=m.id="Cultist";
        m.enemy=new int[]{EnemyCatalog.CULTIST,1000};
        m.nextMove=1;
        m.moves.add(1);
        m.attack=1000;
        m.intent="ATTACK";
        s.enemies=new Unit[]{m};
        for(String id:cards) s.hand.add(s.create(id,false));
        return s;
    }
    private static State flash() { return fight("Flash of Steel","Flash of Steel"); }

    private static BattlePlanner solve(State root,int budget,boolean sliced) {
        State original=root.copy();
        BattlePlanner planner=new BattlePlanner(root).searchToLimit();
        if(sliced) {
            while(!planner.finished() && planner.generated()<budget) {
                int stop=planner.generated()+1;
                planner.advanceTo(stop);
                assert planner.generated()==stop;
                if(!planner.finished()) planner.resume();
            }
        } else planner.advanceTo(budget);
        assert root.same(original) && planner.initial().same(original);
        assert planner.generated()<=budget && planner.invalid()==0:planner.failure();
        return planner;
    }
    private static BattlePlanner win(State root,int budget) {
        BattlePlanner planner=solve(root,budget,false);
        BattlePlanner.Result r=planner.best();
        assert r!=null:planner.depthCounters();
        Combat replay=new Combat(root.copy());
        for(Move move:r.moves) {
            assert move.kind==Move.PLAY;
            replay.step(move,true);
        }
        assert replay.s.won() && replay.s.turn==root.turn && r.turn==root.turn;
        assert replay.s.player.hp==root.player.hp && r.hp==root.player.hp && r.used==0;
        return planner;
    }
    private static void interruption() {
        State s=flash();
        BattlePlanner whole=win(s,256);
        assert whole.best().moves.size()==200;
        int work=whole.generated();
        assert work>=200 && solve(s,work-1,false).best()==null;
        BattlePlanner sliced=solve(s,work,true);
        assert whole.steps()==sliced.steps() && whole.expanded()==sliced.expanded();
        assert whole.best().moves.toString().equals(sliced.best().moves.toString());
    }
    private static void engines() {
        State stance=fight("Adaptation","InnerPeace","Eruption","Strike_P","Defend_P","Vigilance",
                "Halt","EmptyFist","MentalFortress","JustLucky");
        stance.upgrade(stance.hand.a[2]);
        win(stance,4096);
        State kick=fight("Dropkick","Dropkick");
        kick.enemy(0).set("Vulnerable",1);
        win(kick,256);
        State hook=fight("Heel Hook","Heel Hook");
        hook.enemy(0).set("Weakened",1);
        win(hook,256);
        State zero=fight("All For One","All For One");
        for(int i=1;i<=2;i++) {
            Face card=zero.edit(i);
            card.cost=card.turnCost=0;
        }
        win(zero,256);
        State sundial=fight("Pommel Strike","Pommel Strike");
        sundial.upgrade(1);
        sundial.upgrade(2);
        sundial.counter("Sundial",0);
        win(sundial,256);
        win(fight("Panache","Finesse","Finesse"),4096);
        State pair=flash();
        pair.enemies=new Unit[]{pair.enemy(0),pair.enemy(0).copy()};
        win(pair,1024);
    }
    private static void circulation() {
        for(int counter=0;counter<3;counter++) {
            State s=fight("Pommel Strike","Shrug It Off","Wound","Wound","Wound",
                    "Wound","Wound","Wound","Wound","Wound");
            s.upgrade(1);
            s.counter("Sundial",counter);
            win(s,512);
            // A full hand with one more card in circulation leaves room
            // for just one draw. The extra shuffle refund disappears.
            s.discard.add(s.create("Wound",false));
            assert solve(s,1024,false).best()==null;
        }
        State slow=fight("Pommel Strike","Shrug It Off");
        slow.counter("Sundial",0);
        assert solve(slow,1024,false).best()==null;
        State block=fight("Finesse","Finesse","Body Slam");
        BattlePlanner whole=win(block,1024);
        assert whole.best().moves.size()>300;
        BattlePlanner split=solve(block,whole.generated(),true);
        assert split.best().moves.toString().equals(whole.best().moves.toString());
        assert whole.steps()==split.steps() && whole.expanded()==split.expanded();
        // Both draw skills cost energy. A full rotation can lose energy
        // until the counter returns to the same phase, then net a gain.
        State energy=fight("Backflip","Backflip","Skewer");
        energy.counter("Sundial",0);
        win(energy,1024);
        // No attack and neither source of draws is a known pair.
        State other=fight("Impatience","Impatience","Purity","Master of Strategy",
                "Wound","Wound","Wound","Wound","Wound","Wound");
        other.upgrade(3);
        other.upgrade(4);
        other.counter("Letter Opener",0);
        for(int i=0;i<4;i++) other.draw.add(other.create("Wound",false));
        assert CycleSetup.setupTurns(other)>0;
        win(other,4096);
    }
    // Nothing in the initial hand supports a loop. The regular guide
    // must detect the new opportunity after it commits the turn boundary.
    private static void afterDraw() {
        State s=fight("Wound");
        s.enemy(0).enemy[1]=s.enemy(0).attack=0;
        s.counter("Letter Opener",0);
        s.draw.add(s.create("Impatience",false));
        s.draw.add(s.create("Impatience",false));
        assert CycleSetup.setupTurns(s)==0;
        BattlePlanner whole=solve(s,1024,false);
        BattlePlanner.Result r=whole.best();
        assert whole.loopWins()>0 && r!=null && r.turn==2:whole.depthCounters();
        assert whole.loopSetupSteps()>=1 && whole.loopSetupSteps()<r.moves.size();
        assert r.moves.get(0).kind==Move.END;
        Combat replay=new Combat(s.copy());
        for(Move m:r.moves) replay.step(m,true);
        assert replay.s.won() && replay.s.turn==r.turn;
        BattlePlanner split=solve(s,whole.generated(),true);
        assert split.loopWins()==whole.loopWins() && split.steps()==whole.steps();
        assert split.loopSetupSteps()==whole.loopSetupSteps();
        assert split.best().moves.toString().equals(r.moves.toString());
    }
    private static void interruptedByRules() {
        State warp=flash(),cap=flash(),beat=flash(),choker=flash(),noDraw=flash();
        warp.enemy(0).set("Time Warp",0);
        cap.enemy(0).set("Invincible",90);
        beat.enemy(0).set("BeatOfDeath",2);
        choker.counter("Velvet Choker",0);
        noDraw.player.set("No Draw",-1);
        for(State s:new State[]{warp,cap,beat,choker,noDraw,fight("Finesse","Finesse"),
                fight("Dropkick","Dropkick"),fight("Heel Hook","Heel Hook")})
            assert solve(s,2048,false).best()==null;
    }
    private static void forcedDrink() {
        State s=flash();
        s.belt(1);
        s.potions[0]="Strength Potion";
        s.potency[0]=2;
        s.policy[0]=s.required=1;
        BattlePlanner.Result r=solve(s,1024,false).best();
        assert r!=null && r.used==1;
        Combat replay=new Combat(s.copy());
        for(Move move:r.moves) replay.step(move,true);
        assert replay.s.won() && replay.s.used==1;
    }
    private static long warpScore(State s,int count) {
        s.enemy(0).set("Time Warp",count);
        return HandScore.rank(new Combat(s),false,true,false,60,0,0,20,0,20);
    }
    private static void remainingPlays() {
        State s=fight("Defend_R","Defend_R");
        long one=warpScore(s,11),two=warpScore(s,10);
        assert two>one;
        s.hand.take(1);
        assert warpScore(s,11)==one && warpScore(s,10)==one;
    }
    private static void compression() {
        // The first twelve Purity permutations cannot keep both attacks
        // when selecting five cards. Both are at the front of the hand.
        State s=fight("Flash of Steel","Flash of Steel","Purity","Master of Strategy",
                "Wound","Wound","Wound","Wound","Wound","Wound");
        s.upgrade(3);
        s.upgrade(4);
        for(int i=0;i<5;i++) s.draw.add(s.create("Wound",false));
        int pick=new CycleSetup(s).purgeRank(s,Move.play(2,-1),new LoopDistance(s));
        assert pick>=12;
        Combat purge=new Combat(s.copy());
        purge.step(Move.play(2,-1,pick),true);
        assert purge.s.exhaust.n==6 && purge.s.hand.contains(1) && purge.s.hand.contains(2)
                && purge.s.hand.contains(4);
        BattlePlanner whole=win(s,2048);
        BattlePlanner split=solve(s,whole.generated(),true);
        assert whole.best().moves.toString().equals(split.best().moves.toString());
        assert whole.steps()==split.steps() && whole.expanded()==split.expanded();
        boolean extraPick=false;
        for(Move move:whole.best().moves)
            if(move.ranks.length==1 && move.ranks[0]>=12) extraPick=true;
        assert extraPick;
        State shortFight=s.copy();
        shortFight.enemy(0).hp=shortFight.enemy(0).maxHp=120;
        win(shortFight,1024);
        State spent=fight("Finesse","Flash of Steel","Shrug It Off");
        spent.draw.add(spent.create("Wound",false));
        spent.player.set("Corruption",-1);
        spent.edit(3).turnCost=0;
        assert CycleSetup.setupTurns(spent)==0;
    }
    private static void reserveDraw() {
        State s=fight("Body Slam","Finesse","Finesse","Purity","Master of Strategy","Master of Strategy","Defend_R");
        s.enemy(0).enemy[1]=s.enemy(0).attack=0;
        for(int i=4;i<=6;i++) s.upgrade(i);
        for(int i=0;i<8;i++) s.draw.add(s.create("Wound",false));
        CycleSetup setup=new CycleSetup(s);
        // Measure each physical copy independently. Only one can draw
        // four before the hand fills up on a single path.
        for(int slot=4;slot<=5;slot++) {
            Combat branch=new Combat(s.copy());
            Move play=Move.play(slot,-1);
            branch.step(play,true);
            setup.observe(s,play,branch.s);
        }
        Combat saved=new Combat(s.copy());
        saved.step(Move.play(4,-1),true);
        Combat spent=new Combat(saved.s.copy());
        spent.step(Move.play(4,-1),true);
        saved.step(Move.END_TURN,true);
        spent.step(Move.END_TURN,true);
        setup.rank(spent.s,true,60,0,600);
        assert !setup.retryWithReserve();
        setup.rank(saved.s,true,60,0,600);
        assert setup.retryWithReserve() && !setup.retryWithReserve();
        assert setup.rank(saved.s,true,60,0,600)>setup.rank(spent.s,true,60,0,600);
        // A scaling attack is still worth keeping after gaining block.
        Combat block=new Combat(s.copy());
        block.step(Move.play(1,-1),true);
        assert block.s.player.block>0;
        int pick=setup.purgeRank(block.s,Move.play(2,-1),new LoopDistance(s));
        block.step(Move.play(2,-1,pick),true);
        assert block.s.hand.contains(1) && block.s.hand.contains(3) && block.s.hand.contains(5)
                && block.s.hand.contains(6) && block.s.exhaust.contains(7);
    }
    private static void distance() {
        // Both sources start paid. Learn the draw from actual plays,
        // and observe two discounts without supplying any card roles.
        State s=fight("Expertise","Expertise","Madness","Madness");
        s.upgrade(3);
        s.upgrade(4);
        s.draw.add(s.create("Wound",false));
        LoopDistance model=new LoopDistance(s);
        assert model.estimate(s)==LoopDistance.UNKNOWN;
        for(int slot=0;slot<2;slot++) {
            Combat draw=new Combat(s.copy());
            Move play=Move.play(slot,-1);
            draw.step(play,true);
            model.observe(s,play,draw.s);
        }
        assert model.observedDraw(1) && model.observedDraw(2) && !model.observedDraw(3);
        Combat c=new Combat(s.copy());
        Move discount=Move.play(2,-1);
        c.step(discount,true);
        model.observe(s,discount,c.s);
        State first=c.s.copy();
        c.step(discount,true);
        model.observe(first,discount,c.s);
        int paid=model.estimate(s),one=model.estimate(first),both=model.estimate(c.s);
        assert paid>one && one>both && both>0:paid+" "+one+" "+both;
        assert model.priority(c.s)>model.priority(first);
        assert s.card(1).turnCost==1 && s.card(2).turnCost==1;
        State cluttered=c.s.copy();
        for(int i=0;i<7;i++) cluttered.discard.add(cluttered.create("Wound",false));
        assert model.estimate(cluttered)>both;
        // An identically named generated copy on another branch is
        // not the physical card learned at the root.
        assert !model.observedDraw(cluttered.create("Expertise",false));
        State spent=c.s.copy();
        spent.exhaust.add(spent.hand.pop());
        assert model.estimate(spent)==LoopDistance.UNKNOWN;
        // A plausible distance is never evidence of a sustainable loop.
        InfiniteSearch finite=new InfiniteSearch(s);
        finite.advance(1);
        assert finite.result()==null && !finite.impossible();
        BattlePlanner planner=solve(s,1,false);
        assert planner.loopSetupSteps()==LoopDistance.UNKNOWN;
    }
    private static void failedSetup() {
        State s=fight("Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Dropkick","Dropkick");
        s.enemies=new Unit[]{s.enemy(0),s.enemy(0).copy()};
        s.discard.add(s.create("Defend_R",false));
        assert CycleSetup.setupTurns(s)>0;
        BattlePlanner planner=new BattlePlanner(s);
        planner.advanceTo(1000000);
        assert planner.finished() && planner.best()==null && planner.invalid()==0;
        assert planner.tacticalPasses()==2;
    }
    private static void cappedDamage() {
        State s=flash();
        Unit m=s.enemy(0);
        m.enemy[1]=m.attack=0;
        m.set("Invincible",180);
        m.vars.put("Invincible.max",180);
        m.hp=m.maxHp=360;
        BattlePlanner.Result r=solve(s,2048,false).best();
        assert r!=null && r.turn==2;
        Combat replay=new Combat(s.copy());
        for(Move move:r.moves) {
            if(move.kind==Move.END) assert replay.s.enemy(0).hp==180;
            replay.step(move,true);
        }
        assert replay.s.won() && replay.s.turn==r.turn && replay.s.player.hp==r.hp;
    }
    public static void main(String[] args) {
        interruption();
        engines();
        circulation();
        afterDraw();
        interruptedByRules();
        remainingPlays();
        compression();
        reserveDraw();
        distance();
        failedSetup();
        forcedDrink();
        cappedDamage();
    }
}
