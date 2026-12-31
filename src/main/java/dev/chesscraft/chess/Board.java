package dev.chesscraft.chess;

import java.util.Arrays;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Позиция и правила. Клетки: 0=a1, 63=h8. Фигуры 1..6 = PNBRQK, отрицательные = чёрные. */
public final class Board {
    public static final int P = 1, N = 2, B = 3, R = 4, Q = 5, K = 6;
    public static final int EP = 1 << 15, CASTLE = 1 << 16, DOUBLE = 1 << 17;
    public static final String START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
    private static final Pattern SAN = Pattern.compile("^([KQRBN])?([a-h])?([1-8])?x?([a-h][1-8])(=?([QRBN]))?$");

    public final int[] sq = new int[64];
    public int side = 1, castling, ep = -1, half, full = 1, ply;
    public long hash;
    private final int[] kingSq = new int[2];
    private int[] uCap = new int[256], uCastle = new int[256], uEp = new int[256], uHalf = new int[256];
    private long[] uHash = new long[256];

    private static final int[][] KNIGHT = new int[64][], KING = new int[64][];
    private static final int[][][] RAYS = new int[64][8][];
    private static final int[] CASTLE_MASK = new int[64];
    private static final long[][] Z = new long[13][64];
    private static final long[] ZC = new long[16], ZE = new long[8];
    private static final long ZS;

    static {
        int[][] kn = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (int s = 0; s < 64; s++) {
            int f = s & 7, r = s >> 3;
            KNIGHT[s] = targets(f, r, kn);
            KING[s] = targets(f, r, dirs);
            for (int d = 0; d < 8; d++) {
                int[] tmp = new int[7];
                int n = 0, x = f + dirs[d][0], y = r + dirs[d][1];
                while (x >= 0 && x < 8 && y >= 0 && y < 8) {
                    tmp[n++] = y * 8 + x;
                    x += dirs[d][0];
                    y += dirs[d][1];
                }
                RAYS[s][d] = Arrays.copyOf(tmp, n);
            }
            CASTLE_MASK[s] = 15;
        }
        CASTLE_MASK[0] = 13; CASTLE_MASK[4] = 12; CASTLE_MASK[7] = 14;
        CASTLE_MASK[56] = 7; CASTLE_MASK[60] = 3; CASTLE_MASK[63] = 11;
        Random rnd = new Random(20260101L);
        for (long[] row : Z) for (int i = 0; i < 64; i++) row[i] = rnd.nextLong();
        for (int i = 0; i < 16; i++) ZC[i] = rnd.nextLong();
        for (int i = 0; i < 8; i++) ZE[i] = rnd.nextLong();
        ZS = rnd.nextLong();
    }

    private static int[] targets(int f, int r, int[][] steps) {
        int[] tmp = new int[8];
        int n = 0;
        for (int[] d : steps) {
            int x = f + d[0], y = r + d[1];
            if (x >= 0 && x < 8 && y >= 0 && y < 8) tmp[n++] = y * 8 + x;
        }
        return Arrays.copyOf(tmp, n);
    }

    public Board() { this(START); }

    public Board(String fen) { setFen(fen); }

    private void setFen(String fen) {
        String[] p = fen.trim().split("\\s+");
        int r = 7, f = 0;
        for (char c : p[0].toCharArray()) {
            if (c == '/') { r--; f = 0; }
            else if (Character.isDigit(c)) f += c - '0';
            else {
                int t = "pnbrqk".indexOf(Character.toLowerCase(c)) + 1;
                if (t == 0 || f > 7 || r < 0) throw new IllegalArgumentException("Неверный FEN: " + fen);
                sq[r * 8 + f] = Character.isUpperCase(c) ? t : -t;
                if (t == K) kingSq[Character.isUpperCase(c) ? 0 : 1] = r * 8 + f;
                f++;
            }
        }
        side = p.length > 1 && p[1].equals("b") ? -1 : 1;
        if (p.length > 2) {
            if (p[2].contains("K")) castling |= 1;
            if (p[2].contains("Q")) castling |= 2;
            if (p[2].contains("k")) castling |= 4;
            if (p[2].contains("q")) castling |= 8;
        }
        if (p.length > 3 && !p[3].equals("-")) {
            int e = parseSquare(p[3]), from = e - 8 * side;
            // взятие на проходе учитываем, только если есть пешка, способная его сделать
            if (((from & 7) > 0 && sq[from - 1] == side) || ((from & 7) < 7 && sq[from + 1] == side)) ep = e;
        }
        half = p.length > 4 ? Integer.parseInt(p[4]) : 0;
        full = p.length > 5 ? Integer.parseInt(p[5]) : 1;
        for (int s = 0; s < 64; s++) if (sq[s] != 0) hash ^= z(sq[s], s);
        hash ^= ZC[castling];
        if (ep >= 0) hash ^= ZE[ep & 7];
        if (side < 0) hash ^= ZS;
    }

    private static long z(int piece, int s) { return Z[piece + 6][s]; }

    public Board copy() {
        Board b = new Board("8/8/8/8/8/8/8/8 w - - 0 1");
        System.arraycopy(sq, 0, b.sq, 0, 64);
        b.side = side; b.castling = castling; b.ep = ep; b.half = half; b.full = full; b.ply = ply; b.hash = hash;
        b.kingSq[0] = kingSq[0]; b.kingSq[1] = kingSq[1];
        b.uCap = uCap.clone(); b.uCastle = uCastle.clone(); b.uEp = uEp.clone();
        b.uHalf = uHalf.clone(); b.uHash = uHash.clone();
        return b;
    }

    public static int from(int m) { return m & 63; }
    public static int to(int m) { return (m >> 6) & 63; }
    public static int promo(int m) { return (m >> 12) & 7; }
    private static int move(int f, int t) { return f | (t << 6); }

    public static int parseSquare(String s) { return (s.charAt(1) - '1') * 8 + (s.charAt(0) - 'a'); }
    public static String squareName(int s) { return "" + (char) ('a' + (s & 7)) + (char) ('1' + (s >> 3)); }

    public boolean attacked(int s, int by) { return attacked(sq, s, by); }

    static boolean attacked(int[] b, int s, int by) {
        int f = s & 7, pr = (s >> 3) - by;
        if (pr >= 0 && pr < 8) {
            if (f > 0 && b[pr * 8 + f - 1] == P * by) return true;
            if (f < 7 && b[pr * 8 + f + 1] == P * by) return true;
        }
        for (int t : KNIGHT[s]) if (b[t] == N * by) return true;
        for (int t : KING[s]) if (b[t] == K * by) return true;
        for (int d = 0; d < 8; d++) {
            for (int t : RAYS[s][d]) {
                int v = b[t] * by;
                if (v == 0) continue;
                if (v == Q || (d < 4 && v == R) || (d >= 4 && v == B)) return true;
                break;
            }
        }
        return false;
    }

    public boolean inCheck() { return attacked(kingSq[side > 0 ? 0 : 1], -side); }

    /** Псевдолегальные ходы; noisy = только взятия и превращения. */
    public int generate(int[] out, boolean noisy) {
        int n = 0;
        for (int s = 0; s < 64; s++) {
            int pc = sq[s] * side;
            if (pc <= 0) continue;
            if (pc == P) {
                int to = s + 8 * side, r = s >> 3, f = s & 7;
                boolean last = side > 0 ? r == 6 : r == 1;
                if (sq[to] == 0 && (!noisy || last)) {
                    n = addPawn(out, n, s, to, last);
                    if (!noisy && r == (side > 0 ? 1 : 6) && sq[to + 8 * side] == 0) out[n++] = move(s, to + 8 * side) | DOUBLE;
                }
                for (int df = -1; df <= 1; df += 2) {
                    if (f + df < 0 || f + df > 7) continue;
                    int c = to + df;
                    if (sq[c] * side < 0) n = addPawn(out, n, s, c, last);
                    else if (c == ep) out[n++] = move(s, c) | EP;
                }
            } else if (pc == N || pc == K) {
                for (int to : (pc == N ? KNIGHT : KING)[s]) {
                    int t = sq[to] * side;
                    if (t < 0 || (t == 0 && !noisy)) out[n++] = move(s, to);
                }
                if (pc == K && !noisy) n = castles(out, n, s);
            } else {
                int first = pc == B ? 4 : 0, end = pc == R ? 4 : 8;
                for (int d = first; d < end; d++) {
                    for (int to : RAYS[s][d]) {
                        int t = sq[to] * side;
                        if (t > 0) break;
                        if (t < 0 || !noisy) out[n++] = move(s, to);
                        if (t < 0) break;
                    }
                }
            }
        }
        return n;
    }

    private int addPawn(int[] out, int n, int from, int to, boolean last) {
        if (!last) out[n++] = move(from, to);
        else for (int p = Q; p >= N; p--) out[n++] = move(from, to) | (p << 12);
        return n;
    }

    private int castles(int[] out, int n, int s) {
        int base = side > 0 ? 0 : 56;
        if (s != base + 4 || inCheck()) return n;
        if ((castling & (side > 0 ? 1 : 4)) != 0 && sq[base + 5] == 0 && sq[base + 6] == 0 && sq[base + 7] == R * side
                && !attacked(base + 5, -side) && !attacked(base + 6, -side)) out[n++] = move(s, base + 6) | CASTLE;
        if ((castling & (side > 0 ? 2 : 8)) != 0 && sq[base + 1] == 0 && sq[base + 2] == 0 && sq[base + 3] == 0
                && sq[base] == R * side && !attacked(base + 3, -side) && !attacked(base + 2, -side))
            out[n++] = move(s, base + 2) | CASTLE;
        return n;
    }

    private void push() {
        if (ply >= uCap.length) {
            int size = uCap.length * 2;
            uCap = Arrays.copyOf(uCap, size); uCastle = Arrays.copyOf(uCastle, size); uEp = Arrays.copyOf(uEp, size);
            uHalf = Arrays.copyOf(uHalf, size); uHash = Arrays.copyOf(uHash, size);
        }
        uCastle[ply] = castling; uEp[ply] = ep; uHalf[ply] = half; uHash[ply] = hash;
    }

    /** Делает псевдолегальный ход. Возвращает false (и ничего не меняет), если король остаётся под боем. */
    public boolean make(int m) {
        int from = from(m), to = to(m), pc = sq[from], cap = sq[to];
        push();
        uCap[ply++] = cap;
        if (ep >= 0) hash ^= ZE[ep & 7];
        ep = -1;
        half++;
        if (cap != 0) { hash ^= z(cap, to); half = 0; }
        int placed = promo(m) != 0 ? promo(m) * side : pc;
        hash ^= z(pc, from) ^ z(placed, to);
        sq[from] = 0;
        sq[to] = placed;
        if (pc * side == P) {
            half = 0;
            if ((m & EP) != 0) {
                int v = to - 8 * side;
                hash ^= z(sq[v], v);
                sq[v] = 0;
            }
            if ((m & DOUBLE) != 0 && (((to & 7) > 0 && sq[to - 1] == -side) || ((to & 7) < 7 && sq[to + 1] == -side))) {
                ep = from + 8 * side;
                hash ^= ZE[ep & 7];
            }
        } else if (pc * side == K) {
            kingSq[side > 0 ? 0 : 1] = to;
            if ((m & CASTLE) != 0) {
                int rf = to > from ? from + 3 : from - 4, rt = to > from ? from + 1 : from - 1, rook = sq[rf];
                sq[rf] = 0;
                sq[rt] = rook;
                hash ^= z(rook, rf) ^ z(rook, rt);
            }
        }
        hash ^= ZC[castling];
        castling &= CASTLE_MASK[from] & CASTLE_MASK[to];
        hash ^= ZC[castling] ^ ZS;
        if (side < 0) full++;
        side = -side;
        if (attacked(kingSq[side > 0 ? 1 : 0], side)) {
            unmake(m);
            return false;
        }
        return true;
    }

    public void unmake(int m) {
        int from = from(m), to = to(m);
        side = -side;
        if (side < 0) full--;
        ply--;
        int pc = promo(m) != 0 ? P * side : sq[to];
        sq[from] = pc;
        sq[to] = uCap[ply];
        if ((m & EP) != 0) sq[to - 8 * side] = -side;
        if (pc * side == K) {
            kingSq[side > 0 ? 0 : 1] = from;
            if ((m & CASTLE) != 0) {
                int rf = to > from ? from + 3 : from - 4, rt = to > from ? from + 1 : from - 1;
                sq[rf] = sq[rt];
                sq[rt] = 0;
            }
        }
        castling = uCastle[ply]; ep = uEp[ply]; half = uHalf[ply]; hash = uHash[ply];
    }

    public void makeNull() {
        push();
        ply++;
        if (ep >= 0) hash ^= ZE[ep & 7];
        ep = -1;
        half = 0;
        side = -side;
        hash ^= ZS;
    }

    public void unmakeNull() {
        side = -side;
        ply--;
        castling = uCastle[ply]; ep = uEp[ply]; half = uHalf[ply]; hash = uHash[ply];
    }

    public int[] legal() {
        int[] buf = new int[256], out = new int[256];
        int n = generate(buf, false), k = 0;
        for (int i = 0; i < n; i++) {
            if (make(buf[i])) {
                unmake(buf[i]);
                out[k++] = buf[i];
            }
        }
        return Arrays.copyOf(out, k);
    }

    public int repetitions() {
        int c = 1;
        for (int i = ply - 2; i >= 0 && i >= ply - half; i -= 2) if (uHash[i] == hash) c++;
        return c;
    }

    public boolean insufficient() {
        int knights = 0, light = 0, dark = 0;
        for (int s = 0; s < 64; s++) {
            int t = Math.abs(sq[s]);
            if (t == P || t == R || t == Q) return false;
            if (t == N) knights++;
            if (t == B) { if ((((s & 7) + (s >> 3)) & 1) == 0) dark++; else light++; }
        }
        return knights + light + dark <= 1 || (knights == 0 && (light == 0 || dark == 0));
    }

    public String fen() {
        StringBuilder s = new StringBuilder();
        for (int r = 7; r >= 0; r--) {
            int empty = 0;
            for (int f = 0; f < 8; f++) {
                int pc = sq[r * 8 + f];
                if (pc == 0) { empty++; continue; }
                if (empty > 0) s.append(empty);
                empty = 0;
                char c = " pnbrqk".charAt(Math.abs(pc));
                s.append(pc > 0 ? Character.toUpperCase(c) : c);
            }
            if (empty > 0) s.append(empty);
            if (r > 0) s.append('/');
        }
        s.append(side > 0 ? " w " : " b ");
        if (castling == 0) s.append('-');
        else for (int i = 0; i < 4; i++) if ((castling & (1 << i)) != 0) s.append("KQkq".charAt(i));
        s.append(' ').append(ep < 0 ? "-" : squareName(ep)).append(' ').append(half).append(' ').append(full);
        return s.toString();
    }

    public String uci(int m) {
        return squareName(from(m)) + squareName(to(m)) + (promo(m) != 0 ? "" + " pnbrqk".charAt(promo(m)) : "");
    }

    public int fromUci(String u) {
        for (int m : legal()) if (uci(m).equals(u)) return m;
        return 0;
    }

    /** Нотация SAN для легального хода в этой позиции. */
    public String san(int m) {
        int from = from(m), to = to(m), t = Math.abs(sq[from]);
        StringBuilder s = new StringBuilder();
        if ((m & CASTLE) != 0) s.append(to > from ? "O-O" : "O-O-O");
        else {
            boolean capture = sq[to] != 0 || (m & EP) != 0;
            if (t == P) {
                if (capture) s.append((char) ('a' + (from & 7)));
            } else {
                s.append(" PNBRQK".charAt(t));
                boolean other = false, sameFile = false, sameRank = false;
                for (int o : legal()) {
                    int of = from(o);
                    if (of == from || to(o) != to || Math.abs(sq[of]) != t) continue;
                    other = true;
                    if ((of & 7) == (from & 7)) sameFile = true;
                    if ((of >> 3) == (from >> 3)) sameRank = true;
                }
                if (other) {
                    if (!sameFile) s.append((char) ('a' + (from & 7)));
                    else if (!sameRank) s.append((char) ('1' + (from >> 3)));
                    else s.append(squareName(from));
                }
            }
            if (capture) s.append('x');
            s.append(squareName(to));
            if (promo(m) != 0) s.append('=').append(" PNBRQK".charAt(promo(m)));
        }
        if (make(m)) {
            if (inCheck()) s.append(legal().length == 0 ? '#' : '+');
            unmake(m);
        }
        return s.toString();
    }

    /** Разбор SAN; 0, если ход не найден. */
    public int parseSan(String san) {
        String s = san.replaceAll("[+#!?]+$", "").replace('0', 'O');
        int[] moves = legal();
        if (s.equals("O-O") || s.equals("O-O-O")) {
            for (int m : moves) if ((m & CASTLE) != 0 && (to(m) > from(m)) == s.equals("O-O")) return m;
            return 0;
        }
        Matcher x = SAN.matcher(s);
        if (!x.matches()) return 0;
        int t = x.group(1) == null ? P : " PNBRQK".indexOf(x.group(1));
        int to = parseSquare(x.group(4));
        int promo = x.group(6) == null ? 0 : " PNBRQK".indexOf(x.group(6));
        for (int m : moves) {
            int from = from(m);
            if (to(m) != to || Math.abs(sq[from]) != t || promo(m) != promo) continue;
            if (x.group(2) != null && (from & 7) != x.group(2).charAt(0) - 'a') continue;
            if (x.group(3) != null && (from >> 3) != x.group(3).charAt(0) - '1') continue;
            return m;
        }
        return 0;
    }
}
