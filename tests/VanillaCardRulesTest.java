package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.CardIndex.*;

/** Detached regressions for interactions observed in the native card probes.
 * Run with -ea and only the pure Java combat package on the class path. */
public final class VanillaCardRulesTest {
    private static State room(int... cards) {
        State s=new State();
        s.player.hp=s.player.maxHp=70;
        s.energy=12;
        s.enemies=new Unit[]{new Unit(100),new Unit(100)};
        s.enemy(0).species="JawWorm";
        s.enemy(1).species="Cultist";
        for (int k:cards) s.hand.add(s.create(id(Math.abs(k)),k<0));
        return s;
    }

    private static void play(State s,int... kinds) {
        Combat c=new Combat(s);
        for (int kind:kinds) {
            int i=0;
            while (i<s.hand.n && s.card(s.hand.a[i]).kind!=kind) i++;
            if (i==s.hand.n) throw new AssertionError(id(kind)+" not in "+s);
            c.step(Move.play(i,s.card(s.hand.a[i]).aimed()?0:-1));
        }
    }

    private static void red() {
        State s=room(RUPTURE,BLOODLETTING,BLOOD_FOR_BLOOD,MASTERFUL_STAB);
        State root=s.copy();
        play(s,RUPTURE,BLOODLETTING);
        assert s.player.hp==67 && s.player.power("Strength")==1;
        assert s.card(3).turnCost==3 && s.card(4).turnCost==1;
        assert root.card(3).turnCost==4 && root.card(4).turnCost==0;
        State fire=room(FIEND_FIRE,STRIKE_R,STRIKE_R,SENTINEL);
        int prior=fire.cardRandom.counter();
        play(fire,FIEND_FIRE);
        assert fire.enemy(0).hp==79 && fire.cardRandom.counter()==prior+3;
        assert fire.exhaust.n==4 && fire.energy==12;
        State twice=room(DOUBLE_TAP,RAMPAGE);
        play(twice,DOUBLE_TAP,RAMPAGE);
        assert twice.enemy(0).hp==79 && twice.card(2).damage==18;
        State whirl=room(WHIRLWIND);
        whirl.energy=3;
        whirl.player.set("Pen Nib",1);
        whirl.relics.put("Shuriken",2);
        whirl.enemy(1).set("Vulnerable",1);
        play(whirl,WHIRLWIND);
        assert whirl.enemy(0).hp==70 && whirl.enemy(1).hp==55;
        assert !whirl.player.has("Pen Nib") && whirl.player.power("Strength")==1;
        assert !whirl.vars.has("card.x.hits") && !whirl.vars.has("card.x.0");
        State last=room(HEADBUTT);
        last.enemy(0).hp=1;
        last.enemy(1).hp=0;
        last.enemy(1).dead=true;
        last.discard.add(last.create(id(STRIKE_R),false));
        last.discard.add(last.create(id(STRIKE_R),false));
        Combat c=new Combat(last);
        c.step(Move.play(0,0),true);
        assert last.ended && c.choices.count()==0;
        State extra=room(EVOLVE,FIRE_BREATHING,SHRUG_IT_OFF);
        extra.draw.add(extra.create(id(STRIKE_R),false));
        extra.draw.add(extra.create(id(BURN),false));
        extra.draw.add(extra.create(id(WOUND),false));
        play(extra,EVOLVE,FIRE_BREATHING,SHRUG_IT_OFF);
        assert extra.hand.n==3 && extra.card(extra.hand.top()).kind==STRIKE_R;
        assert extra.enemy(0).hp==88 && extra.enemy(1).hp==88 && !extra.vars.has("card.drawQueue");
        State free=room(SEVER_SOUL,DEFEND_R);
        free.edit(2).free=free.edit(2).exhaustOnce=true;
        play(free,SEVER_SOUL);
        assert free.exhaust.top()==2 && !free.card(2).free && !free.card(2).exhaustOnce;
        State pact=room(BURNING_PACT,DEFEND_R);
        pact.edit(2).free=true;
        play(pact,BURNING_PACT);
        assert pact.exhaust.top()==2 && pact.card(2).free;
        State beat=room(FEEL_NO_PAIN,BODY_SLAM);
        beat.player.block=24;
        beat.enemy(0).set("BeatOfDeath",2);
        play(beat,FEEL_NO_PAIN);
        assert beat.player.block==22 && beat.card(2).damage==24;
        assert !beat.vars.has("card.cachedBody");
        play(beat,BODY_SLAM);
        assert beat.enemy(0).hp==78 && beat.card(2).damage==22 && beat.player.block==20;
        State blocked=room(-TRUE_GRIT,BODY_SLAM);
        blocked.player.block=7;
        blocked.enemy(0).set("BeatOfDeath",2);
        play(blocked,TRUE_GRIT);
        assert blocked.exhaust.contains(2) && blocked.card(2).damage==16;
        assert blocked.player.block==14;
        State drawn=room();
        drawn.player.block=20;
        drawn.draw.add(drawn.create("Body Slam",true));
        Combat drawAction=new Combat(drawn);
        drawAction.draw(1);
        drawAction.discard(1,false);
        assert drawn.discard.contains(1) && drawn.card(1).damage==20;
        State copy=room(DOUBLE_TAP,STRIKE_R,BODY_SLAM);
        copy.player.block=24;
        copy.enemy(0).set("BeatOfDeath",2);
        play(copy,DOUBLE_TAP,STRIKE_R);
        assert copy.player.block==18 && copy.card(3).damage==20;
        assert !copy.vars.has("card.cachedBody");
        State refreshed=copy.copy();
        CardRules.refresh(new Combat(refreshed));
        assert copy.tacticalHash()==refreshed.tacticalHash();
        assert copy.hash()!=refreshed.hash() && !copy.same(refreshed);
        assert copy.card(3).damage==20 && refreshed.card(3).damage==18;
        State end=copy.copy();
        end.handSize=0;
        end.vars.put("card.skipEnemies",1);
        new Combat(end).step(Move.END_TURN);
        assert end.discard.top()==3 && end.card(3).damage==20;
        play(copy,BODY_SLAM);
        assert copy.enemy(0).hp==70 && copy.card(3).damage==18;
        State unused=room(-DOUBLE_TAP,STRIKE_R,BODY_SLAM);
        unused.player.block=24;
        unused.enemy(0).set("BeatOfDeath",2);
        play(unused,DOUBLE_TAP,STRIKE_R);
        assert unused.card(3).damage==20 && unused.player.power("Double Tap")==1;
        unused.handSize=0;
        unused.vars.put("card.skipEnemies",1);
        new Combat(unused).step(Move.END_TURN);
        assert unused.discard.top()==3 && unused.card(3).damage==18;
    }

    private static void green() {
        State s=room(ENVENOM,BANE,CATALYST);
        play(s,ENVENOM,BANE,CATALYST);
        assert s.enemy(0).hp==86 && s.enemy(0).power("Poison")==4;
        State corpse=room(CORPSE_EXPLOSION,STRIKE_G);
        corpse.enemy(0).maxHp=32;
        corpse.enemy(0).hp=5;
        play(corpse,CORPSE_EXPLOSION,STRIKE_G);
        assert !corpse.enemy(0).alive() && corpse.enemy(1).hp==68;
        State discard=room(STORM_OF_STEEL,REFLEX,TACTICIAN,STRIKE_G);
        discard.draw.add(discard.create(id(DEFEND_R),false));
        discard.draw.add(discard.create(id(STRIKE_R),false));
        play(discard,STORM_OF_STEEL);
        assert discard.hand.n==5 && discard.card(discard.hand.a[0]).kind==SHIV;
        assert discard.card(discard.hand.a[3]).kind==STRIKE_R;
        State prepared=room(-PREPARED,EVISCERATE,-EVISCERATE,STRIKE_G);
        prepared.draw.add(prepared.create(id(DEFEND_G),false));
        prepared.draw.add(prepared.create(id(NEUTRALIZE),false));
        play(prepared,PREPARED);
        assert prepared.discarded==2 && prepared.discard.a[0]==2 && prepared.discard.a[1]==3;
        assert prepared.card(2).turnCost==3 && prepared.card(2).flightCost==1;
        assert prepared.card(3).turnCost==3 && prepared.card(3).flightCost==2;
        State mind=room(DAGGER_THROW,MIND_BLAST,STRIKE_G);
        mind.draw.add(mind.create(id(DEFEND_G),false));
        mind.draw.add(mind.create(id(VOID_CARD),false));
        CardRules.refresh(new Combat(mind));
        assert mind.card(2).damage==2;
        play(mind,DAGGER_THROW);
        assert mind.discard.a[0]==2 && mind.card(2).damage==1;
        State late=room();
        late.discarded=3;
        late.draw.add(late.create(id(EVISCERATE),false));
        Combat after=new Combat(late);
        after.draw(1);
        assert late.card(1).turnCost==0;
        late.discarded=0;
        CardRules.startTurn(after);
        assert late.card(1).turnCost==3;
        State night=room(BURST,NIGHTMARE,DASH,STRIKE_G);
        night.edit(3).turnCost=0;
        play(night,BURST,NIGHTMARE);
        assert night.player.power(CardRules.nightmareKey(0))==3;
        assert night.player.power(CardRules.nightmareKey(1))==3;
        int first=night.vars.get("card."+CardRules.nightmareKey(0));
        int second=night.vars.get("card."+CardRules.nightmareKey(1));
        assert night.card(first).kind==DASH && night.card(first).turnCost==2;
        assert night.card(second).kind==STRIKE_G && night.card(3).turnCost==0;
        CardRules.startTurn(new Combat(night));
        assert night.hand.n==8 && !night.player.has(CardRules.nightmareKey(1));
        State skill=room(BURST,SECRET_TECHNIQUE);
        skill.draw.add(skill.create(id(DEFEND_G),false));
        play(skill,BURST,SECRET_TECHNIQUE);
        assert skill.playedCombat==2 && skill.hand.n==1 && skill.hand.top()==3;
        State skewer=room(SKEWER);
        skewer.energy=3;
        skewer.player.set("Pen Nib",1);
        skewer.player.set("Double Tap",1);
        skewer.relics.put("Shuriken",2);
        play(skewer,SKEWER);
        assert skewer.enemy(0).hp==34 && skewer.enemy(1).hp==100;
        assert skewer.playedCombat==2 && !skewer.vars.has("card.x.target");
        State split=room(SKIM,STRIKE_G,DEFEND_G,STRIKE_G,DEFEND_G,STRIKE_G,DEFEND_G,STRIKE_G);
        split.draw.add(split.create(id(ENDLESS_AGONY),false));
        for (int i=0;i<3;i++) split.discard.add(split.create(id(DEFEND_G),false));
        int before=split.shuffle.counter();
        play(split,SKIM);
        assert split.hand.n==10 && split.draw.n==2 && split.shuffle.counter()==before+1;
    }

    private static void blue() {
        State s=room(GLACIER,BLIZZARD,THUNDER_STRIKE,ZAP,BARRAGE);
        new Combat(s).addSlots(3);
        play(s,GLACIER,ZAP);
        assert s.card(2).damage==4 && s.card(3).magic==1;
        assert s.orbCount==3 && s.vars.get("card.Frost")==2;
        play(s,BARRAGE,BLIZZARD);
        assert s.enemy(0).hp==84 && s.enemy(1).hp==96;
        State block=room(STEAM_BARRIER);
        play(block,STEAM_BARRIER);
        assert block.card(1).block==5 && block.card(1).damage==0;
        State scrape=room(SCRAPE);
        for(int i=0;i<3;i++) scrape.draw.add(scrape.create(id(STACK),false));
        play(scrape,SCRAPE);
        for(int i=0;i<3;i++) assert scrape.card(scrape.discard.a[i]).block==i;
        State echo=room(CLAW,CLAW,GENETIC_ALGORITHM);
        echo.player.set("Echo Form",2);
        play(echo,CLAW,GENETIC_ALGORITHM);
        assert echo.enemy(0).hp==94 && echo.card(1).damage==7 && echo.card(2).damage==7;
        assert echo.card(3).block==5 && echo.card(3).misc==5;
        State steam=room(STEAM_BARRIER);
        steam.player.set("Echo Form",1);
        play(steam,STEAM_BARRIER);
        assert steam.player.block==11 && steam.card(1).block==4;
        State discount=room(STREAMLINE,ALL_FOR_ONE);
        discount.edit(1).turnCost=1;
        play(discount,STREAMLINE,ALL_FOR_ONE);
        assert discount.hand.top()==1 && discount.card(1).cost==0;
        for(int held:new int[]{0,8,9}) {
            State ink=room(ALL_FOR_ONE);
            ink.counter("InkBottle",9);
            for(int i=0;i<held;i++) ink.hand.add(ink.create(id(DEFEND_B),false));
            int drawn=ink.create(id(STRIKE_B),false);
            ink.draw.add(drawn);
            int first=ink.create(id(CLAW),false),second=ink.create(id(CLAW),false);
            ink.discard.add(first);
            ink.discard.add(second);
            play(ink,ALL_FOR_ONE);
            // Ink Bottle draws before either captured serial can return.
            assert ink.hand.a[held]==drawn && ink.hand.n==Math.min(10,held+3);
            assert ink.hand.indexOf(first)==(held<9?held+1:-1);
            assert ink.hand.indexOf(second)==(held<8?held+2:-1);
            assert !ink.vars.has("card.pending") && !ink.vars.has("card.return.1");
        }
        State doubled=room(STREAMLINE);
        doubled.player.set("Echo Form",1);
        play(doubled,STREAMLINE);
        assert doubled.card(1).cost==0 && doubled.enemy(0).hp==70;
    }

    private static void purple() {
        State s=room(WORSHIP,PRAY,PROSTRATE,BRILLIANCE);
        play(s,WORSHIP,PRAY,PROSTRATE);
        assert s.stance.equals("Divinity") && s.vars.get("card.mantra")==10;
        assert s.card(4).magic==10;
        play(s,BRILLIANCE);
        assert s.enemy(0).hp==34;
        for(int keep=0;keep<4;keep++) {
            State turn=room(-MENTAL_FORTRESS,WORSHIP,WORSHIP);
            turn.player.block=6;
            play(turn,MENTAL_FORTRESS,WORSHIP,WORSHIP);
            assert turn.stance.equals("Divinity") && turn.player.block==12;
            if(keep==1) turn.counter("Calipers",-1);
            if(keep==2) turn.player.set("Barricade",1);
            if(keep==3) turn.player.set("Blur",1);
            turn.handSize=0;
            turn.vars.put("card.skipEnemies",1);
            new Combat(turn).step(Move.END_TURN);
            assert turn.stance.equals("Neutral") && turn.player.block==(keep>=2?18:6);
        }
        State copy=room(OMNISCIENCE);
        int anger=copy.create(id(ANGER),false);
        copy.draw.add(anger);
        play(copy,OMNISCIENCE);
        assert copy.exhaust.a[0]==1 && copy.exhaust.a[1]==anger;
        assert copy.discard.n==2 && !copy.card(copy.discard.top()).exhaust;
        assert copy.card(copy.discard.top()).uuid!=copy.card(anger).uuid;
        State empty=room(RUSHDOWN,FLURRY_OF_BLOWS,ERUPTION);
        play(empty,RUSHDOWN,FLURRY_OF_BLOWS,ERUPTION);
        assert empty.hand.n==2 && empty.draw.n==0 && empty.discard.n==0;
        assert empty.hand.indexOf(2)>=0 && empty.hand.indexOf(3)>=0;
        State chain=room(OMNISCIENCE);
        for (int k:new int[]{OMNISCIENCE,EMPTY_MIND,DEFEND_P}) chain.draw.add(chain.create(id(k),false));
        Combat c=new Combat(chain);
        c.step(Move.play(0,-1),true);
        assert c.choices.count()==3 && !chain.vars.has("card.omniCount");
        for (int i=0;i<3;i++) assert c.choices.windows().get(i).ids.length==3-i;
        assert chain.playedCombat==7 && chain.player.block==10;
    }

    private static void choices() {
        State s=room(-FORETHOUGHT,STRIKE_R,STRIKE_R,DEFEND_G);
        State root=s.copy();
        Combat c=new Combat(s);
        c.step(Move.play(0,-1,6),true);
        assert c.choices.count()==1 && c.choices.limit(0)==24;
        assert s.draw.n==2 && s.hand.n==1 && s.draw.a[0]!=s.draw.a[1];
        assert s.card(s.draw.a[0]).free && s.card(s.draw.a[1]).free;
        assert root.hand.n==4 && root.draw.n==0 && !root.card(2).free;
        State unavailable=room(SECRET_WEAPON,SECRET_TECHNIQUE);
        c=new Combat(unavailable);
        assert !c.canPlay(0,-1) && !c.canPlay(1,-1);
        unavailable.draw.add(unavailable.create(id(STRIKE_R),false));
        assert c.canPlay(0,-1) && !c.canPlay(1,-1);
    }

    public static void main(String[] args) {
        red(); green(); blue(); purple(); choices();
        System.out.println("VanillaCardRulesTest passed");
    }
}
