package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.CardIndex.*;

/** Ordering for loop setup. Drawing junk parks it in hand, discarding
 * it leaves it in circulation, and exhaust can generate new cards. */
final class CycleSetup {
    private int draws,attacks,kicks,hooks,calm,wrath,held,outside,removable,cheap;
    private boolean rush,copy,repeatExhaust;
    private final boolean sundial,discover;
    final boolean conditional,thinning;
    private final State root;
    private final int[] singleUseDraw;
    private int reserve,readyDraw;
    private boolean observed,shortOfDraw,canSave;
    boolean saving;

    CycleSetup(State root) {
        this.root=root;
        singleUseDraw=new int[root.count()+1];
        sundial=root.relic("Sundial");
        inspect(root);
        thinning=repeatExhaust;
        discover=!stances(root) && !pair();
        // In conditional loops the enabler is more important than an
        // early redraw. Keep both halves until that condition is met.
        conditional=stances(root) || pair() && kicks+hooks>0;
    }

    // Measure the change outside the hand, after hand limits, discards
    // and triggered effects. Only root serials mean the same thing on
    // sibling paths. This is an ordering hint, never a reachability test.
    void observe(State before,Move move,State after) {
        // Conditional engines already reserve their enablers. The
        // outside-card estimate is for direct redraws.
        if(conditional || saving || move.kind!=Move.PLAY || before.turn!=after.turn ||
                after.exhaust.n<=before.exhaust.n) return;
        int id=before.hand.a[move.slot];
        int moved=before.draw.n+before.discard.n-after.draw.n-after.discard.n;
        if(moved>1 && id<singleUseDraw.length && after.exhaust.contains(id)) {
            singleUseDraw[id]=Math.max(singleUseDraw[id],moved);
            observed=true;
        }
    }

    boolean retryWithReserve() {
        if(saving || !shortOfDraw || !canSave) return false;
        saving=true;
        return true;
    }

    static int setupTurns(State s) {
        if(s.relic("Velvet Choker")) return 0;
        CycleSetup check=new CycleSetup(s);
        // Even with the whole deck in hand a power may still need
        // to be played before the first rotation.
        if(s.draw.n+s.discard.n==0 && check.removable==0) return 0;
        int size=s.hand.n+s.draw.n+s.discard.n-check.removable;
        // A compact deck with cheap plays can cycle through effects of
        // other cards or relics. Don't require a known attacking pair.
        if(check.discover)
            return size<=10 && check.cheap>=2 && (check.removable>0 ||
                    s.relic("Sundial") || s.relic("Unceasing Top"))?3:0;
        // Reusable exhaust can thin a deck over several shuffles. With
        // only single-use tools, give the ordinary search an earlier turn.
        if(check.repeatExhaust) return 5;
        // A cantrip can draw its partner before entering discard. Rushdown
        // has to return both stance cards to the same hand.
        return size<=check.limit()?3:0;
    }
    // An extra slot lets multi-draw reach the next shuffle with Sundial.
    private int limit() { return pair() && !sundial?11:10; }
    private boolean pair() {
        return draws>=2 || draws==1 && attacks==1 && copy;
    }
    private boolean stances(State s) {
        return rush && calm+wrath<=(s.relic("VioletLotus")?3:2);
    }
    private static boolean reusable(State s,Face f) {
        return !f.exhaust && !f.exhaustOnce && !f.purge &&
                !(f.type==Face.SKILL && s.player.has("Corruption"));
    }
    private static boolean redraw(State s,Face f) {
        if(!reusable(s,f)) return false;
        switch(f.kind) {
            case DROPKICK: case HEEL_HOOK: return f.turnCost<=1;
            case POMMEL_STRIKE: case SHRUG_IT_OFF: case COOLHEADED:
            case FLASH_OF_STEEL: case FINESSE: case DEEP_BREATH: case QUICK_SLASH:
            case BACKFLIP: case SKIM: case SWEEPING_BEAM: case ALL_FOR_ONE:
            case ESCAPE_PLAN: case PREPARED: case CALCULATED_GAMBLE: case ACROBATICS:
                return f.turnCost==0 || f.turnCost==1 && s.relic("Sundial");
            default: return false;
        }
    }
    private void inspect(State s) {
        draws=attacks=kicks=hooks=held=outside=removable=cheap=0;
        reserve=readyDraw=0;
        calm=wrath=10;
        rush=s.player.has("Adaptation");
        copy=false;
        repeatExhaust=s.player.has("Corruption");
        inspect(s,s.hand);
        inspect(s,s.draw);
        inspect(s,s.discard);
    }
    private void inspect(State s,Pile pile) {
        for(int i=0;i<pile.n;i++) {
            Face f=s.card(pile.a[i]);
            if(observed && f.serial<singleUseDraw.length && singleUseDraw[f.serial]>0) {
                // Its own exhaust already counts as one removable card.
                reserve+=singleUseDraw[f.serial]-1;
                if(pile==s.hand && f.turnCost!=-2 && (f.free || f.turnCost<=s.energy))
                    readyDraw+=singleUseDraw[f.serial];
            }
            if(f.exhaust || f.exhaustOnce || f.ethereal || f.type==Face.POWER) removable++;
            if(f.turnCost>=0 && f.turnCost<=(sundial?1:0) &&
                    f.type!=Face.POWER && reusable(s,f)) cheap++;
            boolean core=true;
            switch(f.kind) {
                case RUSHDOWN: rush=true; break;
                case INNER_PEACE: case FEAR_NO_EVIL: case VIGILANCE:
                    core=reusable(s,f);
                    if(core) calm=Math.min(calm,f.turnCost);
                    break;
                case ERUPTION: case TANTRUM: case INDIGNATION:
                    core=reusable(s,f);
                    if(core) wrath=Math.min(wrath,f.turnCost);
                    break;
                case PANACHE: case A_THOUSAND_CUTS: case REFLEX: case TACTICIAN: break;
                case DUAL_WIELD: copy=true; break;
                case PURITY: removable+=f.magic; core=false; break;
                case FIEND_FIRE: removable+=9; core=false; break;
                case TRUE_GRIT: case BURNING_PACT: case SECOND_WIND: case SEVER_SOUL:
                case RECYCLE: case CORRUPTION:
                    repeatExhaust=true; core=false; break;
                default:
                    core=redraw(s,f);
                    if(core) {
                        draws++;
                        if(f.type==Face.ATTACK) attacks++;
                        if(f.kind==DROPKICK) kicks++;
                        if(f.kind==HEEL_HOOK) hooks++;
                    }
            }
            if(pile==s.hand) { if(core) held++; }
            else if(!core) outside++;
        }
    }
    long rank(State s,boolean boundary,int value,int missing,int left) {
        inspect(s);
        boolean stance=stances(s),pair=pair();
        int total=s.hand.n+s.draw.n+s.discard.n;
        int excess=Math.max(0,total-limit());
        // Count physical returns on this branch only. A full hand of
        // other copies, or the last draw batch, is not evidence of reuse.
        int returns=0;
        Pile history=s.playedThisTurn;
        if(!conditional) {
            for(int i=history.n-1;i>=Math.max(0,history.n-10) && returns<3;i--)
                if(s.hand.contains(history.a[i])) returns++;
        }
        // Preserve both halves even when burning a key card would draw
        // more now. Prefer compression until the rest fits in hand.
        boolean viable=stance || pair || returns>0 || !conditional && cheap>=2;
        long score=(viable?0:-20000)-460L*excess+70L*held;
        if(!conditional) score+=200L*returns;
        boolean shortfall=s.draw.n+s.discard.n>1 && total-removable-reserve>s.handSize+1;
        // Once a fresh hand can reach the loop, do not trade HP for
        // one more exhaust. Keep the normal ranking on the first pass.
        if(!saving || !boundary || shortfall || excess>0)
            score-=140L*outside+(conditional?0:60L*total);
        if(observed) score+=reserveScore(s,boundary,shortfall,missing);
        if(stance) {
            if(s.player.has("Adaptation")) score+=550;
            if("Calm".equals(s.stance)) score+=200;
        }
        if(pair) {
            if(draws>=2) score+=300;
            if(kicks+hooks>0) for(Unit u:s.enemies) if(u.alive() &&
                    (kicks==0 || u.has("Vulnerable")) && (hooks==0 || u.has("Weakened"))) {
                score+=350;
                break;
            }
        }
        if(s.player.has("Dark Embrace")) score+=350;
        if(s.player.has("Corruption")) score+=250;
        if(s.player.has("Panache") || s.player.has("Thousand Cuts")) score+=500;
        if(s.player.has("No Draw")) score-=1000;
        // Keep enough energy to play the initiator. A new hand still
        // has the full turn to answer its incoming attack.
        return score+60L*value+90L*Math.min(4,s.energy)-left-
                (boundary?0:12L*Math.min(s.player.hp,missing)/(1+s.energy));
    }

    // A new hand may leave too many cards outside for a one-card
    // redraw. Keep a way to close that gap after thinning. Multi-draw
    // and other engines still get the unmodified first pass.
    private int reserveScore(State s,boolean boundary,boolean shortfall,int missing) {
        int away=s.draw.n+s.discard.n;
        if(!saving) {
            if(boundary) {
                shortOfDraw|=shortfall && reserve==0;
                canSave|=!shortfall && reserve>0;
            }
            return 0;
        }
        int score=shortfall?-6000:0;
        // Let natural draws reach the first reshuffle with the burst
        // intact. After that, prefer spending it to close the gap.
        if(s.shuffle.counter()==root.shuffle.counter()) score+=700*reserve;
        if(!boundary) score-=60*Math.min(s.player.hp,missing);
        if(readyDraw>0 && away<=readyDraw+1 && s.hand.n<10) score+=1500;
        // Spare basic cards and junk are cheaper to lose than a
        // reusable effect which may be the only way to finish.
        for(int i=0;i<s.exhaust.n;i++) {
            Face f=s.card(s.exhaust.a[i]);
            if(!f.exhaust && !f.exhaustOnce && !f.starterStrike && !f.starterDefend &&
                    f.type!=Face.STATUS && f.type!=Face.CURSE) score-=keep(f)?6000:300;
        }
        return score;
    }

    // For general circulation, try each burn count in hand order and
    // save the remaining work for drawing and replaying the survivors.
    int answerLimit(State s,Move move,int normal) {
        if(conditional || move.kind!=Move.PLAY) return normal;
        Face f=s.card(s.hand.a[move.slot]);
        return f.kind==PURITY?Math.min(normal,1+f.magic):normal;
    }

    // Purity's first few permutations often all remove a core card in
    // slot zero. Encode one extra choice in Choices.choose order, leaving
    // the relative order of every survivor intact.
    int purgeRank(State s,Move move,LoopDistance model) {
        if(move.kind!=Move.PLAY) return 0;
        Face purge=s.card(s.hand.a[move.slot]);
        if(purge.kind!=PURITY) return 0;
        int n=s.hand.n-1,max=Math.min(n,purge.magic),picked=0,order=0,scale=1;
        for(int i=0;i<s.hand.n && picked<max;i++) {
            if(i==move.slot) continue;
            Face f=s.card(s.hand.a[i]);
            if(model.observedDraw(f.serial) || redraw(s,f) || keep(f)) continue;
            int index=i-(i>move.slot?1:0)-picked;
            order+=index*scale;
            scale*=n-picked;
            picked++;
        }
        return picked+(max+1)*order;
    }
    private boolean keep(Face f) {
        if(f.type==Face.POWER || f.type==Face.ATTACK && f.damage==0) return true;
        // A scaling finisher can display nonzero damage after a setup
        // play. Check the same physical attack at the opening as well.
        if(saving && f.type==Face.ATTACK && f.serial<=root.count() && root.card(f.serial).damage==0) return true;
        switch(f.kind) {
            case INNER_PEACE: case FEAR_NO_EVIL: case VIGILANCE:
            case ERUPTION: case TANTRUM: case INDIGNATION: case DUAL_WIELD:
            case MASTER_OF_STRATEGY: case SCRAWL: case BURNING_PACT: case PURITY:
            case REFLEX: case TACTICIAN:
            case TRIP: case BLIND: case SHOCKWAVE: case TERROR: case BASH:
            case THUNDER_CLAP: case UPPERCUT: case NEUTRALIZE: case SUCKER_PUNCH:
            case CLOTHESLINE: case LEG_SWEEP: case BEAM_CELL: return true;
            default: return false;
        }
    }
}
