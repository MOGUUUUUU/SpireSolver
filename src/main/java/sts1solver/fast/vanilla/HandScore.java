package sts1solver.fast.vanilla;

/** Two cheap ordering hints. Printed block is optimistic because spending
 * energy on one option may make another unaffordable. Never a proof. */
final class HandScore {
    // Grand Finale cannot be played until the draw pile is empty. Credit
    // progress toward that window, including double damage banked for later.
    // Only ranks live positions. Completed wins still use VictoryOrder.
    static long finale(State s,int threat,int left,boolean boundary,boolean retry) {
        Unit p=s.player;
        int multiplier=p.has("Double Damage")?2:1;
        boolean held=false,wraith=false;
        int support=0;
        for(int i=0;i<s.hand.n;i++) {
            switch(s.card(s.hand.a[i]).kind) {
                case CardIndex.GRAND_FINALE: held=true; break;
                case CardIndex.WRAITH_FORM: wraith=true; break;
                case CardIndex.ACROBATICS: case CardIndex.PREPARED: case CardIndex.BACKFLIP:
                    support+=7; break;
                case CardIndex.ADRENALINE: case CardIndex.TACTICIAN: case CardIndex.REFLEX:
                    support+=5; break;
                case CardIndex.PHANTASMAL_KILLER: support+=10; break;
            }
        }
        int ready=held?multiplier*(s.draw.n==0?56:Math.max(0,38-3*s.draw.n)):0;
        int defense=(wraith?65:15*p.power("IntangiblePlayer"))+6*p.power("Dexterity")+
                (p.has("Artifact")?16:0)+2*Math.min(p.block,threat+10);
        int score=9*p.hp+defense+50*p.power("Phantasmal")+support+ready+5*s.energy+2*s.hand.n-left;
        if(boundary) score+=50*multiplier;
        else score-=2*Math.max(0,threat-p.block)/(1+Math.max(0,s.energy));
        // Vary discard orders more on the retry without consuming game RNG.
        return 100L*score+s.tacticalHash()%(retry?2500:1100);
    }

    static long rank(Combat c,boolean next,boolean warp,boolean boundary,int value,int position,
                     int required,int threat,int block,int missing) {
        State s=c.s;
        int ready=0,guard=0,strongest=0;
        for(int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if(f.turnCost==-2 || !f.free && f.turnCost>s.energy) continue;
            ready++;
            guard+=Math.max(0,f.block);
            strongest=Math.max(strongest,f.block);
        }
        if(warp) {
            // Even a free draw costs one count. At eleven the best
            // remaining block card is all the hand can offer directly.
            int plays=12-s.enemy(0).power("Time Warp");
            ready=Math.min(ready,plays);
            guard=Math.min(guard,plays*strongest);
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
