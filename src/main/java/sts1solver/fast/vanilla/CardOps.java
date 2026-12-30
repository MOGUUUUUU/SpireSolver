package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.CardIndex.*;

/** Choice and pile operations shared by the vanilla card rules. */
final class CardOps {
    private CardOps() {}

    static int x(Combat c) {
        return c.x+(c.s.relic("Chemical X")?2:0);
    }

    static boolean attacking(Unit m) { return m!=null && m.attack>=0; }

    static boolean previous(State s,int type) {
        Pile p=s.playedCards;
        return p.n>=2 && s.card(p.a[p.n-2]).type==type;
    }

    static void modifyDamage(State s,Face f,int delta) {
        // ModifyDamageAction visits the queued copies with the same
        // UUID as well as the physical source.
        for (int i=1;i<=s.count();i++) if (s.card(i).uuid==f.uuid)
            s.edit(i).damage=Math.max(0,s.card(i).damage+delta);
    }

    static void increaseMisc(State s,Face f,int amount) {
        if(s.card(f.uuid).master) {
            boolean dagger=f.kind==RITUAL_DAGGER;
            s.vars.add(dagger?"master.dagger":"master.genetic",amount);
            s.award(dagger?GrowthPolicy.Source.DAGGER:GrowthPolicy.Source.GENETIC,f.upgraded);
        }
        for (int i=1;i<=s.count();i++) if (s.card(i).uuid==f.uuid) {
            Face h=s.edit(i);
            h.misc+=amount;
            h.block=h.misc;
            if (h.kind==RITUAL_DAGGER) h.damage=h.misc;
        }
    }

    static void multi(Combat c,Unit target,int base,int n) {
        if (n<=0 || target==null || !target.alive()) return;
        // DamageInfo for a single target is captured once, before the first hit.
        int amount=c.damage(base,target);
        for (int i=0;i<n && target.alive() && !c.s.ended;i++)
            c.hit(c.player(),target,amount,Combat.NORMAL);
    }

    static void scatter(Combat c,int base,int n) {
        // AttackDamageRandomEnemyAction recalculates damage for its chosen target.
        boolean snap=c.suspendSnapStrength();
        try {
            for (int i=0;i<n && !c.s.ended;i++) {
                Unit m=c.randomEnemy();
                if (m==null) break;
                c.attack(m,base);
            }
        } finally { c.restoreSnapStrength(snap); }
    }

    static void allDebuff(Combat c,String id,int amount) {
        for (Unit m:c.s.enemies) if (m.alive()) c.debuff(m,id,amount);
    }

    static void splash(Combat c,int amount) {
        c.hitAll(c.player(),amount,Combat.THORNS);
    }

    static int count(State s,Pile pile,int type) {
        int n=0;
        for (int i=0;i<pile.n;i++) if (s.card(pile.a[i]).type==type) n++;
        return n;
    }

    static int strikes(State s,Pile pile) {
        int n=0;
        for (int i=0;i<pile.n;i++) if (s.card(pile.a[i]).strike) n++;
        return n;
    }

    static void changeCost(Face f,int delta) {
        if (f.cost<0) return;
        int old=f.cost;
        f.cost=Math.max(0,old+delta);
        f.turnCost=Math.max(0,f.turnCost+(f.cost-old));
    }

    // AbstractCard.modifyCostForCombat uses a positive per-turn cost
    // as its base, unlike updateCost (Force Field, Blood for Blood).
    static void reduceCost(Face f,int amount) {
        if (f.turnCost>0) f.cost=f.turnCost=Math.max(0,f.turnCost-amount);
        else if (f.cost>=0) {
            f.cost=Math.max(0,f.cost-amount);
            f.turnCost=0;
        }
    }

    static void generate(Combat c,String pool,boolean free) {
        int serial=c.generate(pool);
        if (free && c.s.card(serial).turnCost>0) c.s.edit(serial).turnCost=0;
        c.addCreatedHand(serial);
    }

    static void make(Combat c,int kind,boolean plus,int n) {
        for (int i=0;i<n;i++) c.addCreatedHand(c.create(id(kind),plus));
    }

    static int[] selectHand(Combat c,int amount,boolean optional) {
        return selectHand(c,amount,optional,false);
    }

    private static int[] selectHand(Combat c,int amount,boolean optional,boolean discard) {
        Pile hand=c.s.hand;
        int n=Math.min(amount,hand.n);
        if (n<=0) return new int[0];
        if (!optional && hand.n<=amount) {
            // A forced whole-hand discard/exhaust takes the rightmost card first.
            int[] all=new int[n];
            for (int i=0;i<n;i++) all[i]=hand.a[n-1-i];
            return all;
        }
        int[] offered=hand.array();
        if (discard && n==1) c.choices.noteDiscard(c,offered);
        return c.choose("HAND",offered,optional?0:n,n);
    }

    static void discard(Combat c,int amount) {
        if (c.battleEnding()) return;
        int[] picked=selectHand(c,amount,false,true);
        State s=c.s;
        // HandCardSelectScreen removes the entire selection before the
        // first didDiscard notification. A forced whole-hand discard,
        // in contrast, removes one card per iteration.
        if (picked.length<s.hand.n) for (int serial:picked) s.hand.remove(serial);
        for (int serial:picked) c.discard(serial,true);
        for (int i=0;i+1<picked.length;i++) {
            Face f=s.card(picked[i]);
            if (f.kind==EVISCERATE) {
                Face moved=s.edit(f.serial);
                moved.flightCost=Math.max(0,moved.flightCost-(picked.length-i-1));
                moved.turnCost=moved.cost;
            }
        }
    }

    static void exhaust(Combat c,int amount,boolean optional) {
        for (int id:selectHand(c,amount,optional)) c.exhaust(id);
    }

    static int randomHand(State s) {
        Pile p=s.hand;
        return p.n>1?p.a[s.cardRandom.random(p.n-1)]:p.top();
    }

    static void exhaustRandom(Combat c,int count) {
        for (int i=0;i<count && c.s.hand.n>0;i++) c.exhaust(randomHand(c.s));
    }

    static void putOnTop(Combat c,boolean setup) {
        // Warcry and Thinking Ahead draw before opening the selection.
        // The newly drawn card carries its live hand values to the deck.
        if (!setup) CardRules.refresh(c);
        for (int serial:selectHand(c,1,false)) {
            c.s.hand.remove(serial);
            if (!setup && c.s.hand.n==0) c.s.cardRandom.random(0);
            if (setup && c.s.card(serial).cost>0) c.s.edit(serial).free=true;
            c.addDraw(serial,false);
        }
    }

    // Only Seek and Omniscience create this sorted temporary grid.
    // Never sort the physical pile or the input of a shuffle.
    static int[] sortedDraw(State s) {
        int[] order=s.draw.array();
        for (int i=1;i<order.length;i++) {
            int id=order[i],rank=rarity(s.card(id)),j=i;
            while (j>0) {
                int other=order[j-1],prior=rarity(s.card(other));
                if (prior>rank || prior==rank && s.name(other).compareTo(s.name(id))<=0) break;
                order[j--]=other;
            }
            order[j]=id;
        }
        return order;
    }

    private static int rarity(Face f) {
        if (f.type==Face.STATUS) return -1;
        switch (f.rarity) {
            case "SPECIAL": return 1;
            case "COMMON": return 2;
            case "UNCOMMON": return 3;
            case "RARE": return 4;
            case "CURSE": return 5;
            default: return 0;
        }
    }

    static int[] grid(Combat c,Pile pile,int n) {
        if (pile.n==0) return new int[0];
        if (pile.n==1) return pile.array();
        n=Math.min(pile.n,n);
        return c.choose("GRID",pile.array(),n,n);
    }

    static void fromPile(Combat c,Pile pile,int n) {
        for (int serial:grid(c,pile,n)) if (c.s.hand.n<10 && pile.remove(serial)) c.addHand(serial);
    }

    static void returnFromDiscard(Combat c,int kind) {
        State s=c.s;
        for (int i=0;i<s.discard.n && s.hand.n<10;)
            if (s.card(s.discard.a[i]).kind==kind) c.addHand(s.discard.take(i));
            else i++;
    }

    static void havoc(Combat c) {
        queueTop(c,c.randomEnemy(),true);
    }
    static void queueTop(Combat c,Unit target,boolean exhaust) {
        State s=c.s;
        if (s.draw.n==0 && s.discard.n>0) c.shuffle();
        if (s.draw.n==0) return;
        int serial=s.draw.pop();
        if (exhaust) s.edit(serial).exhaustOnce=true;
        // applyPowers observes the pile immediately after reservation.
        CardRules.refreshCard(s,s.card(serial),false);
        c.queueAuto(serial,target,false);
    }
}
