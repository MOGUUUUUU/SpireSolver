package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.powers.ArtifactPower;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.ItemIndex.Potion;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import static sts1solver.fast.vanilla.ItemIndex.Potion.*;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import static sts1solver.search.ItemCheck.*;

final class ItemPotionCheck {
    private ItemPotionCheck() {}

    static void run() {
        for(Potion p:Potion.values()) for(boolean bark:new boolean[]{false,true})
            test("Potion."+p+(bark?".bark":".normal"),()->drink(p,bark));
        for(Potion p:new Potion[]{STEROID_POTION,SPEED_POTION})
            test("Artifact."+p,()->{
                AbstractPlayer hero=room(78123,1);
                hero.powers.add(new ArtifactPower(hero,1));
                bottle(hero,0,p);
                step(capture(),Move.drink(0,-1));
            });
        test("Brew.sozu",()->{
            AbstractPlayer hero=room(78124,1);
            give(hero,SOZU);
            bottle(hero,0,ENTROPIC_BREW);
            bottle(hero,1,FIRE_POTION);
            step(capture(),Move.drink(0,-1));
        });
        test("Brew.partial",()->{
            AbstractPlayer hero=room(78125,1);
            give(hero,SACRED_BARK);
            bottle(hero,1,ENTROPIC_BREW);
            bottle(hero,2,FIRE_POTION);
            step(capture(),Move.drink(1,-1));
        });
        test("Chaos.alchemize",()->{
            AbstractPlayer hero=room(78126,1);
            cards(hero.drawPile,"Defend_R","Strike_R","Venomology");
            bottle(hero,0,FIRE_POTION);
            bottle(hero,1,DISTILLED_CHAOS_POTION);
            bottle(hero,2,SWIFT_POTION);
            step(capture(),Move.drink(1,-1));
        });
    }

    private static void drink(Potion p,boolean bark) {
        AbstractPlayer hero=room(71031+p.ordinal()+(bark?1000:0),2);
        if(bark) give(hero,SACRED_BARK);
        if(p==ESSENCE_OF_DARKNESS) hero.increaseMaxOrbSlots(3,false);
        if(p==FAIRY_POTION) {
            hero.currentHealth=1;
            cards(hero.hand,"Bloodletting","Defend_R");
        }
        AbstractPotion nativePotion=bottle(hero,0,p);
        State s=capture();
        int target=p.targeted?1:-1;
        Combat c=new Combat(s);
        require(c.canDrink(0,target)==nativePotion.canUse(),"legality");
        require(!c.canDrink(0,p.targeted?-1:0),"invalid target offered");
        switch(p) {
            case FAIRY_POTION: step(s,Move.play(0,-1)); break;
            case STANCE_POTION: step(s,Move.drink(0,target,bark?1:0)); break;
            case ELIXIR: case GAMBLERS_BREW: step(s,Move.drink(0,target,2)); break;
            case ATTACK_POTION: case POWER_POTION: case SKILL_POTION: case COLORLESS_POTION:
                step(s,Move.drink(0,target,bark?2:1)); break;
            case LIQUID_MEMORIES: step(s,Move.drink(0,target,1)); break;
            default: step(s,Move.drink(0,target)); break;
        }
    }
}
