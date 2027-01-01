# Configuration

Everything is in `config/livelylighting`. `livelylighting.json` has the options, and the folders next to it say what gives light.

The server and each client read their own files, so give your players the same files as the server. `/ll reload` reads the files of the server again, or your own in singleplayer. Clients read theirs when the game starts.

- [Options](#options)
- [Definitions](#definitions)
- [Tags](#tags)
- [Lights on Point Blank guns](#lights-on-point-blank-guns)

## Options

You can also change an option in game with `/ll config <option> <value>`. If the mod can't read `livelylighting.json`, it renames the file to `livelylighting.json.broken` and writes a new one.

### General

| Option | Default | What it does |
| --- | --- | --- |
| `enable` | `true` | Turns the mod on or off. |
| `lighting_mode` | `hybrid` | `client`: the game of each player draws the light. `server_blocks`: the server places invisible light blocks. `hybrid`: like `client`, plus light blocks for players without the mod. Only the server's value counts. |
| `spotlight_block` | `true` | `false` on a server: the spotlight block is left out, so players can join without the mod. The server lights them with light blocks (`hybrid` or `server_blocks`). Needs a restart. |
| `max_light_sources` | `500` | The most lights at once. |
| `auto_detect_block_light` | `true` | An item gives light if its block does. |
| `auto_detect_blacklist` | `["minecraft:light"]` | Items that the option above skips. |
| `enchanted_items_glow` | `true` | Enchanted items give a little light. |
| `fire_aspect_glow` | `true` | Whoever holds a Fire Aspect weapon gives light. |
| `enable_entity_lights` | `true` | The entities in `entity_definitions` give light. |
| `burning_entity_lighting` | `true` | Everything that burns gives light. |
| `creeper_lighting` | `true` | Creepers light up before they explode. |
| `tnt_lighting` | `true` | Lit TNT flashes. |
| `glowing_effect_lighting` | `true` | The Glowing effect gives light. |
| `curios_lighting` | `true` | Items in Curios slots give light. |
| `frame_lights_off_when_powered` | `true` | A redstone signal into the block behind an item frame turns the frame's light off. |
| `light_source_colors` | `true` | Light blocks take the color of their source, with Colorful Lighting. |
| `enable_particles`, `enable_sounds` | `true` | Held lights have particles and sounds. |
| `toggle_sounds` | `true` | Flashlights and lasers click when they are switched. |
| `toggle_sound_on`, `toggle_sound_off` | a lever click | Those sounds, as `sound:volume:pitch`. |
| `beam_zoom` | `true` | Sneak and scroll to zoom a flashlight that has a `zoom`. |
| `smoothing` | `true` | The light of players fades in and out. |
| `smoothing_all_entities` | `false` | The same for mobs and items. |
| `fade_in_rate`, `trail_decay_rate` | `2` | Light levels gained and lost per tick. |

### Gameplay

| Option | Default | What it does |
| --- | --- | --- |
| `gameplay_light` | `true` | Dynamic light counts for mob spawning, snow, ice and crops. |
| `gameplay_light_occlusion` | `true` | That light stops at walls. |
| `gameplay_light_max_sources` | `256` | The most lights that count in each world. `0` is no limit. |

### Ships and contraptions

| Option | Default | What it does |
| --- | --- | --- |
| `vs_support` | `false` | Lights on Valkyrien Skies ships. Turn it on for the server and every client. |
| `max_lamps_per_ship` | `32` | How many lamps of a ship or contraption light the world, brightest first. `0` is no limit. |
| `lamps_scale_with_ships` | `true` | Lamps on an enlarged ship reach further. |
| `light_blocks_are_lamps` | `false` | Light blocks on ships count as lamps. |
| `ship_fire_lights` | `true` | Burning ships give light. |
| `clean_copied_ship_lights` | `true` | Removes the mod's light blocks from copies of a ship. |

### Lasers seen from far away

| Option | Default | What it does |
| --- | --- | --- |
| `far_lasers` | `true` | Players see lasers even if the holder is too far away to be seen. |
| `far_laser_view` | `512` | How close such a laser has to pass, in blocks. |
| `far_lasers_per_player` | `16` | The most of them for each player. |
| `far_laser_interval` | `5` | Ticks between two updates. |

### Light blocks

These only matter where the server places light blocks.

| Option | Default | What it does |
| --- | --- | --- |
| `light_update_interval` | `1` | Ticks between two updates. |
| `unlit_entity_check_interval` | `2` | How often dark mobs are checked for a new light, in updates. |
| `max_ignitions_per_tick` | `10` | The most new lights per update. `0` is no limit. |
| `distance_lod` | `true` | Lights far from all players update less often. |
| `lod_start_distance` | `32` | Where that starts, in blocks. |
| `lod_distance_step` | `16` | Every so many blocks further, a light waits one more update. |
| `lod_max_interval` | `8` | The longest wait, in updates. |
| `light_cull_distance` | `0` | Lights further from all players than this go out. `0` is never. |
| `small_ship_updates_per_tick` | `6` | How many small ships get new light per tick. `0` is no limit. |
| `small_ship_max_blocks` | `8` | The largest size of a small ship, in blocks. |

### Graphics

These options are in the `client` group, so the command calls them `client.renderer` and so on. There are two ways to draw the light. `shader` is much faster, but needs Colorful Lighting and Embeddium and no shader pack. `lightmap` always works.

| Option | Default | What it does |
| --- | --- | --- |
| `renderer` | `auto` | `auto`, `shader`, `lightmap` or `off`. |
| `falloff` | `diamond` | The shape of a light: `diamond` like a placed torch, or `round`. |
| `transmission` | `voxel` | `voxel`: light stops at walls and takes the color of stained glass. `off`: it shines through everything. |
| `lightmap_propagate` | `true` | The same for `lightmap`, with Colorful Lighting. |
| `draw_without_server` | `true` | Draws light on servers that don't have the mod. |
| `world_light` | `true` | Other mods on your client see the light too. |
| `map_refresh` | `true` | Xaero's maps are redrawn where a light has moved. |
| `rainbow_lights` | `true` | Rainbow lights change color. Off, they are white. |
| `rainbow_variety` | `true` | Each entity's rainbow light starts at its own color and runs a little faster or slower. Off, lights with the same definition change together. |
| `uv_reactive_entities` | `true` | The mobs in `uv_definitions` glow under a blacklight. |
| `hand_sway` | `0.5` | How far a held light trails behind when you turn, `0` to `1`. |
| `hand_bob` | `0.33` | How much a held light nods when you walk, `0` to `1`. |
| `lit_carriers` | `true` | Some lights also light what carries them, such as a kart. |
| `spot_holder_glow` | `6` | How brightly a flashlight lights its holder, `0` to `15`. |
| `spot_beams` | `false` | Flashlights and headlights have a faint beam in the air. |
| `spot_beam_opacity` | `0.06` | How visible that beam is, `0` to `1`. |
| `laser_beams` | `true` | Draws the beams of lasers. Off, you only see where they land. |
| `laser_beam_opacity` | `0.85` | How visible they are, `0` to `1`. |
| `laser_spot_reach` | `3.0` | How far the light at the end of a laser reaches, `0.5` to `8` blocks. |
| `laser_divergence` | `1.5` | How fast lasers get wider with distance, `0` to `20`. |
| `laser_optics` | `true` | Water, mirrors and crystals bend lasers. |
| `far_laser_beams` | `true` | Draws the lasers of `far_lasers`. |
| `frames_on_ships_are_headlights` | `true` | A light source in a glow item frame on a ship is a headlight. |
| `plain_frames_are_headlights` | `false` | The same for plain item frames. |
| `headlight_spill` | `10` | How brightly such a headlight lights the blocks next to it, `0` to `15`. |
| `headlight_spill_reach` | `4.0` | How far that reaches, in blocks. |
| `world_lamps_per_ship` | `8` | How many lamps in the world light one ship, `0` to `32`. |
| `scaled_lamp_max_reach` | `24` | How far lamps on an enlarged ship reach at most, `15` to `48` blocks. |

These change how much the light costs:

| Option | Default | What it does |
| --- | --- | --- |
| `shader_max_lights` | `16` | The most lights at once, up to `64`. |
| `shader_max_distance` | `64` | How far away lights are drawn, in blocks. |
| `light_path_update_ticks` | `1` | How often the walls around a moving light are checked, `1` to `10` ticks. Higher is faster. |
| `hold_new_lights` | `true` | New lights wait a moment, so that they don't shine through walls. |
| `lightmap_rebuilds_per_tick` | `12` | Chunk sections redrawn per tick. Lower is faster, but the light lags behind. |
| `lightmap_max_reach` | `15` | How far a light reaches at most, in blocks. |
| `lightmap_max_moving_lamps` | `32` | The most lamps on moving ships and contraptions. |

### Bloom

These options are in the `client` group too.

| Option | Default | What it does |
| --- | --- | --- |
| `bloom` | `false` | Everything that shines gets a soft glow. It stays off under a shader pack, and it needs OpenGL 3.3. |
| `bloom_strength` | `1.0` | How strong the glow is, `0` to `3`. |
| `bloom_threshold` | `0.3` | How bright a pixel of a light source has to be to glow, `0` to `1`. |
| `bloom_smoothing` | `true` | Keeps the glow from flickering while you move. |
| `bloom_daylight_fade` | `0.75` | How much of the glow daylight takes away, `0` to `1`. |
| `bloom_entities` | `true` | Glowing eyes, blazes, fire, particles and lasers glow too. |
| `bloom_screen_blocks` | `["waterframes"]` | Blocks that show a large picture, by id or by mod. They glow more weakly. |
| `bloom_screen_strength` | `0.15` | How strongly those glow, compared to a lamp. |

The bloom works with any resource pack, because it finds the bright parts of lamps and glowing mobs by itself. A PBR pack makes it more exact. Your own pack can say which pixels of a block, an item or a mob glow. They glow in the dark too, even if the block gives no light:

| File next to the texture | What it does |
| --- | --- |
| `<texture>_e.png` | The pixels you paint glow, as in OptiFine's emissive textures. |
| `<texture>_s.png` | The alpha channel says how much each pixel glows, as in labPBR. |

### Experimental

| Option | Default | What it does |
| --- | --- | --- |
| `experimental.cluster_growing` | `false` | Lights close to each other add a larger light between them. |
| `experimental.cluster_merge_distance` | `6.0` | How close they have to be, in blocks. |
| `experimental.max_influence_radius` | `3` | How many blocks beyond 15 the larger light can reach. |
| `client.cluster_merging` | `true` | Your client does this too. |
| `client.cluster_lamps` | `true` | So do lamps on ships and contraptions. |
| `client.max_merged_lights` | `12` | The most larger lights at once, up to `16`. |
| `experimental.ultra_smoothing` | `false` | Light blocks follow players more smoothly, at a higher cost. |
| `experimental.light_source_spacing` | `0.0` | How far a light moves before its light blocks do, in blocks. |

### Defaults for a modpack

"Reset to Defaults" in Embeddium's video settings can reset to the defaults of your modpack. Put them in `pack_defaults.json`, next to `livelylighting.json`, and only name what differs:

```json
{"client": {"falloff": "round"}}
```

## Definitions

Each `.json` file in these folders is one entry, and its name doesn't matter. Files that you change or delete stay that way after an update. If a folder is empty, its default files come back.

`item_id`, `entity_id` and `block_id` take an id or a pattern such as `regex:mymod:.*_lamp`.

### Shape and color

| Field | What it does |
| --- | --- |
| `shape` | `point` shines in all directions, `spot` is a beam, `laser` is a laser. |
| `cone_degrees` | The width of a beam. The default is 40. |
| `range` | The reach in blocks. The default is 32 for a beam and 1024 for a laser. |
| `color` | See below. Without it, Colorful Lighting decides. |

| Color | What it is |
| --- | --- |
| `"#FFAA00"` or `"orange"` | A color, or the name of a dye. |
| `"uv"` | A blacklight. |
| `"absorb"` | Takes light away. `"absorb:#00FFFF"` only takes those colors. |
| `"rainbow"` | Keeps changing. `"rainbow:8"` takes 8 seconds a round, and `"rainbow:8:0.5"` starts half a round later. |

### `item_definitions`

```json
{"item_id": "minecraft:spyglass", "light_level": 14, "shape": "spot", "cone_degrees": 35, "color": "#FFF2CC"}
```

Every file needs an `item_id` and a `light_level`. Besides shape and color, a file can have:

| Field | What it does |
| --- | --- |
| `water_sensitive` | `true`: water and rain put the light out. |
| `particles` | Up to three particles, with commas between them. |
| `activate_sounds`, `deactivate_sounds` | Up to three sounds each, as `sound:volume:pitch`. They play when you take the light out, and when water puts it out. |
| `nbt` | The item only gives light with this NBT, such as `{"on": true}`. |
| `color_nbt` | The name of an NBT tag of the item that holds the color. |
| `focus` | How much of a beam is fully lit, `0.05` to `1`. The default is `0.6`. |
| `zoom` | Lets players zoom a beam: `{"steps": 8, "wide": [60, 30], "tight": [12, 90]}`. The numbers are width and range. |
| `toggle_sound`, `toggle_sound_off` | The sounds when the light is switched on and off. `none` is silent. |

LambDynamicLights files in resource packs work too, for items that have no file here.

### `entity_definitions`

Every file needs an `entity_id` and a `light_level`. `glow`, from 0 to 15, makes the entity itself glow in the color of its light.

### `block_definitions`

These say how a block shines on a moving ship or contraption. Without a file, it shines like the placed block. Every file needs a `block_id`, and can have:

| Field | What it does |
| --- | --- |
| `light_level` | The brightness, if not that of the block. |
| `direction` | Where a beam points: `facing` for the front of the block, or a direction such as `north`. |
| `lit_property` | The block only shines while this block state is true, such as `lit`. |

### `uv_definitions`

These mobs glow under a blacklight. It needs Colorful Lighting.

```json
{"entity_ids": ["minecraft:spider", "regex:.*:(.*_)?scorpion", "#mypack:fluorescent"], "glow_color": "#3DFFD2"}
```

| Field | What it does |
| --- | --- |
| `entity_ids` | Ids, patterns and tags. |
| `glow_color` | A color or a dye. `none` keeps mobs dark that another file names. |
| `strength` | `0` to `4`. The default is `1`. |
| `min_brightness`, `max_brightness` | Only parts of the texture this bright glow, `0` to `1`. |
| `hue`, `hue_range` | Only parts of the texture near this color glow. The range is in degrees, 30 by default. |
| `textures` | Other textures that glow, such as a second layer of the mob. |

### `laser_definitions`

These blocks bend lasers.

```json
{"block_ids": ["minecraft:gold_block", "quark:*_corundum_cluster"], "effect": "mirror", "strength": 0.9, "color": "#FFD24A"}
```

| Field | What it does |
| --- | --- |
| `block_ids` | Ids, patterns and tags. `*` and `?` work as placeholders. |
| `effect` | `mirror`, `crystal` or `none`. |
| `strength` | How much of the light goes on, `0` to `1`. |
| `color` | Colors the light like stained glass. |

If two files name the same block, the first file by name counts. F3+T reads these files and `uv_definitions` again.

## Tags

| Tag | What it does |
| --- | --- |
| Item tag `livelylighting:flashlights` | Flashlights that need no file. |
| Item tag `livelylighting:belt_lanterns` | Items that fit the belt slot of Curios. |
| Block tag `livelylighting:headlights` | Headlights on ships and contraptions that need no file. |
| Item tags `livelylighting:light_level/3`, `6`, `9`, `12` and `15` | Items with that light level that need no file. |
| Entity type tags `livelylighting:light_level/3`, `6`, `9`, `12` and `15` | Mobs with that light level. |

## Lights on Point Blank guns

A light or laser on a gun shines if a file in `item_definitions` names the attachment:

```json
{
  "item_id": "regex:pointblank:.*",
  "nbt": {"as": [{"id": "pointblank:tactical_light", "on": true}]},
  "light_level": 14,
  "shape": "spot"
}
```

The key for swapping hands turns it on and off. Sneak to swap hands as usual.
