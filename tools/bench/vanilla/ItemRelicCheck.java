package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.powers.ArtifactPower;
import com.megacrit.cardcrawl.powers.PoisonPower;
import com.megacrit.cardcrawl.powers.VulnerablePower;
import com.megacrit.cardcrawl.powers.WeakPower;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import static sts1solver.fast.vanilla.ItemIndex.Potion.*;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import static sts1solver.search.ItemCheck.*;

final class ItemRelicCheck {
    private ItemRelicCheck() {}

    static void run() {
        for(Relic type:Relic.values()) if(type.registered()) test("Carry."+type,()->{
            // Inventory was already equipped at the decision. Exercise the
            // actual play hooks separately from the opening-only effects.
            AbstractPlayer p=room(28100+type.ordinal(),1);
            give(p,type);
            step(capture(),Move.play(0,0));
        });
        cardsPlayed();
        discardExhaust();
        powersAndHp();
        turns();
        enemies();
    }

    private static void cardsPlayed() {
        test("Trigger.repeated",()->{
            AbstractPlayer p=room(78201,1);
            cards(p.hand,"Strike_R","Strike_R","Strike_R");
            give(p,SHURIKEN,1);
            give(p,KUNAI,2);
            give(p,ORNAMENTAL_FAN,2);
            give(p,PEN_NIB,8);
            give(p,NUNCHAKU,9);
            give(p,INK_BOTTLE,8);
            give(p,DUALITY);
            give(p,STRIKE_DUMMY);
            give(p,VELVET_CHOKER,3);
            State s=capture();
            for(int i=0;i<3;i++) step(s,Move.play(0,0));
            require(!new Combat(s).canPlay(0,0),"choker");
        });
        test("Trigger.letter",()->{
            AbstractPlayer p=room(78202,2);
            give(p,LETTER_OPENER,2);
            step(capture(),Move.play(1,-1));
        });
        test("Trigger.power",()->{
            AbstractPlayer p=room(78203,1);
            cards(p.hand,"Inflame","Strike_R","Defend_R","Bash","Whirlwind");
            give(p,MUMMIFIED_HAND);
            give(p,BIRD_FACED_URN);
            give(p,ORANGE_PELLETS).atTurnStart();
            p.powers.add(new WeakPower(p,2,false));
            State s=capture();
            step(s,Move.play(0,-1));
            step(s,Move.play(0,0));
            step(s,Move.play(0,-1));
        });
        test("Trigger.nibDuplicated",()->{
            AbstractPlayer p=room(78204,1);
            give(p,PEN_NIB,8);
            give(p,NECRONOMICON).atTurnStart();
            step(capture(),Move.play(2,0));
        });
        test("Trigger.chemical",()->{
            AbstractPlayer p=room(78205,2);
            cards(p.hand,"Whirlwind");
            give(p,CHEMICAL_X);
            give(p,NECRONOMICON).atTurnStart();
            step(capture(),Move.play(0,-1));
        });
        test("Trigger.wrist",()->{
            AbstractPlayer p=room(78206,1);
            p.hand.group.get(0).setCostForTurn(0);
            give(p,WRIST_BLADE);
            give(p,STRIKE_DUMMY);
            step(capture(),Move.play(0,0));
        });
        test("Trigger.hand",()->{
            AbstractPlayer p=room(78207,1);
            enemy(0).currentBlock=4;
            give(p,BOOT);
            give(p,HAND_DRILL);
            give(p,CHAMPIONS_BELT);
            step(capture(),Move.play(0,0));
        });
        test("Trigger.top",()->{
            AbstractPlayer p=room(78208,1);
            cards(p.hand,"Strike_R");
            give(p,UNCEASING_TOP).atTurnStart();
            step(capture(),Move.play(0,0));
        });
    }

    private static void discardExhaust() {
        test("Trigger.discard",()->{
            AbstractPlayer p=room(78209,2);
            give(p,HOVERING_KITE);
            give(p,TOUGH_BANDAGES);
            give(p,TINGSHA);
            bottle(p,0,GAMBLERS_BREW);
            step(capture(),Move.drink(0,-1,3));
        });
        test("Trigger.exhaust",()->{
            AbstractPlayer p=room(78210,2);
            give(p,CHARONS_ASHES);
            give(p,DEAD_BRANCH);
            bottle(p,0,ELIXIR);
            step(capture(),Move.drink(0,-1,2));
        });
        for(String id:new String[]{"Injury","Wound","Slimed"}) test("Trigger.status."+id,()->{
            AbstractPlayer p=room(78211,1);
            cards(p.hand,id,"Defend_R");
            give(p,BLUE_CANDLE);
            give(p,MEDICAL_KIT);
            give(p,CHARONS_ASHES);
            step(capture(),Move.play(0,-1));
        });
        for(int seed:new int[]{78212,78213,78214,78215}) test("Trigger.spoon."+seed,()->{
            AbstractPlayer p=room(seed,1);
            cards(p.hand,"Shiv","Shiv","Shiv");
            give(p,STRANGE_SPOON);
            give(p,CHARONS_ASHES);
            State s=capture();
            for(int i=0;i<3;i++) step(s,Move.play(0,0));
        });
        for(int left:new int[]{0,1,4}) test("Trigger.shuffle."+left,()->{
            AbstractPlayer p=room(78216,1);
            cards(p.drawPile,"Bash");
            while(p.discardPile.size()>left) p.discardPile.group.remove(0);
            give(p,ABACUS);
            give(p,SUNDIAL,2);
            bottle(p,0,SWIFT_POTION);
            step(capture(),Move.drink(0,-1));
        });
        test("Trigger.scry",()->{
            AbstractPlayer p=room(78217,1);
            cards(p.drawPile);
            cards(p.discardPile,"Strike_R","Defend_R","Bash","Inflame","Shrug It Off","Flex","Iron Wave","Cleave");
            give(p,MELANGE);
            give(p,GOLDEN_EYE);
            bottle(p,0,SWIFT_POTION);
            step(capture(),Move.drink(0,-1,2));
        });
    }

    private static void powersAndHp() {
        test("Trigger.specimen",()->{
            AbstractPlayer p=room(78218,3);
            give(p,THE_SPECIMEN);
            give(p,SNECKO_SKULL);
            give(p,GREMLIN_HORN);
            enemy(0).currentHealth=2;
            enemy(0).powers.add(new PoisonPower(enemy(0),p,5));
            step(capture(),Move.play(0,0));
        });
        test("Trigger.belt",()->{
            AbstractPlayer p=room(78219,1);
            give(p,CHAMPIONS_BELT);
            give(p,PAPER_FROG);
            bottle(p,0,FEAR_POTION);
            State s=capture();
            step(s,Move.drink(0,0));
            step(s,Move.play(0,0));
        });
        test("Trigger.health",()->{
            AbstractPlayer p=room(78220,1);
            cards(p.hand,"Bloodletting");
            p.currentHealth=42;
            give(p,RED_SKULL);
            give(p,SELF_FORMING_CLAY);
            give(p,TUNGSTEN_ROD);
            give(p,CENTENNIAL_PUZZLE).atBattleStart();
            give(p,RUNIC_CUBE);
            give(p,TOY_ORNITHOPTER);
            give(p,MAGIC_FLOWER);
            bottle(p,0,BLOOD_POTION);
            State s=capture();
            step(s,Move.play(0,-1));
            step(s,Move.drink(0,-1));
        });
        test("Trigger.tail",()->{
            AbstractPlayer p=room(78221,1);
            cards(p.hand,"Bloodletting");
            p.currentHealth=1; p.isBloodied=true;
            give(p,LIZARD_TAIL,-1);
            step(capture(),Move.play(0,-1));
        });
        test("Trigger.bloom",()->{
            AbstractPlayer p=room(78222,1);
            give(p,MARK_OF_THE_BLOOM);
            give(p,TOY_ORNITHOPTER);
            bottle(p,0,BLOOD_POTION);
            step(capture(),Move.drink(0,-1));
        });
        test("Trigger.weak",()->{
            AbstractPlayer p=room(78223,1);
            give(p,PAPER_CRANE);
            give(p,ODD_MUSHROOM);
            p.powers.add(new VulnerablePower(p,2,false));
            enemy(0).powers.add(new WeakPower(enemy(0),2,false));
            enemy(0).applyPowers();
            step(capture(),Move.END_TURN);
        });
    }

    private static void turns() {
        test("Trigger.turn",()->{
            AbstractPlayer p=room(78224,1);
            give(p,ART_OF_WAR).atTurnStart();
            give(p,HAPPY_FLOWER,2);
            give(p,HORN_CLEAT,1);
            give(p,CAPTAINS_WHEEL,2);
            give(p,INCENSE_BURNER,5);
            give(p,MERCURY_HOURGLASS);
            give(p,STONE_CALENDAR,7);
            give(p,ICE_CREAM);
            give(p,BRIMSTONE);
            give(p,DAMARU);
            give(p,ORICHALCUM);
            give(p,CLOAK_CLASP);
            step(capture(),Move.END_TURN);
        });
        test("Trigger.turnDraw",()->{
            AbstractPlayer p=room(78225,1);
            give(p,WARPED_TONGS);
            give(p,POCKETWATCH,1).atTurnStartPostDraw();
            give(p,RUNIC_PYRAMID);
            give(p,CALIPERS);
            p.currentBlock=49;
            step(capture(),Move.END_TURN);
        });
        test("Trigger.orbs",()->{
            AbstractPlayer p=room(78226,1);
            p.increaseMaxOrbSlots(3,false);
            p.channelOrb(new com.megacrit.cardcrawl.orbs.Frost());
            give(p,FROZEN_CORE);
            give(p,GOLD_PLATED_CABLES);
            give(p,INSERTER,1);
            give(p,EMOTION_CHIP).beginLongPulse();
            step(capture(),Move.END_TURN);
        });
        test("Trigger.stance",()->{
            AbstractPlayer p=room(78227,1);
            give(p,VIOLET_LOTUS);
            bottle(p,0,STANCE_POTION);
            bottle(p,1,AMBROSIA);
            State s=capture();
            step(s,Move.drink(0,-1,1));
            step(s,Move.drink(1,-1));
        });
        test("Trigger.codex",()->{
            AbstractPlayer p=room(78228,1);
            give(p,NILRYS_CODEX);
            step(capture(),Move.END_TURN.with(new int[]{1}));
        });
    }

    private static void enemies() {
        for(boolean artifact:new boolean[]{true,false}) test("Enemy.gremlin."+artifact,()->{
            AbstractPlayer p=room(78229,1,17,"exordium.GremlinFat");
            give(p,GINGER);
            give(p,TURNIP);
            give(p,TORII);
            if(artifact) p.powers.add(new ArtifactPower(p,1));
            step(capture(),Move.END_TURN);
        });
        for(boolean rod:new boolean[]{true,false}) test("Enemy.torii."+rod,()->{
            AbstractPlayer p=room(78230,1);
            p.currentBlock=enemy(0).getIntentBaseDmg()-4;
            give(p,TORII);
            if(rod) give(p,TUNGSTEN_ROD);
            State s=capture();
            step(s,Move.END_TURN);
            require(s.player.hp==(rod?48:47),"wrong remaining damage");
        });
        for(boolean noGold:new boolean[]{true,false}) test("Enemy.greed."+noGold,()->{
            AbstractPlayer p=room(78231,2);
            cards(p.hand,"HandOfGreed","Defend_R");
            enemy(0).currentHealth=8;
            give(p,BLOODY_IDOL);
            if(noGold) give(p,ECTOPLASM);
            State s=capture();
            step(s,Move.play(0,0));
            require(s.player.hp==(noGold?48:53),"bloody idol");
        });
        test("Enemy.split",()->{
            AbstractPlayer p=room(78232,1,0,"exordium.SlimeBoss");
            give(p,PHILOSOPHER_STONE);
            enemy(0).currentHealth=92;
            State s=capture();
            step(s,Move.play(0,0));
            step(s,Move.END_TURN);
            require(s.live()==2,"split missing");
            for(int i=0;i<s.enemies.length;i++) if(s.enemies[i].alive())
                require(s.enemies[i].power("Strength")==1,"spawn strength");
        });
        for(boolean blocked:new boolean[]{true,false}) test("Enemy.parasite."+blocked,()->{
            AbstractPlayer p=room(78233,1,0,"beyond.WrithingMass");
            AbstractMonster m=enemy(0);
            m.setMove((byte)4,AbstractMonster.Intent.STRONG_DEBUFF);
            m.createIntent();
            give(p,CERAMIC_FISH);
            give(p,DARKSTONE_PERIAPT);
            give(p,DU_VU_DOLL,0);
            if(blocked) give(p,OMAMORI,1);
            String live=Digest.ofCurrent(),rng=RngStamp.of();
            int hp=p.maxHealth,gold=p.gold,cards=p.masterDeck.size(),effects=AbstractDungeon.effectList.size();
            World root=World.captureLive();
            for(int i=0;i<2;i++) {
                World copy=root.fork();
                copy.install();
                try {
                    require(AbstractDungeon.player!=p && AbstractDungeon.player.masterDeck!=p.masterDeck,"shared player");
                    State s=capture();
                    step(s,Move.END_TURN);
                    require(s.growthHp==(blocked?0:-5),"only the curse penalty applies");
                    require(s.vars.get("master.Parasite")==(blocked?0:1),"permanent Parasite receipt");
                    require(s.player.maxHp==hp+(blocked?0:6) && s.gold==gold+(blocked?0:9),"curse receipt");
                    require(AbstractDungeon.player.masterDeck.size()==cards+(blocked?0:1),"master deck");
                } finally { copy.uninstall(); }
                require(!World.anyInstalled() && AbstractDungeon.player==p && p.masterDeck.size()==cards &&
                        p.maxHealth==hp && p.gold==gold && AbstractDungeon.effectList.size()==effects &&
                        live.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"live state changed");
            }
            if(!blocked) {
                // Ending the turn earns health and gold but leaves a Parasite.
                // Remove the immediate kill to exercise the only-win fallback too.
                m.currentHealth=6;
                cards(p.drawPile,"Strike_R");
                cards(p.discardPile);
                sts1solver.fast.vanilla.GrowthPolicy saved=CombatObjective.growth();
                try {
                    for(int budget:new int[]{-5,-8}) {
                        CombatObjective.setGrowth(saved.with("growth.MASS",budget));
                        for(boolean avoidable:new boolean[]{true,false}) {
                            cards(p.hand,avoidable?"Hemokinesis":"Defend_R");
                            String before=Digest.ofCurrent();
                            boolean clean=avoidable && budget==-8;
                            for(QuickSession.Mode mode:new QuickSession.Mode[]{QuickSession.Mode.FAST,QuickSession.Mode.COMPAT}) {
                                Solver.Result win=QuickSession.solve(World.captureLive(),1500,mode);
                                require(win!=null && win.win && win.planVerified && win.curses==(clean?0:1)
                                        && win.growthHp==(clean?0:budget) && win.endHp()==(clean?46:54),
                                        "curse budget "+mode+" "+budget+" "+avoidable+" "+win);
                                require(before.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()) &&
                                        p.masterDeck.size()==cards && !World.anyInstalled(),"curse solve changed live room");
                            }
                        }
                    }
                } finally { CombatObjective.setGrowth(saved); }
            }
        });
    }
}
