package sts1solver.fast;

/** A settled one-turn finish. No draw, retrieval, generated plays or enemy
 * turns. Keep physical slots even when identical attacks can be interchanged.
 * The only reportable route is a victory attaining the supplied HP ceiling. */
public final class RecoveryFinish {
    public static final int UNUSED=0, ATTACK=1, BASH=2, CLEAVE=3, FEED=4,
            BANDAGE=5, REAPER=6, FLEX=7;
    public static final int MAX_ENEMIES=5, MAX_PLAYS=10, LIMIT=24000;

    public static final class Card {
        public final int kind,cost,damage,block,magic;
        public Card(int kind,int cost,int damage,int block,int magic) {
            this.kind=kind; this.cost=cost; this.damage=damage;
            this.block=block; this.magic=magic;
        }
        public boolean aimed() { return kind==ATTACK || kind==BASH || kind==FEED; }
        private boolean same(Card c) {
            return kind==c.kind && cost==c.cost && damage==c.damage && block==c.block && magic==c.magic;
        }
    }

    public static final class State {
        public int hp,maxHp,energy,block,strength,hand;
        private long enemies,armor,curl,vulnerable;

        private static int get(long v,int i) { return (int)(v>>>(10*i))&1023; }
        public int enemy(int i) { return get(enemies,i); }
        public int armor(int i) { return get(armor,i); }
        public int curl(int i) { return get(curl,i); }
        public int vulnerable(int i) { return get(vulnerable,i); }

        private void copy(State a) {
            hp=a.hp; maxHp=a.maxHp; energy=a.energy; block=a.block;
            strength=a.strength; hand=a.hand; enemies=a.enemies;
            armor=a.armor; curl=a.curl; vulnerable=a.vulnerable;
        }

        private void hit(Card c,int i) {
            int health=enemy(i);
            if(health==0) return;
            int damage=(c.damage+strength)*(vulnerable(i)>0?3:2)/2;
            int blocked=Math.min(damage,armor(i));
            long unit=1L<<(10*i);
            armor-=unit*blocked;
            // Reaper heals the sum of lastDamageTaken. A lethal hit never
            // counts excess damage, and a fully blocked one heals nothing.
            int lost=Math.min(health,damage-blocked);
            enemies-=unit*lost;
            if(c.kind==REAPER) hp=Math.min(maxHp,hp+lost);
            if(lost==health) {
                if(c.kind==FEED) { maxHp+=c.magic; hp+=c.magic; }
                return;
            }
            if(c.kind==BASH) vulnerable+=unit*c.magic;
            if(lost>0 && curl(i)>0) {
                long gain=unit*curl(i);
                armor+=gain;
                curl-=gain;
            }
        }
    }

    private final int limitHp,count;
    private final Card[] cards;
    private final State[] stack,answer;
    private final int[] earlier,indices,targets,best,bestTargets;
    private int size;
    private boolean searched;
    public int generated,expanded;

    public RecoveryFinish(int hp,int maxHp,int energy,int block,int limitHp,Card[] hand,
                          int[] enemies,int[] armor,int[] curl) {
        int n=hand.length;
        count=enemies.length;
        if(n<1 || n>MAX_PLAYS || count<1 || count>MAX_ENEMIES || armor.length!=count ||
                curl.length!=count || hp<=0 || hp>maxHp || hp>limitHp || energy<0)
            throw new IllegalArgumentException("Invalid finish");
        this.limitHp=limitHp;
        cards=hand.clone();
        earlier=new int[n]; indices=new int[n]; targets=new int[n];
        best=new int[n]; bestTargets=new int[n];
        stack=new State[n+1]; answer=new State[n+1];
        for(int i=0;i<=n;i++) { stack[i]=new State(); answer[i]=new State(); }
        State s=stack[0];
        s.hp=hp; s.maxHp=maxHp; s.block=block; s.energy=energy; s.hand=(1<<n)-1;
        for(int i=0;i<count;i++) {
            if(enemies[i]<1 || enemies[i]>1023 || armor[i]<0 || armor[i]>999 ||
                    curl[i]<0 || curl[i]>999) throw new IllegalArgumentException("Bad enemy");
            s.enemies|=(long)enemies[i]<<(10*i);
            s.armor|=(long)armor[i]<<(10*i);
            s.curl|=(long)curl[i]<<(10*i);
        }
        for(int i=0;i<n;i++) {
            Card c=cards[i];
            if(c.kind<UNUSED || c.kind>FLEX || c.kind!=UNUSED && c.cost<0 ||
                    c.damage<0 || c.damage>100 || c.block<0 || c.block>100 ||
                    c.magic<0 || c.magic>50) throw new IllegalArgumentException("Bad card");
            for(int j=0;j<i;j++) if(c.same(cards[j])) earlier[i]|=1<<j;
        }
    }

    public boolean solve() {
        if(!searched) { searched=true; search(0); }
        return size!=0;
    }
    public int length() { return size; }
    public State at(int step) { return answer[step]; }
    public int original(int step) { return best[step]; }
    public int slot(int step) { return Integer.bitCount(answer[step].hand & ((1<<best[step])-1)); }
    public int target(int step) { return bestTargets[step]; }

    private void search(int depth) {
        State s=stack[depth];
        if(s.enemies==0) {
            if(s.hp==limitHp && (size==0 || depth<size)) {
                size=depth;
                for(int i=0;i<=depth;i++) answer[i].copy(stack[i]);
                System.arraycopy(indices,0,best,0,size);
                System.arraycopy(targets,0,bestTargets,0,size);
            }
            return;
        }
        if(s.hand==0 || size!=0 && depth+1>=size) return;
        expanded++;
        for(int bits=s.hand;bits!=0;bits&=bits-1) {
            int i=Integer.numberOfTrailingZeros(bits);
            Card c=cards[i];
            if(c.kind==UNUSED || c.cost>s.energy || (earlier[i]&s.hand)!=0 ||
                    c.kind==BANDAGE && s.hp==s.maxHp) continue;
            boolean aimed=c.aimed();
            for(int t=aimed?0:-1;t<(aimed?count:0);t++) {
                if(generated>=LIMIT || size!=0 && depth+1>=size) return;
                if(aimed && s.enemy(t)==0) continue;
                generated++;
                indices[depth]=i; targets[depth]=t;
                State out=stack[depth+1];
                out.copy(s);
                out.hand^=1<<i; out.energy-=c.cost;
                out.block=Math.min(999,out.block+c.block);
                if(c.kind==FLEX) out.strength+=c.magic;
                else if(c.kind==BANDAGE) out.hp=Math.min(out.maxHp,out.hp+c.magic);
                else if(aimed) out.hit(c,t);
                else for(int j=0;j<count;j++) out.hit(c,j);
                search(depth+1);
            }
        }
    }
}
