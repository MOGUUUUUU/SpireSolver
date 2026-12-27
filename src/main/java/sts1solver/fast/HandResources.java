package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;

/**
 * A small, per-fight subset table. Ignore ordering only here. Full search keeps
 * the actual order even when two hands have the same optimistic envelope.
 */
final class HandResources {
    private static final int SLOTS=512;
    private final Options[] cache=new Options[SLOTS];
    private final Input in;
    private final PressureCache cachePressure;
    private static final class PressureCache {
        private static final int SIZE=2048;
        final long[] hand=new long[SIZE];
        final Frame[] frame=new Frame[SIZE];
        final int[] health=new int[SIZE],block=new int[SIZE],energy=new int[SIZE],
                weights=new int[SIZE],values=new int[SIZE],strength=new int[SIZE],dexterity=new int[SIZE];
        int slot(State s,int weight) {
            long code=s.hand+31L*s.hp+113L*s.energy+47L*weight+137L*s.block+11L*s.stance;
            return (int)((code*0x9e3779b97f4a7c15L)>>>53);
        }
        boolean matches(int i,State s,int weight) {
            return frame[i]==s.intent && hand[i]==s.hand && health[i]==s.hp &&
                    strength[i]==s.strength && dexterity[i]==s.dexterity &&
                    block[i]==s.block && energy[i]==s.energy+(s.stance<<16) && weights[i]==weight;
        }
        void remember(int i,State s,int weight,int v) {
            hand[i]=s.hand; frame[i]=s.intent; health[i]=s.hp; block[i]=s.block;
            strength[i]=s.strength; dexterity[i]=s.dexterity;
            energy[i]=s.energy+(s.stance<<16); weights[i]=weight; values[i]=v;
        }
    }
    // A draw, a card creation or a cost change can expose additional plays.
    // In that hand decline only the lower bound, never the actual search.
    private final boolean[] extra=new boolean[16];
    private final int[] types=new int[11];

    private final boolean priceHands;
    HandResources(Input input) { this(input,null); }
    HandResources(Input input,DrawHorizon horizon) {
        priceHands=horizon!=null && input.fire==0;
        in=input;
        cachePressure=input.enemies>1?new PressureCache():null;
        for(int id=1;id<in.cards.length;id++) {
            Card card=in.cards[id];
            if(card==null) continue;
            switch(card.kind) {
                case STRIKE: case DEFEND: case BASH: case WAVE: case CLEAVE:
                case VIGILANCE: case ERUPTION: case ANGER:
                case NEUTRALIZE: case SURVIVOR: case DUALCAST: case ZAP: case BALL: case SNAP:
                case INERT: case ETHEREAL: case SLIMED: case MIRACLE: case SHIV: break;
                case BLADES: case CLOAK:
                    extra[id]=in.shivToken<=0 || in.shivToken>=in.cards.length ||
                            in.cards[in.shivToken]==null || in.cards[in.shivToken].kind!=SHIV;
                    break;
                default: extra[id]=true;
            }
        }
    }

    private static final class Options {
        long signature;
        boolean hasArea;
        int n;
        int normal,exposed,shieldCap;
        boolean compiled;
        int hit(int i,boolean vulnerable) {
            int hit=damage[i]+all[i];
            if(vulnerable) return hit*3/2;
            if((effects[i]&BASHED)!=0) hit+=(hit-bash[i])/2;
            return hit;
        }
        // Do not add to the choice set if an option is already at least
        // as good on every resource. This table is never used as a move list.
        int energy,strength,dexterity;
        final int[] damage,all,shield,skills,effects,bash,eruption;
        Options(int capacity) {
            damage=new int[capacity]; all=new int[capacity]; shield=new int[capacity];
            skills=new int[capacity]; effects=new int[capacity]; bash=new int[capacity];
            eruption=new int[capacity];
        }
        void add(int attack,int area,int block,int skill,int mask,int bashHit,int eruptionHit) {
            for(int i=0;i<n;i++) {
                if(effects[i]==mask && damage[i]>=attack && all[i]>=area && shield[i]>=block &&
                        skills[i]<=skill && bash[i]<=bashHit && eruption[i]<=eruptionHit) return;
            }
            if(area!=0) hasArea=true;
            damage[n]=attack; all[n]=area; shield[n]=block; skills[n]=skill;
            effects[n]=mask; bash[n]=bashHit; eruption[n]=eruptionHit;
            n++;
        }
    }
    private static final int VIG=1, ERUPT=2, BASHED=4, WEAK=8;
    private static final int ZAPS=16, FROSTS=256, DUALS=4096;

    private Options options(State s,int strength) {
        if(s.n>7) return null;
        long signature=s.stance;
        for(long hand=s.hand;hand!=0;hand>>>=4) signature+=1L<<((hand&15)*4);
        int bucket=(int)(((signature+s.energy*37L)*0x9e3779b97f4a7c15L)>>>55);
        Options opt=cache[bucket];
        if(opt==null || opt.damage.length<(1<<s.n))
            opt=cache[bucket]=new Options(1<<s.n);
        else if(opt.signature==signature && opt.energy==s.energy &&
                opt.strength==strength && opt.dexterity==s.dexterity) return opt;
        opt.energy=s.energy; opt.strength=strength; opt.dexterity=s.dexterity;
        opt.signature=signature;
        opt.n=0; opt.hasArea=false; opt.compiled=false;
        int count=0;
        for(long hand=s.hand;hand!=0;hand>>>=4) {
            int id=(int)hand&15;
            if(in.cards[id].cost>=0) types[count++]=id;
        }
        enumerate(opt,count,0,s.energy,0,0,0,0,0,0,0,s.stance==CALM?1:0,0);
        return opt;
    }

    private void enumerate(Options opt,int count,int start,int energy,int attack,int area,
                           int block,int skill,int effects,int bash,int eruption,int calmCount,int exits) {
        // Assume every selected stance transition can be ordered advantageously.
        // Vigilance can cost less than 2, so grant the Calm refund up front.
        if(energy+2*Math.min(calmCount,exits)>=0) opt.add(attack,area,block,skill,effects,bash,eruption);
        int last=0;
        for(int i=start;i<count;i++) {
            int id=types[i];
            if(id==last) continue;
            last=id;
            Card c=in.cards[id];
            int next=effects;
            if(c.kind==BASH) next|=BASHED;
            if(c.kind==NEUTRALIZE) next|=WEAK;
            if(c.kind==BALL || c.kind==ZAP) next+=ZAPS;
            if(c.kind==SNAP) next+=FROSTS;
            if(c.kind==DUALCAST) next+=DUALS;
            if(c.kind==VIGILANCE) { next|=VIG; }
            if(c.kind==ERUPTION) { next|=ERUPT; }
            int left=energy-c.cost+(c.kind==MIRACLE?c.magic:0);
            int dmg=c.hit>0?Math.max(0,c.hit+opt.strength):0;
            // In the bound, grant all generated Shivs immediately. Real
            // hand limits and mandatory discards can only reduce the hit.
            if((c.kind==BLADES || c.kind==CLOAK) && !extra[id])
                dmg+=Math.max(0,c.magic)*Math.max(0,in.cards[in.shivToken].hit+opt.strength);
            int guard=c.block>0?Math.max(0,c.block+opt.dexterity):0;
            // A hit reduced to zero still applies Vulnerable or Wrath.
            // Only the flags distinguish it from an absent setup card.
            enumerate(opt,count,i+1,left,attack+(c.areaHit()?0:dmg),area+(c.areaHit()?dmg:0),
                    block+guard,skill+(c.skill?1:0),next,
                    c.kind==BASH && ((effects&BASHED)==0 || dmg<bash)?dmg:bash,
                    c.kind==ERUPTION && ((effects&ERUPT)==0 || dmg<eruption)?dmg:eruption,calmCount+(c.kind==VIGILANCE?1:0),exits+(c.kind==ERUPTION?1:0));
        }
    }

    // For a given type, allow every evoke to choose that type first. Both
    // types can spend the same Dualcast in this optimistic envelope. If there
    // are fewer orbs than casts, excess casts cannot be used. No real ordering
    // can exceed this bound (evoke >= passive even at negative Focus).
    private int orbValue(int count,int dual,int overflow,int evoke,int passive,int focus) {
        int activated=Math.min(count,dual+overflow);
        int twice=Math.min(dual,activated);
        return (activated+twice)*Math.max(0,evoke+focus)
                +Math.min(in.slots,count-activated)*Math.max(0,passive+focus);
    }

    // On nonlethal hands this includes every combination that survives
    // within the caller's loss ceiling. A better incumbent only lowers it.
    int peakDamage;
    int tiePeak;

    /** If even an overpowered hand cannot win, at least one enemy phase is
     * unavoidable. Allow extra stance energy and the best block even if a kill
     * would require spending all energy on attacks. Never infer a defeat. */
    int unavoidable(State s) { return unavoidable(s,in.hp); }
    int unavoidable(State s,int ceiling) {
        if(in.enemies!=1 || s.poison!=0 || s.n>7) return -1;
        int strength=s.strength;
        for(long cards=s.hand;cards!=0;cards>>>=4) {
            int face=(int)cards&15;
            if(!extra[face]) continue;
            // Give every attack the full bonus for free. A legal ordering
            // must spend energy first and so cannot do more damage.
            if(in.cards[face].kind==INFLAME) strength+=Math.max(0,in.cards[face].magic);
            else return -1;
        }
        int lightning=0,frost=0;
        for(int q=s.orbs;q!=0;q>>>=2) {
            if((q&3)==LIGHTNING) lightning++;
            else if((q&3)==FROST) frost++;
            else return -1;
        }
        Frame f=s.intent;
        Options opt=options(s,strength);
        if(opt==null) return -1;
        if(priceHands && f.enrage==0) return attrition(s,opt,ceiling);
        int min=Integer.MAX_VALUE;
        int leastHit=0,coveredHit=0;
        peakDamage=0;
        for(int i=0;i<opt.n;i++) {
            int effects=opt.effects[i];
            int hit=opt.damage[i]+opt.all[i];
            if(s.stance==WRATH) hit*=2;
            else if((effects&ERUPT)!=0) hit=2*hit-opt.eruption[i];
            if(s.vulnerable>0) hit=hit*3/2;
            else if((effects&BASHED)!=0) hit+=(hit-opt.bash[i])/2;
            int shield=opt.shield[i];
            if(in.slots>0) {
                int l=lightning+((effects/ZAPS)&15), fCount=frost+((effects/FROSTS)&15);
                int dual=effects/DUALS, overflow=Math.max(0,l+fCount-in.slots);
                hit+=orbValue(l,dual,overflow,8,3,s.focus);
                shield+=orbValue(fCount,dual,overflow,5,2,s.focus);
            }
            if(s.used==0) hit+=in.fire;
            if(hit>=s.hp+s.armor) return -1;
            int incoming=0;
            if(f.attacks[0]>0) {
                int raw=f.attacks[0]+s.anger+opt.skills[i]*f.enrage;
                // Without Vigilance no ordering can leave Wrath again.
                int wrath=(s.stance==WRATH || (effects&ERUPT)!=0) && (effects&VIG)==0?2:1;
                incoming=raw*(s.weak>0 || (effects&WEAK)!=0?3:4)*(f.vulnerable>0?3:2)*wrath/8;
            }
            int injury=incoming-shield-s.block;
            if(in.blockPotion>0) {
                injury=Math.max(0,injury);
                if(injury<min) leastHit=hit;
                else if(injury==min) leastHit=Math.max(leastHit,hit);
                if(injury<=in.blockPotion) coveredHit=Math.max(coveredHit,hit);
            }
            if(injury<in.hp-s.loss && ceiling-s.loss>=injury) peakDamage=Math.max(peakDamage,hit);
            min=Math.min(min,injury);
        }
        // At a positive minimum between the old saving and the potency
        // every injury up to the potency ties on net loss. At zero, an
        // unused bottle must stay unused to tie both score components.
        tiePeak=min>0 && min>=s.absorbed && min<=in.blockPotion?coveredHit:leastHit;
        return Math.max(0,min);
    }

    // The fixed attrition model has no stances, orbs or debuffs from
    // skills. Cache the maxima for a specific hand/energy/Strength/Dexterity.
    // A tight HP budget can still require a particular amount of block.
    private Options lastPriced;
    private int attackAmount;

    private int attrition(State s,Options opt,int ceiling) {
        lastPriced=opt;
        if(!opt.compiled) {
            opt.compiled=true;
            int normal=0,exposed=0,shield=0;
            for(int i=0;i<opt.n;i++) {
                exposed=Math.max(exposed,opt.hit(i,true));
                normal=Math.max(normal,opt.hit(i,false));
                shield=Math.max(shield,opt.shield[i]);
            }
            opt.normal=normal; opt.exposed=exposed; opt.shieldCap=shield;
        }
        int max=s.vulnerable>0?opt.exposed:opt.normal;
        if(max>=s.hp+s.armor) return -1;
        int inc=Math.max(0,s.intent.attacks[0]);
        if(inc>0) inc=(inc+s.anger)*(s.weak>0?3:4)*(s.intent.vulnerable>0?3:2)/8;
        inc-=s.block;
        attackAmount=inc;
        int need=inc-Math.min(ceiling,in.hp-1)+s.loss;
        if(need>0) {
            max=0;
            if(need<=opt.shieldCap) for(int i=0;i<opt.n;i++) {
                if(opt.shield[i]>=need) max=Math.max(max,opt.hit(i,s.vulnerable>0));
            }
        }
        peakDamage=max;
        return Math.max(0,inc-opt.shieldCap);
    }

    // Read only immediately after unavoidable() on this same nonlethal
    // hand, just like peakDamage. Each point of injury above the minimum
    // consumes one point of the remaining loss allowance.
    int pricedDamage(State s,int price) {
        if(!priceHands || s.intent.enrage!=0 || lastPriced==null) return peakDamage;
        Options opt=lastPriced;
        int cut=Math.min(opt.shieldCap,attackAmount);
        if(cut<=0) return peakDamage;
        int best=0;
        for(int i=0;i<opt.n;i++) {
            int extra=Math.max(0,cut-opt.shield[i]);
            best=Math.max(best,opt.hit(i,s.vulnerable>0)-price*extra);
        }
        return best;
    }
    private State augmented;

    /**
     * Can this turn neither win nor meet the remaining damage allowance?
     * Negative allowance means only an immediate kill would improve the
     * incumbent. Apply only to complete hand expansions, never to action
     * beams where even an incomplete prefix affects the next ranking.
     */
    boolean lacksResources(State s,int allowance) {
        if(s.n>7 || s.stance!=NEUTRAL || s.orbs!=0 || s.poison!=0 ||
                (in.fire>0 && s.used==0)) return false;
        Frame f=s.intent;
        if(allowance>=0) {
            int pass=0;
            for(int j=0;j<in.enemies;j++)
                if(at(s.hp,j)>0 && f.attacks[j]>0) pass+=f.attacks[j];
            if(pass<=s.block+allowance) return false;
        }
        State h=s;
        int extraDraw=0,strength=s.strength;
        // Grant every accessible draw before playing its source. Walk the
        // growing hand too. Unknown reshuffles invalidate the estimate.
        for(int i=0;i<h.n;i++) {
            Card c=in.cards[h.hand(i)];
            if(c.cost<0 || c.cost>s.energy) continue;
            switch(c.kind) {
                case SHRUG: case POMMEL:
                    if(h==s) {
                        if(augmented==null) augmented=new State();
                        h=augmented;
                        h.hand=s.hand; h.n=s.n; h.energy=s.energy;
                        h.stance=s.stance; h.dexterity=s.dexterity;
                    }
                    int draws=c.kind==SHRUG?1:c.magic;
                    if(draws<0 || h.n+draws>7 || extraDraw+draws>s.draw) return false;
                    for(int j=0;j<draws;j++) h.give(s.draw(s.draw-1-extraDraw++));
                    break;
                case INFLAME: strength+=Math.max(0,c.magic); break;
                case STRIKE: case DEFEND: case ANGER: case CLEAVE: case WAVE: case BASH:
                case INERT: case ETHEREAL: case SLIMED: case SHIV: break;
                default: return false;
            }
        }
        Options opt=options(h,strength);
        // With at most two attackers, the protection test has a direct
        // inverse. If the shield can absorb neither, pay both kill costs.
        // If it can absorb one, pay the cheaper cost that leaves a safe hit.
        // Area damage applies to each cost individually. A dead target costs 0.
        if(in.enemies==3 && s.weak==0 && allowance>=0 &&
                (f.attacks[0]|f.attacks[1]|f.attacks[2])>=0 &&
                (f.attacks[0]==0 || f.attacks[1]==0 || f.attacks[2]==0)) {
            int a=f.attacks[0]==0?2:0, b=f.attacks[1]==0 && a!=2?2:1;
            int ha=at(s.hp,a),hb=at(s.hp,b),da=f.attacks[a],db=f.attacks[b];
            if(da==0) ha=0;
            if(db==0) hb=0;
            int guard=s.block+allowance;
            for(int i=opt.n-1;i>=0;i--) {
                int shield=guard+opt.shield[i];
                if(shield>=da+db) return false;
                int area=opt.all[i],hit=opt.damage[i];
                if(s.vulnerable!=0 || (opt.effects[i]&BASHED)!=0) {
                    area+=area/2; hit+=hit/2;
                }
                if(shield>=da && hb<=area+hit || shield>=db && ha<=area+hit ||
                        Math.max(0,ha-area)+Math.max(0,hb-area)<=hit) return false;
            }
            return true;
        }
        for(int i=opt.n-1;i>=0;i--) {
            int area=opt.all[i],hit=opt.damage[i];
            // Ignore armor and Artifact, extend Vulnerable to all targets,
            // and allow splitting targeted damage freely among them.
            if(s.vulnerable!=0 || (opt.effects[i]&BASHED)!=0) {
                area+=area/2; hit+=hit/2;
            }
            int need=0,threat=0,canSave=0,killCost=0,available=0,attackers=0;
            for(int j=0;j<in.enemies;j++) {
                int left=at(s.hp,j)-area;
                if(left<=0) continue;
                need+=left;
                int a=f.attacks[j];
                if(a>0) {
                    if(at(s.weak,j)>0) a=a*3/4;
                    threat+=a;
                    attackers++;
                    if(left<=hit) {
                        canSave=Math.max(canSave,a);
                        available+=a;
                        killCost+=left;
                    }
                }
            }
            // All individually affordable kills fit, or at most one does
            // against two attackers. For three, price every pair by leaving
            // out its complement. This still permits splitting damage freely.
            if(killCost<=hit || attackers>2 && in.enemies!=3) canSave=available;
            else if(attackers==3 && allowance>=0) {
                for(int j=0;j<3;j++) {
                    if(need-(at(s.hp,j)-area)>hit) continue;
                    int a=f.attacks[j];
                    if(at(s.weak,j)>0) a=a*3/4;
                    canSave=Math.max(canSave,threat-a);
                }
            }
            if(hit>=need || allowance>=0 && threat-canSave-opt.shield[i]-s.block<=allowance)
                return false;
        }
        return true;
    }

    /** Heuristic only. Combine shields with kills of incoming attackers using
     * the same energy. Concentrate any remaining damage on one opponent. */
    int pressure(State s) { return pressure(s,83); }
    int pressure(State s,int weight) {
        if(s.strength!=in.strength || s.dexterity!=in.dexterity) return 0;
        return projection(s,weight);
    }
    int projection(State s,int weight) {
        // Only the evaluation is memoized. A different pile order still
        // produces a distinct search state and a separate legal continuation.
        int slot=cachePressure==null?-1:cachePressure.slot(s,weight);
        if(slot>=0 && cachePressure.matches(slot,s,weight)) return cachePressure.values[slot];
        Options opt=options(s,s.strength);
        if(opt==null) return 0;
        Frame f=s.intent;
        int best=Integer.MAX_VALUE;
        if(!opt.hasArea) {
            // The enemy totals are common to every attack/block allocation.
            // The two thresholds for cancelling hits depend only on whether
            // we can kill the cheapest attacker, or all attackers together.
            int threat=0, left=0, targets=0, nearest=Integer.MAX_VALUE, need=0;
            int minCost=Integer.MAX_VALUE, save=0;
            for(int j=0;j<in.enemies;j++) {
                int hp=at(s.hp,j);
                if(hp==0) continue;
                targets++;
                nearest=Math.min(nearest,hp);
                left+=hp;
                int a=f.attacks[j];
                if(a<=0) continue;
                // Use the generic formula for asymmetric threat.
                if(save!=0 && save!=a) { minCost=-1; break; }
                save=a; minCost=Math.min(minCost,hp);
                threat+=a; need+=hp;
            }
            if(minCost>=0) {
                for(int i=0;i<opt.n;i++) {
                    int hit=opt.damage[i], saved=hit>=need?threat:hit>=minCost?save:0;
                    int injury=Math.max(0,threat-saved-opt.shield[i]-s.block);
                    int alive=targets-(nearest<=hit?1:0);
                    int score=injury*weight+Math.max(0,left-hit)*7+43*alive;
                    if(score<best) best=score;
                }
                if(slot>=0) cachePressure.remember(slot,s,weight,best);
                return best;
            }
        }
        for(int i=0;i<opt.n;i++) {
            int area=opt.all[i],hit=opt.damage[i],threat=0,left=0,attackers=0;
            int save=0,need=0,targets=0,nearest=Integer.MAX_VALUE;
            for(int j=0;j<in.enemies;j++) {
                int hp=at(s.hp,j);
                if(hp==0 || hp<=area) continue;
                targets++;
                int cost=hp-area;
                nearest=Math.min(nearest,cost);
                left+=cost;
                if(f.attacks[j]>0) {
                    threat+=f.attacks[j];
                    need+=cost;
                    attackers++;
                    if(hit>=cost) save=Math.max(save,f.attacks[j]);
                }
            }
            if(attackers>1 && hit>=need) save=threat;
            int injury=Math.max(0,threat-save-opt.shield[i]-s.block);
            int alive=Math.max(0,targets-(nearest<=hit?1:0));
            int score=injury*weight+Math.max(0,left-hit)*7+43*alive;
            if(score<best) best=score;
        }
        if(slot>=0) cachePressure.remember(slot,s,weight,best);
        return best;
    }
}
