# Asymptotic

[Download](https://enscriptdev.github.io/Asymptotic/downloads.html) · [Launcher](docs/launcher.md) · [Controls](docs/controls.md) · [Architecture](docs/architecture.md) · [Contributing](CONTRIBUTING.md)

A standalone Rust launcher and workbench for technical Minecraft Java Edition. Scan for hidden builds, trace a running circuit and map entire saves offline.

![Asymptotic launcher with the default 1.21.1 instance](docs/launcher.png)

## Setup

1. [Download the launcher](https://enscriptdev.github.io/Asymptotic/downloads.html) for macOS, Windows or Linux. Extract the whole archive and open Asymptotic.
2. Use the included **1.21.1** instance or choose **New instance**. Pick the exact version your server runs.
3. **Sign in with Microsoft** and press **Play**, or choose **Play demo**. The first launch downloads Java, Minecraft and Fabric. Full play requires a Java Edition license.
4. In a world, press **F8** to open the tools. On a Mac with media keys, use **Fn F8**.

| Java Edition | Game runtime |
| --- | --- |
| 1.16.5 | Java 8 |
| 1.18.2, 1.19.2, 1.20.1 | Java 17 |
| 1.21.1 | Java 21 |
| 26.1.2, 26.3, 26.4.1 | Java 25 |

Already use a launcher? [Download the matching jar or Prism ZIP](https://enscriptdev.github.io/Asymptotic/downloads.html#fabric). Place the jar in the instance’s `mods` directory with Fabric Loader 0.20.1, or import the ZIP in Prism. The HUD works independently. Fabric API and server plugins are optional.

## Field tools

Press **F8 → Storage** to find nearby containers. Press **Alt B** to pin the nearest one through terrain. Open **Live** to see its bearing, height difference and coordinates. Paste X Y Z into **Map** on the same local save to cut straight to its layer.

The scanner also finds valuables, redstone, portals, spawners and any block you point at. **Alt C** shows your position inside the chunk and calculates portal coordinates. See the [field guide](docs/controls.md) for groups and shortcuts.

## Workbench

- **Play** manages instances, accounts, mods, memory and quick join. See [files and troubleshooting](docs/launcher.md).
- **Map** opens local Java saves without a login. Select a world or drop a save folder onto the window. Inspect the surface or a Y level, find a block ID and export a PNG. Use a closed world or snapshot for consistent results.
- **Live** graphs 200 client ticks, measures pulse width and period, and tracks nearby players and their speed. Radar sees player entities the server sends to your client. Check server rules before using it.

## Agent control

While the game runs, the mod serves an MCP endpoint at `http://127.0.0.1:42782/mcp` so an agent can play. It reads the player, the open menu, blocks and screenshots, and sends keys, typing, clicks and camera turns, so it can do what a person at the keyboard can, in the world and in every menu. It also finds its own way to a position and builds a described structure in one call. Connect Claude Code with:

```sh
claude mcp add --transport http asymptotic http://127.0.0.1:42782/mcp
```

While the agent is in control a banner shows at the top of the screen and the game ignores your keys and mouse. Click in the game window to take control back. Agent control is in development and tested on 1.20.1. See [agent control](docs/architecture.md#agent-control) for the details.

## Scripting

The launcher includes `survey` in its executable directory. On macOS look inside `Asymptotic.app/Contents/MacOS`. On Windows use `survey.exe`. Replace `World` with a save or region directory.

```sh
./survey World check
./survey World get 5 66 6
./survey World find minecraft:repeater > repeaters.jsonl
./survey World find 'repeater[delay=4]' > slow.jsonl
./survey World find '#storage' > containers.jsonl
```

Each result is a JSON line with `x`, `y`, `z`, `id` and `state`. Diagnostics go to standard error. A failed scan returns a nonzero status even if it emitted partial results.

## Build

Install stable Rust with Cargo, Python 3.11+ and JDK 25. Set `JAVA_HOME` to that JDK. Use Xcode Command Line Tools on macOS or MSVC Build Tools on Windows. On Linux install development packages for X11, Wayland, OpenGL and xkbcommon, plus a desktop file portal.

```sh
git clone https://github.com/EnscriptDev/Asymptotic.git
cd Asymptotic
python3 scripts/package.py
```

The full launcher lands in `dist/` and archives in `dist/release/`. On Windows use `py -3` in place of `python3`. For Map, Live and the CLI alone, run `cargo build --release --locked` and use `target/release/`. See [Contributing](CONTRIBUTING.md) for single-version builds.

[BSD 3-Clause](LICENSE). Includes [PortableMC](https://github.com/theorzr/portablemc) under Apache 2.0. Independent project, unaffiliated with Mojang or Microsoft.
