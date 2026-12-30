package sts1solver.fast.vanilla;

/** Turn boundaries follow the phases of GameActionManager. Only the
 * combat state crosses this boundary, never a game action queue. */
final class Round {
    private Round() {}
    private static void endTurnActions(Combat c) {
        State s=c.s;
        Unit p=s.player;
        EnemyRules.flush(c);
        if(s.ended) return;
        // The game queues the current hand's end-turn cards before
        // resolving the earlier relic, power and orb actions. Their
        // damage can clear that queue or draw unrelated new cards.
        int queue=c.queueGeneration;
        int[] hand=s.hand.array();
        // Pre-end-turn relics, powers and orbs queue their block reactions
        // (Juggernaut, Wave of the Hand) behind already-queued ordinary
        // actions (Nilry's Codex, orbs), but still ahead of cardQueue (Burn).
        c.deferring=true;
        try {
            ItemRules.endTurn(c);
            // These powers use atEndOfTurnPreEndTurnCards, before Burn
            // and the end-of-turn orb action are resolved. Their
            // GainBlockActions survive clearPostCombatActions even when
            // Stone Calendar already ended the fight.
            for(int i=0;i<p.powers.n;i++) {
                String key=p.powers.keys[i];
                if("Metallicize".equals(key) || "Plated Armor".equals(key))
                    c.gainBlock(p,p.powers.values[i]);
                else if("LikeWaterPower".equals(key) && "Calm".equals(s.stance))
                    c.gainBlock(p,p.powers.values[i]);
            }
            // TriggerEndOfTurnOrbsAction was queued ahead of any block
            // reactions (Juggernaut, Wave of the Hand), so it enqueues orb
            // passives behind those reactions and ahead of anything those
            // reactions enqueue (Gremlin Horn). Frost's GainBlockAction
            // survives clearPostCombatActions if Juggernaut ends combat.
            if(!s.ended && s.orbCount>0) {
                for(int i=0;i<s.orbCount;i++) if(!"Plasma".equals(s.orbs[i].id))
                    CardRules.enqueueOrbPassive(c,i);
                if(s.relic("Cables") && !"Plasma".equals(s.orbs[0].id))
                    CardRules.enqueueOrbPassive(c,0);
            }
        } finally {
            c.deferring=false;
        }
        CardRules.flush(c);
        c.flushDeaths();
        EnemyRules.flush(c);
        if(s.ended) return;
        // End-of-turn hand cards (Burn, Regret, Decay, Doubt, Shame, Pride)
        // run during GameActionManager.callEndOfTurnActions(), BEFORE
        // AbstractRoom.endTurn(). If they end combat (e.g. Burn -> Runic Cube
        // -> Fire Breathing), room.endTurn() never runs so Constricted never queues.
        CardTurns.endCards(c,hand,queue);
        CardRules.flush(c);
        c.flushDeaths();
        EnemyRules.flush(c);
        // Settle any delayed victory (e.g. Burn -> Runic Cube -> Fire Breathing
        // killing Reptomancer) before AbstractRoom.endTurn() queues room powers
        // such as Combust or Regen, while preserving multi-Burn losses inside endCards.
        if(!c.liveOrReviving()) c.finishQueue();
    }
    private static void roomEndTurn(Combat c,int beforeBlock) {
        State s=c.s;
        Unit p=s.player;
        // AbstractRoom.endTurn puts DiscardAtEndOfTurnAction behind
        // the power actions, but ahead of new actions those enqueue.
        // E.g. an Orb killed by Combust returns its Stasis card only
        // after retained cards are back and discard has finished.
        c.turnBatch=true;
        CardTurns.endPowers(c);
        if(s.ended) {
            c.turnBatch=false;
            EnemyRules.endPlayerTurn(c);
            return;
        }
        EnemyRules.endPlayerTurn(c);
        if(s.ended) { c.turnBatch=false; return; }
        endPlayerPowers(c);
        if(s.ended) { c.turnBatch=false; return; }
        // Removing an unused copy power refreshes the hand before
        // discarding. Otherwise the first discard only updates cards
        // still in hand, so Body Slam can retain its previous display.
        boolean removingCopies=p.has("Double Tap") || p.has("Burst") || p.has("Amplify");
        CardRules.refresh(c,p.block==beforeBlock && !removingCopies);
        discard(c);
    }
    static void end(Combat c) {
        State s=c.s;
        Unit p=s.player;
        int beforeBlock=p.block;
        endTurnActions(c);
        // A win in callEndOfTurnActions (e.g. Stone Calendar) skips
        // AbstractRoom.endTurn, so even half-dead Darklings never act.
        if(s.ended) return;
        roomEndTurn(c,beforeBlock);
        if(s.ended) {
            EnemyRules.remainingRevives(c,s.enemies,0);
            return;
        }
        s.playerTurn=false;
        p.remove("Entangled");
        p.remove("Burst");
        p.remove("Amplify");
        p.remove("Double Tap");
        // Corruption hands were reset before discard. Dark Embrace
        // draws from end-of-turn exhausts occur after that reset.
        if(!p.has("Corruption")) resetCost(s,s.hand);
        resetCost(s,s.discard);
        resetCost(s,s.draw);
        resetCost(s,s.exhaust);
        int draw=s.handSize+p.power("Draw")-(p.has("Draw Reduction")?1:0);
        boolean skip=s.vars.has("card.skipEnemies");
        if(skip) s.vars.remove("card.skipEnemies");
        else {
            enemyRound(c);
            if(s.ended) return;
            // The engine constructs DrawCardAction with the current hand
            // size before the end-of-round reductions in its queue resolve.
            draw=s.handSize+p.power("Draw")-(p.has("Draw Reduction")?1:0);
            roundTicks(s.player);
            p.reduce("DuplicationPower",1);
            s.player.remove("WaveOfTheHandPower");
        }
        start(c,draw,!skip);
    }
    private static void endPlayerPowers(Combat c) {
        Unit p=c.player();
        // NoDrawPower queues its removal before the discard action.
        // Dark Embrace can draw when Ethereal cards exhaust there.
        p.remove("No Draw");
        if(p.has("Ritual")) c.apply(p,"Strength",p.power("Ritual"));
        temporary(c,p,"Flex","Strength",-1);
        temporary(c,p,"DexLoss","Dexterity",-1);
        temporary(c,p,"Shackled","Strength",1);
    }
    private static void temporary(Combat c,Unit p,String pending,String power,int sign) {
        if(!p.has(pending)) return;
        int amount=p.power(pending);
        p.remove(pending);
        c.apply(p,p,power,amount*sign);
    }
    private static void resetCost(State s,Pile zone) {
        for(int i=0;i<zone.n;i++) {
            Face f=s.card(zone.a[i]);
            if(f.cost!=f.turnCost) s.edit(f.serial).turnCost=f.cost;
        }
    }
    private static void discard(Combat c) {
        c.endingDiscard=true;
        State s=c.s;
        Unit p=s.player;
        // AbstractRoom.endTurn resets the hand before the queued discard.
        // Confusion may have given a skill a positive combat cost although
        // Corruption made it free this turn. The first card to leave calls
        // onCardDrawOrDiscard on the remaining hand, not on itself.
        boolean refresh=p.has("Corruption");
        if(refresh) resetCost(s,s.hand);
        boolean keep=s.relic("Runic Pyramid") || p.has("Equilibrium");
        if(p.has("Equilibrium")) {
            // EquilibriumPower.atEndOfTurn marks every non-Ethereal card
            // in hand retained so Establishment discounts them.
            for(int i=0;i<s.hand.n;i++) {
                Face f=s.card(s.hand.a[i]);
                if(!f.ethereal && !f.retain) s.edit(f.serial).retain=true;
            }
        }
        if(!keep && p.power("Retain Cards")>0 && s.hand.n>0) {
            int[] picks=c.choose("HAND",s.hand.array(),0,Math.min(s.hand.n,p.power("Retain Cards")));
            // RetainCardsAction appends the chosen cards in click order,
            // after all cards left on the selection screen. Ethereal cards
            // are returned too, but do not acquire a retain flag.
            for(int serial:picks) {
                s.hand.remove(serial);
                s.hand.add(serial);
                if(!s.card(serial).ethereal) s.edit(serial).retain=true;
            }
        }
        // DiscardAtEndOfTurnAction temporarily moves retained cards to
        // limbo, discards the rightmost card first and restores the rest.
        int retained=s.limbo.n;
        for(int i=0;i<s.hand.n;) {
            Face f=s.card(s.hand.a[i]);
            if(f.retain || f.selfRetain) s.limbo.add(s.hand.take(i));
            else i++;
        }
        if(s.limbo.n>retained && s.hand.n>0) {
            // The first card to leave after the retained group can retain
            // the pre-limbo cache if no animation refreshed the hand.
            Face top=s.card(s.hand.top());
            int before=top.block;
            CardRules.refresh(c);
            if(!keep && top.kind==CardIndex.SPIRIT_SHIELD && before!=s.card(top.serial).block)
                s.edit(top.serial).priorRetainBlock=before;
        }
        for(int i=s.hand.n-1;i>=0;i--) {
            Face f=s.card(s.hand.a[i]);
            if(f.ethereal) {
                c.exhaust(f.serial);
                if(refresh) { c.refreshCorruption(); refresh=false; }
                s.edit(f.serial).fadedAt=s.turn;
            }
        }
        if(!keep) {
            int count=s.hand.n;
            for(int i=0;i<count && s.hand.n>0;i++) {
                c.discard(s.hand.top(),false);
                if(refresh) { c.refreshCorruption(); refresh=false; }
            }
        }
        while(s.limbo.n>retained) {
            int serial=s.limbo.take(retained);
            CardRules.onRetain(c,s.card(serial));
            if(s.card(serial).retain) s.edit(serial).retain=false;
            c.addHand(serial);
        }
        c.endingDiscard=false;
        c.turnBatch=false;
        // AbstractRoom.endTurn's trailing action appends MonsterStartTurnAction
        // behind everything already queued (Evolve, Fire Breathing, Ethereal
        // exhaust triggers, death payloads), so only pre-boundary items run now.
        if(s.vars.has("card.skipEnemies")) {
            c.settleQueue();
        } else {
            c.flushDeferred(c.deferredCount());
        }
    }
    private static void tick(Unit u,String id) {
        if(u.fresh.has(id)) u.fresh.remove(id);
        else u.reduce(id,1);
    }
    private static void roundTicks(Unit u) {
        tick(u,"Weakened"); tick(u,"Vulnerable"); tick(u,"Frail");
        tick(u,"NoBlockPower"); tick(u,"Draw Reduction");
        tick(u,"IntangiblePlayer"); tick(u,"Lockon");
        tick(u,"Double Damage");
        u.reduce("Equilibrium",1);
    }
    private static void enemyRound(Combat c) {
        State s=c.s;
        // Save the occupants. New monsters may be inserted before dead
        // enemies and are not in the original turn queue.
        Unit[] actors=s.enemies;
        for(int i=0;i<actors.length;i++) {
            Unit m=actors[i];
            if(!m.alive()) continue;
            if(!m.has("Barricade")) m.block=0;
            if(m.has("Invincible")) m.set("Invincible",m.vars.get("Invincible.max",m.power("Invincible")));
            m.remove("Choked");
            EnemyRules.startTurn(c,m);
            int poison=m.power("Poison");
            if(poison>0) c.defer(CardRules.DEFER_POISON,i,poison);
        }
        // MonsterStartTurnAction has removed old block and queued poison
        // behind everything already waiting in the queue. Transfers or other
        // death triggers caused by earlier hits or poison land behind it.
        CardRules.afterDrawAction(c);
        EnemyRules.flush(c);
        c.finishQueue();
        if(s.ended) { EnemyRules.remainingRevives(c,actors,0); return; }
        for(int i=0;i<actors.length;i++) {
            Unit m=actors[i];
            if(m.escaped || m.dead || !m.alive() && !m.halfDead) continue;
            if(m.skip) { m.skip=false; continue; }
            c.monsterStep();
            c.enemyActing=true;
            try { EnemyRules.act(c,m); }
            finally { c.enemyActing=false; }
            CardRules.afterDrawAction(c);
            EnemyRules.flush(c);
            c.finishQueue();
            if(s.ended) { EnemyRules.remainingRevives(c,actors,i+1); return; }
        }
        for(Unit m:s.enemies) if(m.alive() || m.halfDead) {
            EnemyRules.endTurn(c,m);
            if(!m.alive()) continue;
            c.gainBlock(m,m.power("Metallicize"));
            c.gainBlock(m,m.power("Plated Armor"));
            if(m.has("Regenerate")) c.heal(m,m.power("Regenerate"));
            if(m.has("Ritual")) {
                if(m.fresh.has("Ritual")) m.fresh.remove("Ritual");
                else c.apply(m,"Strength",m.power("Ritual"));
            }
            temporary(c,m,"Shackled","Strength",1);
            temporary(c,m,"Flex","Strength",-1);
            tick(m,"Intangible");
            roundTicks(m);
        }
        c.checkEnd();
    }
    private static void start(Combat c,int draw,boolean endOfRound) {
        State s=c.s;
        Unit p=s.player;
        s.playerTurn=true;
        s.turn++;
        s.stanceTurns++;
        s.played=s.attacks=s.skills=s.powers=0;
        s.discarded=0;
        s.playedThisTurn.clear();
        s.vars.remove("echo.used");
        s.vars.remove("damageReceivedThisTurn");
        if(!p.has("Barricade") && !p.has("Blur")) p.block=s.relic("Calipers")?Math.max(0,p.block-15):0;
        if(endOfRound) p.reduce("Blur",1);
        p.remove("Flame Barrier");
        // DivinityStance.atStartOfTurn queues ChangeStanceAction before
        // opening draw; Mental Fortress appends its GainBlockAction behind
        // opening draw and post-draw relics, like Next Turn Block's triggers.
        c.turnDraw=true;
        if("Divinity".equals(s.stance)) c.stance("Neutral");
        s.energy=(s.relic("Ice Cream")?s.energy:0)+s.recharge+p.power("Energized")+p.power("EnergizedBlue");
        p.remove("Energized"); p.remove("EnergizedBlue");
        if(p.has("Next Turn Block")) {
            c.gainBlock(p,p.power("Next Turn Block")); p.remove("Next Turn Block");
        }
        for(int i=0;i<s.orbCount;i++) if("Plasma".equals(s.orbs[i].id)) c.orbPassive(i);
        if(s.orbCount>0 && s.relic("Cables") && "Plasma".equals(s.orbs[0].id)) c.orbPassive(0);
        // The draw and post-draw relics are already queued when a
        // start-of-turn hit adds death rewards to the back of the queue.
        c.turnBatch=true;
        // ForesightPower.atStartOfTurn checks drawPile.isEmpty() during the
        // start-of-turn callback pass, before bottom-queued relic or power
        // actions (Mercury Hourglass, Blasphemy -> Puzzle/Cube) resolve, and
        // pushes EmptyDeckShuffleAction to the top of the action queue.
        boolean foresightShuffle=p.has("WireheadingPower") && s.draw.n==0;
        if(foresightShuffle) c.shuffle(true);
        ItemRules.startTurn(c);
        if(s.ended) {
            // Hourglass can clear the normal draw and ScryAction, but
            // Blasphemy already queued a DAMAGE action during callbacks.
            if(foresightShuffle) ItemRules.onShuffle(c,true);
            if(p.alive() && p.has("EndTurnDeath")) CardTurns.blasphemy(c);
            c.turnDraw=false;
            return;
        }
        CardRules.startTurn(c,foresightShuffle);
        if(s.ended) { c.turnDraw=false; return; }
        // Post-draw relics (Warped Tongs) run before post-draw powers
        // (DrawCardNextTurnPower / Predator, Brutality, Tools Of The Trade).
        // Bottom-queued reactions (Rushdown, Mayhem, opening Evolve) run after.
        c.draw(draw);
        if(s.ended) { c.turnDraw=false; return; }
        ItemRules.afterDraw(c);
        if(s.ended) { c.turnDraw=false; return; }
        if(p.has("Draw Card")) {
            int amount=p.power("Draw Card"); p.remove("Draw Card");
            c.draw(amount);
        }
        if(s.ended) { c.turnDraw=false; return; }
        CardRules.afterDraw(c);
        if(s.ended) { c.turnDraw=false; return; }
        c.turnDraw=false;
        c.finishTurnBatch();
        CardRules.afterDrawAction(c);
        if(s.ended) return;
        c.resolveImpulse();
        if(!s.ended) c.playQueuedCards();
        if(s.vars.has("card.weave") || s.vars.has("card.flurry"))
            s.vars.put("card.returnReady",1);
    }
}
