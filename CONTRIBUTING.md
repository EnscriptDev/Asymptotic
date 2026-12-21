# Contributing

Start with [setup](README.md#setup) and the [data flow](docs/architecture.md). Keep each change small enough to review with its tests.

## Checks

From the repository root, run the checks for the components you touched.

```sh
cargo fmt --check
cargo clippy --all-targets --locked -- -D warnings
cargo test --locked
bridge/gradlew -p bridge build
node --check docs/terrain.js
```

For map changes, add a generated fixture in `tests/anvil.rs`. Include negative coordinates or a section boundary. Keep personal saves, game files and captured player data out of Git.

For live changes, run `bridge/gradlew -p bridge runClient` with JDK 25. Create a disposable world, inspect and pin a block, then compare its state with `survey get` after closing the world. Check that pausing clears stale readings. Test player changes with a second client on a server you control.

For the site, open `docs/index.html` directly. Check a narrow phone, desktop, keyboard focus and reduced motion. GitHub Pages serves `main` from `/docs`.

## Pull requests

Describe the problem, the change and what you verified. Include a screenshot for UI changes or a repeatable measurement for performance claims. Keep the reader read-only and the live link one-way. Use original artwork and preserve the [license](LICENSE).
