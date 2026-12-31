package dev.chesscraft.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.chesscraft.ChessCraft;
import dev.chesscraft.chess.Game;
import dev.chesscraft.net.ChessCom;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Сыгранные партии (с анализом) и идущие дневные (только просмотр). */
final class GamesScreen extends BaseScreen {
    private record Row(String text, int color, JsonObject json) {}
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM").withZone(ZoneId.systemDefault());
    private static final Set<String> DRAWS = Set.of("agreed", "repetition", "stalemate", "insufficient", "50move",
            "timevsinsufficient");

    private final List<Row> rows = new ArrayList<>();
    private final String user = ChessCraft.CONFIG.username;
    private boolean live, loaded;
    private String message = "";
    private int scroll, request, mouseX, mouseY;

    GamesScreen(Screen parent) { super("Мои партии", parent); }

    @Override
    protected void init() {
        int x = width / 2 - 154;
        button("Сыгранные", x, 22, 100, 20, () -> show(false));
        button("Идущие", x + 104, 22, 100, 20, () -> show(true));
        button("Назад", x + 208, 22, 100, 20, this::close);
        if (!loaded) show(live);
    }

    private void show(boolean ongoing) {
        live = ongoing;
        loaded = true;
        rows.clear();
        scroll = 0;
        message = "Загружаю…";
        int id = ++request;
        ChessCom.player(user, live ? "/games" : "/games/archives").whenComplete((json, error) -> onClient(id, error, () -> {
            if (live) addGames(json);
            else {
                JsonArray months = json.getAsJsonArray("archives");
                month(id, months, months.size() - 1, 0);
            }
        }));
    }

    private void onClient(int id, Throwable error, Runnable action) {
        MinecraftClient.getInstance().execute(() -> {
            if (id != request) return;
            if (error != null) { message = ChessCom.message(error); return; }
            try {
                action.run();
            } catch (RuntimeException e) {
                message = "Не удалось прочитать ответ chess.com";
            }
        });
    }

    private void month(int id, JsonArray months, int index, int tried) {
        if (index < 0 || tried >= 4 || rows.size() >= 30) {
            if (rows.isEmpty()) message = "Партий не найдено";
            return;
        }
        ChessCom.get(months.get(index).getAsString()).whenComplete((json, error) -> onClient(id, error, () -> {
            addGames(json);
            month(id, months, index - 1, tried + 1);
        }));
    }

    private void addGames(JsonObject json) {
        JsonArray games = json.getAsJsonArray("games");
        for (int i = games.size() - 1; i >= 0; i--) {
            JsonObject g = games.get(i).getAsJsonObject();
            if (!ChessCom.str(g, "rules").equals("chess")) continue;
            String white = player(g, "white"), black = player(g, "black");
            boolean iAmWhite = white.equalsIgnoreCase(user);
            String opponent = iAmWhite ? black : white, kind = ChessCom.str(g, "time_class");
            if (live) {
                boolean myTurn = ChessCom.str(g, "turn").equals(iAmWhite ? "white" : "black");
                rows.add(new Row((myTurn ? "● твой ход" : "○ ход соперника") + "  против " + opponent,
                        myTurn ? 0xFF80E080 : 0xFFE0E0E0, g));
                continue;
            }
            JsonObject me = ChessCom.obj(g, iAmWhite ? "white" : "black");
            JsonObject other = ChessCom.obj(g, iAmWhite ? "black" : "white");
            String result = ChessCom.str(me, "result");
            boolean win = result.equals("win"), draw = DRAWS.contains(result);
            String when = g.has("end_time") ? DATE.format(Instant.ofEpochSecond(g.get("end_time").getAsLong())) : "";
            rows.add(new Row((win ? "✔ " : draw ? "½ " : "✖ ") + opponent + " (" + ChessCom.str(other, "rating") + ")  "
                    + kind + "  " + when, win ? 0xFF80E080 : draw ? 0xFFE0E0E0 : 0xFFFF8080, g));
        }
        message = rows.isEmpty() && live ? "Идущих дневных партий нет" : "";
    }

    /** В архиве игрок — объект с username, в идущих партиях — ссылка на профиль. */
    private static String player(JsonObject game, String color) {
        JsonElement e = game.get(color);
        if (e == null) return "?";
        if (e.isJsonObject()) return ChessCom.str(e.getAsJsonObject(), "username");
        String link = e.getAsString();
        return link.substring(link.lastIndexOf('/') + 1);
    }

    private void open(JsonObject g) {
        String white = player(g, "white"), black = player(g, "black");
        boolean flipped = black.equalsIgnoreCase(user);
        try {
            if (live) {
                Game game = new Game(ChessCom.str(g, "fen"));
                game.white = white;
                game.black = black;
                client.setScreen(GameScreen.view(this, game, flipped, ChessCom.str(g, "url")));
                return;
            }
            Game game = Game.fromPgn(ChessCom.str(g, "pgn"));
            if (game.moves.isEmpty()) { message = "В этой партии нет ходов"; return; }
            JsonObject acc = ChessCom.obj(g, "accuracies");
            String extra = acc == null ? ""
                    : "chess.com ♔" + ChessCom.str(acc, "white") + " ♚" + ChessCom.str(acc, "black");
            client.setScreen(GameScreen.review(this, game, flipped, extra));
        } catch (RuntimeException e) {
            message = "Не удалось открыть партию";
        }
    }

    private int visible() { return Math.max(1, (height - 66) / 13); }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        scroll = Math.max(0, Math.min(rows.size() - visible(), scroll - (int) Math.signum(vertical) * 3));
        return true;
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        int index = scroll + (mouseY - 50) / 13;
        if (click.button() == 0 && mouseY >= 50 && index < rows.size() && Math.abs(mouseX - width / 2) < 154
                && index < scroll + visible()) {
            open(rows.get(index).json());
            return true;
        }
        return false;
    }

    @Override
    public void render(DrawContext c, int mx, int my, float delta) {
        mouseX = mx;
        mouseY = my;
        centered(c, (live ? "Идущие партии: " : "Партии: ") + user, 8, 0xFFFFD966);
        for (int i = 0; i < visible() && scroll + i < rows.size(); i++) {
            int y = 50 + i * 13;
            boolean hover = my >= y && my < y + 13 && Math.abs(mx - width / 2) < 154;
            c.fill(width / 2 - 154, y, width / 2 + 154, y + 12, hover ? 0x90FFFFFF : 0x80000000);
            Row row = rows.get(scroll + i);
            c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(row.text(), 302), width / 2 - 150, y + 2, row.color());
        }
        centered(c, message, height - 14, 0xFFFFD966);
        super.render(c, mx, my, delta);
    }
}
