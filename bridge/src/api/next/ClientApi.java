package dev.enscript.asymptotic;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Player;

final class ClientApi {
    static Screen screen(Minecraft mc) { return mc.gui.screen(); }
    static void open(Minecraft mc, Screen screen) { mc.gui.setScreen(screen); }
    static boolean hidden(Minecraft mc) { return mc.gui.hud.isHidden(); }
    static float yaw(Player p) { return p.getYRot(); }
    static boolean removed(Player p) { return p.isRemoved(); }
}
