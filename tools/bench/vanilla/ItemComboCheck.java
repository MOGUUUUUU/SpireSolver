package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.powers.ArtifactPower;
import com.megacrit.cardcrawl.powers.BufferPower;
import com.megacrit.cardcrawl.powers.ConfusionPower;
import com.megacrit.cardcrawl.powers.DarkEmbracePower;
import com.megacrit.cardcrawl.powers.FeelNoPainPower;
import com.megacrit.cardcrawl.powers.watcher.MasterRealityPower;
import com.megacrit.cardcrawl.relics.UnceasingTop;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.ItemIndex.Potion;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import static sts1solver.fast.vanilla.ItemIndex.Potion.*;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import static sts1solver.search.ItemCheck.*;

/** Interleaved item, power and card actions that hit different queue phases. */
final class ItemComboCheck {
    private ItemComboCheck() {}

    static void run() {
        generation();
        expiry();
        queues();
        revival();
        midCombat();
        for(int i=0;i<12;i++) {
            int seed=78900+i;
            test("Combo.chaos."+seed,()->chaos(seed));
        }
    }

    private static void midCombat() {
        for(boolean attacks:new boolean[]{false,true}) test("Combo.corruption."+attacks,()->{
            AbstractPlayer p=room(attacks?73849:73850,1);
            if(attacks) cards(p.hand,"Defend_R","Strike_R","Strike_R","Bash","Defend_R");
            else cards(p.hand,"Defend_R","Shrug It Off","Defend_R");
            cards(AbstractDungeon.srcCommonCardPool);
            cards(AbstractDungeon.srcUncommonCardPool,"Inflame","Combust");
            cards(AbstractDungeon.srcRareCardPool,"Corruption");
            give(p,MUMMIFIED_HAND); give(p,INK_BOTTLE,9);
            bottle(p,0,POWER_POTION);
            State s=capture();
            Combat preview=new Combat(s.copy());
            preview.step(Move.drink(0,-1),true);
            String[] ids=preview.choices.windows().get(0).ids;
            int rank=0;
            while(rank<ids.length && !"Corruption".equals(ids[rank])) rank++;
            require(rank<ids.length,"corruption not offered");
            step(s,Move.drink(0,-1,rank));
            int before=s.cardRandom.counter();
            step(s,Move.play(s.hand.n-1,-1));
            require(s.cardRandom.counter()==before+(attacks?1:0),"discount included a free skill");
        });
        test("Combo.disabledTop",()->{
            AbstractPlayer p=room(78350,1);
            cards(p.hand,"Strike_R"); cards(p.drawPile); cards(p.discardPile);
            UnceasingTop top=(UnceasingTop)give(p,UNCEASING_TOP);
            top.atTurnStart();
            top.disableUntilTurnEnds();
            State s=capture();
            step(s,Move.play(0,0));
            require(s.hand.n==0,"Top ignored its temporary disable");
            step(s,Move.END_TURN);
            step(s,Move.play(0,0));
            require(s.hand.n==1,"Top was not re-enabled");
        });
        test("Combo.spentTail",()->{
            AbstractPlayer p=room(78351,1);
            p.currentHealth=1; p.isBloodied=true;
            cards(p.hand,"Bloodletting");
            give(p,LIZARD_TAIL,-2);
            State s=capture();
            step(s,Move.play(0,-1));
            require(s.ended && s.player.hp==0,"spent Tail triggered again");
        });
        test("Combo.choker",()->{
            AbstractPlayer p=room(78352,1);
            cards(p.hand,"Flex","Flex","Flex","Flex","Flex","Flex","Flex");
            cards(p.drawPile,"Flex","Flex","Flex","Flex","Flex");
            give(p,VELVET_CHOKER,0);
            State s=capture();
            for(int i=0;i<6;i++) step(s,Move.play(0,-1));
            State mid=capture();
            require(mid.played==6 && mid.skills==6 && !new Combat(mid).canPlay(0,-1),"Choker count");
            step(s,Move.END_TURN);
            require(new Combat(s).canPlay(0,-1),"Choker not cleared");
        });
        test("Combo.exhume",()->{
            AbstractPlayer p=room(78353,1);
            cards(p.hand,"Seeing Red","Shiv","Exhume","Exhume");
            cards(p.exhaustPile,"Exhume","Shiv");
            give(p,CHARONS_ASHES); give(p,INK_BOTTLE,3);
            State s=capture();
            step(s,Move.play(0,-1));
            step(s,Move.play(0,0));
            step(s,Move.play(0,-1,1));
            State mid=capture();
            require(mid.exhaust.n==4 && mid.played==3 && mid.attacks==1 && mid.skills==2,"physical history");
            Move next=Move.play(0,-1,1);
            new Combat(mid).step(next);
            step(s,next);
            require(VanillaCheck.mismatch(mid)==null,"second Exhume diverged after capture");
            step(s,Move.play(0,-1));
            step(s,Move.play(0,0));
        });
    }

    private static void revival() {
        for(boolean fairy:new boolean[]{false,true}) for(boolean flower:new boolean[]{false,true})
            for(boolean bark:new boolean[]{false,true})
                test("Combo.revive."+fairy+"."+flower+"."+bark,()->{
                    AbstractPlayer p=room(78390,1);
                    p.maxHealth=10; p.currentHealth=6; p.isBloodied=false;
                    cards(p.hand,"Bloodletting","Offering","Strike_R","Defend_R");
                    give(p,LIZARD_TAIL,-1); give(p,RED_SKULL); give(p,SELF_FORMING_CLAY);
                    if(flower) give(p,MAGIC_FLOWER);
                    if(bark) give(p,SACRED_BARK);
                    if(fairy) bottle(p,0,FAIRY_POTION);
                    bottle(p,1,BLOOD_POTION);
                    State s=capture();
                    step(s,Move.play(0,-1));
                    require(s.player.power("Strength")==3,"skull did not activate");
                    step(s,Move.play(0,-1));
                    require(s.player.hp>0 && s.potions[0]==null &&
                            s.counter(LIZARD_TAIL.id)==(fairy?-1:-2),"revival order");
                    require(s.player.power("Next Turn Block")==6,"lethal hit lost the clay trigger");
                    step(s,Move.drink(1,-1));
                    require(s.player.power("Strength")== (s.player.hp>5?0:3),"skull after healing");
                });
    }

    private static void generation() {
        for(Potion type:new Potion[]{ATTACK_POTION,POWER_POTION,SKILL_POTION,COLORLESS_POTION,
                CUNNING_POTION,BOTTLED_MIRACLE,LIQUID_MEMORIES}) for(int size:new int[]{8,9,10})
            test("Combo.full."+type+"."+size,()->{
                AbstractPlayer p=room(78300+size,1);
                p.powers.add(new MasterRealityPower(p));
                give(p,SACRED_BARK);
                while(p.hand.size()<size) p.hand.addToTop(com.megacrit.cardcrawl.helpers.CardLibrary.getCopy("Strike_R"));
                bottle(p,0,type);
                State s=capture();
                if(type==CUNNING_POTION || type==BOTTLED_MIRACLE) step(s,Move.drink(0,-1));
                else step(s,Move.drink(0,-1,2));
            });
        test("Combo.searing",()->{
            AbstractPlayer p=room(78311,1);
            cards(AbstractDungeon.srcCommonCardPool,"Searing Blow","Cleave","Iron Wave");
            cards(AbstractDungeon.srcUncommonCardPool);
            cards(AbstractDungeon.srcRareCardPool);
            p.powers.add(new MasterRealityPower(p));
            give(p,SACRED_BARK);
            bottle(p,0,ATTACK_POTION);
            State s=capture();
            State inspect=s.copy();
            int[] offered=new sts1solver.fast.vanilla.Combat(inspect).offer("ATTACK",3);
            int pick=0;
            while(!inspect.card(offered[pick]).id.equals("Searing Blow")) pick++;
            step(s,Move.drink(0,-1,pick));
        });
        test("Combo.snecko",()->{
            AbstractPlayer p=room(78320,1);
            p.powers.add(new ConfusionPower(p));
            cards(p.hand,"Strike_R","Whirlwind","Dazed","Bash","Defend_R");
            p.hand.group.get(3).setCostForTurn(0);
            bottle(p,0,SNECKO_OIL);
            step(capture(),Move.drink(0,-1));
        });
        test("Combo.alchemize",()->{
            AbstractPlayer p=room(78321,1);
            cards(p.hand,"Venomology","Venomology","Venomology","Venomology");
            give(p,SACRED_BARK);
            State s=capture();
            for(int i=0;i<3;i++) step(s,Move.play(0,-1));
        });
    }

    private static void expiry() {
        for(Potion p:new Potion[]{CULTIST_POTION,REGEN_POTION,LIQUID_BRONZE,ESSENCE_OF_STEEL,STEROID_POTION,
                SPEED_POTION,GHOST_IN_AJAR,HEART_OF_IRON,AMBROSIA,DUPLICATION_POTION,SWIFT_POTION}) {
            test("Combo.expire."+p,()->{
                AbstractPlayer hero=room(78324,1);
                bottle(hero,0,p);
                give(hero,SACRED_BARK);
                bottle(hero,1,p);
                State s=capture();
                step(s,Move.drink(0,-1));
                step(s,Move.drink(1,-1));
                if(p==DUPLICATION_POTION) step(s,Move.play(0,0));
                step(s,Move.END_TURN);
                step(s,Move.END_TURN);
            });
        }
        test("Combo.poison",()->{
            AbstractPlayer p=room(78325,1);
            give(p,SNECKO_SKULL);
            cards(p.hand,"Catalyst","Bane");
            bottle(p,0,POISON_POTION);
            State s=capture();
            step(s,Move.drink(0,0));
            step(s,Move.play(0,0));
            step(s,Move.play(0,0));
            step(s,Move.END_TURN);
        });
        test("Combo.pellets",()->{
            AbstractPlayer p=room(78326,1);
            give(p,ORANGE_PELLETS).atTurnStart();
            cards(p.hand,"Strike_R","Defend_R","Inflame");
            bottle(p,0,SPEED_POTION);
            bottle(p,1,STEROID_POTION);
            State s=capture();
            step(s,Move.drink(0,-1));
            step(s,Move.drink(1,-1));
            step(s,Move.play(0,0));
            step(s,Move.play(0,-1));
            step(s,Move.play(0,-1));
            step(s,Move.END_TURN);
        });
    }

    private static void queues() {
        test("Combo.buffer",()->{
            AbstractPlayer p=room(78331,1);
            p.powers.add(new BufferPower(p,1));
            give(p,TUNGSTEN_ROD);
            give(p,BLUE_CANDLE);
            cards(p.hand,"Injury","Strike_R");
            step(capture(),Move.play(0,-1));
        });
        test("Combo.immune",()->{
            AbstractPlayer p=room(78332,1);
            give(p,CHAMPIONS_BELT);
            enemy(0).powers.add(new ArtifactPower(enemy(0),1));
            bottle(p,0,FEAR_POTION);
            step(capture(),Move.drink(0,0));
        });
        test("Combo.delayedExhaust",()->{
            AbstractPlayer p=room(78333,1);
            p.powers.add(new FeelNoPainPower(p,3));
            p.powers.add(new DarkEmbracePower(p,1));
            give(p,DEAD_BRANCH);
            give(p,CHARONS_ASHES);
            bottle(p,0,ELIXIR);
            step(capture(),Move.drink(0,-1,3));
        });
        test("Combo.discard",()->{
            AbstractPlayer p=room(78334,2);
            cards(p.hand,"Tactician","Reflex","Defend_R","Strike_R");
            give(p,HOVERING_KITE);
            give(p,TOUGH_BANDAGES);
            give(p,TINGSHA);
            bottle(p,0,GAMBLERS_BREW);
            step(capture(),Move.drink(0,-1,2));
        });
        test("Combo.double",()->{
            AbstractPlayer p=room(78335,2);
            give(p,NECRONOMICON).atTurnStart();
            give(p,INK_BOTTLE,8);
            give(p,KUNAI,0);
            bottle(p,0,DUPLICATION_POTION);
            State s=capture();
            step(s,Move.drink(0,-1));
            step(s,Move.play(2,0));
        });
        for(int i=0;i<4;i++) {
            final int seed=78336+i;
            test("Combo.mummified."+seed,()->{
                AbstractPlayer p=room(seed,1);
                cards(p.hand,"Inflame","Strike_R");
                give(p,INK_BOTTLE,9);
                give(p,MUMMIFIED_HAND);
                step(capture(),Move.play(0,-1));
            });
        }
        test("Combo.fairyAndTail",()->{
            AbstractPlayer p=room(78341,1);
            cards(p.hand,"Bloodletting");
            p.currentHealth=1;
            p.isBloodied=true;
            give(p,LIZARD_TAIL,-1);
            give(p,TOY_ORNITHOPTER);
            give(p,MAGIC_FLOWER);
            bottle(p,0,FAIRY_POTION);
            step(capture(),Move.play(0,-1));
        });
    }

    private static void chaos(int seed) {
        AbstractPlayer p=room(seed,2);
        enemy(0).currentHealth=1;
        cards(p.drawPile,"Strike_R","Bash","Strike_R");
        bottle(p,0,DISTILLED_CHAOS_POTION);
        step(capture(),Move.drink(0,-1));
    }
}
