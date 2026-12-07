package net.cama.livelylighting.compat.pointblank;

import com.mojang.blaze3d.vertex.PoseStack;
import net.cama.livelylighting.client.dynamic.HeldPoses;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import software.bernie.geckolib.cache.object.GeoVertex;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The half of {@link GunPoses} that names GeckoLib's model types (0.12.3): loaded only by the {@code @Pseudo} mixin on Point
 * Blank's gun renderer, so nothing of it is touched where Point Blank (and with it GeckoLib) isn't installed.
 */
public final class GunBones {
    private GunBones() {}

    /** From the head of Point Blank's {@code GunItemRenderer.renderCubesOfBone}: a bone about to be drawn with {@code pose}. */
    public static void bone(PoseStack pose, GeoBone bone) {
        if (!HeldPoses.anyWanted() || !GunPoses.lensBone(bone.getName())) return;
        LivingEntity body = GunPoses.target();
        if (body == null) return;
        ItemDisplayContext ctx = GunPoses.targetCtx();
        float[] lens = lens(bone);
        if (ctx == null || lens == null) return;
        if (DEBUG && ++debugCount % 60 == 1) {
            org.joml.Matrix4f m = pose.last().pose(), p = com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix();
            org.joml.Matrix4f mv = com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix();
            org.joml.Vector4f raw = m.transform(new org.joml.Vector4f(lens[0], lens[1], lens[2], 1f));
            org.joml.Vector4f tip = new org.joml.Matrix4f(mv).mul(m).transform(new org.joml.Vector4f(lens[0], lens[1], lens[2], 1f));
            org.joml.Vector4f clip = p.transform(new org.joml.Vector4f(tip));
            org.slf4j.LoggerFactory.getLogger("LivelyLighting").info("gun lens {} {} body {} lens [{} {} {}] pose-only [{} {} {}] tip [{} {} {}] clip [{} {} {} {}] proj m00 {} m11 {} m23 {} m32 {} m33 {} mv t [{} {} {}] m00 {} held {}",
                    bone.getName(), ctx, body.getId(), lens[0], lens[1], lens[2], raw.x, raw.y, raw.z, tip.x, tip.y, tip.z, clip.x, clip.y, clip.z, clip.w,
                    p.m00(), p.m11(), p.m23(), p.m32(), p.m33(), mv.m30(), mv.m31(), mv.m32(), mv.m00(), GunPoses.holderName());
        }
        HeldPoses.store(body, ctx, pose.last().pose(), lens[0], lens[1], lens[2], true);
    }

    /** {@code -Dlivelylighting.gunPoseDebug=true}: one line in sixty catches to the log (the pose, the projection, the hand). */
    private static final boolean DEBUG = Boolean.getBoolean("livelylighting.gunPoseDebug");
    private static int debugCount;

    private static final Map<GeoBone, float[]> LENSES = new WeakHashMap<>();
    private static final float[] NONE = new float[0];

    /** The middle of a bone's front (its least z), in the model's own units, once per bone. */
    @Nullable
    private static float[] lens(GeoBone bone) {
        float[] l = LENSES.get(bone);
        if (l == null) {
            float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            boolean any = false;
            for (GeoCube cube : bone.getCubes()) {
                for (GeoQuad quad : cube.quads()) {
                    if (quad == null) continue;
                    for (GeoVertex v : quad.vertices()) {
                        org.joml.Vector3f p = v.position();
                        minX = Math.min(minX, p.x);
                        maxX = Math.max(maxX, p.x);
                        minY = Math.min(minY, p.y);
                        maxY = Math.max(maxY, p.y);
                        minZ = Math.min(minZ, p.z);
                        any = true;
                    }
                }
            }
            l = any ? new float[]{(minX + maxX) * 0.5f, (minY + maxY) * 0.5f, minZ} : NONE;
            LENSES.put(bone, l);
        }
        return l.length == 0 ? null : l;
    }
}
