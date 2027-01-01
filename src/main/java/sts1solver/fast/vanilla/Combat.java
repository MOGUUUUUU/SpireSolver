package sts1solver.fast.vanilla;

import java.util.Arrays;
import java.util.Random;
import sts1solver.fast.CombatRng;

/**
 * A single numeric interpreter. Only State survives a decision. A failed
 * transition may have written to its scratch State and must be discarded.
 * In particular no game actions, callbacks, card objects or global RNGs
 * are needed to expand a branch.
 */
public final class Combat {
    public static final int NORMAL=0, THORNS=1, HP_LOSS=2, POISON=3;
    public final State s;
    public final Choices choices=new Choices();
    // These calls advance the real streams but cannot change the result
    // of this decision. Only the separate loop analysis uses the counts.
    int singletonShuffles,singletonTargets;
    // Installed only on the loop checker's private replay interpreter.
    interface PairOrder { void visit(Pile p); }
    PairOrder loopShuffles;
    public int current,x;
    public boolean auto,duplicate,drawing,endingDiscard,area,enemyActing,gambling;
    boolean deferring,holdDraw,batchExhaust;
    private boolean flushing,hasSnapStrength;
    private int snapStrength,lastAttacked;
    // Deferred action queue local to this Combat instance. Lazily allocated
    // and reset at each transition to avoid hot-path allocations.
    private int[] qKind,qArg1,qArg2,topKind,topArg;
    private int qHead,qTail,topSize;
    boolean hasPending() { return qHead<qTail; }
    boolean deferActive() {
        return current!=0 || gambling || deferring || turnDraw || turnBatch || holdDraw
                || batchExhaust || enemyActing || flushing || poisonBatch || orbBatch || area || flushingDeaths;
    }
    void defer(int kind,int arg1,int arg2) {
        if(qKind==null) {
            qKind=new int[16]; qArg1=new int[16]; qArg2=new int[16];
        } else if(qTail==qKind.length) {
            if(qHead>0) {
                int n=qTail-qHead;
                System.arraycopy(qKind,qHead,qKind,0,n);
                System.arraycopy(qArg1,qHead,qArg1,0,n);
                System.arraycopy(qArg2,qHead,qArg2,0,n);
                qHead=0; qTail=n;
            } else {
                int cap=qKind.length*2;
                qKind=Arrays.copyOf(qKind,cap);
                qArg1=Arrays.copyOf(qArg1,cap);
                qArg2=Arrays.copyOf(qArg2,cap);
            }
        }
        qKind[qTail]=kind; qArg1[qTail]=arg1; qArg2[qTail]=arg2;
        qTail++;
    }
    void pushTop(int kind,int arg) {
        if(topKind==null) { topKind=new int[8]; topArg=new int[8]; }
        else if(topSize==topKind.length) {
            topKind=Arrays.copyOf(topKind,topSize*2);
            topArg=Arrays.copyOf(topArg,topSize*2);
        }
        topKind[topSize]=kind; topArg[topSize++]=arg;
    }
    int deferredCount() { return qTail-qHead; }
    void flushDeferred() { flushDeferred(Integer.MAX_VALUE); }
    void flushDeferred(int count) {
        if(flushing || qHead>=qTail || count<=0) return;
        flushing=true;
        try {
            while(qHead<qTail && count-->0) {
                int i=qHead++;
                CardRules.runDeferred(this,qKind[i],qArg1[i],qArg2[i]);
            }
        } finally {
            if(qHead>=qTail) qHead=qTail=0;
            flushing=false;
        }
    }
    void flushTop() {
        while(topSize>0) {
            int i=--topSize;
            int kind=topKind[i],arg=topArg[i];
            if(kind==1) ItemRules.hitAshes(this);
            else if(kind==2 && !s.ended) energy(arg);
        }
    }
    void snapshotStrength() {
        snapStrength=player().power("Strength");
        hasSnapStrength=true;
    }
    boolean suspendSnapStrength() {
        boolean prev=hasSnapStrength;
        hasSnapStrength=false;
        return prev;
    }
    void restoreSnapStrength(boolean prev) { hasSnapStrength=prev; }
    // Player decisions plus automatic cards and monster actions. This
    // deliberately excludes individual damage ticks, callbacks and RNG.
    int kernelSteps;
    void monsterStep() { kernelSteps++; }
    private int depth,events;
    private boolean forceEnd;
    // A ClearCardQueueAction cancels pending automatic plays, including
    // untargeted copies. Plays queued afterwards belong to a new batch.
    int queueGeneration;
    void clearCardQueue() { queueGeneration++; firstAuto=lastAuto=null; }
    // PlayTopCardAction and Omniscience append to the card queue. Burst
    // and other immediate copies go in front of these entries.
    private static final class QueuedCard {
        final int serial,energy;
        final Unit target;
        final boolean randomTarget;
        QueuedCard next;
        QueuedCard(int serial,int energy,Unit target,boolean randomTarget) {
            this.serial=serial; this.energy=energy;
            this.target=target; this.randomTarget=randomTarget;
        }
    }
    private QueuedCard firstAuto,lastAuto,firstPending,lastPending;
    private boolean playingQueue;
    void queueAuto(int serial,Unit target,boolean randomTarget) {
        QueuedCard card=new QueuedCard(serial,s.energy,target,randomTarget);
        if(lastAuto==null) firstAuto=card;
        else lastAuto.next=card;
        lastAuto=card;
    }
    // OmniscienceAction appends NewQueueCardAction to the bottom of the
    // action queue, behind UseCardAction. Those entries arrive after any
    // callEndTurnEarlySequence triggered by UseCardAction (e.g. Time Warp).
    void queueAutoPending(int serial,Unit target,boolean randomTarget) {
        QueuedCard card=new QueuedCard(serial,s.energy,target,randomTarget);
        if(lastPending==null) firstPending=card;
        else lastPending.next=card;
        lastPending=card;
    }
    private void endTurnEarlyInternal() {
        queueGeneration++;
        QueuedCard card=firstAuto;
        firstAuto=lastAuto=null;
        while(card!=null) {
            CardRules.enqueueDisposeAuto(this,card.serial,s.card(card.serial).purge);
            card=card.next;
        }
    }
    void endTurnEarly() {
        if(s.ended) return;
        s.vars.put("card.end",1);
        endTurnEarlyInternal();
    }
    void playQueuedCards() {
        if(playingQueue) return;
        playingQueue=true;
        try {
            while(firstAuto!=null && !s.ended) {
                QueuedCard card=firstAuto;
                firstAuto=card.next;
                if(firstAuto==null) lastAuto=null;
                Unit target=card.randomTarget?randomEnemy():card.target;
                if(!card.randomTarget) s.vars.put("card.primed",card.serial);
                playAuto(card.serial,target,true,s.card(card.serial).purge,card.energy);
                s.vars.remove("card.primed");
            }
        } finally {
            firstAuto=lastAuto=firstPending=lastPending=null;
            playingQueue=false;
        }
    }
    private Unit[] deferredDeaths;
    boolean poisonBatch,turnBatch,turnDraw,vampireAttack,orbBatch,inkPending;
    private int deathCount,deathHead,scheduledDeaths;
    private boolean delayedFinish,flushingDeaths;
    private int reapAmount;
    // DamageAllEnemiesAction pushes onAttacked reactions onto the
    // front. Store only enemies with a nonzero reaction, in hit order.
    private Unit[] reactions;
    private int[] reactionAmounts,reactionKinds,areaDamage;
    private static final int THORN_HIT=1, RETURN_BLOCK=2, ENVENOM=3, SUICIDES=4;
    private int reactionCount;
    // Parallel to deferredDeaths. Null unit means a signed Stasis
    // serial. Nonnull unit means death hooks (0) or explosion damage.
    private int[] deathArgs;
    private int impulseCount,impulseFocus;
    private Orb[] impulseOrbs;
    private final Random order=new Random(0L);
    public static final class Invalid extends RuntimeException {
        private static final long serialVersionUID=1;
        Invalid(String message) { super(message,null,false,false); }
    }
    public Combat(State s) { this.s=s; }
    public void fail(String why) { throw new Invalid(why); }
    private void event() {
        if(++events>12000 || depth>80) fail("unsettled numeric action");
    }
    public Unit player() { return s.player; }
    public Unit target(int slot) { return s.enemy(slot); }
    public Unit randomEnemy() { return randomEnemy(s.cardRandom); }
    public Unit randomEnemy(CombatRng rng) {
        int n=s.live();
        if(n==0) return null;
        int slot=rng.random(n-1);
        if(n==1 && rng==s.cardRandom) singletonTargets++;
        if(rng==s.cardRandom) choices.enemyRoll();
        for(Unit m:s.enemies) if(m.alive() && slot--==0) return m;
        return null;
    }
    public int[] choose(String screen,int[] offered,int min,int max) {
        event();
        return choices.choose(this,screen,offered,min,max);
    }
    public int create(String id,boolean upgraded) {
        int serial=s.create(id,upgraded);
        CardRules.generated(this,serial);
        if(player().has("MasterRealityPower")) s.upgrade(serial);
        return serial;
    }
    /** Stance potion and similar choices exist outside CardLibrary. */
    public int option(String id) {
        if(CardIndex.kind(id)!=0) return create(id,false);
        Face f=new Face(); f.id=f.name=id; f.kind=-1; f.cost=f.turnCost=-2;
        return s.register(f);
    }
    public void kill(Unit target) {
        if(target==null || !target.alive()) return;
        target.hp=0;
        EnemyRules.onDeath(this,target,player());
        if(target.hp<=0 && !target.halfDead) target.dead=true;
        if(target.dead) {
            CardRules.onDeath(this,target);
            deathItems(target);
            EnemyRules.afterDeath(this,target);
        }
        checkEnd();
    }
    public void forceEnd() {
        if(s.ended) return;
        forceEnd=true;
        endTurnEarlyInternal();
    }
    public void energy(int n) { s.energy=Math.max(0,s.energy+n); }
    void gainGold(int n,GrowthPolicy.Source source,boolean plus) {
        int before=s.gold;
        gainGold(n);
        if(s.gold>before) s.award(source,plus);
    }
    public void gainGold(int n) {
        if(n<=0 || s.relic("Ectoplasm")) return;
        int amount=Math.min(n,99999-s.gold);
        if(amount<=0) return;
        s.gold+=amount;
        ItemRules.onGold(this,amount);
    }
    // VampireDamageAllEnemiesAction queues its HealAction at the
    // bottom, after Sharp Hide and Beat of Death. Capture the amount
    // now and apply it only after the card has actually left play.
    public void reap(int amount) { reapAmount+=amount; }
    public int heal(int amount) { return heal(player(),amount); }
    public int heal(Unit u,int amount) {
        if(amount<0 || u==null || u.dead || u.escaped || u.halfDead) return 0;
        if(u==player()) amount=ItemRules.modifyHeal(this,amount);
        int gained=Math.max(0,Math.min(amount,u.maxHp-u.hp));
        u.hp+=gained;
        if(u==player()) ItemRules.afterHeal(this);
        return gained;
    }
    public void maxHp(int amount) {
        Unit p=player();
        p.maxHp=Math.max(1,p.maxHp+amount);
        if(amount>0) heal(amount);
        else p.hp=Math.min(p.hp,p.maxHp);
    }

    public int damage(int base,Unit m) { return damage(base,m,1); }
    private int damage(int base,Unit m,int mult) {
        Unit p=player();
        Face f=s.card(current);
        float value=f==null?base:ItemRules.modifyDamage(this,f,base);
        int strength=hasSnapStrength?snapStrength:p.power("Strength");
        value+=mult*strength+p.power("Vigor");
        if(p.has("Weakened")) value*=.75f;
        if(p.has("Pen Nib")) value*=2;
        if(p.has("Double Damage")) value*=2;
        if("Wrath".equals(s.stance)) value*=2;
        else if("Divinity".equals(s.stance)) value*=3;
        if(m!=null) {
            if(m.has("Vulnerable")) value*=s.relic("Paper Frog")?1.75f:1.5f;
            if(m.has("Slow")) value*=1f+.1f*m.power("Slow");
            if(m.has("Flight")) value*=.5f;
            if(m.has("Intangible") || m.has("IntangiblePlayer")) value=Math.min(value,1f);
        }
        return Math.max(0,(int)value);
    }
    public int incoming(Unit m,int base) {
        float value=base+m.power("Strength");
        if(m.has("Weakened")) value*=s.relic("Paper Crane")?.6f:.75f;
        if(player().has("Vulnerable")) value*=s.relic("Odd Mushroom")?1.25f:1.5f;
        if("Wrath".equals(s.stance)) value*=2;
        if(player().has("IntangiblePlayer")) value=Math.min(value,1f);
        // DamageInfo.output is rounded before monster.applyBackAttack.
        return Math.max(0,(int)EnemyRules.surrounded(this,m,(int)value));
    }
    public int attack(Unit m,int base) { return attack(m,base,1); }
    public int attack(Unit m,int base,int strengthMultiplier) {
        return m==null?0:hit(player(),m,damage(base,m,strengthMultiplier),NORMAL);
    }
    public int attackAll(int base) {
        boolean previous=area;
        area=true;
        int loss=0;
        try { for(Unit m:s.enemies) if(m.alive()) loss+=attack(m,base); }
        finally { area=previous; }
        finishArea();
        return loss;
    }
    /** Multiple DamageAllEnemiesActions sharing the card's pre-computed
     * multiDamage array (e.g. Dagger Spray), before Hand Drill resolves. */
    public int attackAllTimes(int base,int times) {
        int n=s.enemies.length;
        int[] dmg=areaDamage;
        if(dmg==null || dmg.length<n) dmg=areaDamage=new int[n];
        for(int i=0;i<n;i++) dmg[i]=s.enemies[i].alive()?damage(base,s.enemies[i]):0;
        int loss=0;
        for(int t=0;t<times && !s.ended;t++) {
            boolean previous=area;
            area=true;
            try { for(int i=0;i<n;i++) if(s.enemies[i].alive()) loss+=hit(player(),s.enemies[i],dmg[i],NORMAL); }
            finally { area=previous; }
            finishArea();
        }
        return loss;
    }
    /** One DamageAllEnemiesAction with fixed damage, e.g. Explosive
     * Potion, Stone Calendar, Charon's Ashes or a Corpse Explosion. */
    public void hitAll(Unit source,int amount,int type) {
        boolean previous=area;
        area=true;
        try { for(Unit m:s.enemies) if(m.alive()) hit(source,m,amount,type); }
        finally { area=previous; }
        finishArea();
    }
    void clearPostCombat() {
        inkPending=false;
        int write=qHead;
        int dRead=deathHead,dWrite=deathHead;
        for(int i=qHead;i<qTail;i++) {
            int kind=qKind[i];
            if(kind==CardRules.DEFER_DEATH) {
                Unit u=deferredDeaths[dRead];
                int arg=deathArgs[dRead++];
                if(u!=null && arg>0) {
                    qKind[write]=kind; qArg1[write]=qArg1[i]; qArg2[write]=qArg2[i];
                    write++;
                    deferredDeaths[dWrite]=u; deathArgs[dWrite++]=arg;
                } else if(scheduledDeaths>0) scheduledDeaths--;
            } else if(CardRules.survivesPostCombat(kind)) {
                qKind[write]=kind; qArg1[write]=qArg1[i]; qArg2[write]=qArg2[i];
                write++;
            }
        }
        qTail=write;
        while(dRead<deathCount) {
            deferredDeaths[dWrite]=deferredDeaths[dRead];
            deathArgs[dWrite++]=deathArgs[dRead++];
        }
        if(dWrite<deathCount) Arrays.fill(deferredDeaths,dWrite,deathCount,null);
        deathCount=dWrite;
        if(qHead>=qTail) qHead=qTail=0;
        if(deathHead>=deathCount) deathHead=deathCount=scheduledDeaths=0;
    }
    void settleQueue() {
        while(!deferActive() && (hasPending() || deathCount>0)) {
            flushDeferred();
            flushDeaths();
        }
        if(!deferActive() && delayedFinish) finishQueue();
    }
    void finishArea() {
        if(area) return;
        if(!liveOrReviving()) clearPostCombat();
        if(reactionCount>0) resolveReactions();
        EnemyRules.endArea(this);
        settleQueue();
    }
    public int enemyAttack(Unit m,int base) {
        if(!m.alive() || !player().alive()) return 0;
        return hit(m,player(),incoming(m,base),NORMAL);
    }
    /** VampireDamageAction pushes HealAction on top of any retaliation
     * actions (Thorns, Flame Barrier, Static Discharge) queued by damage(). */
    public int enemyVampireAttack(Unit m,int base) {
        if(!m.alive() || !player().alive()) return 0;
        vampireAttack=true;
        int lost;
        try { lost=hit(m,player(),incoming(m,base),NORMAL); }
        finally { vampireAttack=false; }
        if(lost>0 && player().alive()) heal(m,lost);
        if(player().alive()) {
            Unit p=player();
            // onAttacked callbacks push retaliation actions via addToTop, so
            // they resolve in reverse power acquisition order after healing.
            for(int i=p.powers.n-1;i>=0 && p.alive() && !s.ended;i--) {
                String key=p.powers.keys[i];
                int val=p.powers.values[i];
                if(val<=0) continue;
                if("Thorns".equals(key) || "Flame Barrier".equals(key)) {
                    if(m.alive()) hit(p,m,val,THORNS);
                } else if("StaticDischarge".equals(key) && lastAttacked>0) {
                    CardDefect.channel(this,"Lightning",val);
                }
            }
        }
        return lost;
    }
    public int loseHp(int amount) { return hit(player(),player(),amount,HP_LOSS); }
    public void block(int base) { gainBlock(player(),blockAmount(base)); }
    public int blockAmount(int base) {
        if(player().has("NoBlockPower")) return 0;
        float n=base+player().power("Dexterity");
        if(player().has("Frail")) n*=.75f;
        return Math.max(0,(int)n);
    }
    public void gainBlock(Unit u,int amount) {
        if(amount<=0 || u==null || !u.alive()) return;
        event();
        u.block=Math.min(999,u.block+amount);
        if(u==player()) {
            CardRules.onBlock(this,amount);
            ItemRules.onBlock(this,amount);
        }
    }
    public int hit(Unit source,Unit u,int amount,int type) {
        if(u==null || !u.alive()) return 0;
        event();
        boolean self=u==player();
        amount=Math.max(0,amount);
        if(u.has("IntangiblePlayer") || u.has("Intangible")) amount=Math.min(amount,1);
        if(type!=HP_LOSS && type!=POISON && u.block>0) {
            int prevented=Math.min(amount,u.block);
            u.block-=prevented; amount-=prevented;
            if(u.block==0 && !self) ItemRules.onBreak(this,u);
        }
        int attacked=0;
        if(self) {
            if(amount>0 && u.has("Buffer")) {
                u.reduce("Buffer",1); amount=0;
            }
            // AbstractPlayer.damage runs powers.onAttacked (Static Discharge)
            // after Buffer and before relics.onLoseHpLast (Tungsten Rod).
            attacked=lastAttacked=amount;
            amount=ItemRules.modifyHit(this,source,u,amount,type);
        } else {
            amount=ItemRules.modifyHit(this,source,u,amount,type);
            amount=EnemyRules.onDamage(this,u,source,amount,type);
            if(amount>0 && u.has("Buffer")) {
                u.reduce("Buffer",1); amount=0;
            }
        }
        if(amount>0 && u.has("Invincible")) {
            amount=Math.min(amount,u.power("Invincible"));
            u.add("Invincible",-amount);
        }
        if(amount>0 && type==NORMAL && source!=null && source!=u) u.reduce("Plated Armor",1);
        int lost=Math.min(Math.max(0,amount),u.hp);
        u.hp-=lost;
        if(self && lost>0) {
            s.vars.add("damageReceivedThisTurn",amount);
            s.vars.add("damageReceivedThisCombat",amount);
            s.vars.add("damagedThisCombat",1);
        }
        // Player.damage revives before queued reactions (Rupture,
        // Self-Forming Clay, Cube...) resolve. They see a live recipient.
        if(self && u.hp<=0 && !u.dead && !ItemRules.revive(this)) {
            // After a failed revival the player loses any remaining
            // block too, including when HP loss bypassed it completely.
            u.block=0; u.dead=true; s.ended=true;
        }
        CardRules.onHit(this,source,u,lost,attacked,type);
        // AbstractPlayer.damage invokes info.owner.powers.onInflictDamage
        // (Painful Stabs) before player.relics.wasHPLost (Runic Cube), so
        // the Wound queues ahead of any Evolve draw triggered by the Cube.
        if(self && lost>0 && type==NORMAL && source!=null && source!=u)
            EnemyRules.afterEnemyAttack(this,source,lost);
        ItemRules.onHit(this,source,u,lost,type);
        if(!self) EnemyRules.afterDamage(this,u,source,lost,type);
        if(type==NORMAL && source!=null && source!=u && source.alive()) {
            if(self) {
                if(!vampireAttack && u.alive() && u.power("Thorns")>0) hit(u,source,u.power("Thorns"),THORNS);
            } else if(source==player()) {
                int thorns=u.power("Thorns"),block=u.power("BlockReturnPower");
                if(thorns>0 || block>0) {
                    // The most recently added of the two powers resolves
                    // first. Record both before death clears any powers.
                    boolean blockFirst=block>0 && thorns>0 &&
                            u.powers.indexOf("BlockReturnPower")<u.powers.indexOf("Thorns");
                    if(blockFirst) react(RETURN_BLOCK,u,block);
                    if(thorns>0) react(THORN_HIT,u,thorns);
                    if(!blockFirst && block>0) react(RETURN_BLOCK,u,block);
                    if(!area && (current==0 || s.card(current).kind!=CardIndex.WALLOP)) resolveReactions();
                }
            }
        }
        if(!self && u.hp<=0 && !u.dead && !u.halfDead) {
            EnemyRules.onDeath(this,u,source);
            // AbstractMonster.damage drops any remaining block after die().
            // Lethal Mark or poison can bypass it without breaking it.
            u.block=0;
            if(u.hp<=0 && !u.halfDead) u.dead=true;
            if(u.dead) {
                CardRules.onDeath(this,u);
                deathItems(u);
                EnemyRules.afterDeath(this,u);
            }
            checkEnd();
        }
        return lost;
    }
    // Envenom and leader death both push actions to the top. Keep their
    // positions relative to hits on either side of the leader in an AoE.
    void envenom(Unit target,int amount) {
        if(area) react(ENVENOM,target,amount);
        else if(target.alive()) debuff(target,"Poison",amount);
    }
    void queueSuicides() { react(SUICIDES,null,0); }
    private void react(int kind,Unit target,int amount) {
        if(reactions==null) {
            reactions=new Unit[8]; reactionAmounts=new int[8]; reactionKinds=new int[8];
        } else if(reactionCount==reactions.length) {
            reactionKinds=Arrays.copyOf(reactionKinds,reactionCount*2);
            reactions=Arrays.copyOf(reactions,reactionCount*2);
            reactionAmounts=Arrays.copyOf(reactionAmounts,reactionCount*2);
        }
        reactionKinds[reactionCount]=kind;
        reactions[reactionCount]=target;
        reactionAmounts[reactionCount++]=amount;
    }
    private void resolveReactions() {
        while(reactionCount>0) {
            int i=--reactionCount,amount=reactionAmounts[i];
            Unit from=reactions[i];
            reactions[i]=null;
            switch(reactionKinds[i]) {
                case RETURN_BLOCK: gainBlock(player(),amount); break;
                case THORN_HIT: hit(from,player(),amount,THORNS); break;
                case ENVENOM:
                    if(from.alive()) debuff(from,"Poison",amount);
                    break;
                case SUICIDES:
                    EnemyRules.suicideMinions(this);
                    checkEnd();
                    break;
            }
        }
    }
    void wallop(Unit target,int damage) {
        // Wallop pushes its block after the hit, ahead of any Thorns.
        gainBlock(player(),attack(target,damage));
        if(reactionCount>0) resolveReactions();
    }
    private void queueDeath(Unit u,int value) {
        if(deferredDeaths==null) {
            deferredDeaths=new Unit[4]; deathArgs=new int[4];
        }
        if(deathCount==deferredDeaths.length) {
            deferredDeaths=Arrays.copyOf(deferredDeaths,deathCount*2);
            deathArgs=Arrays.copyOf(deathArgs,deathCount*2);
        }
        deferredDeaths[deathCount]=u;
        deathArgs[deathCount++]=value;
        // Actions created between a discard and a kill (e.g. Dark
        // Embrace on Sever Soul) must precede a Stasis return. Keep
        // the payload here and give it a position in the card queue.
        if(CardRules.enqueueDeath(this)) scheduledDeaths++;
    }
    private boolean deferDeath() {
        return poisonBatch || turnBatch || area || current!=0 || flushingDeaths || orbBatch
                || batchExhaust || deferring || flushing || holdDraw || gambling || enemyActing;
    }
    void detonate(Unit u,int amount) {
        if(deferDeath()) queueDeath(u,amount);
        else hitAll(player(),amount,THORNS);
    }
    boolean liveOrReviving() {
        if(s.live()>0) return true;
        for(Unit e:s.enemies) if(e.halfDead && !e.dead && !e.escaped) return true;
        return false;
    }
    void deathItems(Unit u) {
        if(deferDeath() && (s.relic("Gremlin Horn") || s.relic("The Specimen"))) {
            // GremlinHorn.onMonsterDeath tests areMonstersBasicallyDead and
            // TheSpecimen captures the victim's Poison amount synchronously
            // inside AbstractMonster.die(), then appends its action at bottom.
            boolean live=liveOrReviving();
            int poison=u.power("Poison");
            for(int i=0;i<s.relics.n;i++) switch(ItemIndex.relic(s.relics.keys[i])) {
                case GREMLIN_HORN:
                    if(u.hp==0 && live) CardRules.enqueueGremlinHorn(this);
                    break;
                case THE_SPECIMEN:
                    if(poison>0) CardRules.enqueueSpecimen(this,poison);
                    break;
                default: break;
            }
        } else ItemRules.onDeath(this,u);
    }
    // Stasis chooses its destination at death, but the new instance
    // arrives behind any draw actions already in the queue. The same
    // UUID may occur more than once. Keep physical identities distinct.
    void returnFromStasis(int serial) {
        queueDeath(null,s.hand.n<10?serial:-serial);
        if(!deferDeath()) flushDeaths();
    }
    // Minions are still alive when DamageAction checks for victory.
    // Queued draws (including shuffles) or the attacker's RollMoveAction
    // on retaliation survive the subsequent SuicideActions.
    void finishAfterQueue() {
        if(current!=0 || enemyActing || deferring || flushing || poisonBatch || turnBatch || hasPending())
            delayedFinish=true;
    }
    void finishQueue() {
        delayedFinish=false;
        checkEnd();
    }
    private void upgradeStasis(int serial) {
        Face f=s.card(serial);
        if(player().has("MasterRealityPower") && f.type!=Face.CURSE && f.type!=Face.STATUS
                && CardIndex.canUpgrade(f)) s.upgrade(serial);
    }

    // Resolve exactly one action. A detonation may enqueue other deaths
    // behind draws and block that are already waiting in the card queue.
    void applyDeath() {
        if(deathHead>=deathCount) fail("missing queued death");
        if(scheduledDeaths>0) scheduledDeaths--;
        int i=deathHead++,arg=deathArgs[i];
        Unit u=deferredDeaths[i];
        deferredDeaths[i]=null;
        if(u==null) {
            int copy=s.copyCard(Math.abs(arg),true);
            if(arg>0) {
                // MakeTempCardInHandAction upgrades once in its constructor
                // and ShowCardAndAddToHandEffect upgrades a second time on
                // resolution. When the hand has filled in the meantime,
                // ShowCardAndAddToDiscardEffect(card, x, y) upgrades only a
                // visual copy and inserts the single-upgraded card into discard.
                upgradeStasis(copy);
                if(s.hand.n<10) {
                    upgradeStasis(copy);
                    addCreatedHand(copy);
                } else addDiscard(copy);
            } else {
                // MakeTempCardInDiscardAction(card, true) skips its constructor
                // upgrade; ShowCardAndAddToDiscardEffect(card) upgrades once.
                upgradeStasis(copy);
                addDiscard(copy);
            }
        } else if(arg>0) hitAll(player(),arg,THORNS);
        else ItemRules.onDeath(this,u);
    }
    // Non-card actions (including poison and orbs) run as a batch.
    void finishTurnBatch() {
        turnBatch=false;
        settleQueue();
    }
    void flushDeaths() {
        if(deathCount==0 || poisonBatch || turnBatch || orbBatch || flushingDeaths
                || scheduledDeaths!=0 && !s.ended) return;
        flushingDeaths=true;
        try {
            while(deathHead<deathCount && !s.ended) applyDeath();
        } finally {
            Arrays.fill(deferredDeaths,deathHead,deathCount,null);
            deathCount=deathHead=scheduledDeaths=0;
            flushingDeaths=false;
        }
    }

    /** MonsterGroup queues the whole poison batch before the first loss
     * resolves. Horn and Specimen enqueue their rewards behind that batch,
     * so a newly infected survivor does not immediately tick. */
    void poison(Unit[] actors) {
        int count=0;
        for(Unit actor:actors) if(actor.alive() && actor.power("Poison")>0) count++;
        if(count==0) return;
        int[] damage=new int[actors.length];
        for(int i=0;i<actors.length;i++) damage[i]=actors[i].power("Poison");
        poisonBatch=true;
        try {
            for(int i=0;i<actors.length && !s.ended;i++) {
                Unit m=actors[i];
                if(damage[i]<=0 || !m.alive()) continue;
                hit(player(),m,damage[i],POISON);
                if(m.alive()) m.reduce("Poison",1);
            }
        } finally { poisonBatch=false; }
        settleQueue();
    }

    // A queued finish still permits draws. Actions that explicitly test
    // isBattleEnding / areMonstersBasicallyDead must skip their selection.
    boolean battleEnding() { return s.ended || delayedFinish; }
    void checkEnd() {
        if(s.ended || delayedFinish || s.enemies.length==0) return;
        for(Unit m:s.enemies) if(m.alive() || m.halfDead && !m.dead && !m.escaped) return;
        s.ended=true;
    }
    private static boolean negative(String id,int amount) {
        switch(id) {
            case "Strength": case "Dexterity": case "Focus":return amount<0;
            case "Weakened": case "Vulnerable": case "Frail": case "Entangled":
            case "Poison": case "No Draw": case "NoBlockPower": case "Draw Reduction":
            case "Flex": case "DexLoss": case "LoseDexterity": case "Wraith Form v2":
            case "Bias": case "Confusion": case "Constricted": case "Choked":
            case "CorpseExplosionPower": case "Lockon": case "BlockReturnPower":
            case "PathToVictoryPower": case "Hex":
            case "Slow": return true;
            default:return false;
        }
    }
    public boolean isDebuff(String id,int amount) { return negative(id,amount); }
    public boolean isDebuff(Unit u,String id) {
        return negative(id,u.power(id)) || u.vars.has("debuff."+id);
    }
    public void cleanse(Unit u) {
        for(int i=u.powers.n-1;i>=0;i--) {
            String id=u.powers.keys[i];
            if(isDebuff(u,id)) remove(u,id);
        }
    }
    public void remove(Unit u,String id) {
        u.remove(id);
        u.vars.remove("debuff."+id);
        if("Mantra".equals(id)) s.mantra=0;
    }
    public boolean apply(Unit u,String id,int amount) { return apply(player(),u,id,amount,negative(id,amount)); }
    public boolean apply(Unit source,Unit u,String id,int amount) { return apply(source,u,id,amount,negative(id,amount)); }
    public boolean debuff(Unit u,String id,int amount) { return apply(player(),u,id,amount,true); }
    public boolean debuff(Unit source,Unit u,String id,int amount) { return apply(source,u,id,amount,true); }
    private boolean apply(Unit source,Unit u,String id,int amount,boolean bad) {
        if(u==null || !u.alive() || amount==0 || !player().alive()) return false;
        event();
        amount=ItemRules.modifyPower(this,u,id,amount);
        if(amount==0) return false;
        if(bad && u.has("Artifact")) {
            u.reduce("Artifact",1);
            return false;
        }
        boolean present=u.has(id),removed=false;
        int value=u.power(id)+amount;
        switch(id) {
            case "Strength": case "Dexterity": case "Focus":
                value=Math.max(-999,Math.min(999,value));
                if(value==0) { remove(u,id); removed=true; }
                break;
            case "Vulnerable": case "Weakened": case "Frail": case "Draw Reduction":
            case "Double Damage":
                if(!present && !s.playerTurn && u==player()) u.fresh.put(id,1);
                break;
            case "Intangible": case "Ritual": if(!present && !s.playerTurn) u.fresh.put(id,1); break;
            case "Mantra":
                s.vars.add("card.mantra",amount);
                s.mantra=value;
                if(value>=10) {
                    value-=10;
                    if(value==0) remove(u,id);
                    else { s.mantra=value; u.set(id,value); }
                    stance("Divinity"); return true;
                }
                break;
            case "Corruption": case "Barricade": case "Electro": case "No Draw":
            case "Confusion": case "MasterRealityPower": if(present) return false; break;
            default: break;
        }
        if(!removed) {
            u.set(id,value);
            if("Corruption".equals(id) && (current==0 || s.card(current).kind!=CardIndex.CORRUPTION))
                rewriteCorruptionCosts();
            if(bad && !negative(id,amount)) u.vars.put("debuff."+id,1);
        }
        if(bad && u!=player()) EnemyRules.onDebuff(this,u,id,amount);
        CardRules.onApply(this,source,u,id,amount);
        ItemRules.onPower(this,u,id,amount);
        return true;
    }
    void rewriteCorruptionCosts() {
        for(Pile pile:new Pile[]{s.hand,s.draw,s.discard,s.exhaust})
            for(int i=0;i<pile.n;i++) {
                Face f=s.card(pile.a[i]);
                if(f.type==Face.SKILL && f.cost>=0) {
                    f=s.edit(f.serial); f.cost=f.turnCost=0;
                }
            }
    }

    public void shuffle() { shuffle(false); }
    // Explicit shuffle cards (Deep Breath, Reboot) construct EmptyDeckShuffleAction
    // or ShuffleAllAction before addToBot, so relic onShuffle actions (Melange scry,
    // The Abacus block, Sundial) resolve ahead of the shuffle and following draw.
    void shuffleExplicit(boolean shuffleDiscard) {
        ItemRules.onShuffle(this,true);
        CardRules.onShuffle(this);
        if(shuffleDiscard) shuffle(true);
    }
    void shuffle(boolean announced) {
        event();
        permute(s.discard);
        // EmptyDeckShuffleAction moves cards via SoulGroup.shuffle.
        // Transfer clears the old per-turn cost before later didDiscard
        // notifications can change Eviscerate again.
        for(int i=0;i<s.discard.n;i++) flight(s.discard.a[i]);
        s.draw.addAll(s.discard);
        s.discard.clear();
        if(!announced) ItemRules.onShuffle(this);
        CardRules.onShuffle(this);
    }
    public void shuffleDraw() { permute(s.draw); }
    /** STS1 iterates the existing group in physical order. Unlike a
     * random index draw, one shuffle always consumes just one XS128 long. */
    private void permute(Pile p) {
        if(p.n<=1) singletonShuffles++;
        permute(p,order,s.shuffle.randomLong());
        if(p.n==2 && loopShuffles!=null) loopShuffles.visit(p);
    }
    static void permute(Pile p,Random order,long seed) {
        order.setSeed(seed);
        for(int i=p.n;i>1;i--) {
            int j=order.nextInt(i);
            int a=p.a[i-1]; p.a[i-1]=p.a[j]; p.a[j]=a;
        }
    }
    public void draw(int amount) {
        if(amount<=0 || s.ended || player().has("No Draw")) {
            // DrawCardAction clears history even when the draw is blocked.
            // A nested action still has to preserve the parent's batch.
            if(!drawing) s.drawn.clear();
            return;
        }
        event();
        int[] parent=drawing?s.drawn.array():null;
        s.drawn.clear();
        boolean prior=drawing;
        drawing=true;
        try {
            // DrawCardAction splits at a pile boundary. Finish every
            // trigger in the first part before the next shuffle. Asking
            // for more than the remaining deck also queues an empty
            // shuffle, but an entirely empty deck at entry does not.
            while(amount>0 && s.hand.n<10 && !s.ended && s.draw.n+s.discard.n>0) {
                int start=s.drawn.n;
                // Each split creates a fresh DrawCardAction. Effects
                // of the first half (e.g. Endless Agony) may consume
                // space that was free when the original draw started.
                amount=Math.min(amount,10-s.hand.n);
                int count=Math.min(amount,s.draw.n);
                // EmptyDeckShuffleAction invokes onShuffle in its
                // constructor, ahead of the first half of a split draw.
                // Its actual shuffle runs between the two draw halves.
                if(amount>count) ItemRules.onShuffle(this);
                for(int i=0;i<count && s.hand.n<10 && !s.ended && s.draw.n>0;i++) {
                    int serial=s.draw.pop();
                    enteredHand(serial); s.drawn.add(serial);
                    // triggerWhenDrawn observes the old cost before
                    // Confusion rolls and replaces it.
                    CardRules.onDraw(this,s.card(serial));
                    EnemyRules.onDraw(this,s.card(serial));
                    corruption(serial,true);
                    refreshCorruption();
                    ItemRules.onDraw(this,s.card(serial));
                }
                amount-=count;
                if(start<s.drawn.n) CardRules.afterDrawBatch(this,start);
                if(amount>0 && !s.ended) shuffle(true);
            }
        } finally {
            drawing=prior;
            if(parent!=null) {
                s.drawn.clear();
                for(int id:parent) s.drawn.add(id);
            }
        }
        if(!drawing && !deferActive()) CardRules.afterDrawAction(this);
    }
    private void corruption(int serial,boolean drawn) {
        Face f=s.card(serial);
        if(player().has("Corruption") && f.type==Face.SKILL && f.turnCost>0) {
            // Confusion (priority 0) sets the combat cost first. Then
            // CorruptionPower.onCardDraw clears only costForTurn. The
            // later onCardDrawOrDiscard check skips an already free card.
            f=s.edit(serial);
            f.turnCost=0;
            if(!drawn) f.cost=0;
        }
    }
    void refreshCorruption() {
        if(player().has("Corruption")) for(int i=0;i<s.hand.n;i++) corruption(s.hand.a[i],false);
    }
    public void addHand(int serial) {
        if(serial==0) return;
        if(s.hand.n>=10) { addDiscard(serial); return; }
        enteredHand(serial);
    }
    public void addCreatedHand(int serial) {
        if(serial==0) return;
        if(s.hand.n>=10) { addDiscard(serial); return; }
        enteredHand(serial);
        refreshCorruption();
    }
    void addHandExhumed(int serial) {
        if(serial==0) return;
        if(s.hand.n>=10) { addDiscard(serial); return; }
        enteredHand(serial); corruption(serial,true);
    }
    private void enteredHand(int serial) {
        Face f=s.card(serial);
        if(f.shuffleBlock!=0 || f.priorRetainBlock!=0 || f.flightCost!=Integer.MIN_VALUE) {
            f=s.edit(serial); f.shuffleBlock=f.priorRetainBlock=0; f.flightCost=Integer.MIN_VALUE;
        }
        s.hand.add(serial);
    }
    // When a Soul reaches the pile it calls clearPowers. A replay
    // checkpoint can observe either side of the transfer.
    private void flight(int serial) {
        Face f=s.card(serial);
        if(f.turnCost!=f.cost) {
            f=s.edit(serial); f.flightCost=f.turnCost; f.turnCost=f.cost;
        }
    }
    public void addDraw(int serial,boolean randomSpot) {
        if(serial==0) return;
        flight(serial);
        if(randomSpot && s.draw.n>0) s.draw.insert(s.cardRandom.random(s.draw.n-1),serial);
        else s.draw.add(serial);
    }
    public void addDiscard(int serial) {
        if(serial==0) return;
        flight(serial);
        s.discard.add(serial);
        CardRules.onMoveToDiscard(this,s.card(serial));
    }
    public void discard(int serial,boolean manual) {
        event();
        s.hand.remove(serial);
        addDiscard(serial);
        if(!endingDiscard) refreshCorruption();
        s.discarded++;
        Face f=s.card(serial);
        CardRules.onDiscard(this,f,manual);
        ItemRules.onDiscard(this,s.card(serial),manual);
    }
    public void exhaust(int serial) {
        if(serial==0) return;
        event();
        if(!s.hand.remove(serial) && !s.limbo.remove(serial) && !s.draw.remove(serial)) s.discard.remove(serial);
        Face f=s.card(serial);
        if(f.fadedAt!=0 || f.cost!=f.turnCost) {
            f=s.edit(serial); f.fadedAt=0; f.turnCost=f.cost;
        }
        s.exhaust.add(serial);
        if(!endingDiscard) refreshCorruption();
        // Relics and powers enqueue their bottom actions in that order before
        // top-queued Charon's Ashes executes and queues any death triggers.
        boolean wrap=!batchExhaust && !deferActive();
        if(wrap) deferring=true;
        try {
            ItemRules.onExhaust(this,f);
            CardRules.onExhaust(this,s.card(serial));
            if(!batchExhaust) ItemRules.hitAshes(this);
        } finally {
            if(wrap) deferring=false;
        }
        if(wrap) settleQueue();
    }
    public void scry(int n) {
        if(s.relic("GoldenEye")) n+=2;
        if(s.ended || !liveOrReviving()) return;
        n=Math.min(n,s.draw.n);
        if(n<=0) {
            // ScryAction invokes power triggers before checking drawPile.
            if(player().has("Nirvana")) CardRules.enqueueNirvana(this);
            return;
        }
        int[] offered=new int[n];
        for(int i=0;i<n;i++) offered[i]=s.draw.a[s.draw.n-1-i];
        int[] drop=choose("GRID",offered,0,n);
        for(int serial:drop) if(s.draw.remove(serial)) addDiscard(serial);
        CardRules.onScry(this,drop.length);
        ItemRules.onScry(this,drop.length);
    }
    public int generate(String pool) {
        return create(generateId(pool),false);
    }
    // Some cards change the template before MakeTempCardInDrawPileAction
    // applies Master Reality to the resulting copy.
    int generateBase(String pool) {
        int serial=s.create(generateId(pool),false);
        CardRules.generated(this,serial);
        return serial;
    }
    // These pools are constant across every branch of a search. Cache
    // filters on the scratch engine, outside State and its copy/hash path.
    private String[] typedSource,foreignSource;
    private String[][] byType,foreignAttack;
    private static String[] filter(String[] source,int type,String rarity) {
        String[] ids=new String[source.length];
        int n=0;
        for(String id:source) if(CardIndex.cardType(id)==type &&
                (rarity==null || rarity.equals(CardIndex.cardRarity(id)))) ids[n++]=id;
        return Arrays.copyOf(ids,n);
    }
    private String generateId(String pool) {
        String[] from;
        int type=0;
        switch(pool) {
            case "ATTACK_ALL": return foreign();
            case "COMMON": from=s.commonPool; break;
            case "COLORLESS": from=s.colorlessPool; break;
            case "CURSE": from=s.cursePool; break;
            case "ANY": from=s.allPool; break;
            case "ATTACK": type=Face.ATTACK; from=s.classPool; break;
            case "SKILL": type=Face.SKILL; from=s.classPool; break;
            case "POWER": type=Face.POWER; from=s.classPool; break;
            case "CLASS": from=s.classPool; break;
            default: throw new Invalid("unknown card pool: "+pool);
        }
        if(from.length==0) fail("empty source card pool: "+pool);
        if(type==0) return from[("CURSE".equals(pool)?s.cardRng:s.cardRandom).random(from.length-1)];
        if(typedSource!=from) {
            typedSource=from;
            byType=new String[Face.POWER+1][];
        }
        String[] ids=byType[type];
        if(ids==null) ids=byType[type]=filter(from,type,null);
        if(ids.length==0) fail("no cards of type "+pool);
        return ids[s.cardRandom.random(ids.length-1)];
    }
    private String foreign() {
        // CardLibrary.getAnyColorCard shuffles via cardRandomRng, then
        // getRandomCard(true,rarity) sorts by ID and indexes via cardRng.
        int roll=s.cardRandom.random(99);
        int tier=roll<55?0:roll<85?1:2;
        if(foreignSource!=s.allPool) {
            foreignSource=s.allPool;
            foreignAttack=new String[3][];
        }
        String[] ids=foreignAttack[tier];
        if(ids==null) {
            String rarity=tier==0?"COMMON":tier==1?"UNCOMMON":"RARE";
            ids=foreignAttack[tier]=filter(foreignSource,Face.ATTACK,rarity);
            Arrays.sort(ids);
        }
        if(ids.length==0) fail("empty all-color attack pool");
        s.cardRandom.randomLong();
        return ids[s.cardRng.random(ids.length-1)];
    }
    public int[] offer(String pool,int n) {
        int[] list=new int[n];
        outer:for(int i=0;i<n;) {
            event();
            String id=generateId(pool);
            for(int j=0;j<i;j++) if(s.card(list[j]).id.equals(id)) continue outer;
            list[i]=s.create(id,false);
            CardRules.generated(this,list[i++]);
        }
        return list;
    }

    /** Only the first offer is visible. The raw action also rolls and
     * discards complete, distinct triples while its timer runs out. These
     * templates never enter combat and must not acquire physical serials. */
    int discovery(String pool) {
        int selected=choose("REWARD",offer(pool,3),1,1)[0];
        for(int tick=0;tick<s.discoveryRerolls;tick++) {
            String first=generateId(pool),second,third;
            do { event(); second=generateId(pool); } while(first.equals(second));
            do { event(); third=generateId(pool); } while(first.equals(third) || second.equals(third));
        }
        return selected;
    }
    public void stance(String id) {
        if(id.equals(s.stance)) return;
        event();
        String old=s.stance;
        if(old.equals("Calm")) energy(2);
        s.stance=id; s.stanceTurns=0;
        if(id.equals("Divinity")) energy(3);
        CardRules.onStance(this,old,id);
        ItemRules.onStance(this,old,id);
    }
    public void addSlots(int n) {
        s.orbSlots=Math.min(10,Math.max(0,s.orbSlots+n));
        if(s.orbs.length!=s.orbSlots) s.orbs=Arrays.copyOf(s.orbs,s.orbSlots);
        s.orbCount=Math.min(s.orbCount,s.orbSlots);
    }
    public void channel(String id) {
        if(s.orbSlots<=0) return;
        event();
        if(s.orbCount==s.orbSlots) evoke(1);
        if(s.orbs.length<s.orbSlots) s.orbs=Arrays.copyOf(s.orbs,s.orbSlots);
        s.orbs[s.orbCount++]=new Orb(id);
        CardRules.onChannel(this,id);
        ItemRules.onChannel(this,id);
    }
    private void orbHit(Unit m,int amount) {
        if(m==null) return;
        if(m.has("Lockon")) amount=(int)(amount*1.5f);
        hit(player(),m,amount,THORNS);
    }
    private void lightning(int amount) {
        if(player().has("Electro")) {
            boolean previous=area;
            area=true;
            try { for(Unit m:s.enemies) if(m.alive()) orbHit(m,amount); }
            finally { area=previous; }
            finishArea();
        } else orbHit(randomEnemy(),amount);
    }
    /** Evoke the leftmost orb n times, then remove exactly that orb. */
    public void evoke(int times) {
        if(s.orbCount==0 || times<=0) return;
        event();
        Orb orb=s.orbs[0];
        System.arraycopy(s.orbs,1,s.orbs,0,--s.orbCount);
        s.orbs[s.orbCount]=null;
        int focus=player().power("Focus");
        for(int i=0;i<times && !s.ended;i++) {
            switch(orb.id) {
                case "Lightning":lightning(Math.max(0,8+focus));break;
                case "Frost":gainBlock(player(),5+focus);break;
                case "Plasma":energy(2);break;
                case "Dark":
                    Unit victim=null;
                    for(Unit m:s.enemies) if(m.alive() && (victim==null || m.hp<victim.hp)) victim=m;
                    orbHit(victim,orb.value);
                    break;
                default:fail("unknown orb "+orb.id);
            }
        }
    }
    // Emotion Chip's ImpulseAction runs before regular draw and
    // appends the orbs' actual actions behind that draw. Snapshot the
    // old orb instances and Focus, not the later contents of the slots.
    void impulse() {
        if(s.orbCount==0) return;
        int n=s.orbCount+(s.relic("Cables")?1:0);
        if(impulseOrbs==null || impulseOrbs.length<n) impulseOrbs=new Orb[n];
        System.arraycopy(s.orbs,0,impulseOrbs,0,s.orbCount);
        if(n>s.orbCount) impulseOrbs[n-1]=s.orbs[0];
        impulseCount=n;
        impulseFocus=player().power("Focus");
    }
    private void endOrbBatch() {
        orbBatch=false;
        settleQueue();
        EnemyRules.flush(this);
    }
    void endTurnOrbs() {
        if(s.orbCount==0) return;
        orbBatch=true;
        for(int i=0;i<s.orbCount;i++) if(!"Plasma".equals(s.orbs[i].id)) orbPassive(i);
        if(s.relic("Cables") && !"Plasma".equals(s.orbs[0].id)) orbPassive(0);
        endOrbBatch();
    }
    void resolveImpulse() {
        if(impulseCount==0) return;
        orbBatch=true;
        for(int i=0;i<impulseCount;i++) {
            Orb orb=impulseOrbs[i];
            if(!s.ended || "Frost".equals(orb.id)) passive(orb,impulseFocus);
            impulseOrbs[i]=null;
        }
        impulseCount=0;
        endOrbBatch();
    }
    void endTurnOrbPassive(int index) {
        if(index<0 || index>=s.orbCount) return;
        Orb orb=s.orbs[index];
        if(s.ended && !("Frost".equals(orb.id) && player().alive())) return;
        passive(orb,player().power("Focus"));
    }
    public void orbPassive(int index) {
        if(index<0 || index>=s.orbCount || s.ended && !(orbBatch && "Frost".equals(s.orbs[index].id))) return;
        passive(s.orbs[index],player().power("Focus"));
    }
    private void passive(Orb orb,int focus) {
        switch(orb.id) {
            case "Lightning":lightning(Math.max(0,3+focus));break;
            case "Frost":gainBlock(player(),2+focus);break;
            case "Plasma":energy(1);break;
            case "Dark":orb.value+=Math.max(0,6+focus);break;
            default:fail("unknown orb "+orb.id);
        }
    }

    private boolean freeToPlay(Face f) {
        return f.free || f.type==Face.ATTACK && player().has("FreeAttackPower");
    }
    private boolean freeCost(Face f) {
        return freeToPlay(f) || f.type==Face.SKILL && player().has("Corruption");
    }
    private boolean canUseGates(Face f,Unit m) {
        if(f.turnCost==-2 && !ItemRules.unplayableOverride(this,f)) return false;
        if(f.type==Face.ATTACK && player().has("Entangled")) return false;
        return ItemRules.canPlay(this,f) && CardRules.canPlay(this,f,m);
    }
    public boolean canPlay(int slot,int at) {
        if(s.ended || !s.playerTurn || slot<0 || slot>=s.hand.n || !player().alive()) return false;
        Face f=s.card(s.hand.a[slot]);
        Unit m=target(at);
        if(f.aimed()?(m==null || !m.alive()):at!=-1) return false;
        if(!canUseGates(f,m)) return false;
        return f.turnCost<=s.energy || freeToPlay(f);
    }
    public boolean canDrink(int slot,int at) {
        if(s.ended || !s.playerTurn || slot<0 || slot>=s.potions.length || s.potions[slot]==null ||
                s.policy[slot]<0 || !ItemRules.canDrink(this,slot)) return false;
        return ItemRules.targeted(s.potions[slot])?target(at)!=null && target(at).alive():at==-1;
    }
    public void drink(int slot,Unit m) {
        if(!canDrink(slot,s.slot(m))) fail("illegal potion");
        usePotion(slot,m);
    }
    private void usePotion(int slot,Unit m) {
        // A Fairy may revive the player and leave the slot available
        // for Alchemize. Drinking a different bottle in the same slot
        // does not discharge a FORCE instruction for the original ID.
        if(s.policy[slot]>0 || (s.required&(1<<slot))==0) s.used|=1<<slot;
        s.consumed++;
        if(s.policy[slot]==0) s.potionPrice+=s.price[slot];
        ItemRules.drink(this,slot,m);
        EnemyRules.flush(this);
    }
    public void play(int slot,Unit m) {
        if(!canPlay(slot,s.slot(m))) fail("illegal card");
        int serial=s.hand.take(slot);
        use(serial,m,false,false,false,s.energy);
    }
    public void playAuto(int serial,Unit m,boolean free,boolean purge) {
        playAuto(serial,m,free,purge,s.energy);
    }
    // Silent UseCardAction with dontTriggerOnUseCard=true, used both by
    // callEndTurnEarlySequence for already-queued autoplay entries and by
    // GameActionManager for failed autoplay entries.
    void disposeAuto(int serial,boolean purge) {
        if(serial==0 || !player().alive()) return;
        s.hand.remove(serial); s.limbo.remove(serial);
        Face f=s.card(serial);
        boolean vanish=f.exhaust || f.exhaustOnce;
        if(f.exhaustOnce || f.free) {
            f=s.edit(serial); f.exhaustOnce=false; f.free=false;
        }
        if(purge || f.purge || f.type==Face.POWER) return;
        if(ItemRules.shouldExhaust(this,f,vanish)) exhaust(serial);
        else if(f.kind==CardIndex.TANTRUM) addDraw(serial,true);
        else { addDiscard(serial); refreshCorruption(); }
    }
    // NewQueueCardAction snapshots the X value when the card enters
    // the queue. Earlier automatic plays can change the live energy.
    void playAuto(int serial,Unit m,boolean free,boolean purge,int queuedEnergy) {
        if(serial==0 || s.ended) return;
        s.hand.remove(serial); s.limbo.remove(serial);
        Face f=s.card(serial);
        // A pre-rolled target that died fails canUse. A null target
        // during a boss revival passes cardPlayable(null); ENEMY cards
        // bail out after onPlayCard, while SELF_AND_ENEMY executes use().
        boolean missingTarget=m!=null && f.aimed() && !m.alive();
        if(missingTarget || !canUseGates(f,m)) {
            boolean prev=deferring;
            deferring=true;
            try { disposeAuto(serial,purge); }
            finally { deferring=prev; }
            settleQueue();
            return;
        }
        use(serial,m,free,true,purge,queuedEnergy);
    }
    private int copies(Face f) {
        if(duplicate || f.purge) return 0;
        Unit p=player();
        int n=ItemRules.extraCopies(this,f);
        if(p.has("DuplicationPower")) { p.reduce("DuplicationPower",1); n++; }
        String power=f.type==Face.ATTACK?"Double Tap":f.type==Face.SKILL?"Burst":f.type==Face.POWER?"Amplify":null;
        if(power!=null && p.power(power)>0) { p.reduce(power,1); n++; }
        if(p.power("Echo Form")>0 && s.played-s.vars.get("echo.used")<=p.power("Echo Form")) {
            s.vars.add("echo.used",1); n++;
        }
        return n;
    }
    private void use(int serial,Unit m,boolean free,boolean autoplay,boolean purge,int energy) {
        event();
        int prev=current,prevX=x,prevSnap=snapStrength;
        boolean prevAuto=auto,prevDup=duplicate,prevHasSnap=hasSnapStrength,prevInk=inkPending;
        current=serial; auto=autoplay; duplicate=purge; hasSnapStrength=false; inkPending=false;
        if(autoplay) kernelSteps++;
        depth++;
        try {
            Face f=s.card(serial);
            // GameActionManager materializes freeToPlayOnce before onPlayCard,
            // damage calculation (Wrist Blade), duplication (Necronomicon),
            // and card copies (Anger).
            if(!f.free && f.type==Face.ATTACK && player().has("FreeAttackPower")) {
                f=s.edit(serial); f.free=true;
            }
            x=f.cost==-1?energy:0;
            if(!free && (f.cost==-1?!f.free:!freeCost(f))) energy(f.cost==-1?-x:-Math.max(0,f.turnCost));
            s.played++; s.playedCombat++;
            if(f.type==Face.ATTACK) s.attacks++;
            if(f.type==Face.SKILL) s.skills++;
            if(f.type==Face.POWER) s.powers++;
            s.playedCards.add(serial); s.playedThisTurn.add(serial);
            ItemRules.onPlayCard(this,f,m);
            // GameActionManager records the play and runs onPlayCard before
            // checking for a missing enemy. Only an ExhaustCardEffect is shown,
            // without AbstractPlayer.useCard (so Pain does not trigger) or a
            // transfer to the exhaust pile.
            if(autoplay && m==null && f.target==Face.ENEMY) return;
            int copies=copies(f),firstCopy=s.count()+1,queue=queueGeneration;
            // The duplication powers create queue entries before this
            // card's damage, upgrades and draw actions resolve. A Claw
            // already in that queue is absent from all three live piles.
            for(int i=0;i<copies;i++) {
                int copy=s.copyCard(serial,true);
                s.edit(copy).purge=true;
            }
            int targetChoke=m==null?0:m.power("Choked");
            int cuts=player().power("Thousand Cuts");
            CardRules.beforePlay(this,f,m);
            EnemyRules.onPlay(this,f,m);
            ItemRules.beforePlay(this,f,m);
            if(!s.ended) CardRules.use(this,f,m);
            hasSnapStrength=false;
            // Relic counters such as Pen Nib are updated synchronously
            // before the actual damage. A death still charges the counter.
            if(!player().alive()) {
                ItemRules.afterPlay(this,f,m);
                return;
            }
            f=s.card(serial);
            if(f.type==Face.ATTACK) {
                player().remove("Vigor");
                // Direct lethal attacks clear the pending power removal.
                if(!s.ended) player().remove("Pen Nib");
                if(!purge && !f.purge) player().reduce("FreeAttackPower",1);
            }
            CardRules.afterPlay(this,f,m);
            EnemyRules.afterPlayerPowers(this,f);
            ItemRules.afterPlay(this,f,m);
            EnemyRules.afterPlay(this,f,m,targetChoke);
            if(!player().alive()) return;
            cleanup(serial,purge);
            // Thousand Cuts triggers in CardGroup.triggerOnOtherCardPlayed
            // right after UseCardAction is queued, so it resolves after
            // Ink Bottle / UseCardAction and before X-action hits or
            // Juggernaut reactions appended during execution.
            if(cuts>0 && !s.ended) CardOps.splash(this,cuts);
            CardRules.resolveX(this,f);
            if(reapAmount>0 && f.kind==CardIndex.REAPER) {
                int amount=reapAmount;
                reapAmount=0;
                if(player().alive()) heal(amount);
            }
            // Each copied play has a UseCardAction of its own. A
            // Stasis return or a Horn draw from an Echo Form copy must
            // be visible before the next decision. Resolve block queued
            // by the hit before subsequent discard triggers (Tingsha).
            EnemyRules.flush(this);
            CardRules.flush(this);
            EnemyRules.flush(this);
            flushDeaths();
            if(delayedFinish) finishQueue();
            if(firstPending!=null) {
                if(lastAuto==null) firstAuto=firstPending;
                else lastAuto.next=firstPending;
                lastAuto=lastPending;
                firstPending=lastPending=null;
            }
            // Time Warp, Meditate, Conclude, Vault and Awakened One advance
            // queueGeneration, dropping already-queued copies of this card.
            for(int i=0;i<copies && queue==queueGeneration && !s.ended;i++) {
                if(f.aimed() && (m==null?f.target==Face.ENEMY:!m.alive())) break;
                // Re-check special play conditions for the copy. The
                // original may just have taken the last legal target
                // out of the draw pile (Secret Weapon, Secret Technique).
                playAuto(firstCopy+i,m,true,true,x);
            }
        } finally {
            depth--;
            current=prev; auto=prevAuto; duplicate=prevDup; x=prevX;
            hasSnapStrength=prevHasSnap; snapStrength=prevSnap; inkPending=prevInk;
        }
        if(depth==0 && firstAuto!=null) playQueuedCards();
    }
    private void cleanup(int serial,boolean purge) {
        Face f=s.card(serial);
        boolean exhaust=f.exhaust || f.exhaustOnce || f.type==Face.SKILL && player().has("Corruption");
        boolean top=s.vars.get("card.top")==serial,random=s.vars.get("card.shuffleBack")==serial;
        if(top) s.vars.remove("card.top");
        if(random) s.vars.remove("card.shuffleBack");
        if(f.free || f.exhaustOnce) {
            f=s.edit(serial); f.free=false; f.exhaustOnce=false;
        }
        if(purge || f.purge || f.type==Face.POWER) return;
        if(ItemRules.shouldExhaust(this,f,exhaust)) exhaust(serial);
        else if(top || random) addDraw(serial,!top);
        else { addDiscard(serial); refreshCorruption(); }
    }
    public void endTurn() { Round.end(this); }
    public void step(Move move) { step(move,false); }
    public void step(Move move,boolean trace) {
        if(s.ended || !s.playerTurn || !player().alive()) fail("not a decision");
        transition(move,trace,move.ranks,false);
    }
    // Only the planner may reuse a move whose legality it has just
    // checked on the unchanged parent. Public calls and every route
    // reconstruction still go through the full decision checks.
    void expand(Move move,int[] ranks) {
        transition(move,false,ranks==null?move.ranks:ranks,true);
    }
    private void transition(Move move,boolean trace,int[] ranks,boolean enumerated) {
        kernelSteps=1;
        singletonShuffles=singletonTargets=0;
        firstAuto=lastAuto=firstPending=lastPending=null;
        impulseCount=reapAmount=events=depth=qHead=qTail=topSize=lastAttacked=0;
        if(reactionCount>0) { Arrays.fill(reactions,0,reactionCount,null); reactionCount=0; }
        deferring=holdDraw=batchExhaust=flushing=hasSnapStrength=false;
        vampireAttack=turnDraw=turnBatch=orbBatch=flushingDeaths=delayedFinish=forceEnd=drawing=endingDiscard=poisonBatch=area=enemyActing=gambling=inkPending=false;
        if(deathCount!=0) { Arrays.fill(deferredDeaths,deathHead,deathCount,null); deathCount=deathHead=scheduledDeaths=0; }
        choices.begin(trace,ranks);
        if(s.opening!=null && move.kind!=Move.SELECT) fail("answer the active screen first");
        switch(move.kind) {
            case Move.PLAY:
                if(!enumerated && !canPlay(move.slot,move.target)) fail("illegal play");
                use(s.hand.take(move.slot),target(move.target),false,false,false,s.energy);
                break;
            case Move.DRINK:
                if(!enumerated && !canDrink(move.slot,move.target)) fail("illegal drink");
                usePotion(move.slot,target(move.target));
                break;
            case Move.END:endTurn();break;
            case Move.SELECT:
                if(s.opening==null) fail("no open selection");
                s.opening.answer(this);
                break;
            default:fail("invalid move");
        }
        settleQueue();
        checkEnd();
        while(!s.ended && (forceEnd || s.vars.has("card.end"))) {
            event();
            forceEnd=false;
            s.vars.remove("card.end");
            endTurn();
        }
        if(!s.ended) {
            ItemRules.refresh(this);
            EnemyRules.flush(this);
            CardRules.refresh(this);
            settleQueue();
        }
        checkEnd();
        if(!choices.complete()) fail("unconsumed choice");
    }
}
