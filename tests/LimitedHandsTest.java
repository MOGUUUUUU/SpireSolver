package sts1solver.fast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import static sts1solver.fast.TurnPlanner.*;

/** Reusable draw-free turns in a deck that can also draw and generate Shivs. */
public final class LimitedHandsTest {
    private static final int HIT=1, GUARD=2, WEAKEN=3, SURVIVE=4, DANCE=5, COVER=6,
            THROW=7, CURSE=8, KNIFE=9, POMMEL_CARD=10, SHRUG_CARD=11, UPGRADED=12;
    private static final Random random=new Random(89450017);
    private static int replayed,shuffled,exhausted,discarded;

    private static Input setup() {
        Input in=new Input();
        in.enemies=1; in.enemyHp=140; in.hp=100;
        in.energy=in.recharge=3; in.handSize=5; in.shivToken=KNIFE;
        in.frames[0]=new Frame();
        in.hand=in.draw=in.discard=new int[0];
        in.cards[HIT]=new Card(STRIKE,1,6,0,0,true,false);
        in.cards[GUARD]=new Card(DEFEND,1,0,5,0,false,true);
        in.cards[WEAKEN]=new Card(NEUTRALIZE,0,3,0,1,true,false);
        in.cards[SURVIVE]=new Card(SURVIVOR,1,0,8,0,false,true);
        in.cards[DANCE]=new Card(BLADES,1,0,0,3,false,true);
        in.cards[COVER]=new Card(CLOAK,1,0,6,1,false,true);
        in.cards[THROW]=new Card(DAGGER,1,9,0,0,true,false);
        in.cards[CURSE]=new Card(ETHEREAL,-2,0,0,0,false,false);
        in.cards[KNIFE]=new Card(SHIV,0,4,0,0,true,false);
        in.cards[POMMEL_CARD]=new Card(POMMEL,1,8,0,2,true,false);
        in.cards[SHRUG_CARD]=new Card(SHRUG,1,0,8,0,false,true);
        in.cards[UPGRADED]=new Card(BLADES,1,0,0,4,false,true);
        for(int i=0;i<in.seeds.length;i++) in.seeds[i]=random.nextLong();
        return in;
    }

    private static State hand(Input in,int... cards) {
        in.hand=cards;
        return new Deck(in).root();
    }

    private static void guards() {
        Input in=setup();
        assert DuelPolicy.supports(in);
        DuelPolicy duel=new DuelPolicy(in);
        State s=hand(in,DANCE,DANCE,DANCE,HIT,GUARD,SURVIVE,CURSE);
        // Six playable cards and nine generated cards. Sixteen nibbles
        // fit, but playing sixteen actions would omit a branch at depth 16.
        assert duel.reusableShivHand(s,16);
        assert !duel.reusableShivHand(s,15);
        s.discard=30;
        assert duel.reusableShivHand(s,16);
        s.discard++;
        assert !duel.reusableShivHand(s,16);
        assert !duel.reusableShivHand(hand(in,DANCE,DANCE,DANCE,HIT,GUARD,SURVIVE,WEAKEN),16);
        assert !duel.reusableShivHand(hand(in,UPGRADED,DANCE,DANCE,HIT,GUARD,CURSE,CURSE),16);

        for(int id:new int[]{THROW,POMMEL_CARD,SHRUG_CARD}) {
            s=hand(in,SURVIVE,id,KNIFE);
            s.energy=0;
            assert duel.reusableShivHand(s,16);
            s.energy=1;
            assert !duel.reusableShivHand(s,16);
        }
        s=hand(in,DANCE,SURVIVE,WEAKEN);
        s.poison=1;
        assert !duel.reusableShivHand(s,16);
        s.poison=0; s.curl=2;
        assert !duel.reusableShivHand(s,16);
        s.curl=0; s.intent.status[0]=1;
        assert !duel.reusableShivHand(s,16);
        s.intent.status[0]=0; in.forced=true;
        assert !duel.reusableShivHand(s,16);
        in.forced=false;
        for(int token:new int[]{0,THROW,15,16}) {
            in.shivToken=token;
            assert !duel.reusableShivHand(s,16);
        }
        in.shivToken=KNIFE;
        in.cards[15]=new Card(MIRACLE,0,0,0,1,false,true);
        assert !DuelPolicy.supports(in);
    }

    private static void packedSuffix() {
        Input in=setup();
        State before=hand(in);
        before.hp=50; before.armor=7; before.weak=1; before.anger=2;
        before.drop(HIT);
        State after=new State();
        after.copy(before);
        after.hp=44; after.armor=0; after.block=11; after.weak+=2; after.anger+=3;
        for(int i=0;i<16;i++) after.drop(i==15?KNIFE:i%12+1);
        TurnCatalog.Entry e=new TurnCatalog.Entry();
        e.record(before,after,new int[]{END},1);
        assert e.list[0].suffix<0; // The highest bit is data.
        for(int prefix=0;prefix<=30;prefix++) {
            State other=hand(in);
            other.hp=80; other.armor=prefix; other.weak=2; other.anger=6;
            for(int i=0;i<prefix;i++) other.drop(GUARD);
            e.list[0].apply(other);
            assert other.hp==80-Math.max(0,13-prefix) && other.armor==Math.max(0,prefix-13);
            assert other.block==11 && other.anger==9 && other.weak==4;
            assert other.discard==prefix+16;
            for(int i=0;i<other.discard;i++)
                assert other.discarded(i)==(i<prefix?GUARD:after.discarded(i-prefix+1));
        }
    }

    // Replay the cached moves with lists and independently rounded damage.
    // The new state can have a different discard prefix, draw order, armor,
    // health, Weak, Enrage stacks and shuffle index.
    private static void replay(Search search,State original,TurnCatalog.Change change) {
        State s=new State();
        s.copy(original);
        s.hp=100+random.nextInt(60); s.armor=random.nextInt(31);
        s.weak=random.nextInt(3); s.anger=random.nextInt(6);
        s.shuffle=random.nextInt(5);
        List<Integer> hand=new ArrayList<>(),draw=new ArrayList<>(),discard=new ArrayList<>();
        for(int i=0;i<s.n;i++) hand.add(s.hand(i));
        for(int n=random.nextInt(8);n>0;n--) {
            int id=1+random.nextInt(12);
            s.putDraw(id);
            draw.add(id);
        }
        for(int n=random.nextInt(30);n>0;n--) {
            int id=1+random.nextInt(12);
            s.drop(id);
            discard.add(id);
        }
        Input in=search.in;
        Frame f=s.intent;
        int energy=s.energy,damage=0,block=0,anger=s.anger,weak=s.weak;
        assert change.moves[change.moves.length-1]==END;
        for(int j=0;j<change.moves.length-1;j++) {
            int move=change.moves[j],id=token(move),i=index(move),choice=chosen(move);
            Card c=in.cards[id];
            assert c.kind!=DAGGER && c.kind!=SHRUG && c.kind!=POMMEL;
            assert hand.get(i)==id && c.cost>=0 && c.cost<=energy;
            assert target(move)==(c.aimed?0:-1);
            energy-=c.cost;
            if(c.skill) anger+=f.enrage;
            if(c.hit>0) damage+=(int)(Math.max(0,c.hit+s.strength)*
                    (f.weak>0?0.75:1)*(s.vulnerable>0?1.5:1));
            if(c.block>0) block+=(int)(Math.max(0,c.block+s.dexterity)*(f.frail>0?0.75:1));
            if(c.kind==NEUTRALIZE) weak+=c.magic;
            if(c.kind==SURVIVOR && hand.size()>1) {
                assert choice>=0 && choice!=i && hand.get(choice)==face(move);
                discard.add(hand.remove(choice));
                if(face(move)==KNIFE) discarded++;
                if(choice<i) i--;
            } else assert choice==-1;
            hand.remove(i);
            if(c.kind==BLADES || c.kind==CLOAK)
                for(int k=0;k<c.magic;k++) (hand.size()<10?hand:discard).add(KNIFE);
            if(c.kind==SHIV) exhausted++;
            else discard.add(id);
        }
        for(int i=hand.size()-1;i>=0;i--) if(hand.get(i)!=CURSE) discard.add(hand.get(i));
        hand.clear();
        int hp=s.hp-Math.max(0,damage-s.armor),armor=Math.max(0,s.armor-damage);
        change.apply(s);
        assert s.hp==hp && s.armor==armor && s.block==block && s.anger==anger && s.weak==weak;
        assert s.n==0 && s.discard==discard.size();
        for(int i=0;i<discard.size();i++) assert s.discarded(i)==discard.get(i);

        int shuffle=s.shuffle;
        while(hand.size()<in.handSize) {
            if(draw.isEmpty()) {
                if(discard.isEmpty()) {
                    if(!hand.isEmpty()) shuffle++; // queued after a partial draw
                    break;
                }
                draw.addAll(discard); discard.clear();
                Collections.shuffle(draw,new Random(in.seeds[shuffle++]));
                shuffled++;
            }
            hand.add(draw.remove(draw.size()-1));
        }
        int incoming=f.attacks[0]==0?0:(int)((f.attacks[0]+anger)*(weak>0?0.75:1)*(f.vulnerable>0?1.5:1));
        State next=new State();
        search.endTurn(s,next,0);
        assert next.loss==s.loss+Math.max(0,incoming-block) && next.hp==hp;
        assert next.block==0 && next.energy==in.recharge && next.weak==Math.max(0,weak-1);
        assert next.vulnerable==Math.max(0,s.vulnerable-1) && next.anger==anger;
        assert next.n==hand.size() && next.discard==discard.size() && next.draw==draw.size();
        assert next.shuffle==shuffle;
        for(int i=0;i<hand.size();i++) assert next.hand(i)==hand.get(i);
        for(int i=0;i<discard.size();i++) assert next.discarded(i)==discard.get(i);
        for(int i=0;i<draw.size();i++) assert next.draw(i)==draw.get(i);
        replayed++;
    }

    // An empty opening turn deals the tested hand into the real batch path.
    private static Search turn(Input in,int... cards) {
        in.hand=new int[]{CURSE};
        in.handSize=cards.length;
        in.draw=new int[cards.length];
        for(int i=0;i<cards.length;i++) in.draw[i]=cards[cards.length-1-i];
        Search search=new Search(in,300000,Long.MAX_VALUE);
        search.run();
        assert !search.stopped && search.origin.round==1;
        return search;
    }

    private static void catalog() {
        int[] choices={HIT,GUARD,SURVIVE,WEAKEN,CURSE,KNIFE,COVER};
        for(int n=0;n<160;n++) {
            Input in=setup();
            in.recharge=1+random.nextInt(2);
            in.strength=random.nextInt(7)-3; in.dexterity=random.nextInt(7)-3;
            in.vulnerable=random.nextInt(4); in.weak=random.nextInt(4);
            Frame f=in.frames[1]=new Frame();
            f.armor[0]=random.nextInt(20); f.attacks[0]=random.nextInt(32);
            f.frail=random.nextInt(2); f.vulnerable=random.nextInt(2);
            f.weak=random.nextInt(2); f.enrage=random.nextInt(4);
            int[] cards={n%2==0?DANCE:COVER,SURVIVE,WEAKEN,0,0};
            for(int i=3;i<cards.length;i++) cards[i]=choices[random.nextInt(choices.length)];
            Search search=turn(in,cards);
            assert search.catalog!=null;
            TurnCatalog.Entry e=search.catalog.get(search.origin);
            assert e.count>0;
            in.frames[2]=new Frame();
            search.checking=true;
            for(int i=0;i<e.count;i++) replay(search,search.origin,e.list[i]);
            State key=new State();
            key.copy(search.origin);
            key.energy++;
            assert search.catalog.get(key).count==0;
        }
        assert replayed>1000 && shuffled>500 && exhausted>100 && discarded>50;
    }

    private static void bypass() {
        for(int i=0;i<7;i++) {
            Input in=setup();
            Frame f=in.frames[1]=new Frame();
            switch(i) {
                case 0: f.sleeping=true; break;
                case 1: in.artifact=1; break;
                case 2: in.curl=7; break;
                case 3: f.status[0]=1; break;
                case 4: in.enemyHp=1; break;
                case 5: in.poison=3; break;
                case 6: in.forced=true; break;
            }
            assert turn(in,COVER,SURVIVE,WEAKEN).catalog==null;
        }
        for(int face:new int[]{THROW,SHRUG_CARD,POMMEL_CARD}) {
            Input in=setup();
            in.frames[1]=new Frame();
            assert turn(in,COVER,SURVIVE,face).catalog==null;
            in.recharge=0;
            assert turn(in,COVER,SURVIVE,face).catalog!=null;
        }
    }

    private static void selections() {
        Input in=setup();
        Search search=new Search(in,0,0);
        search.checking=true;
        for(boolean shuffle:new boolean[]{false,true}) {
            // Dagger Throw may discard either side of its own hand index
            // or the card just drawn, including immediately after a shuffle.
            for(int choice:new int[]{0,2,3}) {
                State s=hand(in,HIT,THROW,GUARD);
                if(shuffle) s.drop(COVER); else s.putDraw(COVER);
                int face=choice==s.n?COVER:s.hand(choice);
                State after=new State();
                search.play(s,after,0,in.cards[THROW],1,THROW,0,choice,face);
                assert after.discard==2 && after.discarded(0)==face && after.discarded(1)==THROW;
                assert after.n==2 && after.shuffle==(shuffle?1:0) && after.draw==0;
                assert after.hand(0)==(choice==0?GUARD:HIT);
                assert after.hand(1)==(choice==3?GUARD:COVER);
            }
        }
        // At ten cards, newly generated overflow goes into the discard
        // pile before the skill. Playing a Shiv exhausts it instead.
        State a=hand(in,UPGRADED,UPGRADED,SURVIVE,HIT,GUARD,CURSE,WEAKEN);
        State b=new State(),c=new State(),d=new State();
        search.play(a,b,0,in.cards[UPGRADED],0,UPGRADED,-1,-1,0);
        search.play(b,c,0,in.cards[UPGRADED],0,UPGRADED,-1,-1,0);
        assert c.n==10 && c.discard==5 && c.discarded(0)==UPGRADED && c.discarded(4)==UPGRADED;
        for(int i=1;i<=3;i++) assert c.discarded(i)==KNIFE;
        search.play(c,d,0,in.cards[KNIFE],9,KNIFE,0,-1,0);
        assert d.n==9 && d.discard==5;
        search.play(d,a,0,in.cards[SURVIVE],0,SURVIVE,-1,8,KNIFE);
        assert a.n==7 && a.discard==7 && a.discarded(5)==KNIFE && a.discarded(6)==SURVIVE;
    }

    public static void main(String[] args) {
        guards();
        packedSuffix();
        bypass();
        selections();
        catalog();
        System.out.println("LimitedHandsTest OK: "+replayed+" replays, "+shuffled+" reshuffles, "+
                exhausted+" Shivs exhausted, "+discarded+" Shivs discarded by Survivor");
    }
}
