package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.helpers.MonsterHelper;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.powers.StrengthPower;
import com.megacrit.cardcrawl.random.Random;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import sts1solver.Gameplay;
import sts1solver.drive.Driver;
import sts1solver.fast.CombatKernel;
import sts1solver.fast.CombatRng;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static sts1solver.fast.TurnPlanner.*;

/** Headless only. Compute entire lines without a world installed, then let a
 * separate native copy play them. In particular the engine never supplies
 * subsequent random outcomes, intent, target order or hand to the kernel. */
final class KernelCheck {
    private static final String EXORDIUM="com.megacrit.cardcrawl.monsters.exordium.";
    private static int roots,branches,actions,turns,shuffles,targets,victories;
    private static int walkWins,walkLosses;
    private final String label;
    private final String live=Digest.ofCurrent(),rng=RngStamp.of();
    private final AbstractPlayer player=AbstractDungeon.player;
    private final World root;
    private final NativeTactics tactics=new NativeTactics();
    private final Input in;
    private final CombatKernel kernel;
    private final State initial;

    private KernelCheck(String label) {
        this(label,World.captureLive());
    }

    private KernelCheck(String label,World root) {
        this.label=label;
        this.root=root;
        root.install();
        try { require(tactics.inspectInstalled(),"gate="+tactics.stage()); }
        finally { root.uninstall(); }
        in=tactics.input();
        require(tactics.counters().contains("numericAI=true") && in.frames[0]!=null,"missing numeric forecast");
        kernel=new CombatKernel(in);
        initial=kernel.root();
        restored();
        roots++;
    }

    private void require(boolean ok,String why) {
        if(!ok) throw new AssertionError("Kernel "+label+" "+why+" | "+Digest.ofCurrent()+" | "+RngStamp.of());
    }

    private void restored() {
        require(!World.anyInstalled() && !Driver.isInstalled() && player==AbstractDungeon.player &&
                live.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"live game changed");
    }

    private final class Branch {
        final List<State> before=new ArrayList<>();
        final List<Integer> moves=new ArrayList<>();
        final int[] options=new int[CombatKernel.MAX_MOVES];
        State state=initial;

        void push(int move) {
            State next=new State();
            int n=kernel.moves(state,options),index=0;
            while(index<n && options[index]!=move) index++;
            require(index<n,"not offered move="+move+" after "+moves);
            require(kernel.step(state,next,move),"refused move="+move+" after "+moves);
            before.add(state);
            moves.add(move);
            state=next;
        }

        void play(int index,int victim) {
            int token=state.hand(index);
            push(code(index,token,in.cards[token].aimed?victim:-1,-1,0));
        }

        // Check every physical hand slot, including adjacent equal faces.
        // Project picker answers to the card that opens the screen here.
        // The chosen answer is checked separately by the native driver.
        void targets(State current) {
            AbstractPlayer p=AbstractDungeon.player;
            List<AbstractMonster> enemies=AbstractDungeon.getMonsters().monsters;
            long offered=0,simulated=0;
            for(int i=0;i<p.hand.size();i++) {
                AbstractCard c=p.hand.group.get(i);
                if(!Driver.needsEnemyTarget(c)) {
                    if(Driver.playerCanUse(c,p,null)) offered|=1L<<(4*i);
                } else for(int j=0;j<enemies.size();j++) {
                    AbstractMonster m=enemies.get(j);
                    if(!m.isDeadOrEscaped() && Driver.playerCanUse(c,p,m)) offered|=1L<<(4*i+j+1);
                }
            }
            int n=kernel.moves(current,options);
            require(n>0 && options[n-1]==END,"missing END");
            for(int i=0;i<n-1;i++) if(index(options[i])!=POTION) {
                Action a=tactics.bind(options[i],null,current,false);
                require(a!=null,"unusable action "+options[i]);
                simulated|=1L<<(4*a.handIndex+a.targetIndex+1);
            }
            require(offered==simulated,"target mask expected="+offered+" got="+simulated+" path="+moves);
        }

        // Compare the *last* state too. Merely checking the next move would
        // miss discrepancies on the final draw of a non-terminal prefix.
        World verify() {
            return verify(null,-1);
        }

        // Record once, then use the *same* actions on another native fork.
        // Binding both times would conceal sandbox-local picker UUIDs.
        List<Action> verifyRegenerated(int at) {
            List<Action> path=new ArrayList<>();
            verify(path,-1);
            verify(path,at);
            return path;
        }

        private World verify(List<Action> path,int replayAt) {
            restored();
            World w=root.fork();
            Driver.begin();
            try {
                w.install();
                try {
                    if(replayAt>=0 && "GRID".equals(path.get(replayAt).screenKinds)) {
                        // Give the two equal draw cards different UUIDs from
                        // the original walk, before tracking physical copies.
                        List<AbstractCard> pile=AbstractDungeon.player.drawPile.group;
                        for(int i=0;i<pile.size();i++) pile.set(i,pile.get(i).makeCopy());
                    }
                    int shuffle=AbstractDungeon.shuffleRng.counter,card=AbstractDungeon.cardRandomRng.counter;
                    ReplayPiles physical=new ReplayPiles(in);
                    for(int i=0;i<=moves.size();i++) {
                        State expected=i<moves.size()?before.get(i):state;
                        String field=tactics.mismatch(expected,null);
                        if(field==null) field=physical.check();
                        require(field==null,"step="+i+" mismatch="+field+" path="+moves);
                        targets(expected);
                        require(AbstractDungeon.shuffleRng.counter-shuffle==expected.shuffleCount() &&
                                AbstractDungeon.cardRandomRng.counter-card==expected.cardRolls(),
                                "step="+i+" RNG offsets");
                        if(i==moves.size()) break;
                        boolean last=i+1==moves.size() && terminal();
                        require(last && state.loss()<in.hp || physical.expect(expected,moves.get(i),i+1<moves.size()?before.get(i+1):state),
                                "physical transition step="+i+" path="+moves);
                        Action a=replayAt>=0?path.get(i):tactics.bind(moves.get(i),null,expected,last);
                        require(a!=null,"bind step="+i+" path="+moves);
                        if(path!=null && replayAt<0) path.add(a);
                        if(replayAt<0 && "JustLucky".equals(a.cardId)) checkScry(a,chosen(moves.get(i)));
                        AbstractCard selected=null;
                        if(i==replayAt) {
                            AbstractPlayer p=AbstractDungeon.player;
                            selected="GRID".equals(a.screenKinds)?p.drawPile.group.get(p.drawPile.size()-2):
                                    p.hand.group.get(chosen(moves.get(i)));
                        }
                        Legal.applyOrRefuse(a);
                        if(i==replayAt) checkRegenerated(a,selected);
                        Solver.answerForReplay(a);
                        w.trimPresentation();
                        if(last) {
                            boolean won=state.loss()<in.hp;
                            String finalDrift=tactics.rngMismatch(state);
                            require(finalDrift==null,"terminal RNG "+finalDrift+" path="+moves);
                            if(!won) {
                                String mismatch=tactics.mismatch(state,null);
                                if(mismatch==null) mismatch=physical.check();
                                require(mismatch==null,"defeat state "+mismatch+" path="+moves);
                            }
                            require(Driver.combatOver() && Driver.playerDead()!=won &&
                                    Math.max(0,AbstractDungeon.player.currentHealth)==in.hp-state.loss(),
                                    "terminal HP or outcome at "+i+" path="+moves);
                            if(won) {
                                for(AbstractMonster enemy:AbstractDungeon.getMonsters().monsters)
                                    require(enemy.currentHealth<=0,"surviving monster at "+i);
                                walkWins++;
                            } else walkLosses++;
                            break;
                        }
                        require(Driver.settled() && !Driver.combatOver(),"unexpected terminal step="+i);
                    }
                    w.readBack();
                } finally { w.uninstall(); }
            } finally { Driver.end(); }
            restored();
            if(replayAt>=0) return w; // count a numeric branch only once
            branches++;
            actions+=moves.size();
            turns+=state.round();
            shuffles+=state.shuffleCount();
            targets+=state.cardRolls();
            if(KernelTiming.ENABLED) KernelTiming.record(kernel,initial,moves,state);
            return w;
        }

        boolean terminal() {
            if(state.loss()>=in.hp) return true;
            for(int i=0;i<in.enemies;i++) if(state.enemy(i)>0) return false;
            return true;
        }
    }

    private void checkScry(Action a,int pick) {
        List<AbstractCard> pile=AbstractDungeon.player.drawPile.group;
        int n=pile.size();
        String top=n>0?Legal.uuidOf(pile.get(n-1)):"";
        String second=n>1?Legal.uuidOf(pile.get(n-2)):"";
        String ids=pick<0?"":pick==0?top:pick==1?second:pick==2?top+","+second:second+","+top;
        require(ids.equals(a.choiceUuids) && (n==0?"":"GRID").equals(a.screenKinds),"scry binding pick="+pick);
    }

    private void checkRegenerated(Action a,AbstractCard selected) {
        List<AbstractCard> offered=Driver.selectionCandidates();
        String old=a.choiceUuids.split(",")[0];
        require(!old.isEmpty() && !Legal.uuidOf(selected).isEmpty() && !old.equals(Legal.uuidOf(selected)),
                "picker UUID did not change");
        List<AbstractCard> picked=Driver.picksFor(offered,a.choice,a.choiceDisplay,a.choiceUuids,a.choicePrints);
        require(picked.size()==a.choice.split(",").length && picked.get(0)==selected,"wrong regenerated copy");
        int slot=offered.indexOf(selected);
        // Modify private candidate lists only. Both screens must refuse
        // a stale position or a changed face, even for a multi-card pick.
        List<AbstractCard> moved=new ArrayList<>(offered);
        if("HAND".equals(a.screenKinds)) {
            require(slot>0 && !"Shiv".equals(moved.get(0).cardID),"invalid hand fixture");
            java.util.Collections.swap(moved,slot,0);
        } else moved.subList(slot,moved.size()).clear();
        require(Driver.picksFor(moved,a.choice,a.choiceDisplay,a.choiceUuids,a.choicePrints).isEmpty(),
                "moved picker slot accepted");
        // Spoil the *last* answer so a successful first match cannot
        // silently turn a two-card scry into a one-card scry.
        AbstractCard last=picked.get(picked.size()-1);
        AbstractCard upgraded=last.makeCopy();
        upgraded.upgrade();
        offered.set(offered.indexOf(last),upgraded);
        require(Driver.picksFor(offered,a.choice,a.choiceDisplay,a.choiceUuids,a.choicePrints).isEmpty(),
                "changed picker face accepted");
    }

    private static AbstractPlayer room(long seed,int ascension,String enemy,int count,String... hand) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=seed;
        spec.ascension=ascension;
        spec.relics=new String[0];
        spec.monsters=new String[count];
        Arrays.fill(spec.monsters,EXORDIUM+enemy);
        spec.deck=hand;
        return ordered(spec);
    }

    private static AbstractPlayer ordered(Synthetic.Spec spec) {
        AbstractPlayer p=ExecutionCheck.room(spec);
        // Preserve actual, distinct combat instances even for equal faces.
        List<AbstractCard> opening=new ArrayList<>(p.hand.group);
        p.hand.group.clear();
        for(String id:spec.deck) {
            int i=0;
            while(!opening.get(i).cardID.equals(id)) i++;
            p.hand.group.add(opening.remove(i));
        }
        return p;
    }

    private static void exercise(String enemy,int count,int ascension,long seed) {
        AbstractPlayer p=room(seed,ascension,enemy,count,
                "Sword Boomerang","Twin Strike","Pummel","Shrug It Off","Neutralize");
        // Keep the encounter alive to see repeated AI, debuffs, statuses
        // and reshuffles. Separate small fixtures below reach real terminals.
        p.currentHealth=p.maxHealth=999;
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.currentHealth=m.maxHealth=500;
        if(ascension>0) for(int i=0;i<3;i++) p.hand.group.get(i).upgrade();
        for(String id:new String[]{"Dagger Spray","Bash","Defend_R","Pommel Strike"})
            p.drawPile.addToTop(CardLibrary.getCopy(id));
        for(String id:new String[]{"Wound","Dazed","Defend_R"})
            p.discardPile.addToTop(CardLibrary.getCopy(id));
        AbstractDungeon.cardRandomRng.random(9);
        AbstractDungeon.shuffleRng.randomLong();
        KernelCheck t=new KernelCheck(enemy+" A"+ascension+" seed="+seed);
        Branch active=t.new Branch(),passive=t.new Branch();
        for(int turn=0;turn<(enemy.equals("Sentry")?MAX_TURNS-1:8);turn++) {
            // Pay for the first affordable card in physical hand order.
            for(int i=0;i<active.state.handCount();) {
                Card card=t.in.cards[active.state.hand(i)];
                if(card.cost>=0 && card.cost<=active.state.energy()) active.play(i,turn%count);
                else i++;
            }
            active.push(END);
            passive.push(END);
        }
        t.require(active.state.cardRolls()>0 && passive.state.cardRolls()==0 &&
                active.state.shuffleCount()>=2,"missing RNG coverage");
        passive.verify();
        World later=active.verify();
        if(ascension==20 && count==1) {
            // Forget the original forecast. Reconstruct from turn nine,
            // including the previous move and nonzero RNG positions.
            KernelCheck mid=new KernelCheck(t.label+" turn 9",later);
            Branch tail=mid.new Branch();
            for(int i=0;i<3;i++) tail.push(END);
            tail.verify();
        }
    }

    private static void retarget() {
        room(80331L,20,"Cultist",3,"Sword Boomerang","Dagger Spray","Wound","Wound","Wound");
        // Force the first two random hits to kill. The third has exactly
        // one live target, which still consumes one bounded sample.
        Random rolls=AbstractDungeon.cardRandomRng.copy();
        List<AbstractMonster> alive=new ArrayList<>(AbstractDungeon.getMonsters().monsters);
        alive.remove(rolls.random(0,2)).currentHealth=3;
        alive.remove(rolls.random(0,1)).currentHealth=3;
        int survivor=AbstractDungeon.getMonsters().monsters.indexOf(alive.get(0));
        int hp=alive.get(0).currentHealth;
        KernelCheck t=new KernelCheck("retarget after death");
        Branch a=t.new Branch(),b=t.new Branch();
        a.play(0,-1);
        t.require(a.state.cardRolls()==3 && a.state.enemy(survivor)==hp-3,"wrong target");
        a.push(END);
        b.push(END);
        a.push(END);
        b.push(END);
        b.verify();
        a.verify();
    }

    private static void combo(String enemy,int count,boolean upgrade,String... cards) {
        AbstractPlayer p=room(794217L,20,enemy,count,cards);
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.currentHealth=m.maxHealth=500;
        EnergyPanel.totalCount=6;
        p.powers.add(new StrengthPower(p,2));
        if(upgrade) for(AbstractCard c:p.hand.group) c.upgrade();
        if("Body Slam".equals(cards[2])) {
            // Printed damage follows current block while the in-pile copy
            // still has its initial base value. Both must re-evaluate on use.
            p.currentBlock=7;
            AbstractCard extra=CardLibrary.getCopy("Body Slam");
            if(upgrade) extra.upgrade();
            p.drawPile.addToTop(extra);
        }
        p.hand.applyPowers();
        KernelCheck t=new KernelCheck(Arrays.toString(cards)+" upgraded="+upgrade);
        Branch a=t.new Branch();
        for(int i=0;i<cards.length;i++) a.play(0,0);
        a.push(END);
        a.verify();
        if("Body Slam".equals(cards[2])) t.require(a.state.shuffleCount()==2,
                "four available cards requested as five must also consume an empty shuffle");
    }

    private static void reactive() {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=93881724L;
        spec.ascension=20;
        spec.relics=new String[0];
        spec.monsters=new String[]{EXORDIUM+"LouseNormal",EXORDIUM+"LouseDefensive"};
        spec.deck=new String[]{"Twin Strike","Sword Boomerang","Pummel","Dagger Spray","Riddle With Holes"};
        ordered(spec);
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.currentHealth=m.maxHealth=100;
        KernelCheck lice=new KernelCheck("multi-hit before Curl Up");
        for(int i=0;i<5;i++) {
            Branch fight=lice.new Branch();
            fight.play(i,i%2);
            for(int r=0;r<3;r++) fight.push(END);
            fight.verify();
        }
        // A kill removes one roll. The surviving louse acts from a
        // different AI position than in the no-kill branch.
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=1;
        KernelCheck fork=new KernelCheck("surviving louse");
        Branch kill=fork.new Branch(),leave=fork.new Branch();
        kill.play(0,0);
        for(int r=0;r<3;r++) {
            kill.push(END);
            leave.push(END);
        }
        kill.verify();
        leave.verify();

        spec.encounterKey=MonsterHelper.LAGAVULIN_ENC;
        spec.deck=new String[]{"Bludgeon","Wound","Wound","Wound","Wound"};
        ordered(spec);
        KernelCheck lag=new KernelCheck("damage wake vs idle wake");
        Branch wake=lag.new Branch(),wait=lag.new Branch();
        wake.play(0,0);
        for(int r=0;r<4;r++) {
            wake.push(END);
            wait.push(END);
        }
        lag.require(wake.state.loss()>wait.state.loss(),"wake branches merged");
        wait.verify();
        wake.verify();
    }

    private static void lightning() {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=81225L;
        spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
        spec.relics=new String[]{"Cracked Core"};
        spec.deck=new String[]{"Zap","Ball Lightning","Cold Snap","Dualcast","Rip and Tear"};
        spec.monsters=new String[]{EXORDIUM+"Cultist"};
        ordered(spec);
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=200;
        EnergyPanel.totalCount=5;
        KernelCheck t=new KernelCheck("lightning overflow, dualcast, attack and passive");
        Branch a=t.new Branch();
        for(int i=0;i<5;i++) a.play(0,0);
        a.push(END);
        t.require(a.state.cardRolls()==6,"unexpected lightning rolls");
        a.verify();
    }

    private static void drawAndDiscard() {
        AbstractPlayer p=room(6941L,20,"JawWorm",1,"Dagger Throw","Strike_R","Defend_R","Strike_R","Wound");
        for(String id:new String[]{"Bash","Pommel Strike","Strike_R","Defend_R"})
            p.discardPile.addToTop(CardLibrary.getCopy(id));
        KernelCheck t=new KernelCheck("choose shuffled draw");
        int newlyDrawn=t.initial.discarded(t.initial.nextDiscardIndex(t.in));
        Branch a=t.new Branch(),b=t.new Branch();
        a.push(code(0,t.initial.hand(0),0,5,newlyDrawn));
        b.push(code(0,t.initial.hand(0),0,3,t.initial.hand(3)));
        t.require(a.state.discarded(0)==newlyDrawn && b.state.hand(3)==newlyDrawn,
                "wrong forced discard order");
        a.push(END);
        b.push(END);
        a.verify();
        b.verify();
    }

    private static void pileEdges() {
        AbstractPlayer p=room(2167L,20,"Sentry",1,"Bash","Strike_R","Wound","Defend_R","Cleave");
        String[] cycle={"Bash","Wound","Neutralize","Defend_R","Cleave","Strike_R","Pommel Strike"};
        for(int i=0;i<27;i++) p.drawPile.addToTop(CardLibrary.getCopy(cycle[i%cycle.length]));
        KernelCheck t=new KernelCheck("large piles with Dazed");
        Branch a=t.new Branch();
        for(int i=0;i<6;i++) a.push(END);
        t.require(a.state.drawCount()>32 && a.state.shuffleCount()==1,"did not cross second word");
        for(int i=0;i<3;i++) a.push(END);
        a.verify();

        p=room(2181L,20,"Cultist",1,"Backflip","Wound","Wound","Wound","Wound");
        for(int i=0;i<5;i++) p.hand.addToTop(CardLibrary.getCopy("Wound"));
        p.drawPile.addToTop(CardLibrary.getCopy("Strike_R"));
        p.discardPile.addToTop(CardLibrary.getCopy("Defend_R"));
        KernelCheck cap=new KernelCheck("draw limited by hand size");
        Branch b=cap.new Branch();
        b.play(0,-1);
        cap.require(b.state.handCount()==10 && b.state.shuffleCount()==0,"shuffled after reaching cap");
        b.push(END);
        b.verify();
    }

    private static void delayedEnergy() {
        // A mid-combat request can carry both powers after the provider
        // left the three active piles. Neither forecast may assume a fixed
        // energy budget for the first draw after this decision.
        AbstractPlayer bonus=room(71192L,20,"Cultist",1,
                "Defend_R","Defend_R","Strike_R","Strike_R","Strike_R");
        bonus.powers.add(new com.megacrit.cardcrawl.powers.EnergizedPower(bonus,1));
        bonus.powers.add(new com.megacrit.cardcrawl.powers.EnergizedBluePower(bonus,2));
        KernelCheck saved=new KernelCheck("pending energy without its source");
        Branch payout=saved.new Branch();
        payout.push(END);
        saved.require(payout.state.energy()==6,"missing one-shot energy");
        payout.push(END);
        saved.require(payout.state.energy()==3,"energy bonus survived its payout");
        payout.verify();

        AbstractPlayer p=room(71193L,20,"Cultist",1,
                "Flying Knee","Conserve Battery","Flying Knee","Conserve Battery","Wound");
        p.hand.group.get(2).upgrade();
        p.hand.group.get(3).upgrade();
        EnergyPanel.totalCount=4;
        KernelCheck t=new KernelCheck("stack both delayed energy powers");
        Branch first=t.new Branch();
        first.play(0,0);
        first.play(0,-1);
        t.require(first.state.energized()==1 && first.state.energizedBlue()==1,"missing power");
        // Capture again while both powers are active, then stack each
        // independently and verify they expire after the next recharge.
        KernelCheck mid=new KernelCheck("active energy powers",first.verify());
        Branch a=mid.new Branch();
        a.play(0,0);
        a.play(0,-1);
        a.push(END);
        mid.require(a.state.energy()==7 && a.state.energized()==0 && a.state.energizedBlue()==0,"bad recharge");
        KernelCheck paid=new KernelCheck("reopen after energy payout",a.verify());
        paid.require(paid.initial.energy()==7,"reopened with wrong energy");
        Branch after=paid.new Branch();
        after.push(END);
        after.verify();
        a.push(END);
        mid.require(a.state.energy()==3 && after.state.energy()==3,"delayed energy applied twice");
        a.verify();
    }

    private static void stances() {
        AbstractPlayer p=room(71233L,20,"JawWorm",1,
                "Vigilance","Eruption","EmptyBody","EmptyFist","Wound");
        p.hand.group.get(3).upgrade();
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=100;
        KernelCheck t=new KernelCheck("exit Calm or Wrath");
        for(int enter=0;enter<2;enter++) for(int exit=1;exit<=2;exit++) {
            Branch a=t.new Branch();
            a.play(enter,0);
            a.play(exit,0);
            t.require(a.state.stance()==NEUTRAL && a.state.energy()==(enter==0?2:0),"stance energy");
            a.push(END);
            a.verify();
        }
    }

    private static AbstractPlayer hero(String name,String enemy,int count,boolean upgrade,String... cards) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=830129L;
        spec.ascension=20;
        spec.playerClass="com.megacrit.cardcrawl.characters."+name;
        spec.relics=new String[0];
        spec.monsters=new String[count];
        Arrays.fill(spec.monsters,EXORDIUM+enemy);
        spec.deck=cards;
        AbstractPlayer p=ordered(spec);
        // The first two are the pair under test. Keep the other cards
        // unchanged so the same damage and energy checks apply to both runs.
        if(upgrade) for(int i=0;i<2;i++) p.hand.group.get(i).upgrade();
        p.hand.applyPowers();
        return p;
    }

    private static void areaDebuffs(boolean upgrade) {
        AbstractPlayer p=hero("Ironclad","Sentry",3,upgrade,
                "Shockwave","Intimidate","Strike_R","Wound","Wound");
        for(int i=0;i<2;i++) p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
        KernelCheck t=new KernelCheck("Shockwave and Intimidate upgraded="+upgrade);
        int shock=upgrade?5:3;
        for(int first=0;first<=1;first++) {
            Branch a=t.new Branch();
            a.play(first,-1);
            // Each Sentry cancels the first Weak independently. Shockwave
            // applies Vulnerable second, after consuming that Artifact.
            for(int j=0;j<3;j++) t.require(a.state.enemyArtifact(j)==0 && a.state.enemyWeak(j)==0 &&
                    a.state.enemyVulnerable(j)==(first==0?shock:0),"Artifact order slot="+j);
            a.play(0,-1);
            int weak=first==0?(upgrade?2:1):shock;
            for(int j=0;j<3;j++) t.require(a.state.enemyWeak(j)==weak &&
                    a.state.enemyVulnerable(j)==shock,"area powers slot="+j);
            if(first==0) {
                a.play(0,1);
                t.require(a.state.enemy(1)==t.initial.enemy(1)-9,"Strike after Shockwave");
            }
            a.push(END);
            a.verify();
        }
    }

    private static void poisonAndDexterity(boolean upgrade) {
        AbstractPlayer p=hero("TheSilent","Cultist",2,upgrade,
                "Footwork","Bane","Deadly Poison","Defend_G","Wound");
        p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
        EnergyPanel.totalCount=4;
        KernelCheck start=new KernelCheck("Footwork upgraded="+upgrade);
        Branch setup=start.new Branch();
        setup.play(0,-1);
        setup.play(1,0);
        setup.play(1,-1);
        int dex=upgrade?3:2;
        start.require(setup.state.dexterity()==dex && setup.state.block()==5+dex,"Defend after Footwork");
        KernelCheck mid=new KernelCheck("Bane upgraded="+upgrade,setup.verify());
        mid.require(mid.initial.enemyPoison(0)==5 && mid.initial.enemyPoison(1)==0,"poisoned slot");
        for(int j=0;j<2;j++) {
            Branch a=mid.new Branch();
            a.play(0,j);
            int damage=(upgrade?10:7)*(j==0?2:1);
            mid.require(a.state.enemy(j)==mid.initial.enemy(j)-damage,"Bane target="+j);
            a.push(END);
            mid.require(a.state.dexterity()==dex && a.state.enemyPoison(0)==4,"power duration");
            a.verify();
        }
    }

    private static void frostAndBarrage(boolean upgrade) {
        hero("Defect","Cultist",2,upgrade,"Glacier","Barrage","Zap","Zap","Wound");
        EnergyPanel.totalCount=5;
        KernelCheck t=new KernelCheck("Glacier and Barrage upgraded="+upgrade);
        t.require(t.in.slots==3 && t.initial.orbs()==0,"expected three empty slots");
        World invalid=t.root.fork();
        invalid.install();
        try {
            AbstractDungeon.player.orbs.set(1,new com.megacrit.cardcrawl.orbs.Lightning());
            NativeTactics rejected=new NativeTactics();
            t.require(!rejected.inspectInstalled() && "powers".equals(rejected.stage()),"orb gap accepted");
        } finally { invalid.uninstall(); }
        t.restored();
        for(int occupied:new int[]{0,2,3}) {
            Branch a=t.new Branch();
            if(occupied==3) {
                a.play(2,-1);
                a.play(2,-1);
            }
            if(occupied>0) a.play(0,-1);
            int hp=a.state.enemy(0);
            a.play(occupied==0?1:0,0);
            t.require(a.state.enemy(0)==hp-occupied*(upgrade?6:4),"Barrage count="+occupied);
            if(occupied==0) a.play(0,-1);
            t.require(a.state.block()==(upgrade?10:7),"Glacier block");
            if(occupied==3) t.require(a.state.cardRolls()==1 &&
                    a.state.orbs()==(LIGHTNING | FROST<<2 | FROST<<4),"second Frost must evoke Lightning");
            a.push(END);
            t.require(a.state.cardRolls()==(occupied==3?2:0),"passive Lightning roll");
            a.verify();
        }
    }

    private static void bowlingAndDraw(boolean upgrade) {
        AbstractPlayer p=hero("Watcher","Cultist",3,upgrade,
                "BowlingBash","EmptyMind","Vigilance","Strike_P","Wound");
        AbstractDungeon.getMonsters().monsters.get(2).currentHealth=6;
        p.drawPile.addToTop(CardLibrary.getCopy("Defend_P"));
        p.discardPile.addToTop(CardLibrary.getCopy("Strike_P"));
        p.discardPile.addToTop(CardLibrary.getCopy("Wound"));
        KernelCheck t=new KernelCheck("Bowling Bash and Empty Mind upgraded="+upgrade);
        Branch calm=t.new Branch(),kill=t.new Branch();
        calm.play(2,-1);
        calm.play(1,-1);
        t.require(calm.state.stance()==NEUTRAL && calm.state.energy()==2 &&
                calm.state.handCount()==(upgrade?6:5) && calm.state.shuffleCount()==1,"Empty Mind across shuffle");
        kill.play(3,2);
        for(Branch a:new Branch[]{calm,kill}) {
            a.play(0,0);
            int hits=a==calm?3:2;
            t.require(a.state.enemy(0)==t.initial.enemy(0)-hits*(upgrade?10:7),"Bowling Bash count="+hits);
            a.push(END);
            a.verify();
        }
    }

    private static void scry(int draw,boolean upgrade,boolean duplicate) {
        AbstractPlayer p=room(79651L,20,"Cultist",1,"JustLucky","Pommel Strike","Wound","Strike_R","Wound");
        if(upgrade) p.hand.group.get(0).upgrade();
        if(draw==2) p.drawPile.addToTop(CardLibrary.getCopy(duplicate?"Strike_R":"Defend_R"));
        if(draw>0) p.drawPile.addToTop(CardLibrary.getCopy("Strike_R"));
        p.discardPile.addToTop(CardLibrary.getCopy("Bash"));
        KernelCheck t=new KernelCheck("scry draw="+draw+" upgraded="+upgrade+" duplicate="+duplicate);
        int choices=draw==0?0:draw==1 || !upgrade?1:4;
        int token=t.initial.hand(0);
        t.require(!t.kernel.step(t.initial,new State(),code(0,token,0,choices,0)),"accepted unavailable pick");
        for(int pick=-1;pick<choices;pick++) {
            Branch a=t.new Branch();
            a.push(code(0,token,0,pick,0));
            // Empty draw does not trigger a shuffle until Pommel Strike.
            t.require(a.state.shuffleCount()==0 && a.state.drawCount()==draw-(pick<0?0:pick<2?1:2),
                    "scry draw count");
            a.play(0,0);
            a.push(END);
            if(duplicate && (pick==1 || pick==3)) a.verifyRegenerated(0);
            else a.verify();
            t.require(!Driver.isScrySelection(),"scry flag leaked after replay");
        }
    }

    private static void regeneratedShivs() throws InterruptedException {
        AbstractPlayer p=hero("TheSilent","Cultist",1,false,
                "Cloak And Dagger","Backflip","Cloak And Dagger","Survivor","Dagger Throw");
        for(String id:new String[]{"Defend_G","Wound","Strike_G"}) p.drawPile.addToTop(CardLibrary.getCopy(id));
        EnergyPanel.totalCount=4;
        KernelCheck t=new KernelCheck("two generated Shivs separated by Backflip");
        List<Action> actions=null;
        for(int slot=0;slot<2;slot++) {
            Branch a=t.new Branch();
            for(int i=0;i<3;i++) a.play(0,-1);
            // Survivor, Dagger Throw, Shiv, Strike, Wound, Shiv. Discard
            // the later Shiv, preserving the other one across the shuffle.
            State s=a.state;
            t.require(s.handCount()==6 && s.hand(2)==t.in.shivToken && s.hand(5)==t.in.shivToken,
                    "missing generated Shivs");
            a.push(code(slot,s.hand(slot),slot==0?-1:0,5,s.hand(5)));
            t.require(a.state.hand(1)==t.in.shivToken,"discarded the first Shiv");
            a.push(END);
            t.require(a.state.shuffleCount()==1,"missing reshuffle after picker");
            actions=a.verifyRegenerated(3);
        }
        // Submit the Dagger Throw line on the synthetic room itself. This
        // traverses the live answer chain parser, including its separators.
        List<Solver.Step> steps=Solver.replay(t.root,actions);
        t.require(Solver.lastReplayFailedAt()<0 && steps.size()==5,"live picker replay");
        t.restored();
        Solver.Result result=Solver.resultForTest(java.util.Collections.<Action>emptyList(),new int[0],new int[0]);
        result.plan.addAll(steps);
        Gameplay.installPlanForTest(result,0);
        Gameplay.stopExecution(); // drive one decision at a time
        AbstractCard retained=null,discarded=null;
        for(int i=0;i<steps.size();i++) {
            if(i==3) {
                retained=p.hand.group.get(2);
                discarded=p.hand.group.get(5);
                t.require(!Legal.uuidOf(discarded).equals(actions.get(i).choiceUuids) &&
                        steps.get(i).routeLabel().contains("第5张"),"missing new Shiv or physical slot hint");
            }
            t.require(Gameplay.executeStep(),"live picker submission "+i);
            if(i==3) {
                for(int frame=0;frame<600 && !Driver.isAwaitingSelection();frame++) {
                    AbstractDungeon.getCurrRoom().souls.update();
                    AbstractDungeon.actionManager.update();
                }
                t.require(Driver.isAwaitingSelection(),"Dagger Throw did not open a picker");
                Gameplay.tick();
                Thread.sleep(sts1solver.ui.AutoPace.selectMinOpenMs()+40L);
                Gameplay.tick();
                t.require(!Driver.isAwaitingSelection(),"Dagger Throw picker refused");
            } else if(i==4) {
                for(int frame=0;frame<900 && Gameplay.pendingForTest();frame++) {
                    AbstractDungeon.getCurrRoom().update();
                    Gameplay.tick();
                }
            }
            ExecutionCheck.settle();
            t.require(Gameplay.lastDriftStepForTest()==0 && Gameplay.stepForTest()==i+1 &&
                    Digest.stable(steps.get(i).digest).equals(Digest.stable(Digest.ofCurrent())) &&
                    RngStamp.same(steps.get(i).rng),"synthetic execution diverged at "+i);
            if(i==3) t.require(p.hand.group.get(1)==retained && p.discardPile.group.contains(discarded),
                    "the live picker discarded a different Shiv");
        }
        Log.info("KERNEL PICKER regenerated Shivs, physical discard and reshuffle matched");
    }

    private static void lethalStab() {
        room(79342L,20,"FungiBeast",2,"Poisoned Stab","Wound","Wound","Wound","Wound");
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=2;
        KernelCheck t=new KernelCheck("lethal Poisoned Stab");
        Branch hit=t.new Branch();
        hit.play(0,0);
        World after=hit.verify();
        after.install();
        try {
            AbstractMonster dead=AbstractDungeon.getMonsters().monsters.get(0);
            t.require(hit.state.enemy(0)==0 && hit.state.enemyPoison(0)==0 && !dead.hasPower("Poison"),
                    "poison applied after lethal hit");
        } finally { after.uninstall(); }
        t.restored();
    }

    private static void mixed(int fungus,int prior) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=79343L;
        spec.ascension=20;
        spec.relics=new String[0];
        spec.monsters=new String[]{EXORDIUM+"GremlinFat",EXORDIUM+"GremlinFat"};
        spec.monsters[fungus]=EXORDIUM+"FungiBeast";
        spec.deck=new String[]{"Twin Strike","Poisoned Stab","Deadly Poison","Wound","Wound"};
        AbstractPlayer p=ordered(spec);
        if(prior>0) p.powers.add(new com.megacrit.cardcrawl.powers.VulnerablePower(p,prior,false));
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) {
            m.currentHealth=8;
            m.applyPowers();
        }
        KernelCheck t=new KernelCheck("mixed spores slot="+fungus+" vulnerable="+prior);
        Branch kill=t.new Branch(),spare=t.new Branch(),idle=t.new Branch();
        Branch poison=t.new Branch(),slow=t.new Branch(),other=t.new Branch();
        kill.play(0,fungus);
        spare.play(0,1-fungus);
        poison.play(1,fungus);
        slow.play(2,fungus);
        other.play(1,1-fungus);
        t.require(kill.state.playerVulnerable()==prior+2 && spare.state.playerVulnerable()==prior,
                "immediate Spore Cloud");
        t.require(poison.state.playerVulnerable()==prior && poison.state.enemy(fungus)==2 &&
                poison.state.enemyPoison(fungus)==3,"Poisoned Stab must leave the fungus alive");
        // Twin Strike and Poisoned Stab reach the same survivor mask and AI
        // position. With no existing Vulnerable their expiry rounds differ.
        for(Branch a:new Branch[]{idle,kill,poison,spare,other,slow}) {
            a.push(END);
            int expected=a==kill?prior+1:Math.max(0,prior-1)+(a==poison?2:0);
            t.require(a.state.playerVulnerable()==expected,"Spore Cloud countdown");
            if(a==kill || a==poison) t.require(a.state.loss()==7 && a.state.enemy(fungus)==0,
                    "Fat Gremlin attacks after poison in both slot orders");
            a.push(END);
            if(a==slow) t.require(a.state.enemy(fungus)==0 &&
                    a.state.playerVulnerable()==Math.max(0,prior-2)+2,"second poison tick");
            a.push(END);
            a.verify();
        }
    }

    private static void lightningGroup(int hp,int block) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=81225L;
        spec.ascension=20;
        spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
        spec.relics=new String[]{"Cracked Core"};
        spec.deck=new String[]{"Zap","Zap","Ball Lightning","Cold Snap","Dualcast"};
        spec.monsters=new String[]{EXORDIUM+"LouseNormal",EXORDIUM+"LouseDefensive",EXORDIUM+"LouseNormal"};
        ordered(spec);
        List<AbstractMonster> mobs=AbstractDungeon.getMonsters().monsters;
        for(AbstractMonster m:mobs) m.currentHealth=m.maxHealth=30;
        mobs.get(0).currentHealth=mobs.get(2).currentHealth=hp;
        mobs.get(0).currentBlock=block;
        KernelCheck t=new KernelCheck("multi-target lightning hp="+hp+" block="+block);
        int curl=t.initial.curl(0);
        t.require(curl>0,"missing Curl Up");
        for(int card=0;card<2;card++) {
            Branch overflow=t.new Branch();
            overflow.play(0,0);
            overflow.play(0,0);
            overflow.play(card,0);
            State s=overflow.state;
            t.require(s.cardRolls()==1,"one overflow roll");
            if(hp==1) t.require(s.enemy(0)==0 && s.enemy(2)==0 && s.enemy(1)==30,
                    "overflow retarget after lethal attack");
            else {
                // A queued Curl Up grants block *after* the evoked orb.
                // An attack absorbed by block cannot trigger it via lightning.
                int attack=card==0?7:6;
                t.require(s.enemy(0)==hp+block-attack-8 && s.armor(0)==(block<attack?curl:0) &&
                        s.curl(0)==(block<attack?0:curl),"overflow vs Curl Up");
            }
            overflow.push(END);
            overflow.verify();
        }
        Branch dual=t.new Branch(),passive=t.new Branch();
        dual.play(4,0);
        passive.play(0,0);
        passive.play(0,0);
        passive.push(END);
        t.require(dual.state.cardRolls()==2 && passive.state.cardRolls()==3,"individual orb rolls");
        if(hp==1) {
            // For this seed the live slot order is 0, 2, then the lone survivor 1.
            t.require(dual.state.enemy(0)==0 && dual.state.enemy(2)==0 && dual.state.enemy(1)==30 &&
                    passive.state.enemy(0)==0 && passive.state.enemy(2)==0 && passive.state.enemy(1)==27,
                    "retarget between lightning hits");
        } else t.require(dual.state.curl(0)==curl && passive.state.curl(0)==curl,
                "orb damage consumed Curl Up");
        dual.push(END);
        dual.verify();
        passive.verify();
    }

    private static void mixedSlimes(String size) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=39629L;
        spec.ascension=20;
        spec.relics=new String[0];
        spec.monsters=new String[]{EXORDIUM+"AcidSlime_"+size,EXORDIUM+"SpikeSlime_"+size};
        spec.deck=new String[]{"Twin Strike","Wound","Wound","Wound","Wound"};
        AbstractPlayer p=ordered(spec);
        p.currentHealth=p.maxHealth=200;
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.currentHealth=8;
        KernelCheck t=new KernelCheck("mixed slimes "+size);
        for(int target=-1;target<=1;target++) {
            Branch a=t.new Branch();
            if(target>=0) a.play(0,target);
            for(int i=0;i<5;i++) a.push(END);
            a.verify();
        }
    }

    private static void scryWin() throws Exception {
        // The only win at one HP is to discard *both* copies and draw
        // the third card before the opening attack.
        AbstractPlayer p=room(41213L,20,"JawWorm",1,"JustLucky","Pommel Strike","Wound","Wound","Wound");
        p.currentHealth=1;
        p.hand.group.get(0).upgrade();
        p.hand.applyPowers();
        for(String id:new String[]{"Strike_R","Wound","Wound"})
            p.drawPile.addToTop(CardLibrary.getCopy(id));
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=19;
        KernelCheck t=new KernelCheck("scry both copies for lethal");
        Solver.Result result=t.solve("tactical",null);
        Action first=result.plan.get(0).action;
        t.require(result.predictedTurns==1 && result.endHp()==1 && result.plan.size()==3 &&
                "JustLucky".equals(first.cardId) && "Wound,Wound".equals(first.choice) &&
                "GRID".equals(first.screenKinds),"missed scry lethal");
    }

    private Solver.Result solve(String expected,NativeTactics injected) throws Exception {
        QuickSession job=injected!=null && !ExecutionCheck.LEGACY ? ExecutionCheck.fastOnly(root,10000L)
                : new QuickSession(root,10000,false,true,5200,true);
        if(injected!=null) {
            Field field=QuickSession.class.getDeclaredField("tactics");
            field.setAccessible(true);
            field.set(job,injected);
        }
        for(int i=0;i<200 && !job.finished() && !job.paused();i++) job.advance(40L);
        Solver.Result result=job.result();
        if(!ExecutionCheck.LEGACY && injected!=null) {
            ExecutionCheck.numericResult(job,"mismatch");
            require(job.finished() && !job.paused() && !job.resume(1000L) &&
                    "mismatch".equals(job.searchPath()) && injected.rejected==1 && injected.attempts==1 &&
                    result!=null && !result.win && !result.lineFinished && !result.planVerified &&
                    result.plan.isEmpty() && job.verifiedWinner()==null && job.previewPath()==null,
                    "RNG mismatch exposed an executable route: "+job.planningSummary()+" "+job.tacticalCounters());
            restored();
            return result;
        }
        ExecutionCheck.numericResult(job,"verified");
        require(job.finished() && result!=null && result.win && result.planVerified && result.lineFinished &&
                expected.equals(job.searchPath()) && (injected==null?job.tacticalCounters().contains("numericAI=true"):
                        injected.rejected>0 && job.nodes()>0),
                job.planningSummary()+" "+job.tacticalCounters());
        restored();
        // Re-capture with the original copier, replaying freshly from the
        // unchanged opening, and compare every recorded RNG word.
        boolean old=Cloner.disableCloneOpt;
        try {
            Cloner.disableCloneOpt=true;
            List<Action> path=new ArrayList<>();
            for(Solver.Step step:result.plan) path.add(step.action);
            List<Solver.Step> proof=Solver.replay(World.captureLive(),path);
            require(Solver.lastReplayFailedAt()<0 && proof.size()==path.size() &&
                    proof.get(proof.size()-1).endsInVictory(),"replay failed");
            for(int i=0;i<proof.size();i++) {
                Solver.Step a=result.plan.get(i),b=proof.get(i);
                require(a.rng.equals(b.rng) && a.hp==b.hp && a.turnAfter==b.turnAfter &&
                        Arrays.equals(a.monsterHp,b.monsterHp) &&
                        Digest.stable(a.digest).equals(Digest.stable(b.digest)),"route diverged at "+i);
            }
        } finally { Cloner.disableCloneOpt=old; }
        restored();
        victories++;
        return result;
    }

    private static void twoTurns(String enemy,int count,String attack,int hp,int loss) throws Exception {
        AbstractPlayer p=room(93881724L,20,enemy,count,attack,"Wound","Wound","Wound","Wound");
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.currentHealth=hp;
        KernelCheck t=new KernelCheck(enemy+" "+attack);
        Solver.Result result=t.solve("tactical",null);
        t.require(result.endHp()==p.currentHealth-loss && result.predictedTurns==2 && result.potionsUsed==0 &&
                result.plan.size()==3 && result.plan.get(1).action.isEndTurn(),"unexpected two-turn score");
        // From the exact slots picked by the actual solver, also execute
        // the terminal move in the detached kernel with no live callbacks.
        Branch a=t.new Branch();
        for(Solver.Step step:result.plan) {
            if(step.action.isEndTurn()) a.push(END);
            else a.play(step.action.handIndex,step.action.targetIndex);
        }
        t.require(a.state.loss()==loss && a.state.shuffleCount()==1,"terminal injury or shuffle");
        for(int i=0;i<count;i++) t.require(a.state.enemy(i)==0,"missed terminal kill");
        // There is no next decision at which mismatch() could observe
        // the final RNGs. Verify the terminal stamp on these card kills.
        CombatRng.Position random=a.state.cardRandom();
        CombatRng shuffle=EnemySnapshot.snapshot(AbstractDungeon.shuffleRng);
        shuffle.randomLong();
        String prefix="cardRandom="+(AbstractDungeon.cardRandomRng.counter+random.calls)+":"+
                Long.toHexString(random.first)+":"+Long.toHexString(random.second)+
                ",shuffle="+shuffle.counter()+":"+Long.toHexString(shuffle.first())+":"+
                Long.toHexString(shuffle.second())+",";
        t.require(result.plan.get(result.plan.size()-1).rng.startsWith(prefix),"terminal card or shuffle RNG");
    }

    private static void split() throws Exception {
        AbstractPlayer p=room(93881724L,20,"SlimeBoss",1,
                "Impervious","Body Slam","Seeing Red","Sword Boomerang","Dagger Spray");
        for(int i=0;i<4;i++) p.hand.group.get(i).upgrade();
        p.hand.applyPowers();
        AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
        m.currentHealth=m.maxHealth/2+1;
        KernelCheck t=new KernelCheck("random attacks across splits");
        Solver.Result result=t.solve("phase",null);
        boolean split=false,randomAfter=false;
        for(Solver.Step s:result.plan) {
            if(s.monsterHp.length>1) split=true;
            if(split && "Sword Boomerang".equals(s.action.cardId)) randomAfter=true;
        }
        t.require(randomAfter && result.endHp()==p.currentHealth && result.predictedTurns<=3,
                "unexpected split route");
    }

    // A winning hit cancels the later draw. Keep a nonempty discard so
    // an extra draw is visible even if no subsequent card is played.
    private static void lethalDraw(String id) {
        boolean orb="Coolheaded".equals(id);
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=194271L;
        spec.ascension=20;
        spec.monsters=new String[]{EXORDIUM+"Cultist"};
        spec.relics=orb?new String[]{"Cracked Core"}:new String[0];
        if(orb) spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
        spec.deck=orb?new String[]{"Zap","Zap",id,"Wound","Wound"}:
                new String[]{id,"Wound","Wound","Wound","Wound"};
        AbstractPlayer player=ordered(spec);
        player.discardPile.addToTop(CardLibrary.getCopy("Wound"));
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=1;
        KernelCheck t=new KernelCheck("lethal before draw "+id);
        Branch line=t.new Branch();
        if(orb) {
            line.play(0,0);
            line.play(0,0);
        }
        if("Dagger Throw".equals(id))
            line.push(code(0,line.state.hand(0),0,1,line.state.hand(1)));
        else line.play(0,0);
        t.require(line.terminal() && line.state.shuffleCount()==0 && line.state.cardRolls()==(orb?1:0),
                "advanced a cancelled draw");
        line.verify();
    }

    private static void survivalDraw() {
        // Pair the lethal left-copy branch below with the same shuffle
        // and enough HP to complete the second deal.
        AbstractPlayer p=room(78911L,0,"Cultist",1,"Strike_R","Wound","Strike_R","Wound","Wound");
        p.currentHealth=12;
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=12;
        EnergyPanel.totalCount=1;
        for(int i=0;i<4;i++) p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
        AbstractDungeon.shuffleRng=new Random(1L);
        KernelCheck t=new KernelCheck("surviving hand after enemy attack");
        Branch b=t.new Branch();
        b.play(0,0);
        b.push(END);
        b.push(END);
        t.require(!b.terminal() && b.state.round()==2 && b.state.shuffleCount()==2,
                "surviving attack did not deal");
        b.verify();
    }

    private static void positionsAndFallback() throws Exception {
        // Same order trap as DiscardOrderCheck but entirely within the
        // numeric allowlist. Only the right copy returns after the shuffle.
        AbstractPlayer p=room(78911L,0,"Cultist",1,"Strike_R","Wound","Strike_R","Wound","Wound");
        p.currentHealth=1;
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=12;
        EnergyPanel.totalCount=1;
        for(int i=0;i<4;i++) p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
        AbstractDungeon.shuffleRng=new Random(1L);
        KernelCheck t=new KernelCheck("separated copies");
        Branch left=t.new Branch(),right=t.new Branch();
        left.play(0,0);
        right.play(2,0);
        left.push(END);
        right.push(END);
        t.require(left.state.hand(4)!=right.state.hand(4) && right.state.hand(4)==t.initial.hand(2),
                "merged distinct copies");
        right.verify();
        World losing=left.verify();
        left.push(END);
        left.verify();
        List<Solver.Step> loss=Solver.replay(losing,Arrays.asList(Action.endTurn()));
        t.require(loss.size()==1 && !loss.get(0).endsInVictory() && loss.get(0).hp==0 &&
                left.state.loss()==1 && left.state.enemy(0)==loss.get(0).monsterHp[0],"missed lethal turn");
        t.restored();
        Solver.Result result=t.solve("tactical",null);
        t.require(result.endHp()==1 && result.predictedTurns==2 && result.plan.size()==3 &&
                result.plan.get(0).action.handIndex==2 && result.plan.get(2).action.handIndex==4,
                "missed only winning line");

        // A correct full win with a corrupt terminal RNG stamp must not
        // pass just because there is no more card to bind.
        List<Action> path=new ArrayList<>();
        for(Solver.Step step:result.plan) path.add(step.action);
        int lethal=code(4,right.state.hand(4),0,-1,0);
        boolean[] reached={false};
        List<Solver.Step> partial=Solver.replay(t.root,path,path::get,()->{
            reached[0]=t.tactics.terminalMatches(right.state,lethal);
            Random stream=AbstractDungeon.shuffleRng;
            stream.random.setState(stream.random.getState(0),stream.random.getState(1)^1L);
            return t.tactics.terminalMatches(right.state,lethal);
        });
        t.require(reached[0] && partial.size()==path.size()-1,"terminal drift accepted");
        t.restored();

        // Keep the same visible board and counters but perturb one word in
        // each stream independently. No fault is ever applied to a live RNG.
        World other=t.root.fork();
        NativeTactics stale=new NativeTactics();
        other.install();
        try {
            ReplayPiles physical=new ReplayPiles(t.in);
            t.require(physical.check()==null,"capture physical hand");
            List<AbstractCard> copies=AbstractDungeon.player.hand.group;
            java.util.Collections.swap(copies,0,2);
            t.require(t.tactics.mismatch(t.initial,null)==null && "physicalHand".equals(physical.check()),
                    "missed equal-face physical swap");
            java.util.Collections.swap(copies,0,2);
            t.require(physical.check()==null,"physical cards not restored");
            for(Random random:new Random[]{AbstractDungeon.cardRandomRng,AbstractDungeon.shuffleRng,AbstractDungeon.aiRng}) {
                long x=random.random.getState(0),y=random.random.getState(1);
                random.random.setState(x^1,y);
                t.require(t.tactics.mismatch(t.initial,null)!=null,"accepted wrong RNG state");
                random.random.setState(x,y^1);
                t.require(t.tactics.mismatch(t.initial,null)!=null,"accepted wrong second RNG word");
                random.random.setState(x,y);
                random.counter++;
                t.require(t.tactics.mismatch(t.initial,null)!=null,"accepted wrong RNG counter");
                random.counter--;
            }
            t.require(t.tactics.mismatch(t.initial,null)==null,"failed to restore RNGs");
            AbstractDungeon.cardRandomRng.random(2);
            t.require(stale.inspectInstalled(),"stale fixture was rejected at inspection");
        } finally { other.uninstall(); }
        // RNG drift alone must invalidate the candidate in forced Fast.
        // Recheck the clean root using a fresh session.
        Solver.Result clean=t.solve(ExecutionCheck.LEGACY?"beam":"mismatch",stale);
        if(!ExecutionCheck.LEGACY) clean=t.solve("tactical",null);
        t.require(clean.endHp()==1 && clean.predictedTurns==2 &&
                clean.plan.get(0).action.handIndex==2 && clean.plan.get(2).action.handIndex==4,
                "wrong clean outcome");
        t.checkSwitch("sts1solver.nativeForecast","tactical");
        t.checkSwitch("sts1solver.disablePlanner","beam");
    }

    /** Legacy switches must work on the old solver and must not enable
     * a game-backed search on the numeric solver. */
    private void checkSwitch(String key,String path) {
        String saved=System.getProperty(key);
        try {
            System.setProperty(key,"true");
            QuickSession job=new QuickSession(root,10000,false,true,5200);
            for(int i=0;i<200 && !job.finished() && !job.paused();i++) job.advance(40L);
            Solver.Result r=job.result();
            ExecutionCheck.numericResult(job,"verified");
            if(!ExecutionCheck.LEGACY) path="tactical";
            require(job.finished() && path.equals(job.searchPath()) && r!=null &&
                    r.win && r.lineFinished && r.planVerified && r.endHp()==1 && r.predictedTurns==2 &&
                    r.plan.get(0).action.handIndex==2 && r.plan.get(2).action.handIndex==4,
                    key+" lost the physical winning line: "+job.planningSummary());
            require(!ExecutionCheck.LEGACY?job.tacticalCounters().contains("numericAI=true"):
                    "beam".equals(path)?job.nodes()>0:job.tacticalCounters().contains("numericAI=false"),
                    key+" changed search policy: "+job.tacticalCounters());
        } finally {
            if(saved==null) System.clearProperty(key); else System.setProperty(key,saved);
        }
        restored();
    }

    private Solver.Result solveReopened() {
        QuickSession job=new QuickSession(root,10000,false,true,5200,true);
        for(int i=0;i<100 && !job.finished() && !job.paused();i++) job.advance(40L);
        Solver.Result win=job.result();
        ExecutionCheck.numericResult(job,"verified");
        require(job.finished() && "tactical".equals(job.searchPath()) && win!=null &&
                win.win && win.planVerified && win.lineFinished && win.predictedTurns==2 &&
                job.tacticalCounters().contains("numericAI=true"),"late winner "+job.tacticalCounters());
        restored();
        victories++;
        return win;
    }

    private static void reopen(int dead) {
        room(823341L,20,"Cultist",2,"Strike_R","Strike_R","Strike_R","Wound","Wound");
        List<AbstractMonster> monsters=AbstractDungeon.getMonsters().monsters;
        monsters.get(dead).currentHealth=6;
        monsters.get(1-dead).currentHealth=12;
        EnergyPanel.totalCount=1;
        KernelCheck start=new KernelCheck("two cultists");
        Branch opening=start.new Branch();
        opening.play(0,dead);
        KernelCheck mid=new KernelCheck("reopen after killing slot "+dead,opening.verify());
        mid.require(mid.in.enemies==1 && mid.initial.enemy(0)==12,"wrong live subset");
        Branch suffix=mid.new Branch();
        suffix.push(END);
        suffix.verify();
        Solver.Result win=mid.solveReopened();
        for(Solver.Step step:win.plan) if(!step.action.isEndTurn())
            mid.require(step.action.targetIndex==1-dead,"bound dead native slot");
    }

    // Feed the solver's physical slots back into the detached kernel and
    // independently play that sequence on a native copy, including lethal.
    private void checkWin(Solver.Result win) {
        Branch line=new Branch();
        for(Solver.Step step:win.plan) {
            Action a=step.action;
            if(a.isEndTurn()) line.push(END);
            else {
                require(a.isCard(),"unexpected non-card action");
                line.play(a.handIndex,a.targetIndex);
            }
        }
        require(line.terminal() && line.state.loss()==0 && win.endHp()==in.hp &&
                line.state.round()+1==win.predictedTurns,"solver and kernel disagree on lethal");
        line.verify();
    }

    private static void heroWin(String hero,String setup,String attack,int hp) throws Exception {
        boolean draw="EmptyMind".equals(setup);
        AbstractPlayer p=hero(hero,"JawWorm",1,false,setup,draw?"Wound":attack,"Wound","Wound","Wound");
        if(draw) {
            p.stance=new com.megacrit.cardcrawl.stances.CalmStance();
            EnergyPanel.totalCount=1;
            p.drawPile.addToTop(CardLibrary.getCopy("Wound"));
            p.drawPile.addToTop(CardLibrary.getCopy(attack));
        }
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=hp;
        KernelCheck t=new KernelCheck(hero+" "+setup+" into "+attack);
        Solver.Result win=t.solve("tactical",null);
        t.require(win.plan.size()==2 && setup.equals(win.plan.get(0).action.cardId) &&
                attack.equals(win.plan.get(1).action.cardId),"missed first-turn combo");
        t.checkWin(win);
    }

    private static void emptyHandWin() {
        room(8638L,20,"Cultist",1,"Strike_R","Strike_R","Strike_R","Anger","Anger");
        AbstractDungeon.getMonsters().monsters.get(0).currentHealth=36;
        KernelCheck t=new KernelCheck("play the entire physical hand");
        Branch opening=t.new Branch();
        for(int i=0;i<5;i++) opening.play(0,0);
        KernelCheck mid=new KernelCheck("empty hand and zero energy",opening.verify());
        State s=mid.initial;
        int[] options=new int[CombatKernel.MAX_MOVES];
        mid.require(s.handCount()==0 && s.drawCount()==0 && s.energy()==0 && s.discardCount()==7 &&
                s.enemy(0)==6 && mid.kernel.moves(s,options)==1 && options[0]==END,"empty hand root");
        Solver.Result win=mid.solveReopened();
        mid.require(win.plan.size()==2 && win.plan.get(0).action.isEndTurn() &&
                win.plan.get(1).action.isCard(),"missed lethal from an empty hand");
        mid.checkWin(win);
    }

    // The choice generator has its own seed. It must not sample a game
    // stream or use a native state to decide what to play next.
    private static void walks(int batch) {
        String[][] decks={
                {"Uppercut","Thunderclap","Twin Strike","Pummel","Seeing Red","Impervious",
                        "Body Slam","Anger","Pommel Strike","Shrug It Off","Sword Boomerang","Inflame"},
                {"Dagger Throw","Backflip","Survivor","Dagger Spray","Poisoned Stab","Catalyst",
                        "Flying Knee","Leg Sweep","Blade Dance","Cloak And Dagger","Deadly Poison","Neutralize"},
                {"Conserve Battery","Rip and Tear","Ball Lightning","Coolheaded","Cold Snap","Zap",
                        "Dualcast","Defragment","Beam Cell","Sweeping Beam","Strike_B","Defend_B"},
                {"JustLucky","EmptyBody","EmptyFist","Eruption","Vigilance","Consecrate",
                        "WheelKick","JustLucky","Strike_P","Strike_P","Defend_P","Defend_P"}};
        String[][] more={{"Shockwave","Intimidate"},{"Footwork","Bane"},
                {"Glacier","Barrage"},{"EmptyMind","BowlingBash"}};
        String[] heroes={"Ironclad","TheSilent","Defect","Watcher"};
        int[] hp={80,70,75,72}; // Match the field fixtures for each character.
        String[] relics={"Burning Blood","Ring of the Snake","Cracked Core","PureWater"};
        String[][] foes={{"GremlinNob"},{"LouseNormal","LouseDefensive","FungiBeast"},
                {"Sentry","Sentry","Sentry"},{"AcidSlime_M","GremlinFat","SpikeSlime_M"}};
        java.util.Random choices=new java.util.Random(8098734L+batch*314159L);
        int[] levels=batch==0?new int[]{0,20}:new int[]{(batch-1)%21,20-(batch-1)%21};
        if(levels[0]==levels[1]) levels[1]=20;
        for(int hero=0;hero<decks.length;hero++) for(int i=0;i<foes.length;i++)
            for(int ascension:levels) {
                Synthetic.Spec spec=new Synthetic.Spec();
                spec.ascension=ascension;
                spec.maxHealth=hp[hero];
                spec.seed=6201731L+hero*311+i*61+ascension+batch*57107L;
                spec.playerClass="com.megacrit.cardcrawl.characters."+heroes[hero];
                spec.relics=new String[]{relics[hero]};
                spec.monsters=new String[foes[i].length];
                for(int j=0;j<spec.monsters.length;j++) spec.monsters[j]=EXORDIUM+foes[i][j];
                spec.deck=decks[hero].clone();
                spec.upgradeIndices=new int[]{0,3,5,7};
                // Keep the original long, nonterminal traces as batch 0.
                // Additional walks use the field HP and extra copies of
                // non-upgraded cards, so deck size and lethal timing vary.
                if(batch>0) {
                    // Every other batch also exercises the second set of
                    // four-class interactions, with the same opening HP.
                    if((batch&1)==0) {
                        spec.deck[5]=more[hero][0];
                        spec.deck[9]=more[hero][1];
                    }
                    int count=spec.deck.length;
                    spec.deck=Arrays.copyOf(spec.deck,count+choices.nextInt(9));
                    for(int j=count;j<spec.deck.length;j++) spec.deck[j]=spec.deck[8+choices.nextInt(4)];
                }
                AbstractPlayer p=ExecutionCheck.room(spec,hero==1?7:hero==3?6:5);
                if(batch==0) {
                    p.currentHealth=p.maxHealth=999;
                    for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.currentHealth=m.maxHealth=500;
                }
                KernelCheck t=new KernelCheck("walk "+spec.seed+" "+heroes[hero]);
                for(int k=0;k<3;k++) {
                    Branch b=t.new Branch();
                    walk: for(int turn=0;turn<(batch==0?6:10);turn++) {
                        for(int j=0;j<12;j++) {
                            int n=t.kernel.moves(b.state,b.options);
                            if(n==1 || k==2 && choices.nextInt(4)==0) break;
                            b.push(b.options[choices.nextInt(n-1)]);
                            if(b.terminal()) break walk;
                        }
                        b.push(END);
                        if(b.terminal()) break;
                    }
                    b.verify();
                }
            }
    }

    static void run() throws Exception {
        roots=branches=actions=turns=shuffles=targets=victories=0;
        for(int ascension:new int[]{0,20}) {
            for(String enemy:new String[]{"JawWorm","SlaverBlue","GremlinNob","Cultist","Sentry","Lagavulin",
                    "FungiBeast","AcidSlime_S","SpikeSlime_S","AcidSlime_M","SpikeSlime_M","GremlinThief","GremlinFat"})
                exercise(enemy,enemy.equals("Sentry") || enemy.equals("Cultist")?3:1,ascension,93881724L+roots*1721L);
        }
        retarget();
        drawAndDiscard();
        pileEdges();
        delayedEnergy();
        stances();
        scry(0,true,false);
        scry(1,true,false);
        scry(2,false,false);
        scry(2,true,false);
        scry(2,true,true);
        regeneratedShivs();
        scryWin();
        lethalStab();
        for(int slot=0;slot<=1;slot++) {
            mixed(slot,0);
            mixed(slot,2);
        }
        lightningGroup(30,0);
        lightningGroup(30,7);
        lightningGroup(1,0);
        mixedSlimes("M");
        mixedSlimes("S");
        for(boolean upgrade:new boolean[]{false,true}) {
            combo("Cultist",1,upgrade,"Seeing Red","Impervious","Body Slam","Defend_R","Body Slam");
            combo("Sentry",3,upgrade,"Uppercut","Thunderclap","Riddle With Holes","Backstab","Dramatic Entrance");
            combo("JawWorm",1,upgrade,"Leg Sweep","Poisoned Stab","Rip and Tear","Die Die Die","Dagger Spray");
            areaDebuffs(upgrade);
            poisonAndDexterity(upgrade);
            frostAndBarrage(upgrade);
            bowlingAndDraw(upgrade);
        }
        heroWin("Ironclad","Shockwave","Strike_R",9);
        heroWin("TheSilent","Deadly Poison","Bane",14);
        heroWin("Defect","Glacier","Barrage",8);
        heroWin("Watcher","EmptyMind","BowlingBash",7);
        emptyHandWin();
        twoTurns("FungiBeast",1,"Sword Boomerang",18,6);
        twoTurns("SpikeSlime_S",1,"Twin Strike",14,6);
        twoTurns("AcidSlime_M",1,"Twin Strike",20,12);
        twoTurns("Cultist",2,"Dagger Spray",16,0);
        for(String id:new String[]{"Pommel Strike","Dagger Throw","Sweeping Beam","WheelKick","Coolheaded"})
            lethalDraw(id);
        lightning();
        split();
        reactive();
        positionsAndFallback();
        survivalDraw();
        reopen(0);
        reopen(1);
        walks(0);
        int extra=Integer.getInteger("sts1bench.kernelBatches",0);
        if(extra>0) {
            int base=actions;
            walkWins=walkLosses=0;
            for(int batch=1;batch<=extra;batch++) walks(batch);
            Log.info("KERNEL EXTRA batches="+extra+" actions="+(actions-base)+
                    " wins="+walkWins+" losses="+walkLosses);
        }
        if(KernelTiming.ENABLED) KernelTiming.measure();
        Log.info("KERNEL roots="+roots+" branches="+branches+" actions="+actions+
                " turns="+turns+" shuffles="+shuffles+" randomTargets="+targets+
                " verifiedWins="+victories+(ExecutionCheck.LEGACY?" fallback=checked":" mismatch=checked"));
    }
}
