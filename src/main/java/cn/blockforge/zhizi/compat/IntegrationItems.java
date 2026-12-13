package cn.blockforge.zhizi.compat;

import cn.blockforge.zhizi.registry.ZhiziRegistries;
import cn.blockforge.zhizi.part.PanelParts;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

public final class IntegrationItems {
    private IntegrationItems() {}

    public static boolean knowledgeAvailable() {
        return ModList.get().isLoaded("limitism");
    }

    public static boolean programmingAvailable() {
        return ModList.get().isLoaded("integrateddynamics");
    }

    public static List<ItemStack> hiddenFromJei() {
        var hidden = new ArrayList<ItemStack>();
        if (!knowledgeAvailable()) {
            ZhiziRegistries.COMPUTER_ITEMS.values().forEach(item -> hidden.add(new ItemStack(item.get())));
            ZhiziRegistries.COMPUTER_HARDWARE.values().forEach(item -> hidden.add(new ItemStack(item.get())));
            ZhiziRegistries.KNOWLEDGE_BOOKS.forEach(item -> hidden.add(new ItemStack(item.get())));
        }
        if (!programmingAvailable()) hidden.add(new ItemStack(PanelParts.INTEGRATION.get()));
        return List.copyOf(hidden);
    }
}
