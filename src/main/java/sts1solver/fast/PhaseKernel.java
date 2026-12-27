package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;
import static sts1solver.fast.PhasePlanner.*;

/**
 * Off-world transitions for the split encounter. A Position uses four
 * byte-sized enemy slots, distinct from three ten-bit slots for regular
 * fights. Forecast supplies only the next wave. No beam or ranking is
 * needed to execute a move. Keep one kernel per fight and worker.
 */
public class PhaseKernel {
    static final int MAX_ROUND=32;
    final Input in;
    final Forecast source;
    final CombatKernel deck;
    final Position root;
    final Outcome turn=new Outcome();

    public PhaseKernel(Input input,Forecast source,Wave start,int maxHp) {
        this.in=input;
        this.source=source;
        deck=new CombatKernel(input);
        root=new Position();
        root.copy(deck.root());
        root.wave=start;
        root.maxHp=maxHp;
        root.playerWeak=in.frames[0].weak;
        root.frail=in.frames[0].frail;
    }
    PhaseKernel(PhaseKernel prior) {
        in=prior.in; source=prior.source; root=prior.root; deck=prior.deck;
    }

    public final Position root() {
        Position result=new Position();
        result.copyFrom(root);
        return result;
    }

    /** Table shared with the native input gate. No cards with pickers,
     * orbs, poison, or forced discards. */
    public static boolean supports(int kind) {
        switch(kind) {
            case STRIKE: case DEFEND: case BASH: case WAVE: case ANGER:
            case MULTI_HIT: case PUMMEL: case RANDOM_HITS: case SLAM:
            case NEUTRALIZE: case UPPERCUT: case LEG_SWEEP:
            case THUNDERCLAP: case EXHAUST: case ENERGY: case SLIMED:
            case POMMEL: case SHRUG: case CLEAVE: case INFLAME: case INERT: case ETHEREAL:
                return true;
            default: return false;
        }
    }

    public final int moves(Position s,int[] out) {
        if(out.length<CombatKernel.MAX_MOVES) throw new IllegalArgumentException("Short move buffer");
        if(s.hp==0 || s.loss>=in.hp) return 0;
        int n=0;
        if(in.fire>0 && s.used==0)
            for(int j=0;j<s.count();j++) if(s.enemy(j)>0) out[n++]=code(FIRE,0,j,-1,0);
        for(int i=0;i<s.n;i++) {
            int id=s.hand(i);
            Card c=in.cards[id];
            if(!CombatKernel.playable(c,s.energy) || !supports(c.kind)) continue;
            if(!c.aimed) out[n++]=code(i,id,-1,-1,0);
            else for(int j=0;j<s.count();j++) if(s.enemy(j)>0) out[n++]=code(i,id,j,-1,0);
        }
        out[n++]=END;
        return n;
    }

    /** Same scratch contract as CombatKernel.step. A dead monster keeps
     * its current index until END compacts survivors and spawns children. */
    public final boolean step(Position from,Position out,int move) {
        if(from==out || from.hp==0 || from.loss>=in.hp || move<0 || move>>>11!=0) return false;
        if(move==END) {
            if(!turn.resolve(from)) return false;
            out.copyFrom(from);
            int loss=from.loss+Math.max(0,turn.incoming-from.block);
            if(loss>=in.hp) {
                // The lethal attack freezes this turn. Only statuses
                // already applied by preceding monsters can be present.
                int dealt=0,status=0;
                for(int i=0;i<from.count();i++) {
                    if(from.enemy(i)<=0 || from.splitting(i)) continue;
                    dealt+=from.incoming(i);
                    if(dealt-from.block>=in.hp-from.loss) break;
                    status+=from.wave.status[i];
                }
                out.loss=in.hp;
                out.block=0;
                in.kernelSteps++;
                return deck.discardAndAddStatus(out,status);
            }
            if(from.round+1>=MAX_ROUND || turn.slots==0 || !deck.redeal(out,turn.status)) return false;
            beginWave(from,out,loss);
            out.round=from.round+1;
            deck.recharge(from,out);
            in.kernelSteps++;
            return true;
        }
        int i=index(move),id=token(move),j=target(move);
        if(j>=from.count() || j>=0 && from.enemy(j)==0) return false;
        if(i==FIRE) {
            if(in.fire<=0 || from.used!=0 || id!=0 || j<0) return false;
        } else {
            if(i>=from.n || id==0 || id!=from.hand(i)) return false;
            Card c=in.cards[id];
            if(!CombatKernel.playable(c,from.energy) || c.aimed!=(j>=0) || !supports(c.kind)) return false;
        }
        return play(from,out,move);
    }

    static int afterAttack(int hp,int vulnerable,int weak,int i,int damage) {
        int hit=damage*(weak>0?3:4)*(get(vulnerable,i)>0?3:2)/8;
        return put(hp,i,Math.max(0,get(hp,i)-hit));
    }
    private static void attack(Position p,int i,int damage) {
        p.hp=afterAttack(p.hp,p.vulnerable,p.playerWeak,i,damage);
    }
    static boolean aimed(Position from,Position p,Card c,int target) {
        if(c.hit>0 || c.kind==SLAM) {
            int damage=Math.max(0,(c.kind==SLAM?from.block:c.hit)+p.strength);
            for(int i=c.strikes();i>0;i--) attack(p,target,damage);
            if(p.enemy(target)==0) return true;
        }
        if(c.kind==BASH || c.kind==UPPERCUT) {
            if(c.magic>255-get(p.vulnerable,target)) return false;
            p.vulnerable+=c.magic<<(8*target);
        }
        if(c.kind==NEUTRALIZE || c.kind==UPPERCUT || c.kind==LEG_SWEEP) {
            if(c.magic>255-get(p.weak,target)) return false;
            p.weak+=c.magic<<(8*target);
        }
        return true;
    }
    final int shield(Position p,Card c) {
        return c.block>0?Math.max(0,c.block+in.dexterity)*(p.frail>0?3:4)/4:0;
    }
    final boolean play(Position from,Position p,int move) {
        p.copyFrom(from);
        int i=target(move);
        if(index(move)==FIRE) {
            p.used=1;
            p.hp=put(p.hp,i,Math.max(0,p.enemy(i)-in.fire));
            in.kernelSteps++;
            return true;
        }
        int id=p.take(index(move));
        Card c=in.cards[id];
        p.energy-=c.cost;
        if(c.aimed) {
            if(!aimed(from,p,c,i)) return false;
        } else if(c.hit>0) {
            int damage=Math.max(0,c.hit+p.strength);
            if(c.kind==RANDOM_HITS) {
                if(p.random==null) return false;
                for(int k=0;k<c.magic && p.hp!=0;k++) {
                    int live=0;
                    for(int j=0;j<p.wave.n;j++) if(p.enemy(j)>0) live|=1<<j;
                    attack(p,CombatKernel.randomTarget(p,live),damage);
                }
            } else for(int j=0;j<p.wave.n;j++) {
                for(int k=c.strikes();k>0;k--) attack(p,j,damage);
                if(c.kind==THUNDERCLAP && p.enemy(j)>0) {
                    if(get(p.vulnerable,j)==255) return false;
                    p.vulnerable+=1<<(8*j);
                }
            }
        }
        p.gainBlock(shield(p,c));
        if(!deck.finishCard(p,c,id)) return false;
        in.kernelSteps++;
        return true;
    }
    /** Scratch shared only during a single turn transition. Search may
     * reject a losing board before looking up AI or moving any cards. */
    static final class Outcome {
        int incoming,changes,slots,health,max,vuln,enemyWeak,status,weak,frail;

        boolean resolve(Position from) {
            Wave wave=from.wave;
            incoming=changes=slots=health=max=vuln=enemyWeak=status=0;
            weak=Math.max(0,from.playerWeak-1);
            frail=Math.max(0,from.frail-1);
            for(int i=0;i<wave.n;i++) {
                int hp=from.enemy(i);
                if(hp<=0) {
                    changes|=KILL<<(i*2);
                } else if(from.splitting(i)) {
                    changes|=SPLIT<<(i*2);
                    if(slots>2) return false;
                    health=put(put(health,slots,hp),slots+1,hp);
                    max=put(put(max,slots,hp),slots+1,hp);
                    slots+=2;
                } else {
                    incoming+=from.incoming(i);
                    status+=wave.status[i];
                    weak+=wave.weak[i]; frail+=wave.frail[i];
                    health=put(health,slots,hp);
                    max=put(max,slots,get(from.maxHp,i));
                    vuln=put(vuln,slots,Math.max(0,get(from.vulnerable,i)-1));
                    enemyWeak=put(enemyWeak,slots,Math.max(0,from.enemyWeak(i)-1));
                    slots++;
                }
            }
            return true;
        }
    }

    final void beginWave(Position from,Position s,int loss) {
        Wave wave=from.wave;
        s.tookSlam=from.tookSlam || wave.boss() && turn.incoming>0;
        s.loss=loss; s.used=from.used; s.strength=from.strength; s.random=from.random;
        s.hp=turn.health; s.maxHp=turn.max; s.vulnerable=turn.vuln;
        s.frail=turn.frail; s.playerWeak=turn.weak;
        s.wave=wave.next(turn.changes,source);
        s.weak=turn.enemyWeak;
        if(s.wave.n!=turn.slots) throw new IllegalStateException("unexpected spawn count");
    }
}
