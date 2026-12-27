package sts1solver.search;

import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.megacrit.cardcrawl.actions.AbstractGameAction;
import com.megacrit.cardcrawl.actions.animations.VFXAction;
import com.megacrit.cardcrawl.actions.common.DamageAllEnemiesAction;
import com.megacrit.cardcrawl.actions.common.MakeTempCardInDrawPileAction;
import com.megacrit.cardcrawl.actions.utility.SFXAction;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.DamageInfo;
import com.megacrit.cardcrawl.cards.status.Wound;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.vfx.AbstractGameEffect;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import sts1solver.fast.vanilla.ItemIndex.Scope;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.scenario.Synthetic;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import static sts1solver.search.ItemCheck.*;

/** Opening actions occur before the solver's input. Let the native game
 * perform them and then test that the imported effects survive real play. */
final class ItemOpeningCheck {
    private ItemOpeningCheck() {}

    static void run() {
        for(Relic type:Relic.values()) if(type.scope==Scope.OPENING || type==DU_VU_DOLL)
            test("Opening."+type,()->opening(type));
        test("Opening."+GAMBLING_CHIP,()->opening(GAMBLING_CHIP));
    }

    static void queued() {
        // Re-enter the solver at the decision, before the queued draw,
        // powers and start-of-turn relic actions have run.
        for(Relic item:Relic.values()) if(item.registered())
            test("Toolbox."+item,()->queue(item));
    }

    private static void reject(AbstractGameAction action) {
        String board=Digest.ofCurrent(),rng=RngStamp.of();
        AbstractDungeon.actionManager.actions.add(action);
        try {
            VanillaCheck.capture();
            throw new AssertionError("accepted unrecognized opening action "+action.getClass());
        } catch(IllegalArgumentException refusal) {
            require(refusal.getMessage().contains(action.getClass().getName()),"unrelated refusal "+refusal);
        } finally {
            require(AbstractDungeon.actionManager.actions.remove(action),"capture drained the queue");
        }
        require(board.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"refusal mutated room");
    }

    private static void queue(Relic item) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=82400L+item.ordinal();
        spec.relics=item==TOOLBOX?new String[]{TOOLBOX.id}:new String[]{TOOLBOX.id,item.id};
        spec.deck=new String[]{"Strike_R","Defend_R","Bash","Strike_R",
                "Defend_R","Strike_R","Bash","Defend_R"};
        if(item==CRACKED_CORE || item==DATA_DISK || item==NUCLEAR_BATTERY ||
                item==RUNIC_CAPACITOR || item==SYMBIOTIC_VIRUS || item==GOLD_PLATED_CABLES ||
                item==INSERTER || item==FROZEN_CORE)
            spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
        pools();
        AbstractPlayer p=pending(spec);
        PotionHelper.potions=new ArrayList<>();
        PotionHelper.initialize(p.chosenClass);
        require(p.hasRelic(item.id) && VanillaOpening.ready(),"missing relic or pending choice");
        if(item==CULTIST_MASK) reject(new SFXAction("NOT_A_STOCK_CULTIST_VOICE"));
        if(item==NUCLEAR_BATTERY) reject(new VFXAction(new AbstractGameEffect() {
            public void render(SpriteBatch batch) {}
            public void dispose() {}
            public void update() { throw new AssertionError("unknown effect executed"); }
        }));
        if(item==MARK_OF_PAIN) reject(new MakeTempCardInDrawPileAction(new Wound(),2,false,true));
        if(item==MERCURY_HOURGLASS) reject(new DamageAllEnemiesAction(null,new int[]{4},
                DamageInfo.DamageType.THORNS,AbstractGameAction.AttackEffect.BLUNT_LIGHT));
        State s=capture();
        require(s.opening!=null,"lost opening state");
        step(s,item==GAMBLING_CHIP?Move.select(1,2):Move.select(item.ordinal()%3));
        require(s.opening==null && !AbstractDungeon.isScreenUp,"opening did not settle");
    }

    private static void opening(Relic type) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=45600L+type.ordinal();
        spec.deck=new String[]{"Strike_R","Defend_R","Strike_R","Defend_R","Strike_R"};
        spec.relics=new String[]{type.id};
        if(type==CRACKED_CORE || type==DATA_DISK || type==NUCLEAR_BATTERY ||
                type==RUNIC_CAPACITOR || type==SYMBIOTIC_VIRUS)
            spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
        pools();
        int count=type==HOLY_WATER || type==NINJA_SCROLL?8:type==ENCHIRIDION || type==PURE_WATER?6:5;
        AbstractPlayer p=type==TOOLBOX || type==GAMBLING_CHIP?screen(spec,type):ExecutionCheck.room(spec,count);
        require(p.hasRelic(type.id),"missing opening relic");
        PotionHelper.potions=new ArrayList<>();
        PotionHelper.initialize(p.chosenClass);
        State s=capture();
        if(type==GAMBLING_CHIP) step(s,Move.select(2));
        if(enemy(0).currentHealth>20) {
            int slot=0;
            while(slot<s.hand.n && !s.card(s.hand.a[slot]).id.equals("Strike_R")) slot++;
            require(slot<s.hand.n,"no opening attack");
            step(s,Move.play(slot,0));
        }
        step(s,Move.END_TURN);
    }
    static AbstractPlayer pending(Synthetic.Spec spec) {
        Gameplay.reset();
        AbstractDungeon.effectList=new ArrayList<>();
        AbstractDungeon.effectsQueue=new ArrayList<>();
        AbstractDungeon.topLevelEffects=new ArrayList<>();
        AbstractDungeon.topLevelEffectsQueue=new ArrayList<>();
        AbstractPlayer p=Synthetic.build(spec,new Synthetic.SyntheticStep());
        Driver.begin();
        try {
            for(int i=0;i<60 && !AbstractDungeon.isScreenUp && p.hand.isEmpty();i++) {
                AbstractDungeon.getCurrRoom().update();
                Driver.drain(4000,800);
            }
        } finally { Driver.end(); }
        require(AbstractDungeon.isScreenUp && Driver.isAwaitingSelection(),"no opening picker");
        return p;
    }
    private static AbstractPlayer screen(Synthetic.Spec spec,Relic type) {
        AbstractPlayer p=pending(spec);
        Driver.begin();
        try {
            if(type==GAMBLING_CHIP) {
                require(Driver.readyChip(),"expected ready chip "+Driver.selectionState());
                return p;
            }
            List<AbstractCard> offered=Driver.selectionCandidates();
            require(offered!=null && offered.size()==3,"toolbox opening screen "+Driver.selectionState()+
                    " hand="+p.hand.size()+" screen="+AbstractDungeon.screen);
            require(Driver.resolveSelection(Collections.singletonList(offered.get(0))),"toolbox answer");
            Driver.drain(4000,800);
        } finally { Driver.end(); }
        require(p.hand.size()==6 && !AbstractDungeon.isScreenUp,"toolbox not settled");
        return p;
    }
}
