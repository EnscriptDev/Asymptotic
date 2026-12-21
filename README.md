# Asymptotic

[Website](https://enscriptdev.github.io/Asymptotic/) · [Controls](docs/controls.md) · [Architecture](docs/architecture.md) · [Contributing](CONTRIBUTING.md)

Asymptotic pairs a Rust desktop workbench with a client-side Fabric mod for Minecraft Java Edition. Open a save with Minecraft closed, or keep the workbench next to the game.

- **Map** the surface, cut down to a single Y level, inspect block states and export a PNG.
- **Search** every saved section for a block ID. Jump to a result or pipe every match into a script.
- **Trace** a pinned block while you move. Inspect light, incoming power and the last 200 client ticks of signal.
- **Track** nearby players by name, position, distance and recent movement.

## Setup

### Desktop

Install [stable Rust](https://rustup.rs/) with Cargo and a native linker. On macOS, install the Xcode Command Line Tools. On Linux, install your distribution’s development packages for X11, Wayland, OpenGL and xkbcommon, plus a desktop file portal.

```sh
git clone https://github.com/EnscriptDev/Asymptotic.git
cd Asymptotic
cargo build --release --locked
cargo run --release --locked
```

Drop a Java Edition save onto the window. The reader targets the section format used since 1.18. It opens generated chunks in place, without a login, a running game or a world conversion. Use a closed save or snapshot for a consistent view.

### In game

Use **Java Edition 26.1.2**, **Fabric Loader 0.19.3 or newer** and **JDK 25**. Set `JAVA_HOME` to that JDK. The Gradle wrapper handles the build. Fabric API and server plugins are unnecessary.

```sh
cd bridge
./gradlew build
```

On Windows run `gradlew.bat build`. Copy `bridge/build/libs/asymptotic-0.1.0.jar` into the Fabric instance’s `mods` folder. Launch through your usual launcher. In Prism, create a separate 26.1.2 Fabric instance if your existing one uses Forge.

Press **Alt I** to inspect, **Alt P** to pin, **Alt R** for radar and **Alt T** to cycle targets. On macOS use Option. Open **Live** in the desktop app for the graph and searchable player list. The HUD also runs on its own.

Singleplayer and multiplayer use the same client data. Radar can locate players whose entities the game has received. Check the server’s rules before using it.

### macOS bundle

From the repository root with Rust and JDK 25 installed, run `./scripts/package-macos.sh`. It writes a locally signed `Asymptotic.app`, the Fabric jar and `survey` to `dist/`.

## Scripting

Run these from the repository root after the desktop build. Replace `World` with a path to a save or region directory. On Windows the executable ends in `.exe`.

```sh
target/release/survey World check
target/release/survey World get 5 66 6
target/release/survey World find minecraft:repeater > repeaters.jsonl
```

Each match is a JSON line with `x`, `y`, `z`, `id` and `state`. Diagnostics go to standard error. A failed scan returns a nonzero status, even if it emitted partial results.

[BSD 3-Clause](LICENSE). Independent project. Unaffiliated with Mojang or Microsoft.
