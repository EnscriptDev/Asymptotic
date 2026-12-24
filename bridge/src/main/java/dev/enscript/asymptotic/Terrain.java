package dev.enscript.asymptotic;

import dev.enscript.asymptotic.Nav.Cell;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** The loaded world as the planner sees it. Remembers what it read, so make a new one for each plan. */
final class Terrain implements Nav.Grid {
    /** Hurts, traps or teleports a player who walks in or on it. */
    private static final Set<String> DANGER = ids("lava", "fire", "soul_fire", "cactus", "magma_block", "campfire",
            "soul_campfire", "sweet_berry_bush", "wither_rose", "powder_snow", "cobweb", "nether_portal", "end_portal",
            "end_gateway", "pointed_dripstone", "bubble_column");
    private static final Set<String> REPLACEABLE = ids("water", "lava", "grass", "short_grass", "tall_grass", "fern",
            "large_fern", "dead_bush", "seagrass", "tall_seagrass", "vine", "fire", "soul_fire", "warped_roots",
            "crimson_roots", "nether_sprouts", "hanging_roots", "glow_lichen", "short_dry_grass", "tall_dry_grass", "bush");
    private final Minecraft game;
    private final Map<Long, Cell> seen = new HashMap<>();

    Terrain(Minecraft game) { this.game = game; }

    private static Set<String> ids(String... names) {
        Set<String> out = new HashSet<>();
        for (String n : Arrays.asList(names)) out.add("minecraft:" + n);
        return out;
    }

    @Override
    public Cell at(int x, int y, int z) {
        return seen.computeIfAbsent(Nav.key(x, y, z), k -> read(x, y, z));
    }

    private Cell read(int x, int y, int z) {
        if (!game.level.hasChunk(x >> 4, z >> 4)) return Cell.UNLOADED;
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = game.level.getBlockState(pos);
        if (state.isAir()) return Cell.AIR;
        String id = Blocks.id(state);
        FluidState fluid = state.getFluidState();
        boolean lava = !fluid.isEmpty() && Blocks.id(fluid.createLegacyBlock()).equals("minecraft:lava");
        VoxelShape body = state.getCollisionShape(game.level, pos), outline = state.getShape(game.level, pos);
        double top = 0;
        if (!body.isEmpty()) {
            AABB b = body.bounds();
            boolean wide = b.minX < 0.07 && b.minZ < 0.07 && b.maxX > 0.93 && b.maxZ > 0.93;
            top = wide && b.maxY <= 1 ? b.maxY : 2;
        }
        return new Cell(top, lava || DANGER.contains(id), !fluid.isEmpty() && !lava, outline.isEmpty(),
                Block.isShapeFullBlock(outline) && Block.isShapeFullBlock(body), REPLACEABLE.contains(id), true);
    }
}
