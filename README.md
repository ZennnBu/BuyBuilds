# BuildMarket

A Paper plugin for a Vault-powered schematic building marketplace.

## Target
- Paper 1.21.11
- Java 21 bytecode (runs on supported newer Java runtimes)
- Vault + a compatible economy provider for purchases
- No WorldEdit dependency

## Schematic folder
On first startup the plugin creates:

```text
plugins/BuildMarket/
├── schematics/
├── config.yml
├── buildings.yml
└── data.yml (created by later purchase modules)
```

Place schematic files in `schematics/` and configure listings in `buildings.yml`:

```yaml
buildings:
  small-house:
    name: "&aSmall House"
    description: "&7A starter home"
    file: "small-house.schem"
    category: "Houses"
    price: 500.0
    enabled: true
```

Supported formats planned: Sponge `.schem` and legacy `.schematic`. The native readers and paste engine are being developed; this first repository milestone establishes the plugin project, configuration, folder setup, Vault hook and CI build.

## Commands
- `/buildmarket`
- `/buildmarket status` (admin)
- `/buildmarket reload` (admin)

## Build
Run `gradle clean build`. GitHub Actions uploads the compiled JAR as the `BuildMarket-JAR` artifact.


## Current milestone
The initial plugin bootstrap is committed. The CI workflow has been corrected and will compile the project on the next push. The marketplace GUI, wand selection, native schematic readers, rotation, and safe paid paste pipeline are the next implementation milestones.
