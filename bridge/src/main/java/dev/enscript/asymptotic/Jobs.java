package dev.enscript.asymptotic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.enscript.asymptotic.Actions.Action;
import dev.enscript.asymptotic.Mcp.Args;
import dev.enscript.asymptotic.Mcp.Failure;
import dev.enscript.asymptotic.Nav.Cell;
import dev.enscript.asymptotic.Nav.Goal;
import dev.enscript.asymptotic.Nav.Kind;
import dev.enscript.asymptotic.Nav.Node;
import dev.enscript.asymptotic.Nav.Search;
import dev.enscript.asymptotic.Nav.Task;
import dev.enscript.asymptotic.Worker.Result;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Long actions that plan their own movement. They keep running after the call that started them returns. */
final class Jobs {
    private static final int MAX_BLOCKS = 4096, BUDGET = 2500;

    private Jobs() { }

    private abstract static class Job extends Action {
        final Worker worker = new Worker();
        private Search search;
        private boolean walking;
        private int lost, falling;

        Job(String name, Args a, int limit) { super(name, a, limit); }

        @Override
        boolean background() { return true; }

        @Override
        void release(Minecraft game) { worker.rest(game); }

        /** Finds a route and walks it, replanning when something gets in the way. A reason means it gave up. */
        Result travel(Minecraft game, Goal goal, boolean sprint, String[] reason) {
            if (walking) {
                Result r = worker.walk(game, sprint);
                if (r == Result.BUSY) return r;
                walking = false;
                worker.rest(game);
                if (r == Result.FAILED && ++lost > 8) {
                    reason[0] = "Kept getting pushed off the route or blocked";
                    return Result.FAILED;
                }
            }
            if (search == null) {
                Terrain terrain = new Terrain(game);
                Player p = game.player;
                Node here = Nav.standing(terrain, p.getX(), p.getY(), p.getZ());
                if (here == null) {
                    if (++falling < 60) return Result.BUSY;
                    reason[0] = "The player isn't standing on anything";
                    return Result.FAILED;
                }
                falling = 0;
                if (goal.done(here.x, here.y, here.z)) return Result.DONE;
                search = new Search(terrain, here, goal, 60_000, null);
            }
            if (!search.run(BUDGET)) return Result.BUSY;
            Search done = search;
            search = null;
            Node to = done.found;
            // A far goal can lie past the loaded chunks. Get as close as possible, then look again.
            if (to == null && (done.sawUnloaded || done.closed.size() >= 60_000) && done.nearest != null && done.nearest.cost > 4) to = done.nearest;
            if (to == null) {
                Node n = done.nearest;
                reason[0] = "No walkable route. The closest reachable spot is " + (n == null ? "here" : n.x + " " + n.y + " " + n.z);
                return Result.FAILED;
            }
            worker.follow(to.path());
            walking = true;
            return Result.BUSY;
        }
    }

    static final class Go extends Job {
        private final int x, z, range;
        private final Integer y;
        private final boolean sprint;
        private final String[] reason = new String[1];

        Go(Args a) throws Failure {
            super("go_to", a, 20 * 60 * 15);
            a.number("x");
            a.number("z");
            x = (int)Math.floor(a.number("x"));
            z = (int)Math.floor(a.number("z"));
            y = a.has("y") ? (int)Math.floor(a.number("y")) : null;
            range = a.integer("range", 0, 0, 32);
            sprint = a.bool("sprint", true);
        }

        private final Goal goal = new Goal() {
            @Override
            public boolean done(int a, int b, int c) {
                return Math.hypot(a - x, c - z) <= range && (y == null || Math.abs(b - y) <= range);
            }

            @Override
            public double left(int a, int b, int c) {
                return Math.max(0, Math.hypot(a - x, c - z) - range);
            }
        };

        @Override
        void step(Minecraft game) {
            boolean run = sprint && game.player.getFoodData().getFoodLevel() > 6;
            Result r = travel(game, goal, run, reason);
            if (r == Result.DONE) complete(game, "arrived", null);
            if (r == Result.FAILED) complete(game, "stuck", reason[0]);
        }

        @Override
        void report(Minecraft game, JsonObject out) {
            Actions.where(game, out);
            if (game.player == null) return;
            out.addProperty("distance_remaining", Observe.round(Math.hypot(x + 0.5 - game.player.getX(), z + 0.5 - game.player.getZ())));
        }
    }

    // Building

    /** The blocks a build call asks for. Air means the cell must be empty. */
    static final class Layout {
        final Map<Long, String> cells = new LinkedHashMap<>();
        final int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        final int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};

        Layout(Args a) throws Failure {
            int[] origin = a.has("origin") ? xyz(a.array("origin"), "origin") : new int[3];
            JsonArray ops = a.array("ops");
            if (ops.size() == 0) throw new Failure("ops is empty");
            for (int i = 0; i < ops.size(); i++) {
                String where = "Op " + i;
                if (!ops.get(i).isJsonObject()) throw new Failure(where + " must be an object");
                JsonObject o = ops.get(i).getAsJsonObject();
                for (Map.Entry<String, JsonElement> e : o.entrySet())
                    if (!"box at layers key block shape".contains(e.getKey())) throw new Failure(where + " doesn't take " + e.getKey());
                if ((o.has("box") ? 1 : 0) + (o.has("layers") ? 1 : 0) + (o.has("at") && !o.has("layers") ? 1 : 0) != 1)
                    throw new Failure(where + " needs one of box, at or layers");
                if (o.has("layers")) layers(o, origin, where);
                else if (o.has("box")) box(o, origin, where);
                else for (JsonElement e : list(o.get("at"), where + " at")) put(origin, xyz(list(e, where + " at"), where + " at"), id(o.get("block"), where));
            }
            for (long k : cells.keySet()) {
                int[] c = {Nav.x(k), Nav.y(k), Nav.z(k)};
                for (int i = 0; i < 3; i++) {
                    min[i] = Math.min(min[i], c[i]);
                    max[i] = Math.max(max[i], c[i]);
                }
            }
            if (cells.isEmpty()) throw new Failure("The layout has no blocks");
            if (max[0] - min[0] > 128 || max[2] - min[2] > 128) throw new Failure("The layout is over 128 blocks wide. Build it in parts.");
        }

        private void put(int[] origin, int[] c, String id) throws Failure {
            long k = Nav.key(origin[0] + c[0], origin[1] + c[1], origin[2] + c[2]);
            cells.remove(k);
            cells.put(k, id);
            if (cells.size() > MAX_BLOCKS) throw new Failure("The layout has over " + MAX_BLOCKS + " blocks. Build it in parts.");
        }

        private void box(JsonObject o, int[] origin, String where) throws Failure {
            JsonArray corners = list(o.get("box"), where + " box");
            if (corners.size() != 2) throw new Failure(where + " box must be two corners");
            int[] a = xyz(list(corners.get(0), where), where), b = xyz(list(corners.get(1), where), where);
            String id = id(o.get("block"), where), shape = o.has("shape") ? o.get("shape").getAsString() : "solid";
            if (!shape.equals("solid") && !shape.equals("hollow") && !shape.equals("walls"))
                throw new Failure(where + " shape must be solid, hollow or walls");
            long volume = 1;
            for (int i = 0; i < 3; i++) volume *= Math.abs((long)a[i] - b[i]) + 1;
            if (volume > 200_000) throw new Failure(where + " is too big");
            for (int x = Math.min(a[0], b[0]); x <= Math.max(a[0], b[0]); x++) {
                for (int y = Math.min(a[1], b[1]); y <= Math.max(a[1], b[1]); y++) {
                    for (int z = Math.min(a[2], b[2]); z <= Math.max(a[2], b[2]); z++) {
                        boolean side = x == a[0] || x == b[0] || z == a[2] || z == b[2];
                        if (shape.equals("solid") || side || (shape.equals("hollow") && (y == a[1] || y == b[1])))
                            put(origin, new int[] {x, y, z}, id);
                    }
                }
            }
        }

        private void layers(JsonObject o, int[] origin, String where) throws Failure {
            int[] from = o.has("at") ? xyz(list(o.get("at"), where + " at"), where + " at") : new int[3];
            if (!o.has("key") || !o.get("key").isJsonObject()) throw new Failure(where + " needs a key mapping characters to blocks");
            JsonObject key = o.get("key").getAsJsonObject();
            JsonArray layers = list(o.get("layers"), where + " layers");
            for (int y = 0; y < layers.size(); y++) {
                JsonArray rows = list(layers.get(y), where + " layer " + y);
                for (int z = 0; z < rows.size(); z++) {
                    String row = rows.get(z).getAsString();
                    for (int x = 0; x < row.length(); x++) {
                        String c = row.substring(x, x + 1);
                        if (c.equals(" ") || (c.equals(".") && !key.has("."))) continue;
                        if (!key.has(c)) throw new Failure(where + " uses \"" + c + "\", which isn't in its key");
                        put(origin, new int[] {from[0] + x, from[1] + y, from[2] + z}, id(key.get(c), where));
                    }
                }
            }
        }

        private static JsonArray list(JsonElement e, String where) throws Failure {
            if (e == null || !e.isJsonArray()) throw new Failure(where + " must be an array");
            return e.getAsJsonArray();
        }

        private static int[] xyz(JsonArray a, String where) throws Failure {
            if (a.size() != 3) throw new Failure(where + " must be [x, y, z]");
            int[] out = new int[3];
            for (int i = 0; i < 3; i++) {
                JsonElement e = a.get(i);
                if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber() || e.getAsDouble() != Math.rint(e.getAsDouble())
                        || Math.abs(e.getAsDouble()) > 3.0e7) throw new Failure(where + " must hold whole numbers");
                out[i] = (int)e.getAsDouble();
            }
            return out;
        }

        private static String id(JsonElement e, String where) throws Failure {
            String id = e != null && e.isJsonPrimitive() ? e.getAsString().trim() : "";
            if (id.contains("[")) throw new Failure(where + ": block states such as " + id + " aren't supported yet. Give a plain ID");
            if (!id.matches("[a-z0-9_.-]+(:[a-z0-9_./-]+)?")) throw new Failure(where + " needs a block ID such as minecraft:stone");
            return id.contains(":") ? id : "minecraft:" + id;
        }
    }

    static final class Build extends Job {
        private static final String[] SCAFFOLDS = {"dirt", "cobblestone", "netherrack", "cobbled_deepslate", "stone",
                "oak_planks", "spruce_planks", "birch_planks", "jungle_planks", "acacia_planks", "dark_oak_planks"};
        private final Layout layout;
        private final boolean clear;
        private final String wantedScaffold;
        private final int[] bounds;
        private final Set<Long> skipped = new HashSet<>();
        private final Map<Long, Integer> failures = new HashMap<>();
        /** Temporary blocks underfoot, top first. */
        private final Deque<Long> scaffolds = new ArrayDeque<>();
        private final String[] reason = new String[1];
        private String scaffold;
        private Task task;
        private boolean near, walking, descending, progressed;
        private int placed, broken, lost, footing, raised;

        Build(Args a) throws Failure {
            super("build", a, 20 * 60 * 60);
            layout = new Layout(a);
            clear = a.bool("clear", false);
            wantedScaffold = a.has("scaffold") ? Layout.id(a.raw("scaffold"), "scaffold") : null;
            int[] lo = layout.min, hi = layout.max;
            bounds = new int[] {lo[0] - 8, lo[1] - 8, lo[2] - 8, hi[0] + 8, hi[1] + 8, hi[2] + 8};
        }

        /** What is left to do: cells to empty, cells to fill, and wrong blocks we may not remove. */
        private void diff(Minecraft game, Set<Long> breaks, Set<Long> places, Set<Long> conflicts) {
            Terrain t = new Terrain(game);
            for (Map.Entry<Long, String> e : layout.cells.entrySet()) {
                long k = e.getKey();
                if (skipped.contains(k)) continue;
                Cell c = t.at(Nav.x(k), Nav.y(k), Nav.z(k));
                boolean air = e.getValue().equals("minecraft:air");
                if (!c.loaded) {
                    if (!air) places.add(k);
                } else if (air ? c.clear : Worker.matches(game, k, e.getValue())) {
                    continue;
                } else if (!air && c.clear) {
                    places.add(k);
                } else if (c.open || clear) {
                    breaks.add(k);
                } else {
                    conflicts.add(k);
                }
            }
        }

        private Map<String, Integer> needed(Set<Long> cells) {
            Map<String, Integer> out = new TreeMap<>();
            for (long k : cells) if (!layout.cells.get(k).equals("minecraft:air")) out.merge(layout.cells.get(k), 1, Integer::sum);
            return out;
        }

        /** What a build would need, without doing anything. */
        JsonObject plan(Minecraft game) {
            Set<Long> breaks = new HashSet<>(), places = new HashSet<>(), conflicts = new HashSet<>();
            diff(game, breaks, places, conflicts);
            Set<Long> fill = new HashSet<>(places);
            fill.addAll(breaks);
            JsonObject out = new JsonObject(), need = new JsonObject(), missing = new JsonObject();
            for (Map.Entry<String, Integer> e : needed(fill).entrySet()) {
                need.addProperty(e.getKey(), e.getValue());
                int have = Worker.count(game, e.getKey());
                if (have < e.getValue()) missing.addProperty(e.getKey(), e.getValue() - have);
            }
            out.addProperty("cells", layout.cells.size());
            out.addProperty("already_right", layout.cells.size() - fill.size() - conflicts.size());
            out.addProperty("to_break", breaks.size());
            out.add("needed", need);
            out.add("missing", missing);
            out.add("conflicts", positions(game, conflicts));
            return out;
        }

        private static JsonArray positions(Minecraft game, Iterable<Long> cells) {
            JsonArray out = new JsonArray();
            for (long k : cells) {
                if (out.size() == 20) break;
                out.add(new JsonPrimitive(Nav.x(k) + " " + Nav.y(k) + " " + Nav.z(k)
                        + (game.level == null ? "" : " " + Observe.block(game, Worker.pos(k)))));
            }
            return out;
        }

        @Override
        void begin(Minecraft game) throws Failure {
            JsonObject plan = plan(game);
            if (plan.getAsJsonArray("conflicts").size() > 0)
                throw new Failure("Other blocks are in the way: " + plan.get("conflicts") + ". Set clear to true to remove them.");
            if (!plan.getAsJsonObject("missing").entrySet().isEmpty())
                throw new Failure("Missing materials: " + plan.get("missing"));
        }

        /** A block to stand on that the layout doesn't need, or null. */
        private String spare(Minecraft game, Map<String, Integer> needed, int count) {
            if (wantedScaffold != null) return Worker.count(game, wantedScaffold) - needed.getOrDefault(wantedScaffold, 0) >= count ? wantedScaffold : null;
            for (String s : SCAFFOLDS) {
                String id = "minecraft:" + s;
                if (Worker.count(game, id) - needed.getOrDefault(id, 0) >= count) return id;
            }
            return null;
        }

        @Override
        void step(Minecraft game) throws Failure {
            if (!near) {
                Goal goal = new Goal() {
                    @Override
                    public boolean done(int x, int y, int z) { return left(x, y, z) == 0; }

                    @Override
                    public double left(int x, int y, int z) {
                        int dx = Math.max(0, Math.max(layout.min[0] - 4 - x, x - layout.max[0] - 4));
                        int dz = Math.max(0, Math.max(layout.min[2] - 4 - z, z - layout.max[2] - 4));
                        return Math.hypot(dx, dz);
                    }
                };
                Result r = travel(game, goal, false, reason);
                if (r == Result.FAILED) complete(game, "stuck", reason[0]);
                near = r == Result.DONE;
                return;
            }
            if (task == null) {
                plan(game, new Terrain(game));
                return;
            }
            if (walking) {
                Result r = worker.walk(game, false);
                if (r == Result.BUSY) return;
                walking = false;
                if (r == Result.FAILED) {
                    task = null;
                    worker.rest(game);
                    if (++lost > 8) complete(game, "stuck", "Kept getting pushed off the route or blocked");
                    return;
                }
                worker.begin();
            }
            if (descending) descend(game);
            else if (task.kind == Kind.TOWER) rise(game);
            else work(game);
        }

        private void plan(Minecraft game, Terrain terrain) {
            Set<Long> breaks = new HashSet<>(), places = new HashSet<>(), conflicts = new HashSet<>();
            diff(game, breaks, places, conflicts);
            Player p = game.player;
            Node here = Nav.standing(terrain, p.getX(), p.getY(), p.getZ());
            if (here == null) {
                if (++footing > 60) complete(game, "stuck", "The player isn't standing on anything");
                return;
            }
            footing = 0;
            boolean finished = breaks.isEmpty() && places.isEmpty();
            Task next = finished ? new Task(Kind.STUCK, 0, here, 0) : Nav.next(terrain, here, breaks, places, layout.cells.keySet(), bounds);
            boolean leaves = next.kind == Kind.STUCK || next.stand.x != here.x || next.stand.y != here.y || next.stand.z != here.z;
            worker.begin();
            if (next.kind == Kind.STUCK && progressed && !skipped.isEmpty()) {
                // Blocks placed since then may give the failed ones something better to attach to.
                skipped.clear();
                failures.clear();
                progressed = false;
                return;
            }
            if (leaves && !scaffolds.isEmpty()) {
                descending = true;
                task = next;
                return;
            }
            if (finished) {
                boolean all = skipped.isEmpty() && conflicts.isEmpty();
                complete(game, all ? "done" : "incomplete", all ? null : "Some blocks couldn't be placed or broken");
                return;
            }
            if (next.kind == Kind.STUCK) {
                complete(game, "stuck", "The remaining blocks can't be reached, or have nothing to attach to");
                return;
            }
            if (next.kind == Kind.TOWER) {
                scaffold = spare(game, needed(places), next.height);
                if (scaffold == null) {
                    complete(game, "stuck", "Reaching the next block takes " + next.height + " spare "
                            + (wantedScaffold == null ? "scaffolding blocks, such as dirt" : wantedScaffold));
                    return;
                }
            }
            task = next;
            raised = 0;
            walking = true;
            worker.follow(next.stand.path());
        }

        private void work(Minecraft game) throws Failure {
            boolean breaking = task.kind == Kind.BREAK;
            Result r = breaking ? worker.destroy(game, task.target) : worker.place(game, task.target, layout.cells.get(task.target));
            if (r == Result.BUSY) return;
            if (r == Result.DONE) {
                if (breaking) broken++;
                else placed++;
                lost = 0;
                progressed = true;
            } else if (failures.merge(task.target, 1, Integer::sum) >= 3) {
                skipped.add(task.target);
            }
            task = null;
        }

        private void rise(Minecraft game) throws Failure {
            // Count levels rather than reading the player's height, which changes during each jump.
            long cell = Nav.key(task.stand.x, task.stand.y + raised, task.stand.z);
            Result r = worker.rise(game, cell, scaffold);
            if (Worker.matches(game, cell, scaffold) && !scaffolds.contains(cell)) scaffolds.push(cell);
            if (r == Result.BUSY) return;
            worker.begin();
            if (r == Result.DONE) {
                if (++raised == task.height) task = null;
                return;
            }
            task = null;
            if (++lost > 8) complete(game, "stuck", "Couldn't stack blocks to climb");
        }

        private void descend(Minecraft game) throws Failure {
            Long top = scaffolds.peek();
            if (top == null) {
                descending = false;
                task = null;
                return;
            }
            if (game.player.getY() > Nav.y(top) + 1.1) return; // Still falling from the last one.
            Result r = worker.destroy(game, top);
            if (r == Result.BUSY) return;
            if (r == Result.FAILED && ++lost > 8) {
                complete(game, "stuck", "Couldn't take down the scaffolding");
                return;
            }
            if (r == Result.DONE) scaffolds.pop();
            worker.begin();
        }

        @Override
        void report(Minecraft game, JsonObject out) {
            Actions.where(game, out);
            out.addProperty("placed", placed);
            out.addProperty("broken", broken);
            if (game.level == null || game.player == null) return;
            Set<Long> breaks = new HashSet<>(), places = new HashSet<>(), conflicts = new HashSet<>();
            diff(game, breaks, places, conflicts);
            out.addProperty("remaining", breaks.size() + places.size() + skipped.size() + conflicts.size());
            if (!skipped.isEmpty()) out.add("failed", positions(game, skipped));
            if (!conflicts.isEmpty()) out.add("conflicts", positions(game, conflicts));
            if (!scaffolds.isEmpty()) out.add("scaffolding_left", positions(game, scaffolds));
        }
    }
}
