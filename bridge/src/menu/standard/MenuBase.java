package dev.enscript.asymptotic;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

abstract class MenuBase extends Screen {
    MenuBase() { super(Component.literal("Asymptotic")); }

    void button(int x, int y, int w, String title, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(title), b -> action.run()).bounds(x, y, w, 20).build());
    }
}
