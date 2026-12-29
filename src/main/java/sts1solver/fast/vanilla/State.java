package sts1solver.fast.vanilla;

import java.util.Arrays;
import java.util.Objects;
import sts1solver.fast.CombatRng;

/**
 * All data needed between decisions. Objects in this class never refer to
 * the game's heap. Piles hold physical serials. The faces array includes
 * copies that have left play but can still be referenced by other effects.
 * Shared faces are immutable until edit() is called on that branch.
 */
public final class State {
    private static final Unit[] NO_ENEMIES={};
    private static final Orb[] NO_ORBS={};
    private static final String[] NONE={};
    private static final int[] EMPTY={};
    public int turn=1,ascension,energy=3,recharge=3,handSize=5,gold,orbSlots,orbCount,stanceTurns,mantra;
    public int played,attacks,skills,powers,discarded,playedCombat,consumed,potionPrice;
    public int required,used;
    public GrowthPolicy growth=GrowthPolicy.DEFAULT;
    public int growthHp,brewed,brewedPlus;
    int[] gainCounts;

    // Only Writhing Mass adds a permanent curse. The receipt excludes Omamori
    // and the opening count excludes Parasites already in the player's deck.
    int addedCurses(State root) {
        return vars.get("master.Parasite")-root.vars.get("master.Parasite");
    }

    void award(GrowthPolicy.Source source,boolean plus) {
        growthHp+=growth.hp(source,plus);
        if(gainCounts!=null) gainCounts[2*source.ordinal()+(plus && source.card()?1:0)]++;
    }

    public String stance="Neutral";
    public boolean playerTurn=true,ended,escaped,fastConfirm;
    public int discoveryRerolls;
    public final Unit player=new Unit();
    public Unit[] enemies=NO_ENEMIES;
    public final Pile hand=new Pile(),draw=new Pile(),discard=new Pile(),exhaust=new Pile(),limbo=new Pile();
    public final Pile playedCards=new Pile(),playedThisTurn=new Pile(),drawn=new Pile();
    public final Numbers vars=new Numbers(),relics=new Numbers();
    public String[] potions=NONE;
    public int[] potency=EMPTY,policy=EMPTY,price=EMPTY;
    public ItemPool itemPool;
    public Opening opening;
    public Orb[] orbs=NO_ORBS;
    /** In installed source-pool order. Never altered in a branch. */
    public String[] classPool=NONE,colorlessPool=NONE,cursePool=NONE,allPool=NONE,commonPool=NONE;
    public String[] cardNames=NONE;
    public String name(int serial) {
        Face f=card(serial);
        if(!f.id.equals(f.name) || f.kind<=0 || f.kind>=cardNames.length || cardNames[f.kind]==null) return f.name;
        return cardNames[f.kind]+(f.upgraded?"+":"");
    }
    public CombatRng cardRandom=rng(),shuffle=rng(),ai=rng(),misc=rng(),monsterHp=rng(),monster=rng(),
            potionRng=rng(),cardRng=rng(),relicRng=rng();
    private static CombatRng rng() { return new CombatRng(1,2,0); }

    private Face[] cards=new Face[16];
    private boolean[] writable=new boolean[16];
    private int count,writableTo;

    public boolean relic(String id) { return relics.has(id); }
    public int counter(String id) { return relics.get(id); }
    public void counter(String id,int counter) { relics.put(id,counter); }
    public Unit enemy(int slot) { return slot<0 || slot>=enemies.length?null:enemies[slot]; }
    public int live() {
        int n=0;
        for(Unit m:enemies) if(m.alive()) n++;
        return n;
    }
    public int slot(Unit target) {
        for(int i=0;i<enemies.length;i++) if(enemies[i]==target) return i;
        return -1;
    }
    public boolean won() { return ended && !escaped && player.hp>0 && (used&required)==required; }
    public boolean lost() { return player.hp<=0 || escaped; }
    public int count() { return count; }
    public Face card(int serial) {
        if(serial==0) return null;
        if(serial<0 || serial>count) throw new IndexOutOfBoundsException("Card "+serial);
        return cards[serial];
    }
    public Face edit(int serial) {
        Face f=card(serial);
        if(f==null) throw new IllegalArgumentException("No card selected");
        if(!writable[serial]) {
            cards[serial]=f=f.copy();
            writable[serial]=true;
            writableTo=Math.max(writableTo,serial);
        }
        return f;
    }
    public void upgrade(int serial) { CardIndex.upgrade(edit(serial)); }
    private void capacity(int n) {
        if(n>=cards.length) {
            int cap=Math.max(cards.length*2,n+1);
            cards=Arrays.copyOf(cards,cap);
            writable=Arrays.copyOf(writable,cap);
        }
    }
    public int register(Face f) {
        if(f==null || f.kind==0) throw new IllegalArgumentException("Unknown card "+f);
        capacity(++count);
        cards[count]=f;
        writable[count]=true;
        writableTo=count;
        f.serial=count;
        if(f.uuid==0) f.uuid=count;
        return count;
    }
    public int create(String id,boolean upgraded) {
        Face f=CardIndex.create(id,upgraded);
        if(f==null) throw new IllegalArgumentException("Unknown card "+id);
        return register(f);
    }
    public int copyCard(int serial,boolean sameUuid) {
        Face src=card(serial);
        // In combat Eviscerate.makeCopy updates the SOURCE first. The
        // stat-equivalent copy then reads that recalculated turn cost.
        // In particular, Stasis may return it after a manual discard.
        if(src.kind==CardIndex.EVISCERATE && src.turnCost>=0) {
            int cost=Math.max(0,src.cost-discarded);
            if(src.turnCost!=cost) {
                src=edit(serial);
                src.turnCost=cost;
            }
        }
        // makeStatEquivalentCopy starts with a new card, replays upgrades
        // and copies the changed combat stats. Retain, purge and temporary
        // exhaust flags are deliberately NOT transferred.
        Face f=CardIndex.create(src.id,src.upgraded);
        if(f==null) throw new IllegalArgumentException("No copy for "+src.id);
        f.name=src.name; f.target=src.target;
        f.upgraded=src.upgraded; f.upgrades=src.upgrades;
        f.damage=src.damage; f.block=src.block; f.magic=src.magic;
        f.cost=src.cost; f.turnCost=src.turnCost; f.misc=src.misc; f.free=src.free;
        if(sameUuid) f.uuid=src.uuid;
        return register(f);
    }
    public void belt(int slots) {
        potions=new String[slots]; potency=new int[slots];
        policy=new int[slots]; price=new int[slots];
    }
    public State copy() { State result=new State(); result.copyFrom(this); return result; }
    private void shareCards() {
        if(writableTo==0) return;
        Arrays.fill(writable,1,writableTo+1,false);
        writableTo=0;
    }
    public void copyFrom(State o) {
        if(this==o) return;
        turn=o.turn; ascension=o.ascension; energy=o.energy; recharge=o.recharge;
        handSize=o.handSize; gold=o.gold; orbSlots=o.orbSlots; orbCount=o.orbCount;
        stanceTurns=o.stanceTurns; mantra=o.mantra; stance=o.stance;
        played=o.played; attacks=o.attacks; skills=o.skills; powers=o.powers;
        discarded=o.discarded; playedCombat=o.playedCombat;
        consumed=o.consumed; potionPrice=o.potionPrice; required=o.required; used=o.used;
        growth=o.growth; growthHp=o.growthHp; brewed=o.brewed; brewedPlus=o.brewedPlus;
        gainCounts=null;
        playerTurn=o.playerTurn; ended=o.ended; escaped=o.escaped; fastConfirm=o.fastConfirm;
        discoveryRerolls=o.discoveryRerolls;
        player.copyFrom(o.player);
        if(enemies.length!=o.enemies.length) enemies=new Unit[o.enemies.length];
        for(int i=0;i<enemies.length;i++) {
            if(enemies[i]==null) enemies[i]=new Unit();
            enemies[i].copyFrom(o.enemies[i]);
        }
        if(orbs.length!=o.orbs.length) orbs=new Orb[o.orbs.length];
        for(int i=0;i<orbCount;i++) {
            if(orbs[i]==null) orbs[i]=new Orb();
            orbs[i].id=o.orbs[i].id; orbs[i].value=o.orbs[i].value;
        }
        Arrays.fill(orbs,orbCount,orbs.length,null);
        hand.copyFrom(o.hand); draw.copyFrom(o.draw); discard.copyFrom(o.discard);
        exhaust.copyFrom(o.exhaust); limbo.copyFrom(o.limbo); drawn.copyFrom(o.drawn);
        playedCards.copyFrom(o.playedCards); playedThisTurn.copyFrom(o.playedThisTurn);
        vars.copyFrom(o.vars); relics.copyFrom(o.relics);
        if(potions.length!=o.potions.length) belt(o.potions.length);
        int n=o.potions.length;
        System.arraycopy(o.potions,0,potions,0,n);
        System.arraycopy(o.potency,0,potency,0,n);
        System.arraycopy(o.policy,0,policy,0,n);
        System.arraycopy(o.price,0,price,0,n);
        opening=o.opening;
        itemPool=o.itemPool; classPool=o.classPool; allPool=o.allPool;
        commonPool=o.commonPool; cardNames=o.cardNames;
        colorlessPool=o.colorlessPool; cursePool=o.cursePool;
        cardRandom.copyFrom(o.cardRandom); shuffle.copyFrom(o.shuffle); ai.copyFrom(o.ai);
        misc.copyFrom(o.misc); monsterHp.copyFrom(o.monsterHp); monster.copyFrom(o.monster);
        potionRng.copyFrom(o.potionRng); cardRng.copyFrom(o.cardRng); relicRng.copyFrom(o.relicRng);
        capacity(o.count);
        if(count>o.count) Arrays.fill(cards,o.count+1,count+1,null);
        count=o.count;
        System.arraycopy(o.cards,1,cards,1,count);
        o.shareCards();
        shareCards();
    }
    /** Fast bucket lookup only. No merging of colliding states without same(). */
    public int hash() { return hash(false,player.hp); }
    // Keep exploration hints out of the physical opening fingerprint.
    int tacticalHash() { return hash(true,player.hp); }
    // The histories already participate in equality. Index them too so
    // different play orders do not keep evicting each other in DFS.
    int searchHash(boolean monotone) {
        int h=playedCards.hash(drawn.hash(hash(false,monotone?0:player.hp)));
        return h^(h>>>16);
    }
    private int hash(boolean tactical,int hp) {
        int h=player.hash(turn*1009+energy+played*97+used*31+stance.hashCode(),hp);
        for(Unit enemy:enemies) h=enemy.hash(h);
        h=limbo.hash(exhaust.hash(discard.hash(draw.hash(hand.hash(h)))));
        h=vars.hash(relics.hash(h));
        for(int i=0;i<orbCount;i++) h=(h*31+orbs[i].id.hashCode())*31+orbs[i].value;
        for(int i=1;i<=count;i++) {
            Face f=cards[i];
            // The exploration passes also use this hash to vary move order.
            // A stale Body Slam display must not perturb them. In hand the
            // card always attacks for current block. same() and the native
            // replay still compare its exact cached value.
            int damage=tactical && f.kind==CardIndex.BODY_SLAM && f.damage!=player.block && hand.contains(i)
                    ?player.block:f.damage;
            h=f.hash(h,damage);
        }
        h=h*31+cardRandom.counter()*31+shuffle.counter()*17+ai.counter();
        return h^(h>>>16);
    }
    public boolean same(State o) {
        return o!=null && player.hp==o.player.hp && sameExceptHp(o);
    }
    // Only DFS may reuse a higher-HP state. Native comparisons stay exact.
    boolean covers(State o,boolean monotone) {
        if(growth!=o.growth || (monotone?player.hp<o.player.hp:player.hp!=o.player.hp)
                || !sameExceptHp(o)) return false;
        // Picker ordering can use the display name of an individual copy.
        for(int i=1;i<=count;i++) if(cards[i]!=o.cards[i] && !Objects.equals(cards[i].name,o.cards[i].name)) return false;
        return true;
    }
    private boolean sameExceptHp(State o) {
        if(this==o) return true;
        if(turn!=o.turn || energy!=o.energy || played!=o.played || count!=o.count ||
                growthHp!=o.growthHp || brewed!=o.brewed || brewedPlus!=o.brewedPlus ||
                consumed!=o.consumed || required!=o.required || used!=o.used || potionPrice!=o.potionPrice ||
                attacks!=o.attacks || skills!=o.skills || powers!=o.powers || discarded!=o.discarded ||
                playedCombat!=o.playedCombat || ascension!=o.ascension ||
                recharge!=o.recharge || handSize!=o.handSize || gold!=o.gold || orbCount!=o.orbCount ||
                orbSlots!=o.orbSlots || stanceTurns!=o.stanceTurns || mantra!=o.mantra ||
                playerTurn!=o.playerTurn || ended!=o.ended || escaped!=o.escaped || fastConfirm!=o.fastConfirm ||
                discoveryRerolls!=o.discoveryRerolls ||
                !stance.equals(o.stance) || !player.sameExceptHp(o.player) || enemies.length!=o.enemies.length ||
                !hand.same(o.hand) || !draw.same(o.draw) || !discard.same(o.discard) ||
                !exhaust.same(o.exhaust) || !limbo.same(o.limbo) || !drawn.same(o.drawn) ||
                !playedCards.same(o.playedCards) || !playedThisTurn.same(o.playedThisTurn) ||
                !vars.same(o.vars) || !relics.same(o.relics) || !Arrays.equals(potions,o.potions) ||
                !Arrays.equals(potency,o.potency) || !Arrays.equals(price,o.price) ||
                !Arrays.equals(policy,o.policy) || itemPool!=o.itemPool || opening!=o.opening ||
                !Arrays.equals(commonPool,o.commonPool) || !Arrays.equals(cardNames,o.cardNames) ||
                !Arrays.equals(classPool,o.classPool) || !Arrays.equals(colorlessPool,o.colorlessPool) ||
                !Arrays.equals(cursePool,o.cursePool) || !Arrays.equals(allPool,o.allPool) ||
                !cardRandom.same(o.cardRandom) || !shuffle.same(o.shuffle) || !ai.same(o.ai) ||
                !misc.same(o.misc) || !monsterHp.same(o.monsterHp) || !monster.same(o.monster) ||
                !potionRng.same(o.potionRng) || !cardRng.same(o.cardRng) || !relicRng.same(o.relicRng)) return false;
        for(int i=0;i<enemies.length;i++) if(!enemies[i].same(o.enemies[i])) return false;
        for(int i=0;i<orbCount;i++) if(orbs[i].value!=o.orbs[i].value || !orbs[i].id.equals(o.orbs[i].id)) return false;
        for(int i=1;i<=count;i++) if(!cards[i].same(o.cards[i])) return false;
        return true;
    }
    @Override public String toString() {
        return "T"+turn+" E"+energy+" "+stance+" "+player+" vs "+Arrays.toString(enemies)+
                " hand="+hand+" draw="+draw+" discard="+discard+" exhaust="+exhaust;
    }
}
