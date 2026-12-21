package dev.enscript.asymptotic.mixin;

import dev.enscript.asymptotic.Instruments;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class HudHook {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void asymptotic$draw(GuiGraphicsExtractor gui, DeltaTracker delta, CallbackInfo ci) {
        Instruments.draw(gui);
    }
}
