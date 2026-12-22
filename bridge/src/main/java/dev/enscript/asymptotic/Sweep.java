package dev.enscript.asymptotic;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Incremental, nearest-first sampling. No world references survive a tick. */
final class Sweep {
    interface Lookup {
        String id(int x, int y, int z);
    }

    static final int RADIUS = 16, LIMIT = 32, BUDGET = 1536;
    static final Map<String, Set<String>> GROUPS = groups();
    private static final int[] OFFSETS = offsets();
    private final List<Hit> pending = new ArrayList<>(LIMIT);
    final List<Hit> hits = new ArrayList<>(LIMIT);
    private int index, ox, oy, oz;
    private Set<String> ids = Collections.emptySet();
    String label;
    boolean ready;

    static final class Hit {
        final int x, y, z;
        final String id;

        Hit(int x, int y, int z, String id) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.id = id;
        }
        double distance(double px, double py, double pz) {
            double dx = x + 0.5 - px, dy = y + 0.5 - py, dz = z + 0.5 - pz;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    private static Map<String, Set<String>> groups() {
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                Sweep.class.getResourceAsStream("/asymptotic-groups.txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String[] fields = line.split(" ");
                Set<String> ids = new HashSet<>();
                for (int i = 1; i < fields.length; i++) ids.add("minecraft:" + fields[i]);
                groups.put(fields[0], Collections.unmodifiableSet(ids));
            }
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return Collections.unmodifiableMap(groups);
    }

    // The high bits sort by squared distance. Three signed offsets each fit in six bits.
    private static int[] offsets() {
        int width = RADIUS * 2 + 1;
        int[] packed = new int[width * width * width];
        int n = 0;
        for (int x = -RADIUS; x <= RADIUS; x++)
            for (int y = -RADIUS; y <= RADIUS; y++)
                for (int z = -RADIUS; z <= RADIUS; z++) {
                    int d = x*x + y*y + z*z;
                    if (d <= RADIUS * RADIUS)
                        packed[n++] = (d << 18) | ((x+RADIUS) << 12) | ((y+RADIUS) << 6) | (z+RADIUS);
                }
        Arrays.sort(packed, 0, n);
        return Arrays.copyOf(packed, n);
    }

    void select(String name) {
        label = name;
        ids = name == null ? Collections.emptySet() : GROUPS.getOrDefault(name, Collections.singleton(name));
        index = 0;
        ready = false;
        pending.clear();
        hits.clear();
    }

    void next() {
        String previous = null;
        for (String group : GROUPS.keySet()) {
            if (Objects.equals(previous, label)) {
                select(group);
                return;
            }
            previous = group;
        }
        select(null);
    }

    private static boolean current(Hit hit, int x, int y, int z, Lookup lookup) {
        long dx = (long)hit.x - x, dy = (long)hit.y - y, dz = (long)hit.z - z;
        return dx*dx + dy*dy + dz*dz <= RADIUS * RADIUS
                && hit.id.equals(lookup.id(hit.x, hit.y, hit.z));
    }

    void tick(int x, int y, int z, Lookup lookup) {
        if (label == null) return;
        if (index == 0 || Math.abs(ox-x) > 8 || Math.abs(oy-y) > 8 || Math.abs(oz-z) > 8) {
            ox = x;
            oy = y;
            oz = z;
            index = 0;
            pending.clear();
        }
        int end = Math.min(index + BUDGET, OFFSETS.length);
        while (index < end && pending.size() < LIMIT) {
            int offset = OFFSETS[index++];
            int bx = ox + ((offset >> 12) & 63) - RADIUS;
            int by = oy + ((offset >> 6) & 63) - RADIUS;
            int bz = oz + (offset & 63) - RADIUS;
            String id = lookup.id(bx, by, bz);
            if (id != null && ids.contains(id)) pending.add(new Hit(bx, by, bz, id));
        }
        boolean complete = index == OFFSETS.length || pending.size() == LIMIT;
        if (complete || !ready) {
            hits.clear();
            hits.addAll(pending);
        }
        if (complete) {
            index = 0;
            ready = true;
        }
        hits.removeIf(h -> !current(h, x, y, z, lookup));
        hits.sort(Comparator.comparingDouble(h -> h.distance(x + 0.5, y + 0.5, z + 0.5)));
    }
}
