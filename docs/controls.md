# Controls

[Setup](../README.md#setup) · [Data flow](architecture.md)

## Map

Drop a save or press **Ctrl O** (**Cmd O** on macOS). The map opens near the saved chunk closest to the origin. North is up.

| Action | Control |
| --- | --- |
| Pan or zoom | Drag or scroll over the map |
| Jump | Enter X and Z separated by a space or comma, then press Enter |
| Inspect | Click a block. Copy includes the coordinates, ID and state |
| View a layer | Select Slice. Drag the Y value or click to type |
| Show chunk boundaries | Toggle Chunks |
| Find buried blocks | Enter an exact ID such as `repeater`, then press Enter |
| Search from a selection | Click Find same to match the ID across all states |
| Jump to a match | Click its coordinates to open that slice |
| Export | Save PNG to a new file. One pixel represents one block |

Search counts all matches and shows the nearest 64 by horizontal distance from the map center when the search began. Use [survey](../README.md#scripting) for all coordinates.

Surface shows the highest saved non-air block in each column, including foliage, water and Nether roof blocks. A slice shows saved air in charcoal. Unsaved terrain is transparent. Colors are approximate. Click for the exact state. Export covers the visible rectangle up to 8,192 blocks on each side, without controls or grid lines.

To switch dimensions, open a dimension’s `region` directory. Look under `dimensions/minecraft/` in modern saves or `DIM-1` and `DIM1` in older ones. Reopen a save to refresh its index.

## In game

| Key | Action |
| --- | --- |
| Alt I | Toggle the crosshair inspector. Turning it off clears the pin |
| Alt P | Pin the targeted block or release the pin |
| Alt R | Toggle player radar |
| Alt T | Cycle targets alphabetically, then return to nearest |
| F1 | Hide the game HUD |

The radar turns with you. Up is forward. Its range is 96 blocks. The edge shows the direction of more distant players. The label gives three-dimensional distance and relative height. A white marker identifies a selected target. The HUD shows the nearest 128 loaded remote players at most.

## Live

The desktop radar keeps north up. Scroll to set the radius, filter by name and select a player to see their trail, coordinates and latency when available. Selecting a player here leaves the in-game target alone.

Pin a wire, then run your circuit. **Input** is the strongest neighboring signal. **Signal** uses the block’s power level, then its powered flag as 0 or 15, then input if neither property exists. **Copy CSV** copies the plotted tick and signal pairs. Missing samples leave gaps. Client ticks may miss server-side transitions.

If Live waits for a connection, enable an instrument and resume play. The singleplayer pause screen stops sampling. Keep one instrumented client and one workbench open on the same computer. Close any other listener on UDP port 42781 and press Retry if the port is occupied.
