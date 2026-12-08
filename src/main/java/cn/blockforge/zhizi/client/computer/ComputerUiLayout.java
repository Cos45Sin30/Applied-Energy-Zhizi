package cn.blockforge.zhizi.client.computer;

/** The catalog, work area and inventory have fixed regions. Scrolling moves their contents. */
public final class ComputerUiLayout {
    private ComputerUiLayout() { }
    public static final int TERMINAL_WIDTH=285,MACHINE_WIDTH=176,HEIGHT=336,MACHINE_HEIGHT=224;
    public static final int MAIN_WIDTH=195,SIDEBAR_X=198,SIDEBAR_WIDTH=79,MODEBAR_X=8;
    public static final int SLOT=18,DATA_X=8,DATA_Y=40;
    public static final int DISPLAY_COLUMNS=9,DISPLAY_ROWS=5,INFERENCE_COLUMNS=9,INFERENCE_ROWS=5;
    public static final int RECIPE_X=8,RECIPE_Y=139,RECIPE_WIDTH=178,RECIPE_ROWS=2,RECIPE_STRIDE=14;
    public static final int RESULT_X=92,RESULT_Y=181;
    public static final int INVENTORY_X=8,INVENTORY_Y=252,HOTBAR_Y=310,INVENTORY_LABEL_Y=241;
    public static final int BODY_BOTTOM=240,STATUS_Y=230;
    public static final int PROGRAM_X=31,PROGRAM_Y=153,PROGRAM_RESULT_X=132,PROGRAM_RESULT_Y=180;
    public static int dataX(int index,int columns){return DATA_X+index%columns*SLOT;}
    public static int dataY(int index,int columns){return DATA_Y+index/columns*SLOT;}
    public static int scrollX(int columns){return DATA_X+columns*SLOT+3;}
    public static int ghostX(int index){return RECIPE_X+index%3*SLOT;}
    public static int ghostY(int index){return 169+index/3*SLOT;}
    public static int programX(int index){return PROGRAM_X+index%4*SLOT;}
    public static int programY(int index){return PROGRAM_Y+index/4*SLOT;}
}
