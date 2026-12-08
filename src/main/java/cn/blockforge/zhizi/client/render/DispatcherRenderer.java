package cn.blockforge.zhizi.client.render;

import cn.blockforge.zhizi.Zhizi;
import cn.blockforge.zhizi.block.ZhiziDeviceBlock;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Cached original mask on one plane. Green overlay; no client world capability/Grid access. */
@EventBusSubscriber(modid=Zhizi.MODID,value=Dist.CLIENT)
public final class DispatcherRenderer implements BlockEntityRenderer<DispatcherBlockEntity> {
    private static final ResourceLocation MASK=ResourceLocation.fromNamespaceAndPath(Zhizi.MODID,"textures/block/dispatcher_emissive.png");
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event){
        event.registerBlockEntityRenderer(ZhiziRegistries.DISPATCHER_BE.get(),context->new DispatcherRenderer());
    }
    @Override public void render(DispatcherBlockEntity be,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        if(be.getLevel()==null)return;
        double time=be.getLevel().getGameTime()+partial;double intensity=be.visual().intensity(time);
        if(intensity<=.001)return;
        int alpha = (int) (intensity * 230);
        var front=be.getBlockState().getValue(ZhiziDeviceBlock.FACING);var up=ZhiziDeviceBlock.localUp(be.getBlockState());
        int rx=front.getStepY()*up.getStepZ()-front.getStepZ()*up.getStepY();
        int ry=front.getStepZ()*up.getStepX()-front.getStepX()*up.getStepZ();
        int rz=front.getStepX()*up.getStepY()-front.getStepY()*up.getStepX();
        var consumer=buffers.getBuffer(RenderType.entityTranslucent(MASK));
        float[][] corners={{-.5f,.5f,0,0},{-.5f,-.5f,0,1},{.5f,-.5f,1,1},{.5f,.5f,1,0}};
        for(var c:corners){
            float x=.5f+front.getStepX()*.502f+rx*c[0]+up.getStepX()*c[1];
            float y=.5f+front.getStepY()*.502f+ry*c[0]+up.getStepY()*c[1];
            float z=.5f+front.getStepZ()*.502f+rz*c[0]+up.getStepZ()*c[1];
            consumer.addVertex(pose.last().pose(),x,y,z).setColor(52, 140, 107, alpha).setUv(c[2],c[3])
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose.last(),front.getStepX(),front.getStepY(),front.getStepZ());
        }
    }
}
