package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import java.util.Arrays;
import java.util.Random;
import sts1solver.fast.vanilla.*;
import static sts1solver.fast.vanilla.CardIndex.*;

/** Themed stress cases, with a deliberate opening and randomized follow-through.
 * Each hand starts with two copies having equal turn cost but distinct combat cost. */
final class CardMix {
    private static final int[][] OPEN={
        {CORRUPTION,DARK_EMBRACE,DOUBLE_TAP,DUAL_WIELD},
        {BURST,PREPARED,NIGHTMARE,WELL_LAID_PLANS},
        {ECHO_FORM,SEEK,ECHO_FORM,RECYCLE},
        {OMNISCIENCE,FORETHOUGHT,ESTABLISHMENT,MEDITATE},
        {APOTHEOSIS,PURITY,MAYHEM,MADNESS}
    };
    private static final int[] PAIR={RAMPAGE,QUICK_SLASH,STREAMLINE,CUT_THROUGH_FATE,HAND_OF_GREED};
    private static final int[][] POOL={
        {EXHUME,TRUE_GRIT,ARMAMENTS,DUAL_WIELD,DOUBLE_TAP,BURNING_PACT,HAVOC,SENTINEL,OFFERING,
                POMMEL_STRIKE,RAMPAGE,HEADBUTT,SHRUG_IT_OFF,FIEND_FIRE,INFERNAL_BLADE,WARCRY},
        {PREPARED,EVISCERATE,TACTICIAN,REFLEX,BURST,ACROBATICS,SURVIVOR,CALCULATED_GAMBLE,DAGGER_THROW,
                SNEAKY_STRIKE,SETUP,ENDLESS_AGONY,BULLET_TIME,EXPERTISE,STORM_OF_STEEL,ADRENALINE},
        {HOLOGRAM,SEEK,SCRAPE,REBOOT,REBOUND,ALL_FOR_ONE,STREAMLINE,OVERCLOCK,RECYCLE,CLAW,
                STEAM_BARRIER,WHITE_NOISE,TURBO,SKIM,FTL,FORCE_FIELD},
        {MEDITATE,OMNISCIENCE,MASTER_REALITY,SCRAWL,RUSHDOWN,EMPTY_MIND,ERUPTION,FOREIGN_INFLUENCE,
                FLURRY_OF_BLOWS,CUT_THROUGH_FATE,WEAVE,THIRD_EYE,WINDMILL_STRIKE,SANDS_OF_TIME,SWIVEL,TRANQUILITY},
        {MADNESS,ENLIGHTENMENT,THINKING_AHEAD,FORETHOUGHT,PURITY,SECRET_TECHNIQUE,SECRET_WEAPON,
                MASTER_OF_STRATEGY,DEEP_BREATH,DISCOVERY,CHRYSALIS,METAMORPHOSIS,VIOLENCE,FLASH_OF_STEEL,
                APOTHEOSIS,JACK_OF_ALL_TRADES}
    };
    private static int sample(Random r,int group) {
        int[] pool=POOL[r.nextInt(6)==0?4:group];
        return pool[r.nextInt(pool.length)];
    }
    static void deal(AbstractPlayer p,Random r,int group,int index) {
        int offset=(index&1)*2;
        CardProbe.add(p.hand,OPEN[group][offset],r.nextBoolean());
        CardProbe.add(p.hand,OPEN[group][offset+1],true);
        CardProbe.add(p.hand,PAIR[group],false).modifyCostForCombat(-1);
        CardProbe.add(p.hand,PAIR[group],false).setCostForTurn(group==2 || group==4?1:0);
        for (int i=0;i<17;i++) CardProbe.add(i<3?p.hand:i<12?p.drawPile:p.discardPile,
                sample(r,group),r.nextBoolean());
        if (group==0) {
            CardProbe.add(p.exhaustPile,RAMPAGE,false);
            CardProbe.add(p.exhaustPile,RAMPAGE,false).modifyCostForCombat(-1);
        }
    }
    static Move opening(State s,int group,int index,int step) {
        if (step>=2) return null;
        int desired=OPEN[group][(index&1)*2+step];
        Combat c=new Combat(s);
        for (int i=0;i<s.hand.n;i++)
            if (s.card(s.hand.a[i]).kind==desired && c.canPlay(i,-1)) return Move.play(i,-1);
        return null;
    }
    static Move decide(State s,Move next,Random r) {
        int[] answers={};
        for (;;) {
            Combat plan=new Combat(s.copy());
            plan.step(next);
            int j=answers.length;
            if (plan.choices.count()<=j) return next;
            answers=Arrays.copyOf(answers,j+1);
            answers[j]=r.nextInt(plan.choices.limit(j));
            next=next.with(answers);
        }
    }
    static void compare(Combat expected,Combat cold) {
        if (expected.choices.count()!=cold.choices.count()) throw new AssertionError("cold screen count");
        for (int i=0;i<expected.choices.count();i++) {
            Choices.Window a=expected.choices.windows().get(i),b=cold.choices.windows().get(i);
            if (!a.screen.equals(b.screen) || !Arrays.equals(a.ids,b.ids) || !Arrays.equals(a.upgrades,b.upgrades)
                    || !Arrays.equals(a.picked,b.picked) || !Arrays.equals(a.moved,b.moved))
                throw new AssertionError("cold screen order "+i);
        }
    }
}
