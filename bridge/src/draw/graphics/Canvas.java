package dev.enscript.asymptotic;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;

public final class Canvas {
    private final GuiGraphics graphics;
    public Canvas(GuiGraphics graphics) { this.graphics = graphics; }

    void fill(int x, int y, int right, int bottom, int color) {
        graphics.fill(x, y, right, bottom, color);
    }

    void text(Font font, String label, int x, int y, int color) {
        graphics.drawString(font, label, x, y, color);
    }
}
