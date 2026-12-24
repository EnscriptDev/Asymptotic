package dev.enscript.asymptotic;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.GuiMessage;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Screenshot;

import java.util.function.Consumer;

/** Reads the last rendered frame and chat lines for 1.16.5. */
final class Capture {
    private Capture() { }

    /** Call on the render thread. The image belongs to the consumer, which must close it. */
    static void frame(RenderTarget target, Consumer<NativeImage> done) {
        done.accept(Screenshot.takeScreenshot(target.width, target.height, target));
    }

    /** The text of one entry of the chat component's message history. */
    static String chat(Object message) {
        return ((GuiMessage<?>)message).getMessage() instanceof Component
                ? ((Component)((GuiMessage<?>)message).getMessage()).getString() : String.valueOf(message);
    }

    /** A pixel as 0xRRGGBB. NativeImage packs pixels as ABGR here. */
    static int rgb(NativeImage image, int x, int y) {
        int abgr = image.getPixelRGBA(x, y);
        return (abgr & 0xff) << 16 | (abgr & 0xff00) | (abgr >> 16 & 0xff);
    }
}
