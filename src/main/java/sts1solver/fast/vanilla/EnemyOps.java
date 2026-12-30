package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.EnemyCatalog.*;

/** Shared primitives. moveHistory includes the visible intent. Every
 * setMove appends, even when no roll is made or the intent is overwritten. */
final class EnemyOps {
    private EnemyOps() {}
    static int kind(Unit m) { return m.enemy.length==0?kindSimple(m.species):m.enemy[0]; }
    static int value(Unit m,String name) { return m.vars.get(name); }
    static boolean flag(Unit m,String name) { return m.vars.get(name)!=0; }
    static void set(Unit m,String name,int value) { m.vars.put(name,value); }
    static boolean last(Unit m,int move) { return m.moves.n>0 && m.moves.top()==move; }
    static int prior(Unit m) { return m.moves.n<2?-128:m.moves.a[m.moves.n-2]; }
    static boolean twice(Unit m,int move) { return last(m,move) && prior(m)==move; }
    static int d(Unit m,int index) { return m.enemy[index+1]; }
    static void intent(Unit m,int code,String intent) { show(m,code,intent,-1,1); }
    static void attack(Unit m,int code,int index) { show(m,code,"ATTACK",d(m,index),1); }
    static void attack(Unit m,int code,int index,int hits) { show(m,code,"ATTACK",d(m,index),hits); }
    static void debuffAttack(Unit m,int code,int index) { show(m,code,"ATTACK_DEBUFF",d(m,index),1); }
    static void show(Unit m,int code,String intent,int base,int hits) {
        m.moves.add(code);
        m.nextMove=code; m.intent=intent; m.attack=base; m.hits=hits;
    }
    static void hit(Combat c,Unit m,int index) { c.enemyAttack(m,d(m,index)); }
    static void multi(Combat c,Unit m,int index,int n) {
        for(int i=0;i<n && m.alive() && c.player().alive();i++) hit(c,m,index);
    }
    static void str(Combat c,Unit m,int amount) { c.apply(m,m,"Strength",amount); }
    static void weak(Combat c,int n) { if(!c.s.ended) c.debuff(c.player(),"Weakened",n); }
    static void frail(Combat c,int n) { if(!c.s.ended) c.debuff(c.player(),"Frail",n); }
    static void vuln(Combat c,int n) { if(!c.s.ended) c.debuff(c.player(),"Vulnerable",n); }
    static void discard(Combat c,String id,int n) { discard(c,id,n,false); }
    static void discard(Combat c,String id,int n,boolean plus) {
        if(c.s.ended) return;
        while(n-->0) c.addDiscard(c.create(id,plus));
    }
    static void intoDraw(Combat c,String id,int n,boolean random) {
        // A lethal attack freezes the action queue before a following
        // status (e.g. the Awakened One's Void) can choose its position.
        if(c.s.ended) return;
        while(n-->0) c.addDraw(c.create(id,false),random);
    }
    static int allies(State s,Unit self) {
        int count=0;
        for(Unit u:s.enemies) if(u!=self && u.alive()) count++;
        return count;
    }
    static void guardRandom(Combat c,Unit m,int amount) {
        int n=0;
        for(Unit u:c.s.enemies) if(u!=m && u.alive() && !"ESCAPE".equals(u.intent)) n++;
        if(n==0) { c.gainBlock(m,amount); return; }
        int slot=c.s.ai.random(n-1);
        for(Unit u:c.s.enemies) if(u!=m && u.alive() && !"ESCAPE".equals(u.intent) && slot--==0) {
            c.gainBlock(u,amount);
            return;
        }
    }
    static void escape(Unit m) {
        intent(m,99,"ESCAPE");
        m.escaped=true;
    }
}
