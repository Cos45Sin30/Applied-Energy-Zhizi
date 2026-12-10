package cn.blockforge.zhizi.client.render;

import cn.blockforge.zhizi.Zhizi;
import cn.blockforge.zhizi.block.ZhiziDeviceBlock;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Cached original mask on one plane. Green overlay; no client world capability/Grid access. */
@EventBusSubscriber(modid=Zhizi.MODID,value=Dist.CLIENT)
public final class DispatcherRenderer implements BlockEntityRenderer<DispatcherBlockEntity, DispatcherRenderer.State> {
    private static final Identifier MASK=Identifier.fromNamespaceAndPath(Zhizi.MODID,"textures/block/dispatcher_emissive.png");
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event){
        event.registerBlockEntityRenderer(ZhiziRegistries.DISPATCHER_BE.get(),context->new DispatcherRenderer());
    }
    public static final class State extends BlockEntityRenderState {
        net.minecraft.core.Direction front, up;
        int alpha;
    }

    @Override public State createRenderState() { return new State(); }

    @Override public void extractRenderState(DispatcherBlockEntity be, State state, float partial,
            net.minecraft.world.phys.Vec3 camera, net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay breaking) {
        BlockEntityRenderer.super.extractRenderState(be, state, partial, camera, breaking);
        state.alpha = be.getLevel() == null ? 0 : (int)(230 * be.visual().intensity(be.getLevel().getGameTime() + partial));
        state.front = be.getBlockState().getValue(ZhiziDeviceBlock.FACING);
        state.up = ZhiziDeviceBlock.localUp(be.getBlockState());
    }

    @Override public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        int alpha = state.alpha;
        if (alpha <= 0) return;
        var front = state.front;
        var up = state.up;
        int rx=front.getStepY()*up.getStepZ()-front.getStepZ()*up.getStepY();
        int ry=front.getStepZ()*up.getStepX()-front.getStepX()*up.getStepZ();
        int rz=front.getStepX()*up.getStepY()-front.getStepY()*up.getStepX();
        collector.submitCustomGeometry(pose, RenderTypes.entityTranslucent(MASK), (matrix, consumer) -> {
        float[][] corners={{-.5f,.5f,0,0},{-.5f,-.5f,0,1},{.5f,-.5f,1,1},{.5f,.5f,1,0}};
        for(var c:corners){
            float x=.5f+front.getStepX()*.502f+rx*c[0]+up.getStepX()*c[1];
            float y=.5f+front.getStepY()*.502f+ry*c[0]+up.getStepY()*c[1];
            float z=.5f+front.getStepZ()*.502f+rz*c[0]+up.getStepZ()*c[1];
            consumer.addVertex(matrix.pose(),x,y,z).setColor(52, 140, 107, alpha).setUv(c[2],c[3])
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(matrix,front.getStepX(),front.getStepY(),front.getStepZ());
        }
        });
    }
}
