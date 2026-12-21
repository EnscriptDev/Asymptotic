package dev.enscript.asymptotic;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.TextComponent;

abstract class MenuBase extends Screen {
    MenuBase() { super(new TextComponent("Asymptotic")); }

    void button(int x, int y, int w, String title, Runnable action) {
        addRenderableWidget(new Button(x, y, w, 20, new TextComponent(title), b -> action.run()));
    }
}
