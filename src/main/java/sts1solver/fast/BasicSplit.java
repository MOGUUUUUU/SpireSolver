package sts1solver.fast;

import static sts1solver.fast.PhasePlanner.*;
import static sts1solver.fast.TurnPlanner.*;

/**
 * Ranking for one optional search on an unupgraded three-energy basic deck.
 * Estimates order the beam only. Actual damage, Weak/Frail rounding, splits
 * and draws are still computed by PhasePlanner for every retained line.
 */
final class BasicSplit {
    private BasicSplit() {}

    static int score(Input in,Position s,Deal deal,boolean concentrate) {
        State cards=deal.after;
        int count=cards.n+cards.draw+cards.discard;
        int strikes=0,following=0;
        boolean bash=false;
        for(long hand=cards.hand;hand!=0;hand>>>=4) {
            int kind=in.cards[(int)hand&15].kind;
            if(kind==STRIKE) strikes++;
            if(kind==BASH) bash=true;
        }
        // Only the known top of the draw pile can help the follow-up.
        int stop=Math.max(0,cards.draw-5);
        for(int i=cards.draw-1;i>=stop;i--) if(in.cards[cards.draw(i)].kind==STRIKE) following++;
        strikes=Math.min(3,strikes);
        following=Math.min(3,following);
        // Bash + Strike deals 8+9, or 12+9 against a vulnerable target.
        int hit=Math.max(strikes*6,bash?(strikes>0?17:8):0);
        int boosted=Math.max(strikes*9,bash?(strikes>0?21:12):0);
        int block=Math.min(15,deal.shield);
        if(s.wave.boss()) {
            int hp=s.enemy(0);
            boolean vulnerable=s.enemyVulnerable(0)>0;
            if(vulnerable) hit=boosted;
            // Block the first slam. Then set up a vulnerable target just
            // above half HP before the largest available burst.
            if(!s.tookSlam) return hp*12-hit*8-(s.wave.hit[0]>0?block*18:0)+count*25;
            if(s.wave.hit[0]>0) return (hp-hit)*42+s.loss*21+count*24;
            int gap=hp-get(s.maxHp,0)/2-1;
            if(s.wave.move[0]==4) return Math.abs(gap-34)*12+Math.max(0,gap-34)*16
                    -hit*7-(vulnerable?90:0)+s.loss*23+count*24;
            return Math.abs(gap-17)*22+(bash?0:210)-following*60-(strikes>0?120:0)
                    -(vulnerable?70:0)+s.loss*21+count*24;
        }
        int acid=0,total=0,disable=0,incoming=0,bonus=0,health=0;
        for(int j=0;j<s.wave.n;j++) {
            int hp=s.enemy(j),kind=s.kind(j),threshold=kind<=ACID?get(s.maxHp,j)/2:0;
            int burst=s.enemyVulnerable(j)==0?hit:boosted;
            if(s.playerWeak>0) burst=burst*2/3;
            incoming+=s.wave.hit[j];
            int left=hp-burst;
            if(left<=threshold) {
                // Killing or splitting the attacker skips its next action.
                int value=s.wave.hit[j]*14+(s.wave.weak[j]+s.wave.frail[j])*23
                        +(left<=0?100:(threshold-left)*6-70);
                disable=Math.max(disable,value);
            }
            if(s.enemyVulnerable(j)>0) bonus+=Math.min(hp,burst)*4;
            total+=hp+Math.max(0,threshold-10);
            health+=hp;
            if(kind==ACID || kind==SMALL_ACID) acid+=hp;
        }
        int exposed=Math.max(0,incoming-(s.frail>0?block*3/5:block));
        // The last continuation pass rewards concentrating attacks on
        // either family, even if the parent has split into two children.
        int focus=concentrate?5*Math.abs(2*acid-health):0;
        return s.loss*21+total*12+s.wave.n*146+exposed*14+s.playerWeak*58+s.frail*36
                -hit*7-Math.min(incoming,block)*3-disable-bonus+count*40+acid*4-20*following-focus;
    }
}
