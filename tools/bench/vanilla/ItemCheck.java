package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.helpers.RelicLibrary;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import sts1solver.fast.vanilla.ItemIndex.Potion;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.Pile;
import sts1solver.fast.vanilla.State;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/**
 * Headless native comparisons. Run tools/bench/vanilla/check.ps1 -Entry ItemCheck.
 * Optional -Cases selects a substring of the scenario label for diagnosis.
 * Each scenario starts a new room. Later steps always use the preceding
 * prediction, never a fresh snapshot of a native result.
 */
public final class ItemCheck {
    private ItemCheck() {}
    private static final String FILTER=System.getProperty("vanilla.cases","").toLowerCase();
    private static int passed,failed,steps;
    private static String label;
    private static Throwable first;
    interface Scenario { void run() throws Exception; }

    static void test(String name,Scenario scenario) {
        if(!name.toLowerCase().contains(FILTER)) return;
        label=name;
        try {
            scenario.run();
            passed++;
        } catch(AssertionError | Exception failure) {
            Log.info("ITEM FAILED "+name+" "+failure);
            if(first==null) first=failure;
            failed++;
        }
    }
    static void require(boolean ok,String message) {
        if(!ok) throw new AssertionError(label+" "+message);
    }

    static void cards(CardGroup g,String... ids) {
        g.group.clear();
        for(String id:ids) {
            require(CardLibrary.cards.containsKey(id),"Missing card "+id);
            g.addToTop(CardLibrary.getCopy(id));
        }
    }
    private static CardGroup pool(String... ids) {
        CardGroup g=new CardGroup(CardGroup.CardGroupType.UNSPECIFIED);
        cards(g,ids);
        return g;
    }
    static AbstractPlayer room(int seed,int count) {
        return room(seed,count,0,"exordium.JawWorm");
    }
    static AbstractPlayer room(int seed,int count,int ascension,String species) {
        return room(seed,count,ascension,species,"Ironclad");
    }
    static AbstractPlayer room(int seed,int count,int ascension,String species,String hero) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.playerClass="com.megacrit.cardcrawl.characters."+hero;
        spec.seed=seed;
        spec.ascension=ascension;
        spec.deck=new String[]{"Strike_R","Defend_R","Bash","Strike_R","Defend_R"};
        spec.monsters=new String[count];
        Arrays.fill(spec.monsters,"com.megacrit.cardcrawl.monsters."+species);
        spec.relics=new String[0];
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.currentHealth=48;
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.maxHealth=m.currentHealth=180;
        cards(p.hand,spec.deck);
        cards(p.drawPile,"Bash","Strike_R","Defend_R","Strike_R","Defend_R","Bash","Defend_R","Strike_R");
        cards(p.discardPile,"Defend_R","Bash","Strike_R");
        pools();
        PotionHelper.potions=new ArrayList<>();
        PotionHelper.initialize(p.chosenClass);
        for(int i=0;i<p.potions.size();i++) p.potions.set(i,new PotionSlot(i));
        return p;
    }
    static void pools() {
        // Synthetic creates a combat without running a dungeon constructor.
        // Both sides use these actual source groups, in their given order.
        AbstractDungeon.srcCommonCardPool=pool("Body Slam","Cleave","Iron Wave","Flex","Shrug It Off","Havoc");
        AbstractDungeon.srcUncommonCardPool=pool("Inflame","Rage","Rampage","Metallicize","Searing Blow");
        AbstractDungeon.srcRareCardPool=pool("Barricade","Demon Form","Impervious","Feed","Reaper");
        AbstractDungeon.srcColorlessCardPool=pool("Blind","Dramatic Entrance","Panacea","Apotheosis","Bandage Up");
    }
    static AbstractMonster enemy(int index) { return AbstractDungeon.getMonsters().monsters.get(index); }

    static AbstractRelic give(AbstractPlayer p,Relic r) {
        AbstractRelic item=RelicLibrary.getRelic(r.id).makeCopy();
        require(item.relicId.equals(r.id),"Missing "+r);
        p.relics.add(item);
        return item;
    }
    static AbstractRelic give(AbstractPlayer p,Relic r,int counter) {
        AbstractRelic item=give(p,r);
        item.counter=counter;
        return item;
    }
    static AbstractPotion bottle(AbstractPlayer p,int index,Potion type) {
        AbstractPotion item=PotionHelper.getPotion(type.id);
        item.slot=index;
        p.potions.set(index,item);
        return item;
    }
    static State capture() {
        State s=VanillaCheck.capture();
        String diff=VanillaCheck.mismatch(s);
        require(diff==null,"root "+diff);
        return s;
    }
    private static void history(State s,Pile pile,List<AbstractCard> cards,String name) {
        require(pile.n==cards.size(),name+" length "+pile.n+" vs "+cards.size());
        for(int i=0;i<pile.n;i++)
            require(s.card(pile.a[i]).id.equals(cards.get(i).cardID),name+" wrong card at "+i);
    }
    // The old player field is independently incremented by the stock game.
    // Compare it as a second oracle, never as an input to the simulation.
    @SuppressWarnings("deprecation")
    private static void counters(State s) {
        GameActionManager a=AbstractDungeon.actionManager;
        AbstractPlayer p=AbstractDungeon.player;
        history(s,s.playedThisTurn,a.cardsPlayedThisTurn,"turn history");
        history(s,s.playedCards,a.cardsPlayedThisCombat,"combat history");
        require(s.played==p.cardsPlayedThisTurn && s.played==s.playedThisTurn.n &&
                s.playedCombat==s.playedCards.n,"inconsistent card counters");
        require(s.discarded==GameActionManager.totalDiscardedThisTurn,
                "discarded "+s.discarded+" vs "+GameActionManager.totalDiscardedThisTurn);
        require(s.vars.get("damagedThisCombat")==p.damagedThisCombat,"damage event count");
        require(s.vars.get("damageReceivedThisTurn")==GameActionManager.damageReceivedThisTurn,"turn damage");
        require(s.vars.get("damageReceivedThisCombat")==GameActionManager.damageReceivedThisCombat,"combat damage");
    }
    static Combat step(State s,Move move) {
        State frozen=s.copy(),sibling=s.copy();
        int before=frozen.hash();
        Combat played=VanillaCheck.run(s,move);
        String diff=VanillaCheck.mismatch(s);
        require(diff==null,move+" "+diff);
        require(frozen.hash()==before,"branch mutated its parent");
        new Combat(sibling).step(move);
        require(s.same(sibling),"sibling replay diverged");
        String hidden=VanillaItemSnapshot.mismatch(s,AbstractDungeon.player);
        require(hidden==null,"private state "+hidden);
        if(!s.ended) counters(s);
        steps++;
        return played;
    }
    private static void group(String name,Runnable checks) {
        int start=passed,errors=failed,actions=steps;
        checks.run();
        if(passed!=start || failed!=errors)
            Log.info("ITEM GROUP "+name+" passed="+(passed-start)+" failed="+(failed-errors)+" steps="+(steps-actions));
    }
    public static void run() throws Exception {
        ItemRegistryCheck.run();
        ItemImportCheck.run();
        group("potion",ItemPotionCheck::run);
        group("relic",ItemRelicCheck::run);
        group("opening",ItemOpeningCheck::run);
        group("queue",ItemOpeningCheck::queued);
        group("victory",ItemVictoryCheck::run);
        group("order",ItemOrderCheck::run);
        group("combo",ItemComboCheck::run);
        group("belt",ItemBeltCheck::run);
        group("brewing",ItemSupplyCheck::run);
        group("campaign",ItemCampaignCheck::run);
        Log.info("ITEM scenarios="+(passed+failed)+" passed="+passed+" failed="+failed+" steps="+steps);
        if(failed!=0) throw new AssertionError("Item differential failures "+failed,first);
        if(passed==0) throw new AssertionError("No matching item checks for "+FILTER);
        if(!new File("completed").createNewFile()) throw new AssertionError("Stale directory");
    }
}
