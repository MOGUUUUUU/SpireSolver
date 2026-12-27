package sts1solver.search;

import com.megacrit.cardcrawl.core.AbstractCreature;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import java.util.List;
import sts1solver.drive.Driver;
import sts1solver.fast.CombatRng;
import sts1solver.fast.EnemyTurns;
import sts1solver.fast.TurnPlanner;
import sts1solver.fast.TurnPlanner.Frame;
import sts1solver.fast.TurnPlanner.Input;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/** Compare each native turn to both the opening forecast and a cold import.
 * The high player HP only keeps the passive test room alive for the trace. */
public final class DuelCheck {
    private static int amount(AbstractCreature c,String id) {
        return c.hasPower(id)?c.getPower(id).amount:0;
    }

    private static Frame frame(AbstractMonster m) {
        Frame f=new Frame();
        f.moves[0]=m.nextMove;
        if(m.intent.name().startsWith("ATTACK"))
            f.attacks[0]=m.getIntentBaseDmg()+amount(m,"Strength");
        f.armor[0]=m.currentBlock;
        f.weak=amount(AbstractDungeon.player,"Weakened");
        f.dexterity=amount(AbstractDungeon.player,"Dexterity");
        return f;
    }

    private static String visible(Frame f) {
        return f.moves[0]+"/"+f.attacks[0]+"/"+f.armor[0]+"/"+f.weak+"/"+f.dexterity;
    }

    private static boolean same(CombatRng a,CombatRng b) {
        return a.first()==b.first() && a.second()==b.second() && a.counter()==b.counter();
    }

    private static void check(String enemy,int ascension) throws Exception {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.relics=new String[0];
        spec.maxHealth=900;
        spec.ascension=ascension;
        spec.seed=912341+ascension;
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters."+enemy};
        ExecutionCheck.room(spec);
        World world=World.captureLive();
        Driver.begin();
        try {
            world.install();
            try {
                Input in=new Input();
                in.enemies=1;
                List<AbstractMonster> group=AbstractDungeon.getMonsters().monsters;
                AbstractMonster m=group.get(0);
                EnemyTurns forecast=EnemySnapshot.capture(in,frame(m),group);
                if(forecast==null) throw new AssertionError("Rejected "+enemy+" A"+ascension);
                for(int r=0;r<TurnPlanner.MAX_TURNS;r++) {
                    String label=enemy+" A"+ascension+" round="+r;
                    Frame live=frame(m),expected=forecast.apply(r);
                    CombatRng ai=EnemySnapshot.snapshot(AbstractDungeon.aiRng);
                    if(!visible(live).equals(visible(expected)) || !same(ai,forecast.aiAfter(r)))
                        throw new AssertionError(label+" expected="+visible(expected)+" actual="+visible(live));
                    EnemyTurns cold=EnemySnapshot.capture(in,live,group);
                    if(cold==null) throw new AssertionError(label+" cannot re-import");
                    if(r+1==TurnPlanner.MAX_TURNS) break;
                    if(!visible(cold.apply(1)).equals(visible(forecast.apply(r+1))) ||
                            !same(cold.aiAfter(1),forecast.aiAfter(r+1)))
                        throw new AssertionError(label+" re-import drift");
                    int hp=AbstractDungeon.player.currentHealth;
                    Action end=Action.endTurn();
                    Legal.applyOrRefuse(end);
                    Solver.answerForReplay(end);
                    world.trimPresentation();
                    int damage=hp-AbstractDungeon.player.currentHealth;
                    if(damage!=live.attacks[0] || !Driver.settled())
                        throw new AssertionError(label+" damage="+damage+" expected="+live.attacks[0]);
                }
            } finally { world.uninstall(); }
        } finally { Driver.end(); }
        if(World.anyInstalled() || Driver.isInstalled()) throw new AssertionError("Leaked test mirror");
    }

    public static void run() throws Exception {
        String[] enemies={"exordium.GremlinWizard","exordium.GremlinTsundere",
                "city.BanditBear","city.BanditLeader","city.TorchHead"};
        for(String enemy:enemies) {
            for(int a=0;a<=20;a++) check(enemy,a);
            Log.info("DUEL passed "+enemy+" A0..20");
        }
        int rooms=21*enemies.length;
        Log.info("DUEL complete rooms="+rooms+" frames="+rooms*TurnPlanner.MAX_TURNS+
                " turns="+rooms*(TurnPlanner.MAX_TURNS-1));
    }
}
