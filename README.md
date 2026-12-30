# Lively Lighting

A Forge mod for Minecraft 1.20.1 that adds dynamic light. A torch lights your way while you hold it, and so do burning mobs, dropped items and the lamps of moving ships.

## Features

- Light sources shine in the hand, on the ground, in item frames and on a Curios belt.
- Burning mobs, blazes, lit TNT, fireworks and the spells of Iron's Spells 'n Spellbooks give light.
- With Colorful Lighting, each light has the color of its source. It stops at walls and takes the color of stained glass.
- Flashlights, headlights, lasers and blacklights. A small file turns any item into one.
- Lasers bounce off iron blocks, bend in water and split into a rainbow in amethyst.
- The spotlight is a lamp block with a beam that you can aim and dye.
- Lamps on Valkyrien Skies ships and Create contraptions light the world as they move.
- Dynamic light counts as real light: it stops mob spawning, melts snow and ice, and helps crops grow.
- Scorpions, spiders and other mobs glow under a blacklight.
- Optional bloom: lamps, flames, glowing eyes and lasers get a soft glow.

## Installation

Lively Lighting needs Forge 47.4 or later and [Camafy](https://github.com/CamaCraft/Camafy) 0.1.169 or later. Put both jars in the `mods` folder of the server and of every client. A client with the mod can also join servers that don't have it, and still draws the light.

The mod can also run on the server alone. Set `spotlight_block` to `false` in the server's `config/livelylighting/livelylighting.json`: players then join without the mod, and the server lights them with invisible light blocks. That server has no spotlight.

These mods are optional:

- [Colorful Lighting](https://github.com/Camawama/colorful-lighting-sodium) 2.16.0 or later adds the colors and the blacklight. Without it, light is white and shines through walls.
- [Embeddium](https://github.com/FiniteReality/embeddium) makes moving lights much cheaper and adds a settings page.
- Valkyrien Skies: for light on ships, set `vs_support` to `true` in the config of the server and of every client. It is off by default because it isn't fully stable.

## The spotlight

Four iron ingots, a block of colorless glass and a redstone lamp make two spotlights. A spotlight fits on any side of a block. It needs a redstone signal, and a stronger signal makes it brighter.

- Right-click it with an empty hand to set the width, tilt and turn of the beam. You can also set how it reacts to redstone.
- Right-click it with a dye to color it. Black dye makes it a blacklight, and a water bottle removes the color.

## Bloom

Bloom puts a soft glow around everything that shines. It is off by default. Turn it on with `/ll bloom on` or in Embeddium's video settings.

It works with any resource pack. A PBR pack makes it more exact. Shader packs have their own bloom, so this one stays off while you use one.

## Commands

`/ll` is short for `/livelylighting`. Staff commands need operator level 2 or the permission `livelylighting.command.livelylighting`.

| Command | What it does | Who |
| --- | --- | --- |
| `/ll toggle` | Turns your own dynamic light on or off. | Everyone |
| `/ll sound on\|off` | Turns the sounds of your lights on or off. | Everyone |
| `/ll bloom on\|off` | Turns the bloom on or off for you. | Everyone |
| `/ll toggle <entity>` | Turns the light of another player or mob on or off. | Staff |
| `/ll add <entity> <level>` | Makes an entity give light, from 1 to 15. | Staff |
| `/ll remove <entity>` | Takes that light away again. | Staff |
| `/ll config <option> <value>` | Changes an option. | Staff |
| `/ll reload` | Reads the config files again. | Staff |
| `/ll purge` | Removes the light blocks the mod has placed. | Staff |
| `/ll purge all` | Removes every light block near players, even those placed by hand. | Staff |

## Configuration

Everything is in `config/livelylighting`. `livelylighting.json` has the options, and the folders next to it say which items, mobs and blocks give what light. [docs/CONFIGURATION.md](docs/CONFIGURATION.md) explains all of them. With Embeddium, the most used options are also in the video settings.

To turn a spyglass into a flashlight, save this as `item_definitions/flashlight.json` and run `/ll reload`. On a server, your players need the file too.

```json
{"item_id": "minecraft:spyglass", "light_level": 14, "shape": "spot", "cone_degrees": 35, "range": 32, "color": "#FFF2CC"}
```

## For mod developers

Your mod can add lights through Camafy: register a `DynamicLightProvider` with `net.camacraft.camafy.light.DynamicLights`. You don't need Lively Lighting as a dependency.

To build the mod, you need Java 17. Run `./gradlew publishToMavenLocal` in Camafy first, then `./gradlew build` here. The jar is in `build/libs`.

## License

MIT, see [LICENSE.txt](LICENSE.txt). Made by Cama and Tschipcraft.
