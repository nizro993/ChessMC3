package dev.chesscraft.ui;

import dev.chesscraft.ChessCraft;
import dev.chesscraft.Config;
import dev.chesscraft.chess.Board;
import dev.chesscraft.chess.Engine;
import dev.chesscraft.chess.Game;
import dev.chesscraft.chess.Review;
import dev.chesscraft.chess.Uci;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmLinkScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.input.KeyInput;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Доска с боковой панелью: бот, двое за одним ПК, задача, обзор и просмотр. */
public final class GameScreen extends BaseScreen {
    private enum Mode { BOT, LOCAL, PUZZLE, REVIEW, VIEW }

    static final String[] TIMES = {"Без часов", "1+0", "3+2", "5+0", "10+0", "15+10"};
    private static final int[] TIME_BASE = {0, 60, 180, 300, 600, 900};
    private static final int[] TIME_INC = {0, 0, 2, 0, 0, 10};
    static final String[] LEVELS = {"Новичок", "Начинающий", "Любитель", "Клубный", "Сильный", "Максимум"};
    private static final int WHITE = 0xFFFFFFFF, GRAY = 0xFFB0B0B0, GOLD = 0xFFFFD966;
    static GameScreen resumable;

    private final Mode mode;
    private final Game game;
    private final BoardView view = new BoardView();
    private int userSide = 1, level, time;
    private final long[] clock = new long[2];
    private long increment, lastTick;
    private int selected = -1, mouseX, mouseY, scroll;
    private boolean dragging, thinking;
    private int[] promotion;
    private String status = "", note = "", extra = "", url = "", puzzleTitle = "";
    private List<Integer> solution;
    private int solved, replyTimer, hint = -1;
    private Review review;
    private int viewPly;
    private Board shown;
    private ButtonWidget analyze;
    private int panelX, panelW, panelBottom, graphY = -1, listY, listRows;

    boolean unfinished() { return game.result == null && !game.moves.isEmpty(); }

    private GameScreen(Screen parent, Mode mode, Game game) {
        super("Шахматы", parent);
        this.mode = mode;
        this.game = game;
    }

    static GameScreen bot(Screen parent, int side, int level, int time) {
        GameScreen s = new GameScreen(parent, Mode.BOT, new Game());
        s.userSide = side;
        s.level = level;
        s.view.flipped = side < 0;
        String me = ChessCraft.CONFIG.username.isEmpty() ? "Ты" : ChessCraft.CONFIG.username;
        String bot = "Бот: " + LEVELS[level];
        s.game.white = side > 0 ? me : bot;
        s.game.black = side > 0 ? bot : me;
        s.setClock(time);
        s.startBot();
        return s;
    }

    static GameScreen local(Screen parent, int time) {
        GameScreen s = new GameScreen(parent, Mode.LOCAL, new Game());
        s.setClock(time);
        return s;
    }

    /** Бросает исключение, если задача не разобралась. */
    static GameScreen puzzle(Screen parent, String title, String fen, String pgn, String url) {
        Game line = Game.fromPgn(pgn);
        Game start = new Game(fen);
        GameScreen s = new GameScreen(parent, Mode.PUZZLE, start);
        Board b = new Board(fen);
        s.solution = new ArrayList<>();
        for (String san : line.sans) {
            int m = b.parseSan(san);
            if (m == 0) break;
            s.solution.add(m);
            b.make(m);
        }
        if (s.solution.isEmpty()) throw new IllegalStateException("задача не разобралась");
        s.userSide = start.board.side;
        s.view.flipped = s.userSide < 0;
        s.puzzleTitle = title;
        s.url = url;
        s.status = "Найди лучший ход за " + (s.userSide > 0 ? "белых" : "чёрных");
        return s;
    }

    static GameScreen review(Screen parent, Game game, boolean flipped, String extra) {
        GameScreen s = new GameScreen(parent, Mode.REVIEW, game);
        s.view.flipped = flipped;
        s.extra = extra;
        s.shown = game.positionAt(0);
        s.review = new Review(game);
        s.review.start(Config.stockfish());
        return s;
    }

    /** Только просмотр идущей партии: никакого движка и подсказок (честная игра). */
    static GameScreen view(Screen parent, Game game, boolean flipped, String url) {
        GameScreen s = new GameScreen(parent, Mode.VIEW, game);
        s.view.flipped = flipped;
        s.url = url;
        return s;
    }

    private void setClock(int index) {
        time = index;
        clock[0] = clock[1] = TIME_BASE[index] * 1000L;
        increment = TIME_INC[index] * 1000L;
    }

    @Override
    protected void init() {
        lastTick = System.nanoTime();
        int size = Math.max(14, Math.min((height - 16) / 8, (width - 160) / 8)), board = size * 8;
        view.size = size;
        view.x = Math.max(16, (width - board - 182) / 2);
        view.y = (height - board) / 2;
        panelX = view.x + board + 10;
        panelW = Math.min(172, width - panelX - 3);
        analyze = null;
        if (mode == Mode.BOT || mode == Mode.LOCAL) resumable = this;
        switch (mode) {
            case BOT -> {
                rows(4);
                cell(0, 0, 2, "↶ Вернуть", this::undo);
                cell(0, 1, 2, "Сдаться", this::resign);
                cell(1, 0, 2, "Повернуть", this::flip);
                cell(1, 1, 2, "PGN", this::copyPgn);
                analyze = cell(2, 0, 2, "Анализ", this::openReview);
                cell(2, 1, 2, "Новая", () -> client.setScreen(new NewGameScreen(parent, true)));
                cell(3, 0, 1, "Меню", this::close);
            }
            case LOCAL -> {
                rows(4);
                cell(0, 0, 2, "↶ Вернуть", this::undo);
                cell(0, 1, 2, "Сдаться", this::resign);
                cell(1, 0, 2, "Ничья", () -> { if (game.result == null) game.finish("1/2-1/2", "по согласию"); });
                cell(1, 1, 2, "Повернуть", this::flip);
                analyze = cell(2, 0, 2, "Анализ", this::openReview);
                cell(2, 1, 2, "PGN", this::copyPgn);
                cell(3, 0, 2, "Новая", () -> client.setScreen(new NewGameScreen(parent, false)));
                cell(3, 1, 2, "Меню", this::close);
            }
            case PUZZLE -> {
                rows(3);
                cell(0, 0, 2, "Подсказка", () -> { if (solved < solution.size()) hint = Board.from(solution.get(solved)); });
                cell(0, 1, 2, "Решение", this::showSolution);
                cell(1, 0, 2, "Следующая", () -> { if (parent instanceof MenuScreen menu) { client.setScreen(menu); menu.puzzle("puzzle/random"); } });
                cell(1, 1, 2, "Повернуть", this::flip);
                cell(2, 0, 2, "На сайте", () -> ConfirmLinkScreen.open(this, url));
                cell(2, 1, 2, "Меню", this::close);
            }
            case REVIEW -> {
                rows(2);
                cell(0, 0, 4, "|<", () -> go(0));
                cell(0, 1, 4, "<", () -> go(viewPly - 1));
                cell(0, 2, 4, ">", () -> go(viewPly + 1));
                cell(0, 3, 4, ">|", () -> go(game.moves.size()));
                cell(1, 0, 3, "Повернуть", this::flip);
                cell(1, 1, 3, "PGN", this::copyPgn);
                cell(1, 2, 3, "Назад", this::close);
            }
            case VIEW -> {
                rows(2);
                cell(0, 0, 2, "Повернуть", this::flip);
                cell(0, 1, 2, "Назад", this::close);
                cell(1, 0, 1, "Ходить на chess.com", () -> ConfirmLinkScreen.open(this, url));
            }
        }
    }

    private void rows(int count) { panelBottom = view.y + view.size * 8 - count * 19; }

    private ButtonWidget cell(int row, int col, int cols, String label, Runnable action) {
        int w = (panelW - (cols - 1) * 2) / cols;
        return button(label, panelX + col * (w + 2), panelBottom + 2 + row * 19, w, 17, action);
    }

    private void flip() { view.flipped = !view.flipped; }

    private void copyPgn() {
        client.keyboard.setClipboard(game.pgn());
        note = "PGN скопирован";
    }

    private void openReview() {
        if (game.result != null && !game.moves.isEmpty())
            client.setScreen(review(this, Game.fromPgn(game.pgn()), view.flipped, ""));
    }

    @Override
    public void close() {
        if (review != null) review.stop();
        super.close();
    }

    @Override
    public void tick() {
        long now = System.nanoTime(), spent = (now - lastTick) / 1_000_000;
        lastTick = now;
        if (analyze != null) analyze.active = game.result != null && !game.moves.isEmpty();
        if (time > 0 && game.result == null && !game.moves.isEmpty()) {
            int i = game.board.side > 0 ? 0 : 1;
            clock[i] = Math.max(0, clock[i] - spent);
            if (clock[i] == 0) flag();
        }
        if (replyTimer > 0 && --replyTimer == 0) reply();
    }

    private void flag() {
        int winner = -game.board.side;
        boolean canMate = false;
        for (int pc : game.board.sq) if (pc * winner > 0 && Math.abs(pc) != Board.K) canMate = true;
        game.finish(!canMate ? "1/2-1/2" : winner > 0 ? "1-0" : "0-1", "время вышло");
        promotion = null;
        endSound();
    }

    private void endSound() {
        boolean lost = mode == Mode.BOT && (userSide > 0 ? "0-1" : "1-0").equals(game.result);
        ChessCraft.sound(lost ? "entity.villager.no" : "entity.player.levelup", 1f);
    }

    private void apply(int m) {
        boolean capture = game.board.sq[Board.to(m)] != 0 || (m & Board.EP) != 0;
        int mover = game.board.side > 0 ? 0 : 1;
        if (!game.play(m)) return;
        if (time > 0) clock[mover] += increment;
        selected = -1;
        hint = -1;
        note = "";
        scroll = Integer.MAX_VALUE / 4;
        ChessCraft.sound(game.board.inCheck() ? "block.note_block.bell" : capture ? "block.stone.break" : "block.wood.place", 1f);
        if (game.result != null && mode != Mode.PUZZLE) endSound();
    }

    private void startBot() {
        if (game.result != null || game.board.side == userSide) return;
        thinking = true;
        Board copy = game.board.copy();
        long hash = copy.hash;
        int size = game.moves.size(), lvl = level;
        long budget = time > 0 ? Math.max(100, clock[userSide > 0 ? 1 : 0] / 30) : 5000;
        Thread t = new Thread(() -> {
            int move = botMove(copy, lvl, budget);
            MinecraftClient.getInstance().execute(() -> {
                thinking = false;
                if (size == game.moves.size() && hash == game.board.hash && game.result == null && move != 0) apply(move);
            });
        }, "ChessCraft-bot");
        t.setDaemon(true);
        t.start();
    }

    private static int botMove(Board b, int level, long budget) {
        long start = System.currentTimeMillis();
        Engine engine = new Engine();
        Random random = new Random();
        int move = 0;
        if (level == 0) move = engine.weakMove(b, 1, 220, random);
        else if (level == 1) move = engine.weakMove(b, 2, 130, random);
        else if (level == 2) move = engine.weakMove(b, 3, 60, random);
        else if (level == 3) move = engine.weakMove(b, 4, 15, random);
        else if (level == 5) {
            Path exe = Config.stockfish();
            if (exe != null) try (Uci uci = new Uci(exe)) {
                move = b.fromUci(uci.analyze(b.fen(), Math.min(budget, 2000), 1)[0].move());
            } catch (IOException | RuntimeException e) {
                System.err.println("[ChessCraft] Stockfish: " + e);
            }
        }
        if (move == 0) move = engine.search(b, 40, Math.min(budget, level >= 5 ? 3000 : 900), 0).move();
        long wait = 350 - (System.currentTimeMillis() - start);
        if (wait > 0) try { Thread.sleep(wait); } catch (InterruptedException ignored) { }
        return move;
    }

    private void undo() {
        if (thinking || game.moves.isEmpty()) return;
        game.undo();
        if (mode == Mode.BOT && game.board.side != userSide && !game.moves.isEmpty()) game.undo();
        selected = -1;
        promotion = null;
        if (mode == Mode.BOT) startBot();
    }

    private void resign() {
        if (game.result != null || game.moves.isEmpty()) return;
        int loser = mode == Mode.BOT ? userSide : game.board.side;
        game.finish(loser > 0 ? "0-1" : "1-0", "сдача");
        promotion = null;
        endSound();
    }

    private boolean canMove() {
        if (promotion != null || game.result != null || thinking || replyTimer > 0) return false;
        if (mode == Mode.REVIEW || mode == Mode.VIEW) return false;
        if (mode == Mode.PUZZLE && solved >= solution.size()) return false;
        return mode == Mode.LOCAL || game.board.side == userSide;
    }

    private boolean tryMove(int from, int to) {
        List<Integer> found = new ArrayList<>();
        for (int m : game.board.legal()) if (Board.from(m) == from && Board.to(m) == to) found.add(m);
        if (found.isEmpty()) return false;
        if (found.size() > 1) {
            promotion = new int[]{from, to};
            selected = -1;
        } else userMove(found.get(0));
        return true;
    }

    private void userMove(int m) {
        if (mode != Mode.PUZZLE) {
            apply(m);
            if (mode == Mode.BOT) startBot();
            return;
        }
        Board test = game.board.copy();
        test.make(m);
        boolean mate = test.inCheck() && test.legal().length == 0;
        if (m != solution.get(solved) && !mate) {
            selected = -1;
            status = "Не тот ход — попробуй ещё";
            ChessCraft.sound("entity.villager.no", 1f);
            return;
        }
        apply(m);
        solved = mate ? solution.size() : solved + 1;
        if (solved >= solution.size()) finishPuzzle();
        else {
            status = "Верно! Дальше…";
            replyTimer = 12;
        }
    }

    private void reply() {
        apply(solution.get(solved++));
        if (solved >= solution.size()) finishPuzzle();
        else status = "Твой ход";
    }

    private void finishPuzzle() {
        status = "Задача решена!";
        ChessCraft.sound("entity.player.levelup", 1f);
    }

    private void showSolution() {
        while (solved < solution.size() && game.result == null) apply(solution.get(solved++));
        replyTimer = 0;
        status = "Решение: " + String.join(" ", game.sans);
    }

    private void go(int ply) {
        viewPly = Math.max(0, Math.min(game.moves.size(), ply));
        shown = game.positionAt(viewPly);
        ChessCraft.sound("block.wood.place", 1.2f);
        int row = (Math.max(0, viewPly - 1) + shift()) / 2;
        if (row < scroll) scroll = row;
        if (row >= scroll + Math.max(1, listRows)) scroll = row - Math.max(1, listRows) + 1;
    }

    private int shift() { return game.startFen.contains(" b ") ? 1 : 0; }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        if (click.button() != 0) return false;
        if (promotion != null) {
            int col = (mouseX - view.x) / view.size - 2;
            boolean row = mouseY >= view.y + view.size * 7 / 2 && mouseY < view.y + view.size * 9 / 2;
            int[] pick = promotion;
            promotion = null;
            if (row && col >= 0 && col < 4) {
                for (int m : game.board.legal())
                    if (Board.from(m) == pick[0] && Board.to(m) == pick[1] && Board.promo(m) == Board.Q - col) {
                        userMove(m);
                        break;
                    }
            }
            return true;
        }
        if (mode == Mode.REVIEW && mouseX >= panelX && mouseX < panelX + panelW) {
            if (graphY >= 0 && mouseY >= graphY && mouseY < graphY + 20) {
                go((mouseX - panelX) * (game.moves.size() + 1) / panelW);
                return true;
            }
            if (mouseY >= listY && mouseY < listY + listRows * 10) {
                int column = mouseX < panelX + 24 + (panelW - 24) / 2 ? 0 : 1;
                int index = (scroll + (mouseY - listY) / 10) * 2 + column - shift();
                if (index >= 0 && index < game.moves.size()) go(index + 1);
                return true;
            }
        }
        int s = view.squareAt(mouseX, mouseY);
        if (s < 0 || !canMove()) {
            selected = -1;
            return false;
        }
        if (selected >= 0 && selected != s && tryMove(selected, s)) return true;
        if (game.board.sq[s] * game.board.side > 0) {
            selected = s;
            dragging = true;
        } else selected = -1;
        return true;
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (dragging) {
            dragging = false;
            int s = view.squareAt(mouseX, mouseY);
            if (s >= 0 && selected >= 0 && s != selected && canMove()) tryMove(selected, s);
        }
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        scroll -= (int) Math.signum(vertical) * 2;
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int key = input.key();
        if (mode == Mode.REVIEW) {
            if (key == GLFW.GLFW_KEY_LEFT) { go(viewPly - 1); return true; }
            if (key == GLFW.GLFW_KEY_RIGHT) { go(viewPly + 1); return true; }
            if (key == GLFW.GLFW_KEY_UP) { go(0); return true; }
            if (key == GLFW.GLFW_KEY_DOWN) { go(game.moves.size()); return true; }
        }
        if (key == GLFW.GLFW_KEY_F) { flip(); return true; }
        return super.keyPressed(input);
    }

    @Override
    public void render(DrawContext c, int mx, int my, float delta) {
        mouseX = mx;
        mouseY = my;
        Board board = mode == Mode.REVIEW ? shown : game.board;
        int size = view.size;
        c.fill(view.x - 15, view.y - 6, panelX + panelW + 3, view.y + size * 8 + 6, 0xE0181410);
        view.squares(c);
        int ply = mode == Mode.REVIEW ? viewPly : game.moves.size();
        if (ply > 0) {
            int last = game.moves.get(ply - 1);
            view.mark(c, Board.from(last), 0x60FFE14D);
            view.mark(c, Board.to(last), 0x80FFE14D);
        }
        if (selected >= 0) view.mark(c, selected, 0x8855DD55);
        if (hint >= 0) view.mark(c, hint, 0x9933CCFF);
        for (int s = 0; s < 64; s++) {
            int pc = board.sq[s];
            if (pc == Board.K * board.side && board.inCheck()) view.mark(c, s, 0x99FF2020);
            if (pc != 0 && !(dragging && s == selected)) BoardView.piece(c, pc, view.sx(s), view.sy(s), size);
        }
        if (selected >= 0 && canMove())
            for (int m : game.board.legal())
                if (ChessCraft.CONFIG.dots && Board.from(m) == selected)
                    view.target(c, Board.to(m), game.board.sq[Board.to(m)] != 0 || (m & Board.EP) != 0);
        if (mode == Mode.REVIEW) reviewOverlay(c);
        if (dragging && selected >= 0)
            BoardView.piece(c, board.sq[selected], mouseX - size / 2, mouseY - size / 2, size);
        if (promotion != null) {
            int px = view.x + size * 2, py = view.y + size * 7 / 2;
            c.fill(px - 3, py - 13, px + size * 4 + 3, py + size + 3, 0xF0101010);
            c.drawCenteredTextWithShadow(textRenderer, "Превращение", px + size * 2, py - 11, GOLD);
            for (int i = 0; i < 4; i++) {
                c.fill(px + i * size + 1, py, px + (i + 1) * size - 1, py + size, 0xFF8B8B8B);
                BoardView.piece(c, (Board.Q - i) * game.board.side, px + i * size, py, size);
            }
        }
        panel(c, board);
        super.render(c, mx, my, delta);
    }

    private void reviewOverlay(DrawContext c) {
        int h = view.size * 8, x = view.x - 13;
        double p = viewPly <= review.done ? Review.winProb(review.evalWhite[viewPly]) : 0.5;
        int white = (int) Math.round(h * p);
        c.fill(x, view.y, x + 7, view.y + h, 0xFF303030);
        if (view.flipped) c.fill(x, view.y, x + 7, view.y + white, 0xFFF0F0F0);
        else c.fill(x, view.y + h - white, x + 7, view.y + h, 0xFFF0F0F0);
        if (viewPly == 0 || viewPly > review.done) return;
        Review.Cls cls = review.cls[viewPly - 1];
        if (cls == null) return;
        int best = review.best[viewPly - 1];
        if (cls.ordinal() >= Review.Cls.INACCURACY.ordinal() && best != 0)
            view.arrow(c, Board.from(best), Board.to(best), 0xD040C040);
        int to = Board.to(game.moves.get(viewPly - 1)), w = textRenderer.getWidth(cls.symbol) + 4;
        int bx = Math.min(view.sx(to) + view.size - w / 2, view.x + h - w), by = Math.max(view.sy(to) - 4, view.y);
        c.fill(bx - 1, by - 1, bx + w + 1, by + 11, 0xFF101010);
        c.fill(bx, by, bx + w, by + 10, cls.color);
        c.drawTextWithShadow(textRenderer, cls.symbol, bx + 2, by + 1, WHITE);
    }

    private void text(DrawContext c, String s, int x, int y, int color) {
        c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(s, Math.max(0, panelX + panelW - x)), x, y, color);
    }

    private void player(DrawContext c, int side, int y, Board board) {
        int material = 0;
        for (int pc : board.sq) material += pc > 0 ? value(pc) : -value(-pc);
        String name = (side > 0 ? "♔ " : "♚ ") + (side > 0 ? game.white : game.black);
        if (material * side > 0) name += " +" + material * side;
        text(c, name, panelX, y, WHITE);
        if (time == 0 || (mode != Mode.BOT && mode != Mode.LOCAL)) return;
        long ms = clock[side > 0 ? 0 : 1];
        String t = ms < 20000 ? String.format("%.1f", ms / 1000.0) : String.format("%d:%02d", ms / 60000, ms / 1000 % 60);
        int w = textRenderer.getWidth(t);
        c.fill(panelX + panelW - w - 6, y - 1, panelX + panelW, y + 9,
                game.result == null && game.board.side == side ? 0xFF3E7A22 : 0xFF303030);
        c.drawTextWithShadow(textRenderer, t, panelX + panelW - w - 3, y, ms < 20000 ? 0xFFFF7070 : WHITE);
    }

    private static int value(int pc) {
        return switch (pc) { case Board.P -> 1; case Board.N, Board.B -> 3; case Board.R -> 5; case Board.Q -> 9; default -> 0; };
    }

    private void panel(DrawContext c, Board board) {
        int y = view.y, top = view.flipped ? 1 : -1;
        player(c, top, y, board);
        player(c, -top, panelBottom - 10, board);
        y += 12;
        int end = panelBottom - 13;
        graphY = -1;
        if (mode == Mode.REVIEW) y = reviewPanel(c, y, end);
        else {
            if (mode == Mode.PUZZLE) {
                text(c, puzzleTitle, panelX, y, GOLD);
                y += 11;
                for (var line : textRenderer.wrapLines(net.minecraft.text.Text.literal(status), panelW)) {
                    c.drawTextWithShadow(textRenderer, line, panelX, y, WHITE);
                    y += 10;
                }
            } else {
                String turn = game.board.side > 0 ? "Ход белых" : "Ход чёрных";
                String state = game.result != null ? game.resultText() : thinking ? "Бот думает…"
                        : game.board.inCheck() ? "Шах! " + turn : turn;
                text(c, state, panelX, y, GOLD);
                y += 11;
                if (mode == Mode.VIEW) {
                    text(c, "Партия идёт: анализ выкл.", panelX, y, GRAY);
                    y += 11;
                }
            }
            if (!note.isEmpty()) {
                text(c, note, panelX, y, 0xFF80FF80);
                y += 11;
            }
        }
        moveList(c, y + 2, end);
    }

    /** Оценка позиции с точки зрения белых: +1.3, M3 (мат в 3 хода). */
    private static String evalText(int cp) {
        if (Math.abs(cp) <= Engine.MATE - 1000) return String.format(java.util.Locale.ROOT, "%+.1f", cp / 100.0);
        int moves = (Engine.MATE - Math.abs(cp) + 1) / 2;
        return moves == 0 ? "мат" : (cp > 0 ? "M" : "-M") + moves;
    }

    private int reviewPanel(DrawContext c, int y, int end) {
        int total = game.moves.size(), done = review.done;
        if (review.error != null) {
            text(c, review.error, panelX, y, 0xFFFF7070);
            return y + 11;
        }
        if (!review.finished) {
            text(c, "Анализ: " + done + "/" + total, panelX, y, GOLD);
            c.fill(panelX, y + 10, panelX + panelW, y + 13, 0xFF404040);
            c.fill(panelX, y + 10, panelX + panelW * done / Math.max(1, total), y + 13, 0xFF55DD55);
            y += 16;
        } else {
            text(c, String.format("Точность ♔%.1f ♚%.1f", review.whiteAcc, review.blackAcc), panelX, y, GOLD);
            y += 10;
        }
        if (!review.opening.isEmpty()) { text(c, review.opening, panelX, y, GRAY); y += 10; }
        if (!extra.isEmpty()) { text(c, extra, panelX, y, GRAY); y += 10; }
        if (viewPly == 0 && review.finished) {
            Review.Cls[] all = Review.Cls.values();
            for (int i = 0; i < all.length; i++) {
                int white = 0, black = 0;
                for (int p = 0; p < total; p++) if (review.cls[p] == all[i]) {
                    if ((p + shift()) % 2 == 0) white++; else black++;
                }
                text(c, all[i].symbol + " " + all[i].label + " " + white + "·" + black,
                        panelX + (i % 2) * (panelW / 2), y + (i / 2) * 9, all[i].color);
            }
            y += 56;
        } else if (viewPly > 0 && viewPly <= done && review.cls[viewPly - 1] != null) {
            Review.Cls cls = review.cls[viewPly - 1];
            text(c, game.sans.get(viewPly - 1) + " " + cls.symbol + " " + cls.label + "  "
                    + evalText(review.evalWhite[viewPly]), panelX, y + 1, cls.color);
            y += 11;
            int best = review.best[viewPly - 1];
            if (best != 0 && best != game.moves.get(viewPly - 1) && cls != Review.Cls.BOOK) {
                text(c, "Лучше: " + game.positionAt(viewPly - 1).san(best), panelX, y, 0xFF80E080);
                y += 10;
            }
        }
        if (end - y >= 22 && done > 0) {
            graphY = y + 1;
            for (int i = 0; i <= done; i++) {
                int x1 = panelX + i * panelW / (total + 1), x2 = panelX + (i + 1) * panelW / (total + 1);
                int h = (int) Math.round(20 * Review.winProb(review.evalWhite[i]));
                c.fill(x1, graphY, x2, graphY + 20, 0xFF404040);
                c.fill(x1, graphY + 20 - h, x2, graphY + 20, 0xFFE8E8E8);
                if (i > 0 && review.cls[i - 1] != null && review.cls[i - 1].ordinal() >= Review.Cls.MISTAKE.ordinal())
                    c.fill(x1, graphY, x2, graphY + 3, review.cls[i - 1].color);
                if (i == viewPly) c.fill(x1, graphY, x1 + 1, graphY + 20, 0xFFFF3030);
            }
            y += 23;
        }
        return y;
    }

    private void moveList(DrawContext c, int top, int end) {
        listY = top;
        listRows = Math.max(0, (end - top) / 10);
        int shift = shift(), total = (game.sans.size() + shift + 1) / 2;
        scroll = Math.max(0, Math.min(scroll, total - listRows));
        int column = (panelW - 24) / 2;
        for (int row = 0; row < listRows && scroll + row < total; row++) {
            int y = top + row * 10;
            text(c, (scroll + row + 1) + ".", panelX, y, GRAY);
            for (int col = 0; col < 2; col++) {
                int i = (scroll + row) * 2 + col - shift;
                if (i < 0 || i >= game.sans.size()) continue;
                int x = panelX + 24 + col * column, color = WHITE;
                String s = game.sans.get(i);
                if (review != null && i < review.done && review.cls[i] != null) {
                    s += " " + review.cls[i].symbol;
                    color = review.cls[i].color;
                }
                if (review != null && i == viewPly - 1) c.fill(x - 2, y - 1, x + column - 2, y + 9, 0x60FFFFFF);
                c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(s, column - 2), x, y, color);
            }
        }
    }
}
