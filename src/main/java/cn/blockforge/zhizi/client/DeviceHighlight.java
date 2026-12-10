package cn.blockforge.zhizi.client;

import cn.blockforge.zhizi.Zhizi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import org.joml.Vector3f;

@EventBusSubscriber(modid = Zhizi.MODID, value = Dist.CLIENT)
public final class DeviceHighlight {
    private record Target(ClientLevel level, BlockPos pos, long until) {}

    private static Target target;

    private DeviceHighlight() {}

    public static void show(ClientLevel level, String dimension, BlockPos pos) {
        if (level != null && level.dimension().identifier().toString().equals(dimension))
            target = new Target(level, pos, net.minecraft.util.Util.getMillis() + 10_000);
    }

    @SubscribeEvent
    public static void render(SubmitCustomGeometryEvent event) {
        var current = target;
        if (current == null) return;
        var minecraft = Minecraft.getInstance();
        if (current.level() != minecraft.level || net.minecraft.util.Util.getMillis() >= current.until()) {
            target = null;
            return;
        }
        if (!current.level().hasChunkAt(current.pos())) return;
        var camera = event.getLevelRenderState().cameraRenderState.pos;
        var box = new AABB(current.pos()).inflate(0.004).move(-camera.x, -camera.y, -camera.z);
        var shape = net.minecraft.world.phys.shapes.Shapes.create(box);
        event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), RenderTypes.lines(), (pose, vertices) -> {
            var normal = new Vector3f();
            shape.forAllEdges((x1, y1, z1, x2, y2, z2) -> {
                normal.set((float)(x2 - x1), (float)(y2 - y1), (float)(z2 - z1)).normalize();
                vertices.addVertex(pose, (float)x1, (float)y1, (float)z1).setColor(0xFF4DFF7A)
                    .setNormal(pose, normal).setLineWidth(2.0F);
                vertices.addVertex(pose, (float)x2, (float)y2, (float)z2).setColor(0xFF4DFF7A)
                    .setNormal(pose, normal).setLineWidth(2.0F);
            });
        });
    }
}
