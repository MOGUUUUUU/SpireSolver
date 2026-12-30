package sts1solver.fast.vanilla;

/** Frozen remainder of a turn-one queue interrupted by an actual
 * decision. All data is plain values and physical serials. */
public final class Opening {
    public enum Kind { DRAW, BLOCK, ENERGY, POWER, CARD, CHIP, UPGRADE, ORB_SLOTS, HOURGLASS, RED_SKULL, WOUNDS }
    public static final class Pending {
        public final Kind kind;
        public final int target,amount;
        public final String id;
        public Pending(Kind kind,int target,int amount,String id) {
            this.kind=kind; this.target=target; this.amount=amount; this.id=id;
        }
    }
    public static final Opening CHIP=new Opening(new int[0],new Pending[0]);
    private final int[] offers;
    private final Pending[] actions;
    public Opening(int[] offers,Pending[] actions) {
        if(offers.length!=0 && offers.length!=3) throw new IllegalArgumentException("Toolbox offer");
        this.offers=offers.clone();
        this.actions=actions.clone();
    }
    private static void add(Combat c,int serial,boolean same) {
        State s=c.s;
        int copy=s.copyCard(serial,same);
        if(s.player.has("MasterRealityPower")) s.upgrade(copy);
        c.addCreatedHand(copy);
    }
    void answer(Combat c) {
        State s=c.s;
        s.opening=null;
        if(offers.length==0) ItemPotions.gamble(c);
        else {
            // The game has already rolled and displayed these three
            // cards. Selecting one consumes no extra random values.
            int serial=c.choose("REWARD",offers,1,1)[0];
            add(c,serial,false);
        }
        for(Pending a:actions) {
            if(s.ended) break;
            switch(a.kind) {
                case DRAW: c.draw(a.amount); break;
                case BLOCK: c.gainBlock(s.player,a.amount); break;
                case ENERGY: c.energy(a.amount); break;
                case ORB_SLOTS: c.addSlots(a.amount); break;
                case HOURGLASS: c.hitAll(null,a.amount,Combat.THORNS); break;
                case WOUNDS:
                    for(int i=0;i<a.amount;i++) c.addDraw(s.create("Wound",false),true);
                    break;
                case RED_SKULL:
                    boolean bloodied=s.player.hp==a.target?a.amount!=0:s.player.hp<=s.player.maxHp/2;
                    if(bloodied && !ItemFlags.get(s,ItemFlags.SKULL)) {
                        ItemFlags.set(s,ItemFlags.SKULL,true);
                        c.apply(s.player,"Strength",3);
                    }
                    break;
                case POWER:
                    Unit target=a.target<0?s.player:s.enemy(a.target);
                    c.apply(target,a.id,a.amount);
                    break;
                case CARD:
                    for(int i=0;i<a.amount;i++) add(c,Math.abs(a.target),a.target<0);
                    break;
                case CHIP: ItemPotions.gamble(c); break;
                case UPGRADE: ItemTurns.upgradeRandom(s); break;
                default: c.fail("Unmodeled opening action "+a.kind);
            }
        }
    }
}
