package sts1solver.fast.vanilla;

import java.util.Arrays;

/** Player or monster. All counters belong to the current branch. */
public final class Unit {
    private static final int[] EMPTY=new int[0];
    public String id="", species="",intent="NONE";
    public int hp,maxHp,block,nextMove,attack=-1,hits=1;
    public boolean halfDead,dead,escaped,minion,boss,elite,skip;
    public int[] enemy=EMPTY;
    public final Pile moves=new Pile();
    public final Numbers powers=new Numbers(),vars=new Numbers(),fresh=new Numbers();
    public Unit() {}
    public Unit(int hp) { this.hp=maxHp=hp; }
    public boolean alive() { return hp>0 && !dead && !escaped && !halfDead; }
    public boolean thief() {
        int kind=EnemyOps.kind(this);
        return kind==EnemyCatalog.LOOTER || kind==EnemyCatalog.MUGGER;
    }
    public int power(String id) { return powers.get(id); }
    public boolean has(String id) { return powers.has(id); }
    public void set(String id,int amount) { powers.put(id,amount); }
    public int add(String id,int amount) { return powers.add(id,amount); }
    public void remove(String id) { powers.remove(id); fresh.remove(id); }
    public void reduce(String id,int value) {
        if(has(id)) {
            if(power(id)<=value) remove(id);
            else add(id,-value);
        }
    }
    public void copyFrom(Unit o) {
        id=o.id; species=o.species; intent=o.intent;
        hp=o.hp; maxHp=o.maxHp; block=o.block;
        nextMove=o.nextMove; attack=o.attack; hits=o.hits;
        halfDead=o.halfDead; dead=o.dead; escaped=o.escaped;
        minion=o.minion; boss=o.boss; elite=o.elite; skip=o.skip;
        if(enemy.length!=o.enemy.length) enemy=o.enemy.length==0?EMPTY:new int[o.enemy.length];
        System.arraycopy(o.enemy,0,enemy,0,enemy.length);
        moves.copyFrom(o.moves);
        powers.copyFrom(o.powers);
        vars.copyFrom(o.vars);
        fresh.copyFrom(o.fresh);
    }
    public Unit copy() { Unit u=new Unit(); u.copyFrom(this); return u; }
    public boolean same(Unit o) {
        return hp==o.hp && sameExceptHp(o);
    }
    boolean sameExceptHp(Unit o) {
        return maxHp==o.maxHp && block==o.block &&
                nextMove==o.nextMove && attack==o.attack && hits==o.hits &&
                dead==o.dead && escaped==o.escaped && halfDead==o.halfDead &&
                minion==o.minion && boss==o.boss && elite==o.elite && skip==o.skip &&
                id.equals(o.id) && species.equals(o.species) && intent.equals(o.intent) &&
                powers.same(o.powers) && vars.same(o.vars) && fresh.same(o.fresh) &&
                moves.same(o.moves) && Arrays.equals(enemy,o.enemy);
    }
    int hash(int h) { return hash(h,hp); }
    int hash(int h,int health) {
        h=h*31+health*7+block*19+nextMove*53+attack+id.hashCode();
        return moves.hash(fresh.hash(powers.hash(vars.hash(h))))*31+Arrays.hashCode(enemy);
    }
    @Override public String toString() { return species+"("+hp+"/"+maxHp+",B"+block+","+powers+")"; }
}
