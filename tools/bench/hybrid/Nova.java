package testcontent;
import com.megacrit.cardcrawl.actions.common.DamageAction;
import com.megacrit.cardcrawl.cards.*;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
public class Nova extends com.megacrit.cardcrawl.cards.red.Strike_Red {
    public static int count;
    public static final int[] box=new int[1];
    public Nova() { super(); this.cardID="TestContent:Nova"; name="Nova"; }
    public AbstractCard makeCopy(){ return new Nova(); }
    public void use(AbstractPlayer p, AbstractMonster m) {
        count++;
        if(Boolean.getBoolean("sharedBox")) box[0]++;
        AbstractDungeon.actionManager.addToBottom(new DamageAction(m,new DamageInfo(p,99,DamageInfo.DamageType.NORMAL)));
    }
}
