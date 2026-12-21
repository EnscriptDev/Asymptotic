package dev.enscript.asymptotic;

import com.google.gson.Gson;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

public final class Instruments {
    private static final int MINT = 0xff85e5ba, WHITE = 0xfff0f1ee, PANEL = 0xcb11171b;
    private static final Gson JSON = new Gson();
    private static final InetSocketAddress TARGET = new InetSocketAddress("127.0.0.1", 42781);
    private static DatagramChannel channel;
    private static boolean inspect, radar, linkError;
    private static ClientLevel world;
    private static BlockPos pin;
    private static String session, focus;
    private static boolean cycle;
    private static long tick;
    private static Frame frame;

    record Point(String name, double x, double y, double z, int ping) {
        static Point of(Player p, Minecraft game) {
            var info = game.getConnection().getPlayerInfo(p.getUUID());
            return new Point(p.getScoreboardName(), p.getX(), p.getY(), p.getZ(),
                    info == null ? -1 : info.getLatency());
        }
    }

    record Probe(String id, int x, int y, int z, int light, int sky, int input, int signal,
                 Map<String, String> state) {
        static Probe read(BlockPos pos) {
            if (pos == null || !world.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return null;
            var block = world.getBlockState(pos);
            var state = new TreeMap<String, String>();
            block.getValues().forEach(v -> state.put(v.property().getName(), v.valueName()));
            int input = world.getBestNeighborSignal(pos);
            int signal = block.getOptionalValue(BlockStateProperties.POWER).orElseGet(() ->
                    block.getOptionalValue(BlockStateProperties.POWERED).map(on -> on ? 15 : 0).orElse(input));
            return new Probe(BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString(),
                    pos.getX(), pos.getY(), pos.getZ(), world.getBrightness(LightLayer.BLOCK, pos),
                    world.getBrightness(LightLayer.SKY, pos), input, signal, state);
        }
    }

    record Frame(int version, String session, long tick, String dimension, Point me, float yaw,
                 List<Point> players, boolean radar, boolean pinned, Probe probe) {}

    private static BlockPos target(Minecraft game) {
        return game.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                ? hit.getBlockPos().immutable() : null;
    }

    public static boolean key(int action, KeyEvent event) {
        var game = Minecraft.getInstance();
        if (game.level == null || game.screen != null || action == GLFW.GLFW_RELEASE
                || event.modifiers() != GLFW.GLFW_MOD_ALT) return false;
        boolean press = action == GLFW.GLFW_PRESS;
        switch (event.key()) {
            case GLFW.GLFW_KEY_I -> {
                if (press) {
                    inspect = !inspect;
                    if (!inspect) pin = null;
                }
            }
            case GLFW.GLFW_KEY_R -> {
                if (press) {
                    radar = !radar;
                    focus = null;
                    cycle = false;
                }
            }
            case GLFW.GLFW_KEY_T -> {
                if (press) {
                    radar = true;
                    cycle = true;
                }
            }
            case GLFW.GLFW_KEY_P -> {
                if (press) {
                    inspect = true;
                    pin = pin == null ? target(game) : null;
                }
            }
            default -> { return false; }
        }
        return true;
    }

    public static void tick(Minecraft game) {
        if (world != game.level) {
            world = game.level;
            focus = null;
            cycle = false;
            if (world == null) inspect = radar = false;
            frame = null;
            pin = null;
            session = UUID.randomUUID().toString();
            tick = 0;
        }
        if (world == null || game.player == null || game.getConnection() == null || (!inspect && !radar)) {
            frame = null;
            return;
        }
        if (game.isPaused()) return;
        var me = game.player;
        var players = radar ? world.players().stream()
                .filter(p -> p != me && !p.isRemoved())
                .sorted(Comparator.comparingDouble(p -> me.distanceToSqr(p)))
                .limit(128).map(p -> Point.of(p, game)).toList() : List.<Point>of();
        if (focus != null && players.stream().noneMatch(p -> p.name.equals(focus))) focus = null;
        if (cycle) {
            // Cycle alphabetically so that moving players never reorder the controls.
            focus = players.stream().map(Point::name)
                    .filter(name -> focus == null || name.compareTo(focus) > 0)
                    .min(String::compareTo).orElse(null);
            cycle = false;
        }
        frame = new Frame(1, session, ++tick, world.dimension().identifier().toString(),
                Point.of(me, game), me.getYRot(), players, radar, pin != null,
                inspect ? Probe.read(pin != null ? pin : target(game)) : null);
        try {
            if (channel == null) {
                channel = DatagramChannel.open();
                channel.configureBlocking(false);
                channel.bind(new InetSocketAddress("127.0.0.1", 0));
            }
            var bytes = JSON.toJson(frame).getBytes(StandardCharsets.UTF_8);
            linkError = bytes.length > 60000 || channel.send(ByteBuffer.wrap(bytes), TARGET) == 0;
        } catch (IOException ex) {
            linkError = true;
        }
    }

    public static void draw(GuiGraphicsExtractor g) {
        var game = Minecraft.getInstance();
        if (frame == null || game.options.hideGui || game.screen != null || world != game.level) return;
        if (inspect) {
            int width = Math.min(210, g.guiWidth() - (radar ? 110 : 18));
            var font = game.font;
            var b = frame.probe;
            g.fill(7, 7, 7 + width, b == null ? 25 : 60, PANEL);
            g.fill(7, 7, 9, b == null ? 25 : 60, MINT);
            String title = b == null ? (pin == null ? "Inspector" : "Pin out of range")
                    : (frame.pinned ? "PIN  " : "") + b.id.replace("minecraft:", "");
            g.text(font, font.plainSubstrByWidth(title, width - 12), 14, 12, MINT);
            if (b != null) {
                g.text(font, b.x + "  " + b.y + "  " + b.z, 14, 24, WHITE);
                var text = b.state.toString();
                g.text(font, font.plainSubstrByWidth(text.substring(1, text.length() - 1),
                        width - 12), 14, 35, WHITE);
                g.text(font, "Light " + b.light + " / " + b.sky + "   In " + b.input
                        + "   Signal " + b.signal, 14, 46, WHITE);
            }
        }
        if (radar) drawRadar(g, game);
        if (linkError) g.text(game.font, "Local link unavailable", 9, 65, 0xffff9966);
    }

    private static void drawRadar(GuiGraphicsExtractor g, Minecraft game) {
        int cx = g.guiWidth() - 48, cy = 48;
        g.fill(cx - 41, 7, cx + 41, 89, PANEL);
        g.fill(cx, 8, cx + 1, 88, 0x553a5756);
        g.fill(cx - 40, cy, cx + 40, cy + 1, 0x553a5756);
        g.fill(cx - 1, cy - 2, cx + 2, cy + 1, MINT);
        double yaw = Math.toRadians(frame.yaw);
        double co = Math.cos(yaw), si = Math.sin(yaw);
        Point tracked = null;
        for (var p : frame.players) {
            double dx = p.x - frame.me.x, dz = p.z - frame.me.z;
            double scale = 37 / Math.max(96, Math.hypot(dx, dz));
            int x = cx + (int)Math.round((-dx * co - dz * si) * scale);
            int y = cy + (int)Math.round((dx * si - dz * co) * scale);
            if (p.name.equals(focus)) {
                tracked = p;
                g.fill(x - 3, y - 3, x + 4, y + 4, PANEL);
                g.fill(x - 2, y - 2, x + 3, y + 3, WHITE);
            } else {
                g.fill(x - 1, y - 1, x + 2, y + 2, 0xffffb66e);
            }
        }
        if (!frame.players.isEmpty()) {
            var p = tracked == null ? frame.players.getFirst() : tracked;
            int d = (int)Math.round(Math.sqrt(Math.pow(p.x-frame.me.x, 2)
                    + Math.pow(p.y-frame.me.y, 2) + Math.pow(p.z-frame.me.z, 2)));
            int dy = (int)Math.round(p.y - frame.me.y);
            String label = p.name + "  " + d + "m  Y" + (dy >= 0 ? "+" : "") + dy;
            g.text(game.font, label, g.guiWidth() - 8 - game.font.width(label), 93, tracked == null ? WHITE : MINT);
        } else g.text(game.font, "96m", cx - 36, 75, WHITE);
    }
}
