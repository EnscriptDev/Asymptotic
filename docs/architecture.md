# Data flow

[Setup](../README.md) · [Controls](controls.md) · [Build plan](plan.md)

## Saved worlds

`World::open` reads the first 4 KiB of each Anvil region into an index of occupied chunks grouped by 128 × 128 block tiles. The reader uses Euclidean division so the block immediately west of zero lands in chunk −1, region −1.

`World::chunk` checks sector boundaries and stored coordinates, decompresses inline or external records and unpacks the section palettes. It accepts gzip, zlib, raw NBT and Java LZ4 block streams. A decoded record is limited to 16 MiB. The reader expects modern `sections[].block_states`. Legacy saves and Bedrock databases need a different reader.

One worker fills a bounded tile queue. Each tile stores its own state palette, heights and pixels. The UI uploads nearest-filtered textures and evicts the least recently used entries above 320 tiles. Search has its own worker and keeps a heap of the 64 closest matches. Dropping the search receiver cancels it at the next progress update. The CLI shares the same decoder.

The PNG writer renders one row of tiles at a time. The desktop app buffers the compressed result before creating a new file, so a decoding failure leaves no partial image. Opening a world never writes to it.

## Live game

The Fabric hooks read the local client at the end of each tick, handle shortcuts and draw during HUD extraction. Asymptotic leaves authentication, movement, world simulation and server connections to the game.

When an instrument is active, the mod sends a version 1 JSON snapshot over nonblocking UDP to `127.0.0.1:42781`. Each datagram carries a random session ID, sequence number, dimension, local position and yaw. Radar adds names, positions and available latency. The probe adds coordinates, block ID, state properties, light and signal values. No game account credentials or server addresses are included.

This is a one-way, unauthenticated local link. Other local programs can receive or forge datagrams. The Rust receiver validates frames, rejects reordered ticks in the current session and clears data after 1.5 seconds of silence. Movement history spans 100 ticks. Signal history spans 200. A new dimension or session clears both. Traces stay in memory unless copied.
