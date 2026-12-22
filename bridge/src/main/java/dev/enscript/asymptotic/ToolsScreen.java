package dev.enscript.asymptotic;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

final class ToolsScreen extends MenuBase {
    private final BlockPos target;

    ToolsScreen(BlockPos target) { this.target = target; }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    protected void init() {
        int x = width / 2 - 116;
        int y = height / 2 - 85;
        button(x, y, 113, "Inspector " + state(Instruments.inspect), () -> toggle('I'));
        button(x + 119, y, 113, "Compass " + state(FieldTools.compass), () -> toggle('C'));
        button(x, y + 24, 232, Instruments.pin != null ? "Release pin" :
                target == null ? "Aim at a block to pin" :
                        "Pin   " + target.getX() + "  " + target.getY() + "  " + target.getZ(),
                () -> {
                    if (target != null || Instruments.pin != null) {
                        Instruments.pin = Instruments.pin == null ? target : null;
                        Instruments.inspect = true;
                        closeTools();
                    }
                });
        button(x, y + 51, 113, "Radar " + state(Instruments.radar), () -> toggle('R'));
        button(x + 119, y + 51, 113, "Range   " + Instruments.range + " m", () -> {
            Instruments.range = Instruments.range == 192 ? 48 : Instruments.range * 2;
            refresh();
        });
        button(x, y + 75, 232, "Track   " + (Instruments.focus == null ? "Nearest" : Instruments.focus), () -> toggle('T'));
        int i = 0;
        for (String name : Sweep.GROUPS.keySet()) {
            int column = i % 3;
            int row = i++ / 3;
            button(x + column * 78, y + 102 + row * 24, 76,
                    (name.equals(FieldTools.scan.label) ? "> " : "") + name, () -> scan(name));
        }
        String id = Instruments.blockId(target != null ? target : Instruments.pin);
        String selected = FieldTools.scan.label;
        boolean exact = selected != null && !Sweep.GROUPS.containsKey(selected);
        button(x + 156, y + 126, 76, exact ? "> Same" : id == null ? "Aim first" : "Find same", () -> {
            if (exact) scan(selected);
            else if (id != null) scan(id);
        });
        if (selected != null) {
            button(x, y + 150, 76, "Stop scan", () -> scan(null));
            if (!FieldTools.scan.hits.isEmpty()) {
                button(x + 78, y + 150, 76, "Pin hit", () -> {
                    Instruments.action(Minecraft.getInstance(), 'B');
                    closeTools();
                });
            }
        }
        button(x + 156, y + 150, 76, "Done", this::closeTools);
    }

    private static String state(boolean enabled) { return enabled ? "On" : "Off"; }

    private void scan(String name) {
        FieldTools.scan.select(name != null && name.equals(FieldTools.scan.label) ? null : name);
        closeTools();
    }

    private void toggle(int key) {
        Instruments.action(Minecraft.getInstance(), key);
        refresh();
    }

    private void refresh() { ClientApi.open(Minecraft.getInstance(), new ToolsScreen(target)); }
    private void closeTools() { ClientApi.open(Minecraft.getInstance(), null); }
}
