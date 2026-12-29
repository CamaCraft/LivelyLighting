package net.cama.livelylighting.client.dynamic;

import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.dynamiclighting.engine.LightCalculator;
import net.cama.livelylighting.dynamiclighting.engine.ShipFirePoints;
import net.cama.livelylighting.source.Falloff;
import net.cama.livelylighting.source.LightShape;
import net.camacraft.camafy.client.render.ShipFireRender;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The light of burning ships ({@code ship_fire_lights}): where Camafy draws a ship in flames, at the places the server would light. */
final class ShipFires {
    /** Ticks between two looks at where a ship burns. */
    private static final int LOOK_TICKS = 10;

    private static final class Flame {
        final ShipRef ship;
        final Vec3 at;
        float level;
        boolean burns;

        Flame(ShipRef ship, Vec3 at) {
            this.ship = ship;
            this.at = at;
        }
    }

    private record Look(long tick, List<Vec3> points) {}

    private final Map<Long, Flame> flames = new HashMap<>();
    private final Map<Long, Look> looks = new HashMap<>();

    void collect(ClientLevel level, Vec3 camera, double range, LivelyConfig config, Falloff falloff, List<DynamicLight> out) {
        for (Flame flame : flames.values()) flame.burns = false;
        long now = level.getGameTime();
        if (config.ship_fire_lights && config.vs_support && Ships.available()) {
            for (ShipRef ship : Ships.intersecting(level, new AABB(camera, camera).inflate(range))) {
                if (!ShipFireRender.burning(ship.id())) continue;
                Look look = looks.get(ship.id());
                if (look == null || now < look.tick || now - look.tick >= LOOK_TICKS) {
                    look = new Look(now, ShipFirePoints.of(ship, ShipFireRender.parts(ship.id()), 4, level::getBlockState));
                    looks.put(ship.id(), look);
                }
                for (Vec3 at : look.points) {
                    long key = 0x5C00000000000000L | (ShipLamps.mix(ship.id() * 0x9E3779B97F4A7C15L + BlockPos.containing(at).asLong()) & 0x00FFFFFFFFFFFFFFL);
                    flames.computeIfAbsent(key, k -> new Flame(ship, at)).burns = true;
                }
            }
        }
        looks.values().removeIf(look -> Math.abs(now - look.tick) > 2 * LOOK_TICKS);
        if (flames.isEmpty()) return;

        int color = LightColors.ofBlock(Blocks.FIRE.defaultBlockState());
        int in = config.smoothing ? Math.max(1, config.fade_in_rate) : 15, away = config.smoothing ? Math.max(1, config.trail_decay_rate) : 15;
        flames.entrySet().removeIf(entry -> {
            Flame flame = entry.getValue();
            flame.level = flame.burns ? Math.min(LightCalculator.BURNING_LIGHT_LEVEL, flame.level + in) : flame.level - away;
            return flame.level <= 0f || flame.ship.toWorld(flame.at) == null;
        });
        flames.forEach((key, flame) -> out.add(light(key, flame, color, falloff)));
    }

    private static DynamicLight light(long key, Flame flame, int color, Falloff falloff) {
        DynamicLight.Mover mover = partialTick -> {
            Vec3 at = flame.ship.toWorld(flame.at, partialTick >= 1f ? ShipRef.Pose.TICK : ShipRef.Pose.RENDER);
            return at == null ? flame.at : at;
        };
        DynamicLight light = new DynamicLight(key, DynamicLight.Kind.SHIP_FIRE, mover, null, flame.level, color, LightShape.POINT, 0f, flame.level, falloff);
        return Math.abs(flame.ship.scale() - 1.0) < 0.01 ? light.onShip(flame.ship, flame.at) : light;
    }

    void forget() {
        flames.clear();
        looks.clear();
    }
}
