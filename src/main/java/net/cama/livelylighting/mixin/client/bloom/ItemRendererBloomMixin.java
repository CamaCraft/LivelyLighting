package net.cama.livelylighting.mixin.client.bloom;

import com.mojang.blaze3d.vertex.PoseStack;
import net.cama.livelylighting.client.bloom.ItemGlows;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where an item is drawn. After the model's own transform and the half block's shift that follow each other in the method, the
 * model fills the unit cube of the pose.
 */
@Mixin(ItemRenderer.class)
public abstract class ItemRendererBloomMixin {
    @Inject(method = "render(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/client/resources/model/BakedModel;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V", ordinal = 0, shift = At.Shift.AFTER), require = 0)
    private void livelylighting$itemDrawn(ItemStack stack, ItemDisplayContext context, boolean leftHand, PoseStack pose, MultiBufferSource buffers,
                                          int light, int overlay, BakedModel model, CallbackInfo ci) {
        ItemGlows.itemDrawn(stack, model, pose.last().pose());
    }
}
