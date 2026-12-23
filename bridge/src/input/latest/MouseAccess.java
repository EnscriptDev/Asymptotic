package dev.enscript.asymptotic.mixin;

import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Feeds synthetic mouse events through the same entry points as GLFW callbacks. */
@Mixin(MouseHandler.class)
public interface MouseAccess {
    @Invoker("onButton")
    void asymptotic$press(long window, MouseButtonInfo button, int action);

    @Invoker("onMove")
    void asymptotic$move(long window, double x, double y, double dx, double dy);

    @Invoker("onScroll")
    void asymptotic$scroll(long window, double x, double y);

    @Accessor("xpos")
    double asymptotic$x();

    @Accessor("ypos")
    double asymptotic$y();

    /** The real grab state, which isMouseGrabbed reports differently while the agent is in control. */
    @Accessor("mouseGrabbed")
    boolean asymptotic$grabbed();
}
