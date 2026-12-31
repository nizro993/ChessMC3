package dev.chesscraft.ui;

import com.google.gson.JsonObject;
import dev.chesscraft.ChessCraft;
import dev.chesscraft.net.ChessCom;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmLinkScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * Привязка аккаунта без пароля: одноразовый код пользователь вставляет в поле Location
 * своего профиля, а мод читает это поле через открытый API.
 */
final class AccountScreen extends BaseScreen {
    private static String code = "", codeUser = "";
    private TextFieldWidget name;
    private String typed = "", message = "", ratings = "";
    private boolean editing, busy, ratingsRequested;
    private int timer;

    AccountScreen(Screen parent) { super("Аккаунт chess.com", parent); }

    @Override
    protected void init() {
        int x = width / 2 - 100, y = 60;
        name = null;
        if (!ChessCraft.CONFIG.username.isEmpty() && !editing) {
            if (!ratingsRequested) loadRatings();
            button("Мои партии", x, y + 50, 200, 20, () -> client.setScreen(new GamesScreen(this)));
            if (!ChessCraft.CONFIG.verified) button("Подтвердить кодом", x, y + 74, 200, 20, () -> {
                typed = ChessCraft.CONFIG.username;
                editing = true;
                clearAndInit();
            });
            button("Отвязать", x, y + 98, 98, 20, () -> {
                ChessCraft.CONFIG.username = "";
                ChessCraft.CONFIG.verified = false;
                ChessCraft.CONFIG.save();
                ratings = message = "";
                clearAndInit();
            });
            button("Назад", x + 102, y + 98, 98, 20, this::close);
            return;
        }
        if (typed.isEmpty()) typed = codeUser;
        name = new TextFieldWidget(textRenderer, x, y, 200, 20, Text.literal("Ник chess.com"));
        name.setMaxLength(25);
        name.setText(typed);
        addDrawableChild(name);
        button("1. Получить код", x, y + 26, 200, 20, this::newCode);
        button("Скопировать", x, y + 64, 98, 20, () -> {
            if (!code.isEmpty()) { client.keyboard.setClipboard(code); message = "Код скопирован"; }
        });
        button("Настройки сайта", x + 102, y + 64, 98, 20,
                () -> ConfirmLinkScreen.open(this, "https://www.chess.com/settings"));
        button("2. Проверить код", x, y + 88, 200, 20, this::verify);
        button("Только по нику", x, y + 112, 98, 20, this::linkByName);
        button("Назад", x + 102, y + 112, 98, 20, this::close);
    }

    private boolean readName() {
        if (name != null) typed = name.getText().trim();
        if (typed.matches("[A-Za-z0-9_-]{3,25}")) return true;
        message = "Впиши свой ник chess.com латиницей";
        return false;
    }

    private void newCode() {
        if (!readName()) return;
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom random = new SecureRandom();
        StringBuilder s = new StringBuilder("CC-");
        for (int i = 0; i < 6; i++) s.append(alphabet.charAt(random.nextInt(alphabet.length())));
        code = s.toString();
        codeUser = typed;
        message = "Вставь код в Location своего профиля и сохрани";
    }

    private void verify() {
        if (!readName()) return;
        if (code.isEmpty() || !typed.equalsIgnoreCase(codeUser)) { message = "Сначала получи код"; return; }
        lookup(true);
    }

    private void linkByName() {
        if (readName()) lookup(false);
    }

    private void lookup(boolean check) {
        if (busy) return;
        busy = true;
        String user = typed, expected = code;
        ChessCom.player(user, "").whenComplete((json, error) -> MinecraftClient.getInstance().execute(() -> {
            busy = false;
            if (error != null) { message = ChessCom.message(error); return; }
            if (check && !ChessCom.str(json, "location").toUpperCase(Locale.ROOT).contains(expected)) {
                message = "Кода в API пока нет — проверяю каждые 30 с";
                return;
            }
            ChessCraft.CONFIG.username = user;
            ChessCraft.CONFIG.verified = check;
            ChessCraft.CONFIG.save();
            message = check ? "Подтверждено! Код из Location можно удалить" : "Привязано по нику";
            if (check) code = "";
            editing = ratingsRequested = false;
            if (client.currentScreen == this) clearAndInit();
        }));
    }

    private void loadRatings() {
        ratingsRequested = true;
        ratings = "Загружаю рейтинги…";
        ChessCom.player(ChessCraft.CONFIG.username, "/stats").whenComplete((json, error) ->
                MinecraftClient.getInstance().execute(() -> {
                    if (error != null) { ratings = ChessCom.message(error); return; }
                    ratings = "Рапид " + rating(json, "chess_rapid") + "  Блиц " + rating(json, "chess_blitz")
                            + "  Пуля " + rating(json, "chess_bullet") + "  Дневные " + rating(json, "chess_daily");
                }));
    }

    private static String rating(JsonObject stats, String key) {
        String r = ChessCom.str(ChessCom.obj(ChessCom.obj(stats, key), "last"), "rating");
        return r.isEmpty() ? "—" : r;
    }

    @Override
    public void tick() {
        if (name != null && !code.isEmpty() && message.startsWith("Кода") && ++timer >= 600) {
            timer = 0;
            verify();
        }
    }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        centered(c, "Аккаунт chess.com", 16, 0xFFFFD966);
        centered(c, "Пароль мод не спрашивает и не хранит", 30, 0xFFB0B0B0);
        if (name == null) {
            centered(c, ChessCraft.CONFIG.username + (ChessCraft.CONFIG.verified ? " ✔ подтверждён" : " (без проверки)"),
                    64, 0xFFFFFFFF);
            centered(c, ratings, 80, 0xFFE0E0E0);
        } else {
            centered(c, "Ник на chess.com:", 48, 0xFFFFFFFF);
            centered(c, code.isEmpty() ? "" : "Твой код: " + code, 112, 0xFF80E0FF);
        }
        centered(c, message, 196, 0xFFFFD966);
        super.render(c, mouseX, mouseY, delta);
    }
}
