package dev.chesscraft.ui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

abstract class BaseScreen extends Screen {
    protected Screen parent;

    protected BaseScreen(String title, Screen parent) {
        super(Text.literal(title));
        this.parent = parent;
    }

    @Override
    public void close() { client.setScreen(parent); }

    protected ButtonWidget button(String label, int x, int y, int w, int h, Runnable action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run()).dimensions(x, y, w, h).build());
    }

    protected void heading(DrawContext c, String text, int y) {
        var m = c.getMatrices();
        m.pushMatrix();
        m.translate(width / 2f, y);
        m.scale(2f);
        c.drawCenteredTextWithShadow(textRenderer, text, 0, 0, 0xFFFFD966);
        m.popMatrix();
    }

    protected void centered(DrawContext c, String text, int y, int color) {
        c.drawCenteredTextWithShadow(textRenderer, text, width / 2, y, color);
    }
}
