package cn.blockforge.zhizi.client;

import cn.blockforge.zhizi.Zhizi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = Zhizi.MODID, value = Dist.CLIENT)
public final class DeviceHighlight {
    private record Target(ClientLevel level, BlockPos pos, long until) {}

    private static Target target;

    private DeviceHighlight() {}

    public static void show(ClientLevel level, String dimension, BlockPos pos) {
        if (level != null && level.dimension().location().toString().equals(dimension))
            target = new Target(level, pos, net.minecraft.Util.getMillis() + 10_000);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (target == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var minecraft = Minecraft.getInstance();
        if (target.level() != minecraft.level || net.minecraft.Util.getMillis() >= target.until()) {
            target = null;
            return;
        }
        if (!target.level().hasChunkAt(target.pos())) return;
        var camera = event.getCamera().getPosition();
        var buffers = minecraft.renderBuffers().bufferSource();
        var lines = RenderType.lines();
        var box = new AABB(target.pos()).inflate(0.004).move(-camera.x, -camera.y, -camera.z);
        LevelRenderer.renderLineBox(event.getPoseStack(), buffers.getBuffer(lines), box, 0.30f, 1.0f, 0.48f, 1.0f);
        buffers.endBatch(lines);
    }
}
