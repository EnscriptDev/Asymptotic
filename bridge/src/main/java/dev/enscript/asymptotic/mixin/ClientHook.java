package dev.enscript.asymptotic.mixin;

import dev.enscript.asymptotic.Control;
import dev.enscript.asymptotic.Instruments;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class ClientHook {
    @Inject(method = "tick", at = @At("TAIL"))
    private void asymptotic$tick(CallbackInfo ci) {
        Control.tick(Minecraft.getInstance());
        Instruments.tick(Minecraft.getInstance());
    }
}
