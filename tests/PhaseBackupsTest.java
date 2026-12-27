package sts1solver.search;

import sts1solver.fast.PhasePlanner.Position;
import sts1solver.fast.PhasePlanner.Proposal;
import sts1solver.search.NativeTactics.PhaseBackups;

/** Check replay ordering without creating a world or executing any actions. */
public final class PhaseBackupsTest {
    private static Proposal win(int move,int loss,int potions,int round) {
        Proposal p=new Proposal();
        p.win=true; p.loss=loss; p.used=potions; p.round=round;
        p.moves=new int[]{move};
        p.checkpoints=new Position[]{new Position()};
        return p;
    }

    private static void check(boolean ok,String message) {
        if(!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        PhaseBackups backups=new PhaseBackups();
        Proposal a=win(1,20,0,4),b=win(2,19,1,6),c=win(3,19,0,8),d=win(4,19,0,7);
        Position checkpoint=b.checkpoints[0];
        backups.displaced(a,b);
        backups.displaced(b,c);
        backups.displaced(c,d);
        check(backups.next()==c,"Try the best earlier victory first");
        check(backups.next()==b,"The next distinct victory remains available");
        check(backups.next()==null,"At most two extra replays");
        check(b.checkpoints[0]==checkpoint && b.moves[0]==2,"Preserve the original proposal");

        Proposal defeat=win(5,50,0,10);
        defeat.win=false;
        Proposal incomplete=win(6,21,0,5);
        incomplete.checkpoints[0]=null;
        backups.displaced(null,b);
        backups.displaced(defeat,b);
        backups.displaced(incomplete,b);
        backups.displaced(b,defeat);
        backups.displaced(c,b);
        backups.displaced(c,win(7,19,0,8));
        check(backups.next()==null,"Only fully bound, strictly displaced wins are eligible");

        // Separate passes own separate arrays even for identical card lines.
        backups.displaced(a,b);
        backups.displaced(b,win(1,18,0,3));
        check(backups.next()==b && backups.next()==null,"Never retry the same moves as the winner");
        backups.displaced(a,win(1,18,0,3));
        check(backups.next()==null,"Do not queue adjacent duplicates");
        System.out.println("PhaseBackupsTest OK");
    }
}
