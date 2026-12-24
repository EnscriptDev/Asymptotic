package dev.enscript.asymptotic.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import dev.enscript.asymptotic.Control;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Screens poll key state for Shift and Ctrl. While the agent is in control, report its keys instead. */
@Mixin(InputConstants.class)
abstract class KeyStateHook {
    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true)
    private static void asymptotic$down(Window window, int key, CallbackInfoReturnable<Boolean> ci) {
        Boolean down = Control.keyState(key);
        if (down != null) ci.setReturnValue(down);
    }
}
