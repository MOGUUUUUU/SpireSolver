package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.helpers.RelicLibrary;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import sts1solver.scenario.Synthetic;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.GrowthPolicy;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import sts1solver.util.Log;

/** Each row is a new native encounter, including the opening shuffle, intents and relic triggers. */
public final class EncounterGuards {
    private static final String HEADER="case\thero\tencounter\tascension\tseed\tmaxHp\trelics\tdeck\t"+
            "potion\tact\tkind\tarchetype\treward\tstartHp\thand";

    // Read the physical deck from the game. Upgrades retain their original
    // type and rarity. For odd splits the first two buckets may trade one card.
    private static String deckCounts(AbstractPlayer p) {
        int n=p.masterDeck.size();
        if(n<18 || n>35) throw new AssertionError("Invalid deck size "+n);
        int[] counts=new int[6];
        for(AbstractCard card:p.masterDeck.group) {
            if(card.color!=p.getCardColor() && card.color!=AbstractCard.CardColor.COLORLESS)
                throw new AssertionError("Off-class card "+card.cardID);
            switch(card.type) {
            case ATTACK: counts[0]++; break;
            case SKILL: counts[1]++; break;
            case POWER: counts[2]++; break;
            default: throw new AssertionError("Invalid type "+card.cardID);
            }
            switch(card.rarity) {
            case COMMON: counts[3]++; break;
            case UNCOMMON: counts[4]++; break;
            case RARE: counts[5]++; break;
            default: throw new AssertionError("Invalid rarity "+card.cardID);
            }
        }
        // Largest remainder apportionment of 9:9:2. The most over- and
        // under-represented buckets may differ by at most one card of error.
        for(int i=0;i<=3;i+=3) {
            int a=20*counts[i]-9*n, b=20*counts[i+1]-9*n, c=20*counts[i+2]-2*n;
            if(Math.max(a,Math.max(b,c))-Math.min(a,Math.min(b,c))>20)
                throw new AssertionError("Invalid deck quotas "+Arrays.toString(counts));
        }
        StringBuilder fields=new StringBuilder().append(',').append(n);
        for(int count:counts) fields.append(',').append(count);
        return fields.toString();
    }

    static void open(String[] row) throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.playerClass="com.megacrit.cardcrawl.characters."+row[1];
        spec.encounterKey=row[2];
        spec.ascension=Integer.parseInt(row[3]);
        spec.seed=Long.parseLong(row[4]);
        spec.maxHealth=Integer.parseInt(row[5]);
        spec.relics=row[6].split(",");
        spec.deck=row[7].split(",");
        for(int i=0;i<spec.deck.length;i++) {
            String card=spec.deck[i];
            if(!card.endsWith("+")) continue;
            spec.deck[i]=card.substring(0,card.length()-1);
            int n=spec.upgradeIndices.length;
            spec.upgradeIndices=Arrays.copyOf(spec.upgradeIndices,n+1);
            spec.upgradeIndices[n]=i;
        }
        // Synthetic equips the registry instances. Never inherit a Happy Flower,
        // Incense Burner, Pen Nib or other counter from the preceding row.
        RelicLibrary.resetForReload();
        RelicLibrary.initialize();
        AbstractPlayer p=ExecutionCheck.room(spec,-1);
        if(p.maxHealth!=spec.maxHealth || p.currentHealth!=spec.maxHealth)
            throw new AssertionError("Incorrect starting HP "+p.currentHealth+"/"+p.maxHealth);
        p.currentHealth=Integer.parseInt(row[13]);
        p.isBloodied=p.currentHealth<=p.maxHealth/2;
        if(p.currentHealth<=0 || p.currentHealth>p.maxHealth) throw new AssertionError("Invalid HP");
        for(String relic:spec.relics) {
            if(!p.hasRelic(relic)) throw new AssertionError("Missing relic "+relic);
            // instantObtain(..., false) skipped onEquip. Restore the persistent
            // energy bonus as well as this turn's point, preserving Lantern.
            switch(relic) {
            case "Cursed Key": case "Coffee Dripper": case "Fusion Hammer":
            case "Busted Crown": case "Ectoplasm":
                p.energy.energyMaster++;
                p.energy.energy++;
                EnergyPanel.totalCount++;
                break;
            }
        }
        AbstractDungeon.actNum=Integer.parseInt(row[9]);
        PotionHelper.potions=new ArrayList<>();
        PotionHelper.initialize(p.chosenClass);
        p.potionSlots=(spec.ascension>=11?2:3)+(p.hasRelic("Potion Belt")?2:0);
        p.potions.clear();
        for(int i=0;i<p.potionSlots;i++) p.potions.add(new PotionSlot(i));
        String[] belt=row[8].split(",",-1);
        for(int i=0;i<belt.length;i++) {
            if(belt[i].isEmpty()) continue;
            AbstractPotion potion=(AbstractPotion)Class.forName("com.megacrit.cardcrawl.potions."+belt[i]).newInstance();
            p.potions.set(i,potion);
            potion.setAsObtained(i);
            PotionPolicy.setMode(i,potion.ID,PotionPolicy.Mode.SMART);
        }
        if(!row[14].isEmpty()) {
            // Permute actual physical copies, preserving master-deck UUIDs and upgrades.
            String[] fixed=row[14].split(",");
            if(fixed.length!=p.hand.size()) throw new AssertionError("Hand size");
            p.drawPile.group.addAll(p.hand.group);
            p.hand.clear();
            for(String id:fixed) {
                AbstractCard pick=null;
                for(AbstractCard c:p.drawPile.group)
                    if((c.cardID+(c.upgraded?"+":"")).equals(id)) { pick=c; break; }
                if(pick==null) throw new AssertionError("Missing hand card "+id);
                p.drawPile.group.remove(pick);
                p.hand.addToTop(pick);
            }
            for(AbstractCard c:p.drawPile.group)
                if(c.isInnate) throw new AssertionError("Innate card missing from opening hand "+c.cardID);
            p.hand.applyPowers();
        }
    }

    // For the five lethal first turns, enumerate every legal sequence with
    // at most two drinks. Any win OR surviving end turn invalidates the proof.
    private static final class BeltProof {
        int nodes;
        void visit(State s) {
            if(++nodes>200000) throw new AssertionError("Incomplete belt proof");
            if(s.lost()) return;
            if(s.ended || s.turn!=1 || !s.playerTurn || s.opening!=null)
                throw new AssertionError("Two drinks may suffice");
            Combat c=new Combat(s);
            branch(s,Move.END_TURN);
            for(int target=-1;target<s.enemies.length;target++) {
                for(int i=0;i<s.hand.n;i++)
                    if(c.canPlay(i,target)) branch(s,Move.play(i,target));
                if(s.consumed<2) for(int i=0;i<s.potions.length;i++)
                    if(c.canDrink(i,target)) branch(s,Move.drink(i,target));
            }
        }
        void branch(State s,Move move) {
            int[] ranks=new int[0];
            do {
                State next=s.copy();
                Combat c=new Combat(next);
                c.step(move.with(ranks));
                visit(next);
                ranks=c.choices.next();
            } while(ranks!=null);
        }
    }

    // Compare the historical HP objective with all allowances set to zero.
    // Reward fixtures also get an independent solve, native replay and restoration
    // check under the player defaults, before the scored run on the same opening.
    static GrowthPolicy zeroBudget() {
        java.util.Properties prices=new java.util.Properties();
        GrowthPolicy.DEFAULT.save(prices);
        prices.replaceAll((key,value)->"0");
        return new GrowthPolicy(prices);
    }

    private static String defaultGrowth(LocalGuards suite,String[] row) throws Exception {
        if(!"reward".equals(row[10])) return ",,,";
        Solver.Result result=suite.verify(row[0],0,"",false);
        int hp=result.endHp()+result.postHeal;
        int expected="repair".equals(row[12])?0:"gold".equals(row[12])?6:3;
        if(result.growthHp!=expected)
            throw new AssertionError(row[0]+" default growth "+result.growthHp+" expected "+expected);
        if("gold".equals(row[12]) && (result.goldDelta!=50 || hp<74 || result.potionsUsed!=0))
            throw new AssertionError("Expected two upgraded Hand of Greed kills with at least 74 HP");
        return ","+hp+","+result.goldDelta+","+result.growthHp;
    }

    public static void run() throws Exception {
        String only=System.getProperty("sts1bench.only","");
        String queue=System.getProperty("sts1bench.queue");
        List<String> lines=Files.readAllLines(Paths.get("encounter-guards.tsv"));
        if(lines.isEmpty() || !HEADER.equals(lines.get(0))) throw new AssertionError("Invalid encounter header");
        // The first dungeon constructor applies new-run ascension HP penalties.
        // Initialize it outside the scored rooms so -Only has the same opening.
        ExecutionCheck.room(new Synthetic.Spec(),-1);
        try(PrintWriter csv=new PrintWriter("encounter-guards.csv","UTF-8")) {
            LocalGuards suite=new LocalGuards(csv,",deckSize,attacks,skills,powers,common,uncommon,rare,beltProofNodes"+
                    ",defaultVictoryHp,defaultGold,defaultGrowthHp");
            GrowthPolicy zero=zeroBudget();
            int count=0;
            List<String> failures=new ArrayList<>();
            int assigned=0;
            for(int index=1;index<lines.size();index++) {
                String line=lines.get(index);
                String[] row=line.split("\t",-1);
                if(row.length!=15) throw new AssertionError("Invalid encounter row "+line);
                String id=row[0];
                if(!only.isEmpty() && !id.equals(only)) continue;
                // An atomic claim is never reissued, even if its owner fails.
                // Only the manifest and claim files are shared between JVMs.
                if(queue!=null) {
                    java.nio.file.Path claim=Paths.get(queue,Integer.toString(index));
                    if(!claim.toFile().createNewFile()) continue;
                    Files.write(claim,Arrays.asList(Paths.get("").toAbsolutePath().getFileName().toString()));
                }
                assigned++;
                try {
                    open(row);
                    String deck=deckCounts(AbstractDungeon.player);
                    BeltProof proof=new BeltProof();
                    if(AbstractDungeon.player.hasRelic("Potion Belt")) {
                        proof.visit(VanillaCheck.capture());
                        Log.info("BELT PROOF "+id+" nodes="+proof.nodes);
                    }
                    GrowthPolicy saved=CombatObjective.growth();
                    try {
                        CombatObjective.setGrowth(GrowthPolicy.DEFAULT);
                        String player=defaultGrowth(suite,row);
                        CombatObjective.setGrowth(zero);
                        Solver.Result fixed=suite.verify(id,proof.nodes,deck+","+proof.nodes+player,true);
                        if(fixed.growthHp!=0) throw new AssertionError("Nonzero growth allowance in HP regression");
                    } finally {
                        CombatObjective.setGrowth(saved);
                    }
                    count++;
                } catch(Exception | AssertionError e) {
                    Log.warn("Encounter failed "+id+" "+e);
                    e.printStackTrace();
                    failures.add(id);
                }
            }
            if(!failures.isEmpty() || count!=assigned || (!only.isEmpty() && count!=1) || csv.checkError())
                throw new AssertionError("Encounter guards passed="+count+" failed="+failures);
        }
    }
}
