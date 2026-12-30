package sts1solver.search;

import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.powers.ArtifactPower;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import java.io.File;
import java.util.Arrays;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.*;
import sts1solver.mirror.World;
import sts1solver.util.Log;
import static sts1solver.fast.vanilla.CardIndex.*;

/** Native multi-step oracles. Each test reuses an untouched fork point,
 * advances a persistent numerical state, and also imports each intermediate
 * decision to check that a resumed search can still take the same edge. */
public final class CardInteractions {
    private static final int END=0,CHAOS=999;
    private static final String CASES=System.getProperty("vanilla.cases","");
    private static final int[] DECK={STRIKE_R,DEFEND_R,STRIKE_G,DEFEND_G,STRIKE_B,DEFEND_B,
            STRIKE_P,DEFEND_P,BASH,SHRUG_IT_OFF,ANGER,NEUTRALIZE,DEFLECT,SLICE};
    private static int started,errors,actions,branches,choices;
    private static String label,step;

    private static int[] hand(int... values) { return values; }
    private static int pick(int kind,int rank) { return kind+1000*rank; }
    private static Move decision(State s,int code) {
        if (code==END) return Move.END_TURN;
        if (code==CHAOS) return Move.drink(0,-1);
        int kind=code%1000,rank=code/1000;
        if (kind==END) return Move.END_TURN.with(new int[]{rank});
        for (int i=0;i<s.hand.n;i++) {
            Face f=s.card(s.hand.a[i]);
            if (f.kind==kind) {
                int target=-1;
                if (f.aimed()) for (int j=0;j<s.enemies.length;j++) if (s.enemy(j).alive()) {target=j;break;}
                return Move.play(i,target,rank==0?new int[0]:new int[]{rank});
            }
        }
        throw new AssertionError("Missing "+id(kind)+" in "+s);
    }

    private static void play(World w,int[] hand,int[] draw,int[] moves) {
        AbstractPlayer p=AbstractDungeon.player;
        AbstractMonster m=AbstractDungeon.getMonsters().monsters.get(0);
        p.hand.clear(); p.drawPile.clear(); p.discardPile.clear(); p.exhaustPile.clear();
        EnergyPanel.totalCount=18;
        for (int k:hand) CardProbe.add(p.hand,Math.abs(k),k<0);
        for (int i=draw.length-1;i>=0;i--) CardProbe.add(p.drawPile,Math.abs(draw[i]),draw[i]<0);
        for (int k:new int[]{STRIKE_R,DEFEND_B,NEUTRALIZE,DEFEND_R}) CardProbe.add(p.discardPile,k,false);
        if (label.startsWith("artifact")) m.powers.add(new ArtifactPower(m,1));
        if (label.startsWith("blocked-end-")) {
            AbstractDungeon.getMonsters().monsters.remove(1);
            m.currentBlock=16;
            if (label.endsWith("-relic")) p.relics.add(new com.megacrit.cardcrawl.relics.Orichalcum());
            if (label.endsWith("-barricade")) m.powers.add(new com.megacrit.cardcrawl.powers.BarricadePower(m));
        }
        if (label.equals("mark-lethal-block")) {
            m.currentHealth=21;
            m.currentBlock=10;
        }
        if (label.startsWith("beat-block-")) {
            m.powers.add(new com.megacrit.cardcrawl.powers.BeatOfDeathPower(m,2));
            p.currentBlock=24;
        }
        if (label.startsWith("puzzle-")) p.relics.add(new com.megacrit.cardcrawl.relics.CentennialPuzzle());
        if (label.startsWith("branch-")) p.relics.add(new com.megacrit.cardcrawl.relics.DeadBranch());
        if (label.startsWith("branch-chaos-")) {
            com.megacrit.cardcrawl.potions.DistilledChaosPotion potion=new com.megacrit.cardcrawl.potions.DistilledChaosPotion();
            potion.setAsObtained(0);
            p.potions.set(0,potion);
        }
        if (label.startsWith("tongs-")) p.relics.add(new com.megacrit.cardcrawl.relics.WarpedTongs());
        if (label.startsWith("tongs-horn")) {
            m.currentHealth=3;
            p.relics.add(new com.megacrit.cardcrawl.relics.MercuryHourglass());
            p.relics.add(new com.megacrit.cardcrawl.relics.GremlinHorn());
        }
        if (label.startsWith("ink-return")) {
            com.megacrit.cardcrawl.relics.InkBottle ink=new com.megacrit.cardcrawl.relics.InkBottle();
            ink.counter=9;
            p.relics.add(ink);
        }
        if (label.startsWith("confusion-")) p.powers.add(new com.megacrit.cardcrawl.powers.ConfusionPower(p));
        if (label.endsWith("-frail")) p.powers.add(new com.megacrit.cardcrawl.powers.FrailPower(p,3,false));
        if (label.startsWith("echo-over-")) {
            if (label.contains("-single-")) AbstractDungeon.getMonsters().monsters.remove(1);
            if (label.contains("-focus-")) p.powers.add(new com.megacrit.cardcrawl.powers.FocusPower(p,1));
            if (label.contains("-armor-")) m.powers.add(new com.megacrit.cardcrawl.powers.PlatedArmorPower(m,2));
            if (label.contains("-slow-")) m.powers.add(new com.megacrit.cardcrawl.powers.SlowPower(m,0));
            if (label.contains("-malleable-")) m.powers.add(new com.megacrit.cardcrawl.powers.MalleablePower(m));
            if (label.contains("-relic-")) {
                p.relics.add(new com.megacrit.cardcrawl.relics.CrackedCore());
                p.relics.add(new com.megacrit.cardcrawl.relics.GoldPlatedCables());
                p.relics.add(new com.megacrit.cardcrawl.relics.DataDisk());
                p.relics.add(new com.megacrit.cardcrawl.relics.EmotionChip());
            }
            for (int i=0;i<2;i++) {
                com.megacrit.cardcrawl.orbs.Lightning orb=new com.megacrit.cardcrawl.orbs.Lightning();
                p.orbs.set(i,orb);
                AbstractDungeon.actionManager.orbsChanneledThisCombat.add(orb);
            }
        }
        if (label.startsWith("last-status-")) {
            m.currentHealth=1;
            AbstractDungeon.getMonsters().monsters.remove(1);
        }
        if (label.startsWith("duplicate-")) p.powers.add(new com.megacrit.cardcrawl.powers.DuplicationPower(p,1));
        if (label.startsWith("corpse")) { m.currentHealth=5; m.maxHealth=36; }
        if (label.startsWith("corpse-timing")) m.currentHealth=6;
        if (label.equals("lethal-headbutt")) {
            m.currentHealth=14;
            AbstractDungeon.getMonsters().monsters.get(1).currentHealth=5;
        }
        if (label.startsWith("chemical-")) {
            p.relics.add(new com.megacrit.cardcrawl.relics.ChemicalX());
            EnergyPanel.totalCount=label.startsWith("chemical-zero-")?0:4;
        }
        if (label.startsWith("x-")) {
            EnergyPanel.totalCount=3;
            if (label.startsWith("x-necro-")) {
                com.megacrit.cardcrawl.relics.Necronomicon necro=new com.megacrit.cardcrawl.relics.Necronomicon();
                p.relics.add(necro);
                necro.atTurnStart();
                p.relics.add(new com.megacrit.cardcrawl.relics.ChemicalX());
            }
            // Nib and Shuriken must update after the hit values were
            // prepared. Ink Bottle should still draw on a lethal attack.
            com.megacrit.cardcrawl.relics.PenNib nib=new com.megacrit.cardcrawl.relics.PenNib();
            com.megacrit.cardcrawl.relics.Shuriken shuriken=new com.megacrit.cardcrawl.relics.Shuriken();
            com.megacrit.cardcrawl.relics.InkBottle ink=new com.megacrit.cardcrawl.relics.InkBottle();
            nib.counter=ink.counter=9;
            shuriken.counter=2;
            p.relics.add(nib); p.relics.add(shuriken); p.relics.add(ink);
            p.powers.add(new com.megacrit.cardcrawl.powers.PenNibPower(p,1));
            if (label.startsWith("x-final-")) {
                m.currentHealth=15;
                if (label.endsWith("skewer")) AbstractDungeon.getMonsters().monsters.remove(1);
                else AbstractDungeon.getMonsters().monsters.get(1).currentHealth=26;
            }
        }
        if (label.startsWith("exhume-")) {
            CardProbe.add(p.exhaustPile,EXHUME,false);
            if (!label.equals("exhume-only")) CardProbe.add(p.exhaustPile,STRIKE_R,false);
            CardProbe.add(p.exhaustPile,EXHUME,true);
            if (label.equals("exhume-duplicates")) {
                CardProbe.add(p.exhaustPile,STRIKE_R,false).modifyCostForCombat(-1);
                CardProbe.add(p.exhaustPile,STRIKE_R,true);
                CardProbe.add(p.exhaustPile,EXHUME,false);
            }
        }
        if (label.startsWith("grave-cost")) {
            CardProbe.add(p.discardPile,STRIKE_B,false);
            CardProbe.add(p.discardPile,STRIKE_B,false).modifyCostForCombat(-1);
            CardProbe.add(p.discardPile,STRIKE_B,true);
        }
        if (label.startsWith("seek-duplicates")) {
            p.drawPile.group.get(0).modifyCostForCombat(-1);
            p.drawPile.group.get(1).freeToPlayOnce=true;
        }
        if (label.startsWith("hand-cost")) {
            p.hand.group.get(1).modifyCostForCombat(-1);
            p.hand.group.get(2).setCostForTurn(0);
        }
        if (label.equals("upgrade-discount-exhaust")) p.hand.group.get(0).modifyCostForCombat(-2);
        if (label.equals("upgrade-discount-hand")) p.hand.group.get(1).modifyCostForCombat(-2);
        if (label.equals("streamline-discount")) p.hand.group.get(0).setCostForTurn(1);
        if (label.startsWith("free-")) p.hand.group.get(1).freeToPlayOnce=true;
        p.hand.applyPowers(); m.applyPowers();
        State prediction=VanillaCheck.capture();
        VanillaCompare.Physical physical=new VanillaCompare.Physical();
        String initial=VanillaCompare.mismatch(prediction,physical);
        if (initial!=null) throw new AssertionError("import: "+initial);
        for (int i=0;i<moves.length;i++) {
            int code=moves[i];
            if (code<0) {
                boolean held=false;
                for(int j=0;j<prediction.hand.n;j++) if (prediction.card(prediction.hand.a[j]).kind==-code) held=true;
                if (!held) continue;
                code=-code;
            }
            step="step "+(i+1)+" "+(code==CHAOS?"Distilled Chaos":code%1000==END?"END":id(code%1000));
            Move move=decision(prediction,code);
            State cold=VanillaCheck.capture();
            VanillaCompare.Physical resumed=new VanillaCompare.Physical();
            String checkpoint=VanillaCompare.mismatch(cold,resumed);
            if (checkpoint!=null) throw new AssertionError("recapture: "+checkpoint);
            State sibling=prediction.copy(),frozen=prediction.copy();
            Combat other=new Combat(sibling);
            other.step(move);
            if (!prediction.same(frozen)) throw new AssertionError("branch modified its parent");
            new Combat(cold).step(move);
            Combat c=VanillaCheck.run(prediction,move);
            w.trimPresentation();
            if (Boolean.getBoolean("cards.trace") && label.startsWith("echo-")) {
                for (int j=0;j<prediction.hand.n && j<p.hand.size();j++) {
                    Face h=prediction.card(prediction.hand.a[j]);
                    if (h.kind==THUNDER_STRIKE || h.kind==BLIZZARD) Log.info("CARD ORBS "+label+" "+step+
                            " "+h.id+" "+h.damage+"/"+h.magic+" actual="+p.hand.group.get(j).baseDamage+
                            "/"+p.hand.group.get(j).baseMagicNumber+" channeled="+
                            AbstractDungeon.actionManager.orbsChanneledThisCombat.size());
                }
            }
            if (!sibling.same(prediction)) throw new AssertionError("duplicate numerical edge disagreed");
            String diff=VanillaCompare.mismatch(prediction,physical);
            if (diff!=null) throw new AssertionError(diff);
            if (label.equals("flurry-shield") && i==1) {
                Face shield=cold.card(cold.hand.a[0]);
                if (shield.kind!=SPIRIT_SHIELD || shield.block!=6 ||
                        !resumed.beforeFlurry(cold,shield,3) || resumed.beforeFlurry(cold,shield,0) ||
                        resumed.beforeFlurry(cold,shield,9) ||
                        physical.beforeFlurry(prediction,prediction.card(prediction.hand.a[0]),3))
                    throw new AssertionError("Spirit Shield display outside the return window");
            }
            if (label.equals("reboot-stack")) {
                if (i==0) {
                    int stale=0;
                    for (int j=0;j<prediction.draw.n;j++)
                        if (prediction.card(prediction.draw.a[j]).shuffleBlock!=0) stale++;
                    if (stale<4) throw new AssertionError("not enough Stack cards left by Reboot");
                } else if (i==1) {
                    int returned=0;
                    for (int j=0;j<prediction.hand.n;j++) {
                        Face f=prediction.card(prediction.hand.a[j]);
                        if (f.kind!=STACK) continue;
                        if (f.shuffleBlock!=0 || f.block!=prediction.discard.n ||
                                p.hand.group.get(j).baseBlock!=f.block) throw new AssertionError("stale Stack");
                        returned++;
                    }
                    if (returned==0) throw new AssertionError("no Stack returned");
                }
            }
            diff=VanillaCompare.mismatch(cold,resumed);
            if (diff!=null) throw new AssertionError("cold: "+diff);
            actions++;
            branches+=2;
            choices+=c.choices.windows().size();
        }
    }

    private static void line(String name,int[] hand,int... moves) { deck(name,hand,DECK,moves); }
    private static void deck(String name,int[] hand,int[] draw,int... moves) {
        if (!CASES.isEmpty() && !CASES.equals("all") && !Arrays.asList(CASES.split(",")).contains(name)) return;
        label=name;
        step="setup";
        started++;
        int bombIndex=VanillaCheck.capture().vars.get("card.bombIndex");
        World w=CardProbe.root.fork();
        Driver.begin();
        try {
            w.install();
            try { play(w,hand,draw,moves); }
            catch (RuntimeException|AssertionError failure) {
                errors++;
                Log.info("CARD FAIL "+name+" "+step+" "+failure);
                if (Boolean.getBoolean("cards.trace")) failure.printStackTrace();
            } finally { w.uninstall(); }
        } finally { Driver.end(); }
        if (World.anyInstalled() || Driver.isInstalled()) throw new AssertionError("mirror leaked");
        if (VanillaCheck.capture().vars.get("card.bombIndex")!=bombIndex)
            throw new AssertionError("Bomb ID counter escaped the mirror");
    }

    private static void exhaustQueues() {
        for(String suffix:new String[]{"single","relic","barricade"})
            line("blocked-end-"+suffix,hand(JUGGERNAUT,METALLICIZE,FEEL_NO_PAIN,CARNAGE),
                    JUGGERNAUT,METALLICIZE,FEEL_NO_PAIN,END);
        line("blocked-end-double",hand(JUGGERNAUT,FEEL_NO_PAIN,DAZED,GHOSTLY_ARMOR),JUGGERNAUT,FEEL_NO_PAIN,END);
        line("blocked-end-vault",hand(JUGGERNAUT,FEEL_NO_PAIN,DAZED,VAULT),JUGGERNAUT,FEEL_NO_PAIN,VAULT);
        line("blocked-end-early",hand(JUGGERNAUT,METALLICIZE),JUGGERNAUT,METALLICIZE,END);
        deck("blocked-end-fire",hand(FIRE_BREATHING,DARK_EMBRACE,DAZED),
                hand(WOUND,STRIKE_R,DEFEND_R,STRIKE_R,DEFEND_R,STRIKE_R),FIRE_BREATHING,DARK_EMBRACE,END);
        // With no Branch the two draws must both fit. With Branch the
        // generated card arrives first, including on failed automatic plays.
        for(int top:new int[]{WOUND,DAZED,VOID_CARD,BURN,SLIMED,ASCENDERS_BANE,REGRET,CLASH,
                TACTICIAN,REFLEX,SENTINEL,IMPERVIOUS,STRIKE_R,HAVOC}) {
            for(String prefix:new String[]{"","branch-"})
                deck(prefix+"havoc-exhaust-"+id(top),hand(FEEL_NO_PAIN,DARK_EMBRACE,DARK_EMBRACE,HAVOC,DEFEND_R),
                        hand(top,WOUND,STRIKE_R,BASH,DEFEND_R),FEEL_NO_PAIN,DARK_EMBRACE,DARK_EMBRACE,HAVOC);
        }
        for(int lock:new int[]{BATTLE_TRANCE,BULLET_TIME}) {
            for(int follow:new int[]{ESCAPE_PLAN,SCRAPE})
                deck("blocked-draw-"+id(lock)+"-"+id(follow),hand(SHRUG_IT_OFF,lock,follow),
                        hand(DEFEND_R,STRIKE_R,BASH,DEFEND_R,STRIKE_R),SHRUG_IT_OFF,lock,follow);
            line("branch-double-fade-"+id(lock),hand(DARK_EMBRACE,FEEL_NO_PAIN,lock,DAZED,GHOSTLY_ARMOR),
                    DARK_EMBRACE,FEEL_NO_PAIN,lock,END);
            deck("trance-blocked-"+id(lock),hand(DARK_EMBRACE,lock,HAVOC,DEFEND_R),
                    lock==BATTLE_TRANCE?hand(STRIKE_R,STRIKE_R,STRIKE_R,WOUND,BASH):hand(WOUND,BASH),
                    DARK_EMBRACE,lock,HAVOC);
        }
        for(int top:new int[]{DAZED,ASCENDERS_BANE,WOUND,TACTICIAN,CLASH,SLIMED,SENTINEL,HAVOC}) {
            deck("branch-chaos-"+id(top),hand(FEEL_NO_PAIN,DARK_EMBRACE,CORRUPTION,DEFEND_R),
                    hand(top,STRIKE_R,DAZED,WOUND,BASH,DEFEND_R),
                    FEEL_NO_PAIN,DARK_EMBRACE,CORRUPTION,CHAOS);
            deck("branch-mayhem-"+id(top),hand(FEEL_NO_PAIN,DARK_EMBRACE,CORRUPTION,MAYHEM),
                    hand(STRIKE_R,DEFEND_R,STRIKE_R,DEFEND_R,STRIKE_R,top,WOUND,BASH),
                    FEEL_NO_PAIN,DARK_EMBRACE,CORRUPTION,MAYHEM,END);
        }
        deck("branch-chain-havoc",hand(FEEL_NO_PAIN,DARK_EMBRACE,HAVOC),
                hand(HAVOC,DAZED,WOUND,BASH,STRIKE_R),FEEL_NO_PAIN,DARK_EMBRACE,HAVOC);
        deck("havoc-evolve",hand(EVOLVE,DARK_EMBRACE,HAVOC),
                hand(WOUND,DAZED,VOID_CARD,BASH),EVOLVE,DARK_EMBRACE,HAVOC);
        deck("havoc-double",hand(DARK_EMBRACE,BURST,HAVOC),
                hand(WOUND,STRIKE_R,DAZED,BASH),DARK_EMBRACE,BURST,HAVOC);
        deck("branch-chaos-order",hand(DARK_EMBRACE,FEEL_NO_PAIN),
                hand(HAVOC,INFLAME,POMMEL_STRIKE,STRIKE_R,WOUND,DAZED),DARK_EMBRACE,FEEL_NO_PAIN,CHAOS);
        deck("branch-chaos-nested",hand(DARK_EMBRACE),
                hand(HAVOC,HAVOC,INFLAME,WOUND,STRIKE_R,DEFEND_R,BASH),DARK_EMBRACE,CHAOS);
        deck("mayhem-havoc-order",hand(MAYHEM,MAYHEM),
                hand(STRIKE_R,STRIKE_R,STRIKE_R,STRIKE_R,STRIKE_R,HAVOC,INFLAME,STRIKE_R),MAYHEM,MAYHEM,END);
        deck("omni-havoc-order",hand(DARK_EMBRACE,OMNISCIENCE),
                hand(WOUND,STRIKE_R,DAZED,HAVOC),DARK_EMBRACE,OMNISCIENCE);
        deck("trance-evolve-fade",hand(EVOLVE,DARK_EMBRACE,BATTLE_TRANCE,DAZED,CARNAGE),
                hand(DEFEND_R,DEFEND_R,DEFEND_R,WOUND,DAZED,STRIKE_R,BASH),EVOLVE,DARK_EMBRACE,BATTLE_TRANCE,END);
        deck("branch-trance-shuffle",hand(DARK_EMBRACE,BATTLE_TRANCE,DAZED,GHOSTLY_ARMOR),
                hand(STRIKE_R,DEFEND_R,STRIKE_R),DARK_EMBRACE,BATTLE_TRANCE,END);
        deck("branch-mayhem-havoc",hand(DARK_EMBRACE,FEEL_NO_PAIN,MAYHEM),
                hand(STRIKE_R,DEFEND_R,STRIKE_R,DEFEND_R,STRIKE_R,HAVOC,WOUND,BASH),
                DARK_EMBRACE,FEEL_NO_PAIN,MAYHEM,END);
        deck("branch-omni-wound",hand(DARK_EMBRACE,FEEL_NO_PAIN,OMNISCIENCE),
                hand(WOUND),DARK_EMBRACE,FEEL_NO_PAIN,OMNISCIENCE);
        deck("branch-fade-draw",hand(DARK_EMBRACE,FEEL_NO_PAIN,BATTLE_TRANCE,DAZED,ASCENDERS_BANE),
                hand(STRIKE_R,DEFEND_R,STRIKE_R,VOID_CARD,DAZED),DARK_EMBRACE,FEEL_NO_PAIN,BATTLE_TRANCE,END);
    }

    private static void red() {
        exhaustQueues();
        line("blood",hand(RUPTURE,BLOODLETTING,BLOOD_FOR_BLOOD,MASTERFUL_STAB,HEMOKINESIS),
                RUPTURE,BLOODLETTING,HEMOKINESIS,BLOOD_FOR_BLOOD,MASTERFUL_STAB,END);
        line("pain",hand(PAIN,PAIN,STRIKE_R,DEFEND_R,BLOOD_FOR_BLOOD),STRIKE_R,DEFEND_R,BLOOD_FOR_BLOOD,END);
        line("strength",hand(INFLAME,FLEX,LIMIT_BREAK,HEAVY_BLADE,WHIRLWIND),
                INFLAME,FLEX,LIMIT_BREAK,HEAVY_BLADE,WHIRLWIND,END);
        line("exhaust",hand(FEEL_NO_PAIN,DARK_EMBRACE,BURNING_PACT,SENTINEL,STRIKE_R),
                FEEL_NO_PAIN,DARK_EMBRACE,BURNING_PACT,END);
        line("fiend",hand(FEEL_NO_PAIN,DARK_EMBRACE,FIEND_FIRE,SENTINEL,STRIKE_R,DEFEND_R),
                FEEL_NO_PAIN,DARK_EMBRACE,FIEND_FIRE,END);
        deck("branch-pact",hand(CORRUPTION,BURNING_PACT,RAGE,OFFERING),hand(-POMMEL_STRIKE,DAZED),
                CORRUPTION,BURNING_PACT);
        line("branch-fiend",hand(FIEND_FIRE,BERSERK,STRIKE_R,DEFEND_R,BASH),FIEND_FIRE);
        line("branch-embrace",hand(DARK_EMBRACE,SECOND_WIND,DEFEND_R,DEFEND_R),DARK_EMBRACE,SECOND_WIND);
        line("branch-trance-fade",hand(DARK_EMBRACE,BATTLE_TRANCE,CARNAGE),DARK_EMBRACE,BATTLE_TRANCE,END);
        deck("branch-havoc-full",hand(CORRUPTION,HAVOC,BATTLE_TRANCE,DEFEND_R,DEFEND_R,DEFEND_R,DEFEND_R,
                DEFEND_R,DEFEND_R,DEFEND_R),hand(STRIKE_R,STRIKE_R,DAZED),CORRUPTION,BATTLE_TRANCE,HAVOC);
        deck("branch-havoc-dazed",hand(DARK_EMBRACE,HAVOC),hand(DAZED,STRIKE_R),DARK_EMBRACE,HAVOC);
        line("trance-fade",hand(DARK_EMBRACE,BATTLE_TRANCE,CARNAGE),DARK_EMBRACE,BATTLE_TRANCE,END);
        line("trance-exhaust",hand(DARK_EMBRACE,BATTLE_TRANCE,BURNING_PACT,DEFEND_R),
                DARK_EMBRACE,BATTLE_TRANCE,BURNING_PACT,END);
        line("branch-full",hand(-BURNING_PACT,STRIKE_R,STRIKE_R,STRIKE_R,STRIKE_R,STRIKE_R,STRIKE_R,
                STRIKE_R,STRIKE_R,STRIKE_R),BURNING_PACT);
        line("free-exhaust",hand(SEVER_SOUL,DEFEND_R),SEVER_SOUL,END);
        line("free-consume",hand(BURNING_PACT,DEFEND_R),BURNING_PACT,END);
        line("free-neglect",hand(STRIKE_R,DEFEND_R),STRIKE_R,END);
        line("corruption",hand(CORRUPTION,DEFEND_R,SHRUG_IT_OFF,DEFEND_G,SENTINEL),
                CORRUPTION,DEFEND_R,SHRUG_IT_OFF,DEFEND_G,SENTINEL,END);
        line("flame",hand(FLAME_BARRIER,BARRICADE,ENTRENCH,BODY_SLAM),BARRICADE,FLAME_BARRIER,ENTRENCH,BODY_SLAM,END);
        line("rage",hand(RAGE,STRIKE_R,BODY_SLAM,IRON_WAVE),RAGE,STRIKE_R,BODY_SLAM,IRON_WAVE,END);
        line("juggernaut",hand(JUGGERNAUT,DEFEND_R,IRON_WAVE,ENTRENCH),JUGGERNAUT,DEFEND_R,IRON_WAVE,ENTRENCH,END);
        line("double",hand(-DOUBLE_TAP,RAMPAGE,TWIN_STRIKE,STRIKE_R),DOUBLE_TAP,RAMPAGE,TWIN_STRIKE,STRIKE_R,END);
        line("combust",hand(COMBUST,-COMBUST,RUPTURE),COMBUST,COMBUST,RUPTURE,END,END);
        line("brutal",hand(BRUTALITY,DEMON_FORM,BRUTALITY),BRUTALITY,DEMON_FORM,BRUTALITY,END,END);
        deck("evolve",hand(EVOLVE,FIRE_BREATHING,SHRUG_IT_OFF),hand(WOUND,DAZED,PAIN,BURN,STRIKE_R,DEFEND_R),
                EVOLVE,FIRE_BREATHING,SHRUG_IT_OFF,END,END);
        deck("trance-evolve",hand(EVOLVE,BATTLE_TRANCE),hand(WOUND,DEFEND_R,STRIKE_R,ANGER,ANGER),EVOLVE,BATTLE_TRANCE,END);
        line("pact-necro",hand(BURNING_PACT,NECRONOMICURSE),BURNING_PACT,END);
        line("armaments",hand(ARMAMENTS,-SHRUG_IT_OFF,STRIKE_R,WOUND,DEFEND_R),pick(ARMAMENTS,1),END);
        line("dual-wield",hand(-DUAL_WIELD,STRIKE_R,DEFEND_R,INFLAME),pick(DUAL_WIELD,1),INFLAME,INFLAME,END);
        deck("havoc",hand(HAVOC,DEFEND_R),hand(SHRUG_IT_OFF,ANGER),HAVOC,END);
        line("artifact-red",hand(SHOCKWAVE,UPPERCUT),SHOCKWAVE,UPPERCUT,END);
        line("lethal-headbutt",hand(CLEAVE,HEADBUTT),CLEAVE,HEADBUTT);
        line("exhume-only",hand(EXHUME),EXHUME,END);
        line("exhume-one",hand(-EXHUME),EXHUME,STRIKE_R,END);
        line("exhume-duplicates",hand(EXHUME,-EXHUME,EXHUME),pick(EXHUME,1),STRIKE_R,
                pick(EXHUME,1),STRIKE_R,EXHUME,STRIKE_R,END);
        line("chemical-double",hand(DOUBLE_TAP,-WHIRLWIND),DOUBLE_TAP,WHIRLWIND,END);
        line("x-final-whirlwind",hand(WHIRLWIND),WHIRLWIND);
        line("x-nib-whirlwind",hand(WHIRLWIND),WHIRLWIND,END);
        line("x-necro-whirlwind",hand(-WHIRLWIND),WHIRLWIND,END);
        line("last-status-reckless",hand(RECKLESS_CHARGE),RECKLESS_CHARGE);
        line("last-status-wild",hand(WILD_STRIKE),WILD_STRIKE);
        deck("evolve-shuffle",hand(-EVOLVE,SHRUG_IT_OFF),hand(DAZED),EVOLVE,SHRUG_IT_OFF,END);
        deck("evolve-pommel",hand(-EVOLVE,-POMMEL_STRIKE),hand(DEFEND_R,WOUND),EVOLVE,POMMEL_STRIKE,END);
        line("upgrade-twice",hand(-ARMAMENTS,APOTHEOSIS,SEARING_BLOW,-SEARING_BLOW,BLOOD_FOR_BLOOD),
                ARMAMENTS,APOTHEOSIS,SEARING_BLOW,SEARING_BLOW,END);
        line("upgrade-discount-exhaust",hand(APOTHEOSIS,APOTHEOSIS),APOTHEOSIS,APOTHEOSIS,END);
        line("upgrade-discount-hand",hand(APOTHEOSIS,APOTHEOSIS),APOTHEOSIS,APOTHEOSIS,END);
        line("juggernaut-true-grit",hand(JUGGERNAUT,TRUE_GRIT,STRIKE_R,DEFEND_R,CLEAVE,STRIKE_R),JUGGERNAUT,TRUE_GRIT,END);
        deck("mayhem-brutality",hand(MAYHEM,BRUTALITY),hand(DEFEND_R,STRIKE_R,DEFEND_R,STRIKE_R,DEFEND_R,HEMOKINESIS,INFLAME),
                MAYHEM,BRUTALITY,END);
        deck("upgrade-all",hand(BURNING_PACT,SEARING_BLOW,-APOTHEOSIS,STACK,SPIRIT_SHIELD,SHRUG_IT_OFF),
                hand(BURN,GENETIC_ALGORITHM,RITUAL_DAGGER,SEARING_BLOW,STRIKE_R),
                BURNING_PACT,APOTHEOSIS,SHRUG_IT_OFF,STACK,SPIRIT_SHIELD,END);
    }

    private static void green() {
        line("poison",hand(ENVENOM,BANE,-CATALYST,POISONED_STAB,BOUNCING_FLASK),
                ENVENOM,POISONED_STAB,BANE,CATALYST,BOUNCING_FLASK,END);
        line("poison-plain",hand(ENVENOM,BANE,CATALYST),ENVENOM,BANE,CATALYST,END);
        line("corpse",hand(CORPSE_EXPLOSION,STRIKE_G),CORPSE_EXPLOSION,STRIKE_G,END);
        line("corpse-poison",hand(CORPSE_EXPLOSION),CORPSE_EXPLOSION,END);
        line("corpse-timing",hand(CORPSE_EXPLOSION,DAGGER_SPRAY),CORPSE_EXPLOSION,DAGGER_SPRAY,END);
        line("artifact-poison",hand(PIERCING_WAIL,DARK_SHACKLES,LEG_SWEEP),PIERCING_WAIL,DARK_SHACKLES,LEG_SWEEP,END);
        line("artifact-corpse",hand(CORPSE_EXPLOSION,NOXIOUS_FUMES),CORPSE_EXPLOSION,NOXIOUS_FUMES,END,END);
        line("shiv",hand(AFTER_IMAGE,A_THOUSAND_CUTS,ACCURACY,BLADE_DANCE,CHOKE),
                AFTER_IMAGE,A_THOUSAND_CUTS,ACCURACY,CHOKE,BLADE_DANCE,SHIV,SHIV,SHIV,END);
        line("powers",hand(FOOTWORK,WRAITH_FORM,DODGE_AND_ROLL,BLUR,CALTROPS),
                FOOTWORK,WRAITH_FORM,DODGE_AND_ROLL,BLUR,CALTROPS,END,END);
        line("burst",hand(-BURST,DEFEND_G,BACKFLIP,DASH),BURST,DEFEND_G,BACKFLIP,DASH,END);
        deck("burst-secret-weapon",hand(BURST,SECRET_WEAPON),hand(STRIKE_G),BURST,SECRET_WEAPON,STRIKE_G);
        deck("burst-secret-technique",hand(BURST,SECRET_TECHNIQUE),hand(DEFEND_G),BURST,SECRET_TECHNIQUE,DEFEND_G);
        deck("confusion-agony",hand(-BACKFLIP),hand(ENDLESS_AGONY,-ENDLESS_AGONY),BACKFLIP,END);
        deck("confusion-eviscerate",hand(PREPARED,BACKFLIP),hand(STRIKE_G,EVISCERATE,-EVISCERATE),
                pick(PREPARED,1),BACKFLIP,END);
        deck("split-draw-limit",hand(SKIM,STRIKE_G,DEFEND_G,STRIKE_G,DEFEND_G,STRIKE_G,DEFEND_G,STRIKE_G),
                hand(ENDLESS_AGONY),SKIM,END);
        line("discard",hand(-PREPARED,TACTICIAN,REFLEX,EVISCERATE,SNEAKY_STRIKE),PREPARED,EVISCERATE,SNEAKY_STRIKE,END);
        deck("puzzle-end",hand(STRIKE_G,DEFEND_G,SLICE),hand(EVISCERATE,DEFEND_G,STRIKE_G,DEFEND_G,STRIKE_G,DEFEND_G,STRIKE_G,SLICE),END);
        deck("puzzle-burn",hand(STRIKE_G,BURN,DEFEND_G,SLICE),hand(EVISCERATE,DEFEND_G,STRIKE_G,DEFEND_G,STRIKE_G,DEFEND_G,STRIKE_G,SLICE),END);
        deck("discard-mind",hand(DAGGER_THROW,MIND_BLAST,STRIKE_G),hand(DEFEND_G,STRIKE_G,SLICE),DAGGER_THROW,END);
        deck("discard-mind-void",hand(DAGGER_THROW,MIND_BLAST,STRIKE_G),hand(VOID_CARD,STRIKE_G,SLICE),DAGGER_THROW,END);
        deck("discard-mind-draw",hand(PREPARED,MIND_BLAST,STRIKE_G),hand(DEFEND_G,STRIKE_G,SLICE),PREPARED,END);
        deck("discard-self",hand(PREPARED,EVISCERATE,STRIKE_G),hand(NEUTRALIZE),pick(PREPARED,3),END);
        deck("discard-both",hand(-PREPARED,EVISCERATE,-EVISCERATE,STRIKE_G),
                hand(NEUTRALIZE,DEFEND_G),PREPARED,END);
        line("discard-flight",hand(EVISCERATE,STORM_OF_STEEL,DEFEND_G,STRIKE_G,STRIKE_G),
                EVISCERATE,STORM_OF_STEEL,SHIV,END);
        line("discard-no-draw",hand(BULLET_TIME,BURST,-PREPARED,STRIKE_G,EVISCERATE,-SETUP),
                BULLET_TIME,BURST,pick(PREPARED,5),END);
        deck("discard-recapture",hand(PREPARED,PREPARED,DAGGER_THROW,STRIKE_G,STRIKE_G),
                hand(NEUTRALIZE,DEFEND_G,STRIKE_G,EVISCERATE),pick(PREPARED,3),pick(PREPARED,2),DAGGER_THROW,END);
        line("chemical-zero-malaise",hand(-MALAISE),MALAISE,END);
        line("chemical-copy",hand(BURST,-MALAISE),BURST,MALAISE,END);
        line("chemical-double-skewer",hand(DOUBLE_TAP,-SKEWER),DOUBLE_TAP,SKEWER,END);
        line("x-final-skewer",hand(SKEWER),SKEWER);
        line("x-nib-skewer",hand(SKEWER),SKEWER,END);
        line("x-necro-skewer",hand(-SKEWER),SKEWER,END);
        line("discard-all",hand(STORM_OF_STEEL,REFLEX,TACTICIAN,STRIKE_G,DEFEND_G),STORM_OF_STEEL,END);
        deck("endless",hand(ACROBATICS,STRIKE_G),hand(ENDLESS_AGONY,ENDLESS_AGONY,DEFEND_G,STRIKE_G),ACROBATICS,END);
        line("well-laid",hand(WELL_LAID_PLANS,STRIKE_G,DEFEND_G),WELL_LAID_PLANS,END);
        line("burst-nightmare",hand(-BURST,NIGHTMARE,-DASH,DEFEND_G,REFLEX),BURST,NIGHTMARE,END,DASH);
        line("well-laid-order",hand(-WELL_LAID_PLANS,STRIKE_G,DEFEND_G),WELL_LAID_PLANS,pick(END,5));
        line("well-laid-ethereal",hand(WELL_LAID_PLANS,DAZED,STRIKE_G),WELL_LAID_PLANS,pick(END,1));
        line("shield-ethereal",hand(PROTECT,SPIRIT_SHIELD,DAZED),END);
        line("body-ethereal",hand(FEEL_NO_PAIN,DEFEND_R,BODY_SLAM,DAZED,DAZED),FEEL_NO_PAIN,DEFEND_R,END);
        line("beat-block-power",hand(FEEL_NO_PAIN,BODY_SLAM),FEEL_NO_PAIN,BODY_SLAM,END);
        line("beat-block-skill",hand(DEFEND_R,BODY_SLAM),DEFEND_R,BODY_SLAM,END);
        line("beat-block-exhaust",hand(-TRUE_GRIT,BODY_SLAM),TRUE_GRIT,END);
        line("block-exhaust",hand(TRUE_GRIT,-BODY_SLAM),TRUE_GRIT,END);
        line("beat-block-attack",hand(STRIKE_R,BODY_SLAM),STRIKE_R,BODY_SLAM,END);
        line("beat-block-copy",hand(DOUBLE_TAP,STRIKE_R,BODY_SLAM),DOUBLE_TAP,STRIKE_R,BODY_SLAM,END);
        line("beat-block-discard-copy",hand(DOUBLE_TAP,STRIKE_R,BODY_SLAM),DOUBLE_TAP,STRIKE_R,END);
        line("beat-block-multi",hand(DOUBLE_TAP,STRIKE_R,STRIKE_R,DEFEND_R,BODY_SLAM),DOUBLE_TAP,STRIKE_R,END);
        line("beat-block-multi-power",hand(FEEL_NO_PAIN,STRIKE_R,DEFEND_R,BODY_SLAM),FEEL_NO_PAIN,END);
        line("beat-block-multi-sword",hand(DOUBLE_TAP,SWORD_BOOMERANG,STRIKE_R,DEFEND_R,BODY_SLAM),DOUBLE_TAP,SWORD_BOOMERANG,END);
        line("beat-block-double-plus",hand(-DOUBLE_TAP,STRIKE_R,BODY_SLAM),DOUBLE_TAP,STRIKE_R,END);
        line("beat-block-double-used",hand(-DOUBLE_TAP,STRIKE_R,STRIKE_R,BODY_SLAM),DOUBLE_TAP,STRIKE_R,STRIKE_R,END);
        line("beat-block-burst",hand(-BURST,INTIMIDATE,BODY_SLAM),BURST,INTIMIDATE,END);
        line("beat-block-discard-power",hand(FEEL_NO_PAIN,BODY_SLAM),FEEL_NO_PAIN,END);
        line("beat-block-copy-refresh",hand(DOUBLE_TAP,STRIKE_R,BODY_SLAM,DEFEND_R),DOUBLE_TAP,STRIKE_R,END);
        line("beat-block-corruption",hand(CORRUPTION,DEFEND_R,BODY_SLAM),CORRUPTION,DEFEND_R,BODY_SLAM,END);
        line("phantasm",hand(PHANTASMAL_KILLER,INFINITE_BLADES,TOOLS_OF_THE_TRADE),PHANTASMAL_KILLER,INFINITE_BLADES,TOOLS_OF_THE_TRADE,END,STRIKE_R);
        line("nightmare",hand(NIGHTMARE,-DASH,STRIKE_G),NIGHTMARE,END,DASH);
        line("setup",hand(SETUP,DASH,BACKFLIP),SETUP,BACKFLIP,DASH,END);
        line("bullet",hand(BULLET_TIME,DEFEND_G,DASH,QUICK_SLASH),BULLET_TIME,DEFEND_G,DASH,QUICK_SLASH,END);
        line("hand-cost-nightmare",hand(-NIGHTMARE,DASH,DASH,DASH),pick(NIGHTMARE,1),END,DASH);
        line("hand-cost-nightmare-free",hand(-NIGHTMARE,DASH,DASH,DASH),NIGHTMARE,END,DASH,DASH,DASH);
        line("hand-cost-discard",hand(-PREPARED,DASH,DASH,DASH,MADNESS),pick(PREPARED,211),MADNESS,DASH,END);
    }

    private static void blue() {
        line("storm",hand(STORM,HEATSINKS,FORCE_FIELD,BUFFER,LOOP),STORM,HEATSINKS,BUFFER,LOOP,FORCE_FIELD,END);
        line("echo",hand(ECHO_FORM,STRIKE_B),ECHO_FORM,STRIKE_B,END,STRIKE_R,DEFEND_R);
        deck("echo-claw",hand(ECHO_FORM),hand(CLAW,CLAW,-CLAW),ECHO_FORM,END,CLAW,CLAW,CLAW,END);
        deck("echo-genetic",hand(ECHO_FORM),hand(GENETIC_ALGORITHM),ECHO_FORM,END,GENETIC_ALGORITHM,END);
        deck("echo-steam",hand(ECHO_FORM),hand(STEAM_BARRIER),ECHO_FORM,END,STEAM_BARRIER,END);
        deck("echo-stack",hand(ECHO_FORM),hand(STACK,STRIKE_B,DEFEND_B,DEFEND_B,STRIKE_B),ECHO_FORM,END,STACK,END);
        deck("echo-stack-frail",hand(ECHO_FORM),hand(-STACK,STRIKE_B,DEFEND_B,DEFEND_B,STRIKE_B),
                ECHO_FORM,END,STACK,END);
        deck("echo-streamline",hand(ECHO_FORM),hand(STREAMLINE),ECHO_FORM,END,STREAMLINE,END);
        deck("echo-secret-weapon",hand(ECHO_FORM),hand(SECRET_WEAPON,DEFEND_B,DEFEND_B,DEFEND_B,DEFEND_B,STRIKE_B),
                ECHO_FORM,END,SECRET_WEAPON,STRIKE_B);
        line("streamline-discount",hand(STREAMLINE,ALL_FOR_ONE),STREAMLINE,ALL_FOR_ONE,STREAMLINE,END);
        deck("echo-lightning",hand(ECHO_FORM),hand(-ZAP,THUNDER_STRIKE),ECHO_FORM,END,ZAP,THUNDER_STRIKE,END);
        deck("echo-ball",hand(ECHO_FORM),hand(BALL_LIGHTNING,THUNDER_STRIKE),ECHO_FORM,END,BALL_LIGHTNING,END);
        deck("echo-over-ball",hand(ECHO_FORM),hand(BALL_LIGHTNING,THUNDER_STRIKE),ECHO_FORM,END,BALL_LIGHTNING,END);
        deck("echo-over-armor-ball",hand(ECHO_FORM),hand(BALL_LIGHTNING,THUNDER_STRIKE),ECHO_FORM,END,BALL_LIGHTNING,END);
        deck("echo-over-slow-ball",hand(ECHO_FORM),hand(BALL_LIGHTNING,THUNDER_STRIKE),ECHO_FORM,END,BALL_LIGHTNING,END);
        deck("echo-over-malleable-ball",hand(ECHO_FORM),hand(BALL_LIGHTNING,THUNDER_STRIKE),ECHO_FORM,END,BALL_LIGHTNING,END);
        deck("echo-over-slow-electro",hand(ECHO_FORM),hand(-ELECTRODYNAMICS,THUNDER_STRIKE),ECHO_FORM,END,ELECTRODYNAMICS,END);
        deck("echo-over-single-ball",hand(ECHO_FORM),hand(BALL_LIGHTNING,THUNDER_STRIKE),ECHO_FORM,END,BALL_LIGHTNING,END);
        deck("echo-over-focus-ball",hand(ECHO_FORM),hand(BALL_LIGHTNING,THUNDER_STRIKE),ECHO_FORM,END,BALL_LIGHTNING,END);
        deck("echo-over-relic-ball",hand(ECHO_FORM),hand(BALL_LIGHTNING,THUNDER_STRIKE),ECHO_FORM,END,BALL_LIGHTNING,END);
        deck("echo-over-single-focus-relic-ball",hand(-ECHO_FORM),hand(-BALL_LIGHTNING,THUNDER_STRIKE),
                ECHO_FORM,END,BALL_LIGHTNING,END);
        deck("echo-over-electro",hand(ECHO_FORM),hand(-ELECTRODYNAMICS,THUNDER_STRIKE),ECHO_FORM,END,ELECTRODYNAMICS,END);
        deck("echo-over-cold",hand(ECHO_FORM),hand(COLD_SNAP,BLIZZARD),ECHO_FORM,END,COLD_SNAP,END);
        deck("echo-over-zap",hand(ECHO_FORM),hand(ZAP,THUNDER_STRIKE),ECHO_FORM,END,ZAP,END);
        deck("echo-cold",hand(ECHO_FORM),hand(COLD_SNAP,BLIZZARD),ECHO_FORM,END,COLD_SNAP,BLIZZARD,END);
        deck("echo-frost",hand(ECHO_FORM),hand(GLACIER,BLIZZARD),ECHO_FORM,END,GLACIER,BLIZZARD,END);
        deck("echo-zap",hand(ECHO_FORM),hand(ZAP,THUNDER_STRIKE),ECHO_FORM,END,ZAP,END);
        deck("echo-slots",hand(ECHO_FORM,-CAPACITOR),hand(GLACIER,BLIZZARD),ECHO_FORM,CAPACITOR,END,GLACIER,END);
        deck("echo-chill",hand(ECHO_FORM),hand(CHILL,BLIZZARD),ECHO_FORM,END,CHILL,END);
        deck("echo-tempest",hand(ECHO_FORM),hand(TEMPEST,THUNDER_STRIKE),ECHO_FORM,END,TEMPEST,END);
        deck("echo-cool",hand(ECHO_FORM),hand(COOLHEADED,BLIZZARD),ECHO_FORM,END,COOLHEADED,END);
        deck("echo-rainbow",hand(ECHO_FORM),hand(RAINBOW,BLIZZARD,THUNDER_STRIKE),ECHO_FORM,END,RAINBOW,END);
        line("amplify",hand(AMPLIFY,DEFRAGMENT,ZAP,DUALCAST),AMPLIFY,DEFRAGMENT,ZAP,DUALCAST,END);
        line("rebound",hand(REBOUND,STREAMLINE,COOLHEADED),REBOUND,STREAMLINE,COOLHEADED,STREAMLINE,END);
        line("claws",hand(CLAW,CLAW,-CLAW,ALL_FOR_ONE),CLAW,CLAW,CLAW,ALL_FOR_ONE,CLAW,END);
        line("tongs-horn",hand(DEFEND_B),END);
        deck("tongs-horn-eligible",hand(DEFEND_B),hand(-COLD_SNAP,-DEFEND_B,-STRIKE_B,-CLAW,-BARRAGE,BEAM_CELL),END);
        deck("tongs-evolve",hand(EVOLVE),hand(WOUND,-STRIKE_R,-DEFEND_R,-BASH,-ANGER,DEFEND_R),EVOLVE,END);
        deck("tongs-evolve-eligible",hand(-EVOLVE),
                hand(WOUND,-STRIKE_R,-DEFEND_R,-BASH,ANGER,DEFEND_R,STRIKE_R),EVOLVE,END);
        line("ink-return",hand(ALL_FOR_ONE),ALL_FOR_ONE,NEUTRALIZE,END);
        line("mark-lethal-block",hand(PRESSURE_POINTS,PRESSURE_POINTS,STRIKE_P),
                PRESSURE_POINTS,PRESSURE_POINTS,STRIKE_P);
        line("ink-return-full",hand(ALL_FOR_ONE,STRIKE_B,STRIKE_B,STRIKE_B,STRIKE_B,STRIKE_B,STRIKE_B,STRIKE_B,STRIKE_B,STRIKE_B),
                ALL_FOR_ONE,END);
        line("orbs",hand(LOCK_ON,GLACIER,ZAP,ZAP,BARRAGE,BLIZZARD,THUNDER_STRIKE),
                LOCK_ON,GLACIER,ZAP,ZAP,BARRAGE,BLIZZARD,THUNDER_STRIKE,END);
        line("dark",hand(DARKNESS,-DARKNESS,RECURSION,DUALCAST),DARKNESS,DARKNESS,RECURSION,DUALCAST,END);
        line("plasma",hand(FUSION,LOOP,BIASED_COGNITION,STATIC_DISCHARGE),FUSION,LOOP,BIASED_COGNITION,STATIC_DISCHARGE,END,END);
        line("electric",hand(ELECTRODYNAMICS,ZAP,STATIC_DISCHARGE,MACHINE_LEARNING),ELECTRODYNAMICS,ZAP,STATIC_DISCHARGE,MACHINE_LEARNING,END,END);
        line("slots",hand(RAINBOW,CONSUME,CAPACITOR,GLACIER,-FISSION),RAINBOW,CONSUME,CAPACITOR,GLACIER,FISSION,END);
        line("fission",hand(RAINBOW,FISSION,THUNDER_STRIKE,BLIZZARD),RAINBOW,FISSION,THUNDER_STRIKE,BLIZZARD,END);
        line("ai",hand(CREATIVE_AI,HELLO_WORLD,EQUILIBRIUM,STRIKE_B),CREATIVE_AI,HELLO_WORLD,EQUILIBRIUM,END,END);
        line("multicast",hand(ZAP,MULTI_CAST),ZAP,MULTI_CAST,END);
        deck("reboot-stack",hand(REBOOT,STACK,STACK,STACK,STACK,STACK,STACK,STACK,STACK,STACK),
                hand(),REBOOT,END,STACK,END);
        line("chemical-dark",hand(DARKNESS,-MULTI_CAST),DARKNESS,MULTI_CAST,END);
        line("chemical-empty",hand(-MULTI_CAST,TEMPEST),MULTI_CAST,TEMPEST,END);
        line("chemical-zero-tempest",hand(-TEMPEST),TEMPEST,END);
        line("chemical-zero-defend",hand(-REINFORCED_BODY),REINFORCED_BODY,END);
        line("chemical-zero-blade",hand(-CONJURE_BLADE),CONJURE_BLADE,END,END);
        line("generate-power",hand(STORM,HEATSINKS,FORCE_FIELD,WHITE_NOISE,-WHITE_NOISE,CREATIVE_AI),
                STORM,HEATSINKS,WHITE_NOISE,WHITE_NOISE,CREATIVE_AI,FORCE_FIELD,END,END);
        deck("seek-status",hand(-SEEK),hand(-DEFEND_R,WOUND,DEFEND_R,PAIN,STRIKE_B,DEMON_FORM),pick(SEEK,5),END);
        deck("seek-duplicates",hand(-SEEK),hand(STRIKE_B,-STRIKE_B,STRIKE_B,STRIKE_B),
                pick(SEEK,8),STRIKE_B,STRIKE_B,END);
        deck("seek-duplicates-full",hand(-SEEK,ZAP,ZAP,ZAP,ZAP,ZAP,ZAP,ZAP,ZAP,ZAP),
                hand(STRIKE_B,-STRIKE_B,STRIKE_B,STRIKE_B),pick(SEEK,8),STRIKE_B,END);
        line("grave-cost-holo",hand(-HOLOGRAM,-HOLOGRAM),pick(HOLOGRAM,5),STRIKE_B,pick(HOLOGRAM,4),STRIKE_B,END);
        line("grave-cost-all",hand(ALL_FOR_ONE),ALL_FOR_ONE,STRIKE_B,END);
        deck("scrape",hand(SCRAPE),hand(REFLEX,TACTICIAN,DEFEND_R,ANGER,STRIKE_R,STRIKE_G),SCRAPE,END);
        deck("scrape-stack",hand(-SCRAPE),hand(DEFEND_R,STACK,-STACK,STACK,STACK),SCRAPE,END);
    }

    private static void purple() {
        line("flurry-shield",hand(SPIRIT_SHIELD,FLURRY_OF_BLOWS,INDIGNATION,DEFEND_P),
                FLURRY_OF_BLOWS,INDIGNATION,SPIRIT_SHIELD,END);
        line("stances",hand(MENTAL_FORTRESS,RUSHDOWN,FLURRY_OF_BLOWS,VIGILANCE,ERUPTION,EMPTY_FIST),
                MENTAL_FORTRESS,RUSHDOWN,FLURRY_OF_BLOWS,VIGILANCE,FLURRY_OF_BLOWS,ERUPTION,EMPTY_FIST,END);
        line("marks",hand(PRESSURE_POINTS,-PRESSURE_POINTS),PRESSURE_POINTS,PRESSURE_POINTS,END);
        line("shield",hand(TALK_TO_THE_HAND,WAVE_OF_THE_HAND,TANTRUM,HALT),TALK_TO_THE_HAND,WAVE_OF_THE_HAND,TANTRUM,HALT,END);
        line("mantra",hand(WORSHIP,PROSTRATE,PRAY,BRILLIANCE),WORSHIP,PROSTRATE,PRAY,BRILLIANCE,END);
        line("deva",hand(DEVA_FORM,DEVA_FORM,FASTING,DEVOTION),DEVA_FORM,DEVA_FORM,FASTING,DEVOTION,END,END);
        line("preserve",hand(ESTABLISHMENT,WINDMILL_STRIKE,PERSEVERANCE,SANDS_OF_TIME),
                ESTABLISHMENT,END,END,SANDS_OF_TIME);
        line("master",hand(MASTER_REALITY,CARVE_REALITY,EVALUATE,DECEIVE_REALITY,STUDY),
                MASTER_REALITY,CARVE_REALITY,EVALUATE,DECEIVE_REALITY,STUDY,END);
        line("scry",hand(WEAVE,NIRVANA,THIRD_EYE,FORESIGHT),WEAVE,NIRVANA,pick(THIRD_EYE,3),FORESIGHT,END);
        line("weave-after-cut",hand(WEAVE,-WEAVE,CUT_THROUGH_FATE),WEAVE,WEAVE,CUT_THROUGH_FATE,END);
        line("weave-scry-order",hand(WEAVE,-WEAVE,JUST_LUCKY),WEAVE,WEAVE,pick(JUST_LUCKY,1),END);
        line("divinity-return",hand(FLURRY_OF_BLOWS,WORSHIP,WORSHIP),WORSHIP,WORSHIP,FLURRY_OF_BLOWS,END);
        line("divinity-block",hand(-MENTAL_FORTRESS,WORSHIP,WORSHIP),MENTAL_FORTRESS,WORSHIP,WORSHIP,END);
        line("divinity-blur",hand(BLUR,MENTAL_FORTRESS,WORSHIP,WORSHIP),BLUR,MENTAL_FORTRESS,WORSHIP,WORSHIP,END);
        line("wrath",hand(SIMMERING_FURY,LIKE_WATER,VIGILANCE),SIMMERING_FURY,LIKE_WATER,VIGILANCE,END,END);
        deck("wrath-shuffle",hand(RUSHDOWN,ERUPTION,DEFEND_P),hand(),RUSHDOWN,ERUPTION,END);
        deck("wrath-flurry",hand(RUSHDOWN,FLURRY_OF_BLOWS,ERUPTION),hand(),
                RUSHDOWN,FLURRY_OF_BLOWS,ERUPTION,END);
        deck("wrath-tantrum",hand(RUSHDOWN,FLURRY_OF_BLOWS,TANTRUM),hand(STRIKE_P),
                RUSHDOWN,FLURRY_OF_BLOWS,TANTRUM,END);
        line("master-offers",hand(MASTER_REALITY,-FOREIGN_INFLUENCE,DISCOVERY,TRIP),
                MASTER_REALITY,pick(FOREIGN_INFLUENCE,1),pick(DISCOVERY,2),END);
        line("previous",hand(SWIVEL,CRUSH_JOINTS,SASH_WHIP,FOLLOW_UP,PROSTRATE,SANCTITY),
                SWIVEL,CRUSH_JOINTS,SASH_WHIP,FOLLOW_UP,PROSTRATE,SANCTITY,END);
        line("vault",hand(BATTLE_HYMN,COLLECT,VAULT),BATTLE_HYMN,VAULT);
        line("grave-cost-meditate",hand(-MEDITATE),pick(MEDITATE,40),STRIKE_B,END);
        line("collect",hand(COLLECT),COLLECT,END,END);
        line("collect-hymn",hand(COLLECT,BATTLE_HYMN),BATTLE_HYMN,COLLECT,END,END);
        line("meditate-spirit",hand(-MEDITATE,PROTECT,STRIKE_P,DEFEND_P,SPIRIT_SHIELD),MEDITATE,END);
        deck("blasphemy-shuffle",hand(BLASPHEMY,-BLASPHEMY,FORESIGHT),hand(STRIKE_P,DEFEND_P),
                BLASPHEMY,BLASPHEMY,FORESIGHT,END);
        deck("blasphemy-empty",hand(BLASPHEMY),hand(),BLASPHEMY,END);
        deck("blasphemy-scry-first",hand(BLASPHEMY,FORESIGHT),hand(STRIKE_P,DEFEND_P),FORESIGHT,BLASPHEMY,pick(END,2));
        deck("blasphemy-scry-mid",hand(BLASPHEMY,FORESIGHT),hand(STRIKE_P,DEFEND_P),BLASPHEMY,FORESIGHT,END);
        line("omniscience",hand(OMNISCIENCE),pick(OMNISCIENCE,3),END);
        deck("omniscience-meditate",hand(OMNISCIENCE),hand(MEDITATE),OMNISCIENCE,END);
        deck("omniscience-conclude",hand(OMNISCIENCE),hand(CONCLUDE),OMNISCIENCE,END);
        deck("omniscience-vault",hand(OMNISCIENCE),hand(VAULT),OMNISCIENCE,END);
        line("duplicate-meditate",hand(MEDITATE),MEDITATE,END);
        line("duplicate-conclude",hand(CONCLUDE),CONCLUDE,END);
        line("duplicate-vault",hand(VAULT),VAULT,END);
        line("swivel-anger",hand(SWIVEL,ANGER),SWIVEL,ANGER,END);
        line("master-anger",hand(MASTER_REALITY,ANGER),MASTER_REALITY,ANGER,END);
        deck("omniscience-chain",hand(OMNISCIENCE),hand(OMNISCIENCE,EMPTY_MIND,THIRD_EYE),
                OMNISCIENCE,END);
        line("master-random",hand(MASTER_REALITY,-CHRYSALIS,-METAMORPHOSIS),
                MASTER_REALITY,CHRYSALIS,METAMORPHOSIS,END);
        line("retain-discount",hand(ESTABLISHMENT,SANDS_OF_TIME,WINDMILL_STRIKE,ENLIGHTENMENT),
                ESTABLISHMENT,ENLIGHTENMENT,END,WINDMILL_STRIKE,SANDS_OF_TIME);
        line("blasphemy",hand(BLASPHEMY,STRIKE_P),BLASPHEMY,STRIKE_P,END);
    }

    private static void other() {
        line("bomb",hand(THE_BOMB,-THE_BOMB),THE_BOMB,THE_BOMB,END,END,END);
        line("panache",hand(PANACHE,STRIKE_R,STRIKE_R,STRIKE_R,STRIKE_R,STRIKE_R),
                PANACHE,STRIKE_R,STRIKE_R,STRIKE_R,STRIKE_R,STRIKE_R,END);
        line("sadistic",hand(SADISTIC_NATURE,DARK_SHACKLES,UPPERCUT,DEADLY_POISON),
                SADISTIC_NATURE,DARK_SHACKLES,UPPERCUT,DEADLY_POISON,END);
        line("artifact-sadistic",hand(SADISTIC_NATURE,LEG_SWEEP,SHOCKWAVE),SADISTIC_NATURE,LEG_SWEEP,SHOCKWAVE,END);
        line("curses",hand(BURN,-BURN,DECAY,REGRET,SHAME,DOUBT,PRIDE,DAZED,ASCENDERS_BANE),END,END);
        line("magnet",hand(MAGNETISM,MAYHEM,OMEGA),MAGNETISM,MAYHEM,OMEGA,END,END);
        deck("mayhem-mind",hand(MAYHEM,MAYHEM),
                hand(STRIKE_R,DEFEND_R,STRIKE_R,DEFEND_R,STRIKE_R,MIND_BLAST,METAMORPHOSIS,DEFEND_R,STRIKE_R),
                MAYHEM,MAYHEM,END);
        line("draw-move",hand(-FORETHOUGHT,DEFEND_R,STRIKE_R,STRIKE_R,ANGER),pick(FORETHOUGHT,14),END);
        deck("draw-mind",hand(THINKING_AHEAD),hand(MIND_BLAST,STRIKE_R,DEFEND_R,DEFEND_R),THINKING_AHEAD,END);
        line("remove",hand(PURITY,DASH,STRIKE_R,DEFEND_R,MADNESS),pick(PURITY,9),MADNESS,END);
        line("hand-cost-purity",hand(PURITY,DASH,DASH,DASH,MADNESS),pick(PURITY,36),MADNESS,DASH,END);
        line("purity-spirit",hand(PURITY,SASH_WHIP,SPIRIT_SHIELD,SANCTITY,EMPTY_MIND),pick(PURITY,54),END);
        line("sadistic-shackles",hand(-SADISTIC_NATURE,DARK_SHACKLES),SADISTIC_NATURE,DARK_SHACKLES,END);
        line("corpse-sadistic",hand(SADISTIC_NATURE,CORPSE_EXPLOSION),SADISTIC_NATURE,CORPSE_EXPLOSION,END);
        deck("mayhem-devotion",hand(MAYHEM),hand(STRIKE_P,DEFEND_P,STRIKE_P,DEFEND_P,STRIKE_P,-DEVOTION),MAYHEM,END,END);
        line("hand-cost-bottom",hand(-FORETHOUGHT,DASH,DASH,DASH,MADNESS),pick(FORETHOUGHT,32),-MADNESS,END);
        line("hand-cost-clone",hand(DUAL_WIELD,DASH,DASH,DASH),pick(DUAL_WIELD,1),DASH,DASH,DASH,DASH,END);
        deck("generate-hand",hand(-JACK_OF_ALL_TRADES,DISCOVERY,-DISCOVERY,MADNESS,MIND_BLAST),hand(),
                JACK_OF_ALL_TRADES,DISCOVERY,pick(DISCOVERY,1),MADNESS,MIND_BLAST,END);
        deck("generate-pile",hand(-METAMORPHOSIS,-CHRYSALIS,SKIM,-SKIM),hand(STRIKE_R,DEFEND_R),
                METAMORPHOSIS,CHRYSALIS,SKIM,SKIM,END,END);
        line("chemical-transmute",hand(-TRANSMUTATION),TRANSMUTATION,END);
        line("pain-rupture",hand(RUPTURE,PAIN,STRIKE_R,HEAVY_BLADE),RUPTURE,STRIKE_R,HEAVY_BLADE,END);
        deck("heatsinks-evolve",hand(HEATSINKS,EVOLVE),hand(STRIKE_R,WOUND),HEATSINKS,EVOLVE,END);
        deck("just-lucky-nirvana",hand(NIRVANA,JUST_LUCKY),hand(STRIKE_P),NIRVANA,JUST_LUCKY,END);
        deck("mayhem-simmering",hand(MAYHEM,SIMMERING_FURY,RUSHDOWN),
                hand(DEFEND_R,DEFEND_R,STRIKE_R,WOUND,WOUND,WOUND,WOUND,WOUND,WOUND,WOUND),
                MAYHEM,SIMMERING_FURY,RUSHDOWN,END);
    }

    // Exhaustively replay selections and every click/cancel reordering
    // of the remaining physical cards, including two indistinguishable
    // Strikes. The subsequent Madness target and shuffle expose errors
    // which are invisible when only card IDs are compared.
    private static void orders() {
        String prefix=Boolean.getBoolean("cards.orderCosts")?"hand-cost-order-":"order-";
        for (int kind:new int[]{PREPARED,PURITY,FORETHOUGHT}) {
            int[] opening=hand(kind==PURITY?kind:-kind,STRIKE_G,STRIKE_G,DEFEND_G,MADNESS);
            int[] draw=kind==PREPARED?hand(DASH,NEUTRALIZE):hand();
            int count=kind==PREPARED?720:kind==PURITY?96:120;
            for (int rank=0;rank<count;rank++)
                deck(prefix+kind+"-"+rank,opening,draw,pick(kind,rank),-MADNESS,END);
        }
    }

    public static void run() throws Exception {
        if (Boolean.getBoolean("cards.orders")) {
            CardProbe.setup(1); orders();
        } else {
            CardProbe.setup(0); red();
            CardProbe.setup(1); green();
            CardProbe.setup(2); blue();
            CardProbe.setup(3); purple();
            CardProbe.setup(4); other();
        }
        Log.info("CARD INTERACTIONS roots="+started+" steps="+actions+" branches="+branches+
                " choices="+choices+" errors="+errors);
        if (errors>0 || started==0) throw new AssertionError("CARD INTERACTIONS failed "+errors+"/"+started);
        if (!new File("completed").createNewFile()) throw new AssertionError("stale directory");
    }
}
