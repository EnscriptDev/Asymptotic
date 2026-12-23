package dev.enscript.asymptotic;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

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
    static ChatComponent chat(Minecraft mc) { return mc.gui.getChat(); }
    static Inventory inventory(Player p) { return p.inventory; }
    /** The stack on the cursor. 1.16.5 keeps it in the inventory, not the menu. */
    static ItemStack carried(Player p, AbstractContainerMenu menu) { return p.inventory.getCarried(); }
    /** Selection list rows have no narration in 1.16.5. */
    static String label(Object row) { return null; }
}
