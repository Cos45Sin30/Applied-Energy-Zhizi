package cn.blockforge.zhizi.item;

import net.minecraft.world.item.Item;

public final class BreakUpgradeItem extends Item {
    private final int level;
    public BreakUpgradeItem(int level) {
        super(new Properties().stacksTo(1));
        this.level = level;
    }
    public int miningLevel() { return level; }
    public boolean silkTouch() { return level == 0; }
}
