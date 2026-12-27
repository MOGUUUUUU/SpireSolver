package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.helpers.PotionHelper;
import com.megacrit.cardcrawl.powers.ConfusionPower;
import com.megacrit.cardcrawl.powers.BeatOfDeathPower;
import com.megacrit.cardcrawl.powers.SharpHidePower;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.util.ArrayList;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import sts1solver.scenario.Synthetic;
import static sts1solver.fast.vanilla.ItemIndex.Potion.*;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import static sts1solver.search.ItemCheck.*;

/** Swapping the same relics can change the next action, target or RNG.
 * Construct both inventories independently and require the effects to fire. */
final class ItemOrderCheck {
    private ItemOrderCheck() {}

    static void run() {
        for(boolean first:new boolean[]{false,true}) {
            for(String attack:new String[]{"Strike_R","Whirlwind","Skewer"})
                test("Order.finish."+attack+"."+first,()->finish(attack,first));
            test("Order.opening."+first,()->opening(first));
            test("Order.tongs."+first,()->tongs(first));
            test("Order.hide."+first,()->hide(first));
            for(boolean hide:new boolean[]{true,false}) for(boolean lethal:new boolean[]{true,false})
                test("Order.bandages."+first+"."+hide+"."+lethal,()->bandages(first,hide,lethal));
            for(int i=0;i<4;i++) {
                int seed=81600+i;
                test("Order.poison."+first+"."+seed,()->poison(first,seed));
                test("Order.ink."+first+"."+seed,()->ink(first,seed));
            }
        }
        for(Relic a:new Relic[]{DUALITY,ORANGE_PELLETS,INK_BOTTLE})
            for(Relic b:new Relic[]{DUALITY,ORANGE_PELLETS,INK_BOTTLE}) if(b!=a)
                for(Relic d:new Relic[]{DUALITY,ORANGE_PELLETS,INK_BOTTLE}) if(d!=a && d!=b)
                    test("Order.pellets."+a+"."+b+"."+d,()->pellets(a,b,d));
    }

    private static void hide(boolean lethal) {
        AbstractPlayer p=room(81577,1);
        p.currentHealth=42;
        cards(p.hand,"Strike_R");
        enemy(0).currentHealth=lethal?6:80;
        enemy(0).powers.add(new SharpHidePower(enemy(0),4));
        give(p,SELF_FORMING_CLAY); give(p,RED_SKULL); give(p,RUNIC_CUBE);
        give(p,CENTENNIAL_PUZZLE); give(p,EMOTION_CHIP);
        State s=capture();
        step(s,Move.play(0,0));
        require(s.ended==lethal && p.currentHealth==38,"missed retaliation");
        for(String power:new String[]{"Next Turn Block","Strength"}) {
            int nativeValue=p.hasPower(power)?p.getPower(power).amount:0;
            require(nativeValue==s.player.power(power),power+"="+s.player.power(power)+"/"+nativeValue);
        }
        require(s.hand.n==p.hand.size(),"draw after last retaliation "+s.hand.n+"/"+p.hand.size());
    }

    private static void bandages(boolean first,boolean hide,boolean lethal) {
        AbstractPlayer p=room(81578,1);
        cards(p.hand,"All Out Attack","Strike_G");
        enemy(0).currentHealth=lethal?13:80;
        if(hide) enemy(0).powers.add(new SharpHidePower(enemy(0),4));
        else enemy(0).powers.add(new BeatOfDeathPower(enemy(0),2));
        if(first) give(p,TINGSHA);
        give(p,TOUGH_BANDAGES); give(p,HOVERING_KITE);
        if(!first) give(p,TINGSHA);
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.ended==lethal && enemy(0).currentHealth==(lethal?0:67),"discard damage");
        require(s.player.block==p.currentBlock && s.energy==EnergyPanel.totalCount,
                "after discard block="+s.player.block+"/"+p.currentBlock+
                        " energy="+s.energy+"/"+EnergyPanel.totalCount);
    }

    private static void finish(String attack,boolean lethal) {
        AbstractPlayer p=room(81579,1);
        cards(p.hand,attack);
        enemy(0).currentHealth=lethal?5:80;
        give(p,KUNAI,2); give(p,SHURIKEN,2); give(p,DUALITY);
        give(p,PEN_NIB,8); give(p,NUNCHAKU,9); give(p,INK_BOTTLE,9);
        give(p,ORNAMENTAL_FAN,2);
        State s=capture();
        step(s,Move.play(0,attack.equals("Whirlwind")?-1:0));
        require(s.ended==lethal,"wrong victory boundary");
        for(AbstractRelic relic:p.relics) require(s.counter(relic.relicId)==relic.counter,
                "counter "+relic.relicId);
        String delta="";
        for(String power:new String[]{"Pen Nib","Strength","Dexterity","DexLoss"}) {
            int nativeValue=p.hasPower(power)?p.getPower(power).amount:0;
            if(nativeValue!=s.player.power(power)) delta+=" "+power+"="+s.player.power(power)+"/"+nativeValue;
        }
        if(p.currentBlock!=s.player.block) delta+=" block="+s.player.block+"/"+p.currentBlock;
        if(EnergyPanel.totalCount!=s.energy) delta+=" energy="+s.energy+"/"+EnergyPanel.totalCount;
        if(p.hand.size()!=s.hand.n) delta+=" hand="+s.hand.n+"/"+p.hand.size();
        require(delta.isEmpty(),"last attack effects simulated/native"+delta);
    }

    private static void opening(boolean first) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=81580L;
        spec.deck=new String[]{"Strike_R","Defend_R","Strike_R","Defend_R","Strike_R"};
        spec.relics=first?new String[]{CLOCKWORK_SOUVENIR.id,MUTAGENIC_STRENGTH.id}
                :new String[]{MUTAGENIC_STRENGTH.id,CLOCKWORK_SOUVENIR.id};
        pools();
        AbstractPlayer p=ExecutionCheck.room(spec,5);
        PotionHelper.potions=new ArrayList<>();
        PotionHelper.initialize(p.chosenClass);
        State s=capture();
        require(s.player.power("Strength")==3,"missing opening Strength");
        step(s,Move.END_TURN);
        require(s.player.power("Strength")==3 && !s.player.has("Artifact"),"Artifact timing");
    }

    private static void tongs(boolean first) {
        AbstractPlayer p=room(81590,1);
        cards(p.hand); cards(p.discardPile);
        cards(p.drawPile,"Strike_R","Bash","Defend_R","Wound","Wound","Wound","Wound","Wound");
        if(first) give(p,WARPED_TONGS);
        give(p,POCKETWATCH,1).atTurnStartPostDraw();
        if(!first) give(p,WARPED_TONGS);
        State s=capture();
        step(s,Move.END_TURN);
        int upgraded=0;
        for(int i=0;i<s.hand.n;i++) if(s.card(s.hand.a[i]).upgraded) upgraded++;
        require(s.hand.n==8 && upgraded==(first?0:1),"wrong upgrade window");
    }

    private static void poison(boolean first,int seed) {
        AbstractPlayer p=room(seed,3);
        p.powers.add(new ConfusionPower(p));
        enemy(1).currentHealth=14;
        if(first) give(p,THE_SPECIMEN);
        give(p,GREMLIN_HORN); give(p,SNECKO_SKULL);
        if(!first) give(p,THE_SPECIMEN);
        bottle(p,0,POISON_POTION); bottle(p,1,FIRE_POTION);
        State s=capture();
        step(s,Move.drink(0,1));
        step(s,Move.drink(1,1));
        require(s.hand.n==6 && s.enemies[0].power("Poison")+s.enemies[2].power("Poison")>0,
                "missed draw or poison transfer");
        step(s,Move.END_TURN);
    }

    private static void ink(boolean first,int seed) {
        AbstractPlayer p=room(seed,2);
        cards(p.hand,"Defend_R");
        cards(p.drawPile,"Battle Trance","Strike_R");
        p.powers.add(new ConfusionPower(p));
        enemy(0).currentHealth=4;
        if(first) give(p,INK_BOTTLE,9);
        give(p,LETTER_OPENER,2); give(p,GREMLIN_HORN);
        if(!first) give(p,INK_BOTTLE,9);
        State s=capture();
        step(s,Move.play(0,-1));
        require(s.hand.n==2 && s.enemies[0].hp==0,"expected two draws and one death");
        step(s,Move.END_TURN);
    }

    private static void pellets(Relic... order) {
        AbstractPlayer p=room(81591,1);
        cards(p.hand,"Inflame","Defend_R","Strike_R");
        cards(p.drawPile,"Defend_R","Bash","Strike_R");
        p.powers.add(new ConfusionPower(p));
        boolean cleansed=false,permanent=false,random=false;
        for(Relic item:order) {
            if(item==ORANGE_PELLETS) { give(p,item).atTurnStart(); cleansed=true; }
            if(item==DUALITY) { give(p,item); permanent=!cleansed; }
            if(item==INK_BOTTLE) { give(p,item,7); random=!cleansed; }
        }
        State s=capture();
        step(s,Move.play(0,-1));
        step(s,Move.play(0,-1));
        int before=s.cardRandom.counter();
        step(s,Move.play(0,0));
        require(s.hand.n==1 && s.cardRandom.counter()-before==(random?1:0),"wrong Confusion window");
        require(s.player.has("DexLoss")!=permanent,"wrong cleanse order");
        step(s,Move.END_TURN);
        require(s.player.power("Dexterity")== (permanent?1:0),"wrong Dexterity next turn");
    }
}
