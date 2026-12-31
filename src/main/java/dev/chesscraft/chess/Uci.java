package dev.chesscraft.chess;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Мост к внешнему UCI-движку (Stockfish), если пользователь его положил в папку мода. */
public final class Uci implements AutoCloseable {
    public record Line(String move, int score) {}

    private final Process process;
    private final BufferedReader in;
    private final Writer out;

    public Uci(Path exe) throws IOException {
        process = new ProcessBuilder(exe.toAbsolutePath().toString()).redirectErrorStream(true).start();
        in = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
        out = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8);
        send("uci");
        waitFor("uciok");
        send("isready");
        waitFor("readyok");
    }

    private void send(String s) throws IOException {
        out.write(s + "\n");
        out.flush();
    }

    private void waitFor(String token) throws IOException {
        String s;
        while ((s = in.readLine()) != null) if (s.startsWith(token)) return;
        throw new IOException("Движок не ответил: " + token);
    }

    /** Лучшие multi ходов; оценка с точки зрения ходящей стороны. */
    public Line[] analyze(String fen, long millis, int multi) throws IOException {
        send("setoption name MultiPV value " + multi);
        send("position fen " + fen);
        send("go movetime " + millis);
        Line[] lines = new Line[multi];
        String s;
        while ((s = in.readLine()) != null) {
            if (s.startsWith("bestmove")) {
                if (lines[0] == null) lines[0] = new Line(s.split(" ")[1], 0);
                return lines;
            }
            if (!s.startsWith("info") || !s.contains(" score ") || !s.contains(" pv ") || s.contains("bound")) continue;
            String[] t = s.split(" ");
            int k = 1, score = 0;
            String move = null;
            for (int i = 0; i < t.length - 1; i++) {
                if (t[i].equals("multipv")) k = Integer.parseInt(t[i + 1]);
                if (t[i].equals("score")) {
                    int v = Integer.parseInt(t[i + 2]);
                    score = !t[i + 1].equals("mate") ? v : v > 0 ? Engine.MATE - v : -Engine.MATE - v;
                }
                if (t[i].equals("pv")) { move = t[i + 1]; break; }
            }
            if (move != null && k <= multi) lines[k - 1] = new Line(move, score);
        }
        throw new IOException("Движок неожиданно закрылся");
    }

    @Override
    public void close() {
        try { send("quit"); } catch (IOException ignored) { }
        process.destroy();
    }
}
