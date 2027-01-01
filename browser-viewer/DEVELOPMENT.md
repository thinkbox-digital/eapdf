# Browser reader development

## Build

Before regenerating extension distributables, bump the reader minor version in
`package.json` and `package-lock.json` using the three-part format `1.x.0`. Rebuild
Full for Chromium and Firefox using one version per regeneration batch. Verification
rebuilds in that batch retain the chosen version. Keep local installation paths
stable; reload the extensions and reopen viewer tabs after updating their files.

Use the Node.js/npm versions listed in `package.json`, then run from this folder:

```sh
npm ci
npm run check
npm test
npm run package:beta
```

If the agent's Node runtime configures a read-only npm cache, run the commands
with `NPM_CONFIG_CACHE=/tmp/eapdf-npm-cache` to use a writable cache.

Full Chromium and Firefox packages appear in `releases/`. Run
`npm run build:even-more-lite` to build the Even More Lite variant from Main.

## Tests

`npm test` runs the full unit and Chromium suites. `npm run test:firefox` covers
Firefox. Run the independent PDF inspection checks with `npm run test:m1` using
the Python pins in `reference/requirements.txt`.
Activate an environment with those Python requirements before `npm test` so the
Chromium smoke tests can generate their PDF fixtures.
The inspection provenance records exact package versions and source hashes. After
changing those requirements, install the complete pins in an isolated CPython 3.12
environment and run `python -B reference/fixtures.py --write`. Review the manifest
and extracted-record differences, then run `npm run test:m1` and
`npm run fixtures:check` with that environment on `PATH`. Tests never refresh
their expected records automatically.
Browser tests need the corresponding browser and driver installed. Use
`CHROMIUM_PATH`, `FIREFOX_PATH` and `GECKODRIVER_PATH` when they are outside the default locations.

For PDF.js API and fixture details, see the [inspection contract](docs/inspection-schema.md).

### Local Linux Chromium tests

On the local Linux workstation, the agent command sandbox can deny Chromium's
socket setup and cause a `SIGTRAP` at startup. Run Chromium checks from a regular
terminal or use the approved outside-sandbox execution for that command. From
`browser-viewer/`, run the smoke test with a core limit for its process tree:

```sh
prlimit --core=0:0 -- npm run test:browser
```

Use the same prefix for other local Chromium checks. If outside-sandbox execution
is unavailable, run the applicable static or unit checks and report that browser
verification is pending.

Build uses TypeScript and PDF.js **6.5.438**.
PDF.js upstream commit: `0a4153349dc473ba950fc17941c5ca7eda43c1de`.
