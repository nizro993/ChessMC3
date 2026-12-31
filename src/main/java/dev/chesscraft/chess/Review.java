package dev.chesscraft.chess;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Обзор партии: оценка каждой позиции и классификация ходов по потере «ожидаемых очков».
 * Пороги Excellent..Blunder совпадают с опубликованными chess.com; Brilliant/Great/Miss — своё приближение.
 */
public final class Review {
    public enum Cls {
        BRILLIANT("!!", "Бриллиант", 0xFF17C3B2), GREAT("!", "Great", 0xFF3D7BD9),
        BEST("★", "Лучший", 0xFF4C9A2A), EXCELLENT("✔", "Отличный", 0xFF6FAF3A),
        GOOD("✓", "Хороший", 0xFF7E9C72), BOOK("B", "Книжный", 0xFF9C7A4F), FORCED("→", "Вынужд.", 0xFF707070),
        INACCURACY("?!", "Неточность", 0xFFD9A400), MISTAKE("?", "Ошибка", 0xFFE0701F),
        MISS("✖", "Miss", 0xFFD9455F), BLUNDER("??", "Зевок", 0xFFC0201A);

        public final String symbol, label;
        public final int color;

        Cls(String symbol, String label, int color) {
            this.symbol = symbol;
            this.label = label;
            this.color = color;
        }
    }

    public final Game game;
    public final int total;
    public final Cls[] cls;
    /** evalWhite[i] и best[i] относятся к позиции после i ходов. */
    public final int[] evalWhite, best;
    public double whiteAcc, blackAcc;
    public String opening = "";
    public volatile int done;
    public volatile boolean finished, cancel;
    public volatile String error, engineName = "встроенный";
    private final Map<Long, String> book = new HashMap<>();
    private final Engine engine = new Engine();

    public Review(Game game) {
        this.game = game;
        total = game.moves.size();
        cls = new Cls[total];
        evalWhite = new int[total + 1];
        best = new int[total + 1];
        loadBook();
    }

    public void start(Path stockfish) {
        Thread t = new Thread(() -> run(stockfish, stockfish != null ? 350 : 250), "ChessCraft-review");
        t.setDaemon(true);
        t.start();
    }

    public void stop() {
        cancel = true;
        engine.cancel = true;
    }

    private void loadBook() {
        try (InputStream in = Review.class.getResourceAsStream("/assets/chesscraft/openings.txt")) {
            if (in == null) return;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                int bar = line.indexOf('|');
                if (bar < 0) continue;
                Board b = new Board();
                String[] sans = line.substring(bar + 1).trim().split(" ");
                for (int i = 0; i < sans.length; i++) {
                    int m = b.parseSan(sans[i]);
                    if (m == 0) break;
                    b.make(m);
                    if (i == sans.length - 1) book.put(b.hash, line.substring(0, bar));
                    else book.putIfAbsent(b.hash, "");
                }
            }
        } catch (IOException ignored) { }
    }

    public static double winProb(int cp) {
        if (cp > Engine.MATE - 1000) return 1;
        if (cp < -Engine.MATE + 1000) return 0;
        return 1 / (1 + Math.exp(-0.00368208 * cp));
    }

    public void run(Path stockfish, long millis) {
        Uci uci = null;
        try {
            if (stockfish != null) {
                try {
                    uci = new Uci(stockfish);
                    engineName = "Stockfish";
                } catch (IOException e) {
                    engineName = "встроенный (Stockfish не запустился)";
                }
            }
            int[] score = new int[total + 1];
            Integer[] second = new Integer[total + 1];
            Board[] pos = new Board[total + 1];
            Board walk = new Board(game.startFen);
            boolean theory = game.startFen.equals(Board.START);
            double[] sum = new double[2], inverse = new double[2];
            int[] count = new int[2];
            double previousLoss = 0;
            for (int i = 0; i <= total && !cancel; i++) {
                pos[i] = walk.copy();
                analyze(uci, pos[i], i, score, second, millis);
                evalWhite[i] = score[i] * pos[i].side;
                if (i > 0 && !cancel) {
                    int p = i - 1, m = game.moves.get(p), side = pos[p].side > 0 ? 0 : 1;
                    double before = winProb(score[p]);
                    double after = m == best[p] ? before : winProb(-score[i]);
                    double loss = Math.max(0, before - after);
                    theory = theory && book.containsKey(pos[i].hash);
                    if (theory && !book.get(pos[i].hash).isEmpty()) opening = book.get(pos[i].hash);
                    cls[p] = theory ? Cls.BOOK : classify(pos[p], p, m, before, after, loss, second[p], previousLoss);
                    if (pos[p].legal().length == 1) cls[p] = Cls.FORCED;
                    double acc = theory ? 100 : Math.max(0, Math.min(100,
                            103.1668 * Math.exp(-0.04354 * loss * 100) - 3.1669));
                    sum[side] += acc;
                    inverse[side] += 1 / Math.max(acc, 1);
                    count[side]++;
                    previousLoss = loss;
                    done = i;
                }
                if (i < total) walk.make(game.moves.get(i));
            }
            if (count[0] > 0) whiteAcc = (sum[0] / count[0] + count[0] / inverse[0]) / 2;
            if (count[1] > 0) blackAcc = (sum[1] / count[1] + count[1] / inverse[1]) / 2;
            finished = !cancel;
        } catch (IOException | RuntimeException e) {
            error = "Ошибка анализа: " + e.getMessage();
        } finally {
            if (uci != null) uci.close();
        }
    }

    private void analyze(Uci uci, Board b, int i, int[] score, Integer[] second, long millis) throws IOException {
        int[] legal = b.legal();
        if (legal.length == 0) {
            score[i] = b.inCheck() ? -Engine.MATE : 0;
            return;
        }
        if (b.insufficient() || b.repetitions() >= 3) {
            score[i] = 0;
            best[i] = legal[0];
            return;
        }
        if (uci != null) {
            Uci.Line[] lines = uci.analyze(b.fen(), millis, Math.min(2, legal.length));
            best[i] = b.fromUci(lines[0].move());
            score[i] = lines[0].score();
            if (lines.length > 1 && lines[1] != null) second[i] = lines[1].score();
        } else {
            Engine.Result first = engine.search(b, 40, millis, 0);
            best[i] = first.move();
            score[i] = first.score();
            Engine.Result other = engine.search(b, Math.max(1, first.depth()), millis, first.move());
            if (other != null) second[i] = other.score();
        }
    }

    private Cls classify(Board b, int p, int m, double before, double after, double loss,
                         Integer second, double previousLoss) {
        boolean isBest = m == best[p] || loss < 0.005;
        if (loss <= 0.02 && after >= 0.45 && (second == null || winProb(second) < 0.97) && isSacrifice(b, m))
            return Cls.BRILLIANT;
        boolean recapture = p > 0 && b.sq[Board.to(m)] != 0 && Board.to(game.moves.get(p - 1)) == Board.to(m);
        boolean mates = isMate(b, m);
        if (isBest && !mates && !recapture && second != null && before >= 0.35 && before - winProb(second) >= 0.15)
            return Cls.GREAT;
        if (isBest) return Cls.BEST;
        if (loss <= 0.02) return Cls.EXCELLENT;
        if (loss <= 0.05) return Cls.GOOD;
        // соперник ошибся, а шанс получить выигрышную позицию упущен
        if (previousLoss >= 0.10 && loss >= 0.10 && before >= 0.65 && after >= 0.3) return Cls.MISS;
        if (loss <= 0.10) return Cls.INACCURACY;
        return loss <= 0.20 ? Cls.MISTAKE : Cls.BLUNDER;
    }

    private static boolean isMate(Board before, int m) {
        Board after = before.copy();
        after.make(m);
        return after.inCheck() && after.legal().length == 0;
    }

    /** Жертва фигуры: после хода соперник может выиграть на размене заметно больше, чем мы взяли. */
    static boolean isSacrifice(Board before, int m) {
        int us = before.side;
        int gain = Engine.VAL[Math.abs(before.sq[Board.to(m)])];
        Board after = before.copy();
        after.make(m);
        for (int reply : after.legal()) {
            int s = Board.to(reply), victim = after.sq[s] * us;
            if (victim < Board.N || victim > Board.Q) continue;
            if (Engine.see(after.sq, s, -us) - gain < 150) continue;
            if (s == Board.to(m) || Engine.see(before.sq, s, -us) <= 0) return true;
        }
        return false;
    }
}
