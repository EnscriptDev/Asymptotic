package dev.enscript.asymptotic;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

final class ClientApi {
    static Screen screen(Minecraft mc) { return mc.gui.screen(); }
    static void open(Minecraft mc, Screen screen) { mc.gui.setScreen(screen); }
    static boolean hidden(Minecraft mc) { return mc.gui.hud.isHidden(); }
    static float yaw(Player p) { return p.getYRot(); }
    static boolean removed(Player p) { return p.isRemoved(); }
    static float pitch(Player p) { return p.getXRot(); }
    static void face(Player p, float yaw, float pitch) {
        p.setYRot(yaw);
        p.setXRot(pitch);
    }
    static ChatComponent chat(Minecraft mc) { return mc.gui.hud.getChat(); }
    static Inventory inventory(Player p) { return p.getInventory(); }
    static ItemStack carried(Player p, AbstractContainerMenu menu) { return menu.getCarried(); }
    /** What a narrator reads for a selection list row, such as a world or server name. */
    static String label(Object row) {
        return row instanceof ObjectSelectionList.Entry ? ((ObjectSelectionList.Entry<?>)row).getNarration().getString() : null;
    }
}
