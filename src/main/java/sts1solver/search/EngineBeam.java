package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.powers.AbstractPower;
import java.util.*;
import sts1solver.mirror.Digest;
import sts1solver.fast.vanilla.GrowthPolicy;
import sts1solver.reflect.Reflect;
import sts1solver.search.Solver.Choice;
import sts1solver.search.Solver.Node;

/** Frontier management exclusively for real engine simulations. No action is
 * inferred here. Only settled game outcomes are used to order future work. */
final class EngineBeam {
    private final int width;
    // Only a small, bounded set of early alternatives keeps its entire
    // World. Deeper alternatives can be rebuilt one action per micro-step.
    private static final int SCOUT=12, MAX_WORLDS=64, MAX_BAND=160, MAX_PATHS=1536;
    private final TreeMap<Integer,Deque<Node>> reserve=new TreeMap<>();
    private final TreeMap<Integer,Deque<Node>> overflow=new TreeMap<>();
    private int primary;
    private final Set<String> parked=new HashSet<>();
    private int worlds;
    private int waves;
    int waves() { return waves; }
    private int heal=-1;
    private int ceiling=Integer.MAX_VALUE;

    private final GrowthPolicy growth=CombatObjective.growth();
    int startCurses, startStashes;

    static int lostStashes() {
        int count=0;
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) {
            if(!(m.isEscaping || m.escaped) || !("Looter".equals(m.id) || "Mugger".equals(m.id))) continue;
            Object gold=Reflect.get(m.getClass(),"stolenGold",m);
            if(gold instanceof Integer && (Integer)gold>0 && !AbstractDungeon.player.hasRelic("Ectoplasm")) count++;
        }
        return count;
    }

    static int masterCurses() {
        int count=0;
        for(AbstractCard card:AbstractDungeon.player.masterDeck.group)
            if(card.type==AbstractCard.CardType.CURSE) count++;
        return count;
    }

    boolean captureBound() {
        startCurses=masterCurses();
        startStashes=lostStashes();
        // The closure check rejects modded/unknown effects. No card or
        // enemy is predicted here, and an unverified line can never prune.
        ContinuationBound rules=ContinuationBound.installed();
        heal=rules.healAllowance;
        return rules.noEndTurnSelection;
    }

    void verified(Node n,int forced) {
        if(n.engineRank.growth==0 && n.engineRank.curses==0 && heal>=0 && n.potionsUsed==forced && n.deathSaves==0)
            ceiling=n.hpLoss-n.postHeal+heal;
    }

    boolean dominated(int loss) {
        return loss>=ceiling;
    }

    EngineBeam(int width) { this.width=width; }

    static final class Rank {
        int attack, balance, protect, group, curses, stashes, growth;
    }

    // Read inside the child's installed world. A non-attack intent can still
    // carry the damage of a previous attack, e.g. after interrupting a boss.
    static void inspect(Choice c) {
        AbstractPlayer p=AbstractDungeon.player;
        int incoming=0, pressure=0, setup=0, group=c.turn;
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) {
            if(m.isDeadOrEscaped()) continue;
            if(m.intent!=null && m.intent.name().startsWith("ATTACK"))
                incoming+=Math.max(0,m.getIntentDmg())*Digest.intentHits(m);
            for(AbstractPower power:m.powers) {
                // A pending split creates two children at the parent's
                // remaining HP. Do not penalize the fork as new damage.
                if("Split".equals(power.ID)) pressure+=Math.min(m.maxHealth/2,m.currentHealth)+8;
                if("Strength".equals(power.ID)) pressure+=Math.min(20,power.amount)*2;
                if("Vulnerable".equals(power.ID)) setup+=Math.min(2,power.amount)*3;
                if("Poison".equals(power.ID)) setup+=Math.min(30,power.amount)*2;
            }
            group=31*group+m.currentHealth;
        }
        for(AbstractPower power:p.powers) {
            if("Strength".equals(power.ID)) setup+=Math.min(10,power.amount)*6;
            else if(power.type==AbstractPower.PowerType.BUFF) setup+=3;
        }
        String stance=p.stance==null?"":p.stance.ID;
        boolean wrath="Wrath".equals(stance);
        if("Calm".equals(stance)) setup+=8;
        if(wrath) setup+=6;
        int attacks=0, energy=0;
        for(AbstractCard card:p.hand.group) {
            if(card.type==AbstractCard.CardType.ATTACK) attacks++;
            if(card.selfRetain || card.retain) setup+=5;
            if(!card.freeToPlayOnce) energy+=card.costForTurn==-1?c.energy:Math.max(0,card.costForTurn);
        }
        int fuel=Math.min(energy,c.energy);
        int burst=Math.min(attacks,c.energy)*(wrath?11:5);
        int open=Math.max(0,incoming-c.block);
        int progress=-100*c.mhp-1100*c.alive+100*setup-100*pressure;
        Rank r=c.engineRank=new Rank();
        r.curses=masterCurses();
        r.stashes=lostStashes();
        r.attack=progress+100*burst+105*fuel-20*open;
        r.balance=progress+65*burst+190*fuel-95*open;
        r.protect=progress+40*burst+220*fuel-165*open;
        r.group=31*(31*(31*(31*group+stance.hashCode())+c.hp)+c.energy)+c.block;
    }

    int rank(Choice c,int cost) {
        Rank r=c.engineRank;
        r.curses=Math.max(0,r.curses-startCurses);
        r.stashes=Math.max(0,r.stashes-startStashes);
        r.growth=r.curses*growth.hp(GrowthPolicy.Source.MASS,false)
                +r.stashes*growth.hp(GrowthPolicy.Source.THIEVES,false);
        cost-=r.growth;
        r.attack-=55*cost;
        r.balance-=160*cost;
        r.protect-=330*cost;
        return r.balance;
    }

    // Round-robin offensive, general and low-damage lines. Similar boards
    // only share a first-pass quota, never a transposition or replay key.
    private static final Comparator<Node> ATTACK=Comparator.comparingInt((Node n)->n.engineRank.attack).reversed();
    private static final Comparator<Node> PROTECT=Comparator.comparingInt((Node n)->n.engineRank.protect).reversed();

    List<Node> select(List<Node> sorted,int depth,int cap) {
        int limit=Math.min(cap, waves==0 ? SCOUT : width);
        if(sorted.size()<=limit) return sorted;
        List<Node> offense=new ArrayList<>(sorted), defense=new ArrayList<>(sorted);
        offense.sort(ATTACK);
        defense.sort(PROTECT);
        List<List<Node>> lists=Arrays.asList(sorted,offense,defense);
        Set<Node> picked=new LinkedHashSet<>();
        Set<Integer> groups=new HashSet<>();
        int take=Math.min(sorted.size(),limit+Math.min(width,MAX_PATHS-parked.size()));
        for(int pass=0;pass<2 && picked.size()<take;pass++) {
            int[] pos=new int[3];
            while(picked.size()<take) {
                int count=picked.size();
                for(int i=0;i<3 && picked.size()<take;i++) {
                    List<Node> list=lists.get(i);
                    while(pos[i]<list.size()) {
                        Node n=list.get(pos[i]++);
                        if(picked.contains(n) || pass==0 && !groups.add(n.engineRank.group)) continue;
                        picked.add(n);
                        break;
                    }
                }
                if(count==picked.size()) break;
            }
        }
        List<Node> out=new ArrayList<>(limit);
        long heap=Solver.effectiveHeapLimitMb();
        boolean cache=heap<=0 || Solver.heapUsedMb()<heap;
        int band=0;
        for(Node n:picked) {
            if(out.size()<limit) out.add(n);
            else if(parked.add(n.positionKey)) {
                boolean early=band++<SCOUT && primary<MAX_BAND;
                if(early) primary++;
                if(early && cache && worlds<MAX_WORLDS) worlds++;
                else n.world=null;
                (early?reserve:overflow).computeIfAbsent(depth,k->new ArrayDeque<>()).addLast(n);
            }
        }
        return out;
    }

    // Search another band of the earliest cut. Do not restart the job,
    // reset its clock, re-expand an exact position, or forget a proven win.
    List<Node> refill(Set<String> seen,int cap) {
        while(!parked.isEmpty()) {
            boolean early=!reserve.isEmpty();
            TreeMap<Integer,Deque<Node>> queue=early?reserve:overflow;
            Deque<Node> band=queue.firstEntry().getValue();
            List<Node> retry=new ArrayList<>();
            while(!band.isEmpty() && retry.size()<cap) {
                Node n=band.removeFirst();
                if(early) primary--;
                if(n.world!=null) worlds--;
                parked.remove(n.positionKey);
                if(!dominated(n.hpLoss) && !seen.contains(n.positionKey)) retry.add(n);
            }
            if(band.isEmpty()) queue.pollFirstEntry();
            if(!retry.isEmpty()) {
                waves++;
                return retry;
            }
        }
        return Collections.emptyList();
    }
}
