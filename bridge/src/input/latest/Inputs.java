package dev.enscript.asymptotic;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.enscript.asymptotic.mixin.KeyboardAccess;
import dev.enscript.asymptotic.mixin.MouseAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.inventory.ContainerInput;

/** Synthetic input for 26.4.1. Call on the client thread. */
final class Inputs {
    private Inputs() { }

    private static long window(Minecraft mc) { return mc.getWindow().handle(); }

    static void key(Minecraft mc, int key, int action, int modifiers) {
        ((KeyboardAccess)mc.keyboardHandler).asymptotic$keyPress(window(mc), action, new KeyEvent(key, 0, modifiers, false));
    }

    static void character(Minecraft mc, int codepoint, int modifiers) {
        ((KeyboardAccess)mc.keyboardHandler).asymptotic$charTyped(window(mc), new CharacterEvent(codepoint));
    }

    static void button(Minecraft mc, int button, int action, int modifiers) {
        ((MouseAccess)mc.mouseHandler).asymptotic$press(window(mc), new MouseButtonInfo(button, modifiers), action);
    }

    /** Moves the cursor to window coordinates, the space GLFW reports positions in. */
    static void move(Minecraft mc, double x, double y) {
        ((MouseAccess)mc.mouseHandler).asymptotic$move(window(mc), x, y, x - cursorX(mc), y - cursorY(mc));
    }

    static void scroll(Minecraft mc, double x, double y) {
        ((MouseAccess)mc.mouseHandler).asymptotic$scroll(window(mc), x, y);
    }

    static double cursorX(Minecraft mc) { return ((MouseAccess)mc.mouseHandler).asymptotic$x(); }

    static double cursorY(Minecraft mc) { return ((MouseAccess)mc.mouseHandler).asymptotic$y(); }

    static boolean grabbed(Minecraft mc) { return ((MouseAccess)mc.mouseHandler).asymptotic$grabbed(); }

    static RenderTarget frame(Minecraft mc) { return mc.gameRenderer.mainRenderTarget(); }

    /** Clicks a menu slot the way a screen does. Mode is a ContainerInput name such as QUICK_MOVE. */
    static void slot(Minecraft mc, int container, int slot, int button, String mode) {
        mc.gameMode.handleContainerInput(container, slot, button, ContainerInput.valueOf(mode), mc.player);
    }
}
