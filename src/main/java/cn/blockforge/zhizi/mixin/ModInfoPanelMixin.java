package cn.blockforge.zhizi.mixin;

import cn.blockforge.zhizi.Zhizi;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.client.gui.widget.ScrollPanel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.neoforged.neoforge.client.gui.ModListScreen$InfoPanel", remap = false)
abstract class ModInfoPanelMixin extends ScrollPanel {
    @Unique private static final Identifier ZHIZI_FEEDBACK_QR = Identifier.fromNamespaceAndPath(
        Zhizi.MODID, "textures/gui/qq_feedback.png");
    @Unique private static final FormattedCharSequence ZHIZI_QR_LINE = sink -> true;

    protected ModInfoPanelMixin(Minecraft minecraft, int width, int height, int top, int left) {
        super(minecraft, width, height, top, left);
    }

    @ModifyReturnValue(method = "resizeContent", at = @At("RETURN"))
    private List<FormattedCharSequence> zhizi$reserveQrRows(List<FormattedCharSequence> lines, List<String> source) {
        if (!source.contains("\uE000")) return lines;
        for (int i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            if (line == null) continue;
            var text = new StringBuilder();
            line.accept((index, style, codePoint) -> { text.appendCodePoint(codePoint); return true; });
            if (!text.toString().equals("\uE000")) continue;
            int rows = Math.ceilDiv(zhizi$qrSize() + 4, Minecraft.getInstance().font.lineHeight);
            lines.set(i, ZHIZI_QR_LINE);
            lines.addAll(i + 1, Collections.nCopies(rows - 1, null));
            break;
        }
        return lines;
    }

    @WrapOperation(method = "drawPanel", at = @At(value = "INVOKE", remap = true,
        target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;III)I"))
    private int zhizi$drawQr(GuiGraphicsExtractor graphics, Font font, FormattedCharSequence line, int x, int y, int color,
                             Operation<Integer> drawString) {
        if (line != ZHIZI_QR_LINE) return drawString.call(graphics, font, line, x, y, color);
        int size = zhizi$qrSize();
        // Sample the square code and its white border from the original attachment.
        graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, ZHIZI_FEEDBACK_QR, x, y + 2, size, size, 29, 0, 180, 180, 238, 244);
        return x + size;
    }

    @Unique private int zhizi$qrSize() {
        return Math.clamp(width - 16, 1, 180);
    }
}
