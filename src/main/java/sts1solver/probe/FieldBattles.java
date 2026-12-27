package sts1solver.probe;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.actions.GameActionManager;
import sts1solver.drive.Driver;
import sts1solver.search.Action;
import sts1solver.search.Legal;
import sts1solver.scenario.Synthetic;

import java.util.Arrays;

/**
 * A second distribution, deliberately kept separate from the fixed complex
 * suite. Every fight contains the ascension curse. Include unfamiliar turns,
 * upgraded cards, all four starting relics and different potion policies.
 */
final class FieldBattles {
    private FieldBattles() {}
    static final String[] NAMES={
        "red-start","red-nob","red-bag","red-sentries","red-boss","disabled-fire",
        "green-start","green-poison","blue-start","blue-nob","purple-start","purple-elite",
        "red-louses","red-lagavulin","green-knives","blue-powers","red-sleep"
    };
    private static final String MON="com.megacrit.cardcrawl.monsters.exordium.";
    private static final String HERO="com.megacrit.cardcrawl.characters.";

    static void configure(String name,Synthetic.Spec s) {
        s.ascension=20;
        s.relics=new String[]{"Burning Blood"};
        if(name.startsWith("green-")) {
            s.playerClass=HERO+"TheSilent"; s.maxHealth=70;
            s.relics=new String[]{"Ring of the Snake"};
            s.deck=new String[]{"Strike_G","Strike_G","Strike_G","Strike_G","Strike_G",
                    "Defend_G","Defend_G","Defend_G","Defend_G","Defend_G","Neutralize","Survivor"};
        } else if(name.startsWith("blue-")) {
            s.playerClass=HERO+"Defect"; s.maxHealth=75;
            s.relics=new String[]{"Cracked Core"};
            s.deck=new String[]{"Strike_B","Strike_B","Strike_B","Strike_B","Defend_B","Defend_B",
                    "Defend_B","Defend_B","Zap","Dualcast"};
        } else if(name.startsWith("purple-")) {
            s.playerClass=HERO+"Watcher"; s.maxHealth=72;
            s.relics=new String[]{"PureWater"};
            s.deck=new String[]{"Strike_P","Strike_P","Strike_P","Strike_P","Defend_P","Defend_P",
                    "Defend_P","Defend_P","Eruption","Vigilance"};
        }
        switch(name) {
            case "red-start": case "green-start": case "blue-start": case "purple-start": break;
            case "red-nob":
                s.monsters=new String[]{MON+"GremlinNob"};
                append(s,"Anger","Pommel Strike","Iron Wave");
                s.upgradeIndices=new int[]{9,11};
                break;
            case "red-bag":
                s.monsters=new String[]{MON+"Cultist"};
                s.relics=new String[]{"Burning Blood","Bag of Preparation"};
                append(s,"Inflame","Shrug It Off","Iron Wave","Cleave");
                s.upgradeIndices=new int[]{10};
                break;
            case "red-sentries":
                s.monsters=new String[]{MON+"Sentry",MON+"Sentry",MON+"Sentry"};
                append(s,"Cleave","Anger","Cleave","Shrug It Off");
                s.upgradeIndices=new int[]{10,11};
                break;
            case "red-boss":
                s.monsters=new String[]{MON+"SlimeBoss"};
                append(s,"Cleave","Anger","Inflame","Pommel Strike","Cleave","Shrug It Off","Iron Wave");
                s.upgradeIndices=new int[]{9,10,12,13};
                break;
            case "disabled-fire":
                s.monsters=new String[]{MON+"GremlinNob"};
                break;
            case "green-poison":
                s.monsters=new String[]{MON+"Cultist"};
                append(s,"Deadly Poison","Catalyst","Deadly Poison");
                s.upgradeIndices=new int[]{10,12,13};
                break;
            case "blue-nob":
                s.monsters=new String[]{MON+"GremlinNob"};
                append(s,"Ball Lightning","Cold Snap");
                s.upgradeIndices=new int[]{8,10};
                break;
            case "purple-elite":
                s.monsters=new String[]{MON+"GremlinNob"};
                s.upgradeIndices=new int[]{8};
                break;
            case "red-louses":
                s.monsters=new String[]{MON+"LouseNormal",MON+"LouseDefensive"};
                append(s,"Cleave","Anger");
                break;
            case "red-lagavulin":
                s.monsters=new String[]{MON+"Lagavulin"};
                append(s,"Inflame","Iron Wave","Anger");
                break;
            case "red-sleep":
                s.encounterKey=com.megacrit.cardcrawl.helpers.MonsterHelper.LAGAVULIN_ENC;
                append(s,"Inflame","Iron Wave","Anger","Pommel Strike");
                s.upgradeIndices=new int[]{9,10,12};
                break;
            case "green-knives":
                append(s,"Blade Dance","Dagger Throw","Cloak And Dagger");
                break;
            case "blue-powers":
                s.monsters=new String[]{MON+"Cultist"};
                append(s,"Defragment","Ball Lightning","Coolheaded");
                break;
            default: throw new IllegalArgumentException(name);
        }
        if(Boolean.getBoolean("sts1bench.varyDecks")) varyDeck(name,s);
        append(s,"AscendersBane");
    }
    // This is test input, independent of game RNG and of the solver.
    // Include repeated cards, new combinations and upgrades of basic cards.
    static void varyDeck(String name,Synthetic.Spec s) {
        String[] choices;
        if(name.startsWith("green-")) {
            choices=new String[]{"Blade Dance","Dagger Throw","Cloak And Dagger","Deadly Poison",
                    "Survivor","Neutralize"};
        } else if(name.startsWith("blue-")) {
            choices=new String[]{"Ball Lightning","Cold Snap","Coolheaded","Zap","Dualcast","Defragment"};
        } else if(name.startsWith("purple-")) {
            choices=new String[]{"Strike_P","Defend_P","Eruption","Vigilance"};
        } else {
            choices=new String[]{"Inflame","Pommel Strike","Shrug It Off","Iron Wave","Cleave","Anger"};
        }
        java.util.Random rng=new java.util.Random(s.seed*0x9e3779b97f4a7c15L+name.hashCode());
        int extra=1+rng.nextInt(3);
        int base=s.deck.length;
        for(int i=0;i<extra;i++) append(s,choices[rng.nextInt(choices.length)]);
        int basic=rng.nextInt(base);
        int added=base+rng.nextInt(extra);
        boolean upgraded=false;
        for(int index:s.upgradeIndices) if(index==basic) upgraded=true;
        int old=s.upgradeIndices.length;
        s.upgradeIndices=Arrays.copyOf(s.upgradeIndices,old+(upgraded?1:2));
        s.upgradeIndices[old]=added;
        if(!upgraded) s.upgradeIndices[old+1]=basic;
    }
    private static void append(Synthetic.Spec s,String... extra) {
        int offset=s.deck.length;
        s.deck=Arrays.copyOf(s.deck,offset+extra.length);
        System.arraycopy(extra,0,s.deck,offset,extra.length);
    }
    static void equip(String name,Synthetic.Spec spec) {
        String relic;
        if(name.startsWith("blue-")) relic="DataDisk";
        else if(name.startsWith("purple-")) relic="Bag of Marbles";
        else if(name.startsWith("green-")) relic="Oddly Smooth Stone";
        else if(name.equals("red-sentries") || name.equals("red-sleep")) relic="PreservedInsect";
        else if(name.equals("red-nob") || name.equals("red-lagavulin")) relic="Red Mask";
        else relic="Vajra";
        spec.relics=Arrays.copyOf(spec.relics,spec.relics.length+1);
        spec.relics[spec.relics.length-1]=relic;
    }

    // Only the harness's disposable synthetic room. Produce a second-turn
    // root with the actual action manager, including relic and enemy triggers.
    static void advance(String name,AbstractPlayer player) {
        player.currentHealth-=7;
        int initial=GameActionManager.turn;
        Driver.begin();
        try {
            Action best=null;
            int score=0;
            for(Action action:Legal.actions(0)) {
                if(!"card".equals(action.kind)) continue;
                int priority;
                switch(action.cardId) {
                    case "Deadly Poison": case "Inflame": case "Defragment": priority=6; break;
                    case "Vigilance": case "Zap": case "Cleave": case "Bash": priority=5; break;
                    case "Neutralize": case "Iron Wave": priority=4; break;
                    case "Strike_R": case "Strike_G": case "Strike_B": case "Strike_P": priority=3; break;
                    case "Defend_R": case "Defend_G": case "Defend_B": case "Defend_P": priority=2; break;
                    default: continue;
                }
                if(priority>score) { best=action; score=priority; }
            }
            if(best!=null) Legal.applyOrRefuse(best);
            Legal.applyOrRefuse(Action.endTurn());
            if(initial!=1 || GameActionManager.turn!=2 || !Driver.settled() || player.hand.isEmpty()
                    || player.currentHealth<=0 || Driver.combatOver())
                throw new IllegalStateException("Failed to produce a settled turn 2: "+name);
        } finally { Driver.end(); }
    }
    static int opening(AbstractPlayer p,Synthetic.Spec s) {
        if(p.relics.size()!=s.relics.length) throw new IllegalStateException("Missing relic");
        for(String relic:s.relics) if(!p.hasRelic(relic)) throw new IllegalStateException(relic);
        for(int i:s.upgradeIndices) if(!p.masterDeck.group.get(i).upgraded)
            throw new IllegalStateException("Missing upgrade "+i);
        if(p.hasRelic("PureWater")) {
            for(AbstractCard c:p.hand.group) if(c.cardID.equals("Miracle")) return 6;
            throw new IllegalStateException("Missing Miracle");
        }
        if(p.hasRelic("Cracked Core") && (p.orbs.isEmpty()
                || !(p.orbs.get(0) instanceof com.megacrit.cardcrawl.orbs.Lightning)))
            throw new IllegalStateException("Missing Lightning");
        return p.hasRelic("Ring of the Snake") || p.hasRelic("Bag of Preparation")?7:5;
    }
}
