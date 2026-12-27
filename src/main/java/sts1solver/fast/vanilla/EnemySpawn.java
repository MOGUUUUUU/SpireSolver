package sts1solver.fast.vanilla;

import static sts1solver.fast.vanilla.EnemyCatalog.*;
import static sts1solver.fast.vanilla.EnemyOps.*;

/** The original room retains corpses. Insert a new creature according to
 * world x, while existing actors still refer to their own unit objects. */
final class EnemySpawn {
    private EnemySpawn() {}
    private static final int[] GREMLINS={GREMLIN_WARRIOR,GREMLIN_WARRIOR,GREMLIN_THIEF,GREMLIN_THIEF,
            GREMLIN_FAT,GREMLIN_FAT,GREMLIN_TSUNDERE,GREMLIN_WIZARD};
    private static final int[] GREMLIN_X={-366,-170,-532},DAGGER_X={210,-220,180,-250};

    private static Unit create(int kind,int x,int hp,int first,int second) {
        Unit child=new Unit(hp);
        child.id=id(kind);
        child.species=species(kind);
        child.enemy=new int[]{kind,first,second,0,0};
        child.vars.put("enemyX",x);
        return child;
    }

    private static void insert(Combat c,Unit child,boolean minion,boolean gremlin) {
        Unit[] room=c.s.enemies;
        int x=value(child,"enemyX"),index=0;
        for(Unit u:room) {
            if(value(u,"enemyX")<x) index++;
            else if(gremlin) break;
        }
        ItemRules.onSpawn(c,child);
        EnemyRules.roll(c,child);
        Unit[] next=new Unit[room.length+1];
        System.arraycopy(room,0,next,0,index);
        next[index]=child;
        System.arraycopy(room,index,next,index+1,room.length-index);
        c.s.enemies=next;
        if(minion) { child.minion=true; child.set("Minion",-1); }
    }

    private static void slime(Combat c,int k,int x,int hp) {
        boolean hard=c.s.ascension>=2;
        Unit slime;
        if(k==ACID_SLIME_L) slime=create(k,x,hp,hard?12:11,hard?18:16);
        else if(k==ACID_SLIME_M) slime=create(k,x,hp,hard?8:7,hard?12:10);
        else if(k==SPIKE_SLIME_L) slime=create(k,x,hp,hard?18:16,0);
        else slime=create(k,x,hp,hard?10:8,0);
        if(k==ACID_SLIME_L || k==SPIKE_SLIME_L) {
            slime.set("Split",-1);
            slime.vars.put("splitTriggered",0);
        }
        insert(c,slime,false,false);
    }

    static void split(Combat c,Unit m) {
        int hp=m.hp,k=kind(m);
        // The parent dies via SuicideAction(false), without kill rewards.
        m.hp=0; m.dead=true;
        intent(m,3,"UNKNOWN");
        if(k==SLIME_BOSS) {
            slime(c,SPIKE_SLIME_L,-385,hp);
            slime(c,ACID_SLIME_L,120,hp);
        } else {
            int child=k==ACID_SLIME_L?ACID_SLIME_M:SPIKE_SLIME_M;
            slime(c,child,value(m,"enemyX")-134,hp);
            slime(c,child,value(m,"enemyX")+134,hp);
        }
    }

    static void bronze(Combat c) {
        // Constructor chooses base HP, then setHp rolls again.
        for(int i=0;i<2;i++) {
            c.s.monsterHp.random(6);
            int hp=(c.s.ascension>=9?54:52)+c.s.monsterHp.random(6);
            Unit child=create(BRONZE_ORB,i==0?-300:200,hp,8,0);
            set(child,"usedStasis",0);
            insert(c,child,true,false);
        }
    }

    private static boolean vacancy(State s,int slot) {
        for(Unit u:s.enemies) if(value(u,"spawnSlot")==slot) {
            if(u.alive()) return false;
            u.vars.remove("spawnSlot");
        }
        return true;
    }
    static void torches(Combat c,Unit owner) {
        for(int i=1;i<=2;i++) if(vacancy(c.s,i)) {
            c.s.monsterHp.random(2);
            int hp=c.s.ascension>=9?40+c.s.monsterHp.random(5):38+c.s.monsterHp.random(2);
            Unit child=create(TORCH_HEAD,value(owner,"spawnX")-185*i,hp,7,0);
            set(child,"spawnSlot",i);
            attack(child,1,0); // constructor and init() both set this move
            insert(c,child,true,false);
        }
    }

    static void daggers(Combat c,Unit owner) {
        int count=value(owner,"daggersPerSpawn");
        for(int i=0;i<4 && count>0;i++) if(vacancy(c.s,i+1)) {
            Unit child=create(SNAKE_DAGGER,DAGGER_X[i],20+c.s.monsterHp.random(5),9,25);
            child.enemy[3]=25;
            set(child,"firstMove",1);
            set(child,"spawnSlot",i+1);
            insert(c,child,true,false);
            count--;
        }
    }

    private static Unit gremlin(Combat c,int slot) {
        int k=GREMLINS[c.s.ai.random(7)],a=c.s.ascension,x=GREMLIN_X[slot];
        int hp=0,damage=0;
        switch(k) {
            case GREMLIN_WARRIOR: hp=20; damage=a>=2?5:4; break;
            case GREMLIN_FAT: hp=13; damage=a>=2?5:4; break;
            case GREMLIN_THIEF: hp=10; damage=a>=2?10:9; break;
            case GREMLIN_WIZARD: hp=21; damage=a>=2?30:25; x-=35; break;
            case GREMLIN_TSUNDERE: hp=12; damage=a>=2?8:6; break;
            default: c.fail("Gremlin spawn");
        }
        hp+=(a>=7?1:0)+c.s.monsterHp.random(k==GREMLIN_TSUNDERE && a<7?3:4);
        Unit child=create(k,x,hp,damage,0);
        if(k==GREMLIN_WIZARD) set(child,"currentCharge",1);
        if(k==GREMLIN_TSUNDERE) set(child,"blockAmt",a>=17?11:a>=7?8:7);
        if(k==GREMLIN_WARRIOR) child.set("Angry",a>=17?2:1);
        set(child,"spawnSlot",slot+1);
        return child;
    }

    static void gremlins(Combat c) {
        Unit first=null,second=null;
        // Both SummonGremlinAction constructors choose their species and
        // roll HP before the first update rolls either creature's intent.
        for(int i=0;i<3;i++) if(vacancy(c.s,i+1)) {
            if(first==null) first=gremlin(c,i);
            else { second=gremlin(c,i); break; }
        }
        if(first!=null) insert(c,first,true,true);
        if(second!=null) insert(c,second,true,true);
    }
}
