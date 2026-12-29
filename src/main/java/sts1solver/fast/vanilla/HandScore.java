package sts1solver.fast.vanilla;

/** Two cheap ordering hints. Printed block is optimistic because spending
 * energy on one option may make another unaffordable. Never a proof. */
final class HandScore {
    static long rank(Combat c,boolean next,boolean boundary,int value,int position,
                     int required,int threat,int block,int missing) {
        State s=c.s;
        int ready=0,guard=0;
        for(int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if(f.turnCost==-2 || !f.free && f.turnCost>s.energy) continue;
            ready++;
            guard+=Math.max(0,f.block);
        }
        int energy=Math.min(16,s.energy+("Calm".equals(s.stance)?2:0));
        long base=(next?128L:64L)*value-8L*s.consumed-130L*required+5L*position;
        long hand=boundary?40L*ready+24L*energy:24L*ready+48L*energy;
        if(!next) return base+hand-(boundary?0:24L*Math.max(0,missing-guard)/(1+s.energy));
        int future=exposure(c,threat,block+guard);
        return boundary?base+2*hand-8L*future:base+hand-24L*future/(1+s.energy);
    }

    // Spend block, then Buffer, in displayed hit order. A partially
    // blocked hit can cross the Torii threshold independently of the rest.
    private static int exposure(Combat c,int threat,int block) {
        if(threat<=block) return 0;
        State s=c.s;
        int buffer=s.player.power("Buffer");
        boolean torii=s.relic("Torii"),rod=s.relic("TungstenRod");
        if(buffer==0 && !torii && !rod) return threat-block;
        int loss=0;
        for(Unit u:s.enemies) {
            if(u.attack<0 || !u.alive() || u.power("Poison")>=u.hp) continue;
            int damage=c.incoming(u,u.attack);
            if(damage<=0) continue;
            int count=Math.max(1,u.hits);
            int stopped=Math.min(count,block/damage);
            block-=stopped*damage;
            count-=stopped;
            if(count==0) continue;
            if(block>0) {
                count--;
                if(buffer>0) buffer--;
                else loss+=hit(damage-block,torii,rod);
                block=0;
            }
            stopped=Math.min(buffer,count);
            buffer-=stopped;
            loss+=(count-stopped)*hit(damage,torii,rod);
        }
        return loss;
    }
    private static int hit(int damage,boolean torii,boolean rod) {
        return (torii && damage<=5?1:damage)-(rod?1:0);
    }
}
