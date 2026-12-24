# Contributing

Start with [setup](README.md#build) and the [data flow](docs/architecture.md). Keep each change small enough to review with its tests.

## Checks

From the repository root, run the checks for the components you touched.

```sh
cargo fmt --check
cargo clippy --all-targets --locked -- -D warnings
cargo test --locked
bridge/gradlew -p bridge -Pmc=1.20.1 build
node --check docs/terrain.js
```

For map changes, add a generated fixture in `tests/anvil.rs`. Include negative coordinates or a section boundary. Keep personal saves, game files and captured player data out of Git.

For scanner changes, run the Gradle build above. It includes `checkSweep` for the work limit, radius, filter changes, unloaded blocks and bearings. In a disposable world place a chest at a known position, scan Storage, pin it with Alt B, then compare Live with `survey SAVE get X Y Z`. Remove the chest and confirm the scan clears.

For launcher changes, point `ASYMPTOTIC_HOME` at an empty temporary directory. Build the complete bundle, create two instances and verify that a mod change in one leaves the other untouched. Keep account files, sign-in codes and raw launch arguments out of reports.

For agent control changes, run the Gradle build above. It includes `checkMcp` for both protocol eras, header and origin checks, and an HTTP round trip, and `checkPlan`, which plans routes and whole builds on made-up worlds. Start a client without a Microsoft account with `bridge/gradlew -p bridge -Pmc=1.20.1 runClient`, open a disposable world, connect an MCP client and call each tool. Check that menus work through `get_screen`, `click` and `input`, including the title screen, that `screenshot` returns the frame, that held `mouse.left` mines and shift-clicks move stacks, that `chat` returns command output, that `go_to` gets around a wall and through a raised doorway, that `build` makes a small house and leaves no scaffolding, that running it again places nothing, that the banner appears, that keys, typing, scrolling and the mouse do nothing while the agent is in control, that a click takes over without attacking, that every ending releases held keys, and that the game keeps running while its window is in the background.

For live changes, select the target with `-Pmc` and build with JDK 25. On Windows use `bridge\gradlew.bat`. Test the jar in `bridge/build/<version>/libs/` in a fresh Fabric instance. Create a disposable world, inspect and pin a block, then compare its state with `survey get` after closing the world. Check that pausing clears stale readings. Test player changes with a second client on a server you control.

Add game versions in [targets.json](bridge/targets.json). Put version-specific code in the smallest applicable adapter. Keep the wire format stable. Run `python3 scripts/package.py bridges` to build all targets and Prism imports. The desktop packaging step expects those jars in `dist/release/`.

For the site, open `docs/index.html` and `docs/downloads.html` directly. Check a narrow phone, desktop, keyboard focus and reduced motion. GitHub Pages serves `main` from `/docs`.

For a release, collect the four desktop archives, jars and Prism imports from one successful Bundles run in an empty folder. Update the download links, then run `python3 -B scripts/verify_release.py FOLDER`. It checks the contents against the version matrix and writes `SHA256SUMS`. Publish the matching files and verify their public digests before deploying Pages.

## Pull requests

Describe the problem, the change and what you verified. Include a screenshot for UI changes or a repeatable measurement for performance claims. Keep the save reader read-only and the live link one-way. Commands enter the game only through the MCP endpoint. Use original artwork and preserve the [license](LICENSE).
