package cn.blockforge.zhizi.computer.block;

import java.util.Optional;
import cn.blockforge.zhizi.computer.hardware.HardwareProfile.Stage;

/** Eight registered blocks, five behavioral families; integrated stage is not a new service implementation. */
public enum ComputerMachineKind {
    COMPUTER_CASE("computer_case", true, null),
    INTEGRATED_COMPUTER_NP("integrated_computer_np", true, Stage.NP),
    INTEGRATED_COMPUTER_BP("integrated_computer_bp", true, Stage.BP),
    INTEGRATED_COMPUTER_DP("integrated_computer_dp", true, Stage.DP),
    INTEGRATED_COMPUTER_ZMP("integrated_computer_zmp", true, Stage.ZMP),
    BOOK_INGESTOR("book_ingestor", false, null),
    DISPLAY_PANEL("display_panel", false, null),
    OVERCLOCK_INFERENCE("overclock_inference", false, null);
    private final String id;
    private final boolean host;
    private final Stage stage;
    ComputerMachineKind(String id, boolean host, Stage stage) { this.id = id; this.host = host; this.stage = stage; }
    public String id() { return id; }
    public boolean isHost() { return host; }
    public Optional<Stage> stage() { return Optional.ofNullable(stage); }
    public boolean fixedHardware() { return stage != null; }
    public boolean exposesCatalog() { return this == DISPLAY_PANEL || this == OVERCLOCK_INFERENCE; }
    public int physicalSlots() { return this == COMPUTER_CASE ? 9 : this == BOOK_INGESTOR ? 2 : 0; }
}
