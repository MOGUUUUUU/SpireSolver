package sts1solver.fast.vanilla;

import sts1solver.fast.vanilla.ItemIndex.Potion;
import static sts1solver.fast.vanilla.PotionStrategy.*;

/** Exercise the additional beam preferences with real numeric transitions. */
public final class PotionStrategyTest {
    private static State duel(Potion bottle,int mode) {
        State s=new State();
        s.player.hp=40; s.player.maxHp=80;
        s.enemies=new Unit[]{new Unit(160)};
        s.belt(1);
        s.potions[0]=bottle.id; s.potency[0]=bottle.base;
        s.policy[0]=mode; s.price[0]=9;
        if(mode>0) s.required=1;
        return s;
    }

    private static State drink(State root) {
        State s=root.copy();
        new Combat(s).step(Move.drink(0,-1));
        return s;
    }

    private static void reserve() {
        assert sustained(duel(Potion.FAIRY_POTION,0))==0;
        assert sustained(duel(Potion.STRENGTH_POTION,-1))==0;
        State required=duel(Potion.STRENGTH_POTION,1);
        State after=drink(required);
        assert after.potionPrice==0 && after.used==1;
        assert SAVE.bonus(required,160,false)==SAVE.bonus(after,160,false);
        // A generated bottle in the same slot is an additional expense.
        after.potions[0]=Potion.STRENGTH_POTION.id;
        after.potency[0]=2; after.price[0]=17;
        State extra=drink(after);
        assert extra.potionPrice==17 && extra.used==1 && extra.consumed==2;
        assert SAVE.bonus(extra,160,false)<SAVE.bonus(after,160,false);
    }

    private static void scaling() {
        State before=duel(Potion.STRENGTH_POTION,0);
        assert sustained(before)==1;
        State s=drink(before),copy=s.copy();
        assert PotionStrategy.reserve(s,sustained(before))==0 && PotionStrategy.reserve(s,0)<0;
        assert GROWTH.bonus(s,160,false)>32L*s.potionPrice;
        assert GROWTH.bonus(s,5,false)<32L*s.potionPrice;
        for(PotionStrategy strategy:values()) {
            strategy.bonus(s,160,false); strategy.bonus(s,160,true);
        }
        assert s.same(copy) && s.potionPrice==9;
        for(Potion p:new Potion[]{Potion.STEROID_POTION,Potion.SPEED_POTION}) {
            State temp=duel(p,0);
            assert GROWTH.bonus(drink(temp),160,false)==GROWTH.bonus(temp,160,false);
            temp.player.set("Artifact",1);
            assert GROWTH.bonus(drink(temp),160,false)>GROWTH.bonus(temp,160,false);
        }
    }

    private static void burst() {
        State s=duel(Potion.AMBROSIA,0);
        assert BURST.bonus(drink(s),160,false)==BURST.bonus(s,160,false);
        for(int i=0;i<3;i++) s.hand.add(s.create("Strike_P",false));
        State ready=drink(s);
        assert BURST.bonus(ready,160,false)>BURST.bonus(s,160,false);
        assert BURST.bonus(ready,5,false)==BURST.bonus(s,5,false);
        ready.player.set("Entangled",1);
        assert BURST.bonus(ready,160,false)<BURST.bonus(s,160,false);
        State energy=duel(Potion.ENERGY_POTION,0);
        energy.energy=0;
        energy.hand.add(energy.create("Strike_R",false));
        assert BURST.bonus(drink(energy),160,false)>BURST.bonus(energy,160,false);
    }

    private static void pilots() {
        State root=duel(Potion.BLESSING_OF_THE_FORGE,0);
        root.price[0]=14;
        root.hand.add(root.create("AscendersBane",false));
        root.hand.add(root.create("Strike_G",true));
        assert preferred(root,0)==-1;
        root.hand.add(root.create("Neutralize",false));
        root.hand.add(root.create("Defend_G",false));
        assert preferred(root,0)==0;
        State s=drink(root);
        assert preference(root,s,0)==32*14 && s.potionPrice==14;
        s.potions[0]=Potion.STEROID_POTION.id;
        s.potency[0]=5;
        s.price[0]=9;
        State again=drink(s);
        assert preference(root,again,0)==32*14 && again.potionPrice==23;
        assert preferred(again,0)==-1;
        root.policy[0]=-1;
        assert preferred(root,0)==-1;
        root.policy[0]=1;
        assert preferred(root,0)==-1;
        State temp=duel(Potion.STEROID_POTION,0);
        assert preferred(temp,sustained(temp))==-1;
        State permanent=duel(Potion.STRENGTH_POTION,0);
        assert preferred(permanent,sustained(permanent))==0;
        State block=duel(Potion.BLOCK_POTION,0);
        block.player.block=7;
        assert covered(block,drink(block),19,19)==12;
        assert covered(block,drink(block),15,19)==8;
        assert covered(block,drink(block),7,19)==0;
        block.player.block=0;
        block.counter("Orichalcum",-1);
        assert covered(block,drink(block),20,12)==6;
    }

    public static void main(String[] args) {
        if(!PotionStrategyTest.class.desiredAssertionStatus()) throw new AssertionError("Enable -ea");
        reserve(); scaling(); burst(); pilots();
        System.out.println("PotionStrategyTest OK");
    }
}
