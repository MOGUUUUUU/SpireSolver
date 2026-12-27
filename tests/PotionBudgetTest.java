package sts1solver.fast.vanilla;

import sts1solver.fast.CombatRng;

/** A20 floor 6, report-20261228-002658-392. The opening hand and draw
 * pile are in physical order. Both bottles are SMART, never required. */
public final class PotionBudgetTest {
    private static State opening() {
        State s=new State();
        s.ascension=20;
        s.player.id=s.player.species="TheSilent";
        s.player.hp=49;
        s.player.maxHp=66;
        s.counter("Ring of the Snake",-1);
        s.belt(2);
        s.potions[0]="BlessingOfTheForge";
        s.potions[1]="SteroidPotion";
        s.potency[1]=5;
        s.price[0]=14;
        s.price[1]=9;
        Unit u=new Unit(115);
        s.enemies=new Unit[]{u};
        u.id=u.species="Lagavulin";
        u.elite=true;
        u.intent="SLEEP";
        u.enemy=new int[]{EnemyCatalog.LAGAVULIN,20,0,0,0};
        u.block=8;
        u.set("Metallicize",8);
        u.nextMove=5;
        u.moves.add(5);
        u.vars.put("debuff",-2);
        for(String key:new String[]{"isOut","isOutTriggered","idleCount","debuffTurnCount","enemyX"})
            u.vars.put(key,0);
        s.vars.put("damageReceivedThisTurn",0);
        s.vars.put("damageReceivedThisCombat",0);
        s.vars.put("damagedThisCombat",0);
        s.vars.put("card.lessons",15);
        for(String id:new String[]{"Survivor","Defend_G","Neutralize","Deadly Poison","Defend_G",
                "AscendersBane","Strike_G"}) s.hand.add(s.create(id,false));
        for(String id:new String[]{"Defend_G","Reflex","Strike_G","Strike_G","Strike_G","Strike_G",
                "Acrobatics","Acrobatics","Defend_G"}) s.draw.add(s.create(id,false));
        s.shuffle=new CombatRng(-8784112163843914149L,-3631732313992741077L,1);
        s.ai=s.shuffle.copy();
        return s;
    }

    public static void main(String[] args) {
        State root=opening(),replay=root.copy();
        BattlePlanner job=new BattlePlanner(root);
        while(job.best()==null || job.best().loss!=0) {
            boolean done=job.advance(System.nanoTime()+250000,Long.MAX_VALUE);
            assert job.generated()<280000 : "Missed the early win";
            if(done) break;
        }
        BattlePlanner.Result win=job.best();
        assert win!=null && win.loss==0 && win.price==14 && win.used==1;
        assert job.potionWork()>0 && job.potionWork()<=2*32*1200;
        assert job.invalid()==0 && root.same(replay) && job.initial().same(root);
        Combat combat=new Combat(replay);
        for(Move m:win.moves) combat.step(m,true);
        assert replay.won() && replay.player.hp==49 && replay.potionPrice==14;
        assert replay.potions[0]==null && "SteroidPotion".equals(replay.potions[1]);
        int work=job.potionWork();
        assert job.advance(Long.MAX_VALUE,Long.MAX_VALUE);
        assert job.potionWork()>=work && job.potionWork()<=2*32*1200;
        System.out.println("PotionBudgetTest passed, potion candidates="+job.potionWork());
    }
}
