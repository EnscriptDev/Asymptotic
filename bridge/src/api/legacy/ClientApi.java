package dev.enscript.asymptotic;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Player;

final class ClientApi {
    static Screen screen(Minecraft mc) { return mc.screen; }
    static void open(Minecraft mc, Screen screen) { mc.setScreen(screen); }
    static boolean hidden(Minecraft mc) { return mc.options.hideGui; }
    static float yaw(Player p) { return p.yRot; }
    static boolean removed(Player p) { return p.removed; }
    static float pitch(Player p) { return p.xRot; }
    static void face(Player p, float yaw, float pitch) {
        p.yRot = yaw;
        p.xRot = pitch;
    }
    static boolean pauseOnLostFocus(Minecraft mc) { return mc.options.pauseOnLostFocus; }
    static void pauseOnLostFocus(Minecraft mc, boolean pause) { mc.options.pauseOnLostFocus = pause; }
}
