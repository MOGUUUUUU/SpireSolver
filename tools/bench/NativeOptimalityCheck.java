package sts1solver.search;

import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.BlockPotion;
import com.megacrit.cardcrawl.potions.FirePotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.potions.StrengthPotion;
import sts1solver.drive.Driver;
import sts1solver.mirror.CardPrint;
import sts1solver.mirror.Cloner;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * A deliberately tiny reference search against actual game transitions. The
 * fixtures have only player-selected cards without pickers, Cultists, and an
 * optional Fire, Strength or Block Potion. Every legal slot and target is tried, including passing
 * with energy left. No hand deduplication, search ranking or transpositions.
 * Resource limits fail this check. They can never stand in for a terminal leaf.
 */
final class NativeOptimalityCheck {
    private static final String CULTIST="com.megacrit.cardcrawl.monsters.exordium.Cultist";
    private int hp, used, turn, won, lost, nodes, deepest;
    private String fixture;
    private final String hero;
    private AbstractPotion belt;
    private final int[] drinkAt=new int[3];
    private int passes, savedWins, earliestDrinkWin=Integer.MAX_VALUE;

    private NativeOptimalityCheck() { this("Ironclad"); }
    private NativeOptimalityCheck(String hero) { this.hero=hero; }

    private void check(boolean valid, String reason) {
        if(!valid) throw new AssertionError(fixture+" "+reason);
    }

    private List<Action> choices() {
        AbstractPlayer p=AbstractDungeon.player;
        List<AbstractMonster> all=AbstractDungeon.getMonsters().monsters;
        List<Action> out=new ArrayList<>();
        for(int i=0;i<p.hand.size();i++) {
            AbstractCard c=p.hand.group.get(i);
            // All fixtures are single-target, AOE or self. Let the actual card
            // and the game test energy, target and any current restrictions.
            boolean targeted=c.target==AbstractCard.CardTarget.ENEMY;
            for(int t=targeted?0:-1;t<(targeted?all.size():0);t++) {
                AbstractMonster target=t<0?null:all.get(t);
                if(target!=null && target.isDeadOrEscaped()) continue;
                if(c.hasEnoughEnergy() && c.canUse(p,target)) {
                    String name=target==null?"":target.name;
                    out.add(Action.card(i,t,Driver.energyFor(c,p),c.name,c.name,name,c.cardID,
                            Legal.uuidOf(c)).withCardPrint(CardPrint.of(c)));
                }
            }
        }
        for(int slot=0;slot<p.potions.size();slot++) {
            AbstractPotion potion=p.potions.get(slot);
            if(potion==null || potion instanceof PotionSlot) continue;
            if(belt!=null) {
                check(slot==0 && potion.getClass()==belt.getClass() && !potion.targetRequired
                        && PotionPolicy.modeFor(slot,potion.ID)==PotionPolicy.Mode.SMART,"wrong optional bottle");
                // Enumerate again after every individual card, even for block.
                if(potion.canUse()) out.add(Action.potion(slot,-1,potion.name+"::",potion.ID));
                continue;
            }
            check(potion instanceof FirePotion && PotionPolicy.modeFor(slot,potion.ID)==PotionPolicy.Mode.SMART,
                    "reference requires optional fire potions");
            if(!potion.canUse()) continue;
            for(int t=0;t<all.size();t++) if(!all.get(t).isDeadOrEscaped())
                out.add(Action.potion(slot,t,potion.name+"::"+all.get(t).name,potion.ID));
        }
        out.add(Action.endTurn());
        return out;
    }

    private void visit(World parent, Action edge, int potions, int depth) {
        World w=edge==null?parent:parent.fork();
        check(++nodes<10000 && depth<20,"an unexplored branch remains");
        deepest=Math.max(deepest,depth);
        List<Action> next;
        w.install();
        try {
            if(edge!=null) {
                if(belt!=null && GameActionManager.turn==1 && potions==0) {
                    if(edge.isEndTurn()) passes++;
                    if(edge.isPotion()) {
                        int strikes=5-AbstractDungeon.player.hand.size();
                        check(strikes>=0 && strikes<drinkAt.length,"unexpected first-turn hand");
                        drinkAt[strikes]++;
                    }
                }
                Legal.applyOrRefuse(edge);
                w.trimPresentation();
                if(edge.isPotion()) potions++;
            }
            if(Driver.playerDead()) { lost++; return; }
            if(Driver.combatOver()) {
                for(AbstractMonster m:AbstractDungeon.getMonsters().monsters)
                    check(m.currentHealth<=0 && m.isDeadOrEscaped(),"non-victory terminal");
                int value=AbstractDungeon.player.currentHealth, round=GameActionManager.turn;
                check(value>0,"zero-HP victory");
                if(belt!=null) {
                    if(potions==0) savedWins++;
                    else earliestDrinkWin=Math.min(earliestDrinkWin,round);
                }
                if(won++==0 || value>hp || value==hp && (potions<used || potions==used && round<turn)) {
                    hp=value; used=potions; turn=round;
                }
                return;
            }
            check(!AbstractDungeon.isScreenUp && Driver.settled(),"unsettled branch or selection");
            next=choices();
            w.readBack();
        } finally { w.uninstall(); }
        for(Action action:next) visit(w,action,potions,depth+1);
    }

    private void fight(String name, int health, int left, int right, boolean fire, String... hand) {
        fixture=name;
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=4950200L+name.length()*31+left;
        spec.relics=new String[0];
        spec.playerClass="com.megacrit.cardcrawl.characters."+hero;
        spec.monsters=right>0?new String[]{CULTIST,CULTIST}:new String[]{CULTIST};
        spec.deck=new String[5];
        for(int i=0;i<5;i++) spec.deck[i]=i<hand.length?hand[i]:"Wound";
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.currentHealth=health;
        List<AbstractMonster> enemies=AbstractDungeon.getMonsters().monsters;
        enemies.get(0).currentHealth=left;
        if(right>0) enemies.get(1).currentHealth=right;
        if(fire) {
            p.potions.set(0,new FirePotion());
            p.potions.get(0).setAsObtained(0);
            // Keep the historical raw-HP oracle independent of the new default prices.
            String saved=Limits.potionExpectation(0);
            try {
                PotionPolicy.setExpectedHp(0,p.potions.get(0).ID,0);
                compare(p,0,0);
            } finally {
                Limits.setPotionExpectation(0,saved);
            }
            return;
        }
        compare(p,0,0);
    }

    private void compare(AbstractPlayer p,int drinkTurn,int winTurn) {
        check(PotionPolicy.mustUse().isEmpty(),"forced potion leaked into optional test");
        String live=Digest.ofCurrent(), rng=RngStamp.of();
        boolean original=Cloner.disableCloneOpt;
        try {
            Cloner.disableCloneOpt=true;
            World reference=World.captureLive();
            Driver.begin();
            try { visit(reference,null,0,0); }
            finally { Driver.end(); }
            check(won>0 && lost>0,"incomplete terminal coverage");
            check(live.equals(Digest.ofCurrent()) && rng.equals(RngStamp.of()),"reference leak");
            if(belt!=null) check(AbstractDungeon.player==p && p.potions.get(0)==belt && belt.canUse(),
                    "enumeration changed the live bottle");
            Cloner.disableCloneOpt=false;
            QuickSession job=new QuickSession(World.captureLive(),20000,false,true,5200,true);
            for(int i=0;i<200 && !job.finished() && !job.paused();i++) job.advance(40L);
            Solver.Result actual=job.result();
            ExecutionCheck.numericResult(job,"verified");
            check(job.finished() && actual!=null && actual.win && actual.planVerified && actual.lineFinished,
                    "no verified victory, algorithm="+job.searchPath());
            check(actual.endHp()==hp && actual.potionsUsed==used && actual.predictedTurns==turn,
                    "native optimum="+hp+"/"+used+"/"+turn+" result="+actual.endHp()+"/"+
                            actual.potionsUsed+"/"+actual.predictedTurns+" algorithm="+job.searchPath());
            List<Action> plan=new ArrayList<>();
            for(Solver.Step step:actual.plan) plan.add(step.action);
            Cloner.disableCloneOpt=true;
            List<Solver.Step> proof=Solver.replay(World.captureLive(),plan);
            check(Solver.lastReplayFailedAt()<0 && !proof.isEmpty() && proof.size()==plan.size(),"partial replay");
            Solver.Step last=proof.get(proof.size()-1);
            int count=0;
            for(Solver.Step step:proof) if(step.action.isPotion()) count++;
            check(last.endsInVictory() && last.hp==hp && last.turnAfter==turn && count==used,"replay differs");
            check(!World.anyInstalled() && !Driver.isInstalled() && live.equals(Digest.ofCurrent())
                    && rng.equals(RngStamp.of()),"solver or replay leak");
            if(belt==null) record(fixture,job.searchPath());
            else {
                check(AbstractDungeon.player==p && p.potions.get(0)==belt && belt.canUse(),"live bottle changed");
                checkBelt(job,proof,drinkTurn,winTurn);
            }
        } finally { Cloner.disableCloneOpt=original; }
    }

    private void checkBelt(QuickSession job,List<Solver.Step> proof,int drinkTurn,int winTurn) {
        boolean injured=AbstractDungeon.player.currentHealth==7;
        // The two-Strike fixtures allow five first-turn prefixes, including
        // both physical orders. The single-Strike ones allow exactly two.
        check(drinkAt[0]==1 && drinkAt[1]==(injured?1:2) && drinkAt[2]==(injured?0:2)
                && passes==(injured?2:5),"missing potion timing or pass");
        check(earliestDrinkWin<Integer.MAX_VALUE && (savedWins>0)==(drinkTurn==0),"wrong winning alternatives");
        if(belt instanceof StrengthPotion && drinkTurn==0)
            check(earliestDrinkWin==1,"missing faster potion win");
        check(hp==1 && used==(drinkTurn==0?0:1) && turn==winTurn,"unexpected native optimum");
        check("tactical".equals(job.searchPath()) && job.planningSummary().startsWith("gate=belt-duel ")
                && job.tacticalCounters().contains(injured?"tactics=belt ":"tactics=settled "),
                "missing completed belt route: "+job.planningSummary()+" "+job.tacticalCounters());
        boolean tookHit=false;
        for(int i=0;i<proof.size();i++) {
            Solver.Step step=proof.get(i);
            Action action=step.action;
            if(injured) {
                if(action.isEndTurn() && step.turnBefore==2) {
                    check(!tookHit && step.turnAfter==3,"wrong damage turn");
                    tookHit=true;
                }
                check(step.hp==(tookHit?1:7),"wrong HP after action "+i);
            }
            if(!action.isPotion()) continue;
            check(step.turn==drinkTurn && action.potionSlot==0 && action.targetIndex==-1
                    && belt.ID.equals(action.cardId),"wrong drink turn, slot, target or ID");
            if(belt instanceof StrengthPotion) check(i==0,"strength must precede both attacks");
            else check(step.block==belt.getPotency(),"missing block");
        }
        if(injured) check(tookHit && earliestDrinkWin==winTurn,"missing injured victory");
        Log.info((injured?"BELT INJURED ":"BELT OPTIMUM ")+fixture+" nodes="+nodes+" wins="+won+" losses="+lost+" depth="+deepest+
                " best="+hp+"/"+used+"/"+turn+" algorithm="+job.searchPath()+
                " savedWins="+savedWins+" firstDrinkWin="+earliestDrinkWin+" drinkTurn="+drinkTurn+
                " timings="+drinkAt[0]+"/"+drinkAt[1]+"/"+drinkAt[2]+" passes="+passes);
    }

    private void beltFight(String name,boolean strength,int enemyHp,int drinkTurn,int winTurn) {
        beltFight(name,strength,enemyHp,drinkTurn,winTurn,false);
    }

    private void beltFight(String name,boolean strength,int enemyHp,int drinkTurn,int winTurn,boolean injured) {
        fixture=name;
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=73401L;
        spec.relics=new String[0];
        spec.monsters=new String[]{CULTIST};
        spec.deck=new String[]{"Strike_R","Strike_R","Wound","Wound","Wound"};
        if(injured) spec.deck[1]="Wound";
        AbstractPlayer p=ExecutionCheck.room(spec);
        AbstractMonster enemy=AbstractDungeon.getMonsters().monsters.get(0);
        check(GameActionManager.turn==1 && enemy.intent==AbstractMonster.Intent.BUFF
                && enemy.currentHealth>=enemyHp && p.potions.get(0) instanceof PotionSlot,"wrong opening");
        p.currentHealth=injured?7:1;
        enemy.currentHealth=enemyHp;
        belt=strength ? new StrengthPotion() : new BlockPotion();
        p.potions.set(0,belt);
        belt.setAsObtained(0);
        check(belt.canUse() && PotionPolicy.modeFor(0,belt.ID)==PotionPolicy.Mode.SMART,"bottle unavailable");
        compare(p,drinkTurn,winTurn);
    }

    static void runBelt() {
        // The Cultist buffs on turn one. Its second turn kills the player
        // unless blocked. At 16 HP a faster kill costs a bottle. At 32 HP
        // four buffed attacks are necessary. At 30 HP, save block for turn two.
        new NativeOptimalityCheck().beltFight("strength-save",true,16,0,2);
        new NativeOptimalityCheck().beltFight("strength-spend",true,32,1,2);
        new NativeOptimalityCheck().beltFight("block-save",false,24,0,2);
        new NativeOptimalityCheck().beltFight("block-delay",false,30,2,3);
        // A single Strike drawn each turn keeps the complete native tree
        // small. Both wins take 6 on turn two. At 24 enemy HP, Strength
        // needs all three attacks boosted. Block must cover turn three
        // since the Cultist's next attack is lethal even from full 7 HP.
        new NativeOptimalityCheck().beltFight("strength-injured",true,24,1,3,true);
        new NativeOptimalityCheck().beltFight("block-injured",false,24,3,4,true);
    }

    static NativeOptimalityCheck requireThirdStrikeOptimum() {
        NativeOptimalityCheck ref=new NativeOptimalityCheck();
        ref.fixture="discard-order";
        World root=World.captureLive();
        Driver.begin();
        try { ref.visit(root,null,0,0); }
        finally { Driver.end(); }
        Log.info("ORDER exhaustive nodes="+ref.nodes+" wins="+ref.won+" losses="+ref.lost+
                " best="+ref.hp+"/"+ref.used+"/"+ref.turn);
        ref.check(ref.won==1 && ref.lost>0 && ref.hp==1 && ref.used==0 && ref.turn==2,
                "expected one native two-turn win");
        return ref;
    }

    void record(String name,String algorithm) {
        Log.info("NATIVE EXACT "+name+" nodes="+nodes+" wins="+won+" losses="+lost+" depth="+deepest+
                " best="+hp+"/"+used+"/"+turn+" algorithm="+algorithm);
    }

    static void run() {
        new NativeOptimalityCheck().fight("order",1,17,0,false,"Bash","Strike_R");
        new NativeOptimalityCheck().fight("vulnerable",1,35,0,false,"Strike_R","Bash");
        new NativeOptimalityCheck().fight("duplicate",1,24,0,false,"Strike_R","Strike_R");
        new NativeOptimalityCheck().fight("guard",4,18,0,false,"Defend_R","Strike_R");
        new NativeOptimalityCheck().fight("conserve",1,12,0,true,"Strike_R");
        new NativeOptimalityCheck().fight("spend",1,26,0,true,"Strike_R");
        new NativeOptimalityCheck().fight("damage",4,18,0,true,"Strike_R","Defend_R");
        new NativeOptimalityCheck().fight("focus",1,8,14,false,"Cleave","Strike_R");
        new NativeOptimalityCheck().fight("split",1,16,22,false,"Strike_R","Cleave");
        new NativeOptimalityCheck().fight("draw",1,21,0,false,"Strike_R","Pommel Strike");
        new NativeOptimalityCheck("TheSilent").fight("poison",1,11,0,false,"Deadly Poison","Strike_G");
        new NativeOptimalityCheck("TheSilent").fight("double",1,10,0,false,"Deadly Poison","Catalyst");
        new NativeOptimalityCheck("Watcher").fight("stance",1,38,0,false,"Strike_P","Eruption");
        new NativeOptimalityCheck("Defect").fight("evoke",1,22,0,false,"Zap","Dualcast","Strike_B");
        Log.info("EXECUTION PASS native-optima");
    }
}
