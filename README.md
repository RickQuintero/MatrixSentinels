# Matrix Sentinels

Phase 3 of the Matrix mods: the machines that hunt players in the Real. NeoForge 21.1.219, Minecraft 1.21.1,
GeckoLib 4.7. Optional: Desert of the Real (Sentinels spawn naturally in its surface biomes).

## The Sentinel

- **Walking or flying is decided by height**, not by what it's doing: within ~1 block of the floor all ten tentacles
  are legs planted on real blocks (two alternating groups of five, so half the feet are always down); above ~1.6
  blocks, or moving faster than legs could keep up, every tentacle swims like a squid. While walking, the body follows
  the terrain just above the floor, so the legs always reach it, including onto steps and down drops.
- **Alone:** patrols on foot (2.6 blocks/s). When it sees a player within 48 blocks it runs at them on its legs at
  5.8 blocks/s (a sprinting player), or flies at 11 blocks/s if the player is in the air or moving fast, up to
  20 blocks/s (72 km/h, about an Elytra glide). It strikes over its body with its top four tentacles (6 damage).
- **Swarms:** three or more Sentinels within 14 blocks become a swarm. It roams the area in the air, with the leader
  (lowest id) picking where to go next and turning as it goes. Each member flies its own drifting place in a loose
  formation, and flocking keeps them at least ~3 blocks apart, matches their headings and adds insect jitter. When
  hunting, members hold places in a ring around the prey and only two dive in at a time, then return.
- **Spawning:** in the dark on Desert of the Real's four surface biomes (weight 20, groups of 1–2), or from the
  spawn egg / `/summon matrixsentinels:sentinel`.

All speeds are constants at the top of `SentinelEntity` (blocks per tick).

## Building and testing

```
gradlew build          # jar in build/libs
gradlew runClient      # dev client
gradlew runServer      # dev server
```

In game: `/give @s matrixsentinels:sentinel_spawn_egg`, spawn one on open ground, and watch it patrol.
Switch to survival so it notices you and hunts.

## Where things live

```
src/main/java/com/matrixsentinels/
  MatrixSentinels.java          mod entry point
  registry/                     entity type and spawn egg
  event/ModEventBusEvents.java  attributes, spawn placement, creative tab
  entity/SentinelEntity.java    AI setup, swarm steering, combat, synced state (hunting, target, strike event)
  entity/SentinelMoveControl.java steered flight; follows the terrain while walking (ground mode)
  entity/SentinelHuntGoal.java  chase on foot or in the air, swarm ring with two divers at a time, strike
  entity/SentinelSwarmGoal.java swarm roaming: leader picks the route, members fly their own formation slots
  entity/SentinelPatrolGoal.java a lone Sentinel walks to random spots on the floor (works in caves)
  entity/SentinelLimbs.java     walk/fly mode by height, foot planting and stepping (client side, no client imports)
  client/SentinelModel.java     per-frame pose: body bob, swimming tentacles, IK legs, strike
  client/TentacleIK.java        FABRIK solver that outputs GeckoLib bone rotations
  client/SentinelRenderer.java  GeckoLib renderer + glow layer
src/main/resources/
  assets/matrixsentinels/geo/sentinel.geo.json          GENERATED, see below
  assets/matrixsentinels/textures/entity/sentinel*.png  GENERATED, see below
  data/matrixsentinels/neoforge/biome_modifier/          natural spawns
  data/matrixsentinels/tags/worldgen/biome/              which biomes (optional entries, so it's safe without Desert of the Real)
tools/
  gen_sentinel_model.py   writes the model, texture and glow mask
  preview_model.py        writes build/sentinel_preview.html: the model in 3D, posed with the same IK as the game
```

## Changing the model

The model is generated, not hand-made, so it stays consistent with the IK code:

```
python tools/gen_sentinel_model.py     # needs Pillow: pip install pillow
python tools/preview_model.py          # then open build/sentinel_preview.html
```

The geo file also opens in Blockbench (GeckoLib plugin, "Bedrock/GeckoLib" model) if you want to repaint the texture
or reshape the body. Keep the bone names (`body`, `eyes`, `mandible_left/right`, `t{i}_{s}`), and if you move the
tentacle collar or change the segment count/length, update the matching constants in `SentinelLimbs`
(`COLLAR_Z`, `COLLAR_RADIUS`, `SEGMENTS`, `SEGMENT_LENGTH`) and in the preview script.

## Known gaps

- Legs plant on floors only; walls and ceilings are next.
- Sounds are vanilla placeholders (beacon hum, iron golem hurt/death, phantom bite); no loot table yet.
- The old prototype (Figura-derived OBJ model and its renderer) is in `_prototype_backup/`, which is git-ignored and safe to delete.
