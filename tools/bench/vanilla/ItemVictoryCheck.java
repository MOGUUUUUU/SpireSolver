package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.powers.RepairPower;
import sts1solver.fast.vanilla.ItemIndex.Relic;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import static sts1solver.search.ItemCheck.*;

/** The numerical route ends at victory, before the room awards HP. Run
 * the game's actual victory hooks separately inside a disposable mirror. */
final class ItemVictoryCheck {
    private ItemVictoryCheck() {}

    private static void win(String label,int hp,int repair,int healed,int growth,Relic... items) {
        test("Victory."+label,()->{
            AbstractPlayer live=room(81284,1);
            live.currentHealth=hp;
            live.isBloodied=2*hp<=live.maxHealth;
            cards(live.hand,"Strike_R");
            enemy(0).currentHealth=6;
            for(Relic item:items) give(live,item);
            if(repair!=0) live.powers.add(new RepairPower(live,repair));
            String digest=Digest.ofCurrent(),rng=RngStamp.of();
            World isolated=World.captureLive().fork();
            isolated.install();
            try {
                AbstractPlayer p=AbstractDungeon.player;
                State s=capture();
                State opening=s.copy();
                step(s,Move.play(0,0));
                require(sts1solver.fast.vanilla.GrowthPolicy.credit(opening,s)==2*growth,"Cleric growth budget");
                require(s.ended && s.player.hp==hp && p.currentHealth==hp &&
                        p.maxHealth==80 && !AbstractDungeon.getCurrRoom().isBattleOver,
                        "post-combat HP counted before victory");
                String endDigest=Digest.ofCurrent(),endRng=RngStamp.of();
                int estimate=PostCombatHealing.bound();
                require(sts1solver.fast.vanilla.ItemRules.victoryHp(s)==hp+healed && s.player.hp==hp,
                        "numeric victory HP differs from the game or changed the combat state");
                require(PostCombatHealing.projected(hp,80,repair)==healed,"preview HP mismatch");
                String text=PostCombatHealing.describe();
                require(endDigest.equals(Digest.ofCurrent()) && endRng.equals(RngStamp.of()),
                        "reading the panel changed the board");
                require(healed==0 && text.isEmpty() || text.contains("此刻胜利预计回血 +"+healed+"（"),
                        "wrong display "+text);
                if(growth!=0) require(text.contains("上限 +1"),"missing max HP growth");
                // AbstractRoom.endBattle calls these in this order. Do not
                // enter the room's achievement, metrics or reward routines.
                if(p.hasRelic(MEAT_ON_THE_BONE.id)) p.getRelic(MEAT_ON_THE_BONE.id).onTrigger();
                p.onVictory();
                require(p.currentHealth==hp+healed && p.maxHealth==80+growth,
                        "reward hp="+p.currentHealth+"/"+p.maxHealth);
                require(estimate==p.currentHealth-hp,"estimate "+estimate+" vs "+(p.currentHealth-hp));
            } finally {
                isolated.uninstall();
            }
            require(AbstractDungeon.player==live && digest.equals(Digest.ofCurrent()) &&
                    rng.equals(RngStamp.of()),"victory leaked into parent");
        });
    }

    static void run() {
        win("boneBelow",39,0,12,0,MEAT_ON_THE_BONE);
        win("boneHalf",40,0,12,0,MEAT_ON_THE_BONE);
        win("boneAbove",41,0,0,0,MEAT_ON_THE_BONE);
        win("burning",40,0,6,0,BURNING_BLOOD);
        win("black",40,0,12,0,BLACK_BLOOD);
        win("boneFirst",40,0,18,0,MEAT_ON_THE_BONE,BURNING_BLOOD);
        win("boneLast",40,0,18,0,BURNING_BLOOD,MEAT_ON_THE_BONE);
        win("flower",20,0,9,0,MAGIC_FLOWER,BURNING_BLOOD);
        win("repair",20,7,11,0,MAGIC_FLOWER);
        win("combined",20,7,47,0,BLACK_BLOOD,MEAT_ON_THE_BONE,MAGIC_FLOWER);
        win("capped",78,7,2,0,BLACK_BLOOD,MAGIC_FLOWER);
        win("cleric",40,0,1,1,FACE_OF_CLERIC);
        win("clericFlower",40,0,2,1,FACE_OF_CLERIC,MAGIC_FLOWER);
        win("clericFull",80,7,1,1,BLACK_BLOOD,FACE_OF_CLERIC,MAGIC_FLOWER);
        win("bloomFirst",40,7,0,1,MARK_OF_THE_BLOOM,MAGIC_FLOWER,FACE_OF_CLERIC,BLACK_BLOOD,MEAT_ON_THE_BONE);
        win("bloomLast",40,7,0,1,MEAT_ON_THE_BONE,FACE_OF_CLERIC,BURNING_BLOOD,MAGIC_FLOWER,MARK_OF_THE_BLOOM);
    }
}
