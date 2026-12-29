package sts1solver.fast.vanilla;

import java.util.Arrays;
import sts1solver.fast.CombatRng;
import sts1solver.fast.vanilla.ItemIndex.Potion;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import static sts1solver.fast.vanilla.ItemIndex.Potion.*;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;

/** Detached tests for inventory policy, branch isolation and item interactions.
 * Native transition tests are in tools/bench/vanilla/ItemCheck.java. */
public final class VanillaItemTest {
    private static State duel(Relic... relics) {
        State s=new State();
        s.player.hp=40; s.player.maxHp=80;
        s.enemies=new Unit[]{new Unit(90)};
        s.enemies[0].species="JawWorm";
        s.belt(3);
        s.itemPool=ItemPool.standard(0,3);
        s.potionRng=new CombatRng(1279624,68324523,4);
        s.shuffle=new CombatRng(6187462,367124312,25);
        for(Relic r:relics) s.counter(r.id,-1);
        return s;
    }
    private static void give(State s,int slot,Potion p,int mode,int price) {
        s.potions[slot]=p.id;
        s.potency[slot]=p.potency(s.potions.length,s.relic(SACRED_BARK.id));
        s.policy[slot]=mode; s.price[slot]=price;
        if(mode==1) s.required|=1<<slot;
    }
    private static void policy() {
        State s=duel(TOY_ORNITHOPTER,MAGIC_FLOWER);
        give(s,0,STEROID_POTION,1,7);
        give(s,1,SPEED_POTION,0,3);
        give(s,2,FIRE_POTION,-1,5);
        s.player.set("Artifact",1);
        Combat c=new Combat(s);
        assert !c.canDrink(2,0) && !c.canDrink(0,0);
        c.step(Move.drink(0,-1));
        assert s.player.power("Strength")==5 && !s.player.has("Flex") && !s.player.has("Artifact");
        assert s.player.hp==48 && s.required==1 && s.used==1 && s.consumed==1 && s.potionPrice==0;
        c.step(Move.drink(1,-1));
        assert s.player.power("Dexterity")==5 && s.player.power("DexLoss")==5;
        assert s.player.hp==56 && s.used==3 && s.consumed==2 && s.potionPrice==3;
    }
    private static void brew() {
        State s=duel(SACRED_BARK);
        give(s,0,FIRE_POTION,0,6);
        give(s,1,ENTROPIC_BREW,1,0);
        State frozen=s.copy(),a=s.copy(),b=s.copy();
        CombatRng rng=s.potionRng.copy();
        Potion p=s.itemPool.generate(rng),q=s.itemPool.generate(rng);
        s.itemPool.generate(rng);
        new Combat(a).step(Move.drink(1,-1));
        assert GrowthPolicy.credit(s,a)==0; // Entropic Brew is not Alchemize.
        assert Arrays.equals(a.potions,new String[]{FIRE_POTION.id,p.id,q.id});
        assert a.potency[0]==40 && a.potency[1]==p.potency(3,true) && a.potency[2]==q.potency(3,true);
        assert a.price[0]==6 && a.policy[1]==0 && a.potionRng.same(rng);
        assert s.same(frozen) && s.same(b);
        b.counter(SOZU.id,-1);
        new Combat(b).step(Move.drink(1,-1));
        assert b.potions[0].equals(FIRE_POTION.id) && b.potions[1]==null && b.potions[2]==null;
        assert b.potionRng.same(rng) && s.same(frozen);
    }
    private static void revive() {
        State s=duel(LIZARD_TAIL);
        give(s,1,FAIRY_POTION,-1,8);
        Combat c=new Combat(s);
        assert !c.canDrink(1,-1);
        c.loseHp(200);
        assert s.player.hp==24 && s.potions[1]==null && s.counter(LIZARD_TAIL.id)==-1 && s.used==0;
        assert s.consumed==1 && s.potionPrice==8;
        c.loseHp(100);
        assert s.player.hp==40 && s.counter(LIZARD_TAIL.id)==-2 && !s.ended;
        assert s.consumed==2 && s.potionPrice==26;
        c.loseHp(100);
        assert s.ended && s.lost();
        State blocked=duel(MARK_OF_THE_BLOOM,LIZARD_TAIL);
        give(blocked,1,FAIRY_POTION,0,0);
        new Combat(blocked).loseHp(50);
        assert blocked.lost() && blocked.potions[1]!=null && blocked.counter(LIZARD_TAIL.id)==-1;
    }
    private static void missingPotionStream() {
        State source=duel();
        give(source,0,ENTROPIC_BREW,0,2);
        State trial=source.copy();
        trial.potionRng=new CombatRng(0,0,-1);
        boolean refused=false;
        try { new Combat(trial).step(Move.drink(0,-1)); }
        catch(Combat.Invalid unavailable) { refused=true; }
        assert refused && source.consumed==0 && ENTROPIC_BREW.id.equals(source.potions[0]);
    }
    private static void privateUpgrade() {
        State s=duel(WARPED_TONGS,SUNDIAL,ABACUS);
        s.counter(SUNDIAL.id,2);
        s.hand.add(s.create("Strike_R",false));
        s.hand.add(s.create("Defend_R",true));
        State before=s.copy(),after=s.copy();
        ItemRules.afterDraw(new Combat(after));
        assert after.card(1).upgraded && s.same(before) && !s.card(1).upgraded;
        assert after.shuffle.counter()==s.shuffle.counter()+1 && after.cardRandom.same(s.cardRandom);
        assert after.counter(SUNDIAL.id)==2 && after.player.block==0;
    }
    private static void startTurnDeath() {
        State s=duel(WARPED_TONGS,MERCURY_HOURGLASS,GREMLIN_HORN);
        s.enemies=new Unit[]{s.enemy(0),duel().enemy(0)};
        s.enemy(0).hp=3;
        s.vars.put("card.skipEnemies",1);
        s.handSize=1;
        int bonus=s.create("Strike_R",false),normal=s.create("Defend_R",true);
        s.draw.add(bonus);
        s.draw.add(normal);
        int before=s.shuffle.counter();
        new Combat(s).step(Move.END_TURN);
        // Only the already-upgraded card was present at the Tongs trigger.
        assert s.enemy(0).dead && s.energy==s.recharge+1;
        assert s.hand.n==2 && s.hand.a[0]==normal && s.hand.top()==bonus;
        assert !s.card(bonus).upgraded && s.shuffle.counter()==before;
    }
    private static void startTurnDraw() {
        for(boolean ready:new boolean[]{false,true}) {
            State s=duel(WARPED_TONGS);
            s.vars.put("card.skipEnemies",1);
            s.handSize=2;
            s.player.set("Evolve",1);
            int extra=s.create("Strike_R",false),initial=s.create("Defend_R",ready);
            s.draw.add(extra);
            s.draw.add(initial);
            s.draw.add(s.create("Wound",false));
            int before=s.shuffle.counter();
            new Combat(s).step(Move.END_TURN);
            assert s.hand.n==3 && s.hand.top()==extra && s.card(initial).upgraded;
            assert !s.card(extra).upgraded && s.shuffle.counter()==before+(ready?0:1);
            assert !s.vars.has("card.drawQueue");
        }
    }
    private static void curse() {
        State s=duel(OMAMORI,DARKSTONE_PERIAPT,CERAMIC_FISH,BLOODY_IDOL);
        Combat c=new Combat(s);
        s.counter(OMAMORI.id,1);
        assert !ItemRules.obtainCurse(c) && s.growthHp==0;
        assert s.gold==0 && s.player.hp==40 && s.player.maxHp==80 && s.counter(OMAMORI.id)==0;
        assert ItemRules.obtainCurse(c);
        assert s.gold==9 && s.player.hp==51 && s.player.maxHp==86 && s.growthHp==0;
        assert ItemRules.obtainCurse(c) && s.growthHp==0;
        State root=duel();
        State brew=root.copy();
        Face card=CardIndex.create("Venomology",true);
        ItemPotions.obtain(new Combat(brew),card);
        assert GrowthPolicy.credit(root,brew)==3;
        State batch=brew.copy();
        ItemPotions.obtain(new Combat(batch),card);
        assert GrowthPolicy.credit(root,batch)==6;
        ItemPotions.obtain(new Combat(batch),CardIndex.create("Venomology",false));
        assert GrowthPolicy.credit(root,batch)==8;
        ItemPotions.obtain(new Combat(batch),card);
        assert GrowthPolicy.credit(root,batch)==8; // No empty slot.
        brew.counter(SOZU.id,-1);
        ItemPotions.obtain(new Combat(brew),card);
        assert GrowthPolicy.credit(root,brew)==3;
        give(brew,0,FAIRY_POTION,0,0);
        new Combat(brew).loseHp(200);
        assert GrowthPolicy.credit(root,brew)==0;
    }
    private static void limits() {
        State s=duel(VELVET_CHOKER);
        give(s,0,SMOKE_BOMB,0,0);
        s.counter(VELVET_CHOKER.id,6);
        s.hand.add(s.create("Strike_R",false));
        Combat c=new Combat(s);
        assert !c.canPlay(0,0);
        s.enemies[0].boss=true;
        assert !c.canDrink(0,-1);
        s.enemies[0].boss=false;
        s.enemies[0].set("BackAttack",1);
        assert !c.canDrink(0,-1);
        s.enemies[0].remove("BackAttack");
        c.step(Move.drink(0,-1));
        assert s.escaped && !s.won();
    }

    public static void main(String[] args) {
        if(!VanillaItemTest.class.desiredAssertionStatus()) throw new AssertionError("Enable -ea");
        policy(); brew(); missingPotionStream(); revive(); privateUpgrade(); startTurnDeath(); startTurnDraw(); curse(); limits();
        System.out.println("VanillaItemTest OK");
    }
}
