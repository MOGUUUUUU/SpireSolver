package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.CardIndex.*;
import static sts1solver.fast.vanilla.CardOps.*;

/** Direct effects, per-card hooks and the powers granted by cards.
 * A hook always operates on the active branch. No gameplay object is retained. */
public final class CardRules {
    private CardRules() {}
    private static final int RETURN_WEAVE=Integer.MIN_VALUE, RETURN_FLURRY=Integer.MIN_VALUE+1;
    private static final int TINGSHA=Integer.MIN_VALUE+2, JUGGERNAUT_HIT=Integer.MIN_VALUE+3;
    private static final int KITE=Integer.MIN_VALUE+4, DRAW_BATCH=Integer.MIN_VALUE+5;
    private static final int BEAT=Integer.MIN_VALUE+6, DEATH=Integer.MIN_VALUE+7;
    private static final int RETURN_CARD=Integer.MIN_VALUE+8, CREATE_CARD=Integer.MIN_VALUE+9;

    public static boolean supports(int kind) { return kind>0 && kind<=COUNT; }

    /** Vanilla can keep several Night Terror powers with the same ID.
     * Each one owns a separate chosen card and a separate copy count. */
    public static String nightmareKey(int occurrence) {
        return occurrence==0?"Night Terror":"Night Terror#"+occurrence;
    }

    /** Creation hooks run on new card templates, not stat-equivalent copies.
     * Blood for Blood tracks damage events, not total HP lost. */
    public static void generated(Combat c,int serial) {
        State s=c.s;
        Face f=s.card(serial);
        switch (f.kind) {
            case BLOOD_FOR_BLOOD: changeCost(s.edit(serial),-s.vars.get("damagedThisCombat")); break;
            case FORCE_FIELD: changeCost(s.edit(serial),-count(s,s.playedCards,Face.POWER)); break;
            case EVISCERATE: s.edit(serial).turnCost=Math.max(0,f.cost-s.discarded); break;
            default: break;
        }
    }

    /** Values that vanilla applyPowers writes back to physical cards.
     * Preserve the last observed value outside the hand until the card
     * is drawn again. Writing through edit only when necessary keeps
     * common hands shareable between branches. */
    public static void refresh(Combat c) {
        refresh(c,false);
    }
    static void refresh(Combat c,boolean preserveBody) {
        State s=c.s;
        boolean cached=s.vars.has("card.cachedOrbs");
        for (int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if (f.kind==BODY_SLAM && (preserveBody || s.vars.has("card.cachedBody"))) continue;
            if (!cached || f.kind!=THUNDER_STRIKE && f.kind!=BLIZZARD) refreshCard(s,f,true);
        }
        s.vars.remove("card.cachedBody");
        if (cached) s.vars.remove("card.cachedOrbs");
        if (s.vars.has("card.returnReady")) {
            s.vars.remove("card.returnReady");
            // DiscardToHandAction calls applyPowers on the returned card
            // only. Other faces keep the values from the completed draw.
            if (s.vars.has("card.flurry")) {
                s.vars.remove("card.flurry");
                returnFromDiscard(c,FLURRY_OF_BLOWS);
            }
            if (s.vars.has("card.weave")) {
                s.vars.remove("card.weave");
                returnFromDiscard(c,WEAVE);
            }
        }
    }

    static void refreshCard(State s,Face f,boolean inHand) {
        int damage=f.damage,block=f.block,magic=f.magic;
        switch (f.kind) {
            case BODY_SLAM: damage=s.player.block; break;
            case BLIZZARD: damage=s.vars.get("card.Frost")*magic; break;
            case MIND_BLAST: damage=s.draw.n; break;
            case SHIV: damage=(f.upgraded?6:4)+s.player.power("Accuracy"); break;
            case THUNDER_STRIKE: magic=s.vars.get("card.Lightning"); break;
            case BRILLIANCE: magic=s.vars.get("card.mantra"); break;
            case GENETIC_ALGORITHM: case RITUAL_DAGGER: block=f.misc; break;
            case STACK: block=s.discard.n+(f.upgraded?3:0); break;
            case SPIRIT_SHIELD:
                if (f.priorRetainBlock!=0) s.edit(f.serial).priorRetainBlock=0;
                block=(s.hand.n-(inHand?1:0))*magic;
                break;
            case HALT: magic=block+6+4*f.upgrades; break;
            default: return;
        }
        if (damage!=f.damage || block!=f.block || magic!=f.magic) {
            Face h=s.edit(f.serial);
            h.damage=damage;
            h.block=block;
            h.magic=magic;
        }
    }

    public static boolean canPlay(Combat c,Face f,Unit target) {
        State s=c.s;
        if (!supports(f.kind)) return false;
        if (f.kind==GRAND_FINALE && s.draw.n>0) return false;
        if (f.kind==SECRET_TECHNIQUE && count(s,s.draw,Face.SKILL)==0) return false;
        if (f.kind==SECRET_WEAPON && count(s,s.draw,Face.ATTACK)==0) return false;
        if (f.kind==TACTICIAN || f.kind==REFLEX || f.kind==DEUS_EX_MACHINA) return false;
        if (f.kind==CLASH || f.kind==SIGNATURE_MOVE || s.played>=3) {
            for (int i=0;i<s.hand.n;i++) {
                Face h=s.card(s.hand.a[i]);
                if (s.played>=3 && h.kind==NORMALITY) return false;
                if (f.kind==CLASH && h.type!=Face.ATTACK) return false;
                if (f.kind==SIGNATURE_MOVE && h.type==Face.ATTACK && h.serial!=f.serial) return false;
            }
        }
        return true;
    }

    public static void beforePlay(Combat c,Face f,Unit target) {
        State s=c.s;
        Unit p=s.player;
        // Echo Form copies Stack's displayed block before the original
        // leaves the hand. Stack overrides applyPowers, but not the later
        // calculateCardDamage on an already queued duplicate.
        if (c.auto && s.vars.get("card.primed")!=f.serial &&
                !(f.kind==STACK && c.duplicate && f.uuid!=f.serial)) refreshCard(s,f,false);
        if (p.has("Rebound")) {
            if (f.type!=Face.POWER) s.vars.put("card.top",f.serial);
            p.reduce("Rebound",1);
        }
        if (f.type==Face.POWER) adjustCosts(s,FORCE_FIELD);
        int pain=0;
        for (int i=0;i<s.hand.n;i++) if (s.card(s.hand.a[i]).kind==PAIN) pain++;
        for (int i=0;i<pain && !s.ended;i++) c.loseHp(1);
    }

    public static void use(Combat c,Face f,Unit m) {
        Unit p=c.player();
        // UseCardAction registers listeners before the card's queued effects
        // have resolved. A newly granted After Image does not trigger itself.
        int image=p.power("After Image"),rage=f.type==Face.ATTACK?p.power("Rage"):0;
        int heat=f.type==Face.POWER?p.power("Heatsink"):0;
        int storm=f.type==Face.POWER?p.power("Storm"):0;
        int cuts=p.power("Thousand Cuts"),panache=0;
        if (p.has("Panache") && p.add("Panache",-1)==0) {
            p.set("Panache",5);
            panache=c.s.vars.get("card.panache");
        }
        int choke=m==null?0:m.power("Choked");
        if (f.kind<=WILD_STRIKE) CardIronclad.use(c,f,m);
        else if (f.kind<=WRAITH_FORM) CardSilent.use(c,f,m);
        else if (f.kind<=ZAP) CardDefect.use(c,f,m);
        else if (f.kind<=WREATH_OF_FLAME) CardWatcher.use(c,f,m);
        else CardColorless.use(c,f,m);
        // GainBlockAction survives clearPostCombatActions and can block
        // the killing attack's final Sharp Hide or Beat of Death.
        if (image>0) c.gainBlock(p,image);
        if (rage>0) c.gainBlock(p,rage);
        if (c.s.ended) return;
        if (heat>0) c.draw(heat);
        if (storm>0) CardDefect.channel(c,"Lightning",storm);
        if (panache>0) splash(c,panache);
        if (cuts>0 && !c.s.ended) splash(c,cuts);
        for (Unit enemy:c.s.enemies) if (enemy.alive() && enemy.has("Choked")) {
            int hp=enemy==m?choke:enemy.power("Choked");
            if (hp>0) c.hit(null,enemy,hp,Combat.HP_LOSS);
        }
    }

    // WhirlwindAction and SkewerAction append their hits behind
    // UseCardAction. Damage was fixed before Pen Nib was removed and
    // before Shuriken could grant Strength. Keep a value per target.
    private static final String[] X_DAMAGE={"card.x.0","card.x.1","card.x.2","card.x.3","card.x.4"};
    private static String xDamage(int i) { return i<X_DAMAGE.length?X_DAMAGE[i]:"card.x."+i; }

    static void queueX(Combat c,Unit target,int base,int hits) {
        if (hits<=0) return;
        State s=c.s;
        s.vars.put("card.x.hits",hits);
        if (target!=null) {
            s.vars.put("card.x.target",s.slot(target));
            s.vars.put(X_DAMAGE[0],c.damage(base,target));
        } else {
            s.vars.put("card.x.targets",s.enemies.length);
            for (int i=0;i<s.enemies.length;i++)
                s.vars.put(xDamage(i),c.damage(base,s.enemies[i]));
        }
    }

    static void resolveX(Combat c,Face f) {
        if (f.kind!=WHIRLWIND && f.kind!=SKEWER) return;
        State s=c.s;
        int hits=s.vars.get("card.x.hits");
        if (hits==0) return;
        s.vars.remove("card.x.hits");
        if (s.vars.has("card.x.target")) {
            Unit m=s.enemy(s.vars.get("card.x.target"));
            int damage=s.vars.get(X_DAMAGE[0]);
            s.vars.remove("card.x.target");
            s.vars.remove(X_DAMAGE[0]);
            for (int i=0;i<hits && !s.ended && m.alive();i++) c.hit(c.player(),m,damage,Combat.NORMAL);
            return;
        }
        int count=s.vars.get("card.x.targets");
        s.vars.remove("card.x.targets");
        for (int i=0;i<hits && !s.ended;i++) {
            boolean prior=c.area;
            c.area=true;
            try {
                for (int j=0;j<count && j<s.enemies.length;j++) {
                    Unit m=s.enemies[j];
                    if (m.alive()) c.hit(c.player(),m,s.vars.get(xDamage(j)),Combat.NORMAL);
                }
            } finally { c.area=prior; }
            c.finishArea();
        }
        for (int i=0;i<count;i++) s.vars.remove(xDamage(i));
    }

    public static void afterPlay(Combat c,Face f,Unit target) {
        // Tantrum is inserted randomly on cleanup, after its attacks and stance.
        if (f.kind==TANTRUM) c.s.vars.put("card.shuffleBack",f.serial);
        // A purged copy has no ordinary move-to-discard hand refresh.
        // Enemy power and block actions queued behind it still refresh
        // the display after (rather than before) the last channel.
        if (c.s.vars.has("card.cachedOrbs")) for (Unit m:c.s.enemies)
            if (m.alive() && (m.has("Slow") || m.vars.has("queued.block") || m.vars.has("queued.curl")
                    || m.vars.has("queued.flight") || target!=null && c.player().has("Surrounded"))) {
                c.s.vars.remove("card.cachedOrbs");
                break;
            }
    }

    /** The current card reaches its destination before the next member
     * of the native card queue starts resolving. */
    public static void afterCleanup(Combat c,Face f) {
        State s=c.s;
        flush(c);
        if (f.kind==OMNISCIENCE && s.vars.has("card.omniscience")) {
            int id=s.vars.get("card.omniscience");
            s.vars.remove("card.omniscience");
            CardWatcher.playCopies(c,id,f.magic);
        }
        if (f.kind==HAVOC && s.vars.has("card.havoc")) {
            int id=s.vars.get("card.havoc"),target=s.vars.get("card.havoc.target");
            s.vars.remove("card.havoc");
            s.vars.remove("card.havoc.target");
            c.playAuto(id,s.enemy(target),true,false);
        }
    }

    public static void onDraw(Combat c,Face f) {
        State s=c.s;
        s.vars.remove("card.cachedOrbs");
        s.vars.remove("card.cachedBody");
        // CorruptionPower.onCardDraw uses setCostForTurn. A later
        // upgrade may have restored a non-zero permanent cost since the
        // power first set every skill's combat cost to zero.
        if (f.type==Face.SKILL && f.turnCost>0 && s.player.has("Corruption"))
            s.edit(f.serial).turnCost=0;
        switch (f.kind) {
            case ENDLESS_AGONY:
                // triggerWhenDrawn creates the template before Confusion
                // rolls the new cost of the physical card that was drawn.
                s.vars.put("card.agony."+f.serial,s.copyCard(f.serial,false));
                break;
            case EVISCERATE: s.edit(f.serial).turnCost=Math.max(0,f.cost-s.discarded); break;
            // A forced end can discard the new card before the next
            // decision. Its last displayed damage travels with it.
            case BODY_SLAM: refreshCard(s,f,true); break;
            case VOID_CARD: c.energy(-1); break;
            default: break;
        }
        if (f.type==Face.STATUS || f.type==Face.CURSE) {
            Numbers powers=s.player.powers;
            for (int i=0;i<powers.n;i++) {
                String key=powers.keys[i];
                if (f.type==Face.STATUS && "Evolve".equals(key)) enqueueDraw(c,powers.values[i]);
                if ("Fire Breathing".equals(key)) enqueueDraw(c,-powers.values[i]);
            }
        }
    }

    public static void afterDrawBatch(Combat c,int start) {
        State s=c.s;
        // DrawCardAction fills its entire batch before triggerWhenDrawn's
        // addToTop actions resolve in reverse draw order.
        int[] ids=null;
        for (int i=s.drawn.n-1;i>=start;i--) {
            Face f=s.card(ids==null?s.drawn.a[i]:ids[i]);
            if (f.kind==ENDLESS_AGONY) {
                String key="card.agony."+f.serial;
                int copy=s.vars.get(key);
                s.vars.remove(key);
                if (c.player().has("MasterRealityPower")) s.upgrade(copy);
                c.addHand(copy);
            }
            if (f.kind==DEUS_EX_MACHINA) {
                if (ids==null) ids=s.drawn.array();
                c.exhaust(f.serial);
                make(c,MIRACLE,false,f.magic);
            }
        }
    }

    private static void enqueueDraw(Combat c,int effect) {
        int index=c.s.vars.add("card.drawQueue",1);
        c.s.vars.put("card.drawQueue."+index,effect);
        // Evolve's draw goes behind UseCardAction. The just-played card
        // can participate if the extra draw crosses a shuffle boundary.
        if (index==1 && c.current!=0) later(c,DRAW_BATCH);
    }

    public static void enqueueScry(Combat c) { enqueueDraw(c,0); }
    public static void enqueueAbacus(Combat c) { enqueueDraw(c,Integer.MIN_VALUE); }

    public static void afterDrawAction(Combat c) {
        if (c.current==0 && !c.turnDraw) resolveDrawQueue(c);
    }

    private static void resolveDrawQueue(Combat c) {
        Numbers vars=c.s.vars;
        if (!vars.has("card.drawQueue")) return;
        // A split DrawCardAction interleaves Evolve, Fire Breathing and
        // Melange at the shuffle boundary. Newly drawn statuses append
        // their triggers behind the remaining work, never recursively.
        boolean prior=c.drawing;
        c.drawing=true;
        try {
            for (int i=1;i<=vars.get("card.drawQueue");i++) {
                String key="card.drawQueue."+i;
                int effect=vars.get(key);
                vars.remove(key);
                if (c.s.ended) continue;
                if (effect>0) c.draw(effect);
                else if (effect==Integer.MIN_VALUE) c.gainBlock(c.player(),6);
                else if (effect<0) splash(c,-effect);
                else c.scry(3);
            }
            vars.remove("card.drawQueue");
        } finally { c.drawing=prior; }
    }

    public static void onDiscard(Combat c,Face f,boolean manual) {
        if (!manual) return;
        // The draw preceding a discard refreshed the hand while the
        // selected card was still in it, including Mind Blast's base damage.
        if (f.kind==MIND_BLAST) refreshCard(c.s,f,true);
        // moveToDiscardPile refreshes the remaining hand before the
        // next card moves. Scrape can discard several Stacks this way.
        if (c.current!=0) refresh(c);
        adjustCosts(c.s,EVISCERATE);
        if (f.kind==EVISCERATE) {
            // didDiscard visits all three piles. The card in flight then
            // clears turn-only modifiers as its Soul reaches the discard.
            Face moved=c.s.edit(f.serial);
            moved.flightCost=moved.flightCost==Integer.MIN_VALUE?moved.turnCost:Math.max(0,moved.flightCost-1);
            moved.turnCost=moved.cost;
        }
        if (f.kind==REFLEX) later(c,f.magic);
        if (f.kind==TACTICIAN) c.energy(f.magic);
    }

    public static void onExhaust(Combat c,Face f) {
        Unit p=c.player();
        // moveToExhaustPile refreshes the remaining non-retained hand
        // before the final discard. Spirit Shield counts those cards.
        if (c.endingDiscard && f.ethereal && c.s.hand.n>0) refresh(c);
        if (p.has("Feel No Pain")) {
            if (c.endingDiscard && f.ethereal) enqueueBranch(c,0);
            else later(c,-p.power("Feel No Pain"));
        }
        if (p.has("Dark Embrace")) {
            if (c.endingDiscard && f.ethereal) enqueueBranch(c,-p.power("Dark Embrace"));
            else later(c,p.power("Dark Embrace"));
        }
        if (f.kind==SENTINEL) c.energy(f.upgraded?3:2);
        if (f.kind==NECRONOMICURSE) later(c,0);
    }

    // End-of-turn exhaustion fires relics before powers for each card.
    // Positive serials are Dead Branch creations, negative amounts draws,
    // and zero is Feel No Pain's block after the remaining hand leaves.
    public static void enqueueBranch(Combat c,int serial) {
        int i=c.s.vars.add("card.exhaustQueue",1);
        c.s.vars.put("card.exhaustQueue."+i,serial);
    }

    public static void afterDiscard(Combat c) {
        int count=c.s.vars.get("card.exhaustQueue");
        if (count==0) return;
        c.s.vars.remove("card.exhaustQueue");
        for (int i=1;i<=count;i++) {
            String key="card.exhaustQueue."+i;
            int action=c.s.vars.get(key);
            c.s.vars.remove(key);
            if (action==0) c.gainBlock(c.player(),c.player().power("Feel No Pain"));
            else if (c.s.ended) continue;
            else if (action>0) c.addHand(action);
            else c.draw(-action);
        }
    }

    // triggerOnManualDiscard and triggerOnExhaust can queue work behind the
    // rest of the current card. In particular, Storm of Steel creates its
    // Shivs before Reflex draws, and Burning Pact draws before the curse returns.
    private static void later(Combat c,int effect) {
        if (c.current==0 && !c.gambling) { pending(c,effect); return; }
        int i=c.s.vars.add("card.pending",1);
        c.s.vars.put("card.pending."+i,effect);
    }

    static void queueReturn(Combat c,int serial) {
        later(c,RETURN_CARD);
        Numbers vars=c.s.vars;
        vars.put("card.return."+vars.get("card.pending"),serial);
    }

    // Dead Branch rolls during each exhaust, but MakeTempCardInHandAction
    // runs after Burning Pact's draw or Fiend Fire's remaining random picks.
    static void queueCreation(Combat c,int serial) {
        later(c,CREATE_CARD);
        Numbers vars=c.s.vars;
        vars.put("card.create."+vars.get("card.pending"),serial);
    }

    static void flush(Combat c) {
        Numbers vars=c.s.vars;
        if (!vars.has("card.pending")) return;
        for (int i=1;i<=vars.get("card.pending");i++) {
            String key="card.pending."+i;
            int effect=vars.get(key);
            vars.remove(key);
            if (effect==CREATE_CARD || effect==RETURN_CARD) {
                key=(effect==CREATE_CARD?"card.create.":"card.return.")+i;
                int id=vars.get(key);
                vars.remove(key);
                // A full hand sends a new card to discard. A returning
                // card must stay in its original discard slot instead.
                if (!c.s.ended && (effect==CREATE_CARD || c.s.hand.n<10 && c.s.discard.remove(id)))
                    c.addHand(id);
                continue;
            }
            // clearPostCombatActions retains block and Beat of Death's
            // DamageAction. Drain an abandoned draw queue without drawing.
            boolean block=effect<0 && effect>DEATH;
            if (!c.s.ended || effect==DRAW_BATCH || (block || effect==BEAT) && c.player().alive())
                pending(c,effect);
        }
        vars.remove("card.pending");
    }

    public static void enqueueTingsha(Combat c) { later(c,TINGSHA); }
    public static void enqueueBandages(Combat c) { later(c,-3); }
    public static void enqueueKite(Combat c) { later(c,KITE); }
    static void enqueueBeat(Combat c) { later(c,BEAT); }
    static boolean enqueueDeath(Combat c) {
        if (c.current==0 && !c.gambling) return false;
        later(c,DEATH);
        return true;
    }

    private static void pending(Combat c,int effect) {
        if (effect==RETURN_WEAVE) returnFromDiscard(c,WEAVE);
        else if (effect==RETURN_FLURRY) returnFromDiscard(c,FLURRY_OF_BLOWS);
        else if (effect==KITE) c.energy(1);
        else if (effect==BEAT) {
            // Powers and purged copies leave play without the later
            // discard hand refresh. Body Slam reads actual block on use.
            State s=c.s;
            if (c.current!=0 && (c.duplicate || s.card(c.current).type==Face.POWER) &&
                    s.player.block>0 && refreshBody(s)) s.vars.put("card.cachedBody",1);
            EnemyRules.beatOfDeath(c);
        }
        else if (effect==DEATH) c.applyDeath();
        else if (effect==DRAW_BATCH) resolveDrawQueue(c);
        else if (effect==TINGSHA || effect==JUGGERNAUT_HIT) {
            Unit m=c.randomEnemy();
            if (m!=null) c.hit(c.player(),m,effect==TINGSHA?3:c.player().power("Juggernaut"),Combat.THORNS);
        }
        else if (effect==0) make(c,NECRONOMICURSE,false,1);
        else if (effect>0) c.draw(effect);
        else c.gainBlock(c.player(),-effect);
    }

    public static void onMoveToDiscard(Combat c,Face f) {
        // End-turn discards are separate actions. The remaining cards see
        // the smaller hand and larger pile before the next one moves.
        if (c.current==0 && c.s.playerTurn) refresh(c);
    }

    public static void onShuffle(Combat c) {
        // No registered vanilla card has a shuffle listener. Relic hooks
        // are dispatched separately by Combat.
    }

    public static void onStance(Combat c,String old,String next) {
        Unit p=c.player();
        // Sharp Hide queues onUseCard, before the stance change. Beat of
        // Death queues onAfterUseCard, after the block was already queued.
        if (!c.s.ended && p.has("Controlled")) {
            boolean afterHit=false;
            if (c.current!=0 && c.s.card(c.current).type==Face.ATTACK)
                for (Unit m:c.s.enemies) if (m.has("Sharp Hide")) afterHit=true;
            if (afterHit) later(c,-p.power("Controlled"));
            else c.gainBlock(p,p.power("Controlled"));
        }
        // Rushdown queues behind UseCardAction. The played attack can be
        // shuffled and drawn, and a Flurry shuffled away is no longer
        // in the discard pile when DiscardToHandAction resolves.
        if ("Wrath".equals(next) && p.has("Adaptation")) later(c,p.power("Adaptation"));
        if (c.current==0 && (old.equals("Divinity") || c.s.vars.has("card.entering")))
            c.s.vars.put("card.flurry",1);
        else if (c.s.discard.n>0) later(c,RETURN_FLURRY);
    }

    public static void onScry(Combat c,int count) {
        if (c.player().has("Nirvana")) c.gainBlock(c.player(),c.player().power("Nirvana"));
        if (c.current!=0) later(c,RETURN_WEAVE);
        else if (c.player().has("WireheadingPower")) c.s.vars.put("card.weave",1);
        else returnFromDiscard(c,WEAVE);
    }

    public static void onChannel(Combat c,String orb) {
        // A purged automatic copy does not leave via moveToDiscardPile.
        // Its last channels therefore need not refresh the other cards
        // in hand. The next block (including an evoked Frost), draw or
        // power change refreshes them. A played Blizzard/Thunder Strike
        // always counts all channels independently of this display cache.
        State s=c.s;
        if (c.duplicate && !s.vars.has("card.cachedOrbs") &&
                (s.card(c.current).kind!=ZAP || s.orbCount==s.orbSlots)) {
            for (int i=0;i<s.hand.n;i++) {
                Face f=s.card(s.hand.a[i]);
                if (f.kind==BLIZZARD || f.kind==THUNDER_STRIKE) {
                    refreshCard(s,f,true);
                    s.vars.put("card.cachedOrbs",1);
                }
            }
        }
        if ("Lightning".equals(orb)) c.s.vars.add("card.Lightning",1);
        if ("Frost".equals(orb)) c.s.vars.add("card.Frost",1);
    }

    public static void onRetain(Combat c,Face f) {
        // End-of-turn cost reset precedes Establishment and the card's
        // onRetained action. Enlightenment's temporary discount expires.
        if (f.turnCost!=f.cost) c.s.edit(f.serial).turnCost=f.cost;
        int discount=c.player().power("EstablishmentPower");
        if (discount>0 && f.cost>0) reduceCost(c.s.edit(f.serial),discount);
        if (f.kind==SANDS_OF_TIME) reduceCost(c.s.edit(f.serial),1);
        if (f.kind==PERSEVERANCE) c.s.edit(f.serial).block+=f.magic;
        if (f.kind==WINDMILL_STRIKE) c.s.edit(f.serial).damage+=f.magic;
    }

    public static void onApply(Combat c,Unit u,String power,int amount) {
        if (c.duplicate) c.s.vars.remove("card.cachedOrbs");
        Unit p=c.player();
        if (u==p && "Accuracy".equals(power)) {
            State s=c.s;
            for (Pile pile:new Pile[]{s.hand,s.draw,s.discard,s.exhaust})
                for (int i=0;i<pile.n;i++) {
                    Face f=s.card(pile.a[i]);
                    if (f.kind==SHIV) s.edit(f.serial).damage=(f.upgraded?6:4)+u.power(power);
                }
        }
        // Sadistic checks the incoming power. Regaining Strength after
        // Shackled is a buff even if the resulting value is negative.
        if (u!=p && p.has("Sadistic") && !"Shackled".equals(power)
                && (c.isDebuff(power,amount) || u.vars.has("debuff."+power)))
            c.hit(p,u,p.power("Sadistic"),Combat.THORNS);
    }

    public static void onHit(Combat c,Unit source,Unit target,int lost,int type) {
        Unit p=c.player();
        if (target==p) {
            if (lost>0) {
                adjustCosts(c.s,BLOOD_FOR_BLOOD);
                if (source==p && p.has("Rupture")) c.apply(p,"Strength",p.power("Rupture"));
            }
            if (p.alive() && source!=null && source!=p && type==Combat.NORMAL) {
                if (p.has("Flame Barrier")) c.hit(p,source,p.power("Flame Barrier"),Combat.THORNS);
                if (lost>0 && p.has("StaticDischarge")) CardDefect.channel(c,"Lightning",p.power("StaticDischarge"));
            }
        } else if (source==p && type==Combat.NORMAL) {
            if (lost>0 && p.has("Envenom")) c.debuff(target,"Poison",p.power("Envenom"));
        }
    }

    private static boolean refreshBody(State s) {
        boolean found=false;
        for (int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if (f.kind==BODY_SLAM) {
                refreshCard(s,f,true);
                found=true;
            }
        }
        return found;
    }

    public static void onBlock(Combat c,int amount) {
        if (c.duplicate) c.s.vars.remove("card.cachedOrbs");
        c.s.vars.remove("card.cachedBody");
        // Block can be followed by a discard or exhaust in the same
        // play. Refresh before the card leaves the hand.
        refreshBody(c.s);
        Unit p=c.player();
        if (p.has("Juggernaut")) later(c,JUGGERNAUT_HIT);
        if (p.has("WaveOfTheHandPower")) allDebuff(c,"Weakened",p.power("WaveOfTheHandPower"));
    }

    public static void onDeath(Combat c,Unit target) {
        // Darklings and the first Awakened One form reach onDeath before
        // their revival. They also detonate while any other enemy is alive.
        if (target!=c.player() && target.hp<=0 && target.has("CorpseExplosionPower"))
            c.detonate(target,target.maxHp*target.power("CorpseExplosionPower"));
    }

    private static void adjustCosts(State s,int trigger) {
        adjust(s,s.hand,trigger);
        adjust(s,s.draw,trigger);
        adjust(s,s.discard,trigger);
    }

    private static void adjust(State s,Pile pile,int trigger) {
        for (int i=0;i<pile.n;i++) {
            Face f=s.card(pile.a[i]);
            if (f.kind==trigger) {
                if (trigger==EVISCERATE) {
                    Face h=s.edit(f.serial);
                    // Consecutive plays can visit the previous card before
                    // its Soul has landed. Preserve the actual in-flight
                    // discount, then reset it on arrival in the discard.
                    int n=s.playedThisTurn.n;
                    int last=n>0?s.card(s.playedThisTurn.top()).kind:0;
                    if (pile==s.discard && n>=2 && ((last==CALCULATED_GAMBLE || last==STORM_OF_STEEL)
                            && previousTransfer(s,i,f) ||
                            repeatedDiscard(s,i,f))) {
                        int moving=f.flightCost==Integer.MIN_VALUE?f.turnCost:f.flightCost;
                        h.flightCost=Math.max(0,moving-1);
                        h.turnCost=h.cost;
                    } else h.turnCost=Math.max(0,f.turnCost-1);
                }
                else changeCost(s.edit(f.serial),-1);
            } else if (trigger==BLOOD_FOR_BLOOD && f.kind==MASTERFUL_STAB) changeCost(s.edit(f.serial),1);
        }
    }

    // Discarding the entire hand opens no selection screen. There is
    // no pause between a manual discard at the end of the preceding
    // play and the next didDiscard callbacks, so that card's Soul can
    // still clear its turn cost on arrival. Restrict the check to the
    // contiguous cards just moved, never older cards in that pile.
    private static boolean previousTransfer(State s,int index,Face discarded) {
        Face source=s.card(s.playedThisTurn.a[s.playedThisTurn.n-2]);
        if (source.serial==discarded.serial) return true;
        if (discarded.flightCost==Integer.MIN_VALUE) return false;
        int count;
        switch (source.kind) {
            case PREPARED: case CONCENTRATE: count=source.magic; break;
            // An All-Out Attack random discard has already landed by
            // the next play. Only a manual selection can still be moving.
            case ACROBATICS: case DAGGER_THROW: case SURVIVOR: count=1; break;
            default: return false;
        }
        int before=s.discard.indexOf(source.serial)-index;
        return before>0 && before<=count;
    }

    // A duplicate Prepared normally waits for the preceding discard to
    // land before drawing. No Draw skips that wait, so the second forced
    // discard may still reach the first selection's in-flight cards.
    private static boolean repeatedDiscard(State s,int index,Face discarded) {
        if (discarded.flightCost==Integer.MIN_VALUE || !s.player.has("No Draw")) return false;
        Face current=s.card(s.playedThisTurn.top());
        if (!current.purge || current.kind!=PREPARED) return false;
        Face source=s.card(s.playedThisTurn.a[s.playedThisTurn.n-2]);
        int before=s.discard.indexOf(source.serial)-index;
        return source.uuid==current.uuid && before>0 && before<=source.magic;
    }

    public static void startTurn(Combat c) { CardTurns.start(c); }
    public static void afterDraw(Combat c) { CardTurns.afterDraw(c); }
    public static void endTurn(Combat c) { CardTurns.end(c,c.s.hand.array(),c.queueGeneration); }
}
