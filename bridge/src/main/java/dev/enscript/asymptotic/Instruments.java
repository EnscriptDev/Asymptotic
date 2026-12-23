package dev.enscript.asymptotic;

import com.google.gson.Gson;
import net.minecraft.client.Minecraft;
import dev.enscript.asymptotic.Readings.Point;
import dev.enscript.asymptotic.Readings.Probe;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.PlayerInfo;
import java.util.Collections;
import java.util.stream.Collectors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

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
    // Stable GLFW input values, independent of the bundled native bindings.
    private static final int KEY_F8 = 297, ALT = 4, PRESS = 1, RELEASE = 0;
    private static final int MINT = 0xff85e5ba, WHITE = 0xfff0f1ee, PANEL = 0xcb11171b;
    private static final Gson JSON = new Gson();
    private static final InetSocketAddress TARGET = new InetSocketAddress("127.0.0.1", 42781);
    private static DatagramChannel channel;
    static boolean inspect, radar;
    private static boolean linkError;
    private static ClientLevel world;
    static BlockPos pin;
    private static String session;
    static String focus;
    static int range = 96;
    private static long tick;
    private static Readings frame;

    private static final String GAME = FabricLoader.getInstance().getModContainer("minecraft").get()
            .getMetadata().getVersion().getFriendlyString();

    private static Point point(Player p, Minecraft game) {
        PlayerInfo info = game.getConnection().getPlayerInfo(p.getUUID());
        return new Point(p.getScoreboardName(), p.getX(), p.getY(), p.getZ(),
                info == null ? -1 : info.getLatency());
    }

    private static Probe probe(BlockPos pos) {
        if (pos == null || !world.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return null;
        BlockState block = world.getBlockState(pos);
        Map<String, String> state = new TreeMap<>();
        Blocks.properties(block, state);
        return new Probe(Blocks.id(block), pos.getX(), pos.getY(), pos.getZ(),
                world.getBrightness(LightLayer.BLOCK, pos), world.getBrightness(LightLayer.SKY, pos),
                world.getBestNeighborSignal(pos), state);
    }

    static String blockId(BlockPos pos) {
        if (world == null || pos == null || !world.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return null;
        BlockState state = world.getBlockState(pos);
        return state.isAir() ? null : Blocks.id(state);
    }

    private static BlockPos target(Minecraft game) {
        if (!(game.hitResult instanceof BlockHitResult) || game.hitResult.getType() != HitResult.Type.BLOCK)
            return null;
        return ((BlockHitResult)game.hitResult).getBlockPos().immutable();
    }

    public static boolean key(int action, int key, int modifiers) {
        Minecraft game = Minecraft.getInstance();
        if (action != RELEASE && Control.blocksKey(key)) return true;
        if (game.level == null || game.player == null || action == RELEASE) return false;
        if (key == KEY_F8 && modifiers == 0) {
            if (action != PRESS) return true;
            if (ClientApi.screen(game) instanceof ToolsScreen) ClientApi.open(game, null);
            else if (ClientApi.screen(game) == null) ClientApi.open(game, new ToolsScreen(target(game)));
            else return false;
            return true;
        }
        if (ClientApi.screen(game) != null || modifiers != ALT) return false;
        if ("IRTPCSB".indexOf(key) < 0) return false;
        if (action == PRESS) action(game, key);
        return true;
    }

    static void action(Minecraft game, int key) {
        switch (key) {
            case 'B':
                if (!FieldTools.scan.hits.isEmpty()) {
                    Sweep.Hit hit = FieldTools.scan.hits.get(0);
                    pin = new BlockPos(hit.x, hit.y, hit.z);
                    inspect = true;
                }
                break;
            case 'C':
                FieldTools.compass = !FieldTools.compass;
                break;
            case 'S':
                FieldTools.scan.next();
                break;
            case 'I':
                inspect = !inspect;
                if (!inspect) pin = null;
                break;
            case 'R':
                radar = !radar;
                focus = null;
                break;
            case 'T':
                selectNext(game);
                break;
            case 'P':
                inspect = true;
                pin = pin == null ? target(game) : null;
                break;
            default: break;
        }
    }

    static List<Point> players(Minecraft game) {
        Player me = game.player;
        return game.level.players().stream()
                .filter(p -> p != me && !ClientApi.removed(p))
                .sorted(Comparator.comparingDouble(p -> me.distanceToSqr(p)))
                .limit(128).map(p -> point(p, game)).collect(Collectors.toList());
    }

    static void selectNext(Minecraft game) {
        if (game.level == null || game.player == null || game.getConnection() == null) return;
        radar = true;
        focus = players(game).stream().map(p -> p.name)
                .filter(name -> focus == null || name.compareTo(focus) > 0)
                .min(String::compareTo).orElse(null);
    }

    public static void tick(Minecraft game) {
        if (world != game.level) {
            world = game.level;
            FieldTools.reset();
            focus = null;
            if (world == null) inspect = radar = FieldTools.compass = false;
            frame = null;
            pin = null;
            session = UUID.randomUUID().toString();
            tick = 0;
        }
        if (world == null || game.player == null || game.getConnection() == null || (!inspect && !radar && !FieldTools.compass && FieldTools.scan.label == null)) {
            frame = null;
            return;
        }
        if (game.isPaused()) return;
        Player me = game.player;
        FieldTools.update(world, me);
        List<Point> players = radar ? players(game) : Collections.emptyList();
        if (focus != null && players.stream().noneMatch(p -> p.name.equals(focus))) focus = null;
        frame = new Readings(session, ++tick, Blocks.dimension(world), GAME, point(me, game),
                ClientApi.yaw(me), players, radar, pin != null,
                inspect ? probe(pin != null ? pin : target(game)) : null,
                FieldTools.compass, FieldTools.scan);
        try {
            if (channel == null) {
                channel = DatagramChannel.open();
                channel.configureBlocking(false);
                channel.bind(new InetSocketAddress("127.0.0.1", 0));
            }
            byte[] bytes = JSON.toJson(frame).getBytes(StandardCharsets.UTF_8);
            linkError = bytes.length > 60000 || channel.send(ByteBuffer.wrap(bytes), TARGET) == 0;
        } catch (IOException ex) {
            linkError = true;
        }
    }

    public static void draw(Canvas g) {
        Control.draw(g);
        Minecraft game = Minecraft.getInstance();
        if (frame == null || ClientApi.hidden(game) || ClientApi.screen(game) != null || world != game.level) return;
        int w = Math.min(210, game.getWindow().getGuiScaledWidth() - (radar ? 110 : 18));
        int top = 7;
        if (inspect) {
            Probe b = frame.probe;
            String title = b == null ? (pin == null ? "Inspector" : "Pin out of range")
                    : (frame.pinned ? "PIN  " : "") + FieldTools.shortName(b.id);
            if (b == null) top = panel(g, game.font, top, w, MINT, title);
            else {
                String text = b.state.toString();
                top = panel(g, game.font, top, w, MINT, title, b.x + "  " + b.y + "  " + b.z,
                        text.substring(1, text.length() - 1),
                        "Light " + b.light + " / " + b.sky + "   In " + b.input + "   Signal " + b.signal);
            }
        }
        if (frame.scan != null) {
            String name = FieldTools.shortName(frame.scan);
            int gold = 0xffffc16e;
            if (frame.hits.isEmpty()) {
                top = panel(g, game.font, top, w, gold, name + "   24m" + (frame.scanReady ? "   No hits" : "   Scanning"));
            } else {
                Sweep.Hit h = frame.hits.get(0);
                int d = (int)Math.round(h.distance(frame.me.x, frame.me.y, frame.me.z));
                String turn = FieldTools.bearing(h.x + 0.5 - frame.me.x, h.z + 0.5 - frame.me.z, frame.yaw);
                top = panel(g, game.font, top, w, gold,
                        FieldTools.shortName(h.id) + "  [" + frame.hits.size() + "]",
                        turn + "  " + d + "m    " + h.x + "  " + h.y + "  " + h.z);
            }
        }
        if (frame.compass) {
            top = panel(g, game.font, top, w, 0xff96cbff, FieldTools.position(frame),
                    FieldTools.chunk(frame), FieldTools.portal(frame));
        }
        if (radar) drawRadar(g, game);
        if (linkError) g.text(game.font, "Local link unavailable", 9, top, 0xffff9966);
    }

    private static int panel(Canvas g, Font font, int y, int w, int color, String... lines) {
        int bottom = y + 6;
        for (String line : lines) if (!line.isEmpty()) bottom += 11;
        g.fill(7, y, 7 + w, bottom, PANEL);
        g.fill(7, y, 9, bottom, color);
        int row = y + 4;
        for (String line : lines) {
            if (line.isEmpty()) continue;
            g.text(font, font.plainSubstrByWidth(line, w - 12), 14, row, row == y + 4 ? color : WHITE);
            row += 11;
        }
        return bottom + 3;
    }

    private static void drawRadar(Canvas g, Minecraft game) {
        int cx = game.getWindow().getGuiScaledWidth() - 48, cy = 48;
        g.fill(cx - 41, 7, cx + 41, 89, PANEL);
        g.fill(cx, 8, cx + 1, 88, 0x553a5756);
        g.fill(cx - 40, cy, cx + 40, cy + 1, 0x553a5756);
        g.fill(cx - 1, cy - 2, cx + 2, cy + 1, MINT);
        double yaw = Math.toRadians(frame.yaw);
        double co = Math.cos(yaw), si = Math.sin(yaw);
        Point tracked = null;
        for (Point p : frame.players) {
            double dx = p.x - frame.me.x, dz = p.z - frame.me.z;
            double scale = 37 / Math.max(range, Math.hypot(dx, dz));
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
            Point p = tracked == null ? frame.players.get(0) : tracked;
            int d = (int)Math.round(Math.sqrt(Math.pow(p.x-frame.me.x, 2)
                    + Math.pow(p.y-frame.me.y, 2) + Math.pow(p.z-frame.me.z, 2)));
            int dy = (int)Math.round(p.y - frame.me.y);
            String label = FieldTools.bearing(p.x - frame.me.x, p.z - frame.me.z, frame.yaw)
                    + "  " + d + "m  Y" + (dy >= 0 ? "+" : "") + dy;
            int right = game.getWindow().getGuiScaledWidth() - 8;
            String name = game.font.plainSubstrByWidth(p.name, 96);
            label = game.font.plainSubstrByWidth(label, 96);
            g.text(game.font, name, right - game.font.width(name), 92, tracked == null ? WHITE : MINT);
            g.text(game.font, label, right - game.font.width(label), 103, WHITE);
        } else g.text(game.font, range + "m", cx - 36, 75, WHITE);
    }
}
