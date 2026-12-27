package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.orbs.Frost;
import com.megacrit.cardcrawl.orbs.Lightning;
import java.io.PrintWriter;
import sts1solver.drive.Driver;
import sts1solver.fast.HandOrderKernel;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

import static sts1solver.fast.TurnPlanner.*;

/** Check hand-order triggers independently of search or route selection. */
final class StatusCheck {
    private static final String S="Strike_B",D="Defend_B",B="Burn",U="Burn+",C="Decay";
    private static final String[][] HANDS={
            {S,B,D},{S,U,D},{S,C,D},{S,U,D,C,B},{S,C,D,B,U},
            {S,C,D,U,B},{C,"Miracle",U,"Dazed",B},{C,U,S,B},{U,D,C},{U,D,C},
            {U,C,B,S},{U,C,B,S},{U,C,B,S},{D,S,"Wound"}
    };
    private static AbstractPlayer setup(int variant) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
        spec.seed=73405L+variant;
        spec.relics=variant>=10?new String[]{"Orichalcum"}:new String[0];
        spec.deck=new String[]{S,D,S,D,S};
        spec.monsters=new String[]{"com.megacrit.cardcrawl.monsters.exordium.Cultist"};
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.hand.clear();
        for(String id:HANDS[variant]) {
            AbstractCard card=CardLibrary.getCopy(id.equals(U)?B:id);
            if(id.equals(U)) card.upgrade();
            p.hand.addToTop(card);
        }
        p.currentBlock=variant==2 || variant==11?1:variant==4?5:0;
        if(variant==5 || variant==12) p.orbs.set(0,new Frost());
        if(variant==7) p.currentHealth=3;
        if(variant==8 || variant==9) {
            p.orbs.set(0,new Lightning());
            AbstractDungeon.getMonsters().monsters.get(0).currentHealth=3;
            if(variant==9) p.currentHealth=1;
        }
        if(variant<=3) for(int i=0;i<5;i++) p.drawPile.addToTop(CardLibrary.getCopy(D));
        for(String id:new String[]{D,S,"Wound"}) p.discardPile.addToTop(CardLibrary.getCopy(id));
        p.hand.applyPowers();
        return p;
    }
    private static void check(int variant,PrintWriter out) {
        AbstractPlayer live=setup(variant);
        String digest=Digest.ofCurrent(),rng=RngStamp.of();
        World mirror=World.captureLive();
        Driver.begin();
        try {
            mirror.install();
            try {
                NativeTactics tactics=new NativeTactics();
                if(!tactics.inspectInstalled()) throw new AssertionError("gate="+tactics.stage());
                Input in=tactics.input();
                HandOrderKernel k=new HandOrderKernel(in,true,false);
                State s=k.root();
                ReplayPiles piles=new ReplayPiles(in);
                String problem=tactics.mismatch(s,null);
                if(problem==null) problem=piles.check();
                if(problem!=null) throw new AssertionError("initial "+problem);
                for(int turn=0;turn<2;turn++) {
                    State next=new State();
                    if(!k.step(s,next,END,0)) throw new AssertionError("numeric end");
                    boolean dead=next.loss()==in.hp;
                    boolean win=next.enemy(0)==0;
                    if(!dead && !win && !piles.expect(s,END,next)) throw new AssertionError("numeric piles");
                    Action a=tactics.bind(END,null,s,false);
                    if(a==null) throw new AssertionError("end unavailable");
                    Legal.applyOrRefuse(a);
                    Solver.answerForReplay(a);
                    mirror.trimPresentation();
                    AbstractPlayer p=AbstractDungeon.player;
                    StringBuilder discarded=new StringBuilder();
                    for(AbstractCard c:p.discardPile.group)
                        discarded.append(c.cardID).append(c.upgraded?"+ ":" ");
                    problem=dead?(p.currentHealth<=0?null:"survived"):win?
                            (p.currentHealth==in.hp-next.loss() &&
                                    AbstractDungeon.getMonsters().monsters.get(0).currentHealth<=0?null:"terminal"):
                            tactics.mismatch(next,null);
                    if(!dead && !win && problem==null) problem=piles.check();
                    out.println(variant+"\t"+turn+"\t"+next.loss()+"\t"+(in.hp-p.currentHealth)+"\t"+
                            next.shuffleCount()+"\t"+discarded+"\t"+(problem==null?"OK":problem));
                    if(problem!=null) throw new AssertionError("turn "+turn+" "+problem+" "+Digest.ofCurrent());
                    if(dead || win) return;
                    s=next;
                }
            } finally { mirror.uninstall(); }
        } finally {
            Driver.end();
            if(World.anyInstalled() || Driver.isInstalled() || live!=AbstractDungeon.player
                    || !digest.equals(Digest.ofCurrent()) || !rng.equals(RngStamp.of()))
                throw new AssertionError("live drift");
        }
    }
    static void run() throws Exception {
        int failed=0;
        try(PrintWriter out=new PrintWriter("statuses.tsv","UTF-8")) {
            out.println("case\tturn\tnumericLoss\tnativeLoss\tshuffles\tdiscard\tresult");
            for(int i=0;i<HANDS.length;i++) try { check(i,out); }
            catch(AssertionError|RuntimeException e) { failed++; out.println(i+"\t"+e); }
        }
        Log.info("ORDER STATUS rooms="+HANDS.length+" failed="+failed);
        if(failed>0) throw new AssertionError("Status failures "+failed+" see statuses.tsv");
    }
}
