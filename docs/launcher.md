# Launcher

[Setup](../README.md#setup) · [Downloads](https://enscriptdev.github.io/Asymptotic/downloads.html) · [Controls](controls.md)

## First launch

Extract the archive before running it. Open `Asymptotic.app` on macOS, `asymptotic.exe` on Windows or `asymptotic` on Linux. Keep the executables, licenses and bridges together. The macOS builds are ad hoc signed and lack Apple notarization. Windows builds are unsigned. Compare the archive with the release’s SHA-256 checksums before opening it.

Select **Sign in with Microsoft** and then **Copy code and sign in**. Paste the code into the Microsoft page in your browser. Return to the launcher when the browser confirms sign-in. Click your player name to add, switch or sign out of accounts. **Play demo** is available while signed out.

## Instances

Use **New instance** to choose a version and name. Each instance has separate options, saves, mods and logs. Its version stays fixed so switching servers never upgrades a save. Use **Folder** to find the instance on disk.

- **Settings** changes the name and maximum Java heap (1–32 GiB, default 4). For quick join, enter a hostname or IPv4 address such as `play.example.org:25565`. Leave it blank to start at the title screen. Save the settings before launching.
- **Check and install files** prepares the selected game without starting it. An internet connection is needed to download missing files.
- **Mods** copies local jars into the instance. Use compatible Fabric mods from trusted sources and include their dependencies. Switching one off renames it to `.jar.disabled`. Use **Refresh** after external changes. The launcher manages `asymptotic.jar` itself.

## Local data

| Platform | Default location |
| --- | --- |
| macOS | `~/Library/Application Support/Asymptotic` |
| Windows | `%APPDATA%\Asymptotic` |
| Linux | `$XDG_DATA_HOME/Asymptotic` or `~/.local/share/Asymptotic` |

Set `ASYMPTOTIC_HOME` to an absolute path for a separate library. The launcher shares assets, libraries and runtimes across instances. PortableMC stores sign-in tokens in `accounts.json` in this directory. Keep it private. Back up individual instance folders with the game closed. To update, replace the application and keep the data directory.

## Troubleshooting

- **Launch failed** — open **Folder → logs → latest.log**. Disable recently added mods, check the exact game version and retry **Check and install files**. Only launch one game per library at a time.
- **No tools** — confirm the instance uses Fabric and has one copy of the matching jar. On 1.16.5 for macOS the bundled mod skips an unsupported window icon call that triggers GLFW 65548.
- **World missing** — open **Map** and drag the save folder into the window. Automatic discovery covers Asymptotic and common Minecraft, Prism and MultiMC locations.
