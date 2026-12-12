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

Rotation controls and richer previews are follow-up work; this build currently pastes at the clicked anchor with no interactive rotation GUI.


## Recent implementation batch
- Added category cycling and page navigation in the marketplace GUI.
- Added 0/90/180/270-degree rotation selection (sneak + right-click with the paid wand).
- Added world-height and world-border checks before placement.
- Pending purchases are refunded if a player disconnects before placement.
- Failed or cancelled placements clear their rotation state and refund the purchase.
