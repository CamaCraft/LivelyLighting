package net.cama.livelylighting.mixin.client.bloom;

import com.mojang.blaze3d.vertex.PoseStack;
import net.cama.livelylighting.client.bloom.ItemGlows;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where a block is drawn singly: in a minecart, in an enderman's arms, as a display. */
@Mixin(BlockRenderDispatcher.class)
public abstract class BlockRenderDispatcherBloomMixin {
    @Inject(method = "renderSingleBlock(Lnet/minecraft/world/level/block/state/BlockState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraftforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",
            at = @At("HEAD"), remap = false, require = 0)
    private void livelylighting$blockDrawn(BlockState state, PoseStack pose, MultiBufferSource buffers, int light, int overlay, ModelData data, RenderType type, CallbackInfo ci) {
        ItemGlows.blockDrawn(state, pose.last().pose());
    }
}
