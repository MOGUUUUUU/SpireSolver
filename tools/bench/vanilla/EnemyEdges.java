package sts1solver.search;

import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.powers.PoisonPower;
import com.megacrit.cardcrawl.powers.StrengthPower;
import java.util.Arrays;
import java.util.List;
import sts1solver.fast.vanilla.*;
import sts1solver.mirror.World;
import sts1solver.scenario.Synthetic;
import static sts1solver.fast.vanilla.EnemyCatalog.*;

/** Group deaths, poison timing, reactive hits, second waves and relic
 * interactions. Fixture adjustments are made only before the root import. */
final class EnemyEdges {
    private final World world;
    private final Combat c;
    private final int kind;
    private int count;

    static boolean has(int k) { return card(k)!=null; }
    private static String card(int k) {
        switch(k) {
            case FUNGI_BEAST: case LAGAVULIN: case LOOTER: case MUGGER:
            case WRITHING_MASS: case NEMESIS: case EXPLODER: case SENTRY:
            case CORRUPT_HEART: case BRONZE_AUTOMATON: case GREMLIN_LEADER:
            case HEALER: case CENTURION: case SPIRE_SHIELD: case SPIRE_SPEAR:
            case DONU: case DECA: case AWAKENED_ONE: case THE_COLLECTOR:
            case SLIME_BOSS: return "Strike_R";
            case BOOK_OF_STABBING: case GREMLIN_NOB: return "Flame Barrier";
            case DARKLING: case REPTOMANCER: return "Cleave";
            case BYRD: return "Whirlwind";
            case CHOSEN: return "Shrug It Off";
            case SPIKER: return "Iron Wave";
            default: return null;
        }
    }
    static Synthetic.Spec room(int k,int a) {
        Synthetic.Spec spec=EnemyCheck.spec(k,a);
        spec.deck=new String[10]; Arrays.fill(spec.deck,card(k));
        switch(k) {
            case FUNGI_BEAST:
                spec.monsters=new String[]{binary(k),binary(GREMLIN_FAT),binary(k)};
                spec.relics=new String[]{"Gremlin Horn","The Specimen"};
                break;
            case LOOTER: case MUGGER: spec.encounterKey="2 Thieves"; break;
            case BYRD: spec.encounterKey="3 Byrds"; break;
            case GREMLIN_NOB: spec.encounterKey="Colosseum Nobs"; break;
            case EXPLODER: spec.monsters=new String[]{binary(k),binary(SPIKER)}; break;
            case WRITHING_MASS:
                spec.relics=a%2==0?new String[]{"Omamori"}:new String[]{"Darkstone Periapt","CeramicFish"};
                break;
            default: break;
        }
        if(k==BYRD || k==THE_COLLECTOR || k==SLIME_BOSS || k==REPTOMANCER)
            spec.relics=new String[]{"Philosopher's Stone"};
        return spec;
    }
    private static void poison(AbstractMonster m,int n) {
        m.addPower(new PoisonPower(m,AbstractDungeon.player,n));
    }
    static void run(World world,int k) {
        List<AbstractMonster> room=AbstractDungeon.getMonsters().monsters;
        AbstractMonster m=room.get(EnemyCheck.slot(k));
        switch(k) {
            case FUNGI_BEAST:
                for(AbstractMonster u:room) if(u.id.equals(m.id)) { u.currentHealth=2; poison(u,3); }
                break;
            case LAGAVULIN: case NEMESIS: poison(m,6); break;
            case BOOK_OF_STABBING: m.currentHealth=3; break;
            case DARKLING: for(AbstractMonster u:room) u.currentHealth=1; break;
            case GREMLIN_LEADER: case BRONZE_AUTOMATON: case SPIRE_SHIELD: case SPIRE_SPEAR:
            case DONU: case DECA: case HEALER: case SENTRY: m.currentHealth=1; break;
            case CENTURION: m.currentHealth=m.maxHealth-35; break;
            case LOOTER: case MUGGER: AbstractDungeon.player.gold=25; break;
            case AWAKENED_ONE:
                m.currentHealth=2; poison(m,4);
                AbstractDungeon.player.addPower(new StrengthPower(AbstractDungeon.player,340));
                AbstractDungeon.player.hand.applyPowers();
                break;
            case CORRUPT_HEART: m.getPower("Invincible").amount=1; break;
            case WRITHING_MASS:
                m.setMove((byte)4,AbstractMonster.Intent.STRONG_DEBUFF);
                m.createIntent();
                break;
            case SLIME_BOSS: m.currentHealth=18; break;
            case THE_COLLECTOR: case REPTOMANCER:
                AbstractDungeon.player.addPower(new StrengthPower(AbstractDungeon.player,45));
                AbstractDungeon.player.hand.applyPowers();
                break;
            default: break;
        }
        new EnemyEdges(world,k).trace();
    }
    private EnemyEdges(World world,int k) {
        this.world=world; this.kind=k; this.c=new Combat(VanillaSnapshot.capture());
    }
    private void play(int target) {
        for(Action a:Legal.actions()) if(a.isCard() && a.targetIndex==target && card(kind).equals(a.cardId)) {
            EnemyCheck.step="action "+(++count)+" "+a.cardId;
            EnemyCheck.advance(world,c,a,Move.play(a.handIndex,target));
            return;
        }
        throw new AssertionError("No card for "+target);
    }
    private void end(int n) {
        for(int i=0;i<n && !c.s.ended;i++) {
            EnemyCheck.step="action "+(++count);
            EnemyCheck.advance(world,c,Action.endTurn(),Move.END_TURN);
        }
    }
    private void trace() {
        int pos=EnemyCheck.slot(kind);
        switch(kind) {
            case FUNGI_BEAST:
                end(1);
                Unit survivor=c.s.enemies[1];
                if(survivor.hp!=survivor.maxHp || survivor.power("Poison")!=6)
                    throw new AssertionError("New poison ticked before next enemy round");
                end(6); break;
            case LAGAVULIN: case NEMESIS: case LOOTER: case MUGGER:
            case EXPLODER: case CENTURION: end(7); break;
            case WRITHING_MASS:
                end(1);
                int count=0;
                for(com.megacrit.cardcrawl.cards.AbstractCard f:AbstractDungeon.player.masterDeck.group)
                    if("Parasite".equals(f.cardID)) count++;
                if(count!=c.s.vars.get("master.Parasite")) throw new AssertionError("Parasite registration");
                end(3); break;
            case CHOSEN: end(2); play(-1); end(3); break;
            case AWAKENED_ONE:
                end(1); play(pos);
                if(!c.s.ended) throw new AssertionError("Awakened One revived twice");
                break;
            case BRONZE_AUTOMATON: end(3); play(EnemyCheck.slot(kind)); break;
            case THE_COLLECTOR:
                end(1); play(EnemyCheck.slot(TORCH_HEAD)); end(10); break;
            case REPTOMANCER:
                end(1); play(-1); end(8); break;
            case DARKLING: case BYRD: case BOOK_OF_STABBING: case GREMLIN_NOB:
                play(-1); end(4); break;
            case CORRUPT_HEART:
                play(pos); play(pos); end(1);
                if(c.s.enemies[pos].power("Invincible")<200) throw new AssertionError("Damage cap did not reset");
                break;
            default: play(pos); end(6);
        }
    }
}
