package cn.blockforge.zhizi.item;

import net.minecraft.world.item.Item;

public final class BreakUpgradeItem extends Item {
    private final int level;
    public BreakUpgradeItem(int level) {
        super(cn.blockforge.zhizi.registry.ZhiziRegistries.itemProperties(level == 0 ? "break_upgrade_silk" : "break_upgrade_mining_" + level).stacksTo(1));
        this.level = level;
    }
    public int miningLevel() { return level; }
    public boolean silkTouch() { return level == 0; }
}
