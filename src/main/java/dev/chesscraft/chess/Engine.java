package dev.chesscraft.chess;

import java.util.Arrays;
import java.util.Random;

/** Встроенный движок: альфа-бета с таблицей позиций. Работает без внешних программ. */
public final class Engine {
    public static final int MATE = 100000;
    private static final int INF = MATE * 2, MASK = (1 << 18) - 1;
    static final int[] VAL = {0, 100, 320, 330, 500, 900, 0};

    // таблицы «фигура-поле»: взгляд белых, первая строка = 8-я горизонталь
    private static final int[][] PST = {
        {0,0,0,0,0,0,0,0, 50,50,50,50,50,50,50,50, 10,10,20,30,30,20,10,10, 5,5,10,25,25,10,5,5,
         0,0,0,20,20,0,0,0, 5,-5,-10,0,0,-10,-5,5, 5,10,10,-20,-20,10,10,5, 0,0,0,0,0,0,0,0},
        {-50,-40,-30,-30,-30,-30,-40,-50, -40,-20,0,0,0,0,-20,-40, -30,0,10,15,15,10,0,-30, -30,5,15,20,20,15,5,-30,
         -30,0,15,20,20,15,0,-30, -30,5,10,15,15,10,5,-30, -40,-20,0,5,5,0,-20,-40, -50,-40,-30,-30,-30,-30,-40,-50},
        {-20,-10,-10,-10,-10,-10,-10,-20, -10,0,0,0,0,0,0,-10, -10,0,5,10,10,5,0,-10, -10,5,5,10,10,5,5,-10,
         -10,0,10,10,10,10,0,-10, -10,10,10,10,10,10,10,-10, -10,5,0,0,0,0,5,-10, -20,-10,-10,-10,-10,-10,-10,-20},
        {0,0,0,0,0,0,0,0, 5,10,10,10,10,10,10,5, -5,0,0,0,0,0,0,-5, -5,0,0,0,0,0,0,-5,
         -5,0,0,0,0,0,0,-5, -5,0,0,0,0,0,0,-5, -5,0,0,0,0,0,0,-5, 0,0,0,5,5,0,0,0},
        {-20,-10,-10,-5,-5,-10,-10,-20, -10,0,0,0,0,0,0,-10, -10,0,5,5,5,5,0,-10, -5,0,5,5,5,5,0,-5,
         0,0,5,5,5,5,0,-5, -10,5,5,5,5,5,0,-10, -10,0,5,0,0,0,0,-10, -20,-10,-10,-5,-5,-10,-10,-20},
        {-30,-40,-40,-50,-50,-40,-40,-30, -30,-40,-40,-50,-50,-40,-40,-30, -30,-40,-40,-50,-50,-40,-40,-30,
         -30,-40,-40,-50,-50,-40,-40,-30, -20,-30,-30,-40,-40,-30,-30,-20, -10,-20,-20,-20,-20,-20,-20,-10,
         20,20,0,0,0,0,20,20, 20,30,10,0,0,10,30,20}};
    private static final int[] KING_END = {
        -50,-40,-30,-20,-20,-30,-40,-50, -30,-20,-10,0,0,-10,-20,-30, -30,-10,20,30,30,20,-10,-30,
        -30,-10,30,40,40,30,-10,-30, -30,-10,30,40,40,30,-10,-30, -30,-10,20,30,30,20,-10,-30,
        -30,-30,0,0,0,0,-30,-30, -50,-30,-30,-30,-30,-30,-30,-50};

    public record Result(int move, int score, int depth) {}

    private final long[] ttKey = new long[MASK + 1];
    private final int[] ttMove = new int[MASK + 1], ttScore = new int[MASK + 1];
    private final byte[] ttDepth = new byte[MASK + 1], ttFlag = new byte[MASK + 1];
    private final int[][] killers = new int[128][2];
    private final int[] history = new int[4096];
    private long deadline, nodes;
    private boolean stopped;
    private int exclude, rootMove;
    public volatile boolean cancel;

    public static int evaluate(Board b) {
        int score = 0, phase = 0, wk = 0, bk = 0, wb = 0, bb = 0;
        int[] wp = new int[10], bp = new int[10];
        for (int s = 0; s < 64; s++) {
            if (b.sq[s] == Board.P) wp[(s & 7) + 1]++;
            if (b.sq[s] == -Board.P) bp[(s & 7) + 1]++;
        }
        for (int s = 0; s < 64; s++) {
            int pc = b.sq[s];
            if (pc == 0) continue;
            int c = pc > 0 ? 1 : -1, t = pc * c, i = c > 0 ? s ^ 56 : s, f = (s & 7) + 1;
            if (t == Board.K) { if (c > 0) wk = i; else bk = i; continue; }
            int v = VAL[t] + PST[t - 1][i];
            if (t == Board.N) phase++;
            if (t == Board.B) { phase++; if (c > 0) wb++; else bb++; }
            if (t == Board.R) {
                phase += 2;
                if (wp[f] + bp[f] == 0) v += 20;
            }
            if (t == Board.Q) phase += 4;
            if (t == Board.P) {
                int[] own = c > 0 ? wp : bp;
                if (own[f] > 1) v -= 12;
                if (own[f - 1] == 0 && own[f + 1] == 0) v -= 10;
                int rank = c > 0 ? s >> 3 : 7 - (s >> 3);
                boolean passed = true;
                for (int r = (s >> 3) + c; r >= 0 && r < 8 && passed; r += c)
                    for (int df = -1; df <= 1; df++) {
                        int x = (s & 7) + df;
                        if (x >= 0 && x < 8 && b.sq[r * 8 + x] == -c) { passed = false; break; }
                    }
                if (passed) v += rank * rank * 3;
            }
            score += c * v;
        }
        phase = Math.min(phase, 24);
        score += (PST[5][wk] * phase + KING_END[wk] * (24 - phase)) / 24;
        score -= (PST[5][bk] * phase + KING_END[bk] * (24 - phase)) / 24;
        if (wb >= 2) score += 30;
        if (bb >= 2) score -= 30;
        return score * b.side;
    }

    /** exclude != 0 — искать лучший ход, кроме этого (для «второй линии»). null, если ходов нет. */
    public Result search(Board board, int maxDepth, long millis, int exclude) {
        Board b = board.copy();
        int[] legal = b.legal();
        if (legal.length == 0 || (exclude != 0 && legal.length < 2)) return null;
        this.exclude = exclude;
        deadline = System.nanoTime() + millis * 1_000_000L;
        stopped = false;
        Arrays.fill(history, 0);
        for (int[] k : killers) Arrays.fill(k, 0);
        Result best = new Result(legal[0] == exclude ? legal[1] : legal[0], evaluate(b), 0);
        for (int d = 1; d <= maxDepth; d++) {
            rootMove = 0;
            int s = negamax(b, d, -INF, INF, 0, false);
            if (stopped) break;
            if (rootMove != 0) best = new Result(rootMove, s, d);
            if (Math.abs(s) > MATE - 100) break;
        }
        return best;
    }

    /** Ход слабого бота: неглубокий поиск плюс случайный «шум» в оценке. */
    public int weakMove(Board board, int depth, int noise, Random rnd) {
        Board b = board.copy();
        deadline = System.nanoTime() + 20_000_000_000L;
        stopped = false;
        exclude = 0;
        int best = 0;
        double bestScore = -1e18;
        for (int m : b.legal()) {
            b.make(m);
            int s = b.legal().length == 0 ? (b.inCheck() ? MATE : 0) : -negamax(b, depth - 1, -INF, INF, 1, false);
            b.unmake(m);
            double v = s + rnd.nextGaussian() * noise;
            if (v > bestScore) { bestScore = v; best = m; }
        }
        return best;
    }

    private void tick() {
        if ((++nodes & 1023) == 0 && (cancel || System.nanoTime() > deadline)) stopped = true;
    }

    private int negamax(Board b, int depth, int alpha, int beta, int ply, boolean nullOk) {
        tick();
        if (stopped) return 0;
        if (ply > 0 && (b.half >= 100 || b.repetitions() > 1 || b.insufficient())) return 0;
        boolean check = b.inCheck();
        if (check && ply < 40) depth++;
        if (depth <= 0 || ply >= 100) return quiesce(b, alpha, beta, ply);
        int idx = (int) (b.hash & MASK), hashMove = 0;
        boolean excluding = ply == 0 && exclude != 0;
        if (ttKey[idx] == b.hash) {
            hashMove = ttMove[idx];
            if (ply > 0 && ttDepth[idx] >= depth) {
                int s = ttScore[idx];
                if (s > MATE - 1000) s -= ply; else if (s < -MATE + 1000) s += ply;
                int f = ttFlag[idx];
                if (f == 0 || (f == 1 && s >= beta) || (f == 2 && s <= alpha)) return s;
            }
        }
        if (nullOk && !check && depth >= 3 && hasPieces(b) && evaluate(b) >= beta) {
            b.makeNull();
            int s = -negamax(b, depth - 3, -beta, -beta + 1, ply + 1, false);
            b.unmakeNull();
            if (stopped) return 0;
            if (s >= beta) return beta;
        }
        int[] moves = new int[256];
        int n = b.generate(moves, false);
        int[] order = scores(b, moves, n, hashMove, ply);
        int best = -INF, bestMove = 0, legal = 0, orig = alpha;
        for (int i = 0; i < n; i++) {
            pick(moves, order, i, n);
            int m = moves[i];
            if (excluding && m == exclude) continue;
            boolean quiet = b.sq[Board.to(m)] == 0 && (m & Board.EP) == 0 && Board.promo(m) == 0;
            if (!b.make(m)) continue;
            legal++;
            int s;
            if (legal == 1) s = -negamax(b, depth - 1, -beta, -alpha, ply + 1, true);
            else {
                int reduce = depth >= 3 && legal > 4 && quiet && !check ? 1 : 0;
                s = -negamax(b, depth - 1 - reduce, -alpha - 1, -alpha, ply + 1, true);
                if (s > alpha && (reduce > 0 || s < beta)) s = -negamax(b, depth - 1, -beta, -alpha, ply + 1, true);
            }
            b.unmake(m);
            if (stopped) return 0;
            if (s > best) {
                best = s;
                bestMove = m;
                if (ply == 0) rootMove = m;
            }
            if (s > alpha) alpha = s;
            if (alpha >= beta) {
                if (quiet) {
                    killers[ply][1] = killers[ply][0];
                    killers[ply][0] = m;
                    history[m & 4095] += depth * depth;
                }
                break;
            }
        }
        if (legal == 0) return check ? -MATE + ply : 0;
        if (!excluding) {
            int s = best;
            if (s > MATE - 1000) s += ply; else if (s < -MATE + 1000) s -= ply;
            ttKey[idx] = b.hash;
            ttMove[idx] = bestMove;
            ttScore[idx] = s;
            ttDepth[idx] = (byte) Math.min(depth, 120);
            ttFlag[idx] = (byte) (best >= beta ? 1 : best <= orig ? 2 : 0);
        }
        return best;
    }

    private int quiesce(Board b, int alpha, int beta, int ply) {
        tick();
        if (stopped) return 0;
        int stand = evaluate(b);
        if (stand >= beta || ply >= 110) return stand;
        alpha = Math.max(alpha, stand);
        int[] moves = new int[256];
        int n = b.generate(moves, true);
        int[] order = scores(b, moves, n, 0, Math.min(ply, 127));
        for (int i = 0; i < n; i++) {
            pick(moves, order, i, n);
            int m = moves[i];
            if (Board.promo(m) == 0 && stand + VAL[Math.abs(b.sq[Board.to(m)])] + 200 < alpha) continue;
            if (!b.make(m)) continue;
            int s = -quiesce(b, -beta, -alpha, ply + 1);
            b.unmake(m);
            if (stopped) return 0;
            if (s >= beta) return s;
            alpha = Math.max(alpha, s);
        }
        return alpha;
    }

    private static boolean hasPieces(Board b) {
        for (int pc : b.sq) {
            int t = pc * b.side;
            if (t > Board.P && t < Board.K) return true;
        }
        return false;
    }

    private int[] scores(Board b, int[] moves, int n, int hashMove, int ply) {
        int[] o = new int[n];
        for (int i = 0; i < n; i++) {
            int m = moves[i], victim = Math.abs(b.sq[Board.to(m)]);
            if (m == hashMove) o[i] = 1 << 30;
            else if (victim != 0) o[i] = (1 << 28) + VAL[victim] * 10 - VAL[Math.abs(b.sq[Board.from(m)])];
            else if (Board.promo(m) != 0) o[i] = (1 << 27) + Board.promo(m);
            else if (m == killers[ply][0] || m == killers[ply][1]) o[i] = 1 << 26;
            else o[i] = Math.min(history[m & 4095], 1 << 25);
        }
        return o;
    }

    private static void pick(int[] moves, int[] order, int i, int n) {
        int k = i;
        for (int j = i + 1; j < n; j++) if (order[j] > order[k]) k = j;
        int m = moves[i]; moves[i] = moves[k]; moves[k] = m;
        int o = order[i]; order[i] = order[k]; order[k] = o;
    }

    /** Статический размен: сколько материала выиграет сторона by, начав брать на поле s. */
    static int see(int[] board, int s, int by) {
        int[] b = board.clone();
        int from = -1, best = Integer.MAX_VALUE;
        for (int a = 0; a < 64; a++) {
            if (b[a] * by <= 0 || !attacks(b, a, s)) continue;
            int v = b[a] * by == Board.K ? 10000 : VAL[b[a] * by];
            if (v < best) { best = v; from = a; }
        }
        if (from < 0) return 0;
        if (best == 10000 && Board.attacked(b, s, -by)) return 0;
        int gain = VAL[Math.abs(b[s])];
        b[s] = b[from];
        b[from] = 0;
        return Math.max(0, gain - see(b, s, -by));
    }

    private static boolean attacks(int[] b, int from, int to) {
        int pc = Math.abs(b[from]), c = b[from] > 0 ? 1 : -1;
        int df = (to & 7) - (from & 7), dr = (to >> 3) - (from >> 3);
        if (pc == Board.P) return dr == c && Math.abs(df) == 1;
        if (pc == Board.N) return Math.abs(df * dr) == 2;
        if (pc == Board.K) return Math.max(Math.abs(df), Math.abs(dr)) == 1;
        boolean straight = df == 0 || dr == 0, diag = Math.abs(df) == Math.abs(dr);
        if (from == to || !(pc == Board.R && straight || pc == Board.B && diag || pc == Board.Q && (straight || diag))) return false;
        int step = Integer.signum(dr) * 8 + Integer.signum(df);
        for (int x = from + step; x != to; x += step) if (b[x] != 0) return false;
        return true;
    }
}
