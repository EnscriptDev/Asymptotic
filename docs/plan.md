# Asymptotic build plan

Keep the game in charge of simulation and server connections. Give the expensive work to a standalone Rust application. Opening a save must work with Minecraft closed. Joining a world must work with the analysis window closed.

1. Index saved Anvil chunks by their region headers. Decode palettes and packed states on demand. Check negative coordinates, corrupt data, section boundaries and compression against generated fixtures.
2. Build a native map around the cursor. Pan, zoom, cut through the terrain, inspect exact states, find buried blocks and export results. Keep disk and decompression work off the render thread.
3. Add a client-only Fabric module for Java Edition 26.1.2. Show a compact inspector and player radar in game. Sample a pinned circuit every client tick. Send local snapshots to Rust without changing packets or requiring a server mod.
4. Give live data a separate view with player search, tracking and a signal history. Discard stale sessions. Treat local input as untrusted.
5. Ship a static GitHub Pages introduction with an original voxel illustration. Document setup, controls and contribution checks. Test packaged builds, data paths and layout.

Each step should leave an independently reviewable commit. Keep worlds, game libraries, accounts and generated build products out of source control.

## 0.2 release

- Launch isolated Fabric instances from Rust. Share only the library cache and account store. Provide demo play, Microsoft sign-in, Java provisioning, mod switches, a memory limit and quick join.
- Normalize old and new chunk layouts at the reader boundary. Preserve a single map, state query and export path for mixed saves.
- Compile a shared set of instruments against each supported version. Isolate rendering, input and game API changes in small adapters. Exercise the jars with matching runtimes.
- Make controls discoverable inside the game. Let desktop users open local saves and change dimensions directly. Keep manual folder selection available.
- Package clean Prism instances, individual Fabric jars and native downloads. Check metadata, archive contents and release URLs before sending users to them.

## 0.3 field tools

1. Share block groups between the game, offline map and CLI. Keep exact IDs usable for modded blocks.
2. Search loaded blocks within a fixed work budget. Show relative direction, height and coordinates in the HUD. Recheck results and discard stale worlds.
3. Make map results clickable, plot the same observations in Live and measure redstone pulses. Keep the game HUD useful with the desktop closed.
4. Exercise negative coordinates, world changes, partial network frames, dense scans and all eight builds. Walk through the packaged UI and verify public downloads.

## Agent control

1. Serve MCP from the Fabric mod over HTTP on `127.0.0.1` while a world is open. Answer with plain JSON. Check Host and Origin so web pages cannot send commands. Write the JSON-RPC layer by hand on the game's Gson and keep shared code Java 8 compatible.
2. Start with five tools: read player state, look at a position, walk to a position, use an item or block, and run a block scan. Run every action on the client thread. Settle how long actions report progress before adding more.
3. Develop against 1.20.1 in an offline client without a Microsoft account. Then build all eight targets.
4. Update the contribution rules and data flow to describe the command path.
