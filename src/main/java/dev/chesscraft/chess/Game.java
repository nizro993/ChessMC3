package dev.chesscraft.chess;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Партия: ходы, результат, PGN. */
public final class Game {
    private static final Pattern HEADER = Pattern.compile("\\[(\\w+)\\s+\"([^\"]*)\"\\]");

    public final String startFen;
    public final Board board;
    public final List<Integer> moves = new ArrayList<>();
    public final List<String> sans = new ArrayList<>();
    public String result, reason, white = "Белые", black = "Чёрные";

    public Game() { this(Board.START); }

    public Game(String fen) {
        startFen = fen;
        board = new Board(fen);
    }

    public boolean play(int m) {
        if (result != null) return false;
        boolean legal = false;
        for (int x : board.legal()) if (x == m) { legal = true; break; }
        if (!legal) return false;
        sans.add(board.san(m));
        board.make(m);
        moves.add(m);
        checkEnd();
        return true;
    }

    private void checkEnd() {
        if (board.legal().length == 0) {
            if (board.inCheck()) finish(board.side > 0 ? "0-1" : "1-0", "мат");
            else finish("1/2-1/2", "пат");
        } else if (board.insufficient()) finish("1/2-1/2", "мало материала");
        else if (board.repetitions() >= 3) finish("1/2-1/2", "троекратное повторение");
        else if (board.half >= 100) finish("1/2-1/2", "правило 50 ходов");
    }

    public void finish(String res, String why) {
        result = res;
        reason = why;
    }

    public void undo() {
        if (moves.isEmpty()) return;
        board.unmake(moves.remove(moves.size() - 1));
        sans.remove(sans.size() - 1);
        result = reason = null;
    }

    public Board positionAt(int ply) {
        Board b = new Board(startFen);
        for (int i = 0; i < ply && i < moves.size(); i++) b.make(moves.get(i));
        return b;
    }

    public String resultText() {
        if (result == null) return "";
        String head = result.equals("1-0") ? "Победа белых" : result.equals("0-1") ? "Победа чёрных" : "Ничья";
        return reason == null || reason.isEmpty() ? head : head + " (" + reason + ")";
    }

    public String pgn() {
        StringBuilder s = new StringBuilder();
        s.append("[White \"").append(white).append("\"]\n[Black \"").append(black).append("\"]\n");
        s.append("[Result \"").append(result == null ? "*" : result).append("\"]\n");
        if (!startFen.equals(Board.START)) s.append("[SetUp \"1\"]\n[FEN \"").append(startFen).append("\"]\n");
        s.append('\n');
        Board b = new Board(startFen);
        for (int i = 0; i < moves.size(); i++) {
            if (b.side > 0) s.append(b.full).append(". ");
            else if (i == 0) s.append(b.full).append("... ");
            s.append(sans.get(i)).append(' ');
            b.make(moves.get(i));
        }
        return s.append(result == null ? "*" : result).toString();
    }

    public static Game fromPgn(String pgn) {
        String fen = Board.START, white = "Белые", black = "Чёрные", result = null, reason = "";
        Matcher h = HEADER.matcher(pgn);
        while (h.find()) {
            String key = h.group(1), value = h.group(2);
            if (key.equals("FEN")) fen = value;
            else if (key.equals("White")) white = value;
            else if (key.equals("Black")) black = value;
            else if (key.equals("Result") && !value.equals("*")) result = value;
            else if (key.equals("Termination")) reason = value;
        }
        Game g = new Game(fen);
        g.white = white;
        g.black = black;
        String text = HEADER.matcher(pgn).replaceAll(" ").replaceAll("\\{[^}]*\\}", " ").replaceAll(";[^\n]*", " ");
        String previous;
        do {
            previous = text;
            text = text.replaceAll("\\([^()]*\\)", " ");
        } while (!text.equals(previous));
        text = text.replaceAll("\\$\\d+", " ").replaceAll("\\d+\\.+", " ");
        for (String token : text.trim().split("\\s+")) {
            if (token.isEmpty() || token.equals("*") || token.equals("1-0") || token.equals("0-1")
                    || token.equals("1/2-1/2") || token.equals("...")) continue;
            int m = g.board.parseSan(token);
            if (m == 0) break;
            g.sans.add(g.board.san(m));
            g.board.make(m);
            g.moves.add(m);
        }
        g.result = result;
        g.reason = reason;
        return g;
    }
}
