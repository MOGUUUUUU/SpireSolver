package sts1solver.fast;

import static sts1solver.fast.TurnPlanner.*;

/**
 * Decision-to-decision STS1 combat. One instance owns a fight's derived deck
 * tables. Rules and forecasts live in Input, each branch owns just its State.
 * Search uses the same transitions directly, without building move objects.
 * No game types, world installations or thread-local simulation context.
 *
 * A supported input has complete frames or a deterministic forecast provider.
 * A provider backed by a native mirror still has to obey its installation rules.
 */
public class CombatKernel extends TurnPlanner.Deck {
    // Ten Dagger Throws, ten physical choices each, three live targets,
    // three possible fire potion targets and the end-turn action.
    public static final int MAX_MOVES=304;

    public CombatKernel(Input rules) { super(rules); }

    @Override public State root() {
        // Each orb takes two bits. Zero terminates the occupied prefix.
        int orbs=in.orbs;
        if(in.slots<0 || in.slots>10) throw new IllegalArgumentException("Invalid orb slot count");
        for(int i=0;orbs!=0;i++,orbs>>>=2) {
            if(i>=in.slots || (orbs&3)!=LIGHTNING && (orbs&3)!=FROST)
                throw new IllegalArgumentException("Invalid orb layout");
        }
        State s=super.root();
        s.random=in.cardRandom;
        s.delayed=in.energized | (in.energizedBlue<<16);
        return s;
    }

    /** List candidate decisions, before search pruning or merging equal
     * copies. The caller owns a MAX_MOVES buffer and can reuse it. A legal
     * decision may still exceed the forecast or pile limits in step().
     * The input's forced-potion objective is a constraint on winning paths,
     * not a restriction on when the player can act. */
    public final int moves(State s,int[] out) {
        if(out.length<MAX_MOVES) throw new IllegalArgumentException("Short move buffer");
        if(s instanceof PhasePlanner.Position) throw new IllegalArgumentException("Split encounter");
        if(s.hp==0 || s.loss>=in.hp) return 0;
        int n=0;
        if(s.used==0) {
            if(in.utilityPotion()) out[n++]=code(POTION,0,-1,-1,0);
            else if(in.fire>0) for(int j=0;j<in.enemies;j++)
                if(s.enemy(j)>0) out[n++]=code(POTION,0,j,-1,0);
        }
        for(int i=0;i<s.n;i++) {
            int id=s.hand(i);
            Card c=in.cards[id];
            if(!playable(c,s.energy)) continue;
            int extra=c.kind==DAGGER?nextCard(s):0;
            for(int j=c.aimed?0:-1;j<(c.aimed?in.enemies:0);j++) {
                if(j>=0 && s.enemy(j)==0) continue;
                if(c.kind==SCRY) {
                    for(int k=-1;k<scryChoices(s,c);k++) out[n++]=code(i,id,j,k,0);
                } else if((c.kind==SURVIVOR || c.kind==DAGGER) && (s.n>1 || extra!=0)) {
                    for(int k=0;k<s.n;k++) if(k!=i) out[n++]=code(i,id,j,k,s.hand(k));
                    if(extra!=0) out[n++]=code(i,id,j,s.n,extra);
                } else out[n++]=code(i,id,j,-1,0);
            }
        }
        out[n++]=END;
        return n;
    }

    static boolean playable(Card c,int energy) {
        return c!=null && c.cost>=0 && c.cost<=energy && c.kind!=ETHEREAL &&
                c.kind!=INERT && (c.kind>=STRIKE && c.kind<=EMPTY_MIND || SimpleCards.supports(c.kind));
    }
    final int nextCard(State s) {
        if(s.draw>0) return s.draw(s.draw-1);
        if(s.discard==0 || s.shuffle>=in.seeds.length) return 0;
        return s.discarded(order(s.shuffle,s.discard)[s.discard-1]);
    }

    /**
     * Write a branch into caller-owned scratch. A false result rejects the
     * move or an unsupported transition. Discard that scratch, never the
     * source. END resolves the whole enemy phase up to the next decision.
     * At victory/death only the outcome, not pending cleanup, is modeled.
     */
    public final boolean step(State from,State out,int move) {
        if(from==out || from instanceof PhasePlanner.Position || out instanceof PhasePlanner.Position
                || from.hp==0 || from.loss>=in.hp || move<0 || (move>>>19)!=0
                || in.enemies>1 && from.random==null && (from.orbs!=0 || in.slots>0)) return false;
        if(move==END) return endTurn(from,out,false);
        int slot=index(move),id=token(move),target=target(move),pick=chosen(move);
        if(target>=in.enemies || target>=0 && from.enemy(target)==0) return false;
        if(slot==POTION) {
            if(from.used!=0 || id!=0 || pick!=-1 || face(move)!=0) return false;
            out.copy(from);
            in.kernelSteps++;
            out.used=1;
            if(in.utilityPotion() && target<0) {
                out.gainBlock(in.blockPotion);
                out.gainStrength(in.strengthPotion);
            } else if(in.fire>0 && target>=0) hit(out,target,in.fire);
            else return false;
            return true;
        }
        if(slot>=from.n || id==0 || from.hand(slot)!=id) return false;
        Card card=in.cards[id];
        if(!playable(card,from.energy) || card.aimed!=(target>=0)) return false;
        // Choice indices refer to the original hand. A new Dagger Throw
        // draw has index n, even when it comes from a reshuffle.
        if(card.kind==DAGGER || card.kind==SURVIVOR) {
            int extra=card.kind==DAGGER?nextCard(from):0;
            if(pick<0) {
                if(from.n>1 || extra!=0 || face(move)!=0) return false;
            } else if(pick==slot || pick>from.n || face(move)==0 ||
                    face(move)!=(pick==from.n?extra:from.hand(pick))) return false;
        } else if(card.kind==SCRY) {
            if(face(move)!=0 || pick>=scryChoices(from,card)) return false;
        } else if(pick!=-1 || face(move)!=0) return false;
        return playCard(from,out,card,slot,id,target,pick);
    }

    /** Every live enemy, including a lone survivor, is a possible draw. */
    static int randomTarget(State s,int live) {
        int size=Integer.bitCount(live);
        s.random=s.random.sample(size);
        int skip=s.random.index(size);
        while(skip-->0) live&=live-1;
        return Integer.numberOfTrailingZeros(live);
    }
    static int survivors(int hp) {
        return (at(hp,0)>0?1:0) | (at(hp,1)>0?2:0) | (at(hp,2)>0?4:0);
    }
    // Nonempty ordered answers for the top one or two physical slots.
    static int scryChoices(State s,Card card) {
        int n=Math.min(s.draw,card.magic);
        return n==0?0:n==1?1:4;
    }
    private static boolean scry(State s,int choice) {
        if(choice<0) return true;
        if(s.discard+(choice<2?2:3)>MAX_PILE) return false;
        int top=s.takeDraw();
        if(choice==0) s.drop(top);
        else {
            int second=s.takeDraw();
            if(choice==2) s.drop(top);
            s.drop(second);
            if(choice==1) s.putDraw(top);
            if(choice==3) s.drop(top);
        }
        return true;
    }
    private static void lightning(State s,int base) {
        if(s.hp==0) return;
        // Lightning is THORNS damage. It does not trigger Curl Up. Every
        // invocation targets the survivors of all preceding invocations.
        int live=survivors(s.hp);
        if(s.random==null && (live&(live-1))!=0)
            throw new IllegalStateException("Missing cardRandomRng for Lightning");
        int enemy=s.random==null?Integer.numberOfTrailingZeros(live):randomTarget(s,live);
        hit(s,enemy,Math.max(0,base+s.focus));
    }
    static void hit(State s,int enemy,int amount) {
        int hp=at(s.hp,enemy);
        if(hp==0 || amount<=0) return;
        int block=at(s.armor,enemy);
        if(block>0) s.armor=set(s.armor,enemy,Math.max(0,block-amount));
        if(amount>block) {
            s.hp=set(s.hp,enemy,Math.max(0,hp-amount+block));
            if(s.intent.sleeping) s.woke=true;
        }
    }
    static void attack(State s,int enemy,int amount) {
        int hp=s.hp;
        hit(s,enemy,amount);
        if(s.curl!=0) curlUp(s,enemy,hp);
    }
    private static void curlUp(State s,int enemy,int before) {
        if(at(s.hp,enemy)!=at(before,enemy) && at(s.hp,enemy)>0 && at(s.curl,enemy)>0) {
            s.armor=set(s.armor,enemy,at(s.armor,enemy)+at(s.curl,enemy));
            s.curl=set(s.curl,enemy,0);
        }
    }
    static boolean debuff(State s,int enemy,int kind,int amount) {
        // A queued ApplyPowerAction skips a target killed by the attack.
        if(at(s.hp,enemy)==0) return true;
        int scale=1<<(enemy*10);
        if(at(s.artifact,enemy)>0) { s.artifact-=scale; return true; }
        // A high Catalyst stack must never carry a bit into another enemy.
        int prior=kind==BASH?s.vulnerable:kind==NEUTRALIZE?s.weak:s.poison;
        if(amount<0 || amount>1023-at(prior,enemy)) return false;
        if(kind==BASH) s.vulnerable+=amount*scale;
        else if(kind==NEUTRALIZE) s.weak+=amount*scale;
        else s.poison+=amount*scale;
        return true;
    }
    private void evoke(State s,int times) {
        int first=s.orbs&3;
        if(first==LIGHTNING) while(times-->0) lightning(s,8);
        if(first==FROST) s.gainBlock(Math.max(0,5+s.focus)*times);
        s.orbs>>>=2;
    }
    private void channel(State s,int type) {
        if(in.slots==0) return;
        if((s.orbs>>>((in.slots-1)*2))!=0) evoke(s,1);
        int i=0;
        while((s.orbs>>>(i*2))!=0) i++;
        s.orbs|=type<<(i*2);
    }
    static void pay(State from,State s,Card c,int index) {
        s.copy(from);
        s.take(index);
        s.energy-=c.cost;
        if(c.skill) s.anger+=s.intent.enrage;
        if(c.block>0) s.gainBlock(Math.max(0,c.block+s.dexterity)*(s.intent.frail>0?3:4)/4);
    }
    static int attackUnits(State s,Card c) {
        int strength=c.kind==SimpleCards.HEAVY_BLADE?s.strength*c.magic:s.strength;
        return Math.max(0,(c.kind==SLAM?s.block:c.hit)+strength)*(s.stance==WRATH?2:1)*(s.intent.weak>0?3:4);
    }

    final boolean playCard(State from,State s,Card c,int index,int id,int enemy,int choice) {
        in.kernelSteps++;
        pay(from,s,c,index);
        if(c.kind==SCRY && !scry(s,choice)) return false;
        if(c.hit>0 || c.kind==SLAM) {
            int units=attackUnits(s,c);
            if(c.kind==RANDOM_HITS) {
                if(s.random==null) return false;
                for(int i=0;i<c.magic && s.hp!=0;i++) {
                    int j=randomTarget(s,survivors(s.hp));
                    hit(s,j,units*(at(s.vulnerable,j)>0?3:2)/8);
                }
            } else if(enemy>=0) {
                int amount=units*(at(s.vulnerable,enemy)>0?3:2)/8;
                int hits=c.strikes();
                // Use the live slots at play time. Neither Barrage nor
                // Bowling Bash can retarget a remaining hit after a kill.
                if(c.kind==BOWLING_BASH) hits=Integer.bitCount(survivors(s.hp));
                else if(c.kind==BARRAGE) hits=Integer.bitCount((s.orbs|s.orbs>>>1)&0x55555555);
                else if(c.kind==BANE && at(s.poison,enemy)>0) hits=2;
                for(int i=hits;i>0;i--) hit(s,enemy,amount);
            } else for(int i=c.strikes();i>0;i--)
                for(int j=0;j<in.enemies;j++) hit(s,j,units*(at(s.vulnerable,j)>0?3:2)/8);
            // Curl Up queues its block behind hits already enqueued by the card.
            if(s.curl!=0 && c.kind!=BALL && c.kind!=SNAP)
                for(int j=0;j<in.enemies;j++) curlUp(s,j,from.hp);
        }
        switch(c.kind) {
            case BASH: case NEUTRALIZE: case POISON: case LEG_SWEEP:
                if(!debuff(s,enemy,c.kind==LEG_SWEEP?NEUTRALIZE:c.kind,c.magic)) return false;
                break;
            case UPPERCUT:
                if(!debuff(s,enemy,NEUTRALIZE,c.magic) || !debuff(s,enemy,BASH,c.magic)) return false;
                break;
            case THUNDERCLAP:
                for(int j=0;j<in.enemies;j++) if(s.enemy(j)>0 && !debuff(s,j,BASH,1)) return false;
                break;
            case SHOCKWAVE: case INTIMIDATE:
                // Each enemy spends Artifact on Weak before Vulnerable.
                for(int j=0;j<in.enemies;j++) if(s.enemy(j)>0) {
                    if(!debuff(s,j,NEUTRALIZE,c.magic)) return false;
                    if(c.kind==SHOCKWAVE && !debuff(s,j,BASH,c.magic)) return false;
                }
                return true;
            case FOOTWORK: s.dexterity=Math.min(999,s.dexterity+c.magic); return true;
            case BLADES: case CLOAK:
                // Reserve the played card and each Shiv the hand cannot hold.
                if(in.shivToken<=0 || in.shivToken>=16 || c.magic<0 || s.discard>=MAX_PILE ||
                        c.magic>10-s.n+MAX_PILE-s.discard-1) return false;
                for(int k=0;k<c.magic;k++) {
                    if(s.n<10) s.give(in.shivToken);
                    else s.drop(in.shivToken);
                }
                break;
            case SHIV: return true;
            case DAGGER: case SURVIVOR:
                // A lethal hit cancels the queued draw and picker. Even a
                // reshuffle that would otherwise be due must not be sampled.
                if(s.hp==0) return true;
                if(c.kind==DAGGER && !draw(s,1)) return false;
                if(choice>=0) {
                    if(s.discard>MAX_PILE-2) return false;
                    s.drop(s.take(choice>index?choice-1:choice));
                }
                break;
            case CATALYST:
                // With no poison the native action never tries to apply a
                // power. In particular it cannot consume Artifact.
                if(at(s.poison,enemy)==0) return true;
                if(c.magic<2 || c.magic>3) return false;
                return debuff(s,enemy,POISON,at(s.poison,enemy)*(c.magic-1));
            case ERUPTION:
                if(s.stance==CALM) s.energy+=2;
                s.stance=WRATH;
                break;
            case VIGILANCE: s.stance=CALM; break;
            case EXIT_STANCE: case EMPTY_MIND:
                if(c.kind==EMPTY_MIND && !draw(s,c.magic)) return false;
                if(s.stance==CALM) s.energy+=2;
                s.stance=NEUTRAL;
                break;
            case NEXT_ENERGY:
                // Flying Knee and Charge Battery use different power IDs.
                s.delayed+=c.skill?65536:1;
                break;
            case DUALCAST: evoke(s,2); break;
            case ZAP: channel(s,LIGHTNING); break;
            case GLACIER:
                channel(s,FROST);
                channel(s,FROST);
                break;
            case BALL: case SNAP:
                // A full slot evokes before Curl Up. Only the attack may
                // trigger that block, never the following lightning.
                boolean curl=s.curl!=0 && s.enemy(enemy)<from.enemy(enemy);
                channel(s,c.kind==BALL?LIGHTNING:FROST);
                if(curl) curlUp(s,enemy,from.hp);
                break;
            case COOL:
                channel(s,FROST);
                if(s.hp==0) return true;
                if(!draw(s,c.magic)) return false;
                break;
            case DEFRAG: s.focus=Math.min(999,s.focus+c.magic); return true;
            case MIRACLE: s.energy+=c.magic; return true;
            default: return SimpleCards.supports(c.kind)?SimpleCards.finish(this,from,s,c,id,enemy):finishCard(s,c,id);
        }
        return discardPlayed(s,id);
    }
    private static boolean discardPlayed(State s,int id) {
        if(s.discard>=MAX_PILE) return false;
        s.drop(id);
        return true;
    }

    // Card movement and non-target effects shared with the split planner.
    // A played draw card is still in limbo while its draw is resolved.
    final boolean finishCard(State s,Card c,int id) {
        switch(c.kind) {
            case ANGER:
                if(s.discard>MAX_PILE-2) return false;
                s.drop(id);
                break;
            case POMMEL:
                if(s.hp==0) return true;
                if(!draw(s,c.magic)) return false;
                break;
            case SHRUG: if(!draw(s,1)) return false; break;
            case INFLAME: s.gainStrength(c.magic); return true;
            case ENERGY: s.energy+=c.magic; return true;
            case SLIMED: case EXHAUST: case PUMMEL: return true;
            default: break;
        }
        return discardPlayed(s,id);
    }

    /** Resolve orbs, poison, attacks and unblocked damage. Return new statuses. */
    final boolean endTurn(State from,State out,boolean orbsTriggered) {
        out.copy(from);
        int status=resolveEnemies(out,orbsTriggered,true);
        if(out.hp==0) return true;
        // Death freezes the manager during the attack. The hand was
        // already discarded, but neither a new intent nor the following
        // turn's shuffle, draw or recharge can happen.
        if(out.loss>=in.hp) {
            out.loss=in.hp;
            out.block=0;
            return discardAndAddStatus(out,status);
        }
        out.round++;
        Frame next=out.round<in.frames.length?following(out):null;
        if(next==null || !redeal(out,status)) return false;
        beginTurn(out,next);
        return true;
    }

    final void passiveOrbs(State s) {
        for(int orbs=s.orbs;orbs!=0;orbs>>>=2) {
            if((orbs&3)==LIGHTNING) lightning(s,3);
            else s.gainBlock(Math.max(0,2+s.focus));
        }
    }

    // The planner can still assign a deferred Block Potion to a whole
    // round. It needs the complete incoming amount before checking death.
    final int resolveEnemies(State s) { return resolveEnemies(s,false,false); }
    private int resolveEnemies(State s,boolean orbsTriggered,boolean stopOnDeath) {
        in.kernelSteps++;
        Frame f=s.intent;
        if(!orbsTriggered) passiveOrbs(s);
        s.lateSpores=false;
        if(s.poison!=0) {
            // All start-of-turn poison resolves before the first monster
            // acts. A Spore Cloud released here misses the player's tick.
            boolean late=f.spores!=0 && s.playerVulnerable()==0;
            for(int j=0;j<in.enemies;j++) {
                int hp=at(s.hp,j),poison=at(s.poison,j);
                if(hp==0 || poison==0) continue;
                s.hp=set(s.hp,j,Math.max(0,hp-poison));
                if(hp>poison && f.sleeping) s.woke=true;
            }
            s.lateSpores=late && s.playerVulnerable()>0;
        }
        int incoming=0,status=0;
        for(int j=0;j<in.enemies;j++) {
            if(at(s.hp,j)==0) continue;
            if(f.attacks[j]>0) {
                int raw=f.attacks[j]+s.anger;
                incoming+=raw*(at(s.weak,j)>0?3:4)*(s.playerVulnerable()>0?3:2)*(s.stance==WRATH?2:1)/8;
            }
            if(stopOnDeath && incoming-s.block>=in.hp-s.loss) break;
            if(in.enemies>1) s.aiRolls++;
            status+=f.status[j];
        }
        if(s.hp==0) return 0;
        int damage=Math.max(0,incoming-s.block);
        s.loss+=damage;
        return status;
    }

    final Frame following(State s) {
        if(in.branching) return s.intent.after(in.branch,s.round,survivors(s.hp),s.woke,s.lateSpores);
        return in.ensure(s.round)?in.frames[s.round]:null;
    }
    final void recharge(State from,State out) {
        out.energy=in.recharge+from.energized()+from.energizedBlue();
        out.delayed=0;
        out.block=0;
    }
    final void beginTurn(State s,Frame next) {
        s.gainStrength(next.strength-s.intent.strength);
        s.dexterity=Math.max(-999,s.dexterity+next.dexterity-s.intent.dexterity);
        recharge(s,s);
        s.vulnerable=tick(s.vulnerable); s.weak=tick(s.weak); s.poison=tick(s.poison);
        frame(s,next);
    }
}
