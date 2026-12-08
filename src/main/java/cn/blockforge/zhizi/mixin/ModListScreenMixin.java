package cn.blockforge.zhizi.mixin;

import cn.blockforge.zhizi.Zhizi;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.ArrayList;
import java.util.List;
import net.neoforged.fml.i18n.FMLTranslations;
import net.neoforged.neoforge.client.gui.ModListScreen;
import net.neoforged.neoforge.client.gui.widget.ModListWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value = ModListScreen.class, remap = false)
abstract class ModListScreenMixin {
    @Shadow private ModListWidget.ModEntry selected;

    @WrapOperation(method = "updateCache", at = @At(value = "INVOKE", remap = false,
        target = "Lnet/neoforged/fml/i18n/FMLTranslations;parseMessage(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;"),
        require = 0)
    private String zhizi$putStatusOnSeparateLine(String key, Object[] arguments, Operation<String> original) {
        String line = original.call(key, arguments);
        if ("fml.menu.mods.info.idstate".equals(key) && Zhizi.MODID.equals(arguments[0])) {
            return line.replace(Zhizi.MODID + " ", Zhizi.MODID + "\n");
        }
        return line;
    }

    @ModifyArg(method = "updateCache", at = @At(value = "INVOKE",
        target = "Lnet/neoforged/neoforge/client/gui/ModListScreen$InfoPanel;setInfo(Ljava/util/List;Lnet/minecraft/resources/ResourceLocation;Lnet/neoforged/neoforge/common/util/Size2i;)V"),
        index = 0)
    private List<String> zhizi$addFeedbackAfterAuthor(List<String> lines) {
        if (selected == null || !Zhizi.MODID.equals(selected.getInfo().getModId())) return lines;
        var author = selected.getInfo().getConfig().<String>getConfigElement("authors").orElse("");
        int afterAuthor = lines.indexOf(FMLTranslations.parseMessage("fml.menu.mods.info.authors", author)) + 1;
        var updated = new ArrayList<>(lines);
        updated.add(afterAuthor, "QQ反馈群：716030487");
        updated.add(afterAuthor + 1, "\uE000");
        return updated;
    }
}
