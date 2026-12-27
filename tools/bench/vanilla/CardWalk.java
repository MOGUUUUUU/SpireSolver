package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.io.File;
import java.util.Random;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.*;
import sts1solver.mirror.World;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.CardIndex.*;

/** Independent short trajectories. The fixture RNG is test-only and never
 * decides game events. All transitions start from numerical state before the
 * corresponding action is sent to a disposable game mirror. */
public final class CardWalk {
    private static final int WALKS=Integer.getInteger("cards.walks",32);
    private static final int LIMIT=Integer.getInteger("cards.actions",12);
    private static final int FIRST=Integer.getInteger("cards.first",0);
    private static final long SEED=Long.getLong("cards.seed",1237019L);
    private static final String CASES=System.getProperty("vanilla.cases","");
    private static final boolean MIX=Boolean.getBoolean("cards.mix");
    private static int roots,steps,errors,windows,resumed,nested,reordered;
    private static String path;

    private static String show(State s,Pile pile) {
        StringBuilder text=new StringBuilder();
        for (int i=0;i<pile.n;i++) {
            Face f=s.card(pile.a[i]);
            text.append(f).append("{").append(f.damage).append("/").append(f.block).append("} ");
        }
        return text.toString();
    }

    private static int card(Random r,int group) {
        int k;
        if (group<4 && r.nextInt(7)>0) k=group*75+1+r.nextInt(75);
        else k=APOTHEOSIS+r.nextInt(VIOLENCE-APOTHEOSIS+1);
        return k;
    }
    private static Move move(State s,Random r) {
        Combat c=new Combat(s);
        Move selected=Move.END_TURN;
        int n=0;
        for (int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if (!f.aimed()) {
                if (c.canPlay(i,-1) && r.nextInt(++n)==0) selected=Move.play(i,-1);
            } else for (int j=0;j<s.enemies.length;j++)
                if (c.canPlay(i,j) && r.nextInt(++n)==0) selected=Move.play(i,j);
        }
        return selected;
    }
    private static void walk(World w,int group,int index) {
        Random r=new Random(SEED+group*500009L+index*9199L);
        AbstractPlayer p=AbstractDungeon.player;
        EnergyPanel.totalCount=8;
        p.hand.clear(); p.drawPile.clear(); p.discardPile.clear(); p.exhaustPile.clear();
        for (AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.currentHealth=m.maxHealth=200;
        if (MIX) CardMix.deal(p,r,group,index);
        else for (int i=0;i<23;i++)
            CardProbe.add(i<6?p.hand:i<19?p.drawPile:p.discardPile,card(r,group),r.nextBoolean());
        p.hand.applyPowers();
        State state=VanillaCheck.capture();
        VanillaCompare.Physical physical=new VanillaCompare.Physical();
        path="";
        String err=VanillaCompare.mismatch(state,physical);
        if (err!=null) throw new AssertionError("start "+err);
        for (int j=0;j<LIMIT && !state.ended;j++) {
            Move next=MIX?CardMix.opening(state,group,index,j):null;
            if (next==null) next=move(state,r);
            if (Boolean.getBoolean("cards.trace")) {
                StringBuilder powers=new StringBuilder();
                for (com.megacrit.cardcrawl.powers.AbstractPower power:p.powers)
                    powers.append(power.ID).append("(").append(power.amount).append(") ");
                Log.info("CARD BEFORE "+next+" powers="+powers+" hand="+show(state,state.hand)+
                        " draw="+show(state,state.draw)+" discard="+show(state,state.discard)+" exhaust="+show(state,state.exhaust));
            }
            path+=" "+(next==Move.END_TURN?"END":id(state.card(state.hand.a[next.slot]).kind)+"@"+next.target);
            Combat cold=null;
            VanillaCompare.Physical again=null;
            if (MIX) {
                next=CardMix.decide(state,next,r);
                if (next.ranks.length>0) path+=java.util.Arrays.toString(next.ranks);
                if (j>0) {
                    cold=new Combat(VanillaCheck.capture());
                    again=new VanillaCompare.Physical();
                    err=VanillaCompare.mismatch(cold.s,again);
                    if (err!=null) throw new AssertionError("recapture "+err);
                    cold.step(next,true);
                }
            } else {
                Combat preview=new Combat(state.copy());
                preview.step(next);
                if (preview.choices.count()>0) {
                    int rank=r.nextInt(preview.choices.limit(0));
                    path+="("+rank+")";
                    next=next.with(new int[]{rank});
                }
            }
            Combat c=VanillaCheck.run(state,next);
            w.trimPresentation();
            err=VanillaCompare.mismatch(state,physical);
            if (err!=null) {
                if (Boolean.getBoolean("cards.trace"))
                    Log.info("CARD MISMATCH hand="+show(state,state.hand)+" draw="+show(state,state.draw)+
                            " discard="+show(state,state.discard)+" exhaust="+show(state,state.exhaust));
                throw new AssertionError(err);
            }
            if (cold!=null) {
                CardMix.compare(c,cold);
                err=VanillaCompare.mismatch(cold.s,again);
                if (err!=null) throw new AssertionError("cold "+err);
                resumed++;
            }
            if (c.choices.count()>1) nested++;
            for (Choices.Window win:c.choices.windows()) if (win.moved.length>0) reordered++;
            steps++;
            windows+=c.choices.count();
        }
    }
    public static void run() throws Exception {
        for (int group=0;group<5;group++) {
            CardProbe.setup(group);
            for (int index=FIRST;index<FIRST+WALKS;index++) {
                String key=group+"."+index;
                if (!CASES.isEmpty() && !CASES.equals("all") && !(","+CASES+",").contains(","+key+",")) continue;
                roots++;
                World w=CardProbe.root.fork();
                Driver.begin();
                try {
                    w.install();
                    try { walk(w,group,index); }
                    catch (RuntimeException|AssertionError failure) {
                        errors++;
                        Log.info("CARD FAIL "+key+path+" | "+failure);
                        if (Boolean.getBoolean("cards.trace")) failure.printStackTrace();
                    } finally { w.uninstall(); }
                } finally { Driver.end(); }
                if (World.anyInstalled() || Driver.isInstalled()) throw new AssertionError("mirror leaked");
            }
        }
        Log.info("CARD WALK seed="+SEED+" roots="+roots+" actions="+steps+" windows="+windows+
                " errors="+errors+" resumed="+resumed+" nested="+nested+" reordered="+reordered);
        if (errors>0 || roots==0) throw new AssertionError("CARD WALK failed "+errors+"/"+roots);
        if (!new File("completed").createNewFile()) throw new AssertionError("stale directory");
    }
}
