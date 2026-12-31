package dev.chesscraft.ui;

import dev.chesscraft.ChessCraft;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;

/** Отрисовка доски. Доски — из текстур блоков игры (меняются вместе с ресурспаком). */
final class BoardView {
    record Theme(String name, String light, String dark) {}

    static final Theme[] THEMES = {
            new Theme("Берёза и тёмный дуб", "birch_planks", "dark_oak_planks"),
            new Theme("Дуб и ель", "oak_planks", "spruce_planks"),
            new Theme("Камень и сланец", "smooth_stone", "deepslate_tiles"),
            new Theme("Кварц и чернит", "quartz_block_top", "polished_blackstone"),
            new Theme("Пустыня", "sandstone_top", "red_sandstone_top"),
            new Theme("Незер", "netherrack", "blackstone"),
            new Theme("Край", "end_stone", "purpur_block"),
            new Theme("Лёд и снег", "snow", "blue_ice"),
            new Theme("Призмарин", "prismarine_bricks", "dark_prismarine"),
            new Theme("Турнирная", null, null)};
    static final String[] PIECE_DIRS = {"blocks", "pixel", "gems"};
    static final String[] PIECE_NAMES = {"Блочные", "Пиксель-классика", "Алмаз и незерит"};

    int x, y, size = 24;
    boolean flipped;

    static Theme theme() { return THEMES[Math.floorMod(ChessCraft.CONFIG.board, THEMES.length)]; }

    int sx(int s) { return x + (flipped ? 7 - (s & 7) : s & 7) * size; }

    int sy(int s) { return y + (flipped ? s >> 3 : 7 - (s >> 3)) * size; }

    int squareAt(double mx, double my) {
        int fx = (int) Math.floor((mx - x) / size), fy = (int) Math.floor((my - y) / size);
        if (fx < 0 || fx > 7 || fy < 0 || fy > 7) return -1;
        return (flipped ? fy : 7 - fy) * 8 + (flipped ? 7 - fx : fx);
    }

    void squares(DrawContext c) {
        Theme t = theme();
        c.fill(x - 4, y - 4, x + size * 8 + 4, y + size * 8 + 4, 0xFF2A1C10);
        c.fill(x - 2, y - 2, x + size * 8 + 2, y + size * 8 + 2, 0xFF7A5534);
        var font = MinecraftClient.getInstance().textRenderer;
        for (int s = 0; s < 64; s++) {
            boolean dark = (((s & 7) + (s >> 3)) & 1) == 0;
            int px = sx(s), py = sy(s);
            String texture = dark ? t.dark() : t.light();
            if (texture == null) c.fill(px, py, px + size, py + size, dark ? 0xFF8F5F3D : 0xFFE9D3AE);
            else c.drawTexture(RenderPipelines.GUI_TEXTURED, Identifier.ofVanilla("textures/block/" + texture + ".png"),
                    px, py, 0f, 0f, size, size, size, size);
            if (!ChessCraft.CONFIG.coords || size < 18) continue;
            if (py == y + size * 7) c.drawTextWithShadow(font, String.valueOf((char) ('a' + (s & 7))),
                    px + size - 6, py + size - 9, 0xFFE0E0E0);
            if (px == x) c.drawTextWithShadow(font, String.valueOf((s >> 3) + 1), px + 1, py + 1, 0xFFE0E0E0);
        }
    }

    void mark(DrawContext c, int s, int color) {
        c.fill(sx(s), sy(s), sx(s) + size, sy(s) + size, color);
    }

    void target(DrawContext c, int s, boolean capture) {
        if (capture) {
            c.drawStrokedRectangle(sx(s), sy(s), size, size, 0xE0202020);
            c.drawStrokedRectangle(sx(s) + 1, sy(s) + 1, size - 2, size - 2, 0xE0202020);
        } else {
            int d = Math.max(3, size / 4), o = (size - d) / 2;
            c.fill(sx(s) + o, sy(s) + o, sx(s) + o + d, sy(s) + o + d, 0xB0202020);
        }
    }

    static void piece(DrawContext c, int piece, int px, int py, int size) {
        String dir = PIECE_DIRS[Math.floorMod(ChessCraft.CONFIG.pieces, PIECE_DIRS.length)];
        String name = (piece > 0 ? "w" : "b") + "pnbrqk".charAt(Math.abs(piece) - 1);
        c.drawTexture(RenderPipelines.GUI_TEXTURED,
                Identifier.of("chesscraft", "textures/pieces/" + dir + "/" + name + ".png"),
                px, py, 0f, 0f, size, size, size, size);
    }

    void arrow(DrawContext c, int from, int to, int color) {
        float x1 = sx(from) + size / 2f, y1 = sy(from) + size / 2f;
        float x2 = sx(to) + size / 2f, y2 = sy(to) + size / 2f;
        int length = (int) Math.hypot(x2 - x1, y2 - y1), head = Math.max(6, size / 3), half = Math.max(1, size / 14);
        var m = c.getMatrices();
        m.pushMatrix();
        m.translate(x1, y1);
        m.rotate((float) Math.atan2(y2 - y1, x2 - x1));
        c.fill(0, -half, length - head, half + 1, color);
        for (int i = 0; i < head; i++) {
            int h = (head - i) * 2 / 3 + 1;
            c.fill(length - head + i, -h, length - head + i + 1, h, color);
        }
        m.popMatrix();
    }
}
