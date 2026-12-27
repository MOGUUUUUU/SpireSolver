package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;
import static sts1solver.fast.NumericBelt.Kind.*;

/** General-plan drinks must be physical, isolated, priced and constrained. */
public final class NumericBeltTest {
    private static Input input(int hp) {
        Input in=new Input();
        in.hp=30; in.energy=3; in.recharge=3; in.handSize=5;
        in.enemies=1; in.enemyHp=hp;
        in.cards[1]=new Card(STRIKE,1,6,0,0,true,false);
        in.hand=new int[]{1,1,1};
        in.discard=new int[]{1,1,1,1,1};
        in.draw=new int[0];
        for(int i=0;i<in.frames.length;i++) in.frames[i]=new Frame();
        in.frames[0].attacks[0]=11;
        return in;
    }
    private static State play(HandOrderKernel k,State from,int move) {
        State s=new State();
        if(!k.step(from,s,move,0)) throw new AssertionError("Rejected "+move);
        return s;
    }
    private static int drink(int slot,int target) { return code(POTION,slot+1,target,-1,0); }
    private static HandOrderPlanner.Plan solve(NumericBelt belt,int hp,int chunk) {
        HandOrderKernel k=new HandOrderKernel(input(hp),false,false,belt);
        HandOrderPlanner p=new HandOrderPlanner(k);
        int guard=0;
        while(!p.finished()) {
            p.advance(chunk);
            if(++guard>200000) throw new AssertionError("No progress");
        }
        HandOrderPlanner.Plan plan=p.route();
        assert plan.moves!=null && belt.satisfied(plan.slots);
        State s=k.root();
        for(int m:plan.moves) s=play(k,s,m);
        assert s.hp==0 && plan.slots==s.usedSlots() && s.used==plan.potions && plan.loss==s.loss;
        return plan;
    }
    public static void main(String[] args) {
        // A second bottle activates multi-slot ranking. Completion must
        // still break a tie in favour of keeping both bottles.
        NumericBelt keep=new NumericBelt();
        keep.add(0,STRENGTH,2,11,false);
        keep.add(1,BLOCK,12,11,false);
        HandOrderPlanner.Plan preserved=solve(keep,24,1);
        assert preserved.loss==11 && preserved.slots==0;
        assert java.util.Arrays.equals(preserved.moves,solve(keep,24,128).moves);
        for(int price:new int[]{0,10,11,12}) {
            NumericBelt belt=new NumericBelt();
            belt.add(2,EXPLOSIVE,10,price,false);
            HandOrderPlanner.Plan p=solve(belt,24,1);
            assert p.loss==(price<11?0:11) && p.slots==(price<11?4:0);
            assert java.util.Arrays.equals(p.moves,solve(belt,24,128).moves);
        }
        Input louse=input(75);
        louse.curl=3;
        NumericBelt splash=new NumericBelt();
        splash.add(0,EXPLOSIVE,10,0,false);
        HandOrderKernel versusLouse=new HandOrderKernel(louse,true,false,splash);
        State after=play(versusLouse,versusLouse.root(),drink(0,-1));
        assert after.hp==65 && after.curl==3 && after.armor==0;
        NumericBelt pair=new NumericBelt();
        pair.add(0,NumericBelt.Kind.FIRE,20,12,true);
        pair.add(2,NumericBelt.Kind.FIRE,20,12,true);
        pair.add(1,STRENGTH,2,5,false);
        assert pair.price(5)==0 && pair.price(7)==5;
        HandOrderPlanner.Plan hit=solve(pair,46,5);
        assert hit.slots==5 && hit.round==0 && hit.loss==0;
        NumericBelt belt=new NumericBelt();
        belt.add(0,STEROID,5,1,false); belt.add(1,SPEED,5,2,false);
        belt.add(2,STRENGTH,2,3,false); belt.add(3,DEXTERITY,2,4,false);
        belt.add(4,SWIFT,3,5,false); belt.add(5,NumericBelt.Kind.ENERGY,2,6,false);
        belt.add(6,FOCUS,2,7,false); belt.add(7,FEAR,3,8,false);
        belt.add(8,WEAK,3,9,false);
        HandOrderKernel k=new HandOrderKernel(input(30),false,false,belt);
        State root=k.root(),s=root;
        int[] moves=new int[HandOrderKernel.MAX_MOVES];
        assert k.moves(root,moves)==13;
        for(int i=0;i<9;i++) {
            int m=drink(i,i>=7?0:-1);
            s=play(k,s,m);
            assert !k.step(s,new State(),m,0);
            assert !k.step(root,new State(),drink(i,i>=7?-1:0),0);
        }
        assert root.usedSlots()==0 && root.shuffle==0 && root.n==3;
        assert belt.price(s.usedSlots())==45 && s.strength==7 && s.dexterity==7 && s.focus==2;
        assert s.energy==5 && s.n==6 && s.shuffle==1 && s.used==9 && s.enemyVulnerable(0)==3;
        State next=play(k,s,END);
        assert s.temporaryStrength()==5 && s.temporaryDexterity()==5;
        assert next.strength==2 && next.dexterity==2 && next.temporaryDexterity()==0;
        assert next.loss==8 && next.used==9 && next.usedSlots()==511;
        Input in=input(50);
        in.artifact=1;
        NumericBelt p=new NumericBelt();
        p.add(0,POISONED,6,0,false);
        p.add(1,POISONED,6,0,false);
        p.add(2,BLOCK,12,0,false);
        HandOrderKernel poisoned=new HandOrderKernel(in,true,false,p);
        s=play(poisoned,poisoned.root(),drink(0,0));
        assert s.enemyArtifact(0)==0 && s.enemyPoison(0)==0;
        s=play(poisoned,s,drink(1,0));
        s=play(poisoned,s,drink(2,-1));
        next=play(poisoned,s,END);
        assert next.hp==44 && next.loss==0 && next.enemyPoison(0)==5;
        System.out.println("NumericBeltTest OK: 13 effects, 9 slots, prices, forced pairs, expiry, shuffle");
    }
}
