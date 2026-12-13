package cn.blockforge.zhizi.mixin;

import appeng.api.parts.IPart;
import cn.blockforge.zhizi.part.PanelPart;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "appeng.client.hooks.RenderBlockOutlineHook$PartPlacementPreviewRenderer", remap = false)
abstract class MountedPanelOutlineMixin {
    @Shadow public abstract IPart part();

    // On 26.1 NeoForge calls the submitted outline before and after translucent terrain.
    // AE2's 26.1 callback otherwise writes both preview layers in each pass.
    @Inject(method = "render(Lnet/minecraft/client/renderer/state/level/BlockOutlineRenderState;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lcom/mojang/blaze3d/vertex/PoseStack;ZLnet/minecraft/client/renderer/state/level/LevelRenderState;)Z",
        at = @At("HEAD"), cancellable = true)
    private void zhizi$drawPanelPreviewInOnePass(BlockOutlineRenderState state, MultiBufferSource.BufferSource buffers,
            PoseStack pose, boolean afterTranslucent, LevelRenderState level, CallbackInfoReturnable<Boolean> callback) {
        if (part() instanceof PanelPart && !afterTranslucent) callback.setReturnValue(false);
    }
}
