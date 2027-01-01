package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.*;
import com.megacrit.cardcrawl.powers.*;
import com.megacrit.cardcrawl.random.Random;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import com.megacrit.cardcrawl.unlock.UnlockTracker;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.BattlePlanner;
import sts1solver.fast.vanilla.GrowthPolicy;
import sts1solver.fast.vanilla.State;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/** Self-contained reconstructions. No access to player files or the original reports. */
public final class LocalGuards {
    private static final long WATCHER=-5785806405763922018L, IRONCLAD=-6514534059209808824L;
    private static final long SILENT=-716456677736894593L;
    private static final long COLLECTOR=117702033407027858L+33;
    private static final long EXHUME_RUN=3036626082872782709L;
    private static final long BRANCH_RUN=8307023947103525698L;
    private static final String BRANCH_RELICS="Burning Blood,Ornamental Fan,Magic Flower,Sozu,Nloth's Gift,"+
            "Molten Egg 2,Bottled Lightning,Dead Branch,Coffee Dripper,TungstenRod,Question Card,Strawberry";
    private static final String EXHUME_RELICS="Burning Blood,Oddly Smooth Stone,MawBank,Whetstone,Pandora's Box,"+
            "Red Mask,Letter Opener,Anchor,Bag of Preparation,Potion Belt,Busted Crown,Toy Ornithopter,Self Forming Clay,HornCleat";
    private static final String WATER="PureWater,Boot,Nunchaku,VioletLotus";
    private static final String LATE=WATER+",Vajra,Bag of Preparation,Sundial,Blood Vial,Membership Card,Runic Pyramid,Meat on the Bone,Pen Nib";
    private static final String EYE="Burning Blood,Bag of Preparation,Vajra,Snecko Eye";
    private static final String SNAKE="Ring of the Snake,Meat on the Bone,Lizard Tail,Akabeko,CeramicFish,Pandora's Box,Dream Catcher,Orichalcum,The Specimen,Red Mask,HoveringKite,Medical Kit";

    private static AbstractMonster enemy(int i) {
        return AbstractDungeon.getMonsters().monsters.get(i);
    }

    private static void pile(CardGroup group,String cards,boolean confused) {
        group.clear();
        for(String name:cards.split(",")) {
            AbstractCard card=CardLibrary.getCopy(name.replace("+",""));
            if(name.endsWith("+")) card.upgrade();
            if(confused && card.cost>=0)
                card.cost=card.costForTurn=AbstractDungeon.cardRandomRng.random(3);
            group.addToTop(card);
        }
    }

    // Piles are listed in engine order, draw pile bottom first. The encounter
    // seed advances by floor, with one shuffle and one intent per live enemy.
    private static AbstractPlayer room(String hero,int asc,long seed,int hp,int max,String enemies,
            String relics,String hand,String draw,AbstractPotion... belt) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=seed;
        spec.ascension=asc;
        spec.maxHealth=max;
        spec.playerClass="com.megacrit.cardcrawl.characters."+hero;
        spec.relics=relics.isEmpty()?new String[0]:relics.split(",");
        if(enemies.contains(".")) {
            spec.monsters=enemies.split(",");
            for(int i=0;i<spec.monsters.length;i++)
                spec.monsters[i]="com.megacrit.cardcrawl.monsters."+spec.monsters[i];
        } else spec.encounterKey=enemies;
        spec.deck=(hand+","+draw).replace("Miracle,","").split(",");
        for(int i=0;i<spec.deck.length;i++) {
            if(!spec.deck[i].endsWith("+")) continue;
            spec.deck[i]=spec.deck[i].replace("+","");
            int n=spec.upgradeIndices.length;
            spec.upgradeIndices=java.util.Arrays.copyOf(spec.upgradeIndices,n+1);
            spec.upgradeIndices[n]=i;
        }
        AbstractPlayer p=ExecutionCheck.room(spec,-1);
        p.maxHealth=max;
        p.currentHealth=hp;
        p.isBloodied=hp<=max/2;
        p.gameHandSize=p.masterHandSize=p.hasRelic("Snecko Eye")?7:5;
        PotionHelper.potions=new ArrayList<>();
        PotionHelper.initialize(p.chosenClass);
        p.potionSlots=Math.max(2,belt.length);
        p.potions.clear();
        for(int i=0;i<p.potionSlots;i++) {
            AbstractPotion item=i<belt.length?belt[i]:new PotionSlot(i);
            p.potions.add(item);
            if(i<belt.length && !(item instanceof PotionSlot)) {
                item.setAsObtained(i);
                PotionPolicy.setMode(i,item.ID,PotionPolicy.Mode.SMART);
            }
        }
        AbstractDungeon.cardRandomRng=new Random(seed);
        AbstractDungeon.shuffleRng=new Random(seed);
        AbstractDungeon.shuffleRng.randomLong();
        AbstractDungeon.aiRng=new Random(seed);
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) AbstractDungeon.aiRng.random(99);
        p.discardPile.clear();
        p.exhaustPile.clear();
        pile(p.hand,hand,p.hasRelic("Snecko Eye"));
        pile(p.drawPile,draw,false);
        return p;
    }

    static void opening(String id) throws Exception {
        AbstractPlayer p;
        switch(id) {
        case "hexa-chaos-fear":
        case "hexa-chaos":
        case "hexa-fear":
        case "hexa-no-potions":
            p=room("TheSilent",20,-4490920859946821181L+16,44,66,"exordium.Hexaghost",
                    "Ring of the Snake,Paper Crane,HornCleat",
                    "AscendersBane,Dash,Neutralize+,Defend_G,Survivor,Blade Dance,Defend_G",
                    "Strike_G,Acrobatics+,Strike_G,PiercingWail,Prepared+,Backflip,Defend_G,Defend_G,Grand Finale,Defend_G,Strike_G,Strike_G",
                    new DistilledChaosPotion(),new FearPotion());
            enemy(0).currentHealth=enemy(0).maxHealth=264;
            if(id.equals("hexa-fear") || id.equals("hexa-no-potions")) PotionPolicy.setMode(0,p.potions.get(0).ID,PotionPolicy.Mode.DISABLED);
            if(id.equals("hexa-chaos") || id.equals("hexa-no-potions")) PotionPolicy.setMode(1,p.potions.get(1).ID,PotionPolicy.Mode.DISABLED);
            break;
        case "heart-finale":
            p=room("TheSilent",20,-4490920859946821181L+56,74,76,"ending.CorruptHeart",
                    "Ring of the Snake,Paper Crane,HornCleat,Runic Pyramid,CultistMask,Smiling Mask,Molten Egg 2,"+
                    "Lantern,Pear,Philosopher's Stone,TheAbacus,Pocketwatch,Centennial Puzzle,Girya,Oddly Smooth Stone",
                    "AscendersBane,Grand Finale+,Defend_G,Prepared+,Wraith Form v2+,Backflip,Dash",
                    "Blade Dance,Reflex+,Survivor,Defend_G,Tactician+,Adrenaline,Acrobatics+,Defend_G,"+
                    "Concentrate,Neutralize+,Defend_G,Burst,Acrobatics+,Phantasmal Killer+,PiercingWail",
                    new DistilledChaosPotion(),new AncientPotion());
            p.gold=59;
            p.energy.energyMaster=p.energy.energy=4;
            EnergyPanel.totalCount=5; // Lantern only lasts for the opening turn.
            p.getRelic("Girya").counter=0;
            PotionPolicy.setMode(0,p.potions.get(0).ID,PotionPolicy.Mode.DISABLED);
            break;
        case "sphere-turn2":
            opening("sphere");
            State sphere=VanillaCheck.capture();
            for(Move m:new Move[]{Move.play(0,-1),Move.play(1,0),Move.play(4,-1),Move.play(5,-1,3),Move.END_TURN})
                VanillaCheck.requireStep(sphere,m);
            if(sphere.turn!=2 || sphere.player.hp!=52) throw new AssertionError(id);
            return;
        case "heart-turn3":
            opening("heart");
            State heart=VanillaCheck.capture();
            for(String row:new String[]{HEART_FIRST,HEART_SECOND}) {
                playTurn(heart,row);
                VanillaCheck.requireStep(heart,Move.END_TURN);
            }
            if(heart.turn!=3 || heart.player.hp!=70 || heart.enemy(0).hp!=711) throw new AssertionError(id);
            // The game shuffles simultaneous Ethereal triggers outside its seeded
            // streams. Fix just this known batch before taking the turn-three root.
            // All later comparisons, including restoration, remain order-sensitive.
            java.util.List<AbstractCard> exhausted=AbstractDungeon.player.exhaustPile.group;
            java.util.List<String> batch=java.util.Arrays.asList("Dazed","Void","AscendersBane");
            if(exhausted.size()!=7) throw new AssertionError("Unexpected Heart exhaust pile");
            exhausted.subList(4,7).sort(java.util.Comparator.comparingInt(c->batch.indexOf(c.cardID)));
            for(int i=0;i<3;i++)
                if(!batch.get(i).equals(exhausted.get(i+4).cardID)) throw new AssertionError("Unexpected Ethereal batch");
            return;
        case "sentries":
            p=room("Watcher",12,WATCHER+7,75,84,"3 Sentries","PureWater",
                    "Miracle,Defend_P,Strike_P,Strike_P,Vigilance,Defend_P",
                    "Wallop+,AscendersBane,Defend_P,Strike_P,Eruption,Strike_P,Pray",
                    new StrengthPotion(),new SpeedPotion());
            for(int i=0;i<3;i++) {
                AbstractMonster m=enemy(i);
                m.currentHealth=m.maxHealth=i==0?40:45;
                m.powers.add(new MetallicizePower(m,4));
                m.applyPowers();
            }
            break;
        case "guardian":
            p=room("Watcher",12,WATCHER+16,35,84,"exordium.TheGuardian","PureWater,Boot,Nunchaku",
                    "Miracle,Eruption+,Strike_P,FlurryOfBlows,Defend_P,Defend_P",
                    "Strike_P,Strike_P,Strike_P,Defend_P,AscendersBane,Vigilance,Wallop+,Pray",
                    new StrengthPotion(),new Ambrosia());
            enemy(0).currentHealth=enemy(0).maxHealth=250;
            break;
        case "parasite":
            p=room("Watcher",12,WATCHER+19,66,84,"city.ShelledParasite",WATER,
                    "Miracle,Pray,Vault,Defend_P,Defend_P,Eruption+",
                    "Strike_P,Strike_P,FlurryOfBlows,Vigilance,Strike_P,Defend_P,Wallop+,Strike_P,AscendersBane");
            enemy(0).currentHealth=enemy(0).maxHealth=74;
            enemy(0).currentBlock=14;
            AbstractDungeon.aiRng=new Random(WATCHER+19);
            Field first=enemy(0).getClass().getDeclaredField("firstMove");
            first.setAccessible(true);
            first.setBoolean(enemy(0),true);
            enemy(0).rollMove();
            enemy(0).createIntent();
            break;
        case "slavers":
            p=room("Ironclad",20,IRONCLAD+23,43,82,"Slavers",EYE,
                    "Strike_R,Bash,Dark Embrace,Pummel,AscendersBane,Defend_R,Strike_R,Defend_R,Disarm",
                    "Ghostly Armor,Shrug It Off,Second Wind,Feel No Pain,Purity,Defend_R,Shrug It Off,Offering,"+
                    "Defend_R,Spot Weakness+,True Grit+,Pommel Strike+,Double Tap+,Strike_R",
                    new BlessingOfTheForge(),new AncientPotion());
            p.gold=55;
            for(int i=0;i<3;i++) enemy(i).currentHealth=enemy(i).maxHealth=i==1?63:49;
            break;
        case "shapes-exhume": case "awakened-havoc":
            boolean boss=id.equals("awakened-havoc");
            if(boss) {
                p=room("Ironclad",20,EXHUME_RUN+50,68,78,"Awakened One",
                        EXHUME_RELICS+",Bag of Marbles,TheAbacus,Bronze Scales",
                        "Fire Breathing,Rage+,Shockwave+,Perfected Strike,Exhume,Armaments+,Offering+",
                        "Heavy Blade,Juggernaut,Body Slam+,Second Wind,Warcry+,AscendersBane,Limit Break,Exhume,"+
                        "Evolve,Ghostly,Offering,Pommel Strike,Ghostly,Power Through,Second Wind+,True Grit+,Ghostly,Finesse,Havoc+,Feed+",
                        new ExplosivePotion(),new ExplosivePotion(),new PotionSlot(2),new BlockPotion());
                p.gold=21;
            } else {
                p=room("Ironclad",20,EXHUME_RUN+44,73,74,"beyond.Exploder,beyond.Spiker,beyond.Spiker,beyond.Repulsor",
                        EXHUME_RELICS,"Second Wind+,Limit Break,Armaments+,Exhume,Exhume,Ghostly,Perfected Strike",
                        "Power Through,Second Wind,Body Slam+,Juggernaut,Ghostly,True Grit+,Havoc+,Offering,Heavy Blade,Rage+,"+
                        "Warcry+,Fire Breathing,Bash,Evolve,Shockwave+,Pommel Strike,Feed+,AscendersBane,Ghostly,Offering+",
                        new DistilledChaosPotion(),new ExplosivePotion(),new SwiftPotion(),new BlockPotion());
                p.gold=397;
                for(int i=1;i<=3;i++) {
                    byte move=(byte)(i==3?1:2);
                    enemy(i).setMove(move,i==3?AbstractMonster.Intent.DEBUFF:AbstractMonster.Intent.BUFF);
                    enemy(i).moveHistory.set(0,move);
                    enemy(i).createIntent();
                }
            }
            p.energy.energyMaster=p.energy.energy=EnergyPanel.totalCount=4;
            p.getRelic("MawBank").counter=-2;
            int[] health=boss?new int[]{54,55,320}:new int[]{33,50,48,31};
            for(int i=0;i<health.length;i++) enemy(i).currentHealth=enemy(i).maxHealth=health[i];
            break;
        case "repto-thorns":
            long seed=-214537863583139945L+40;
            p=room("Ironclad",20,seed,52,68,"Reptomancer",
                    "Burning Blood,Bronze Scales,Question Card,Magic Flower,SlaversCollar,TheAbacus,Omamori,Meat on the Bone,Ginger,Sozu",
                    "Sentinel,Shrug It Off,Shrug It Off,Defend_R,Reaper",
                    "Feel No Pain,Inflame,Cleave,AscendersBane,Seeing Red,Burning Pact,Shrug It Off,Sentinel,"+
                    "Warcry+,Sever Soul,Defend_R,Bloodletting+,Battle Trance+,Feel No Pain,Reaper,Demon Form,"+
                    "Body Slam+,Defend_R,Armaments+,Power Through,Defend_R,Headbutt,Pommel Strike+,Entrench+,Bash");
            p.gold=199;
            p.energy.energyMaster=p.energy.energy=EnergyPanel.totalCount=5;
            p.getRelic("Omamori").counter=1;
            p.potions.set(1,new PowerPotion());
            p.potions.get(1).setAsObtained(1);
            PotionPolicy.setMode(1,p.potions.get(1).ID,PotionPolicy.Mode.DISABLED);
            AbstractDungeon.monsterHpRng=new Random(seed);
            enemy(0).currentHealth=enemy(0).maxHealth=AbstractDungeon.monsterHpRng.random(20,25);
            // Reptomancer rolls once in the super call and again for A9+.
            AbstractDungeon.monsterHpRng.random(180,190);
            enemy(1).currentHealth=enemy(1).maxHealth=AbstractDungeon.monsterHpRng.random(190,200);
            enemy(2).currentHealth=enemy(2).maxHealth=AbstractDungeon.monsterHpRng.random(20,25);
            break;
        case "mass-juggernaut":
            p=room("Ironclad",20,8974868125770864983L+38,106,110,"Writhing Mass",
                    "Burning Blood,Anchor,Art of War,TheAbacus,Astrolabe,Orichalcum,CeramicFish,Bag of Preparation,Whetstone,Sozu",
                    "Flash of Steel+,Feed+,Ghostly Armor,True Grit+,Cleave+,Feed+,Shockwave+",
                    "Body Slam+,Metallicize,Armaments+,Battle Trance+,AscendersBane,Defend_R,Shrug It Off,Dark Embrace+,"+
                    "Metallicize,Feel No Pain,Defend_R,Carnage+,Defend_R,Sentinel+,Havoc+,Power Through,Juggernaut,Defend_R",
                    new SpeedPotion(),new StrengthPotion());
            p.gold=206;
            p.energy.energyMaster=p.energy.energy=EnergyPanel.totalCount=4;
            p.currentBlock=10;
            enemy(0).setMove((byte)2,AbstractMonster.Intent.ATTACK_DEFEND,enemy(0).damage.get(2).base);
            enemy(0).moveHistory.set(0,(byte)2);
            enemy(0).createIntent();
            break;
        case "book-havoc":
            p=room("Ironclad",20,2636168396956859780L+23,68,68,"Book of Stabbing",
                    "Burning Blood,Centennial Puzzle,Art of War,Toy Ornithopter,Boot,Runic Dome,Incense Burner",
                    "Brutality,Strike_R,Defend_R,Feel No Pain,Rampage",
                    "Defend_R,Dark Embrace+,Impervious,AscendersBane,Strike_R,Bloodletting+,Defend_R,Havoc+,"+
                    "Carnage,Bash,Defend_R,Dark Embrace,Armaments+,Ghostly Armor,Fiend Fire,True Grit+",
                    new CultistPotion(),new RegenPotion());
            p.gold=127;
            p.energy.energyMaster=p.energy.energy=EnergyPanel.totalCount=4;
            p.getRelic("Incense Burner").counter=4;
            enemy(0).currentHealth=enemy(0).maxHealth=172;
            // The floor seed opens with two stabs. Both A18+ intents
            // already incremented the internal stab counter once.
            enemy(0).setMove((byte)1,AbstractMonster.Intent.ATTACK,7,2,true);
            enemy(0).moveHistory.set(0,(byte)1);
            enemy(0).createIntent();
            break;
        case "heart-branch":
            p=room("Ironclad",20,BRANCH_RUN+56,116,116,"ending.CorruptHeart",
                    BRANCH_RELICS+",TheAbacus,Sundial","Burning Pact+,AscendersBane,Feed+,Bash,Defend_R",
                    "Feel No Pain,Fiend Fire,Sever Soul,Impervious,Corruption+,Strike_R,Havoc+,Entrench,Shrug It Off,"+
                    "True Grit,Demon Form,Reaper,Defend_R,Entrench,Feel No Pain,Strike_R,Body Slam+,Second Wind,"+
                    "Body Slam+,Battle Trance+,Strike_R,Feel No Pain,Barricade+,Carnage+,Second Wind,Shrug It Off,"+
                    "Dark Embrace+,Defend_R,Defend_R,Dark Embrace+,Shockwave+,Pommel Strike+",
                    new PotionSlot(0),new CultistPotion());
            p.gold=83;
            p.getRelic("Sundial").counter=0;
            branchOpening(p);
            break;
        case "twins-branch":
            p=room("Ironclad",20,BRANCH_RUN+50,112,112,"Donu and Deca",BRANCH_RELICS,
                    "Burning Pact+,Battle Trance+,Feel No Pain,Second Wind,Carnage+",
                    "Entrench,Havoc+,Feel No Pain,Shrug It Off,Bash,Sever Soul,Shrug It Off,Defend_R,Dark Embrace,"+
                    "Barricade+,Dark Embrace+,Strike_R,Body Slam+,Corruption+,Strike_R,Defend_R,Strike_R,AscendersBane,"+
                    "Reaper,Defend_R,Fiend Fire,True Grit,Body Slam+,Defend_R,Pommel Strike+,Feel No Pain,Feed+,"+
                    "Shockwave+,Demon Form,Entrench",new PotionSlot(0),new CultistPotion());
            p.gold=310;
            branchOpening(p);
            break;
        case "collector-branch":
            p=room("Ironclad",20,COLLECTOR,73,82,"Collector",
                    "Burning Blood,HornCleat,MawBank,Runic Dome,Whetstone,Torii,Membership Card,Dead Branch,Pantograph,Old Coin",
                    "AscendersBane,Shrug It Off+,Defend_R,Strike_R+,True Grit",
                    "Defend_R,Pommel Strike+,Inflame,Bloodletting+,Defend_R,Ghostly Armor+,Demon Form,Impervious,"+
                    "Defend_R,Headbutt,Corruption+,Warcry+,Seeing Red,Pommel Strike+,Bash+,True Grit+,Strike_R+",
                    new FearPotion(),new StrengthPotion());
            p.gold=355;
            p.energy.energyMaster=p.energy.energy=EnergyPanel.totalCount=4;
            p.getRelic("MawBank").counter=-2;
            // Even the Collector's fixed HP advances the stream for Torch Heads.
            AbstractDungeon.monsterHpRng=new Random(COLLECTOR);
            AbstractDungeon.monsterHpRng.random(300,300);
            fullCardPools();
            break;
        case "slavers-regen":
            p=room("TheSilent",20,8709788927121030807L+25,44,72,"Slavers",
                    "Ring of the Snake,Smiling Mask,Tiny Chest,HoveringKite",
                    "Reflex+,Strike_G,Wraith Form v2+,AscendersBane,Grand Finale,Strike_G,Blade Dance+",
                    "Terror,Survivor,Prepared+,Underhanded Strike+,All Out Attack,Defend_G,Strike_G,"+
                    "Tools of the Trade,Deadly Poison+,Strike_G,Neutralize+,Defend_G,Wraith Form v2+,Defend_G,Defend_G,Defend_G",
                    new DistilledChaosPotion(),new DexterityPotion());
            p.gold=120;
            int[] hp={49,57,52};
            for(int i=0;i<hp.length;i++) {
                AbstractMonster m=enemy(i);
                m.currentHealth=m.maxHealth=hp[i];
                m.powers.add(new RegenerateMonsterPower(m,5));
                m.applyPowers();
            }
            enemy(0).setMove((byte)4,AbstractMonster.Intent.ATTACK_DEBUFF,8);
            enemy(0).createIntent();
            break;
        case "sphere":
            p=room("Ironclad",20,IRONCLAD+29,52,84,"Sentry and Sphere",EYE+",Toxic Egg 2,Singing Bowl",
                    "Shrug It Off,Pummel,Bash,Strike_R,Defend_R,AscendersBane,Defend_R,Second Wind,Purity",
                    "Defend_R,Pommel Strike+,Feel No Pain+,Spot Weakness+,Second Wind+,Ghostly Armor,Shrug It Off,"+
                    "Strike_R,Dark Embrace,Disarm,Offering,True Grit+,Double Tap+,Strike_R,Defend_R",
                    new CultistPotion(),new AncientPotion());
            enemy(0).currentHealth=enemy(0).maxHealth=45;
            break;
        case "lagavulin":
        case "lagavulin-force":
        case "lagavulin-disabled":
            p=room("TheSilent",20,8964379317831005466L+6,49,66,"Lagavulin","Ring of the Snake",
                    "Survivor,Defend_G,Neutralize,Deadly Poison,Defend_G,AscendersBane,Strike_G",
                    "Defend_G,Reflex,Strike_G,Strike_G,Strike_G,Strike_G,Acrobatics,Acrobatics,Defend_G",
                    new BlessingOfTheForge(),new SteroidPotion());
            enemy(0).currentHealth=enemy(0).maxHealth=115;
            if(id.endsWith("-force")) PotionPolicy.setMode(0,p.potions.get(0).ID,PotionPolicy.Mode.FORCE);
            if(id.endsWith("-disabled"))
                for(int i=0;i<2;i++) PotionPolicy.setMode(i,p.potions.get(i).ID,PotionPolicy.Mode.DISABLED);
            break;
        case "heart":
            p=room("Watcher",13,1392037041422416018L+55,77,77,"ending.CorruptHeart",
                    "HolyWater,NeowsBlessing,Blood Vial,Dream Catcher,Sundial,Bottled Tornado,Pocketwatch,"+
                    "Anchor,Sozu,OrangePellets,War Paint,Yang,Incense Burner,Lizard Tail,Torii",
                    "Miracle,Miracle,Miracle,Adaptation+,WheelKick+,Wallop+,TalkToTheHand+,CrushJoints+",
                    "FearNoEvil+,Vigilance+,Strike_P+,AscendersBane,Strike_P,Eruption+,Crescendo+,Strike_P,Adaptation+");
            p.currentBlock=10;
            enemy(0).currentHealth=800;
            p.getRelic("NeowsBlessing").counter=-2;
            p.powers.clear();
            p.powers.add(new IntangiblePlayerPower(p,1));
            p.energy.energyMaster=p.energy.energy=EnergyPanel.totalCount=4;
            p.getRelic("Sundial").counter=1;
            p.getRelic("Incense Burner").counter=p.getRelic("Pocketwatch").counter=0;
            break;
        case "wish":
            p=room("Watcher",12,WATCHER+47,58,84,"beyond.GiantHead",LATE,
                    "Miracle,Defend_P,Tantrum+,Madness+,Strike_P,Halt,Wish+,Strike_P",
                    "Wallop+,Eruption+,Strike_P,Vault+,FearNoEvil,Vigilance,FlurryOfBlows,Master of Strategy,AscendersBane",
                    new SwiftPotion(),new DexterityPotion());
            head();
            break;
        case "shapes":
            p=room("Watcher",12,WATCHER+45,79,84,"beyond.Exploder,beyond.Spiker,city.SphericGuardian",LATE,
                    "Miracle,AscendersBane,Strike_P,FlurryOfBlows,Madness+,Defend_P,Wish+,Strike_P",
                    "Vault+,Eruption+,Master of Strategy,Tantrum+,Wallop+,Vigilance,FearNoEvil,Strike_P,Halt",
                    new BlessingOfTheForge(),new DexterityPotion());
            enemy(0).currentHealth=enemy(0).maxHealth=32;
            enemy(1).currentHealth=enemy(1).maxHealth=48;
            enemy(1).setMove((byte)1,AbstractMonster.Intent.ATTACK,9);
            enemy(1).moveHistory.set(0,(byte)1);
            enemy(1).createIntent();
            break;
        case "giant-head":
            p=room("TheSilent",19,SILENT+41,60,77,"beyond.GiantHead",SNAKE,
                    "Prepared,Reflex+,Crippling Poison+,Wraith Form v2+,Neutralize,Bandage Up,Eviscerate",
                    "Wraith Form v2+,Survivor,Expertise+,Wraith Form v2+,Crippling Poison,Prepared+,Malaise,"+
                    "Dodge and Roll,Night Terror,Calculated Gamble,Burst+,PiercingWail,AscendersBane,Deadly Poison,"+
                    "Catalyst,Madness,Madness,Footwork,Dagger Spray+,Madness",
                    new RegenPotion(),new SteroidPotion());
            head();
            break;
        case "maw":
            p=room("TheSilent",19,SILENT+45,77,77,"beyond.Maw",SNAKE+",HornCleat",
                    "Footwork,Madness,Dagger Spray+,Burst+,Crippling Poison,Prepared,AscendersBane",
                    "Dodge and Roll,Madness,Wraith Form v2+,Bandage Up,Neutralize,Prepared+,Deadly Poison,"+
                    "Wraith Form v2+,Survivor,Calculated Gamble,Wraith Form v2+,Madness,Night Terror,PiercingWail,"+
                    "Malaise,Crippling Poison+,Eviscerate,Reflex+,Catalyst,Expertise+",
                    new RegenPotion(),new SteroidPotion());
            break;
        case "feed":
            p=reward("Ironclad","Feed","Strike_R");
            break;
        case "hand-of-greed":
            p=reward("Ironclad","Strike_R,HandOfGreed","Defend_R");
            break;
        case "lesson":
            p=reward("Watcher","LessonLearned+","Strike_P");
            break;
        case "ritual":
            p=reward("Ironclad","RitualDagger","Strike_R");
            break;
        case "genetic":
            p=reward("Defect","Genetic Algorithm","Defend_B");
            p.powers.add(new JuggernautPower(p,6));
            break;
        case "self-repair":
            p=reward("Defect","Self Repair,Strike_B","Defend_B");
            break;
        case "wish-base":
            p=reward("Watcher","Wish,Strike_P","Defend_P");
            p.energy.energyMaster=p.energy.energy=EnergyPanel.totalCount=4;
            break;
        case "alchemy":
            p=room("TheSilent",0,79904,50,80,"exordium.Cultist","Letter Opener","Venomology","Defend_G");
            p.getRelic("Letter Opener").counter=2;
            enemy(0).currentHealth=5;
            break;
        case "thieves":
            p=room("Ironclad",0,79903,50,80,"exordium.Looter,exordium.Looter","","Strike_R","Defend_R");
            for(int i=0;i<2;i++) {
                enemy(i).currentHealth=6;
                enemy(i).setMove((byte)3,AbstractMonster.Intent.ESCAPE);
                enemy(i).createIntent();
                if(!sts1solver.reflect.Reflect.set(enemy(i).getClass(),"stolenGold",enemy(i),i==0?15:40))
                    throw new AssertionError("missing stolenGold");
            }
            break;
        default: throw new IllegalArgumentException(id);
        }
        p.hand.applyPowers();
    }

    private static void branchOpening(AbstractPlayer p) {
        p.energy.energyMaster=p.energy.energy=EnergyPanel.totalCount=5;
        p.hand.group.get(0).inBottleLightning=true;
        fullCardPools();
    }

    private static void fullCardPools() {
        // These Dead Branch runs used the full Ironclad pool.
        ArrayList<String> locked=UnlockTracker.lockedCards;
        try {
            UnlockTracker.lockedCards=new ArrayList<>();
            com.megacrit.cardcrawl.core.CardCrawlGame.dungeon.initializeCardPools();
        } finally { UnlockTracker.lockedCards=locked; }
    }

    private static AbstractPlayer reward(String hero,String hand,String draw) {
        AbstractPlayer p=room(hero,0,79902,50,80,"exordium.Cultist","",hand,draw);
        enemy(0).currentHealth=6;
        // Permanent damage and block changes follow the master card UUID.
        for(int i=0;i<p.hand.size();i++) {
            AbstractCard card=p.hand.group.get(i);
            for(AbstractCard master:p.masterDeck.group)
                if(master.cardID.equals(card.cardID)) p.hand.group.set(i,master.makeSameInstanceOf());
        }
        return p;
    }

    private static void head() {
        AbstractMonster m=enemy(0);
        m.currentHealth=m.maxHealth=520;
        m.setMove((byte)1,AbstractMonster.Intent.DEBUFF,-1);
        m.moveHistory.clear();
        m.moveHistory.add((byte)1);
        m.createIntent();
    }

    static String signature() {
        return Digest.stable(Digest.ofCurrent())+RngStamp.of()+PotionPolicy.cacheTag();
    }

    private static final String HEART_FIRST="1 6* 3* 4* 5* 2 3", HEART_SECOND="5* 8* 1 7 1 9";
    private static int playTurn(State s,String row) {
        String[] tokens=row.split(" ");
        for(String token:tokens)
            VanillaCheck.requireStep(s,Move.play(token.charAt(0)-'0',token.endsWith("*")?0:-1));
        return tokens.length;
    }

    private static void witness(int hp,int turn,String[] turns) throws Exception {
        opening("heart");
        State s=VanillaCheck.capture();
        int steps=0;
        for(int i=0;i<turns.length;i++) {
            if(i>0) {
                VanillaCheck.requireStep(s,Move.END_TURN);
                steps++;
            }
            steps+=playTurn(s,turns[i]);
        }
        if(!s.won() || s.player.hp!=hp || s.turn!=turn || s.consumed!=0 || s.counter("Lizard Tail")!=-1)
            throw new AssertionError("Heart witness failed "+s);
        Log.info("LOCAL witness heart hp="+hp+" turn="+turn+" steps="+steps);
    }

    // Each row is a turn. Zero-based hand slot, * targets the Heart.
    private static final String[] HEART_LINE={
                "3 5* 0",
                "8* 0 1 5* 0 7* 7 3 8",
                "2* 7* 4* 3* 4 1* 4 6* 6* 8* 7 8* 8* 8* 8 8* 8* 8* 8 7* 7* 7* 8* 8 7* 7*",
                "2* 4*",
                "3* 6* 5* 4* 8* 7* 0* 2 6* 7* 7* 9*",
                "0* 1*"
    };
    private static final String[] HEART_LATE_LINE={
                HEART_FIRST,HEART_SECOND,
                "4* 0 2* 4* 4* 1* 9* 2* 4 6* 8* 8* 3 5* 7* 7* 7* 8 8* 8* 8* 8 7* 7* 7* 8* 3* 7 7* 1* 5*",
                "3* 1* 4*",
                "6* 6* 1* 4* 8* 7* 3* 7* 7*"
    };
    static java.util.List<Move> heartWitness(String id) {
        boolean late=id.equals("heart-turn3");
        if(!late && !id.equals("heart")) throw new IllegalArgumentException(id);
        String[] line=late?HEART_LATE_LINE:HEART_LINE;
        java.util.List<Move> moves=new ArrayList<>();
        for(int i=late?2:0;i<line.length;i++) {
            if(!moves.isEmpty()) moves.add(Move.END_TURN);
            for(String token:line[i].split(" "))
                moves.add(Move.play(token.charAt(0)-'0',token.endsWith("*")?0:-1));
        }
        return moves;
    }
    private static void witnesses() throws Exception {
        witness(77,6,HEART_LINE);
        witness(70,5,HEART_LATE_LINE);
    }

    // Replay separately after the independent solve. The alternative starts
    // on turn six with Blade Dance and focuses all four Shivs on Taskmaster.
    private static String slaversWitness(String rootKey) throws Exception {
        opening("slavers-regen");
        State s=VanillaCheck.capture();
        if(!rootKey.equals(fingerprint(signature(),s))) throw new AssertionError("Changed Slavers witness root");
        Move end=Move.END_TURN;
        Move[] line={
            Move.play(2,-1),end,
            Move.play(3,-1),end,
            Move.play(4,0),Move.play(2,0),Move.play(0,0),Move.play(0,0),end,
            Move.play(2,2),Move.play(1,-1),Move.play(1,-1,2),Move.play(0,1),Move.drink(0,-1),end,
            Move.play(3,-1),end.with(new int[]{2}),
            Move.play(3,-1),Move.play(7,1),Move.play(5,1),Move.play(5,1),Move.play(4,1),Move.play(1,1),end,
            Move.play(0,1),Move.play(2,1),Move.play(1,1),Move.play(1,1),end,
            Move.play(7,0),Move.play(6,-1),Move.play(6,0),Move.play(8,0),Move.play(6,0),Move.play(6,0),end
        };
        for(Move move:line) VanillaCheck.requireStep(s,move);
        if(!s.won() || s.player.hp!=21 || s.turn!=8 || s.consumed!=1 || s.used!=1)
            throw new AssertionError("Regenerating Slavers witness failed "+s);
        return s.player.hp+","+s.turn;
    }

    private final PrintWriter csv;
    private final Method replay;
    private final String only=System.getProperty("sts1bench.only","");
    private final java.util.List<String> batch=java.util.Arrays.asList(
            System.getProperty("sts1bench.batch","").split(","));
    private boolean selected(String id) {
        return (only.isEmpty() || only.equals(id)) && (batch.get(0).isEmpty() || batch.contains(id));
    }
    private int count;
    private static final class Benefits {
        final int maxHp, gold;
        int upgrades, dagger, genetic, bottles;

        Benefits() {
            AbstractPlayer p=AbstractDungeon.player;
            maxHp=p.maxHealth;
            gold=p.gold;
            for(AbstractCard card:p.masterDeck.group) {
                upgrades+=card.timesUpgraded;
                if("RitualDagger".equals(card.cardID)) dagger+=card.misc;
                if("Genetic Algorithm".equals(card.cardID)) genetic+=card.misc;
            }
            for(AbstractPotion potion:p.potions) if(!(potion instanceof PotionSlot)) bottles++;
        }
    }

    LocalGuards(PrintWriter csv,String extraColumns) throws Exception {
        this.csv=csv;
        csv.println("case,startHp,hp,potions,passive,turn,gold,price,witnessHp,witnessTurn,startTurn,budgetMs,"+
                "sliceMs,rootKey,verified,postHeal,maxHpGain,upgrades,dagger,genetic,bottleDelta,"+
                "workNodes,measuredMs,winningWork,winningMs,resourceHp,growthHp,candidateLimit,searchDone,firstWinMs,nodesPerSecond"+extraColumns);
        Class<?> bench=Class.forName("sts1solver.probe.BattleBench");
        replay=bench.getDeclaredMethod("check",World.class,Solver.Result.class,java.util.function.BiFunction.class);
        replay.setAccessible(true);
    }

    static String fingerprint(String before,State opening) throws Exception {
        Method key=Class.forName("sts1solver.probe.BattleBench").getDeclaredMethod("rootKey",String.class);
        key.setAccessible(true);
        return (String)key.invoke(null,before+"|"+AbstractDungeon.ascensionLevel+"|"+opening.hash());
    }

    private void check(String id) throws Exception {
        if(!selected(id)) return;
        opening(id);
        if(id.equals("shapes-exhume")) checkExhumeGrid();
        verify(id,0,"");
    }

    private static void checkExhumeGrid() {
        ArrayList<AbstractCard> grid=new ArrayList<>();
        for(String id:new String[]{"Dazed","AscendersBane","Dazed","Feed"}) grid.add(CardLibrary.getCopy(id));
        AbstractCard wanted=grid.get(2);
        String choice=Driver.fadeChoice(grid,1,3,2);
        String fixed=Driver.choiceAt(Driver.SelectionKind.GRID,grid.size(),2,wanted);
        java.util.Collections.swap(grid,1,2);
        if(!Driver.picksFor(grid,"Dazed","","",choice).equals(java.util.Collections.singletonList(wanted)) ||
                !Driver.picksFor(grid,"Dazed","","",fixed).isEmpty())
            throw new AssertionError("Exhume must follow the same fade batch only");
        grid.set(2,CardLibrary.getCopy("Wound"));
        if(!Driver.picksFor(grid,"Dazed","","",choice).isEmpty())
            throw new AssertionError("Changed fade batch accepted");
        grid.remove(2);
        if(!Driver.picksFor(grid,"Dazed","","",choice).isEmpty())
            throw new AssertionError("Incomplete Exhume grid accepted");
    }

    void verify(String id,int beltProofNodes,String extra) throws Exception {
        verify(id,beltProofNodes,extra,true);
    }

    Solver.Result verify(String id,int beltProofNodes,String extra,boolean record) throws Exception {
        String before=signature();
        int start=AbstractDungeon.player.currentHealth;
        State opening=VanillaCheck.capture();
        String fingerprint=fingerprint(before,opening);
        Benefits initial=new Benefits();
        Log.info("LOCAL start "+id+" "+fingerprint+" "+Digest.stable(Digest.ofCurrent()));
        Solver.clearExpandFailures();
        World root=World.captureLive();
        int budget=Integer.getInteger("sts1bench.budgetMs",
                id.equals("slavers-regen")?600000:id.equals("repto-thorns")?120000:30000);
        QuickSession q=new QuickSession(root,budget,id.equals("awakened-havoc") || id.equals("twins-branch") || id.equals("heart-branch"));
        int slice=Integer.getInteger("sts1bench.sliceMs",10);
        // Check the scheduler only between complete grants. QuickSession
        // charges all time inside advance(), including GC and native replay.
        java.io.File pause=new java.io.File("pause");
        int frames=0;
        int limit=Integer.getInteger("sts1bench.limit."+id,0);
        final Solver.Result r;
        long nodes;
        double elapsed,firstWin=-1;
        boolean done;
        if(limit>0) {
            // Independent fixed-work quality run. Never report it as a timed grant.
            long begin=System.nanoTime();
            State initialState=VanillaSnapshot.forSearch();
            BattlePlanner planner=new BattlePlanner(initialState).searchToLimit();
            done=planner.advanceTo(limit);
            nodes=planner.generated();
            if(nodes>limit || (!done && nodes!=limit) || !planner.initial().same(initialState) || planner.best()==null)
                throw new AssertionError(id+" invalid candidate run "+nodes+"/"+limit);
            VanillaReplay locked=new VanillaReplay(planner);
            r=locked.verify(root,System.currentTimeMillis(),planner.generated());
            elapsed=(System.nanoTime()-begin)/1000000.0;
            if(r==null) throw new AssertionError(id+" "+locked.reason());
            budget=0;
            slice=0;
        } else {
            while(!q.finished() && !q.paused()) {
                if(frames++%20==0) while(pause.isFile()) Thread.sleep(100);
                q.advance(slice);
                if(firstWin<0 && q.verifiedWinner()!=null) firstWin=q.measuredMs();
            }
            r=q.result();
            nodes=q.workNodes();
            elapsed=q.measuredMs();
            done=q.finished();
        }
        if((limit==0 && (!"verified".equals(q.numericStatus()) || q.nodes()!=0)) || r==null || !r.win || !r.planVerified ||
                !r.completeVictory || r.escaped || r.forcedUnsatisfied || !r.lineFinished || !Solver.expandFailures().isEmpty())
            throw new AssertionError(id+" "+q.numericStatus()+" "+q.diagnostic()+" "+q.planningSummary()+" "+q.tacticalCounters());
        Benefits[] end=new Benefits[1];
        java.util.function.BiFunction<World,java.util.List<Action>,java.util.List<Solver.Step>> play=
                (world,path)->Solver.replay(world,path,null,()->{
                    end[0]=new Benefits();
                    return r.postHeal==PostCombatHealing.bound() && r.endHp()==AbstractDungeon.player.currentHealth;
                });
        boolean old=Cloner.disableCloneOpt;
        try {
            Cloner.disableCloneOpt=true;
            if(!(Boolean)replay.invoke(null,World.captureLive(),r,play)) throw new AssertionError(id+" replay failed");
        } finally { Cloner.disableCloneOpt=old; }
        String drift=VanillaCheck.mismatch(opening);
        if(World.anyInstalled() || Driver.isInstalled() || !before.equals(signature()) || drift!=null)
            throw new AssertionError(id+" changed the opening: "+drift);
        if(r.plan.get(r.plan.size()-1).turnAfter!=r.predictedTurns)
            throw new AssertionError(id+" incorrect victory turn");

        Benefits last=end[0];
        switch(id) {
            case "feed": case "hand-of-greed": case "ritual": case "genetic": case "wish-base": case "alchemy":
                if(r.growthHp!=2) throw new AssertionError(id+" growth budget "+r.growthHp);
                break;
            case "lesson": case "wish":
                if(r.growthHp!=3) throw new AssertionError(id+" upgraded growth budget "+r.growthHp);
                break;
            case "thieves":
                if(r.growthHp!=-5) throw new AssertionError(id+" expected one lost stash");
                break;
            case "self-repair":
                if(r.growthHp!=0) throw new AssertionError(id+" unexpected growth");
                break;
        }
        int gold=last.gold-initial.gold;
        if(id.equals("thieves")) {
            if(r.plan.get(0).monsterHp[1]!=0) throw new AssertionError("Missed larger stolen pile");
            gold+=40+opening.vars.get("thiefRoomGold");
        }
        if(r.goldDelta!=gold) throw new AssertionError(id+" gold "+r.goldDelta+" vs "+gold);
        int passive=0,resourceHp=0;
        for(Solver.Step step:r.plan) {
            passive+=step.passiveUsed;
            resourceHp+=step.passivePrice;
            // FORCE waives the search price, not the bottle's default value.
            if(step.action.isPotion()) resourceHp+=PotionBook.valueForId(step.action.cardId);
        }
        if(beltProofNodes>0 && (opening.required!=0 || initial.bottles!=3 || last.bottles!=0 ||
                r.potionsUsed!=3 || passive!=0))
            throw new AssertionError(id+" expected three voluntary drinks on the verified route");
        Log.info("LOCAL result "+id+" hp="+r.endHp()+" used="+r.potionsUsed+" price="+r.potionHpSpent+
                " turn="+r.predictedTurns+" gold="+r.goldDelta+" ms="+elapsed+" "+(limit>0?"candidates="+nodes:q.tacticalCounters()));
        if(!record) return r;
        int growthHp=r.growthHp;
        // Keep the original search budget and prices. Revalue the locked
        // winning line, never a different win from the default-policy probe.
        if(CombatObjective.growth()!=GrowthPolicy.DEFAULT) {
            if(r.verifiedMoves==null) throw new AssertionError(id+" missing numerical route");
            State endState=opening.copy();
            endState.growth=GrowthPolicy.DEFAULT;
            Combat combat=new Combat(endState);
            for(Move move:r.verifiedMoves) combat.step(move,false);
            if(!endState.won() || endState.player.hp!=r.endHp() || endState.turn!=r.predictedTurns)
                throw new AssertionError(id+" valuation replay diverged");
            growthHp=GrowthPolicy.credit(opening,endState);
        }
        String witness=id.equals("heart")?"77,6":id.equals("heart-turn3")?"70,5":",";
        if(id.equals("slavers-regen")) witness=slaversWitness(fingerprint);
        csv.println(id+","+start+","+r.endHp()+","+(r.potionsUsed-passive)+","+
                passive+","+r.predictedTurns+","+gold+","+r.potionHpSpent+","+witness+","+
                opening.turn+","+budget+","+slice+","+fingerprint+",1,"+r.postHeal+","+(last.maxHp-initial.maxHp)+","+
                (last.upgrades-initial.upgrades)+","+(last.dagger-initial.dagger)+","+(last.genetic-initial.genetic)+","+
                (last.bottles-initial.bottles)+","+nodes+","+elapsed+","+
                (limit>0?"":Long.toString(r.searchWork))+","+(limit>0?"":Double.toString(r.searchMillis))+","+
                resourceHp+","+growthHp+","+limit+","+done+","+
                (firstWin<0?"":Double.toString(firstWin))+","+(elapsed>0?Math.round(nodes*1000.0/elapsed):0)+extra);
        csv.flush();
        count++;
        return r;
    }

    // Independent UI exercise, outside the timed solve. This fight finds a
    // route quickly and has a large remaining frontier. Drive real frames
    // until the background worker has advanced beyond the first publication.
    private static void checkPublication() throws Exception {
        try { QuickSession.class.getMethod("background"); }
        catch(NoSuchMethodException legacy) { return; } // frozen pre-publication JAR
        opening("parasite");
        String before=signature();
        long saved=Gameplay.budgetCapForTest();
        try {
            Gameplay.setBudgetCapForTest(10000L);
            Gameplay.startQuickSolve();
            long end=System.nanoTime()+15000000000L;
            Solver.Result shown=null;
            int firstWork=-1;
            while(Gameplay.searching() && System.nanoTime()<end) {
                Gameplay.advanceQuickForTest(5);
                Solver.Result next=Gameplay.previewReplay();
                if(next==null) continue;
                if(!next.planVerified || !next.win || !next.completeVictory || !Gameplay.canExecute() ||
                        !before.equals(signature()) || World.anyInstalled() || Driver.isInstalled())
                    throw new AssertionError("Unsafe early publication "+Gameplay.battleStatus());
                if(shown!=null && next!=shown && !Solver.better(next,shown))
                    throw new AssertionError("Published a non-improvement");
                shown=next;
                if(firstWork<0) firstWork=Gameplay.quickNodesForTest();
                if(Gameplay.quickNodesForTest()>firstWork) break;
                Thread.sleep(1);
            }
            if(shown==null || !Gameplay.searching() || Gameplay.quickNodesForTest()<=firstWork)
                throw new AssertionError("No ongoing refinement "+Gameplay.battleStatus());
            int hp=AbstractDungeon.player.currentHealth;
            try {
                AbstractDungeon.player.currentHealth--;
                if(Gameplay.canExecute()) throw new AssertionError("Stale preview executable");
            } finally { AbstractDungeon.player.currentHealth=hp; }
            Gameplay.executeTurn();
            if(Gameplay.searching() || !Gameplay.executing() || shown!=Gameplay.currentPlan()
                    || World.anyInstalled() || Driver.isInstalled() || !before.equals(signature()))
                throw new AssertionError("Claim did not freeze the displayed win "+Gameplay.battleStatus());
            Log.info("PUBLICATION PASS verified, refined, stale rejected, claimed");
        } finally {
            Gameplay.stopExecution();
            Gameplay.setBudgetCapForTest(saved);
            Gameplay.reset();
        }
    }

    public static void run() throws Exception {
        try(PrintWriter out=new PrintWriter("local-guards.csv","UTF-8")) {
            LocalGuards suite=new LocalGuards(out,"");
            suite.check("feed");
            suite.check("hand-of-greed");
            suite.check("lesson");
            suite.check("ritual");
            suite.check("genetic");
            suite.check("self-repair");
            suite.check("wish-base");
            suite.check("alchemy");
            suite.check("thieves");
            suite.check("sentries");
            suite.check("guardian");
            suite.check("parasite");
            suite.check("slavers");
            // In a split run a separate JVM owns the full ten-minute grant
            // and the independent witness. Keep all other checks here.
            boolean split=Boolean.getBoolean("sts1bench.separateLong");
            if(!split) suite.check("slavers-regen");
            suite.check("sphere");
            suite.check("sphere-turn2");
            suite.check("lagavulin");
            suite.check("lagavulin-force");
            suite.check("lagavulin-disabled");
            suite.check("wish");
            suite.check("shapes");
            suite.check("giant-head");
            suite.check("maw");
            suite.check("heart");
            suite.check("heart-turn3");
            suite.check("collector-branch");
            suite.check("repto-thorns");
            suite.check("shapes-exhume");
            suite.check("awakened-havoc");
            suite.check("twins-branch");
            suite.check("heart-branch");
            suite.check("book-havoc");
            suite.check("mass-juggernaut");
            suite.check("hexa-chaos-fear");
            suite.check("hexa-chaos");
            suite.check("hexa-fear");
            suite.check("hexa-no-potions");
            suite.check("heart-finale");
            int expected=suite.batch.get(0).isEmpty()?(suite.only.isEmpty()?(split?37:38):1):suite.batch.size();
            if(suite.count!=expected || out.checkError())
                throw new AssertionError("Incomplete local results for "+suite.only);
            if(suite.selected("heart") || suite.selected("heart-turn3")) witnesses();
            if(suite.selected("parasite")) checkPublication();
        }
    }
}
