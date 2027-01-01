# ⚠️ Notice

Lively Lighting is still in beta, so you can expect a few bugs. Please report them on the [GitHub issue tracker](https://github.com/CamaCraft/LivelyLighting/issues) or my Discord server.

**Updating from 0.4.0?** A lot has changed. The light is now drawn by each player's own game, so the mod goes on the client as well as on the server, and it needs [Camafy](https://www.curseforge.com/minecraft/mc-mods/camafy). It can still run on the server alone: see Requirements.

# ❓ How It Works

A torch lights your way while you hold it. So do the lantern on your belt, burning mobs, dropped items and the lamps of moving ships.

Older versions placed invisible Light Blocks for this. Now your game draws the light itself, so it moves smoothly with its source and nothing is placed in the world. The server still counts it as real light: it stops mobs from spawning, melts snow and ice, and helps crops grow.

Light Blocks are still there for players who don't have the mod, so a server can run it alone.

With [Colorful Lighting](https://www.curseforge.com/minecraft/mc-mods/colorful-lighting-sodium-compat), every light has the color of its source. It goes around corners like the light of a placed lamp, stops at walls and takes the color of stained glass.

# ✨ Features

* Light sources shine in your hands, on a Curios belt, on the ground, in item frames and in flight
* Burning mobs, blazes, glow squids, lit TNT, fireworks, creepers about to explode and the Glowing effect give light
* Enchanted items and Fire Aspect weapons glow a little
* Lamps on Valkyrien Skies ships and Create contraptions light the world as they move
* **The spotlight:** a lamp block with a beam that you can aim, dye and dim with redstone
* **Flashlights, lasers and blacklights:** a small config file turns any item into one
* Lasers reach over a thousand blocks, bounce off mirrors, bend in water and split into colors in crystals
* Rainbow lights, and lights that take light away
* Scorpions, spiders, jellyfish and other mobs glow under a blacklight
* Optional bloom: lamps, flames, glowing eyes and lasers get a soft glow, with any resource pack
* Held lights sway as you turn, and have their own sounds and particles
* A settings page in Embeddium's video settings, and `/ll` commands for everything else
* Every item, mob and block that gives light is a config file you can change
* An API for mod developers to add their own lights

# 🔦 The Spotlight

Four iron ingots, a block of glass and a redstone lamp make two spotlights. A spotlight fits on any side of a block and needs a redstone signal. A stronger signal makes it brighter.

* Right-click it with an empty hand to set the width, tilt and turn of the beam
* Right-click it with a dye to color it. Black dye makes it a blacklight, and a water bottle washes the color out
* It works on Valkyrien Skies ships and Create contraptions, and keeps its settings when you break it

# 📦 Requirements

* **Forge** 47.4 or newer for Minecraft 1.20.1
* **[Camafy](https://www.curseforge.com/minecraft/mc-mods/camafy)** 0.1.169 or newer
* **Server and clients (recommended):** put both on the server and on every client. Each player's game draws the light
* **Client only:** a client with the mod can join servers that don't have it, and draws the light there too
* **Server only:** put both on the server and set `spotlight_block` to `false` in its `config/livelylighting/livelylighting.json`. Players join without the mod, and the server lights them with invisible Light Blocks. That server has no spotlight

# 🔗 Mod Compatibility

| Mod | What works |
|---|---|
| **Colorful Lighting** (2.16.0 and up) | Colored light that stops at walls and is tinted by stained glass, plus blacklights. Recommended |
| **Create** | Lamps on moving contraptions light the world |
| **Curios** | Light sources in any slot, and a belt slot for lanterns |
| **Distant Horizons** | Lasers land on the LODs |
| **Embeddium** | Moving lights cost far less, and the mod gets a settings page |
| **Immersive Portals** | Lamps seen through a portal have their bloom |
| **Iron's Spells 'n Spellbooks** | Glowing spells and summoned creatures give light |
| **KubeJS** | Items added by scripts can be light sources |
| **LambDynamicLights resource packs** | Their item lights are read too |
| **Oculus** | Under a shader pack, dynamic light is drawn as ordinary block light. The bloom stays off there, since shader packs have their own |
| **Point Blank** | Lights and lasers on guns follow the barrel |
| **Spelunkery** | Thrown glowsticks give light in flight |
| **Twilight Forest** | Fiery items give light |
| **Valkyrien Skies** | Lamps on ships light the world and other ships, and burning ships give light |
| **Vanilla Backport** | Copper lanterns hang from the belt |
| **Xaero's Minimap and World Map** | The maps don't keep light that has moved on |

# ⚠️ Known Issues

* **Valkyrien Skies:** light on ships is off by default, because it isn't fully stable yet. Set `vs_support` to `true` in the config of the server and of every client
* **Without Colorful Lighting:** the light is white and shines through walls
* **Flashlights and lasers:** the mod has no flashlight or laser item of its own. The config guide shows how to turn any item into one
* **Servers:** players need the mod to join a server that has it, unless the server sets `spotlight_block` to `false`

# 🔬 Want the Technical Breakdown?

The full documentation (every option, the definition files for items, mobs, blocks, blacklights and lasers, the tags and the commands) is on the [GitHub page](https://github.com/CamaCraft/LivelyLighting).

This mod was inspired by Tschipcraft's [Dynamic Lights](https://modrinth.com/datapack/dynamic-lights) datapack.
