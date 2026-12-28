package sts1solver.probe;

/** Score comparisons only. The headless harness separately verifies each replay. */
public final class GuardQualityTest {
    private static void reject(String name,int startHp,int hp,int potions,int turn) {
        try {
            BattleBench.guardQuality(name,startHp,hp,potions,turn);
        } catch(IllegalStateException expected) {
            return;
        }
        throw new AssertionError("Accepted "+name+" "+hp+"/"+potions+"/"+turn);
    }

    public static void main(String[] args) {
        assert "tied".equals(BattleBench.guardQuality("bash-order",80,80,0,1));
        assert "tied".equals(BattleBench.guardQuality("heal-bandage",65,69,0,1));
        assert "tied".equals(BattleBench.guardQuality("heal-strength",65,71,0,1));
        assert "tied".equals(BattleBench.guardQuality("wounded-blood",65,71,0,8));
        reject("wounded-blood",65,70,0,1);
        assert "tied".equals(BattleBench.guardQuality("a20-two",80,80,0,1));
        assert "tied".equals(BattleBench.guardQuality("a20-two",80,80,0,9));
        assert "tied".equals(BattleBench.guardQuality("eruption-order",80,80,0,2));
        assert "improved".equals(BattleBench.guardQuality("heal-strength",65,72,1,2));
        reject("heal-strength",65,70,0,1);
        reject("a20-two",80,79,0,1);
        reject("a20-two",80,80,1,1);
        reject("bash-order",80,80,0,0);
        reject("bash-order",80,80,-1,1);
    }
}
