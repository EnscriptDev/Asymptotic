package dev.enscript.asymptotic;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** Keep the crosshair target captured before opening the screen. */
final class ToolsScreen extends MenuBase {
    private final BlockPos target;

    ToolsScreen(BlockPos target) { this.target = target; }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    protected void init() {
        int x = width / 2 - 105;
        int y = height / 2 - 60;
        button(x, y, 102, "Inspect " + state(Instruments.inspect), () -> toggle('I'));
        button(x + 108, y, 102, "Radar " + state(Instruments.radar), () -> toggle('R'));
        button(x, y + 25, 210, Instruments.pin != null ? "Release pin" :
                target == null ? "Aim at a block to pin" :
                        "Pin   " + target.getX() + "  " + target.getY() + "  " + target.getZ(),
                () -> {
                    if (target != null || Instruments.pin != null) {
                        Instruments.pin = Instruments.pin == null ? target : null;
                        Instruments.inspect = true;
                        closeTools();
                    }
                });
        button(x, y + 50, 210, "Range   " + Instruments.range + " m", () -> {
            Instruments.range = Instruments.range == 192 ? 48 : Instruments.range * 2;
            refresh();
        });
        button(x, y + 75, 210, "Track   " + (Instruments.focus == null ? "Nearest" : Instruments.focus), () -> {
            Instruments.selectNext(Minecraft.getInstance());
            refresh();
        });
        button(x, y + 104, 210, "Done", this::closeTools);
    }

    private static String state(boolean enabled) { return enabled ? "On" : "Off"; }

    private void toggle(int key) {
        Instruments.action(Minecraft.getInstance(), key);
        refresh();
    }

    private void refresh() { ClientApi.open(Minecraft.getInstance(), new ToolsScreen(target)); }
    private void closeTools() { ClientApi.open(Minecraft.getInstance(), null); }
}
