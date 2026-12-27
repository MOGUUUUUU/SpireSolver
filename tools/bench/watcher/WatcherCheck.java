package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.monsters.exordium.GremlinNob;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.fast.CombatKernel;
import sts1solver.fast.TurnPlanner;
import sts1solver.mirror.World;
import sts1solver.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Exact independent enumeration for two benchmark roots. Only replay() uses
 * the production simulator. Rules, deck operations, and traversal are local
 * and intentionally specific to this restricted card pool and enemy cycle.
 */
final class WatcherCheck {
    private static final int STRIKE=1, DEFEND=3, ERUPTION=5, VIGILANCE=7, BANE=9, MIRACLE=10;
    private static final int CALM=1, WRATH=2, END=15, CAP=16;
    private static final int BITS=Integer.getInteger("watcher.cacheBits",22);
    private static final long[] cache=new long[2<<BITS];

    private static int observe(CardGroup pile,int[] out) {
        int n=0;
        for(AbstractCard c:pile.group) {
            int face;
            switch(c.cardID) {
                case "Strike_P": face=STRIKE; break;
                case "Defend_P": face=DEFEND; break;
                case "Eruption": face=ERUPTION; break;
                case "Vigilance": face=VIGILANCE; break;
                case "AscendersBane": face=BANE; break;
                case "Miracle": face=MIRACLE; break;
                default: throw new AssertionError(c.cardID);
            }
            if(c.upgraded && face>=BANE || c.costForTurn!=c.cost || c.freeToPlayOnce)
                throw new AssertionError("Unexpected card state "+c.cardID);
            out[n++]=face+(c.upgraded?1:0);
        }
        return n;
    }

    private static final class Board {
        final int[] hand=new int[CAP],draw=new int[CAP],discard=new int[CAP];
        int h,d,x,round,shuffle,energy,stance,block,anger,hp,nob;

        void copy(Board b) {
            h=b.h; d=b.d; x=b.x; round=b.round; shuffle=b.shuffle; energy=b.energy;
            stance=b.stance; block=b.block; anger=b.anger; hp=b.hp; nob=b.nob;
            System.arraycopy(b.hand,0,hand,0,h);
            System.arraycopy(b.draw,0,draw,0,d);
            System.arraycopy(b.discard,0,discard,0,x);
        }

        // The root fixes all modifiers, consumables and RNG positions. Nob
        // follows a three-turn cycle with no random choices at A20. No card
        // here consumes a random target. Only the shuffle cursor can vary.
        boolean seen() {
            if(h+d+x>16 || (h|d|energy|stance)>>>4!=0 || (hp|block|anger|nob|round|shuffle)>>>8!=0)
                throw new AssertionError("Key overflow");
            long piles=0;
            for(int i=0;i<h;i++) piles=(piles<<4)|hand[i];
            for(int i=0;i<d;i++) piles=(piles<<4)|draw[i];
            for(int i=0;i<x;i++) piles=(piles<<4)|discard[i];
            // Nonzero faces determine the total count. h and d determine
            // the boundaries. The remaining bits pack all other variables.
            long stats=(long)hp<<56|(long)block<<48|(long)anger<<40|(long)nob<<32|
                    (long)h<<28|(long)energy<<24|(long)d<<20|(long)stance<<16|round<<8|shuffle;
            long z=piles*0x9e3779b97f4a7c15L+stats;
            z=(z^(z>>>29))*0xbf58476d1ce4e5b9L;
            int slot=(int)(z>>>(64-BITS))<<1;
            // No hash-only matches. Eviction merely causes re-expansion.
            if(cache[slot]==stats && cache[slot+1]==piles) return true;
            cache[slot]=stats;
            cache[slot+1]=piles;
            return false;
        }

        void play(int index,int cost) {
            energy-=cost;
            int face=hand[index];
            System.arraycopy(hand,index+1,hand,index,--h-index);
            if(face!=MIRACLE) discard[x++]=face;
            switch(face) {
                case STRIKE: case STRIKE+1:
                    nob-=(face==STRIKE?6:9)*(stance==WRATH?2:1);
                    break;
                case ERUPTION: case ERUPTION+1:
                    nob-=stance==WRATH?18:9;
                    if(stance==CALM) energy+=2;
                    stance=WRATH;
                    break;
                case VIGILANCE: case VIGILANCE+1:
                    block+=face==VIGILANCE?8:12;
                    stance=CALM;
                    anger+=3;
                    break;
                case DEFEND: case DEFEND+1:
                    block+=face==DEFEND?5:8;
                    anger+=3;
                    break;
                case MIRACLE: energy++; anger+=3; break;
                default: throw new AssertionError(face);
            }
        }

        void end(long[] seeds) {
            // T2 Skull Bash, then two Rush attacks while Vulnerable.
            boolean skull=round%3==0;
            int damage=((skull?8:16)+anger)*(skull?2:3)*(stance==WRATH?2:1)/2;
            hp-=Math.max(0,damage-block);
            if(hp<=0) return;
            int miracles=0;
            for(int i=h-1;i>=0;i--) {
                if(hand[i]==MIRACLE) miracles++;
                else if(hand[i]!=BANE) discard[x++]=hand[i];
            }
            h=miracles;
            Arrays.fill(hand,0,h,MIRACLE);
            for(int i=0;i<5;i++) {
                if(d==0) {
                    Random rng=new Random(seeds[shuffle++]);
                    for(int n=x;n>1;n--) {
                        int j=rng.nextInt(n),tmp=discard[j];
                        discard[j]=discard[n-1];
                        discard[n-1]=tmp;
                    }
                    System.arraycopy(discard,0,draw,0,x);
                    d=x; x=0;
                }
                hand[h++]=draw[--d];
            }
            round++; energy=3; block=0;
        }
    }

    private final long[] seeds=new long[32];
    private final Board[] stack=new Board[96];
    private final int[] path=new int[stack.length];
    private int[] best;
    private int minRemaining=Integer.MAX_VALUE;
    private long expanded,hits,losses,wins;

    // Exhaust all physical positions and ending the turn. A card reduces
    // hand size and an END advances the round, so recursion cannot cycle.
    private void visit(int depth) {
        Board b=stack[depth];
        if(b.hp<=0 || b.nob<=0) {
            if(b.hp<=0) losses++; else wins++;
            int remaining=Math.max(0,b.nob);
            if(remaining<minRemaining) {
                minRemaining=remaining;
                best=Arrays.copyOf(path,depth);
            }
            return;
        }
        if(b.seen()) { hits++; return; }
        expanded++;
        Board child=stack[depth+1];
        path[depth]=END;
        child.copy(b);
        child.end(seeds);
        visit(depth+1);
        for(int i=0;i<b.h;i++) {
            int face=b.hand[i];
            if(face==BANE) continue;
            int cost=face==MIRACLE?0:face==ERUPTION || face==VIGILANCE || face==VIGILANCE+1?2:1;
            if(cost>b.energy) continue;
            path[depth]=i;
            child.copy(b);
            child.play(i,cost);
            visit(depth+1);
        }
    }

    private void replay(World root,long seed) {
        NativeTactics nt=new NativeTactics();
        root.install();
        try {
            if(!nt.inspectInstalled() || !nt.counters().contains("numericAI=true"))
                throw new AssertionError(nt.stage());
        } finally { root.uninstall(); }
        TurnPlanner.Input in=nt.input();
        CombatKernel kernel=new CombatKernel(in);
        TurnPlanner.State[] states=new TurnPlanner.State[best.length+1];
        states[0]=kernel.root();
        int[] moves=new int[best.length];
        for(int i=0;i<best.length;i++) {
            TurnPlanner.State current=states[i];
            if(best[i]==END) moves[i]=TurnPlanner.END;
            else {
                int face=current.hand(best[i]);
                moves[i]=TurnPlanner.code(best[i],face,in.cards[face].aimed?0:-1,-1,0);
            }
            states[i+1]=new TurnPlanner.State();
            if(!kernel.step(current,states[i+1],moves[i])) throw new AssertionError("Refused "+i);
        }
        List<Action> actions=new ArrayList<>(Collections.nCopies(best.length,(Action)null));
        List<Solver.Step> proof=Solver.replay(root,actions,i->nt.mismatch(states[i],null)==null?
                nt.bind(moves[i],null,states[i],i+1==moves.length):null,
                ()->nt.terminalMatches(states[best.length-1],moves[best.length-1]));
        if(proof.size()!=best.length || Solver.lastReplayFailedAt()>=0 || World.anyInstalled() || Driver.isInstalled())
            throw new AssertionError("Replay stopped at "+proof.size());
        Solver.Step last=proof.get(proof.size()-1);
        if(last.monsterHp[0]!=minRemaining || last.hp!=0 || last.endsInVictory() || last.turn!=6)
            throw new AssertionError("Terminal mismatch");
        Log.info("WATCHER native seed="+seed+" turn="+last.turn+" player="+last.hp+" enemy="+minRemaining);
    }

    private void check(long seed,String key,String deck,int expected) throws Exception {
        Gameplay.reset();
        Class<?> type=Class.forName("sts1solver.probe.BattleBench");
        Constructor<?> ctor=type.getDeclaredConstructor();
        Method setup=type.getDeclaredMethod("setup",String.class,long.class);
        Method signature=type.getDeclaredMethod("signature"),hash=type.getDeclaredMethod("rootKey",String.class);
        Field dk=type.getDeclaredField("deckKey");
        ctor.setAccessible(true); setup.setAccessible(true); signature.setAccessible(true);
        hash.setAccessible(true); dk.setAccessible(true);
        Object b=ctor.newInstance();
        setup.invoke(b,"starter",999L);
        setup.invoke(b,"purple-elite",seed);
        String start=(String)signature.invoke(null);
        if(!key.equals(hash.invoke(null,start)) || !deck.equals(dk.get(b)))
            throw new AssertionError("Opening mismatch "+seed+" "+hash.invoke(null,start));
        Log.info("WATCHER opening seed="+seed+" rootKey="+key+" deckKey="+deck+" "+start);
        AbstractPlayer p=AbstractDungeon.player;
        AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
        if(GameActionManager.turn!=2 || AbstractDungeon.ascensionLevel!=20 || !(m instanceof GremlinNob)
                || m.getIntentBaseDmg()!=8 || m.getPower("Anger").amount!=3 || !"Calm".equals(p.stance.ID)
                || p.currentHealth!=65 || EnergyPanel.totalCount!=3 || p.currentBlock!=0)
            throw new AssertionError("Unexpected room");
        Arrays.setAll(stack,i->new Board());
        Board opening=stack[0];
        opening.hp=p.currentHealth; opening.energy=3; opening.stance=CALM; opening.nob=m.currentHealth;
        opening.h=observe(p.hand,opening.hand);
        opening.d=observe(p.drawPile,opening.draw);
        opening.x=observe(p.discardPile,opening.discard);
        World root=World.captureLive(),sample=root.fork();
        sample.install();
        try {
            for(int i=0;i<seeds.length;i++) seeds[i]=AbstractDungeon.shuffleRng.randomLong();
        } finally { sample.uninstall(); }
        Arrays.fill(cache,0L);
        long begin=System.nanoTime();
        visit(0);
        Log.info("WATCHER result seed="+seed+" ms="+(System.nanoTime()-begin)/1000000+
                " expanded="+expanded+" cacheHits="+hits+" losses="+losses+" wins="+wins+
                " minEnemyHp="+minRemaining+" slots="+Arrays.toString(best));
        if(wins!=0 || minRemaining!=expected) throw new AssertionError("Unexpected optimum "+seed);
        replay(root,seed);
        if(!start.equals(signature.invoke(null))) throw new AssertionError("Live fixture changed");
    }

    static void run() throws Exception {
        new WatcherCheck().check(635673951L,"rI8zCWB_XY58EYrJS4S26FqXOuxiInF6O9c5oSn5abo",
                "MdF7EUhlqI3y33Wq1aMXz7OZMxbfob9EP1tjuGQaa24",11);
        new WatcherCheck().check(728681634L,"Nj84Zj8kwW0IKTr_Sec_1NvGKxWSAZeiURhN0oBNB6Y",
                "X0mSjBj_0i7_cvLwR_GBvrUcsReG9dznlSdpdKeAezY",6);
    }
}
