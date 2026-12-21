# Lively Lighting

Dynamic lighting for Forge 1.20.1 that knows Valkyrien Skies, Create contraptions and Colorful Lighting. Held torches, burning mobs, glowing items, lanterns on the belt and the lamps of moving ships and contraptions light the world; the world lights the ships that pass; the light has its source's colour where Colorful Lighting is installed. Spot lights (flashlights, headlights), lasers and blacklights are item or block definitions in JSON.

The light is shown one of two ways, with the same definitions and keys: the **server module** places `minecraft:light` blocks that every client sees (the costly way: a block change per cell a light crosses), and the **client module** draws the light with no block placed, in colour through Colorful Lighting, and in Embeddium's terrain shaders with no mesh rebuilt. Either side alone works, or both.

**Requires:** Minecraft 1.20.1, Forge 47.4+, Camafy 0.1.155+ wherever the mod is. **Optional:** Colorful Lighting 2.9.0+ (colours, light stopped by walls, blacklight, fluorescence), Embeddium (the shader renderer), Valkyrien Skies and Create (lamps on ships and contraptions), Curios (lights worn in a slot), Point Blank (lights and lasers on guns), Xaero's maps.

## Install

The jar in `mods` on the client, the server, or both; Camafy beside it. The configuration is written to `config/livelylighting/` at the first start: `livelylighting.json` and the folders `item_definitions/`, `entity_definitions/`, `block_definitions/`, `uv_definitions/`. With Embeddium the client keys are also a Lively Lighting page in the video settings.

## Features

### Who shows the light (`lighting_mode`)
`lighting_mode` in `livelylighting.json`, read by the server (the integrated one in singleplayer): `server_blocks` (the server places blocks for everyone), `client` (clients with the mod draw, others see nothing) or `hybrid` (default: blocks only where a player without the mod can see them, clients with the mod draw their own). The server tells each client the mode at login; a client's own value is never read by the server, so no player can make it place blocks. A client on a server without the mod draws what it can see (`client.draw_without_server`). Override for a run: `-Dlivelylighting.mode=...`.

### Carried, worn and burning lights
Items by `item_definitions/` (torches, lanterns, glowstone and the rest by default, with their particles and sounds when lit or put out), enchanted items (`enchanted_items_glow`), Fire Aspect (`fire_aspect_glow`), burning entities, swelling creepers, lit TNT, the Glowing effect, and entities by `entity_definitions/` (blazes, magma cubes, fireballs and firework rockets in flight, vexes, wardens, creakings, Spelunkery's thrown glowstick, Iron's Spells 'n Spellbooks' portal and other glowing spells, with its bottle of lightning, energized core and pyrium staff as items; defaults added later are written once into the folder and noted in its `added-defaults.txt`); a projectile that carries a lit item (a thrown glowstick) shines in flight as the item does. A block item that gives light when placed glows in the hand by itself (`auto_detect_block_light`; a lamp that needs redstone stays dark). With Curios, a lantern on the belt (`#livelylighting:belt_lanterns`, slot `belt`) hangs at the hip and lights its wearer (`curios_lighting`).

### Shapes: spot lights, headlights, lasers, blacklights
A definition may give its light a `shape`: `point` (vanilla's), `spot` (a cone, `cone_degrees`, `range`, pointing where the holder looks or where a block faces) or `laser` (a thin beam to whatever the holder points at, with a small light where it lands; client module only). `color` is `#RRGGBB`, a dye name, `uv` (a blacklight: needs Colorful Lighting 2.11.0+), `absorb` (takes light away instead) or `rainbow` (see below); `color_nbt` reads the colour per stack from its tag. An `nbt` condition applies a definition only to stacks whose tag holds the values (a flashlight switched by a script); `zoom` lets a spot light narrow and reach farther step by step with the mouse wheel while sneaking (`beam_zoom`); `focus` (0.05 to 1, default 0.6) is how much of a spot's cone is fully lit, the rest fading to its edge (1: a hard-edged disc). A light switched by its tag clicks for its holder and everyone near when it is switched on or off (`toggle_sounds`, `toggle_sound_on`, `toggle_sound_off`; a definition's own `toggle_sound` and `toggle_sound_off`, `none` for silence). Blocks in `block_definitions/` are headlights along their facing (the default makes an end rod one); so is a lit item in a glow item frame on a ship (`client.frames_on_ships_are_headlights`), and a redstone signal into the block a frame hangs on switches its light off (`frame_lights_off_when_powered`): a lever is a light switch, a daylight sensor makes night-only headlights.

Lasers reach `range` blocks (default 1024), are stopped by blocks and bodies, take the colour of stained glass and dim through tinted glass, show behind glass, spread with distance (`client.laser_divergence`), land on Distant Horizons' terrain beyond the held chunks, and are told to players whose client can't see the holder (`far_lasers`). A beam fades into the frame's fog as the blocks round it do (a weather's fog, water, blindness; `-Dlivelylighting.laserFog=false` for the old look). A light held in the hand trails a quick turn and nods with the walk (`client.hand_sway`, `client.hand_bob`).

To try a flashlight: `config/livelylighting/item_definitions/spyglass_flashlight.json` with `{"item_id": "minecraft:spyglass", "light_level": 14, "shape": "spot", "cone_degrees": 35, "range": 32, "color": "#FFF2CC"}`, then `/ll reload`.

### Point Blank guns
With Point Blank, an item definition with `"item_id": "regex:pointblank:.*"` and an `nbt` naming an attachment (`{"as": [{"id": "pointblank:tactical_light", "on": true}]}`) lights every gun carrying that attachment switched on; the swap-hands key with the gun in the main hand switches it (sneak for the plain swap). The beam or light starts at the attachment's lens under the barrel as Point Blank draws it, at the hip, aimed, swaying and recoiling with the gun, in first person and on other players, and goes along the barrel as drawn, landing where the drawn barrel points: for the holder along their first-person gun (its sway, bob, recoil, aim and sprint pose), for everyone else along the third-person gun in the holder's hands. Point Blank's first- and third-person poses differ (its sprint above all), and each viewer's beam follows the gun they see. In third person the barrel is followed within 40 degrees of the holder's look and the look past 60 (blended between): a body Point Blank never poses to aim, such as a Camafy NPC or a mob holding the gun hanging from the arm, keeps its beam on where it aims. A light on a gun can carry a `zoom` too (sneak and scroll with it lit).

### The spotlight block
The spotlight (`livelylighting:headlight`, the id it had as the headlight, so placed ones and items stay; two from four iron ingots, a block of clear glass and a redstone lamp) goes on any face of a block and throws a beam: off without a redstone signal, as bright as the strongest signal round it, or (set in its screen) full at any signal or always on. Dyes colour it and mix as on leather armour, a black dye makes a blacklight, a water bottle washes the colour out. A right click with an empty hand opens its settings: the beam from a wide flood to a narrow spot, a tilt and a turn of up to 45 degrees, the redstone mode. Broken, it keeps its settings. On a Valkyrien Skies ship the beam moves and turns with the ship (no light blocks are placed for it) and the lamp casts no shadow under the ship (it is in `camafy:ship_shadow_see_through`); on a Create contraption it shines as it was set when the contraption was put together. Many spotlights may light one room: with Colorful Lighting 2.14.12 every one in view is stopped by floors and walls (a beam past the slots of its slab size takes a smaller slab and is drawn as far as that slab reaches). A beam lights what its straight line reaches and goes round an edge by about three blocks.

### Moving structures
With `vs_support`, a Valkyrien Skies ship's lamps light the world as it moves (the brightest `max_lamps_per_ship` first), world lamps and other ships' lamps light the ship (`client.world_lamps_per_ship`), an entity on a ship lights the world, a burning ship gives light (`ship_fire_lights`); a Create contraption's lamps do the same. A ship built or scaled to another size carries lamps of that size (`lamps_scale_with_ships`, `client.scaled_lamp_max_reach`). A lamp turned into a ship goes on shining from the frame the world's block goes. Light blocks copied along by a schematic paste are cleaned up (`clean_copied_ship_lights`).

### Gameplay light
The server counts the dynamic light as the world's own (`gameplay_light`): mob spawning, snow and ice melting, crops and anything that asks how bright a place is see the carried and burning lights, stopped by walls and inside a spot's cone (`gameplay_light_occlusion`), `gameplay_light_max_sources` at most. Idle in `server_blocks` mode.

### Rainbow lights
`"color": "rainbow"` makes a light's colour run smoothly round the rainbow, red to yellow, green, cyan, blue, magenta and back, once in six seconds; `"rainbow:8"` takes eight seconds (two at least), `"rainbow:8:0.5"` starts half way round. The colour is worked out every frame where the light is drawn, from the game's time: nothing is sent, and every rainbow with the same period and phase on every client shows the same colour at once. With Colorful Lighting 2.14.13+ and the shader renderer it changes at full eight bits a channel (smooth); baked into meshes (the lightmap renderer, under a shader pack) it moves on every four ticks (`-Dlivelylighting.rainbowMeshTicks`), as each new colour relights the blocks round it. A group of lights that merge is a rainbow when all its coloured members are the same rainbow, else their colours mixed. Light blocks of the server module are plain light. An entity definition's `glow` (0 to 15) draws the entity itself at least that bright in its light's colour, brighter than the place round it. Other mods give a rainbow through Camafy (`LightSource.rainbow(seconds, phase)`). `client.rainbow_lights` off draws every rainbow in plain light. The pack's stonelings glow this way (`entity_definitions/quark_stoneling.json`: level 7, `rainbow:8`, glow 10), and MKW Mobility's karts with star power.

### Merged lights
Lights near each other add one larger light over their middle (`experimental.cluster_growing`, `experimental.cluster_merge_distance`; on the client `client.cluster_merging`, `client.cluster_lamps`, `client.max_merged_lights`): two torches side by side give three levels more than one, easing in and out as they join and part. Spot lights never merge.

### Fluorescence
Entities that glow under a blacklight whatever their colours, a scorpion among them: `uv_definitions/*.json` names entity types (ids, `regex:`, `#tags`), a `glow_color`, a `strength` and optionally the brightness or hue range of the texture that glows and extra `textures`. A file whose `glow_color` is `none` (or whose `strength` is 0) keeps the ids and tags it names dark whatever another file's regex matches. Drawn by Colorful Lighting 2.14.0+; `client.uv_reactive_entities` switches it off. Default files cover arachnids, jellyfish, crustaceans, fungi, bones, frogs and the mammals known to glow.

### Other mods' lights
A mod registers a `DynamicLightProvider` with Camafy's `light.DynamicLights` and its point and spot lights are drawn with this mod's own (MKW Mobility's karts' headlights); `DynamicLights.lightAt(level, pos)` tells any mod how much dynamic light reaches a place; a carrier may ask to be drawn lit by its light (`client.lit_carriers`). LambDynamicLights item files (`assets/<ns>/dynamiclights/item/*.json`) are read as definitions of the lowest priority. Xaero's minimap and World Map redraw the chunks a light left (`client.map_refresh`).

## Configuration

`config/livelylighting/livelylighting.json` (every key has a comment in the file; `/ll config <key> <value>` changes one in game):

- **General:** `enable`, `lighting_mode`, `max_light_sources` (500), `enchanted_items_glow`, `fire_aspect_glow`, `enable_entity_lights`, `creeper_lighting`, `tnt_lighting`, `burning_entity_lighting`, `glowing_effect_lighting`, `enable_particles`, `enable_sounds`, `smoothing`, `smoothing_all_entities`, `trail_decay_rate`, `fade_in_rate`, `auto_detect_block_light`, `auto_detect_blacklist`, `curios_lighting`, `light_source_colors` (clients are told what each light block stands for, so Colorful Lighting colours it), `frame_lights_off_when_powered`, `beam_zoom`, `toggle_sounds`, `toggle_sound_on` (`minecraft:block.lever.click:0.5:1.5`), `toggle_sound_off` (`minecraft:block.lever.click:0.5:1.15`).
- **Ships and contraptions:** `vs_support` (false), `light_blocks_are_lamps`, `lamps_scale_with_ships`, `max_lamps_per_ship` (32), `small_ship_updates_per_tick` (6), `small_ship_max_blocks` (8), `ship_fire_lights`, `clean_copied_ship_lights`.
- **Gameplay light:** `gameplay_light` (true), `gameplay_light_occlusion`, `gameplay_light_max_sources` (256).
- **Server module performance:** `light_update_interval` (1), `unlit_entity_check_interval` (2), `max_ignitions_per_tick` (10), `distance_lod` with `lod_start_distance` (32), `lod_distance_step` (16), `lod_max_interval` (8), `light_cull_distance` (0 = off).
- **Far lasers:** `far_lasers` (true), `far_laser_interval` (5 ticks), `far_lasers_per_player` (16), `far_laser_view` (512 blocks).
- **`client.`** (read by the client only): `renderer` (`auto`, `shader`, `lightmap`, `off`), `falloff` (`diamond`, `round`), `transmission` (`voxel`: light stopped by walls on the shader path; `off`), `shader_max_lights` (16), `shader_max_distance` (64), `lightmap_rebuilds_per_tick`, `lightmap_max_reach`, `lightmap_max_moving_lamps`, `lightmap_propagate`, `spot_beams` and `spot_beam_opacity` (a faint cone in the air), `laser_beams`, `laser_beam_opacity`, `laser_spot_reach`, `laser_divergence` (1.5 mrad), `far_laser_beams`, `hand_sway` (0.5), `hand_bob` (0.33), `draw_without_server`, `scaled_lamp_max_reach` (24), `frames_on_ships_are_headlights`, `plain_frames_are_headlights`, `world_lamps_per_ship` (8), `headlight_spill` and `headlight_spill_reach`, `lit_carriers`, `spot_holder_glow` (6), `map_refresh`, `cluster_merging`, `cluster_lamps`, `max_merged_lights` (12), `hold_new_lights`, `light_path_update_ticks` (1), `world_light`, `uv_reactive_entities`.
- **`experimental.`:** `ultra_smoothing`, `cluster_growing`, `cluster_merge_distance` (6.0), `max_influence_radius` (3), `light_source_spacing`.

**Definitions.** `item_definitions/*.json`: `item_id` (or `regex:`), `light_level`, `water_sensitive`, `particles` (up to 3), `activate_sounds` and `deactivate_sounds` (`id[:volume[:pitch]]`, up to 3), `shape`, `cone_degrees`, `range`, `color`, `color_nbt`, `nbt`, `zoom`, `focus`, `toggle_sound`, `toggle_sound_off`. `entity_definitions/*.json`: `entity_id`, `light_level`, `color`, `range`, `glow`. `block_definitions/*.json`: `block_id`, `shape`, `cone_degrees`, `range`, `color`, `direction` (`facing` or a fixed one), `lit_property`, `light_level`. `uv_definitions/*.json`: `entity_ids`, `glow_color`, `strength`, `min_brightness`, `max_brightness`, `hue`, `hue_range`, `textures`. A default file nobody edited is rewritten on load; an edited or deleted one is left alone (defaults added later are written once and noted in the folder's `added-defaults.txt`). A definition naming an entity or block this game doesn't have (its mod isn't installed) is left out and named in the log. Each side reads its own folder: the server's definitions decide its light blocks and `gameplay_light`, each client's the light it draws. Tags: `#livelylighting:headlights`, `#livelylighting:flashlights`, `#livelylighting:belt_lanterns`.

JVM switches for a run: `-Dlivelylighting.mode=`, `clientRenderer=`, `clientTransmission=off`, `clientMode=client`, `lightPathUpdateTicks=N`, `lampsScaleWithShips=false`, `keepShipLights=true`, `noLightSourceColors=true`, `shipLampBridgeMs=`, `laserBehindGlass=false`, `laserFromItem=false`, `gunBeamAlongBarrel=false`, `laserFog=false`, `laserClipCache=false`.

## Commands

| Command | What it does | Permission |
| --- | --- | --- |
| `/ll reload` | Reads every config file and definition again. | `livelylighting.command.livelylighting` (operator level 2) |
| `/ll purge` | Removes every light block of the mod from the world. | same |
| `/ll toggle [entity]` | Dynamic light on or off for an entity (yourself: everyone). | same for others |
| `/ll sound on\|off` | The sounds of your own lights, for everyone who hears them. | everyone |
| `/ll add <entity> <level>` · `/ll remove <entity>` | Force a light on an entity, or take it off. | same as reload |
| `/ll config <key> <value>` | Changes a setting in game; keys and values complete as typed, the current value marked "now". | same as reload |

## API

Through Camafy: `net.camacraft.camafy.light.DynamicLights` (`DynamicLightProvider`, `LightSource.point`/`spot`/`glow`/`rainbow`, `lightAt`). Nothing of Lively Lighting itself needs importing; a mod that wants lights depends on Camafy alone. Colorful Lighting's `DynamicLightSink` is what this mod draws through.

## Building

`./gradlew build` (Java 17, Forge 1.20.1) with Camafy published to mavenLocal first (`./gradlew publishToMavenLocal` in Camafy's folder); the jar lands in `build/libs`. The Point Blank compat builds against stubs of GeckoLib's model types in `src/pbstubs` (never packaged). The version history is `CHANGELOG.md`.

## Licence

MIT.
