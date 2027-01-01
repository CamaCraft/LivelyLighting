# Changelog

## 0.15.2 — 2026-12-31

### Changed

- Rainbow lights on entities no longer change color in step: each one starts at its own color and runs a little faster or slower. New option: `client.rainbow_variety`.
- Rainbow lights near each other keep their own colors. They blended into one merged light.

### Fixed

- Lamps seen through an Immersive Portals portal now have their bloom, behind glass and water too.
- A lamp boxed in stained glass on a Create contraption lights the world in the glass's color, as one on a Valkyrien Skies ship does.

## 0.15.1 — 2026-12-29

### Added

- The server setting `spotlight_block`. Turn it off and players can join without the mod again: the server lights them with light blocks. That server has no spotlight.

### Fixed

- In `hybrid` mode the server placed no light blocks for players without the mod.

## 0.15.0 — 2026-12-27

### Added

- Bloom: a soft glow around lamps, torches, flames, glowing mobs, particles and lasers. It works with any resource pack. A PBR pack makes it more exact, and what the pack marks as glowing glows in the dark too. Turn it on with `/ll bloom on` or in Embeddium's video settings.
- The item tags `livelylighting:light_level/3`, `6`, `9`, `12` and `15` give items that light level.

### Changed

- Needs Camafy 0.1.169 or later.

### Fixed

- Burning Valkyrien Skies ships also light the world for players whose own game draws the light.
- Glowing things over three blocks tall light the ground around them, such as the sculk tentacles of Iron's Spells 'n Spellbooks.

## 0.14.2 — 2026-12-26

### Fixed

- With Colorful Lighting 2.15.0 and later, slime, honey and the light filters of resource packs color lasers again.

## 0.14.1 — 2026-12-25

### Fixed

- The headlight block and a flashlight in an item frame no longer light the back of a wall in their beam. Needs Colorful Lighting 2.14.19 or later.

## 0.14.0 — 2026-12-24

### Added

- Lasers bend. Water refracts them, mirrors such as iron blocks reflect them, and crystals split them into colors. New option: `client.laser_optics`.
- Files in `config/livelylighting/laser_definitions/` set which blocks are mirrors and crystals.
- "Reset to Defaults" on the Lively Lighting page of Embeddium's video settings. Modpacks can set their own defaults in `pack_defaults.json`.

### Fixed

- A laser no longer takes the tint of a block it doesn't touch.

## 0.13.4 — 2026-12-15

### Added

- Glowing spells and summoned creatures from Iron's Spells 'n Spellbooks give light. So do its bottle of lightning, energized core and pyrium staff.

## 0.13.3 — 2026-12-13

### Added

- Rainbow lights: `"color": "rainbow"` in a definition, or `"rainbow:8"` for eight seconds a round. New option: `client.rainbow_lights`.
- Entity definitions can have a `glow` from 0 to 15. The entity itself then glows in the color of its light.

### Changed

- Needs Camafy 0.1.155 or later.

## 0.13.2 — 2026-12-12

### Changed

- The headlight block is now called the spotlight. Its id is still `livelylighting:headlight`.

### Fixed

- Pigs no longer glow when a definition names a mob from a mod that isn't installed.
- The server no longer places a light block on the far side of a floor or wall.
- Mobs spawn again under a floor of slabs or stairs that a beam shines on.

## 0.13.1 — 2026-12-09

### Fixed

- The headlight block no longer casts a shadow under a Valkyrien Skies ship.

## 0.13.0 — 2026-12-07

### Added

- New block: the headlight, a small lamp that throws a beam. Two are crafted from four iron ingots, colorless glass and a redstone lamp.
- A redstone signal turns it on and sets its brightness. It can also shine fully at any signal, or all the time.
- Dyes color it, black dye makes it a blacklight, and a water bottle washes the color out.
- Right-click it with an empty hand to set the width, tilt and turn of the beam.
- It keeps its settings when you break it, and works on Valkyrien Skies ships and Create contraptions.

### Changed

- Players now need the mod to join a server that has it.

## 0.12.5 — 2026-12-07

### Changed

- Blazes and magma cream give less light, and magma cream's light is orange.
- Fireballs, firework rockets, vexes, wardens and creakings give a faint light.

## 0.12.4 — 2026-12-06

### Added

- Flashlights and lasers click when they are switched. New options: `toggle_sounds`, `toggle_sound_on`, `toggle_sound_off`.
- Item definitions can have a `focus`, the part of the beam that is fully lit.
- Thrown items give light in flight, such as Spelunkery's glowstick.
- `"glow_color": "none"` in a UV definition keeps an entity dark under a blacklight.

### Changed

- Lights and lasers on Point Blank guns follow the barrel, and gun lights can zoom.

### Fixed

- Lasers fade into fog.

## 0.12.3

### Changed

- The laser of a Point Blank gun starts under its barrel.

## 0.12.2

### Added

- Stained glass colors a laser and tinted glass dims it. Lasers also show behind glass.
- Lasers can be seen from far away. New options: `far_lasers`, `far_laser_interval`, `far_lasers_per_player`, `far_laser_view`, `client.far_laser_beams`.

### Fixed

- Mobs and players stop a laser at any distance.
- Lasers start at the lens of the held item. An armor stand's laser points where its item points.
- Vanilla Backport's copper lanterns hang from the belt again.

## 0.12.1

### Added

- Lasers reach 1024 blocks, get wider with distance and land on Distant Horizons terrain. New option: `client.laser_divergence`.
- Held lights sway when you turn and nod when you walk. New options: `client.hand_sway`, `client.hand_bob`.
- Lights and lasers on Point Blank guns. The key for swapping hands switches them.

### Fixed

- Lamps on a flying ship no longer flicker, and the light of a dropped torch follows it smoothly.

## 0.12.0

### Added

- Lasers: `"shape": "laser"` in an item definition. New options: `client.laser_beams`, `client.laser_beam_opacity`, `client.laser_spot_reach`.

## 0.11.5 — 2026-11-29

### Added

- Blocks of redstone and Twilight Forest's fiery items give light.
- `/ll config` suggests options and values as you type.

### Fixed

- A glowstone that becomes a ship no longer goes dark for a moment.

## 0.11.4 — 2026-11-29

### Changed

- The walls of a turned ship stop the light of its lamps. Needs Colorful Lighting 2.14.5 or later.

### Fixed

- Two lamps on one ship no longer share a light.

## 0.11.3 — 2026-11-29

### Fixed

- Lamps keep shining when they become part of a ship. Placing or breaking a lamp on a ship changes its light at once.

## 0.11.2 — 2026-11-29

### Fixed

- Another player's flashlight no longer flickers with Entity Culling.

## 0.11.1 — 2026-11-25

### Fixed

- Fixed a memory leak after leaving a world.

## 0.11.0 — 2026-11-22

### Added

- Flashlights can zoom: sneak and scroll. Item definitions set it with `zoom`. New option: `beam_zoom`.
- A spot light from another mod can change its width while it shines.

## 0.10.2 — 2026-11-16

### Added

- A redstone signal into the block behind an item frame turns the frame's light off. New option: `frame_lights_off_when_powered`.

### Changed

- On ships, only glow item frames make a headlight. Plain frames keep the round light of their item. New option: `client.plain_frames_are_headlights`.

## 0.10.1 — 2026-11-16

### Added

- Players have a Curios belt slot for lanterns, which hang at the hip. The tag `#livelylighting:belt_lanterns` sets what fits.
- Lights play their sounds and particles in the `client` and `hybrid` modes too.

### Changed

- The sounds and particles of held lights are more subtle.

### Fixed

- A held light no longer flickers behind the pause menu.

## 0.10.0 — 2026-11-15

### Added

- Scorpions, spiders, jellyfish and some other mobs glow under a blacklight. Files in `config/livelylighting/uv_definitions/` set which. New option: `client.uv_reactive_entities`.

### Fixed

- Lamps that need redstone no longer shine in the hand.

## 0.9.1 — 2026-11-14

### Changed

- The permission `livelylighting.command.livelylighting` opens the staff commands to players who aren't operators.

### Fixed

- Many lights in one place no longer slow down the server. New option: `gameplay_light_max_sources`.

## 0.9.0 — 2026-11-11

### Added

- Lamps in the world also light the Valkyrien Skies ships next to them without light blocks. New option: `client.world_lamps_per_ship`.

### Fixed

- An end gateway on a ship takes light away, as it does in the world.

## 0.8.0 — 2026-11-11

### Added

- Lights that take light away: `"color": "absorb"` in a definition, or `"absorb:#00FFFF"` for single colors.

## 0.7.2 — 2026-11-11

### Changed

- Headlights on ships light less of the ship itself. New option: `client.headlight_spill_reach`.

## 0.7.1 — 2026-11-11

### Added

- A headlight on a ship lights its frame and the blocks next to it. New option: `client.headlight_spill`.

### Fixed

- A flashlight no longer leaves a round patch of light for a moment when you switch it off.
- A blacklight lamp on a ship is a blacklight for the world around it too.

## 0.7.0 — 2026-11-10

### Added

- Each stack of an item can have its own light color. `color_nbt` in an item definition names the tag that holds it.
- Blacklights: `"color": "uv"` in a definition. They need Colorful Lighting 2.11.0 or later.
- Definitions also take the names of dyes as colors.

## 0.6.8 — 2026-11-10

### Added

- Lamps on a scaled Valkyrien Skies ship reach as far as the ship is scaled. New options: `lamps_scale_with_ships`, `client.scaled_lamp_max_reach`.

## 0.6.7 — 2026-11-10

### Fixed

- The colored light behind a ship's stained glass moves smoothly with the ship.

## 0.6.6 — 2026-11-10

### Added

- New option `client.light_path_update_ticks`. Higher values help slow processors when many lights move.

### Changed

- Many lights at once cost fewer frames.

## 0.6.5 — 2026-11-10

### Added

- Xaero's maps no longer keep light that has moved on. New option: `client.map_refresh`.

### Changed

- Players are lit a little by the flashlight they hold. New option: `client.spot_holder_glow`.

### Fixed

- Lamps on small ships no longer flicker.

## 0.6.4 — 2026-11-09

### Added

- Lamps on ships and contraptions can merge with carried lights. New options: `client.cluster_lamps`, `client.max_merged_lights`.
- New lights no longer shine through walls for a moment. New option: `client.hold_new_lights`.

### Changed

- Merged lights get brighter as lights come closer. Lights on two sides of a wall no longer merge.
- Mobs can spawn behind the walls of a lit corridor. New option: `gameplay_light_occlusion`.

## 0.6.3 — 2026-11-09

### Added

- Lights close to each other merge into a larger one, if `experimental.cluster_growing` is on. New option: `client.cluster_merging`.

## 0.6.2 — 2026-11-09

### Added

- Another mod's light can light up what carries it, such as a kart with headlights. New option: `client.lit_carriers`.
- Item definitions can require NBT: `"nbt": {...}`.

## 0.6.1 — 2026-11-09

### Added

- A lit item in an item frame on a Valkyrien Skies ship is a headlight. New option: `client.frames_on_ships_are_headlights`.

### Fixed

- Definitions work for items added by KubeJS.

## 0.6.0 — 2026-11-09

### Added

- Light goes around corners like a placed lamp's, and every light has a color. Needs Colorful Lighting 2.9.0 or later.
- Dynamic light counts for mob spawning, snow, ice and crops. New option: `gameplay_light`.
- The mod works on servers that don't have it. New option: `client.draw_without_server`.
- A Lively Lighting page in Embeddium's video settings.

## 0.5.1 — 2026-11-08

### Added

- Other mods can add lights through Camafy's `light.DynamicLights`.
- Walls stop dynamic light and stained glass colors it. New option: `client.transmission`.
- Spot lights can show a faint beam in the air. New option: `client.spot_beams`.
- Item lights from LambDynamicLights resource packs work.

## 0.5.0 — 2026-11-08

### Added

- Clients with the mod draw dynamic light themselves, without light blocks. New option: `lighting_mode`.
- Flashlights and headlights: definitions can have a `shape`, `cone_degrees`, `range` and `color`.
- Files in `config/livelylighting/block_definitions/` turn blocks on ships into headlights. The end rod is one.
- Lamps on moving Create contraptions light the world around them.

## 0.4.4 — 2026-10-18

### Added

- Light sources in Curios slots give light. New option: `curios_lighting`.

### Fixed

- Burning mobs that hold an enchanted item no longer give white light.
- Ships with many lamps cost far fewer frames. New option: `max_lamps_per_ship`.
- Without Camafy, the game says at startup that it is missing.

## 0.4.3 — 2026-10-14

### Fixed

- Colored light no longer turns white when its source moves fast, fades out or merges with another light. New option: `light_source_colors`.
- Things that catch fire only play the flame sound, and only once on a burning ship.

## 0.4.2 — 2026-09-29

### Added

- Burning ships give light. New option: `ship_fire_lights`.
- Lights far from all players update less often. New options: `distance_lod`, `light_cull_distance`, `max_ignitions_per_tick`.

### Fixed

- Light blocks no longer stay behind on ships or come back after `/ll purge`. `/ll purge all` removes every light block near players.
- Fixed lag near ships and a server crash when a ship changes dimension.

## 0.4.1

### Added

- Held lights and lamps light Valkyrien Skies ships, and the lamps of ships light the world and other ships.
- New option `experimental.ultra_smoothing`: the light follows you within a block.

### Fixed

- Light no longer shines through walls, and two lights close to each other no longer cancel out.
- The mod never changes light blocks that it didn't place.

## 0.4.0

### Added

- Light sources in item frames give light.

### Changed

- Moving lights no longer flicker, and `smoothing` is on by default. New option: `light_update_interval`.
- The license is now MIT.

### Fixed

- Light blocks no longer stay behind after a crash or when a chunk unloads.

## 0.3.1

- Zombies can spawn with a torch in their hand.
- Smoother light trails, and fewer repeated sounds and particles.
