package cn.blockforge.zhizi.computer.hardware;

import java.util.List;
import static cn.blockforge.zhizi.computer.hardware.HardwareProfile.Kind.*;

/** Nine physical installation indexes, shared by server slots and screens. Ghost references never occupy them. */
public final class HardwareSlotLayout {
    private HardwareSlotLayout() {}
    public static final List<HardwareProfile.Kind> CASE = List.of(CPU, DISK, DISK, RAM, RAM, GPU, SOUND_CARD, FAN, FAN);
    public static final int INGEST_INPUT = 0, INGEST_RETURN = 1, INGEST_SLOTS = 2;
}
