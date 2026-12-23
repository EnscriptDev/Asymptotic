package dev.enscript.asymptotic.mixin;

import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Widget position and visibility. Public fields before 1.20, then private, then visibility became protected. */
@Mixin(AbstractWidget.class)
public interface WidgetAccess {
    @Accessor("x")
    int asymptotic$x();

    @Accessor("y")
    int asymptotic$y();

    @Accessor("visible")
    boolean asymptotic$visible();
}
