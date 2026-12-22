# Data flow

[Setup](../README.md) · [Controls](controls.md) · [Build plan](plan.md)

## Launcher

Rust reads the supported versions from [targets.json](../bridge/targets.json). Gradle uses the same file to select the game APIs, drawing code, menu, input hooks and Java bytecode level. Each Fabric jar declares one exact game version. Older targets use intermediary mappings. The instruments and wire format live in the shared Java sources.

Profiles use generated directory names. Display names never become paths. Before launch, the worker takes a library lock and installs the matching jar in the instance. The bundled [PortableMC](https://github.com/theorzr/portablemc) executable handles Microsoft sign-in, game files, Java selection and process startup. On Apple silicon, 1.16.5 and 1.18.2 use pinned Azul runtimes with LWJGL 3.3.3. The worker verifies the runtime archive before extraction.

The UI receives progress events, player names, UUIDs and short-lived sign-in codes. It never displays launch arguments. See [local data](launcher.md#local-data) for account storage. Map and Live work independently of the launch process.

## Saved worlds

`World::open` reads the first 4 KiB of each Anvil region into an index of occupied chunks grouped by 128 × 128 block tiles. The reader uses Euclidean division so the block immediately west of zero lands in chunk −1, region −1.

`World::chunk` checks sector boundaries and stored coordinates, decompresses inline or external records and unpacks the section palettes. It accepts gzip, zlib, raw NBT and Java LZ4 block streams. A decoded record is limited to 16 MiB. Each chunk can use nested `Level.Sections` (1.16–1.17) or `sections[].block_states` (1.18 onward). The reader normalizes compact IDs, wrapped strings and property compounds before unpacking indices. It reports saved properties only. Omitted defaults stay omitted. Empty legacy region files have no chunks. A partial header raises a warning.

One worker fills a bounded tile queue. Each tile stores its own state palette, heights and pixels. The UI uploads nearest-filtered textures and evicts the least recently used entries above 320 tiles. Search compiles a group or exact ID and optional property predicates. It tests each palette entry once and skips sections without matches. Search has its own worker and keeps a heap of the 64 closest matches. Dropping the search receiver cancels it at the next progress update. The CLI shares the same decoder.

The PNG writer renders one row of tiles at a time. The desktop app buffers the compressed result before creating a new file, so a decoding failure leaves no partial image. Opening a world never writes to it.

## Live game

The Fabric hooks read the local client at the end of each tick, handle shortcuts and draw during HUD extraction. The game owns movement, simulation and server connections.

The client and Rust reader share [one block list](../bridge/src/main/resources/asymptotic-groups.txt). An enabled scan visits up to 2,048 positions per client tick in order of squared distance. It reuses a mutable position and caches registry names by block identity. A dense sweep ends at 32 matches. An empty 24-block sphere takes 29 ticks. Each tick rechecks displayed blocks against the current radius, chunk availability and ID. A world change drops the pending results and clears the registry cache.

When an instrument is active, the mod sends a version 1 JSON snapshot over nonblocking UDP to `127.0.0.1:42781`. Each datagram carries a random session ID, sequence number, dimension, local position and yaw. Radar adds names, positions and available latency. The probe adds coordinates, block ID, state properties, light and signal values. Optional scan fields carry the group or exact ID, completion flag and up to 32 block positions. No game account credentials or server addresses are included.

This is a one-way, unauthenticated local link. Other local programs can receive or forge datagrams. The Rust receiver validates frames, rejects reordered ticks in the current session and clears data after 1.5 seconds of silence. Movement history spans 100 ticks. Signal history spans 200. A new dimension or session clears both. Traces stay in memory unless copied.
