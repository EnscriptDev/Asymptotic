package dev.enscript.asymptotic;

import dev.enscript.asymptotic.Keys.Key;
import dev.enscript.asymptotic.Mcp.Failure;
import dev.enscript.asymptotic.Nav.Aim;
import dev.enscript.asymptotic.Nav.Node;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.List;

/** The player's feet and hands: follows routes, picks items, aims, places and breaks. One call per tick. */
final class Worker {
    enum Result { BUSY, DONE, FAILED }

    private List<Node> path;
    private int at, stalled, stage, timer;
    private double closest;

    // Feet

    void follow(List<Node> route) {
        path = route;
        at = 0;
        arriveNext();
    }

    private void arriveNext() {
        stalled = 0;
        closest = Double.MAX_VALUE;
    }

    /** Walks the route. Fails when pushed off it, blocked, or when the world changed along it. */
    Result walk(Minecraft game, boolean sprint) {
        Player p = game.player;
        Node n = path.get(at);
        boolean last = at == path.size() - 1;
        double d = Math.hypot(n.x + 0.5 - p.getX(), n.z + 0.5 - p.getZ()), rise = n.height - p.getY();
        boolean level = Math.abs(rise) < 0.3 || (p.isInWater() && Math.abs(rise) < 1.2);
        if (d < (last ? 0.15 : 0.3) && level) {
            if (last) {
                set(game.options.keyUp, false);
                set(game.options.keyJump, false);
                if (Math.hypot(p.getDeltaMovement().x, p.getDeltaMovement().z) > 0.03 && stalled++ < 10) return Result.BUSY;
                return Result.DONE;
            }
            at++;
            arriveNext();
            return Result.BUSY;
        }
        if (d + Math.abs(rise) < closest - 0.05) {
            closest = d + Math.abs(rise);
            stalled = 0;
        } else if (++stalled > 30) {
            return Result.FAILED;
        }
        Terrain now = new Terrain(game);
        for (int i = at; i < Math.min(at + 3, path.size()); i++) {
            Node next = path.get(i);
            if (Double.isNaN(Nav.stand(now, next.x, next.y, next.z))) return Result.FAILED;
        }
        if (d > 0.05) ClientApi.face(p, (float)Math.toDegrees(Math.atan2(-(n.x + 0.5 - p.getX()), n.z + 0.5 - p.getZ())), 15);
        // Over a drop, wait to land instead of overshooting.
        set(game.options.keyUp, d > 0.1);
        set(game.options.keyJump, (rise > 0.6 && d < 1.6) || p.isInWater());
        boolean straight = sprint && !last && d < 2 && Math.abs(path.get(at + 1).height - p.getY()) < 0.3 && Math.abs(rise) < 0.3
                && (at == 0 || (path.get(at + 1).x - n.x == n.x - path.get(at - 1).x && path.get(at + 1).z - n.z == n.z - path.get(at - 1).z));
        p.setSprinting(straight);
        // Sneaking slows the final approach and keeps the player from sliding off an edge. Only on the
        // ground: crouching in mid-jump under a door frame gets the player pushed back out.
        boolean grounded = Math.abs(rise) < 0.01 && Math.abs(p.getDeltaMovement().y) < 0.1;
        sneak(game, last && d < 0.8 && grounded);
        return Result.BUSY;
    }

    static void sneak(Minecraft game, boolean on) { set(game.options.keyShift, on); }

    /** Sets a key binding, also when the user turned on a toggle option for it. */
    private static void set(KeyMapping key, boolean down) {
        if (key.isDown() == down) return;
        key.setDown(down);
        if (key.isDown() != down) key.setDown(true);
    }

    void rest(Minecraft game) {
        set(game.options.keyUp, false);
        set(game.options.keyJump, false);
        set(game.options.keyShift, false);
        set(game.options.keyUse, false);
        set(game.options.keyAttack, false);
        if (game.player != null) game.player.setSprinting(false);
    }

    // Hands

    static int count(Minecraft game, String id) {
        Inventory inventory = ClientApi.inventory(game.player);
        int sum = 0;
        for (int i = 0; i < 36; i++) if (is(inventory.getItem(i), id)) sum += inventory.getItem(i).getCount();
        return sum;
    }

    private static boolean is(ItemStack stack, String id) { return !stack.isEmpty() && Blocks.item(stack).equals(id); }

    private static void select(Minecraft game, int slot) throws Failure {
        Key key = Keys.resolve(game, "key.hotbar." + (slot + 1));
        Control.press(game, key, true);
        Control.press(game, key, false);
    }

    /** Gets an item into the main hand, from the main inventory if needed. */
    private boolean hold(Minecraft game, String id) throws Failure {
        if (is(game.player.getMainHandItem(), id)) return true;
        if (timer++ % 5 != 0) return false; // Give the last attempt time to arrive.
        Inventory inventory = ClientApi.inventory(game.player);
        int empty = -1;
        for (int i = 8; i >= 0; i--) {
            if (is(inventory.getItem(i), id)) {
                select(game, i);
                return false;
            }
            if (inventory.getItem(i).isEmpty()) empty = i;
        }
        for (int i = 9; i < 36; i++) {
            if (!is(inventory.getItem(i), id)) continue;
            Inputs.slot(game, 0, i, empty >= 0 ? empty : 8, "SWAP");
            return false;
        }
        throw new Failure("Ran out of " + id);
    }

    private static void selectTool(Minecraft game, BlockState state) throws Failure {
        Inventory inventory = ClientApi.inventory(game.player);
        int best = -1;
        float speed = game.player.getMainHandItem().getDestroySpeed(state);
        for (int i = 0; i < 9; i++) {
            float s = inventory.getItem(i).getDestroySpeed(state);
            if (s <= speed) continue;
            speed = s;
            best = i;
        }
        if (best >= 0) select(game, best);
    }

    void begin() {
        stage = 0;
        timer = 0;
    }

    private void stage(int next) {
        stage = next;
        timer = 0;
    }

    private static double[] eye(Player p) { return new double[] {p.getX(), p.getEyeY(), p.getZ()}; }

    private static void face(Player p, Aim aim) {
        double dx = aim.point[0] - p.getX(), dy = aim.point[1] - p.getEyeY(), dz = aim.point[2] - p.getZ();
        ClientApi.face(p, (float)Math.toDegrees(Math.atan2(-dx, dz)), (float)-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
    }

    private static boolean pointsAt(Minecraft game, int x, int y, int z, int side) {
        HitResult hit = game.hitResult;
        if (!(hit instanceof BlockHitResult) || hit.getType() != HitResult.Type.BLOCK) return false;
        BlockHitResult block = (BlockHitResult)hit;
        return block.getBlockPos().equals(new BlockPos(x, y, z)) && (side < 0 || block.getDirection().ordinal() == side);
    }

    static boolean matches(Minecraft game, long cell, String id) {
        String have = Blocks.id(game.level.getBlockState(pos(cell)));
        // Placed dirt can turn into grass on its own.
        return have.equals(id) || (id.equals("minecraft:dirt") && have.equals("minecraft:grass_block"));
    }

    static BlockPos pos(long cell) { return new BlockPos(Nav.x(cell), Nav.y(cell), Nav.z(cell)); }

    /** Places a block in a cell from where the player stands, after checking the crosshair is on the right face. */
    Result place(Minecraft game, long cell, String id) throws Failure {
        Player p = game.player;
        sneak(game, true);
        if (stage == 0) {
            if (matches(game, cell, id)) return Result.DONE;
            if (!hold(game, id)) return timer > 40 ? Result.FAILED : Result.BUSY;
            stage(1);
        }
        if (stage == 1) {
            Aim aim = Nav.placing(new Terrain(game), eye(p), Nav.x(cell), Nav.y(cell), Nav.z(cell));
            if (aim == null) return timer++ > 10 ? Result.FAILED : Result.BUSY;
            face(p, aim);
            // The crosshair follows the turn within a couple of ticks.
            if (timer++ < 2 || !pointsAt(game, aim.x, aim.y, aim.z, aim.side)) return timer > 15 ? Result.FAILED : Result.BUSY;
            set(game.options.keyUse, true);
            stage(2);
            return Result.BUSY;
        }
        // Keep the button down until the click counts, since the game ignores clicks for 4 ticks after one.
        if (matches(game, cell, id)) {
            set(game.options.keyUse, false);
            return Result.DONE;
        }
        if (timer++ < 8) return Result.BUSY;
        set(game.options.keyUse, false);
        return Result.FAILED;
    }

    /** Breaks a block from where the player stands, holding attack only while the crosshair is on it. */
    Result destroy(Minecraft game, long cell) throws Failure {
        Player p = game.player;
        BlockState state = game.level.getBlockState(pos(cell));
        if (state.isAir() || new Terrain(game).at(Nav.x(cell), Nav.y(cell), Nav.z(cell)).clear) {
            set(game.options.keyAttack, false);
            return Result.DONE;
        }
        sneak(game, true);
        if (stage == 0) {
            selectTool(game, state);
            stage(1);
        }
        Aim aim = Nav.looking(new Terrain(game), eye(p), Nav.x(cell), Nav.y(cell), Nav.z(cell));
        if (aim != null) face(p, aim);
        boolean on = pointsAt(game, Nav.x(cell), Nav.y(cell), Nav.z(cell), -1);
        set(game.options.keyAttack, on && timer >= 2);
        timer++;
        if (timer < 600 && (on || timer < 20)) return Result.BUSY;
        set(game.options.keyAttack, false);
        return Result.FAILED;
    }

    /** Jumps and places a block underfoot. Done when standing on it. */
    Result rise(Minecraft game, long cell, String id) throws Failure {
        Player p = game.player;
        int y = Nav.y(cell);
        if (stage == 0) {
            sneak(game, true);
            if (!hold(game, id)) return timer > 40 ? Result.FAILED : Result.BUSY;
            ClientApi.face(p, ClientApi.yaw(p), 90);
            stage(1);
            return Result.BUSY;
        }
        timer++;
        boolean placed = matches(game, cell, id);
        if (placed) set(game.options.keyUse, false);
        if (placed && Math.abs(p.getY() - y - 1) < 0.01) {
            set(game.options.keyJump, false);
            return Result.DONE;
        }
        set(game.options.keyJump, !placed && timer > 2 && p.getY() < y + 0.5);
        if (!placed) set(game.options.keyUse, p.getY() > y + 1.02 && pointsAt(game, Nav.x(cell), y - 1, Nav.z(cell), 1));
        if (timer < 40) return Result.BUSY;
        rest(game);
        return Result.FAILED;
    }
}
