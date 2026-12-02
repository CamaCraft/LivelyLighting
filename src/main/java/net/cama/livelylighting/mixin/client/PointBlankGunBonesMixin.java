package net.cama.livelylighting.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.cama.livelylighting.compat.pointblank.GunBones;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import software.bernie.geckolib.cache.object.GeoBone;

/**
 * Where Point Blank draws a light attachment on a gun (0.12.3, {@link GunBones}): reads the pose its renderer draws each bone with
 * and changes nothing. Point Blank's own class by name ({@code @Pseudo}): nothing applies without it; GeckoLib's method names are
 * its own, not the game's (no remapping).
 */
@Pseudo
@Mixin(targets = "com.vicmatskiv.pointblank.client.render.GunItemRenderer", remap = false)
public abstract class PointBlankGunBonesMixin {
    @Inject(method = "renderCubesOfBone(Lcom/mojang/blaze3d/vertex/PoseStack;Lsoftware/bernie/geckolib/cache/object/GeoBone;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V",
            at = @At("HEAD"), require = 0, remap = false)
    private void livelylighting$gunLightBone(PoseStack pose, GeoBone bone, VertexConsumer buffer, int light, int overlay,
                                             float red, float green, float blue, float alpha, CallbackInfo ci) {
        GunBones.bone(pose, bone);
    }
}
