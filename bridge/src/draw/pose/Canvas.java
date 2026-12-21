package dev.enscript.asymptotic;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiComponent;
import net.minecraft.client.gui.Font;

public final class Canvas {
    private final PoseStack graphics;
    public Canvas(PoseStack graphics) { this.graphics = graphics; }

    void fill(int x, int y, int right, int bottom, int color) {
        GuiComponent.fill(graphics, x, y, right, bottom, color);
    }

    void text(Font font, String label, int x, int y, int color) {
        font.drawShadow(graphics, label, x, y, color);
    }
}
