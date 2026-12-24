package dev.enscript.asymptotic.mixin;

import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** Received chat messages, newest first. */
@Mixin(ChatComponent.class)
public interface ChatAccess {
    @Accessor("allMessages")
    List<?> asymptotic$messages();
}
