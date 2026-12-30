package sts1solver.fast.vanilla;

/** Turn boundaries follow the phases of GameActionManager. Only the
 * combat state crosses this boundary, never a game action queue. */
final class Round {
    private Round() {}
    private static void endEffects(Combat c) {
        State s=c.s;
        Unit p=s.player;
        int beforeBlock=p.block;
        EnemyRules.flush(c);
        if(s.ended) return;
        // The game queues the current hand's end-turn cards before
        // resolving the earlier relic, power and orb actions. Their
        // damage can clear that queue or draw unrelated new cards.
        int queue=c.queueGeneration;
        int[] hand=s.hand.array();
        ItemRules.endTurn(c);
        if(s.ended) return;
        // These powers use atEndOfTurnPreEndTurnCards, before Burn
        // and the end-of-turn orb action are resolved.
        c.gainBlock(p,p.power("Metallicize"));
        c.gainBlock(p,p.power("Plated Armor"));
        c.endTurnOrbs();
        if(s.ended) {
            // Constricted's DamageAction survives a last lightning kill.
            EnemyRules.endPlayerTurn(c);
            return;
        }
        // AbstractRoom.endTurn puts DiscardAtEndOfTurnAction behind
        // the power actions, but ahead of new actions those enqueue.
        // E.g. an Orb killed by Combust returns its Stasis card only
        // after retained cards are back and discard has finished.
        c.turnBatch=true;
        CardTurns.end(c,hand,queue);
        if(s.ended) return;
        EnemyRules.endPlayerTurn(c);
        if(s.ended) return;
        endPlayerPowers(c);
        if(s.ended) return;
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
        endEffects(c);
        if(s.ended) {
            // An end-of-turn Lightning kill still reaches queueMonsters.
            // An ordinary card kill never enters Round.end in the first place.
            EnemyRules.remainingRevives(c,s.enemies,0);
            return;
        }
        s.playerTurn=false;
        p.remove("Entangled");
        p.remove("Burst");
        p.remove("Amplify");
        p.remove("Double Tap");
        p.reduce("Double Damage",1);
        // Corruption hands were reset before discard. Dark Embrace
        // draws from end-of-turn exhausts occur after that reset.
        if(!p.has("Corruption")) resetCost(s,s.hand);
        resetCost(s,s.discard);
        resetCost(s,s.draw);
        resetCost(s,s.exhaust);
        int draw=s.handSize+p.power("Draw")-(p.has("Draw Reduction")?1:0);
        if(s.vars.has("card.skipEnemies")) s.vars.remove("card.skipEnemies");
        else {
            enemyRound(c);
            if(s.ended) return;
            // The engine constructs DrawCardAction with the current hand
            // size before the end-of-round reductions in its queue resolve.
            draw=s.handSize+p.power("Draw")-(p.has("Draw Reduction")?1:0);
            roundTicks(s.player);
            p.reduce("DuplicationPower",1);
            s.player.remove("WaveOfTheHandPower");
            s.player.remove("Flame Barrier");
        }
        start(c,draw);
    }
    private static void endPlayerPowers(Combat c) {
        Unit p=c.player();
        // NoDrawPower queues its removal before the discard action.
        // Dark Embrace can draw when Ethereal cards exhaust there.
        p.remove("No Draw");
        if(p.has("Ritual")) c.apply(p,"Strength",p.power("Ritual"));
        if(p.has("Regeneration")) {
            c.heal(p.power("Regeneration"));
            p.reduce("Regeneration",1);
        }
        temporary(c,p,"Flex","Strength",-1);
        temporary(c,p,"DexLoss","Dexterity",-1);
        temporary(c,p,"Shackled","Strength",1);
    }
    private static void temporary(Combat c,Unit p,String pending,String power,int sign) {
        if(!p.has(pending)) return;
        int amount=p.power(pending);
        p.remove(pending);
        c.apply(p,power,amount*sign);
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
        c.finishTurnBatch();
        if(s.vars.has("card.exhaustQueue")) {
            // The block and draw from Ethereal exhausts precede
            // MonsterStartTurnAction. Their own triggers (Juggernaut,
            // Fire Breathing, etc.) are appended behind that action.
            c.turnDraw=!s.vars.has("card.skipEnemies");
            CardRules.afterDiscard(c);
            c.turnDraw=false;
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
        u.reduce("Equilibrium",1);
    }
    private static void enemyRound(Combat c) {
        State s=c.s;
        // Save the occupants. New monsters may be inserted before dead
        // enemies and are not in the original turn queue.
        Unit[] actors=s.enemies;
        for(Unit m:actors) if(m.alive()) {
            if(!m.has("Barricade")) m.block=0;
            if(m.has("Invincible")) m.set("Invincible",m.vars.get("Invincible.max",m.power("Invincible")));
            m.remove("Choked");
            EnemyRules.startTurn(c,m);
        }
        // MonsterStartTurnAction has removed old block and queued poison.
        // The effects already waiting behind it resolve before poison.
        CardRules.afterDrawAction(c);
        if(s.ended) { EnemyRules.remainingRevives(c,actors,0); return; }
        c.poison(actors);
        EnemyRules.flush(c);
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
    private static void start(Combat c,int draw) {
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
        p.reduce("Blur",1);
        // The queued stance change resolves after losing last turn's
        // block. Mental Fortress grants block for this new turn.
        if("Divinity".equals(s.stance)) c.stance("Neutral");
        s.energy=(s.relic("Ice Cream")?s.energy:0)+s.recharge+p.power("Energized")+p.power("EnergizedBlue");
        p.remove("Energized"); p.remove("EnergizedBlue");
        // Block from Next Turn Block and Horn Cleat queues Juggernaut
        // behind the opening draw, including any split draw and shuffle.
        c.turnDraw=true;
        if(p.has("Next Turn Block")) {
            c.gainBlock(p,p.power("Next Turn Block")); p.remove("Next Turn Block");
        }
        for(int i=0;i<s.orbCount;i++) if("Plasma".equals(s.orbs[i].id)) c.orbPassive(i);
        if(s.orbCount>0 && s.relic("Cables") && "Plasma".equals(s.orbs[0].id)) c.orbPassive(0);
        // The draw and post-draw relics are already queued when a
        // start-of-turn hit adds death rewards to the back of the queue.
        c.turnBatch=true;
        ItemRules.startTurn(c);
        if(s.ended) return;
        CardRules.startTurn(c);
        if(s.ended) return;
        // Post-draw relic actions are already in the queue. A status
        // drawn now appends Evolve and Fire Breathing behind them.
        c.draw(draw);
        if(p.has("Draw Card")) {
            int amount=p.power("Draw Card"); p.remove("Draw Card");
            c.draw(amount);
        }
        ItemRules.afterDraw(c);
        c.finishTurnBatch();
        c.turnDraw=false;
        CardRules.afterDrawAction(c);
        if(s.ended) return;
        CardRules.afterDraw(c);
        c.resolveImpulse();
    }
}
