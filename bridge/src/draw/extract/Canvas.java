package dev.enscript.asymptotic;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Font;

public final class Canvas {
    private final GuiGraphicsExtractor graphics;
    public Canvas(GuiGraphicsExtractor graphics) { this.graphics = graphics; }

    void fill(int x, int y, int right, int bottom, int color) {
        graphics.fill(x, y, right, bottom, color);
    }

    void text(Font font, String label, int x, int y, int color) {
        graphics.text(font, label, x, y, color);
    }
}
