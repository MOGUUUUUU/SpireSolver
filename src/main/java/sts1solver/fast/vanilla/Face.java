package sts1solver.fast.vanilla;

/** Numeric card instance. serial distinguishes physical cards. uuid identifies
 * a family of same-instance copies used by Rampage, Ritual Dagger, etc.
 * Damage, block and magic are the current base values before modifiers.
 * Use State.edit(serial) before writing to a card. */
public final class Face {
    public static final int ATTACK=1, SKILL=2, POWER=3, STATUS=4, CURSE=5;
    public static final int NONE=0, ENEMY=1, ALL_ENEMY=2, SELF=3, ALL=4, SELF_AND_ENEMY=5;
    public int serial,uuid,kind,upgrades,cost,turnCost,baseCost,damage,block,magic,misc,type,target,flags;
    public String id="",color="",rarity="",name="";
    /** Nonzero only for a batch discarded by the unseeded ethereal
     * trigger shuffle. Soul flight can expose the previous turn cost. */
    public int fadedAt,flightCost=Integer.MIN_VALUE;
    /** Prior discard size during Reboot, when the hand can refresh while the pile drains. */
    public int shuffleBlock;
    /** The last Spirit Shield display value before retained cards left the hand. */
    public int priorRetainBlock;
    public boolean upgraded,exhaust,exhaustOnce,ethereal,retain,selfRetain,free,purge,innate;
    public boolean master; // Set on the UUID family root only when the permanent deck owns it.
    public boolean strike,starterStrike,starterDefend,healing;
    public Face() {}
    public Face copy() { Face f=new Face(); f.copyFrom(this); return f; }
    public void copyFrom(Face o) {
        fadedAt=o.fadedAt; flightCost=o.flightCost; shuffleBlock=o.shuffleBlock;
        priorRetainBlock=o.priorRetainBlock;
        master=o.master;
        serial=o.serial; uuid=o.uuid; kind=o.kind; upgrades=o.upgrades;
        cost=o.cost; turnCost=o.turnCost; baseCost=o.baseCost;
        damage=o.damage; block=o.block; magic=o.magic; misc=o.misc;
        type=o.type; target=o.target; flags=o.flags;
        id=o.id; color=o.color; rarity=o.rarity; name=o.name;
        upgraded=o.upgraded; exhaust=o.exhaust; exhaustOnce=o.exhaustOnce; ethereal=o.ethereal;
        retain=o.retain; selfRetain=o.selfRetain; free=o.free; purge=o.purge;
        innate=o.innate; strike=o.strike; starterStrike=o.starterStrike;
        starterDefend=o.starterDefend; healing=o.healing;
    }
    public boolean aimed() { return target==ENEMY || target==SELF_AND_ENEMY; }
    public boolean same(Face o) {
        return this==o || o!=null && serial==o.serial && uuid==o.uuid && master==o.master && kind==o.kind && upgrades==o.upgrades &&
                cost==o.cost && turnCost==o.turnCost && baseCost==o.baseCost &&
                fadedAt==o.fadedAt && flightCost==o.flightCost && shuffleBlock==o.shuffleBlock &&
                priorRetainBlock==o.priorRetainBlock &&
                damage==o.damage && block==o.block && magic==o.magic && misc==o.misc &&
                type==o.type && target==o.target && flags==o.flags && upgraded==o.upgraded &&
                exhaust==o.exhaust && exhaustOnce==o.exhaustOnce && ethereal==o.ethereal && retain==o.retain && selfRetain==o.selfRetain &&
                free==o.free && purge==o.purge && innate==o.innate && strike==o.strike &&
                starterStrike==o.starterStrike && starterDefend==o.starterDefend && healing==o.healing &&
                id.equals(o.id) && color.equals(o.color) && rarity.equals(o.rarity);
    }
    int hash(int h,int liveDamage) {
        return (h*31+id.hashCode())*31+uuid*101+upgrades*41+turnCost*19+liveDamage+magic*7+block*11+flags;
    }
    @Override public String toString() {
        return id+(upgrades>0?"+"+upgrades:"")+"#"+serial+"("+cost+"/"+turnCost+")";
    }
}
