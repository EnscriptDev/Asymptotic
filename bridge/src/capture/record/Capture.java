package dev.enscript.asymptotic;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Screenshot;

import java.util.function.Consumer;

/** Reads the last rendered frame and chat lines from 1.19.2 to 1.21.1. */
final class Capture {
    private Capture() { }

    /** Call on the render thread. The image belongs to the consumer, which must close it. */
    static void frame(RenderTarget target, Consumer<NativeImage> done) {
        done.accept(Screenshot.takeScreenshot(target));
    }

    /** The text of one entry of the chat component's message history. */
    static String chat(Object message) {
        return ((GuiMessage)message).content().getString();
    }

    /** A pixel as 0xRRGGBB. NativeImage packs pixels as ABGR here. */
    static int rgb(NativeImage image, int x, int y) {
        int abgr = image.getPixelRGBA(x, y);
        return (abgr & 0xff) << 16 | (abgr & 0xff00) | (abgr >> 16 & 0xff);
    }
}
