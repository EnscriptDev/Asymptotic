package dev.enscript.asymptotic;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import java.util.Map;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.core.registries.BuiltInRegistries;

final class Blocks {
    static String id(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    static String dimension(ClientLevel world) {
        return world.dimension().location().toString();
    }

    static void properties(BlockState block, Map<String, String> state) {
        for (Property<?> key : block.getValues().keySet()) {
            state.put(key.getName(), value(block, key));
        }
    }

    private static <T extends Comparable<T>> String value(BlockState block, Property<T> key) {
        return key.getName(block.getValue(key));
    }
}
