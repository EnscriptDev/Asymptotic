package dev.enscript.asymptotic;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;

/**
 * Finds walking routes, lines of sight and a build order. It sees the world only through Grid and
 * uses no game types, so PlanCheck can run it on small made-up worlds.
 */
final class Nav {
    /** Eye height while sneaking. Building always sneaks, so chests don't open and edges are safe. */
    static final double EYE = 1.27, REACH = 4.3;
    static final int[][] SIDES = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    private static final int MAX_DROP = 3;

    private Nav() { }

    /** What one block means for walking and building. */
    static final class Cell {
        static final Cell AIR = new Cell(0, false, false, true, false, true, true);
        static final Cell CUBE = new Cell(1, false, false, false, true, false, true);
        static final Cell WATER = new Cell(0, false, true, true, false, true, true);
        static final Cell DANGER = new Cell(0, true, false, false, false, false, true);
        static final Cell UNLOADED = new Cell(2, true, false, false, false, false, false);
        /** Height of the collision box: 0 is walkable space, 1 a full block, 2 something never to walk on. */
        final double top;
        /** clear: the crosshair passes through. full: other blocks can be placed on every face. open: placing here is allowed. */
        final boolean danger, water, clear, full, open, loaded;

        Cell(double top, boolean danger, boolean water, boolean clear, boolean full, boolean open, boolean loaded) {
            this.top = top;
            this.danger = danger;
            this.water = water;
            this.clear = clear;
            this.full = full;
            this.open = open;
            this.loaded = loaded;
        }

        boolean free() { return top == 0 && !danger && !water; }
    }

    interface Grid {
        Cell at(int x, int y, int z);
    }

    interface Goal {
        boolean done(int x, int y, int z);
        /** A lower bound on the remaining cost. */
        double left(int x, int y, int z);
    }

    static long key(int x, int y, int z) {
        return (x & 0x3ffffffL) << 38 | (z & 0x3ffffffL) << 12 | (y & 0xfffL);
    }

    static int x(long key) { return (int)(key >> 38); }
    static int y(long key) { return (int)(key << 52 >> 52); }
    static int z(long key) { return (int)(key << 26 >> 38); }

    // Walking

    static final class Node {
        final int x, y, z;
        /** Where the feet rest, which differs from y on slabs, farmland and water. */
        final double height;
        double cost;
        Node from;

        Node(int x, int y, int z, double height) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.height = height;
        }

        List<Node> path() {
            List<Node> out = new ArrayList<>();
            for (Node n = this; n != null; n = n.from) out.add(n);
            Collections.reverse(out);
            return out;
        }
    }

    /** Height of the feet when standing in this cell, or NaN when a player can't stand there. */
    static double stand(Grid g, int x, int y, int z) {
        Cell feet = g.at(x, y, z), head = g.at(x, y + 1, z);
        if (feet.danger || feet.top > 0.57 || !head.free()) return Double.NaN;
        if (feet.water) return y + 0.5;
        if (feet.top > 0) return feet.top > 0.2 && g.at(x, y + 2, z).top > 0 ? Double.NaN : y + feet.top;
        Cell floor = g.at(x, y - 1, z);
        if (floor.danger || floor.top < 0.8 || floor.top > 1) return Double.NaN;
        return y - 1 + floor.top;
    }

    /** The standable cell a player at this position occupies, allowing for standing on an edge. Null in mid-air. */
    static Node standing(Grid g, double px, double py, double pz) {
        double[] offsets = {0, -0.3, 0.3};
        Node best = null;
        double closest = Double.MAX_VALUE;
        for (double ox : offsets) {
            for (double oz : offsets) {
                int x = (int)Math.floor(px + ox), z = (int)Math.floor(pz + oz);
                for (int y = (int)Math.floor(py) - 1; y <= (int)Math.floor(py) + 1; y++) {
                    double h = stand(g, x, y, z);
                    if (Double.isNaN(h) || Math.abs(h - py) > 1) continue;
                    double d = Math.abs(h - py) * 4 + Math.hypot(x + 0.5 - px, z + 0.5 - pz);
                    if (d >= closest) continue;
                    closest = d;
                    best = new Node(x, y, z, h);
                }
            }
        }
        return best;
    }

    /** A* over standable cells. Without a goal it visits everything reachable, cheapest first. */
    static final class Search {
        final Map<Long, Node> closed = new HashMap<>();
        Node found, nearest;
        boolean finished, sawUnloaded;
        private final Grid grid;
        private final Goal goal;
        private final int limit;
        private final int[] bounds;
        private final Map<Long, Node> open = new HashMap<>();
        private final PriorityQueue<Object[]> queue = new PriorityQueue<>((a, b) -> Double.compare((Double)a[0], (Double)b[0]));
        private double nearestLeft = Double.MAX_VALUE;

        /** bounds holds the min and max x, y, z to stay within, or is null. */
        Search(Grid grid, Node start, Goal goal, int limit, int[] bounds) {
            this.grid = grid;
            this.goal = goal;
            this.limit = limit;
            this.bounds = bounds;
            Node first = new Node(start.x, start.y, start.z, start.height);
            open.put(key(first.x, first.y, first.z), first);
            queue.add(new Object[] {0.0, 0.0, first});
        }

        /** Visits up to budget cells, so a long search can be spread over ticks. Returns finished. */
        boolean run(int budget) {
            while (!finished && budget-- > 0) {
                Object[] top = queue.poll();
                if (top == null || closed.size() >= limit) {
                    finished = true;
                    break;
                }
                Node n = (Node)top[2];
                if ((Double)top[1] > n.cost || closed.put(key(n.x, n.y, n.z), n) != null) continue;
                if (goal != null) {
                    double left = goal.left(n.x, n.y, n.z);
                    if (left < nearestLeft) {
                        nearestLeft = left;
                        nearest = n;
                    }
                    if (goal.done(n.x, n.y, n.z)) {
                        found = n;
                        finished = true;
                        break;
                    }
                }
                expand(n);
            }
            return finished;
        }

        private void expand(Node n) {
            for (int[] s : SIDES) {
                if (s[1] != 0) continue;
                int x = n.x + s[0], z = n.z + s[2];
                if (!grid.at(x, n.y, z).loaded) {
                    sawUnloaded = true;
                    continue;
                }
                boolean headroom = grid.at(n.x, n.y + 2, n.z).top == 0;
                for (int y = n.y + 1; y >= n.y - MAX_DROP; y--) {
                    // Going down, the body has to pass through every cell above the landing.
                    if (y < n.y && !grid.at(x, y + 2, z).free()) break;
                    double h = stand(grid, x, y, z);
                    if (Double.isNaN(h)) continue;
                    double rise = h - n.height;
                    if (rise > 1.25 || rise < -MAX_DROP - 0.2 || (rise > 0.6 && !headroom)) continue;
                    if (y > n.y && !headroom) continue;
                    offer(n, x, y, z, h, 1 + (rise > 0.6 ? 1.5 : Math.max(0, -rise) * 0.5));
                    break;
                }
            }
            for (int dx = -1; dx <= 1; dx += 2) {
                for (int dz = -1; dz <= 1; dz += 2) {
                    double h = stand(grid, n.x + dx, n.y, n.z + dz);
                    if (Double.isNaN(h) || Math.abs(h - n.height) > 0.1) continue;
                    if (grid.at(n.x + dx, n.y, n.z).free() && grid.at(n.x + dx, n.y + 1, n.z).free()
                            && grid.at(n.x, n.y, n.z + dz).free() && grid.at(n.x, n.y + 1, n.z + dz).free())
                        offer(n, n.x + dx, n.y, n.z + dz, h, 1.42);
                }
            }
        }

        private void offer(Node from, int x, int y, int z, double height, double step) {
            if (bounds != null && (x < bounds[0] || y < bounds[1] || z < bounds[2]
                    || x > bounds[3] || y > bounds[4] || z > bounds[5])) return;
            long k = key(x, y, z);
            if (closed.containsKey(k)) return;
            double cost = from.cost + (grid.at(x, y, z).water ? step * 4 : step);
            Node old = open.get(k);
            if (old != null && old.cost <= cost) return;
            Node n = new Node(x, y, z, height);
            n.cost = cost;
            n.from = from;
            open.put(k, n);
            queue.add(new Object[] {cost + (goal == null ? 0 : goal.left(x, y, z)), cost, n});
        }
    }

    /** Within range blocks of a cell horizontally, and 1 more vertically. */
    static Goal near(int x, int y, int z, double range) {
        return new Goal() {
            @Override
            public boolean done(int a, int b, int c) {
                return Math.hypot(a - x, c - z) <= range && Math.abs(b - y) <= range + (range > 0 ? 1 : 0);
            }

            @Override
            public double left(int a, int b, int c) {
                return Math.max(0, Math.hypot(a - x, c - z) - range);
            }
        };
    }

    // Seeing

    /** A face to point at: the block, the side as an index into SIDES, and the exact point. */
    static final class Aim {
        final int x, y, z, side;
        final double[] point;

        Aim(int x, int y, int z, int side, double[] point) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            this.point = point;
        }
    }

    /** How to place a block in a cell from this eye position, by clicking a visible face next to it. */
    static Aim placing(Grid g, double[] eye, int x, int y, int z) {
        if (!g.at(x, y, z).clear) return null;
        for (int i = 0; i < 6; i++) {
            int[] s = SIDES[i];
            if (!g.at(x + s[0], y + s[1], z + s[2]).full) continue;
            Aim aim = seen(g, eye, x + s[0], y + s[1], z + s[2], i ^ 1);
            if (aim != null) return aim;
        }
        return null;
    }

    /** How to point at a block from this eye position, on any side. */
    static Aim looking(Grid g, double[] eye, int x, int y, int z) {
        for (int i = 0; i < 6; i++) {
            Aim aim = seen(g, eye, x, y, z, i);
            if (aim != null) return aim;
        }
        return null;
    }

    private static Aim seen(Grid g, double[] eye, int x, int y, int z, int side) {
        int[] s = SIDES[side];
        double[] middle = {x + 0.5 + s[0] * 0.5, y + 0.5 + s[1] * 0.5, z + 0.5 + s[2] * 0.5};
        double facing = (eye[0] - middle[0]) * s[0] + (eye[1] - middle[1]) * s[1] + (eye[2] - middle[2]) * s[2];
        if (facing < 0.05) return null;
        double[][] spots = {{0, 0}, {0, -0.35}, {0, 0.35}, {-0.35, 0}, {0.35, 0}};
        for (double[] spot : spots) {
            double[] p = middle.clone();
            int used = 0;
            // Move across the face, then a hair into the block so rounding can't miss it.
            for (int axis = 0; axis < 3; axis++) p[axis] += s[axis] == 0 ? spot[used++] : -0.01 * s[axis];
            double dx = p[0] - eye[0], dy = p[1] - eye[1], dz = p[2] - eye[2];
            if (dx * dx + dy * dy + dz * dz <= REACH * REACH && hits(g, eye, p, x, y, z)) return new Aim(x, y, z, side, p);
        }
        return null;
    }

    /** Whether the first block on the way from the eye to the point is the given one. */
    private static boolean hits(Grid g, double[] eye, double[] point, int x, int y, int z) {
        int[] cell = new int[3], step = new int[3];
        double[] next = new double[3], delta = new double[3];
        for (int i = 0; i < 3; i++) {
            double d = point[i] - eye[i];
            cell[i] = (int)Math.floor(eye[i]);
            step[i] = d > 0 ? 1 : -1;
            delta[i] = d == 0 ? Double.MAX_VALUE : Math.abs(1 / d);
            next[i] = d == 0 ? Double.MAX_VALUE : (d > 0 ? cell[i] + 1 - eye[i] : eye[i] - cell[i]) * delta[i];
        }
        for (int i = 0; i < 32; i++) {
            if (cell[0] == x && cell[1] == y && cell[2] == z) return true;
            if (!g.at(cell[0], cell[1], cell[2]).clear) return false;
            int axis = next[0] < next[1] ? (next[0] < next[2] ? 0 : 2) : (next[1] < next[2] ? 1 : 2);
            if (next[axis] > 1) return false;
            cell[axis] += step[axis];
            next[axis] += delta[axis];
        }
        return false;
    }

    // Building

    enum Kind { BREAK, PLACE, TOWER, STUCK }

    static final class Task {
        final Kind kind;
        final long target;
        /** Where to stand, with its route. */
        final Node stand;
        /** For TOWER, how many blocks to stack underfoot there. */
        final int height;

        Task(Kind kind, long target, Node stand, int height) {
            this.kind = kind;
            this.target = target;
            this.stand = stand;
            this.height = height;
        }
    }

    /**
     * Picks the next thing to do. Breaks come first from the top down, then placements from the bottom
     * up, always from the cheapest place to stand. When nothing can be seen from the ground it asks
     * for a tower. reserved holds every cell of the layout, which towers must stay out of.
     */
    static Task next(Grid g, Node here, Set<Long> breaks, Set<Long> places, Set<Long> reserved, int[] bounds) {
        Search flood = new Search(g, here, null, 8000, bounds);
        flood.run(Integer.MAX_VALUE);
        if (!breaks.isEmpty()) {
            Task task = reachable(g, here, flood, breaks, true, null);
            if (task == null) task = tower(g, flood, breaks, true, reserved);
            return task != null ? task : new Task(Kind.STUCK, 0, here, 0);
        }
        // Keep a way out: after each block the player must still reach open ground outside the layout.
        Node exit = null;
        for (Node n : flood.closed.values()) {
            if (outside(n, reserved) && (exit == null || n.cost < exit.cost)) exit = n;
        }
        List<Long> ready = new ArrayList<>();
        for (long t : places) if (!buries(t, places)) ready.add(t);
        Task task = reachable(g, here, flood, ready, false, exit);
        if (task == null) task = tower(g, flood, ready, false, reserved);
        // Blocks that hang from others have to go in out of order.
        if (task == null) task = reachable(g, here, flood, places, false, exit);
        if (task == null) task = tower(g, flood, places, false, reserved);
        if (task == null) task = reachable(g, here, flood, places, false, null);
        return task != null ? task : new Task(Kind.STUCK, 0, here, 0);
    }

    /** Whether placing this now could cover up a missing block one layer down. */
    private static boolean buries(long t, Collection<Long> places) {
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                if (places.contains(key(x(t) + dx, y(t) - 1, z(t) + dz))) return true;
        return false;
    }

    private static boolean outside(Node n, Set<Long> reserved) {
        if (reserved.isEmpty()) return true;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = minX, maxZ = maxX;
        for (long k : reserved) {
            minX = Math.min(minX, x(k));
            maxX = Math.max(maxX, x(k));
            minZ = Math.min(minZ, z(k));
            maxZ = Math.max(maxZ, z(k));
        }
        return n.x < minX || n.x > maxX || n.z < minZ || n.z > maxZ;
    }

    private static Task reachable(Grid g, Node here, Search flood, Collection<Long> targets, boolean breaking, Node exit) {
        TreeMap<Integer, List<Long>> layers = new TreeMap<>();
        for (long t : targets) layers.computeIfAbsent(breaking ? -y(t) : y(t), k -> new ArrayList<>()).add(t);
        // Anything in reach right here saves a walk, whatever its layer.
        for (List<Long> layer : layers.values()) {
            for (long t : layer) {
                if (works(g, here, t, breaking) && !traps(g, here, t, breaking, exit))
                    return new Task(breaking ? Kind.BREAK : Kind.PLACE, t, flood.closed.get(key(here.x, here.y, here.z)), 0);
            }
        }
        int r = (int)Math.ceil(REACH);
        for (List<Long> layer : layers.values()) {
            List<Object[]> options = new ArrayList<>();
            for (long t : layer) {
                Node best = null;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        for (int dy = -r - 1; dy <= r; dy++) {
                            Node n = flood.closed.get(key(x(t) + dx, y(t) + dy, z(t) + dz));
                            if (n != null && (best == null || n.cost < best.cost) && works(g, n, t, breaking)) best = n;
                        }
                    }
                }
                if (best != null) options.add(new Object[] {best.cost, best, t});
            }
            options.sort((a, b) -> Double.compare((Double)a[0], (Double)b[0]));
            for (Object[] o : options) {
                if (!traps(g, (Node)o[1], (Long)o[2], breaking, exit))
                    return new Task(breaking ? Kind.BREAK : Kind.PLACE, (Long)o[2], (Node)o[1], 0);
            }
        }
        return null;
    }

    private static double[] eye(Node n, int raised) {
        return new double[] {n.x + 0.5, n.height + raised + EYE, n.z + 0.5};
    }

    private static boolean works(Grid g, Node n, long t, boolean breaking) {
        int x = x(t), y = y(t), z = z(t);
        if (g.at(n.x, n.y, n.z).water) return false;
        if (breaking) return !(n.x == x && n.z == z && y < n.y) && looking(g, eye(n, 0), x, y, z) != null;
        return !(n.x == x && n.z == z && (y == n.y || y == n.y + 1)) && placing(g, eye(n, 0), x, y, z) != null;
    }

    private static boolean traps(Grid g, Node n, long t, boolean breaking, Node exit) {
        if (breaking || exit == null) return false;
        Grid after = (x, y, z) -> key(x, y, z) == t ? Cell.CUBE : g.at(x, y, z);
        Search s = new Search(after, n, near(exit.x, exit.y, exit.z, 0), 4000, null);
        s.run(Integer.MAX_VALUE);
        return s.found == null;
    }

    private static Task tower(Grid g, Search flood, Collection<Long> targets, boolean breaking, Set<Long> reserved) {
        Task best = null;
        double cheapest = Double.MAX_VALUE;
        for (Node n : flood.closed.values()) {
            if (n.cost >= cheapest || n.height != n.y || !g.at(n.x, n.y - 1, n.z).full) continue;
            for (int up = 1; up <= 32 && n.cost + up * 10 < cheapest; up++) {
                Cell head = g.at(n.x, n.y + up + 1, n.z);
                if (reserved.contains(key(n.x, n.y + up - 1, n.z)) || !g.at(n.x, n.y + up - 1, n.z).clear || !head.free()) break;
                double[] eye = eye(n, up);
                for (long t : targets) {
                    if (Math.abs(x(t) - n.x) > REACH + 1 || Math.abs(z(t) - n.z) > REACH + 1) continue;
                    if (x(t) == n.x && z(t) == n.z && y(t) <= n.y + up + 1) continue;
                    Aim aim = breaking ? looking(g, eye, x(t), y(t), z(t)) : placing(g, eye, x(t), y(t), z(t));
                    if (aim == null) continue;
                    cheapest = n.cost + up * 10;
                    best = new Task(Kind.TOWER, t, n, up);
                    break;
                }
            }
        }
        return best;
    }
}
