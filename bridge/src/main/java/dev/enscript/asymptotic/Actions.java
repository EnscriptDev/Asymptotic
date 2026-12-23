package dev.enscript.asymptotic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.enscript.asymptotic.Keys.Key;
import dev.enscript.asymptotic.Mcp.Args;
import dev.enscript.asymptotic.Mcp.Failure;
import dev.enscript.asymptotic.Observe.Element;
import dev.enscript.asymptotic.mixin.ContainerScreenAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Work that spans game ticks for one tool call. Everything here runs on the client thread. */
final class Actions {
    private static final String NO_SCREEN = "No screen is open. In the world, use turn, look and keys such as "
            + "mouse.left (attack) or key.use instead of cursor positions.";

    private Actions() { }

    abstract static class Action {
        final String name, request;
        final CompletableFuture<JsonObject> done = new CompletableFuture<>();
        final int limit;
        Level level;
        int ticks;

        Action(String name, Args args, int limit) {
            this.name = name;
            this.request = args.request;
            this.limit = limit;
        }

        /** Needs a world to start, and ends when the player leaves it. */
        boolean world() { return true; }

        /** Refuses to start over a screen, and ends when one opens. */
        boolean screenless() { return true; }

        /** Works in menus, so a pause menu that focus loss opened may be what it means to use. */
        boolean menus() { return false; }

        /** Whether a screen opening now is the expected result rather than an interruption. */
        boolean opensScreens() { return false; }

        /** Keeps running after the call that started it returns. The progress tool reports on it. */
        boolean background() { return false; }

        /** Validates and prepares. A failure here means nothing happened. */
        void begin(Minecraft game) throws Failure { }

        abstract void step(Minecraft game) throws Failure;

        void release(Minecraft game) { }

        /** Adds action-specific fields to every outcome. */
        void report(Minecraft game, JsonObject out) { }

        void complete(Minecraft game, String status, String reason) {
            if (!done.isDone()) done.complete(describe(game, status, reason));
        }

        JsonObject describe(Minecraft game, String status, String reason) {
            JsonObject out = new JsonObject();
            out.addProperty("status", status);
            if (reason != null) out.addProperty("reason", reason);
            report(game, out);
            out.addProperty("ticks", ticks);
            return out;
        }
    }

    static void where(Minecraft game, JsonObject out) {
        if (game.player == null) return;
        out.add("position", Observe.position(game.player));
        out.addProperty("health", Observe.round(game.player.getHealth()));
    }

    private static void screen(Minecraft game, JsonObject out) {
        Screen screen = ClientApi.screen(game);
        out.addProperty("in_world", game.level != null && game.player != null);
        out.addProperty("screen", screen == null ? null : Observe.screenName(screen));
        if (screen != null) out.addProperty("title", screen.getTitle().getString());
    }

    // World actions

    static final class Look extends Action {
        private final BlockPos block;
        private float yaw, pitch;

        Look(Args a) throws Failure {
            super("look_at", a, 20);
            if (a.has("yaw") || a.has("pitch")) {
                yaw = (float)a.number("yaw");
                pitch = (float)a.number("pitch", 0, -90, 90);
                block = null;
            } else {
                block = new BlockPos((int)Math.floor(a.number("x")), (int)Math.floor(a.number("y")), (int)Math.floor(a.number("z")));
            }
        }

        @Override
        void begin(Minecraft game) {
            if (block != null) {
                float[] r = Observe.aim(game, block);
                yaw = r[0];
                pitch = r[1];
            }
            ClientApi.face(game.player, yaw, pitch);
        }

        @Override
        void step(Minecraft game) {
            // The turn reaches the server during the next tick, and the crosshair follows it.
            if (ticks >= 2) complete(game, "done", null);
        }

        @Override
        void report(Minecraft game, JsonObject out) {
            where(game, out);
            out.add("rotation", Observe.rotation(game.player));
            out.add("target", Observe.target(game));
        }
    }

    static final class Walk extends Action {
        private final double x, z, tolerance;
        private final Double y;
        private final boolean sprint;
        private double best = Double.MAX_VALUE;
        private int progress, arrived = -1;

        Walk(Args a) throws Failure {
            super("walk_to", a, (int)Math.round(a.number("timeout_seconds", 20, 1, 45) * 20));
            x = a.number("x");
            z = a.number("z");
            y = a.has("y") ? a.number("y") : null;
            sprint = a.bool("sprint", false);
            tolerance = a.number("tolerance", 0.5, 0.3, 8);
        }

        @Override
        void begin(Minecraft game) throws Failure {
            double d = distance(game.player);
            if (d > 256) throw new Failure("The target is " + Math.round(d) + " blocks away. Walk in legs of 256 blocks or less.");
        }

        private double distance(Player p) {
            return Math.hypot(x - p.getX(), z - p.getZ());
        }

        @Override
        void step(Minecraft game) {
            Player p = game.player;
            double d = distance(p);
            if (arrived >= 0 || d <= tolerance) {
                // Coast to a stop and land before reporting arrival.
                if (arrived < 0) arrived = ticks;
                release(game);
                boolean grounded = p.isInWater() || (p.verticalCollision && p.getDeltaMovement().y <= 0);
                if (grounded || ticks - arrived > 20) complete(game, "arrived", null);
                return;
            }
            if (d < best - 0.3) {
                best = d;
                progress = ticks;
            } else if (ticks - progress > 40) {
                complete(game, "stuck", "No progress for 2 seconds. Something is in the way: check get_blocks "
                        + "or a screenshot and walk around it.");
                return;
            }
            float yaw = (float)Math.toDegrees(Math.atan2(-(x - p.getX()), z - p.getZ()));
            ClientApi.face(p, yaw, ClientApi.pitch(p));
            game.options.keyUp.setDown(true);
            game.options.keyJump.setDown(p.horizontalCollision || p.isInWater());
            if (sprint && d > 2) p.setSprinting(true);
        }

        @Override
        void report(Minecraft game, JsonObject out) {
            where(game, out);
            if (game.player == null) return;
            out.addProperty("distance_remaining", Observe.round(distance(game.player)));
            if (y != null && Math.abs(y - game.player.getY()) > 1.5)
                out.addProperty("height_difference", Math.round(y - game.player.getY()));
        }

        @Override
        void release(Minecraft game) {
            game.options.keyUp.setDown(false);
            game.options.keyJump.setDown(false);
            if (game.player != null) game.player.setSprinting(false);
        }
    }

    static final class Use extends Action {
        private static long lastUse = -100;
        private final BlockPos pos;
        private final int hold;
        private int pressed = -1;
        private JsonObject before;

        Use(Args a) throws Failure {
            super("use", a, 200);
            boolean any = a.has("x") || a.has("y") || a.has("z");
            if (any && !(a.has("x") && a.has("y") && a.has("z"))) throw new Failure("Give all of x, y and z, or none");
            pos = any ? new BlockPos(a.integer("x", 0, -30_000_000, 30_000_000),
                    a.integer("y", 0, -2048, 2048), a.integer("z", 0, -30_000_000, 30_000_000)) : null;
            hold = a.integer("hold_ticks", 1, 1, 100);
        }

        @Override
        void begin(Minecraft game) {
            if (pos == null) return;
            float[] r = Observe.aim(game, pos);
            ClientApi.face(game.player, r[0], r[1]);
        }

        @Override
        void step(Minecraft game) throws Failure {
            if (pressed < 0) {
                if (pos != null && ticks < 2) return; // Let the server and crosshair catch up with the turn.
                if (pos != null && !Observe.aimedAt(game, pos)) {
                    double d = Math.sqrt(game.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
                    throw new Failure("Can't reach block " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + ", "
                            + Observe.round(d) + " blocks away. The crosshair is on " + Observe.describe(Observe.target(game))
                            + ". Move closer or clear the line of sight.");
                }
                if (Control.clock() - lastUse < 5) return; // The game ignores right clicks for 4 ticks after one.
                before = snapshot(game);
                pressed = ticks;
            }
            int held = ticks - pressed;
            // Press again every tick: the game's own keyboard poll can clear a held key.
            game.options.keyUse.setDown(held < hold);
            if (held == hold) lastUse = Control.clock();
            if (held >= hold + 2) complete(game, "done", null);
        }

        @Override
        boolean opensScreens() { return pressed >= 0; }

        @Override
        void report(Minecraft game, JsonObject out) {
            where(game, out);
            if (before != null) out.add("before", before);
            if (game.player != null) out.add("after", snapshot(game));
        }

        private JsonObject snapshot(Minecraft game) {
            JsonObject s = new JsonObject();
            s.add("held", Observe.item(game.player.getMainHandItem()));
            if (pos != null) s.addProperty("block", Observe.block(game, pos));
            s.add("target", Observe.target(game));
            Screen screen = ClientApi.screen(game);
            if (screen != null) s.addProperty("screen", Observe.screenName(screen));
            return s;
        }

        @Override
        void release(Minecraft game) {
            if (!game.options.keyUse.isDown()) return;
            game.options.keyUse.setDown(false);
            lastUse = Control.clock();
        }
    }

    static final class Scan extends Action {
        private final String query;

        Scan(Args a) throws Failure {
            super("scan_blocks", a, 100);
            String q = a.string("query").trim();
            String group = null;
            for (String g : Sweep.GROUPS.keySet()) if (g.equalsIgnoreCase(q.replace("#", ""))) group = g;
            if (group != null) query = group;
            else if (q.matches("[a-z0-9_.-]+(:[a-z0-9_./-]+)?")) query = q.contains(":") ? q : "minecraft:" + q;
            else throw new Failure("query must be one of " + Sweep.GROUPS.keySet() + " or a block ID like minecraft:chest");
        }

        @Override
        boolean screenless() { return false; }

        @Override
        void begin(Minecraft game) {
            FieldTools.scan.select(query);
        }

        @Override
        void step(Minecraft game) {
            if (FieldTools.scan.ready && query.equals(FieldTools.scan.label)) complete(game, "done", null);
        }

        @Override
        void report(Minecraft game, JsonObject out) {
            out.addProperty("query", query);
            out.addProperty("complete", FieldTools.scan.ready);
            if (FieldTools.scan.hits.size() >= Sweep.LIMIT)
                out.addProperty("note", "Results are capped at " + Sweep.LIMIT + ". Search for a single block ID to narrow them.");
            JsonArray hits = new JsonArray();
            Player p = game.player;
            if (p != null && query.equals(FieldTools.scan.label)) {
                for (Sweep.Hit h : FieldTools.scan.hits) {
                    JsonObject hit = new JsonObject();
                    hit.addProperty("id", h.id);
                    hit.addProperty("x", h.x);
                    hit.addProperty("y", h.y);
                    hit.addProperty("z", h.z);
                    hit.addProperty("distance", Observe.round(h.distance(p.getX(), p.getY(), p.getZ())));
                    hits.add(hit);
                }
            }
            out.add("hits", hits);
        }
    }

    // Input

    /** One step of the input tool, checked when the call arrives and run tick by tick. */
    private static final class Step {
        static final List<String> KINDS = Arrays.asList("key", "key_down", "key_up", "type", "click",
                "mouse_down", "mouse_up", "move", "scroll", "turn", "look", "wait");
        final String kind;
        String keyName, text;
        Key key;
        double[] at;
        double amount;
        int hold = 1, count = 1, wait;

        Step(int index, JsonElement e) throws Failure {
            String where = "Step " + index;
            if (!e.isJsonObject()) throw new Failure(where + " must be an object such as {\"key\": \"e\"}");
            JsonObject o = e.getAsJsonObject();
            String found = null;
            for (String k : KINDS) {
                if (!o.has(k)) continue;
                if (found != null) throw new Failure(where + " has both " + found + " and " + k + ". Give one action per step.");
                found = k;
            }
            if (found == null) throw new Failure(where + " needs one of " + String.join(", ", KINDS));
            kind = found;
            List<String> extra = kind.equals("key") ? Arrays.asList("hold_ticks")
                    : kind.equals("click") ? Arrays.asList("button", "count")
                    : kind.equals("mouse_down") || kind.equals("mouse_up") || kind.equals("scroll") ? Arrays.asList("at")
                    : Arrays.<String>asList();
            for (Map.Entry<String, JsonElement> k : o.entrySet()) {
                if (!k.getKey().equals(kind) && !extra.contains(k.getKey()))
                    throw new Failure(where + ": " + kind + " doesn't take " + k.getKey());
            }
            JsonElement v = o.get(kind);
            switch (kind) {
                case "key":
                    hold = whole(o.get("hold_ticks"), 1, 1, 200, where + " hold_ticks");
                    keyName = text(v, where);
                    break;
                case "key_down":
                case "key_up":
                    keyName = text(v, where);
                    break;
                case "type":
                    text = text(v, where);
                    if (text.isEmpty() || text.length() > 1000) throw new Failure(where + ": type 1 to 1000 characters");
                    break;
                case "click":
                    at = pair(v, where + " click");
                    key = new Key(true, Keys.button(o.has("button") ? text(o.get("button"), where + " button") : "left"));
                    count = whole(o.get("count"), 1, 1, 3, where + " count");
                    break;
                case "mouse_down":
                case "mouse_up":
                    key = new Key(true, Keys.button(text(v, where)));
                    at = o.has("at") ? pair(o.get("at"), where + " at") : null;
                    break;
                case "move":
                    at = pair(v, where + " move");
                    break;
                case "scroll":
                    amount = number(v, where + " scroll", -50, 50);
                    at = o.has("at") ? pair(o.get("at"), where + " at") : null;
                    break;
                case "turn":
                    at = pair(v, where + " turn");
                    break;
                case "look":
                    at = pair(v, where + " look");
                    if (Math.abs(at[1]) > 90) throw new Failure(where + ": look pitch must be between -90 and 90");
                    break;
                default:
                    wait = whole(v, 0, 1, 200, where + " wait");
            }
        }

        int ticks() {
            return kind.equals("key") ? hold : kind.equals("wait") ? wait : 0;
        }

        private static String text(JsonElement e, String where) throws Failure {
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new Failure(where + " needs a string");
            return e.getAsString();
        }

        private static double number(JsonElement e, String where, double min, double max) throws Failure {
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw new Failure(where + " must be a number");
            double d = e.getAsDouble();
            if (!(d >= min && d <= max)) throw new Failure(where + " must be between " + min + " and " + max);
            return d;
        }

        private static int whole(JsonElement e, int fallback, int min, int max, String where) throws Failure {
            if (e == null) return fallback;
            double d = number(e, where, min, max);
            if (d != Math.rint(d)) throw new Failure(where + " must be a whole number");
            return (int)d;
        }

        private static double[] pair(JsonElement e, String where) throws Failure {
            if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 2) throw new Failure(where + " must be [x, y]");
            JsonArray a = e.getAsJsonArray();
            return new double[] {number(a.get(0), where, -1e6, 1e6), number(a.get(1), where, -1e6, 1e6)};
        }
    }

    static final class Input extends Action {
        private final List<Step> steps;
        private int next, resume;
        private Key holding;
        private Object chat;

        Input(Args a) throws Failure {
            this(a, parse(a.array("steps")));
        }

        private Input(Args a, List<Step> steps) {
            super("input", a, total(steps) + 40);
            this.steps = steps;
        }

        private static List<Step> parse(JsonArray raw) throws Failure {
            if (raw.size() == 0 || raw.size() > 200) throw new Failure("steps must have 1 to 200 entries");
            List<Step> steps = new ArrayList<>();
            for (int i = 0; i < raw.size(); i++) steps.add(new Step(i, raw.get(i)));
            if (total(steps) > 900) throw new Failure("The steps take " + total(steps) + " ticks. Keep one call under 900 (45 seconds).");
            return steps;
        }

        private static int total(List<Step> steps) {
            int sum = 0;
            for (Step s : steps) sum += s.ticks();
            return sum;
        }

        @Override
        boolean menus() { return true; }

        @Override
        boolean world() { return false; }

        @Override
        boolean screenless() { return false; }

        @Override
        void begin(Minecraft game) throws Failure {
            for (int i = 0; i < steps.size(); i++) {
                Step s = steps.get(i);
                if (s.keyName == null) continue;
                try {
                    s.key = Keys.resolve(game, s.keyName);
                } catch (Failure ex) {
                    throw new Failure("Step " + i + ": " + ex.getMessage());
                }
            }
            chat = Observe.chatMark(game);
        }

        @Override
        void step(Minecraft game) {
            if (ticks < resume) return;
            if (holding != null) {
                Control.press(game, holding, false);
                holding = null;
            }
            while (next < steps.size()) {
                Step s = steps.get(next);
                String problem = run(game, s);
                if (problem != null) {
                    complete(game, "stopped", "Step " + next + " (" + s.kind + "): " + problem);
                    return;
                }
                next++;
                if (s.ticks() > 0) {
                    resume = ticks + s.ticks();
                    return;
                }
            }
            complete(game, "done", null);
        }

        /** Runs one step and returns why it can't run, or null. */
        private String run(Minecraft game, Step s) {
            boolean screen = ClientApi.screen(game) != null;
            switch (s.kind) {
                case "key":
                    Control.press(game, s.key, true);
                    holding = s.key;
                    return null;
                case "key_down":
                case "key_up":
                    Control.press(game, s.key, s.kind.equals("key_down"));
                    return null;
                case "type":
                    if (!screen) return "No screen is open to type into. Open chat with key.chat first.";
                    Control.type(game, s.text);
                    return null;
                case "click":
                    if (!screen) return NO_SCREEN;
                    Control.move(game, s.at[0], s.at[1]);
                    for (int i = 0; i < s.count; i++) {
                        Control.press(game, s.key, true);
                        Control.press(game, s.key, false);
                    }
                    return null;
                case "mouse_down":
                case "mouse_up":
                case "move":
                    if (s.at != null && !screen) return NO_SCREEN;
                    if (s.at != null) Control.move(game, s.at[0], s.at[1]);
                    if (s.key != null) Control.press(game, s.key, s.kind.equals("mouse_down"));
                    return null;
                case "scroll":
                    if (s.at != null && !screen) return NO_SCREEN;
                    if (s.at != null) Control.move(game, s.at[0], s.at[1]);
                    Control.scroll(game, s.amount);
                    return null;
                case "turn":
                case "look":
                    if (game.player == null) return "No world is open";
                    double yaw = s.at[0], pitch = s.at[1];
                    if (s.kind.equals("turn")) {
                        yaw += ClientApi.yaw(game.player);
                        pitch = Math.max(-90, Math.min(90, pitch + ClientApi.pitch(game.player)));
                    }
                    ClientApi.face(game.player, (float)yaw, (float)pitch);
                    return null;
                default:
                    return null;
            }
        }

        @Override
        void release(Minecraft game) {
            holding = null;
            Control.releaseKeys(game);
        }

        @Override
        void report(Minecraft game, JsonObject out) {
            out.addProperty("steps_done", next);
            screen(game, out);
            where(game, out);
            JsonArray lines = Observe.chatSince(game, chat);
            if (lines.size() > 0) out.add("new_chat", lines);
        }
    }

    // Verified shortcuts

    static final class Click extends Action {
        private final Integer element, slot;
        private final String label;
        private final Key button;
        private final boolean shift;
        private Screen screen;
        private double x, y;
        private JsonObject clicked, before;

        Click(Args a) throws Failure {
            super("click", a, 20);
            int given = (a.has("element") ? 1 : 0) + (a.has("label") ? 1 : 0) + (a.has("slot") ? 1 : 0);
            if (given != 1) throw new Failure("Give exactly one of element, label or slot");
            element = a.has("element") ? a.integer("element", 0, 0, 10_000) : null;
            slot = a.has("slot") ? a.integer("slot", 0, 0, 10_000) : null;
            label = a.has("label") ? a.string("label").trim() : null;
            button = new Key(true, Keys.button(a.string("button", "left")));
            shift = a.bool("shift", false);
        }

        @Override
        boolean menus() { return true; }

        @Override
        boolean world() { return false; }

        @Override
        boolean screenless() { return false; }

        @Override
        void begin(Minecraft game) throws Failure {
            screen = ClientApi.screen(game);
            if (screen == null) throw new Failure("No screen is open. Open one with input, such as key.inventory, or use the world tools.");
            clicked = new JsonObject();
            if (slot != null) {
                if (!(screen instanceof AbstractContainerScreen))
                    throw new Failure("The " + Observe.screenName(screen) + " screen has no slots. Use element or label.");
                AbstractContainerScreen<?> container = (AbstractContainerScreen<?>)screen;
                List<Slot> slots = container.getMenu().slots;
                if (slot >= slots.size() || !slots.get(slot).isActive())
                    throw new Failure("Slot " + slot + " isn't on this screen. get_screen lists the slots.");
                Slot s = slots.get(slot);
                ContainerScreenAccess at = (ContainerScreenAccess)container;
                x = at.asymptotic$left() + s.x + 8;
                y = at.asymptotic$top() + s.y + 8;
                clicked.addProperty("slot", slot);
                before = slotState(game, container);
                return;
            }
            List<Element> elements = Observe.elements(game, screen, new int[1]);
            Element e;
            if (element != null) {
                if (element >= elements.size())
                    throw new Failure("There is no element " + element + "; the screen has " + elements.size() + ". Call get_screen again.");
                e = elements.get(element);
                clicked.addProperty("element", element);
            } else {
                e = byLabel(elements);
            }
            if (!e.active) throw new Failure("\"" + e.label + "\" is disabled");
            x = e.x;
            y = e.y;
            clicked.addProperty("type", e.type);
            clicked.addProperty("label", e.label);
        }

        private Element byLabel(List<Element> elements) throws Failure {
            String want = label.toLowerCase(Locale.ROOT);
            List<Integer> exact = new ArrayList<>(), partial = new ArrayList<>();
            for (int i = 0; i < elements.size(); i++) {
                String have = elements.get(i).label;
                if (have == null) continue;
                have = have.toLowerCase(Locale.ROOT);
                if (have.equals(want)) exact.add(i);
                else if (have.contains(want)) partial.add(i);
            }
            List<Integer> found = exact.isEmpty() ? partial : exact;
            if (found.isEmpty()) throw new Failure("Nothing on the " + Observe.screenName(screen) + " screen is labeled \"" + label
                    + "\". get_screen lists the elements, and a screenshot shows unlabeled ones.");
            if (found.size() > 1) throw new Failure("\"" + label + "\" matches elements " + found + ". Click one by element.");
            clicked.addProperty("element", found.get(0));
            return elements.get(found.get(0));
        }

        @Override
        void step(Minecraft game) {
            if (ticks == 1) {
                if (ClientApi.screen(game) != screen) {
                    complete(game, "interrupted", "The screen changed before the click");
                    return;
                }
                Key shiftKey = new Key(false, Keys.SHIFT);
                if (shift) Control.press(game, shiftKey, true);
                Control.move(game, x, y);
                Control.press(game, button, true);
                Control.press(game, button, false);
                if (shift) Control.press(game, shiftKey, false);
            } else if (ticks >= 3) {
                complete(game, "done", null);
            }
        }

        @Override
        void release(Minecraft game) {
            Control.releaseKeys(game);
        }

        @Override
        void report(Minecraft game, JsonObject out) {
            out.add("clicked", clicked);
            if (before != null) {
                out.add("before", before);
                Screen now = ClientApi.screen(game);
                if (now == screen) out.add("after", slotState(game, (AbstractContainerScreen<?>)screen));
            }
            screen(game, out);
        }

        private JsonObject slotState(Minecraft game, AbstractContainerScreen<?> container) {
            AbstractContainerMenu menu = container.getMenu();
            JsonObject o = new JsonObject();
            o.add("slot_item", Observe.item(menu.slots.get(slot).getItem()));
            o.add("carried", game.player == null ? null : Observe.item(ClientApi.carried(game.player, menu)));
            return o;
        }
    }

    static final class Chat extends Action {
        private final String message;
        private Key open;
        private Object mark;
        private int sent = -1, heard = -1, seen;

        Chat(Args a) throws Failure {
            super("chat", a, 120);
            message = a.string("message");
            if (message.isEmpty() || message.length() > 256) throw new Failure("message must be 1 to 256 characters");
            for (int i = 0; i < message.length(); i++) {
                char c = message.charAt(i);
                if (c < ' ' || c == 127 || c == '\u00a7') throw new Failure("message can't contain line breaks, control characters or \u00a7");
            }
        }

        @Override
        boolean screenless() { return false; }

        @Override
        void begin(Minecraft game) throws Failure {
            Screen screen = ClientApi.screen(game);
            if (screen != null && !(screen instanceof ChatScreen))
                throw new Failure("The " + Observe.screenName(screen) + " screen is open. Close it first, for example with input key escape.");
            open = Keys.resolve(game, "key.chat");
            mark = Observe.chatMark(game);
        }

        @Override
        void step(Minecraft game) {
            if (sent >= 0) {
                int count = Observe.chatSince(game, mark).size();
                if (count > seen) {
                    seen = count;
                    heard = ticks;
                }
                // Wait for replies to settle, or up to 2 seconds for a command that prints nothing.
                if ((heard >= 0 && ticks - heard >= 5) || ticks - sent >= 40) complete(game, "done", null);
                return;
            }
            if (!(ClientApi.screen(game) instanceof ChatScreen)) {
                // The chat key opens the screen during the next tick.
                if (ticks == 1) Control.press(game, open, true);
                else Control.releaseKeys(game);
                if (ticks >= 10) complete(game, "stopped", "The chat screen didn't open");
                return;
            }
            Control.releaseKeys(game);
            Control.type(game, message);
            Key enter = new Key(false, Keys.ENTER);
            Control.press(game, enter, true);
            Control.press(game, enter, false);
            sent = ticks;
        }

        @Override
        void release(Minecraft game) {
            Control.releaseKeys(game);
        }

        @Override
        void report(Minecraft game, JsonObject out) {
            out.addProperty("sent", sent >= 0);
            out.add("new_chat", Observe.chatSince(game, mark));
            screen(game, out);
        }
    }
}
