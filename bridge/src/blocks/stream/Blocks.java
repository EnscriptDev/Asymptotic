package dev.enscript.asymptotic;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;

final class Blocks {
    static String id(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    static String dimension(ClientLevel world) {
        return world.dimension().identifier().toString();
    }

    static void properties(BlockState block, Map<String, String> state) {
        block.getValues().forEach(v -> state.put(v.property().getName(), v.valueName()));
    }
}
