package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import java.util.HashSet;
import java.util.Set;
import sts1solver.fast.vanilla.Combat;
import sts1solver.fast.vanilla.ItemRules;
import sts1solver.fast.vanilla.Move;
import sts1solver.fast.vanilla.State;
import sts1solver.mirror.Digest;
import sts1solver.mirror.RngStamp;
import sts1solver.mirror.World;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.ItemIndex.Potion.*;
import static sts1solver.fast.vanilla.ItemIndex.Relic.*;
import static sts1solver.search.ItemCheck.*;

/** Five-slot fights use the actual character potion pools, including
 * rejected candidates and rolls on a full belt. Every move is predicted
 * from the initial state and from a second, independently imported root. */
final class ItemSupplyCheck {
    private static int roots,steps,ends,brews,drinks,refilled,revivals,rolls,choices;
    private static final Set<String> varieties=new HashSet<>();
    private final int seed;
    private final String hero;
    private final boolean bark;
    private State s;
    private int index,used;

    private ItemSupplyCheck(int seed,String hero,boolean bark) {
        this.seed=seed;
        this.hero=hero;
        this.bark=bark;
    }

    static void run() {
        int seeds=Integer.getInteger("vanilla.itemSeeds",16);
        for(String hero:new String[]{"Ironclad","TheSilent","Defect","Watcher"})
            for(boolean bark:new boolean[]{false,true}) for(int i=0;i<seeds;i++) {
                int seed=88312+i;
                test("Brew."+hero+"."+seed+"."+bark,()->new ItemSupplyCheck(seed,hero,bark).fight());
            }
        if(roots>0) Log.info("ITEM BREW roots="+roots+" steps="+steps+" ends="+ends+
                " alchemize="+brews+" drinks="+drinks+" reusedSlots="+refilled+
                " earlyRevives="+revivals+" distinctDrinks="+varieties.size()+
                " potionRng="+rolls+" choices="+choices);
    }

    private void move(Move move) {
        int pos=++index;
        int before=s.potionRng.counter();
        try {
            State restarted=capture();
            new Combat(restarted).step(move);
            if(move.kind==Move.DRINK) {
                if((used&(1<<move.slot))!=0) refilled++;
                used|=1<<move.slot;
                drinks++;
                varieties.add(s.potions[move.slot]);
            }
            if(move.kind==Move.END) ends++;
            if(move.kind==Move.PLAY && "Venomology".equals(s.card(s.hand.a[move.slot]).id)) brews++;
            Combat done=step(s,move);
            String diff=VanillaCheck.mismatch(restarted);
            require(diff==null,"restart "+diff);
            rolls+=s.potionRng.counter()-before;
            choices+=done.choices.windows().size();
            steps++;
        } catch(AssertionError | RuntimeException failure) {
            throw new AssertionError("step "+pos+" "+move+" "+failure,failure);
        }
    }

    private Move next(int turn,int action) {
        Combat c=new Combat(s);
        boolean space=false;
        for(String potion:s.potions) if(potion==null) space=true;
        if(space) for(int i=0;i<s.hand.n;i++)
            if("Venomology".equals(s.card(s.hand.a[i]).id) && c.canPlay(i,-1)) return Move.play(i,-1);
        for(int i=0;i<s.potions.length;i++) {
            int slot=(seed+i+turn+action)%s.potions.length;
            String potion=s.potions[slot];
            if(potion==null || FAIRY_POTION.id.equals(potion) || SMOKE_BOMB.id.equals(potion)) continue;
            int at=ItemRules.targeted(potion)?0:-1;
            if(c.canDrink(slot,at)) return Move.drink(slot,at);
        }
        for(int i=0;i<s.hand.n;i++)
            if(s.card(s.hand.a[i]).type==sts1solver.fast.vanilla.Face.CURSE && c.canPlay(i,-1))
                return Move.play(i,-1);
        return Move.END_TURN;
    }

    private void fight() {
        AbstractPlayer p=room(seed,1,0,"exordium.Cultist",hero);
        p.currentHealth=1; p.isBloodied=true;
        enemy(0).currentHealth=enemy(0).maxHealth=480;
        give(p,POTION_BELT).onEquip();
        if(bark) give(p,SACRED_BARK);
        give(p,BLUE_CANDLE); give(p,LIZARD_TAIL); give(p,TOY_ORNITHOPTER);
        if((seed&1)==1) give(p,MAGIC_FLOWER);
        bottle(p,0,FAIRY_POTION); bottle(p,1,ENTROPIC_BREW); bottle(p,4,ANCIENT_POTION);
        cards(p.hand,"Bloodletting","Venomology","Pain","Decay","Wound");
        cards(p.drawPile,"Doubt","Venomology","Shame","Venomology","Decay",
                "Wound","Venomology","Doubt","Pain","Venomology","Wound",
                "Bloodletting","Venomology","Doubt","Venomology");
        cards(p.discardPile,"Defend_R","Regret","Venomology");
        String digest=Digest.ofCurrent(),rng=RngStamp.of();
        World fork=World.captureLive().fork();
        fork.install();
        try {
            s=capture();
            require(s.potions.length==5,"wrong belt width");
            move(Move.play(0,-1));
            require(s.player.hp>1 && s.potions[0]==null && s.counter(LIZARD_TAIL.id)==-1,
                    "automatic Fairy should precede Tail");
            revivals++;
            move(Move.play(0,-1));
            move(Move.drink(1,-1));
            for(int turn=0;turn<4 && !s.ended;turn++) {
                for(int i=0;i<5 && !s.ended;i++) {
                    Move action=next(turn,i);
                    if(action.kind==Move.END) break;
                    move(action);
                }
                if(!s.ended) move(Move.END_TURN);
            }
            require(s.turn>=3 || s.ended,"did not advance");
            roots++;
        } finally { fork.uninstall(); }
        require(!World.anyInstalled() && AbstractDungeon.player==p && digest.equals(Digest.ofCurrent()) &&
                rng.equals(RngStamp.of()),"brewing mutated parent");
    }
}
