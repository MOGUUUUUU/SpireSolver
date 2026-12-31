package sts1solver.fast.vanilla;

import java.util.HashSet;
import java.util.Set;
import sts1solver.fast.CombatRng;
import static sts1solver.fast.vanilla.EnemyCatalog.*;

/** No game jar. Native comparison runs separately in tools/bench/vanilla. */
public final class VanillaEnemyTest {
    private static Unit monster(int species,int hp,int... damage) {
        Unit m=new Unit(hp);
        m.id=id(species);
        m.species=species(species);
        m.enemy=new int[Math.max(5,damage.length+1)];
        m.enemy[0]=species;
        System.arraycopy(damage,0,m.enemy,1,damage.length);
        return m;
    }
    private static Combat fight(Unit... enemies) {
        State s=new State();
        s.enemies=enemies;
        s.player.hp=s.player.maxHp=100;
        s.ascension=20;
        s.ai=new CombatRng(121,456,3);
        return new Combat(s);
    }

    private static void catalog() {
        Set<String> classes=new HashSet<>();
        for(int i=1;i<=COUNT;i++) {
            assert kind(binary(i))==i && kindSimple(species(i))==i;
            assert classes.add(binary(i));
            assert id(i)!=null && EnemyRules.supports(species(i));
            assert kind("another.mod."+species(i))==UNKNOWN;
            assert kind(binary(i)+"$Derived")==UNKNOWN;
            assert !knownMove(i,-1) && !knownMove(i,100);
            int legal=0;
            for(int move=0;move<100;move++) if(knownMove(i,move)) legal++;
            assert legal>0 && legal<=7;
        }
        assert knownMove(DONU,0) && !knownMove(DONU,1);
        assert knownMove(GREMLIN_WIZARD,99) && !knownMove(GREMLIN_LEADER,99);
        assert knownMove(AWAKENED_ONE,8) && !knownMove(AWAKENED_ONE,7);
        assert knownMove(SPIKE_SLIME_L,3) && !knownMove(ACID_SLIME_M,3);
        assert classes.size()==66;
        assert !EnemyRules.supports(null) && !EnemyRules.supports("MissingMonster");
        assert kind("com.megacrit.cardcrawl.monsters.city.JawWorm")==UNKNOWN;
    }

    private static void ai() {
        // Native first 14 intents from synthetic seed 74071 at A20.
        Unit worm=monster(JAW_WORM,44,12,7);
        Combat c=fight(worm);
        c.s.ai=new CombatRng(7519035219165644219L,3525328611594572128L,1);
        EnemyOps.attack(worm,1,0);
        State other=c.s.copy();
        for(int i=1;i<14;i++) {
            EnemyRules.roll(c,worm);
            assert worm.nextMove=="13232132332321".charAt(i)-'0';
            assert worm.moves.n==i+1;
        }
        assert c.s.ai.same(new CombatRng(-1038407808123268272L,-241257336400433917L,15));
        assert other.ai.counter()==1 && other.enemies[0].moves.n==1;
        Unit mugger=monster(MUGGER,50,11,18);
        Combat theft=fight(mugger);
        EnemyOps.attack(mugger,1,0);
        mugger.vars.put("goldAmt",20); theft.s.gold=7;
        EnemyRules.act(theft,mugger);
        assert theft.s.gold==0 && mugger.vars.get("stolenGold")==7;
        assert theft.s.ai.counter()==4; // attack sound; setMove needs no roll
        CombatRng after=theft.s.ai.copy();
        after.random(2);
        theft.attack(mugger,50);
        assert theft.s.won() && theft.s.ai.same(after); // Mugger's death sound
        Unit looter=monster(LOOTER,50,11,18);
        Combat theft1=fight(looter);
        theft1.attack(looter,50);
        assert theft1.s.won() && theft1.s.ai.counter()==3;
    }

    private static void split() {
        Unit boss=monster(SLIME_BOSS,150,0,38);
        boss.hp=18;
        Combat c=fight(boss);
        EnemyOps.attack(boss,1,1);
        c.attack(boss,6);
        assert boss.hp==12 && boss.nextMove==3;
        State fork=c.s.copy();
        EnemyRules.flush(c);
        assert boss.moves.n==3 && fork.enemies[0].moves.n==2;
        EnemyRules.act(c,boss);
        assert boss.dead && c.s.live()==2 && c.s.enemies.length==3;
        Unit spike=c.s.enemies[0],acid=c.s.enemies[2];
        assert EnemyOps.kind(spike)==SPIKE_SLIME_L && EnemyOps.kind(acid)==ACID_SLIME_L;
        assert spike.hp==12 && acid.hp==12 && spike.moves.n==1 && acid.moves.n==1;
        c.attack(spike,6); c.attack(acid,6);
        EnemyRules.flush(c);
        EnemyRules.act(c,spike); EnemyRules.act(c,acid);
        assert c.s.live()==4 && c.s.enemies.length==7;
        for(Unit m:c.s.enemies) if(m.alive()) {
            assert m.hp==6 && m.maxHp==6 && !m.minion;
            assert EnemyOps.kind(m)==SPIKE_SLIME_M || EnemyOps.kind(m)==ACID_SLIME_M;
        }
        assert fork.ai.counter()==3 && fork.live()==1 && !fork.enemies[0].dead;
        EnemyRules.flush(new Combat(fork));
        assert fork.enemies[0].moves.n==3;
    }

    private static void reactions() {
        Unit louse=monster(LOUSE_NORMAL,16,7);
        louse.set("Curl Up",11);
        Combat c=fight(louse);
        c.attack(louse,5); c.attack(louse,5);
        assert louse.hp==6 && louse.block==0;
        EnemyRules.flush(c);
        assert louse.block==11 && !louse.has("Curl Up");
        Unit plant=monster(SNAKE_PLANT,80,8);
        plant.set("Malleable",3); plant.vars.put("Malleable.base",3);
        c=fight(plant);
        c.attack(plant,5); c.attack(plant,5);
        EnemyRules.flush(c);
        assert plant.hp==70 && plant.block==7 && plant.power("Malleable")==5;
        EnemyRules.endTurn(c,plant);
        assert plant.power("Malleable")==3;
        Unit bird=monster(BYRD,30,1,14,3);
        bird.vars.put("isFlying",1); bird.set("Flight",4);
        c=fight(bird);
        for(int i=0;i<4;i++) c.attack(bird,2);
        EnemyRules.flush(c);
        assert bird.hp==26 && !bird.has("Flight") && bird.nextMove==4;
        Unit lag=monster(LAGAVULIN,115,20);
        lag.block=8; lag.set("Metallicize",8);
        c=fight(lag);
        c.attack(lag,8); assert lag.vars.get("isOut")==0;
        c.hit(c.player(),lag,2,Combat.POISON);
        assert lag.nextMove==4 && lag.vars.get("isOut")==1 && !lag.has("Metallicize");
    }

    private static void guardian() {
        Unit m=monster(THE_GUARDIAN,250,36,10,5,8);
        m.vars.put("isOpen",1); m.vars.put("dmgThreshold",40);
        m.vars.put("dmgThresholdIncrease",10); m.vars.put("DEFENSIVE_BLOCK",20);
        m.vars.put("whirlwindCount",4); m.set("Mode Shift",40);
        Combat c=fight(m);
        c.attack(m,42); EnemyRules.flush(c);
        assert m.nextMove==1 && !m.has("Mode Shift") && m.block==20;
        assert m.vars.get("dmgThreshold")==50;
        m.block=0; m.set("Sharp Hide",4);
        EnemyOps.show(m,4,"ATTACK_BUFF",8,2);
        c.player().set("Flame Barrier",4);
        EnemyRules.act(c,m);
        assert m.hp==200 && c.player().hp==84;
        assert m.nextMove==5 && m.power("Mode Shift")==50 && m.vars.get("dmgTaken")==0;

        // Combust crosses the threshold during room.endTurn. The new
        // defensive block must survive exactly the following player turn.
        m.vars.put("dmgTaken",48); m.set("Mode Shift",2);
        c.player().set("Combust",5);
        c.endTurn();
        assert m.hp==195 && m.block==20 && !m.has("Mode Shift") && m.nextMove==3;
        c.endTurn();
        assert m.block==0 && m.nextMove==4;
    }

    private static void regrow() {
        Unit first=monster(DARKLING,50,9,10),other=monster(DARKLING,51,9,11);
        Combat c=fight(first,other);
        c.attack(first,50); EnemyRules.flush(c);
        assert first.halfDead && !first.dead && first.nextMove==4;
        EnemyRules.act(c,first);
        assert first.nextMove==5 && !first.alive();
        EnemyRules.act(c,first);
        assert first.hp==25 && first.has("Life Link") && first.alive();
        c.attack(first,50); c.attack(other,51);
        assert c.s.won() && first.dead && first.halfDead && other.dead && !other.halfDead;

        // A player kill ends immediately. When poison kills the same
        // group during monster setup the two half-dead bodies still roll.
        Unit[] group={monster(DARKLING,1,9,10),monster(DARKLING,1,9,10),monster(DARKLING,1,9,10)};
        Combat poison=fight(group);
        for(Unit u:group) u.set("Poison",2);
        CombatRng expected=poison.s.ai.copy();
        expected.random(99); expected.random(99);
        poison.endTurn();
        assert poison.s.won() && poison.s.ai.same(expected);
        assert group[0].halfDead && group[1].halfDead && !group[2].halfDead;

        Unit[] orbs={monster(DARKLING,1,9,10),monster(DARKLING,1,9,10),monster(DARKLING,1,9,10)};
        Combat lightning=fight(orbs);
        lightning.s.orbSlots=1;
        lightning.channel("Lightning");
        lightning.player().set("Electro",-1);
        // Lightning resolves before room.endTurn, unlike monster setup poison.
        CombatRng before=lightning.s.ai.copy();
        lightning.endTurn();
        assert lightning.s.won() && lightning.s.ai.same(before);
        assert orbs[0].nextMove==4 && orbs[1].nextMove==4;
    }

    private static void clearedQueue() {
        Unit boss=monster(AWAKENED_ONE,20),ally=monster(CULTIST,90);
        boss.vars.put("form1",1);
        Combat c=fight(boss,ally);
        c.player().set("Double Tap",2);
        c.addHand(c.create("Immolate",false));
        c.addHand(c.create("Cleave",false));
        c.step(Move.play(0,-1));
        // The first hit changes form. The queued second hit is cancelled
        // even though its other target is alive and it needs no aim.
        assert boss.halfDead && !c.s.ended && ally.hp==69;
        assert c.s.played==1 && c.s.discard.n==2;
        c.step(Move.play(0,-1));
        assert ally.hp==53 && c.s.played==3;

        Unit phase=monster(AWAKENED_ONE,20);
        phase.vars.put("form1",1);
        Combat chaos=fight(phase);
        chaos.s.belt(1);
        chaos.s.potions[0]="DistilledChaos";
        chaos.s.potency[0]=3;
        chaos.s.draw.add(chaos.create("Defend_R",false));
        chaos.s.draw.add(chaos.create("Defend_R",false));
        chaos.s.draw.add(chaos.create("Immolate",false));
        chaos.step(Move.drink(0,-1));
        assert phase.halfDead && chaos.s.played==1 && chaos.player().block==0;
        assert chaos.s.draw.n==0 && chaos.s.discard.n==2;

        for(int hp:new int[]{52,53}) {
            Unit target=monster(AWAKENED_ONE,hp);
            target.vars.put("form1",1);
            Combat end=fight(target);
            end.s.vars.put("card.skipEnemies",1);
            end.s.handSize=0;
            end.s.counter("StoneCalendar",7);
            end.addHand(end.create("Burn",false));
            end.addHand(end.create("Strike_R",false));
            end.addHand(end.create("Regret",false));
            end.step(Move.END_TURN);
            // A cancelled Burn leaves the hand with ordinary discards.
            assert target.halfDead==(hp==52) && end.player().hp==(hp==52?100:95);
            assert end.s.discard.n==3 && end.s.discard.top()==(hp==52?1:2);
            assert end.s.card(3).magic==3;
        }
    }

    private static void queuedEscape() {
        // A pending minion suicide already ends hand selection. It also
        // suppresses the random discard of All-Out Attack.
        for(int hp:new int[]{1,40}) {
            Combat hit=fight(monster(REPTOMANCER,hp),monster(SNAKE_DAGGER,30));
            hit.addHand(hit.create("All Out Attack",false));
            hit.addHand(hit.create("Defend_G",false));
            hit.addHand(hit.create("Strike_G",false));
            int draws=hit.s.cardRandom.counter();
            hit.step(Move.play(0,-1));
            assert hit.s.won()==(hp==1);
            assert hit.s.hand.n==(hp==1?2:1);
            assert hit.s.cardRandom.counter()-draws==(hp==1?0:1);
        }
        for(int kind:new int[]{GREMLIN_LEADER,AWAKENED_ONE}) {
            Unit boss=monster(kind,3),ally=monster(kind==GREMLIN_LEADER?GREMLIN_FAT:CULTIST,12);
            Combat c=fight(boss,ally);
            c.attack(boss,3);
            assert boss.dead && !c.s.ended && ally.alive();
            Combat lethal=new Combat(c.s.copy());
            c.attack(ally,2);
            EnemyRules.flush(c);
            assert c.s.won() && ally.hp==10 && ally.escaped && !ally.dead;
            lethal.attack(lethal.s.enemies[1],12);
            EnemyRules.flush(lethal);
            assert lethal.s.won() && lethal.s.enemies[1].dead && !lethal.s.enemies[1].escaped;
        }
    }

    private static void spores() {
        Unit first=monster(FUNGI_BEAST,7,6),last=monster(FUNGI_BEAST,14,6);
        first.set("Spore Cloud",2); last.set("Spore Cloud",2);
        Combat c=fight(first,last);
        Combat sweep=new Combat(c.s.copy());
        sweep.attackAll(14);
        assert sweep.s.won() && !sweep.player().has("Vulnerable");
        c.attackAll(7);
        assert !c.s.won() && c.player().power("Vulnerable")==2;
        c.attackAll(7);
        assert c.s.won() && c.player().power("Vulnerable")==2;
    }

    private static void lethal() {
        Unit marked=monster(JAW_WORM,9),ally=monster(CULTIST,40);
        Combat mark=fight(marked,ally);
        marked.block=ally.block=12;
        mark.hit(null,marked,8,Combat.HP_LOSS);
        assert marked.hp==1 && marked.block==12;
        mark.hit(null,marked,1,Combat.HP_LOSS);
        assert marked.dead && marked.block==0 && ally.block==12 && !mark.s.ended;
        mark.hit(null,ally,40,Combat.POISON);
        assert mark.s.won() && ally.block==0;
        for(int species:new int[]{THE_GUARDIAN,CORRUPT_HEART}) {
            Unit boss=monster(species,1,20,20);
            boss.set(species==THE_GUARDIAN?"Sharp Hide":"BeatOfDeath",3);
            Combat c=fight(boss);
            c.addHand(c.create("Strike_R",false));
            Combat low=new Combat(c.s.copy());
            low.player().hp=3;
            c.step(Move.play(0,0));
            low.step(Move.play(0,0));
            assert c.s.won() && c.player().hp==97;
            assert !low.s.won() && low.s.lost();
        }
    }

    private static void stasis() {
        Unit orb=monster(BRONZE_ORB,55,8),owner=monster(BRONZE_AUTOMATON,320,8,48);
        Combat c=fight(orb,owner);
        orb.vars.put("usedStasis",1);
        EnemyOps.intent(orb,3,"STRONG_DEBUFF");
        int one=c.create("Reaper",true),two=c.create("Reaper",false);
        int feed=c.create("Feed",false),imp=c.create("Impervious",false);
        for(int i:new int[]{one,feed,two,imp,c.create("Strike_R",false)}) c.s.draw.add(i);
        Combat last=new Combat(c.s.copy());
        CombatRng rng=c.s.cardRandom.copy();
        int held=new int[]{feed,imp,one,two}[rng.random(3)];
        EnemyRules.act(c,orb);
        assert c.s.cardRandom.same(rng) && orb.vars.get("stasis")==held;
        assert c.s.draw.indexOf(held)<0;
        c.attack(orb,55);
        int back=c.s.hand.top();
        assert back!=held && c.s.card(back).uuid==c.s.card(held).uuid;
        assert c.s.card(back).upgraded==c.s.card(held).upgraded;
        last.s.draw.clear(); last.s.discard.add(feed);
        EnemyRules.act(last,last.s.enemies[0]);
        assert last.s.limbo.top()==feed && !last.s.enemies[0].has("Stasis");

        Unit holding=monster(BRONZE_ORB,1,8);
        Combat returned=fight(holding,monster(BRONZE_AUTOMATON,320,8,48));
        holding.set("Stasis",-1);
        int heldCard=returned.create("Eviscerate",false);
        holding.vars.put("stasis",heldCard);
        returned.s.discarded=1;
        State before=returned.s.copy();
        returned.attack(holding,1);
        int copy=returned.s.hand.top();
        assert copy!=heldCard && returned.s.card(copy).turnCost==2;
        assert returned.s.card(heldCard).turnCost==2 && before.card(heldCard).turnCost==3;
    }

    private static void confusion() {
        Combat c=fight(monster(SNECKO,120,11,15));
        State s=c.s;
        s.player.set("Confusion",-1);
        s.player.set("Corruption",-1);
        int first=s.create("Impervious",false),last=s.create("Shockwave",false);
        s.draw.add(last); s.draw.add(first);
        CombatRng expected=s.cardRandom.copy();
        c.draw(2);
        assert s.card(first).cost==expected.random(3) && s.card(first).turnCost==0;
        assert s.card(last).cost==expected.random(3) && s.card(last).turnCost==0;
        assert s.cardRandom.same(expected);
        s.edit(first).cost=2; s.edit(last).cost=3;
        s.handSize=0; s.vars.put("card.skipEnemies",1);
        c.endTurn();
        assert s.card(first).cost==0 && s.card(first).turnCost==0;
        assert s.card(last).cost==3 && s.card(last).turnCost==3;
    }

    private static void timeWarp() {
        for(int count=9;count<=10;count++) {
            Unit m=monster(TIME_EATER,480,8,32);
            Combat c=fight(m);
            m.set("Time Warp",count);
            EnemyOps.debuffAttack(m,4,1);
            c.addHand(c.create("Burst",true));
            c.addHand(c.create("Leg Sweep",true));
            c.step(Move.play(0,-1));
            c.step(Move.play(0,0));
            assert c.s.turn==2 && m.power("Time Warp")==0;
            assert c.s.playedCombat==12-count;
        }
    }

    public static void main(String[] args) {
        if(!VanillaEnemyTest.class.desiredAssertionStatus()) throw new AssertionError("Enable -ea");
        catalog(); ai(); split(); reactions(); guardian(); regrow(); spores();
        lethal(); stasis(); timeWarp(); queuedEscape(); clearedQueue(); confusion();
        System.out.println("VanillaEnemyTest OK");
    }
}
