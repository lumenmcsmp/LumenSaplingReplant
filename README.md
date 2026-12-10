# LumenSaplingReplant

![LumenSaplingReplant](docs/thumbnail.png)

Register the coordinates where you planted a sapling. When the tree grows and you chop it down, the sapling comes back on that exact block by itself: no player and no bot needed. Server-side only, so players don't need to install it.

## How it works
- Each registered spot is checked once every `checkIntervalTicks` (default 20). The checks are spread over the ticks, so the cost per tick is tiny, and it never loads a chunk: spots in unloaded chunks are simply skipped.
- A spot is replanted only when **all** of these hold: the block there is air, the block below can hold that sapling (vanilla `canSurvive`: dirt, grass, podzol, moss, mud...), and no log is left in the column above it (so a half-felled trunk never gets a sapling that cannot grow). It must stay that way for `replantDelayTicks` (default 40).
- It never touches anything else: a standing sapling, a growing or grown tree, or a block you put there are left alone. The tree grows exactly as in vanilla, the mod only acts once the spot is empty.
- For a 2x2 tree (dark oak, jungle, giant spruce), register all four saplings.

## Menu (no client mod needed)
`/lumensaplingreplant` (or `gui`) opens a chest window: one item per registered spot (**shift + click removes it**), a button that adds the sapling you are looking at, switches for replanting and particles, reload, and page arrows. Everything below is also there as commands.

## Commands (op, permission level 2)
| Command | What it does |
| --- | --- |
| `/lumensaplingreplant add` | Registers the sapling you are looking at |
| `/lumensaplingreplant add <x y z> [sapling]` | Registers coordinates. The type is read from the block there, or given (`minecraft:oak_sapling`) |
| `/lumensaplingreplant list [page]` | Lists spots with their status; each line has a clickable `[x]` to remove it |
| `/lumensaplingreplant remove <number>` | Removes by list number, no aiming needed |
| `/lumensaplingreplant remove pos <x y z>` | Removes by coordinates (current dimension; use `/execute in <dim> run ...` for another) |
| `/lumensaplingreplant remove look` | Removes the spot you are looking at |
| `/lumensaplingreplant clear confirm` | Removes every spot |
| `/lumensaplingreplant reload` | Re-reads the config |

Spots are saved in the world folder (`lumensaplingreplant.json`). Messages are English or Spanish depending on the player's client language.

## Config
`config/lumensaplingreplant.json`, created on first start:

```json
{ "enabled": true, "checkIntervalTicks": 20, "replantDelayTicks": 40, "clearHeight": 40, "particles": true, "maxSpots": 512 }
```

- `clearHeight`: how far above the spot to look for leftover logs (0 turns the check off).
- `particles`: happy-villager particles when a sapling comes back.

Requires Fabric API, Minecraft 26.3, Java 25.

## Tests
`./gradlew test` (unit) and `./gradlew runServerTest` (headless dedicated server on port 25856: replant, standing trunk, half-felled trunk, bad soil, unloaded chunks, list management).

Report issues: https://github.com/lumenmcsmp/LumenSaplingReplant/issues
