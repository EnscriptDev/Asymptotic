package dev.enscript.asymptotic.mixin;

import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A slot's index in its container. 1.16.5 has no getter. */
@Mixin(Slot.class)
public interface SlotAccess {
    @Accessor("slot")
    int asymptotic$index();
}
