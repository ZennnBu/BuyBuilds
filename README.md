# BuildMarket

Paper 1.21.11 / Java 25 schematic marketplace. Vault is a soft dependency and a compatible economy provider is required for purchases. No WorldEdit dependency.

## Setup
1. Install Vault and an economy provider.
2. Start the server once to generate `plugins/BuildMarket/`.
3. Put schematic files in `plugins/BuildMarket/schematics/`.
4. Add each file and its price to `buildings.yml`.
5. Run `/buildmarket reload`.

## Player flow
`/buildmarket` -> click a listing -> Vault payment -> selection wand delivered -> right-click target block to paste.

The current native reader handles gzip-compressed Sponge-style palette schematics and a limited set of legacy numeric block IDs. Legacy .schematic files using unsupported numeric IDs, block metadata, tile entities, or unsupported NBT variants will not reproduce perfectly. Test copies of important worlds before production use.

## Admin
- `/buildmarket reload`
- `/buildmarket status`
- `/buildmarket wand` (admin selection wand prototype)
- `/buildmarket cancel` refunds an unplaced purchase
- `/buildmarket preview` reopens an already-selected placement confirmation screen

Players can rotate the paid placement wand by sneaking and right-clicking (0°, 90°, 180°, 270°). After selecting an anchor, a footprint outline and confirmation GUI are shown before blocks are placed. Sponge palette block states are preserved and directional states are rotated when supported. Legacy schematic support maps many common numeric block IDs, but legacy metadata, tile entities, inventories, signs, and every historical ID are not fully reproduced.


## Recent implementation batch
- Added category cycling and page navigation in the marketplace GUI.
- Added 0/90/180/270-degree rotation selection (sneak + right-click with the paid wand).
- Added world-height and world-border checks before placement.
- Pending purchases are refunded if a player disconnects before placement.
- Failed or cancelled placements clear their rotation state and refund the purchase.


## Current limitations
- Legacy schematic conversion is best-effort; block metadata and tile-entity/container contents are not fully restored.
- The preview is a footprint outline and dimensions, not a full ghost-block rendering.
- Always test schematic files on a copy of the target world before production use.


## Purchase safety
- A pending purchase is recorded in `data.yml` so an unfinished purchase can be refunded when its owner next joins after a server restart.
- The preview checks world allow-list, world height, world border, configured schematic size, and block overlap before enabling placement.
- BuildMarket selection wands cannot be dropped.
- Invalid, missing, or non-finite listing prices are rejected.
