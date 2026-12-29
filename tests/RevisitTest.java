package sts1solver.fast.vanilla;

import sts1solver.fast.VictoryOrder;
import sts1solver.fast.vanilla.BattlePlanner.Path;
import sts1solver.fast.vanilla.BattlePlanner.Result;

/** A costly legal win, followed by two distinct decisions that prevent damage. */
public final class RevisitTest {
    private static State room(int hp,int hit) {
        State s=new State();
        s.player.hp=s.player.maxHp=30;
        Unit m=new Unit(hp);
        m.id=m.species="Cultist";
        m.enemy=new int[]{EnemyCatalog.CULTIST,hit};
        m.attack=hit;
        m.nextMove=1;
        m.moves.add(1);
        m.intent="ATTACK";
        s.enemies=new Unit[]{m};
        return s;
    }

    private static Result play(State s,Move... moves) {
        Combat c=new Combat(s.copy());
        Path path=null;
        for(Move m:moves) {
            c.step(m,true);
            path=new Path(path,m);
        }
        assert c.s.won();
        return new Result(s,c.s,path,0,VictoryOrder.HP_FIRST);
    }

    private static void retarget() {
        State s=room(6,8);
        s.handSize=1;
        s.hand.add(s.create("Defend_R",false));
        s.draw.add(s.create("Strike_R",false));
        s.draw.add(s.create("Defend_R",false));
        State initial=s.copy();
        Result line=play(s,Move.END_TURN,Move.END_TURN,Move.play(0,0));
        assert line.hp==14;
        BattlePlanner planner=new BattlePlanner(s);
        BattlePlanner.Revisit follow=planner.new Revisit();
        int improved=0;
        while(follow.pending(line)) {
            int before=planner.generated();
            Result next=follow.advance(line);
            assert planner.generated()-before<=1 && planner.generated()==follow.work;
            if(next!=line) {
                assert next.hp>line.hp && next.used==0;
                assert play(initial,next.moves.toArray(new Move[0])).hp==next.hp;
                if(++improved==1) assert next.hp==19 && next.moves.get(0)==Move.END_TURN;
            }
            line=next;
            if(planner.generated()>10000) throw new AssertionError("Repeated a completed review");
        }
        assert line.hp==24 && improved==2 && follow.reviews==3;
        assert follow.improvements==improved && follow.skipped>0;
        assert planner.guideWin()==null && planner.invalid()==0 && s.same(initial);
        assert !follow.pending(line);
    }

    private static void priceGuard() {
        State s=room(6,8);
        s.handSize=1;
        s.draw.add(s.create("Strike_R",false));
        s.belt(1);
        s.potions[0]="Block Potion";
        s.potency[0]=12;
        s.price[0]=16;
        Result line=play(s,Move.drink(0,-1),Move.END_TURN,Move.play(0,0));
        Result cheaper=play(s,Move.END_TURN,Move.play(0,0));
        assert line.hp==30 && line.used==1 && cheaper.hp==22 && cheaper.used==0;
        assert cheaper.victoryLoss+cheaper.price<line.victoryLoss+line.price;
        for(ActionHistory history:new ActionHistory[]{null,new ActionHistory()}) {
            BattlePlanner p=new BattlePlanner(s);
            BattlePlanner.Revisit follow=p.new Revisit(history);
            while(follow.pending(line)) {
                if(follow.advance(line)!=line) throw new AssertionError("Sacrificed health to save a potion");
            }
            assert follow.work>line.moves.size() && follow.improvements==0;
            assert p.invalid()==0 && p.guideWin()==null;
        }
    }

    private static void evidence() {
        State s=room(80,8);
        s.hand.add(s.create("Inflame",false));
        s.hand.add(s.create("Strike_R",false));
        s.hand.add(s.create("Strike_R",true));
        s.belt(2);
        s.potions[0]="Block Potion";
        s.potions[1]="Dexterity Potion";
        s.playedThisTurn.add(s.create("Defend_R",false));
        State original=s.copy();
        Move play=Move.play(1,0),power=Move.play(0,-1),drink=Move.drink(0,-1);
        ActionHistory h=new ActionHistory();
        h.begin();
        h.remember(s,play);
        int one=h.bonus(s,play);
        assert one>0 && one==h.bonus(s,Move.play(2,0));
        assert h.bonus(s,Move.play(1,1))<one;
        assert h.bonus(s,drink)==0 && h.bonus(s,power)==0 && h.bonus(s,Move.select(1))==0;
        h.remember(s,play);
        assert one==h.bonus(s,play);
        h.remember(s,power);
        h.remember(s,drink);
        assert h.bonus(s,Move.drink(1,-1))==0;
        State later=s.copy();
        later.turn++;
        assert h.bonus(later,power)<h.bonus(s,power) && h.bonus(later,drink)<h.bonus(s,drink);
        later.turn--;
        later.playedThisTurn.clear();
        assert h.bonus(later,play)<one;
        for(int i=0;i<12;i++) {
            h.begin();
            h.remember(s,play);
        }
        assert h.bonus(s,play)==4*one && s.same(original);
        assert new ActionHistory().bonus(s,play)==0;
    }

    private static void learned() {
        State s=room(6,8);
        s.handSize=1;
        s.hand.add(s.create("Defend_R",false));
        s.draw.add(s.create("Strike_R",false));
        s.draw.add(s.create("Defend_R",false));
        Result line=play(s,Move.END_TURN,Move.END_TURN,Move.play(0,0));
        BattlePlanner p=new BattlePlanner(s);
        BattlePlanner.Revisit follow=p.new Revisit(new ActionHistory());
        while(follow.pending(line)) {
            int work=p.generated();
            line=follow.advance(line);
            assert p.generated()-work<=1 && p.generated()==follow.work;
            if(p.generated()>10000) throw new AssertionError("Repeated a learned pass");
        }
        assert line.hp==24 && follow.improvements>0 && follow.reviews>=2 && follow.history.hits>0;
        assert play(s,line.moves.toArray(new Move[0])).hp==24;
        assert p.guideWin()==null && p.invalid()==0;
    }

    private static void lateLoss() {
        State s=room(6,8);
        s.player.set("Buffer",23);
        s.handSize=1;
        s.draw.add(s.create("Strike_R",false));
        s.draw.add(s.create("Defend_R",false));
        for(int i=0;i<23;i++) s.draw.add(s.create("Wound",false));
        Move[] moves=new Move[26];
        java.util.Arrays.fill(moves,Move.END_TURN);
        moves[25]=Move.play(0,0);
        Result line=play(s,moves);
        assert line.turn==26 && line.hp==14;
        BattlePlanner p=new BattlePlanner(s);
        BattlePlanner.Revisit follow=p.new Revisit();
        while(follow.pending(line)) line=follow.advance(line);
        assert line.hp==19 && follow.reviews==2;
        assert play(s,line.moves.toArray(new Move[0])).hp==19;
        assert p.invalid()==0;
    }

    private static void combined() {
        State s=room(72,8);
        for(int i=0;i<5;i++) s.hand.add(s.create("Strike_R",false));
        State initial=s.copy();
        BattlePlanner whole=new BattlePlanner(s).searchToLimit(),sliced=new BattlePlanner(s).searchToLimit();
        int cap=1200000;
        whole.advanceTo(cap);
        for(int stop=0;stop<cap && !sliced.finished();) {
            stop=Math.min(stop+317,cap);
            sliced.advanceTo(stop);
            if(!sliced.finished()) {
                assert sliced.generated()==stop;
                sliced.resume();
            }
        }
        assert whole.best()!=null && whole.invalid()==0;
        assert whole.depthCounters().contains(" reviews=1 "):whole.depthCounters();
        assert whole.depthCounters().contains(" historyLines=1 ") &&
                !whole.depthCounters().contains(" historyHits=0 "):whole.depthCounters();
        assert whole.depthCounters().equals(sliced.depthCounters());
        assert whole.best().moves.toString().equals(sliced.best().moves.toString());
        assert whole.generated()==sliced.generated() && whole.steps()==sliced.steps();
        assert whole.expanded()==sliced.expanded() && initial.same(s);

        // Same fight, enough HP that the opener's lone win is below the
        // high-loss threshold. Leave this first DFS window undisturbed.
        s.player.hp=s.player.maxHp=60;
        BattlePlanner early=new BattlePlanner(s).searchToLimit();
        assert !early.advanceTo(cap) && early.best().hp==36;
        assert early.depthCounters().contains(" historyLines=0 "):early.depthCounters();
    }

    public static void main(String[] args) {
        retarget();
        priceGuard();
        evidence();
        learned();
        lateLoss();
        combined();
    }
}
