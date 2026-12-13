package cn.blockforge.zhizi.client.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;

public final class ZhiziPanelTheme {
    public static final int GREEN = 0xFF244F43;
    public static final int WORKSPACE = 0xFFA2A5B7;
    public static final int REGION = 0xFFCCD0DC;
    static final int BUTTON_TEXT = 0xFF223443;
    static final int BUTTON_DISABLED_TEXT = 0xFF555D66;

    private ZhiziPanelTheme() {}

    static void button(GuiGraphicsExtractor gui, int x, int y, int width, int height,
            boolean active, boolean hovered, boolean focused, boolean selected) {
        int right = x + width;
        int bottom = y + height;
        int frame = focused && active ? 0xFF237982 : selected ? 0xFF3A7385 : 0xFF505861;
        int top = !active ? 0xFFB8BABC : hovered ? 0xFFEEFCFF : selected ? 0xFFD7FAFC : 0xFFE8EEF1;
        int middle = !active ? 0xFFACAFB2 : hovered ? 0xFFC6E2E9 : selected ? 0xFFADDCE3 : 0xFFC7D0D6;
        int base = !active ? 0xFF888C90 : hovered ? 0xFF799DA9 : selected ? 0xFF6395A4 : 0xFF939FA9;
        gui.fill(x, y, right, bottom, frame);
        gui.fill(x + 1, y + 1, right - 1, bottom - 1, middle);
        gui.fill(x + 1, y + 1, right - 1, y + 2, top);
        gui.fill(x + 1, y + 2, x + 2, bottom - 2, top);
        gui.fill(x + 1, bottom - 2, right - 1, bottom - 1, base);
        if (selected) gui.fill(x + 2, bottom - 3, right - 2, bottom - 2, 0xFF4DADB7);
    }

    public static void frame(GuiGraphicsExtractor gui, int x, int y, int width, int height) {
        gui.fill(x - 6, y - 6, x + width + 6, y + height + 6, 0xFF303030);
        gui.fill(x - 5, y - 5, x + width + 5, y + height + 5, 0xFFC6C6C6);
        gui.outline(x - 4, y - 4, width + 8, height + 8, 0xFFF2F2F2);
        gui.fill(x, y, x + width, y + height, WORKSPACE);
        gui.outline(x, y, width, height, 0xFF626876);
        nut(gui, x - 5, y - 5);
        nut(gui, x + width + 1, y - 5);
        nut(gui, x + width + 1, y + height + 1);
    }

    private static void nut(GuiGraphicsExtractor gui, int x, int y) {
        gui.fill(x + 1, y, x + 3, y + 4, 0xFFEEF5F9);
        gui.fill(x, y + 1, x + 4, y + 3, 0xFF82939D);
        gui.fill(x + 1, y + 1, x + 3, y + 3, 0xFF34434B);
        gui.fill(x + 1, y + 3, x + 3, y + 4, 0xFF576F7B);
    }

    public static void underline(GuiGraphicsExtractor gui, int x, int y, int width) {
        if (width > 0) gui.fill(x, y, x + width, y + 1, 0xFF49CDCC);
    }

    public static void scrollbar(GuiGraphicsExtractor gui, int x, int y, int width, int height) {
        gui.fill(x, y, x + width, y + height, 0xFF757987);
        gui.outline(x, y, width, height, GREEN);
    }
}
