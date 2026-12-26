# Changelog

## 0.14.2 — 2026-12-26

### Fixed

- **Lasers read the light filters of Colorful Lighting 2.15.0.** That version looks a block's filter up another way. Without
  this a laser only knew the dye colours of stained glass, and went through slime and honey blocks, and through whatever a
  resource pack filters, as if they were clear. Older versions work as before.
- A burning ship's light has the new colour of fire of Colorful Lighting 2.15.0 (`#ffb340`) where its colours can't be read.

## 0.14.1 — 2026-12-25

### Fixed

- **A headlight block, and a flashlight in an item frame, no longer light the back of a wall in their beam** (with
  Colorful Lighting 2.14.19). Their light goes round a wall's edges, and with a reach of 63 blocks those few blocks
  cost it almost nothing. It is now gone after 4 blocks of way round. Carried lights and headlights on ships keep the
  gentler fade, which stays smooth as they move.

## 0.14.0 — 2026-12-24

### Added

- **Lasers bend** (`client.laser_optics`, on; `-Dlivelylighting.laserOptics=false` for a run; `LaserPath`).
  - **Water** refracts a beam going in and coming out, by water's own index (1.333), and throws a part of it back: a few
    percent from above, more the shallower it falls, and all of it from below past 48.6 degrees off the upright.
  - **Mirrors** (iron blocks by default) reflect it, on Valkyrien Skies ships too, turned as the ship is.
  - **Crystals** (by default amethyst clusters and large buds, and the crystal clusters of Biomes O' Plenty, Galosphere,
    Genesis and Quark) split it into the colours it is made of: a white laser comes out a rainbow of seven beams, fanned
    out from red to violet; a red one comes out red. A crystal is hit where it is drawn, not only on the lower half
    the game clicks it by.
  - **`config/livelylighting/laser_definitions/*.json`** says which blocks are mirrors and crystals (`LaserDefs`): ids,
    wildcards, `regex:` and block tags, an `effect`, a `strength` (the share of the light that goes on) and an optional
    `color` that colours the light as stained glass does. Without one a crystal lets every colour through, whatever its
    own. Read again by `/ll reload` and F3 + T.
  - A beam bends up to 8 times, into 24 pieces at most, within the laser's range. It still costs one light: where its
    strongest part ends. Stained and tinted glass colour and dim every piece as they did the first.
  - The pieces after the first bend are looked for in the chunk sections the client holds, not with the game's own ray,
    which is too slow to ask for each of them in every frame. They are drawn in the same batch as the beam.
- Bent lasers are each client's own picture: nothing is sent, and no server setting changes them.
- **"Reset to Defaults"** at the end of the Lively Lighting page in Embeddium's video settings: it fills in the default of
  every setting on the page, and Apply keeps them or Undo takes them back. A pack with defaults of its own names them in
  `config/livelylighting/pack_defaults.json`, written like `livelylighting.json` with only the keys that differ.

### Fixed

- A laser crossing from one chunk section into the next could take the tint of a block at the section's far side.

## 0.13.4 — 2026-12-15

### Added

- **Iron's Spells 'n Spellbooks lights.** What its spells leave in the world that is drawn glowing now lights its
  surroundings, in the colour Colorful Lighting 2.14.15 gives it: the spell portal (10, purple), the black hole (8), the
  eldritch blast (8, teal), the ray of frost and electrocute (8, ice and lightning blue), a lightning strike (12), the
  thunderstep orb (7), magic arrows (7) and a volley's small arrows (5), the shield (5), the ender chain, the summoned and
  echoing swords and arrows (5, purple), the spectral hammer (6, gold), the ominous fire orb (8, soul blue), the Dead King's
  soul (6) and the Dead King (4), sculk tentacles (4, teal), the wall of fire (12), fire fields (9), fire eruptions and
  fire breath (10), fiery daggers (5), dragon's breath (8) and its lingering pool (6), and the summoned vex (4, as a vex).
  Spells that are only particles but burn (the wall of fire, fire breath, fields and eruptions) light where their entity
  is. Things that do not glow (icicles, ice spikes, roots, poison clouds, blood slashes) get no light. A bottle of
  lightning (6), the energized core (5) and the pyrium staff (7) glow in the hand and on the ground; Iron's glowing blocks
  already light as held block items. Each definition is written once into `config/livelylighting/entity_definitions` and
  `item_definitions` (ids kept in `added-defaults.txt`, so a file deleted afterwards stays deleted); a file already there
  for one of them is left as it is. Iron's fireballs, bolts, comets, missiles, wisps and the fire boss keep the
  definitions they have.

## 0.13.3 — 2026-12-13

### Added

- **Rainbow lights.** `"color": "rainbow"` in a definition makes a light's colour run smoothly round the rainbow (red,
  yellow, green, cyan, blue, magenta and back) once in six seconds; `"rainbow:8"` takes eight seconds (two at the
  fastest), `"rainbow:8:0.5"` starts half way round. Other mods give one through Camafy 0.1.155
  (`LightSource.rainbow(seconds, phase)`). The colour is worked out every frame where the light is drawn, from the game's
  time, so nothing is sent per tick, rainbows with the same period and phase are in step on every client, and the cycle
  pauses with the game. With Colorful Lighting 2.14.13 and the shader renderer the colour goes to its shaders at eight bits
  a channel (`DynamicLightSink.FINE_COLOR`), so it changes smoothly instead of through the sixteen shades of a channel
  Colorful Lighting keeps colours in (`-Dlivelylighting.rainbowFineColor=false` for the four bits). Where meshes bake the
  light (the lightmap renderer, under a shader pack) it moves on every four ticks (`-Dlivelylighting.rainbowMeshTicks`),
  because each new colour relights the blocks round it. Lights that merge make a rainbow when all their coloured members
  are the same rainbow, else their colours mixed, a rainbow member at its colour of the moment. The server module's light
  blocks for a rainbow are plain light. `client.rainbow_lights` (on) draws every rainbow in plain light when off.
- **An entity definition's `glow`** (0 to 15): the entity is drawn at least that bright in its light's colour, so a creature
  can glow more than it lights the place round it. Its own light then leaves it out (the glow stands for it).
- The pack's stonelings glow (`entity_definitions/quark_stoneling.json`, a pack file: level 7, `rainbow:8`, glow 10), so they
  can be found in dark caves; MKW Mobility 0.1.8's karts glow round the rainbow while they have star power.
- Measured in the main pack (harness `ll_rainbow`): the floor under a starred kart changes by at most 2.8 of 255 a frame
  with eight-bit colours, against jumps of 5.7 (56 in a cycle) with four; nothing reaches the room under the floor a
  stoneling stands on; the two rainbow lights cost 0.1 to 0.3 ms a frame against none at all, the same as the same lights
  in plain light (2.87 ms with rainbows, 2.83 plain, 2.61 without, 2.70 with again).

### Changed

- Needs Camafy 0.1.155.

## 0.13.2 — 2026-12-12

### Fixed

- **Pigs glowed where an entity definition named a mob of a mod that isn't installed.** The game answers an entity id nobody
  registered with its default entity, the pig, so a definition for another mod's entity (a pack's file for Tinkers' glow ball
  in a pack without Tinkers') gave every pig its light: drawn by the client, counted by the server's `gameplay_light`, and
  placed as light blocks in `server_blocks` mode. A definition whose entity this game doesn't have is now left out, and the
  ids left out are named once in the log at each load. A block definition for a block that isn't there no longer goes to air
  either. Each side reads its own `config/livelylighting` folder (definitions are not sent between server and client), so
  both need this version.
- **The server module never puts a light block on the far side of a floor or wall.** A light whose own cell is taken (a
  headlight's block, a merged light's middle inside a wall) is moved to the nearest free cell within three blocks; that cell
  now has to be in a straight line of light from the source.
- **A beam's light no longer counts under a floor of slabs or stairs** (`gameplay_light`, `source.LightSight`): the line from
  a spot light to a place was stopped only by blocks that stop all light, so the server counted a headlight's 13 levels under
  a floor of slabs (mobs kept from spawning there). A slab, stairs or any block whose own shape stops light as the game judges
  it now stops the line where the line goes through that shape.
- With Colorful Lighting 2.14.12, a spotlight's or a flashlight's beam no longer shows on the ceiling and floor of the room
  under the floor it shines on: through a solid floor (beams longer than 49 blocks), down a stairwell and back under it,
  round a floor's edge beside the lamp, or through slabs and stairs; and a room lit by many spotlights no longer has some of
  them shining through the floor (past four long beams in view Colorful Lighting drew the rest with nothing in their way).
  The causes were in Colorful Lighting's slabs: see its changelog. A beam lights what its straight line reaches, goes round
  an edge by about three blocks with a soft edge, and lights what it is pointed at through an opening at full strength.

### Changed

- **The headlight block is called the spotlight** (its name, the settings screen's title). Its id stays
  `livelylighting:headlight`, so placed spotlights, items and recipes in existing worlds are kept.

### Added

- `LightCalculator.definitionOf(EntityType)`: the light the entity definitions alone give a type, for tests and tools.

## 0.13.1 — 2026-12-09

### Fixed

- **A headlight on a Valkyrien Skies ship cast a shadow under the ship.** Camafy draws a soft shadow under a ship's blocks,
  and the headlight's model is drawn solid, so a headlight on a ship (a car's lamps, a lone lamp on a glass hull) darkened the
  ground under it although it is a lamp. The headlight is now in `camafy:ship_shadow_see_through` (the data file
  `data/camafy/tags/blocks/ship_shadow_see_through.json`), with lights, barriers and glass, so it casts none; a ship's other
  blocks cast theirs as before. A data pack can take it out of the tag to have the shadow back.

## 0.13.0 — 2026-12-07

### Added (the headlight block)

- **A headlight block** (`livelylighting:headlight`, `headlight` package): a small lamp that throws a beam, for vehicles,
  stages and yards, in place of a flashlight put in an item frame. It goes on any face of a block, floor and ceiling too, as a
  button does (held by the middle of the face behind it, so posts and fences hold one), and can stand in water. Its lens is
  tinted with its colour and drawn at full light while it shines.
- **Redstone**: off without a signal; as bright as the strongest signal round it, 1 to 15 (a comparator, Create's analog lever
  and redstone links give the steps). The settings screen has two other modes: full brightness at any signal, and always on.
  The signal is kept in the block entity, so a signal that changes its strength rebuilds no chunk; only switching on or off
  changes the block's look.
- **Colour**: a dye on it colours the light, and further dyes mix in as they do on leather armour (the colour is then raised to
  full strength, since a light is no paint); a black dye makes a blacklight, as on the flashlight; a water bottle washes the
  colour out. Uncoloured it is the flashlight's warm white.
- **Settings screen**: a right click with an empty hand opens a small screen in the dashboard look: the beam from a wide flood
  (80 degrees, 24 blocks) to a narrow spot (12 degrees, 90 blocks) in 12 steps, a tilt and a turn of up to 45 degrees either
  way in steps of 5, the redstone mode and a button that clears the colour. The world is not dimmed behind it, so the beam can
  be watched while it is set. Each change is one message to the server, which takes it only from a player who opened that
  headlight's screen in the last ten minutes, may build there, is within reach and is not sending faster than a few a tick,
  and holds every value to its range. No key mapping.
- **Broken, it keeps its settings**: the item carries them (`BlockEntityTag`), and one put down again shines as it did. The
  tooltip says how it is set. A headlight still as it was made writes nothing, so new ones stack.
- **On a Valkyrien Skies ship** the beam goes and turns with the ship, at the frame's moment on the client; its reach grows with
  a scaled ship as other ship lamps' do. The server's block engine places no light blocks for a headlight on a ship (they would
  chase a moving ship round the world); in the world it lights as any Camafy light does in each `lighting_mode`. With
  `gameplay_light` on, a lit headlight counts as the world's light for mobs and crops.
- **On a Create contraption** a headlight shines along its beam as it was set and powered when the contraption was put
  together (the contraption carries the block's data); a signal that changes while it moves is not read.
- **Recipe**: two headlights from four iron ingots, a block of clear glass and a redstone lamp
  (`data/livelylighting/recipes/headlight.json`, `IGI`/`ILI`); a pack may replace it with KubeJS or a datapack. In the
  functional and redstone creative tabs.
- What it costs: a headlight in the world makes its light once and keeps it until it is changed; one on a ship works out its
  place and beam each time its light is asked for. Headlights far from the camera (or, on the server, from every player) are
  left out before anything is worked out.

## 0.12.5 — 2026-12-07

### Changed (the lights of mobs and items)

- **A blaze glows like the fire it is made of**: its light is 8 instead of 15, the brightest there is
  (`entity_definitions/minecraft_blaze.json`). **Magma cream** gives light 4 instead of 8, in the hand, on the ground and in a
  frame (`item_definitions/minecraft_magma_cream.json`), and its light is the orange of its fire instead of white. A definition file
  that is still exactly the old default gets the new one when the game starts; an edited one is left as it is.
- **New default entity lights**, faint, in the colours Colorful Lighting gives them: a ghast's fireball (10) and a blaze's (8)
  in flight, a firework rocket (8, also the one boosting an elytra flight), a vex (4), a warden (4, its glowing heart) and a
  creaking (3, its eyes). Each is written once into an `entity_definitions` folder that has no file for it (noted in the
  folder's `added-defaults.txt`, as the item definitions do since 0.11.5), so a definition deleted afterwards stays deleted.
- What it costs: an entity type's definition is looked up once and kept, so an entity without a light costs what it did; a lit
  entity is one more light while it is near.

## 0.12.4 — 2026-12-06

### Changed (lights on Point Blank's guns)

- **A gun's laser and light go along its barrel as the gun is drawn** (`client.dynamic.HeldPoses.gunAxis`, `Laser`,
  `ClientLightEngine`; `-Dlivelylighting.gunBeamAlongBarrel=false` puts back the old way). Since 0.12.3 the beam started at the
  attachment under the barrel but still went to where the holder looked, so it pivoted on the spot it landed on whenever the
  gun swayed, bobbed, recoiled, was lowered to sprint or was held at an angle in another player's hands: from the side it left
  the barrel at an angle. Now it leaves the attachment along the barrel and lands where the barrel points, for whoever looks:
  the holder sees it follow their first-person gun (Point Blank draws it at a field of view of its own, large and deep, so the
  lens and a point further along the barrel are caught on the screen through the hand's projection and put into the world's
  view with this frame's projection, as Point Blank places its own muzzle flashes; the beam then lines up with the barrel on
  the screen), everyone else sees it follow the third-person gun in the holder's hands (its axis in the world as drawn).
  Point Blank turns a gun to the aim only on bodies it poses: a Camafy NPC (shown to clients as a player) or a mob holds it
  hanging from the arm, and the barrel's way put an NPC's beam into the ground at its feet, 80 degrees off its look. In third
  person the barrel's way is therefore followed within 40 degrees of the holder's look (Point Blank's sprint pose is 29 off),
  blended to the look by 60 and the look past it; the holder's own first-person gun is followed whatever its angle (its sprint
  pose turns the gun 68 degrees across the body). Point Blank's first- and third-person poses are its own and differ, most of all while
  sprinting (a first-person animation of the gun model against Player Animator's animation of the body): each viewer's beam
  follows the gun they see, so neither looks wrong. A gun's flashlight shines along the barrel the same way. What the server
  tells of lasers it can't show a client (`far_lasers`) still goes from the holder's eyes along its look. Where the gun was not
  drawn lately (the hand hidden, a scope's own picture; F1 hides the first-person hand) the beam points where its holder
  looks, as before. In the harness (`pb_gun_sway`) the beam lies off Point Blank's own muzzle direction by 0.00 degrees at rest
  in first person (1.2 the old way), 1.3 turning (3.1), 0.2 sprinting (66; the beam 63 degrees off the look there), and in third person 0.00 at rest and 5.6 sprinting (29 off the look
  there, where Point Blank lowers the gun). Point Blank turns its first-person muzzle into the world with the option's field of
  view; the beam uses the frame's, which sprinting widens, so it stays lined up with the gun on the screen.
- **A light on a gun can zoom**: the gun lights' definitions may carry a `zoom` (sneak and scroll with the light on, as the
  flashlight; the step is kept in the gun's tag under the key the zoom names, written as a changed copy of the tag, since Point
  Blank keys its caches by it).

### Added

- **Switch clicks** (`source.LightSwitches`; keys `toggle_sounds` (true), `toggle_sound_on`
  (`minecraft:block.lever.click:0.5:1.5`), `toggle_sound_off` (`minecraft:block.lever.click:0.5:1.15`); an item definition's
  own `toggle_sound` and `toggle_sound_off`, `none` for silence). A light switched on or off by its tag in the hand (the pack's
  flashlight and laser pointer, which a script switches; a laser or light on a Point Blank gun, switched by the swap-hands key)
  clicks for its holder and everyone near, played by the server where the switch happens. The flashlight and laser pointer were
  silent for whoever switched them: a script's `player.playSound` on the server leaves the holder out, as the game expects the
  holder's own client to play it. The server looks at each player's two hands once a tick: an item lookup each, and only for an
  item with a tag-keyed definition its tag compared with them. The gun's switch played its own click before; it is this one now.
- **`focus`** in an item definition: how much of a spot's cone is fully lit (0.05 to 1; 0.6, the old fixed share, by default),
  the rest of the cone fading out to its edge. With `cone_degrees` (the cone's full angle) and `range` (its reach) it sets a
  flashlight's beam: a gun's tactical light is `pointblank_tactical_light.json`.

### Fixed

- **A laser fades into fog** (`Laser.Fog`; `-Dlivelylighting.laserFog=false` for the old look). The beam and its spots were
  drawn with the plain position-colour shader, which has no fog, so in More Weathers' heavy fog (and under water, in blindness)
  a laser showed whole over the fog, its spot on a wall the fog hid. Each vertex now takes vanilla's terrain fog as it stands at
  the beam's pass (start, end, shape, colour; a weather's fog through Camafy included): the beam's light, added to what is
  behind it, fades to nothing where the blocks fade to the fog colour, and only the stretch within the fog's end is drawn, in
  pieces short enough to follow its curve. A fog Distant Horizons pushed away is no fog.

### Performance

- **One block ray for a still beam** (`Laser.Clip`; `-Dlivelylighting.laserClipCache=false` for the old way). A beam's light,
  Colorful Lighting's tick and each frame asked for the same beam's ray again: in a profile of a player holding a laser the
  game's ray (Valkyrien Skies' ship-aware clip) took 1.9 % of the render thread. The last ray of each held beam is kept and
  answered again while the beam starts at the same place and points the same way, for up to 4 ticks (a block put in a still
  beam's way shows that much later): 1.3 to 2.0 microseconds a trace of a still beam against 3.2 to 4.7 without (`pb_gun_sway`).

### Added (entity lights)

- **A UV definition can keep an entity dark** (`UvDefs`): a file whose `glow_color` is `none` (or whose `strength` is 0)
  names ids and tags that never glow under blacklight, whatever a regex of another file matches; an exact id already won
  over a regex, but nothing could take one id out of a pattern (one of a mod's three scorpions out of the arachnids'
  `regex:.*:(.*_)?scorpion(_.*)?`). A "no glow" tag is asked before the regexes; a file with no usable colour that doesn't
  say `none` is still left out with a warning. A texture named in such a file is left out too (textures glow or don't).

- **A thrown thing that carries an item lights as that item does** (`LightCalculator.getBestLightLevel`): a projectile
  whose entity definition gives nothing takes the light of the item it carries (`ItemSupplier`), so Spelunkery's thrown
  glowstick shines in flight as it does in the hand and on the ground, instead of going dark between the throw and the
  landing. The default entity definitions name it too (`spelunkery:glowstick`, level 14, the glowstick block's); its dye's
  colour is Colorful Lighting 2.14.8's (`entities.json`, by the entity's `GlowstickColor`). Harness `ll_glowstick`.

## 0.12.3

### Changed

- **A Point Blank gun's laser starts under its barrel** (`compat.pointblank.GunPoses`, `GunBones`; mixin
  `client.PointBlankGunBonesMixin`, a `@Pseudo` `@Inject` at the head of Point Blank's `GunItemRenderer.renderCubesOfBone`, reading
  the pose and changing nothing). The beam started at a fixed place at the hip (and, aimed, just under the middle of the view), as
  Point Blank draws its guns with its own animated renderer, which the vanilla hand pose (`HeldPoses`, 0.12.2) doesn't see. Now the
  pose Point Blank draws the laser attachment's lens bone with (`emitter`, `lens` or `head`, the middle of its front) is caught each
  frame and the beam starts there: under the barrel at the hip and aimed, swaying, recoiling and reloading with the gun, in first person
  (the attachment's place on the screen kept, and the beam started on the ray to it at most a block from the eyes: Point Blank
  draws a first-person gun large and 3.3 blocks deep at the hand's field of view, so its depth is no place in the world) and on
  other players' guns (the attachment's place in the world, refused beyond 3 blocks from the holder's eyes). A held item's catch
  now takes the model-view matrix into account as the shader does (the identity where the game draws held items itself). The beam still lands where the
  holder looks. A light on a gun (the tactical light) shines from the same place, from the eye while it sits inside a block (a wall
  the holder stands against). Until the gun is first drawn, or with `-Dlivelylighting.laserFromItem=false`, the old places stay.
  Cost: one name comparison for each bone Point Blank draws while anyone nearby carries a gun light; the catch itself only for the
  attachment's lens bone, without allocation. Builds against stubs of GeckoLib's four model types (`src/pbstubs`, never packaged),
  nothing of Point Blank (All Rights Reserved; its classes by reflection). Harness `pb_gun_lights` (beam start against the attachment
  as drawn and against Point Blank's own muzzle, at the hip, aimed and in third person).

## 0.12.2

### Fixed

- **Vanilla Backport's copper lanterns hang from the belt** again: the pack's copper is Vanilla Backport's since its
  Caverns and Chasms copper was retired, and its eight `minecraft:*copper_lantern` items (plain, exposed, weathered,
  oxidized, and each waxed) were missing from `#livelylighting:belt_lanterns`. They are in the tag now, as optional
  entries, beside Caverns and Chasms' (harness `ll_belt`).

### Added (what a laser meets, and who sees it)

- **Stained glass colours a laser, tinted glass dims it** (`client.dynamic.LaserFilters`, `Laser`). The game's ray lets a
  beam through every block without a visual shape (glass, stained glass, tinted glass and their panes), so a beam already
  passed them, unchanged. Past a block Colorful Lighting filters light through (every stained glass and pane, and what a
  pack adds to its `light/filters.json`; without Colorful Lighting, stained glass by its dye, as a beacon's beam), the beam
  takes the light the glass leaves of it: the glass's colour times the beam's, and where that is less than a third of the
  beam's light (a red pointer through blue glass, which would go dark) a dim beam of the glass's own colour, so the change
  shows. Colorful Lighting's absorption dims it as it dims a lamp's light; gray and black glass dim it. Tinted glass is dark
  clear glass: the beam keeps its colour and 40 percent of its light per block. The spot where it lands and that spot's
  light take the colour and the dimming too, and a faint glint marks where the beam meets each pane. Liquids are left as
  they were. The look for such blocks runs once a tick per laser, chunk section by chunk section, and goes into a section
  only where its palette holds such a block (in the world, and in each Valkyrien Skies ship in the way): 17 to 26
  microseconds for a beam to a wall through glass, 10 to 15 for a beam over open land to the edge of the held chunks
  (harness `ll_beams`, two runs).
- **A beam is drawn behind glass**: half of it before the translucent blocks, half after (it was all after). Glass writes
  the depth it is drawn at, so a beam was hidden behind every pane and its new colour past stained glass showed only from
  the far side. A beam with nothing in front of it is as bright as before; behind glass it shows at half strength through
  the glass's own tint, under water through the water. `-Dlivelylighting.laserBehindGlass=false` puts it back.
- **Bodies stop a laser along its whole length** (`client.dynamic.LaserBodies`). They did only within 32 blocks of the eye:
  the game's entity search over a beam walks every entity section of the beam's bounding box, which for a long beam is up
  to 1024 blocks on a side. A client knows only the bodies within the server's entity range, so their boxes are now copied
  once a tick into plain arrays (a body on a ship at its place in the world, a dragon's parts) and each beam tests them in
  one loop that drops any box whose middle lies further from the beam than its own half diagonal before the exact test.
  With 402 armor stands about: 16 to 20 microseconds a trace, against 43 to 44 for the old 32-block search, and 40 to 61
  microseconds a tick to copy the boxes (only in a tick a laser is traced). The holder, its mount and whoever shares that mount, and a body the
  beam starts inside never stop it. `-Dlivelylighting.laserBodies=near` puts the old search back.
- **Lasers seen from afar** (`source.FarLasers`, `client.dynamic.FarLaserBeams`, channel `livelylighting:far_lasers`,
  clientbound, optional on both sides). A client draws a laser only for a holder it knows, and it knows bodies only within
  the server's entity range (for players a chunk or so less than the view distance), so a beam pointed across the land
  vanished for everyone further off. Every `far_laser_interval` ticks (5) the server looks at what each player holds, and
  at the other bodies seen taking a lit laser into a hand (armor stands, mobs, NPCs: Forge's equipment event, no scan of
  entities), and tells each player with the mod whose view a lit beam passes within `far_laser_view` blocks (512) where it
  starts, which way it points, its colour, length and level, the nearest `far_lasers_per_player` (16); a holder that hasn't
  moved or turned is told again only every 100 ticks, and a laser put out or gone out of reach is told gone. A vanished
  player's laser is told to nobody who can't see them (Camafy's vanish, where there). The client draws them, moving each
  beam evenly between two messages (a step behind), and leaves any holder it draws itself to its own laser; where the beam
  lands is traced as for any laser: the game's ray over the stretch of the beam this client holds, Distant Horizons'
  raycast over the rest. While nobody holds a lit laser nothing is sent and a look costs 7 to 9 microseconds every 5
  ticks; with one lit laser 600 blocks off, 150 to 180 microseconds a look over the first 12 (warm-up included), one
  message of one laser to the player it concerns, 13 microseconds a trace on the client (harness `ll_beams`: an armor
  stand 600 blocks away, unknown to the client at render distance 8, its beam drawn and landing 33 blocks from the player).
  New keys `far_lasers` (true), `far_laser_interval` (5), `far_lasers_per_player` (16), `far_laser_view` (512) on the
  server, `client.far_laser_beams` (true).

### Fixed (where a laser starts and points)

- **A held laser's beam starts at the lens of the item as it is drawn** (`client.dynamic.HeldPoses`, mixin
  `client.ItemInHandRendererLaserMixin`; `-Dlivelylighting.laserFromItem=false` puts it back). It started at a fixed
  place 0.45 ahead of, 0.3 beside and 0.25 below the eyes, which is not where the hand is drawn: in first person the
  hand is drawn at a field of view of its own (70 degrees, while the world is drawn at the player's: 90 in the pack), and
  it swings, sways, nods and is raised and lowered. Now each held item of a body carrying a laser is caught as the game
  draws it (one map lookup for every other held item): in third person the lens's place in the world (after every turn
  the body is drawn with: the arm's swing and pose, Better Combat's animations, Physgun Unbound's turn, a gravity frame,
  a ship), in first person the lens's place on the screen, and the beam starts at the point of the world the camera sees
  there, at the hand's depth. The lens is the middle of the front of the model's quads (the pack's laser pointer and
  flashlight point along -z). Point Blank's guns, drawn by their own renderer, keep the old place (aimed down the
  sights, under the middle of the view as before).
- **An armor stand's laser points where its item points** (`source.ArmorStandAim`, common code): along the arm's pose
  and the stand's body, and follows the stand when it is turned or posed, and when Physgun Unbound tilts it. It pointed
  along the stand's head yaw, which a placed stand never sets, so every stand's beam went south. The beam is traced
  from the item's lens. A stand not drawn lately keeps the last drawn direction, turned with its body's yaw or its ship;
  one never drawn (and the server) works the direction out from the stand's yaw, arm pose and the hand's place.
- **Lasers on Valkyrien Skies ships**: a stand on a ship takes the ship's turn (its drawn item, or the pose's direction
  turned by the ship); lasers in item frames on a ship and held by players on a ship already followed it.

### Changed (the gun lights' switch)

- The swap-hands key with a gun carrying a switchable light, on a server without Lively Lighting 0.12.1 or newer, says
  so in the action bar (it did nothing at all, and Point Blank swallows the key for most guns). The server's log says at
  start which attachments the key switches there (`compat.pointblank.GunLightServer`), or warns that none does (the item
  definitions in `config/livelylighting/item_definitions` that ask an attachment for `on` are missing), and warns when a
  player's switch finds nothing switchable on the gun.

### Performance (the client's light hooks)

- **The world's block light read on the client costs less** (`source.GameplayLights`, `client.dynamic.ClientLights`,
  `ClientLightMode`, `ClientLightEngine.levelAt`). With `client.world_light` on, every block light read of the client's
  world comes to Lively Lighting, and Xaero's world map writer reads one for every map pixel: 1.2% of the render thread
  in a profile of 2026-11-30 (2.8% while new land came in). Each read went through two synchronized maps to find its
  level, made a vector, lowercased the renderer setting and walked every light. Now the client's level is found by one
  comparison, no vector is made, the setting is lowercased only when it changes, a read with no light published answers
  at once, and the lights are looked up by the 16-block columns their reach touches from the first light (it was from
  24 lights; `-Dlivelylighting.lightIndexFrom=24` for that), leaving out the lights that light nothing (absorbers, the
  world's lamps drawn on ships) and counting a point light's reach where its falloff ends instead of its whole range.
- **Curio slots are asked only of entities that can have them** (`compat.CuriosLights`). Both sides ask for every living
  entity's curios every tick; that went through the entity's whole capability dispatcher and six reflective calls each
  time (0.4% of the render thread). An entity whose type has no curio slots (Curios' own test before it hands out an
  inventory, a map lookup) is answered at once, and Curios is called through method handles.

## 0.12.1

### Added

- **Lasers reach 1024 blocks and spread with distance** (`client.dynamic.Laser`, `LaserFar`; new client key
  `laser_divergence`, 1.5 milliradians, 0 to 20, with a slider on the Embeddium page). A laser's default `range` is
  1024 blocks (it was 128). The game's own ray is cast only as far as this client holds chunks (the columns are looked
  at along the beam); past them, with Distant Horizons, the beam lands on the terrain Distant Horizons draws there,
  found by its own raycast over its level-of-detail data (`DhApi.Delayed.terrainRepo.raycast`, DH 3.3, by reflection).
  That raycast runs on one background thread, one question at a time, at most every other tick per laser and again
  after a turn of a degree; the answer is a distance along the beam, so a sweep moves the far end smoothly between
  answers, and a frame never waits (`-Dlivelylighting.laserFar=false` leaves it out; `-Dlivelylighting.laserFarDebug=true` logs what each answer hit). Distant Horizons only knows land this client has held, and its look-up cache keeps what it answered for a column, so the cache is made anew every two seconds: one kept for good went on saying "nothing here" for land explored after it was made. Without Distant Horizons the beam
  fades out where the held chunks end. Bodies still stop it within 32 blocks. A beam that lands nowhere fades out over
  its last quarter instead of ending sharp. The beam now spreads as a real one does: it widens with its distance from
  the hand by `laser_divergence` and dims as it widens (half as bright where it has spread to 0.15 blocks across the
  middle, about 200 blocks at the default), the spot where it lands grows to the beam's width and dims with it (never
  under 30%), and near the hand it looks as before. It is drawn in a few pieces cut at 2, 8, 32, 128 and 512 blocks so
  the width and brightness follow their curves. Other players' beams are drawn when they pass within 512 blocks of the
  camera (192 before).

- **A light held in the hand sways behind a quick turn and nods with the walk** (`client.dynamic.HandAim`; new client
  keys `hand_sway`, 0.5, and `hand_bob`, 0.33, both 0 to 1, with sliders on the Embeddium page). A flashlight's or a
  laser's beam (any spot light held in a hand) trailed the crosshair exactly. Its direction now lags a quick turn by
  `hand_sway` of the first-person hand's own lag behind the view (vanilla's `xBob`/`yBob`, which follow the view half way
  a tick: 1 points the beam along the lagged look, 0 keeps it on the crosshair), and nods by `hand_bob` of the view's
  walking bob (the tilt `GameRenderer.bobView` gives the view from the walk). Both are the viewer's own settings, for
  their own light and for every other player's they see: another player's look gets the same half-a-tick lag on this
  client, and their nod comes from their own walk. With the viewer's View Bobbing off, no light nods. Nothing is sent to
  the server; the server's gameplay light keeps the plain look. A laser's spot trails with its beam. Item frames and
  dropped lights neither sway nor nod. A few float operations per held light a frame. Measured turning 10 degrees a tick:
  the beam 9.3 degrees behind the view at 0.5, none at 0; walking, a nod of 0.17 degrees with View Bobbing on, none off.
- **Lights mounted on Point Blank's guns** (`compat.pointblank`; nothing without Point Blank). An item definition named by a
  pattern can now carry `nbt` too (`"item_id": "regex:pointblank:.*"` with `"nbt": {...}`; before, `nbt` worked only with
  an exact id), so one file lights every gun whose attachment list holds a given attachment: a list in `nbt` holds when the
  stack's list has a matching element (`{"as":[{"id":"pointblank:tactical_light","on":true}]}`). Which pattern definitions
  can apply to an item is worked out once per item; a stack of any other item costs one map lookup. An attachment whose
  compound a definition asks for `on` can be switched: with such a gun in the main hand, the swap-hands key (F unless
  rebound) is taken before Point Blank swallows it (it does nothing with a gun that can't go in the off hand) and sent on a
  new optional channel, `livelylighting:gun_lights`; the server flips `on` in that attachment's compound on the gun in the
  player's own hand (three presses at once, then one every four ticks) with a click. Sneaking keeps the plain swap for the
  guns that can be held in the off hand. The gun's tooltip says whether its light is on and names the key. A laser on a gun
  aimed down its sights is drawn from just under the middle of the view instead of the hand, easing between the two over
  four ticks (Point Blank's own aim state for the local player, the gun's `aim` tag for other players). The pack's Point
  Blank extension `CAMACRAFT_GUN_LIGHTS.zip` (a tactical laser and a tactical light for the underbarrel slot) uses it.

### Fixed

- **A ship's lamp no longer flickers while its ship flies a path** (`client.dynamic.ShipBlocks`, `ShipLamps`).
  A glowstone on a ship flown at 10 m/s lit the ceiling over it in
  three ways from tick to tick: as it should, shifted forward, or at a third. The ship's blocks are written into the
  cells the dynamic lights find their way through (Colorful Lighting's block volume), each at the cells whose centres lie
  in it, a little widened so a turned wall has no gaps. A ship flown to a path's node at a player's feet has its middle
  at a whole height, so every block's centre lay on a cell's border: each block was written two cells thick along that
  axis, and along the flight's axis every second tick (half a block a tick). The lamp's light starts in the cell its
  centre falls into, and on a border that came down to the last digits of the ship's transform, worked out once for the
  volume and once for the light: now and then the light started under the doubled deck instead of in its top and went
  round the deck's edge. A ship standing along the world's axes at its own size (within about 0.15 of a block over its
  length) is now written as a whole: each block takes the one cell the ship's place gives it, as in the shipyard, with no
  gap and nothing doubled, and that place keeps its cell while the ship stays within a twentieth of a block of it, so a
  ship hovering on a border never moves its cells. A lamp's light at the tick is put just inside the cell its block was
  written to (by a sixty-fourth of a block mostly, a quarter at most), so it starts where its block is. Turned or scaled
  ships are written as before; stained glass keeps its shares of the cells. Measured on a 3 by 3 deck with a glowstone
  flown 80 blocks at 10 m/s under a white ceiling, riding on it and looking up: before, the share of the light that
  reached the ceiling over the lamp was under 0.95 on every tick (0.11 at the least) and 590 of 1,668 frames were more
  than 10 % off the median, the brightest 11 times it; after, 1.0 on every tick and no frame off by more than 2.6 %
  (largest change between two frames 0.74 of 255 against 17). Seen from beside the path, 15 frames jumped by more than a
  quarter of the brightest before and none after. Per tick a few vector operations a ship; writing a ship mapped whole
  is cheaper than before. `-Dlivelylighting.shipBlocksRigid=false` is the way before.
- **A laser pointed at the feet is drawn from the hand again** (`client.dynamic.Laser`). The side of the beam's start was
  taken from the beam across the world's up, which shrinks to nothing looking straight down: from about 89.4 degrees on
  (and at the game's limit of 90) it fell back to the world's east whichever way the holder faced, so the beam started on
  the left or behind; just above that it turned with the smallest wobble of the look. The side is now the holder's right
  as their yaw has it. Looking straight down (pitch 90) the beam started 0.3 and 0.25 of a block to the left facing
  south and west, and on the right only facing north and east, before; 0.3 to the right at all four after (and at pitch
  89, which was right before too). `-Dlivelylighting.laserSideFromYaw=false` is the way before.
- **A dropped torch's light goes with the torch as it is drawn** (`client.dynamic.ClientLightEngine`). Three things
  kept it from the torch on the screen. Its level rose and fell two levels a tick (`fade_in_rate`, `trail_decay_rate`) and
  held each step for the whole tick, so a torch dropped or picked up came and went in steps: a fading light is now drawn
  from the last tick's level to this one's frame by frame (`-Dlivelylighting.frameFades=false` for the way before; every
  entity light fades so, the held ones too). The light sat still at the item's middle while the item, as the game draws
  it, rises and sinks a tenth of a block: it bobs with it now (`-Dlivelylighting.itemLightBob=false`). And an entity's
  light was placed between `xo` and its place, where the game draws it between `xOld` and its place; a move the server
  sends (a dropped item it puts right where the client's guess of its slide went wrong) sets `xo` ahead and leaves
  `xOld`, so the light stood at the new place a tick before the item was drawn there, 3.6 blocks off in the test
  (`-Dlivelylighting.drawnPlace=false`). Measured on a torch sliding fifteen blocks over ice under the camera: the light
  0.1 block off the drawn torch at most (and 3.6 for a tick where the server put it right) before, 0.000 after; the
  level's change across a tick's edge 9 to 14 times its change between two frames of a tick while it came up before, 0.9
  to 1.1 after. A sine and a lerp per light a frame.

## 0.12.0

### Added

- **Lasers** (`"shape": "laser"` in an item definition; `source.LightShape.LASER`, `client.dynamic.Laser`). A laser is a
  thin beam drawn from the holding hand along where its holder looks, to the first block or body in the way, with a small
  light where it lands and none along the way. However long the beam is, it costs one small point light and one ray a
  frame (the game's own, as the crosshair's: Valkyrien Skies' ships stop it too; blocks without a shape, such as grass,
  and liquids let it through). Blocks stop it up to the definition's `range` (default 128), bodies within 32 blocks. The
  beam is a hot core and a soft glow in the light's colour, a few pixels wide however near or far. It is added to
  what is behind it and leaves the framebuffer's alpha as it is. A bright spot marks where it lands. A laser in an item
  frame points along the frame's facing, turned with its ship; a dropped one shows nothing. The client draws it all: the
  server module places no light block for a laser and the game's rules count none (`gameplay_light`).
  - New client keys: `laser_beams` (true), `laser_beam_opacity` (0.85), and `laser_spot_reach` (3 blocks, 0.5 to 8,
    never more than the definition's level).

## 0.11.5 — 2026-11-29

### Fixed

- **A glowstone turned into a ship with Valkyrien Skies' ship creator no longer leaves a moment of darkness**
  (2026-11-29, `client.dynamic.ShipLamps`, `mixin.client.ClientPacketListenerShipChunksMixin`). Valkyrien Skies gives the
  client world a new ship only at the client's next tick (its client ship world runs the ship packets it received at its
  tick, and holds the ship's chunk packets until then), while a block change is applied at the next frame. Its ship
  assembler holds the world's chunk updates on the client until the ship's chunks tick, so the ship was known first; its
  ship creator (the item that turns the block it is used on into a ship) moves the block as an ordinary change, so the
  world's glowstone could go up to a tick (50 ms, more on a busy server) before the client knew the ship that took it.
  No ship stood there, nothing was drawn, and the ground went dark until that tick. A lamp of the world gone to air where
  no ship is known is now drawn where it was until the ship that took it is known (it then goes on as the ship's lamp,
  drawn ahead of its chunk where that hasn't come, in the same look) or 75 ms pass, 400 ms when a ship chunk came for a
  ship the client doesn't know yet (Valkyrien Skies holds those until it knows the ship). A broken lamp with no ship
  stays lit 75 ms at most, about as long as the world's own light takes to leave the section's mesh; 16 such lamps at
  most. Nothing is looked up per frame: the wait is checked against the clock, the ships asked at the client's tick and
  when a ship's chunk comes. `-Dlivelylighting.shipLampBridgeMs=<ms>` sets the wait, `0` draws nothing for such a lamp
  (the way before).

### Added

- **Item lights for a block of redstone and for fiery metal** (`LivelyConfig`). A block of redstone gives a modest red
  light (level 7) in the hand, on the ground and worn or carried where Lively Lighting looks; Twilight Forest's fiery
  sword and pickaxe (9), ingot (8), block (12), armour (6 a piece) and the Hydra's and the Ur-Ghast's drops (6), the
  pack's generated fiery weapons (`kubejs:fiery_*`, 9) and Umbral Skies' fiery gloves (6) glow orange like hot metal. New
  default definitions are written once into an existing `item_definitions` folder that has no file for them, and their
  ids noted in `item_definitions/added-defaults.txt`, so a definition deleted afterwards stays deleted. A default entry
  may carry a colour; a definition's file name takes an underscore for any character a file name can't hold.
- **`/ll config` completes as it is typed**: the option (every setting it can change, `client.` and `experimental.` ones
  included), then the value (`true` and `false` for a switch, the choices of `lighting_mode`, `client.renderer`,
  `client.falloff` and `client.transmission`, and the value the option holds now, marked "now"). A switch takes `true`
  or `false` only (anything else was read as false), `float` and `long` settings can be set, and a number must be finite.

### Changed

- The pack's flashlight opens to an 80-degree flood: its definition's zoom runs from 80 degrees and 24 blocks to 12
  degrees and 90 in 12 steps (60 degrees and 30 blocks to 12 and 90 in 8 before; the definition's own 35 degrees is step
  8). The zoom itself takes any cone up to 179 degrees; the pack's file is
  `config/livelylighting/item_definitions/kubejs_flashlight.json`.

## 0.11.4 — 2026-11-29

### Fixed

- **Two lamps of one ship no longer share a light** (2026-11-29, `client.dynamic.ShipLamps`, `client.dynamic.ContraptionLamps`).
  A ship's lamp's key was made from the ship and the low 24 bits of the block's packed place, which hold its height and
  part of its z and nothing of its x, so two lamps of a ship (or of a Create contraption) that differed only along x had
  one key. Colorful Lighting keeps one slab a key and took the two for one light jumping between them, so it rebuilt that
  slab on every tick: six ships of four glowstones, held still, rebuilt 2,287 slabs in ten seconds (4.1 ms each, a worker
  core nine tenths busy) and uploaded as many; and the two lamps' holds and fades were one. The key is now made from every
  bit of the ship and of the place. `-Dlivelylighting.uniqueLampKeys=false` is the way before.

### Changed

- **A ship's lamps can be given to Colorful Lighting with their ship** (2026-11-28, `client.dynamic.ColorfulBridge`,
  `client.dynamic.DynamicLight`, `client.dynamic.ShipLamps`; Colorful Lighting 2.14.5). Each lamp of a ship drawn at its
  own size now says where it sits in the ship and how the ship is turned at that moment (`DynamicLightSink.structure`), so
  Colorful Lighting searches where its light may go in the ship's own grid of blocks, along the ship's axes, and the
  ship's walls stop it exactly however the ship is turned. Until now the ship's blocks were written into the world's grid
  of cells round the camera, a turned block to the cells whose centres it covers, and a lamp's light was searched there.
  Lamps on ships drawn at another size, and every light of the world, are as before. Colorful Lighting 2.14.5 keeps this
  off unless `-Dcolorfullighting.shipGrid=true`, and nothing is worked out for it here while it is off;
  `-Dlivelylighting.shipGrid=false` gives it no ship either way, and a Colorful Lighting before 2.14.5 is given none.

## 0.11.3 — 2026-11-29

### Fixed

- **A lamp turned into a ship's keeps its light without a dark moment** (2026-11-28, `client.dynamic.ShipLamps`,
  `client.dynamic.ClientLightEngine`, `mixin.client.ClientLevelShipLampsMixin`). The client module looked at a ship's
  lamps when it first saw the ship and then every 60 ticks. Valkyrien Skies can tell the client of a new ship before the
  chunk that holds its blocks arrives, so the first look found nothing, and a block of glowstone assembled into a ship
  left the ground round it dark for up to three seconds; a lamp then waited up to six more ticks for the slab that keeps
  its light behind walls and came up over two. Now the client level tells the module of every chunk it is sent
  (Valkyrien Skies keeps a ship's chunks out of the game's chunk events, but not out of the level's own call) and of every
  block that gives light changing, and a ship named by either has its lamps looked for and drawn before the next frame,
  the lights of no other ship touched. When a lamp of the world goes while the ship that took it is just there, the
  lamp is drawn on that ship where it will be, at its level, in its colour and under the key it will keep, until the
  ship's chunk with the lamp arrives (at most 20 ticks), so the world's light going leaves no dark frame. Lamps that came
  with their ship, or that such an event found, show at once; a lamp the 60-tick look finds still waits for its slab, and
  then shows whole instead of over two ticks. Nothing is done per frame or per tick for it while nothing changes: one
  shipyard check per chunk that arrives and per change of a block that gives light. `-Dlivelylighting.shipLampEvents=false`
  is the way before.
- **A lamp put on a ship or taken off it changes the server's light at the next light tick** (2026-11-28,
  `dynamiclighting.engine.LightManager`, `mixin.ServerLevelShipLampsMixin`; `server_blocks` and `hybrid`). The server
  module also looked at a ship's lamps every 60 ticks alone; a change of a block that gives light in a ship's shipyard now
  makes that ship due at once. The same switch turns it off.

## 0.11.2 — 2026-11-29

### Fixed

- **Another player's flashlight no longer flickers while they are out of view** (2026-11-27,
  `client.dynamic.ClientLightEngine`). A beam someone else carries was aimed by the game's view of their head between
  its last two ticks. Entity Culling (with its tick culling on, as in the pack) runs only part of the client tick of an
  entity out of the camera's view: the head turns, but its previous turn is never updated, so a player behind the
  camera shining a flashlight past it had a beam that swung, every tick, from where they looked when they left the view
  to where they look now, and the light flickered over everything it lit. The client module now keeps where each
  beam's carrier looked at its own last two ticks and aims the beam between those; the player's own flashlight still
  follows the mouse through the frame.

## 0.11.1 — 2026-11-25

### Fixed

- **A world the client leaves is no longer kept** (2026-11-24, `dynamiclighting.engine.LightCalculator`,
  `client.dynamic.ClientLightMode`). The per-thread memo of which lit entities have their head in a block held the last
  world it was asked about, and the check whether the server runs this mod held the last connection; both kept a world
  the client had left reachable for the rest of the session (with its player and entities) until that thread or check
  saw another world. Both now hold them weakly. Found with a heap dump of the main pack's client after three hops
  between two servers.

## 0.11.0 — 2026-11-22

### Added

- **A spot light's cone can change while it shines** (2026-11-21). A light another mod gives through Camafy's dynamic light
  API may give a new cone angle every tick (a headlight that narrows as a kart speeds up, a searchlight that opens), and
  the next frame draws it: the client module passed the angle on each tick already, and Colorful Lighting 2.14.3 now
  rebuilds the slab that says where a light may go when its cone changes (it was pruned to the cone the light had when the
  slab was built, plus thirty degrees, and a beam opened wider than that stayed cut at the old edge until the light moved
  or turned). The server's gameplay light counted the new cone already.
- **A zoom for flashlights** (`source.BeamZoom`, `source.BeamScroll`, `client.dynamic.ZoomScroll`; `beam_zoom`, true). A
  spot definition with `"zoom": {"nbt": "zoom", "steps": 8, "wide": [60, 30], "tight": [12, 90]}` lets each stack set its
  cone and reach by a step in its tag: the wide end a short flood, the tight end a long narrow beam, the steps between
  them in a line, as the head of a zoom flashlight slides. Sneaking with such an item in either hand, the mouse wheel
  narrows (up) or widens (down) the beam one step a notch instead of scrolling the hotbar; standing, or with anything
  else in hand, the wheel scrolls the hotbar as before, and there is no key to bind. The client sends the notch and the
  server moves the step on the stack's tag (only the notch's sign is read, the item is read from the player's own hands,
  a burst of eight notches and then one every two ticks), so every client draws the same cone; the holder sees the
  setting on the action bar (`Beam 36° · 60 blocks`) and hears a soft click, and the item's tooltip names its beam and the
  gesture. A stack without the tag keeps the definition's own `cone_degrees` and `range`, and its first notch starts from
  the step nearest them. A flashlight switched off zooms all the same, as a real one does. The pack's flashlight
  (`kubejs:flashlight`) has the zoom above in its definition.

## 0.10.2 — 2026-11-16

### Added

- **Headlights you can switch** (2026-11-16, `source.FrameSwitch`, `frame_lights_off_when_powered`). A redstone signal into the
  block an item frame hangs on switches the frame's light off; unpowered it shines as before, so no existing build changes. A
  lever on that block is a light switch, a daylight sensor on it gives night-only headlights without an inverter, and dust
  behind a wall of headlights switches the whole row. The signal is read as vanilla reads it for that block (its six
  neighbours), so it works on Valkyrien Skies ships and on land, in the client renderer and for the server's light blocks and
  the gameplay light, with no packets; on the server a frame whose neighbours' chunks aren't loaded counts as unpowered.
  Plain frames' round lights follow the same switch.

### Changed

- **Only glow item frames make headlights** (`client.plain_frames_are_headlights`, false). A plain item frame on a ship keeps
  its item's own round light, so a ship can store torches and lanterns in frames without casting beams; a glow item frame
  turns its item into a headlight as before. Set the option to make plain frames beams again.

### Fixed

- **Item frames popping off turning ships**: fixed in Camafy 0.1.112 (patch `vs_hanging_entities`). Valkyrien Skies searched
  for a frame's neighbours with the turned box of the frame in the world, which at rolls and yaws that weren't right angles
  reached the frames beside it, and the frame dropped.

## 0.10.1 — 2026-11-16

### Added

- **Held lights play their particles and sounds with the client renderer** (2026-11-16, `client.dynamic.HeldLightEffects`).
  The effects of a light being taken out (a definition's `particles` and `activate_sounds`) and of one put out by water
  or rain (`deactivate_sounds`, a little smoke) were played by the server's block engine only, so a client drawing its own
  light (`client` and `hybrid` modes) got none. Each client with Lively Lighting now plays them for the hands and belts it
  sees within 32 blocks, at the hand (the belt: the hip), with no packets; the server plays them only for the players it
  lights, so nobody hears them twice. A light first seen already shining plays nothing, nor does one lit again within a
  second of going out (switching slots back and forth); one ignition per holder every half second at most; the put-out
  plays only while the same light is still held. `/ll sound off` now reaches these clients too (the mode message carries
  the players whose lights are silent, appended at its end so older versions on either side still read it).
- **Lanterns on the Curios belt, drawn at the hip** (2026-11-16, `client.BeltLanterns`, `#livelylighting:belt_lanterns`).
  Torches are out of the belt tag; lanterns are in: vanilla's two and the pack mods' hanging lanterns (SecurityCraft,
  Biomancy, Caverns & Chasms, Deep Aether, The Endergetic Expansion, Metal Works, The Undergarden, Spelunkery's salt lamp), each optional, through
  the new tag a pack can add to. Players get a `belt` slot from Lively Lighting itself (`data/livelylighting/curios/entities`).
  A lantern on the belt is drawn hanging at the hip away from the main hand, chain up, half size and as bright as its own
  light, following the body's turn and crouch; a lantern with a Curios renderer of its own keeps it. Taking out a lantern
  that has no sound of its own clinks its chain.

### Changed

- **Gentler default effects** (`LivelyConfig.DEFAULT_ITEMS`). A torch played the fire's ambient crackle loop at full volume
  each time it was taken out and the put-out hiss at full volume; a lantern puffed flame out of its glass; the beacon's
  and the conduit's ambient loops and the ender chest's opening sound played on every pick-up. Now: torches a soft whoosh
  (`item.firecharge.use` 0.15) with flame and smoke and a quiet higher hiss when put out; lanterns a chain clink and no
  particles; campfires a quieter crackle; glowstone, sea lanterns and shroomlights the glow sparkle; blaze rods, magma
  cream and jack o'lanterns a small flame; a beacon one short chime; the conduit, ender chest and enchanting table their
  particles only. Light levels are unchanged. Default files nobody edited (still exactly the old default) are rewritten
  on load; edited ones are left alone.

### Fixed

- **A held light no longer flickers behind the pause menu** (2026-11-16, `client.dynamic.ColorfulBridge.framePartialTick`,
  `ClientLights`). Colorful Lighting places the lights with the game timer's partial tick, which keeps running while a
  singleplayer game is paused, while the world is drawn at the moment it paused: the light slid between its last two
  ticks' places twenty times a second. The lights are now placed at the paused moment while paused, and the client
  engine stands still with the world. Harness `ll_pause`.

## 0.10.0 — 2026-11-15

### Added

- **What glows under ultraviolet whatever its colours** (2026-11-14, `config/livelylighting/uv_definitions/`). A
  blacklight makes saturated colours glow; a scorpion is brown and glows blue-green all the same. A file in the new
  folder names entity types (`entity_ids`: ids, `regex:` patterns over ids, `#` entity type tags) and the glow they
  have under ultraviolet: `glow_color` (a hex colour or a dye's name) and `strength` (0 to 4, 1 by default). A part of
  the texture can be picked so the markings glow and the rest stays dark: `min_brightness` and `max_brightness` (0 to
  1), and `hue` (a colour, or degrees) with `hue_range` (degrees either side, 30 by default). `textures` lists textures
  that glow whoever draws them (a layer of a mob, a block entity's texture); a body's own texture needs no naming.
  Written when the folder is missing or empty: arachnids (every `*_scorpion` and `*spider`, Alex's Mobs' centipede)
  blue-green; jellyfish (Aquaculture's, Alex's Mobs' comb jelly) green; crustaceans (mantis shrimp, lobster, Quark's
  crab); fungi (bunfungus, Aquaculture's shroomas, Enderman Overhaul's mushroom fields enderman); bone (skeleton,
  stray, skeleton horse, bone serpent, Twilight Forest's skeleton druid, Iron's summoned skeleton: a pale blue-white on
  the bright part of the texture only); frogs and the mammals found to glow (frog, rain frog, platypus, sugar glider,
  Tasmanian devil). Read at startup, by `/ll reload` and at every resource reload (F3 + T: the list is the client's
  own, nothing of it goes over the network). `client.uv_reactive_entities` (on) switches it off.
  - Drawn by Colorful Lighting 2.14.0 or newer (`client.dynamic.Fluorescence` hands it the list by reflection; an older
    one draws no such glow, logged once), in every lighting mode, where ultraviolet reaches: a blacklight block or an
    ultraviolet dynamic light (a flashlight with `color: "uv"`). An entity that is not on the list costs one lookup by
    its type while ultraviolet is about, and nothing without.
  - Harness `ll_uv_entities` (the main pack): a spider, a husk and a skeleton under two blacklights, with the list and
    without.

### Fixed

- **A lamp that needs redstone no longer shines in the hand** (2026-11-14, `source.PlacedLight`). An item without a
  definition takes its block's light (`auto_detect_block_light`), and the block's default state was asked. A block
  that names no default state gets the game's first state, and the first value of a true-or-false property is true:
  Quark's crystal lamps were "lit" by default and gave a light of 15 in the hand, though they are dark when placed
  without power. The block is now asked what it is when it is set down with nothing round it (its own placement rule,
  far below the world: no chunk is touched, nothing powers it, no water is there, no player), once per block and only
  for blocks whose states differ in light; a block whose rule needs more than that keeps its default state's light.
  A sea pickle, whose default state is in water, is dark in the hand too. An item definition still gives any item a
  light on purpose. Harness `ll_held_lamps` (the main pack).

## 0.9.1 — 2026-11-14

### Changed

- **The staff commands take a permission** (2026-11-11). `/ll reload`, `purge`, `toggle <entity>`, `add`, `remove` and
  `config` (and the same under `/livelylighting`) ask for operator level 2 as before, or the permission
  `livelylighting.command.livelylighting` from a permissions mod on the server (LuckPerms, through Camafy's
  `Permissions`). `/ll toggle` for yourself and `/ll sound` stay everyone's. Nothing changes on a server that sets
  nothing up. Needs Camafy 0.1.89.

### Fixed

- **Many lights in one place no longer slow every light check of the world** (`gameplay_light`). The server kept every
  light near a player in one list without an end, and each question about how bright a place is (mob spawning, snow
  and ice, crops, other mods) went through all of it: a room of thousands of light-giving item frames made every such
  check in that world thousands of steps long, wherever it was asked. A world now counts at most
  `gameplay_light_max_sources` lights (256; 0 for no cap): the players' own always, then the nearest to a player
  first, and lights merged from them on top. And a question goes to the lights that can reach its chunk section
  alone (a point light as far as its level, a spot light inside its cone; nine lights or more, fewer are asked one by
  one as before), so a place nowhere near a light is answered at once. Past the cap the farthest lights from the
  players give the world no light until they are among the nearest again.

## 0.9.0 — 2026-11-11

### Added

- **The world's lamps light the ships beside them, with the client module.** A Valkyrien Skies ship's blocks are kept,
  and lit, far from where the ship is drawn, so a torch on the quay lit the quay and not the hull moored at it. The
  server module puts a light block onto the ship for every such lamp; the client module had nothing in its place, and a
  ship beside a lamp stayed dark. Now the light-giving blocks of the world within reach of a ship near the camera are
  found (per chunk section, a palette test first, read again every two seconds; a lamp broken is gone at once), the
  ones that reach the ship brightest are kept, and each is drawn as a light in the lamp's own colour on ships' blocks
  alone: the world has that lamp's light already and is left as it is. The ship's own blocks are in the light's way and
  its glass tints it, as with any dynamic light. `client.world_lamps_per_ship` (8, 0 to 32, 0 for off). Needs
  `vs_support`, the shader renderer and Colorful Lighting 2.13.0 or newer (`DynamicLightSink.SHIPS_ONLY`); a lamp two
  ships share is one light, and blacklights are left to their own field. Harness `ll_ship_world`: a deck two blocks from
  a glowstone reads 165 of 255 at its near edge and 91 at its far edge, 0 and 1 without, and the floor of the world
  reads the same either way.

### Fixed

- **An end gateway on a ship gave light instead of taking it.** A ship's lamps were its blocks that give light for the
  game, at the level the game says. Colorful Lighting gives some of those no light of their own and makes them absorb
  instead (its `light/emitters.json` and `light/absorbers.json`: an end gateway, an end portal), so placed in the world
  the gateway darkened the room and on a ship it shone white at level 15. A ship's and a contraption's lamps now take
  the level Colorful Lighting gives the block (2.13.0), and a block that absorbs is a light that absorbs: it takes the
  block light round it as it does in the world, leaves the sky's, and takes from the dynamic lights on its own ship,
  whose stored light its darkness has taken down already. With an older Colorful Lighting the lamps are as before. The
  server module's light blocks still go by the game's level.

## 0.8.0 — 2026-11-11

### Added

- **Lights that absorb light.** A definition whose `"color"` is `"absorb"` (also `"dark"`, `"darkness"`, `"void"`), or
  a stack whose `color_nbt` tag says so, is a light that takes light away: an item in the hand that darkens the room
  round its holder, a flashlight whose beam cuts a dark cone into a lit wall. Its level, shape, cone and range are a
  light's; `"absorb:#00FFFF"` takes only those channels (here green and blue, leaving red light). Drawn by the client
  module with Colorful Lighting 2.12.0 or newer (`DynamicLightSink.ABSORB`); with an older one, and for the server module,
  light blocks and anything that asks how bright a place is (`world_light`, `gameplay_light`, Camafy's
  `DynamicLights.lightAt`), such a definition gives nothing at all. It never merges with other lights, shows no beam in
  the air and lights no holder.

## 0.7.2 — 2026-11-11

### Changed

- **A headlight's spill is small.** It reached as far as its level, nine blocks all round the frame, which lit far more
  of a ship than a lamp pointing away would. It is now a light of level 10 at the frame that is gone four blocks from it:
  `client.headlight_spill` (10) and the new `client.headlight_spill_reach` (4.0 blocks).

## 0.7.1 — 2026-11-11

### Added

- **A headlight on a ship shows where it comes from.** A lit item in an item frame on a Valkyrien Skies ship is a beam
  that points away from the ship, so nothing of it lit the ship: the beams came out of the dark. The frame and its item
  are now drawn lit, and a dim round light at the frame lights the ship's blocks beside it. `client.headlight_spill`
  (9, 0 to 15, 0 for off).

### Fixed

- **A flashlight switched off lit a round patch about its holder for a moment.** A light fading out took the empty
  definition's shape, a point light, at the level it was fading from. It now keeps the shape, cone, range and colour it
  had (a red beam also faded in the default colour).
- **A blacklight lamp on a ship is a blacklight.** A ship's lamp takes the colour of the light stored round it, which for
  a blacklight is only the violet that shows of it. A lamp whose block Colorful Lighting calls ultraviolet stays so.

## 0.7.0 — 2026-11-10

### Added

- **One item, a light colour per stack.** An item definition with `"color_nbt": "color"` reads its light's colour from
  that key of the stack's tag, as text (`"#00FFAA"`, a dye's name such as `"red"` or `"light_blue"`, `"uv"`) or as a
  number (`0xRRGGBB`). A stack without the key, or with a value that is no colour, keeps the definition's own `color`.
  `/give @s kubejs:flashlight{color:"red"}` and `{color:"uv"}` are a red flashlight and a blacklight of the same item.
  Held items, dropped items, items in frames and on armor stands all follow it.
- **A definition's `color` takes names.** The sixteen dye names and `uv` (also `blacklight`, `ultraviolet`) beside
  `#RRGGBB`.
- **Blacklights** (the client module needs Colorful Lighting 2.11.0). A light whose colour is `uv` is handed to Colorful
  Lighting as a blacklight: a dim violet light that makes saturated blocks glow in their own colour, as a point or as a
  flashlight's beam. With an older Colorful Lighting, and as the server module's light blocks, it is a plain violet
  light. A blacklight is never merged with the lights near it (`client.cluster_merging`): a merged light has one colour,
  and a blacklight is not a colour.

## 0.6.8 — 2026-11-10

### Added

- **A lamp on a scaled ship reaches as far as its ship is scaled** (Valkyrien Skies; the client module needs Colorful
  Lighting 2.10.6). A lamp on a ship drawn at another size lit the same 15 blocks of the world as on a ship at its own
  size: a small model's lanterns flooded the room, a large ship's lit a patch of its own deck. The client module now
  stretches such a lamp's falloff by the ship's scale, as bright at the lamp either way: a glowstone on a ship at half its
  size reaches 7.5 blocks, at one and a half 22.5. A point lamp on an enlarged ship reaches at most
  `client.scaled_lamp_max_reach` blocks (24, 15 to 48), a beam at most 48: the volumes a light's paths are kept in. A lit
  item in a frame on the ship is one of its lamps here. The server module's light blocks lose a level per block whatever
  is asked, so there the block's level goes with the scale: a lamp on a ship at half its size is a block of level 8, and a
  ship larger than its own size gains nothing (level 15 is the most a block gives). `lamps_scale_with_ships` (true;
  `-Dlivelylighting.lampsScaleWithShips=false` for a run) is the switch, read by the server module from the server's file
  and by the client module from the client's. Not scaled: fire on a ship and Create's contraptions. Where Colorful Lighting
  propagates the lights through its light engine instead of its shaders, a lamp keeps a level per block at every size.
  Harness `ll_r9_scale`: against the same ship at its own size the lit floor reached 0.50 times as far at half size, 1.50
  at one and a half and 1.57 at twice the size (the 24-block limit gives 1.6), with the brightness beside the lamp 0.98,
  1.01 and 0.88 of the full-size ship's; with the switch off 1.04, 0.99 and 1.00; in `server_blocks` mode the block light
  at the lamp was 15, 8, 15 and 15.

### Documentation

- The README says who decides the lighting mode: `lighting_mode` is read by the server alone (in singleplayer and on a LAN
  world the host is the server), the mod's one channel only sends from the server to the clients, and the commands that
  change the mode need permission level 2. A client can only choose whether it draws its own lights.

## 0.6.7 — 2026-11-10

### Fixed

- **The colour behind a ship's stained glass moves with the ship** (Valkyrien Skies; needs Colorful Lighting 2.10.5). With
  a ship of coloured glass flown past a standing dynamic light, the tinted light behind it stood still and then leapt.
  Two causes. The volume the light is propagated through took a ship's blocks afresh only every ten ticks unless the ship
  carried lamps; a ship with blocks that tint light, within reach of a dynamic light, now has it rebuilt as it moves, a
  fiftieth of a block at a time and as often as `client.light_path_update_ticks` allows
  (`-Dlivelylighting.shipGlassRebuilds=false` for the way before). And a ship's block was written to whole cells of that
  volume, so the colour moved a block at a time however slowly the ship went; a block that tints light is now written by
  the share of each cell it takes up, exact for a ship along the world's axes and counted over 32 points a cell for a
  turned one (`-Dlivelylighting.shipBlockCoverage=false`, which also ends the rebuilds: which ships tint light is learnt
  from the shares). Blocks that stop light are whole cells as before: the shadow of a moving ship's hull from a standing
  light still moves a block at a time. Harness `ll_r9_shipglass`: flown at 2 blocks a second the red light behind the glass
  moved in every judged tick with a largest step of 2.4 times its mean (before: 10.2 times, standing for 7 ticks); at 0.6
  blocks a second 2.6 times (14.1), and turning as it went 4.2 times with no stand over 3 ticks (14.1, standing for 12).

## 0.6.6 — 2026-11-10

### Added

- **`client.light_path_update_ticks`** (1, 1 to 10; needs Colorful Lighting 2.10.4; "Light Path Update Interval" on the
  Embeddium page; `-Dlivelylighting.lightPathUpdateTicks` for a run). The fewest ticks between two updates of where one
  moving light's light may go, on the shader renderer with `voxel` transmission. At 1, as before, a light's shadows and the
  colour it takes behind stained glass follow it every tick. At more they follow that many ticks apart: at 4 a walking
  torch's shadows trail it by up to a block and the colour behind glass moves in steps. The light itself, its place and its
  falloff, still moves every frame, and a new light's first paths never wait. Higher values spare the background thread that
  works the paths out and the uploads of their textures when many lights move at once: with 64 lights moving, that thread
  took 95% of a core at 1, 34% at 4 and 15% at 10, and the uploads 2.6%, 0.9% and 0.4% of the render thread (harness
  `ll_stress`). The frame rate was the same within the measure's noise at every value, so this is a setting for a processor
  with few cores.

### Changed

- **How much dynamic light reaches a place is looked up by column from 24 lights on** (`-Dlivelylighting.lightIndexFrom`
  for another count). The game asks the client's raw brightness many times a frame (`client.world_light`), and every
  question went through every light: a tenth of the render thread with 256 lights. With 256 lights standing the frame rate
  went from 0.91 to 0.96 of the rate without any, with 256 moving from 0.83 to 0.90.

## 0.6.5 — 2026-11-10

### Changed

- **Whoever holds a beam is drawn a little lit, and never by the beam itself** (`client.spot_holder_glow`, 6; needs
  `client.lit_carriers` and Colorful Lighting 2.10.3). A flashlight's cone starts at its holder and points away, and its edge
  lit the body now and then: the holder was dark with lit moments while turning slowly. The holder's own beams are now left
  out of their light, and they are drawn at least block light 6 in the beam's colour, with nothing round them lit. A point
  light in the hand lights its holder as it always did.
- **A carrier's glow has its light's colour** (a kart under warm headlights; white before), and the lights that glow on an
  entity are left out of its own light, for whoever rides it too.

### Added

- **Xaero's maps drop the light a dynamic light left** (`client.map_refresh`, true; with `client.world_light`). The minimap and
  the World Map read the world's light and so show a held torch, but they redraw a chunk only when told of a change in it, and
  a light that moves on or goes out changes no block: its light stayed on the map. Every four ticks the chunks a light's reach
  left or entered are marked for a redraw the way the maps' own block updates mark them. Without Xaero's maps nothing is done.

### Fixed

- **A small ship's lamps no longer flicker.** A block of a turned or scaled ship was written into Colorful Lighting's block
  volume at its centre's cell and the cells of its eight corners, up to eight cells for one block: a one-block ship with a lamp
  on each face stood in a dark lump of its own cells that changed with every turn, and its lamps were shadowed by it in turns.
  A block now takes the cells whose centres lie in it, and a lamp its own cell alone
  (`-Dlivelylighting.shipBlocksCentreSampled=false` for the corners).
- **The block volume follows a ship with lamps as it moves.** The volume is rebuilt every ten ticks; in between a moving
  ship's lamps shone from among the cells its blocks had left. A ship with lamps within 56 blocks of the camera that has moved
  a quarter of a block or turned about three degrees has the next build asked for at once, every second tick at most
  (`-Dlivelylighting.shipLampRebuilds=false`; Colorful Lighting 2.10.3).

## 0.6.4 — 2026-11-09

### Changed

- **A merged light is its members' light added up by how close they are.** It was as strong as the brightest light plus the
  group's span, so it was at its brightest just before the group parted and dimmed as the lights came together. Now two torches
  side by side give a light three levels brighter than one (level 17 from two of 14), every doubling adds three, and from half
  `experimental.cluster_merge_distance` outward a light counts less, down to nothing at the merge distance: the merged light
  grows as lights close in and has faded to nothing where they part. The client's drawn lights, the server's light blocks and
  the gameplay light all use this one rule.
- **Lights merge only with a clear line between them.** Two torches on either side of a wall stay two lights. The line is
  looked at again every five ticks and when a light changes its block.
- **A long row or ring of lights no longer makes one light far from its members.** A group is cut while one of its lights is
  farther than the merge distance from the group's middle, so each merged light lies among the lights it stands for.
- **The server's light blocks merge by distance, not by a grid.** Carried lights were grouped by cells of the merge distance,
  so two holders merged or not by which side of a cell border they stood on and the light jumped as one crossed it. Every
  carried light now keeps its own light and the merged light is added over the group. A ship's lamps are grouped in the
  ship's own grid, so the same lamps stay together however the ship moves.
- **Up to sixteen merged lights on the client** (`client.max_merged_lights`, 12; six before). A nearer group takes the place
  of the farthest merged light, which eases out first. Needs Colorful Lighting 2.10.2 for walls to stop more than four of them.
- **Switching `client.cluster_merging` or `experimental.cluster_growing` off in a running game eases the merged lights out**
  over about three quarters of a second, where they went out in one frame.
- **Gameplay light stops at walls** (`gameplay_light_occlusion`, on): the server counted every light straight through
  everything, so a torch carried along a corridor kept mobs from spawning in the cave behind its wall. Each light now spreads
  the way a placed lamp's does, and a spot light counts inside its cone only, where a straight line from it is clear.

### Added

- **Lamps join merged lights** (`client.cluster_lamps`, on): lamps on ships and contraptions and a burning ship's fire join a
  group that has a carried light in it. Lamps alone never merge. Spot lights still never merge.
- **A new light waits for its walls** (`client.hold_new_lights`, on; shader renderer): a light taken out behind a wall lit the
  room beyond for a tick or two, until Colorful Lighting had worked out where its light may go. A new light now stays dark
  until then, six ticks at most, and is let up over two.

### Fixed

- **Lightmap renderer: a ship's lamp is tinted by the ship's stained glass.** The lamp's light now carries the tint of the
  ship's own blocks between it and the open side, as the shader renderer's block volume already did. A contraption's lamps
  are not tinted by the contraption's blocks on this renderer.
- A spot light's level is drawn between ticks like a point light's.
- The build no longer uses the `ResourceLocation` constructors Forge marks for removal.

## 0.6.3 — 2026-11-09

### Added

- **Lights near each other merge on the client** (`client.cluster_merging`, on; needs `experimental.cluster_growing`, the switch the
  server's light blocks merge by): point lights of entities, dropped items and other mods closer than
  `experimental.cluster_merge_distance` to one another add one larger light over their middle, as strong as the brightest plus the
  group's span, up to 15 plus `experimental.max_influence_radius` (24 at most). With Colorful Lighting 2.10.1 a strength over 15 is a
  core of full light and a reach that much longer; an older one draws a light of 15. The merged light eases in and out as lights
  join and part, follows its group every frame, takes the group's blended colour and stays dark until Colorful Lighting knows where
  its light may go, so it never shows through a wall first. Six merged lights at most, the nearest first. Spot lights, the lamps of
  ships and contraptions and a burning ship's lights stay on their own.

### Changed

- With `gameplay_light` and `experimental.cluster_growing` the server counts lights near each other as the merged light the client
  draws over them.

## 0.6.2 — 2026-11-09

### Added

- **A light's carrier drawn lit by it** (`client.lit_carriers`, on; Camafy 0.1.85's `LightSource.glow`): an entity that carries a light
  asking for it, and whoever rides it, is drawn at least that bright, with nothing round it lit. MKW Mobility 0.1.4's karts ask for it
  under their headlights, which point away from the kart.
- **Definitions keyed to NBT**: an item definition with `"nbt": {...}` applies only to stacks whose tag holds those values (a flashlight
  a script switches on and off), matched when the stack is looked up; a definition without `nbt` applies to every stack of the item.

### Changed

- With Colorful Lighting 2.10.0 the light is the smooth analytic light again at every point, moving with its source every frame, scaled
  by where the blocks let it go (per light: 1 in the open, less round a corner, 0 behind a wall): 2.9.x's field interpolated summed levels
  per cell, which stepped and flickered as a light moved. A spot light no longer lights two blocks round itself (`DynamicLights.lightAt`
  agrees): that put a blob of light on the ground round a kart and on a flashlight's holder.

## 0.6.1 — 2026-11-09

### Added

- **Item frames on ships are headlights** (`client.frames_on_ships_are_headlights`, on): a lit item in a frame on a Valkyrien Skies
  ship shines as a cone along the frame's facing, turned with the ship.

### Fixed

- An item definition for an item registered after the definitions were read (a KubeJS item) never applied: the id is kept and
  matched when the item is first looked up.

### Changed

- With Colorful Lighting 2.9.1 a round light is round again (the field's levels are the analytic falloff wherever the way through the
  blocks is straight) and a moving light slides between ticks instead of stepping; a spot light lights everything within two blocks of
  itself, so a kart's body under its headlights no longer flickers (`DynamicLights.lightAt` agrees).

## 0.6.0 — 2026-11-09

### Added

- **Light that spreads like Minecraft's** (2026-11-09, with Colorful Lighting 2.9.0). On the shader path a dynamic light is propagated through
  the blocks round the camera the way a placed lamp's light is: a level lost per block along the path, stopped by walls, tinted by stained glass,
  round corners, with the blocks of Valkyrien Skies ships included (`client.transmission` `voxel`, on). 0.5.1 marched a straight line from each
  vertex to each light, which drew hard shadows with jagged edges, black behind every wall and no light through a ship's glass.
- **Colours for every light.** A definition without a `color` takes the colour Colorful Lighting gives its source: a held glowstone lights the
  ground orange as the placed block does, a burning mob's light is fire's, a ship's or contraption's lamp its block's (Colorful Lighting 2.9.0 for
  lamps). Before, every such light was white.
- **Dynamic light is the world's light on the server** (`gameplay_light`, on): mob spawning, snow and ice melting, crops and anything else that asks
  how bright a place is see the carried, worn and burning lights and other mods' lights, as they saw the light blocks; a point light of each
  source's level losing a level per block (walls don't stop it). Idle in `server_blocks` mode. Camafy's `DynamicLights.lightAt` is answered on
  the server from the same lights, and the client's raw brightness (`getMaxLocalRawBrightness`) from what it draws.
- **A client on a server without the mod draws for itself** (`client.draw_without_server`, on): a vanilla server or another pack says nothing
  about a mode, and the client draws the light it can see; a server with an older Lively Lighting places blocks and is never drawn over. The mod
  works on the server alone, on the client alone, or both.
- **A Lively Lighting page in Embeddium's video settings** with the client keys: renderer, falloff, light through blocks, propagated lightmap
  lights, spot beams and their opacity, the shader and lightmap budgets, drawing without a server.
- `client.spot_beam_opacity` (0.06): the beam's opacity at the light (a fixed 0.22 before, far too solid).
- `client.world_light` (on): the client's own block light layer and raw brightness answer the drawn dynamic light, for mods that read
  how bright the player's place is.

### Fixed

- A light put away vanished at once instead of fading out: the fading light's reach took the wanted level (0), so it reached one block. The
  reach follows the faded level now, and other mods' lights that stop being given fade out where they were (they vanished at once too).
- Other mods' lights fade with `smoothing`, as players' do (they needed `smoothing_all_entities`).

## 0.5.1 — 2026-11-08

### Added

- **Other mods' lights** (2026-11-09). Camafy 0.1.84's `light.DynamicLights`: a mod registers a provider and its point lights and spot cones
  are drawn with the mod's own (faded the same, in their colour); `DynamicLights.lightAt` is answered from what the client draws. MKW
  Mobility's karts get headlights this way. Camafy 0.1.84 is the floor now.
- **Spot beams** (`client.spot_beams`): a faint additive cone in the air along a spot light, brightest at the light and gone at its range.
- **LambDynamicLights item files** (`assets/<ns>/dynamiclights/item/*.json`) are read on the client at every resource reload as definitions
  of the lowest priority, so a pack's existing light sources light here without conversion.
- **Light through blocks** (`client.transmission`: `voxel`, on by default): with Colorful Lighting 2.8.1 the shader path marches each light through
  the blocks round the camera: a wall stops it (a torch behind a wall lights neither the room beyond nor the ground through the floor) and
  stained glass tints it, as Colorful Lighting's filters tinted the block mode's light. `off` lets light through everything, as other dynamic
  lighting mods do.
- **Propagated point lights on the lightmap path** (`client.lightmap_propagate`, on): with Colorful Lighting 2.8.1 a point light is a lamp its
  engine propagates, stopped by walls, tinted by glass, read by shader packs as block light.

## 0.5.0 — 2026-11-08

### Added

- **The client module** (2026-11-09). Dynamic light drawn on the client with no light block placed: the same sources, definitions and
  configuration keys as the server module, read by the shared `LightCalculator`. With Colorful Lighting 2.8.0 the lights are handed to
  its dynamic light provider API and drawn in colour through its light sampling, or in its Embeddium and Flywheel shaders where no
  shader pack replaces them (no mesh rebuilt when a light moves); without it, white light through the vanilla and Embeddium light
  lookups with a rebuild budget. `lighting_mode` (`server_blocks`, `client`, `hybrid` default) decides who shows the light; the
  server tells each client in a `Mode` message (channel version 3), with the forced and switched-off entities of `/ll add` and
  `/ll toggle`. In `hybrid` the server places light blocks only where a player whose client lacks the mod can see them.
- **Light shapes.** `shape` (`point`, `spot`), `cone_degrees`, `range` and `color` on item, entity and block definitions; spot lights
  are headlights on ships and contraptions and flashlights in hand. `block_definitions/` (default: `minecraft:end_rod` is a
  headlight), the tags `#livelylighting:headlights` and `#livelylighting:flashlights`. `client.falloff` picks vanilla's diamond or a
  round light.
- **Create contraptions** are moving structures like ships: their lamps light the world as they move (client module).
- `/ll config` sets string options too (`lighting_mode`, `client.renderer`, `client.falloff`).

### Changed

- `LightCalculator` takes any `Level` and is thread-safe (the client and the integrated server share it in singleplayer); entity
  definitions are full definitions (shape, colour), not bare levels.
- The description no longer says "fully server-sided".

## 0.4.4 — 2026-10-18

### Added

- **Curio slots light up** (2026-11-06). With Curios installed, an item with a light level worn in any curio slot (a torch or lantern on a belt) lights its wearer like one in the off hand: the server takes the brightest worn curio into the entity's light (`LightCalculator`; a `curios` source of its own on the cluster path), clients are told the light comes from the curios (`LightSources.SLOT_CURIOS`, the token a fold of the worn items' ids both sides compute alike) and colour it from the first worn curio Colorful Lighting knows a colour for (`LightSourceColors.curioColour`). Curios is reached by reflection (`compat.CuriosLights`); nothing changes without it. Config `curios_lighting` (on). The mod also puts the torch, soul torch, lantern and soul lantern in Curios' `curios:belt` tag, so a pack with a belt slot (Spyglass Improvements adds one to players) can hang a lantern there. Pack harness `ll_curios` (the main pack).

### Fixed

- **Camafy is required on both sides** (2026-10-25). Its `mods.toml` entry was `side="SERVER"`, and Forge never checks a server-side dependency on a client, so a singleplayer install without Camafy loaded and then failed once the light engine ran in its integrated server (`LightManager`, `LightLogic`, `LightPropagator` use Camafy's ship classes unguarded). Now `side="BOTH"`: Forge names the missing Camafy at startup. Clients still don't need Lively Lighting to join a server that runs it.
- **A burning entity's light white** (reported 2026-10-17: when an entity first catches fire its light is white, and only turns fire-coloured once it starts moving). Not reproduced as such: in the pack harness a pig and the player set alight, still and moving, had fire's colour from the first tick their light had any (`ll6_ignite`). What does make a burning entity's light white: a light merged from several sources (with `cluster_growing`, each of an entity's slots is a source of its own, and with ultra smoothing they share the eye's cells) took the brightest of each channel of every source at full strength, so the plain white glow of an enchanted item (`enchanted_items_glow`, level 6) held by a burning mob or player won every channel over the fire (level 15), and a torch's near-white did the same; the light stayed white as long as the item was held and the fire burned. Each source now carries its own light level (the channel `livelylighting:light_sources` at version 2; the kind's upper bits), and the client colours a merged light by the light each source gives (its colour at its level, the brightest of each channel, brought back to full for the brightest source): fire over an enchanted sword's glow is fire, slightly warmed; a torch (14) beside a soul lantern (10) is the torch's colour. An older client without the new channel version keeps Colorful Lighting's own guess.
- **A ship with many lamps cost clients their frames as it moved** (reported 2026-10-17: many light sources on one Valkyrien Skies ship generate a lot of frame drops for clients as it moves; a hard cap for dynamic light sources on a single ship in the config was suggested).
  - Cause: a ship's lamps are projected into the world as the mod's light blocks, merged into one light per `cluster_merge_distance` cell; with `cluster_growing` on (the pack's config) a merged cluster grows by the span of its members, and a cluster of lamps 5 blocks apart put a blob of up to a hundred level-15 light blocks round its centroid, every one of them moved (a block change on the server, a light update and a chunk rebuild on every client) each time the ship crossed a cell.
  - Fix: a cluster made of a ship's lamps alone never grows (one light block per merged cluster at the lamps' level; growth is for lights spread over a span, several holders' torches), and new option **`max_lamps_per_ship`** (default `32`): at most that many of a ship's lamps are projected, the brightest first, then the nearest a player (chosen again with the ship's lamp scan every three seconds); the rest give the world no light, the ship's own blocks stay lit by its lamps as ever. `-Dlivelylighting.shipLampsGrow=true` and `-Dlivelylighting.maxLampsPerShip=<n>` flip both live (the pack harness's A/B).
  - Measured (pack harness `ll6_shiplamps`: a 33x33 plank deck hovering with 64 sea lanterns in a grid, the pack's config (cluster growing, ultra smoothing), cruising 15 blocks east at 3 m/s and back, watched from the ground, the switches flipped live in one session): as before (clusters grown) the server wrote 3,725 light blocks a second (1,649 placed, 1,647 removed, the rest re-levelled), the client ran 705 block-light section updates a second, frames p95 21.1 ms / p99 98 ms, 22 of 10 s over 50 ms, server ticks mean 21 ms, p95 69 ms, 18 over 50 ms; not grown: 121 writes/s, 259 section updates/s, frames p95 14.8 ms / p99 48 ms, ticks mean 17 ms, p95 20 ms; capped at 16: 61 writes/s, 191/s, p95 10.9 ms / p99 17.7 ms. The deck's light blocks in the world: 21 for the 64 lamps (merged per 6-block cell), 10 under the cap of 16. Standing still every variant costs nothing (0.4 writes/s).
- **Held automatic emitters were white** (the Colorful Lighting compat didn't work with its automatic emitters: held, they always looked white, while placed they had the proper colour). Colorful Lighting's side: the colour it gave a held or dropped light item took only an `emitters.json` colour (a block it had sampled from its texture, or an entry marked `auto`, came out white); it now gives the colour the placed block emits (Colorful Lighting `DynamicLightsCompat.resolveStackColor`, `Config.getLightColor(Block)`); nothing changed here, the client half already asks Colorful Lighting for the item's colour.

### Tests

- Pack harness `ll6_held` (held automatic emitters' colour against placed), `ll6_shiplamps` (64 lamps on a 33x33 deck cruising at 3 m/s: frames, light updates, block writes, the cap).

## 0.4.3 — 2026-10-14

### Fixed

- **Coloured light turning white** with Colorful Lighting (2026-10-12): a dynamic light source moving too fast lost the colour of its trail; a held dynamic light source switched for an empty hand faded out white; two Valkyrien Skies ships with blue light brought next to each other clustered their light together and it turned white; and a ship nearing a red lamp lit up white at the edge of the lamp's reach before it turned red.
  - Cause: Colorful Lighting worked out the colour of each of the mod's light blocks itself, every time the block's light was spread: from the coloured entity within 8 blocks of it, or, near a ship, from the light it had stored round the block's mirror across the ship's boundary (a lamp within 3 blocks there, or a cell bright enough to tell a hue). A trail cell fading a few ticks behind a fast holder is more than 8 blocks from it; a light fading after its item was put away has a holder that holds nothing; a light merged from several lamps stands where none of them is; the dim edge of a world lamp's light on a ship has nothing bright enough round its mirror. All of them fell back to white.
  - Fix: every light now carries what it stands for (`LightSources`): the entity, the slot its light comes from (or the hands and armour together) and what is in it; a lamp's block, in the world or in a ship's shipyard; a burning ship. A merged light carries every one of its sources (at most four). The server tells each client with the mod what the lights round it stand for (channel `livelylighting:light_sources`, optional on both sides; `LightSourceSync`): each light once, again when its sources change or when the player starts watching its chunk again, nothing when nothing changed. A light fading out keeps the sources it was lit with. The client half (`client.LightSourceColors`, with Colorful Lighting) works out the colour Colorful Lighting gives each source (an item's colour, an entity's, fire's, or the colour a lamp's light leaves it with, a filter beside it included; several sources per channel, as light adds up) and answers Colorful Lighting's block light colour API with it. An entity's light waits up to a second for this client's copy of the entity to hold what the server's did.
  - New server option `light_source_colors` (default `true`). Clients without the mod keep Colorful Lighting's own guess; `-Dlivelylighting.noLightSourceColors=true` on a client ignores what it is told (an A/B). Needs a Colorful Lighting with the source colour helpers (2026-10-12); with an older one the client half says so in the log once and stands down.
  - Measured (pack harness, the pack's config: ultra smoothing and cluster growing on; light blocks read on the client with the colour Colorful Lighting stored in their cell, "white" = under half the saturation of a soul lantern's #36d9e6; the client switch flipped for the A/B in otherwise identical sessions): a soul lantern carried at 2.5 blocks a tick, 46 of 250 trail cells white -> 0 of 210; at 5 blocks a tick 214 of 408 -> 0 of 298; put away, 6 of 8 fading cells white -> 0 of 6; a stone ship nearing a glowstone in red glass, the first light on it at 15 blocks white (#333333) -> red. Two beacon ships in blue glass brought together a block at a time and carried together at 3 m/s (112 merged light blocks at the end), and two soul-lantern ships, stayed coloured both ways in these runs (the merged light lands near a lamp there); the merged light now takes its lamps' colour wherever it lands. The main pack, with the fix: 0 white cells in every phase.
- **A click when something catches fire** (the sound for an entity catching fire should be the flame sound alone, without the little flint-and-steel-like click that played with it). A burning entity's light played the fire charge's whoosh and flint and steel's click together; it now plays only the whoosh (`LightCalculator.FLAME_SOUNDS`).
- **Ignition sounds and particles over and over** (standing on a burning ship in creative, the ship tried to set the player alight over and over, and the mod's sound and particles played every time). A creative player's fire lasts one tick (vanilla), and a burning ship set it alight again every few ticks, so the player's light went out and came back each time and its flame sound and particles played every half second. A source lit again within a second of going out is now the same light flickering, not a new ignition: no sound or particles again (`IGNITION_REARM_TICKS`). Camafy 0.1.37 no longer sets such a player alight at all.

### Tests

- Gametests `LightSourceTests`: a held light names its holder and what it holds, a light put away keeps its sources while it fades, a light merged from two holders names both.
- Pack harness `llcol_trail`, `llcol_ships`, `llcol_fire`.

## 0.4.2 — 2026-09-29

The client-performance update, driven by profiling (client block-light propagation was ~14% of the render thread with ~100 moving sources): far sources now update less and freeze in place between refreshes, world-join ignition is budgeted, and config files upgrade themselves.

### Added

- **`/ll purge all`** — besides the light blocks the mod has a record of, removes every `minecraft:light` block in the loaded chunks within view distance of each player and in every loaded Valkyrien Skies ship, recorded or not, and logs each unrecorded one it removed. For light blocks the mod lost track of (see Fixed); a light block placed on purpose in that area goes too, hence the log. Both purges now say what they did (blocks removed, records kept for unloaded chunks) and also clear the shipyard anchor cache, the chunk-sweep queue and the pending equipment updates.
- **Burning ships give light** (`ship_fire_lights`, default `true`; needs `vs_support`; Camafy 0.1.34 or later, now the minimum) — a Valkyrien Skies ship on fire (Camafy's ship fire) is a dynamic light like a burning entity (level 15): one light at each burning part, the largest four, or on its top blocks spread over it when it burns all over. Each lights the world round the ship at its world position, following it as it moves and turns, and its own deck through an anchor in its shipyard, the way a held torch lights a ship. Every light block goes through the ordinary plan and records, so it fades out within half a second of the fire going out or the ship being deleted, is swept when its chunk next loads and purged when the server stops. The lights come on 15 ticks after the ship catches, so a client with Colorful Lighting already knows the ship burns: Lively Lighting's client half (only with Colorful Lighting and Camafy on the client) answers Colorful Lighting's block light colour API with fire's colour for a light block in or beside a ship drawn burning (`-Dlivelylighting.noShipFireColor=true` turns that off). Needs a Colorful Lighting that asks its colour API first for such blocks (2026-10-04): the raft's light then reads #ff8844 like a burning pig's, where it was pure red.
- **`light_blocks_are_lamps`** (default `false`) — whether `minecraft:light` blocks count as lamps that light passing ships and that a ship projects into the world. Off, only genuinely luminous blocks do.
- **Distance-based LOD** (`distance_lod`, default `true`) — entities farther than `lod_start_distance` (default 32) blocks from every player refresh their lights less often, one extra tick of interval per `lod_distance_step` (16) blocks, capped at `lod_max_interval` (8). Between refreshes the light is *frozen* exactly in place rather than skipped, so a skipped run sends zero block updates to clients — and block updates are the entire client-side cost of a dynamic light. Near lights are untouched and stay perfectly smooth; players, TNT, creepers, and shipyard-resident sources always update at full rate. Trails and fades are unaffected — an abandoned anchor still fades out normally on the entity's next refresh.
- **`light_cull_distance`** (default `0` = disabled) — optional hard cull: entity light sources farther than this from every player are dropped entirely (fading out through the normal path, re-igniting on approach). Set it well above the LOD distances or lights will visibly pop at night.
- **No more world-join freeze** (`max_ignitions_per_tick`, default `10`, `0` = unlimited) — spawning into a world full of dynamic light sources used to ignite every one of them in the same tick: one giant block-update burst and a single-frame light-propagation spike on the client. Ignitions (unlit → lit transitions) are now budgeted per engine run, so the backlog drains as a quick cascade over a few ticks instead. Already-lit sources are completely unaffected — this only shapes bursts; players, TNT and creepers are never budgeted, so your own light and explosion flashes stay instant.
- **Config files now upgrade themselves.** On load the file's structure is compared against the current schema: options added since the file was written are filled in at their defaults and written back, stale keys from removed options are dropped — all existing settings are kept, so deleting the config after updating the mod is never needed again. A config file that fails to parse no longer risks crashing the load; it's set aside as `livelylighting.json.broken` and a fresh default config is generated.

### Fixed

- **A held light among very many small Valkyrien Skies ships** (2026-10-04: passing an area with a great many single-block Valkyrien Skies ships, the smoothing got bad and the game lagged and stuttered). Every light near a ship keeps a light block in that ship's shipyard and re-levels or moves it as the light moves: a block change on the server and, on every client, a light update that spreads over about 26 light sections of that ship's chunks. A torch walked past 182 one-block ships was 433 such changes a second (11,560 light-section updates a second on the client, about 0.67 ms of frame time each change), and the number grows with every ship in reach.
  - **Small ships take turns** (`small_ship_updates_per_tick`, default `6`; `small_ship_max_blocks`, default `8`; `0` = off). When more small ships than the budget need their light changed in one engine run, the ones whose light is most wrong and nearest a player are updated, each brought fully up to date in that one step, and the rest keep exactly the light they have until their turn (not one block change). With no more than the budget changing at once nothing is deferred and nothing differs; lights in the world (the player's own) and larger ships are never deferred. Standing still, every ship gets its exact light: four seconds after stopping, each of 150 ships had the same light level as with the old engine.
  - **The anchor search reads 27 cells instead of 343 for a one-block ship** (only cells within one of the ship's block bounds can touch it): the same anchors found. With both, Lively Lighting's share of the server thread in the walk below went from 5.0% to 2.7%.
  - **Measured** (pack harness, new `perf_llships`: static one-block ships two blocks apart at night, a torch walked down a lane through them, 182 in the torch's reach; the same session switched live with `-Dlivelylighting.noShipBudget` / `-Dlivelylighting.fullAnchorSearch`): old engine 433 shipyard light writes a second, 92 fps (frame mean 10.8 ms, 99th percentile 27.4), 15 server ticks over 50 ms in 15 s; now 136 writes a second, 113 fps (8.8 ms, 22.5), 1 tick over 50 ms; without a torch 130 fps. At three blocks apart (86 in reach): 195 writes a second to 108. Away from ships the torch writes 16.8 light blocks a second before and after. No frame over 50 ms was seen in either; the reported pile was probably denser, and the old cost has no ceiling while the new one stays near 136 writes a second however many ships there are.
  - Gametest `anImmediateLightTakesItsLevelInOneStep` (11 of 11 pass).
- **Light blocks left shining in ships** (2026-10-10: single-block Valkyrien Skies ships still showed up lit, and purging didn't fix it; and an old world whose ships stayed full bright at night). Three ways a light block outlived its light:
  - **A light whose change failed was dropped.** When the plan dims or removes a light and the write fails (its chunk unloading with a ship that moves away, or not writable), the light block stayed with its record but nothing tracked it any more, until a chunk-load sweep that looked only once. It now stays tracked at the level it has and is tried again every run (`LightPropagator.applyChanges`); its record is dropped instead when the ship whose shipyard held it is gone.
  - **A five-second record audit** (`LightManager.auditRecords`): a recorded light the engine doesn't track, in a loaded chunk, goes. The chunk-load sweep alone missed records whose chunk wasn't ready at that moment (the reported saves kept 22 such records through every session: "kept 22 record(s) of blocks in unloaded chunks").
  - **Copies of the mod's lights in ships** (`clean_copied_ship_lights`, default `true`; needs `vs_support`): a VMod schematic of a ship takes the light blocks the mod projected into that ship along, and Valkyrien Skies assembling a world area takes the mod's world lights along; the copies have no record, and nothing ever took them out (78 ships of the reported world held them at a join). The first time in a session a ship comes near a player, light blocks in and round it (8 blocks) that the mod has no record of and that no player placed by hand (now recorded: `HandPlacedLights` in the save) are taken out, logged once per ship; the mod puts back whatever light it wants there at once. `-Dlivelylighting.keepShipLights=true` skips it (the pack harness's `ship_light`, whose rafts carry light blocks on purpose). A light block placed by hand on a ship before this version, or in a world area later assembled into a ship, is taken for a copy.
  - `/ll purge all` also clears the chunks round a ship's blocks (8 blocks): Valkyrien Skies centres a ship on a chunk corner, and the lights projected onto it stand in the next chunk as often as not.
  - Gametests `aLightWhoseRemovalFailedStaysTracked`, `anOrphanedRecordedLightIsAudited`.
- **Server crash: `NullPointerException ... Heightmap ... Map.get(Object) is null` in `LevelChunk.setBlockState`, from `LightPropagator.placeLight`** (the crashes of 2026-10-01: a gasoline pool exploding, a ship forced through lava). Valkyrien Skies 2.4.11 empties a ship's old shipyard chunks' heightmaps when the ship changes dimension (`clearChunk`, from `moveTerrainAcrossDimensions`, e.g. VS Genesis carrying a ship into space) and never primes them again; the chunks stay loaded until they unload, and every block write there throws. A light projected onto that ship went on being placed into its old chunks. The light engine now writes only into a loaded chunk with all four heightmaps a block write updates (`LightPropagator.writableChunk`), for placing, re-placing, fading, removing, both purges and the ship projection alike; a light block it can't remove keeps its record for a later sweep, and a cleared chunk's record is dropped. As a last line of defence every write goes through `trySetBlock`: anything it throws is logged (at most once a minute, with the position and the chunk's status) and the position is dropped from that pass's plan instead of taking the server down. Gametests `ChunkGuardTests` (3).
- **A light block that kept coming back** (as reported: breaking it in creative, or `/ll purge`, made it vanish for a moment and return). A light block the mod placed can lose its record: a crash before the records are saved (chunks save as they unload, the records only at autosave), or Valkyrien Skies copying it to a new position when a ship is assembled or disassembled. Such a block was then treated as a real lamp: one on a ship was projected into the world every tick, so the projected light came back the tick after it was broken or purged, and the purge never touched the unrecorded block behind it. Light blocks are no longer lamps by default (`light_blocks_are_lamps`), `/ll purge all` removes unrecorded ones, and the records are written to disk once a minute while they change, so a crash loses at most a minute of them.
- **A source's state outlived its owner.** The five-second sweep dropped an entity's lit state only when no entity with that id was in the level; now also when it is removed (dying, discarded, picked up), a spectator, or switched off with `/ll toggle`. A switched-off entity is forgotten at once and never frozen in place by the distance LOD (a far, switched-off mob's light used to be held at its level between refreshes).
- **The light item is never a light source**, whatever the config's `auto_detect_blacklist` says (it lists `minecraft:light` by default; a hand-edited list could drop it): holding it to see and break light blocks would otherwise light the player and re-place every light block they broke near them.
- **No dynamic lights on a server that reports a view distance of 0** (a game-test server, some server wrappers): every entity was culled; vanilla's default of 10 chunks stands in.
- Gametests (`gradlew runGameTestServer`, new): a torch-holding zombie's light goes when it is discarded, killed, sent to another dimension or switched off, a dropped torch's when it is picked up, the light item lights nothing, and a purge (and `purge all`, an unrecorded block too) leaves nothing behind. The client-only dev mods (Cubes Without Borders, Embeddium) stay off the classpath of server runs, which refused to load them.

- **Lag spikes near Valkyrien Skies ships** (found in spark profiles, which showed the server waiting on chunks while lights were placed). The light engine reads only chunks that are already loaded now (`getChunkNow`): checking a spot for a light, whether it touches the ship's structure, and scanning a chunk for world lamps used to go through calls that, on the server, wait for a chunk that is still being loaded - and a ship's shipyard chunks are loaded and unloaded by VS as players come and go. A spot in a chunk that isn't loaded yet is simply not used this time.
- **Less work for every light near a ship.** Finding where a held light's glow goes on a ship (up to 343 candidate spots, each with a line-of-sight check) was done again every tick for every light. The spot found is now kept for a second (`ANCHOR_REUSE_TICKS`, 20 ticks) per ship, light cell and brightness, and reused while it is still a valid spot; the cache is pruned with the other anchor bookkeeping.

## 0.4.1

Full Valkyrien Skies light propagation, experimental ultra smoothing, and a round of smoothing fixes.

### Added

- **Full Valkyrien Skies light propagation** (`vs_support`) — light now flows every direction between the static world and ships:
  - **Held lights illuminate ships.** Approaching or standing on a ship while holding a light source anchors a light block in the shipyard (where ship blocks take their light from), dimmed by distance so the hull and deck brighten naturally as you get closer. The anchor must be attached to the ship — face-adjacent to a genuine ship block, with light blocks not counting so anchors can never chain outward off each other (any AABB growth is bounded to one block beyond real structure) — and must have line-of-sight to the holder in shipyard space, so a sealed hull won't light up inside from a torch outside.
  - **Ship lamps illuminate the world.** Each nearby ship's own light-emitting blocks (lanterns, glowstone, etc.) are scanned (cached, rescanned every 3 s) and projected into the static world as dynamic light sources — as the ship moves and rotates, its lamps genuinely appear to illuminate the world around it.
  - **World lamps illuminate passing ships.** A lamp post, glowstone, or any luminous block in the static world lights up a ship's hull as it sails past, dimmed by distance and respecting the ship's own geometry. Performant by design: world lamps are static, so they're cached per chunk (shared by all ships, unaffected by ship movement, refreshed every 3 s) with a palette-level pre-filter that skips terrain sections containing no luminous block type without reading a single block; only the cached lamp positions are re-projected through the ship's current transform each tick, capped at the 16 strongest lamps per ship.
  - **Ship-to-ship lighting.** Each nearby ship's lamps are collected at their current world positions and fed into every other ship's projection, competing in the same distance ranking and per-ship cap as static world lamps — two ships passing at night light each other's hulls.
  - **Item frames on ships.** Item frames mounted on ship blocks live at shipyard coordinates, so their light is additionally projected out to the ship-transformed world position — a framed lantern on a sailing ship lights the world around it, exactly like a placed lamp.
  - All projected lights live in the ordinary world light lifecycle (fade-out, save records, chunk-load sweep), and the scans distinguish mod-placed light blocks from player-placed ones via the save records — so projections can never echo, cascade endlessly between ships, or leave orphans, while manually placed light blocks on ships still project like any other lamp.
- **`experimental.ultra_smoothing`** (default `false`) — sub-block light interpolation. The source is treated as a continuous point light at the entity's eye: every nearby block gets `ceil(level − manhattanDistance(eye, blockCenter))`, so light levels crossfade exactly with your position. Standing centered on a block gives one full-level light; straddling a boundary lights both blocks at full; every surrounding cell steps ±1 exactly when your position dictates, including vertical motion (jumping interpolates). Crossfades can never dim — a block only drops a level the same tick its successor gains one. Redundant blocks (already receiving their exact level by propagation) are trimmed to limit block-update churn, but this mode still updates more blocks than normal smoothing. Requires `smoothing`; bypasses predictive anchoring and the fade rates entirely while active (trails on departure still apply). Highly experimental.

### Changed

- **Ignition fade-in now follows the source, not the block.** Each source tracks an *established* level that ramps up at `fade_in_rate` while it stays lit — igniting a torch fades in smoothly even mid-sprint, and movement can never restart or compound the fade. Once established, a moving source stays at full brightness.
- **No more flashing when changing direction.** The predictive anchor lead now uses an exponentially smoothed velocity, so turning swings the lead over a few ticks instead of snapping the light block sideways.
- **Fade-out is synced with fade-in.** A block being vacated never fades below the level the incoming light will provide once its own fade-in completes, so handoffs can't dip dark and pulse back up; it's removed the moment the live light actually covers it.
- **Smoothing off now means fully instant.** With `smoothing` disabled (or for non-players with `smoothing_all_entities` disabled), lights place, update, and vanish immediately — no fade-in, fade-out, or trails anywhere in the pipeline.

### Fixed

- **Light trails are back.** Fast-moving sources no longer dim toward darkness: the fade-in throttle used to re-apply at every new anchor block, so any source moving more blocks per tick than `fade_in_rate` lost brightness until it (and its trail) all but vanished. An established source now carries its light level with it while moving, and the blocks it leaves behind fade out at `trail_decay_rate` — visible whenever you move faster than the decay (lower `trail_decay_rate` for longer trails).
- Two light-holding entities near each other no longer cancel each other's light out. Merged clusters place their light at the average of the sources' positions, which could land inside a wall between them — placement failed and both lights vanished. The cluster now snaps to the nearest valid spot.
- Light blocks the mod didn't place (manually placed ones, e.g. Colorful Lighting wildcard emitters) are never adopted, overwritten, or deleted anymore. Previously a dynamic light could anchor onto one, change its level while you stood nearby, and remove it entirely when you walked away.
- **Valkyrien Skies support reworked from scratch.** The old implementation placed light blocks inside the shipyard with no safety rails; a moving ship made the transformed position drift every tick (leaving a new block each tick that never cleaned up), and blocks placed at the shipyard edge grew the ship's bounds, which grew the placement region — the runaway "expanding ship" bug. Shipyard placement is now validated (see above) and every placed block goes through the normal world lifecycle, so orphaned or stacking ship lights are structurally impossible. Stale shipyard light blocks from older versions are cleaned automatically by the ghost-light sweep when the ship loads.
- Spectral arrows (and other projectiles/items) no longer lose their light when stuck in or against a wall — the suffocation check only applies to living entities now; a genuinely buried source is instead handled by the new line-of-sight rule.
- Light blocks can no longer be placed through walls. Anchor spots (and ultra-smoothing blocks) must now have a clear light path back to the source, using the light engine's own transparency rule so glass and other light-passing blocks don't block it. An enclosed entity's light stays inside its enclosure.

## 0.4.0

The smoothness update: dynamic lights now hand off between blocks with the minimum possible visual change, plus major stability and performance work.

### Added

- **Predictive light anchoring** — the light block leads slightly in your direction of travel (up to 1 block, derived from movement history), so light no longer visibly trails behind when sprinting. Vertical motion is ignored so jumping doesn't bounce the light.
- **Ghost light cleanup** — every light block the mod places is now recorded in world save data. If a chunk unloads mid-fade or the server crashes, the orphaned light block is automatically removed the next time its chunk loads. `/ll purge` also clears these records.
- **`light_update_interval` config** (default `1`) — run the light engine every N ticks. Movement handoffs only shift light by one level per block, so `2` still looks smooth on busy servers.
- **Instant equipment response** — swapping a light source in or out of your hands/armor forces an immediate light update, even with a raised update interval.
- **Persistent sound preferences** — `/ll sound on|off` is now saved with the world and survives restarts.
- Dynamic light items now emit light from item frames.

### Changed

- **Reworked the smoothing algorithm.** Moving light sources now use an "invisible handoff": the new light block spawns at the brightness that spot already receives from the old block, and the old block is removed the moment the new one covers it. Every affected block changes by exactly ±1 light level per block moved — the minimum possible with Minecraft's integer lighting — eliminating the pulsing trail and flicker when moving fast. Fade-in/fade-out still applies where it should: igniting, extinguishing, and light left behind corners.
- **Smoothing is now enabled by default** and moved out of the experimental config section (`smoothing`, `smoothing_all_entities`, `fade_in_rate`, `trail_decay_rate` are now top-level options; defaults for the rates are now `2`). Old config files are migrated automatically and existing values are preserved.
- Fade rates no longer affect movement smoothness at all — they only control ignition, extinguish, and corner fades, so lower values are now purely cosmetic polish.
- The light level no longer flickers between two values while moving near the anchor block (distance penalty now has a 1-block dead-band).
- License changed to MIT.

### Fixed

- Flickering and jarring light transitions when moving quickly with a light source.
- Light blocks left behind permanently ("ghost lights") after chunk unloads or server crashes.
- Moving through an area where another entity ignited no longer makes your light dip dark and fade back in.
- Per-entity caches are now tracked per dimension — a player in the Nether no longer has their light state wrongly purged by the Overworld's cleanup (this could break `light_source_spacing` outside the Overworld).
- The ignition sound cooldown is now the intended 0.5 seconds.

### Performance

- Entity scanning now queries the entity index around each player instead of checking every loaded entity against every player each tick — a large win on servers with many entities.
  - The query radius is capped at 192 blocks: Valkyrien Skies rejects oversized entity queries (returning an empty list, which would disable all entity lights at high view distances). Light beyond that range is imperceptible. Note that VS support itself remains experimental and disabled by default (`vs_support`).
- Removed a per-source flood-fill that could never place any blocks (only runs for overgrown clusters now).
- Removed a per-position cluster scan from the fade logic; trail blocks are now removed the first tick they become redundant instead of ticking down individually, generating roughly one block update per block moved (also fewer client chunk rebuilds, especially with Sodium/Embeddium renderers).

### Config migration notes

- `experimental.smoothing`, `experimental.smoothing_all_entities`, `experimental.fade_in_rate`, and `experimental.trail_decay_rate` move to the top level automatically on first load; your existing values are kept. Note: configs written by older versions always contain these keys, so the old default (`smoothing: false`) carries over — delete the keys or set `smoothing: true` to get the new default behavior.
- `cluster_growing`, `cluster_merge_distance`, `max_influence_radius`, and `light_source_spacing` remain experimental, as does Valkyrien Skies support (`vs_support`, off by default).

## 0.3.1

- Reworked smoothing logic and trail fading.
- Zombies can occasionally spawn holding torches.
- In-wall check for light placement and sound/particle spam prevention.
- Removed the old datapack reference; config fixes.
