package dev.enscript.asymptotic.mixin;

import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Feeds synthetic keys through the same entry points as GLFW callbacks. */
@Mixin(KeyboardHandler.class)
public interface KeyboardAccess {
    @Invoker("keyPress")
    void asymptotic$keyPress(long window, int key, int scan, int action, int modifiers);

    @Invoker("charTyped")
    void asymptotic$charTyped(long window, int codepoint, int modifiers);
}
