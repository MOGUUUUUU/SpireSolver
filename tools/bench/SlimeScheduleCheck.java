package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.cards.DamageInfo;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.monsters.exordium.*;
import com.megacrit.cardcrawl.random.Random;
import sts1solver.drive.Driver;
import sts1solver.fast.CombatRng;
import sts1solver.fast.SlimeTurns;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

import java.util.ArrayList;
import java.util.Arrays;

import static sts1solver.fast.PhasePlanner.*;

/** Compare the numeric schedule with both actual enemy turns and the old
 * native rollMove adapter. All forced HP changes stay on a disposable copy. */
final class SlimeScheduleCheck {
    private final String label;
    private final World world;
    private final NativeIntents nativeAI=new NativeIntents();
    private final SlimeTurns numeric;
    private final CombatRng initialAI=EnemySnapshot.snapshot(AbstractDungeon.aiRng);
    private final int slam;
    private int waves,turns;

    private SlimeScheduleCheck(World world,Synthetic.Spec spec) {
        this.world=world;
        label="A"+spec.ascension+" seed="+spec.seed;
        AbstractMonster boss=AbstractDungeon.getMonsters().monsters.get(0);
        slam=boss.damage.get(1).base;
        numeric=new SlimeTurns(spec.ascension,boss.nextMove,slam,initialAI);
    }

    private void check(boolean ok,String what) {
        if(!ok) throw new AssertionError("SLIME KERNEL "+label+" turn="+turns+" wave="+waves+" "+what);
    }

    private static CombatRng observed(int counter) {
        Random rng=AbstractDungeon.aiRng;
        return new CombatRng(rng.random.getState(0),rng.random.getState(1),counter);
    }

    private void ai(CombatRng actual,CombatRng predicted) {
        if(predicted.counter()!=actual.counter() || predicted.first()!=actual.first() ||
                predicted.second()!=actual.second()) check(false,"aiRng native="+actual.counter()+"/"+
                actual.first()+"/"+actual.second()+" predicted="+predicted.counter()+"/"+
                predicted.first()+"/"+predicted.second());
    }

    private static int statuses(AbstractPlayer p) {
        int count=0;
        for(CardGroup pile:new CardGroup[]{p.hand,p.drawPile,p.discardPile,p.exhaustPile})
            for(AbstractCard c:pile.group) if("Slimed".equals(c.cardID)) count++;
        return count;
    }

    private static int power(AbstractPlayer p,String id) {
        return p.hasPower(id)?p.getPower(id).amount:0;
    }

    private static int kind(AbstractMonster m) {
        if(m instanceof SlimeBoss) return BOSS;
        if(m instanceof SpikeSlime_L) return SPIKE;
        if(m instanceof AcidSlime_L) return ACID;
        if(m instanceof SpikeSlime_M) return SMALL_SPIKE;
        if(m instanceof AcidSlime_M) return SMALL_ACID;
        throw new AssertionError(m.id);
    }

    private void intents(Wave wave) {
        int i=0;
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) {
            if(m.isDeadOrEscaped()) continue;
            int hit=m.intent.name().startsWith("ATTACK")?m.getIntentBaseDmg():0;
            check(i<wave.n && wave.kind[i]==kind(m) && wave.move[i]==m.nextMove
                    && wave.hit[i]==hit,"intent #"+i+" "+m.id+" "+m.nextMove+" hit="+hit);
            i++;
        }
        check(i==wave.n,"live slots="+i+" expected="+wave.n);
        ai(observed(AbstractDungeon.aiRng.counter),numeric.aiAfter(wave));
    }

    private Wave play(Wave before,int changes) {
        AbstractPlayer p=AbstractDungeon.player;
        int weak=Math.max(0,power(p,"Weakened")-1),frail=Math.max(0,power(p,"Frail")-1);
        int hp=p.currentHealth,slimed=statuses(p),i=0;
        for(AbstractMonster m:new ArrayList<>(AbstractDungeon.getMonsters().monsters)) {
            if(m.isDeadOrEscaped()) continue;
            int event=changes>>>(2*i)&3;
            if(event==SURVIVE) {
                weak+=before.weak[i];
                frail+=before.frail[i];
                hp-=before.hit[i];
                slimed+=before.status[i];
            } else {
                int remaining=event==SPLIT?m.maxHealth/2:0;
                m.damage(new DamageInfo(p,m.currentHealth-remaining,DamageInfo.DamageType.NORMAL));
                Driver.drain(4000,800);
                check(m.currentHealth==remaining,"HP threshold #"+i);
            }
            i++;
        }
        Wave next=numeric.after(before,changes);
        Legal.applyOrRefuse(Action.endTurn());
        world.trimPresentation();
        turns++;
        check(Driver.settled() && !Driver.combatOver(),"unexpected terminal turn");
        check(hp==p.currentHealth,"HP="+p.currentHealth+" predicted="+hp);
        check(slimed==statuses(p),"Slimed="+statuses(p)+" predicted="+slimed);
        check(weak==power(p,"Weakened"),"Weak="+power(p,"Weakened")+" predicted="+weak);
        check(frail==power(p,"Frail"),"Frail="+power(p,"Frail")+" predicted="+frail);
        intents(next);
        return next;
    }

    private void game(int route) {
        AbstractPlayer p=AbstractDungeon.player;
        p.currentHealth=p.maxHealth=999;
        AbstractMonster boss=AbstractDungeon.getMonsters().monsters.get(0);
        Wave w=numeric.start();
        intents(w);
        for(int r=0;r<3;r++) {
            int count=statuses(p);
            nativeAI.observe(r,boss,boss.intent.name().startsWith("ATTACK")?boss.getIntentBaseDmg():0,0);
            w=play(w,SURVIVE);
            nativeAI.setAdded(r,statuses(p)-count);
        }
        check(boss.nextMove==nativeAI.start().move[0],"boss cycle");
        // Interrupt each of the three moves, then stagger the two large
        // splits or kill one parent outright before its intended action.
        for(int r=0;r<route%3;r++) w=play(w,SURVIVE);
        w=play(w,SPLIT);
        w=play(w,SURVIVE);
        switch(route) {
            case 0: w=play(w,SPLIT | SPLIT<<2); break;
            case 1: w=play(play(w,SPLIT),KILL | SPLIT<<4); break;
            case 2: w=play(play(w,SPLIT<<2),SPLIT | KILL<<2); break;
            case 3: w=play(w,KILL | SPLIT<<2); break;
            case 4: w=play(w,SPLIT | KILL<<2); break;
            default: throw new AssertionError(route);
        }
        for(int r=0;r<5;r++) w=play(w,SURVIVE);
    }

    private void compare(String field,int[] actual,int[] expected) {
        if(!Arrays.equals(actual,expected))
            check(false,field+"="+Arrays.toString(actual)+" predicted="+Arrays.toString(expected));
    }

    private void compare(Wave actual,Wave expected) {
        waves++;
        check(actual.n==expected.n,"count="+actual.n+" predicted="+expected.n);
        compare("kind",actual.kind,expected.kind);
        compare("move",actual.move,expected.move);
        compare("hit",actual.hit,expected.hit);
        compare("weak",actual.weak,expected.weak);
        compare("frail",actual.frail,expected.frail);
        compare("status",actual.status,expected.status);
    }

    private final class Pair {
        final Wave actual,expected;
        final CombatRng rng;
        Pair(Wave actual,Wave expected,CombatRng rng) {
            this.actual=actual;
            this.expected=expected;
            this.rng=rng;
            compare(actual,expected);
            ai(rng,numeric.aiAfter(expected));
        }

        Pair after(int changes) {
            // NativeIntents restores the two XS128 words only. Accumulate the
            // counter delta from this parent, independent of prior siblings.
            int before=AbstractDungeon.aiRng.counter;
            Wave rolled=nativeAI.after(actual,changes);
            CombatRng next=observed(rng.counter()+AbstractDungeon.aiRng.counter-before);
            return new Pair(rolled,numeric.after(expected,changes),next);
        }
    }

    private void schedules() {
        Pair root=new Pair(nativeAI.start(),numeric.start(),initialAI);
        Pair first=root.after(SPLIT);
        // The native first split is cached. Reuse its snapshot to check
        // entering the fight partway through the boss cycle without rolling
        // (or attributing another RNG delta to the native cache hit).
        Wave boss=root.actual;
        for(int r=0;r<3;r++) {
            SlimeTurns resumed=new SlimeTurns(AbstractDungeon.ascensionLevel,boss.move[0],slam,initialAI);
            Wave wave=resumed.start();
            compare(boss,wave);
            ai(initialAI,resumed.aiAfter(wave));
            Wave split=resumed.after(wave,SPLIT);
            compare(first.actual,split);
            ai(first.rng,resumed.aiAfter(split));
            boss=nativeAI.after(boss,SURVIVE);
        }
        Pair large=first;
        for(int delay=0;delay<5;delay++) {
            for(int spike=SURVIVE;spike<=SPLIT;spike++) for(int acid=SURVIVE;acid<=SPLIT;acid++) {
                Pair child=large.after(spike | acid<<2);
                if(child.expected.n==4) {
                    for(int mask=0;mask<16;mask++) {
                        int changes=0;
                        for(int i=0;i<4;i++) if((mask & (1<<i))!=0) changes|=KILL<<(i*2);
                        child.after(changes);
                    }
                }
                for(int r=0;r<8 && child.expected.n>0;r++) {
                    int changes=0;
                    if(r==3) for(int i=0;i<child.expected.n;i++)
                        if(child.expected.kind[i]<=ACID) changes|=SPLIT<<(i*2);
                    child=child.after(changes);
                }
            }
            large=large.after(SURVIVE);
        }
        Wave cached=numeric.after(root.expected,SPLIT);
        compare(first.actual,cached);
        ai(first.rng,numeric.aiAfter(cached));
    }

    static void run() throws Exception {
        long started=System.nanoTime();
        int roots=0,waves=0,turns=0;
        for(int asc:new int[]{0,2,4,16,17,19,20}) for(int route=0;route<5;route++) {
            Synthetic.Spec spec=new Synthetic.Spec();
            spec.seed=73405L+route*131L+asc*8191L;
            spec.ascension=asc;
            spec.relics=new String[0];
            spec.monsters=new String[]{SlimeBoss.class.getName()};
            AbstractPlayer live=ExecutionCheck.room(spec);
            String digest=Digest.ofCurrent(),rng=RngStamp.of();
            World w=World.captureLive();
            Driver.begin();
            try {
                w.install();
                try {
                    SlimeScheduleCheck test=new SlimeScheduleCheck(w,spec);
                    test.game(route);
                    test.schedules();
                    roots++;
                    waves+=test.waves;
                    turns+=test.turns;
                } finally { w.uninstall(); }
            } finally { Driver.end(); }
            if(World.anyInstalled() || Driver.isInstalled() || live!=AbstractDungeon.player ||
                    !rng.equals(RngStamp.of()) || !digest.equals(Digest.ofCurrent()))
                throw new AssertionError("SLIME KERNEL live room changed");
        }
        Log.info("SLIME KERNEL roots="+roots+" turns="+turns+" waves="+waves+
                " ms="+(System.nanoTime()-started)/1_000_000L);
    }
}
