package sts1solver.search;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.potions.AbstractPotion;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import sts1solver.drive.Driver;
import sts1solver.fast.vanilla.*;
import sts1solver.mirror.CardPrint;
import sts1solver.mirror.World;

/**
 * Verify exactly one locked route. Reconstruct its numeric checkpoints
 * before opening the fork. Native cards are used only to check identity,
 * record click instructions and validate the predicted transitions.
 */
final class VanillaReplay implements Solver.LockedChoices,BooleanSupplier {
    private final VanillaCompare.Physical physical=new VanillaCompare.Physical();
    private final BattlePlanner.Result route;
    private final List<State> states=new ArrayList<>();
    private final List<List<Choices.Window>> choices=new ArrayList<>();
    private String reason="";
    private boolean attempted;
    private int upgrades,dagger,genetic,curses;
    private void deckDelta(int sign) {
        for(AbstractCard card:AbstractDungeon.player.masterDeck.group) {
            if(card.type==AbstractCard.CardType.CURSE) curses+=sign;
            upgrades+=sign*card.timesUpgraded;
            if("RitualDagger".equals(card.cardID)) dagger+=sign*card.misc;
            if("Genetic Algorithm".equals(card.cardID)) genetic+=sign*card.misc;
        }
    }
    private Script opening;
    String reason() { return reason; }

    VanillaReplay(BattlePlanner planner) {
        route=planner.best();
        if(route==null || route.moves.isEmpty()) throw new IllegalArgumentException("Missing winning line");
        State cursor=planner.initial();
        states.add(cursor);
        for(Move m:route.moves) {
            cursor=cursor.copy();
            Combat c=new Combat(cursor);
            c.step(m,true);
            choices.add(c.choices.windows());
            states.add(cursor);
        }
        if(!cursor.won() || cursor.player.hp!=route.hp || cursor.turn!=route.turn ||
                cursor.potionPrice!=route.price || cursor.consumed!=route.used)
            throw new IllegalStateException("Numeric route reconstruction failed");
    }
    private Action refuse(int i,String why) {
        reason="第 "+(i+1)+" 步 "+why;
        return null;
    }
    @Override public Action apply(int i) {
        if(i==0) deckDelta(-1);
        State before=states.get(i);
        String error=VanillaCompare.mismatch(before,physical);
        if(error!=null) return refuse(i,"起点 "+error);
        Move m=route.moves.get(i);
        AbstractPlayer p=AbstractDungeon.player;
        AbstractMonster target=m.target<0?null:AbstractDungeon.getMonsters().monsters.get(m.target);
        if(target!=null && target.isDeadOrEscaped()) return refuse(i,"目标已离场");
        String name=target==null?"":MonsterLabels.of(target);
        switch(m.kind) {
            case Move.END:return Action.endTurn();
            case Move.PLAY:
                AbstractCard card=p.hand.group.get(m.slot);
                if(!Driver.playerCanUse(card,p,target)) return refuse(i,"卡牌 "+card.cardID);
                return Action.boundCard(m.slot,m.target,Driver.energyFor(card,p),card.name,name,card.cardID,
                        Legal.uuidOf(card),CardPrint.of(card));
            case Move.DRINK:
                AbstractPotion potion=p.potions.get(m.slot);
                if(potion==null || !potion.canUse() || !PotionPolicy.allowsUse(m.slot,potion.ID) ||
                        !potion.ID.equals(before.potions[m.slot])) return refuse(i,"药水槽 "+(m.slot+1));
                return Action.potion(m.slot,m.target,potion.name+"::"+name,potion.ID);
            case Move.SELECT:
                if(choices.get(i).isEmpty()) return refuse(i,"缺少开场选牌");
                opening=new Script();
                if(!screen(i,choices.get(i).get(0),opening,false)) return null;
                return opening.bind(null);
            default:return refuse(i,"未知动作");
        }
    }
    /** After each step, bind the already predicted picks to the live
     * instances on this screen, including serials created by this action. */
    @Override public Action answer(int i,Action action) {
        if(action.isSelection()) {
            // The first screen was already answered by Legal.apply.
            // Toolbox can be followed by a separate Gambling Chip hand.
            Driver.Drain d=Driver.lastAnswerDrain();
            if((d!=null && (d.refused || d.stalled || d.timedOut || (!d.settled && !d.awaitingSelection)))
                    || Driver.lastAnswerUnfinished()) {
                String why=Driver.lastRefusal();
                opening=null;
                return refuse(i,"选择后队列未完成 "+(why==null || why.isEmpty()?"unsettled":why));
            }
            List<Choices.Window> screens=choices.get(i);
            for(int j=1;j<screens.size();j++) if(!screen(i,screens.get(j),opening,true)) return null;
            if(Driver.settleForReplay(12)!=Driver.SelectionKind.NONE) return refuse(i,"选择未结算");
            Action bound=opening.bind(null);
            bound.turnBefore=action.turnBefore;
            opening=null;
            return bound;
        }
        if(choices.get(i).isEmpty()) {
            Solver.answerForReplay(action);
            return action;
        }
        Script script=new Script();
        for(Choices.Window window:choices.get(i)) if(!screen(i,window,script,true)) return null;
        if(Driver.settleForReplay(12)!=Driver.SelectionKind.NONE) return refuse(i,"额外选择界面");
        return script.bind(action);
    }
    private boolean screen(int step,Choices.Window w,Script script,boolean answer) {
        Driver.SelectionKind kind=Driver.settleForReplay(16);
        List<AbstractCard> offer=Driver.selectionCandidates();
        if(!kind.name().equals(w.screen) || offer==null || offer.size()!=w.offered.length) {
            refuse(step,"选牌界面 "+w.screen+" / "+kind);
            return false;
        }
        int[] picks=w.picked;
        if(w.fadeTurns!=null) picks=picks.clone();
        for(int j=0;j<w.ids.length;j++) {
            int at=j;
            if(w.fadeTurns!=null && w.fadeTurns[j]>0 && ReplayEquivalence.passiveFade(w.ids[j])) {
                // VanillaCompare already bound each card before the play.
                // Only accept a permutation inside this single fade batch.
                at=offer.indexOf(physical.actual.get(w.offered[j]));
                if(at<0 || !sameFadeRun(w,j,at)) {
                    refuse(step,"发掘消耗牌不一致 "+w.ids[j]);
                    return false;
                }
                for(int k=0;k<picks.length;k++) if(w.picked[k]==j) picks[k]=at;
            }
            AbstractCard card=offer.get(at);
            if(!w.ids[j].equals(card.cardID) || w.upgrades[j]!=card.timesUpgraded ||
                    kind!=Driver.SelectionKind.REWARD && !physical.bind(w.offered[j],card)) {
                refuse(step,"选牌位置 "+(j+1)+" "+w.ids[j]+" / "+card.cardID);
                return false;
            }
        }
        List<AbstractCard> picked=new ArrayList<>(),moved=new ArrayList<>();
        script.add(kind,offer,w,picks,picked,moved);
        if(answer && !Driver.resolveSelection(picked,moved)) {
            refuse(step,"选择被拒绝 "+Driver.lastSelectionFailure());
            return false;
        }
        if(answer) {
            Driver.Drain d=Driver.lastAnswerDrain();
            if((d!=null && (d.refused || d.stalled || d.timedOut || (!d.settled && !d.awaitingSelection)))
                    || Driver.lastAnswerUnfinished()) {
                String why=Driver.lastRefusal();
                refuse(step,"选择后队列未完成 "+(why==null || why.isEmpty()?"unsettled":why));
                return false;
            }
        }
        return true;
    }
    private static boolean sameFadeRun(Choices.Window w,int from,int to) {
        for(int i=Math.min(from,to);i<=Math.max(from,to);i++)
            if(w.fadeTurns[i]!=w.fadeTurns[from] || !ReplayEquivalence.passiveFade(w.ids[i])) return false;
        return true;
    }
    private static final class Script {
        final StringBuilder ids=new StringBuilder(),names=new StringBuilder(),uuids=new StringBuilder(),
                prints=new StringBuilder(),kinds=new StringBuilder(),offered=new StringBuilder(),
                moved=new StringBuilder(),backIds=new StringBuilder(),backPrints=new StringBuilder(),
                backNames=new StringBuilder();
        boolean anyMoves;
        private static void clicks(Driver.SelectionKind kind,List<AbstractCard> options,int[] indices,
                                   List<AbstractCard> cards,StringBuilder labels,StringBuilder positions,
                                   List<AbstractCard> earlier) {
            for(int j=0;j<indices.length;j++) {
                if(j!=0) { labels.append(','); positions.append(','); }
                int index=indices[j],at=index;
                AbstractCard card=options.get(index);
                for(AbstractCard prior:earlier) if(options.indexOf(prior)<index) at--;
                if(kind==Driver.SelectionKind.HAND)
                    for(AbstractCard prior:cards) if(options.indexOf(prior)<index) at--;
                labels.append(card.name).append("（第").append(at+1).append("张）");
                if(kind==Driver.SelectionKind.REWARD) positions.append(CardPrint.of(card));
                else positions.append(Driver.choiceAt(kind,options.size(),index,card));
                cards.add(card);
            }
        }
        void add(Driver.SelectionKind kind,List<AbstractCard> offer,Choices.Window w,int[] indices,
                 List<AbstractCard> picks,List<AbstractCard> back) {
            if(kinds.length()>0) {
                for(StringBuilder text:new StringBuilder[]{ids,names,uuids,prints,kinds,offered,moved,
                        backIds,backPrints,backNames}) text.append('|');
            }
            kinds.append(kind.name());
            offered.append(Driver.stateRunOf(offer));
            clicks(kind,offer,w.moved,back,backNames,backPrints,Collections.<AbstractCard>emptyList());
            if(w.fadeTurns!=null && indices.length==1 && w.fadeTurns[indices[0]]>0 &&
                    ReplayEquivalence.passiveFade(w.ids[indices[0]])) {
                int at=indices[0],lo=at,hi=at+1;
                while(lo>0 && sameFadeRun(w,lo-1,lo)) lo--;
                while(hi<offer.size() && sameFadeRun(w,hi-1,hi)) hi++;
                picks.add(offer.get(at));
                names.append(offer.get(at).name);
                prints.append(Driver.fadeChoice(offer,lo,hi,at));
            } else clicks(kind,offer,indices,picks,names,prints,back);
            anyMoves|=!back.isEmpty();
            ids.append(Driver.namesOf(picks)); uuids.append(Driver.uuidsOf(picks));
            moved.append(Driver.namesOf(back)); backIds.append(Driver.uuidsOf(back));
        }
        Action bind(Action a) {
            String mv=anyMoves?moved.toString():"", bu=anyMoves?backIds.toString():"",
                    mp=anyMoves?backPrints.toString():"", bn=anyMoves?backNames.toString():"";
            if(a==null) {
                a=Action.selectionWithMoves(ids.toString(),names.toString(),uuids.toString(),prints.toString(),
                        mv,bu,bn,Solver.firstScreen(kinds.toString()));
                a.screenKinds=kinds.toString();
                a.movedPrints=mp;
            } else {
                a.moved=mv; a.movedUuids=bu; a.movedPrints=mp; a.movedDisplay=bn.replace("|"," → ");
                a=a.withChoice(ids.toString(),names.toString(),uuids.toString(),prints.toString(),kinds.toString());
            }
            a.screenOffered=offered.toString();
            return a;
        }
    }
    @Override public boolean getAsBoolean() {
        State end=states.get(states.size()-1);
        deckDelta(1);
        if(curses!=route.curses || upgrades!=end.vars.get("master.upgrades") || dagger!=end.vars.get("master.dagger")
                || genetic!=end.vars.get("master.genetic")) {
            refuse(route.moves.size()-1,"永久牌组成长不一致");
            return false;
        }
        String diff=VanillaCompare.mismatch(end,physical);
        if(diff!=null) { refuse(route.moves.size()-1,"终局 "+diff); return false; }
        return true;
    }
    private void audit(int failedAt) {
        if(!Boolean.getBoolean("sts1bench.audit")) return;
        System.err.println("NUMERIC MISMATCH "+reason);
        for(int i=0;i<=failedAt && i<route.moves.size();i++) {
            State state=states.get(i);
            Move m=route.moves.get(i);
            String name=m.kind==Move.PLAY?state.card(state.hand.a[m.slot]).id:
                    m.kind==Move.DRINK?state.potions[m.slot]:"";
            System.err.print((i+1)+" T"+state.turn+" "+m+" "+name+" B"+state.player.block);
            for(Choices.Window w:choices.get(i)) System.err.print(" "+w.screen+
                    java.util.Arrays.toString(w.ids)+" pick"+java.util.Arrays.toString(w.picked)+
                    " back"+java.util.Arrays.toString(w.moved));
            if(i+2>=failedAt) {
                System.err.print(" hand");
                for(int j=0;j<state.hand.n;j++) {
                    Face f=state.card(state.hand.a[j]);
                    System.err.print(" "+f.id+"#"+f.serial);
                }
                System.err.print(" draw"+java.util.Arrays.toString(state.draw.array())+
                        " discard"+java.util.Arrays.toString(state.discard.array()));
            }
            System.err.println();
        }
    }
    private Set<String> forced;
    Solver.ReplayCursor begin() {
        if(attempted) throw new IllegalStateException("Only one final replay");
        attempted=true;
        forced=PotionPolicy.mustUse();
        return new Solver.ReplayCursor(route.moves.size(),this,this);
    }
    Solver.Result verify(World root,long startedAt,int work) {
        Solver.ReplayCursor replay=begin();
        replay.advance(root,Long.MAX_VALUE);
        return finish(replay,startedAt,work);
    }
    Solver.Result finish(Solver.ReplayCursor replay,long startedAt,int work) {
        List<Action> actions=replay.list;
        List<Solver.Step> steps=replay.steps;
        if(steps.isEmpty() || steps.size()!=actions.size() || Solver.lastReplayFailedAt()>=0) {
            if(reason.isEmpty()) refuse(steps.size(),Solver.lastReplayFailure());
            audit(steps.size());
            return null;
        }
        Solver.Step last=steps.get(steps.size()-1);
        if(!last.endsInVictory() || last.hp!=route.hp || last.turnAfter!=route.turn ||
                !PotionPolicy.satisfied(forced,actions)) {
            reason="胜负、生命、回合或指定药水不一致";
            return null;
        }
        Solver.Result result=new Solver.Result(steps,true,Math.max(0,route.loss),route.turn,0,0,
                System.currentTimeMillis()-startedAt,"vanilla",0,0,Collections.<String>emptyList(),
                false,0,0,0,steps.size(),0,false);
        if(route.loss-result.postHeal!=route.victoryLoss) {
            reason="战后生命不一致"; return null;
        }
        if(result.potionsUsed!=route.used || result.potionHpSpent!=route.price) {
            reason="药水数量或估值不一致"; return null;
        }
        for(int i=0;i<steps.size();i++)
            steps.get(i).fadedBatches=ReplayEquivalence.batches(states.get(i+1));
        result.startHp=states.get(0).player.hp;
        result.goldDelta=route.goldDelta;
        result.curses=route.curses;
        result.growthHp=route.growthHp;
        result.verifiedMoves=route.moves;
        result.verifiedRoute=route;
        result.gains=route.gains;
        result.order=route.order;
        result.netHpLoss=Math.max(0,route.victoryLoss);
        result.netHpValue=route.loss;
        result.projected=work;
        result.planVerified=true; result.planRequested=steps.size();
        result.lineFinished=result.terminal=true;
        result.pausedSnapshot=result.cutShort=false;
        return result;
    }
}
