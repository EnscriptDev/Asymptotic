package dev.enscript.asymptotic;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import java.util.Map;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.core.Registry;

final class Blocks {
    static String id(BlockState state) {
        return Registry.BLOCK.getKey(state.getBlock()).toString();
    }

    static String item(ItemStack stack) {
        return Registry.ITEM.getKey(stack.getItem()).toString();
    }

    static String entity(Entity entity) {
        return Registry.ENTITY_TYPE.getKey(entity.getType()).toString();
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
