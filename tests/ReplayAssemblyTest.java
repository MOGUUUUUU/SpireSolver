package sts1solver.search;

import java.util.Random;
import java.util.UUID;
import sts1solver.mirror.Digest;

/** The replay serializer must leave all recorded identities and text intact. */
public final class ReplayAssemblyTest {
    private static void uuid(UUID id) {
        String expected = id == null ? "" : id.toString();
        assert expected.equals(Legal.uuidText(id)) : "UUID changed: " + expected;
    }

    private static void binding(String target, String print) {
        String id = "card:id", name = "打击+", uuid = "625884bd-ea6d-f041-97cc-966cb11bef65";
        int index = target == null || target.isEmpty() ? -1 : 3;
        Action old = Action.card(2, index, 1, name, name, target, id, uuid).withCardPrint(print);
        Action bound = Action.boundCard(2, index, 1, name, target, id, uuid, print);
        String label = index < 0 ? name : name + " → " + target;
        assert label.equals(bound.label) && id.equals(bound.cardId) && uuid.equals(bound.cardUuid);
        assert (print == null ? "" : print).equals(bound.cardPrint);
        assert bound.label.equals(old.label) && bound.cardId.equals(old.cardId);
        assert bound.cardUuid.equals(old.cardUuid) && bound.cardPrint.equals(old.cardPrint);
        assert bound.cardName.equals(old.cardName) && java.util.Objects.equals(bound.targetName, old.targetName);
        assert bound.kind.equals(old.kind) && bound.choice.equals(old.choice);
        assert bound.energyOnUse == old.energyOnUse && bound.potionSlot == old.potionSlot;
        assert bound.handIndex == old.handIndex && bound.targetIndex == old.targetIndex;
        assert bound.autoPlays.equals(old.autoPlays) && bound.autoPlays != old.autoPlays;
        assert bound.turnBefore == old.turnBefore && bound.turnAfter == old.turnAfter;
        Action choice = bound.withChoice("Defend_G", "防御", uuid, "Defend_G|c=1/1", "HAND");
        assert choice.cardPrint.equals(old.cardPrint) && choice.cardUuid.equals(old.cardUuid);
        assert bound.choice.isEmpty() && "Defend_G".equals(choice.choice);
        assert (label + "（选：防御 → 确定）").equals(choice.label);
        assert label.equals(bound.withChoice(null).label);
        assert (label + "（不选 → 确定）").equals(bound.withChoice("", "", "", "", "HAND").label);
        Action chain = bound.withChoice("Defend_G|", "防御|", uuid + "|", "state|", "HAND|GRID");
        assert "HAND|GRID".equals(chain.screenKinds) && "Defend_G|".equals(chain.choice);
        assert (label + "（1) 选：防御 → 确定  2) 不选 → 确定）").equals(chain.label);
    }

    private static String originalStable(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        for (String value : raw.split("\\|")) {
            String p = value.trim();
            if (p.startsWith("ph=") || p.startsWith("q=") || p.startsWith("use=") || p.startsWith("end=")) continue;
            out.append('|').append(p.startsWith("M") ? Digest.monsterStable(p) : p);
        }
        return out.toString().replaceAll(" ph=\\S+", "").replaceAll(" q=\\S+", "")
                .replaceAll(" use=\\S+", "").replaceAll(" end=\\S+", "");
    }

    private static Solver.Step step(Action a) {
        return new Solver.Step(a,"",1,61,0,2,new int[]{12,20},new int[]{50,40},
                new String[]{"哨卫","哨卫"});
    }

    private static void routeText() {
        Action left=Action.potion(0,0,"火焰药水::哨卫（左起1）","Fire Potion");
        Action right=Action.potion(1,1,"火焰药水::哨卫（左起2）","Fire Potion");
        assert "火焰药水".equals(left.label);
        assert "药水槽 1 · 火焰药水 → 哨卫（左起1）".equals(step(left).routeLabel());
        assert "药水槽 2 · 火焰药水 → 哨卫（左起2）".equals(right.routeLabel());
        assert !step(left).groupsWith(step(right));
        assert !step(left).groupsWith(step(Action.potion(1,0,"火焰药水::哨卫（左起1）")));
        assert "药水槽 3 · 力量药水".equals(step(Action.potion(2,-1,"力量药水::")).routeLabel());
        assert "药水槽 1 · 火焰药水 → 敌人 2".equals(Action.potion(0,1,"火焰药水::").routeLabel());
        Action card=Action.card(0,0,1,"打击","打击","哨卫","Strike_R","a");
        assert step(card).groupsWith(step(Action.card(1,0,1,"打击","打击","哨卫","Strike_R","b")));
        assert !step(card).groupsWith(step(Action.card(0,1,1,"打击","打击","哨卫","Strike_R","b")));
        sts1solver.ui.RouteRow row=new sts1solver.ui.RouteRow("第一回合");
        row.add(left.routeLabel(),0);
        row.add(right.routeLabel(),1);
        row.add("打击 ×3",2,3);
        assert row.firstStepAtOrAfter(4)==4 && row.firstStepAtOrAfter(5)==-1;
        java.util.List<sts1solver.ui.RouteRow> rows=java.util.Collections.singletonList(row);
        String text=PlanClipboard.routeText(rows,3);
        assert text.contains("▶ 打击 ×3（下一步为第 2 次）");
        assert text.indexOf("▶")==text.lastIndexOf("▶");
        assert !PlanClipboard.routeText(rows,5).contains("▶");
        assert PlanClipboard.routeText(rows,1).contains("▶ 药水槽 2 · 火焰药水 → 哨卫（左起2）");
    }

    public static void main(String[] args) {
        routeText();
        Random random = new Random(5801427L);
        uuid(null);
        uuid(new UUID(0, 0));
        uuid(new UUID(-1, -1));
        uuid(new UUID(Long.MIN_VALUE, Long.MAX_VALUE));
        for (int i = 0; i < 6000; i++) uuid(new UUID(random.nextLong(), random.nextLong()));
        for (String target : new String[]{null, "", "哨卫（左起2）"}) {
            binding(target, "打击|c=1/1|m=-2|type=ATTACK|flag=true");
            binding(target, null);
        }
        String[] tokens = {"", " ", "|", "||", "\t", "\n", "\r", "\f", "\u000b", "\u3000",
                " ph=", " q=", " use=", " end=", "q=", "end=", " P hp=60/70", " H=Strike_R*1F",
                "|M0=Sentry:0/30 b=2 pw=Curl Up1 d=11", " | M1=JawWorm:22/40 pw=- d=00",
                " A|B ", "雷", "ð", " t=9 ph=WAITING_ON_USER q=0/0/0 use=0 end=0 "};
        for (int test = 0; test < 2400; ++test) {
            StringBuilder raw = new StringBuilder();
            int length = random.nextInt(65);
            for (int i = 0; i < length; i++) raw.append(tokens[random.nextInt(tokens.length)]);
            String digest = raw.toString();
            assert originalStable(digest).equals(Digest.stable(digest)) : "Stable digest changed: " + digest;
        }
        System.out.println("ReplayAssemblyTest OK");
    }
}
