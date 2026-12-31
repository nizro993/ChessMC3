package dev.chesscraft.ui;

import dev.chesscraft.ChessCraft;
import dev.chesscraft.Config;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;

import java.util.Random;

final class NewGameScreen extends BaseScreen {
    private static final String[] COLORS = {"Белые", "Чёрные", "Случайно"};
    private final boolean bot;

    NewGameScreen(Screen parent, boolean bot) {
        super("Новая партия", parent);
        this.bot = bot;
    }

    @Override
    protected void init() {
        Config cfg = ChessCraft.CONFIG;
        int x = width / 2 - 100, y = height / 2 - 50;
        cfg.level = Math.floorMod(cfg.level, GameScreen.LEVELS.length);
        cfg.time = Math.floorMod(cfg.time, GameScreen.TIMES.length);
        cfg.color = Math.floorMod(cfg.color, COLORS.length);
        if (bot) {
            button("Твой цвет: " + COLORS[cfg.color], x, y, 200, 20, () -> { cfg.color++; clearAndInit(); });
            button("Бот: " + GameScreen.LEVELS[cfg.level], x, y + 24, 200, 20, () -> { cfg.level++; clearAndInit(); });
        }
        button("Часы: " + GameScreen.TIMES[cfg.time], x, y + 48, 200, 20, () -> { cfg.time++; clearAndInit(); });
        button("Начать", x, y + 80, 98, 20, () -> {
            cfg.save();
            int side = cfg.color == 2 ? (new Random().nextBoolean() ? 1 : -1) : cfg.color == 1 ? -1 : 1;
            client.setScreen(bot ? GameScreen.bot(parent, side, cfg.level, cfg.time) : GameScreen.local(parent, cfg.time));
        });
        button("Назад", x + 102, y + 80, 98, 20, this::close);
    }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        heading(c, bot ? "Игра с ботом" : "Игра вдвоём", height / 2 - 82);
        super.render(c, mouseX, mouseY, delta);
    }
}
