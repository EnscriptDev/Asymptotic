package dev.enscript.asymptotic;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.IdentityHashMap;
import java.util.Map;

final class FieldTools {
    static final Sweep scan = new Sweep();
    static boolean compass;
    private static final Map<Block, String> names = new IdentityHashMap<>();
    private static final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    static void reset() {
        scan.select(null);
        names.clear();
    }

    static void update(ClientLevel level, Player me) {
        if (scan.label == null) return;
        scan.tick((int)Math.floor(me.getX()), (int)Math.floor(me.getY()), (int)Math.floor(me.getZ()),
                (x, y, z) -> {
                    if (!level.hasChunk(x >> 4, z >> 4)) return null;
                    BlockState state = level.getBlockState(cursor.set(x, y, z));
                    if (state.isAir()) return null;
                    String id = names.get(state.getBlock());
                    if (id == null) {
                        id = Blocks.id(state);
                        names.put(state.getBlock(), id);
                    }
                    return id;
                });
    }

    static String shortName(String id) {
        return id.startsWith("minecraft:") ? id.substring(10) : id;
    }

    static String bearing(double dx, double dz, float yaw) {
        if (Math.hypot(dx, dz) < 0.8) return "Here";
        double angle = Math.toDegrees(Math.atan2(-dx, dz)) - yaw;
        int sector = Math.floorMod((int)Math.round(angle / 45.), 8);
        return TURNS[sector];
    }

    private static final String[] TURNS = {"Ahead", "Front R", "Right", "Back R", "Behind", "Back L", "Left", "Front L"};
    private static final String[] HEADINGS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

    static String position(Readings f) {
        int x = (int)Math.floor(f.me.x), y = (int)Math.floor(f.me.y), z = (int)Math.floor(f.me.z);
        String direction = HEADINGS[Math.floorMod(Math.round(f.yaw / 45), 8)];
        return direction + "   " + x + "  " + y + "  " + z;
    }

    static String chunk(Readings f) {
        int x = (int)Math.floor(f.me.x), z = (int)Math.floor(f.me.z);
        return "Chunk " + (x >> 4) + " " + (z >> 4) + "   Local " + (x & 15) + " " + (z & 15);
    }

    static String portal(Readings f) {
        int x = (int)Math.floor(f.me.x), z = (int)Math.floor(f.me.z);
        if ("minecraft:overworld".equals(f.dimension)) return "Nether " + (x >> 3) + " " + (z >> 3);
        if ("minecraft:the_nether".equals(f.dimension)) return "World " + (x * 8) + " " + (z * 8);
        return "";
    }
}
