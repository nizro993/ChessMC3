package dev.chesscraft.ui;

import dev.chesscraft.ChessCraft;
import dev.chesscraft.Config;
import dev.chesscraft.chess.Board;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmLinkScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.Util;

final class SettingsScreen extends BaseScreen {
    private final BoardView preview = new BoardView();
    private final Board start = new Board();
    private boolean stockfish;

    SettingsScreen(Screen parent) { super("Настройки", parent); }

    private static String onOff(boolean value) { return value ? "вкл" : "выкл"; }

    @Override
    protected void init() {
        Config cfg = ChessCraft.CONFIG;
        stockfish = Config.stockfish() != null;
        preview.size = Math.max(12, Math.min(20, Math.min((height - 80) / 8, (width / 2 - 20) / 8)));
        preview.x = width / 2 + 14;
        preview.y = 40;
        int w = Math.min(180, width / 2 - 10), x = width / 2 - w - 2, y = 34;
        button("Фигуры: " + BoardView.PIECE_NAMES[Math.floorMod(cfg.pieces, 3)], x, y, w, 20,
                () -> { cfg.pieces = Math.floorMod(cfg.pieces + 1, 3); clearAndInit(); });
        button("Доска: " + BoardView.theme().name(), x, y + 22, w, 20,
                () -> { cfg.board = Math.floorMod(cfg.board + 1, BoardView.THEMES.length); clearAndInit(); });
        button("Звуки: " + onOff(cfg.sounds), x, y + 44, w, 20, () -> { cfg.sounds = !cfg.sounds; clearAndInit(); });
        button("Координаты: " + onOff(cfg.coords), x, y + 66, w, 20, () -> { cfg.coords = !cfg.coords; clearAndInit(); });
        button("Точки ходов: " + onOff(cfg.dots), x, y + 88, w, 20, () -> { cfg.dots = !cfg.dots; clearAndInit(); });
        button("Папка для Stockfish", x, y + 110, w, 20, () -> Util.getOperatingSystem().open(Config.engineDir()));
        button("Скачать Stockfish", x, y + 132, w, 20,
                () -> ConfirmLinkScreen.open(this, "https://stockfishchess.org/download/"));
        button("Готово", x, y + 156, w, 20, this::close);
    }

    @Override
    public void close() {
        ChessCraft.CONFIG.save();
        super.close();
    }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        centered(c, "Настройки и стили", 14, 0xFFFFD966);
        preview.squares(c);
        for (int s = 0; s < 64; s++)
            if (start.sq[s] != 0) BoardView.piece(c, start.sq[s], preview.sx(s), preview.sy(s), preview.size);
        centered(c, stockfish ? "Stockfish найден: точный анализ" : "Stockfish не найден: анализ встроенным движком",
                height - 14, stockfish ? 0xFF80E080 : 0xFFB0B0B0);
        super.render(c, mouseX, mouseY, delta);
    }
}
