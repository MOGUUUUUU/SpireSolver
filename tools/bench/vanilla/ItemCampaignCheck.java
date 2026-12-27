package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.powers.ArtifactPower;
import com.megacrit.cardcrawl.powers.ConfusionPower;
import com.megacrit.cardcrawl.powers.DarkEmbracePower;
import com.megacrit.cardcrawl.powers.EvolvePower;
import com.megacrit.cardcrawl.powers.FeelNoPainPower;
import com.megacrit.cardcrawl.powers.FireBreathingPower;
import com.megacrit.cardcrawl.powers.PoisonPower;
import com.megacrit.cardcrawl.powers.RupturePower;
import java.util.Random;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.Face;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.ItemIndex.Potion.*;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import static sts1solver.search.ItemCheck.*;

/** Continuous paths. A private policy RNG selects legal physical slots.
 * The game never supplies a target or a draw result to the simulation. */
final class ItemCampaignCheck {
    private enum Case {
        SHUFFLE, WOUNDS, GROUP, POISON, ASHES, CHAOS, POWERS, ORBS, STATUS,
        FADE, QUEUE, SPLIT, BOOK, BYRD, CHOSEN, FAIRY, BLAST, CALENDAR, ELIXIR_KILL
    }
    private static int roots,steps,turns,windows,shuffles,kills,cardRolls,recaptured;
    private final Case kind;
    private final int seed;
    private final Random policy;
    private State s;
    private int index;

    private ItemCampaignCheck(Case kind,int seed) {
        this.kind=kind; this.seed=seed;
        policy=new Random(seed*8191L+kind.ordinal());
    }
    static void run() {
        for(Case kind:Case.values()) for(int n=0;n<4;n++) {
            int seed=89100+n;
            test("Campaign."+kind+"."+seed,()->new ItemCampaignCheck(kind,seed).check());
        }
        if(roots>0) Log.info("ITEM CAMPAIGN roots="+roots+" steps="+steps+" turnAdvances="+turns+
                " decisions="+windows+" shuffleRng="+shuffles+" cardRandomRng="+cardRolls+" deaths="+kills+
                " recaptured="+recaptured);
    }

    private AbstractPlayer setup() {
        AbstractPlayer p;
        switch(kind) {
            case GROUP: case POISON: case BLAST: case CALENDAR: case ELIXIR_KILL: p=room(seed,3); break;
            case CHAOS: case ASHES: p=room(seed,2); break;
            case SPLIT: p=room(seed,1,19,"exordium.SlimeBoss"); break;
            case BOOK: p=room(seed,1,18,"city.BookOfStabbing"); break;
            case BYRD: p=room(seed,2,17,"city.Byrd"); break;
            case CHOSEN: p=room(seed,1,17,"city.Chosen"); break;
            default: p=room(seed,1);
        }
        p.currentHealth=p.maxHealth=200;
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.currentHealth=m.maxHealth=220;
        switch(kind) {
            case SHUFFLE:
                cards(p.hand,"Backflip","Neutralize","Defend_R");
                cards(p.drawPile,"Strike_R");
                cards(p.discardPile,"Iron Wave","Bash","Quick Slash","Strike_R","Defend_R","Flex","Cleave","Shrug It Off");
                give(p,ABACUS); give(p,SUNDIAL,2); give(p,MELANGE); give(p,GOLDEN_EYE);
                give(p,INK_BOTTLE,8); give(p,WARPED_TONGS); give(p,UNCEASING_TOP).atTurnStart();
                give(p,ICE_CREAM); give(p,CLOAK_CLASP);
                bottle(p,0,SWIFT_POTION);
                break;
            case WOUNDS:
                p.currentHealth=102;
                cards(p.hand,"Bloodletting","Hemokinesis","Offering","Blood for Blood","Defend_R");
                p.powers.add(new RupturePower(p,1));
                give(p,CENTENNIAL_PUZZLE).atBattleStart(); give(p,RUNIC_CUBE);
                give(p,TUNGSTEN_ROD); give(p,SELF_FORMING_CLAY); give(p,RED_SKULL);
                give(p,MAGIC_FLOWER); give(p,TOY_ORNITHOPTER);
                bottle(p,0,BLOOD_POTION);
                bottle(p,1,FAIRY_POTION);
                break;
            case POISON: case GROUP: case BLAST: case CALENDAR: case ELIXIR_KILL:
                cards(p.hand,"Cleave","Strike_R","Defend_R");
                enemy(0).currentHealth=3; enemy(1).currentHealth=2;
                enemy(0).powers.add(new PoisonPower(enemy(0),p,6));
                enemy(1).powers.add(new PoisonPower(enemy(1),p,3));
                enemy(2).powers.add(new ArtifactPower(enemy(2),1));
                give(p,THE_SPECIMEN); give(p,GREMLIN_HORN); give(p,SNECKO_SKULL);
                give(p,ABACUS); give(p,SUNDIAL,2);
                cards(p.drawPile,"Iron Wave");
                if(kind==Case.BLAST) bottle(p,0,EXPLOSIVE_POTION);
                if(kind==Case.CALENDAR) give(p,STONE_CALENDAR,7);
                if(kind==Case.ELIXIR_KILL) { give(p,CHARONS_ASHES); bottle(p,0,ELIXIR); }
                break;
            case ASHES:
                cards(p.hand,"Shiv","Strike_R","Wound","Dazed","Defend_R");
                cards(AbstractDungeon.srcUncommonCardPool,"Inflame","Metallicize");
                cards(AbstractDungeon.srcRareCardPool);
                cards(AbstractDungeon.srcCommonCardPool,"Shiv","Shrug It Off","Iron Wave","Cleave","Deflect");
                p.powers.add(new FeelNoPainPower(p,3));
                p.powers.add(new DarkEmbracePower(p,1));
                give(p,CHARONS_ASHES); give(p,DEAD_BRANCH); give(p,STRANGE_SPOON);
                give(p,TINGSHA); give(p,TOUGH_BANDAGES); give(p,HOVERING_KITE);
                bottle(p,0,ELIXIR);
                bottle(p,1,GAMBLERS_BREW);
                break;
            case CHAOS:
                cards(p.drawPile,"Defend_R","Shiv","Strike_R","Cleave","Bash","Shrug It Off","Strike_R");
                enemy(0).currentHealth=3;
                give(p,GREMLIN_HORN); give(p,STRANGE_SPOON); give(p,PEN_NIB,8);
                give(p,INK_BOTTLE,9); give(p,SACRED_BARK); give(p,SHURIKEN,1);
                bottle(p,0,DISTILLED_CHAOS_POTION);
                break;
            case POWERS:
                cards(p.hand,"Inflame","Strike_R","Defend_R","Metallicize","Backflip");
                p.powers.add(new ConfusionPower(p));
                give(p,ORANGE_PELLETS).atTurnStart(); give(p,BIRD_FACED_URN);
                give(p,MUMMIFIED_HAND); give(p,INK_BOTTLE,9); give(p,KUNAI,1);
                give(p,VELVET_CHOKER,0); give(p,LETTER_OPENER,1);
                bottle(p,0,SPEED_POTION);
                bottle(p,1,POWER_POTION);
                break;
            case ORBS:
                p.increaseMaxOrbSlots(3,false);
                p.channelOrb(new com.megacrit.cardcrawl.orbs.Lightning());
                p.channelOrb(new com.megacrit.cardcrawl.orbs.Dark());
                cards(p.hand,"Dualcast","Zap","Beam Cell","Defend_B");
                cards(p.drawPile,"Skim","Dualcast","Darkness","Zap","Beam Cell","Defend_B");
                give(p,GOLD_PLATED_CABLES); give(p,EMOTION_CHIP); give(p,FROZEN_CORE);
                give(p,INSERTER,1); give(p,ORICHALCUM); give(p,ICE_CREAM);
                bottle(p,0,FOCUS_POTION);
                bottle(p,1,ESSENCE_OF_DARKNESS);
                break;
            case STATUS:
                cards(p.hand,"Defend_R");
                cards(p.drawPile,"Wound");
                cards(p.discardPile,"Strike_R","Dazed","Defend_R","Burn","Bash","Wound","Strike_R","Flex","Defend_R","Wound");
                p.powers.add(new EvolvePower(p,1));
                p.powers.add(new FireBreathingPower(p,6));
                give(p,ABACUS); give(p,SUNDIAL,2); give(p,MELANGE); give(p,MEDICAL_KIT);
                bottle(p,0,SWIFT_POTION);
                break;
            case FADE:
                cards(p.hand,"Defend_R","Dazed","Defend_R","Dazed");
                cards(AbstractDungeon.srcUncommonCardPool);
                cards(AbstractDungeon.srcRareCardPool);
                cards(AbstractDungeon.srcCommonCardPool,"Cleave","Shiv","Iron Wave","Flex");
                p.powers.add(new DarkEmbracePower(p,1));
                give(p,DEAD_BRANCH); give(p,CHARONS_ASHES); give(p,ABACUS);
                break;
            case QUEUE:
                cards(p.drawPile,"Shrug It Off","Strike_R");
                cards(p.discardPile,"Bash","Strike_R","Cleave","Iron Wave","Strike_R","Defend_R","Flex","Defend_R");
                give(p,SACRED_BARK); give(p,MELANGE); give(p,INK_BOTTLE,9);
                give(p,ABACUS); give(p,SUNDIAL,2); give(p,WARPED_TONGS);
                bottle(p,0,DISTILLED_CHAOS_POTION);
                break;
            case SPLIT:
                enemy(0).currentHealth=111;
                give(p,PHILOSOPHER_STONE); give(p,ICE_CREAM); give(p,MERCURY_HOURGLASS);
                give(p,INCENSE_BURNER,4); give(p,CAPTAINS_WHEEL,1); give(p,HORN_CLEAT,1);
                bottle(p,0,LIQUID_BRONZE);
                break;
            case BOOK:
                cards(p.hand,"Backflip","Defend_R","Iron Wave","Strike_R","Shrug It Off");
                give(p,TORII); give(p,TUNGSTEN_ROD); give(p,SELF_FORMING_CLAY);
                give(p,RUNIC_CUBE); give(p,ABACUS); give(p,MEDICAL_KIT);
                bottle(p,0,LIQUID_BRONZE);
                break;
            case BYRD:
                cards(p.hand,"Twin Strike","Cleave","Sword Boomerang","Defend_R","Flex");
                give(p,BOOT); give(p,PEN_NIB,8); give(p,SHURIKEN,2); give(p,KUNAI,1);
                give(p,ICE_CREAM); give(p,RUNIC_CUBE); give(p,ABACUS); give(p,SUNDIAL,1);
                bottle(p,0,LIQUID_BRONZE);
                break;
            case CHOSEN:
                cards(p.hand,"Flex","Defend_R","Shrug It Off","Strike_R","Defend_R");
                give(p,GINGER); give(p,TURNIP); give(p,LETTER_OPENER,2);
                give(p,WARPED_TONGS); give(p,INK_BOTTLE,8); give(p,ABACUS);
                bottle(p,0,SWIFT_POTION);
                break;
            case FAIRY:
                p.currentHealth=3;
                cards(p.hand,"Offering","Defend_R","Backflip","Strike_R");
                give(p,LIZARD_TAIL); give(p,MAGIC_FLOWER); give(p,SELF_FORMING_CLAY);
                give(p,CENTENNIAL_PUZZLE).atBattleStart(); give(p,TOY_ORNITHOPTER);
                bottle(p,0,FAIRY_POTION);
                bottle(p,1,BLOOD_POTION);
                break;
            default: throw new AssertionError(kind);
        }
        return p;
    }
    private void move(Move move) {
        int before=s.turn,rng=s.shuffle.counter(),random=s.cardRandom.counter(),live=s.live();
        index++;
        try {
            // Compare an independently imported mid-combat branch without
            // replacing the state that has been running from the root.
            State resumed=index==1?null:capture();
            if(resumed!=null) new Combat(resumed).step(move);
            Combat played=step(s,move);
            if(resumed!=null) {
                String drift=VanillaCheck.mismatch(resumed);
                require(drift==null,"mid-combat capture "+drift);
                recaptured++;
            }
            steps++; turns+=s.turn-before; kills+=Math.max(0,live-s.live());
            shuffles+=s.shuffle.counter()-rng; cardRolls+=s.cardRandom.counter()-random;
            windows+=played.choices.windows().size();
        } catch(AssertionError | RuntimeException e) {
            throw new AssertionError("step="+index+" T"+before+" "+move+" "+e,e);
        }
    }
    private void first() {
        switch(kind) {
            case SHUFFLE: move(Move.drink(0,-1,2)); break;
            case WOUNDS:
                move(Move.play(0,-1)); move(Move.play(0,0)); move(Move.drink(0,-1)); break;
            case GROUP: move(Move.play(0,-1)); break;
            case POISON: case CALENDAR: move(Move.END_TURN); break;
            case BLAST: move(Move.drink(0,-1)); break;
            case ELIXIR_KILL: move(Move.drink(0,-1,1)); break;
            case ASHES:
                move(Move.drink(0,-1,3)); move(Move.drink(1,-1,2)); break;
            case CHAOS: move(Move.drink(0,-1)); break;
            case POWERS:
                move(Move.drink(0,-1)); move(Move.play(0,-1)); move(Move.drink(1,-1,1)); break;
            case ORBS: move(Move.drink(0,-1)); move(Move.play(0,-1)); move(Move.drink(1,-1)); break;
            case STATUS: move(Move.drink(0,-1,1)); break;
            case FADE: move(Move.END_TURN); break;
            case QUEUE: move(Move.drink(0,-1,1)); break;
            case SPLIT: move(Move.drink(0,-1)); move(Move.play(0,0)); move(Move.END_TURN); break;
            case BOOK: move(Move.drink(0,-1)); move(Move.END_TURN); break;
            case BYRD: move(Move.drink(0,-1)); move(Move.play(0,0)); move(Move.play(0,-1)); break;
            case CHOSEN: move(Move.END_TURN); move(Move.drink(0,-1)); break;
            case FAIRY: move(Move.play(0,-1)); move(Move.drink(1,-1)); break;
            default: throw new AssertionError(kind);
        }
    }
    private Move next() {
        Combat c=new Combat(s);
        int first=s.hand.n==0?0:policy.nextInt(s.hand.n);
        for(int i=0;i<s.hand.n;i++) {
            int slot=(first+i)%s.hand.n;
            Face card=s.card(s.hand.a[slot]);
            if(card.aimed()) {
                for(int j=0;j<s.enemies.length;j++) if(c.canPlay(slot,j)) return Move.play(slot,j);
            } else if(c.canPlay(slot,-1)) return Move.play(slot,-1);
        }
        return Move.END_TURN;
    }
    private void check() {
        AbstractPlayer player=setup();
        String live=Digest.ofCurrent(),rng=RngStamp.of();
        World fork=World.captureLive().fork();
        fork.install();
        try {
            s=capture();
            first();
            for(int round=0;round<5 && !s.ended;round++) {
                for(int j=0;j<3 && !s.ended;j++) {
                    Move candidate=next();
                    if(candidate.kind==Move.END) break;
                    move(candidate);
                }
                if(!s.ended) move(Move.END_TURN);
            }
            require(s.turn>1 || s.ended,"campaign never crossed a boundary");
            roots++;
        } finally { fork.uninstall(); }
        require(!World.anyInstalled() && AbstractDungeon.player==player &&
                live.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"campaign leaked");
    }
}
