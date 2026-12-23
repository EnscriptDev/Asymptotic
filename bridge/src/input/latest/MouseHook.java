package dev.enscript.asymptotic.mixin;

import dev.enscript.asymptotic.Control;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MouseHandler.class)
abstract class MouseHook {
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void asymptotic$press(long window, MouseButtonInfo button, int action, CallbackInfo ci) {
        if (Control.mousePressed(action)) ci.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void asymptotic$scroll(long window, double x, double y, CallbackInfo ci) {
        if (Control.blocksUser()) ci.cancel();
    }

    @Inject(method = "onMove", at = @At("HEAD"), cancellable = true)
    private void asymptotic$move(long window, double x, double y, double dx, double dy, CallbackInfo ci) {
        if (Control.blocksUser()) ci.cancel();
    }

    /** Leaves the cursor free while the agent is in control. Closing a screen would capture it. */
    @Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
    private void asymptotic$grab(CallbackInfo ci) {
        if (Control.locked()) ci.cancel();
    }

    @Inject(method = "isMouseGrabbed", at = @At("HEAD"), cancellable = true)
    private void asymptotic$grabbed(CallbackInfoReturnable<Boolean> ci) {
        if (Control.grabbed()) ci.setReturnValue(true);
    }
}
