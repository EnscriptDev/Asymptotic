package dev.enscript.asymptotic;

import java.util.List;
import java.util.Map;

/** Wire contract shared by all game versions. Keep this class free of game types. */
final class Readings {
    static final class Point {
        final String name;
        final double x, y, z;
        final int ping;

        Point(String name, double x, double y, double z, int ping) {
            this.name = name;
            this.x = x;
            this.y = y;
            this.z = z;
            this.ping = ping;
        }
    }

    static final class Probe {
        final String id;
        final int x, y, z, light, sky, input, signal;
        final Map<String, String> state;

        Probe(String id, int x, int y, int z, int light, int sky, int input, Map<String, String> state) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.z = z;
            this.light = light;
            this.sky = sky;
            this.input = input;
            this.state = state;
            this.signal = signal(state, input);
        }

        private static int signal(Map<String, String> state, int input) {
            if (state.containsKey("power")) {
                try {
                    int power = Integer.parseInt(state.get("power"));
                    if (power >= 0 && power <= 15) return power;
                } catch (NumberFormatException ignored) {
                    // Modded properties can have arbitrary string values.
                }
            }
            if ("true".equals(state.get("powered"))) return 15;
            if ("false".equals(state.get("powered"))) return 0;
            return input;
        }
    }

    final int version = 1;
    final String session, dimension, game;
    final long tick;
    final Point me;
    final float yaw;
    final List<Point> players;
    final boolean radar, pinned;
    final Probe probe;
    final boolean compass, scanReady;
    final String scan;
    final List<Sweep.Hit> hits;

    Readings(String session, long tick, String dimension, String game, Point me, float yaw,
             List<Point> players, boolean radar, boolean pinned, Probe probe,
             boolean compass, Sweep sweep) {
        this.compass = compass;
        this.scan = sweep.label;
        this.scanReady = sweep.ready;
        this.hits = new java.util.ArrayList<>(sweep.hits);
        this.session = session;
        this.tick = tick;
        this.dimension = dimension;
        this.game = game;
        this.me = me;
        this.yaw = yaw;
        this.players = players;
        this.radar = radar;
        this.pinned = pinned;
        this.probe = probe;
    }
}
