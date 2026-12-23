package dev.enscript.asymptotic.mixin;

import dev.enscript.asymptotic.Control;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class MouseHook {
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void asymptotic$press(long window, MouseButtonInfo button, int action, CallbackInfo ci) {
        if (Control.mousePressed(action)) ci.cancel();
    }
}
