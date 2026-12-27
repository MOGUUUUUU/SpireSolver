package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.AbstractCreature;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.random.Random;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.fast.TurnPlanner;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Check what the planner observes against the unmodified deal and discard
 * logic of an independent copy. Run only in the isolated headless harness. */
final class ForecastCheck {
    private static int count(AbstractPlayer p,String id) {
        int n=0;
        for(CardGroup g:new CardGroup[]{p.hand,p.drawPile,p.discardPile,p.exhaustPile})
            for(AbstractCard c:g.group) if(id.equals(c.cardID)) n++;
        return n;
    }

    private static void state(StringBuilder out,AbstractCreature c) {
        out.append('/').append(c.currentHealth).append('/').append(c.currentBlock);
        for(AbstractPower power:c.powers) out.append('/').append(power.ID).append('=').append(power.amount);
    }

    private static String frame(AbstractPlayer p,int dazed,int slimed) {
        Random ai=AbstractDungeon.aiRng;
        StringBuilder out=new StringBuilder().append(GameActionManager.turn)
                .append('/').append(ai.counter).append('/').append(ai.random.getState(0))
                .append('/').append(ai.random.getState(1)).append('/').append(count(p,"Dazed")-dazed)
                .append('/').append(count(p,"Slimed")-slimed);
        state(out,p);
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) {
            out.append('|').append(m.id).append('/').append(m.intent).append('/').append(m.nextMove)
                    .append('/').append(m.getIntentBaseDmg()).append('/').append(m.getIntentDmg());
            state(out,m);
        }
        return out.toString();
    }

    private static List<String> observe(World root,boolean compact,long[] elapsed) throws Exception {
        World world=root.fork();
        List<String> frames=new ArrayList<>();
        Driver.begin();
        try {
            world.install();
            try {
                if(!new NativeTactics().inspectInstalled())
                    throw new AssertionError("Unrecognised passive forecast fixture");
                AbstractPlayer p=AbstractDungeon.player;
                p.currentHealth=p.maxHealth=999;
                p.orbs.clear();
                AbstractMonster first=AbstractDungeon.getMonsters().monsters.get(0);
                first.powers.removeIf(power->"Poison".equals(power.ID));
                // This oracle is only run on a legacy binary. The numeric
                // solver no longer ships the game-backed forecast sampler.
                if(compact) {
                    Method omit=NativeTactics.class.getDeclaredMethod("omitPassiveDraw",AbstractPlayer.class);
                    omit.setAccessible(true);
                    omit.invoke(null,p);
                }
                int dazed=count(p,"Dazed"),slimed=count(p,"Slimed");
                int turn=GameActionManager.turn;
                for(int r=0;r<TurnPlanner.MAX_TURNS;r++) {
                    if(GameActionManager.turn!=turn+r || !Driver.settled())
                        throw new AssertionError("Incomplete forecast turn "+r);
                    if(compact && !p.hand.isEmpty())
                        throw new AssertionError("Passive forecast drew a card at turn "+r);
                    frames.add(frame(p,dazed,slimed));
                    if(r+1==TurnPlanner.MAX_TURNS) break;
                    p.currentHealth=p.maxHealth;
                    long start=System.nanoTime();
                    Legal.applyOrRefuse(Action.endTurn());
                    world.trimPresentation();
                    elapsed[compact?1:0]+=System.nanoTime()-start;
                }
                return frames;
            } finally { world.uninstall(); }
        } finally { Driver.end(); }
    }

    static void run() throws Exception {
        Class<?> type=Class.forName("sts1solver.probe.BattleBench");
        Constructor<?> ctor=type.getDeclaredConstructor();
        Method setup=type.getDeclaredMethod("setup",String.class,long.class);
        Field suite=type.getDeclaredField("suite");
        ctor.setAccessible(true); setup.setAccessible(true); suite.setAccessible(true);
        int total=0,frames=0;
        long[] elapsed=new long[2];
        int repeats=Integer.getInteger("sts1bench.repeats",1);
        for(String mode:new String[]{"complex","field","midfight","catalog"}) {
            String prop="sts1bench."+mode;
            String previous=System.setProperty(prop,"true");
            try {
                Object bench=ctor.newInstance();
                for(int repeat=0;repeat<repeats;repeat++) for(String name:(String[])suite.get(bench)) {
                    if(name.equals("red-louses") || name.equals("red-sleep")) continue;
                    try {
                        Gameplay.reset();
                        setup.invoke(bench,name,584037L+total);
                        String live=Digest.ofCurrent(),rng=RngStamp.of();
                        World root=World.captureLive();
                        boolean reverse=(total&1)!=0;
                        List<String> first=observe(root,reverse,elapsed);
                        List<String> second=observe(root,!reverse,elapsed);
                        List<String> normal=reverse?second:first, reduced=reverse?first:second;
                        for(int r=0;r<normal.size();r++)
                            if(!normal.get(r).equals(reduced.get(r)))
                                throw new AssertionError(mode+" "+name+" forecast["+r+"] "
                                        +normal.get(r)+" vs "+reduced.get(r));
                        if(World.anyInstalled() || Driver.isInstalled() ||
                                !live.equals(Digest.ofCurrent()) || !rng.equals(RngStamp.of()))
                            throw new AssertionError("Leaked passive forecast "+name);
                        frames+=normal.size();
                        total++;
                    } finally {
                        if(name.equals("forced-fire") || name.equals("disabled-fire"))
                            Limits.setPotionDirective(0,"");
                    }
                }
            } finally {
                if(previous==null) System.clearProperty(prop);
                else System.setProperty(prop,previous);
            }
        }
        if(total!=50*repeats) throw new AssertionError("Missing forecasts "+total);
        Log.info("Passive forecasts matched: fights="+total+" frames="+frames
                +" nativeUs="+elapsed[0]/1000+" projectedUs="+elapsed[1]/1000);
        Log.info("EXECUTION PASS passive-draw");
    }
}
