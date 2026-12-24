package dev.enscript.asymptotic.mixin;

import dev.enscript.asymptotic.Control;
import dev.enscript.asymptotic.Instruments;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
abstract class KeyboardHook {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void asymptotic$key(long window, int action, KeyEvent key, CallbackInfo ci) {
        if (Instruments.key(action, key.key(), key.modifiers())) ci.cancel();
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void asymptotic$text(long window, CharacterEvent event, CallbackInfo ci) {
        if (Control.blocksUser()) ci.cancel();
    }
}
