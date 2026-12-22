package dev.enscript.asymptotic;

public final class SweepCheck {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    public static void main(String[] args) {
        Sweep sweep = new Sweep();
        sweep.tick(0,0,0, (x,y,z) -> { throw new AssertionError(); });
        sweep.next();
        check("Valuables".equals(sweep.label));
        final int[] calls = {0};
        Sweep.Lookup deposits = (x, y, z) -> {
            calls[0]++;
            return y == -59 && z == -123 && (x == -26 || x == -11 || x == 13 || x == 14)
                ? "minecraft:deepslate_diamond_ore" : null;
        };
        for (int t = 0; t < 30 && !sweep.ready; ++t) {
            calls[0] = 0;
            sweep.tick(-11,-59,-123, deposits);
            check(calls[0] <= Sweep.BUDGET + Sweep.LIMIT);
        }
        check(sweep.ready && sweep.hits.size() == 3);
        check(sweep.hits.get(0).x == -11 && sweep.hits.get(2).x == 13);
        sweep.tick(-11,-59,-123, (x,y,z) -> null);
        check(sweep.hits.isEmpty());
        sweep.select("test:marker");
        sweep.tick(0,0,0, (x,y,z) -> "test:marker");
        check(sweep.hits.size() == Sweep.LIMIT);
        sweep.tick(1000,0,0, (x,y,z) -> null);
        check(sweep.hits.isEmpty());
        sweep.select("Storage");
        sweep.tick(0,0,0, (x,y,z) -> "minecraft:barrel");
        check(sweep.hits.size() == Sweep.LIMIT);
        sweep.select(null);
        check(sweep.hits.isEmpty() && !sweep.ready);
        check("Right".equals(FieldTools.bearing(-4, 0, 0)));
        check("Ahead".equals(FieldTools.bearing(0, -4, 180)));
        check("Left".equals(FieldTools.bearing(0, 4, 90)));
    }
}
