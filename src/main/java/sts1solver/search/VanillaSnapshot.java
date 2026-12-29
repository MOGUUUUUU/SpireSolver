package sts1solver.search;

import com.badlogic.gdx.math.RandomXS128;
import com.megacrit.cardcrawl.actions.GameActionManager;
import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.core.AbstractCreature;
import com.megacrit.cardcrawl.core.Settings;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.helpers.CardLibrary;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.orbs.AbstractOrb;
import com.megacrit.cardcrawl.orbs.EmptyOrbSlot;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import com.megacrit.cardcrawl.potions.PotionSlot;
import com.megacrit.cardcrawl.powers.AbstractPower;
import com.megacrit.cardcrawl.random.Random;
import com.megacrit.cardcrawl.relics.AbstractRelic;
import com.megacrit.cardcrawl.ui.panels.EnergyPanel;
import com.megacrit.cardcrawl.unlock.UnlockTracker;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import sts1solver.drive.Driver;
import sts1solver.fast.CombatRng;
import sts1solver.fast.vanilla.*;
import sts1solver.reflect.Reflect;

/** One-way import. Native object identities exist only inside this
 * short-lived reader. No calls to getMove, canUse, use or a game RNG. */
public final class VanillaSnapshot {
    private final State s=new State();
    private final Map<AbstractCard,Integer> serials=new IdentityHashMap<>();
    private final Map<UUID,Integer> families=new HashMap<>();
    private VanillaSnapshot() {}

    public static State capture() { return new VanillaSnapshot().read(); }
    /** Production accepts only a settled, ordinary unmodified encounter. */
    static State forSearch() {
        if(!BoundedFinish.safeMods()) throw unknown("Mod","检测到第三方机制");
        if(Settings.isTrial || Settings.isDailyRun || Settings.isEndless) throw unknown("模式","特殊挑战");
        AbstractPlayer p=AbstractDungeon.player;
        if(p==null || p.isDead || p.currentHealth<=0 || p.cardInUse!=null || !p.limbo.isEmpty() ||
                AbstractDungeon.actionManager==null || AbstractDungeon.actionManager.turnHasEnded ||
                GameActionManager.turn<1 || !VanillaOpening.ready() && !Driver.settleBlock().isEmpty())
            throw unknown("未结算","动作队列或选牌界面");
        if(!p.blights.isEmpty()) throw unknown("灾厄",p.blights.get(0).blightID);
        if(p.hand.size()>10) throw unknown("手牌数量",p.hand.size());
        State start=capture();
        start.growth=CombatObjective.growth();
        // BronzeOrb.takeTurn always looks up the automaton for its block
        // action. A synthetic orphan would give the engine a null target.
        boolean orb=false,automaton=false;
        for(Unit u:start.enemies) {
            if("BronzeOrb".equals(u.id) && u.alive()) orb=true;
            if("BronzeAutomaton".equals(u.id) && u.alive()) automaton=true;
        }
        if(orb && !automaton) throw unknown("敌方阵容","BronzeOrb 缺少 BronzeAutomaton");
        return start;
    }
    private static IllegalArgumentException unknown(String type,Object value) {
        return new IllegalArgumentException(type+" "+value);
    }
    private static void stock(Object value,String prefix,String kind) {
        if(value==null || !value.getClass().getName().startsWith("com.megacrit.cardcrawl."+prefix+"."))
            throw unknown(kind,value==null?"null":value.getClass().getName());
    }
    private static CombatRng rng(Random r) {
        if(r==null) return new CombatRng(0,0,-1);
        if(r.getClass()!=Random.class || r.random==null || r.random.getClass()!=RandomXS128.class)
            throw unknown("随机流",r.getClass().getName());
        return new CombatRng(r.random.getState(0),r.random.getState(1),r.counter);
    }
    public static int register(State s,AbstractCard card) {
        stock(card,"cards","卡牌");
        Face f=CardIndex.create(card.cardID,card.upgraded);
        if(f==null) throw unknown("卡牌",card.cardID);
        f.name=card.name;
        f.upgrades=card.timesUpgraded; f.upgraded=card.upgraded;
        f.cost=card.cost; f.turnCost=card.costForTurn;
        f.damage=card.baseDamage; f.block=card.baseBlock; f.magic=card.baseMagicNumber;
        f.misc=card.misc; f.exhaust=card.exhaust; f.exhaustOnce=card.exhaustOnUseOnce;
        f.ethereal=card.isEthereal; f.free=card.freeToPlayOnce; f.purge=card.purgeOnUse;
        f.retain=card.retain; f.selfRetain=card.selfRetain; f.innate=card.isInnate;
        switch(card.target) {
            case ENEMY: f.target=Face.ENEMY; break;
            case SELF_AND_ENEMY: f.target=Face.SELF_AND_ENEMY; break;
            case ALL_ENEMY: f.target=Face.ALL_ENEMY; break;
            case ALL: f.target=Face.ALL; break;
            case SELF: f.target=Face.SELF; break;
            default: f.target=Face.NONE; break;
        }
        return s.register(f);
    }
    int add(AbstractCard card) {
        Integer found=serials.get(card);
        if(found!=null) return found;
        int serial=register(s,card);
        serials.put(card,serial);
        if(card.uuid!=null) {
            Integer previous=families.get(card.uuid);
            if(previous==null) families.put(card.uuid,serial);
            else s.edit(serial).uuid=previous;
        }
        return serial;
    }
    private void group(Pile pile,List<AbstractCard> cards) {
        for(AbstractCard card:cards) {
            int serial=add(card);
            pile.add(serial);
            if((pile==s.discard || pile==s.draw) && card.costForTurn!=card.cost &&
                    VanillaCardSnapshot.moving(card)) {
                Face f=s.edit(serial);
                f.flightCost=f.turnCost; f.turnCost=f.cost;
            }
        }
    }
    private static void unit(Unit u,AbstractCreature creature) {
        u.id=creature.id;
        u.species=creature.getClass().getSimpleName();
        if(u.id==null) u.id=u.species;
        u.hp=creature.currentHealth; u.maxHp=creature.maxHealth; u.block=creature.currentBlock;
        u.halfDead=creature.halfDead; u.dead=(creature.isDead || creature.isDying) && !u.halfDead;
        u.escaped=creature.isEscaping;
        int nightmares=0;
        for(AbstractPower power:creature.powers) {
            stock(power,"powers","能力");
            String id=power.ID;
            if("Night Terror".equals(id)) id=CardRules.nightmareKey(nightmares++);
            if(id==null || u.has(id)) throw unknown("重复或未识别能力",id);
            u.set(id,power.amount);
            if(Boolean.TRUE.equals(Reflect.get(power.getClass(),"justApplied",power)) ||
                    "Ritual".equals(id) && Boolean.TRUE.equals(Reflect.get(power.getClass(),"skipFirst",power)))
                u.fresh.put(id,1);
            if("Echo Form".equals(id)) {
                Object copies=Reflect.get(power.getClass(),"cardsDoubledThisTurn",power);
                if(copies instanceof Integer) u.vars.put("echo.used",(Integer)copies);
            }
        }
    }
    private void enemy(int index,AbstractMonster m) {
        Unit u=s.enemies[index]=new Unit();
        unit(u,m);
        u.escaped|=m.escaped;
        u.intent=m.intent.name(); u.nextMove=m.nextMove;
        u.attack=m.getIntentBaseDmg();
        if(u.attack>=0 && Boolean.TRUE.equals(Reflect.get(AbstractMonster.class,"isMultiDmg",m)))
            u.hits=(Integer)Reflect.get(AbstractMonster.class,"intentMultiAmt",m);
        u.minion=m.hasPower("Minion");
        u.boss=m.type==AbstractMonster.EnemyType.BOSS;
        u.elite=m.type==AbstractMonster.EnemyType.ELITE;
        for(byte move:m.moveHistory) u.moves.add(move);
        VanillaEnemySnapshot.capture(this,s,u,m);
    }
    private static String[] pool(CardGroup... groups) {
        List<String> ids=new ArrayList<>();
        for(CardGroup g:groups) if(g!=null) for(AbstractCard f:g.group) {
            if(f.hasTag(AbstractCard.CardTags.HEALING)) continue;
            stock(f,"cards","生成池");
            if(CardIndex.kind(f.cardID)==0) throw unknown("生成池",f.cardID);
            ids.add(f.cardID);
        }
        return ids.toArray(new String[0]);
    }
    private void pools() {
        s.classPool=pool(AbstractDungeon.srcCommonCardPool,AbstractDungeon.srcUncommonCardPool,
                AbstractDungeon.srcRareCardPool);
        s.colorlessPool=pool(AbstractDungeon.srcColorlessCardPool);
        if(AbstractDungeon.commonCardPool!=null) {
            List<String> common=new ArrayList<>();
            for(AbstractCard f:AbstractDungeon.commonCardPool.group) common.add(f.cardID);
            s.commonPool=common.toArray(new String[0]);
        }
        s.cardNames=new String[CardIndex.COUNT+1];
        List<String> all=new ArrayList<>();
        for(AbstractCard f:CardLibrary.cards.values()) {
            int kind=CardIndex.kind(f.cardID);
            if(kind!=0) s.cardNames[kind]=f.name;
            if(f.type==AbstractCard.CardType.CURSE || f.type==AbstractCard.CardType.STATUS ||
                    f.hasTag(AbstractCard.CardTags.HEALING) || UnlockTracker.isCardLocked(f.cardID)) continue;
            stock(f,"cards","全色池");
            if(CardIndex.kind(f.cardID)==0) throw unknown("全色池",f.cardID);
            all.add(f.cardID);
        }
        s.allPool=all.toArray(new String[0]);
        List<String> curses=new ArrayList<>();
        Object byId=Reflect.get(CardLibrary.class,"curses",null);
        if(byId instanceof Map) for(Object entry:((Map<?,?>)byId).values()) {
            String id=((AbstractCard)entry).cardID;
            if(!"AscendersBane".equals(id) && !"Necronomicurse".equals(id) &&
                    !"CurseOfTheBell".equals(id) && !"Pride".equals(id)) curses.add(id);
        }
        s.cursePool=curses.toArray(new String[0]);
    }
    private State read() {
        AbstractPlayer p=AbstractDungeon.player;
        GameActionManager a=AbstractDungeon.actionManager;
        stock(p,"characters","角色");
        stock(p.stance,"stances","姿态");
        s.turn=GameActionManager.turn; s.ascension=AbstractDungeon.ascensionLevel;
        s.fastConfirm=Settings.FAST_HAND_CONF;
        s.discoveryRerolls=Driver.discoveryRerolls();
        if(AbstractDungeon.isScreenUp) s.opening=VanillaOpening.capture(this);
        s.stance=p.stance.ID;
        s.gold=p.gold; s.energy=EnergyPanel.totalCount; s.recharge=p.energy.energy;
        unit(s.player,p);
        s.mantra=s.player.power("Mantra");
        if(s.player.vars.has("echo.used")) s.vars.put("echo.used",s.player.vars.get("echo.used"));
        s.handSize=p.gameHandSize-s.player.power("Draw")+(s.player.has("Draw Reduction")?1:0);
        group(s.hand,p.hand.group); group(s.draw,p.drawPile.group); group(s.discard,p.discardPile.group);
        group(s.exhaust,p.exhaustPile.group); group(s.limbo,p.limbo.group);
        group(s.playedCards,a.cardsPlayedThisCombat); group(s.playedThisTurn,a.cardsPlayedThisTurn);
        for(AbstractCard f:p.masterDeck.group) {
            stock(f,"cards","牌库");
            Integer family=families.get(f.uuid);
            if(family!=null && f.cardID.equals(s.card(family).id)) s.edit(family).master=true;
            if("Parasite".equals(f.cardID)) s.vars.add("master.Parasite",1);
        }
        s.played=s.playedThisTurn.n;
        s.playedCombat=s.playedCards.n;
        s.discarded=GameActionManager.totalDiscardedThisTurn;
        s.vars.put("damageReceivedThisTurn",GameActionManager.damageReceivedThisTurn);
        s.vars.put("damageReceivedThisCombat",GameActionManager.damageReceivedThisCombat);
        for(int i=0;i<s.played;i++) {
            int type=s.card(s.playedThisTurn.a[i]).type;
            if(type==Face.ATTACK) s.attacks++;
            if(type==Face.SKILL) s.skills++;
            if(type==Face.POWER) s.powers++;
        }
        s.orbSlots=p.maxOrbs;
        s.orbs=new Orb[p.maxOrbs];
        for(AbstractOrb o:p.orbs) if(!(o instanceof EmptyOrbSlot)) {
            stock(o,"orbs","充能球");
            if(!"Lightning".equals(o.ID) && !"Frost".equals(o.ID) &&
                    !"Dark".equals(o.ID) && !"Plasma".equals(o.ID)) throw unknown("充能球",o.ID);
            s.orbs[s.orbCount++]=new Orb(o.ID,"Dark".equals(o.ID)?o.evokeAmount:0);
        }
        List<AbstractMonster> room=AbstractDungeon.getMonsters().monsters;
        s.enemies=new Unit[room.size()];
        for(int i=0;i<room.size();i++) enemy(i,room.get(i));
        // The ordinary reward differs between lines only if the whole group can flee.
        // Roll on a detached stream, never on the live dungeon RNG.
        for(Unit u:s.enemies) if(u.alive() && u.thief()) {
            int reward=0;
            if(AbstractDungeon.getCurrRoom() instanceof com.megacrit.cardcrawl.rooms.MonsterRoom) {
                reward=Settings.isDailyRun || AbstractDungeon.treasureRng==null ? 15 :
                        rng(AbstractDungeon.treasureRng).random(10,20);
                if(p.hasRelic("Golden Idol")) reward+=Math.round(reward*.25f);
            }
            s.vars.put("thiefRoomGold",reward);
            break;
        }
        for(AbstractRelic r:p.relics) {
            if(s.relic(r.relicId)) throw unknown("重复遗物",r.relicId);
            s.relics.put(r.relicId,r.counter);
        }
        s.belt(p.potions.size());
        for(int i=0;i<s.potions.length;i++) {
            AbstractPotion potion=p.potions.get(i);
            if(potion==null || potion instanceof PotionSlot) continue;
            s.potions[i]=potion.ID;
            PotionPolicy.Mode mode=PotionPolicy.modeFor(i,potion.ID);
            s.policy[i]=mode==PotionPolicy.Mode.DISABLED?-1:mode==PotionPolicy.Mode.FORCE?1:0;
            if(s.policy[i]==1) s.required|=1<<i;
            if(s.policy[i]==0 || DeathSaves.FAIRY_POTION.equals(potion.ID)) s.price[i]=PotionPolicy.expectedHp(i,potion.ID);
        }
        s.cardRandom=rng(AbstractDungeon.cardRandomRng);
        s.shuffle=rng(AbstractDungeon.shuffleRng); s.ai=rng(AbstractDungeon.aiRng);
        s.misc=rng(AbstractDungeon.miscRng); s.monster=rng(AbstractDungeon.monsterRng);
        s.monsterHp=rng(AbstractDungeon.monsterHpRng); s.potionRng=rng(AbstractDungeon.potionRng);
        s.cardRng=rng(AbstractDungeon.cardRng); s.relicRng=rng(AbstractDungeon.relicRng);
        pools();
        VanillaItemSnapshot.capture(s,p);
        VanillaCardSnapshot.capture(s,p);
        return s;
    }
}
