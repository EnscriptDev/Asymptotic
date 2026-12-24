package dev.enscript.asymptotic.mixin;

import net.minecraft.client.gui.components.AbstractSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Row positions of a selection list, which were private or protected before 26.1. */
@Mixin(AbstractSelectionList.class)
public interface ListAccess {
    @Invoker("getRowTop")
    int asymptotic$rowTop(int index);

    @Invoker("getRowBottom")
    int asymptotic$rowBottom(int index);
}
