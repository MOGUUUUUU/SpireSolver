package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.CardIndex.*;
import static sts1solver.fast.vanilla.CardOps.*;

final class CardWatcher {
    private CardWatcher() {}

    static void use(Combat c,Face f,Unit m) {
        State s=c.s;
        Unit p=s.player;
        int d=f.damage,b=f.block,k=f.magic;
        switch (f.kind) {
            case ALPHA: c.addDraw(c.create(id(BETA),false),true); break;
            case BATTLE_HYMN: c.apply(p,"BattleHymn",k); break;
            case BLASPHEMY:
                c.stance("Divinity");
                if (!p.has("EndTurnDeath")) c.apply(p,"EndTurnDeath",-1);
                break;
            case BOWLING_BASH: multi(c,m,d,s.live()); break;
            case BRILLIANCE: c.attack(m,d+s.vars.get("card.mantra")); break;
            case CARVE_REALITY: c.attack(m,d); make(c,SMITE,false,1); break;
            case COLLECT: c.apply(p,"Collect",x(c)+(f.upgraded?1:0)); break;
            case CONCLUDE: c.attackAll(d); s.vars.put("card.end",1); break;
            case CONJURE_BLADE: {
                int expunger=c.create(id(EXPUNGER),false);
                s.edit(expunger).magic=x(c)+(f.upgraded?1:0);
                c.addDraw(expunger,true);
                break;
            }
            case CONSECRATE: c.attackAll(d); break;
            case CRESCENDO: c.stance("Wrath"); break;
            case CRUSH_JOINTS:
                c.attack(m,d);
                if (previous(s,Face.SKILL)) c.debuff(m,"Vulnerable",k);
                break;
            case CUT_THROUGH_FATE: c.attack(m,d); c.scry(k); c.draw(1); break;
            case DECEIVE_REALITY: c.block(b); make(c,SAFETY,false,1); break;
            case DEFEND_P: case PERSEVERANCE: case PROTECT: c.block(b); break;
            case DEUS_EX_MACHINA: break;
            case DEVA_FORM:
                s.vars.add("card.deva",1);
                c.apply(p,"DevaForm",1);
                break;
            case DEVOTION: c.apply(p,"DevotionPower",k); break;
            case EMPTY_BODY: c.block(b); c.stance("Neutral"); break;
            case EMPTY_FIST: c.attack(m,d); c.stance("Neutral"); break;
            case EMPTY_MIND: c.draw(k); c.stance("Neutral"); break;
            case ERUPTION: c.attack(m,d); c.stance("Wrath"); break;
            case ESTABLISHMENT: c.apply(p,"EstablishmentPower",k); break;
            case EVALUATE: c.block(b); c.addDraw(c.create(id(INSIGHT),false),true); break;
            case FASTING:
                c.apply(p,"Strength",k);
                c.apply(p,"Dexterity",k);
                c.debuff(p,"EnergyDownPower",1);
                break;
            case FEAR_NO_EVIL: {
                boolean intent=attacking(m);
                c.attack(m,d);
                if (intent) c.stance("Calm");
                break;
            }
            case FLURRY_OF_BLOWS: case SANDS_OF_TIME: case SIGNATURE_MOVE: case STRIKE_P:
            case WEAVE: case WINDMILL_STRIKE: c.attack(m,d); break;
            case FLYING_SLEEVES: multi(c,m,d,2); break;
            case FOLLOW_UP: c.attack(m,d); if (previous(s,Face.ATTACK)) c.energy(1); break;
            case FOREIGN_INFLUENCE: discover(c,"ATTACK_ALL",f.upgraded); break;
            case FORESIGHT: c.apply(p,"WireheadingPower",k); break;
            case HALT: c.gainBlock(p,c.blockAmount(b)+("Wrath".equals(s.stance)?c.blockAmount(k):0)); break;
            case INDIGNATION:
                if ("Wrath".equals(s.stance)) allDebuff(c,"Vulnerable",k);
                else c.stance("Wrath");
                break;
            case INNER_PEACE: if ("Calm".equals(s.stance)) c.draw(k); else c.stance("Calm"); break;
            case JUDGEMENT: if (m.hp<=k) c.kill(m); break;
            case JUST_LUCKY: c.scry(k); c.block(b); c.attack(m,d); break;
            case LESSON_LEARNED:
                c.attack(m,d);
                if (m.hp<=0 && !m.halfDead && !m.minion && !m.has("Minion")) lesson(s,f);
                break;
            case LIKE_WATER: c.apply(p,"LikeWaterPower",k); break;
            case MASTER_REALITY: c.apply(p,"MasterRealityPower",-1); break;
            case MEDITATE: {
                int[] picks=s.discard.n<=k?s.discard.array():c.choose("GRID",s.discard.array(),k,k);
                for (int serial:picks) if (s.hand.n<10 && s.discard.remove(serial)) {
                    s.edit(serial).retain=true;
                    c.addHand(serial);
                }
                c.stance("Calm");
                s.vars.put("card.end",1);
                break;
            }
            case MENTAL_FORTRESS: c.apply(p,"Controlled",k); break;
            case NIRVANA: c.apply(p,"Nirvana",k); break;
            case OMNISCIENCE: omniscience(c,k); break;
            case PRAY: c.apply(p,"Mantra",k); c.addDraw(c.create(id(INSIGHT),false),true); break;
            case PRESSURE_POINTS:
                c.debuff(m,"PathToVictoryPower",k);
                for (Unit enemy:s.enemies) if (enemy.alive() && enemy.has("PathToVictoryPower"))
                    c.hit(null,enemy,enemy.power("PathToVictoryPower"),Combat.HP_LOSS);
                break;
            case PROSTRATE: c.apply(p,"Mantra",k); c.block(b); break;
            case RAGNAROK: scatter(c,d,k); break;
            case REACH_HEAVEN: c.attack(m,d); c.addDraw(c.create(id(THROUGH_VIOLENCE),false),true); break;
            case RUSHDOWN: c.apply(p,"Adaptation",k); break;
            case SANCTITY: c.block(b); if (previous(s,Face.SKILL)) c.draw(k); break;
            case SASH_WHIP: c.attack(m,d); if (previous(s,Face.ATTACK)) c.debuff(m,"Weakened",k); break;
            case SCRAWL: c.draw(10-s.hand.n); break;
            case SIMMERING_FURY:
                if (!p.has("WrathNextTurnPower")) c.apply(p,"WrathNextTurnPower",-1);
                c.apply(p,"Draw Card",k);
                break;
            case SPIRIT_SHIELD:
                // SpiritShield.use invokes applyPowers even if a Flurry
                // just returned without refreshing the rest of the hand.
                if (b!=k*s.hand.n) s.edit(f.serial).block=k*s.hand.n;
                c.block(k*s.hand.n);
                break;
            case STUDY: c.apply(p,"Study",k); break;
            case SWIVEL: c.block(b); c.apply(p,"FreeAttackPower",1); break;
            case TALK_TO_THE_HAND: c.attack(m,d); c.debuff(m,"BlockReturnPower",k); break;
            case TANTRUM: multi(c,m,d,k); c.stance("Wrath"); break;
            case THIRD_EYE: c.block(b); c.scry(k); break;
            case TRANQUILITY: c.stance("Calm"); break;
            case VAULT: s.vars.put("card.skipEnemies",1); s.vars.put("card.end",1); break;
            case VIGILANCE: c.block(b); c.stance("Calm"); break;
            case WALLOP: c.wallop(m,d); break;
            case WAVE_OF_THE_HAND: c.apply(p,"WaveOfTheHandPower",k); break;
            case WHEEL_KICK: c.attack(m,d); c.draw(k); break;
            case WISH: {
                int[] options={s.create(id(BECOME_ALMIGHTY),f.upgraded),
                        s.create(id(FAME_AND_FORTUNE),f.upgraded),s.create(id(LIVE_FOREVER),f.upgraded)};
                int selected=c.choose("REWARD",options,1,1)[0];
                CardColorless.use(c,s.card(selected),null);
                break;
            }
            case WORSHIP: c.apply(p,"Mantra",k); break;
            case WREATH_OF_FLAME: c.apply(p,"Vigor",k); break;
            default: c.fail("watcher "+f.id);
        }
    }

    static void discover(Combat c,String pool,boolean free) {
        // Foreign Influence has a different action and draws just once.
        int id="CLASS".equals(pool)?c.discovery(pool):c.choose("REWARD",c.offer(pool,3),1,1)[0];
        if (c.player().has("MasterRealityPower")) c.s.upgrade(id);
        if (free && c.s.card(id).turnCost>=0) c.s.edit(id).turnCost=0;
        c.addHand(id);
    }

    private static void omniscience(Combat c,int times) {
        State s=c.s;
        if (s.draw.n==0) return;
        int id=c.choose("GRID",sortedDraw(s),1,1)[0];
        s.draw.remove(id);
        s.edit(id).exhaust=true;
        s.vars.put("card.omniscience",id);
    }

    static void playCopies(Combat c,int id,int times) {
        State s=c.s;
        // NewQueueCardAction appends to the existing queue. If Omniscience
        // picks a second Omniscience, both choices resolve before either
        // selected card starts drawing, discarding or changing energy.
        Numbers vars=s.vars;
        boolean outer=!vars.has("card.omniCount");
        for (int i=0;i<times;i++) {
            int copy=i==0?id:s.copyCard(id,false);
            if (i>0) s.edit(copy).purge=true;
            int slot=vars.add("card.omniCount",1);
            vars.put("card.omni."+slot,copy);
            vars.put("card.omniEnergy."+slot,s.energy);
        }
        if (!outer) return;
        int queue=c.queueGeneration;
        for (int i=1;i<=vars.get("card.omniCount");i++) {
            String key="card.omni."+i,energy="card.omniEnergy."+i;
            int card=vars.get(key);
            // EndTurnAction clears the remaining card queue.
            if (!s.ended && queue==c.queueGeneration && !vars.has("card.end"))
                c.playAuto(card,c.randomEnemy(),true,s.card(card).purge,vars.get(energy));
            vars.remove(key);
            vars.remove(energy);
        }
        vars.remove("card.omniCount");
    }

    /** Lesson Learned upgrades the permanent deck, never a combat card. Only
     * the ordered set of repeatable vs single upgrades affects subsequent rolls. */
    private static void lesson(State s,Face source) {
        int n=s.vars.get("card.lessons");
        if (n==0) return;
        s.vars.add("master.upgrades",1);
        s.award(GrowthPolicy.Source.LESSON,source.upgraded);
        int index=s.misc.random(n-1);
        if (s.vars.has("card.searing."+index)) return;
        for (int i=index+1;i<n;i++) if (s.vars.has("card.searing."+i)) {
            s.vars.remove("card.searing."+i);
            s.vars.put("card.searing."+(i-1),1);
        }
        s.vars.put("card.lessons",n-1);
    }
}
