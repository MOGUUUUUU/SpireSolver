package sts1solver.search;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/**
 * Standalone Java 8 check for one captured numerical position, seed 3118.
 * Original root identifier wzyyZJZM5VrevKTeQxHo84j4kSMQYvs8GTu3wr3XvAA
 *
 * javac -proc:none -source 8 -target 8 -d build tests/Sentry3118.java
 * java -Xmx768m -cp build sts1solver.search.Sentry3118
 *
 * The fixture has no potions, relics, healing, changing costs or random
 * targets. All three opponents start with one Artifact and alternate
 * attack and status. The first two independent shuffle words are exercised
 * by a recorded winning line before the two searches start.
 *
 * Explore every physical hand index, legal target and voluntary end turn.
 * The only state merging is full equality at the start of the same turn.
 * No production solver or game classes, scores or hand bounds are used.
 * Negative answers apply only to these inputs and the rules below.
 */
public final class Sentry3118 {
    private static final int MAX_TURN = 10;
    private static final int MAX_PILE = 120;
    private static final long PREFIX_LIMIT = Long.getLong("prefixLimit", 2000000000L);
    private static final long STATE_LIMIT = Long.getLong("stateLimit", 3000000L);
    private static final long[] SHUFFLE = {
        -2618855478806873606L, 7950773734929540405L, -342092585384692825L,
        6469989723892687757L, 3237275090611310005L, 7029642855466586061L
    };
    private static final int[][][] ORDERS = new int[SHUFFLE.length][MAX_PILE + 1][];

    private static final class Incomplete extends RuntimeException {
        Incomplete(String reason) { super(reason); }
    }

    private static void require(boolean ok, String reason) {
        if (!ok) throw new Incomplete(reason);
    }

    // The words above come from a saved copy of the battle's shuffle RNG.
    // A permutation depends only on the shuffle number and the pile size.
    private static int[] order(int word, int size) {
        require(word < SHUFFLE.length, "shuffle input exhausted");
        int[] result = ORDERS[word][size];
        if (result == null) {
            ArrayList<Integer> positions = new ArrayList<Integer>(size);
            for (int i = 0; i < size; i++) positions.add(i);
            Collections.shuffle(positions, new Random(SHUFFLE[word]));
            result = new int[size];
            for (int i = 0; i < size; i++) result[i] = positions.get(i);
            ORDERS[word][size] = result;
        }
        return result;
    }

    // Letters are local to this one input. S Strike, B Bash, D Defend,
    // A Anger, C Cleave, I Iron Wave, R Shrug It Off, X Dazed.
    private static int cost(byte card) {
        switch (card) {
            case 'A': return 0;
            case 'B': return 2;
            case 'S': case 'D': case 'C': case 'I': case 'R': return 1;
            case 'X': return -1;
            default: throw new Incomplete("unknown card " + card);
        }
    }

    private static boolean aimed(byte card) {
        return card == 'A' || card == 'B' || card == 'S' || card == 'I';
    }

    private static final class Board {
        int player, energy, block, turn, shuffles, exhaust;
        final int[] hp = new int[3], artifact = new int[3], vulnerable = new int[3];
        final byte[] hand = new byte[10], draw = new byte[MAX_PILE], discard = new byte[MAX_PILE];
        int held, left, spent;

        void copy(Board p) {
            player = p.player;
            energy = p.energy;
            block = p.block;
            turn = p.turn;
            shuffles = p.shuffles;
            exhaust = p.exhaust;
            for (int i = 0; i < 3; i++) {
                hp[i] = p.hp[i];
                artifact[i] = p.artifact[i];
                vulnerable[i] = p.vulnerable[i];
            }
            held = p.held;
            left = p.left;
            spent = p.spent;
            System.arraycopy(p.hand, 0, hand, 0, held);
            System.arraycopy(p.draw, 0, draw, 0, left);
            System.arraycopy(p.discard, 0, discard, 0, spent);
        }

        void push(byte card) {
            require(spent < discard.length, "discard storage exhausted");
            discard[spent++] = card;
        }

        void deal(int count) {
            while (count-- > 0 && held < hand.length) {
                if (left == 0) {
                    if (spent == 0) return;
                    int[] permutation = order(shuffles++, spent);
                    for (int i = 0; i < spent; i++) draw[i] = discard[permutation[i]];
                    left = spent;
                    spent = 0;
                }
                hand[held++] = draw[--left];
            }
        }

        void hit(int target, int amount) {
            if (vulnerable[target] != 0) amount = amount * 3 / 2;
            hp[target] = Math.max(0, hp[target] - amount);
        }

        boolean won() { return (hp[0] | hp[1] | hp[2]) == 0; }

        void play(int index, int target) {
            require(index >= 0 && index < held, "invalid hand index");
            byte card = hand[index];
            int price = cost(card);
            require(price >= 0 && price <= energy, "invalid card cost");
            require(aimed(card) ? target >= 0 && target < 3 && hp[target] > 0 : target == -1,
                    "invalid target");
            energy -= price;
            held--;
            System.arraycopy(hand, index + 1, hand, index, held - index);
            switch (card) {
                case 'S': hit(target, 6); break;
                case 'B':
                    hit(target, 8);
                    if (hp[target] > 0) {
                        if (artifact[target] > 0) artifact[target]--;
                        else vulnerable[target] += 2;
                    }
                    break;
                case 'A': hit(target, 6); push(card); break; // new copy
                case 'C':
                    for (int i = 0; i < 3; i++) if (hp[i] > 0) hit(i, 8);
                    break;
                case 'I': block += 5; hit(target, 5); break;
                case 'D': block += 5; break;
                case 'R': block += 8; deal(1); break;
                default: throw new Incomplete("unsupported play");
            }
            // Shrug draws while its own copy is still outside both piles.
            push(card);
        }

        boolean attacks(int i) { return (turn & 1) == (i & 1); }

        int afterDamage() {
            int incoming = 0;
            for (int i = 0; i < 3; i++) if (hp[i] > 0 && attacks(i)) incoming += 9;
            return player - Math.max(0, incoming - block);
        }

        void nextTurn(int remaining) {
            require(turn < MAX_TURN, "surviving branch beyond captured intent horizon");
            while (held != 0) {
                byte card = hand[--held];
                if (card == 'X') exhaust++;
                else push(card);
            }
            for (int i = 0; i < 3; i++) if (hp[i] > 0) {
                if (!attacks(i)) {
                    push((byte)'X');
                    push((byte)'X');
                }
                if (vulnerable[i] > 0) vulnerable[i]--;
            }
            turn++;
            player = remaining;
            energy = 3;
            block = 0;
            deal(5);
        }
    }

    private static Board opening() {
        Board b = new Board();
        b.player = 80;
        b.turn = 1;
        b.energy = 3;
        b.hp[0] = 41;
        b.hp[1] = 42;
        b.hp[2] = 41;
        Arrays.fill(b.artifact, 1);
        for (char c : "SBSDA".toCharArray()) b.hand[b.held++] = (byte)c;
        // Bottom to top. The rightmost card is drawn first.
        for (char c : "DCIRDCS".toCharArray()) b.draw[b.left++] = (byte)c;
        return b;
    }

    // Energy and block reset at this boundary. Turn fixes every intent.
    // Exhaust consists solely of Dazed. Equal faces have no other state.
    // Encode all pile lengths and contents, even discard order, and compare
    // the entire encoding on a hash hit.
    private static final class Start {
        final byte[] bytes;

        Start(Board b) {
            require(b.energy == 3 && b.block == 0, "wrong turn boundary");
            bytes = new byte[16 + b.held + b.left + b.spent];
            bytes[0] = (byte)b.turn;
            bytes[1] = (byte)b.player;
            bytes[2] = (byte)b.shuffles;
            bytes[3] = (byte)b.exhaust;
            bytes[4] = (byte)b.held;
            bytes[5] = (byte)b.left;
            bytes[6] = (byte)b.spent;
            for (int i = 0; i < 3; i++) {
                bytes[7 + i] = (byte)b.hp[i];
                bytes[10 + i] = (byte)b.artifact[i];
                bytes[13 + i] = (byte)b.vulnerable[i];
            }
            System.arraycopy(b.hand, 0, bytes, 16, b.held);
            System.arraycopy(b.draw, 0, bytes, 16 + b.held, b.left);
            System.arraycopy(b.discard, 0, bytes, 16 + b.held + b.left, b.spent);
        }

        void restore(Board b) {
            b.energy = 3;
            b.block = 0;
            b.turn = bytes[0];
            b.player = bytes[1];
            b.shuffles = bytes[2];
            b.exhaust = bytes[3];
            b.held = bytes[4];
            b.left = bytes[5];
            b.spent = bytes[6];
            for (int i = 0; i < 3; i++) {
                b.hp[i] = bytes[7 + i];
                b.artifact[i] = bytes[10 + i];
                b.vulnerable[i] = bytes[13 + i];
            }
            System.arraycopy(bytes, 16, b.hand, 0, b.held);
            System.arraycopy(bytes, 16 + b.held, b.draw, 0, b.left);
            System.arraycopy(bytes, 16 + b.held + b.left, b.discard, 0, b.spent);
        }

        public int hashCode() { return Arrays.hashCode(bytes); }
        public boolean equals(Object o) {
            return o instanceof Start && Arrays.equals(bytes, ((Start)o).bytes);
        }
    }

    private static final class Question {
        final int floor, deadline;
        final Board[] stack = new Board[12];
        final Board end = new Board();
        Set<Start> next;
        long prefixes, offered, merged, tooInjured, unique = 1;

        Question(int floor, int deadline) {
            this.floor = floor;
            this.deadline = deadline;
            for (int i = 0; i < stack.length; i++) stack[i] = new Board();
        }

        boolean visit(int depth) {
            if (++prefixes > PREFIX_LIMIT) throw new Incomplete("prefix limit reached");
            Board b = stack[depth];
            if (b.won()) {
                System.out.println("YES hp=" + b.player + " turn=" + b.turn);
                return true;
            }
            // Passing is a legal choice at every prefix, including the root.
            // The deadline applies only to the first question. For the second,
            // an unobserved next round must make the answer inconclusive.
            if (deadline == 0 || b.turn < deadline) {
                int remaining = b.afterDamage();
                if (remaining < floor) tooInjured++;
                else {
                    end.copy(b);
                    end.nextTurn(remaining);
                    offered++;
                    if (!next.add(new Start(end))) merged++;
                    else if (++unique > STATE_LIMIT) throw new Incomplete("state limit reached");
                }
            }
            for (int i = 0; i < b.held; i++) {
                byte card = b.hand[i];
                int price = cost(card);
                if (price < 0 || price > b.energy) continue;
                require(depth + 1 < stack.length, "play stack exhausted");
                Board child = stack[depth + 1];
                if (aimed(card)) {
                    for (int j = 0; j < 3; j++) if (b.hp[j] > 0) {
                        child.copy(b);
                        child.play(i, j);
                        if (visit(depth + 1)) return true;
                    }
                } else {
                    child.copy(b);
                    child.play(i, -1);
                    if (visit(depth + 1)) return true;
                }
            }
            return false;
        }

        boolean run() {
            System.out.println("Question hp>=" + floor + (deadline == 0 ? " any winning turn" : " turn<=" + deadline));
            require(STATE_LIMIT >= 1 && PREFIX_LIMIT >= 1, "invalid search limits");
            Set<Start> current = Collections.singleton(new Start(opening()));
            int turn = 1;
            while (!current.isEmpty()) {
                next = new HashSet<Start>();
                long before = prefixes;
                for (Start start : current) {
                    start.restore(stack[0]);
                    require(stack[0].turn == turn && stack[0].player >= floor, "mixed boundary");
                    if (visit(0)) return true;
                }
                System.out.printf("turn=%d start=%d next=%d prefixes=%d%n",
                        turn, current.size(), next.size(), prefixes - before);
                current = next;
                turn++;
            }
            System.out.printf("NO within fixture  prefixes=%d starts=%d offered=%d merged=%d belowFloor=%d%n",
                    prefixes, unique, offered, merged, tooInjured);
            return false;
        }
    }

    // A recorded positive control. These moves and expected hands are used
    // only here, never to guide the independent enumeration.
    private static void checkWitness() {
        String[] hands = {"SBSDA", "SCDRI", "DSCSX", "DXSIA", "BCADX", "XXRXI", "AXBXC"};
        String[] plays = {"A0 S0 S0 D", "D I0 R", "C S0 D", "A1 S1 I0 D", "C B1 A1", "I2 R", "A2 B2 C"};
        int[][] health = {{80,41,42,41}, {76,23,42,41}, {76,18,42,41}, {72,4,34,33},
                {72,0,22,33}, {72,0,0,25}, {72,0,0,20}};
        Board b = opening();
        for (int t = 0; t < plays.length; t++) {
            require(b.held == hands[t].length() && b.player == health[t][0], "witness hand size or HP mismatch");
            for (int i = 0; i < b.held; i++) require(b.hand[i] == hands[t].charAt(i), "witness hand mismatch");
            for (int i = 0; i < 3; i++) require(b.hp[i] == health[t][1 + i], "witness target mismatch");
            for (String step : plays[t].split(" ")) {
                int i = 0;
                while (i < b.held && b.hand[i] != step.charAt(0)) i++;
                b.play(i, step.length() == 1 ? -1 : step.charAt(1) - '0');
            }
            if (t + 1 < plays.length) b.nextTurn(b.afterDamage());
        }
        require(b.won() && b.player == 72 && b.turn == 7 && b.shuffles == 2, "winning witness mismatch");
        System.out.println("Witness OK  hp=72 turn=7 shuffles=2");
    }

    // The native regression harness checks the recorded opening before
    // comparing its verified score. Keep this class independent of the game.
    static void matchOpening(String key, String hand, String bottomToTop, long[] seeds) {
        require("wzyyZJZM5VrevKTeQxHo84j4kSMQYvs8GTu3wr3XvAA".equals(key), "opening hash drift");
        Board b = opening();
        require(hand.equals(new String(b.hand, 0, b.held, java.nio.charset.StandardCharsets.US_ASCII))
                && bottomToTop.equals(new String(b.draw, 0, b.left, java.nio.charset.StandardCharsets.US_ASCII)),
                "opening order drift");
        require(seeds.length >= SHUFFLE.length && Arrays.equals(SHUFFLE, Arrays.copyOf(seeds, SHUFFLE.length)),
                "shuffle input drift");
    }

    public static void main(String[] args) {
        try {
            require(args.length == 0, "this fixture takes no positional arguments");
            System.out.println("Sentry3118  prefixLimit=" + PREFIX_LIMIT + " stateLimit=" + STATE_LIMIT);
            checkWitness();
            if (Boolean.getBoolean("sts1test.witnessOnly")) return;
            if (new Question(72, 6).run() || new Question(73, 0).run()) System.exit(1);
        } catch (Incomplete failure) {
            System.err.println("INCONCLUSIVE  " + failure.getMessage());
            System.exit(2);
        } catch (OutOfMemoryError failure) {
            System.err.println("INCONCLUSIVE  insufficient memory");
            System.exit(2);
        }
    }
}
