package sts1solver.search;

import java.util.*;
import java.lang.reflect.Field;
import sts1solver.util.Log;
import static sts1solver.fast.TurnPlanner.*;

/**
 * Exact seven-turn check for six fixed second-turn Lagavulin encounters.
 * Inputs come from the native observation. This enumerator deliberately
 * does not use production deck movement, estimates or search limits.
 * The caller also replays the result on an independent game snapshot.
 */
final class AttritionOracle {
    // Hand order is left-to-right. Top of draw is on the right.
    // S = Strike, D = Defend, W = Iron Wave, A = Anger,
    // B = Bash, I = Inflame, C = Ascender's Bane.
    private static String pile(Input in, int[] stack) {
        StringBuilder names=new StringBuilder();
        for(int token:stack) {
            Card c=in.cards[token];
            char id;
            switch(c.kind) {
                case STRIKE: id='S'; break;
                case DEFEND: id='D'; break;
                case WAVE: id='W'; break;
                case BASH: id='B'; break;
                case ANGER: id='A'; break;
                case INFLAME: id='I'; break;
                case ETHEREAL: id='C'; break;
                default: throw new AssertionError("Unexpected card "+c.kind);
            }
            if(c.cost!=(id=='B'?2:id=='A'?0:id=='C'?-2:1)
                    || c.hit!=(id=='W'?5:id=='S'||id=='A'?6:id=='B'?8:0)
                    || c.block!=(id=='W'||id=='D'?5:0)
                    || c.magic!=(id=='B'||id=='I'?2:0))
                throw new AssertionError("Unexpected card numbers "+id);
            names.append(id);
        }
        return names.toString();
    }

    private static class Play {
        final int damage, block, str, vulnerable;
        final String discard;
        Play(int hit, int shield, int str, int expose, String tail) {
            damage=hit; block=shield; this.str=str; vulnerable=expose; discard=tail;
        }
    }
    // A physical card may be taken at every position, even if another
    // copy has the same name. The remainder enters discard right-to-left.
    private static void enumerate(Map<String,Play> dest, String hand, int str, int dex,
                                  int energy, int expose, int hit, int block, String played) {
        String discard=played+new StringBuilder(hand.replace("C","")).reverse();
        String key=discard+"/"+str+"/"+expose+"/"+hit+"/"+block;
        dest.putIfAbsent(key,new Play(hit,block,str,expose,discard));
        for(int i=0;i<hand.length();i++) {
            char c=hand.charAt(i);
            int cost=(c=='B'?2:c=='A'?0:1);
            if(c=='C' || cost>energy) continue;
            int base=c=='W'?5:c=='A'||c=='S'?6:c=='B'?8:0;
            int damage=base==0?0:Math.max(0,base+str)*(expose>0?3:2)/2;
            int defend=c=='W'||c=='D'?Math.max(0,5+dex):0;
            String add=c=='A'?"AA":c=='I'?"":String.valueOf(c);
            enumerate(dest,hand.substring(0,i)+hand.substring(i+1),str+(c=='I'?2:0),dex,
                    energy-cost,expose+(c=='B'?2:0),hit+damage,block+defend,played+add);
        }
    }
    private final Map<String,List<Play>> choices=new HashMap<>();
    private List<Play> actions(String h,int str,int vul,int dex) {
        String id=h+"/"+str+"/"+vul+"/"+dex;
        List<Play> plans=choices.get(id);
        if(plans!=null) return plans;
        Map<String,Play> ends=new LinkedHashMap<>();
        enumerate(ends,h,str,dex,3,vul,0,0,"");
        plans=new ArrayList<>(ends.values());
        choices.put(id,plans);
        return plans;
    }
    private final List<Map<Integer,int[]>> permutations=new ArrayList<>();
    private String shuffle(String used,int index) {
        if(index>=spec.seeds.length) throw new AssertionError("Missing shuffle");
        while(index>=permutations.size()) permutations.add(new HashMap<>());
        int[] order=permutations.get(index).computeIfAbsent(used.length(),n->{
            List<Integer> ids=new ArrayList<>();
            for(int i=0;i<n;i++) ids.add(i);
            Collections.shuffle(ids,new Random(spec.seeds[index]));
            return ids.stream().mapToInt(i->i).toArray();
        });
        char[] deck=new char[order.length];
        for(int i=0;i<deck.length;i++) deck[i]=used.charAt(order[i]);
        return new String(deck);
    }
    private static String sorted(String hand) {
        char[] c=hand.toCharArray();
        Arrays.sort(c);
        return new String(c);
    }
    private final Map<String,Integer> lastHands=new HashMap<>();
    // No more energy or card effects after the final attack. On a turn
    // with an already fixed last draw the discard order no longer matters.
    private int lastHit(String hand, int str, int vul) {
        String sorted=sorted(hand);
        String key=sorted+"/"+str+"/"+vul;
        Integer hit=lastHands.get(key);
        if(hit!=null) return hit;
        int best=0;
        for(Play p:actions(sorted,str,vul,-6)) best=Math.max(best,p.damage);
        lastHands.put(key,best);
        return best;
    }
    private final Map<String,Integer> finish=new HashMap<>();
    // Turn 7 (round 5) has a stat reduction instead of incoming damage.
    // Include both killing now and every line into the final turn.
    private int fixedFinish(String hand,String draw,int str,int vul) {
        String left=sorted(hand), right=sorted(draw.substring(draw.length()-5));
        String key=left+right+"/"+str+"/"+vul;
        Integer saved=finish.get(key);
        if(saved!=null) return saved;
        int max=0;
        for(Play p:actions(left,str,vul,-4)) {
            int last=lastHit(right,p.str-2,Math.max(0,p.vulnerable-1));
            max=Math.max(max,p.damage+last);
        }
        finish.put(key,max);
        return max;
    }
    private final Input spec;
    private int bestHp,bestRound=Integer.MAX_VALUE,closest=Integer.MAX_VALUE;
    private final long[] transitions=new long[7];
    private final long[] reached=new long[7];
    private void win(int hp,int round) {
        if(hp>bestHp || hp==bestHp && round<bestRound) { bestHp=hp; bestRound=round; }
    }
    private void visit(int r,int hp,int foe,int str,int exposed,String hand,String deck,String used,int shuffles) {
        reached[r]++;
        // No heals in this deck. A prefix below the best victory's HP
        // can never improve the score. A tie must still win strictly sooner.
        if(hp<bestHp || hp==bestHp && r>=bestRound) return;
        if(r==6) {
            int need=foe-lastHit(hand,str,exposed);
            if(need<=0) win(hp,r);
            closest=Math.min(closest,need);
            return;
        }
        int dex=-2-2*(r/3);
        int attack=r%3==2?0:20;
        List<Play> plans=actions(hand,str,exposed,dex);
        if(r==5 && hp==bestHp && bestRound==6) {
            // Round 6 would be too late to improve a tied victory.
            for(Play p:plans) if(p.damage>=foe) { win(hp,r); break; }
            return;
        }
        if(r==5 && deck.length()>=5) {
            int need=foe-fixedFinish(hand,deck,str,exposed);
            if(need<=0) {
                for(Play p:plans) if(p.damage>=foe) { win(hp,r); return; }
                win(hp,r+1);
            }
            closest=Math.min(closest,need);
            return;
        }
        for(Play p:plans) {
            transitions[r]++;
            int left=foe-p.damage;
            if(left<=0) { win(hp,r); continue; }
            int life=hp-Math.max(0,attack-p.block);
            if(life<=0) { closest=Math.min(closest,left); continue; }
            if(life<bestHp || life==bestHp && r+1>=bestRound) continue;
            String draw=deck, discard=used+p.discard;
            int next=shuffles;
            if(draw.length()<5) {
                draw=shuffle(discard,next++)+draw;
                discard="";
            }
            int cut=draw.length()-5;
            String held=new StringBuilder(draw.substring(cut)).reverse().toString();
            visit(r+1,life,left,p.str-(r%3==2?2:0),Math.max(0,p.vulnerable-1),
                    held,draw.substring(0,cut),discard,next);
        }
    }
    private AttritionOracle(Input s) { spec=s; }

    // A numerical proof applies only to these observed input conditions.
    private static void requireFixture(Input in) {
        if(in==null || !in.attrition || in.branching || in.enemies!=1 || in.hp!=73 ||
                in.energy!=3 || in.recharge!=3 || in.handSize!=5 || in.dexterity!=-2 ||
                in.block!=0 || in.fire!=0 || in.weak!=0 || in.orbs!=0 || in.artifact!=0 ||
                in.poison!=0 || in.curl!=0 || in.stance!=NEUTRAL)
            throw new AssertionError("Unexpected attrition input");
        for(int r=0;r<7;r++) {
            Frame f=in.frames[r];
            if(f==null || f.sleeping || f.attacks[0]!=(r%3==2?0:20) || f.armor[0]!=0 ||
                    f.status[0]!=0 || f.vulnerable!=0 || f.weak!=0 || f.frail!=0 ||
                    f.enrage!=0 || f.strength!=in.strength-2*(r/3) || f.dexterity!=-2-2*(r/3))
                throw new AssertionError("Unexpected forecast in round "+r);
        }
    }

    static void check(QuickSession q,Solver.Result r,long seed,int turn) throws Exception {
        Field job=QuickSession.class.getDeclaredField("tactics");
        Field snapshot=NativeTactics.class.getDeclaredField("in");
        job.setAccessible(true);
        snapshot.setAccessible(true);
        Input in=(Input)snapshot.get(job.get(q));
        requireFixture(in);
        AttritionOracle oracle=new AttritionOracle(in);
        // The fifth hit lands on round 6. Even unlimited access to the
        // strongest block cards gives at most 9+9+3+3+0 block against 100.
        // This deck contains no healing or damage prevention effects.
        oracle.visit(0,in.hp,in.enemyHp,in.strength,in.vulnerable,pile(in,in.hand),
                pile(in,in.draw),pile(in,in.discard),0);
        long edges=0, states=0;
        for(long n:oracle.transitions) edges+=n;
        for(long n:oracle.reached) states+=n;
        int optimal=oracle.bestHp, finish=optimal==0?-1:turn+oracle.bestRound;
        Solver.Step last=r.plan.get(r.plan.size()-1);
        if(last.monsterHp==null || last.monsterHp.length!=1)
            throw new AssertionError("Missing last enemy HP "+seed);
        int actualLeft=Math.max(0,last.monsterHp[0]);
        int minimumLeft=optimal>0?0:oracle.closest;
        Log.info("ATTRITION seed="+seed+" hp="+optimal+" turn="+finish+" calls="+states+
                " branches="+edges+" residual="+minimumLeft+" replayResidual="+actualLeft);
        if(actualLeft<minimumLeft || optimal==0 && minimumLeft!=1 || r.win && actualLeft!=0)
            throw new AssertionError("Incorrect damage bound "+seed);
        if((optimal>0)!=r.win || r.potionsUsed!=0 || r.endHp()!=optimal ||
                r.win && r.predictedTurns!=finish)
            throw new AssertionError("Score differs from enumeration, seed="+seed+
                    " expected="+optimal+"/"+finish+" got="+r.endHp()+"/"+r.predictedTurns);
    }
}
