package dev.enscript.asymptotic;

import com.mojang.blaze3d.platform.NativeImage;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

/** Shrinks game frames and encodes them as JPEG for agents to look at. */
final class Frames {
    static {
        // Encoding needs no display. On macOS a windowed AWT would fight GLFW for the main thread.
        if (System.getProperty("java.awt.headless") == null) System.setProperty("java.awt.headless", "true");
        ImageIO.setUseCache(false);
    }

    final int width, height;
    final int[] pixels;

    private Frames(int width, int height, int[] pixels) {
        this.width = width;
        this.height = height;
        this.pixels = pixels;
    }

    /** Averages the frame down to at most maxWidth pixels across. Cheap enough for the client thread. */
    static Frames shrink(NativeImage image, int maxWidth) {
        int sw = image.getWidth(), sh = image.getHeight();
        int w = Math.min(maxWidth, sw), h = Math.max(1, (int)Math.round((double)sh * w / sw));
        int[] out = new int[w * h];
        for (int oy = 0; oy < h; oy++) {
            int y0 = oy * sh / h, y1 = Math.max(y0 + 1, (oy + 1) * sh / h);
            for (int ox = 0; ox < w; ox++) {
                int x0 = ox * sw / w, x1 = Math.max(x0 + 1, (ox + 1) * sw / w);
                int r = 0, g = 0, b = 0, n = 0;
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        int c = Capture.rgb(image, x, y);
                        r += c >> 16 & 0xff;
                        g += c >> 8 & 0xff;
                        b += c & 0xff;
                        n++;
                    }
                }
                out[oy * w + ox] = (r / n) << 16 | (g / n) << 8 | (b / n);
            }
        }
        return new Frames(w, h, out);
    }

    byte[] jpeg(float quality) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, width, height, pixels, 0, width);
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) throw new IOException("This Java runtime can't write JPEG");
        ImageWriter writer = writers.next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
