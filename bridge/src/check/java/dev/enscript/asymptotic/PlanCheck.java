package dev.enscript.asymptotic;

import dev.enscript.asymptotic.Nav.Cell;
import dev.enscript.asymptotic.Nav.Kind;
import dev.enscript.asymptotic.Nav.Node;
import dev.enscript.asymptotic.Nav.Search;
import dev.enscript.asymptotic.Nav.Task;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Runs the route and build planners on flat test worlds: ground fills y below 0, sky is above. */
public final class PlanCheck {
    private static final class World implements Nav.Grid {
        final Map<Long, Cell> cells = new HashMap<>();

        @Override
        public Cell at(int x, int y, int z) {
            Cell c = cells.get(Nav.key(x, y, z));
            return c != null ? c : y < 0 ? Cell.CUBE : Cell.AIR;
        }

        World box(int x0, int y0, int z0, int x1, int y1, int z1, Cell c) {
            for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) cells.put(Nav.key(x, y, z), c);
            return this;
        }
    }

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        for (int[] p : new int[][] {{0, 0, 0}, {-1, -64, -1}, {29_999_999, 319, -29_999_999}}) {
            long k = Nav.key(p[0], p[1], p[2]);
            check(Nav.x(k) == p[0] && Nav.y(k) == p[1] && Nav.z(k) == p[2], "packed positions round-trip");
        }
        routes();
        sight();
        Set<Long> portal = box(new HashSet<>(), 0, 0, 0, 3, 4, 0);
        portal.removeAll(box(new HashSet<>(), 1, 1, 0, 2, 3, 0));
        build("portal", new World(), portal);
        build("wall", new World(), box(new HashSet<>(), 0, 0, 0, 6, 5, 0));
        build("solid block", new World(), box(new HashSet<>(), 0, 0, 0, 3, 3, 3));
        Set<Long> house = box(new HashSet<>(), 0, 0, 0, 6, 4, 6);
        house.removeAll(box(new HashSet<>(), 1, 0, 1, 5, 3, 5));
        house.removeAll(box(new HashSet<>(), 3, 0, 0, 3, 1, 0));
        build("house", new World(), house);
        Set<Long> sealed = box(new HashSet<>(), 0, 0, 0, 4, 3, 4);
        sealed.removeAll(box(new HashSet<>(), 1, 0, 1, 3, 2, 3));
        build("sealed room", new World(), sealed);
        Set<Long> floating = box(new HashSet<>(), 0, 6, 0, 0, 6, 0);
        check(run(new World(), floating) == Kind.STUCK, "a floating block has nothing to attach to");
        System.out.println("Plan checks passed");
    }

    private static Node route(World w, int x, int y, int z) {
        Search s = new Search(w, Nav.standing(w, 0.5, 0, 0.5), Nav.near(x, y, z, 0), 20_000, null);
        s.run(Integer.MAX_VALUE);
        return s.found;
    }

    private static void routes() {
        check(route(new World(), 5, 0, 0).path().size() == 6, "straight line");
        for (Node n : route(new World().box(2, 0, -3, 2, 2, 3, Cell.CUBE), 5, 0, 0).path()) check(n.x != 2 || Math.abs(n.z) > 3, "around a wall");
        check(route(new World().box(2, 0, -50, 2, 0, 50, Cell.CUBE), 5, 0, 0) != null, "over a step");
        check(route(new World().box(2, 0, -60, 9, 1, 60, Cell.CUBE).box(-60, 0, -60, 60, 1, -60, Cell.CUBE), 5, 2, 0) == null, "no two-block jumps");
        check(Nav.standing(new World().box(-9, 0, -9, 9, 3, 9, Cell.CUBE), 0.5, 0, 0.5) == null, "no footing inside rock");
        World high = new World().box(-5, -9, -5, 60, -1, 5, Cell.AIR).box(-5, -9, -5, 1, -1, 5, Cell.CUBE).box(-5, -10, -5, 60, -10, 5, Cell.CUBE);
        check(route(high, 5, -9, 0) == null, "no deadly drops");
        for (Node n : route(new World().box(2, -1, -4, 3, -1, 4, Cell.DANGER), 6, 0, 0).path()) check(Math.abs(n.z) > 4 || n.x < 2 || n.x > 3, "around lava");
        check(route(new World().box(2, -1, -60, 4, -1, 60, Cell.WATER), 6, 0, 0) != null, "across water");
    }

    private static void sight() {
        World w = new World().box(0, 0, 3, 0, 0, 3, Cell.CUBE);
        double[] eye = {0.5, Nav.EYE, 0.5};
        check(Nav.placing(w, eye, 0, 1, 3) != null, "top face below the eye");
        w.box(0, 1, 3, 0, 1, 3, Cell.CUBE);
        check(Nav.placing(w, eye, 0, 2, 3) == null, "top face above the eye");
        check(Nav.placing(w, eye, 0, 1, 4) == null, "face hidden behind the block");
        check(Nav.placing(w, eye, 0, 0, 7) == null, "out of reach");
    }

    private static Set<Long> box(Set<Long> out, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) out.add(Nav.key(x, y, z));
        return out;
    }

    private static void build(String name, World w, Set<Long> want) {
        check(run(w, want) == null, name + " gets built");
        for (long k : want) check(w.cells.get(k) == Cell.CUBE, name + " is complete");
        for (long k : w.cells.keySet()) check(want.contains(k) || w.cells.get(k) == Cell.AIR, name + " leaves no scaffolding");
    }

    /** Carries out the plan the way Worker does. Returns STUCK, or null when everything is built. */
    private static Kind run(World w, Set<Long> want) {
        Node here = Nav.standing(w, -3.5, 0, -3.5);
        List<Long> scaffold = new ArrayList<>();
        int[] bounds = {-12, -4, -12, 18, 40, 18};
        int towers = 0;
        for (int i = 0; i < 2000; i++) {
            Set<Long> places = new HashSet<>();
            for (long k : want) if (w.at(Nav.x(k), Nav.y(k), Nav.z(k)) != Cell.CUBE) places.add(k);
            Task t = places.isEmpty() ? null : Nav.next(w, here, new HashSet<>(), places, want, bounds);
            boolean leaves = t == null || t.kind == Kind.STUCK || t.stand.x != here.x || t.stand.z != here.z || t.stand.y != here.y;
            if (leaves && !scaffold.isEmpty()) {
                for (long k : scaffold) w.cells.put(k, Cell.AIR);
                here = Nav.standing(w, here.x + 0.5, Nav.y(scaffold.get(0)), here.z + 0.5);
                scaffold.clear();
                continue;
            }
            if (t == null) {
                System.out.println("  " + want.size() + " blocks, " + i + " steps, " + towers + " towers");
                return null;
            }
            if (t.kind == Kind.STUCK) return Kind.STUCK;
            here = t.stand;
            if (t.kind == Kind.TOWER) {
                towers++;
                for (int up = 0; up < t.height; up++) {
                    scaffold.add(Nav.key(here.x, here.y + up, here.z));
                    w.cells.put(Nav.key(here.x, here.y + up, here.z), Cell.CUBE);
                }
                here = Nav.standing(w, here.x + 0.5, here.y + t.height, here.z + 0.5);
            } else {
                w.cells.put(t.target, Cell.CUBE);
            }
        }
        throw new AssertionError("The build never ends");
    }
}
