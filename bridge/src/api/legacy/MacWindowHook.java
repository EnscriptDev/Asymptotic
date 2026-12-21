package dev.enscript.asymptotic.mixin;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Window.class)
abstract class MacWindowHook {
    // 1.16 calls glfwSetWindowIcon on Cocoa, where only the application has an icon.
    @Inject(method = "setIcon", at = @At("HEAD"), cancellable = true)
    private void asymptotic$skipCocoaWindowIcon(CallbackInfo ci) {
        if (System.getProperty("os.name", "").startsWith("Mac")) ci.cancel();
    }
}
