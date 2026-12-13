package cn.blockforge.zhizi.client;

import cn.blockforge.zhizi.item.KnowledgeBookItem.SubjectBadge;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;

record KnowledgeBookBadge(SubjectBadge badge) implements ClientTooltipComponent {
    @Override public int getHeight() { return 14; }

    @Override public int getWidth(Font font) { return font.width(badge.label()) + 8; }

    @Override public void renderImage(Font font, int x, int y, GuiGraphics graphics) {
        int width = getWidth(font);
        graphics.fill(x, y + 1, x + width, y + 13, badge.background());
        graphics.drawString(font, badge.label(), x + 4, y + 3, 0xFFFFFFFF, false);
    }
}
