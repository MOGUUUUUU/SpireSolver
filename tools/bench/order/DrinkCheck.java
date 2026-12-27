package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.Frost;
import com.megacrit.cardcrawl.orbs.Lightning;
import com.megacrit.cardcrawl.potions.*;
import java.io.PrintWriter;
import sts1solver.drive.Driver;
import sts1solver.fast.HandOrderKernel;
import sts1solver.fast.NumericBelt;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

import static sts1solver.fast.TurnPlanner.*;

/** A single real bottle, then an attack, a block and an enemy turn.
 * Cover lasting effects, one-turn expiry, Artifact, Curl Up, shuffled
 * draws and orb passives. Recheck the live room after every fork. */
final class DrinkCheck {
    private static final String MONSTER="com.megacrit.cardcrawl.monsters.exordium.";
    private static AbstractPotion bottle(int n) {
        switch(n) {
            case 0: return new FirePotion();
            case 1: return new FearPotion();
            case 2: return new WeakenPotion();
            case 3: return new PoisonPotion();
            case 4: return new BlockPotion();
            case 5: return new StrengthPotion();
            case 6: return new DexterityPotion();
            case 7: return new EnergyPotion();
            case 8: return new ExplosivePotion();
            case 9: return new FocusPotion();
            case 10: return new SwiftPotion();
            case 11: return new SteroidPotion();
            case 12: return new SpeedPotion();
            default: throw new IllegalArgumentException();
        }
    }
    private static int find(State s,Input in,int kind) {
        for(int i=0;i<s.handCount();i++) {
            int id=s.hand(i);
            if(in.cards[id].kind==kind) return code(i,id,kind==STRIKE?0:-1,-1,0);
        }
        throw new AssertionError("Missing kind "+kind);
    }
    private static void check(int which,int variant) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.playerClass="com.megacrit.cardcrawl.characters.Defect";
        spec.seed=73405L+variant;
        spec.maxHealth=150;
        spec.relics=new String[0];
        spec.deck=new String[]{"Strike_B","Defend_B","Strike_B","Defend_B","Wound"};
        if(variant==0) spec.monsters=new String[]{MONSTER+"JawWorm"};
        if(variant==1) spec.monsters=new String[]{MONSTER+"Cultist",MONSTER+"Cultist"};
        if(variant==2) spec.monsters=new String[]{MONSTER+"Sentry",MONSTER+"Sentry"};
        if(variant==3) spec.monsters=new String[]{MONSTER+"LouseNormal"};
        AbstractPlayer p=ExecutionCheck.room(spec);
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) m.maxHealth=m.currentHealth=75;
        AbstractPotion pot=bottle(which);
        int slot=variant%p.potions.size();
        p.potions.set(slot,pot);
        pot.setAsObtained(slot);
        PotionPolicy.setMode(slot,pot.ID,PotionPolicy.Mode.FORCE);
        p.orbs.set(0,new Lightning());
        p.orbs.set(1,new Frost());
        String[] cards={"Strike_B","Defend_B","Wound","Strike_B","Defend_B","Strike_B"};
        for(String c:cards) p.discardPile.addToTop(CardLibrary.getCopy(c));
        if(variant==1) p.drawPile.addToTop(CardLibrary.getCopy("Defend_B"));
        if(variant==3 && pot instanceof SwiftPotion)
            while(p.hand.size()<9) p.hand.addToTop(CardLibrary.getCopy("Wound"));
        p.hand.applyPowers();
        String digest=Digest.ofCurrent(),rng=RngStamp.of();
        World mirror=World.captureLive();
        Driver.begin();
        try {
            mirror.install();
            try {
                NativeTactics tactics=new NativeTactics();
                if(!tactics.inspectInstalled()) throw new AssertionError("gate="+tactics.stage());
                Input in=tactics.input();
                BeltSnapshot belt=new BeltSnapshot();
                AbstractPotion nativePotion=AbstractDungeon.player.potions.get(slot);
                if(!belt.add(slot,nativePotion)) throw new AssertionError("rejected bottle");
                HandOrderKernel k=new HandOrderKernel(in,false,false,belt.belt);
                State s=k.root();
                ReplayPiles piles=new ReplayPiles(in);
                int target=pot.targetRequired?in.enemies-1:-1;
                for(int step=0;step<=4;step++) {
                    String issue=tactics.mismatch(s,null);
                    if(issue==null) issue=piles.check();
                    if(issue==null) issue=belt.mismatch(AbstractDungeon.player.potions,s);
                    if(issue!=null) throw new AssertionError("step="+step+" mismatch="+issue+" "+Digest.ofCurrent());
                    if(step==4) break;
                    int m=step==0?code(POTION,slot+1,target,-1,0):step==3?END:find(s,in,step==1?STRIKE:DEFEND);
                    State next=new State();
                    if(!k.step(s,next,m,0) || !piles.expect(s,m,next))
                        throw new AssertionError("step="+step+" numeric transition");
                    // A single Fire Potion can also use the older fast duel
                    // encoding, which reserves token zero for that slot.
                    int nativeMove=step==0 && in.fire>0?code(POTION,0,target,-1,0):m;
                    Action a=tactics.bind(nativeMove,null,s,false);
                    if(a==null || step==0 && (a.potionSlot!=slot || a.targetIndex!=target))
                        throw new AssertionError("step="+step+" binding");
                    Legal.applyOrRefuse(a);
                    Solver.answerForReplay(a);
                    mirror.trimPresentation();
                    s=next;
                }
            } finally { mirror.uninstall(); }
        } finally {
            Driver.end();
            if(World.anyInstalled() || Driver.isInstalled() || p!=AbstractDungeon.player ||
                    !digest.equals(Digest.ofCurrent()) || !rng.equals(RngStamp.of()) || p.potions.get(slot)!=pot)
                throw new AssertionError("live drift");
        }
    }
    static void run() throws Exception {
        int passed=0,failed=0;
        try(PrintWriter out=new PrintWriter("drinks.tsv","UTF-8")) {
            out.println("kind\tvariant\tresult");
            for(int i=0;i<13;i++) for(int j=0;j<4;j++) {
                String name=NumericBelt.Kind.values()[i].name();
                try {
                    check(i,j);
                    out.println(name+"\t"+j+"\tOK");
                    passed++;
                } catch(AssertionError|RuntimeException e) {
                    out.println(name+"\t"+j+"\t"+e);
                    failed++;
                }
                out.flush();
            }
        }
        Log.info("ORDER DRINKS rooms="+passed+" transitions="+(4*passed)+" failed="+failed);
        if(failed>0) throw new AssertionError("Drink failures "+failed+" see drinks.tsv");
    }
}
