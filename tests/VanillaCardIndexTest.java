package sts1solver.fast.vanilla;

import java.util.HashSet;
import java.util.Set;

public final class VanillaCardIndexTest {
    public static void main(String[] args) {
        Set<String> ids=new HashSet<>();
        int upgrades=0;
        for(String id:CardIndex.ids()) {
            Face f=CardIndex.create(id,false);
            assert ids.add(id) && f!=null && f.kind>0 && CardIndex.id(f.kind).equals(id);
            assert !f.upgraded && f.upgrades==0;
            if(CardIndex.canUpgrade(f)) {
                upgrades++;
                CardIndex.upgrade(f);
                assert f.same(CardIndex.create(id,true)):id;
            }
            f.cost=99;
            assert CardIndex.create(id,f.upgraded).cost!=99;
        }
        assert ids.size()==370 && upgrades==351;
        assert CardIndex.kind("Unknown")==0 && CardIndex.create("Unknown",false)==null;
        assert CardIndex.create("Burn",true).magic==4;
        Face searing=CardIndex.create("Searing Blow",false);
        for(int i=0;i<10;i++) CardIndex.upgrade(searing);
        assert searing.damage==97 && searing.upgrades==10;
        Face blood=CardIndex.create("Blood for Blood",false);
        blood.cost=2;
        blood.turnCost=0;
        CardIndex.upgrade(blood);
        assert blood.cost==1 && blood.turnCost==0 && blood.damage==22;
        System.out.println("VanillaCardIndexTest passed");
    }
}
