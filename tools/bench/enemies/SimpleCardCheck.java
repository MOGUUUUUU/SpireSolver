package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.Frost;
import com.megacrit.cardcrawl.orbs.Lightning;
import com.megacrit.cardcrawl.powers.StrengthPower;
import com.megacrit.cardcrawl.powers.VulnerablePower;
import com.megacrit.cardcrawl.powers.WeakPower;
import com.megacrit.cardcrawl.stances.CalmStance;
import com.megacrit.cardcrawl.stances.WrathStance;
import sts1solver.drive.Driver;
import sts1solver.fast.HandOrderKernel;
import sts1solver.fast.SimpleCards;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

import static sts1solver.fast.TurnPlanner.*;

/** Execute both versions of each added card from a real captured room.
 * Compare pre-play, after play and after the next deal, including card identity. */
public final class SimpleCardCheck {
    private static final String MONSTER="com.megacrit.cardcrawl.monsters.exordium.";

    private static void check(String id,boolean upgraded,int variation) throws Exception {
        String label=id+(upgraded?"+":"")+" case="+variation;
        int kind=SimpleCards.kind(id);
        boolean area=kind==SimpleCards.BLIND || kind==SimpleCards.TRIP ||
                kind==SimpleCards.TERROR || kind==SimpleCards.INDIGNATION;
        boolean refund=kind==SimpleCards.DROPKICK || kind==SimpleCards.HEEL_HOOK;
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=72918+variation;
        spec.maxHealth=300;
        spec.relics=new String[0];
        spec.deck=new String[]{id,"Strike_R","Defend_R","Strike_R","Defend_R"};
        if(upgraded) spec.upgradeIndices=new int[]{0};
        if(kind==SimpleCards.COMPILE_DRIVER) spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
        if(kind==SimpleCards.FEAR_NO_EVIL || kind==SimpleCards.INDIGNATION)
            spec.playerClass="com.megacrit.cardcrawl.characters.Watcher";
        if(variation==2 && area) spec.monsters=new String[]{MONSTER+"Sentry",MONSTER+"Sentry"};
        else if(variation==2 && refund) spec.monsters=new String[]{MONSTER+"Cultist",MONSTER+"Cultist"};
        else if(variation==1) spec.monsters=new String[]{MONSTER+"Cultist",MONSTER+"Cultist"};
        else spec.monsters=new String[]{MONSTER+"JawWorm"};
        AbstractPlayer p=ExecutionCheck.room(spec);
        AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
        for(String card:new String[]{"Defend_R","Strike_R","Defend_R","Bash"})
            p.discardPile.addToTop(CardLibrary.getCopy(card));
        if(variation==2) p.drawPile.addToTop(CardLibrary.getCopy("Strike_R"));
        if(refund && variation>0) {
            if(kind==SimpleCards.DROPKICK) m.powers.add(new VulnerablePower(m,2,false));
            else m.powers.add(new WeakPower(m,2,false));
            if(variation==2) m.currentHealth=1;
        }
        if(kind==SimpleCards.HEAVY_BLADE && variation>0)
            p.powers.add(new StrengthPower(p,variation==1?3:-2));
        if(kind==SimpleCards.COMPILE_DRIVER && variation>0) {
            p.orbs.set(0,new Lightning());
            p.orbs.set(1,new Lightning());
            if(variation==2) p.orbs.set(2,new Frost());
        }
        if(kind==SimpleCards.INDIGNATION) p.stance=variation==0?new CalmStance():new WrathStance();
        if(kind==SimpleCards.FEAR_NO_EVIL && variation==2) p.stance=new WrathStance();
        m.applyPowers();
        p.hand.applyPowers();
        World mirror=World.captureLive();
        Driver.begin();
        try {
            mirror.install();
            try {
                NativeTactics tactics=new NativeTactics();
                if(!tactics.inspectInstalled()) throw new AssertionError(label+" rejected "+tactics.stage());
                Input in=tactics.input();
                HandOrderKernel kernel=new HandOrderKernel(in,false,false);
                State state=kernel.root();
                ReplayPiles physical=new ReplayPiles(in);
                int slot=0;
                while(slot<state.handCount() && in.cards[state.hand(slot)].kind!=kind) slot++;
                if(slot==state.handCount()) throw new AssertionError(label+" missing card");
                int token=state.hand(slot);
                int move=code(slot,token,in.cards[token].aimed?0:-1,-1,0);
                for(int step=0;step<=2;step++) {
                    String mismatch=tactics.mismatch(state,null);
                    if(mismatch==null) mismatch=physical.check();
                    if(mismatch!=null) throw new AssertionError(label+" step="+step+" "+mismatch);
                    if(step==2) break;
                    State next=new State();
                    if(!kernel.step(state,next,move,0) || !physical.expect(state,move,next))
                        throw new AssertionError(label+" numerical transition "+step);
                    Action action=tactics.bind(move,null,state,false);
                    if(action==null) throw new AssertionError(label+" unavailable action "+step);
                    Legal.applyOrRefuse(action);
                    Solver.answerForReplay(action);
                    mirror.trimPresentation();
                    state=next;
                    move=END;
                }
            } finally { mirror.uninstall(); }
        } finally { Driver.end(); }
    }

    public static void run() throws Exception {
        String[] ids={"Blind","Trip","Dropkick","Heavy Blade","Heel Hook","Outmaneuver",
                "Terror","Go for the Eyes","Compile Driver","FearNoEvil","Indignation"};
        for(String id:ids) {
            for(boolean upgraded:new boolean[]{false,true})
                for(int variant=0;variant<3;variant++) check(id,upgraded,variant);
        }
        Log.info("DUEL cards="+ids.length+" rooms="+6*ids.length+" transitions="+12*ids.length);
    }
}
