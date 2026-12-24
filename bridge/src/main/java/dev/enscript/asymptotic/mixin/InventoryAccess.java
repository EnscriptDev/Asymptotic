package dev.enscript.asymptotic.mixin;

import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The selected hotbar slot, a public field before 26.1. */
@Mixin(Inventory.class)
public interface InventoryAccess {
    @Accessor("selected")
    int asymptotic$selected();
}
