package dev.enscript.asymptotic.mixin;

import dev.enscript.asymptotic.Instruments;
import dev.enscript.asymptotic.Canvas;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class HudHook {
    @Inject(method = "render", at = @At("TAIL"))
    private void asymptotic$draw(PoseStack gui, float delta, CallbackInfo ci) {
        Instruments.draw(new Canvas(gui));
    }
}
