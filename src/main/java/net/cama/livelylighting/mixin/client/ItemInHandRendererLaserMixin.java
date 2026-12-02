package net.cama.livelylighting.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.cama.livelylighting.client.dynamic.HeldPoses;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Catches where a held laser is drawn (0.12.2), first and third person, so its beam starts at the item's lens ({@link HeldPoses}),
 * and which body a Point Blank gun drawn now belongs to (0.12.3).
 * Reads the pose stack and changes nothing; one map lookup for an item whose holder carries no laser.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class ItemInHandRendererLaserMixin {
    @Inject(method = "renderItem", at = @At("HEAD"), require = 0)
    private void livelylighting$catchLaser(LivingEntity entity, ItemStack stack, ItemDisplayContext ctx, boolean leftHand, PoseStack pose,
                                           MultiBufferSource buffers, int light, CallbackInfo ci) {
        HeldPoses.capture(entity, stack, ctx, leftHand, pose);
        // a Point Blank gun: its renderer draws the attachment, caught there for this body (0.12.3, compat.pointblank.GunPoses)
        if (net.cama.livelylighting.compat.pointblank.PointBlankGuns.LOADED) net.cama.livelylighting.compat.pointblank.GunPoses.enter(entity, stack, ctx);
    }

    @Inject(method = "renderItem", at = @At("RETURN"), require = 0)
    private void livelylighting$gunDrawn(LivingEntity entity, ItemStack stack, ItemDisplayContext ctx, boolean leftHand, PoseStack pose,
                                         MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (net.cama.livelylighting.compat.pointblank.PointBlankGuns.LOADED) net.cama.livelylighting.compat.pointblank.GunPoses.leave();
    }
}
