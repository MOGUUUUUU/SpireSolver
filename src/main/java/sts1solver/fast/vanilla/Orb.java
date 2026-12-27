package sts1solver.fast.vanilla;

/** Dark stores its current charge, other orbs use the fixed rules. */
public final class Orb {
    public String id;
    public int value;
    public Orb() { this("",0); }
    public Orb(String id) { this(id,"Dark".equals(id)?6:0); }
    public Orb(String id,int value) { this.id=id; this.value=value; }
    public Orb copy() { return new Orb(id,value); }
    @Override public String toString() { return id+"("+value+")"; }
}
