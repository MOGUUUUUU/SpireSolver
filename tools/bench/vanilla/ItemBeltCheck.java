package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.powers.ArtifactPower;
import com.megacrit.cardcrawl.powers.DarkEmbracePower;
import com.megacrit.cardcrawl.powers.FeelNoPainPower;
import com.megacrit.cardcrawl.random.Random;
import java.util.ArrayList;
import java.util.Arrays;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import static sts1solver.fast.vanilla.ItemIndex.Potion.*;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import static sts1solver.search.ItemCheck.*;

/** Consecutive uses on a physical belt. Never reconstruct the belt or the
 * generator from a native result in the middle of a test. */
final class ItemBeltCheck {
    private ItemBeltCheck() {}

    static void run() {
        for(boolean bark:new boolean[]{false,true}) {
            for(int slot=0;slot<3;slot++) {
                final int index=slot;
                test("Belt.generatedFairy."+slot+"."+bark,()->generatedFairy(index,bark));
                test("Belt.refill."+slot+"."+bark,()->refill(index,bark));
            }
            for(boolean sozu:new boolean[]{false,true}) for(int i=0;i<4;i++) {
                int seed=80200+i;
                test("Belt.duplicate."+seed+"."+bark+"."+sozu,()->duplicate(seed,bark,sozu));
            }
            test("Belt.targets."+bark,()->targets(bark));
            test("Belt.memories."+bark,()->memories(bark));
            test("Belt.forge."+bark,()->forge(bark));
            test("Belt.chaosHeal."+bark,()->chaosHeal(bark));
            test("Belt.chaosX."+bark,()->chaosX(bark));
            test("Belt.chaosTime."+bark,()->chaosTime(bark));
            test("Belt.fairyDisabled."+bark,()->bloom(bark));
            for(boolean ancientFirst:new boolean[]{true,false}) for(boolean dex:new boolean[]{true,false})
                test("Belt.artifact."+bark+"."+ancientFirst+"."+dex,()->artifact(bark,ancientFirst,dex));
        }
        for(int n:new int[]{1,3,6,10}) {
            test("Belt.elixir."+n,()->elixir(n));
            test("Belt.gamble."+n,()->gamble(n));
        }
        for(boolean pain:new boolean[]{false,true}) for(boolean bloom:new boolean[]{false,true})
            test("Belt.triple."+pain+"."+bloom,()->triple(pain,bloom));
    }

    static AbstractPlayer tripleRoot(boolean pain,boolean bloom) {
        AbstractPlayer p=room(81905,1);
        p.currentHealth=pain?2:1; p.maxHealth=8; p.isBloodied=true;
        enemy(0).currentHealth=42;
        give(p,POTION_BELT).onEquip(); give(p,LIZARD_TAIL);
        give(p,MUMMIFIED_HAND);
        if(bloom) give(p,MARK_OF_THE_BLOOM);
        bottle(p,1,FAIRY_POTION); bottle(p,4,FAIRY_POTION);
        cards(p.drawPile); cards(p.discardPile);
        cards(p.hand,"Bloodletting","Bloodletting","Bloodletting","Skewer");
        if(pain) p.hand.addToTop(com.megacrit.cardcrawl.helpers.CardLibrary.getCopy("Pain"));
        com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount=0;
        return p;
    }

    private static void triple(boolean pain,boolean bloom) {
        tripleRoot(pain,bloom);
        State s=capture();
        for(int i=0;i<3 && !s.ended;i++) {
            step(s,Move.play(0,-1));
            if(i==0 && !bloom) require(s.potions[1]==null && s.potions[4]!=null,"Fairy order");
        }
        if(bloom) {
            require(s.ended && s.player.hp==0 && s.potions[1]!=null && s.potions[4]!=null &&
                    s.counter(LIZARD_TAIL.id)==-1,"Bloom must suppress revival");
            return;
        }
        require(s.potions[1]==null && s.potions[4]==null && s.counter(LIZARD_TAIL.id)==-2,
                "expected both Fairies and Tail");
        step(s,Move.play(0,0));
        require(s.won() && s.player.hp==(pain?3:4),"unexpected final HP "+s.player.hp);
    }

    /** Choose a controlled input stream, then let both implementations do
     * their own rarity roll, rejection sampling and placement. */
    static void pool(boolean rare) {
        PotionHelper.potions=new ArrayList<>(Arrays.asList(FIRE_POTION.id,REGEN_POTION.id,FAIRY_POTION.id));
        long seed=600;
        int high=PotionHelper.POTION_COMMON_CHANCE+PotionHelper.POTION_UNCOMMON_CHANCE;
        while(true) {
            int n=new Random(seed).random(99);
            if(rare?n>=high:n<PotionHelper.POTION_COMMON_CHANCE) break;
            seed++;
        }
        AbstractDungeon.potionRng=new Random(seed);
    }

    private static void generatedFairy(int open,boolean bark) {
        AbstractPlayer p=room(80100+open,1);
        p.currentHealth=1; p.isBloodied=true;
        cards(p.hand,"Venomology","Bloodletting","Defend_R");
        if(bark) give(p,SACRED_BARK);
        give(p,LIZARD_TAIL,-1); give(p,MAGIC_FLOWER);
        for(int i=0;i<3;i++) if(i!=open) bottle(p,i,i==(open+1)%3?FAIRY_POTION:FIRE_POTION);
        pool(true);
        State s=capture();
        step(s,Move.play(0,-1));
        require(FAIRY_POTION.id.equals(s.potions[open]),"missing generated fairy");
        step(s,Move.play(0,-1));
        require(s.potions[Math.min(open,(open+1)%3)]==null && s.counter(LIZARD_TAIL.id)==-1,
                "wrong automatic slot");
        require(s.player.hp==(bark?72:36),"generated potency");
    }

    private static void refill(int slot,boolean bark) {
        AbstractPlayer p=room(80110+slot,2);
        if(bark) give(p,SACRED_BARK);
        give(p,TOY_ORNITHOPTER); give(p,MAGIC_FLOWER);
        for(int i=0;i<3;i++) bottle(p,i,i==slot?ENTROPIC_BREW:FIRE_POTION);
        pool(false);
        State s=capture();
        step(s,Move.drink(slot,-1));
        require(FIRE_POTION.id.equals(s.potions[slot]),"replacement went into the wrong slot");
        step(s,Move.drink(slot,1));
        step(s,Move.drink((slot+1)%3,0));
        step(s,Move.drink((slot+2)%3,1));
    }

    private static void duplicate(int seed,boolean bark,boolean sozu) {
        AbstractPlayer p=room(seed,1);
        cards(p.hand,"Venomology","Venomology","Defend_R");
        if(bark) give(p,SACRED_BARK);
        if(sozu) give(p,SOZU);
        give(p,INK_BOTTLE,9); give(p,STRANGE_SPOON);
        bottle(p,0,DUPLICATION_POTION);
        bottle(p,2,ANCIENT_POTION);
        State s=capture();
        step(s,Move.drink(0,-1));
        step(s,Move.play(0,-1));
        step(s,Move.drink(2,-1));
        step(s,Move.play(0,-1));
        for(int i=0;i<3;i++) require((s.potions[i]==null)==sozu,"wrong alchemy occupancy");
    }

    private static void targets(boolean bark) {
        AbstractPlayer p=room(80120,3);
        enemy(0).powers.add(new ArtifactPower(enemy(0),1));
        enemy(1).currentHealth=12;
        if(bark) give(p,SACRED_BARK);
        give(p,CHAMPIONS_BELT); give(p,SNECKO_SKULL); give(p,THE_SPECIMEN); give(p,GREMLIN_HORN);
        bottle(p,0,FEAR_POTION); bottle(p,1,FIRE_POTION); bottle(p,2,POISON_POTION);
        State s=capture();
        step(s,Move.drink(2,1));
        step(s,Move.drink(0,2));
        step(s,Move.drink(1,1));
        step(s,Move.END_TURN);
    }

    private static void memories(boolean bark) {
        AbstractPlayer p=room(80121,1);
        cards(p.hand,"Searing Blow","Inflame","Strike_R");
        cards(p.discardPile,"Searing Blow","Strike_R","Searing Blow","Defend_R");
        p.discardPile.group.get(2).upgrade();
        if(bark) give(p,SACRED_BARK);
        give(p,WRIST_BLADE); give(p,WARPED_TONGS);
        bottle(p,0,LIQUID_MEMORIES); bottle(p,1,BLESSING_OF_THE_FORGE); bottle(p,2,SNECKO_OIL);
        State s=capture();
        step(s,Move.drink(0,-1,2));
        step(s,Move.drink(1,-1));
        step(s,Move.play(3,0));
        step(s,Move.drink(2,-1));
        step(s,Move.END_TURN);
    }

    private static void forge(boolean bark) {
        AbstractPlayer p=room(80122,1);
        cards(p.hand,"Searing Blow","Bash","Searing Blow","Wound");
        if(bark) give(p,SACRED_BARK);
        give(p,MUMMIFIED_HAND); give(p,ICE_CREAM);
        bottle(p,0,BOTTLED_MIRACLE); bottle(p,1,BLESSING_OF_THE_FORGE); bottle(p,2,BLESSING_OF_THE_FORGE);
        State s=capture();
        step(s,Move.drink(0,-1));
        step(s,Move.drink(2,-1));
        step(s,Move.drink(1,-1));
        step(s,Move.play(4,-1));
        step(s,Move.play(2,0));
        step(s,Move.END_TURN);
    }

    private static void chaosHeal(boolean bark) {
        AbstractPlayer p=room(80123,1);
        p.currentHealth=p.maxHealth-1;
        cards(p.drawPile,"Strike_R","Defend_R","Strike_R","Defend_R","Strike_R","Hemokinesis");
        if(bark) give(p,SACRED_BARK);
        give(p,TOY_ORNITHOPTER);
        bottle(p,0,DISTILLED_CHAOS_POTION);
        step(capture(),Move.drink(0,-1));
    }

    private static void chaosX(boolean bark) {
        AbstractPlayer p=room(80126,2);
        cards(p.drawPile,"Strike_R","Defend_R","Strike_R","Defend_R","Whirlwind","Seeing Red");
        if(bark) give(p,SACRED_BARK);
        give(p,CHEMICAL_X); give(p,NECRONOMICON).atTurnStart();
        bottle(p,0,DISTILLED_CHAOS_POTION);
        step(capture(),Move.drink(0,-1));
    }

    private static void chaosTime(boolean bark) {
        AbstractPlayer p=room(80127,1,0,"beyond.TimeEater");
        if(!enemy(0).hasPower("Time Warp"))
            enemy(0).powers.add(new com.megacrit.cardcrawl.powers.TimeWarpPower(enemy(0)));
        enemy(0).getPower("Time Warp").amount=11;
        cards(p.hand,"Defend_R","Strike_R");
        cards(p.drawPile,"Strike_R","Inflame","Defend_R","Shiv","Bash","Strike_R");
        if(bark) give(p,SACRED_BARK);
        give(p,CHARONS_ASHES);
        bottle(p,0,DISTILLED_CHAOS_POTION);
        State s=capture();
        step(s,Move.drink(0,-1));
        require(s.turn==2 && s.enemies[0].power("Time Warp")==0,"queued cards played past Time Warp");
    }

    private static void artifact(boolean bark,boolean ancientFirst,boolean dex) {
        AbstractPlayer p=room(80125,1,0,"exordium.Cultist");
        if(bark) give(p,SACRED_BARK);
        bottle(p,0,ANCIENT_POTION);
        bottle(p,1,dex?SPEED_POTION:STEROID_POTION);
        State s=capture();
        step(s,Move.drink(ancientFirst?0:1,-1));
        step(s,Move.drink(ancientFirst?1:0,-1));
        require(s.player.has(dex?"DexLoss":"Flex")!=ancientFirst,"wrong pending reduction");
        step(s,Move.END_TURN);
        require(s.player.power("Artifact")== (bark?1:0),"wrong Artifact consumption");
        require(s.player.power(dex?"Dexterity":"Strength")== (bark?10:5),"lost temporary stat");
    }

    private static void bloom(boolean bark) {
        AbstractPlayer p=room(80124,1);
        p.currentHealth=1; p.isBloodied=true;
        cards(p.hand,"Bloodletting");
        if(bark) give(p,SACRED_BARK);
        give(p,LIZARD_TAIL,-1); give(p,MARK_OF_THE_BLOOM); give(p,TOY_ORNITHOPTER);
        bottle(p,0,BLOOD_POTION); bottle(p,2,FAIRY_POTION);
        State s=capture();
        step(s,Move.drink(0,-1));
        step(s,Move.play(0,-1));
        require(s.ended && s.player.hp<=0,"death prevented under Bloom");
    }

    private static void fullHand(AbstractPlayer p) {
        cards(p.hand,"Strike_R","Dazed","Wound","Strike_R","Defend_R","Burn","Flex","Wound","Dazed","Bash");
        cards(p.drawPile,"Defend_R");
    }
    private static void elixir(int n) {
        AbstractPlayer p=room(80130+n,1);
        fullHand(p);
        p.powers.add(new DarkEmbracePower(p,1));
        p.powers.add(new FeelNoPainPower(p,3));
        give(p,DEAD_BRANCH); give(p,CHARONS_ASHES); give(p,SUNDIAL,2); give(p,ABACUS);
        bottle(p,0,ELIXIR);
        step(capture(),Move.drink(0,-1,n));
    }
    private static void gamble(int n) {
        AbstractPlayer p=room(80150+n,1);
        fullHand(p);
        enemy(0).currentHealth=3;
        give(p,TOUGH_BANDAGES); give(p,TINGSHA); give(p,HOVERING_KITE);
        bottle(p,0,GAMBLERS_BREW);
        step(capture(),Move.drink(0,-1,n));
    }
}
