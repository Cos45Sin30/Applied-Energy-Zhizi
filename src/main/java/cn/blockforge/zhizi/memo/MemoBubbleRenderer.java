package cn.blockforge.zhizi.memo;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Camera;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;

import java.util.List;

/** Billboard drawing for standalone Zhizi, using the Limitism bubble layout. */
final class MemoBubbleRenderer {
    private static final ResourceLocation ATLAS = ResourceLocation.fromNamespaceAndPath("zhizi", "textures/gui/memo_bubble.png");
    private static final int ATLAS_SIZE = 256;
    private static final int PANEL_SOURCE_WIDTH = 192;
    private static final int PANEL_SOURCE_HEIGHT = 96;
    private static final int SOURCE_SLICE = 32;
    private static final int DISPLAY_SLICE = 8;
    private static final int POINTER_U = 64;
    private static final int POINTER_V = 96;
    private static final int POINTER_SOURCE_WIDTH = 64;
    private static final int POINTER_SOURCE_HEIGHT = 32;
    private static final int POINTER_WIDTH = 16;
    private static final int POINTER_HEIGHT = 8;
    private static final int MAX_TEXT_WIDTH = 72;
    private static final int FULL_BRIGHT = 0xF000F0;

    private MemoBubbleRenderer() {}

    static void render(com.mojang.blaze3d.vertex.PoseStack pose, Camera camera, Entity anchor,
                                       Component text, ItemStack icon, boolean timed, float partialTick) {
        var lines = Minecraft.getInstance().font.split(text, MAX_TEXT_WIDTH).stream().limit(3).toList();
        draw(pose, camera, anchor, lines, icon.isEmpty() ? List.of() : List.of(icon), timed, partialTick);
    }

    private static void draw(com.mojang.blaze3d.vertex.PoseStack pose, Camera camera, Entity entity,
                             List<FormattedCharSequence> lines, List<ItemStack> items, boolean timed, float partialTick) {
        var font = Minecraft.getInstance().font;
        int textWidth = lines.stream().mapToInt(font::width).max().orElse(0);
        int itemWidth = items.isEmpty() ? 0 : items.size() * 18 - 2;
        int contentWidth = Math.max(textWidth, itemWidth);
        int contentHeight = lines.size() * font.lineHeight;
        if (!items.isEmpty()) {
            contentHeight += lines.isEmpty() ? 16 : 18;
        }

        int panelWidth = Math.max(48, contentWidth + 16);
        int panelHeight = Math.max(32, contentHeight + 14);
        int panelLeft = -panelWidth / 2;
        int panelTop = -panelHeight - POINTER_HEIGHT / 2;

        double entityX = net.minecraft.util.Mth.lerp(partialTick, entity.xOld, entity.getX());
        double entityY = net.minecraft.util.Mth.lerp(partialTick, entity.yOld, entity.getY());
        double entityZ = net.minecraft.util.Mth.lerp(partialTick, entity.zOld, entity.getZ());
        var cameraPosition = camera.getPosition();

        pose.pushPose();
        pose.translate(entityX - cameraPosition.x,
            entityY - cameraPosition.y + .08D,
            entityZ - cameraPosition.z);
        pose.mulPose(new Quaternionf(camera.rotation()));
        // Positive X keeps glyphs readable; negative Y converts GUI-down to world-up.
        float scale = Minecraft.getInstance().crosshairPickEntity == entity ? 0.017F : 0.011F;
        pose.scale(scale, -scale, scale);

        // A bubble is a billboard UI element, so nearby geometry must not hide it.
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        drawNineSlice(pose, panelLeft, panelTop, panelWidth, panelHeight);
        drawTexture(pose, -POINTER_WIDTH / 2, -POINTER_HEIGHT / 2,
            POINTER_U, POINTER_V, POINTER_WIDTH, POINTER_HEIGHT,
            POINTER_SOURCE_WIDTH, POINTER_SOURCE_HEIGHT);
        drawTextAndItems(pose, font, lines, items, panelTop, panelHeight, entity);
        if (timed) drawClock(pose, entity, panelTop);

        pose.popPose();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static void drawClock(com.mojang.blaze3d.vertex.PoseStack pose, Entity entity, int panelTop) {
        var minecraft = Minecraft.getInstance();
        var buffers = minecraft.renderBuffers().bufferSource();
        pose.pushPose();
        pose.translate(0, panelTop - 9, 0);
        pose.scale(14, -14, 1);
        minecraft.getItemRenderer().renderStatic(net.minecraft.world.item.Items.CLOCK.getDefaultInstance(),
            net.minecraft.world.item.ItemDisplayContext.GUI, FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
            pose, buffers, entity.level(), entity.getId());
        buffers.endBatch();
        pose.popPose();
    }

    private static void drawTextAndItems(com.mojang.blaze3d.vertex.PoseStack pose,
                                         Font font,
                                         List<FormattedCharSequence> lines,
                                         List<ItemStack> items,
                                         int panelTop,
                                         int panelHeight,
                                         Entity entity) {
        // The entity render event's shared buffer could be flushed much later,
        // causing clipped or hover-dependent text. This immediate buffer is
        // explicitly submitted while the bubble render state is still active.
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        int y = panelTop + 7;
        for (FormattedCharSequence line : lines) {
            float x = -font.width(line) / 2.0F;
            font.drawInBatch(line, x, y, 0xFF000000, false, pose.last().pose(),
                buffers, Font.DisplayMode.SEE_THROUGH, 0, FULL_BRIGHT);
            y += font.lineHeight;
        }

        if (!items.isEmpty()) {
            int itemY = lines.isEmpty() ? panelTop + (panelHeight - 16) / 2 : y + 1;
            int startX = -(items.size() * 18 - 2) / 2;
            Minecraft minecraft = Minecraft.getInstance();
            for (int i = 0; i < items.size(); i++) {
                pose.pushPose();
                pose.translate(startX + i * 18, itemY, 0.0D);
                minecraft.getItemRenderer().renderStatic(items.get(i),
                    net.minecraft.world.item.ItemDisplayContext.GUI, FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, pose, buffers,
                    entity.level(), entity.getId());
                pose.popPose();
            }
        }
        buffers.endBatch();
    }

    private static void drawNineSlice(com.mojang.blaze3d.vertex.PoseStack pose,
                                      int x, int y, int width, int height) {
        int centerWidth = Math.max(1, width - DISPLAY_SLICE * 2);
        int centerHeight = Math.max(1, height - DISPLAY_SLICE * 2);
        drawTexture(pose, x, y, 0, 0, DISPLAY_SLICE, DISPLAY_SLICE,
            SOURCE_SLICE, SOURCE_SLICE);
        drawTexture(pose, x + DISPLAY_SLICE, y, SOURCE_SLICE, 0,
            centerWidth, DISPLAY_SLICE, SOURCE_SLICE, SOURCE_SLICE);
        drawTexture(pose, x + width - DISPLAY_SLICE, y,
            PANEL_SOURCE_WIDTH - SOURCE_SLICE, 0, DISPLAY_SLICE, DISPLAY_SLICE,
            SOURCE_SLICE, SOURCE_SLICE);
        drawTexture(pose, x, y + DISPLAY_SLICE, 0, SOURCE_SLICE,
            DISPLAY_SLICE, centerHeight, SOURCE_SLICE, SOURCE_SLICE);
        drawTexture(pose, x + DISPLAY_SLICE, y + DISPLAY_SLICE,
            SOURCE_SLICE, SOURCE_SLICE, centerWidth, centerHeight,
            SOURCE_SLICE, SOURCE_SLICE);
        drawTexture(pose, x + width - DISPLAY_SLICE, y + DISPLAY_SLICE,
            PANEL_SOURCE_WIDTH - SOURCE_SLICE, SOURCE_SLICE,
            DISPLAY_SLICE, centerHeight, SOURCE_SLICE, SOURCE_SLICE);
        drawTexture(pose, x, y + height - DISPLAY_SLICE,
            0, PANEL_SOURCE_HEIGHT - SOURCE_SLICE, DISPLAY_SLICE, DISPLAY_SLICE,
            SOURCE_SLICE, SOURCE_SLICE);
        drawTexture(pose, x + DISPLAY_SLICE, y + height - DISPLAY_SLICE,
            SOURCE_SLICE, PANEL_SOURCE_HEIGHT - SOURCE_SLICE,
            centerWidth, DISPLAY_SLICE, SOURCE_SLICE, SOURCE_SLICE);
        drawTexture(pose, x + width - DISPLAY_SLICE, y + height - DISPLAY_SLICE,
            PANEL_SOURCE_WIDTH - SOURCE_SLICE, PANEL_SOURCE_HEIGHT - SOURCE_SLICE,
            DISPLAY_SLICE, DISPLAY_SLICE, SOURCE_SLICE, SOURCE_SLICE);
    }

    private static void drawTexture(com.mojang.blaze3d.vertex.PoseStack pose,
                                     int x, int y, int u, int v, int width, int height) {
        drawTexture(pose, x, y, u, v, width, height, width, height);
    }

    private static void drawTexture(com.mojang.blaze3d.vertex.PoseStack pose,
                                    int x, int y, int u, int v,
                                    int width, int height, int sourceWidth, int sourceHeight) {
        if (width <= 0 || height <= 0) return;
        RenderSystem.setShader(GameRenderer::getPositionColorTexLightmapShader);
        RenderSystem.setShaderTexture(0, ATLAS);
        BufferBuilder builder = Tesselator.getInstance().begin(
            VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
        var matrix = pose.last().pose();
        float minU = u / (float) ATLAS_SIZE;
        float maxU = (u + sourceWidth) / (float) ATLAS_SIZE;
        float minV = v / (float) ATLAS_SIZE;
        float maxV = (v + sourceHeight) / (float) ATLAS_SIZE;
        builder.addVertex(matrix, x, y, 0).setColor(255, 255, 255, 255)
            .setUv(minU, minV).setLight(FULL_BRIGHT);
        builder.addVertex(matrix, x, y + height, 0).setColor(255, 255, 255, 255)
            .setUv(minU, maxV).setLight(FULL_BRIGHT);
        builder.addVertex(matrix, x + width, y + height, 0).setColor(255, 255, 255, 255)
            .setUv(maxU, maxV).setLight(FULL_BRIGHT);
        builder.addVertex(matrix, x + width, y, 0).setColor(255, 255, 255, 255)
            .setUv(maxU, minV).setLight(FULL_BRIGHT);
        BufferUploader.drawWithShader(builder.buildOrThrow());
    }
}
