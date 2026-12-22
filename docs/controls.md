# Controls

[Setup](../README.md#setup) · [Launcher](launcher.md) · [Data flow](architecture.md)

## Find a build

1. Press **F8** and choose **Storage**. Follow the heading and XYZ on the HUD.
2. Press **Alt B** to pin the closest result, even behind a wall. Inspect its state and signal as you move. Release with **Alt P**.
3. In **Live**, select a square to see its relative height. Copy its coordinates. In **Map**, open the same save and dimension, paste the coordinates and press Enter to reveal the slice.
4. Choose **Storage** on the map to find more containers across the entire saved dimension.

The live scan covers a 24-block sphere around your feet. It keeps up to 32 nearby matches, checks them every client tick and sweeps again as you move. Only blocks in loaded chunks are visible. Servers that replace hidden ores determine what the client can see. Map reads local snapshots. Neither tool reports a chest’s contents.

| Group | Targets |
| --- | --- |
| Valuables | Diamond and emerald ores, ancient debris, diamond, emerald and netherite blocks |
| Storage | Chests, barrels, hoppers, dispensers, droppers and all shulker box colors |
| Redstone | Wire, repeaters, comparators, observers, pistons, sensors and other circuit components |
| Portals | Portals, end frames, gateways, respawn anchors and lodestones |
| Spawners | Spawners, trial spawners and vaults |

See the [exact IDs](../bridge/src/main/resources/asymptotic-groups.txt). Use **F8 → Find same** to scan for the block under your crosshair, including modded IDs. If you’re aiming into air, the pin supplies the ID. Choose **Stop scan** or select the same group again to clear it.

## Map

Pick a world from **Map**, drop a save folder or press **Ctrl O** (**Cmd O** on macOS). The map opens near the saved chunk closest to the origin. North is up.

| Action | Control |
| --- | --- |
| Pan or zoom | Drag or scroll over the map |
| Jump | Enter X Z or X Y Z. Spaces and commas work. Decimal positions round down |
| Inspect | Click a block. Copy includes the coordinates, ID and state |
| View a layer | Select Slice. Drag the Y value or click to type |
| Show chunk boundaries | Toggle Chunks |
| Find buried blocks | Choose a group or search for `repeater`, `repeater[delay=4]` or `#redstone[powered=true]` |
| Search from a selection | Click Find same to match the ID across all states |
| Jump to a match | Click a gold marker or a row to open its slice. Clear removes all markers |
| Export | Save PNG to a new file. One pixel represents one block |

Search counts all matches and shows the nearest 64 by horizontal distance from the map center when the search began. Markers share a column on the surface. In a slice, only results at that Y appear. Property filters match saved keys. Use [survey](../README.md#scripting) for all coordinates.

Surface shows the highest saved non-air block in each column, including foliage, water and Nether roof blocks. A slice shows saved air in charcoal. Unsaved terrain is transparent. Colors are approximate. Click for the saved state. Compact palettes can omit default properties that the live game displays. Export covers the visible rectangle up to 8,192 blocks on each side, without controls or grid lines.

Use **World**, **Nether** or **End** to switch between saved dimensions. Open a custom dimension’s `region` directory directly. **Reload** rebuilds the index. **Worlds** returns to the save list.

## In game

Press **F8** to open or close the tool menu. Aim at a block first to pin it from the menu. On macOS, use Option for Alt.

| Key | Action |
| --- | --- |
| Alt I | Toggle the crosshair inspector. Turning it off clears the pin |
| Alt P | Pin the targeted block or release the pin |
| Alt S | Cycle through the five block groups and off |
| Alt B | Pin the nearest scan hit |
| Alt C | Show facing, XYZ, chunk and local coordinates, and the equivalent portal X/Z |
| Alt R | Toggle player radar |
| Alt T | Cycle targets alphabetically, then return to nearest |
| F1 | Hide the game HUD |

The compass converts Overworld X/Z to the Nether by dividing by eight and rounding down. In the Nether, it multiplies by eight. These are starting coordinates for linking portals.

The radar turns with you. Up is forward. Choose 48, 96 or 192 blocks in the menu. The default is 96. The edge shows the direction of more distant players. The label gives three-dimensional distance and relative height. A white marker identifies a selected target. The HUD shows the nearest 128 loaded remote players at most.

## Live

The desktop radar keeps north up. Blue squares are blocks and gold markers are players. The nearest scan result is highlighted until you select one. Scroll to set the radius, filter by name and select a player to see their trail, coordinates, horizontal speed and latency when available. Speed averages horizontal travel over ten continuous samples at 20 client ticks per second. Selecting a player here leaves the in-game target alone.

Pin a wire, then run your circuit. **Input** is the strongest neighboring signal. **Signal** uses the block’s power level, then its powered flag as 0 or 15, then input if neither property exists. **High** measures the last complete nonzero pulse in client ticks. **Period** measures the time between rising edges. A sampling gap resets the measurements. **Copy CSV** copies the plotted tick and signal pairs. Missing samples leave gaps. Client ticks may miss server-side transitions.

If Live waits for a connection, enable an instrument and resume play. The singleplayer pause screen stops sampling. Keep one instrumented client and one workbench open on the same computer. Close any other listener on UDP port 42781 and press Retry if the port is occupied.
