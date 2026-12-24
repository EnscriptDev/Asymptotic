package dev.enscript.asymptotic;

import com.mojang.blaze3d.platform.InputConstants;
import dev.enscript.asymptotic.Mcp.Failure;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Turns the key names agents write into GLFW key or mouse button codes. */
final class Keys {
    static final int SHIFT = 340, CONTROL = 341, ALT = 342, SUPER = 343, ENTER = 257;
    private static final Map<String, String> ALIASES = new HashMap<>();

    static {
        String[][] aliases = {
            {"shift", "left.shift"}, {"lshift", "left.shift"}, {"rshift", "right.shift"},
            {"ctrl", "left.control"}, {"control", "left.control"}, {"lctrl", "left.control"}, {"rctrl", "right.control"},
            {"alt", "left.alt"}, {"option", "left.alt"}, {"lalt", "left.alt"}, {"ralt", "right.alt"},
            {"cmd", "left.win"}, {"command", "left.win"}, {"super", "left.win"}, {"meta", "left.win"}, {"win", "left.win"},
            {"esc", "escape"}, {"return", "enter"}, {"del", "delete"}, {"spacebar", "space"}, {"bksp", "backspace"},
            {"pgup", "page.up"}, {"pgdn", "page.down"}, {"page.dn", "page.down"},
            {"arrow.up", "up"}, {"arrow.down", "down"}, {"arrow.left", "left"}, {"arrow.right", "right"},
            {"left.click", "mouse.left"}, {"right.click", "mouse.right"}, {"middle.click", "mouse.middle"},
            {"lmb", "mouse.left"}, {"rmb", "mouse.right"}, {"mmb", "mouse.middle"},
        };
        for (String[] a : aliases) ALIASES.put(a[0], a[1]);
    }

    static final class Key {
        final boolean mouse;
        final int code;

        Key(boolean mouse, int code) {
            this.mouse = mouse;
            this.code = code;
        }
    }

    private Keys() { }

    /**
     * Accepts a binding name such as key.inventory, which presses whatever key the user bound to it,
     * or a key such as w, space, left_shift, escape, f3, enter, mouse.left.
     */
    static Key resolve(Minecraft mc, String name) throws Failure {
        String n = name.trim().toLowerCase(Locale.ROOT);
        for (KeyMapping mapping : mc.options.keyMappings) {
            if (!mapping.getName().equals(n)) continue;
            Key key = of(InputConstants.getKey(mapping.saveString()));
            if (key == null) throw new Failure(name + " is not bound to any key");
            return key;
        }
        n = n.replace(' ', '.').replace('_', '.').replace('-', '.');
        if (n.startsWith("key.") && !n.startsWith("key.keyboard.") && !n.startsWith("key.mouse."))
            throw new Failure("No key binding is named " + name + ". Bindings look like key.inventory, key.jump or key.hotbar.1");
        n = ALIASES.getOrDefault(n, n);
        String full = n.startsWith("key.") ? n : n.startsWith("mouse.") ? "key." + n : "key.keyboard." + n;
        try {
            Key key = of(InputConstants.getKey(full));
            if (key != null) return key;
        } catch (IllegalArgumentException ex) {
            // Fall through to the message below.
        }
        throw new Failure("Unknown key " + name + ". Use a key such as w, space, left_shift, escape, enter, f3 "
                + "or mouse.left, or a binding such as key.inventory");
    }

    private static Key of(InputConstants.Key key) {
        if (key.getValue() < 0) return null;
        return new Key(key.getType() == InputConstants.Type.MOUSE, key.getValue());
    }

    /** GLFW modifier bits for the modifier keys among the held keys. */
    static int modifiers(Iterable<Integer> held) {
        int mods = 0;
        for (int key : held) {
            if (key == SHIFT || key == SHIFT + 4) mods |= 1;
            else if (key == CONTROL || key == CONTROL + 4) mods |= 2;
            else if (key == ALT || key == ALT + 4) mods |= 4;
            else if (key == SUPER || key == SUPER + 4) mods |= 8;
        }
        return mods;
    }

    static int button(String name) throws Failure {
        switch (name.trim().toLowerCase(Locale.ROOT)) {
            case "left": return 0;
            case "right": return 1;
            case "middle": return 2;
            default: throw new Failure("button must be left, right or middle");
        }
    }
}
