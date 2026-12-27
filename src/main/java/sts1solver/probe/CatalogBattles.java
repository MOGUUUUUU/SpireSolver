package sts1solver.probe;

import com.megacrit.cardcrawl.helpers.MonsterHelper;
import sts1solver.scenario.Synthetic;
import sts1solver.search.Solver;

import java.util.Arrays;
import java.util.TreeSet;

/** Independent A20 fixtures for card families, weak applications and targeting.
 * Record cards actually played on the separately checked path, not just the deck. */
final class CatalogBattles {
    private CatalogBattles() {}
    static final String[] NAMES={
        "red-heavy","red-slaver","green-speed","green-dash","blue-beam","blue-cycle",
        "purple-kick","purple-group","red-group","green-nob"
    };
    private static final String MON="com.megacrit.cardcrawl.monsters.exordium.";

    static void configure(String name,Synthetic.Spec s) {
        FieldBattles.configure(name.substring(0,name.indexOf('-'))+"-start",s);
        switch(name) {
            case "red-heavy":
                enemy(s,"GremlinNob","Bludgeon","Clothesline","Anger","Iron Wave");
                break;
            case "red-slaver":
                enemy(s,"SlaverBlue","Swift Strike","Good Instincts","Finesse","Flash of Steel");
                break;
            case "green-speed":
                enemy(s,"SlaverBlue","Slice","Deflect","Quick Slash","Sucker Punch");
                break;
            case "green-dash":
                enemy(s,"Cultist","Dash","Backflip","Quick Slash","Slice");
                break;
            case "blue-beam":
                enemy(s,"GremlinNob","Beam Cell","Leap","Sweeping Beam","Ball Lightning");
                break;
            case "blue-cycle":
                enemy(s,"SlaverBlue","Skim","Leap","Cold Snap","Beam Cell");
                break;
            case "purple-kick":
                enemy(s,"Cultist","WheelKick","Consecrate","Consecrate","WheelKick");
                break;
            case "purple-group":
                enemy(s,null,"Consecrate","WheelKick","Consecrate","Consecrate");
                s.upgradeIndices=new int[]{8,s.upgradeIndices[0],s.upgradeIndices[1]};
                break;
            case "red-group":
                enemy(s,null,"Inflame","Cleave","Cleave","Cleave","Anger","Iron Wave");
                break;
            case "green-nob":
                enemy(s,"GremlinNob","Dash","Slice","Deflect","Sucker Punch");
                break;
            default: throw new IllegalArgumentException(name);
        }
    }
    private static void enemy(Synthetic.Spec s,String name,String... extra) {
        if(name==null) s.encounterKey=MonsterHelper.THREE_CULTISTS_ENC;
        else s.monsters=new String[]{MON+name};
        int offset=s.deck.length;
        s.deck=Arrays.copyOf(s.deck,offset+extra.length);
        System.arraycopy(extra,0,s.deck,offset,extra.length);
        int bit=(int)(s.seed&1);
        s.upgradeIndices=new int[]{offset+bit,offset+2+bit};
    }
    static String played(Solver.Result result) {
        TreeSet<String> cards=new TreeSet<>();
        if(result!=null && result.plan!=null) for(Solver.Step step:result.plan)
            if("card".equals(step.action.kind) && step.action.cardId!=null)
                cards.add(step.action.cardId.replace(' ','_'));
        return cards.isEmpty()?"-":String.join(",",cards);
    }
}
