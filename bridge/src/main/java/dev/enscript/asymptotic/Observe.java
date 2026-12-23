package dev.enscript.asymptotic;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.enscript.asymptotic.Mcp.Failure;
import dev.enscript.asymptotic.mixin.ChatAccess;
import dev.enscript.asymptotic.mixin.ContainerScreenAccess;
import dev.enscript.asymptotic.mixin.InventoryAccess;
import dev.enscript.asymptotic.mixin.ListAccess;
import dev.enscript.asymptotic.mixin.SlotAccess;
import dev.enscript.asymptotic.mixin.WidgetAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.achievement.StatsScreen;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.gui.screens.debug.GameModeSwitcherScreen;
import net.minecraft.client.gui.screens.inventory.*;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.client.gui.screens.social.SocialInteractionsScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.EditWorldScreen;
import net.minecraft.client.gui.screens.worldselection.OptimizeWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Builds the JSON views agents read: the player, the open screen, blocks and items. Client thread only. */
final class Observe {
    private static final String[] FACING = {"south", "southwest", "west", "northwest", "north", "northeast", "east", "southeast"};
    /**
     * Readable names for vanilla screens. Released 1.x builds run with obfuscated class names, so
     * the names must be written out. Subclasses come before the classes they extend.
     */
    private static final Object[][] SCREENS = {
        {TitleScreen.class, "TitleScreen"}, {PauseScreen.class, "PauseScreen"}, {InBedChatScreen.class, "InBedChatScreen"},
        {ChatScreen.class, "ChatScreen"}, {DeathScreen.class, "DeathScreen"}, {DisconnectedScreen.class, "DisconnectedScreen"},
        {ConnectScreen.class, "ConnectScreen"}, {LevelLoadingScreen.class, "LevelLoadingScreen"}, {ProgressScreen.class, "ProgressScreen"},
        {WinScreen.class, "WinScreen"}, {ConfirmLinkScreen.class, "ConfirmLinkScreen"}, {ConfirmScreen.class, "ConfirmScreen"},
        {BackupConfirmScreen.class, "BackupConfirmScreen"}, {AlertScreen.class, "AlertScreen"}, {ErrorScreen.class, "ErrorScreen"},
        {OutOfMemoryScreen.class, "OutOfMemoryScreen"}, {DatapackLoadFailureScreen.class, "DatapackLoadFailureScreen"},
        {SelectWorldScreen.class, "SelectWorldScreen"}, {CreateWorldScreen.class, "CreateWorldScreen"},
        {EditWorldScreen.class, "EditWorldScreen"}, {OptimizeWorldScreen.class, "OptimizeWorldScreen"},
        {CreateFlatWorldScreen.class, "CreateFlatWorldScreen"}, {PresetFlatWorldScreen.class, "PresetFlatWorldScreen"},
        {CreateBuffetWorldScreen.class, "CreateBuffetWorldScreen"}, {JoinMultiplayerScreen.class, "JoinMultiplayerScreen"},
        {DirectJoinServerScreen.class, "DirectJoinServerScreen"}, {SafetyScreen.class, "SafetyScreen"},
        {PackSelectionScreen.class, "PackSelectionScreen"}, {StatsScreen.class, "StatsScreen"},
        {AdvancementsScreen.class, "AdvancementsScreen"}, {SocialInteractionsScreen.class, "SocialInteractionsScreen"},
        {GameModeSwitcherScreen.class, "GameModeSwitcherScreen"},
        {CreativeModeInventoryScreen.class, "CreativeModeInventoryScreen"}, {InventoryScreen.class, "InventoryScreen"},
        {ContainerScreen.class, "ContainerScreen"}, {ShulkerBoxScreen.class, "ShulkerBoxScreen"}, {HopperScreen.class, "HopperScreen"},
        {DispenserScreen.class, "DispenserScreen"}, {CraftingScreen.class, "CraftingScreen"}, {FurnaceScreen.class, "FurnaceScreen"},
        {BlastFurnaceScreen.class, "BlastFurnaceScreen"}, {SmokerScreen.class, "SmokerScreen"}, {AnvilScreen.class, "AnvilScreen"},
        {SmithingScreen.class, "SmithingScreen"}, {EnchantmentScreen.class, "EnchantmentScreen"}, {BeaconScreen.class, "BeaconScreen"},
        {BrewingStandScreen.class, "BrewingStandScreen"}, {GrindstoneScreen.class, "GrindstoneScreen"},
        {StonecutterScreen.class, "StonecutterScreen"}, {LoomScreen.class, "LoomScreen"},
        {CartographyTableScreen.class, "CartographyTableScreen"}, {MerchantScreen.class, "MerchantScreen"},
        {HorseInventoryScreen.class, "HorseInventoryScreen"}, {LecternScreen.class, "LecternScreen"},
        {BookViewScreen.class, "BookViewScreen"}, {BookEditScreen.class, "BookEditScreen"}, {SignEditScreen.class, "SignEditScreen"},
        {MinecartCommandBlockEditScreen.class, "MinecartCommandBlockEditScreen"},
        {CommandBlockEditScreen.class, "CommandBlockEditScreen"}, {StructureBlockEditScreen.class, "StructureBlockEditScreen"},
        {JigsawBlockEditScreen.class, "JigsawBlockEditScreen"}, {AbstractContainerScreen.class, "AbstractContainerScreen"},
    };

    private Observe() { }

    // Player

    static JsonObject state(Minecraft game, String action, boolean agent, long tick) {
        Player p = game.player;
        Screen screen = ClientApi.screen(game);
        JsonObject out = new JsonObject();
        out.addProperty("in_world", game.level != null && p != null);
        out.addProperty("screen", screen == null ? null : screenName(screen));
        if (game.level != null && p != null) {
            out.addProperty("dimension", Blocks.dimension(game.level));
            out.add("position", position(p));
            out.add("rotation", rotation(p));
            out.addProperty("health", round(p.getHealth()));
            out.addProperty("max_health", round(p.getMaxHealth()));
            out.addProperty("food", p.getFoodData().getFoodLevel());
            out.addProperty("in_water", p.isInWater());
            out.addProperty("game_mode", game.gameMode == null ? null
                    : String.valueOf(game.gameMode.getPlayerMode()).toLowerCase(Locale.ROOT));
            Inventory inventory = ClientApi.inventory(p);
            out.addProperty("selected_slot", ((InventoryAccess)inventory).asymptotic$selected());
            out.add("held", item(p.getMainHandItem()));
            out.add("offhand", item(p.getOffhandItem()));
            JsonArray items = new JsonArray();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                ItemStack stack = inventory.getItem(i);
                if (stack.isEmpty()) continue;
                JsonObject o = item(stack);
                o.addProperty("slot", i);
                items.add(o);
            }
            out.add("inventory", items);
            JsonArray effects = new JsonArray();
            for (MobEffectInstance e : p.getActiveEffects()) {
                JsonObject o = new JsonObject();
                o.addProperty("effect", e.getDescriptionId());
                o.addProperty("level", e.getAmplifier() + 1);
                o.addProperty("seconds", e.getDuration() / 20);
                effects.add(o);
            }
            out.add("effects", effects);
            out.add("target", target(game));
            out.add("entities", entities(game, p));
            out.add("chat", chat(game, 10));
        }
        out.addProperty("window_focused", game.isWindowActive());
        out.addProperty("paused", game.isPaused());
        out.addProperty("agent_in_control", agent);
        out.addProperty("action", action);
        out.addProperty("tick", tick);
        return out;
    }

    private static JsonArray entities(Minecraft game, Player p) {
        List<Entity> near = new ArrayList<>();
        for (Entity e : game.level.entitiesForRendering()) {
            if (e != p && e.distanceToSqr(p) <= 32 * 32) near.add(e);
        }
        near.sort(Comparator.comparingDouble(e -> e.distanceToSqr(p)));
        JsonArray out = new JsonArray();
        for (Entity e : near) {
            if (out.size() == 16) break;
            JsonObject o = new JsonObject();
            o.addProperty("type", Blocks.entity(e));
            if (e instanceof Player || e.hasCustomName()) o.addProperty("name", e.getName().getString());
            o.addProperty("x", round(e.getX()));
            o.addProperty("y", round(e.getY()));
            o.addProperty("z", round(e.getZ()));
            o.addProperty("distance", round(Math.sqrt(e.distanceToSqr(p))));
            if (e instanceof LivingEntity) o.addProperty("health", round(((LivingEntity)e).getHealth()));
            out.add(o);
        }
        return out;
    }

    /** The newest chat lines, oldest first. */
    static JsonArray chat(Minecraft game, int limit) {
        List<?> messages = ((ChatAccess)ClientApi.chat(game)).asymptotic$messages();
        JsonArray out = new JsonArray();
        for (int i = Math.min(limit, messages.size()) - 1; i >= 0; i--) out.add(new JsonPrimitive(Capture.chat(messages.get(i))));
        return out;
    }

    /** The newest chat message, to find the messages after it later. */
    static Object chatMark(Minecraft game) {
        List<?> messages = ((ChatAccess)ClientApi.chat(game)).asymptotic$messages();
        return messages.isEmpty() ? null : messages.get(0);
    }

    /** Chat lines received after a mark from chatMark, oldest first. */
    static JsonArray chatSince(Minecraft game, Object mark) {
        List<?> messages = ((ChatAccess)ClientApi.chat(game)).asymptotic$messages();
        int end = 0;
        while (end < messages.size() && end < 100 && messages.get(end) != mark) end++;
        JsonArray out = new JsonArray();
        for (int i = end - 1; i >= 0; i--) out.add(new JsonPrimitive(Capture.chat(messages.get(i))));
        return out;
    }

    // Screen

    /** Something on a screen an agent can point at: a widget, or a row of a selection list. */
    static final class Element {
        String type, label, value;
        int x, y, w, h;
        boolean active = true;
        Boolean checked, selected;
    }

    static JsonObject screen(Minecraft game) {
        Screen screen = ClientApi.screen(game);
        JsonObject out = new JsonObject();
        int width = game.getWindow().getGuiScaledWidth(), height = game.getWindow().getGuiScaledHeight();
        out.addProperty("screen", screen == null ? null : screenName(screen));
        out.addProperty("gui_width", width);
        out.addProperty("gui_height", height);
        JsonObject cursor = new JsonObject();
        cursor.addProperty("x", round(Inputs.cursorX(game) * width / game.getWindow().getScreenWidth()));
        cursor.addProperty("y", round(Inputs.cursorY(game) * height / game.getWindow().getScreenHeight()));
        out.add("cursor", cursor);
        if (screen == null) {
            out.addProperty("note", game.level == null ? "Nothing is open yet. Wait for the game to finish loading."
                    : "No screen is open; the game shows the world. Open one with input, such as key.inventory or escape.");
            return out;
        }
        out.addProperty("title", screen.getTitle().getString());
        int[] hidden = {0};
        List<Element> elements = elements(game, screen, hidden);
        JsonArray list = new JsonArray();
        for (int i = 0; i < elements.size(); i++) {
            Element e = elements.get(i);
            JsonObject o = new JsonObject();
            o.addProperty("element", i);
            o.addProperty("type", e.type);
            o.addProperty("label", e.label);
            o.addProperty("x", e.x);
            o.addProperty("y", e.y);
            o.addProperty("width", e.w);
            o.addProperty("height", e.h);
            if (!e.active) o.addProperty("active", false);
            if (e.value != null) o.addProperty("value", e.value);
            if (e.checked != null) o.addProperty("checked", e.checked);
            if (e.selected != null && e.selected) o.addProperty("selected", true);
            list.add(o);
        }
        out.add("elements", list);
        if (hidden[0] > 0) out.addProperty("rows_out_of_view", hidden[0]);
        if (screen instanceof AbstractContainerScreen) {
            AbstractContainerScreen<?> container = (AbstractContainerScreen<?>)screen;
            ContainerScreenAccess at = (ContainerScreenAccess)container;
            AbstractContainerMenu menu = container.getMenu();
            JsonArray slots = new JsonArray();
            for (int i = 0; i < menu.slots.size(); i++) {
                Slot s = menu.slots.get(i);
                if (!s.isActive()) continue;
                JsonObject o = new JsonObject();
                o.addProperty("slot", i);
                area(s, o);
                o.addProperty("x", at.asymptotic$left() + s.x + 8);
                o.addProperty("y", at.asymptotic$top() + s.y + 8);
                ItemStack stack = s.getItem();
                if (!stack.isEmpty()) {
                    o.addProperty("item", Blocks.item(stack));
                    o.addProperty("count", stack.getCount());
                }
                slots.add(o);
            }
            out.add("slots", slots);
            if (game.player != null) out.add("carried", item(ClientApi.carried(game.player, menu)));
        }
        return out;
    }

    private static void area(Slot s, JsonObject o) {
        if (s.container instanceof Inventory) {
            int k = ((SlotAccess)s).asymptotic$index();
            o.addProperty("area", k < 9 ? "hotbar" : k < 36 ? "inventory" : k < 40 ? "armor" : k == 40 ? "offhand" : "inventory");
            o.addProperty("inventory_slot", k);
        } else {
            o.addProperty("area", s.container instanceof ResultContainer ? "result" : "container");
        }
    }

    /** Widgets and visible list rows in a stable order, so an index from get_screen finds the same thing. */
    static List<Element> elements(Minecraft game, Screen screen, int[] hidden) {
        List<Element> out = new ArrayList<>();
        collect(screen.children(), out, game.getWindow().getGuiScaledHeight(), hidden);
        return out;
    }

    private static void collect(List<? extends GuiEventListener> children, List<Element> out, int height, int[] hidden) {
        for (GuiEventListener child : children) {
            if (child instanceof AbstractSelectionList) {
                rows((AbstractSelectionList<?>)child, out, height, hidden);
            } else if (child instanceof ContainerEventHandler) {
                collect(((ContainerEventHandler)child).children(), out, height, hidden);
            } else if (child instanceof AbstractWidget) {
                widget((AbstractWidget)child, out, height);
            }
        }
    }

    private static void rows(AbstractSelectionList<?> list, List<Element> out, int height, int[] hidden) {
        ListAccess at = (ListAccess)list;
        List<?> entries = list.children();
        Object selected = list.getSelected();
        for (int i = 0; i < entries.size(); i++) {
            Object entry = entries.get(i);
            int top = at.asymptotic$rowTop(i), bottom = at.asymptotic$rowBottom(i);
            int x = list.getRowLeft() + list.getRowWidth() / 2, y = (top + bottom) / 2;
            // Rows scrolled outside the list can't be clicked.
            if (!list.isMouseOver(x, y)) {
                hidden[0]++;
                continue;
            }
            // Rows of option lists hold buttons, which are listed on their own.
            if (entry instanceof ContainerEventHandler) {
                collect(((ContainerEventHandler)entry).children(), out, height, hidden);
                continue;
            }
            Element e = new Element();
            e.type = "row";
            e.label = ClientApi.label(entry);
            e.x = x;
            e.y = y;
            e.w = list.getRowWidth();
            e.h = bottom - top;
            e.selected = entry == selected;
            out.add(e);
        }
    }

    private static void widget(AbstractWidget w, List<Element> out, int height) {
        WidgetAccess at = (WidgetAccess)w;
        int x = at.asymptotic$x(), y = at.asymptotic$y();
        if (!at.asymptotic$visible() || y + w.getHeight() <= 0 || y >= height) return;
        Element e = new Element();
        e.label = w.getMessage().getString();
        e.x = x + w.getWidth() / 2;
        e.y = y + w.getHeight() / 2;
        e.w = w.getWidth();
        e.h = w.getHeight();
        e.active = w.active;
        if (w instanceof EditBox) {
            e.type = "text_field";
            e.value = ((EditBox)w).getValue();
        } else if (w instanceof Checkbox) {
            e.type = "checkbox";
            e.checked = ((Checkbox)w).selected();
        } else if (w instanceof AbstractSliderButton) {
            e.type = "slider";
        } else if (w instanceof AbstractButton) {
            e.type = "button";
        } else {
            e.type = w.active ? "widget" : "text";
        }
        out.add(e);
    }

    static String screenName(Screen screen) {
        for (Object[] s : SCREENS) if (((Class<?>)s[0]).isInstance(screen)) return (String)s[1];
        String name = screen.getClass().getSimpleName();
        return name.isEmpty() || name.matches("class_\\d+") ? "Screen" : name;
    }

    // Blocks

    /** Blocks in a box, grouped by block and state. Air is left out unless asked for by ID. */
    static JsonObject blocks(Minecraft game, BlockPos from, BlockPos to, Set<String> ids) {
        int limit = 4096, count = 0, unloaded = 0;
        Map<String, JsonArray> groups = new TreeMap<>();
        boolean truncated = false;
        for (int x = Math.min(from.getX(), to.getX()); x <= Math.max(from.getX(), to.getX()); x++) {
            for (int z = Math.min(from.getZ(), to.getZ()); z <= Math.max(from.getZ(), to.getZ()); z++) {
                if (!game.level.hasChunk(x >> 4, z >> 4)) {
                    unloaded += Math.abs(to.getY() - from.getY()) + 1;
                    continue;
                }
                for (int y = Math.min(from.getY(), to.getY()); y <= Math.max(from.getY(), to.getY()); y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = game.level.getBlockState(pos);
                    String id = Blocks.id(state);
                    if (ids == null ? state.isAir() : !ids.contains(id)) continue;
                    if (count == limit) {
                        truncated = true;
                        continue;
                    }
                    JsonArray at = new JsonArray();
                    at.add(new JsonPrimitive(x));
                    at.add(new JsonPrimitive(y));
                    at.add(new JsonPrimitive(z));
                    groups.computeIfAbsent(block(game, pos), k -> new JsonArray()).add(at);
                    count++;
                }
            }
        }
        JsonObject out = new JsonObject();
        JsonObject blocks = new JsonObject();
        for (Map.Entry<String, JsonArray> e : groups.entrySet()) blocks.add(e.getKey(), e.getValue());
        out.add("blocks", blocks);
        out.addProperty("count", count);
        if (truncated) out.addProperty("truncated", "Only the first " + limit + " blocks are listed. Ask for a smaller box or fewer IDs.");
        if (unloaded > 0) out.addProperty("unloaded", unloaded);
        return out;
    }

    /** The block at a position in command syntax, such as oak_door[open=true], or null where no chunk is loaded. */
    static String block(Minecraft game, BlockPos pos) {
        if (!game.level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return null;
        BlockState state = game.level.getBlockState(pos);
        Map<String, String> properties = new TreeMap<>();
        Blocks.properties(state, properties);
        StringBuilder out = new StringBuilder(Blocks.id(state));
        if (properties.isEmpty()) return out.toString();
        String separator = "[";
        for (Map.Entry<String, String> e : properties.entrySet()) {
            out.append(separator).append(e.getKey()).append('=').append(e.getValue());
            separator = ",";
        }
        return out.append(']').toString();
    }

    // Shared pieces

    static JsonObject position(Player p) {
        JsonObject o = new JsonObject();
        o.addProperty("x", round(p.getX()));
        o.addProperty("y", round(p.getY()));
        o.addProperty("z", round(p.getZ()));
        return o;
    }

    static JsonObject rotation(Player p) {
        float yaw = ((ClientApi.yaw(p) % 360) + 360) % 360;
        JsonObject o = new JsonObject();
        o.addProperty("yaw", round(yaw));
        o.addProperty("pitch", round(ClientApi.pitch(p)));
        o.addProperty("facing", FACING[Math.floorMod(Math.round(yaw / 45), 8)]);
        return o;
    }

    static boolean aimedAt(Minecraft game, BlockPos pos) {
        HitResult hit = game.hitResult;
        return hit instanceof BlockHitResult && hit.getType() == HitResult.Type.BLOCK
                && ((BlockHitResult)hit).getBlockPos().equals(pos);
    }

    static JsonObject target(Minecraft game) {
        HitResult hit = game.hitResult;
        if (hit == null || hit.getType() == HitResult.Type.MISS || game.player == null) return null;
        JsonObject o = new JsonObject();
        if (hit instanceof BlockHitResult) {
            BlockPos pos = ((BlockHitResult)hit).getBlockPos();
            o.addProperty("type", "block");
            o.addProperty("id", block(game, pos));
            o.addProperty("x", pos.getX());
            o.addProperty("y", pos.getY());
            o.addProperty("z", pos.getZ());
            o.addProperty("face", ((BlockHitResult)hit).getDirection().getName());
        } else if (hit instanceof EntityHitResult) {
            Entity e = ((EntityHitResult)hit).getEntity();
            o.addProperty("type", "entity");
            o.addProperty("id", Blocks.entity(e));
            o.addProperty("name", e.getName().getString());
        }
        o.addProperty("distance", round(Math.sqrt(game.player.distanceToSqr(hit.getLocation()))));
        return o;
    }

    static String describe(JsonObject target) {
        if (target == null) return "nothing in reach";
        if ("entity".equals(target.get("type").getAsString())) return target.get("name").getAsString();
        return target.get("id").getAsString() + " at " + target.get("x") + " " + target.get("y") + " " + target.get("z");
    }

    static JsonObject item(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        JsonObject o = new JsonObject();
        o.addProperty("id", Blocks.item(stack));
        o.addProperty("count", stack.getCount());
        return o;
    }

    static JsonObject summary(Minecraft game) {
        JsonObject o = new JsonObject();
        Screen screen = ClientApi.screen(game);
        o.addProperty("screen", screen == null ? null : screenName(screen));
        if (screen != null) o.addProperty("title", screen.getTitle().getString());
        return o;
    }

    /**
     * Yaw and pitch that put the crosshair on a block. Tries the centers of the faces of its outline
     * turned toward the player, nearest first, and keeps the first one a ray from the eyes reaches
     * unblocked. Aiming at the center of the cell instead would clip the top of the blocks in front of a
     * block below eye level, and miss thin blocks such as a closed door at the edge of their cell.
     */
    static float[] aim(Minecraft game, BlockPos pos) {
        Player p = game.player;
        Vec3 eye = new Vec3(p.getX(), p.getEyeY(), p.getZ());
        VoxelShape shape = game.level.getBlockState(pos).getShape(game.level, pos);
        AABB box = shape.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : shape.bounds();
        double[] min = {pos.getX() + box.minX, pos.getY() + box.minY, pos.getZ() + box.minZ};
        double[] max = {pos.getX() + box.maxX, pos.getY() + box.maxY, pos.getZ() + box.maxZ};
        double[] eyes = {eye.x, eye.y, eye.z};
        Vec3 center = new Vec3((min[0] + max[0]) / 2, (min[1] + max[1]) / 2, (min[2] + max[2]) / 2);
        List<Vec3> points = new ArrayList<>();
        for (Direction face : Direction.values()) {
            int axis = face.getAxis().ordinal(), step = face.getAxisDirection().getStep();
            double plane = step > 0 ? max[axis] : min[axis];
            if ((eyes[axis] - plane) * step <= 0) continue; // The player can't see this face.
            double[] point = {center.x, center.y, center.z};
            point[axis] = plane - step * Math.min(0.02, (max[axis] - min[axis]) / 4);
            points.add(new Vec3(point[0], point[1], point[2]));
        }
        points.sort(Comparator.comparingDouble(eye::distanceToSqr));
        points.add(center);
        Vec3 chosen = points.get(0);
        for (Vec3 point : points) {
            BlockHitResult hit = game.level.clip(new ClipContext(eye, point, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)) {
                chosen = point;
                break;
            }
        }
        double dx = chosen.x - eye.x, dy = chosen.y - eye.y, dz = chosen.z - eye.z;
        float yaw = (float)Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float)-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        return new float[] {yaw, pitch};
    }

    static double round(double d) {
        return Math.round(d * 100) / 100.0;
    }
}
