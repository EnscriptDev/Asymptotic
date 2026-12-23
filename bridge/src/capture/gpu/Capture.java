package dev.enscript.asymptotic;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.Screenshot;

import java.util.function.Consumer;

/** Reads the last rendered frame and chat lines on 26.x, where frames are read back from the GPU later. */
final class Capture {
    private Capture() { }

    /** Call on the render thread. The image belongs to the consumer, which must close it. */
    static void frame(RenderTarget target, Consumer<NativeImage> done) {
        Screenshot.takeScreenshot(target, done);
    }

    /** The text of one entry of the chat component's message history. */
    static String chat(Object message) {
        return ((GuiMessage)message).content().getString();
    }

    /** A pixel as 0xRRGGBB. */
    static int rgb(NativeImage image, int x, int y) {
        return image.getPixel(x, y) & 0xffffff;
    }
}
