package dev.chesscraft.ui;

import dev.chesscraft.ChessCraft;
import dev.chesscraft.net.ChessCom;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmLinkScreen;
import net.minecraft.client.gui.screen.Screen;

public final class MenuScreen extends BaseScreen {
    private String message = "";
    private boolean loading;

    public MenuScreen(Screen parent) { super("ChessCraft", parent); }

    @Override
    protected void init() {
        int w = 150, x = width / 2 - w - 2, x2 = width / 2 + 2, y = Math.max(50, height / 2 - 54);
        button("Играть с ботом", x, y, w, 20, () -> client.setScreen(new NewGameScreen(this, true)));
        button("Вдвоём за одним ПК", x2, y, w, 20, () -> client.setScreen(new NewGameScreen(this, false)));
        button("Задача дня", x, y + 24, w, 20, () -> puzzle("puzzle"));
        button("Случайная задача", x2, y + 24, w, 20, () -> puzzle("puzzle/random"));
        button("Мои партии и анализ", x, y + 48, w, 20, () -> client.setScreen(
                ChessCraft.CONFIG.username.isEmpty() ? new AccountScreen(this) : new GamesScreen(this)));
        button("Аккаунт chess.com", x2, y + 48, w, 20, () -> client.setScreen(new AccountScreen(this)));
        button("Настройки и стили", x, y + 72, w, 20, () -> client.setScreen(new SettingsScreen(this)));
        button("Онлайн на chess.com", x2, y + 72, w, 20,
                () -> ConfirmLinkScreen.open(this, "https://www.chess.com/play/online"));
        GameScreen game = GameScreen.resumable;
        if (game != null && game.unfinished()) {
            button("Продолжить партию", x, y + 96, w, 20, () -> { game.parent = this; client.setScreen(game); });
            button("Назад", x2, y + 96, w, 20, this::close);
        } else button("Назад", width / 2 - 75, y + 96, w, 20, this::close);
    }

    void puzzle(String path) {
        if (loading) return;
        loading = true;
        message = "Загружаю задачу…";
        ChessCom.get(ChessCom.API + path).whenComplete((json, error) -> MinecraftClient.getInstance().execute(() -> {
            loading = false;
            message = "";
            if (client.currentScreen != this) return;
            if (error != null) { message = ChessCom.message(error); return; }
            try {
                client.setScreen(GameScreen.puzzle(this, ChessCom.str(json, "title"), ChessCom.str(json, "fen"),
                        ChessCom.str(json, "pgn"), ChessCom.str(json, "url")));
            } catch (RuntimeException e) {
                message = "Не удалось открыть задачу";
            }
        }));
    }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        int y = Math.max(50, height / 2 - 54);
        heading(c, "♞ ChessCraft", y - 38);
        String user = ChessCraft.CONFIG.username;
        centered(c, user.isEmpty() ? "Аккаунт не привязан"
                : "chess.com: " + user + (ChessCraft.CONFIG.verified ? " ✔" : ""), y - 14, 0xFFB0B0B0);
        centered(c, message, y + 122, 0xFFFFD966);
        super.render(c, mouseX, mouseY, delta);
    }
}
