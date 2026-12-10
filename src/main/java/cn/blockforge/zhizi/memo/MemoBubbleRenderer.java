package cn.blockforge.zhizi.memo;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

final class MemoBubbleRenderer {
    private static final Identifier ATLAS = Identifier.parse("zhizi:textures/gui/memo_bubble.png");
    private static final int FULL_BRIGHT = 0xF000F0;

    private MemoBubbleRenderer() {}

    static void submit(PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, Entity marker,
                       Component text, ItemStack icon, boolean timed, float partialTick) {
        var minecraft = Minecraft.getInstance();
        var font = minecraft.font;
        var lines = font.split(text, 72).stream().limit(3).toList();
        int textWidth = lines.stream().mapToInt(font::width).max().orElse(0);
        int width = Math.max(48, textWidth + 16);
        int height = Math.max(32, lines.size() * font.lineHeight + (icon.isEmpty() ? 0 : 18) + 14);
        int left = -width / 2;
        int top = -height - 4;
        pose.pushPose();
        try {
            pose.translate(Mth.lerp(partialTick, marker.xOld, marker.getX()) - camera.pos.x,
                Mth.lerp(partialTick, marker.yOld, marker.getY()) - camera.pos.y + .08,
                Mth.lerp(partialTick, marker.zOld, marker.getZ()) - camera.pos.z);
            pose.mulPose(new org.joml.Matrix4f().rotation(camera.orientation));
            float scale = minecraft.crosshairPickEntity == marker ? .017f : .011f;
            pose.scale(scale, -scale, scale);
            collector.submitCustomGeometry(pose, RenderTypes.textSeeThrough(ATLAS), (matrix, buffer) -> {
                int[] x = { left, left + 8, left + width - 8, left + width };
                int[] y = { top, top + 8, top + height - 8, top + height };
                int[] u = { 0, 32, 160, 192 };
                int[] v = { 0, 32, 64, 96 };
                for (int row = 0; row < 3; row++) {
                    for (int col = 0; col < 3; col++)
                        quad(matrix, buffer, x[col], y[row], x[col + 1], y[row + 1], u[col], v[row], u[col + 1], v[row + 1]);
                }
                quad(matrix, buffer, -8, -4, 8, 4, 64, 96, 128, 128);
            });
            int y = top + 7;
            for (var line : lines) {
                collector.submitText(pose, -font.width(line) / 2f, y, line, true, Font.DisplayMode.SEE_THROUGH,
                    FULL_BRIGHT, 0xFFF2F5F4, 0, 0);
                y += font.lineHeight;
            }
            if (!icon.isEmpty()) item(pose, collector, marker, icon, y + 8);
            if (timed) item(pose, collector, marker, Items.CLOCK.getDefaultInstance(), top - 9);
        } finally {
            pose.popPose();
        }
    }

    private static void item(PoseStack pose, SubmitNodeCollector collector, Entity marker, ItemStack item, int y) {
        var state = new ItemStackRenderState();
        Minecraft.getInstance().getItemModelResolver().updateForTopItem(state, item, ItemDisplayContext.GUI,
            marker.level(), null, marker.getId());
        pose.pushPose();
        try {
            pose.translate(0, y, .01);
            pose.scale(14, -14, 1);
            state.submit(pose, collector, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
        } finally {
            pose.popPose();
        }
    }

    private static void quad(PoseStack.Pose pose, com.mojang.blaze3d.vertex.VertexConsumer out,
                             int left, int top, int right, int bottom, int u0, int v0, int u1, int v1) {
        vertex(pose, out, left, top, u0, v0);
        vertex(pose, out, left, bottom, u0, v1);
        vertex(pose, out, right, bottom, u1, v1);
        vertex(pose, out, right, top, u1, v0);
    }

    private static void vertex(PoseStack.Pose pose, com.mojang.blaze3d.vertex.VertexConsumer out, int x, int y, int u, int v) {
        out.addVertex(pose, x, y, 0).setColor(0xFFFFFFFF).setUv(u / 256f, v / 256f).setLight(FULL_BRIGHT);
    }
}
