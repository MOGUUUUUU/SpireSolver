package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.powers.AfterImagePower;
import com.megacrit.cardcrawl.powers.ArtifactPower;
import com.megacrit.cardcrawl.powers.BlurPower;
import com.megacrit.cardcrawl.powers.ChokePower;
import com.megacrit.cardcrawl.powers.CombustPower;
import com.megacrit.cardcrawl.powers.ConfusionPower;
import com.megacrit.cardcrawl.powers.CorruptionPower;
import com.megacrit.cardcrawl.powers.DarkEmbracePower;
import com.megacrit.cardcrawl.powers.DoubleDamagePower;
import com.megacrit.cardcrawl.powers.DrawCardNextTurnPower;
import com.megacrit.cardcrawl.powers.EchoPower;
import com.megacrit.cardcrawl.powers.EquilibriumPower;
import com.megacrit.cardcrawl.powers.EvolvePower;
import com.megacrit.cardcrawl.powers.FeelNoPainPower;
import com.megacrit.cardcrawl.powers.FlameBarrierPower;
import com.megacrit.cardcrawl.powers.HeatsinkPower;
import com.megacrit.cardcrawl.powers.JuggernautPower;
import com.megacrit.cardcrawl.powers.MayhemPower;
import com.megacrit.cardcrawl.powers.MetallicizePower;
import com.megacrit.cardcrawl.powers.RegenPower;
import com.megacrit.cardcrawl.powers.RupturePower;
import com.megacrit.cardcrawl.powers.SadisticPower;
import com.megacrit.cardcrawl.powers.ThornsPower;
import com.megacrit.cardcrawl.powers.ThousandCutsPower;
import com.megacrit.cardcrawl.powers.TimeWarpPower;
import com.megacrit.cardcrawl.powers.watcher.BlockReturnPower;
import com.megacrit.cardcrawl.powers.watcher.EstablishmentPower;
import com.megacrit.cardcrawl.powers.watcher.ForesightPower;
import com.megacrit.cardcrawl.powers.watcher.FreeAttackPower;
import com.megacrit.cardcrawl.powers.watcher.LikeWaterPower;
import com.megacrit.cardcrawl.powers.watcher.MentalFortressPower;
import com.megacrit.cardcrawl.powers.watcher.NirvanaPower;
import com.megacrit.cardcrawl.powers.watcher.RushdownPower;
import com.megacrit.cardcrawl.powers.watcher.WaveOfTheHandPower;
import com.megacrit.cardcrawl.powers.watcher.WrathNextTurnPower;
import com.megacrit.cardcrawl.stances.CalmStance;
import com.megacrit.cardcrawl.stances.DivinityStance;
import com.megacrit.cardcrawl.random.Random;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.util.ArrayList;
import java.util.Arrays;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.Combat;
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
        test("Belt.autoplay.chaosConclude",ItemBeltCheck::chaosConclude);
        test("Belt.autoplay.havocTwelve",ItemBeltCheck::havocTwelve);
        test("Belt.autoplay.omniTwelve",ItemBeltCheck::omniTwelve);
        test("Belt.autoplay.chokerHavoc",ItemBeltCheck::chokerHavoc);
        test("Belt.autoplay.chokerChaos",ItemBeltCheck::chokerChaos);
        test("Belt.autoplay.tantrum",ItemBeltCheck::tantrum);
        test("Belt.autoplay.normalityKit",()->normalityGate(false));
        test("Belt.autoplay.normalityCandle",()->normalityGate(true));
        test("Belt.autoplay.swivelEcho",ItemBeltCheck::swivelEcho);
        test("Belt.autoplay.swivelNecro",ItemBeltCheck::swivelNecro);
        test("Belt.autoplay.swivelWrist",ItemBeltCheck::swivelWrist);
        test("Belt.autoplay.nullStrike",()->nullTarget("Strike_R"));
        test("Belt.autoplay.nullSpotWeakness",()->nullTarget("Spot Weakness"));
        test("Belt.ordering.preBurn",()->preBurn(5));
        test("Belt.ordering.preBurnControl",()->preBurn(6));
        test("Belt.ordering.preCodex",ItemBeltCheck::preCodex);
        test("Belt.ordering.likeWater",ItemBeltCheck::likeWater);
        test("Belt.ordering.wave",ItemBeltCheck::wave);
        test("Belt.ordering.blockPotionOrder",ItemBeltCheck::blockPotionOrder);
        test("Belt.ordering.fadeWave",ItemBeltCheck::fadeWave);
        test("Belt.ordering.fadeJuggControl",ItemBeltCheck::fadeJuggControl);
        test("Belt.ordering.divinity",ItemBeltCheck::divinity);
        test("Belt.ordering.fiendLethal",ItemBeltCheck::fiendLethal);
        test("Belt.ordering.unloadLethal",ItemBeltCheck::unloadLethal);
        test("Belt.ordering.elixirLethal",ItemBeltCheck::elixirLethal);
        test("Belt.ordering.elixirConfusion",ItemBeltCheck::elixirConfusion);
        test("Belt.ordering.sneckoOil",ItemBeltCheck::sneckoOil);
        test("Belt.ordering.regenCombust",ItemBeltCheck::regenCombust);
        test("Belt.ordering.nestedEvolve",ItemBeltCheck::nestedEvolve);
        test("Belt.ordering.voidNunchaku",ItemBeltCheck::voidNunchaku);
        test("Belt.ordering.heatsinks",ItemBeltCheck::heatsinks);
        test("Belt.ordering.chokeInk",ItemBeltCheck::chokeInk);
        test("Belt.ordering.cutsInk",ItemBeltCheck::cutsInk);
        test("Belt.ordering.painRupture",ItemBeltCheck::painRupture);
        test("Belt.ordering.daggerSprayDrill",ItemBeltCheck::daggerSprayDrill);
        test("Belt.ordering.nirvanaThorns",()->nirvanaThorns(false));
        test("Belt.ordering.nirvanaEmpty",()->nirvanaThorns(true));
        test("Belt.ordering.transmuteChaos",ItemBeltCheck::transmuteChaos);
        test("Belt.ordering.transmuteInk",ItemBeltCheck::transmuteInk);
        test("Belt.state.vault",()->vaultPowers(0));
        test("Belt.state.vaultBlock",()->vaultPowers(15));
        test("Belt.state.equilibrium",ItemBeltCheck::equilibriumEstablishment);
        test("Belt.state.pyramidControl",ItemBeltCheck::pyramidControl);
        test("Belt.state.hologramFull",ItemBeltCheck::hologramFull);
        test("Belt.state.exhume",()->exhumeCorruption(false));
        test("Belt.state.exhumeGrid",()->exhumeCorruption(true));
        test("Belt.state.oilCorruption",ItemBeltCheck::oilCorruption);
        test("Belt.state.transmutation",ItemBeltCheck::transmutationCorruption);
        test("Belt.state.mayhem",ItemBeltCheck::mayhemEvolve);
        test("Belt.state.mayhemConfusion",ItemBeltCheck::mayhemConfusion);
        test("Belt.state.tongs",ItemBeltCheck::tongsDrawNextTurn);
        test("Belt.state.foresight",ItemBeltCheck::foresightRushdown);
        test("Belt.state.meditateFull",ItemBeltCheck::meditateFull);
        test("Belt.state.codexLiveSkip",ItemBeltCheck::codexLiveSkip);
        test("Belt.state.rewardSingleSpend",ItemBeltCheck::rewardSingleSpend);
        test("Belt.state.gridStrictPool",ItemBeltCheck::gridStrictPool);
        test("Belt.state.endTurnQueueFailure",ItemBeltCheck::endTurnQueueFailure);
        for(int i=0;i<2;i++) {
            final int variant=i;
            test("Belt.ordering.juggLightning."+i,()->juggLightning(variant));
        }
        test("Belt.ordering.skewerCuts",()->xCuts(true));
        test("Belt.ordering.whirlwindCuts",()->xCuts(false));
        for(int i=0;i<2;i++) {
            final int variant=i;
            test("Belt.ordering.cutsJuggernaut."+i,()->cutsJuggernaut(variant));
        }
        test("Belt.state.oilCorruptionAfford",ItemBeltCheck::oilCorruptionAfford);
        test("Belt.state.heatCorruption",ItemBeltCheck::heatCorruption);
        test("Belt.autoplay.chaosSilentEmbrace",ItemBeltCheck::chaosSilentEmbrace);
        test("Belt.autoplay.chaosSilentLethal",ItemBeltCheck::chaosSilentLethal);
        test("Belt.ordering.elixirHorn",ItemBeltCheck::elixirHorn);
        test("Belt.ordering.oilDeusBranch",ItemBeltCheck::oilDeusBranch);
        test("Belt.state.sadisticZero",ItemBeltCheck::sadisticZero);
        for(int i=0;i<2;i++) {
            final int variant=i;
            test("Belt.state.mayhemFury."+i,()->mayhemFury(variant));
        }
        test("Belt.state.selectionGuards",ItemBeltCheck::selectionGuards);
        test("Belt.ordering.oilDeusHorn",ItemBeltCheck::oilDeusHorn);
        test("Belt.state.oilCorruptionExtra",ItemBeltCheck::oilCorruptionExtra);
        test("Belt.autoplay.chaosVaultBurn",ItemBeltCheck::chaosVaultBurn);
        test("Belt.ordering.hornBranchAttack",ItemBeltCheck::hornBranchAttack);
        test("Belt.state.oilMemoriesCorruption",ItemBeltCheck::oilMemoriesCorruption);
        test("Belt.autoplay.chaosConcludeHorn",ItemBeltCheck::chaosConcludeHorn);
        test("Belt.ordering.deusExhaustOrder",ItemBeltCheck::deusExhaustOrder);
        test("Belt.state.selectionSafety",ItemBeltCheck::selectionSafety);
        test("Belt.state.stasisCorruption",ItemBeltCheck::stasisCorruption);
        test("Belt.ordering.havocDazedBranch",ItemBeltCheck::havocDazedBranch);
        test("Belt.ordering.multiDeathStasis",ItemBeltCheck::multiDeathStasis);
        test("Belt.ordering.deusDarkEmbraceStasis",ItemBeltCheck::deusDarkEmbraceStasis);
        test("Belt.state.selectionRollbackAndCopies",ItemBeltCheck::selectionRollbackAndCopies);
        test("Belt.state.burstDoubleSurvivor",ItemBeltCheck::burstDoubleSurvivor);
        test("Belt.state.delayedArmamentsNoDuplicate",ItemBeltCheck::delayedArmamentsNoDuplicate);
        test("Belt.state.chipCachePrintEligibility",ItemBeltCheck::chipCachePrintEligibility);
        test("Belt.ordering.swiftAbacusJuggHorn",ItemBeltCheck::swiftAbacusJuggHorn);
        test("Belt.state.masterRealityStasis",ItemBeltCheck::masterRealityStasis);
        test("Belt.state.masterRealityStasisFullAndRepeat",ItemBeltCheck::masterRealityStasisFullAndRepeat);
        test("Belt.ordering.explicitShuffleAbacusMelange",ItemBeltCheck::explicitShuffleAbacusMelange);
        test("Belt.ordering.firePotionCorpseStasisHorn",ItemBeltCheck::firePotionCorpseStasisHorn);
        test("Belt.ordering.firePotionReptoHorn",ItemBeltCheck::firePotionReptoHorn);
        test("Belt.ordering.swiftReptoDelayedFinish",ItemBeltCheck::swiftReptoDelayedFinish);
        test("Belt.ordering.reptoPostCombatClear",ItemBeltCheck::reptoPostCombatClear);
        test("Belt.state.stasisOverflowSingleUpgrade",ItemBeltCheck::stasisOverflowSingleUpgrade);
        test("Belt.state.foresightEmptyAndMelange",ItemBeltCheck::foresightEmptyAndMelange);
        test("Belt.state.delayedToolboxBinder",ItemBeltCheck::delayedToolboxBinder);
        test("Belt.state.malformedSelectionEdges",ItemBeltCheck::malformedSelectionEdges);
        test("Belt.state.foresightBlasphemyAndHourglass",ItemBeltCheck::foresightBlasphemyAndHourglass);
        for(String action:new String[]{"Fear","Bash","Beam Cell","Terror","Trip","Uppercut","PoisonDrill","WeakDrill"})
            test("Belt.ordering.championsBelt."+action,()->championsBeltHorn(action));
        for(int hp:new int[]{3,15}) for(boolean drill:new boolean[]{false,true})
            test("Belt.ordering.shockwave."+hp+"."+drill,()->shockwaveHorn(hp,drill));
        for(boolean scry:new boolean[]{false,true}) for(String protection:new String[]{"Ghostly","Tail","Fairy","None"})
            test("Belt.ordering.hourglass."+protection+"."+scry,()->hourglassDeath(protection,scry,Burner.NONE));
        for(Burner burner:Burner.values()) for(String protection:new String[]{"None","Tail","Fairy","TailFairy"}) {
            if(burner==Burner.NONE && !protection.equals("TailFairy")) continue; // covered above
            test("Belt.ordering.incense."+burner+"."+protection,()->hourglassDeath(protection,false,burner));
        }
        test("Belt.ordering.inkSprayAndFeedHorn",ItemBeltCheck::inkSprayAndFeedHorn);
        test("Belt.ordering.poisonSadisticSpecimenAndScry",ItemBeltCheck::poisonSadisticSpecimenAndScry);
        test("Belt.ordering.cubeEndPowersAndWhirlwindLeader",ItemBeltCheck::cubeEndPowersAndWhirlwindLeader);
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

    private static void chaosConclude() {
        AbstractPlayer p=room(80301,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Defend_R","Strike_R","Conclude");
        bottle(p,0,DISTILLED_CHAOS_POTION);
        State s=capture();
        step(s,Move.drink(0,-1));
        require(s.hand.n==3,"Conclude must silently dispose remaining queued cards");
    }

    private static void havocTwelve() {
        AbstractPlayer p=room(80302,1,0,"beyond.TimeEater");
        AbstractMonster m=enemy(0);
        if(!m.hasPower("Time Warp")) m.powers.add(new TimeWarpPower(m));
        m.getPower("Time Warp").amount=11;
        cards(p.hand,"Havoc"); cards(p.discardPile);
        cards(p.drawPile,"Defend_R","Strike_R");
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.exhaust.n==1,"Havoc top-queued reservation must exhaust on Time Warp");
    }

    private static void omniTwelve() {
        AbstractPlayer p=room(80303,1,0,"beyond.TimeEater");
        AbstractMonster m=enemy(0);
        if(!m.hasPower("Time Warp")) m.powers.add(new TimeWarpPower(m));
        m.getPower("Time Warp").amount=11;
        cards(p.hand,"Omniscience"); cards(p.discardPile);
        cards(p.drawPile,"Defend_R","Strike_R");
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.playedCombat==3,"Omniscience bottom-queued copies must still play after Time Warp");
    }

    private static void chokerHavoc() {
        AbstractPlayer p=room(80304,1);
        cards(p.hand,"Havoc"); cards(p.discardPile);
        cards(p.drawPile,"Wound");
        give(p,VELVET_CHOKER,5); give(p,MEDICAL_KIT);
        p.powers.add(new AfterImagePower(p,1));
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.exhaust.n==1 && s.player.block==1,"Choker must block Medical Kit autoplay without After Image");
    }

    private static void chokerChaos() {
        AbstractPlayer p=room(80305,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Dazed","Wound","Wound");
        give(p,VELVET_CHOKER,6); give(p,MEDICAL_KIT);
        bottle(p,0,DISTILLED_CHAOS_POTION);
        State s=capture();
        step(s,Move.drink(0,-1));
        require(s.exhaust.n==0 && s.discard.n==3,"Failed autoplay must not trigger Medical Kit exhaust");
    }

    private static void tantrum() {
        AbstractPlayer p=room(80306,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Strike_R","Defend_R","Wound","Wound","Tantrum");
        give(p,VELVET_CHOKER,6);
        bottle(p,0,DISTILLED_CHAOS_POTION);
        State s=capture();
        step(s,Move.drink(0,-1));
        require(s.draw.n==3 && s.discard.n==2,"Failed Tantrum autoplay must shuffle back into draw pile");
    }

    private static void normalityGate(boolean curse) {
        AbstractPlayer p=room(curse?80308:80307,1);
        cards(p.hand,curse?"Pain":"Dazed","Normality");
        cards(p.discardPile); cards(p.drawPile);
        give(p,curse?BLUE_CANDLE:MEDICAL_KIT);
        for(int i=0;i<3;i++) {
            AbstractCard f=CardLibrary.getCopy("Strike_R");
            AbstractDungeon.actionManager.cardsPlayedThisTurn.add(f);
            AbstractDungeon.actionManager.cardsPlayedThisCombat.add(f);
        }
        boolean fast=new Combat(capture()).canPlay(0,-1);
        boolean nativePlay=p.hand.group.get(0).canUse(p,null);
        require(!fast && !nativePlay,"Normality must block "+(curse?"Blue Candle":"Medical Kit"));
    }

    private static void swivelEcho() {
        AbstractPlayer p=room(80309,1);
        cards(p.hand,"Strike_R"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new FreeAttackPower(p,2));
        p.powers.add(new EchoPower(p,1));
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,0));
        require(s.player.power("FreeAttackPower")==1,"Echo copy must not consume FreeAttackPower");
    }

    private static void swivelNecro() {
        AbstractPlayer p=room(80310,1);
        cards(p.hand,"Carnage"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new FreeAttackPower(p,1));
        give(p,NECRONOMICON).atTurnStart();
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,0));
        require(s.playedCombat==1,"Swivel freeToPlayOnce must suppress Necronomicon");
    }

    private static void swivelWrist() {
        AbstractPlayer p=room(80311,1);
        cards(p.hand,"Strike_R"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new FreeAttackPower(p,1));
        give(p,WRIST_BLADE);
        EnergyPanel.totalCount=5;
        State s=capture();
        int before=s.enemies[0].hp;
        step(s,Move.play(0,0));
        require(before-s.enemies[0].hp==10,"Swivel freeToPlayOnce must trigger Wrist Blade");
    }

    private static void nullTarget(String cardId) {
        AbstractPlayer p=room("Strike_R".equals(cardId)?80312:80313,1,0,"beyond.AwakenedOne");
        AbstractMonster m=enemy(0);
        m.halfDead=true; m.currentHealth=0;
        cards(p.hand,"Havoc","Pain"); cards(p.discardPile);
        cards(p.drawPile,cardId);
        give(p,POCKETWATCH,0); give(p,VELVET_CHOKER,0);
        p.powers.add(new AfterImagePower(p,1));
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.counter(POCKETWATCH.id)==2 && s.counter(VELVET_CHOKER.id)==2,
                "Null-target autoplay must still fire onPlayCard");
    }

    private static void preBurn(int enemyHp) {
        AbstractPlayer p=room(enemyHp==5?80401:80402,1);
        cards(p.hand,"Burn"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new JuggernautPower(p,5));
        p.powers.add(new MetallicizePower(p,1));
        enemy(0).currentHealth=enemyHp;
        AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
        State s=capture();
        s.vars.put("card.skipEnemies",1);
        int hpBefore=s.player.hp;
        step(s,Move.END_TURN);
        if(enemyHp==5) require(s.ended && s.player.hp==hpBefore,"Lethal Juggernaut must prevent Burn");
        else require(!s.ended && s.player.hp==hpBefore-1,"Surviving enemy must let Burn hit");
    }

    private static void preCodex() {
        AbstractPlayer p=room(80403,1);
        cards(p.hand); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new JuggernautPower(p,5));
        give(p,ORICHALCUM); give(p,NILRYS_CODEX);
        enemy(0).currentHealth=5;
        State s=capture();
        int rollsBefore=s.cardRandom.counter();
        step(s,new Move(Move.END,-1,-1,1));
        require(s.ended && s.cardRandom.counter()-rollsBefore>=4,"Nilry's Codex must resolve before Juggernaut kill");
    }

    private static void likeWater() {
        AbstractPlayer p=room(80404,1);
        cards(p.hand,"Burn"); cards(p.discardPile); cards(p.drawPile);
        p.stance=new CalmStance();
        p.powers.add(new LikeWaterPower(p,5));
        p.powers.add(new JuggernautPower(p,5));
        enemy(0).currentHealth=5;
        State s=capture();
        int hpBefore=s.player.hp;
        step(s,Move.END_TURN);
        require(s.ended && s.player.hp==hpBefore,"Like Water pre-end-turn Juggernaut must prevent Burn");
    }

    private static void blockPotionOrder() {
        for(boolean waveFirst:new boolean[]{true,false}) {
            AbstractPlayer p=room(80579,1,0,"exordium.JawWorm","Watcher");
            p.currentHealth=1;
            enemy(0).currentHealth=5;
            cards(p.drawPile);
            cards(p.discardPile);
            EnergyPanel.totalCount=4;
            String first=waveFirst?"WaveOfTheHand":"Juggernaut";
            cards(p.hand,first,waveFirst?"Juggernaut":"WaveOfTheHand","Sadistic Nature");
            bottle(p,0,BLOCK_POTION);
            p.hand.applyPowers();
            State s=capture();
            for(int i=0;i<3;i++) step(s,Move.play(0,-1));
            int before=s.cardRandom.counter();
            step(s,Move.drink(0,-1));
            require(s.won() && s.player.hp==1,first+" first must win at 1 HP");
            require(s.cardRandom.counter()-before==1 && AbstractDungeon.cardRandomRng.counter-before==1,
                    first+" first must roll Juggernaut once before lethal Sadistic Nature");
        }
    }

    private static void wave() {
        AbstractPlayer p=room(80405,1);
        AbstractMonster m=enemy(0);
        cards(p.hand,"Bash"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new WaveOfTheHandPower(p,2));
        m.powers.add(new BlockReturnPower(m,2));
        m.powers.add(new ArtifactPower(m,1));
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,0));
        require(s.enemies[0].power("Weakened")==2 && !s.enemies[0].has("Vulnerable"),
                "Wave Weak must resolve behind Bash Vulnerable");
    }

    private static void fadeWave() {
        AbstractPlayer p=room(80406,1);
        AbstractMonster m=enemy(0);
        cards(p.hand,"Dazed"); cards(p.discardPile); cards(p.drawPile);
        m.currentBlock=10;
        p.powers.add(new FeelNoPainPower(p,3));
        p.powers.add(new WaveOfTheHandPower(p,2));
        p.powers.add(new SadisticPower(p,5));
        State s=capture();
        int hpBefore=s.enemies[0].hp;
        step(s,Move.END_TURN);
        require(s.enemies[0].hp==hpBefore-5,"Fade Wave+Sadistic must hit after enemy block clears");
    }

    private static void fadeJuggControl() {
        AbstractPlayer p=room(80407,1);
        AbstractMonster m=enemy(0);
        cards(p.hand,"Dazed"); cards(p.discardPile); cards(p.drawPile);
        m.currentBlock=10;
        p.powers.add(new FeelNoPainPower(p,3));
        p.powers.add(new JuggernautPower(p,5));
        State s=capture();
        int hpBefore=s.enemies[0].hp;
        step(s,Move.END_TURN);
        require(s.enemies[0].hp==hpBefore-5,"Fade Juggernaut must hit after enemy block clears");
    }

    private static void divinity() {
        AbstractPlayer p=room(80408,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Strike_R","Defend_R","Strike_R","Defend_R","Strike_R","Defend_R");
        p.stance=new DivinityStance();
        p.powers.add(new MentalFortressPower(p,4));
        p.powers.add(new JuggernautPower(p,5));
        p.powers.add(new ConfusionPower(p));
        AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
        State s=capture();
        s.vars.put("card.skipEnemies",1);
        step(s,Move.END_TURN);
        require(s.player.block==4,"Mental Fortress block must apply after opening draw");
    }

    private static void fiendLethal() {
        AbstractPlayer p=room(80409,1);
        cards(p.hand,"Fiend Fire","Strike_R","Strike_R","Strike_R");
        cards(p.discardPile); cards(p.drawPile);
        give(p,CHARONS_ASHES);
        enemy(0).currentHealth=3;
        EnergyPanel.totalCount=5;
        State s=capture();
        int before=s.cardRandom.counter();
        step(s,Move.play(0,0));
        require(s.ended,"Fiend Fire Ashes should kill");
        require(s.cardRandom.counter()-before==1 && AbstractDungeon.cardRandomRng.counter-before==1,
                "Expected 1 cardRandom roll after lethal Ashes");
        require(s.hand.n==2 && p.hand.size()==2 && s.exhaust.n==2 && p.exhaustPile.size()==2,
                "Remaining Fiend Fire exhausts must stop after lethal Ashes");
    }

    private static void unloadLethal() {
        AbstractPlayer p=room(80410,1);
        cards(p.hand,"Unload","Defend_R");
        cards(p.discardPile); cards(p.drawPile);
        enemy(0).currentHealth=3;
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,0));
        require(s.ended,"Unload should kill");
        require(s.hand.n==1 && p.hand.size()==1 && "Defend_R".equals(s.card(s.hand.a[0]).id),
                "Lethal Unload must keep Defend_R in hand");
        require(s.discard.n==p.discardPile.size(),"Terminal discard mismatch on lethal Unload");
    }

    private static void elixirLethal() {
        AbstractPlayer p=room(80411,1);
        cards(p.hand,"Strike_R","Defend_R"); cards(p.discardPile); cards(p.drawPile);
        give(p,CHARONS_ASHES); give(p,DEAD_BRANCH);
        enemy(0).currentHealth=3;
        bottle(p,0,ELIXIR);
        State s=capture();
        int before=s.cardRandom.counter();
        step(s,Move.drink(0,-1,2));
        require(s.ended && s.hand.n==0 && p.hand.size()==0,"Lethal Elixir Ashes must clear Branch creations");
        require(s.cardRandom.counter()-before==2 && AbstractDungeon.cardRandomRng.counter-before==2,
                "Elixir must sample Dead Branch for both exhausted cards before Ashes resolves");
    }

    private static void elixirConfusion() {
        AbstractPlayer p=room(80412,1);
        cards(p.hand,"Strike_R","Defend_R"); cards(p.discardPile);
        cards(p.drawPile,"Strike_R","Bash");
        p.powers.add(new ConfusionPower(p));
        p.powers.add(new DarkEmbracePower(p,1));
        give(p,DEAD_BRANCH);
        bottle(p,0,ELIXIR);
        State s=capture();
        step(s,Move.drink(0,-1,2));
        require(s.hand.n==4,"Elixir must finish both Branch samples before Dark Embrace draws");
    }

    private static void sneckoOil() {
        AbstractPlayer p=room(80413,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Wound");
        p.powers.add(new EvolvePower(p,1));
        give(p,TOY_ORNITHOPTER);
        p.currentHealth=p.maxHealth-10;
        bottle(p,0,SNECKO_OIL);
        State s=capture();
        step(s,Move.drink(0,-1));
        require(s.hand.n==6 && s.card(s.hand.a[5]).cost==1,"Evolve draw must happen after Snecko Oil randomization");
    }

    private static void regenCombust() {
        AbstractPlayer p=room(80414,1);
        cards(p.hand); cards(p.discardPile); cards(p.drawPile);
        p.currentHealth=1;
        p.powers.add(new RegenPower(p,5));
        p.powers.add(new CombustPower(p,1,5));
        AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
        State s=capture();
        s.vars.put("card.skipEnemies",1);
        step(s,Move.END_TURN);
        require(!s.ended && s.player.hp==5,"Regen must heal before Combust HP loss");
    }

    private static void nestedEvolve() {
        AbstractPlayer p=room(80415,1);
        cards(p.hand,"Shrug It Off","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R");
        cards(p.discardPile);
        cards(p.drawPile,"Strike_R","Wound","Wound");
        p.powers.add(new CorruptionPower(p));
        p.powers.add(new EvolvePower(p,1));
        p.hand.group.get(0).modifyCostForCombat(-9);
        give(p,DEAD_BRANCH);
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.hand.n==10 && s.draw.n==1,"Dead Branch card must enter hand before nested Evolve draw");
    }

    private static void voidNunchaku() {
        AbstractPlayer p=room(80416,1);
        cards(p.hand,"Pommel Strike"); cards(p.discardPile);
        cards(p.drawPile,"Void");
        give(p,NUNCHAKU,9);
        EnergyPanel.totalCount=1;
        State s=capture();
        step(s,Move.play(0,0));
        require(s.energy==0,"Void energy loss must run after Nunchaku gain");
    }

    private static void heatsinks() {
        AbstractPlayer p=room(80417,1);
        cards(p.hand,"Evolve"); cards(p.discardPile);
        cards(p.drawPile,"Strike_R","Wound");
        p.powers.add(new HeatsinkPower(p,1));
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.hand.n==1 && s.draw.n==1,"Heatsinks must draw before Evolve is applied");
    }

    private static void chokeInk() {
        AbstractPlayer p=room(80418,1);
        cards(p.hand,"Defend_R"); cards(p.discardPile);
        cards(p.drawPile,"Strike_R");
        enemy(0).powers.add(new ChokePower(enemy(0),1));
        enemy(0).currentHealth=1;
        give(p,INK_BOTTLE,9);
        p.powers.add(new ConfusionPower(p));
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.ended && s.hand.n==1 && p.hand.size()==1,"Ink Bottle must draw before lethal Choke");
    }

    private static void cutsInk() {
        AbstractPlayer p=room(80419,1);
        cards(p.hand,"Defend_R"); cards(p.discardPile);
        cards(p.drawPile,"Strike_R");
        p.powers.add(new ThousandCutsPower(p,1));
        enemy(0).currentHealth=1;
        give(p,INK_BOTTLE,9);
        p.powers.add(new ConfusionPower(p));
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.ended && s.hand.n==1 && p.hand.size()==1,"Ink Bottle must draw before lethal Thousand Cuts");
    }

    private static void painRupture() {
        AbstractPlayer p=room(80420,1);
        cards(p.hand,"Strike_R","Pain"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new RupturePower(p,1));
        EnergyPanel.totalCount=5;
        State s=capture();
        int hpBefore=s.enemies[0].hp;
        step(s,Move.play(0,0));
        require(hpBefore-s.enemies[0].hp==6 && s.player.power("Strength")==1,
                "Pain+Rupture Strength must not boost triggering Strike");
    }

    private static void daggerSprayDrill() {
        AbstractPlayer p=room(80421,1);
        cards(p.hand,"Dagger Spray"); cards(p.discardPile); cards(p.drawPile);
        give(p,HAND_DRILL);
        enemy(0).currentBlock=4;
        EnergyPanel.totalCount=5;
        State s=capture();
        int hpBefore=s.enemies[0].hp;
        step(s,Move.play(0,-1));
        require(hpBefore-s.enemies[0].hp==4 && s.enemies[0].power("Vulnerable")==2,
                "Dagger Spray wave 2 must use cached damage before Hand Drill Vulnerable");
    }

    private static void nirvanaThorns(boolean emptyDraw) {
        AbstractPlayer p=room(emptyDraw?80423:80422,1);
        cards(p.hand,"JustLucky"); cards(p.discardPile);
        if(emptyDraw) cards(p.drawPile); else cards(p.drawPile,"Strike_R");
        p.powers.add(new NirvanaPower(p,3));
        enemy(0).powers.add(new ThornsPower(enemy(0),5));
        EnergyPanel.totalCount=5;
        State s=capture();
        int hpBefore=s.player.hp;
        step(s,Move.play(0,0));
        require(s.player.hp==hpBefore-3 && s.player.block==3,
                "Nirvana block must resolve after Just Lucky Thorns");
    }

    private static void transmuteChaos() {
        AbstractPlayer p=room(80424,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Strike_R","Defend_R","Transmutation","Seeing Red");
        bottle(p,0,DISTILLED_CHAOS_POTION);
        EnergyPanel.totalCount=0;
        State s=capture();
        step(s,Move.drink(0,-1));
        require(s.hand.n==2 && s.energy==2,"Transmutation after Seeing Red must generate 2 cards");
    }

    private static void transmuteInk() {
        AbstractPlayer p=room(80425,1);
        cards(p.hand,"Transmutation","Strike_R","Strike_R","Strike_R","Strike_R",
                "Strike_R","Strike_R","Strike_R","Strike_R","Strike_R");
        cards(p.discardPile); cards(p.drawPile,"Defend_R");
        give(p,INK_BOTTLE,9);
        EnergyPanel.totalCount=1;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.hand.n==10 && "Defend_R".equals(s.card(s.hand.top()).id),
                "Ink Bottle must claim hand space before Transmutation generated card");
    }

    private static void vaultPowers(int block) {
        AbstractPlayer p=room(block==0?80501:80502,1);
        cards(p.hand,"Vault"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new BlurPower(p,1));
        p.powers.add(new FlameBarrierPower(p,4));
        p.powers.add(new DoubleDamagePower(p,1,false));
        p.currentBlock=block;
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.player.power("Blur")==1 && s.player.power("Double Damage")==1 && !s.player.has("Flame Barrier"),
                "Vault must keep Blur/Double Damage and clear Flame Barrier");
        require(s.player.block==block,"Vault with Blur must preserve block");
    }

    private static void equilibriumEstablishment() {
        AbstractPlayer p=room(80503,1);
        cards(p.hand,"Defend_R","SandsOfTime"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new EquilibriumPower(p,1));
        p.powers.add(new EstablishmentPower(p,1));
        AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
        State s=capture();
        s.vars.put("card.skipEnemies",1);
        step(s,Move.END_TURN);
        require(s.card(s.hand.a[0]).cost==0 && s.card(s.hand.a[0]).turnCost==0,
                "Equilibrium must mark non-Ethereal cards retained for Establishment");
    }

    private static void pyramidControl() {
        AbstractPlayer p=room(80504,1);
        cards(p.hand,"Defend_R","SandsOfTime"); cards(p.discardPile); cards(p.drawPile);
        give(p,RUNIC_PYRAMID);
        p.powers.add(new EstablishmentPower(p,1));
        AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
        State s=capture();
        s.vars.put("card.skipEnemies",1);
        step(s,Move.END_TURN);
        require(s.card(s.hand.a[0]).cost==1 && s.card(s.hand.a[0]).turnCost==1,
                "Runic Pyramid must not trigger Establishment on ordinary cards");
    }

    private static void hologramFull() {
        AbstractPlayer p=room(80505,1);
        cards(p.hand,"Hologram","Defend_R","Defend_R","Defend_R","Defend_R",
                "Defend_R","Defend_R","Defend_R","Defend_R","Defend_R");
        cards(p.discardPile,"Anger","Strike_R","Bash"); cards(p.drawPile);
        p.powers.add(new EchoPower(p,1));
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.hand.n==10 && s.discard.n==2 && "Strike_R".equals(s.card(s.discard.a[0]).id),
                "Full-hand Hologram must leave selected card in its original discard slot");
    }

    private static void exhumeCorruption(boolean grid) {
        AbstractPlayer p=room(grid?80507:80506,1);
        cards(p.hand,"Exhume"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new CorruptionPower(p));
        p.powers.add(new ConfusionPower(p));
        p.hand.group.get(0).modifyCostForCombat(-9);
        if(grid) cards(p.exhaustPile,"Impervious","Strike_R");
        else cards(p.exhaustPile,"Impervious");
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.hand.n==1 && s.card(s.hand.a[0]).cost==2 && s.card(s.hand.a[0]).turnCost==0,
                "Exhume under Corruption must only set turnCost=0");
    }

    private static void oilCorruption() {
        AbstractPlayer p=room(80508,1);
        cards(p.hand,"Defend_R","Defend_R","Defend_R","Defend_R"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new CorruptionPower(p));
        for(AbstractCard a:p.hand.group) a.modifyCostForCombat(-9);
        bottle(p,0,SNECKO_OIL);
        EnergyPanel.totalCount=0;
        State s=capture();
        step(s,Move.drink(0,-1));
        boolean anyPositive=false;
        for(int i=0;i<s.hand.n;i++) if(s.card(s.hand.a[i]).cost>0) anyPositive=true;
        require(anyPositive,"Snecko Oil randomized skill costs must not be erased at decision end");
    }

    private static void transmutationCorruption() {
        AbstractPlayer p=room(80509,1);
        cards(p.hand,"Transmutation"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new CorruptionPower(p));
        EnergyPanel.totalCount=2;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.energy==0 && s.hand.n==2,"Manual X-cost skill under Corruption must still spend energy");
    }

    private static void mayhemEvolve() {
        AbstractPlayer p=room(80510,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Defend_R","Strike_R","Wound","Wound","Wound","Wound","Wound");
        p.powers.add(new MayhemPower(p,1));
        p.powers.add(new EvolvePower(p,1));
        AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
        State s=capture();
        s.vars.put("card.skipEnemies",1);
        step(s,Move.END_TURN);
        require(s.played==1 && s.hand.n==6 && "Defend_R".equals(s.card(s.hand.a[5]).id),
                "Mayhem must reserve top card before opening Evolve draws");
    }

    private static void mayhemConfusion() {
        AbstractPlayer p=room(80511,1);
        cards(p.hand,"Evolve"); cards(p.discardPile);
        cards(p.drawPile,"Strike_R","Defend_R","Strike_R","Defend_R","Strike_R","Strike_R","Defend_R");
        p.powers.add(new MayhemPower(p,1));
        p.powers.add(new ConfusionPower(p));
        State s=capture();
        step(s,Move.END_TURN);
        require(s.hand.n==5,"Mayhem target roll must precede opening Confusion rolls");
    }

    private static void tongsDrawNextTurn() {
        AbstractPlayer p=room(80512,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Defend_R","Strike_R","Wound","Wound","Wound","Wound","Wound");
        give(p,WARPED_TONGS);
        p.powers.add(new DrawCardNextTurnPower(p,2));
        AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
        State s=capture();
        s.vars.put("card.skipEnemies",1);
        step(s,Move.END_TURN);
        require(s.hand.n==7 && !s.card(s.hand.a[5]).upgraded && !s.card(s.hand.a[6]).upgraded,
                "Warped Tongs must run before DrawCardNextTurnPower");
    }

    private static void foresightRushdown() {
        AbstractPlayer p=room(80513,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Strike_R","Defend_R","Bash","Strike_G","Defend_G","Strike_B","Defend_B");
        p.powers.add(new ForesightPower(p,3));
        p.powers.add(new RushdownPower(p,2));
        p.powers.add(new WrathNextTurnPower(p));
        AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
        State s=capture();
        s.vars.put("card.skipEnemies",1);
        step(s,Move.END_TURN);
        require(s.hand.n==7,"Rushdown from WrathNextTurnPower must draw after Foresight and opening draw");
    }

    private static void meditateFull() {
        AbstractPlayer p=room(80514,1);
        cards(p.hand,"Meditate","Defend_R","Defend_R","Defend_R","Defend_R",
                "Defend_R","Defend_R","Defend_R","Defend_R","Defend_R");
        p.hand.group.get(0).upgrade();
        cards(p.discardPile,"Anger","Bash");
        cards(p.drawPile,"Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R");
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.discard.n>=1 && s.card(s.discard.a[0]).retain,
                "Meditate+ auto-pick must mark overflow discard card retain=true");
    }

    private static void codexLiveSkip() {
        AbstractPlayer p=room(80515,1);
        cards(p.hand); cards(p.discardPile); cards(p.drawPile,"Defend_R");
        give(p,ORICHALCUM); give(p,NILRYS_CODEX);
        p.powers.add(new JuggernautPower(p,5));
        enemy(0).currentHealth=5;
        Driver.begin();
        try {
            Driver.endTurn();
            require(Driver.selectionKind()==Driver.SelectionKind.REWARD,"Expected Nilry's Codex reward screen");
            require(!Driver.resolveSelectionLive("NotOffered"),"Stale reward pick must be refused");
            require(Driver.selectionKind()==Driver.SelectionKind.REWARD,"Refused pick must not close screen");
            require(Driver.resolveSelectionLiveEmpty("REWARD"),"Nilry's Codex live skip must succeed");
            require(Driver.selectionKind()==Driver.SelectionKind.NONE,"Codex live skip must close screen");
        } finally {
            Driver.end();
        }
        // Control: non-skippable Discovery must still refuse empty skip.
        p=room(80516,1);
        cards(p.hand,"Discovery"); cards(p.discardPile); cards(p.drawPile);
        EnergyPanel.totalCount=5;
        Driver.begin();
        try {
            Legal.applyOrRefuse(VanillaCheck.action(Move.play(0,-1)));
            Driver.settleForReplay(12);
            require(Driver.selectionKind()==Driver.SelectionKind.REWARD,"Expected Discovery reward screen");
            require(!Driver.resolveSelectionLiveEmpty("REWARD"),"Non-skippable Discovery must refuse live skip");
            require(Driver.selectionKind()==Driver.SelectionKind.REWARD,"Refused Discovery skip must keep screen open");
        } finally {
            Driver.end();
        }
    }

    private static void rewardSingleSpend() {
        AbstractPlayer p=room(80517,1);
        cards(p.hand,"Discovery"); cards(p.discardPile); cards(p.drawPile);
        EnergyPanel.totalCount=5;
        Driver.begin();
        try {
            Action actual=VanillaCheck.action(Move.play(0,-1));
            Legal.applyOrRefuse(actual);
            Driver.settleForReplay(12);
            require(Driver.selectionKind()==Driver.SelectionKind.REWARD,"Expected Discovery reward screen");
            AbstractCard offered=Driver.selectionCandidates().get(0);
            String id=offered.cardID;
            require(!Driver.resolveSelectionLive("NotOffered,"+id),
                    "Single-choice reward must reject comma-separated fallback list");
            require(Driver.selectionKind()==Driver.SelectionKind.REWARD,
                    "Rejected multi-ID reward must keep screen open");
            Action a=actual.withChoice(id,id,"","","REWARD");
            Class<?> gp=sts1solver.Gameplay.class;
            java.lang.reflect.Field pending=gp.getDeclaredField("pending");
            java.lang.reflect.Field auto=gp.getDeclaredField("automation");
            java.lang.reflect.Field stamp=gp.getDeclaredField("selectionOpenAt");
            pending.setAccessible(true); auto.setAccessible(true); stamp.setAccessible(true);
            java.lang.reflect.Method plan=gp.getDeclaredMethod("planPendingChoice",Action.class);
            java.lang.reflect.Method clear=gp.getDeclaredMethod("clearPendingChoice");
            java.lang.reflect.Method poll=gp.getDeclaredMethod("pollPending");
            java.lang.reflect.Method count=gp.getDeclaredMethod("choiceScreenCount");
            java.lang.reflect.Method submitted=auto.get(null).getClass().getDeclaredMethod("submitted");
            plan.setAccessible(true); clear.setAccessible(true); poll.setAccessible(true);
            count.setAccessible(true); submitted.setAccessible(true);
            try {
                pending.set(null,new Solver.Step(a,"",1,48,0,5,new int[]{180},new int[]{180},new String[]{"JawWorm"}));
                plan.invoke(null,a);
                submitted.invoke(auto.get(null));
                stamp.setLong(null,1L);
                poll.invoke(null);
                require(Driver.selectionKind()==Driver.SelectionKind.NONE,
                        "First planned reward screen must be answered");
                require(((Integer)count.invoke(null)).intValue()==0,
                        "Single planned reward answer must be consumed");
                ArrayList<AbstractCard> offer2=new ArrayList<>();
                offer2.add(offered.makeCopy());
                offer2.add(CardLibrary.getCopy("Strike_R"));
                offer2.add(CardLibrary.getCopy("Bash"));
                AbstractDungeon.cardRewardScreen.discoveryCard=null;
                AbstractDungeon.cardRewardScreen.customCombatOpen(offer2,"",false);
                stamp.setLong(null,1L);
                poll.invoke(null);
                require(Driver.selectionKind()==Driver.SelectionKind.REWARD,
                        "Second unrecorded reward screen must be refused instead of re-spending first answer");
                require(AbstractDungeon.cardRewardScreen.discoveryCard==null,
                        "Refused second reward screen must not select a card");
            } finally {
                pending.set(null,null);
                clear.invoke(null);
            }
        } catch(Exception e) {
            throw new RuntimeException(e);
        } finally {
            Driver.end();
        }
    }

    private static void gridStrictPool() {
        AbstractPlayer p=room(80518,1);
        cards(p.hand,"Meditate");
        p.hand.group.get(0).upgrade();
        cards(p.discardPile,"Bash","Anger","Strike_R");
        cards(p.drawPile);
        EnergyPanel.totalCount=5;
        Driver.begin();
        try {
            Legal.applyOrRefuse(VanillaCheck.action(Move.play(0,-1)));
            Driver.settleForReplay(12);
            require(Driver.selectionKind()==Driver.SelectionKind.GRID,"Expected Meditate+ grid screen");
            java.util.List<AbstractCard> offer=Driver.selectionCandidates();
            AbstractCard first=offer.get(0), second=offer.get(1);
            AbstractCard foreign=CardLibrary.getCopy("Defend_R");
            require(!Driver.resolveSelection(Arrays.asList(first,foreign),java.util.Collections.<AbstractCard>emptyList()),
                    "Mandatory grid must reject a foreign card");
            require(Driver.selectionKind()==Driver.SelectionKind.GRID
                    && AbstractDungeon.gridSelectScreen.selectedCards.isEmpty(),
                    "Rejected foreign grid selection must not mutate screen");
            require(!Driver.resolveSelection(Arrays.asList(first,first),java.util.Collections.<AbstractCard>emptyList()),
                    "Mandatory grid must reject a repeated card");
            require(Driver.selectionKind()==Driver.SelectionKind.GRID
                    && AbstractDungeon.gridSelectScreen.selectedCards.isEmpty(),
                    "Rejected duplicate grid selection must not mutate screen");
            require(Driver.resolveSelection(Arrays.asList(first,second),java.util.Collections.<AbstractCard>emptyList()),
                    "Valid distinct grid selection must succeed");
            require(Driver.selectionKind()==Driver.SelectionKind.NONE,
                    "Valid grid selection must close screen");
        } finally {
            Driver.end();
        }
    }

    private static void endTurnQueueFailure() {
        AbstractPlayer p=room(80519,1);
        cards(p.hand); cards(p.discardPile); cards(p.drawPile);
        Driver.begin();
        try {
            AbstractDungeon.actionManager.addToBottom(new com.megacrit.cardcrawl.actions.AbstractGameAction() {
                public void update() { throw new IllegalStateException("review fault"); }
            });
            boolean threw=false;
            try {
                Legal.applyOrRefuse(VanillaCheck.action(Move.END_TURN));
            } catch(ReplayException expected) {
                threw=true;
            }
            require(threw,"Throwing end-turn action must be refused by Legal.applyOrRefuse");
        } finally {
            Driver.end();
        }
        // Direct Driver.endTurn() check on throwing action.
        p=room(80520,1);
        cards(p.hand); cards(p.discardPile); cards(p.drawPile);
        Driver.begin();
        try {
            AbstractDungeon.actionManager.addToBottom(new com.megacrit.cardcrawl.actions.AbstractGameAction() {
                public void update() { throw new IllegalStateException("review fault direct"); }
            });
            Driver.Drain d=Driver.endTurn();
            require(d.refused && d.timedOut && !d.settled && !d.awaitingSelection,
                    "Throwing end-turn queue must return refused=true, awaitingSelection=false");
        } finally {
            Driver.end();
        }
        // Control: genuine end-turn picker pause (Well-Laid Plans) must still pause without refusal.
        p=room(80521,1);
        cards(p.hand,"Strike_R","Defend_R"); cards(p.discardPile); cards(p.drawPile);
        p.powers.add(new com.megacrit.cardcrawl.powers.RetainCardPower(p,1));
        Driver.begin();
        try {
            Driver.Drain d=Legal.applyOrRefuse(VanillaCheck.action(Move.END_TURN));
            require(d.awaitingSelection && !d.refused,
                    "Genuine end-turn picker pause must return awaitingSelection=true, refused=false");
        } finally {
            Driver.end();
        }
    }

    private static void juggLightning(int variant) {
        AbstractPlayer p=room(80560,2,0,"exordium.JawWorm","Defect");
        cards(p.hand); cards(p.drawPile); cards(p.discardPile);
        p.channelOrb(new com.megacrit.cardcrawl.orbs.Lightning());
        p.powers.add(new JuggernautPower(p,5));
        p.powers.add(new MetallicizePower(p,1));
        enemy(0).currentHealth=variant==0?3:5;
        enemy(1).currentHealth=variant==0?5:3;
        AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
        State s=capture();
        s.vars.put("card.skipEnemies",1);
        step(s,Move.END_TURN);
    }

    private static void xCuts(boolean skewer) {
        AbstractPlayer p=room(skewer?80561:80562,1);
        cards(p.hand,skewer?"Skewer":"Whirlwind");
        cards(p.drawPile); cards(p.discardPile);
        p.currentHealth=3;
        enemy(0).currentHealth=1;
        enemy(0).powers.add(new ThornsPower(enemy(0),3));
        EnergyPanel.totalCount=1;
        p.powers.add(new ThousandCutsPower(p,1));
        State s=capture();
        step(s,Move.play(0,skewer?0:-1));
        require(s.ended && s.player.hp==3,"Thousand Cuts must kill before X-action hits Thorns");
    }

    private static void cutsJuggernaut(int variant) {
        AbstractPlayer p=room(80563+variant,1);
        cards(p.hand,"Defend_R"); cards(p.drawPile,"Strike_R"); cards(p.discardPile);
        enemy(0).currentHealth=1;
        p.powers.add(new ThousandCutsPower(p,1));
        p.powers.add(new JuggernautPower(p,5));
        give(p,INK_BOTTLE,variant==0?9:8);
        EnergyPanel.totalCount=5;
        State s=capture();
        int before=s.cardRandom.counter();
        step(s,Move.play(0,-1));
        require(s.ended && s.cardRandom.counter()==before,
                "Thousand Cuts must kill before Juggernaut rolls a random target");
    }

    private static void oilCorruptionAfford() {
        for(int i=0;i<2;i++) {
            AbstractPlayer p=room(80508,1);
            cards(p.hand,"Defend_R","Defend_R","Defend_R","Defend_R");
            cards(p.drawPile); cards(p.discardPile);
            p.powers.add(new CorruptionPower(p));
            for(AbstractCard a:p.hand.group) a.modifyCostForCombat(-9);
            if(i==1) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
            bottle(p,0,SNECKO_OIL);
            EnergyPanel.totalCount=i*5;
            State s=capture();
            step(s,Move.drink(0,-1));
            Combat c=new Combat(s);
            for(int k=0;k<4;k++) {
                boolean fast=c.canPlay(k,-1);
                boolean nativePlay=p.hand.group.get(k).canUse(p,null);
                require(fast==nativePlay,"Corruption affordability mismatch at slot "+k+" energy="+s.energy);
            }
            if(i==1) {
                step(s,Move.play(4,0));
                for(int k=0;k<4;k++)
                    require(s.card(s.hand.a[k]).turnCost==0 && s.card(s.hand.a[k]).cost==0,
                            "Playing Strike must refresh Corruption skill costs in hand");
            }
        }
    }

    private static void heatCorruption() {
        for(int i=0;i<4;i++) {
            AbstractPlayer p=room(80570+i,1);
            cards(p.hand,"Corruption"); cards(p.drawPile,"Defend_R"); cards(p.discardPile);
            p.powers.add(new HeatsinkPower(p,1));
            p.powers.add(new ConfusionPower(p));
            EnergyPanel.totalCount=5;
            step(capture(),Move.play(0,-1));
        }
    }

    private static void chaosSilentEmbrace() {
        AbstractPlayer p=room(80575,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Burn","Seeing Red","Conclude");
        p.powers.add(new DarkEmbracePower(p,2));
        bottle(p,0,DISTILLED_CHAOS_POTION);
        State s=capture();
        step(s,Move.drink(0,-1));
        require(s.player.hp==p.currentHealth,"Silent disposal must queue all UseCardActions before Dark Embrace draws");
    }

    private static void chaosSilentLethal() {
        AbstractPlayer p=room(80576,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Burn","Seeing Red","Conclude");
        give(p,CHARONS_ASHES);
        enemy(0).currentHealth=15;
        bottle(p,0,DISTILLED_CHAOS_POTION);
        State s=capture();
        step(s,Move.drink(0,-1));
        require(s.ended && s.discard.n==2 && p.discardPile.size()==2 && s.exhaust.n==1 && p.exhaustPile.size()==1,
                "Surviving silent UseCardAction must still discard after lethal Ashes: discard="+s.discard.n+"/"+p.discardPile.size());
    }

    private static void elixirHorn() {
        for(int i=0;i<2;i++) {
            AbstractPlayer p=room(80577+i,2);
            cards(p.hand,"Defend_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R");
            cards(p.drawPile,"Strike_R"); cards(p.discardPile);
            give(p,DEAD_BRANCH); give(p,CHARONS_ASHES); give(p,GREMLIN_HORN);
            enemy(0).currentHealth=3;
            enemy(1).currentHealth=i==0?20:6;
            bottle(p,0,ELIXIR);
            State s=capture();
            step(s,Move.drink(0,-1,i+1));
            require(s.hand.n==p.hand.size() && s.discard.n==p.discardPile.size() && s.exhaust.n==p.exhaustPile.size(),
                    "Elixir terminal piles mismatch: hand="+s.hand.n+"/"+p.hand.size());
            if(i==1) require(s.ended && s.hand.n==8,"Lethal Elixir Ashes must skip pending Branch/Horn hand fills");
        }
    }

    private static void oilDeusBranch() {
        AbstractPlayer p=room(80579,1);
        cards(p.hand,"Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R","Strike_R");
        cards(p.drawPile,"Strike_R","DeusExMachina"); cards(p.discardPile);
        give(p,DEAD_BRANCH);
        bottle(p,0,SNECKO_OIL);
        State s=capture();
        step(s,Move.drink(0,-1));
        require("Miracle".equals(s.card(s.hand.a[9]).id),"Miracle must take slot 10 ahead of Dead Branch");
    }

    private static void sadisticZero() {
        AbstractPlayer p=room(80580,1);
        cards(p.hand,"Disarm"); cards(p.drawPile); cards(p.discardPile);
        enemy(0).powers.add(new com.megacrit.cardcrawl.powers.StrengthPower(enemy(0),2));
        enemy(0).currentHealth=5;
        p.powers.add(new SadisticPower(p,5));
        EnergyPanel.totalCount=5;
        State s=capture();
        step(s,Move.play(0,0));
        require(s.ended && s.enemies[0].hp==0,"Sadistic Nature must trigger when Disarm zeroes Strength");
    }

    private static void mayhemFury(int variant) {
        AbstractPlayer p=room(80581+variant,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Defend_R","Defend_R","Strike_R","Wound","Wound","Wound","Wound","Wound","Wound","Wound");
        if(variant==0) p.powers.add(new MayhemPower(p,1));
        p.powers.add(new RushdownPower(p,2));
        p.powers.add(new WrathNextTurnPower(p));
        p.powers.add(new DrawCardNextTurnPower(p,2));
        if(variant==1) p.powers.add(new MayhemPower(p,1));
        AbstractDungeon.getCurrRoom().skipMonsterTurn=true;
        State s=capture();
        s.vars.put("card.skipEnemies",1);
        step(s,Move.END_TURN);
    }

    private static void selectionGuards() {
        for(int i=0;i<6;i++) {
            AbstractPlayer p=room(80590+i,1);
            cards(p.hand,"Discovery"); cards(p.discardPile); cards(p.drawPile);
            EnergyPanel.totalCount=5;
            Driver.begin();
            try {
                Action play=VanillaCheck.action(Move.play(0,-1));
                Legal.applyOrRefuse(play);
                Driver.settleForReplay(12);
                AbstractCard first=Driver.selectionCandidates().get(0);
                String id=first.cardID;
                String ids=i==1||i==2?"NotOffered,"+id:i==4?"NotOffered":i==5?id+",":id;
                String kind=i==0||i==3?"GRID":"REWARD";
                Action action=Action.selection(ids,i==4?first.name:ids,"","",kind);
                if(i<2) {
                    boolean threw=false;
                    try { Legal.applyOrRefuse(action); }
                    catch(ReplayException expected) { threw=true; }
                    require(threw && Driver.selectionKind()==Driver.SelectionKind.REWARD,
                            "Discovery guard "+i+" must refuse and keep REWARD open");
                } else if(i==2) {
                    boolean threw=false;
                    try { Solver.answerForReplay(play.withChoice(ids,ids,"","",kind)); }
                    catch(ReplayException expected) { threw=true; }
                    require(threw && Driver.selectionKind()==Driver.SelectionKind.REWARD,
                            "Discovery replay multi-ID must refuse and keep REWARD open");
                } else {
                    try {
                        Class<?> gp=sts1solver.Gameplay.class;
                        java.lang.reflect.Field stamp=gp.getDeclaredField("selectionOpenAt");
                        stamp.setAccessible(true); stamp.setLong(null,1L);
                        java.lang.reflect.Method submit=gp.getDeclaredMethod("submit",Solver.Step.class);
                        submit.setAccessible(true);
                        boolean accepted=(Boolean)submit.invoke(null,new Solver.Step(action,"",1,48,0,5,
                                new int[]{180},new int[]{180},new String[]{"JawWorm"}));
                        require(!accepted && Driver.selectionKind()==Driver.SelectionKind.REWARD
                                && AbstractDungeon.cardRewardScreen.discoveryCard==null,
                                "Gameplay.submit guard "+i+" must refuse without closing REWARD");
                    } catch(ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                }
            } finally { Driver.end(); }
        }
        for(int i=0;i<2;i++) {
            AbstractPlayer p=room(80596+i,1);
            cards(p.hand,"Meditate"); p.hand.group.get(0).upgrade();
            cards(p.discardPile,"Bash","Anger","Strike_R"); cards(p.drawPile);
            EnergyPanel.totalCount=5;
            Driver.begin();
            try {
                Action play=VanillaCheck.action(Move.play(0,-1));
                Legal.applyOrRefuse(play); Driver.settleForReplay(12);
                String ids="Bash,NotOffered,Anger";
                if(i==0) {
                    boolean accepted=Driver.resolveSelectionLive(ids);
                    require(!accepted && Driver.selectionKind()==Driver.SelectionKind.GRID,
                            "Meditate+ live must refuse partial/invalid IDs");
                } else {
                    boolean threw=false;
                    try { Solver.answerForReplay(play.withChoice(ids,ids,"","","GRID")); }
                    catch(ReplayException expected) { threw=true; }
                    require(threw && Driver.selectionKind()==Driver.SelectionKind.GRID,
                            "Meditate+ replay must refuse partial/invalid IDs");
                }
            } finally { Driver.end(); }
        }
        for(int i=0;i<2;i++) {
            AbstractPlayer p=room(80598+i,1);
            cards(p.hand); cards(p.discardPile); cards(p.drawPile);
            give(p,NILRYS_CODEX);
            Driver.begin();
            try {
                Action end=i==0?Action.endTurn().withChoice("","","","","REWARD"):Action.endTurn();
                Driver.Drain d=Legal.applyOrRefuse(end);
                require(d.awaitingSelection && Driver.selectionKind()==Driver.SelectionKind.REWARD && p.endTurnQueued,
                        "Codex must pause end turn on REWARD");
                AbstractDungeon.actionManager.addToBottom(new com.megacrit.cardcrawl.actions.AbstractGameAction() {
                    public void update() { throw new IllegalStateException("resumed fault"); }
                });
                boolean threw=false;
                try {
                    if(i==0) Solver.answerForReplay(end);
                    else Legal.applyOrRefuse(Action.selection("","","","","REWARD"));
                } catch(ReplayException expected) { threw=true; }
                require(threw && Driver.lastAnswerUnfinished()
                        && Driver.lastRefusal()!=null && Driver.lastRefusal().contains("resumed fault"),
                        "Resumed Codex fault "+i+" must fail with unfinished=true and refusal recorded");
            } finally { Driver.end(); }
        }
    }

    private static void oilDeusHorn() {
        for(int i=0;i<2;i++) {
            AbstractPlayer p=room(80579,2);
            enemy(0).currentHealth=3;
            cards(p.hand);
            for(int j=0;j<8;j++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
            cards(p.discardPile); cards(p.drawPile,"Defend_R","Strike_R","DeusExMachina");
            if(i==0) give(p,DEAD_BRANCH);
            give(p,CHARONS_ASHES); give(p,GREMLIN_HORN);
            bottle(p,0,SNECKO_OIL);
            State s=capture();
            step(s,Move.drink(0,-1));
            require(s.hand.n==10 && "Miracle".equals(s.card(s.hand.a[9]).id) && s.draw.n==1,
                    "oilDeusHorn"+i+" must place Miracle in slot 10 ahead of Gremlin Horn draw");
        }
    }

    private static void oilCorruptionExtra() {
        for(int i=0;i<2;i++) {
            AbstractPlayer p=room(80508,1);
            cards(p.hand,"Defend_R","Defend_R","Defend_R","Defend_R");
            cards(p.discardPile); cards(p.drawPile);
            p.powers.add(new CorruptionPower(p));
            for(AbstractCard a:p.hand.group) a.modifyCostForCombat(-9);
            if(i==0) p.hand.addToTop(CardLibrary.getCopy("Corruption"));
            bottle(p,0,SNECKO_OIL); bottle(p,1,CUNNING_POTION);
            EnergyPanel.totalCount=i==0?5:0;
            State s=capture();
            step(s,Move.drink(0,-1));
            if(i==0) s.energy=EnergyPanel.totalCount=p.hand.group.get(4).costForTurn;
            step(s,i==0?Move.play(4,-1):Move.drink(1,-1));
            boolean fast=new Combat(s).canPlay(2,-1);
            boolean nativePlay=p.hand.group.get(2).canUse(p,null);
            require(fast==nativePlay && fast==(i==1),
                    "oil"+(i==0?"Corr2":"Cunning")+" affordability mismatch: fast="+fast+" native="+nativePlay);
        }
    }

    private static void chaosVaultBurn() {
        AbstractPlayer p=room(80575,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Burn","Strike_R","Vault");
        p.powers.add(new DarkEmbracePower(p,2));
        bottle(p,0,DISTILLED_CHAOS_POTION);
        State s=capture();
        step(s,Move.drink(0,-1));
        require(s.player.hp==46 && p.currentHealth==46,
                "Vault+DarkEmbrace must draw disposed Strike/Burn before end-turn Burn fires: hp="+s.player.hp+"/"+p.currentHealth);
    }

    private static void hornBranchAttack() {
        for(boolean full:new boolean[]{false,true}) {
            AbstractPlayer p=room(80561,2);
            enemy(0).currentHealth=1; enemy(1).currentHealth=5;
            cards(p.hand,"Pummel"); cards(p.discardPile); cards(p.drawPile,"Burn");
            if(full) for(int i=0;i<9;i++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
            p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            give(p,GREMLIN_HORN); give(p,DEAD_BRANCH);
            EnergyPanel.totalCount=5;
            State s=capture();
            step(s,Move.play(0,0));
            require(s.ended && s.enemies[1].hp==0,
                    "Pummel+Horn+Branch full="+full+" must draw Burn before Dead Branch and win");
        }
        for(String id:new String[]{"Shiv","Feed","Strike_R"}) {
            AbstractPlayer p=room(80579,2);
            enemy(0).currentHealth=3;
            cards(p.hand); cards(p.discardPile);
            for(int i=0;i<9;i++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
            p.hand.addToTop(CardLibrary.getCopy(id));
            cards(p.drawPile,"Defend_R");
            give(p,DEAD_BRANCH); give(p,GREMLIN_HORN);
            EnergyPanel.totalCount=5;
            State s=capture();
            step(s,Move.play(9,0));
            require(s.hand.n==10 && "Defend_R".equals(s.card(s.hand.a[9]).id),
                    id+"+Horn+Branch must draw Defend_R into slot 10 ahead of Dead Branch");
        }
    }

    private static void oilMemoriesCorruption() {
        for(boolean grid:new boolean[]{false,true}) {
            AbstractPlayer p=room(80508,1);
            cards(p.hand,"Defend_R","Defend_R","Defend_R","Defend_R");
            p.powers.add(new CorruptionPower(p));
            for(AbstractCard a:p.hand.group) a.modifyCostForCombat(-9);
            cards(p.drawPile,"Strike_R","Strike_R","Strike_R","Strike_R","Strike_R");
            if(grid) cards(p.discardPile,"Bash","Strike_R");
            else cards(p.discardPile,"Bash");
            bottle(p,0,SNECKO_OIL); bottle(p,1,LIQUID_MEMORIES);
            EnergyPanel.totalCount=0;
            State s=capture();
            step(s,Move.drink(0,-1));
            step(s,grid?Move.drink(1,-1,0):Move.drink(1,-1));
            boolean fast=new Combat(s).canPlay(2,-1);
            boolean nativePlay=p.hand.group.get(2).canUse(p,null);
            require(!fast && !nativePlay,
                    "Liquid Memories grid="+grid+" must not refresh Corruption costs in hand");
        }
    }

    private static void chaosConcludeHorn() {
        for(boolean horn:new boolean[]{false,true}) {
            AbstractPlayer p=room(80575,2);
            cards(p.hand); cards(p.discardPile); EnergyPanel.totalCount=5;
            enemy(0).currentHealth=3;
            if(horn) give(p,GREMLIN_HORN);
            cards(p.drawPile,"Burn","LikeWater","Conclude");
            bottle(p,0,DISTILLED_CHAOS_POTION);
            State s=capture();
            step(s,Move.drink(0,-1));
            require(s.player.hp==37 && p.currentHealth==37,
                    "Chaos Conclude+LikeWater+Burn horn="+horn+" expected 37 HP, got "+s.player.hp+"/"+p.currentHealth);
        }
    }

    private static void deusExhaustOrder() {
        // Oil + Branch + Ashes + Horn: Branch schedules Inflame before Ashes triggers Horn.
        AbstractPlayer p=room(80579,2);
        enemy(0).currentHealth=3;
        cards(p.hand,"Strike_R","Strike_R","Strike_R"); cards(p.discardPile);
        cards(p.drawPile,"Defend_R","Defend_R","Defend_R","Defend_R","Strike_R","DeusExMachina");
        give(p,DEAD_BRANCH); give(p,CHARONS_ASHES); give(p,GREMLIN_HORN);
        bottle(p,0,SNECKO_OIL);
        State s=capture();
        step(s,Move.drink(0,-1));
        require(s.hand.n==10 && "Inflame".equals(s.card(s.hand.a[9]).id) && s.draw.n==1,
                "Oil+Branch+Ashes+Horn must place Branch Inflame in slot 10 ahead of Horn draw");

        // Swift + Branch: Miracle is top-queued ahead of Branch's bottom-queued Inflame.
        p=room(80579,1);
        enemy(0).currentHealth=3;
        cards(p.hand); cards(p.discardPile);
        for(int i=0;i<8;i++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
        cards(p.drawPile,"Strike_R","DeusExMachina");
        give(p,DEAD_BRANCH);
        bottle(p,0,SWIFT_POTION);
        s=capture();
        step(s,Move.drink(0,-1));
        require(s.hand.n==10 && "Miracle".equals(s.card(s.hand.a[9]).id),
                "Swift+Branch must place Miracle in slot 10 ahead of Dead Branch");

        // Oil lethal Ashes cleanup: drops pending Miracle and RandomizeHandCostAction (0 cardRandom rolls).
        for(boolean toy:new boolean[]{false,true}) {
            p=room(80579,1);
            enemy(0).currentHealth=3;
            cards(p.hand); cards(p.discardPile);
            for(int i=0;i<8;i++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
            cards(p.drawPile,"Strike_R","DeusExMachina");
            give(p,CHARONS_ASHES);
            if(toy) give(p,TOY_ORNITHOPTER);
            bottle(p,0,SNECKO_OIL);
            s=capture();
            int before=s.cardRandom.counter();
            step(s,Move.drink(0,-1));
            require(s.ended && s.hand.n==9 && s.cardRandom.counter()==before
                    && AbstractDungeon.cardRandomRng.counter==before
                    && s.player.hp==(toy?53:48) && p.currentHealth==(toy?53:48),
                    "Oil lethal toy="+toy+" must drop Miracle and RandomizeHandCostAction");
        }
    }

    private static void selectionSafety() {
        // 1. Completion drain must preserve rest.refused (65-update action + PressEndTurnButton + throwing action).
        for(String which:new String[]{"solver","legal"}) {
            AbstractPlayer p=room(80590,1);
            cards(p.hand,"Discovery"); cards(p.discardPile); cards(p.drawPile);
            EnergyPanel.totalCount=5;
            Driver.begin();
            try {
                Action play=VanillaCheck.action(Move.play(0,-1));
                Legal.applyOrRefuse(play); Driver.settleForReplay(12);
                final int[] frames={0};
                AbstractDungeon.actionManager.addToBottom(new com.megacrit.cardcrawl.actions.AbstractGameAction() {
                    public void update() { isDone=++frames[0]>=65; }
                });
                AbstractDungeon.actionManager.addToBottom(new com.megacrit.cardcrawl.actions.watcher.PressEndTurnButtonAction());
                AbstractDungeon.actionManager.addToBottom(new com.megacrit.cardcrawl.actions.AbstractGameAction() {
                    public void update() { throw new IllegalStateException("delayed resumed fault"); }
                });
                String id=Driver.selectionCandidates().get(0).cardID;
                boolean threw=false;
                try {
                    if("solver".equals(which)) Solver.answerForReplay(play.withChoice(id,id,"","","REWARD"));
                    else Legal.applyOrRefuse(Action.selection(id,id,"","","REWARD"));
                } catch(ReplayException expected) { threw=true; }
                Driver.Drain d=Driver.lastAnswerDrain();
                require(threw && d!=null && d.refused && Driver.lastAnswerUnfinished(),
                        "Delayed completion refusal ("+which+") must propagate refused=true and throw");
            } finally { Driver.end(); }
        }
        // 2. VanillaReplay.answer must fail cleanly on a refused resumed drain.
        {
            AbstractPlayer p=room(80598,1);
            cards(p.hand); cards(p.drawPile); cards(p.discardPile);
            give(p,NILRYS_CODEX);
            enemy(0).currentHealth=3;
            enemy(0).powers.add(new com.megacrit.cardcrawl.powers.PoisonPower(enemy(0),p,6));
            sts1solver.fast.vanilla.BattlePlanner b=new sts1solver.fast.vanilla.BattlePlanner(capture()); b.advanceTo(100);
            require(b.best()!=null,"Expected Codex poison route");
            VanillaReplay v=new VanillaReplay(b);
            Driver.begin();
            try {
                Action a=v.apply(0);
                require(a!=null,"Expected bound end-turn action");
                Legal.applyOrRefuse(a);
                AbstractDungeon.actionManager.addToBottom(new com.megacrit.cardcrawl.actions.AbstractGameAction() {
                    public void update() { throw new IllegalStateException("bound resumed fault"); }
                });
                Action answer=v.answer(0,a);
                Driver.Drain d=Driver.lastAnswerDrain();
                require(answer==null && d!=null && d.refused && Driver.lastAnswerUnfinished()
                        && v.reason()!=null && !v.reason().isEmpty(),
                        "VanillaReplay.answer must return null with reason on refused resumed drain");
            } finally { Driver.end(); }
        }
        // 3. Contradictory explicit ID vs UUID/CardPrint, HAND over-selection, and screenKind vs screenKinds.
        for(String which:new String[]{"submit","legal","solver"}) {
            for(int mode=0;mode<5;mode++) {
                if(mode==4 && "solver".equals(which)) continue;
                String card=mode==0||mode==4?"Discovery":mode==1?"Survivor":mode==2?"Meditate":"ThirdEye";
                AbstractPlayer p=room(80590,1);
                if("Survivor".equals(card)) cards(p.hand,card,"Bash","Anger","Strike_R");
                else cards(p.hand,card);
                cards(p.discardPile,"Bash","Anger","Strike_R");
                if("Meditate".equals(card)) p.hand.group.get(0).upgrade();
                if("ThirdEye".equals(card)) cards(p.drawPile,"Bash","Anger","Strike_R");
                else cards(p.drawPile);
                EnergyPanel.totalCount=5;
                Driver.begin();
                try {
                    Action play=VanillaCheck.action(Move.play(0,-1));
                    Legal.applyOrRefuse(play); Driver.settleForReplay(12);
                    Driver.SelectionKind expectedKind=Driver.selectionKind();
                    AbstractCard first=Driver.selectionCandidates().get(0);
                    String ids=mode==0?"NotOffered":mode==1?"Bash,Anger":mode==2?"NotOffered,Anger":mode==3?"NotOffered":first.cardID;
                    String uuid=mode==0||mode==2||mode==3?first.uuid.toString():"";
                    String print=mode==0?sts1solver.mirror.CardPrint.of(first):"";
                    String kind=mode==4?"GRID":expectedKind.name();
                    Action ans=Action.selection(ids,ids,uuid,print,kind);
                    if(mode==4) ans.screenKinds="REWARD";
                    boolean rejected=false;
                    if("submit".equals(which)) {
                        try {
                            Class<?> gp=sts1solver.Gameplay.class;
                            java.lang.reflect.Field stamp=gp.getDeclaredField("selectionOpenAt");
                            stamp.setAccessible(true); stamp.setLong(null,1L);
                            java.lang.reflect.Method submit=gp.getDeclaredMethod("submit",Solver.Step.class);
                            submit.setAccessible(true);
                            rejected=!(Boolean)submit.invoke(null,new Solver.Step(ans,"",1,48,0,5,
                                    new int[]{180},new int[]{180},new String[]{"JawWorm"}));
                        } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
                    } else if("legal".equals(which)) {
                        try { Legal.applyOrRefuse(ans); }
                        catch(ReplayException expected) { rejected=true; }
                    } else {
                        try { Solver.answerForReplay(play.withChoice(ids,ids,uuid,print,kind)); }
                        catch(ReplayException expected) { rejected=true; }
                    }
                    require(rejected && Driver.selectionKind()==expectedKind,
                            "Selection safety ("+which+" mode="+mode+") must refuse without closing "+expectedKind);
                } finally { Driver.end(); }
            }
        }
    }

    private static void stasisCorruption() {
        AbstractPlayer p=room(80508,1,0,"city.BronzeAutomaton");
        VanillaCheck.requireStep(capture(),Move.END_TURN);
        cards(p.hand,"Corruption"); cards(p.discardPile);
        cards(p.drawPile,"Defend_R","Defend_R","Defend_R","Defend_R","Defend_R","Defend_R","Defend_R","Defend_R");
        for(int slot:new int[]{0,2}) {
            com.megacrit.cardcrawl.monsters.AbstractMonster m=enemy(slot);
            m.setMove((byte)3,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.STRONG_DEBUFF);
            m.createIntent(); m.currentHealth=3;
        }
        give(p,RUNIC_PYRAMID); bottle(p,0,FIRE_POTION);
        State s=capture();
        VanillaCheck.requireStep(s,Move.END_TURN);
        VanillaCheck.requireStep(s,Move.play(0,-1));
        VanillaCheck.requireStep(s,Move.drink(0,0));
        int slot=s.hand.n-1;
        require(s.card(s.hand.a[slot]).turnCost==0 && new Combat(s).canPlay(slot,-1)
                && p.hand.getTopCard().costForTurn==0 && p.hand.getTopCard().canUse(p,null),
                "Returned Stasis skill must cost 0 and be playable under Corruption");
    }

    private static void havocDazedBranch() {
        AbstractPlayer p=room(80579,2);
        enemy(0).currentHealth=3; enemy(1).currentHealth=9;
        cards(p.hand,"Havoc"); cards(p.discardPile); cards(p.drawPile,"Burn","Dazed");
        for(int i=0;i<9;i++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
        p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
        give(p,DEAD_BRANCH); give(p,CHARONS_ASHES); give(p,GREMLIN_HORN);
        State s=capture();
        VanillaCheck.requireStep(s,Move.play(0,-1));
        require(!s.won() && s.enemies[1].hp==6 && enemy(1).currentHealth==6
                && "Cleave".equals(s.card(s.hand.top()).id) && "Cleave".equals(p.hand.getTopCard().cardID),
                "Havoc failed autoplay must place Branch card ahead of Horn draw");
    }

    private static void multiDeathStasis() {
        for(boolean poison:new boolean[]{false,true}) {
            AbstractPlayer p=room(80579,1,0,"city.BronzeAutomaton");
            VanillaCheck.requireStep(capture(),Move.END_TURN);
            cards(p.hand); cards(p.discardPile); cards(p.drawPile,"Bash","Bash");
            for(int slot:new int[]{0,2}) {
                com.megacrit.cardcrawl.monsters.AbstractMonster orb=enemy(slot);
                if(slot==2) orb.setMove((byte)3,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.STRONG_DEBUFF);
                else orb.setMove((byte)1,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.ATTACK,8);
                orb.createIntent(); orb.currentHealth=3;
            }
            State setup=capture();
            VanillaCheck.requireStep(setup,Move.END_TURN);
            if(poison) for(int slot:new int[]{0,2}) enemy(slot).powers.add(new com.megacrit.cardcrawl.powers.PoisonPower(enemy(slot),p,4));
            enemy(1).currentHealth=poison?9:19;
            give(p,GREMLIN_HORN);
            p.powers.add(new EvolvePower(p,1));
            p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            EnergyPanel.totalCount=3;
            cards(p.hand); cards(p.discardPile); cards(p.drawPile,"Wound","Wound");
            Move m;
            if(poison) { give(p,RUNIC_PYRAMID); m=Move.END_TURN; }
            else { bottle(p,0,EXPLOSIVE_POTION); m=Move.drink(0,-1); }
            for(int i=0;i<8;i++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
            State s=capture();
            VanillaCheck.requireStep(s,m);
            require(!s.won() && s.enemies[1].hp==3 && enemy(1).currentHealth==3
                    && "Bash".equals(s.card(s.hand.top()).id) && "Bash".equals(p.hand.getTopCard().cardID),
                    "Multi-death Stasis return must land ahead of Evolve draw (poison="+poison+")");
        }
    }

    private static void deusDarkEmbraceStasis() {
        for(boolean oil:new boolean[]{false,true}) {
            AbstractPlayer p=room(80579,2,0,"city.BronzeAutomaton");
            com.megacrit.cardcrawl.monsters.city.BronzeOrb orb=new com.megacrit.cardcrawl.monsters.city.BronzeOrb(-300f,0f,0);
            AbstractDungeon.getMonsters().monsters.set(0,orb);
            orb.init(); orb.createIntent();
            enemy(0).currentHealth=3; enemy(1).currentHealth=9;
            enemy(0).powers.add(new com.megacrit.cardcrawl.powers.StasisPower(enemy(0),CardLibrary.getCopy("Bash")));
            cards(p.hand); cards(p.discardPile); cards(p.drawPile,"Burn");
            for(int i=0;i<(oil?3:5);i++) p.hand.addToTop(CardLibrary.getCopy("Strike_R"));
            for(int i=0;i<(oil?4:2);i++) p.drawPile.addToTop(CardLibrary.getCopy("Strike_R"));
            p.drawPile.addToTop(CardLibrary.getCopy("DeusExMachina"));
            give(p,CHARONS_ASHES);
            p.powers.add(new DarkEmbracePower(p,1));
            p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            bottle(p,0,oil?SNECKO_OIL:SWIFT_POTION);
            State s=capture();
            VanillaCheck.requireStep(s,Move.drink(0,-1));
            require(s.won() && enemy(1).currentHealth==0,
                    "Deus+DarkEmbrace must draw Burn ahead of Stasis return (oil="+oil+")");
        }
        // Terminal cleanup: lethal Ashes on first Deus must not exhaust second Deus.
        AbstractPlayer p=room(80579,1);
        enemy(0).currentHealth=3;
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Defend_R","Strike_R","Strike_R","DeusExMachina","DeusExMachina");
        give(p,DEAD_BRANCH); give(p,CHARONS_ASHES);
        bottle(p,0,SWIFT_POTION);
        State s=capture();
        VanillaCheck.requireStep(s,Move.drink(0,-1));
        require(s.won() && s.exhaust.n==1 && p.exhaustPile.size()==1,
                "Lethal Ashes on first Deus must stop post-combat exhaust of second Deus");
    }

    private static void selectionRollbackAndCopies() {
        // 1. Preselected Bash on Prepared+ must never disappear; refused answers must preserve hand order.
        for(String which:new String[]{"submit","legal","solver"}) {
            for(int mode=0;mode<3;mode++) {
                AbstractPlayer p=room(80590,1);
                cards(p.hand,"Prepared","Bash","Anger","Strike_R");
                p.hand.group.get(0).upgrade();
                cards(p.drawPile,"Flex","Defend_R"); cards(p.discardPile);
                EnergyPanel.totalCount=5;
                Driver.begin();
                try {
                    Action play=VanillaCheck.action(Move.play(0,-1));
                    Legal.applyOrRefuse(play); Driver.settleForReplay(12);
                    com.megacrit.cardcrawl.screens.select.HandCardSelectScreen hs=AbstractDungeon.handCardSelectScreen;
                    AbstractCard bash=p.hand.group.get(0);
                    String beforeOrder=Driver.namesOf(p.hand.group);
                    Action a;
                    if(mode==0) {
                        hs.hoveredCard=bash;
                        try {
                            java.lang.reflect.Method sel=hs.getClass().getDeclaredMethod("selectHoveredCard");
                            sel.setAccessible(true); sel.invoke(hs);
                        } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
                        a=null;
                        for(Action cand:Legal.selectionActions())
                            if(!cand.choice.contains("Bash") && cand.moved.isEmpty()) { a=cand; break; }
                        require(a!=null,"Expected non-Bash Prepared+ option");
                    } else {
                        a=Action.selection("Bash","Bash","","","HAND");
                        if(mode==2) a.moved="Anger";
                    }
                    boolean ok=true;
                    if("submit".equals(which)) {
                        try {
                            Class<?> gp=sts1solver.Gameplay.class;
                            java.lang.reflect.Field stamp=gp.getDeclaredField("selectionOpenAt");
                            stamp.setAccessible(true); stamp.setLong(null,1L);
                            java.lang.reflect.Method submit=gp.getDeclaredMethod("submit",Solver.Step.class);
                            submit.setAccessible(true);
                            ok=(Boolean)submit.invoke(null,new Solver.Step(a,"",1,48,0,5,
                                    new int[]{180},new int[]{180},new String[]{"JawWorm"}));
                        } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
                        if(ok) Driver.drain();
                    } else if("legal".equals(which)) {
                        try { Legal.applyOrRefuse(a); }
                        catch(ReplayException e) { ok=false; }
                    } else {
                        Action b=play.withChoice(a.choice,a.choiceDisplay,a.choiceUuids,a.choicePrints,a.screenKinds);
                        b.moved=a.moved; b.screenOffered=a.screenOffered;
                        try { Solver.answerForReplay(b); }
                        catch(ReplayException e) { ok=false; }
                    }
                    if(mode==0) {
                        boolean retained=p.hand.group.contains(bash) || p.discardPile.group.contains(bash)
                                || p.drawPile.group.contains(bash) || p.exhaustPile.group.contains(bash)
                                || p.limbo.group.contains(bash) || hs.selectedCards.group.contains(bash);
                        require(ok && retained,"Preselected Bash must not vanish ("+which+")");
                    } else {
                        require(!ok && beforeOrder.equals(Driver.namesOf(p.hand.group)),
                                "Refused Prepared+ ("+which+" mode="+mode+") must preserve hand order "+beforeOrder);
                    }
                } finally { Driver.end(); }
            }
        }
        // 2. Pipe-delimited CardPrint with regenerated UUIDs must pick cost-0 Bash across all 3 paths.
        for(String which:new String[]{"submit","legal","solver"}) {
            AbstractPlayer p=room(80590,1);
            cards(p.hand,"Survivor","Bash","Bash","Strike_R");
            p.hand.group.get(2).modifyCostForCombat(-9);
            cards(p.drawPile); cards(p.discardPile);
            EnergyPanel.totalCount=5;
            Driver.begin();
            Action pick=null;
            try {
                Action play=VanillaCheck.action(Move.play(0,-1));
                Legal.applyOrRefuse(play); Driver.settleForReplay(12);
                for(Action cand:Legal.selectionActions())
                    if(cand.choiceUuids.equals(p.hand.group.get(1).uuid.toString()) && cand.moved.isEmpty()) { pick=cand; break; }
            } finally { Driver.end(); }
            require(pick!=null,"Missing cost-0 Bash pick");
            p=room(80590,1);
            cards(p.hand,"Survivor","Bash","Bash","Strike_R");
            p.hand.group.get(2).modifyCostForCombat(-9);
            cards(p.drawPile); cards(p.discardPile);
            EnergyPanel.totalCount=5;
            Driver.begin();
            try {
                Action play=VanillaCheck.action(Move.play(0,-1));
                Legal.applyOrRefuse(play); Driver.settleForReplay(12);
                if("submit".equals(which)) {
                    try {
                        Class<?> gp=sts1solver.Gameplay.class;
                        java.lang.reflect.Field stamp=gp.getDeclaredField("selectionOpenAt");
                        stamp.setAccessible(true); stamp.setLong(null,1L);
                        java.lang.reflect.Method submit=gp.getDeclaredMethod("submit",Solver.Step.class);
                        submit.setAccessible(true);
                        require((Boolean)submit.invoke(null,new Solver.Step(pick,"",1,48,0,5,
                                new int[]{180},new int[]{180},new String[]{"JawWorm"})),"submit failed");
                    } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
                    Driver.drain();
                } else if("legal".equals(which)) {
                    Legal.applyOrRefuse(pick);
                } else {
                    Action b=play.withChoice(pick.choice,pick.choiceDisplay,pick.choiceUuids,pick.choicePrints,pick.screenKinds);
                    b.moved=pick.moved; b.screenOffered=pick.screenOffered;
                    Solver.answerForReplay(b);
                }
                require(p.discardPile.group.get(0).cost==0 && p.hand.group.get(0).cost==2,
                        "Regenerated UUID CardPrint must discard cost-0 Bash ("+which+")");
            } finally { Driver.end(); }
        }
        // 3. Stalled 8s WaitAction after Discovery must be rejected by Legal, Solver.answerForReplay and Solver.replay.
        {
            AbstractPlayer p=room(80590,1);
            cards(p.hand,"Discovery"); cards(p.drawPile); cards(p.discardPile);
            EnergyPanel.totalCount=5;
            Driver.begin();
            Action a;
            try {
                Action play=VanillaCheck.action(Move.play(0,-1));
                Legal.applyOrRefuse(play); Driver.settleForReplay(12);
                AbstractDungeon.actionManager.addToBottom(new com.megacrit.cardcrawl.actions.utility.WaitAction(8f));
                AbstractDungeon.actionManager.addToBottom(new com.megacrit.cardcrawl.actions.common.GainEnergyAction(1));
                a=Legal.selectionActions().get(0);
            } finally { Driver.end(); }
            sts1solver.mirror.World w=sts1solver.mirror.World.captureLive();
            java.util.List<Solver.Step> replayed=Solver.replay(w,java.util.Arrays.asList(a));
            require(replayed.isEmpty() && Driver.lastAnswerUnfinished(),
                    "Solver.replay must reject stalled selection answer");
        }
    }

    private static void burstDoubleSurvivor() {
        com.megacrit.cardcrawl.helpers.controller.CInputActionSet.load();
        sts1solver.Gameplay.reset();
        try {
            AbstractPlayer p=room(80590,1);
            enemy(0).currentHealth=16;
            cards(p.hand,"Survivor","Wound","Wound","Body Slam","Dazed");
            cards(p.drawPile); cards(p.discardPile);
            p.powers.add(new com.megacrit.cardcrawl.powers.BurstPower(p,1));
            EnergyPanel.totalCount=2; p.hand.applyPowers();
            State before=capture(); sts1solver.mirror.World root=sts1solver.mirror.World.captureLive();
            sts1solver.fast.vanilla.BattlePlanner b=new sts1solver.fast.vanilla.BattlePlanner(before); b.advanceTo(2000);
            require(b.best()!=null,"Burst+Survivor must find a win");
            VanillaReplay v=new VanillaReplay(b);
            Solver.Result result=v.verify(root,System.currentTimeMillis(),b.generated());
            require(result!=null && result.plan.size()==2,"Burst+Survivor must verify 2 steps");
            java.util.List<Action> line=new java.util.ArrayList<Action>();
            for(Solver.Step st:result.plan) line.add(st.action);
            String[] parts=Solver.splitPrints(line.get(0).choicePrints,2);
            require(parts.length==2 && !parts[0].isEmpty() && !parts[1].isEmpty(),
                    "splitPrints must preserve both escaped @slot screens");
            java.util.List<Solver.Step> indep=Solver.replay(root,line);
            require(indep.size()==2 && indep.get(1).endsInVictory(),
                    "Independent replay of Burst+Survivor failed: "+Solver.lastReplayFailure());
            sts1solver.Gameplay.installPlanForTest(result,0);
            sts1solver.Gameplay.stopExecution();
            int screens=0;
            for(int i=0;i<result.plan.size();i++) {
                require(sts1solver.Gameplay.executeStep(),"Live Burst+Survivor refused step "+i);
                for(int j=0;j<1400 && sts1solver.Gameplay.pendingForTest();j++) {
                    if(!AbstractDungeon.isScreenUp) {
                        AbstractDungeon.getCurrRoom().souls.update();
                        AbstractDungeon.actionManager.update();
                    }
                    sts1solver.Gameplay.tick();
                    if(Driver.isAwaitingSelection()) {
                        screens++;
                        try { Thread.sleep(sts1solver.ui.AutoPace.selectMinOpenMs()+15L); }
                        catch(InterruptedException e) { Thread.currentThread().interrupt(); }
                        sts1solver.Gameplay.tick();
                        require(!Driver.isAwaitingSelection(),"Live Burst+Survivor picker "+screens+" stayed open: "+Driver.lastSelectionFailure());
                    }
                }
                require(!sts1solver.Gameplay.pendingForTest(),"Live Burst+Survivor step "+i+" did not settle");
            }
            require(screens==2 && enemy(0).currentHealth==0 && p.currentHealth==48,
                    "Live Burst+Survivor must answer 2 screens and win at 48 HP");
        } finally { sts1solver.Gameplay.reset(); }
    }

    private static void delayedArmamentsNoDuplicate() {
        boolean fast=com.megacrit.cardcrawl.core.Settings.FAST_HAND_CONF;
        AbstractPlayer p=room(80590,1);
        cards(p.hand,"Armaments","Bash","Anger","Strike_R","Defend_R","Flex");
        cards(p.drawPile); cards(p.discardPile);
        EnergyPanel.totalCount=5;
        Driver.begin();
        try {
            com.megacrit.cardcrawl.core.Settings.FAST_HAND_CONF=false;
            Legal.applyOrRefuse(VanillaCheck.action(Move.play(0,-1)));
            Driver.settleForReplay(12);
            com.megacrit.cardcrawl.screens.select.HandCardSelectScreen hs=AbstractDungeon.handCardSelectScreen;
            Action pick=null;
            for(Action c:Legal.selectionActions()) if(!c.moved.isEmpty()) { pick=c; break; }
            require(pick!=null,"Missing reordered Armaments candidate");
            com.megacrit.cardcrawl.actions.GameActionManager g=AbstractDungeon.actionManager;
            g.actions.add(0,g.currentAction);
            g.currentAction=new com.megacrit.cardcrawl.actions.utility.WaitAction(1f);
            boolean accepted;
            try {
                Class<?> gp=sts1solver.Gameplay.class;
                java.lang.reflect.Field stamp=gp.getDeclaredField("selectionOpenAt");
                stamp.setAccessible(true); stamp.setLong(null,1L);
                java.lang.reflect.Method submit=gp.getDeclaredMethod("submit",Solver.Step.class);
                submit.setAccessible(true);
                accepted=(Boolean)submit.invoke(null,new Solver.Step(pick,"",1,48,0,5,
                        new int[]{180},new int[]{180},new String[]{"JawWorm"}));
            } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
            require(!accepted && Driver.lastSelectionFailure().startsWith("not-consumed:"),
                    "Delayed Armaments must report not-consumed");
            for(com.megacrit.cardcrawl.cards.AbstractCard sc:hs.selectedCards.group)
                require(!p.hand.group.contains(sc),"Pending selected card must stay disjoint from hand");
            if(Driver.selectionKind()==Driver.SelectionKind.HAND && !hs.selectedCards.isEmpty())
                AbstractDungeon.closeCurrentScreen();
            for(int i=0;i<5;i++) if(Driver.drain().settled) break;
            require(p.hand.size()==5 && hs.wereCardsRetrieved,"Delayed Armaments must leave 5 cards in hand");
            for(int i=0;i<p.hand.size();i++)
                for(int j=i+1;j<p.hand.size();j++)
                    require(p.hand.group.get(i)!=p.hand.group.get(j),"Duplicate card reference in hand");
        } finally { Driver.end(); com.megacrit.cardcrawl.core.Settings.FAST_HAND_CONF=fast; }
    }

    private static void chipCachePrintEligibility() {
        com.megacrit.cardcrawl.helpers.controller.CInputActionSet.load();
        sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
        spec.seed=80590L; spec.relics=new String[]{GAMBLING_CHIP.id};
        spec.deck=new String[]{"Bash","Bash","Strike_R","Defend_R","Flex","Defend_R"};
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
        AbstractPlayer p=ItemOpeningCheck.pending(spec);
        cards(p.hand,"Bash","Bash","Strike_R","Defend_R","Flex");
        cards(p.drawPile,"Defend_R"); cards(p.discardPile);
        p.hand.group.get(1).modifyCostForCombat(-9);
        enemy(0).currentHealth=8; EnergyPanel.totalCount=3; p.hand.applyPowers();
        require(VanillaOpening.ready(),"Gambling Chip opening not ready");
        Action ans=null;
        for(Action a:Legal.selectionActions())
            if(a.choiceUuids.equals(p.hand.group.get(1).uuid.toString())
                    && a.movedUuids.equals(p.hand.group.get(0).uuid.toString())) { ans=a; break; }
        require(ans!=null,"Missing Gambling Chip variant");
        com.megacrit.cardcrawl.cards.AbstractCard c=p.hand.group.get(0);
        Action hit=Action.boundCard(3,0,2,c.name,enemy(0).name,c.cardID,Legal.uuidOf(c),
                sts1solver.mirror.CardPrint.of(c));
        java.util.List<Action> line=java.util.Arrays.asList(ans,hit);
        java.util.List<Solver.Step> first=Solver.replay(sts1solver.mirror.World.captureLive(),line);
        require(first.size()==2 && first.get(1).endsInVictory(),"Chip baseline replay failed");
        Solver.Result cached=new Solver.Result(first,true,0,1,0,0,0,"chip",0,0,
                java.util.Collections.<String>emptyList(),false,0,0,0,2,0,false);
        cached.terminal=cached.lineFinished=true;
        require(sts1solver.Gameplay.cacheFitsForTest(cached),"Chip cache must fit original hand");
        p=ItemOpeningCheck.pending(spec);
        cards(p.hand,"Bash","Bash","Strike_R","Defend_R","Flex");
        cards(p.drawPile,"Defend_R"); cards(p.discardPile);
        p.hand.group.get(1).modifyCostForCombat(-9);
        enemy(0).currentHealth=8; EnergyPanel.totalCount=3; p.hand.applyPowers();
        require(sts1solver.Gameplay.cacheFitsForTest(cached),"Chip cache must fit regenerated hand");
    }

    private static void swiftAbacusJuggHorn() {
        for(boolean fire:new boolean[]{false,true}) {
            AbstractPlayer p=room(80579,2);
            enemy(0).currentHealth=5; enemy(1).currentHealth=11;
            cards(p.hand); cards(p.drawPile,"Wound");
            cards(p.discardPile,"Strike_R","Strike_R","Strike_R","Strike_R","Strike_R");
            give(p,GREMLIN_HORN); give(p,ABACUS);
            if(fire) p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,5));
            bottle(p,0,SWIFT_POTION);
            State s=capture();
            VanillaCheck.requireStep(s,Move.drink(0,-1));
            if(fire) require(s.won() && s.hand.n==3,"Swift+Abacus+FireBreathing must win");
            else require(!s.won() && s.hand.n==4 && s.enemies[0].hp==0 && s.enemies[1].hp==11,
                    "Swift+Abacus+Horn must draw 4 cards without Empty pile");
        }
    }

    private static void masterRealityStasis() {
        for(boolean master:new boolean[]{false,true}) for(boolean potion:new boolean[]{false,true}) {
            AbstractPlayer p=room(80508,1,0,"city.BronzeAutomaton","Watcher");
            VanillaCheck.requireStep(capture(),Move.END_TURN);
            cards(p.hand,"MasterReality"); cards(p.discardPile);
            cards(p.drawPile,"Strike_P","Strike_P","Strike_P");
            for(int slot:new int[]{0,2}) {
                com.megacrit.cardcrawl.monsters.AbstractMonster m=enemy(slot);
                m.setMove((byte)3,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.STRONG_DEBUFF);
                m.createIntent(); m.currentHealth=3;
            }
            give(p,RUNIC_PYRAMID); bottle(p,0,FIRE_POTION);
            State s=capture();
            VanillaCheck.requireStep(s,Move.END_TURN);
            require(s.enemies[0].has("Stasis") && s.enemies[2].has("Stasis"),"missing Stasis");
            p.hand.group.remove(1);
            if(!potion) p.hand.addToTop(com.megacrit.cardcrawl.helpers.CardLibrary.getCopy("Strike_P"));
            enemy(1).currentHealth=8;
            s=capture();
            if(master) VanillaCheck.requireStep(s,Move.play(0,-1));
            VanillaCheck.requireStep(s,potion?Move.drink(0,0):Move.play(s.hand.n-1,0));
            sts1solver.fast.vanilla.Face f=s.card(s.hand.top());
            require(f.upgraded==master && f.damage==(master?9:6),
                    "MasterReality="+master+" stasis return damage mismatch");
            VanillaCheck.requireStep(s,Move.play(s.hand.n-1,1));
            require(s.won()==master,"MasterReality="+master+" lethal outcome mismatch");
        }
    }

    private static void firePotionCorpseStasisHorn() {
        for(boolean burning:new boolean[]{false,true}) {
            AbstractPlayer p=room(80508,1,0,"city.BronzeAutomaton","TheSilent");
            VanillaCheck.requireStep(capture(),Move.END_TURN);
            cards(p.hand); cards(p.discardPile); cards(p.drawPile,"Defend_G","Defend_G");
            for(int slot:new int[]{0,2}) {
                com.megacrit.cardcrawl.monsters.AbstractMonster m=enemy(slot);
                if(slot==2) m.setMove((byte)3,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.STRONG_DEBUFF);
                else m.setMove((byte)1,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.ATTACK,8);
                m.createIntent(); m.currentHealth=3;
            }
            VanillaCheck.requireStep(capture(),Move.END_TURN);
            cards(p.hand); cards(p.drawPile,burning?"Burn":"Strike_G"); cards(p.discardPile);
            for(int i=0;i<9;i++) p.hand.addToTop(com.megacrit.cardcrawl.helpers.CardLibrary.getCopy("Defend_G"));
            enemy(1).currentHealth=enemy(0).maxHealth+6;
            enemy(0).powers.add(new com.megacrit.cardcrawl.powers.CorpseExplosionPower(enemy(0)));
            give(p,GREMLIN_HORN); bottle(p,0,FIRE_POTION);
            if(burning) p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            State s=capture();
            VanillaCheck.requireStep(s,Move.drink(0,0));
            require((burning?"Burn":"Strike_G").equals(s.card(s.hand.top()).id),
                    "Fire Potion Horn draw must land before secondary Stasis return");
            require(s.won()==burning,"Fire Potion + Burn + Fire Breathing must win");
        }
    }

    private static void delayedToolboxBinder() {
        sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
        spec.seed=80590L; spec.relics=new String[]{TOOLBOX.id};
        spec.deck=new String[]{"Strike_R","Strike_R","Defend_R","Defend_R","Bash"};
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.JawWorm"};
        ItemOpeningCheck.pending(spec);
        require(VanillaOpening.ready(),"Toolbox opening not ready");
        enemy(0).currentHealth=1;
        sts1solver.fast.vanilla.BattlePlanner planner=new sts1solver.fast.vanilla.BattlePlanner(capture());
        planner.advanceTo(200);
        VanillaReplay replay=new VanillaReplay(planner);
        Driver.begin();
        try {
            Action a=Legal.selectionActions().get(0);
            AbstractDungeon.actionManager.addToBottom(new com.megacrit.cardcrawl.actions.utility.WaitAction(8f));
            boolean threw=false;
            try { Legal.applyOrRefuse(a); }
            catch(ReplayException e) { threw=true; }
            require(threw && Driver.lastAnswerUnfinished(),
                    "Delayed Toolbox binder must throw and mark unfinished");
            require(replay.answer(0,a)==null && replay.reason().contains("选择后队列未完成"),
                    "VanillaReplay.answer must refuse stalled Toolbox binder");
        } finally { Driver.end(); }
    }

    private static void masterRealityStasisFullAndRepeat() {
        for(String card:new String[]{"Strike_P","Searing Blow"})
            for(boolean master:new boolean[]{false,true})
                for(int held:new int[]{9,10}) {
                    AbstractPlayer p=room(80508,1,0,"city.BronzeAutomaton","Watcher");
                    VanillaCheck.requireStep(capture(),Move.END_TURN);
                    cards(p.hand,"MasterReality"); cards(p.discardPile); cards(p.drawPile,card,card);
                    for(int slot:new int[]{0,2}) {
                        com.megacrit.cardcrawl.monsters.AbstractMonster m=enemy(slot);
                        if(slot==2) m.setMove((byte)1,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.ATTACK,8);
                        else m.setMove((byte)3,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.STRONG_DEBUFF);
                        m.createIntent(); m.currentHealth=3;
                    }
                    give(p,RUNIC_PYRAMID); bottle(p,0,EXPLOSIVE_POTION);
                    VanillaCheck.requireStep(capture(),Move.END_TURN);
                    cards(p.hand,"MasterReality"); cards(p.drawPile); cards(p.discardPile);
                    for(int slot:new int[]{0,2}) {
                        enemy(slot).setMove((byte)1,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.ATTACK,8);
                        enemy(slot).createIntent();
                    }
                    p.currentHealth=48;
                    VanillaCheck.requireStep(capture(),Move.END_TURN);
                    p.currentHealth=22;
                    for(int slot:new int[]{0,2}) {
                        enemy(slot).setMove((byte)1,com.megacrit.cardcrawl.monsters.AbstractMonster.Intent.ATTACK,8);
                        enemy(slot).createIntent();
                    }
                    enemy(1).currentBlock=0;
                    enemy(1).currentHealth=10+(card.equals("Strike_P")?8:(held==10?15:19));
                    if(master) VanillaCheck.requireStep(capture(),Move.play(0,-1));
                    else cards(p.hand);
                    while(p.hand.size()<held) p.hand.addToTop(com.megacrit.cardcrawl.helpers.CardLibrary.getCopy("Dazed"));
                    p.hand.applyPowers();
                    State s=capture();
                    require(s.enemies[0].has("Stasis") && !s.enemies[2].has("Stasis"),"missing Stasis");
                    if("Strike_P".equals(card) && held==10) {
                        sts1solver.mirror.World root=sts1solver.mirror.World.captureLive();
                        QuickSession q=new QuickSession(root,3000,false);
                        while(!q.finished() && !q.paused()) q.advance(15L);
                        Solver.Result r=q.result();
                        if(master) require(r!=null && r.win && r.planVerified && r.endHp()==2,
                                "Full-hand Master Reality Stasis must verify 2 HP win, got "+q.numericStatus());
                        else require("provenLoss".equals(q.numericStatus()),
                                "Full-hand non-Master Reality control must prove loss, got "+q.numericStatus());
                    }
                    VanillaCheck.requireStep(s,Move.drink(0,-1));
                    sts1solver.fast.vanilla.Face f=s.card((held==10?s.discard:s.hand).top());
                    int expectedUpgrades=!master?0:(held==9 && "Searing Blow".equals(card)?2:1);
                    int expectedDamage="Strike_P".equals(card)?(master?9:6):(expectedUpgrades==2?21:expectedUpgrades==1?16:12);
                    require(f.upgrades==expectedUpgrades && f.damage==expectedDamage,
                            "Stasis return card="+card+" master="+master+" held="+held+" got "+f.upgrades+"/"+f.damage);
                }
    }

    private static void explicitShuffleAbacusMelange() {
        for(String card:new String[]{"Deep Breath","Reboot"})
            for(boolean melange:new boolean[]{false,true})
                for(int drawCount:new int[]{0,1}) {
                    AbstractPlayer p=room(80579,2);
                    p.currentHealth=1;
                    enemy(0).currentHealth=5; enemy(1).currentHealth=11;
                    give(p,ABACUS);
                    if(melange) give(p,MELANGE);
                    p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
                    p.powers.add(new com.megacrit.cardcrawl.powers.JuggernautPower(p,5));
                    if("Deep Breath".equals(card)) {
                        cards(p.hand,card,"Defend_R");
                        cards(p.discardPile,"Wound");
                    } else {
                        cards(p.hand,card);
                        cards(p.discardPile,"Wound","Defend_R","Defend_R","Defend_R");
                    }
                    if(drawCount==0) cards(p.drawPile);
                    else cards(p.drawPile,"Wound");
                    EnergyPanel.totalCount=5;
                    State s=capture();
                    VanillaCheck.requireStep(s,Move.play(0,-1));
                    if(!melange && drawCount==0) {
                        require(!s.won() && s.enemies[0].hp==0 && s.enemies[1].hp==5 && s.player.block==6,
                                card+" + Abacus must resolve Juggernaut ahead of Fire Breathing");
                    }
                }
    }

    private static void firePotionReptoHorn() {
        sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
        spec.relics=new String[0];
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.currentHealth=50; pools();
        cards(p.hand); cards(p.drawPile); cards(p.discardPile,"Strike_R","Strike_R","Defend_R");
        EnergyPanel.totalCount=3;
        enemy(0).currentHealth=22; enemy(1).currentHealth=3; enemy(2).currentHealth=23;
        give(p,GREMLIN_HORN); bottle(p,0,FIRE_POTION);
        sts1solver.mirror.World root=sts1solver.mirror.World.captureLive();
        QuickSession q=new QuickSession(root,3000,false);
        while(!q.finished() && !q.paused()) q.advance(15L);
        Solver.Result r=q.result();
        require(r!=null && r.win && r.planVerified && r.endHp()==50,
                "Fire Potion Reptomancer + Gremlin Horn must verify 50 HP win, got "+q.numericStatus());
        State s=capture();
        VanillaCheck.requireStep(s,Move.drink(0,1));
        require(s.won() && s.hand.n==2,"Reptomancer + Gremlin Horn must draw 2 cards and match shuffleRng");
    }

    private static void swiftReptoDelayedFinish() {
        for(boolean doubleStatus:new boolean[]{false,true}) {
            sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
            spec.relics=new String[0];
            AbstractPlayer p=ExecutionCheck.room(spec);
            p.currentHealth=1; pools();
            cards(p.hand);
            if(doubleStatus) cards(p.drawPile,"Burn","Wound","Defend_R");
            else cards(p.drawPile,"Burn","Defend_R","Defend_R");
            cards(p.discardPile,"Defend_R","Defend_R","Defend_R");
            EnergyPanel.totalCount=0;
            enemy(1).currentHealth=3;
            p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            if(doubleStatus) give(p,GREMLIN_HORN);
            bottle(p,0,SWIFT_POTION);
            p.hand.applyPowers();
            sts1solver.mirror.World root=sts1solver.mirror.World.captureLive();
            QuickSession q=new QuickSession(root,3000,false);
            while(!q.finished() && !q.paused()) q.advance(15L);
            Solver.Result r=q.result();
            require(r!=null && r.win && r.planVerified && r.endHp()==1,
                    "Swift Potion Reptomancer delayed finish must verify 1 HP win, got "+q.numericStatus());
            State s=capture();
            VanillaCheck.requireStep(s,Move.drink(0,-1));
            require(s.ended && s.won() && s.live()==0 && s.hand.n==3,
                    "Swift Potion Reptomancer must settle delayedFinish cleanly");
        }
    }

    private static void reptoPostCombatClear() {
        for(int bossHp:new int[]{3,7}) {
            sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
            spec.relics=new String[0];
            AbstractPlayer p=ExecutionCheck.room(spec);
            p.currentHealth=1; pools();
            cards(p.hand,"Dagger Spray"); cards(p.drawPile);
            cards(p.discardPile,"Defend_R","Defend_R","Defend_R");
            EnergyPanel.totalCount=1;
            enemy(1).currentHealth=bossHp;
            give(p,GREMLIN_HORN);
            p.hand.applyPowers();
            sts1solver.mirror.World root=sts1solver.mirror.World.captureLive();
            QuickSession q=new QuickSession(root,3000,false);
            while(!q.finished() && !q.paused()) q.advance(15L);
            Solver.Result r=q.result();
            require(r!=null && r.win && r.planVerified && r.endHp()==1,
                    "Dagger Spray Reptomancer hp="+bossHp+" must verify 1 HP win, got "+q.numericStatus());
            State s=capture();
            VanillaCheck.requireStep(s,Move.play(0,-1));
            require(s.won() && s.hand.n==(bossHp==3?0:2),
                    "Dagger Spray hit-1 kill must clear Horn draw, hit-2 kill must keep it");
        }
        for(int mask:new int[]{0,1,2,4,6}) {
            sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80;
            spec.relics=new String[0];
            AbstractPlayer p=ExecutionCheck.room(spec);
            p.currentHealth=1; pools();
            cards(p.hand); cards(p.drawPile);
            cards(p.discardPile,"Defend_R","Defend_R","Defend_R");
            EnergyPanel.totalCount=3;
            AbstractMonster m=enemy(1);
            m.currentHealth=3;
            give(p,GREMLIN_HORN);
            if((mask&1)!=0) m.powers.add(new com.megacrit.cardcrawl.powers.CorpseExplosionPower(m));
            if((mask&2)!=0) { give(p,THE_SPECIMEN); m.powers.add(new com.megacrit.cardcrawl.powers.PoisonPower(m,p,1)); }
            if((mask&4)!=0) { give(p,ABACUS); p.powers.add(new JuggernautPower(p,5)); }
            bottle(p,0,EXPLOSIVE_POTION);
            p.hand.applyPowers();
            State s=capture();
            int beforeCardRng=s.cardRandom.counter();
            VanillaCheck.requireStep(s,Move.drink(0,-1));
            require(s.won() && s.cardRandom.counter()==beforeCardRng,
                    "Explosive Potion Reptomancer mask="+mask+" must suicide all daggers before FIFO flush");
            require(s.hand.n==((mask&1)!=0?0:2),
                    "Explosive Potion Reptomancer Corpse Explosion must clear Horn draw");
        }
    }

    private static void stasisOverflowSingleUpgrade() {
        for(boolean doubleReturn:new boolean[]{false,true}) {
            AbstractPlayer p=room(80508,1,0,"city.BronzeAutomaton","Watcher");
            VanillaCheck.requireStep(capture(),Move.END_TURN);
            cards(p.hand,"MasterReality"); cards(p.discardPile);
            cards(p.drawPile,"Searing Blow","Searing Blow","Searing Blow");
            for(int slot:new int[]{0,2}) {
                AbstractMonster m=enemy(slot);
                if(!doubleReturn && slot==0) m.setMove((byte)1,AbstractMonster.Intent.ATTACK,8);
                else m.setMove((byte)3,AbstractMonster.Intent.STRONG_DEBUFF);
                m.createIntent(); m.currentHealth=3;
            }
            give(p,RUNIC_PYRAMID);
            if(!doubleReturn) give(p,GREMLIN_HORN);
            bottle(p,0,EXPLOSIVE_POTION);
            VanillaCheck.requireStep(capture(),Move.END_TURN);
            cards(p.hand,"MasterReality"); cards(p.drawPile); cards(p.discardPile);
            for(int slot:new int[]{0,2}) {
                enemy(slot).setMove((byte)1,AbstractMonster.Intent.ATTACK,8);
                enemy(slot).createIntent();
            }
            p.currentHealth=48;
            VanillaCheck.requireStep(capture(),Move.END_TURN);
            p.currentHealth=22;
            for(int slot:new int[]{0,2}) {
                enemy(slot).setMove((byte)1,AbstractMonster.Intent.ATTACK,8);
                enemy(slot).createIntent();
            }
            enemy(1).currentBlock=0;
            enemy(1).currentHealth=doubleReturn?50:25;
            VanillaCheck.requireStep(capture(),Move.play(0,-1));
            cards(p.drawPile);
            if(!doubleReturn) cards(p.drawPile,"Dazed");
            while(p.hand.size()<9) p.hand.addToTop(CardLibrary.getCopy("Dazed"));
            p.hand.applyPowers();
            sts1solver.mirror.World root=sts1solver.mirror.World.captureLive();
            QuickSession q=new QuickSession(root,3000,false);
            while(!q.finished() && !q.paused()) q.advance(15L);
            Solver.Result r=q.result();
            require(r!=null && r.win && r.planVerified && r.endHp()==2,
                    "Stasis overflow double="+doubleReturn+" must verify 2 HP win, got "+q.numericStatus());
            State s=capture();
            VanillaCheck.requireStep(s,Move.drink(0,-1));
            sts1solver.fast.vanilla.Face overflow=s.card(s.discard.top());
            require("Searing Blow".equals(overflow.id) && overflow.upgrades==1 && overflow.damage==16,
                    "Overflow Stasis return must keep +1/16, got "+overflow.upgrades+"/"+overflow.damage);
            if(doubleReturn) {
                sts1solver.fast.vanilla.Face handCard=s.card(s.hand.top());
                require("Searing Blow".equals(handCard.id) && handCard.upgrades==2 && handCard.damage==21,
                        "Hand Stasis return must keep +2/21, got "+handCard.upgrades+"/"+handCard.damage);
            }
        }
    }

    private static void foresightEmptyAndMelange() {
        for(int mode=0;mode<3;mode++) {
            AbstractPlayer p=room(80579,1,0,"exordium.JawWorm","Watcher");
            cards(p.hand); cards(p.drawPile); cards(p.discardPile);
            EnergyPanel.totalCount=mode==1?3:0;
            if(mode==0) {
                enemy(0).currentHealth=5; p.currentHealth=12;
                cards(p.hand,"Dazed","Dazed","Dazed");
                give(p,ABACUS);
                p.powers.add(new JuggernautPower(p,5));
            } else if(mode==1) {
                enemy(0).currentHealth=25; p.currentHealth=13;
                cards(p.hand,"Dazed","Dazed","Dazed");
                give(p,ABACUS);
                give(p,STONE_CALENDAR,5);
            } else {
                enemy(0).currentHealth=5; p.currentHealth=12;
                cards(p.discardPile,"Strike_P","Strike_P","Strike_P","Strike_P","Strike_P");
                give(p,MELANGE);
            }
            p.powers.add(new ForesightPower(p,3));
            p.hand.applyPowers();
            sts1solver.mirror.World root=sts1solver.mirror.World.captureLive();
            QuickSession q=new QuickSession(root,3000,false);
            while(!q.finished() && !q.paused()) q.advance(15L);
            Solver.Result r=q.result();
            require(r!=null && r.win && r.planVerified && r.endHp()==1,
                    "Foresight mode="+mode+" must verify 1 HP win, got "+q.numericStatus());
            State s=capture();
            VanillaCheck.requireStep(s,Move.END_TURN);
            if(mode==0) require(s.won() && s.player.block==6,"Foresight empty piles must trigger Abacus+Juggernaut");
            if(mode==1) require(!s.won() && s.player.block==6,"Foresight empty piles must grant Abacus block");
        }
    }

    private static void malformedSelectionEdges() {
        for(String which:new String[]{"submit","legal"}) {
            for(int mode=0;mode<2;mode++) {
                AbstractPlayer p=room(80590,1);
                cards(p.hand,"Discovery"); cards(p.drawPile); cards(p.discardPile);
                EnergyPanel.totalCount=5;
                Driver.begin();
                try {
                    Legal.applyOrRefuse(VanillaCheck.action(Move.play(0,-1)));
                    Driver.settleForReplay(12);
                    String id=AbstractDungeon.cardRewardScreen.rewardGroup.get(0).cardID;
                    Action bad=mode==0
                            ? Action.selection(id+"#1,",id,"","","REWARD")
                            : Action.selection(id,id,"","","GRID");
                    if(mode==1) bad.screenKinds="|HAND";
                    boolean ok=true;
                    if("submit".equals(which)) {
                        try {
                            Class<?> gp=sts1solver.Gameplay.class;
                            java.lang.reflect.Field stamp=gp.getDeclaredField("selectionOpenAt");
                            stamp.setAccessible(true); stamp.setLong(null,1L);
                            java.lang.reflect.Method submit=gp.getDeclaredMethod("submit",Solver.Step.class);
                            submit.setAccessible(true);
                            ok=(Boolean)submit.invoke(null,new Solver.Step(bad,"",1,48,0,5,
                                    new int[]{180},new int[]{180},new String[]{"JawWorm"}));
                        } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
                    } else {
                        try { Legal.applyOrRefuse(bad); }
                        catch(ReplayException e) { ok=false; }
                    }
                    require(!ok,"Malformed selection mode="+mode+" must be refused on "+which);
                } finally { Driver.end(); }
            }
        }
    }

    private static void foresightBlasphemyAndHourglass() {
        for(boolean cube:new boolean[]{false,true}) {
            AbstractPlayer p=room(80579,1,0,"exordium.JawWorm","Watcher");
            enemy(0).currentHealth=5; p.currentHealth=2; p.currentBlock=20;
            cards(p.hand); cards(p.discardPile);
            if(cube) { cards(p.drawPile,"Strike_P"); give(p,RUNIC_CUBE); }
            else { cards(p.drawPile,"Strike_P","Strike_P","Strike_P"); give(p,CENTENNIAL_PUZZLE).atPreBattle(); }
            EnergyPanel.totalCount=3;
            cards(p.hand,"Ghostly","Ghostly","Blasphemy","Wireheading");
            p.hand.applyPowers();
            State setup=capture();
            while(p.hand.size()>0) VanillaCheck.requireStep(setup,Move.play(0,-1));
            sts1solver.mirror.World root=sts1solver.mirror.World.captureLive();
            QuickSession q=new QuickSession(root,3000,false);
            while(!q.finished() && !q.paused()) q.advance(15L);
            Solver.Result r=q.result();
            require(r!=null && r.win && r.planVerified && r.endHp()==1,
                    "Foresight after Blasphemy cube="+cube+" must verify 1 HP win, got "+q.numericStatus());
            State s=capture();
            int beforeShuffle=s.shuffle.counter();
            VanillaCheck.requireStep(s,Move.END_TURN);
            require(s.shuffle.counter()==beforeShuffle && s.player.hp==1,
                    "Foresight after Blasphemy must not shuffle before Puzzle/Cube draw");
        }
        AbstractPlayer p=room(80579,1,0,"exordium.JawWorm","Watcher");
        enemy(0).currentHealth=3; p.currentHealth=12; EnergyPanel.totalCount=0;
        cards(p.hand,"Dazed","Dazed","Dazed"); cards(p.drawPile); cards(p.discardPile);
        give(p,MERCURY_HOURGLASS);
        p.powers.add(new ForesightPower(p,3));
        p.hand.applyPowers();
        sts1solver.mirror.World root=sts1solver.mirror.World.captureLive();
        QuickSession q=new QuickSession(root,3000,false);
        while(!q.finished() && !q.paused()) q.advance(15L);
        Solver.Result r=q.result();
        require(r!=null && r.win && r.planVerified && r.endHp()==1,
                "Foresight+Mercury Hourglass must verify 1 HP win, got "+q.numericStatus());
        State s=capture();
        int beforeShuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,Move.END_TURN);
        require(s.won() && s.shuffle.counter()==beforeShuffle+1,
                "Foresight must shuffle on top before lethal Mercury Hourglass");
    }

    private static void championsBeltHorn(String action) {
        sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80; spec.relics=new String[0];
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.currentHealth=1; pools();
        cards(p.hand); cards(p.drawPile); cards(p.discardPile,"Defend_R","Defend_R","Defend_R");
        EnergyPanel.totalCount=3;
        p.powers.add(new SadisticPower(p,5));
        give(p,GREMLIN_HORN); give(p,CHAMPIONS_BELT);
        AbstractMonster boss=enemy(1);
        boss.currentHealth=3;
        Move move=Move.drink(0,1);
        if(action.equals("Fear")) bottle(p,0,FEAR_POTION);
        else if(action.endsWith("Drill")) {
            give(p,HAND_DRILL); boss.currentBlock=4; boss.currentHealth=4;
            bottle(p,0,action.equals("PoisonDrill")?POISON_POTION:WEAKEN_POTION);
        } else {
            if(action.equals("Bash")) boss.currentHealth+=8;
            if(action.equals("Beam Cell")) boss.currentHealth+=3;
            if(action.equals("Uppercut")) boss.currentHealth+=18;
            cards(p.hand,action);
            move=Move.play(0,1);
        }
        p.hand.applyPowers();
        State s=capture();
        int shuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,move);
        require(s.won() && s.hand.n==2 && p.hand.size()==2 && s.shuffle.counter()==shuffle+1,
                "Belt Weak on a dead target must leave both Horn draws intact");
    }

    private static void shockwaveHorn(int hp,boolean drill) {
        sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Gremlin Leader"; spec.maxHealth=80; spec.relics=new String[0];
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.currentHealth=1; pools();
        cards(p.hand,"Sadistic Nature","Shockwave"); cards(p.drawPile);
        cards(p.discardPile,"Defend_R","Defend_R","Defend_R","Defend_R");
        EnergyPanel.totalCount=3;
        give(p,GREMLIN_HORN); give(p,CHAMPIONS_BELT);
        enemy(0).currentHealth=enemy(1).currentHealth=11;
        enemy(2).currentHealth=hp;
        if(drill) {
            give(p,HAND_DRILL);
            for(int i=0;i<3;i++) enemy(i).currentBlock=2;
        }
        p.hand.applyPowers();
        State s=capture();
        VanillaCheck.requireStep(s,Move.play(0,-1));
        int shuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,Move.play(0,-1));
        int draws=drill && hp==15?2:0;
        require(s.won() && s.hand.n==draws && p.hand.size()==draws && s.shuffle.counter()==shuffle+(draws>0?1:0),
                "Shockwave must queue Weak and Vulnerable per target before Belt and Horn resolve");
    }

    private enum Burner { NONE, FIRST, LAST }

    private static void hourglassDeath(String protection,boolean scry,Burner burner) {
        AbstractPlayer p=room(80579,1,0,"exordium.JawWorm","Watcher");
        if(burner==Burner.FIRST) give(p,INCENSE_BURNER,5);
        enemy(0).currentHealth=3; give(p,MERCURY_HOURGLASS);
        if(burner==Burner.LAST) give(p,INCENSE_BURNER,5);
        p.currentHealth=2; p.currentBlock=20; EnergyPanel.totalCount=3;
        cards(p.drawPile); cards(p.discardPile,"Strike_P","Strike_P","Strike_P");
        cards(p.hand,"Blasphemy");
        int hp=0;
        switch(protection) {
            case "Ghostly": cards(p.hand,"Ghostly","Ghostly","Blasphemy"); hp=1; break;
            case "Tail": give(p,LIZARD_TAIL,-1); hp=40; break;
            case "TailFairy": give(p,LIZARD_TAIL,-1); bottle(p,0,FAIRY_POTION); hp=24; break;
            case "Fairy": bottle(p,0,FAIRY_POTION); hp=24; break;
        }
        if(burner==Burner.FIRST) hp=1;
        if(scry) p.hand.addToTop(CardLibrary.getCopy("Wireheading"));
        p.hand.applyPowers();
        State s=capture();
        while(p.hand.size()>0) VanillaCheck.requireStep(s,Move.play(0,-1));
        int shuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,Move.END_TURN);
        require(s.ended && s.won()==(hp>0) && s.player.hp==hp && p.currentHealth==hp
                        && s.shuffle.counter()==shuffle+(scry?1:0),
                "Lethal Hourglass must preserve Blasphemy damage and revival costs");
        if(burner!=Burner.NONE)
            require(s.counter(INCENSE_BURNER.id)==0 && p.getRelic(INCENSE_BURNER.id).counter==0,
                    "Burner must reset even when Intangible is cleared");
        if(protection.endsWith("Fairy")) require((s.potions[0]==null)==(hp==24),"Unexpected Fairy use");
        if(protection.startsWith("Tail")) require(s.counter(LIZARD_TAIL.id)==(hp==40?-2:-1),"Unexpected Tail use");
    }

    private static void inkSprayAndFeedHorn() {
        for(int bossHp:new int[]{3,7}) for(boolean horn:new boolean[]{false,true}) {
            sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80; spec.relics=new String[0];
            AbstractPlayer p=ExecutionCheck.room(spec);
            p.currentHealth=1; pools();
            cards(p.hand,"Dagger Spray"); cards(p.drawPile);
            cards(p.discardPile,"Defend_R","Defend_R","Defend_R");
            EnergyPanel.totalCount=1;
            enemy(1).currentHealth=bossHp;
            give(p,INK_BOTTLE,9);
            if(horn) give(p,GREMLIN_HORN);
            p.hand.applyPowers();
            State s=capture();
            int beforeShuffle=s.shuffle.counter();
            VanillaCheck.requireStep(s,Move.play(0,-1));
            require(s.won() && s.shuffle.counter()==beforeShuffle+(bossHp==3?0:1),
                    "Ink Bottle+Dagger Spray bossHp="+bossHp+" horn="+horn+" shuffle mismatch");
        }
        for(int mask=0;mask<4;mask++) {
            sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80; spec.relics=new String[0];
            AbstractPlayer p=ExecutionCheck.room(spec);
            p.currentHealth=1; pools();
            cards(p.hand,"Feed"); cards(p.drawPile);
            cards(p.discardPile,"Defend_R","Defend_R","Defend_R");
            EnergyPanel.totalCount=1;
            enemy(1).currentHealth=3;
            give(p,GREMLIN_HORN);
            if((mask&1)!=0) give(p,CHARONS_ASHES);
            if((mask&2)!=0) p.powers.add(new DarkEmbracePower(p,1));
            p.hand.applyPowers();
            State s=capture();
            int beforeShuffle=s.shuffle.counter();
            VanillaCheck.requireStep(s,Move.play(0,1));
            require(s.won() && s.player.hp==4 && s.shuffle.counter()==beforeShuffle+((mask&1)!=0?0:1),
                    "Feed+Horn+Ashes+DarkEmbrace mask="+mask+" mismatch");
        }
    }

    private static void poisonSadisticSpecimenAndScry() {
        for(boolean horn:new boolean[]{false,true}) {
            sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80; spec.relics=new String[0];
            AbstractPlayer p=ExecutionCheck.room(spec);
            p.currentHealth=1; pools();
            cards(p.hand); cards(p.drawPile);
            cards(p.discardPile,"Defend_R","Defend_R","Defend_R");
            EnergyPanel.totalCount=3;
            enemy(1).currentHealth=3;
            p.powers.add(new SadisticPower(p,5));
            give(p,THE_SPECIMEN);
            if(horn) give(p,GREMLIN_HORN);
            bottle(p,0,POISON_POTION);
            p.hand.applyPowers();
            State s=capture();
            int beforeCard=s.cardRandom.counter();
            VanillaCheck.requireStep(s,Move.drink(0,1));
            require(s.won() && s.cardRandom.counter()==beforeCard && s.hand.n==(horn?2:0),
                    "Poison Potion+Sadistic+Specimen horn="+horn+" must defer Specimen behind suicides");
        }
        sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80; spec.relics=new String[0];
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.currentHealth=1; pools();
        cards(p.hand); cards(p.drawPile);
        cards(p.discardPile,"Defend_R","Defend_R","Defend_R");
        EnergyPanel.totalCount=3;
        enemy(1).currentHealth=3;
        give(p,GREMLIN_HORN); give(p,MELANGE);
        bottle(p,0,FIRE_POTION);
        p.hand.applyPowers();
        sts1solver.mirror.World root=sts1solver.mirror.World.captureLive();
        QuickSession q=new QuickSession(root,3000,false);
        while(!q.finished() && !q.paused()) q.advance(15L);
        Solver.Result r=q.result();
        require(r!=null && r.win && r.planVerified && r.endHp()==1,
                "Melange+Horn Fire Potion Reptomancer must not open GRID scry");
    }

    private static void cubeEndPowersAndWhirlwindLeader() {
        for(int mode=0;mode<3;mode++) {
            sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
            spec.seed=80561L; spec.encounterKey="Reptomancer"; spec.maxHealth=80; spec.relics=new String[0];
            AbstractPlayer p=ExecutionCheck.room(spec);
            p.currentHealth=3; pools();
            cards(p.discardPile); cards(p.drawPile,"Wound");
            EnergyPanel.totalCount=3;
            enemy(1).currentHealth=3;
            give(p,RUNIC_CUBE);
            p.powers.add(new com.megacrit.cardcrawl.powers.FireBreathingPower(p,6));
            if(mode==0) { cards(p.hand,"Burn"); p.powers.add(new CombustPower(p,1,5)); }
            else if(mode==1) { cards(p.hand,"Burn"); p.powers.add(new RegenPower(p,5)); }
            else { cards(p.hand,"Burn","Burn"); p.powers.add(new CombustPower(p,1,5)); }
            p.hand.applyPowers();
            State s=capture();
            VanillaCheck.requireStep(s,Move.END_TURN);
            if(mode<2) require(s.won() && s.player.hp==1,"Cube endCards mode="+mode+" must settle before room powers");
            else require(s.ended && !s.won() && s.player.hp==0,"Two Burns must still kill player during endCards");
        }
        sts1solver.scenario.Synthetic.Spec spec=new sts1solver.scenario.Synthetic.Spec();
        spec.seed=80561L; spec.encounterKey="Gremlin Leader"; spec.maxHealth=80; spec.relics=new String[0];
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.currentHealth=1; pools();
        cards(p.hand,"Whirlwind"); cards(p.drawPile,"Defend_R");
        cards(p.discardPile,"Defend_R","Defend_R","Defend_R");
        EnergyPanel.totalCount=3;
        for(int i=0;i<AbstractDungeon.getMonsters().monsters.size();i++)
            if("GremlinLeader".equals(enemy(i).id)) enemy(i).currentHealth=3;
        give(p,GREMLIN_HORN);
        p.hand.applyPowers();
        State s=capture();
        int beforeShuffle=s.shuffle.counter();
        VanillaCheck.requireStep(s,Move.play(0,-1));
        require(s.won() && s.hand.n==2 && s.shuffle.counter()==beforeShuffle+1,
                "Whirlwind+Gremlin Leader+Horn must preserve queued 2nd Horn draw across last escape");
    }
}
