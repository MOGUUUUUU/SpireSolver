package sts1solver.search;

import com.evacipated.cardcrawl.modthespire.Loader;
import com.evacipated.cardcrawl.modthespire.ModInfo;
import com.megacrit.cardcrawl.actions.utility.WaitAction;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.relics.BurningBlood;
import sts1solver.drive.Driver;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import sts1solver.util.Log;

/** Replay the numeric recovery proposal exactly once in disposable rooms. */
public final class RecoveryCheck {
    private static final String MONSTER="com.megacrit.cardcrawl.monsters.exordium.";
    private static final String[] PAIR={MONSTER+"LouseNormal",MONSTER+"LouseDefensive"};
    private static final String[] SWARM={MONSTER+"AcidSlime_S",MONSTER+"SpikeSlime_S",
            MONSTER+"AcidSlime_S",MONSTER+"SpikeSlime_S",MONSTER+"AcidSlime_S"};

    private static AbstractPlayer room(String[] mobs,int[] health,int block,int wound,
                                       String relic,int upgrades,String... deck) {
        Synthetic.Spec spec=new Synthetic.Spec();
        spec.seed=73405L;
        spec.relics=relic==null?new String[0]:new String[]{relic};
        spec.deck=deck;
        if(mobs!=null) spec.monsters=mobs;
        if(upgrades>0) spec.upgradeIndices=new int[]{0};
        AbstractPlayer p=ExecutionCheck.room(spec);
        p.currentHealth-=wound;
        for(int i=0;i<health.length;i++) {
            AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(i);
            m.currentHealth=health[i];
            m.currentBlock=block;
        }
        p.hand.applyPowers();
        return p;
    }

    private static RecoverySnapshot capture(World root) {
        root.install();
        try { return RecoverySnapshot.capture(); }
        finally { root.uninstall(); }
    }

    private static String signature() { return Digest.ofCurrent()+"|"+RngStamp.of(); }

    private static void verify(String label,int gain,int length) {
        String live=signature();
        int start=AbstractDungeon.player.currentHealth;
        World root=World.captureLive();
        RecoverySnapshot snapshot=capture(root);
        long ticks=Driver.updates;
        if(snapshot==null || !snapshot.solve() || snapshot.finalHp()!=start+gain ||
                snapshot.startHp()!=start || snapshot.kernelSteps()==0 || snapshot.expanded()==0 ||
                snapshot.generated()!=snapshot.kernelSteps() || Driver.updates!=ticks || World.anyInstalled())
            throw new AssertionError(label+" import or search "+(snapshot==null?"null":snapshot.finalHp()));
        Solver.Result result=snapshot.verify(root,System.currentTimeMillis());
        if(result==null || !result.planVerified || !result.lineFinished || !result.win ||
                result.netHpValue!=-gain || result.plan.size()!=length || !result.terminal ||
                snapshot.verify(root,System.currentTimeMillis())!=null ||
                World.anyInstalled() || !live.equals(signature()))
            throw new AssertionError(label+" verification "+Solver.lastReplayFailedAt()+" steps="+(result==null?-1:result.plan.size()));
    }

    private static void reject(String name) {
        if(capture(World.captureLive())!=null) throw new AssertionError(name+" accepted");
    }

    private static void guards() throws Exception {
        room(null,new int[]{6},0,0,null,0,"Feed","Strike_R","Strike_R","Strike_R","Strike_R");
        ModInfo[] saved=Loader.MODINFOS;
        try {
            Loader.MODINFOS=null;
            reject("missing mods");
            java.lang.reflect.Constructor<ModInfo> init=ModInfo.class.getDeclaredConstructor();
            init.setAccessible(true);
            Loader.MODINFOS=new ModInfo[]{init.newInstance()};
            Loader.MODINFOS[0].ID="unknown";
            reject("unknown mod");
        } finally { Loader.MODINFOS=saved; }
        AbstractDungeon.actionManager.actions.add(new WaitAction(0.1F));
        reject("queued");
        room(null,new int[]{6},0,0,null,0,"Feed","Survivor","Strike_R","Strike_R","Strike_R");
        reject("picker");
        room(null,new int[]{6},0,0,null,0,"Feed","Strike_R","Strike_R","Strike_R","Strike_R");
        AbstractDungeon.player.relics.add(new BurningBlood(){});
        reject("relic subclass");
        room(null,new int[]{25},0,15,null,0,"Reaper","Strike_R","Strike_R","Defend_R","Defend_R");
        World root=World.captureLive();
        RecoverySnapshot hard=capture(root);
        if(hard==null || hard.solve() || hard.verify(root,System.currentTimeMillis())!=null)
            throw new AssertionError("Nonlethal recovery");
    }

    private static void integrated(String path,int gain) {
        String live=signature();
        World root=World.captureLive();
        QuickSession job=new QuickSession(root,5000L,false);
        while(!job.advance(10L) && !job.paused()) { /* consume the same grant */ }
        Solver.Result winner=job.verifiedWinner();
        if(!job.numericOnly() || !job.finished() || job.nodes()!=0 || job.workNodes()<=0 ||
                !job.searchPath().equals(path) || !job.numericStatus().equals("verified") ||
                winner==null || winner.netHpValue!=-gain || winner.potionsUsed!=0 ||
                !job.tacticalCounters().contains(" attempts=1 rejected=0 ") ||
                World.anyInstalled() || !live.equals(signature()))
            throw new AssertionError(path+" integrated "+job.planningSummary()+job.tacticalCounters());
    }

    public static void run() throws Exception {
        room(null,new int[]{6},0,0,null,0,"Feed","Strike_R","Strike_R","Strike_R","Strike_R");
        verify("feed",3,1);
        room(null,new int[]{16},2,12,"Burning Blood",1,"Feed","Strike_R","Strike_R","Strike_R","Strike_R");
        verify("feed-plus",4,2);
        room(null,new int[]{6},0,15,null,0,"Bandage Up","Strike_R","Strike_R","Defend_R","Defend_R");
        verify("bandage",4,2);
        room(null,new int[]{6},0,1,null,1,"Bandage Up","Strike_R","Strike_R","Defend_R","Defend_R");
        verify("bandage-plus",1,2);
        room(null,new int[]{10},0,15,null,0,"Reaper","Strike_R","Strike_R","Strike_R","Strike_R");
        verify("reaper",4,2);
        room(null,new int[]{10},0,15,null,0,"Flex","Reaper","Strike_R","Strike_R","Defend_R");
        verify("flex-reaper",6,3);
        room(null,new int[]{2},0,15,null,1,"Reaper","Strike_R","Strike_R","Strike_R","Strike_R");
        verify("reaper-overkill",2,1);
        room(PAIR,new int[]{1,3},0,15,null,0,"Reaper","Strike_R","Strike_R","Strike_R","Strike_R");
        verify("reaper-pair",4,1);
        room(PAIR,new int[]{1,1},0,0,"NeowsBlessing",0,"Strike_R","Strike_R","Defend_R","Bash","Defend_R");
        verify("neow-pair",0,2);
        room(SWARM,new int[]{1,1,1,1,1},0,0,"NeowsBlessing",0,"Cleave","Strike_R","Strike_R","Bash","Defend_R");
        verify("neow-swarm",0,1);
        room(null,new int[]{22},0,12,null,0,"Bash","Feed","Defend_R","Defend_R","Defend_R");
        verify("bash-feed",3,2);
        room(null,new int[]{16},0,12,null,0,"Iron Wave","Feed","Defend_R","Defend_R","Anger");
        verify("anger-feed",3,2);
        room(null,new int[]{15},0,12,null,0,"Iron Wave","Feed","Defend_R","Defend_R","Defend_R");
        verify("wave-feed",3,2);
        room(null,new int[]{6},0,12,null,0,"Bandage Up","Feed","Defend_R","Defend_R","Defend_R");
        verify("bandage-feed",7,2);
        room(null,new int[]{9},1,12,null,0,"Reaper","Strike_R","Defend_R","Defend_R","Defend_R");
        verify("strike-remove-armor",4,2);
        guards();
        room(null,new int[]{6},0,15,null,0,"Bandage Up","Strike_R","Strike_R","Defend_R","Defend_R");
        integrated("recovery",4);
        room(null,new int[]{6},0,0,null,0,"Feed","Strike_R","Strike_R","Strike_R","Strike_R");
        integrated("recovery",3);
        room(null,new int[]{10},0,15,null,0,"Flex","Reaper","Strike_R","Strike_R","Defend_R");
        integrated("recovery",6);
        room(SWARM,new int[]{1,1,1,1,1},0,0,"NeowsBlessing",0,"Cleave","Strike_R","Strike_R","Bash","Defend_R");
        integrated("neow",0);
        Log.info("DUEL recovery=15 guards=6 integrated=4");
    }
}
