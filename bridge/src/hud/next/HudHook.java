package dev.enscript.asymptotic.mixin;

import dev.enscript.asymptotic.Instruments;
import dev.enscript.asymptotic.Canvas;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
abstract class HudHook {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void asymptotic$draw(GuiGraphicsExtractor gui, DeltaTracker delta, CallbackInfo ci) {
        Instruments.draw(new Canvas(gui));
    }
}
