package sts1solver.fast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static sts1solver.fast.TurnPlanner.*;

/** Small independent list-based oracle, including physical duplicate slots,
 * deck order across shuffles, end-turn loss, stances and potion constraints. */
public final class TurnPlannerTest {
    private static final Random random=new Random(806099397L);
    private static int visits,checkedBounds;
    private static final class Board {
        int hp,loss,block,energy,round,enemyBlock,vuln,stance,anger,used,shuffle;
        int strength,dexterity;
        List<Integer> hand=new ArrayList<>(),draw=new ArrayList<>(),discard=new ArrayList<>();
        Board(Input input) {
            hp=input.enemyHp;
            strength=input.strength; dexterity=input.dexterity;
            block=input.block; enemyBlock=input.frames[0].armor[0];
            vuln=input.vulnerable; stance=input.stance; energy=input.energy;
            for(int i:input.hand) hand.add(i);
            for(int i:input.draw) draw.add(i);
            for(int i:input.discard) discard.add(i);
        }
        Board(Board a) {
            hp=a.hp; loss=a.loss; block=a.block; energy=a.energy; round=a.round;
            strength=a.strength; dexterity=a.dexterity;
            enemyBlock=a.enemyBlock; vuln=a.vuln; stance=a.stance; anger=a.anger;
            used=a.used; shuffle=a.shuffle;
            hand.addAll(a.hand); draw.addAll(a.draw); discard.addAll(a.discard);
        }
        void hit(int damage) {
            int blocked=Math.min(enemyBlock,damage);
            hp-=damage-blocked;
            enemyBlock-=blocked;
        }
        void play(Input in,int index) {
            int id=hand.remove(index);
            Card c=in.cards[id];
            energy-=c.cost;
            if(c.hit>0) {
                double amount=(c.hit+strength)*(stance==WRATH?2.0:1.0);
                if(in.frames[round].weak>0) amount*=.75;
                if(vuln>0) amount*=1.5;
                hit(Math.max(0,(int)amount));
            }
            if(c.block>0) {
                double guard=c.block+dexterity;
                if(in.frames[round].frail>0) guard*=.75;
                block+=Math.max(0,(int)guard);
            }
            if(c.skill) anger+=in.frames[round].enrage;
            if(c.kind==BASH) vuln+=c.magic;
            if(c.kind==VIGILANCE) stance=CALM;
            if(c.kind==ERUPTION) {
                if(stance==CALM) energy+=2;
                stance=WRATH;
            }
            if(c.kind==ANGER) discard.add(id);
            if(c.kind==MIRACLE) energy+=c.magic;
            else if(c.kind==INFLAME) strength+=c.magic;
            else if(c.kind!=SLIMED && c.kind!=SHIV) discard.add(id);
        }
        int injury(Input in) {
            Frame frame=in.frames[round];
            if(frame.attacks[0]==0) return 0;
            double damage=(frame.attacks[0]+anger)*(frame.vulnerable>0?1.5:1);
            if(stance==WRATH) damage*=2;
            return Math.max(0,(int)damage-block);
        }
        void end(Input in) {
            loss+=injury(in);
            block=0; energy=in.recharge; vuln=Math.max(0,vuln-1);
            for(int i=hand.size()-1;i>=0;i--) {
                if(in.cards[hand.get(i)].kind==MIRACLE) continue;
                int id=hand.remove(i);
                if(in.cards[id].kind!=ETHEREAL) discard.add(id);
            }
            for(int i=0;i<in.handSize && hand.size()<10;i++) {
                if(draw.isEmpty()) {
                    if(discard.isEmpty()) {
                        if(i>0) shuffle++; // an empty shuffle follows a partial draw
                        break;
                    }
                    Collections.shuffle(discard,new Random(in.seeds[shuffle++]));
                    draw.addAll(discard); discard.clear();
                }
                hand.add(draw.remove(draw.size()-1));
            }
            strength+=in.frames[round+1].strength-in.frames[round].strength;
            dexterity+=in.frames[round+1].dexterity-in.frames[round].dexterity;
            enemyBlock=in.frames[++round].armor[0];
        }
    }

    private static long score(int loss,int used,int round) {
        return loss*10000L+used*100L+round;
    }

    private static long oracle(Input in,Board b) {
        visits++;
        if(b.hp<=0) return in.forced && b.used==0?Long.MAX_VALUE:score(b.loss,b.used,b.round);
        long best=Long.MAX_VALUE;
        if(in.fire>0 && b.used==0) {
            Board pot=new Board(b);
            pot.hit(in.fire); pot.used=1;
            best=oracle(in,pot);
        }
        if(b.round+1<in.frames.length && in.frames[b.round+1]!=null) {
            Board next=new Board(b);
            next.end(in);
            if(next.loss<in.hp) best=Math.min(best,oracle(in,next));
        }
        for(int i=0;i<b.hand.size();i++) {
            Card c=in.cards[b.hand.get(i)];
            if(c.cost<0 || c.cost>b.energy) continue;
            Board next=new Board(b);
            next.play(in,i);
            best=Math.min(best,oracle(in,next));
        }
        return best;
    }

    private static int bestForcedLoss(Input in,Board b) {
        if(b.hp<=0) return -1;
        int best=b.injury(in);
        if(in.fire>0 && b.used==0) {
            Board pot=new Board(b);
            pot.hit(in.fire); pot.used=1;
            best=Math.min(best,bestForcedLoss(in,pot));
        }
        for(int i=0;i<b.hand.size();i++) {
            Card c=in.cards[b.hand.get(i)];
            if(c.cost<0 || c.cost>b.energy) continue;
            Board next=new Board(b); next.play(in,i);
            best=Math.min(best,bestForcedLoss(in,next));
        }
        return best;
    }

    private static void checkSequence(Input in,Route route) {
        if(route.moves==null) return;
        State[] snapshots=checkpoints(in,route);
        Board b=new Board(in);
        for(int i=0;i<route.moves.length;i++) {
            State s=snapshots[i];
            assert b.strength==s.strength() && b.dexterity==s.dexterity();
            assert b.stance==s.stance() && b.anger==s.anger();
            assert b.hp==s.enemy(0) && b.loss==s.loss() && b.block==s.block() &&
                    b.energy==s.energy() && b.enemyBlock==s.armor(0);
            assert b.hand.size()==s.handCount() && b.draw.size()==s.drawCount() && b.discard.size()==s.discardCount();
            assert b.shuffle==s.shuffle;
            for(int j=0;j<b.hand.size();j++) assert b.hand.get(j)==s.hand(j);
            for(int j=0;j<b.draw.size();j++) assert b.draw.get(j)==s.draw(j);
            for(int j=0;j<b.discard.size();j++) assert b.discard.get(j)==s.discarded(j);
            int move=route.moves[i];
            if(index(move)==END) b.end(in);
            else if(index(move)==FIRE) { assert b.used==0 && in.fire>0; b.used=1; b.hit(in.fire); }
            else {
                assert b.hand.get(index(move))==token(move);
                b.play(in,index(move));
            }
            assert b.energy>=0 && b.loss<in.hp;
        }
        assert b.hp<=0 && b.loss==route.loss && b.used==route.potions && b.round==route.round;
    }

    private static final Card[] BASIC={
            null, new Card(STRIKE,1,6,0,0,true,false),
            new Card(DEFEND,1,0,5,0,false,true),
            new Card(BASH,2,8,0,2,true,false),
            new Card(WAVE,1,5,5,0,true,false),
            new Card(ERUPTION,2,9,0,0,true,false),
            new Card(VIGILANCE,2,0,8,0,false,true),
            new Card(ETHEREAL,-2,0,0,0,false,false),
            new Card(SLIMED,1,0,0,0,false,false),
            new Card(ERUPTION,1,9,0,0,true,false),
            new Card(STRIKE,1,9,0,0,true,false),
            new Card(DEFEND,1,0,8,0,false,true),
            new Card(BASH,2,10,0,3,true,false),
            new Card(MIRACLE,0,0,0,1,false,true)};
    private static int[] pile(int n) {
        int[] cards=new int[n];
        for(int i=0;i<n;i++) cards[i]=1+random.nextInt(BASIC.length-1);
        return cards;
    }
    private static Input sample(int rounds,int n) {
        Input in=new Input();
        System.arraycopy(BASIC,0,in.cards,0,BASIC.length);
        in.hp=random.nextInt(34)+1; in.block=random.nextInt(5);
        in.strength=random.nextInt(5)-1; in.dexterity=random.nextInt(5)-2;
        in.energy=in.recharge=random.nextInt(3)+1;
        in.handSize=n; in.enemies=1; in.enemyHp=random.nextInt(60)+1;
        in.vulnerable=random.nextInt(3);
        in.stance=random.nextInt(3);
        in.hand=pile(n); in.draw=pile(random.nextInt(5)); in.discard=pile(random.nextInt(4));
        in.fire=random.nextInt(5)==0?20:0; in.forced=in.fire>0 && random.nextBoolean();
        for(int r=0;r<rounds;r++) {
            Frame f=in.frames[r]=new Frame();
            f.attacks[0]=random.nextInt(21);
            f.armor[0]=random.nextInt(7);
            f.weak=random.nextInt(2); f.frail=random.nextInt(2); f.vulnerable=random.nextInt(2);
            f.enrage=random.nextInt(4);
        }
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=random.nextLong();
        return in;
    }

    // Maximize only damage dealt *after* the first hand. Try every real
    // order, including duplicate physical cards, until the HP budget runs out.
    private static int futureDamage(Input in,Board b,int ceiling,int initial) {
        visits++;
        int best=b.round==0?0:initial-b.hp;
        Frame next=b.round+1<in.frames.length?in.frames[b.round+1]:null;
        if(next!=null && b.loss+b.injury(in)<ceiling) {
            Board after=new Board(b);
            after.end(in);
            best=Math.max(best,futureDamage(in,after,ceiling,b.round==0?b.hp:initial));
        }
        for(int i=0;i<b.hand.size();i++) {
            Card c=in.cards[b.hand.get(i)];
            if(c.cost<0 || c.cost>b.energy) continue;
            Board after=new Board(b);
            after.play(in,i);
            best=Math.max(best,futureDamage(in,after,ceiling,initial));
        }
        return best;
    }

    private static void checkBashWindow() {
        // An unsupported strike with block would defeat the DEFEND/WAVE
        // cap and could remove a live second attack from the forecast.
        Input unusual=new Input();
        unusual.enemies=unusual.recharge=unusual.handSize=1;
        unusual.cards[1]=new Card(STRIKE,1,1,5,0,true,false);
        if(DrawHorizon.inspect(unusual)!=null) throw new AssertionError("Unsupported hybrid");
        for(int turns=0;turns<=2;turns++) {
            Input in=new Input();
            in.enemies=1; in.attrition=true; in.energy=in.recharge=in.handSize=2;
            in.hp=1; in.enemyHp=40; in.vulnerable=turns;
            in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
            in.cards[2]=new Card(BASH,2,8,0,2,true,false);
            in.hand=new int[]{1,1}; in.draw=new int[0]; in.discard=new int[]{2};
            in.frames[0]=new Frame(); in.frames[1]=new Frame();
            in.frames[1].attacks[0]=100;
            Search search=new Search(in,500000,Long.MAX_VALUE);
            State start=search.root();
            int injury=search.resources.unavoidable(start,0);
            int cap=search.horizon.finalDraw(start,injury,search,1);
            int exact=futureDamage(in,new Board(in),1,0);
            if(cap<exact || cap>(turns==2?18:12))
                throw new AssertionError("First Bash window "+turns+" cap "+cap+" feasible "+exact);
        }
    }

    private static void checkLastShuffle() {
        int used=0, tight=0;
        for(int trial=0;trial<4000;trial++) {
            Input in=sample(4,2+random.nextInt(2));
            in.stance=NEUTRAL;
            in.attrition=true;
            in.fire=0; in.forced=false;
            in.hp=55; in.enemyHp=900;
            in.cards[5]=new Card(ANGER,0,6,0,0,true,false);
            in.cards[6]=new Card(INFLAME,1,0,0,2,false,false);
            in.cards[9]=BASIC[1]; in.cards[13]=BASIC[4];
            in.discard=pile(5+random.nextInt(6));
            if(trial%2==0) in.draw=pile(random.nextInt(in.handSize));
            for(int r=0;r<4;r++) {
                Frame f=in.frames[r];
                f.strength=in.strength+random.nextInt(5)-2;
                f.dexterity=r==0?in.dexterity:in.dexterity+random.nextInt(5)-2;
                f.enrage=0;
                f.attacks[0]=r==3?120:r==0?random.nextInt(7):random.nextInt(30);
                if(trial%4==0) { f.armor[0]=0; f.weak=0; f.vulnerable=0; }
            }
            Search search=new Search(in,500000,Long.MAX_VALUE);
            State start=search.root();
            int cap=10+random.nextInt(45);
            int injury=search.resources.unavoidable(start,cap-1);
            assert injury>=0;
            int bound=search.horizon.finalDraw(start,injury,search,cap);
            if(bound==Integer.MAX_VALUE) continue;
            int exact=futureDamage(in,new Board(in),cap,0);
            if(bound<exact)
                throw new AssertionError("Last shuffle "+trial+" upper="+bound+" actual="+exact);
            used++;
            if(bound==exact && exact>0) tight++;
        }
        if(used<1000 || tight<10) throw new AssertionError("Unexercised last shuffle "+used+" / "+tight);
        System.out.println("Last shuffle: "+used+" finite bounds, "+tight+" tight positive bounds");
    }

    private static void checkCatalog() {
        // Reuse is safe across different pile orders. Frame and hand
        // changes must invalidate the entry, even on direct-map collisions.
        TurnCatalog cache=new TurnCatalog();
        State s=new State();
        s.intent=new Frame();
        s.give(3); s.give(1); s.give(4);
        s.energy=3; s.hp=99;
        s.drop(7);
        TurnCatalog.Entry e=cache.get(s);
        State after=new State();
        after.copy(s);
        after.hp-=17; after.block=5; after.strength=3;
        after.hand=0; after.n=0;
        after.drop(2); after.drop(5); after.drop(5); after.drop(3);
        int[] actions={1,2,END};
        e.record(s,after,actions,3);
        after.hp+=1; after.block--;
        e.record(s,after,actions,3);
        actions[0]=9;
        assert e.count==1 && e.list[0].moves[0]==1;
        s.hp=88; s.drop(9); s.putDraw(2);
        assert cache.get(s)==e && e.count==1;
        State b=new State();
        b.copy(s); e.list[0].apply(b);
        assert b.hp==71 && b.strength==3 && b.block==5 && b.hand==0 && b.draw(0)==2;
        assert b.discardCount()==6 && b.discarded(0)==7 && b.discarded(1)==9 &&
                b.discarded(2)==2 && b.discarded(3)==5 && b.discarded(4)==5 && b.discarded(5)==3;
        s.intent=new Frame();
        assert cache.get(s).count==0;
        for(int i=0;i<5000;i++) {
            s.energy=i%4; s.vulnerable=i%3; s.dexterity=i;
            TurnCatalog.Entry next=cache.get(s);
            assert next.count==0;
            next.record(s,after,actions,3);
            assert cache.get(s).count==1;
        }
    }

    private static void checkStanceCatalog() {
        int batched=0,witnessed=0;
        for(int trial=0;trial<1400;trial++) {
            int rounds=trial%6==0?4:3;
            Input in=sample(rounds,3);
            for(int id:new int[]{3,4,8,12}) in.cards[id]=BASIC[id==3?6:id==4?9:id==8?2:1];
            in.fire=0; in.forced=false;
            if(trial%2==0) in.hand[0]=13;
            in.block=0;
            for(int r=0;r<rounds;r++) {
                Frame f=in.frames[r];
                f.armor[0]=0; f.enrage=3;
                f.attacks[0]+=r==0?0:4;
            }
            assert stanceDuel(in);
            Search search=new Search(in,500000,Long.MAX_VALUE);
            Route result=search.run();
            if(search.catalog!=null) batched++;
            long expected=oracle(in,new Board(in));
            long actual=result.moves==null?Long.MAX_VALUE:score(result.loss,result.potions,result.round);
            if(expected!=actual) throw new AssertionError("Stances "+trial+" expected "+expected+", got "+actual);
            checkSequence(in,result);
            if(result.moves!=null || !result.settled) continue;
            Job job=new Job(in,500000,5000000000L);
            job.advance(Long.MAX_VALUE);
            Route witness=job.terminalExample();
            if(witness==null) continue;
            witnessed++;
            Board b=new Board(in);
            for(int i=0;i<witness.moves.length-1;i++) {
                int move=witness.moves[i];
                if(index(move)==END) b.end(in);
                else {
                    assert b.hand.get(index(move))==token(move);
                    b.play(in,index(move));
                }
                assert b.energy>=0 && b.hp>0 && b.loss<in.hp;
            }
            assert index(witness.moves[witness.moves.length-1])==END;
            assert b.round==witness.round && b.injury(in)+b.loss>=in.hp;
        }
        assert batched>100 && witnessed>100;
        Input x=sample(3,3);
        assert !stanceDuel(x);
        System.out.println("Stance catalog: "+batched+" active, "+witnessed+" terminal replays");
    }

    private static void checkAttrition() {
        int used=0;
        for(int trial=0;trial<1200;trial++) {
            int rounds=trial%5==0?4:3;
            Input in=sample(rounds,3);
            in.attrition=trial%7!=0;
            in.stance=NEUTRAL;
            in.cards[5]=new Card(ANGER,0,6,0,0,true,false);
            in.cards[6]=new Card(INFLAME,1,0,0,2,false,false);
            in.cards[9]=in.attrition?BASIC[1]:new Card(SHIV,0,4,0,0,true,false);
            in.cards[13]=BASIC[4];
            if(trial%3!=0) { in.fire=0; in.forced=false; }
            for(int r=0;r<rounds;r++) {
                Frame f=in.frames[r];
                f.strength=in.strength-(r/2)*2;
                f.dexterity=in.dexterity-(r/2)*2;
                f.enrage=0;
                f.attacks[0]+=7;
            }
            DrawHorizon horizon=DrawHorizon.inspect(in);
            if(in.attrition) {
                assert horizon!=null;
                State root=new Deck(in).root();
                if(horizon.fixedDraw(root)) used++;
            } else assert horizon==null;
            Route result=solve(in,500000,Long.MAX_VALUE);
            long expected=oracle(in,new Board(in));
            long actual=result.moves==null?Long.MAX_VALUE:score(result.loss,result.potions,result.round);
            if(expected!=actual) throw new AssertionError("Attrition "+trial+" expected "+expected+", got "+actual);
            checkSequence(in,result);
        }
        assert used>20;
    }

    // Try arbitrary incumbents, enumerate all legal wins within them and
    // check both outputs. A high final attack closes the finite horizon.
    private static void checkJoint() {
        random.setSeed(821499833L);
        int checked=0,gained=0,wins=0,tight=0;
        for(int trial=0;trial<Integer.getInteger("sts1solver.attritionCases",6000);trial++) {
            int rounds=trial%3==0?5:4,n=rounds==4?2+random.nextInt(2):2;
            Input in=sample(rounds,n);
            in.stance=NEUTRAL;in.attrition=true;in.fire=0;in.forced=false;
            in.enemyHp=random.nextInt(45)+8;
            in.cards[5]=new Card(ANGER,0,6,0,0,true,false);
            in.cards[6]=new Card(INFLAME,1,0,0,2,false,false);
            in.cards[9]=trial%2==0?BASIC[1]:new Card(ANGER,0,8,0,0,true,false);
            in.cards[13]=BASIC[4];
            if(trial%4<2) {
                in.cards[11]=BASIC[2]; in.cards[10]=BASIC[1]; in.cards[12]=BASIC[3];
                in.dexterity=-random.nextInt(5); in.recharge=1+random.nextInt(2);
            }
            if(trial%2==0) in.draw=pile(random.nextInt(n));
            in.hp=20+random.nextInt(35);
            int cap=in.hp-random.nextInt(12);
            for(int r=0;r<rounds;r++) {
                Frame f=in.frames[r];
                f.strength=in.strength-random.nextInt(3)*(r/2);
                f.dexterity=in.dexterity-random.nextInt(3)*(r/2);
                f.enrage=0;
                f.attacks[0]=r==rounds-1?150:r==0?random.nextInt(9):random.nextInt(20);
                if(trial%3!=0) { f.armor[0]=0; f.weak=0; f.vulnerable=0; f.frail=0; }
            }
            Search search=new Search(in,500000,Long.MAX_VALUE);
            State start=search.root();
            int injury=search.resources.unavoidable(start,cap-1);
            if(injury<0 || injury>=cap) continue;
            int damage=search.resources.peakDamage;
            int original=search.horizon.lowerLoss(start,injury,damage);
            int hits=search.horizon.finalDraw(start,injury,search,cap,search.resources);
            int loss=injury+search.horizon.futureLoss;
            if(hits==Integer.MAX_VALUE) continue;
            checked++;
            if(loss>original) gained++;
            long expected=oracle(in,new Board(in));
            if(expected>=score(cap,0,0))continue;
            wins++;
            if(loss>expected/10000 || hits<start.hp-damage || search.horizon.futureEarliest>expected%100)
                throw new AssertionError("Joint "+trial+" floor="+loss+" score="+expected+" hits="+hits+" deficit="+(start.hp-damage));
            if(loss==expected/10000 && loss>injury) tight++;
        }
        if(checked<1000 || gained<30 || wins<50 || tight<5)
            throw new AssertionError("Insufficient cover "+checked+"/"+gained+"/"+wins+"/"+tight);
        System.out.println("Joint resources "+checked+" finite, "+gained+" tighter, "+wins+" wins, "+tight+" exact positive future losses");
    }

    // Compare loss and earliest turn independently at every winning prefix.
    private static int finite,delayed,shuffled,after,partial;
    private static long compareFloor(Input in,Board b,Search search) {
        visits++;
        if(b.hp<=0) return ((long)b.loss<<32)|b.round;
        int damage=Integer.MAX_VALUE,turn=Integer.MAX_VALUE;
        if(b.round+1<in.frames.length && in.frames[b.round+1]!=null) {
            Board next=new Board(b);
            next.end(in);
            if(next.loss<in.hp) {
                long q=compareFloor(in,next,search);
                damage=(int)(q>>>32);
                turn=(int)q;
            }
        }
        for(int i=0;i<b.hand.size();i++) {
            Card c=in.cards[b.hand.get(i)];
            if(c.cost<0 || c.cost>b.energy) continue;
            Board next=new Board(b);
            next.play(in,i);
            long q=compareFloor(in,next,search);
            damage=Math.min(damage,(int)(q>>>32));
            turn=Math.min(turn,(int)q);
        }
        if(turn<Integer.MAX_VALUE && turn>b.round) {
            State s=new State();
            s.hp=b.hp; s.loss=b.loss; s.round=b.round; s.intent=in.frames[b.round];
            s.strength=b.strength; s.dexterity=b.dexterity; s.block=b.block;
            s.armor=b.enemyBlock; s.energy=b.energy; s.vulnerable=b.vuln;
            s.shuffle=b.shuffle; s.anger=b.anger;
            for(int i:b.hand) s.give(i);
            for(int i:b.draw) s.putDraw(i);
            for(int i:b.discard) s.drop(i);
            int injury=search.resources.unavoidable(s,in.hp-1);
            if(injury>=0) {
                int floor=search.horizon.lowerLoss(s,injury,search.resources.peakDamage);
                int first=search.horizon.earliest;
                if(floor>damage || first>turn)
                    throw new AssertionError("Unsafe bound "+floor+"/"+first+" > "+damage+"/"+turn);
                int peak=search.resources.peakDamage;
                int hits=search.horizon.finalDraw(s,injury,search,damage+1,search.resources);
                if(hits<s.hp-peak || s.loss+injury+search.horizon.futureLoss>damage)
                    throw new AssertionError("Missed a minimum loss at round "+s.round);
                // The earliest win can take more damage than the cheapest win.
                search.horizon.finalDraw(s,injury,search,in.hp,search.resources);
                if(search.horizon.futureEarliest>turn)
                    throw new AssertionError("Missed a winning prefix at loss "+damage+" on round "+s.round);
                finite++;
                if(s.shuffle>0) shuffled++;
                if(first>s.round+1) delayed++;
                if(s.round>0) after++;
                if(s.draw>0 && s.draw<in.handSize) partial++;
            }
        }
        return ((long)damage<<32)|turn;
    }
    private static void checkMulti() {
        random.setSeed(806099397L);
        int before=visits;
        for(int trial=0;trial<1800;trial++) {
            int rounds=trial%4==0?4:3;
            Input in=sample(rounds,trial%6==0?2:3);
            in.attrition=true; in.stance=NEUTRAL; in.hp=65;
            in.fire=0; in.forced=false;
            in.cards[5]=new Card(ANGER,0,6,0,0,true,false);
            in.cards[6]=new Card(INFLAME,1,0,0,2,false,false);
            in.cards[9]=new Card(BASH,trial%3,trial%8,0,2,true,false);
            in.cards[13]=BASIC[4];
            in.draw=pile(random.nextInt(trial%4==0?20:6));
            for(int r=0;r<rounds;r++) {
                Frame f=in.frames[r];
                f.strength=r==0?in.strength:random.nextInt(9)-5;
                f.dexterity=r==0?in.dexterity:random.nextInt(7)-4;
                f.attacks[0]=random.nextInt(18);
                if(trial%3!=0) { f.weak=0; f.armor[0]=0; f.frail=0; f.enrage=0; }
            }
            compareFloor(in,new Board(in),new Search(in,500000,Long.MAX_VALUE));
        }
        if(delayed==0 || partial==0 || shuffled==0) throw new AssertionError("Probe coverage");
        System.out.println("Horizon multiround OK: "+(visits-before)+" nodes, "+finite+" prefixes, "+
                delayed+" delayed, "+after+" post-opening, "+shuffled+" post-shuffle, "+partial+" mixed hands");
    }

    // Same list-based oracle, but without a strategy flag or a particular
    // enemy. Compare both preloaded and lazy schedules. A bound alone must
    // never request a speculative native turn in the latter case.
    private static void checkFixedForecasts() {
        random.setSeed(930074123L);
        int wins=0, cases=Integer.getInteger("sts1solver.fixedCases",1500);
        int before=visits;
        for(int i=0;i<cases;i++) {
            int rounds=i%5==0?4:3;
            Input in=sample(rounds,3);
            in.stance=NEUTRAL;
            in.cards[5]=new Card(ANGER,0,6,0,0,true,false);
            in.cards[6]=new Card(INFLAME,1,0,0,2,false,false);
            in.cards[9]=BASIC[1];
            in.cards[13]=BASIC[4];
            if((i&1)==0) in.cards[12]=BASIC[3];
            for(int r=0;r<rounds;r++) {
                Frame f=in.frames[r];
                f.strength=r==0?in.strength:random.nextInt(7)-4;
                f.dexterity=r==0?in.dexterity:random.nextInt(7)-4;
                if(i%3==0) f.enrage=0;
            }
            long expected=oracle(in,new Board(in));
            if(expected!=Long.MAX_VALUE) wins++;
            Frame[] original=in.frames.clone();
            for(int lazy=0;lazy<2;lazy++) {
                if(lazy!=0) {
                    java.util.Arrays.fill(in.frames,1,in.frames.length,null);
                    in.nextFrame=r->{ throw new AssertionError("Speculative native frame "+r); };
                    Search search=new Search(in,500000,Long.MAX_VALUE);
                    State root=search.root();
                    assert !in.attrition && search.horizon!=null;
                    search.horizon.lowerLoss(root,0,0);
                    search.horizon.fixedDraw(root);
                    search.horizon.finalDraw(root,0,search,in.hp);
                    in.nextFrame=r->original[r];
                }
                Route result=solve(in,500000,Long.MAX_VALUE);
                long actual=result.moves==null?Long.MAX_VALUE:score(result.loss,result.potions,result.round);
                if(expected!=actual) throw new AssertionError("Fixed forecast "+i+" lazy="+lazy+
                        " expected "+expected+", got "+actual);
                checkSequence(in,result);
            }
        }
        System.out.println("Fixed forecasts: "+cases+" cases x 2 schedules, "+wins+" wins, "+
                (visits-before)+" physical DFS states");
    }

    public static void main(String[] args) {
        for(int i=0;i<1200;i++) {
            Input in=sample(i%3==0?3:2,i%3==0?3:4);
            Route result=solve(in,500000,Long.MAX_VALUE);
            long expected=oracle(in,new Board(in));
            long actual=result.moves==null?Long.MAX_VALUE:score(result.loss,result.potions,result.round);
            if(expected!=actual) throw new AssertionError("Case "+i+" expected "+expected+", got "+actual);
            checkSequence(in,result);
            Job job=new Job(in,500000,5000000000L);
            assert job.advance(System.nanoTime()-1)==null && job.generated()==0;
            Route resumed=job.advance(Long.MAX_VALUE);
            assert java.util.Arrays.equals(result.moves,resumed.moves);
            assert job.advance(Long.MAX_VALUE)==resumed;
        }
        for(int i=0;i<3000;i++) {
            Input in=sample(1,1+random.nextInt(7));
            HandResources table=new HandResources(in);
            Search search=new Search(in,0,0);
            for(int repeat=0;repeat<2;repeat++) {
                State start=search.root();
                int bound=table.unavoidable(start);
                int exact=bestForcedLoss(in,new Board(in));
                if(bound>exact) throw new AssertionError("Optimism violated at "+i+": "+bound+">"+exact);
                if(bound>=0) checkedBounds++;
                // Reuse the cached envelope, now in a different hand order.
                int last=in.hand.length-1, tmp=in.hand[0];
                in.hand[0]=in.hand[last]; in.hand[last]=tmp;
            }
        }
        assert checkedBounds>1000;
        for(int size=1;size<=MAX_PILE;size++) {
            Input in=sample(2,5);
            State s=new State();
            List<Integer> pile=new ArrayList<>();
            for(int i=0;i<size;i++) {
                int face=random.nextInt(15)+1;
                pile.add(face); s.drop(face);
            }
            Search search=new Search(in,0,0);
            assert search.draw(s,1);
            Collections.shuffle(pile,new Random(in.seeds[0]));
            assert s.hand(0)==pile.get(size-1);
            for(int i=0;i<size-1;i++) assert s.draw(i)==pile.get(i);
            for(int i=size-2;i>=0;i--) assert s.takeDraw()==pile.get(i);
            assert s.draw==0 && s.d0==0 && s.d1==0 && s.d2==0;
        }
        for(int i=0;i<10;i++) for(int j=-1;j<4;j++) for(int k=-1;k<10;k++) {
            int move=code(i,15,j,k,14);
            assert index(move)==i && target(move)==j && token(move)==15 && chosen(move)==k && face(move)==14;
        }
        checkAttrition();
        checkCatalog();
        checkBashWindow();
        checkLastShuffle();
        checkStanceCatalog();
        checkMulti();
        checkJoint();
        // In either arrival order, the omitted round-zero line can still
        // improve a round-one victory with a mandatory fire potion.
        for(boolean reverse:new boolean[]{false,true}) {
            Input forced=sample(2,2);
            forced.fire=20;
            forced.forced=true;
            Search q=new Search(forced,5000,Long.MAX_VALUE);
            q.bestLoss=0; q.bestUsed=1; q.bestRound=1;
            q.omit(0,reverse?0:1,reverse?1:0);
            q.omit(0,reverse?1:0,reverse?0:1);
            assert !q.result().settled;
            q.bestRound=0;
            assert q.result().settled;
            forced.forced=false;
            Search optional=new Search(forced,5000,Long.MAX_VALUE);
            optional.bestLoss=0; optional.bestUsed=1; optional.bestRound=0;
            optional.omit(0,1,0);
            optional.omit(0,0,1);
            assert !optional.result().settled;
        }
        checkFixedForecasts();
        System.out.println("TurnPlannerTest OK: "+visits+" independent DFS states, "+
                checkedBounds+" non-trivial bounds, 48 pile sizes");
    }
}
