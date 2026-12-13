package cn.blockforge.zhizi.client.screen;

import cn.blockforge.zhizi.access.EndpointRef;
import cn.blockforge.zhizi.access.ResourceKeys.Magic;
import cn.blockforge.zhizi.client.PinyinItemSearch;
import cn.blockforge.zhizi.client.ResourceFilterIcons;
import cn.blockforge.zhizi.client.editor.*;
import cn.blockforge.zhizi.compat.magic.MagicSupport;
import cn.blockforge.zhizi.logic.*;
import cn.blockforge.zhizi.management.*;
import cn.blockforge.zhizi.menu.DispatcherManagementMenu;
import cn.blockforge.zhizi.mixin.SlotPositionAccessor;
import cn.blockforge.zhizi.network.*;
import cn.blockforge.zhizi.search.PinyinSearch;
import com.google.gson.*;
import java.util.*;
import java.util.function.*;
import net.minecraft.util.Util;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import static cn.blockforge.zhizi.client.screen.UiText.*;

/** Fixed terminal workspace; draft UUIDs and all world authority remain server validated. */
public final class DispatcherManagementScreen extends AbstractContainerScreen<DispatcherManagementMenu> {
    private static final net.minecraft.resources.Identifier AE_FRAME=net.minecraft.resources.Identifier.parse("ae2:textures/guis/terminal.png");
    private static final net.minecraft.resources.Identifier VARIABLE_CARD_OUTLINE =
        net.minecraft.resources.Identifier.parse("integrateddynamics:textures/slot/variable_empty.png");
    private final DraftEditorModel model;
    private ManagementCommandCodec codec;
    private AeKeyJsonCodec keys;
    private static final int MATRIX_WIDTH = 214;
    private static final int MATRIX_HEADER = 44;
    private static final int MATRIX_TOP = 64;
    private static final int MATRIX_ROW = 20;
    private static final int MATRIX_ROWS = 7;
    private static final int VISIBLE_CHANNELS = 8;
    private static final int CHANNEL_PITCH = 22;
    private static final int CHANNEL_BAR_Y = 209;
    private static final int LOGIC_Y = 45;
    private static final int IO_X = 226;
    private static final int IO_WIDTH = 108;
    private static final int EDITOR_LIST_X = 13;
    private static final int EDITOR_X = 121;
    private static final int PALETTE_TOP = 88;
    private static final int PALETTE_PITCH = 17;
    private static final int PALETTE_ROWS = 7;
    private static final int INSPECTOR_TOP = 42;
    private static final int INSPECTOR_ROW = 17;
    private static final int INSPECTOR_ROWS = 9;
    private static final int FRAME_BORDER = 6;
    private boolean compactWidth, compactHeight, showSfmSidebar;

    private int visibleChannels() { return compactWidth ? 4 : VISIBLE_CHANNELS; }
    private int visibleDeviceRows() { return compactHeight ? 4 : MATRIX_ROWS - 1; }
    private int visibleInspectorRows() { return compactHeight ? 5 : INSPECTOR_ROWS; }
    private int visiblePaletteRows() { return compactHeight ? 4 : PALETTE_ROWS; }
    private int matrixWidth() { return compactWidth ? 122 : MATRIX_WIDTH; }
    private int channelBarY() { return compactHeight ? 145 : CHANNEL_BAR_Y; }
    private int ioX() { return compactWidth ? 132 : IO_X; }
    private int editorEnd() { return compactWidth ? 273 : DispatcherManagementMenu.PROGRAMMER_EDITOR_END; }
    private int cardAreaX() { return compactWidth ? (programmer() ? 274 : 247) : DispatcherManagementMenu.CARD_AREA_X; }
    private int cardAreaY() { return compactHeight ? 49 : DispatcherManagementMenu.CARD_AREA_Y; }
    private int upgradeY() { return compactHeight ? 136 : 163; }
    private int gunX() { return compactWidth ? 180 : DispatcherManagementMenu.LABEL_GUN_X; }
    private int footerY() { return compactHeight ? 129 : 197; }
    private int panelBottom() { return compactHeight ? 153 : 218; }
    private static final List<String> FACE_ORDER = List.of("up", "down", "front", "back", "left", "right");
    private static final List<Program.Operator> EDITOR_OPERATORS = Arrays.stream(Program.Operator.values())
        .filter(operator -> operator != Program.Operator.SIGNAL_WHEN).toList();
    private static final long DEVICE_POLL_MS = 5000;
    private ManagementRequest.Operation queued;
    private UUID queuedTarget;
    private long due;
    private long nextDevicePoll;
    private EditCommand deferredEdit;
    private final SequencedMap<UUID, EditCommand.SetDeviceDirections> directionEdits = new LinkedHashMap<>();
    private UUID deferredSelection;
    private boolean initialCatalogRequested;
    private long variableCatalogRevision = -1;
    private long ruleCatalogRevision = -1;
    private long portCatalogRevision = -1;
    private boolean workspaceOpen;
    private JsonObject mainNetwork = new JsonObject();
    private static final int SFM_SIDE_WIDTH = 100;
    private static final int SFM_VISIBLE_LABELS = 9;
    private final List<AbstractWidget> sfmLabelRows = new ArrayList<>();
    private EditBox sfmLabelQuery;
    private Button addSfmLabel, resetSfmIcon;
    private List<String> sfmScriptLabels = List.of();
    private String sfmLabelSearch = "";
    private int sfmScroll;

    private int sfmSideWidth() {
        return !compactWidth && hasSfmSidebar() ? SFM_SIDE_WIDTH : 0;
    }

    private boolean hasSfmSidebar() {
        return !programmer() && hasSfm();
    }

    private static boolean hasSfm() {
        return cn.blockforge.zhizi.compat.sfm.SfmLabels.labelGunAvailable();
    }

    private boolean sfmSidebarVisible() {
        return hasSfmSidebar() && (!compactWidth || showSfmSidebar);
    }

    private int sfmTop() { return topPos + (compactWidth ? 40 : 22); }
    private int sfmRows() {
        return Math.min(SFM_VISIBLE_LABELS, (topPos + panelBottom() - sfmTop() - 42) / 17);
    }

    private void setupSfmSidebar() {
        if (!sfmSidebarVisible()) return;
        int left = leftPos - sfmSideWidth(), top = sfmTop();
        resetSfmIcon = button(Component.literal("↺"), left + 79, top + 2, 16, 16, () -> {
            var selected = sfmDevice();
            if (canEditSfmDevice(selected)) apply(new EditCommand.SetSfmIcon(selected.device().id(), ""));
        });
        resetSfmIcon.setTooltip(Tooltip.create(tr("sfm.clear_icon", "Restore default device icon")));
        sfmLabelQuery = new EditBox(font, left + 5, top + 21, 72, 16, tr("sfm.label_search", "Search labels"));
        sfmLabelQuery.setHint(tr("sfm.label_search", "Search labels"));
        sfmLabelQuery.setMaxLength(64);
        sfmLabelQuery.setValue(sfmLabelSearch);
        sfmLabelQuery.setResponder(value -> {
            sfmLabelSearch = value;
            sfmScroll = 0;
            rebuildSfmLabels();
        });
        addRenderableWidget(sfmLabelQuery);
        addSfmLabel = button(Component.literal("+"), left + 79, top + 21, 16, 16, () -> {
            var selected = sfmDevice();
            if (canEditSfmDevice(selected) && !sfmLabelSearch.isBlank())
                apply(new EditCommand.EditSfmLabel(selected.device().id(), sfmLabelSearch.strip(), false));
        });
        addSfmLabel.setTooltip(Tooltip.create(tr("sfm.add_typed_label", "Add the entered name as a device label")));
    }

    private DeviceFace sfmDevice() {
        return inspectedDevice != null ? inspectedDevice : inspectedCell == null ? null : inspectedCell.device();
    }

    private boolean canEditSfmDevice(DeviceFace selected) {
        if (!editable || selected == null || isMainNetwork(selected)) return false;
        var current = endpoints.get(selected.device().id());
        return current != null && current.editable() && owned(current);
    }

    private void rebuildSfmLabels() {
        sfmLabelRows.forEach(this::removeWidget);
        sfmLabelRows.clear();
        if (!sfmSidebarVisible() || !workspaceOpen) return;
        var selected = sfmDevice();
        var assignedLabels = selected == null ? null : deviceSfmLabels(selected);
        var labels = new LinkedHashSet<String>();
        if (assignedLabels != null) assignedLabels.forEach(label -> labels.add(label.getAsString()));
        labels.addAll(sfmScriptLabels);
        var query = PinyinSearch.query(sfmLabelSearch);
        var names = labels.stream().filter(query::matches).toList();
        int left = leftPos - sfmSideWidth();
        boolean edit = canEditSfmDevice(selected);
        sfmScroll = Math.clamp(sfmScroll, 0, Math.max(0, names.size() - sfmRows()));
        for (int i = sfmScroll; i < Math.min(names.size(), sfmScroll + sfmRows()); i++) {
            String name = names.get(i);
            boolean assigned = assignedLabels != null && assignedLabels.contains(new com.google.gson.JsonPrimitive(name));
            int y = sfmTop() + 42 + (i - sfmScroll) * 17;
            int width = SFM_SIDE_WIDTH - (assigned && edit ? 28 : 10);
            var item = button(Component.literal(font.plainSubstrByWidth(name, width - 6)),
                left + 5, y, width, 16, () -> {
                    if (!canEditSfmDevice(selected)) return;
                    var id = selected.device().id();
                    apply(assigned ? new EditCommand.SetSfmIcon(id, name) : new EditCommand.EditSfmLabel(id, name, false));
                });
            item.active = edit && (!assigned || !hasDeviceModel(selected, deviceStack(selected)));
            item.setTooltip(Tooltip.create(assigned ? tr("sfm.assigned_label", "Assigned SFM label: %s", name) : Component.literal(name)));
            sfmLabelRows.add(item);
            if (assigned && edit) {
                var remove = button(Component.literal("−"), left + 79, y, 16, 16, () -> {
                    if (canEditSfmDevice(selected)) apply(new EditCommand.EditSfmLabel(selected.device().id(), name, true));
                });
                remove.setTooltip(Tooltip.create(tr("sfm.remove_named_label", "Remove device label %s", name)));
                sfmLabelRows.add(remove);
            }
        }
        updateSfmSidebarControls();
    }

    private void updateSfmSidebarControls() {
        if (addSfmLabel == null) return;
        var selected = sfmDevice();
        boolean edit = writable() && canEditSfmDevice(selected);
        addSfmLabel.active = edit && !sfmLabelSearch.isBlank();
        resetSfmIcon.active = edit && !text(deviceDetails.get(selected.device().id()), "sfmIconLabel").isEmpty();
    }

    private static boolean isMainNetwork(DeviceFace face) {
        return face != null && DispatchWorkspace.MAIN_NETWORK.equals(face.face());
    }

    private int matrixScroll;
    private int channelScroll;
    private int deviceFaceCount;
    private boolean matrixBarDrag, inspectorBarDrag, channelBarDrag;
    private int selectedChannel = 1;
    private boolean allChannels = true;
    private Set<Integer> channelsWithCells = Set.of();
    private long channelPresenceRevision = -1;
    private record PanelView(UUID dispatcher, int channel, int channelOffset, int deviceOffset, int inspectorOffset,
                             boolean rememberSearch, String search, DispatchWorkspace.Placement cell, boolean devicePage,
                             boolean allChannels) {}
    private static final Map<UUID, PanelView> LAST_VIEWS = new LinkedHashMap<>();
    private PanelView resumeView;
    private boolean rememberDeviceSearch = true;
    private record ProgrammerView(boolean variable, String query, int paletteRow, int editorRow) {}
    private static final Map<UUID, ProgrammerView> LAST_PROGRAMMER_VIEWS = new LinkedHashMap<>();
    private boolean restoreProgrammerPage = true;

    private void rememberPage() {
        if (model.selection() == null) return;
        if (programmer()) {
            LAST_PROGRAMMER_VIEWS.put(menu.openData().anchor().instanceId(),
                new ProgrammerView(ruleDraft == null, paletteSearch, paletteScroll, scroll));
            if (LAST_PROGRAMMER_VIEWS.size() > 128) LAST_PROGRAMMER_VIEWS.remove(LAST_PROGRAMMER_VIEWS.keySet().iterator().next());
            return;
        }
        var cell = inspectedCell == null || inspectedCell.device() == null ? null : inspectedCell.placement();
        boolean devicePage = inspectedDevice != null && form != null;
        if (devicePage) cell = new MatrixCell(inspectedDevice, selectedChannel, true).placement();
        LAST_VIEWS.put(menu.openData().anchor().instanceId(), new PanelView(model.selection(), selectedChannel,
            channelScroll, matrixScroll, scroll, rememberDeviceSearch, rememberDeviceSearch ? search : "", cell, devicePage, allChannels));
        if (LAST_VIEWS.size() > 128) LAST_VIEWS.remove(LAST_VIEWS.keySet().iterator().next());
    }

    private void restorePage() {
        var saved = resumeView;
        if (saved == null || !saved.dispatcher().equals(model.selection())) return;
        resumeView = null;
        selectedChannel = saved.channel();
        allChannels = saved.allChannels();
        if (!allChannels && !channelHasConfiguredCells(selectedChannel)) allChannels = true;
        channelScroll = saved.channelOffset();
        matrixScroll = saved.deviceOffset();
        if (saved.cell() != null) {
            for (var face : deviceFaces(false)) {
                if (!face.device().id().equals(saved.cell().endpointId()) || !face.face().equals(saved.cell().face())) continue;
                if (saved.devicePage()) inspectDevice(face);
                else inspectCell(new MatrixCell(face, selectedChannel, true));
                break;
            }
        }
        scroll = saved.inspectorOffset();
    }

    private Integer copiedChannel;
    private long copiedRevision;
    private Button copyChannelButton, pasteChannelButton;
    private enum Deletion { CHANNEL, SFM }
    private Deletion deletion;
    private void finishDeletion(boolean approved) {
        var target = deletion;
        deletion = null;
        if (approved) apply(target == Deletion.SFM ? new EditCommand.ClearSfmData() : new EditCommand.DeleteWorkspaceChannel(selectedChannel));
        rebuild();
    }
    private MatrixCell inspectedCell;
    private DeviceFace inspectedDevice;
    private DispatchWorkspace.Placement draftPlacement;
    private final List<AbstractWidget> matrixWidgets = new ArrayList<>();
    private final List<AbstractWidget> inspectorWidgets = new ArrayList<>();
    private final List<AbstractWidget> logicWidgets = new ArrayList<>();
    private final Map<UUID, DispatchWorkspace.Placement> placements = new HashMap<>();
    private final Map<Integer, DispatchWorkspace.Channel> channels = new HashMap<>();
    private final Map<DispatchWorkspace.Placement, DispatchWorkspace.Port> ports = new HashMap<>();
    private final Map<DispatchWorkspace.Placement, DispatchWorkspace.Port> incomingPorts = new HashMap<>();
    private long incomingPortRevision = -1;
    private final Map<DispatchWorkspace.Placement, LogicChannel.Setting> logicCells = new HashMap<>();
    private final Map<DispatchWorkspace.Placement, LogicChannel.Setting> incomingLogic = new HashMap<>();
    private cn.blockforge.zhizi.client.editor.LogicChannelDraft logicDraft;
    private record LogicEdit(LogicChannel.Setting setting, long due) {}
    private final Map<DispatchWorkspace.Placement, LogicEdit> logicEdits = new LinkedHashMap<>();

    private LogicChannel.Setting draftLogic() {
        if (logicDraft == null) return null;
        try { return logicDraft.build(); }
        catch (IllegalArgumentException incomplete) { return null; }
    }

    private void queueLogic(DispatchWorkspace.Placement cell, LogicChannel.Setting setting) {
        if (cell == null || cell.endpointId() == null || !editable) return;
        logicEdits.put(cell, new LogicEdit(setting, now() + 250));
    }

    private final Map<ManagementRequest.Operation, CatalogPage> catalogPages = new EnumMap<>(ManagementRequest.Operation.class);
    private record DeviceFace(ManagementSnapshot.Row device, String face, String direction, BlockPos target, JsonObject details) {}
    private record MatrixCell(DeviceFace device, int channel, boolean variable) {
        DispatchWorkspace.Placement placement() {
            return device == null ? new DispatchWorkspace.Placement(channel, null, null)
                : new DispatchWorkspace.Placement(channel, device.device().id(), device.face());
        }
    }
    private static final class CatalogPage {
        com.google.gson.JsonArray cardVariables;
        final LinkedHashMap<UUID, ManagementSnapshot.Row> rows = new LinkedHashMap<>();
        final LinkedHashMap<UUID, JsonObject> devices = new LinkedHashMap<>();
        final Map<UUID, DispatchWorkspace.Placement> placements = new HashMap<>();
    }
    private int pageOffset,scroll,resourceOffset,resourceTotal;
    private cn.blockforge.zhizi.management.DispatchCode.Download codeDownload;
    private UUID selectedEndpoint,selectedRule,openingEntry;
    private boolean programEnabled,ghostGesture;
    private double panelScale = 1;
    private long ghostRevision;
    private final Map<UUID,ManagementSnapshot.Row> ruleRows=new LinkedHashMap<>();
    private final Map<UUID,Program.Variable> cachedVariables=new LinkedHashMap<>();
    private final Deque<ReadTask> reads=new ArrayDeque<>();
    private record ReadTask(ManagementRequest.Operation operation,UUID target,int offset){}
    private final Set<FormRow> sectionRows = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<FormRow,GhostField> ghostRows=new IdentityHashMap<>();
    private final List<GhostTarget> ghosts=new ArrayList<>();
    private ItemStack draggedMark = ItemStack.EMPTY;
    private double markStartX, markStartY;
    private boolean draggingMark;
    private PortDraft portDraft;
    private record PortEdit(DispatchWorkspace.Port before, DispatchWorkspace.Port after, long due) {}
    private final Map<DispatchWorkspace.Placement, PortEdit> portEdits = new LinkedHashMap<>();

    private void queuePort(MatrixCell cell, PortDraft draft, long delay) {
        if (!editable || !owned(cell.device().device())) return;
        DispatchWorkspace.Port value;
        try {
            value = draft.build();
        } catch (IllegalArgumentException invalid) {
            portEdits.remove(cell.placement());
            localError = "INVALID_INPUT";
            return;
        }
        var placement = cell.placement();
        var kind = channel(cell.channel()).kind();
        if (value != null && (kind == null || !value.supports(kind))) {
            portEdits.remove(placement);
            localError = "INVALID_INPUT";
            return;
        }
        localError = "";
        if (Objects.equals(ports.get(placement), value) && !portRequestPending(placement)) {
            portEdits.remove(placement);
            return;
        }
        portEdits.put(placement, new PortEdit(ports.get(placement), value, now() + delay));
    }

    private boolean closeAfterPortEdits;

    private boolean logicRequestPending() {
        var pending = model.pending();
        return pending != null && pending.operation() == ManagementRequest.Operation.APPLY
            && "workspace_logic".equals(text(pending.command(), "kind"));
    }

    private boolean portRequestPending(DispatchWorkspace.Placement placement) {
        var pending = model.pending();
        return pending != null && pending.operation() == ManagementRequest.Operation.APPLY
            && "workspace_port".equals(text(pending.command(), "kind"))
            && (placement == null || placement.equals(parsePlacement(pending.command().getAsJsonObject("cell"))));
    }

    @Override public void onClose() {
        if (deletion != null) {
            finishDeletion(false);
            return;
        }
        if (editable && (!directionEdits.isEmpty() || directionRequestPending() || !portEdits.isEmpty() || portRequestPending(null) || !logicEdits.isEmpty() || logicRequestPending())) {
            closeAfterPortEdits = true;
            return;
        }
        super.onClose();
    }

    private boolean programmer() { return menu.openData().programmer(); }
    private ItemStack lastReadCard = ItemStack.EMPTY;
    private ItemStack draggedCard = ItemStack.EMPTY;
    private double cardStartX, cardStartY;
    private boolean draggingCard;

    private static final class PortDraft {
        DispatchWorkspace.Port original;
        DispatchWorkspace.IoMode mode;
        final ResourceMark[] marks = new ResourceMark[ResourceFilter.MAX_GROUPS];
        final UUID[] markIds = new UUID[ResourceFilter.MAX_GROUPS];
        final String[] selectors = new String[ResourceFilter.MAX_GROUPS];
        final String[] excluded = new String[ResourceFilter.MAX_GROUPS];
        final String[] maximums = new String[ResourceFilter.MAX_GROUPS];
        final List<String> legacyIds;
        final Map<ResourceFilter.Group, List<ResourceMark>> previews = new HashMap<>();
        String amount, retain, priority, signalLevel, mainLimit;
        final boolean main;
        long unit;
        UUID card;
        boolean redstoneDispatch;
        Boolean tagOutput;
        DispatchWorkspace.RouteLink route;

        private static String displayAmount(long amount, long unit) {
            return java.math.BigDecimal.valueOf(amount).divide(java.math.BigDecimal.valueOf(unit),
                9, java.math.RoundingMode.DOWN).stripTrailingZeros().toPlainString();
        }

        private static long nativeAmount(String amount, long unit) {
            try { return new java.math.BigDecimal(amount).multiply(java.math.BigDecimal.valueOf(unit)).longValueExact(); }
            catch (ArithmeticException invalid) { throw new IllegalArgumentException("WORKSPACE_AMOUNT", invalid); }
        }
        PortDraft(DispatchWorkspace.Port original, long defaultUnit, boolean main) {
            this.original = original;
            this.main = main;
            Arrays.fill(selectors, "");
            Arrays.fill(excluded, "");
            Arrays.fill(maximums, "");
            Arrays.setAll(markIds, unused -> UUID.randomUUID());
            legacyIds = original == null ? List.of() : original.configuredFilter().legacyIds();
            unit = original == null ? defaultUnit : original.unit();
            mode = original == null ? null : original.mode();
            card = original == null ? null : original.card();
            route = original == null ? null : original.route();
            tagOutput = original == null ? null : original.tagOutput();
            redstoneDispatch = original != null && original.redstoneDispatch();
            signalLevel = original == null || original.signalLevel() == null ? "" : original.signalLevel().toString();
            if (original != null) {
                var groups = original.configuredFilter().groups();
                for (int i = 0; i < groups.size(); i++) {
                    marks[i] = groups.get(i).mark();
                    selectors[i] = groups.get(i).selector();
                    excluded[i] = groups.get(i).excludedTag();
                    if (groups.get(i).maximum() != null) maximums[i] = displayAmount(groups.get(i).maximum(), unit);
                }
            }
            amount = main && (original == null || original.mode() == DispatchWorkspace.IoMode.INSERT || original.amount() == Long.MAX_VALUE)
                ? "" : original == null ? "1" : displayAmount(original.amount(), unit);
            mainLimit = original == null || original.mainInsertLimit() == null ? "" : displayAmount(original.mainInsertLimit(), unit);
            retain = original == null ? "0" : displayAmount(original.retain(), unit);
            priority = original == null ? "0" : Integer.toString(original.priority());
        }

        ResourceFilter.Group group(int index) {
            String blocked = excluded[index].strip();
            if (blocked.startsWith("#")) blocked = blocked.substring(1);
            String selector = selectors[index].strip();
            Long maximum = main && (marks[index] != null || !selector.isEmpty()) && !maximums[index].isBlank()
                ? nativeAmount(maximums[index], unit) : null;
            return new ResourceFilter.Group(marks[index], selector, blocked, maximum);
        }

        List<ResourceMark> preview(DispatchWorkspace.ChannelKind kind, int index) {
            try {
                var group = group(index);
                return previews.computeIfAbsent(group, key -> ResourceFilterIcons.group(kind, key));
            } catch (IllegalArgumentException incomplete) {
                return marks[index] == null ? List.of() : List.of(marks[index]);
            }
        }

        DispatchWorkspace.Port build() {
            if (mode == null) return null;
            var groups = new ArrayList<ResourceFilter.Group>(ResourceFilter.MAX_GROUPS);
            for (int index = 0; index < ResourceFilter.MAX_GROUPS; index++) groups.add(group(index));
            var filter = new ResourceFilter(groups, legacyIds);
            boolean legacy = original != null && original.configuredFilter().equals(filter);
            long transferAmount = !main ? nativeAmount(amount, unit) : mode == DispatchWorkspace.IoMode.INSERT ? 1
                : amount.isBlank() ? Long.MAX_VALUE : nativeAmount(amount, unit);
            Long insertLimit = main && mode == DispatchWorkspace.IoMode.INSERT && !mainLimit.isBlank()
                ? nativeAmount(mainLimit, unit) : null;
            return new DispatchWorkspace.Port(mode, legacy ? original.mark() : null, transferAmount,
                nativeAmount(retain, unit), Integer.parseInt(priority), unit, card,
                mode == DispatchWorkspace.IoMode.INSERT && !signalLevel.isBlank() ? Integer.valueOf(signalLevel) : null,
                legacy ? original.additional() : filter, mode == DispatchWorkspace.IoMode.INSERT && redstoneDispatch, route, insertLimit,
                mode == DispatchWorkspace.IoMode.EXTRACT ? tagOutput : null);
        }

        boolean matches(DispatchWorkspace.Port saved) {
            try { return Objects.equals(saved, build()); }
            catch (IllegalArgumentException invalid) { return false; }
        }
        boolean untouched() {
            try { return Objects.equals(original, build()); }
            catch (RuntimeException invalid) { return false; }
        }
    }
    private record GhostField(UUID id,ValueType type,Supplier<List<ResourceMark>> preview,Consumer<ResourceMark> setter){}
    public record GhostTarget(net.minecraft.client.renderer.Rect2i area,UUID dispatcher,UUID endpoint,UUID rule,UUID field,long version,ManagementService.Revisions revisions,ValueType type,Consumer<ResourceMark> setter){}
    private String search="",localError="",network="",formTitle="";
    private boolean editable,owner,editingEntry;
    private long mutationCooldown;

    private JsonObject diagnostics=new JsonObject(),resources=new JsonObject(),panelSetup=new JsonObject();
    private final Map<UUID,ManagementSnapshot.Row> endpoints=new LinkedHashMap<>(),variables=new LinkedHashMap<>(),dispatchers=new LinkedHashMap<>();
    private final Map<UUID,JsonObject> deviceDetails=new LinkedHashMap<>();
    private final Map<UUID,Long> knownMembership=new HashMap<>();
    private EntryDraft.Variable variableDraft;
    private EntryDraft.Rule ruleDraft;
    private Supplier<List<FormRow>> form;
    private final Deque<FormState> stack=new ArrayDeque<>();
    private record EditorTile(Component label, String icon, Runnable action, boolean selected) {}
    private final Map<FormRow, List<EditorTile>> editorTiles = new IdentityHashMap<>();
    private Supplier<List<FormRow>> inlineOptions;
    private int inlineAt;
    private String optionSearch = "";
    private FormRow optionSearchRow;
    private final Deque<ExpressionDraft.Node> operandPath = new ArrayDeque<>();
    private String paletteSearch = "";
    private int paletteScroll, paletteTotal;
    private boolean paletteDrag;
    private record PaletteEntry(Component label, String icon, int color, boolean selected, Runnable choose) {}

    private FormRow tiles(List<EditorTile> options) {
        var row = FormRow.note(Component.empty());
        editorTiles.put(row, options);
        return row;
    }

    private EditorTile tile(Component label, String icon, Runnable action, boolean selected) {
        return new EditorTile(label, icon, action, selected);
    }

    private void openInline(Supplier<List<FormRow>> options) {
        inlineAt = Math.max(0, clickedFormRow + 1);
        inlineOptions = options;
        optionSearch = "";
        scroll = Math.max(scroll, inlineAt - 2);
        rebuild();
    }

    private void closeInline() {
        inlineOptions = null;
        optionSearch = "";
        rebuild();
    }

    private void resetInline() {
        inlineOptions = null;
        operandPath.clear();
        paletteSearch = "";
        paletteScroll = 0;
    }

    private int clickedFormRow = -1;
    private List<FormRow> lines=List.of();
    private final List<DeviceIcon> deviceIcons=new ArrayList<>();
    private UUID lastDeviceClick;
    private long lastDeviceClickAt;
    private String panelName = "";
    private JsonObject pendingSfmImport;
    private final long openedAt = Util.getMillis();
    private long nextOpeningRequest = openedAt + 750;
    private boolean openingTimedOut;
    private FormRow portModeRow;

    private record DeviceIcon(DeviceFace face, int x, int y) {}
    private final List<PaintLabel> labels=new ArrayList<>();
    private final List<AbstractWidget> locked=new ArrayList<>();
    private final Map<String,String> fields=new HashMap<>();
    private record FormState(String title, Supplier<List<FormRow>> form, int scroll, int insertion){}
    private record PaintLabel(Component text,int x,int y,int width){}

    /** Called from the Dist.CLIENT mod event before menus can open; also buffers the initial page. */
    public static void installInbox(){
        ManagementClientInbox.install(snapshot->{
            var client=net.minecraft.client.Minecraft.getInstance();
            return client.player!=null&&client.player.containerMenu instanceof DispatcherManagementMenu current
                &&current.containerId==snapshot.containerId()&&current.openData().sessionId().equals(snapshot.sessionId())
                &&(cn.blockforge.zhizi.client.ClientScreens.current(client) instanceof DispatcherManagementScreen screen?screen.model.matches(snapshot):snapshot.requestId()==0);
        },snapshot->{var client=net.minecraft.client.Minecraft.getInstance();if(cn.blockforge.zhizi.client.ClientScreens.current(client) instanceof DispatcherManagementScreen screen&&screen.accepts(snapshot))screen.receive(snapshot);});
    }
    private int panelWidth, panelHeight;

    public DispatcherManagementScreen(DispatcherManagementMenu menu,Inventory inventory,Component title){
        super(menu,inventory,title);model=new DraftEditorModel(menu.containerId,menu.openData().sessionId());
        resumeView = LAST_VIEWS.get(menu.openData().anchor().instanceId());
        if (resumeView != null) rememberDeviceSearch = resumeView.rememberSearch();
    }
    public boolean accepts(ManagementSnapshot snapshot){
        return minecraft!=null&&minecraft.player!=null&&minecraft.player.containerMenu==menu&&snapshot.containerId()==menu.containerId
            &&snapshot.sessionId().equals(menu.openData().sessionId());
    }
    public void receive(ManagementSnapshot snapshot) {
        boolean wasInitialized = model.initialized();
        UUID previousSelection = model.selection();
        ManagementRequest pending = model.pending();
        if (!model.accept(snapshot)) return;

        boolean permissionsChanged = editable != snapshot.canEdit() || owner != snapshot.canOwn();
        editable = snapshot.canEdit();
        owner = snapshot.canOwn();
        if (model.selection() != null) knownMembership.put(model.selection(), snapshot.revisions().membership());
        var operation = ManagementRequest.Operation.valueOf(snapshot.operation());
        boolean newSelection = !Objects.equals(previousSelection, model.selection())
            || operation == ManagementRequest.Operation.SELECT && "OK".equals(snapshot.status());
        if (newSelection) {
            localError = "";
            resetWorkspaceSelection();
            if (resumeView != null && resumeView.dispatcher().equals(model.selection())) search = resumeView.search();
            if (operation != ManagementRequest.Operation.DEVICES && model.selection() != null) {
                scheduleRead(ManagementRequest.Operation.DEVICES, null);
            }
        }

        if (snapshot.details().has("sfmScriptLabels")) {
            var labels = new ArrayList<String>();
            snapshot.details().getAsJsonArray("sfmScriptLabels").forEach(label -> labels.add(label.getAsString()));
            sfmScriptLabels = List.copyOf(labels);
        }

        if (snapshot.status().equals("SFM_TRANSLATION_ERROR")) {
            var details = snapshot.details();
            if (operation == ManagementRequest.Operation.SFM_IMPORT && details.has("issues")) {
                for (var issue : details.getAsJsonArray("issues")) {
                    var row = issue.getAsJsonObject();
                    cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(minecraft.player, tr("sfm.bad_line", "SFM line %s: %s",
                        row.get("line").getAsInt(), row.get("reason").getAsString()), false);
                }
            } else if (details.has("line")) {
                cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(minecraft.player, tr(operation == ManagementRequest.Operation.SFM_IMPORT
                    ? "sfm.bad_line" : "sfm.bad_channel", operation == ManagementRequest.Operation.SFM_IMPORT
                    ? "SFM line %s: %s" : "Channel %s: %s", details.get("line").getAsInt(), details.get("reason").getAsString()), false);
            }
        }
        if (!"OK".equals(snapshot.status())) {
            if (operation == ManagementRequest.Operation.CODE_EXPORT) codeDownload = null;
            if (operation == ManagementRequest.Operation.GET_VARIABLE || operation == ManagementRequest.Operation.GET_RULE) {
                openingEntry = null;
            }
            if (operation == ManagementRequest.Operation.APPLY) recoveryMutation = false;
            if (!wasInitialized || isForeground(operation) || "INVALID_SESSION".equals(snapshot.status())) localError = snapshot.status();
            if (!wasInitialized) rebuildWorkspace();
            updateLocks();
            return;
        }

        var details = snapshot.details();
        boolean matrixChanged = false;
        boolean inspectorChanged = permissionsChanged || newSelection || !wasInitialized;
        try {
            switch (operation) {
                case LOCATE_DEVICE -> {
                    var pos = new BlockPos(details.get("x").getAsInt(), details.get("y").getAsInt(), details.get("z").getAsInt());
                    var dimension = text(details, "dimension");
                    cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(minecraft.player, tr("workspace.located", "Device %s · %s · %s, %s, %s",
                        text(details, "id"), dimension, pos.getX(), pos.getY(), pos.getZ()), false);
                    cn.blockforge.zhizi.client.DeviceHighlight.show(minecraft.level, dimension, pos);
                    onClose();
                    return;
                }
                case SFM_LABELS -> inspectorChanged |= inspectedDevice != null && "Device".equals(formTitle);
                case SFM_IMPORT -> {
                    localError = "";
                    fields.remove("panel-name");
                    if (details.has("sfmWaitingChannels") && details.get("sfmWaitingChannels").getAsInt() > 0)
                        cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(minecraft.player, tr("sfm.waiting_channels",
                            "%s more routes are queued for vacant channels.", details.get("sfmWaitingChannels").getAsInt()), false);
                    if (details.has("sfmPending")) cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(minecraft.player, codeText("staged", "SFM channels reserved. Awaiting %s labels.", details.get("sfmPending").getAsInt()), false);
                    panelName = text(details, "panelName");
                    receiveChannelSettings(details, true);
                    receiveInitialPorts(snapshot, details);
                    refreshPortDraft();
                    matrixChanged = inspectorChanged = true;
                    reads.removeIf(task -> task.operation() == ManagementRequest.Operation.DEVICES
                        || task.operation() == ManagementRequest.Operation.WORKSPACE_PORTS);
                    scheduleRead(ManagementRequest.Operation.DEVICES, null);
                    if (portCatalogRevision != snapshot.revisions().program())
                        scheduleRead(ManagementRequest.Operation.WORKSPACE_PORTS, null);
                }
                case CODE_EXPORT -> {
                    if (codeDownload != null) {
                        try {
                            String code = codeDownload.accept(snapshot);
                            if (code != null) {
                                minecraft.keyboardHandler.setClipboard(code);
                                localError = "";
                                codeDownload = null;
                                cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(minecraft.player, tr("dispatch_code.copied", "Copied Zhizi dispatch code"), true);
                            }
                        } catch (IllegalArgumentException invalid) {
                            codeDownload = null;
                            localError = "INVALID_CODE_PAGE";
                        }
                    }
                }
                case SFM_EXPORT -> {
                    var lines = new ArrayList<String>();
                    for (var line : details.getAsJsonArray("lines")) lines.add(line.getAsString());
                    minecraft.keyboardHandler.setClipboard(String.join("\n", lines));
                    cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(minecraft.player, codeText("copied", "Copied SFM program"), true);
                }
                case GET_VARIABLE, GET_RULE -> receiveEntry(operation, details);
                case DEVICES, VARIABLES, RULES, DISCOVER -> {
                    matrixChanged = receiveCatalog(snapshot, operation, details);
                    inspectorChanged |= switch (operation) {
                        case DEVICES -> matrixChanged && (form == null || inspectedDevice != null
                            || isCatalogPicker());
                        case VARIABLES, RULES -> matrixChanged && (form == null || isCatalogPicker());
                        case DISCOVER -> model.selection() == null && matrixChanged || formTitle.equals("Dispatchers") && matrixChanged;
                        default -> false;
                    };
                }
                case WORKSPACE_PORTS -> {
                    matrixChanged = receivePorts(snapshot, details);
                    inspectorChanged |= matrixChanged && form == null;
                }
                case DIAGNOSTICS -> {
                    boolean changed = !diagnostics.equals(details);
                    diagnostics = details;
                    network = text(details, "network");
                    inspectorChanged |= changed && (formTitle.equals("Connections") || formTitle.equals("Diagnostics"));
                }
                case RESOURCES -> {
                    resources = details;
                    resourceOffset = snapshot.offset();
                    resourceTotal = snapshot.total();
                    inspectorChanged |= formTitle.equals("Resources") || formTitle.equals("Recovery target");
                }
                case APPLY -> {
                    localError = "";
                    receiveEdit(pending);
                    receiveChannelSettings(details, true);
                    receiveInitialPorts(snapshot, details);
                    matrixChanged = true;
                    inspectorChanged |= form == null || formTitle.equals("Management") || "Device".equals(formTitle);
                }
                default -> {}
            }
            if (operation == ManagementRequest.Operation.DEVICES && !catalogPages.containsKey(operation)) restorePage();
        } catch (RuntimeException invalid) {
            openingEntry = null;
            localError = "INVALID_IR";
        }
        if (newSelection || workspaceOpen != (model.selection() != null)) {
            rebuildWorkspace();
        } else {
            if (matrixChanged) rebuildMatrix();
            if (inspectorChanged && !(getFocused() instanceof EditBox) && (!editingEntry || isCatalogPicker())) rebuildInspector();
            else if (inspectorChanged && getFocused() == sfmLabelQuery) rebuildSfmLabels();
            updateLocks();
        }
    }

    private void resetWorkspaceSelection() {
        codeDownload = null;
        portEdits.clear();
        logicEdits.clear();
        directionEdits.clear();
        cellDrafts.clear();
        activeCellDraft = null;
        mainNetwork = new JsonObject();
        sfmScriptLabels = List.of();
        sfmLabelSearch = "";
        sfmScroll = 0;
        endpoints.clear();
        deviceDetails.clear();
        variables.clear();
        ruleRows.clear();
        cachedVariables.clear();
        placements.clear();
        channels.clear();
        ports.clear();
        incomingPorts.clear();
        portDraft = null;
        catalogPages.clear();
        reads.clear();
        diagnostics = new JsonObject();
        resources = new JsonObject();
        network = "";
        programEnabled = false;
        variableDraft = null;
        ruleDraft = null;
        draftPlacement = null;
        inspectedCell = null;
        inspectedDevice = null;
        fields.clear();
        selectedChannel = 1;
        allChannels = true;
        channelsWithCells = Set.of();
        channelPresenceRevision = -1;
        selectedRule = selectedEndpoint = openingEntry = null;
        copiedChannel = null;
        logicCells.clear();
        incomingLogic.clear();
        logicDraft = null;
        initialCatalogRequested = false;
        variableCatalogRevision = ruleCatalogRevision = portCatalogRevision = -1;
        editingEntry = false;
        form = null;
        stack.clear();
        scroll = matrixScroll = channelScroll = pageOffset = 0;
        search = "";
    }

    private boolean isCatalogPicker() {
        return editingEntry && inlineOptions != null;
    }

    private static boolean isForeground(ManagementRequest.Operation operation) {
        return switch (operation) {
            case APPLY, SELECT, GET_VARIABLE, GET_RULE, RESOURCES, SFM_IMPORT, SFM_EXPORT, LOCATE_DEVICE, CODE_EXPORT -> true;
            default -> false;
        };
    }

    private void receiveEntry(ManagementRequest.Operation operation, JsonObject details) {
        if (!details.has("entry")) return;
        if (operation == ManagementRequest.Operation.GET_VARIABLE) {
            var value = commandCodec().variable(details.getAsJsonObject("entry"));
            cachedVariables.put(value.id(), value);
            if (!value.id().equals(openingEntry)) return;
            if (variableDraft == null || !variableDraft.id.equals(value.id()) || !model.dirty()) {
                model.openVariable(value);
                variableDraft = new EntryDraft.Variable(model.variable());
                ruleDraft = null;
                draftPlacement = null;
            }
            openingEntry = null;
            stack.clear();
            show("Variable", this::variableForm, false);
        } else {
            var value = commandCodec().rule(details.getAsJsonObject("entry"));
            if (!value.id().equals(openingEntry)) return;
            if (ruleDraft == null || !ruleDraft.id.equals(value.id()) || !model.dirty()) {
                model.openRule(value);
                ruleDraft = new EntryDraft.Rule(model.rule());
                variableDraft = null;
                draftPlacement = null;
            }
            openingEntry = null;
            stack.clear();
            show("Rule", this::ruleForm, false);
        }
    }

    private boolean receiveChannelSettings(JsonObject details, boolean complete) {
        boolean settingsChanged = false;
        if (details.has("enabled") || details.has("channels")) {
            if (details.has("enabled")) {
                boolean enabled = details.get("enabled").getAsBoolean();
                settingsChanged = programEnabled != enabled;
                programEnabled = enabled;
            }
            if (details.has("channels")) {
                var nextChannels = new HashMap<Integer, DispatchWorkspace.Channel>();
                var occupied = new HashSet<Integer>();
                for (var row : details.getAsJsonArray("channels")) {
                    var channel = row.getAsJsonObject();
                    int id = channel.get("channel").getAsInt();
                    if (channel.has("hasCells") && channel.get("hasCells").getAsBoolean()) occupied.add(id);
                    var kind = text(channel, "kind");
                    var next = new DispatchWorkspace.Channel(text(channel, "name"), channel.get("enabled").getAsBoolean(),
                        kind.isBlank() ? null : DispatchWorkspace.ChannelKind.valueOf(kind),
                        channel.has("orderedOutputs") && channel.get("orderedOutputs").getAsBoolean(),
                        channel.has("interval") ? channel.get("interval").getAsInt() : Program.DEFAULT_INTERVAL_TICKS,
                        channel.has("unit") ? channel.get("unit").getAsLong() : 1);
                    if (complete) nextChannels.put(id, next);
                    else if (!next.equals(new DispatchWorkspace.Channel("", true)) || channels.containsKey(id))
                        nextChannels.put(id, next);
                }
                channelsWithCells = Set.copyOf(occupied);
                channelPresenceRevision = model.revisions().program();
                if (replaceRows(channels, nextChannels)) {
                    ports.entrySet().removeIf(entry -> !supportsPort(entry.getKey(), entry.getValue()));
                    logicCells.keySet().removeIf(cell -> channel(cell.channel()).kind() != DispatchWorkspace.ChannelKind.LOGIC);
                    settingsChanged = true;
                }
            }
        }

        return settingsChanged;
    }

    private boolean receiveCatalog(ManagementSnapshot snapshot, ManagementRequest.Operation operation, JsonObject details) {
        boolean settingsChanged = false;
        if (operation == ManagementRequest.Operation.DISCOVER) {
            settingsChanged = !panelSetup.equals(details);
            panelSetup = details;
        }
        settingsChanged |= receiveChannelSettings(details, operation == ManagementRequest.Operation.DEVICES);

        if (operation == ManagementRequest.Operation.DEVICES && snapshot.offset() == 0) {
            panelName = text(details, "panelName");
            var network = new JsonObject();
            for (String key : List.of("meConnected", "meActive", "meChemical", "meSource", "meMana", "meSfmLabels", "meTransferFailures")) {
                if (details.has(key)) network.add(key, details.get(key));
            }
            settingsChanged |= !mainNetwork.equals(network);
            mainNetwork = network;
        }
        if (operation == ManagementRequest.Operation.DEVICES) settingsChanged |= receiveInitialPorts(snapshot, details);
        if (snapshot.offset() == 0) catalogPages.put(operation, new CatalogPage());
        var page = catalogPages.computeIfAbsent(operation, key -> new CatalogPage());
        if (details.has("cardVariables")) page.cardVariables = details.getAsJsonArray("cardVariables");
        for (var row : snapshot.rows()) page.rows.put(row.id(), row);
        if (details.has("devices")) {
            for (var row : details.getAsJsonArray("devices")) {
                var device = row.getAsJsonObject();
                page.devices.put(UUID.fromString(text(device, "id")), device);
            }
        }
        if (details.has("workspace")) {
            for (var row : details.getAsJsonArray("workspace")) {
                var cell = row.getAsJsonObject();
                var endpoint = text(cell, "endpoint");
                var placement = new DispatchWorkspace.Placement(cell.get("channel").getAsInt(),
                    endpoint.isEmpty() ? null : UUID.fromString(endpoint), endpoint.isEmpty() ? null : text(cell, "face"));
                page.placements.put(UUID.fromString(text(cell, "id")), placement);
            }
        }
        int next = snapshot.offset() + snapshot.rows().size();
        if (!snapshot.rows().isEmpty() && next < snapshot.total()) {
            reads.addFirst(new ReadTask(operation, null, next));
            if (operation == ManagementRequest.Operation.DEVICES && !initialCatalogRequested)
                return replaceRows(endpoints, page.rows) | replaceRows(deviceDetails, page.devices) | settingsChanged;
            return settingsChanged;
        }
        catalogPages.remove(operation);
        if (operation == ManagementRequest.Operation.DEVICES) {
            nextDevicePoll = now() + DEVICE_POLL_MS;
            if (!programmer() && portCatalogRevision != snapshot.revisions().program()) scheduleRead(ManagementRequest.Operation.WORKSPACE_PORTS, null);
            if (programmer()) {
                var visibleVariables = new LinkedHashMap<UUID, ManagementSnapshot.Row>();
                if (page.cardVariables != null) for (var value : page.cardVariables) {
                    var row = value.getAsJsonObject();
                    var id = UUID.fromString(text(row, "id"));
                    visibleVariables.put(id, new ManagementSnapshot.Row(id, id, text(row, "name"), "VARIABLE",
                        text(row, "type"), editable, "", 0, 0, 0));
                }
                settingsChanged |= replaceRows(variables, visibleVariables);
            }
            if (!initialCatalogRequested) {
                initialCatalogRequested = true;
                scheduleRead(ManagementRequest.Operation.DIAGNOSTICS, null);
            }
            return replaceRows(endpoints, page.rows) | replaceRows(deviceDetails, page.devices) | settingsChanged;
        }
        if (operation == ManagementRequest.Operation.DISCOVER) {
            nextDevicePoll = now() + DEVICE_POLL_MS;
            return replaceRows(dispatchers, page.rows) | settingsChanged;
        }
        boolean variable = operation == ManagementRequest.Operation.VARIABLES;
        if (variable) variableCatalogRevision = snapshot.revisions().program();
        else ruleCatalogRevision = snapshot.revisions().program();
        var target = variable ? variables : ruleRows;
        var previousPlacements = new HashMap<>(placements);
        target.keySet().forEach(placements::remove);
        placements.putAll(page.placements);
        return replaceRows(target, page.rows) | settingsChanged | !previousPlacements.equals(placements);
    }

    private static <K, T> boolean replaceRows(Map<K, T> current, Map<K, T> incoming) {
        if (current.equals(incoming)) return false;
        current.clear();
        current.putAll(incoming);
        return true;
    }

    private void receiveEdit(ManagementRequest pending) {
        if (pending == null) return;
        var kind = text(pending.command(), "kind");
        if (programmer() && (kind.equals("put_variable") || kind.equals("put_rule"))) {
            localError = "";
            return;
        }
        switch (kind) {
            case "put_variable", "remove_variable" -> {
                if (model.variable() != null && !model.dirty()) {
                    var v = model.variable();
                    cachedVariables.put(v.id(), v);
                    if (kind.equals("put_variable")) acceptLocalPlacement(v.id(), draftPlacement, variables,
                        v.name(), "VARIABLE", v.type().name());
                }
                scheduleRead(ManagementRequest.Operation.VARIABLES, null);
            }
            case "put_rule", "remove_rule" -> {
                if (model.rule() != null && !model.dirty()) {
                    var r = model.rule();
                    if (kind.equals("put_rule")) acceptLocalPlacement(r.id(), draftPlacement, ruleRows,
                        r.name(), "RULE", r.enabled() ? "ENABLED" : "DISABLED");
                }
                scheduleRead(ManagementRequest.Operation.RULES, null);
            }
            case "workspace_channel", "workspace_channel_interval", "workspace_channel_unit" -> {
                var command = pending.command();
                int id = command.get("channel").getAsInt();
                var saved = new DispatchWorkspace.Channel(text(command, "name"), command.get("enabled").getAsBoolean(), channel(id).kind(), channel(id).orderedOutputs(),
                    command.has("interval") ? command.get("interval").getAsInt() : channel(id).interval(),
                    command.has("unit") ? command.get("unit").getAsLong() : channel(id).unit());
                channels.put(id, saved);
                if (saved.name().equals(fields.get("channel-name:" + id))) fields.remove("channel-name:" + id);
                scheduleRead(ManagementRequest.Operation.RULES, null);
            }
            case "workspace_channel_kind" -> {
                var command = pending.command();
                int id = command.get("channel").getAsInt();
                var resource = DispatchWorkspace.ChannelKind.valueOf(text(command, "resource"));
                if (channel(id).kind() != resource) {
                    ports.keySet().removeIf(cell -> cell.channel() == id);
                    logicCells.keySet().removeIf(cell -> cell.channel() == id);
                    portDraft = null;
                }
                var old = channel(id);
                channels.put(id, new DispatchWorkspace.Channel(text(command, "name"), command.get("enabled").getAsBoolean(), resource,
                    old.kind() == resource && old.orderedOutputs(), old.interval(), old.kind() == resource ? old.unit() : 1));
                scheduleRead(ManagementRequest.Operation.RULES, null);
                scheduleRead(ManagementRequest.Operation.WORKSPACE_PORTS, null);
            }
            case "sfm_clear" -> {
                sfmScriptLabels = List.of();
                sfmScroll = 0;
                scheduleRead(ManagementRequest.Operation.DEVICES, null);
                scheduleRead(ManagementRequest.Operation.WORKSPACE_PORTS, null);
            }
            case "sfm_label", "sfm_icon" -> {
                scheduleRead(ManagementRequest.Operation.DEVICES, null);
                rebuildSfmLabels();
            }
            case "workspace_device" -> {
                var directions = (EditCommand.SetDeviceDirections) commandCodec().decode(pending.command());
                var details = deviceDetails.get(directions.endpointId());
                if (details != null) {
                    details.addProperty("defaultFace", directions.defaultFace());
                    var extra = new JsonArray();
                    directions.addedFaces().forEach(extra::add);
                    details.add("addedFaces", extra);
                }
                scheduleRead(ManagementRequest.Operation.DEVICES, null);
            }
            case "workspace_delete" -> {
                int channel = pending.command().get("channel").getAsInt();
                channels.remove(channel);
                ports.keySet().removeIf(cell -> cell.channel() == channel);
                logicCells.keySet().removeIf(cell -> cell.channel() == channel);
                placements.values().removeIf(cell -> cell.channel() == channel);
                portEdits.keySet().removeIf(cell -> cell.channel() == channel);
                scheduleRead(ManagementRequest.Operation.DEVICES, null);
            }
            case "workspace_copy" -> {
                int source = pending.command().get("source").getAsInt();
                int destination = pending.command().get("destination").getAsInt();
                channels.put(destination, channel(source));
                var copied = new HashMap<DispatchWorkspace.Placement, DispatchWorkspace.Port>();
                ports.forEach((cell, value) -> {
                    if (cell.channel() == source) copied.put(new DispatchWorkspace.Placement(destination, cell.endpointId(), cell.face()), value);
                });
                ports.putAll(copied);
                copiedRevision = model.revisions().program();
                scheduleRead(ManagementRequest.Operation.DEVICES, null);
                scheduleRead(ManagementRequest.Operation.WORKSPACE_PORTS, null);
            }
            case "upgrade_open" -> {
                var command = (EditCommand.OpenBreakUpgrades) commandCodec().decode(pending.command());
                menu.showClientUpgrades(inspectedCell != null && inspectedCell.placement().equals(command.cell()));
            }
            case "workspace_logic" -> {
                var change = (EditCommand.SetWorkspaceLogic) commandCodec().decode(pending.command());
                if (change.setting() == null) logicCells.remove(change.cell());
                else logicCells.put(change.cell(), change.setting());
                menu.showClientUpgrades(inspectedCell != null && inspectedCell.placement().equals(change.cell())
                    && change.setting() instanceof LogicChannel.Trigger trigger && trigger.action() == LogicChannel.Action.BREAK);
                scheduleRead(ManagementRequest.Operation.WORKSPACE_PORTS, null);
            }
            case "workspace_fill" -> scheduleRead(ManagementRequest.Operation.WORKSPACE_PORTS, null);
            case "workspace_port" -> {
                var command = pending.command();
                var cell = parsePlacement(command.getAsJsonObject("cell"));
                var saved = command.get("port").isJsonNull() ? null : commandCodec().decodePort(command.getAsJsonObject("port"));
                if (saved == null) ports.remove(cell);
                else ports.put(cell, saved);
                var newer = portEdits.get(cell);
                if (newer != null) portEdits.put(cell, new PortEdit(saved, newer.after(), newer.due()));
                if (newer == null && inspectedCell != null && inspectedCell.placement().equals(cell)
                    && (portDraft == null || portDraft.matches(saved))) {
                    if (portDraft == null) portDraft = new PortDraft(saved, channel(cell.channel()).unit(),
                        DispatchWorkspace.MAIN_NETWORK.equals(cell.face()));
                    else portDraft.original = saved;
                }
                scheduleRead(ManagementRequest.Operation.WORKSPACE_PORTS, null);
            }
            case "enabled" -> {
                programEnabled = pending.command().get("value").getAsBoolean();
                scheduleRead(ManagementRequest.Operation.RULES, null);
            }
            default -> scheduleRead(ManagementRequest.Operation.DEVICES, null);
        }
        if (recoveryMutation) {
            recoveryMutation = false;
            queue(ManagementRequest.Operation.RESOURCES, null, 180);
        }
    }

    private static DispatchWorkspace.Placement parsePlacement(JsonObject cell) {
        String endpoint = text(cell, "endpoint");
        return new DispatchWorkspace.Placement(cell.get("channel").getAsInt(),
            endpoint.isEmpty() ? null : UUID.fromString(endpoint), endpoint.isEmpty() ? null : text(cell, "face"));
    }

    private void refreshPortDraft() {
        if (inspectedCell == null) return;
        var saved = portFor(inspectedCell);
        if (portDraft == null || portDraft.untouched() && !Objects.equals(portDraft.original, saved))
            portDraft = new PortDraft(saved, channel(inspectedCell.channel()).unit(), isMainNetwork(inspectedCell.device()));
    }

    private boolean supportsPort(DispatchWorkspace.Placement cell, DispatchWorkspace.Port port) {
        var kind = channel(cell.channel()).kind();
        return kind != null && port.supports(kind);
    }

    private boolean receiveInitialPorts(ManagementSnapshot snapshot, JsonObject details) {
        if (!details.has("initialPorts")) return false;
        var complete = details.get("initialPortsComplete").getAsBoolean();
        if (complete) {
            ports.clear();
            logicCells.clear();
        }
        for (var entry : details.getAsJsonArray("initialPorts")) {
            var row = entry.getAsJsonObject();
            var cell = parsePlacement(row);
            if (row.has("logic")) {
                if (channel(cell.channel()).kind() == DispatchWorkspace.ChannelKind.LOGIC)
                    logicCells.put(cell, commandCodec().decodeLogic(row.getAsJsonObject("logic")));
            } else {
                var port = commandCodec().decodePort(row.getAsJsonObject("port"));
                if (supportsPort(cell, port)) ports.put(cell, port);
            }
        }
        if (complete) portCatalogRevision = snapshot.revisions().program();
        refreshPortDraft();
        if (logicDraft == null && inspectedCell != null) loadLogicDraft(inspectedCell);
        return true;
    }

    private boolean receivePorts(ManagementSnapshot snapshot, JsonObject details) {
        receiveChannelSettings(details, true);
        long revision = snapshot.revisions().program();
        if (snapshot.offset() != 0 && incomingPortRevision != revision) {
            reads.addFirst(new ReadTask(ManagementRequest.Operation.WORKSPACE_PORTS, null, 0));
            return false;
        }
        if (snapshot.offset() == 0) {
            incomingPortRevision = revision;
            incomingPorts.clear();
            incomingLogic.clear();
        }
        for (var entry : details.getAsJsonArray("ports")) {
            var row = entry.getAsJsonObject();
            if (row.has("logic")) incomingLogic.put(parsePlacement(row), commandCodec().decodeLogic(row.getAsJsonObject("logic")));
            else incomingPorts.put(parsePlacement(row), commandCodec().decodePort(row.getAsJsonObject("port")));
        }
        int next = snapshot.offset() + details.get("count").getAsInt();
        if (next > snapshot.offset() && next < snapshot.total()) {
            reads.addFirst(new ReadTask(ManagementRequest.Operation.WORKSPACE_PORTS, null, next));
            ports.putAll(incomingPorts);
            logicCells.putAll(incomingLogic);
            refreshPortDraft();
            if (logicDraft == null && inspectedCell != null) loadLogicDraft(inspectedCell);
            return true;
        }
        portCatalogRevision = snapshot.revisions().program();
        boolean logicChanged = replaceRows(logicCells, incomingLogic);
        boolean portsChanged = replaceRows(ports, incomingPorts);
        if (!logicChanged && !portsChanged) return false;
        if (logicDraft == null && inspectedCell != null) loadLogicDraft(inspectedCell);
        refreshPortDraft();
        return true;
    }

    private void acceptLocalPlacement(UUID id, DispatchWorkspace.Placement placement,
                                      Map<UUID, ManagementSnapshot.Row> target, String name, String kind, String state) {
        if (placement != null) placements.put(id, placement);
        target.put(id, new ManagementSnapshot.Row(id, id, name, kind, state, editable, "", 0, 0, 0));
    }

    private ManagementCommandCodec commandCodec(){
        if(codec==null){keys=new AeKeyJsonCodec(minecraft.level.registryAccess());codec=new ManagementCommandCodec(new JsonProgramCodec(keys));}return codec;
    }
    private Object key(ValueType type,String id){commandCodec();var value=new JsonObject();value.addProperty("id",id);return keys.decode(type,value);}
    private long now(){return Util.getMillis();}
    private void queue(ManagementRequest.Operation operation,UUID target,long delay){queued=operation;queuedTarget=target;due=now()+delay;}
    private void send(ManagementRequest.Operation operation, UUID target, JsonObject command) {
        try {
            if (operation == ManagementRequest.Operation.DEVICES && !programmer()
                && portCatalogRevision != model.revisions().program()) command.addProperty("initialPorts", true);
            var request = model.request(operation, target, pageOffset, "", command, now());
            ZhiziPayloads.request(request);
            updateLocks();
        } catch (RuntimeException invalid) {
            if (isForeground(operation)) localError = code(invalid);
        }
    }

    private void apply(EditCommand command) {
        if (!writable()) return;
        if (model.waiting() || now() < mutationCooldown) {
            deferredEdit = command;
            updateLocks();
            return;
        }
        sendEdit(command);
    }

    private void sendEdit(EditCommand command) {
        try {
            send(ManagementRequest.Operation.APPLY, null, commandCodec().encodeCommand(command));
            if (model.waiting()) mutationCooldown = now() + 120;
        } catch (RuntimeException invalid) {
            localError = code(invalid);
        }
    }

    @Override protected void init() {
        double guiScale = minecraft.getWindow().getGuiScale();
        double preferredScale = Math.max(1, 2 / guiScale);
        int sideMargin = Math.clamp(width / 12, 12, 60);
        if (net.neoforged.fml.ModList.get().isLoaded("jei")) sideMargin = Math.max(sideMargin, Math.min(52, width / 6));
        int usableWidth = Math.max(1, width - 2 * sideMargin);
        int usableHeight = Math.max(1, height - 2);
        int fullWidth = programmer() ? DispatcherManagementMenu.PROGRAMMER_WIDTH : DispatcherManagementMenu.DISPATCH_WIDTH;
        compactWidth = (fullWidth + (hasSfmSidebar() ? SFM_SIDE_WIDTH : 0)) * preferredScale > usableWidth;
        compactHeight = (DispatcherManagementMenu.SCREEN_HEIGHT + FRAME_BORDER) * preferredScale > usableHeight;
        panelWidth = compactWidth ? cardAreaX() + 83 : fullWidth;
        panelHeight = compactHeight ? 246 : DispatcherManagementMenu.SCREEN_HEIGHT;
        panelScale = Math.min(preferredScale, Math.min(usableWidth / (double) (panelWidth + sfmSideWidth() + 2 * FRAME_BORDER),
            usableHeight / (double) (panelHeight + FRAME_BORDER)));
        double pixelScale = Math.floor(panelScale * guiScale);
        if (pixelScale >= 2 && pixelScale >= panelScale * guiScale * 0.90) panelScale = pixelScale / guiScale;
        super.init();
        leftPos = (width - panelWidth + sfmSideWidth()) / 2;
        topPos = (height - panelHeight + FRAME_BORDER) / 2;
        layoutSlots();
        if (!allChannels) {
            if (selectedChannel <= channelScroll) channelScroll = selectedChannel - 1;
            if (selectedChannel > channelScroll + visibleChannels()) channelScroll = selectedChannel - visibleChannels();
        }
        rebuildWorkspace();
        var buffered = ManagementClientInbox.latest();
        if (buffered != null && accepts(buffered)) receive(buffered);
    }

    private void layoutSlots() {
        int inventoryX = (panelWidth - 9 * 18 - sfmSideWidth()) / 2;
        int inventoryY = compactHeight ? 167 : 244;
        for (int index = 0; index < DispatcherManagementMenu.FIRST_CARD; index++) {
            int rowY = index < 27 ? index / 9 * 18 : 58;
            moveSlot(index, inventoryX + index % 9 * 18, inventoryY + rowY);
        }
        if (programmer()) {
            moveSlot(DispatcherManagementMenu.FIRST_CARD, compactWidth ? 180 : DispatcherManagementMenu.PAPER_X,
                DispatcherManagementMenu.PROGRAM_SLOT_Y);
            moveSlot(DispatcherManagementMenu.FIRST_CARD + 1, compactWidth ? 157 : DispatcherManagementMenu.READ_X,
                DispatcherManagementMenu.PROGRAM_SLOT_Y);
        }
        for (int index = 0; index < DispatcherManagementMenu.STORAGE_SIZE; index++) {
            moveSlot(menu.firstStorageSlot() + index, cardAreaX() + index % 4 * 18, cardAreaY() + index / 4 * 18);
        }
        if (!programmer()) {
            for (int index = 0; index < 3; index++) moveSlot(menu.firstUpgradeSlot() + index, cardAreaX() + index * 18, upgradeY());
            if (hasSfmSidebar()) moveSlot(menu.labelGunSlot(), gunX(), DispatcherManagementMenu.LABEL_GUN_Y);
        }
    }

    private void moveSlot(int index, int x, int y) {
        var position = (SlotPositionAccessor) menu.slots.get(index);
        position.zhizi$setX(x);
        position.zhizi$setY(y);
    }

    @Override protected void containerTick() {
        long now = now();
        if (programmer()) readProgrammingCard();
        if (model.timeout(now)) {
            codeDownload = null;
            openingEntry = null;
            localError = "RESPONSE_TIMEOUT";
            updateLocks();
        }
        if (closeAfterPortEdits && (!editable || "INVALID_SESSION".equals(model.status())
            || directionEdits.isEmpty() && !directionRequestPending() && portEdits.isEmpty() && !portRequestPending(null)
                && logicEdits.isEmpty() && !logicRequestPending())) {
            super.onClose();
            return;
        }
        if (!model.initialized()) {
            if (now - openedAt >= 10_000 && !openingTimedOut) {
                openingTimedOut = true;
                rebuildInspector();
            }
            if (now >= nextOpeningRequest) {
                nextOpeningRequest = now + (openingTimedOut ? 3_000 : 1_000);
                var data = menu.openData();
                ZhiziPayloads.request(new ManagementRequest(menu.containerId, data.sessionId(), 0, null,
                    ManagementRequest.Operation.DISCOVER, model.revisions(), 0, 32, "", null, new JsonObject()));
            }
            return;
        }
        if (model.waiting() || "INVALID_SESSION".equals(model.status())) return;
        if (deferredSelection != null) {
            var target = deferredSelection;
            deferredSelection = null;
            send(ManagementRequest.Operation.SELECT, target, new JsonObject());
            return;
        }
        if (now < mutationCooldown) return;
        if (deferredEdit != null) {
            var command = deferredEdit;
            deferredEdit = null;
            if (editable) sendEdit(command);
            updateLocks();
            return;
        }
        if (!logicEdits.isEmpty() && editable) {
            var iterator = logicEdits.entrySet().iterator();
            var edit = iterator.next();
            if (closeAfterPortEdits || codeDownload != null || now >= edit.getValue().due()) {
                iterator.remove();
                if (!Objects.equals(logicCells.get(edit.getKey()), edit.getValue().setting()))
                    sendEdit(new EditCommand.SetWorkspaceLogic(edit.getKey(), edit.getValue().setting()));
                return;
            }
        }
        if (!directionEdits.isEmpty() && editable) {
            var edit = directionEdits.pollFirstEntry().getValue();
            sendEdit(edit);
            return;
        }
        if (!portEdits.isEmpty() && editable) {
            var iterator = portEdits.entrySet().iterator();
            var next = iterator.next();
            var placement = next.getKey();
            var edit = next.getValue();
            if (closeAfterPortEdits || codeDownload != null || now >= edit.due()) {
                iterator.remove();
                if (Objects.equals(ports.get(placement), edit.before())) {
                    sendEdit(new EditCommand.SetWorkspacePort(placement, edit.after()));
                } else {
                    localError = "STALE_DRAFT";
                }
                return;
            }
        }
        if (pendingSfmImport != null) {
            var command = pendingSfmImport;
            pendingSfmImport = null;
            pageOffset = 0;
            if (editable && !closeAfterPortEdits) send(ManagementRequest.Operation.SFM_IMPORT, null, command);
            if (model.waiting()) mutationCooldown = now + 120;
            return;
        }
        if (codeDownload != null && !closeAfterPortEdits) {
            var operation = ManagementRequest.Operation.CODE_EXPORT;
            if (model.canRead(operation, codeDownload.offset(), now)) {
                pageOffset = codeDownload.offset();
                send(operation, codeDownload.id(), new JsonObject());
                if (!model.waiting()) codeDownload = null;
            }
            return;
        }
        if (queued != null && now >= due && model.canRead(now)) {
            var operation = queued;
            var target = queuedTarget;
            queued = null;
            send(operation, target, new JsonObject());
        } else if (queued == null && !reads.isEmpty()) {
            var nextPage = reads.getFirst();
            if (!model.canRead(nextPage.operation(), nextPage.offset(), now)) return;
            var next = reads.removeFirst();
            pageOffset = next.offset();
            send(next.operation(), next.target(), new JsonObject());
        } else if (queued == null && now >= nextDevicePoll && model.canRead(now)) {
            pageOffset = 0;
            nextDevicePoll = now + DEVICE_POLL_MS;
            send(model.selection() == null ? ManagementRequest.Operation.DISCOVER : ManagementRequest.Operation.DEVICES,
                null, new JsonObject());
        }
    }

    private void scheduleRead(ManagementRequest.Operation operation, UUID target) {
        var task = new ReadTask(operation, target, 0);
        if (!reads.contains(task)) reads.addLast(task);
    }

    private boolean mutationBusy() {
        var pending = model.pending();
        return pendingSfmImport != null || deferredSelection != null || deferredEdit != null || pending != null && (pending.mutation() || pending.operation() == ManagementRequest.Operation.SELECT);
    }

    private boolean draftForm(String title){return (ruleDraft!=null||variableDraft!=null)&&(Set.of("New rule", "Rule", "Variable").contains(title));}
    private void show(String title,Supplier<List<FormRow>> builder,boolean push){
        if (!push) resetInline();
        if (push) {
            int insertion = clickedFormRow < 0 ? -1 : clickedFormRow + 1;
            stack.push(new FormState(formTitle, form, scroll, insertion));
            scroll = insertion < 0 ? 0 : Math.max(0, insertion - 2);
        } else {
            scroll = 0;
        }
        formTitle = title;
        form = builder;
        editingEntry = draftForm(title);
        rebuild();
    }
    private void back(){
        if (inlineOptions != null) { closeInline(); return; }
        resetInline();
        if(stack.isEmpty()){if (programmer() && workspaceOpen) newEntry(true); else selectInspector();}
        else{var last=stack.pop();formTitle=last.title();form=last.form();editingEntry=draftForm(formTitle);scroll=last.scroll();rebuild();}
    }
    private void rebuildWorkspace() {
        if (font == null) return;
        clearWidgets();
        sfmLabelRows.clear();
        sfmLabelQuery = null;
        addSfmLabel = resetSfmIcon = null;
        matrixWidgets.clear();
        inspectorWidgets.clear();
        logicWidgets.clear();
        copyChannelButton = pasteChannelButton = null;
        workspaceOpen = model.selection() != null;
        if (workspaceOpen && !programmer()) {
            setupSfmSidebar();
            if (compactWidth && hasSfmSidebar()) {
                Component caption = showSfmSidebar ? tr("workspace.devices_title", "Devices")
                    : tr("sfm.labels", "SFM labels");
                button(Component.literal(showSfmSidebar ? "▦" : "#"), leftPos + 73, topPos + 5, 16, 16, () -> {
                    showSfmSidebar = !showSfmSidebar;
                    rebuildWorkspace();
                }).setTooltip(Tooltip.create(caption));
            }
            var searchMemory = new PanelButton(leftPos + (compactWidth ? 8 : 74), topPos + (compactWidth ? 23 : 5),
                18, 16, deviceSearchMemoryIcon(), widget -> {
                rememberDeviceSearch = !rememberDeviceSearch;
                widget.setMessage(deviceSearchMemoryIcon());
                widget.setTooltip(Tooltip.create(deviceSearchMemoryTooltip()));
            });
            searchMemory.setTooltip(Tooltip.create(deviceSearchMemoryTooltip()));
            addRenderableWidget(searchMemory);
            var searchBox = new EditBox(font, leftPos + (compactWidth ? 28 : 74), topPos + 23,
                66, 16, tr("workspace.device_search", "Find devices"));
            searchBox.setHint(tr("workspace.device_search", "Find devices"));
            searchBox.setMaxLength(128);
            searchBox.setValue(search);
            searchBox.setResponder(value -> {
                search = value;
                matrixScroll = 0;
                rebuildMatrix();
            });
            addRenderableWidget(searchBox);
            var copyCaption = tr("workspace.copy_channel", "Copy");
            copyChannelButton = button(compactWidth ? Component.literal("⇥") : copyCaption,
                leftPos + (compactWidth ? 96 : 143), topPos + 23, compactWidth ? 16 : 33, 16, () -> {
                copiedChannel = selectedChannel;
                copiedRevision = model.revisions().program();
                updateLocks();
            });
            if (compactWidth) copyChannelButton.setTooltip(Tooltip.create(copyCaption));
            pasteChannelButton = button(compactWidth ? Component.literal("⇤") : tr("workspace.paste_channel", "Paste"),
                leftPos + (compactWidth ? 114 : 178), topPos + 23, compactWidth ? 16 : 34, 16,
                () -> apply(new EditCommand.CopyWorkspaceChannel(copiedChannel, selectedChannel)));
            pasteChannelButton.setTooltip(Tooltip.create(tr("workspace.paste_hint", "Paste into an entirely empty channel.")));
            var copyCode = button(Component.literal("⇧"), leftPos + gunX() - 21, topPos + 5, 18, 16,
                () -> { if (model.selection() != null && codeDownload == null)
                    codeDownload = new cn.blockforge.zhizi.management.DispatchCode.Download(); });
            copyCode.setTooltip(Tooltip.create(hasSfm() ? tr("dispatch_code.export", "Copy Zhizi dispatch code")
                : tr("aezz.copy_configuration", "Copy AEZZ configuration (JSON)")));
            if (cn.blockforge.zhizi.compat.sfm.SfmLabels.available()) {
                var readCode = button(Component.literal("⇩"), leftPos + gunX() - 41, topPos + 5, 18, 16, this::readSfmClipboard);
                readCode.active = editable;
                readCode.setTooltip(Tooltip.create(codeText("import", "Import SFM code from clipboard")));
                var clearSfm = button(Component.literal("×"), leftPos + gunX() + (cn.blockforge.zhizi.compat.sfm.SfmLabels.labelGunAvailable() ? 20 : 0), topPos + 5,
                    18, 16, () -> { if (writable()) deletion = Deletion.SFM; });
                clearSfm.active = editable;
                clearSfm.setTooltip(Tooltip.create(codeText("clear", "Delete SFM data")));
            }
            button(tr("form.management", "Management"), leftPos + panelWidth - 75, topPos + 5, 67, 16, this::managementForm);
        }
        if (workspaceOpen && programmer()) {
            button(tr("form.dispatchers", "Dispatchers"), leftPos + editorEnd() - 72, topPos + 6, 65, 16, this::dispatcherPicker);
            if (form == null) {
                var saved = restoreProgrammerPage ? LAST_PROGRAMMER_VIEWS.get(menu.openData().anchor().instanceId()) : null;
                restoreProgrammerPage = false;
                newEntry(saved == null || saved.variable());
                if (saved != null) {
                    paletteSearch = saved.query();
                    paletteScroll = saved.paletteRow();
                    scroll = saved.editorRow();
                }
            }
        }
        rebuildMatrix();
        rebuildInspector();
    }

    private Component deviceSearchMemoryIcon() {
        return Component.literal(rememberDeviceSearch ? "▣" : "□");
    }

    private Component deviceSearchMemoryTooltip() {
        return rememberDeviceSearch
            ? tr("workspace.device_search_remember", "Remember device search when reopening this panel")
            : tr("workspace.device_search_clear", "Clear device search when closing this panel");
    }

    private static Component codeText(String key, String fallback, Object... args) {
        return hasSfm() ? tr("sfm." + key, fallback, args)
            : tr("aezz." + key, fallback.replace("SFM", "AEZZ"), args);
    }

    private void readSfmClipboard() {
        if (!editable || pendingSfmImport != null) return;
        String code = minecraft.keyboardHandler.getClipboard();
        if (code.isBlank()) {
            cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(minecraft.player, codeText("clipboard_empty", "The clipboard has no SFM script."), false);
            return;
        }
        if (code.length() > 10_000) throw new IllegalArgumentException("BYTE_LIMIT");
        var lines = new JsonArray();
        code.lines().forEach(lines::add);
        var json = new JsonObject();
        json.add("lines", lines);
        pendingSfmImport = json;
        updateLocks();
    }

    private void dispatcherPicker() {
        scheduleRead(ManagementRequest.Operation.DISCOVER, null);
        show("Dispatchers", () -> dispatchers.values().stream()
            .map(row -> FormRow.button(Component.literal(row.name()), () -> select(row.id()), true)).toList(), true);
    }

    private void rebuild() {
        rebuildInspector();
    }

    private int inspectorX() {
        return leftPos + (programmer() ? EDITOR_X : ioX());
    }

    private int inspectorWidth() {
        return programmer() ? editorEnd() - EDITOR_X - 8 : IO_WIDTH;
    }

    private void rebuildInspector() {
        if (font == null) return;
        rebuildSfmLabels();
        if (inspectorWidgets.contains(getFocused()) || logicWidgets.contains(getFocused())) setFocused(null);
        inspectorWidgets.forEach(this::removeWidget);
        inspectorWidgets.clear();
        labels.clear();
        locked.clear();
        ghostRows.clear();
        sectionRows.clear();
        editorTiles.clear();
        optionSearchRow = null;
        ghosts.clear();
        ghostRevision++;

        int x = inspectorX();
        int width = inspectorWidth();
        label(form == null ? inspectorTitle() : formTitle(), x + 2, topPos + 28, width - 4);
        if (editingEntry && !programmer()) {
            label(inspectorTitle(), leftPos + ioX() + 2, topPos + 28, IO_WIDTH - 6);
            renderInspectorRows(pageForm(), leftPos + ioX(), IO_WIDTH, 0, false);
        }
        lines = inspectorRows();
        scroll = Math.clamp(scroll, 0, Math.max(0, lines.size() - visibleInspectorRows()));
        renderInspectorRows(lines, x, width, scroll, editingEntry);

        int footerY = topPos + footerY();
        if (form != null && programmer()) {
            inspectorButton(tr("back", "Back"), x, footerY, 43, 17, this::back);
        }
        if (editingEntry) {
            var submit = inspectorButton(tr("programmer.encode", "Encode card"), x + 43, footerY, width - 65, 17, this::submit);
            submit.active = editable;
            if (editable) locked.add(submit);
            var cancel = inspectorButton(Component.literal("×"), x + width - 21, footerY, 16, 17, this::cancelDraft);
            cancel.setTooltip(Tooltip.create(tr("cancel", "Cancel draft")));
        }
        if (!programmer() && workspaceOpen && form == null && (inspectedCell == null || inspectedCell.device() == null)) {
            int paletteRow = 4 - scroll;
            if (paletteRow >= 0 && paletteRow < visibleInspectorRows()) channelIcons(x, topPos + INSPECTOR_TOP + paletteRow * INSPECTOR_ROW);
        }
        if (!programmer() && form == null && inspectedCell != null && inspectedCell.device() != null) {
            if (channel(inspectedCell.channel()).kind() != DispatchWorkspace.ChannelKind.LOGIC && portDraft != null && portDraft.mode != null) {
                var cardSlot = new MatrixButton(x, topPos + footerY() + 2, 18, 18, tr("cards.bind", "Dispatch card"), () -> {}, false, 0);
                cardSlot.iconOnly = true;
                cardSlot.setTooltip(Tooltip.create(tr("cards.bind_hint", "Drag a card from storage here. Right-click to clear.")));
                inspectorWidgets.add(addRenderableWidget(cardSlot));
                label(tr("cards.bind", "Dispatch card"), x + 22, topPos + footerY() + 7, width - 24);
            }
        }
        if ("Device".equals(formTitle) && inspectedDevice != null && form != null) directionIcons(inspectedDevice);
        if (!programmer() && workspaceOpen && form == null && (inspectedCell == null || inspectedCell.device() == null)) {
            var remove = inspectorButton(Component.literal("×"), x + width - 19, topPos + 24, 15, 15, () -> {
                deletion = Deletion.CHANNEL;
                setFocused(null);
            });
            remove.active = editable && channelConfigured(selectedChannel);
            remove.setTooltip(Tooltip.create(tr("workspace.delete_channel", "Delete channel")));
        }
        rebuildLogicArea();
        updateLocks();
    }

    private void renderInspectorRows(List<FormRow> rows, int x, int width, int offset, boolean logic) {
        for (int i = offset; i < Math.min(rows.size(), offset + visibleInspectorRows()); i++) {
            var line = rows.get(i);
            int rowY = topPos + INSPECTOR_TOP + (i - offset) * INSPECTOR_ROW;
            if (line == portModeRow) {
                portIcons(x, rowY);
                continue;
            }
            if (editorTiles.containsKey(line)) {
                var options = editorTiles.get(line);
                int row = i;
                int pitch = (width - 9) / Math.max(1, options.size());
                int tileWidth = Math.min(28, pitch - 1);
                for (int column = 0; column < options.size(); column++) {
                    var option = options.get(column);
                    int left = x + column * pitch;
                    var button = new MatrixButton(left, rowY, tileWidth, 16, option.label(),
                        () -> {
                            clickedFormRow = row;
                            try { option.action().run(); }
                            finally { clickedFormRow = -1; }
                        }, option.selected(), 0);
                    button.glyph = option.icon();
                    button.setTooltip(Tooltip.create(option.label()));
                    button.active = option.action() != null && editable;
                    inspectorWidgets.add(addRenderableWidget(button));
                    if (button.active) locked.add(button);
                }
            } else if (line.setter() != null) {
                int labelWidth = Math.min(92, width * 5 / 11);
                label(line.label(), x + 3, rowY + 4, labelWidth - 5);
                var box = new EditBox(font, x + labelWidth, rowY, width - labelWidth - 9, 16, line.label());
                box.setMaxLength(line.maxLength());
                box.setValue(line.value().get());
                box.setResponder(value -> safe(() -> {
                    line.setter().accept(value);
                    if (logic && line != optionSearchRow) dirty();
                    if (line == optionSearchRow) {
                        int cursor = box.getCursorPosition();
                        rebuild();
                        inspectorWidgets.stream().filter(widget -> widget instanceof EditBox && widget.getY() == rowY && widget.getX() >= x)
                            .map(EditBox.class::cast).findFirst().ifPresent(next -> {
                                setFocused(next);
                                next.setCursorPosition(cursor);
                            });
                    }
                }));
                box.setEditable(line.enabled());
                inspectorWidgets.add(addRenderableWidget(box));
                if (line.enabled()) locked.add(box);
            } else if (ghostRows.containsKey(line)) {
                var field = ghostRows.get(line);
                var slot = new MatrixButton(x + 2, rowY - 1, 19, 19, Component.empty(), () -> {}, false, 0xFF565965);
                slot.setTooltip(Tooltip.create(line.label()));
                inspectorWidgets.add(addRenderableWidget(slot));
                ghosts.add(new GhostTarget(new net.minecraft.client.renderer.Rect2i(x + 2, rowY - 1, 19, 19),
                    model.selection(), selectedEndpoint, selectedRule, field.id(), ghostRevision, model.revisions(),
                    field.type(), field.setter()));
            } else if (line.action() != null) {
                int row = i;
                Runnable action = () -> {
                    clickedFormRow = row;
                    try { line.action().run(); }
                    finally { clickedFormRow = -1; }
                };
                AbstractWidget control;
                if (logic) {
                    var tile = new MatrixButton(x, rowY, width - 8, 16, line.label(), action, false, 0);
                    tile.glyph = font.plainSubstrByWidth(line.label().getString(), tile.getWidth() - 6);
                    inspectorWidgets.add(addRenderableWidget(tile));
                    control = tile;
                } else {
                    control = inspectorButton(line.label(), x, rowY, width - 8, 16, action);
                }
                control.active = line.enabled();
                control.setTooltip(Tooltip.create(line.label()));
                if (line.enabled()) locked.add(control);
            } else {
                if (sectionRows.contains(line)) {
                    var separator = new MatrixButton(x, rowY + 1, width - 8, 14, line.label(), () -> {}, false, 0xFF707480);
                    separator.solid = true;
                    separator.sectionBorder = true;
                    separator.active = false;
                    separator.glyph = font.plainSubstrByWidth(line.label().getString(), width - 15);
                    inspectorWidgets.add(addRenderableWidget(separator));
                } else label(line.label(), x + 3, rowY + 4, width - 13);
            }
        }
    }

    private List<FormRow> inspectorRows() {
        var rows = new ArrayList<FormRow>();
        int insertion = 0;
        for (var states = stack.descendingIterator(); states.hasNext();) {
            var state = states.next();
            if (insertion >= 0) {
                rows.addAll(Math.min(insertion, rows.size()), state.form() == null ? pageForm() : state.form().get());
            } else {
                rows.clear();
                rows.addAll(state.form() == null ? pageForm() : state.form().get());
            }
            insertion = state.insertion();
        }
        var current = form == null ? pageForm() : form.get();
        if (inlineOptions != null && stack.isEmpty()) {
            var layout = new ArrayList<>(current);
            layout.addAll(Math.min(inlineAt, layout.size()), inlineOptions.get());
            return layout;
        }
        if (insertion < 0) return current;
        rows.addAll(Math.min(insertion, rows.size()), current);
        return rows;
    }

    private Button inspectorButton(Component caption, int x, int y, int width, int height, Runnable action) {
        var result = button(caption, x, y, width, height, action);
        inspectorWidgets.add(result);
        result.setTooltip(Tooltip.create(caption));
        return result;
    }

    private void rebuildMatrix() {
        if (font == null) return;
        if (matrixWidgets.contains(getFocused())) setFocused(null);
        matrixWidgets.forEach(this::removeWidget);
        matrixWidgets.clear();
        deviceIcons.clear();
        if (!matrixVisible()) return;

        channelScroll = Math.clamp(channelScroll, 0, DispatchWorkspace.CHANNEL_COUNT - visibleChannels());
        int firstColumn = leftPos + 32;
        int headerY = topPos + MATRIX_HEADER;
        var overview = matrixButton(tr("workspace.all_channels", "All channels"), leftPos + 8, headerY, 21, 18,
            this::showAllChannels, allChannels, 0xFF52677C);
        overview.glyph = "∞";
        overview.setTooltip(Tooltip.create(overview.getMessage()));
        for (int channel = channelScroll + 1; channel <= channelScroll + visibleChannels(); channel++) {
            int id = channel;
            var settings = channel(id);
            var button = matrixButton(tr("workspace.channel_number", "%s", id), firstColumn + (id - channelScroll - 1) * CHANNEL_PITCH,
                headerY, 21, 18, () -> inspectChannel(id), id == selectedChannel,
                settings.enabled() ? 0xFF52677C : 0xFF886D6B);
            button.kind = settings.kind();
            button.redCaption = settings.kind() == DispatchWorkspace.ChannelKind.REDSTONE;
            button.kindBesideCaption = true;
            button.setTooltip(Tooltip.create(tr("workspace.channel_summary", "%s · %s", channelTitle(id), kindName(settings.kind()))));
        }

        List<DeviceFace> faces = deviceFaces();
        if (!allChannels) faces.removeIf(face -> !configuredCell(new MatrixCell(face, selectedChannel, true)));
        deviceFaceCount = faces.size();
        matrixScroll = Math.clamp(matrixScroll, 0, Math.max(0, faces.size() - (visibleDeviceRows())));
        for (int i = 0; i < visibleDeviceRows() && i + matrixScroll < faces.size(); i++) {
            addMatrixRow(faces.get(i + matrixScroll), i);
        }
    }

    private boolean matrixVisible() {
        return workspaceOpen && !programmer() && !(compactWidth && sfmSidebarVisible());
    }

    private void addMatrixRow(DeviceFace face, int row) {
        int y = topPos + MATRIX_TOP + row * MATRIX_ROW;
        var caption = faceTooltip(face);
        var button = matrixButton(caption, leftPos + 8, y, 21, 19, () -> clickDeviceIcon(face),
            sameFace(face, inspectedDevice) || inspectedCell != null && sameFace(face, inspectedCell.device()),
            faceColor(displayedFace(face)));
        button.iconOnly = true;
        button.setTooltip(Tooltip.create(deviceTooltip(face, caption)));
        deviceIcons.add(new DeviceIcon(face, leftPos + 11, y + 2));
        for (int channel = channelScroll + 1; channel <= channelScroll + visibleChannels(); channel++) {
            if (!allChannels && channel != selectedChannel) continue;
            int x = leftPos + 32 + (channel - channelScroll - 1) * CHANNEL_PITCH;
            addMatrixCell(new MatrixCell(face, channel, true), x, y);
        }
    }

    private boolean configuredCell(MatrixCell cell) {
        var port = portFor(cell);
        return (port != null && port.mode() != DispatchWorkspace.IoMode.OFF) || logicCells.containsKey(cell.placement());
    }

    private void clickDeviceIcon(DeviceFace face) {
        UUID id = face.device().id();
        long time = now();
        if (!isMainNetwork(face) && id.equals(lastDeviceClick) && time - lastDeviceClickAt <= 350) {
            lastDeviceClick = null;
            queue(ManagementRequest.Operation.LOCATE_DEVICE, id, 0);
            return;
        }
        lastDeviceClick = id;
        lastDeviceClickAt = time;
        inspectDevice(face);
    }

    private void addMatrixCell(MatrixCell cell, int x, int y) {
        var kind = channel(cell.channel()).kind();
        var port = portFor(cell);
        int color = port == null ? 0 : port.mode() == DispatchWorkspace.IoMode.EXTRACT ? 0xFF527958 : 0xFF596D99;
        var button = matrixButton(Component.empty(), x, y, 21, 19, () -> inspectCell(cell), sameCell(cell, inspectedCell), color);
        if (port != null) {
            var filter = port.filter();
            var icons = ResourceFilterIcons.filter(kind, filter);
            long selections = filter.legacyIds().size() + filter.groups().stream()
                .mapToLong(group -> (group.mark() != null ? 1 : 0) + (!group.selector().isEmpty() ? 1 : 0)).sum();
            button.resources = selections <= 1 && !icons.isEmpty() ? List.of(icons.getFirst()) : icons;
            if (cell.device() != null && kind != DispatchWorkspace.ChannelKind.REDSTONE
                && kind != DispatchWorkspace.ChannelKind.LOGIC) {
                var details = cell.device().details();
                var failures = details.getAsJsonArray("transferFailures");
                if (failures != null) for (var element : failures) {
                    var failure = element.getAsJsonObject();
                    if (failure.get("channel").getAsInt() != cell.channel() || !text(failure, "face").equals(cell.device().face())) continue;
                    button.failureColor = text(failure, "state").equals("INSERT_BLOCKED") ? 0xFFD13532 : 0xFFD68729;
                    break;
                }
            }
            if (kind == DispatchWorkspace.ChannelKind.ENERGY || kind == DispatchWorkspace.ChannelKind.SOURCE
                || kind == DispatchWorkspace.ChannelKind.MANA) {
                button.glyph = unitSymbol(kind, 1);
                button.glyphColor = port.mode() == DispatchWorkspace.IoMode.INSERT ? 0xFF1D4E9C : 0xFF245E35;
            }
            if (kind == DispatchWorkspace.ChannelKind.REDSTONE) {
                String key = port.mode() == DispatchWorkspace.IoMode.EXTRACT ? "redstoneInput" : "redstoneLevel";
                var sample = cell.device().details().get(key);
                button.signalChannel = sample == null ? -1 : sample.getAsInt();
            }
        }
        var logicSetting = cell.device() == null ? null : logicCells.get(cell.placement());
        if (logicSetting != null) {
            button.glyph = logicModeSymbol(logicSetting.mode());
            button.marker = 0xFF51746A;
        }
        if (port != null) button.marker = port.mode() == DispatchWorkspace.IoMode.EXTRACT ? 0xFF63AD75 : 0xFF608AD8;
        var label = port == null || port.route() == null ? null : port.route().label();
        var device = cell.device() == null ? tr("workspace.global", "Global") : faceTooltip(cell.device());
        Component description = label == null
            ? tr("workspace.port_hint", "%s · %s · %s · %s", channelTitle(cell.channel()), device, kindName(kind),
                modeName(port == null ? null : port.mode()))
            : tr("workspace.linked_port_hint", "%s · %s · %s", label, kindName(kind), modeName(port.mode()));
        if (label != null) {
            var scope = sfmResourceScope(kind, port.filter());
            var me = sfmMeScope(cell, port);
            if (scope != null) description = description.copy().append("\n").append(scope);
            if (me != null) description = description.copy().append("\n").append(me);
        }
        if (port != null && cell.device() != null && !isMainNetwork(cell.device())
            && kind != DispatchWorkspace.ChannelKind.REDSTONE && kind != DispatchWorkspace.ChannelKind.LOGIC) {
            var deviceFace = cell.device();
            if (ownerMismatch(deviceFace)) description = description.copy().append("\n").append(ownerMismatchHint());
            if (!deviceFace.direction().isEmpty() && !suitable(deviceFace, kindType(kind), false))
                description = description.copy().append("\n").append(tr("workspace.face_resource_unavailable",
                    "This face does not expose %s", kindName(kind)));
        }
        if (button.failureColor != 0) description = description.copy().append("\n").append(port.mode() == DispatchWorkspace.IoMode.INSERT
            ? tr("workspace.insert_blocked", "Cannot insert") : tr("workspace.extract_blocked", "Cannot extract"));
        button.setTooltip(Tooltip.create(description));
    }

    private static Component sfmResourceScope(DispatchWorkspace.ChannelKind kind, ResourceFilter filter) {
        if (kind == DispatchWorkspace.ChannelKind.ENERGY) return null;
        if (!filter.empty()) return tr("sfm.scope_filtered", "This port filters resources");
        return switch (kind) {
            case ITEM -> tr("sfm.scope_items", "This port accepts any item type");
            case FLUID -> tr("sfm.scope_fluids", "This port accepts any fluid type");
            case CHEMICAL -> tr("sfm.scope_chemicals", "This port accepts any chemical type");
            default -> null;
        };
    }

    private Component sfmMeScope(MatrixCell cell, DispatchWorkspace.Port port) {
        var me = isMainNetwork(cell.device()) ? port : ports.get(new DispatchWorkspace.Placement(
            cell.channel(), model.selection(), DispatchWorkspace.MAIN_NETWORK));
        if (me == null || me.route() == null || !me.route().sharesRoute(port.route())) return null;
        return me.mode() == DispatchWorkspace.IoMode.EXTRACT
            ? tr("sfm.scope_me_source", "Source: entire ME inventory")
            : tr("sfm.scope_me_target", "Destination: entire ME inventory");
    }

    private MatrixButton matrixButton(Component caption, int x, int y, int width, int height,
                                     Runnable command, boolean selected, int innerColor) {
        var widget = new MatrixButton(x, y, width, height, caption, command, selected, innerColor);
        matrixWidgets.add(addRenderableWidget(widget));
        return widget;
    }

    private final class MatrixButton extends AbstractButton {
        private final Runnable command;
        private final boolean selected;
        private final int innerColor;
        private DispatchWorkspace.ChannelKind kind;
        private int marker;
        private List<ResourceMark> resources = List.of();
        private int failureColor;
        private int signalChannel = -1;
        private String glyph;
        private int glyphColor;
        private boolean redCaption;
        private boolean solid;
        private boolean sectionBorder;
        private boolean iconOnly;
        private boolean kindBesideCaption;

        MatrixButton(int x, int y, int width, int height, Component caption, Runnable command, boolean selected, int innerColor) {
            super(x, y, width, height, caption);
            this.command = command;
            this.selected = selected;
            this.innerColor = innerColor;
        }

        @Override public void onPress(net.minecraft.client.input.InputWithModifiers input) {
            safe(command);
        }

        @Override protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            if (solid && innerColor != 0) {
                graphics.fill(x, y, x + w, y + h, sectionBorder ? ZhiziPanelTheme.GREEN : selected ? 0xFF3A7385 : 0xFF505861);
                graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, innerColor);
            } else {
                ZhiziPanelTheme.button(graphics, x, y, w, h, active, isHovered(), isFocused(), selected);
            }
            if (innerColor != 0) graphics.outline(x + 1, y + 1, w - 2, h - 2, innerColor);
            if (kind != null) drawKind(graphics, kind, x + (kindBesideCaption ? 1 : (w - 10) / 2), y + (h - 10) / 2);
            if (!resources.isEmpty()) drawResourceMark(graphics, rotatingMark(resources), x + (w - 16) / 2, y + (h - 16) / 2);
            if (failureColor != 0) graphics.outline(x, y, w, h, failureColor);
            if (signalChannel >= 0) drawCellText(graphics, Integer.toString(signalChannel), x + w / 2, y + (h - 8) / 2, 0xFFAE2429);
            if (marker != 0) graphics.fill(x + w - 5, y + h - 5, x + w - 2, y + h - 2, marker);
            if (!iconOnly && (glyph != null || !getMessage().getString().isEmpty())) {
                int center = x + w / 2 + (kind != null && kindBesideCaption ? 5 : 0);
                drawCellText(graphics, glyph == null ? getMessage().getString() : glyph, center, y + (h - 8) / 2,
                    glyphColor != 0 ? glyphColor : redCaption ? 0xFFAE2429 : solid ? 0xFFF7F8FC
                        : active ? ZhiziPanelTheme.BUTTON_TEXT : ZhiziPanelTheme.BUTTON_DISABLED_TEXT);
            }
        }

        @Override protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private void drawCellText(GuiGraphicsExtractor graphics, String text, int center, int y, int color) {
        graphics.text(font, text, center - font.width(text) / 2, y, color, false);
    }

    private static boolean sameFace(DeviceFace left, DeviceFace right) {
        if (left == null || right == null) return left == right;
        return left.device().id().equals(right.device().id()) && left.face().equals(right.face());
    }

    private static boolean sameCell(MatrixCell left, MatrixCell right) {
        return right != null && left.channel() == right.channel() && left.variable() == right.variable()
            && sameFace(left.device(), right.device());
    }

    private List<DeviceFace> deviceFaces() {
        return deviceFaces(true);
    }

    private List<DeviceFace> deviceFaces(boolean filtered) {
        var result = new ArrayList<DeviceFace>();
        var query = PinyinSearch.query(filtered ? search : "");
        if (model.selection() != null && mainNetwork.has("meConnected") && mainNetwork.get("meConnected").getAsBoolean()) {
            var id = model.selection();
            var status = mainNetwork.get("meActive").getAsBoolean() ? "ONLINE" : "OFFLINE";
            var row = new ManagementSnapshot.Row(id, id, tr("workspace.main_network", "Main ME network").getString(),
                "ME", status, editable, "", 0, 0, 0);
            var capabilities = new JsonObject();
            capabilities.addProperty("item", true);
            capabilities.addProperty("fluid", true);
            capabilities.addProperty("chemical", mainNetwork.get("meChemical").getAsBoolean());
            if (mainNetwork.has("meSource")) capabilities.add("source", mainNetwork.get("meSource"));
            if (mainNetwork.has("meMana")) capabilities.add("mana", mainNetwork.get("meMana"));
            if (mainNetwork.has("meSfmLabels")) capabilities.add("sfmLabels", mainNetwork.get("meSfmLabels"));
            if (mainNetwork.has("meTransferFailures")) capabilities.add("transferFailures", mainNetwork.get("meTransferFailures"));
            var face = new DeviceFace(row, DispatchWorkspace.MAIN_NETWORK, "", null, capabilities);
            if (matchesDevice(query, face)) result.add(face);
        }
        for (var row : endpoints.values()) {
            var details = deviceDetails.get(row.id());
            if (details == null) continue;
            var knownFaces = new HashMap<String, JsonObject>();
            if (details.has("faces")) {
                for (var entry : details.getAsJsonArray("faces")) {
                    var face = entry.getAsJsonObject();
                    knownFaces.put(text(face, "face"), face);
                }
            }
            BlockPos target = devicePosition(row, details);
            var baseFace = defaultFace(details);
            var base = knownFaces.getOrDefault(baseFace, new JsonObject());
            var primaryFace = new DeviceFace(row, DispatchWorkspace.BASE_FACE,
                baseFace.equals(DispatchWorkspace.BASE_FACE) ? text(details, "machineFace") : text(base, "direction"), target, base);
            if (matchesDevice(query, primaryFace)) result.add(primaryFace);
            var addedFaces = extraFaces(details);
            var visibleFaces = new ArrayList<>(FACE_ORDER);
            for (String absolute : List.of("n", "s", "e", "w")) {
                if (addedFaces.contains(absolute)) visibleFaces.add(absolute);
            }
            for (String faceName : visibleFaces) {
                if (filtered && !addedFaces.contains(faceName)) continue;
                var face = knownFaces.get(faceName);
                if (face == null && target == null && !hasPlacementForFace(row.id(), faceName)) continue;
                var extraFace = new DeviceFace(row, faceName, face == null ? "" : text(face, "direction"), target,
                    face == null ? new JsonObject() : face);
                if (matchesDevice(query, extraFace)) result.add(extraFace);
            }
        }
        return result;
    }

    private boolean hasPlacementForFace(UUID endpoint, String face) {
        return placements.values().stream().anyMatch(place -> endpoint.equals(place.endpointId()) && face.equals(place.face()));
    }

    private static String defaultFace(JsonObject details) {
        var face = text(details, "defaultFace");
        return face.isBlank() ? DispatchWorkspace.BASE_FACE : face;
    }

    private EndpointRef.Face endpointFace(DeviceFace face) {
        var name = displayedFace(face);
        return DispatchWorkspace.BASE_FACE.equals(name) ? null : EndpointRef.Face.valueOf(name.toUpperCase(Locale.ROOT));
    }

    private String displayedFace(DeviceFace face) {
        return face.face().equals(DispatchWorkspace.BASE_FACE)
            ? defaultFace(deviceDetails.getOrDefault(face.device().id(), new JsonObject())) : face.face();
    }

    private static Set<String> extraFaces(JsonObject details) {
        var result = new LinkedHashSet<String>();
        if (details.has("addedFaces")) {
            for (var value : details.getAsJsonArray("addedFaces")) result.add(value.getAsString());
        }
        return result;
    }

    private static BlockPos devicePosition(ManagementSnapshot.Row row, JsonObject details) {
        if (details.has("targetX") && details.has("targetY") && details.has("targetZ")) {
            return new BlockPos(details.get("targetX").getAsInt(), details.get("targetY").getAsInt(), details.get("targetZ").getAsInt());
        }
        var contact = Direction.byName(text(details, "machineFace"));
        return contact == null ? null : new BlockPos(row.x(), row.y(), row.z()).relative(contact.getOpposite());
    }

    private static int faceColor(String name) {
        return switch (name) {
            case "up" -> 0xFFC75851;
            case "down" -> 0xFF4F85CE;
            case "front" -> 0xFF43A66B;
            case "back" -> 0xFFC8A839;
            case "left" -> 0xFF9769C6;
            case "right" -> 0xFF98694D;
            case "north" -> 0xFF536C76;
            default -> 0;
        };
    }

    private static Component faceName(String face) {
        return tr("workspace.face." + face, switch (face) {
            case "up" -> "Top";
            case "down" -> "Bottom";
            case "front" -> "Front";
            case "back" -> "Back";
            case "left" -> "Left";
            case "right" -> "Right";
            case "north" -> "Interface contact";
            case "n" -> "North";
            case "s" -> "South";
            case "e" -> "East";
            case "w" -> "West";
            default -> face;
        });
    }

    private EndpointRef deviceReference(DeviceFace face) {
        return isMainNetwork(face) ? new EndpointRef.Me(face.device().id())
            : new EndpointRef.Interface(face.device().id(), endpointFace(face));
    }

    private Component faceTooltip(DeviceFace face) {
        if (isMainNetwork(face)) {
            return tr("workspace.main_network", "Main ME network").copy().append(" · ").append(friendly(face.device().state()));
        }
        var stack = machineStack(face);
        var info = deviceDetails.get(face.device().id());
        String description = text(info, "blockDescriptionId");
        var name = stack.isEmpty()
            ? (description.isBlank() ? Component.literal(face.device().name())
                : Component.translatableWithFallback(description, text(info, "blockName")))
            : stack.getHoverName();
        var side = faceName(presentedFace(face.device().id(), displayedFace(face)));
        return face.direction().isEmpty() ? tr("workspace.face_hint", "%s · %s", name, side)
            : tr("workspace.direction_hint", "%s · %s (%s)", name, side, friendly(face.direction()));
    }

    private Component deviceTooltip(DeviceFace face, Component caption) {
        var info = isMainNetwork(face) ? face.details() : deviceDetails.get(face.device().id());
        var tooltip = caption.copy();
        if (ownerMismatch(face)) tooltip.append("\n").append(ownerMismatchHint());
        if (info != null && info.has("sfmLabels")) {
            for (var label : info.getAsJsonArray("sfmLabels")) tooltip.append("\n").append(label.getAsString());
        }
        return tooltip;
    }

    private static boolean ownerMismatch(DeviceFace face) {
        return face.device().state().contains(":OWNER_MISMATCH:");
    }

    private static Component ownerMismatchHint() {
        return tr("workspace.owner_mismatch", "Interface belongs to another dispatcher. Check its network and claim.");
    }

    // Match the labels shown when standing in front of a Mekanism machine.
    private String presentedFace(UUID device, String face) {
        if (!text(deviceDetails.getOrDefault(device, new JsonObject()), "itemId").startsWith("mekanism:")) return face;
        return switch (face) { case "left" -> "right"; case "right" -> "left"; default -> face; };
    }

    private ItemStack deviceStack(DeviceFace face) {
        var details = deviceDetails.get(face.device().id());
        if (isMainNetwork(face) || details != null && !details.has("boundingTarget")
            && details.has("onMainNetwork") && details.get("onMainNetwork").getAsBoolean())
            return net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
            net.minecraft.resources.Identifier.parse("ae2:controller")).getDefaultInstance();
        if (details != null && details.has("targetAir") && details.get("targetAir").getAsBoolean()) {
            var setting = logicCells.get(new DispatchWorkspace.Placement(selectedChannel, face.device().id(), face.face()));
            if (setting != null && setting.mode() == LogicChannel.Mode.STATE) return new ItemStack(net.minecraft.world.item.Items.ENCHANTED_GOLDEN_APPLE);
            if (details.has("environmentProbe") && details.get("environmentProbe").getAsBoolean()) return new ItemStack(net.minecraft.world.item.Items.NAUTILUS_SHELL);
        }
        return machineStack(face);
    }

    private String displaySfmLabel(DeviceFace face) {
        var info = deviceDetails.get(face.device().id());
        if (info == null || !info.has("sfmLabels")) return "";
        String selected = text(info, "sfmIconLabel");
        var labels = info.getAsJsonArray("sfmLabels");
        return !selected.isEmpty() ? selected : labels.isEmpty() ? "" : labels.get(0).getAsString();
    }

    private ItemStack machineStack(DeviceFace face) {
        var details = deviceDetails.get(face.device().id());
        if (details != null) {
            var id = net.minecraft.resources.Identifier.tryParse(text(details, "itemId"));
            if (id != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id)) {
                return net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id).getDefaultInstance();
            }
            if (details.has("boundingTarget")) return ItemStack.EMPTY;
        }
        if (face.target() == null || minecraft.level == null
            || !minecraft.level.dimension().identifier().toString().equals(face.device().dimension())
            || !minecraft.level.hasChunkAt(face.target())) return ItemStack.EMPTY;
        return minecraft.level.getBlockState(face.target()).getBlock().asItem().getDefaultInstance();
    }

    private List<ManagementSnapshot.Row> entriesFor(MatrixCell cell) {
        var rows = cell.variable() ? variables : ruleRows;
        return rows.values().stream().filter(row -> isInCell(row.id(), cell)).toList();
    }

    private boolean isInCell(UUID id, MatrixCell cell) {
        var placement = placements.get(id);
        if (placement == null) return cell.device() == null && cell.channel() == 1;
        if (placement.channel() != cell.channel()) return false;
        if (cell.device() == null) return placement.endpointId() == null || !DispatchWorkspace.MAIN_NETWORK.equals(placement.face()) && !endpoints.containsKey(placement.endpointId());
        return cell.device().device().id().equals(placement.endpointId()) && cell.device().face().equals(placement.face());
    }

    private DispatchWorkspace.Channel channel(int id) {
        return channels.getOrDefault(id, new DispatchWorkspace.Channel("", true, null));
    }

    private Component channelTitle(int id) {
        var settings = channel(id);
        return settings.name().isBlank() ? tr("workspace.channel_title", "Channel %s", id)
            : tr("workspace.named_channel", "%s · %s", id, settings.name());
    }

    private Component inspectorTitle() {
        if (!workspaceOpen) return tr("tab.discover", "Dispatchers");
        if (inspectedCell == null) return channelTitle(selectedChannel);
        return channelTitle(selectedChannel);
    }

    private void releaseUpgradeView() {
        if (menu.openData().programmer() || minecraft == null || minecraft.gameMode == null) return;
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, DispatcherManagementMenu.RELEASE_UPGRADES);
        menu.showClientUpgrades(false);
    }

    private void inspectChannel(int id) {
        releaseUpgradeView();
        if (allChannels || selectedChannel != id) matrixScroll = 0;
        allChannels = !channelHasConfiguredCells(id);
        selectedChannel = id;
        inspectedCell = null;
        portDraft = null;
        selectInspector();
    }

    private void showAllChannels() {
        if (allChannels) return;
        allChannels = true;
        matrixScroll = 0;
        rebuildMatrix();
    }

    private void loadLogicDraft(MatrixCell cell) {
        var pending = logicEdits.get(cell.placement());
        var saved = pending != null ? pending.setting() : cell.device() == null ? null : logicCells.get(cell.placement());
        logicDraft = saved == null ? null : new cn.blockforge.zhizi.client.editor.LogicChannelDraft(saved);
    }

    private void inspectCell(MatrixCell cell) {
        if (inspectedCell == null || !inspectedCell.placement().equals(cell.placement())) releaseUpgradeView();
        loadLogicDraft(cell);
        selectedChannel = cell.channel();
        inspectedCell = cell;
        portDraft = new PortDraft(portEdits.containsKey(cell.placement()) ? portEdits.get(cell.placement()).after() : portFor(cell),
            channel(cell.channel()).unit(), isMainNetwork(cell.device()));
        selectedEndpoint = cell.device() == null ? null : cell.device().device().id();
        selectInspector();
        if (cell.device() != null && logicCells.get(cell.placement()) instanceof LogicChannel.Trigger trigger
            && trigger.action() == LogicChannel.Action.BREAK) apply(new EditCommand.OpenBreakUpgrades(cell.placement()));
    }

    private void selectInspector() {
        resetInline();
        form = null;
        inspectedDevice = null;
        openingEntry = null;
        stack.clear();
        editingEntry = false;
        scroll = 0;
        rebuildMatrix();
        rebuildInspector();
    }

    private void inspectDevice(DeviceFace face) {
        releaseUpgradeView();
        if (isMainNetwork(face)) {
            inspectCell(new MatrixCell(face, selectedChannel, true));
            return;
        }
        inspectedDevice = face;
        inspectedCell = null;
        selectedEndpoint = face.device().id();
        openingEntry = null;
        stack.clear();
        deviceForm(face);
        rebuildMatrix();
    }

    private void scroll(int delta) {
        scroll = Math.clamp(scroll + delta, 0, Math.max(0, lines.size() - visibleInspectorRows()));
        rebuildInspector();
    }

    private void updateLocks() {
        boolean ready = !mutationBusy() && !"INVALID_SESSION".equals(model.status());
        if (copyChannelButton != null) copyChannelButton.active = ready && editable && channelConfigured(selectedChannel);
        if (pasteChannelButton != null) pasteChannelButton.active = ready && editable && copiedChannel != null
            && copiedRevision == model.revisions().program() && !channelConfigured(selectedChannel);
        for (var widget : locked) {
            widget.active = ready;
            if (widget instanceof EditBox box) box.setEditable(ready);
        }
        updateSfmSidebarControls();
    }

    private boolean channelConfigured(int channel) {
        return channels.containsKey(channel) || logicCells.keySet().stream().anyMatch(cell -> cell.channel() == channel)
            || ports.keySet().stream().anyMatch(cell -> cell.channel() == channel)
            || placements.values().stream().anyMatch(cell -> cell.channel() == channel);
    }

    private boolean channelHasConfiguredCells(int channel) {
        if (channelPresenceRevision == model.revisions().program() && portCatalogRevision != channelPresenceRevision)
            return channelsWithCells.contains(channel);
        return ports.keySet().stream().anyMatch(cell -> cell.channel() == channel)
            || logicCells.keySet().stream().anyMatch(cell -> cell.channel() == channel);
    }

    private void safe(Runnable action) {
        localError = "";
        var cell = inspectedCell;
        var before = draftLogic();
        try {
            action.run();
            if (cell != null && inspectedCell == cell) {
                var after = draftLogic();
                if (after != null && !after.equals(before)) queueLogic(cell.placement(), after);
            }
        } catch (RuntimeException invalid) { localError = code(invalid); }
    }
    private static String code(RuntimeException invalid){String value=invalid.getMessage();return value!=null&&value.matches("[A-Z_]{1,64}")?value:"INVALID_INPUT";}
    private Button button(Component text, int x, int y, int width, int height, Runnable action) {
        return addRenderableWidget(new PanelButton(x, y, Math.max(12, width), height, text, button -> safe(action)));
    }

    private final class PanelButton extends Button {
        PanelButton(int x, int y, int width, int height, Component caption, OnPress press) {
            super(x, y, width, height, caption, press, DEFAULT_NARRATION);
        }

        @Override protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            ZhiziPanelTheme.button(graphics, x, y, w, h, active, isHovered(), isFocused(), false);
            drawCellText(graphics, font.plainSubstrByWidth(getMessage().getString(), w - 4), x + w / 2, y + (h - 8) / 2,
                active ? ZhiziPanelTheme.BUTTON_TEXT : ZhiziPanelTheme.BUTTON_DISABLED_TEXT);
        }
    }
    private void label(Component text,int x,int y,int width){labels.add(new PaintLabel(text,x,y,width));}
    private static String text(JsonObject object,String field){return object!=null&&object.has(field)&&!object.get(field).isJsonNull()?object.get(field).getAsString():"";}
    private Component value(JsonObject object,String field){String v=text(object,field);return v.isEmpty()?tr("unknown","Unknown / not sampled"):Component.literal(Set.of("true","false","north","south","east","west","up","down").contains(v)?friendly(v):v);}
    private Component shortId(UUID id){return Component.literal(id==null?"—":id.toString().substring(0,8));}
    private FormRow section(String key, String title) {
        return section(tr(key, title));
    }

    private FormRow section(Component title) {
        var row = FormRow.note(title);
        sectionRows.add(row);
        return row;
    }
    private FormRow note(String key,String fallback){return FormRow.note(tr(key,fallback));}
    private FormRow action(String key,String fallback,Runnable action,boolean enabled){return FormRow.button(tr(key,fallback),action,enabled);}
    private FormRow input(String key,String fallback,Supplier<String> value,Consumer<String> setter,int max){return FormRow.input(tr(key,fallback),value,setter,max,editable);}
    private ValueType variableType(UUID id){
        var row=variables.get(id);
        if(row!=null){try{return ValueType.valueOf(row.state());}catch(IllegalArgumentException invalid){return null;}}
        var variable=cachedVariables.get(id);
        return variable==null?null:variable.type();
    }
    private void dirty(){
        if(variableDraft!=null){
            var type=variableDraft.definition.resultType(this::variableType);
            if(type!=null)variableDraft.type=type;
        }
        model.markDirty();ghostRevision++;
    }
    private void confirm(String key,String fallback,Runnable yes){
        show("Confirm",()->List.of(note(key,fallback),action("confirm","Confirm",()->{yes.run();},true),action("keep","Keep current draft",this::back,true)),true);
    }
    private boolean writable(){return editable && !mutationBusy() && !"INVALID_SESSION".equals(model.status());}
    private List<FormRow> pageForm() {
        var rows = new ArrayList<FormRow>();
        if (!model.initialized()) {
            rows.add(openingTimedOut
                ? note("opening_retry", "No opening reply yet. Retrying…")
                : note("waiting_initial", "Waiting for the server menu…"));
            return rows;
        }
        if (!workspaceOpen) {
            rows.add(note("discover_hint", "Select an authorized dispatcher"));
            if (dispatchers.isEmpty()) {
                boolean disconnected = text(panelSetup, "panelStatus").equals("DISCONNECTED");
                rows.add(note(disconnected ? "connections.disconnected" : "connections.no_dispatcher",
                    disconnected ? "Panel cable is disconnected" : "No available authorized dispatcher on this cable"));
                rows.add(note("connections.panel_hint", "Connect this panel to the main or child cable"));
            }
            for (var dispatcher : dispatchers.values()) {
                rows.add(FormRow.button(Component.literal(dispatcher.name()), () -> select(dispatcher.id()), true));
            }
            return rows;
        }
        if (inspectedCell == null || inspectedCell.device() == null) {
            int id = selectedChannel;
            var setting = channel(id);
            String key = "channel-name:" + id;
            rows.add(input("workspace.channel_name", "Name", () -> fields.getOrDefault(key, setting.name()), value -> fields.put(key, value), 64));
            rows.add(action("workspace.channel_rename", "Save channel name", () -> {
                String name = fields.getOrDefault(key, setting.name());
                apply(new EditCommand.SetWorkspaceChannel(id, name, setting.enabled(), setting.kind()));
            }, editable));
            rows.add(action(setting.enabled() ? "workspace.channel_disable" : "workspace.channel_enable",
                setting.enabled() ? "Pause channel rules" : "Resume channel rules",
                () -> apply(new EditCommand.SetWorkspaceChannel(id, setting.name(), !setting.enabled(), setting.kind())), editable));
            rows.add(action(programEnabled ? "disable_program" : "enable_program",
                programEnabled ? "Disable program" : "Enable program",
                () -> apply(new EditCommand.SetProgramEnabled(!programEnabled)), editable));
            rows.add(FormRow.note(Component.empty()));
            rows.add(FormRow.note(Component.empty()));
            if (setting.kind() != null && setting.kind() != DispatchWorkspace.ChannelKind.LOGIC) {
                String ticksKey = "channel-interval:" + id;
                rows.add(input("workspace.interval", "Interval (ticks)", () -> fields.getOrDefault(ticksKey, Integer.toString(setting.interval())),
                    value -> fields.put(ticksKey, value), 4));
                rows.add(action("workspace.interval_save", "Set channel interval", () -> {
                    int ticks = Integer.parseInt(fields.getOrDefault(ticksKey, Integer.toString(setting.interval())));
                    if (ticks < 1 || ticks > 1200) throw new IllegalArgumentException("INVALID_INTERVAL");
                    apply(new EditCommand.SetWorkspaceChannel(id, setting.name(), setting.enabled(), null, ticks));
                }, editable));
            }
            if (setting.kind() != null && setting.kind() != DispatchWorkspace.ChannelKind.LOGIC) {
                long unit = setting.unit();
                if (setting.kind() != DispatchWorkspace.ChannelKind.REDSTONE) {
                    rows.add(FormRow.note(unitLabel(setting.kind(), unit)));
                    rows.add(unitRow(setting.kind(), unit, value -> apply(new EditCommand.SetWorkspaceChannel(
                        id, setting.name(), setting.enabled(), null, 0, value))));
                }
                rows.add(tiles(List.of(
                    tile(tr("workspace.fill_extract", "Fill empty: extract"), "↑",
                        () -> apply(new EditCommand.FillWorkspacePorts(id, DispatchWorkspace.IoMode.EXTRACT, unit, List.of())), false),
                    tile(tr("workspace.fill_insert", "Fill empty: insert"), "↓",
                        () -> apply(new EditCommand.FillWorkspacePorts(id, DispatchWorkspace.IoMode.INSERT, unit, List.of())), false))));
            }
            return rows;
        }
        var cell = inspectedCell;
        var configured = portFor(cell);
        rows.add(FormRow.note(configured != null && configured.route() != null
            ? Component.literal(configured.route().label()) : faceTooltip(cell.device())));
        var kind = channel(cell.channel()).kind();
        if (kind == null) {
            rows.add(note("workspace.choose_kind", "Choose the channel's resource icon first"));
            return rows;
        }
        if (kind == DispatchWorkspace.ChannelKind.LOGIC) {
            rows.addAll(logicForm(cell));
            return rows;
        }
        portModeRow = FormRow.note(Component.empty());
        rows.add(portModeRow);
        if (!programEnabled) rows.add(action("enable_program", "Enable program",
            () -> apply(new EditCommand.SetProgramEnabled(true)), editable));
        if (isMainNetwork(cell.device()) && !supportsMainNetwork(cell.device(), kindType(kind))) {
            rows.add(switch (kind) {
                case SOURCE -> note("workspace.main_network_source", "ME Source needs Ars Energistique.");
                case MANA -> note("workspace.main_network_mana", "ME mana needs Applied Botanics.");
                default -> note("workspace.main_network_resource", "This resource type is unavailable on the main network.");
            });
            return rows;
        }
        if (portDraft == null) portDraft = new PortDraft(portFor(cell), channel(cell.channel()).unit(), isMainNetwork(cell.device()));
        var draft = portDraft;
        if (draft.mode == null) return rows;
        if (draft.route != null) {
            rows.add(section("sfm.link", "SFM linkage"));
            rows.add(FormRow.note(tr("sfm.link_label", "%s · Line %s", draft.route.label(), draft.route.block())));
            if (configured != null) {
                var scope = sfmResourceScope(kind, configured.filter());
                var me = sfmMeScope(cell, configured);
                if (scope != null) rows.add(FormRow.note(scope));
                if (me != null) rows.add(FormRow.note(me));
            }
            var peers = ports.entrySet().stream().filter(entry -> entry.getKey().channel() == cell.channel()
                && entry.getValue().mode() != draft.mode && entry.getValue().route() != null
                && entry.getValue().route().sharesRoute(draft.route))
                .map(entry -> entry.getValue().route().label()).distinct().sorted().toList();
            if (peers.isEmpty()) rows.add(note("sfm.link_waiting", "Waiting for the other side's SFM label"));
            for (var peer : peers) rows.add(FormRow.note(tr("sfm.link_peer", "↔ %s", peer)));
        }
        if (kind == DispatchWorkspace.ChannelKind.REDSTONE) {
            rows.add(note("workspace.analog_relay", "Relays the source signal (0–15)"));
        } else {
            rows.add(section("workspace.unit_group", "Units"));
            rows.add(FormRow.note(unitLabel(kind, draft.unit)));
            rows.add(unitRow(kind, draft.unit, value -> {
                draft.unit = value;
                queuePort(cell, draft, 0);
            }));
            if (draft.mode == DispatchWorkspace.IoMode.EXTRACT) {
                if (!draft.main) rows.add(input("workspace.port_amount", "Amount / cycle", () -> draft.amount, value -> {
                    draft.amount = value;
                    queuePort(cell, draft, 200);
                }, 19));
                rows.add(input("workspace.port_retain", "Keep in machine", () -> draft.retain, value -> {
                    draft.retain = value;
                    queuePort(cell, draft, 200);
                }, 19));
            }
        }
        if (kind == DispatchWorkspace.ChannelKind.REDSTONE && draft.mode == DispatchWorkspace.IoMode.INSERT) {
            rows.add(input("workspace.fixed_signal", "Level (0–15)", () -> draft.signalLevel, value -> {
                draft.signalLevel = value;
                queuePort(cell, draft, 200);
            }, 2));
            rows.add(note("workspace.signal_passthrough", "Blank forwards the source level."));
        }
        if (kind != DispatchWorkspace.ChannelKind.REDSTONE && draft.mode == DispatchWorkspace.IoMode.INSERT) {
            rows.add(section("workspace.redstone_gate", "Redstone dispatch"));
            rows.add(action(draft.redstoneDispatch ? "workspace.redstone_active" : "workspace.redstone_inactive",
                draft.redstoneDispatch ? "Redstone dispatch on" : "Redstone dispatch off", () -> {
                    draft.redstoneDispatch = !draft.redstoneDispatch;
                    queuePort(cell, draft, 0);
                    rebuild();
                }, editable));
            if (draft.redstoneDispatch)
                rows.add(note("workspace.redstone_dispatcher", "Using the dispatcher's redstone input"));
        }
        rows.add(section("workspace.priority_group", "Priority"));
        rows.add(input("priority", "Priority", () -> draft.priority, value -> {
            draft.priority = value;
            queuePort(cell, draft, 200);
        }, 11));
        if (kind.filterable()) {
            if (draft.mode == DispatchWorkspace.IoMode.EXTRACT) {
                boolean tagged = draft.tagOutput != null ? draft.tagOutput
                    : draft.original != null && draft.original.taggedOutput();
                rows.add(section("workspace.output_type", "Output mode"));
                rows.add(tiles(List.of(
                    tile(tr("workspace.output_all", "Output all"), "∀", () -> setOutputMode(cell, draft, false), !tagged),
                    tile(tr("workspace.output_tags", "Filtered output"), "#", () -> setOutputMode(cell, draft, true), tagged))));
                rows.add(note(tagged ? "workspace.output_tags" : "workspace.output_all", tagged ? "Filtered output" : "Output all"));
                if (!tagged) return rows;
            }
            rows.add(section("workspace.filters", "Marks and tags"));
            if (draft.main && !(draft.mode == DispatchWorkspace.IoMode.EXTRACT ? draft.amount : draft.mainLimit).isBlank()) {
                rows.add(action("workspace.clear_legacy_main_limit", "Clear previous whole-port limit", () -> {
                    if (draft.mode == DispatchWorkspace.IoMode.EXTRACT) draft.amount = "";
                    else draft.mainLimit = "";
                    queuePort(cell, draft, 0);
                    rebuild();
                }, editable));
            }
            for (var id : draft.legacyIds) rows.add(FormRow.note(tr("workspace.filter_id", "Resource ID %s", id)));
            for (int i = 0; i < ResourceFilter.MAX_GROUPS; i++) {
                int index = i;
                rows.add(section(tr("workspace.filter_group", "Group %s", index + 1)));
                rows.add(ghostPreview(draft.markIds[index], kindType(kind), () -> draft.preview(kind, index),
                    () -> draft.selectors[index], value -> {
                        draft.marks[index] = value;
                        draft.previews.clear();
                        queuePort(cell, draft, 0);
                    }));
                rows.add(input("workspace.filter_include", "□ Resource ID or #tag", () -> draft.selectors[index], value -> {
                    draft.selectors[index] = ResourceFilterIcons.preferredSelector(kind, value);
                    draft.previews.clear();
                    queuePort(cell, draft, 350);
                }, 128));
                rows.add(input("workspace.filter_exclude", "■ Excluded #tag", () -> draft.excluded[index], value -> {
                    draft.excluded[index] = value;
                    draft.previews.clear();
                    queuePort(cell, draft, 350);
                }, 128));
                if (draft.main) rows.add(input("workspace.main_call_limit", "Maximum transfer / cycle",
                    () -> draft.maximums[index], value -> {
                        draft.maximums[index] = value;
                        queuePort(cell, draft, 200);
                    }, 24));
            }
            if (draft.main) rows.add(note("workspace.main_call_all", "Blank uses all matching resources."));
        }
        return rows;
    }

    private void setOutputMode(MatrixCell cell, PortDraft draft, boolean tagged) {
        draft.tagOutput = tagged;
        queuePort(cell, draft, 0);
        rebuild();
    }

    private static Component logicModeName(LogicChannel.Mode mode) {
        return tr("logic.mode." + mode.name().toLowerCase(Locale.ROOT), switch (mode) {
            case RESOURCE -> "Detect resources";
            case STATE -> "Detect block state";
            case ENVIRONMENT -> "Detect environment";
            case DEVICE -> "Detect device";
            case TRIGGER -> "Trigger";
            case SAMPLE -> "Comparison sample";
            case SUPPLY -> "Supply action";
        });
    }

    private static String logicModeSymbol(LogicChannel.Mode mode) {
        return switch (mode) {
            case RESOURCE -> "■";
            case STATE -> "!";
            case ENVIRONMENT -> "☀";
            case DEVICE -> "⚡";
            case TRIGGER -> "→";
            case SAMPLE -> "≡";
            case SUPPLY -> "⇥";
        };
    }

    private static Component logicTestName(LogicChannel.Test test) {
        return tr("logic.test." + test.name().toLowerCase(Locale.ROOT), switch (test) {
            case AMOUNT -> "Amount";
            case FE -> "Stored FE";
            case ACTIVE -> "Active";
            case DESTROYED -> "Block destroyed";
            case MINING -> "Block being mined";
            case TIME -> "Time (0–23999)";
            case DAY -> "Day";
            case NIGHT -> "Night";
            case SUNRISE -> "Sunrise";
            case SUNSET -> "Sunset";
            case CLEAR -> "Clear";
            case RAIN -> "Rain";
            case THUNDER -> "Thunder";
        });
    }

    private List<FormRow> logicForm(MatrixCell cell) {
        var rows = new ArrayList<FormRow>();
        if (!cell.device().device().editable()) return rows;
        var info = deviceDetails.getOrDefault(cell.device().device().id(), new JsonObject());
        boolean main = isMainNetwork(cell.device());
        boolean air = info.has("targetAir") && info.get("targetAir").getAsBoolean();
        boolean environment = info.has("environmentProbe") && info.get("environmentProbe").getAsBoolean();
        var modes = new ArrayList<EditorTile>();
        for (var mode : LogicChannel.Mode.values()) {
            boolean available = switch (mode) {
                case ENVIRONMENT -> !main && environment;
                case STATE -> !main;
                case RESOURCE, DEVICE, SAMPLE, SUPPLY -> !air;
                default -> true;
            };
            modes.add(tile(logicModeName(mode), logicModeSymbol(mode), available ? () -> {
                if (logicDraft == null || logicDraft.mode != mode) {
                    logicDraft = new cn.blockforge.zhizi.client.editor.LogicChannelDraft(mode);
                    if (main && mode == LogicChannel.Mode.TRIGGER) logicDraft.action = LogicChannel.Action.CHANNEL;
                }
                rebuild();
            } : null, logicDraft != null && logicDraft.mode == mode));
        }
        modes.add(tile(tr("logic.clear", "Clear preset"), "×", () -> {
            logicDraft = null;
            queueLogic(cell.placement(), null);
            rebuild();
        }, false));
        rows.add(section("logic.group.mode", "Function"));
        rows.add(tiles(modes.subList(0, 3)));
        rows.add(tiles(modes.subList(3, 6)));
        rows.add(tiles(modes.subList(6, modes.size())));
        var draft = logicDraft;
        if (draft == null) return rows;
        rows.add(FormRow.note(logicModeName(draft.mode)));
        if (draft.mode == LogicChannel.Mode.TRIGGER) {
            rows.add(section("logic.group.receive", "Receive signal"));
            boolean direct = draft.action.worldAction() && draft.other == null && !hasLogicOutputs(cell);
            if (!direct) rows.add(tiles(List.of(tile(tr("logic.outputs", "Available outputs"), "⇥", () -> logicOutputPicker(cell), draft.other != null))));
            rows.add(FormRow.note(draft.other == null ? direct ? tr("logic.no_trigger_condition", "No trigger condition")
                : tr("logic.auto_redstone", "Channel redstone")
                : tr("logic.from_output", "%s · %s", logicEndpointLabel(draft.other), logicOutputName(draft.output))));
            rows.add(section("logic.group.trigger", "Trigger mode"));
            var actions = new ArrayList<EditorTile>();
            for (var operation : LogicChannel.Action.values()) {
                if (main && operation != LogicChannel.Action.CHANNEL) continue;
                var name = logicActionName(operation);
                actions.add(tile(name, switch (operation) {
                    case REDSTONE -> "R";
                    case CHANNEL -> "#";
                    case BREAK -> "×";
                    case PLACE -> "■";
                    case DISPENSE -> "⇛";
                    case DROP -> "↓";
                }, () -> {
                    if (draft.action == operation) return;
                    draft.action = operation;
                    draft.supply = null;
                    draft.interval = "0";
                    draft.redstoneClock = false;
                    draft.unit = 1;
                    draft.amount = "1";
                    draft.targetChannel = 0;
                    if (operation == LogicChannel.Action.REDSTONE) {
                        draft.other = null;
                        draft.output = LogicChannel.Output.REDSTONE;
                    }
                    rebuild();
                }, draft.action == operation));
            }
            for (int index = 0; index < actions.size(); index += 3)
                rows.add(tiles(actions.subList(index, Math.min(index + 3, actions.size()))));
            rows.add(FormRow.note(logicActionName(draft.action)));
            if (draft.action == LogicChannel.Action.CHANNEL) {
                rows.addAll(logicChannelChoices(cell, draft));
                if (draft.targetChannel > 0) {
                    var kind = channel(draft.targetChannel).kind();
                    if (kind != null && LogicValues.quantity(kind.type())) {
                        rows.add(input("logic.override", "Per-cycle amount", () -> draft.amount, value -> draft.amount = value, 24));
                        rows.add(unitRow(kind, draft.unit, value -> { draft.changeUnit(value); rebuild(); }));
                        rows.add(FormRow.note(unitLabel(kind, draft.unit)));
                    }
                }
            }
            if (draft.action.worldAction()) {
                rows.add(section("logic.group.interval", "Action interval"));
                if (!direct && draft.output == LogicChannel.Output.REDSTONE) rows.add(tiles(List.of(tile(
                    tr("logic.redstone_clock", "Trigger on redstone rising edge"), "↗", () -> {
                        draft.redstoneClock = !draft.redstoneClock;
                        rebuild();
                    }, draft.redstoneClock))));
                if (draft.redstoneClock && !direct && draft.output == LogicChannel.Output.REDSTONE) {
                    rows.add(note("logic.redstone_clock_active", "One activation per redstone rising edge"));
                    rows.add(FormRow.note(tr("logic.interval_value", "Saved delay · %s ticks", draft.interval.isBlank() ? "0" : draft.interval)));
                } else rows.add(input("logic.interval", "Delay (ticks)", () -> draft.interval, value -> draft.interval = value, 4));
            }
            if (draft.action.batch()) {
                rows.add(draft.action == LogicChannel.Action.DISPENSE
                    ? section("logic.group.dispense_amount", "Dispense per activation") : section("logic.group.drop_amount", "Drop per activation"));
                rows.add(input("workspace.port_amount", "Amount / cycle", () -> draft.amount, value -> draft.amount = value, 8));
                rows.add(unitRow(DispatchWorkspace.ChannelKind.ITEM, draft.unit, value -> { draft.changeUnit(value); rebuild(); }));
                rows.add(FormRow.note(unitLabel(DispatchWorkspace.ChannelKind.ITEM, draft.unit)));
            }
            if (draft.action == LogicChannel.Action.PLACE || draft.action.batch()) {
                var supplier = draft.supply == null ? tr("logic.choose_supply", "Select supply device") : logicEndpointLabel(draft.supply);
                rows.add(tiles(List.of(tile(supplier, "⇥", () -> chooseLogicSupply(cell, draft), draft.supply != null))));
                if (draft.supply != null) rows.add(FormRow.note(supplier));
                rows.add(action(draft.stopWhenOccupied ? "logic.stop_on_block" : "logic.allow_block", draft.stopWhenOccupied
                    ? "Stop when occupied" : "Try when occupied", () -> { draft.stopWhenOccupied = !draft.stopWhenOccupied; rebuild(); }, editable));
            }
            return rows;
        }
        if (draft.mode == LogicChannel.Mode.SAMPLE) {
            var tests = List.of(LogicChannel.Test.AMOUNT, LogicChannel.Test.FE, LogicChannel.Test.ACTIVE);
            rows.add(tiles(tests.stream().map(test -> tile(logicTestName(test), test == LogicChannel.Test.AMOUNT ? "#" : test == LogicChannel.Test.FE ? "⚡" : "✓",
                () -> { selectLogicTest(test); rebuild(); }, draft.test == test)).toList()));
            if (draft.test != LogicChannel.Test.AMOUNT) return rows;
        }
        if (draft.mode == LogicChannel.Mode.RESOURCE || draft.mode == LogicChannel.Mode.SAMPLE || draft.mode == LogicChannel.Mode.SUPPLY) {
            boolean supplyMode = draft.mode == LogicChannel.Mode.SUPPLY;
            rows.add(section("workspace.filters", "Marks and tags"));
            if (!supplyMode) rows.add(tiles(countTypes().stream().map(type -> tile(UiText.type(type), optionIcon(type), () -> {
                if (draft.resource != type) {
                    draft.resource = type;
                    Arrays.fill(draft.marks, null);
                    Arrays.fill(draft.tags, "");
                }
                rebuild();
            }, draft.resource == type)).toList()));
            for (int i = 0; i < (supplyMode ? 2 : 3); i++) {
                int index = i;
                var supplyType = i == 0 ? ValueType.ITEM_AMOUNT : ValueType.FLUID_AMOUNT_MB;
                if (supplyMode) rows.add(FormRow.note(UiText.type(supplyType)));
                rows.add(ghost(draft.markIds[index], supplyMode ? supplyType : null, draft.marks[index], mark -> {
                    if (!supplyMode && mark != null) {
                        var targetType = markAmountType(mark);
                        if (draft.resource != targetType && (Arrays.stream(draft.marks).anyMatch(Objects::nonNull)
                            || Arrays.stream(draft.tags).anyMatch(tag -> !tag.isBlank()))) throw new IllegalArgumentException("RESOURCE_MARK_TYPE_MISMATCH");
                        draft.resource = targetType;
                    }
                    draft.marks[index] = mark;
                }));
                rows.add(input("logic.tag", "Resource tag", () -> draft.tags[index], value -> draft.tags[index] = value, 128));
            }
        } else if (draft.mode == LogicChannel.Mode.STATE || draft.mode == LogicChannel.Mode.DEVICE) {
            var tests = draft.mode == LogicChannel.Mode.STATE ? List.of(LogicChannel.Test.DESTROYED, LogicChannel.Test.MINING)
                : List.of(LogicChannel.Test.FE, LogicChannel.Test.ACTIVE);
            rows.add(tiles(tests.stream().map(test -> tile(logicTestName(test), switch (test) {
                case DESTROYED -> "×"; case MINING -> "⚒"; case FE -> "⚡"; default -> "✓";
            }, () -> { selectLogicTest(test); rebuild(); }, draft.test == test)).toList()));
            rows.add(FormRow.note(logicTestName(draft.test)));
        } else {
            rows.add(FormRow.button(logicTestName(draft.test), () -> choices("Environment", List.of(LogicChannel.Test.TIME,
                LogicChannel.Test.DAY, LogicChannel.Test.NIGHT, LogicChannel.Test.SUNRISE, LogicChannel.Test.SUNSET,
                LogicChannel.Test.CLEAR, LogicChannel.Test.RAIN, LogicChannel.Test.THUNDER), DispatcherManagementScreen::logicTestName,
                this::selectLogicTest), editable));
        }
        if (draft.mode == LogicChannel.Mode.SUPPLY || draft.mode == LogicChannel.Mode.SAMPLE) return rows;
        if (draft.mode == LogicChannel.Mode.DEVICE || draft.mode == LogicChannel.Mode.RESOURCE) {
            rows.add(section("logic.group.comparison", "Comparison"));
            rows.add(FormRow.button(draft.other == null ? tr("logic.compare_single", "Compare with a value")
                : tr("logic.compare_pair", "Compare with: %s", logicEndpointLabel(draft.other)), () -> logicComparisonPicker(cell), editable));
        }
        if (draft.test == LogicChannel.Test.FE || draft.test == LogicChannel.Test.AMOUNT || draft.test == LogicChannel.Test.TIME
            || draft.test == LogicChannel.Test.ACTIVE) {
            var operators = draft.test == LogicChannel.Test.ACTIVE
                ? List.of(LogicChannel.Comparison.EQ, LogicChannel.Comparison.NE) : List.of(LogicChannel.Comparison.values());
            rows.add(tiles(operators.stream().map(value -> {
                var op = Program.Operator.valueOf(value.name());
                return tile(operator(op), optionIcon(op), () -> { draft.comparison = value; rebuild(); }, value == draft.comparison);
            }).toList()));
            if (draft.other == null) {
                if (draft.test == LogicChannel.Test.ACTIVE) rows.add(FormRow.button(draft.threshold.equals("1")
                    ? tr("logic.active", "Active") : tr("logic.inactive", "Inactive"),
                    () -> { draft.threshold = draft.threshold.equals("1") ? "0" : "1"; rebuild(); }, editable));
                else rows.add(input("logic.threshold", "Compare value", () -> draft.threshold, value -> draft.threshold = value, 19));
            }
        }
        rows.add(section("logic.group.redstone", "Redstone output"));
        rows.add(input("logic.redstone", "Redstone 0–15", () -> draft.redstone, value -> draft.redstone = value, 2));
        rows.add(section("logic.group.logic", "Logic output"));
        rows.add(action(draft.logic ? "logic.signal_on" : "logic.signal_off", draft.logic ? "Logic output on" : "Logic output off",
            () -> { draft.logic = !draft.logic; rebuild(); }, editable));
        rows.add(input("logic.ticks", "Duration (ticks)", () -> draft.ticks, value -> draft.ticks = value, 4));
        return rows;
    }

    private void selectLogicTest(LogicChannel.Test test) {
        logicDraft.test = test;
        if (test == LogicChannel.Test.FE || test == LogicChannel.Test.TIME) {
            logicDraft.threshold = "0";
            logicDraft.comparison = LogicChannel.Comparison.GT;
        } else {
            logicDraft.threshold = "1";
            logicDraft.comparison = LogicChannel.Comparison.EQ;
        }
    }

    private static ValueType markAmountType(ResourceMark mark) {
        return switch (mark.type()) {
            case ITEM_KEY -> ValueType.ITEM_AMOUNT;
            case FLUID_KEY -> ValueType.FLUID_AMOUNT_MB;
            case CHEMICAL_KEY -> ValueType.CHEMICAL_AMOUNT;
            default -> throw new IllegalArgumentException("RESOURCE_MARK_TYPE_MISMATCH");
        };
    }

    private void logicComparisonPicker(MatrixCell cell) {
        var type = logicDraft.test == LogicChannel.Test.FE ? ValueType.FE_AMOUNT
            : logicDraft.test == LogicChannel.Test.ACTIVE ? ValueType.BOOL : logicDraft.resource;
        openInline(() -> {
            var rows = new ArrayList<FormRow>();
            rows.add(action("logic.compare_single", "Compare with a value", () -> { logicDraft.other = null; closeInline(); }, editable));
            rows.add(inlineSearch());
            var query = PinyinSearch.query(optionSearch);
            for (var face : deviceFaces(false)) {
                var candidate = new DispatchWorkspace.Placement(cell.channel(), face.device().id(), face.face());
                if (candidate.equals(cell.placement()) || !owned(face.device()) && !isMainNetwork(face)
                    || !matchesDevice(query, face)) continue;
                if (!(logicCells.get(candidate) instanceof LogicChannel.Detector sample) || sample.mode() != LogicChannel.Mode.SAMPLE
                    || sample.test() != logicDraft.test || sample.resource() != null && sample.resource() != type) continue;
                rows.add(FormRow.button(faceTooltip(face), () -> { logicDraft.other = candidate; closeInline(); }, editable));
            }
            return rows;
        });
    }

    private boolean hasLogicOutputs(MatrixCell cell) {
        return logicCells.entrySet().stream().anyMatch(entry -> entry.getKey().channel() == cell.channel()
            && !entry.getKey().equals(cell.placement()) && entry.getValue() instanceof LogicChannel.Detector detector
            && detector.mode() != LogicChannel.Mode.SAMPLE && (detector.logic() || detector.signal() != null));
    }

    private void logicOutputPicker(MatrixCell cell) {
        openInline(() -> {
            var choices = new ArrayList<EditorTile>();
            choices.add(tile(tr("logic.auto_redstone", "Channel redstone"), "↔",
                () -> selectLogicOutput(null, LogicChannel.Output.REDSTONE), logicDraft.other == null));
            var detectors = logicCells.entrySet().stream()
                .filter(entry -> entry.getKey().channel() == cell.channel() && !entry.getKey().equals(cell.placement()))
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(DispatchWorkspace.Placement::toString))).toList();
            for (var entry : detectors) {
                if (entry.getValue() instanceof LogicChannel.Detector detector) {
                    for (var output : LogicChannel.Output.values()) {
                        if (output == LogicChannel.Output.LOGIC && logicDraft.action == LogicChannel.Action.REDSTONE
                            || output == LogicChannel.Output.REDSTONE && detector.signal() == null
                            || output == LogicChannel.Output.LOGIC && !detector.logic()) continue;
                        var caption = tr("logic.from_output", "%s · %s", logicEndpointLabel(entry.getKey()), logicOutputName(output));
                        choices.add(tile(caption, output == LogicChannel.Output.REDSTONE ? "R" : "0/1",
                            () -> selectLogicOutput(entry.getKey(), output),
                            entry.getKey().equals(logicDraft.other) && logicDraft.output == output));
                    }
                }
            }
            return logicChoiceRows(choices);
        });
    }

    private static Component logicOutputName(LogicChannel.Output output) {
        return output == LogicChannel.Output.REDSTONE ? tr("logic.output_redstone", "Redstone")
            : tr("logic.output_boolean", "Logic 0/1");
    }

    private void selectLogicOutput(DispatchWorkspace.Placement source, LogicChannel.Output output) {
        logicDraft.other = source;
        logicDraft.output = output;
        closeInline();
    }

    private static Component logicActionName(LogicChannel.Action action) {
        return tr("logic.action." + action.name().toLowerCase(Locale.ROOT), switch (action) {
            case REDSTONE -> "Send redstone";
            case CHANNEL -> "Channel control";
            case BREAK -> "Break block";
            case PLACE -> "Place";
            case DISPENSE -> "Dispense";
            case DROP -> "Drop";
        });
    }

    private List<FormRow> logicChannelChoices(MatrixCell cell, cn.blockforge.zhizi.client.editor.LogicChannelDraft draft) {
        var channels = new ArrayList<EditorTile>();
        for (int id = 1; id <= DispatchWorkspace.CHANNEL_COUNT; id++) {
            int target = id;
            var kind = channel(target).kind();
            var port = ports.get(LogicChannel.moved(cell.placement(), target));
            if (kind == null || !LogicValues.quantity(kind.type()) || port == null) continue;
            channels.add(tile(channelTitle(target), Integer.toString(target), () -> {
                draft.targetChannel = target;
                draft.changeUnit(port.unit());
                rebuild();
            }, draft.targetChannel == target));
        }
        if (channels.isEmpty()) return List.of(note("logic.no_resource_channels", "No configured resource channels"));
        return logicChoiceRows(channels);
    }

    private List<FormRow> logicChoiceRows(List<EditorTile> choices) {
        var rows = new ArrayList<FormRow>();
        for (int i = 0; i < choices.size(); i += 5) rows.add(tiles(choices.subList(i, Math.min(i + 5, choices.size()))));
        return rows;
    }

    private void chooseLogicSupply(MatrixCell cell, cn.blockforge.zhizi.client.editor.LogicChannelDraft draft) {
        openInline(() -> {
            var choices = new ArrayList<EditorTile>();
            var sources = logicCells.entrySet().stream()
                .filter(entry -> entry.getKey().channel() == cell.channel() && entry.getValue() instanceof LogicChannel.Supply)
                .map(Map.Entry::getKey).sorted(Comparator.comparing(DispatchWorkspace.Placement::toString)).toList();
            for (var source : sources)
                choices.add(tile(logicEndpointLabel(source), "⇥", () -> { draft.supply = source; closeInline(); }, source.equals(draft.supply)));
            return choices.isEmpty() ? List.of(note("logic.no_supply", "No supply device in this channel")) : logicChoiceRows(choices);
        });
    }

    private Component logicEndpointLabel(DispatchWorkspace.Placement cell) {
        if (DispatchWorkspace.MAIN_NETWORK.equals(cell.face())) return tr("workspace.main_network", "ME network");
        for (var face : deviceFaces(false))
            if (face.device().id().equals(cell.endpointId()) && face.face().equals(cell.face())) return faceTooltip(face);
        return endpointName(new EndpointRef.Interface(cell.endpointId(), DispatchWorkspace.BASE_FACE.equals(cell.face())
            ? null : EndpointRef.Face.valueOf(cell.face().toUpperCase(Locale.ROOT))));
    }

    private FormRow unitRow(DispatchWorkspace.ChannelKind kind, long selected, java.util.function.LongConsumer change) {
        return tiles(DispatchWorkspace.units(kind).stream().map(unit ->
            tile(unitLabel(kind, unit), unitSymbol(kind, unit), () -> {
                change.accept(unit);
                rebuild();
            }, unit == selected)).toList());
    }

    private static String unitSymbol(DispatchWorkspace.ChannelKind kind, long unit) {
        return switch (kind) {
            case ITEM -> unit <= 64 ? Long.toString(unit) : unit / 64 + "×";
            case FLUID, CHEMICAL -> unit == 1 ? "mB" : unit == 1000 ? "B" : "kB";
            case ENERGY -> unit == 1 ? "FE" : unit == 1000 ? "kFE" : "MFE";
            case SOURCE -> unit == 1 ? "S" : unit == 1000 ? "kS" : "MS";
            case MANA -> unit == 1 ? "M" : unit == 1000 ? "kM" : "MM";
            case REDSTONE, LOGIC -> "1";
        };
    }

    private static Component unitLabel(DispatchWorkspace.ChannelKind kind, long unit) {
        return tr("workspace.chosen_unit", "Unit: %s", unitSymbol(kind, unit));
    }

    private DispatchWorkspace.Port portFor(MatrixCell cell) {
        if (cell.device() == null) return null;
        var port = ports.get(cell.placement());
        return port != null && supportsPort(cell.placement(), port) ? port : null;
    }

    private static ValueType kindType(DispatchWorkspace.ChannelKind kind) {
        return kind.type();
    }

    private static Component kindName(DispatchWorkspace.ChannelKind kind) {
        if (kind == DispatchWorkspace.ChannelKind.LOGIC) return tr("logic.kind", "Logic");
        return kind == null ? tr("workspace.choose_kind", "Choose a resource icon") : UiText.type(kindType(kind));
    }

    private static Component modeName(DispatchWorkspace.IoMode mode) {
        if (mode == null) return tr("workspace.port_off", "Off");
        return mode == DispatchWorkspace.IoMode.EXTRACT ? tr("workspace.extract", "Extract from machine")
            : tr("workspace.insert", "Insert into machine");
    }

    private MatrixButton inspectorIcon(Component caption, Component tooltip, int x, int y, Runnable action, boolean selected, int color) {
        return inspectorIcon(caption, tooltip, x, y, 19, action, selected, color);
    }

    private MatrixButton inspectorIcon(Component caption, Component tooltip, int x, int y, int width, Runnable action, boolean selected, int color) {
        var widget = new MatrixButton(x, y, width, 17, caption, action, selected, color);
        widget.setTooltip(Tooltip.create(tooltip));
        inspectorWidgets.add(addRenderableWidget(widget));
        widget.active = editable;
        if (editable) locked.add(widget);
        return widget;
    }

    private void channelIcons(int x, int y) {
        int offset = 0;
        var setting = channel(selectedChannel);
        int id = selectedChannel;
        var kinds = DispatchWorkspace.ChannelKind.values();
        int step = (inspectorWidth() - 8) / kinds.length;
        for (var kind : kinds) {
            var dependency = switch (kind) {
                case SOURCE -> MagicSupport.available(Magic.SOURCE) ? null
                    : tr("workspace.source_dependency", "Requires a compatible Ars Nouveau installation.");
                case MANA -> MagicSupport.available(Magic.MANA) ? null
                    : tr("workspace.mana_dependency", "Requires a compatible Botania installation.");
                default -> null;
            };
            var caption = kindName(kind);
            var tooltip = dependency == null ? caption : caption.copy().append("\n").append(dependency);
            var widget = inspectorIcon(caption, tooltip, x + offset, y, step - 1,
                () -> {
                    apply(new EditCommand.SetWorkspaceChannel(id, setting.name(), setting.enabled(), kind));
                }, kind == setting.kind(), 0);
            widget.iconOnly = true;
            widget.kind = kind;
            if (dependency != null || (kind == DispatchWorkspace.ChannelKind.CHEMICAL && !chemicalAvailable())) {
                widget.active = false;
                locked.remove(widget);
            }
            offset += step;
        }
    }

    private void portIcons(int x, int y) {
        var cell = inspectedCell;
        var kind = channel(cell.channel()).kind();
        if (kind == null || portDraft == null || !owned(cell.device().device())
            || isMainNetwork(cell.device()) && !supportsMainNetwork(cell.device(), kindType(kind))) return;
        var draft = portDraft;
        inspectorIcon(Component.literal("↑"), modeName(DispatchWorkspace.IoMode.EXTRACT), x, y,
            () -> {
                if (draft.mode == null && kind.filterable())
                    draft.tagOutput = false;
                draft.mode = DispatchWorkspace.IoMode.EXTRACT;
                queuePort(cell, draft, 0);
                rebuild();
            }, draft.mode == DispatchWorkspace.IoMode.EXTRACT, 0xFF527958);
        inspectorIcon(Component.literal("↓"), modeName(DispatchWorkspace.IoMode.INSERT), x + 22, y,
            () -> { draft.mode = DispatchWorkspace.IoMode.INSERT; queuePort(cell, draft, 0); rebuild(); }, draft.mode == DispatchWorkspace.IoMode.INSERT, 0xFF596D99);
        inspectorIcon(Component.literal("×"), modeName(null), x + 44, y, () -> {
            portDraft = new PortDraft(null, channel(cell.channel()).unit(), isMainNetwork(cell.device()));
            queuePort(cell, portDraft, 0);
            rebuild();
        }, draft.mode == null, 0);
    }

    private static void drawKind(GuiGraphicsExtractor graphics, DispatchWorkspace.ChannelKind kind, int x, int y) {
        switch (kind) {
            case LOGIC -> {
                graphics.fill(x, y+1, x+10, y+9, 0xFF203C39);
                graphics.outline(x+1, y+2, 3, 4, 0xFF84E8B0);
                graphics.fill(x+6, y+4, x+7, y+8, 0xFFDAFFC1);
                graphics.fill(x+5, y+4, x+7, y+5, 0xFFDAFFC1);
                graphics.fill(x+2, y+7, x+5, y+8, 0xFF478B79);
                graphics.fill(x+7, y+2, x+9, y+3, 0xFF478B79);
            }
            case ITEM -> {
                graphics.fill(x+1,y+3,x+9,y+9,0xFF5D4831);
                graphics.fill(x+3,y+1,x+7,y+3,0xFFEED293);
                graphics.fill(x+1,y+3,x+9,y+4,0xFFC7A367);
                graphics.fill(x+2,y+4,x+5,y+8,0xFFB88E55);
                graphics.fill(x+5,y+4,x+8,y+8,0xFF88643B);
            }
            case FLUID -> {
                graphics.fill(x+4,y+1,x+6,y+8,0xFF4789CE);
                graphics.fill(x+3,y+3,x+7,y+9,0xFF4789CE);
                graphics.fill(x+2,y+5,x+8,y+8,0xFF4789CE);
                graphics.fill(x+3,y+5,x+5,y+7,0xFFC8E7FF);
            }
            case CHEMICAL -> {
                graphics.fill(x+2,y+2,x+7,y+3,0xFF939DA7);
                graphics.fill(x+6,y+2,x+9,y+4,0xFFD8E0E8);
                graphics.fill(x+4,y+4,x+8,y+5,0xFFF0F3F8);
                graphics.fill(x+1,y+5,x+5,y+6,0xFFBDC8D0);
                graphics.fill(x+1,y+6,x+3,y+8,0xFF89929E);
                graphics.fill(x+3,y+8,x+7,y+9,0xFFDAE1E9);
                graphics.fill(x+5,y+6,x+8,y+7,0xFFB2BEC6);
            }
            case ENERGY -> {
                graphics.fill(x+5,y+1,x+8,y+3,0xFFFFFBCC);
                graphics.fill(x+4,y+3,x+7,y+5,0xFFFFDE63);
                graphics.fill(x+2,y+5,x+8,y+6,0xFFFFBA38);
                graphics.fill(x+5,y+6,x+7,y+8,0xFFFFD64C);
                graphics.fill(x+4,y+8,x+5,y+10,0xFFE6992A);
            }
            case SOURCE -> {
                graphics.fill(x+3,y+2,x+7,y+8,0xFFA24ED4);
                graphics.fill(x+2,y+4,x+8,y+6,0xFFBE77F4);
                graphics.fill(x+4,y+3,x+6,y+5,0xFFF3C8FF);
            }
            case MANA -> {
                graphics.fill(x+4,y+1,x+6,y+9,0xFF43C5BB);
                graphics.fill(x+1,y+4,x+9,y+6,0xFF43C5BB);
                graphics.fill(x+3,y+3,x+7,y+7,0xFF9FF9E5);
            }
            case REDSTONE -> {
                graphics.fill(x+4,y+5,x+6,y+9,0xFF9B6950);
                graphics.fill(x+3,y+2,x+7,y+6,0xFFE83435);
                graphics.fill(x+4,y+1,x+6,y+3,0xFFFF7375);
                graphics.fill(x+4,y+3,x+6,y+5,0xFFFFC18E);
            }
        }
    }

    private void rebuildLogicArea() {
        logicWidgets.forEach(this::removeWidget);
        logicWidgets.clear();
        if (!workspaceOpen || !programmer()) return;
        for (int i = 0; i < 2; i++) {
            boolean variable = i == 0;
            int x = leftPos + EDITOR_LIST_X + i * 46;
            int y = topPos + LOGIC_Y;
            var chip = new MatrixButton(x, y, 44, 17,
                variable ? tr("workspace.variable_cell", "%s", "ƒ") : tr("workspace.rule_cell", "%s", "⇢"),
                () -> newEntry(variable), editingEntry && (variable ? variableDraft != null : ruleDraft != null),
                variable ? 0xFF4B797B : 0xFFA16E44);
            var caption = variable ? tr("tab.variables", "Variable") : tr("tab.rules", "Rule");
            chip.glyph = font.plainSubstrByWidth(caption.getString(), 38);
            chip.setTooltip(Tooltip.create(variable
                ? tr("logic.variable_tip", "Store a value or expression that other cards can reference.")
                : tr("logic.rule_tip", "Gate a device channel with an enabled or disabled Boolean rule.")));
            chip.active = editable;
            logicWidgets.add(addRenderableWidget(chip));
        }
        if (!editingEntry) return;
        var search = new EditBox(font, leftPos + EDITOR_LIST_X, topPos + 69, EDITOR_X - EDITOR_LIST_X - 8, 16,
            tr("workspace.logic_search", "Find logic"));
        search.setHint(tr("workspace.logic_search", "Find logic"));
        search.setMaxLength(64);
        search.setValue(paletteSearch);
        search.setResponder(value -> {
            paletteSearch = value;
            paletteScroll = 0;
            rebuildLogicPalette();
        });
        logicWidgets.add(addRenderableWidget(search));
        rebuildLogicPalette();
    }

    private final List<AbstractWidget> paletteWidgets = new ArrayList<>();

    private void rebuildLogicPalette() {
        paletteWidgets.forEach(widget -> {
            removeWidget(widget);
            logicWidgets.remove(widget);
            locked.remove(widget);
        });
        paletteWidgets.clear();
        var node = activeExpression();
        if (node == null) return;
        boolean condition = ruleDraft != null && node == ruleDraft.condition;
        var entries = new ArrayList<PaletteEntry>();
        entries.add(new PaletteEntry(mode(ExpressionDraft.Mode.REFERENCE), "↗", 0xFF9FA9C4,
            node.mode == ExpressionDraft.Mode.REFERENCE, () -> {
                changeMode(node, ExpressionDraft.Mode.REFERENCE);
                variablePicker(node);
            }));
        for (var type : ExpressionDraft.availableTypes()) {
            if (condition && type != ValueType.BOOL) continue;
            entries.add(new PaletteEntry(tr(type == ValueType.ITEM_KEY || type == ValueType.FLUID_KEY || type == ValueType.CHEMICAL_KEY
                ? "logic.resource_value" : "logic.literal_value", type == ValueType.ITEM_KEY || type == ValueType.FLUID_KEY || type == ValueType.CHEMICAL_KEY
                ? "Resource identity: %s" : "Fixed value: %s", UiText.type(type)), optionIcon(type), 0xFFACA3B8,
                node.mode == ExpressionDraft.Mode.LITERAL && node.type == type, () -> setPaletteType(node, type, false)));
        }
        for (var type : readTypes()) {
            if (condition) break;
            entries.add(new PaletteEntry(tr("read_type", "Read: %s", UiText.type(type)), "↓", 0xFF84A09F,
                node.mode == ExpressionDraft.Mode.READ && node.type == type, () -> setPaletteType(node, type, true)));
        }
        for (var op : EDITOR_OPERATORS) {
            if (condition && !ExpressionDraft.Node.comparisonOperator(op)
                && op != Program.Operator.AND && op != Program.Operator.OR && op != Program.Operator.NOT) continue;
            entries.add(new PaletteEntry(operator(op), paletteOperatorIcon(op), ExpressionDraft.Node.comparisonOperator(op) ? 0xFFBDAA6C : 0xFF9297B9,
                node.mode == ExpressionDraft.Mode.OPERATION && node.operator == op, () -> {
                    changeOperator(node, op);
                }));
        }
        var query = PinyinSearch.query(paletteSearch);
        var matches = entries.stream().filter(entry -> PinyinItemSearch.matchesLabel(query, entry.label())).toList();
        paletteTotal = matches.size();
        paletteScroll = Math.clamp(paletteScroll, 0, Math.max(0, paletteTotal - visiblePaletteRows()));
        for (int i = paletteScroll; i < Math.min(paletteScroll + visiblePaletteRows(), paletteTotal); i++) {
            var entry = matches.get(i);
            var option = new MatrixButton(leftPos + EDITOR_LIST_X, topPos + PALETTE_TOP + (i - paletteScroll) * PALETTE_PITCH,
                EDITOR_X - EDITOR_LIST_X - 12, 16, entry.label(), entry.choose(), entry.selected(), entry.color());
            option.glyph = font.plainSubstrByWidth(entry.icon() + "  " + entry.label().getString(), option.getWidth() - 6);
            option.setTooltip(Tooltip.create(entry.label()));
            option.active = editable;
            paletteWidgets.add(option);
            logicWidgets.add(addRenderableWidget(option));
            if (editable) locked.add(option);
        }
        updateLocks();
    }

    private static String paletteOperatorIcon(Program.Operator op) {
        return switch (op) {
            case AND -> "∧";
            case OR -> "∨";
            case NOT -> "¬";
            case EQ -> "=";
            case NE -> "≠";
            case LT -> "<";
            case LE -> "≤";
            case GT -> ">";
            case GE -> "≥";
            case ADD -> "+";
            case SUBTRACT -> "−";
            case MULTIPLY -> "×";
            case DIVIDE -> "÷";
            default -> "ƒ";
        };
    }

    private void setPaletteType(ExpressionDraft.Node node, ValueType type, boolean reading) {
        var next = reading ? ExpressionDraft.Mode.READ : ExpressionDraft.Mode.LITERAL;
        boolean changedMode = node.mode != next;
        node.mode = next;
        if (reading) {
            node.selectReadType(type);
            if (node.endpoint.isEmpty()) setCellReadSource(node);
        } else if (changedMode || node.type != type) {
            node.resetLiteral(type);
        }
        expressionChanged(node);
        closeInline();
    }

    private ExpressionDraft.Node activeExpression() {
        if (!operandPath.isEmpty()) return operandPath.peek();
        return variableDraft != null ? variableDraft.definition : ruleDraft == null ? null : ruleDraft.condition;
    }

    private void changeOperator(ExpressionDraft.Node node, Program.Operator operator) {
        if (node.mode == ExpressionDraft.Mode.OPERATION && operator == node.operator) return;
        boolean newComparison = ExpressionDraft.Node.comparisonOperator(operator)
            && (node.mode != ExpressionDraft.Mode.OPERATION || !ExpressionDraft.Node.comparisonOperator(node.operator));
        if (node.mode != ExpressionDraft.Mode.OPERATION) node.children.clear();
        node.mode = ExpressionDraft.Mode.OPERATION;
        if (ExpressionDraft.Node.comparisonOperator(operator)) {
            node.compare(operator);
            if (newComparison) for (var child : node.children) {
                child.mode = ExpressionDraft.Mode.READ;
                child.selectReadType(ValueType.REDSTONE_LEVEL);
            }
        }
        else {
            node.operator = operator;
            node.ensureChildren();
            var type = switch (operator) {
                case AND, OR, NOT -> ValueType.BOOL;
                case MAX_SIGNAL -> ValueType.REDSTONE_LEVEL;
                default -> ValueType.INT64;
            };
            for (var child : node.children) {
                if (child.mode == ExpressionDraft.Mode.LITERAL && child.type != type
                    && !(type == ValueType.INT64 && child.type == ValueType.DECIMAL)) child.resetLiteral(type);
            }
        }
        expressionChanged(node);
        closeInline();
    }

    private record CellDraftKey(DispatchWorkspace.Placement placement, boolean variable) {}
    private record CellDraft(DraftEditorModel.DraftState state, EntryDraft.Variable variable, EntryDraft.Rule rule) {}
    private final Map<CellDraftKey, CellDraft> cellDrafts = new HashMap<>();
    private CellDraftKey activeCellDraft;

    private void rememberCellDraft() {
        if (activeCellDraft == null) return;
        if (model.dirty()) {
            cellDrafts.put(activeCellDraft, new CellDraft(model.saveDraft(), variableDraft, ruleDraft));
        } else {
            cellDrafts.remove(activeCellDraft);
        }
    }

    private void openCellDraft(MatrixCell cell, ManagementSnapshot.Row row) {
        if (mutationBusy()) return;
        rememberCellDraft();
        var key = new CellDraftKey(cell.placement(), cell.variable());
        var saved = cellDrafts.get(key);
        activeCellDraft = key;
        if (saved != null) {
            model.restoreDraft(saved.state());
            variableDraft = saved.variable();
            ruleDraft = saved.rule();
            selectedRule = ruleDraft == null ? null : ruleDraft.id;
            draftPlacement = cell.placement();
            resumeDraft();
            return;
        }
        model.clearDraft();
        variableDraft = null;
        ruleDraft = null;
        if (row == null) newEntry(cell.variable());
        else openEntry(cell.variable(), row.id());
    }

    private JsonArray deviceSfmLabels(DeviceFace face) {
        if (isMainNetwork(face)) return mainNetwork.getAsJsonArray("meSfmLabels");
        var details = deviceDetails.get(face.device().id());
        return details == null ? null : details.getAsJsonArray("sfmLabels");
    }

    private boolean matchesDevice(PinyinSearch.Query query, DeviceFace face) {
        var row = face.device();
        if (query.matches(row.name() + " " + row.id() + " " + friendly(row.state()))) return true;
        var labels = deviceSfmLabels(face);
        if (labels != null) for (var label : labels) if (query.matches(label.getAsString())) return true;
        if (isMainNetwork(face)) {
            return PinyinItemSearch.matchesLabel(query, tr("workspace.main_network", "Main ME network"));
        }
        var stack = machineStack(face);
        return !stack.isEmpty() && PinyinItemSearch.matchesLabel(query, stack.getHoverName());
    }
    private void managementForm(){
        stack.clear();
        show("Management",()->{
            var rows=new ArrayList<FormRow>();rows.add(action("matrix.dispatcher","Dispatcher / access",this::dispatcherForm,model.selection()!=null));
            rows.add(action("connections.title","Connections / input and output",this::connectionForm,model.selection()!=null));
            if (!programmer()) {
                rows.add(input("workspace.panel_name", "Panel name", () -> fields.getOrDefault("panel-name", panelName),
                    value -> fields.put("panel-name", value), 64));
                rows.add(action("rename", "Rename", () -> apply(new EditCommand.Rename(
                    menu.openData().anchor().instanceId(), fields.getOrDefault("panel-name", panelName))), editable));
            }

            rows.add(action("tab.discover","Dispatchers",()->{pageOffset=0;queue(ManagementRequest.Operation.DISCOVER,null,0);show("Dispatchers",()->{var out=new ArrayList<FormRow>();for(var row:dispatchers.values())out.add(FormRow.button(Component.literal(row.name()),()->select(row.id()),true));return out;},true);},true));
            rows.add(action("tab.diagnostics","Diagnostics",()->{queue(ManagementRequest.Operation.DIAGNOSTICS,null,0);show("Diagnostics",()->{var out=new ArrayList<FormRow>();for(var entry:diagnostics.entrySet())if(entry.getValue().isJsonPrimitive())out.add(FormRow.note(tr("diagnostic."+entry.getKey(),entry.getKey()+": %s",friendly(entry.getValue().getAsString()))));return out;},true);},true));
            rows.add(action("tab.resources","Resources",()->{pageOffset=0;queue(ManagementRequest.Operation.RESOURCES,null,0);show("Resources",this::recoveryResourceRows,true);},true));
            if (cn.blockforge.zhizi.compat.sfm.SfmLabels.available())
                rows.add(FormRow.button(codeText("export", "Copy SFM code"), () -> {
                    pageOffset = 0;
                    queue(ManagementRequest.Operation.SFM_EXPORT, null, 0);
                }, model.selection() != null));
            rows.add(action(programEnabled?"disable_program":"enable_program",programEnabled?"Disable program":"Enable program",()->apply(new EditCommand.SetProgramEnabled(!programEnabled)),editable));
            return rows;
        },false);
    }
    private void connectionForm(){
        queue(ManagementRequest.Operation.DIAGNOSTICS,null,0);
        show("Connections",this::connectionRows,true);
    }
    private List<FormRow> connectionRows(){
        var rows=new ArrayList<FormRow>();
        rows.add(note("connections.auto","Six faces identify their roles automatically"));
        rows.add(note("connections.input_hint","Main network → any dispatcher face"));
        rows.add(note("connections.output_hint","Another face → separate cable → logic interfaces"));
        if(diagnostics.has("ports"))for(var element:diagnostics.getAsJsonArray("ports")){
            var port=element.getAsJsonObject();
            rows.add(FormRow.button(tr("connections.face","%s · %s",friendly(text(port,"face")),friendly(text(port,"role"))),
                ()->show("Port",()->List.of(
                    FormRow.note(tr("connections.face","%s · %s",friendly(text(port,"face")),friendly(text(port,"role")))),
                    FormRow.note(tr("connections.connected","Physical connection: %s",friendly(text(port,"connected")))),
                    FormRow.note(tr("connections.booted","Network started: %s",friendly(text(port,"booted")))),
                    FormRow.note(tr("connections.powered","AE power available: %s",friendly(text(port,"powered")))),
                    FormRow.note(tr("connections.channel","Channel required / satisfied: %s / %s",friendly(text(port,"requiresChannel")),friendly(text(port,"channelSatisfied")))),
                    FormRow.note(tr("connections.fault","Diagnosis: %s",friendly(text(port,"fault"))))),true),true));
        }
        rows.add(note("connections.isolation","Input and output cables must stay separate"));
        rows.add(note("connections.resources","Machine resources use interface source / target rules"));
        rows.add(action("refresh","Refresh",()->queue(ManagementRequest.Operation.DIAGNOSTICS,null,0),true));
        return rows;
    }
    private void openEntry(boolean variable,UUID id){openingEntry=id;if(!variable)selectedRule=id;pageOffset=0;queue(variable?ManagementRequest.Operation.GET_VARIABLE:ManagementRequest.Operation.GET_RULE,id,0);}
    private boolean recoveryMutation;
    private List<FormRow> recoveryResourceRows(){
        var rows=new ArrayList<FormRow>();
        rows.add(FormRow.note(tr("resource_state","Resources: %s",value(resources,"status"))));
        rows.add(FormRow.note(tr("recovery.capacity","Capacity: %s item slots · %s × %s mB · %s FE",
            value(resources,"itemSlots"),value(resources,"fluidPartitions"),value(resources,"fluidPartitionMB"),value(resources,"feCapacity"))));
        rows.add(FormRow.note(tr("pending_count","Pending operations: %s",value(resources,"pendingCount"))));
        rows.add(FormRow.note(tr("obligation_count","Recovery obligations: %s",value(resources,"obligationCount"))));
        rows.add(note("recovery.pending","Pending resources · select to choose a current target"));
        for(var entry:resourceArray("pending")) {
            var pending=entry.getAsJsonObject();boolean quarantine=pending.has("quarantined")&&pending.get("quarantined").getAsBoolean();
            String summary=text(pending,"key")+" · "+text(pending,"amount")+" "+text(pending,"unit")+" · "+text(pending,"opId").substring(0,8);
            rows.add(FormRow.button(Component.literal(summary+(quarantine?" · "+tr("recovery.quarantine","Quarantined").getString():"")),
                ()->show("Recovery target",()->recoveryTargetRows(pending),true),owner&&editable&&!quarantine));
        }
        if(resourceArray("pending").isEmpty())rows.add(note("recovery.no_pending","No pending resources on this page"));
        for(var entry:resourceArray("obligations")) {
            var obligation=entry.getAsJsonObject();rows.add(FormRow.note(tr("recovery.obligation","Quarantined obligation: %s · %s %s",
                text(obligation,"key"),text(obligation,"amount"),text(obligation,"unit"))));
        }
        rows.add(note("recovery.orphans","Owner orphan records · claim into this empty dispatcher"));
        if(!owner)rows.add(note("recovery.owner_only","Only the dispatcher owner can list or claim recovery records"));
        for(var entry:resourceArray("records")) {
            var record=entry.getAsJsonObject();
            rows.add(FormRow.button(tr("recovery.claim","Claim record %s · revision %s",text(record,"recordId").substring(0,8),text(record,"revision")),()->
                confirm("recovery.claim_confirm","Claim this sealed record? Programs stay disabled; interface claims and modes stay unchanged.",()->
                    recoveryApply(new EditCommand.ClaimRecovery(UUID.fromString(text(record,"recordId")),UUID.fromString(text(record,"nonce"))))),owner&&editable));
        }
        if(owner&&resourceArray("records").isEmpty())rows.add(note("recovery.no_orphans","No owner orphan records on this page"));
        rows.add(note("ae_separate","Secondary supply ledger · raw AE (separate from FE)"));
        if(resources.has("ae")){
            var ae=resources.getAsJsonObject("ae");rows.add(FormRow.note(Component.literal(friendly(text(ae,"status")))));
            for(String field:List.of("extracted","accepted","refunded","pending"))rows.add(FormRow.note(tr("ae."+field,field+": %s AE",value(ae,field))));
        }
        rows.add(note("recovery.receipts","Actual receipts · precise resource units"));
        for(var entry:resourceArray("receipts")) {
            var receipt=entry.getAsJsonObject();rows.add(FormRow.note(Component.literal(text(receipt,"key")+" · "+text(receipt,"unit")+" · "+text(receipt,"operation").substring(0,8))));
            rows.add(FormRow.note(tr("recovery.receipt_totals","Extracted %s · delivered %s · returned %s · pending %s",
                text(receipt,"extracted"),text(receipt,"delivered"),text(receipt,"returned"),text(receipt,"pending"))));
        }
        return rows;
    }
    private JsonArray resourceArray(String field){return resources.has(field)&&resources.get(field).isJsonArray()?resources.getAsJsonArray(field):new JsonArray();}
    private List<FormRow> recoveryTargetRows(JsonObject pending){
        var rows=new ArrayList<FormRow>();
        rows.add(FormRow.note(Component.literal(text(pending,"key")+" · "+text(pending,"amount")+" "+text(pending,"unit"))));
        rows.add(note("recovery.target_hint","Choose a current authorized target. Delivery never extracts or refunds the old source."));
        for(var entry:resourceArray("targets")) {
            var target=entry.getAsJsonObject();if(!"interface".equals(text(target,"kind")))continue;UUID id=UUID.fromString(text(target,"id"));var device=endpoints.get(id);if(device==null||!owned(device))continue;
            boolean available=target.has("available")&&target.get("available").getAsBoolean();EndpointRef ref=new EndpointRef.Interface(id);
            rows.add(FormRow.button(Component.literal(text(target,"name")+" · "+text(target,"id").substring(0,8)),()->
                confirm("recovery.deliver_confirm","Deliver pending resources to this target now? Only actual acceptance is settled.",()->
                    recoveryApply(new EditCommand.DeliverRecovered(UUID.fromString(text(pending,"opId")),UUID.randomUUID(),pending.get("amount").getAsLong(),ref))),
                owner&&editable&&available));
        }
        if(resourceArray("targets").isEmpty())rows.add(note("recovery.no_targets","No current authorized targets. Bind an interface, then refresh Resources."));
        rows.add(action("recovery.targets_previous","Previous target page",()->{pageOffset=Math.max(0,resourceOffset-32);queue(ManagementRequest.Operation.RESOURCES,null,0);},resourceOffset>0));
        rows.add(action("recovery.targets_next","Next target page",()->{pageOffset=resourceOffset+32;queue(ManagementRequest.Operation.RESOURCES,null,0);},resourceOffset+32<resourceTotal));
        rows.add(action("recovery.refresh","Refresh current recovery targets",()->{pageOffset=resourceOffset;queue(ManagementRequest.Operation.RESOURCES,null,0);show("Resources",this::recoveryResourceRows,false);},true));
        return rows;
    }
    private void recoveryApply(EditCommand command){
        if(!owner||!writable())return;
        show("Resources", this::recoveryResourceRows, false);
        recoveryMutation = true;
        apply(command);
        if (!mutationBusy()) recoveryMutation = false;
    }
    private void select(UUID target){
        if(now()<mutationCooldown){localError="REFRESH_COOLDOWN";return;}
        Runnable select = () -> {
            if (mutationBusy()) return;
            if (model.waiting()) deferredSelection = target;
            else send(ManagementRequest.Operation.SELECT, target, new JsonObject());
            updateLocks();
        };
        if(model.dirty())confirm("discard_selection","Switch dispatcher and discard this local draft?",select);else select.run();
    }
    private void readProgrammingCard() {
        var stack = menu.readCard();
        if (ItemStack.matches(lastReadCard, stack)) return;
        lastReadCard = stack.copy();
        if (stack.isEmpty() || minecraft == null || minecraft.level == null) {
            if (workspaceOpen) newEntry(true);
            return;
        }
        var card = cn.blockforge.zhizi.item.DispatchCardItem.read(stack, minecraft.level.registryAccess());
        if (card == null) {
            localError = "INVALID_CARD";
            return;
        }
        model.clearDraft();
        variableDraft = null;
        ruleDraft = null;
        selectedRule = null;
        operandPath.clear();
        this.stack.clear();
        draftPlacement = null;
        if (card.variable() != null) {
            model.openVariable(card.variable());
            variableDraft = new EntryDraft.Variable(card.variable());
            show("Variable", this::variableForm, false);
        } else {
            model.openRule(card.rule());
            ruleDraft = new EntryDraft.Rule(card.rule());
            selectedRule = card.id();
            show("Rule", this::ruleForm, false);
        }
    }

    private void newEntry(boolean variable) {
        stack.clear();
        queued = null;
        openingEntry = null;
        draftPlacement = null;
        operandPath.clear();
        if (variable) {
            var value = new Program.Variable(UUID.randomUUID(), tr("matrix.default_variable", "Variable").getString(),
                ValueType.BOOL, ExpressionDraft.literal(UUID.randomUUID(), ValueType.BOOL, "true"));
            model.openVariable(value);
            variableDraft = new EntryDraft.Variable(value);
            ruleDraft = null;
            selectedRule = null;
            show("Variable", this::variableForm, false);
        } else {
            var value = new Program.Rule(UUID.randomUUID(), tr("matrix.default_rule", "New rule").getString(),
                true, 0, Program.DEFAULT_INTERVAL_TICKS, ExpressionDraft.literal(UUID.randomUUID(), ValueType.BOOL, "true"),
                List.of(), Program.Trigger.LEVEL);
            model.openRule(value);
            ruleDraft = new EntryDraft.Rule(value);
            selectedRule = value.id();
            variableDraft = null;
            show("New rule", this::ruleForm, false);
        }
    }

    private void resumeDraft() {
        stack.clear();
        show(variableDraft != null ? "Variable" : "Rule", variableDraft != null ? this::variableForm : this::ruleForm, false);
    }

    private void cancelDraft() {
        confirm("cancel_confirm", "Discard unsaved field changes?", () -> {
            model.clearDraft();
            variableDraft = null;
            ruleDraft = null;
            draftPlacement = null;
            fields.keySet().removeIf(key -> key.startsWith("pulse:"));
            if (programmer() && workspaceOpen) {
                lastReadCard = ItemStack.EMPTY;
                if (menu.readCard().isEmpty()) newEntry(true);
                else readProgrammingCard();
            } else selectInspector();
        });
    }

    private void submit() {
        if (!programmer() || !writable()) return;
        UUID id = variableDraft != null ? variableDraft.id : ruleDraft != null ? ruleDraft.id : null;
        if (id == null) return;
        if (!id.equals(cn.blockforge.zhizi.item.DispatchCardItem.id(menu.readCard()))
            && !cn.blockforge.zhizi.item.DispatchCardItem.canEncode(menu.paper())) {
            localError = "VARIABLE_CARD_REQUIRED";
            return;
        }
        try {
            if (variableDraft != null) {
                var value = variableDraft.build(this::key);
                model.changeVariable(value);
                apply(new EditCommand.PutVariable(value));
            } else if (ruleDraft != null) {
                var value = ruleDraft.build(this::key);
                model.changeRule(value);
                apply(new EditCommand.PutRule(value));
            }
        } catch (RuntimeException invalid) {
            localError = code(invalid);
        }
    }

    private void dispatcherForm(){
        UUID id=model.selection();fields.putIfAbsent("dispatcher_name","");fields.putIfAbsent("acl_player","");editingEntry=false;
        show(tr("matrix.dispatcher","Dispatcher / access").getString(),()->{
            var rows=new ArrayList<FormRow>();rows.add(FormRow.note(Component.literal(id.toString())));
            rows.add(input("name","Name",()->fields.get("dispatcher_name"),s->fields.put("dispatcher_name",s),64));
            rows.add(action("rename","Rename on server",()->apply(new EditCommand.Rename(id,fields.get("dispatcher_name"))),editable));
            rows.add(input("player_uuid","Player UUID",()->fields.get("acl_player"),s->fields.put("acl_player",s),36));
            rows.add(action("grant_view","Grant view",()->apply(new EditCommand.GrantAccess(id,UUID.fromString(fields.get("acl_player")),AccessPolicy.Permission.VIEW)),owner));
            rows.add(action("grant_edit","Grant edit",()->apply(new EditCommand.GrantAccess(id,UUID.fromString(fields.get("acl_player")),AccessPolicy.Permission.EDIT)),owner));
            rows.add(action("revoke","Revoke access",()->apply(new EditCommand.RevokeAccess(id,UUID.fromString(fields.get("acl_player")))),owner));return rows;
        },true);
    }
    private void deviceForm(DeviceFace face) {
        var device = face.device();
        String nameKey = device.id() + ":name";
        fields.putIfAbsent(nameKey, device.name());
        show("Device", () -> {
            var rows = new ArrayList<FormRow>();
            var current = endpoints.getOrDefault(device.id(), device);
            rows.add(FormRow.note(faceTooltip(face)));
            rows.add(note("workspace.base_direction", "Device direction"));
            rows.add(FormRow.note(Component.empty()));
            rows.add(note("workspace.added_directions", "Extra direction rows"));
            rows.add(FormRow.note(Component.empty()));
            rows.add(input("name", "Name", () -> fields.get(nameKey), value -> fields.put(nameKey, value), 64));
            rows.add(action("rename", "Rename", () -> apply(new EditCommand.Rename(device.id(), fields.get(nameKey))), current.editable()));
            return rows;
        }, false);
    }

    private void queueDirection(UUID endpoint, String direction, Set<String> extra) {
        if (!editable) return;
        directionEdits.put(endpoint, new EditCommand.SetDeviceDirections(endpoint, direction, Set.copyOf(extra)));
        rebuild();
    }

    private boolean directionRequestPending() {
        var pending = model.pending();
        return pending != null && pending.operation() == ManagementRequest.Operation.APPLY
            && "workspace_device".equals(text(pending.command(), "kind"));
    }

    private EditCommand.SetDeviceDirections pendingDirection(UUID endpoint) {
        var queued = directionEdits.get(endpoint);
        if (queued != null) return queued;
        var pending = model.pending();
        if (pending != null && pending.operation() == ManagementRequest.Operation.APPLY
            && "workspace_device".equals(text(pending.command(), "kind"))
            && commandCodec().decode(pending.command()) instanceof EditCommand.SetDeviceDirections directions
            && directions.endpointId().equals(endpoint)) return directions;
        return null;
    }

    private void directionIcons(DeviceFace face) {
        UUID endpoint = face.device().id();
        var details = deviceDetails.getOrDefault(endpoint, new JsonObject());
        var pending = pendingDirection(endpoint);
        String initial = pending == null ? defaultFace(details) : pending.defaultFace();
        var added = pending == null ? extraFaces(details) : pending.addedFaces();
        int x = inspectorX(), startY = topPos + INSPECTOR_TOP;
        var defaultOptions = new ArrayList<>(FACE_ORDER);
        defaultOptions.addFirst(DispatchWorkspace.BASE_FACE);
        int defaultRow = 2 - scroll;
        if (defaultRow >= 0 && defaultRow < visibleInspectorRows()) for (int index = 0; index < defaultOptions.size(); index++) {
            String direction = defaultOptions.get(index);
            var label = presentedFace(endpoint, direction);
            var icon = inspectorIcon(faceInitial(label), faceName(label), x + index * 15,
                startY + defaultRow * INSPECTOR_ROW, 14,
                () -> queueDirection(endpoint, direction, added),
                direction.equals(initial), faceColor(direction));
            locked.remove(icon);
            icon.solid = true;
        }
        int additionalRow = 4 - scroll;
        if (additionalRow >= 0 && additionalRow < visibleInspectorRows()) for (int index = 0; index < FACE_ORDER.size(); index++) {
            String direction = FACE_ORDER.get(index);
            var label = presentedFace(endpoint, direction);
            var icon = inspectorIcon(faceInitial(label), faceName(label), x + index * 15,
                startY + additionalRow * INSPECTOR_ROW, 14,
                () -> {
                    Set<String> changed = new LinkedHashSet<>(added);
                    if (!changed.add(direction)) changed.remove(direction);
                    queueDirection(endpoint, initial, changed);
                }, added.contains(direction), faceColor(direction));
            locked.remove(icon);
            icon.solid = true;
            if (added.contains(direction)) icon.marker = 0xFFF2F8D7;
        }
    }

    private static Component faceInitial(String direction) {
        return Component.literal(direction.substring(0, 1).toUpperCase(Locale.ROOT));
    }

    private String capabilityName(String field) {
        return switch (field) {
            case "item" -> UiText.type(ValueType.ITEM_AMOUNT).getString();
            case "fluid" -> UiText.type(ValueType.FLUID_AMOUNT_MB).getString();
            case "fe" -> UiText.type(ValueType.FE_AMOUNT).getString();
            case "chemical" -> UiText.type(ValueType.CHEMICAL_AMOUNT).getString();
            default -> UiText.type(ValueType.REDSTONE_LEVEL).getString();
        };
    }

    private static String friendly(String state){
        if(state==null||state.isEmpty())return tr("unknown","Unknown / not sampled").getString();
        var parts=state.split(":");var names=new ArrayList<String>();
        for(var part:parts){String fallback=switch(part){
            case "DELEGATED"->"Delegated";case "DIRECT_COUNTED"->"Direct · no channel";case "VERIFYING"->"Verifying";case "QUARANTINED"->"Isolated";
            case "PRIMARY_INPUT"->"Main input";case "SECONDARY_OUTPUT"->"Child output";case "DISCONNECTED"->"Disconnected";
            case "UNBOUND"->"Unbound";case "OWNED"->"Claimed by this dispatcher";case "OTHER_CLAIM"->"Claimed elsewhere";
            case "ONLINE","AVAILABLE","NONE","OK"->"Available";case "OFFLINE"->"Offline";case "UNKNOWN","UNAVAILABLE"->"Unavailable";
            case "GRID_SHORT"->"Networks shorted";case "PRIVATE_GRID_CONFLICT"->"Secondary network conflict";case "LOW_POWER"->"Low power";case "NO_CHANNEL"->"No channel";
            case "BOOTING"->"Network starting";case "OWNER_MISMATCH"->"Claim owner mismatch";case "UNSUPPORTED_DOWNSTREAM_DEVICE"->"Unsupported downstream device";
            case "BOOL"->"Boolean";case "INT64"->"Integer";case "DECIMAL"->"Decimal";case "STRING"->"Text";case "ITEM_AMOUNT"->"Items";case "FLUID_AMOUNT_MB"->"Fluid (mB)";case "FE_AMOUNT"->"FE";case "REDSTONE_LEVEL"->"Redstone";
            default->part.toLowerCase(Locale.ROOT).replace('_',' ');
        };names.add(tr("state."+part.toLowerCase(Locale.ROOT),fallback).getString());}return String.join(" · ",names);
    }
    private static boolean chemicalAvailable(){return cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.available();}
    private static boolean keyType(ValueType type){return type==ValueType.ITEM_KEY||type==ValueType.FLUID_KEY||type==ValueType.CHEMICAL_KEY;}
    private static String markId(ResourceMark mark){return mark.key() instanceof cn.blockforge.zhizi.access.ResourceKeys.Chemical c?c.id().toString():((appeng.api.stacks.AEKey)mark.key()).getId().toString();}
    private static Component markLabel(ResourceMark mark){return mark.key() instanceof cn.blockforge.zhizi.access.ResourceKeys.Chemical?cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.label(mark):((appeng.api.stacks.AEKey)mark.key()).getDisplayName();}
    private static List<ValueType> countTypes(){return chemicalAvailable()?List.of(ValueType.ITEM_AMOUNT,ValueType.FLUID_AMOUNT_MB,ValueType.CHEMICAL_AMOUNT):List.of(ValueType.ITEM_AMOUNT,ValueType.FLUID_AMOUNT_MB);}
    private static List<ValueType> readTypes() {
        var types = new ArrayList<>(countTypes());
        types.addAll(List.of(ValueType.FE_AMOUNT, ValueType.REDSTONE_LEVEL, ValueType.ITEM_KEY, ValueType.FLUID_KEY));
        if (chemicalAvailable()) types.add(ValueType.CHEMICAL_KEY);
        if (MagicSupport.available(Magic.SOURCE)) types.add(ValueType.SOURCE_AMOUNT);
        if (MagicSupport.available(Magic.MANA)) types.add(ValueType.MANA_AMOUNT);
        return List.copyOf(types);
    }
    private List<FormRow> variableForm() {
        var draft = variableDraft;
        var rows = new ArrayList<FormRow>();
        rows.add(input("workspace.entry_name", "Name", () -> draft.name, value -> draft.name = value, 64));
        rows.addAll(activeExpressionForm());

        return rows;
    }

    private List<FormRow> ruleForm() {
        var draft = ruleDraft;
        var rows = new ArrayList<FormRow>();
        rows.add(input("workspace.entry_name", "Name", () -> draft.name, value -> draft.name = value, 64));
        rows.add(FormRow.button(tr(draft.enabled ? "rule_enabled" : "rule_disabled", draft.enabled ? "Rule enabled" : "Rule disabled"),
            () -> { draft.enabled = !draft.enabled; dirty(); rebuild(); }, editable));
        rows.addAll(activeExpressionForm());

        return rows;
    }

    private FormRow removeCellProgram(boolean variable, UUID id) {
        return action(variable ? "delete_variable" : "delete_rule", "Delete entry", () -> openInline(() -> List.of(
            action("confirm", "Confirm", () -> apply(variable ? new EditCommand.RemoveVariable(id) : new EditCommand.RemoveRule(id)), editable),
            action("back", "Back", this::closeInline, true))), editable);
    }

    private void expression(ExpressionDraft.Node node) {
        if (operandPath.peek() != node) operandPath.push(node);
        paletteSearch = "";
        paletteScroll = 0;
        scroll = 0;
        closeInline();
    }

    private <T> void choices(String title, List<T> values, Function<T, Component> label, Consumer<T> select) {
        openInline(() -> {
            var options = new ArrayList<EditorTile>();
            var query = PinyinSearch.query(optionSearch);
            for (var value : values) {
                var caption = label.apply(value);
                if (PinyinItemSearch.matchesLabel(query, caption)) {
                    options.add(tile(caption, optionIcon(value), () -> {
                        select.accept(value);
                        dirty();
                        closeInline();
                    }, false));
                }
            }
            var rows = new ArrayList<FormRow>();
            if (values.size() > 6) rows.add(inlineSearch());
            for (int index = 0; index < options.size(); index += 3) {
                rows.add(tiles(options.subList(index, Math.min(index + 3, options.size()))));
            }
            return rows;
        });
    }

    private FormRow inlineSearch() {
        optionSearchRow = FormRow.input(tr("search", "Search"), () -> optionSearch,
            value -> optionSearch = value, 96, editable);
        return optionSearchRow;
    }

    private static String optionIcon(Object value) {
        if (value instanceof Program.Operator operator) {
            return switch (operator) {
                case AND -> "∧"; case OR -> "∨"; case NOT -> "¬";
                case EQ -> "="; case NE -> "≠"; case LT -> "<"; case LE -> "≤"; case GT -> ">"; case GE -> "≥";
                case ADD -> "+"; case SUBTRACT -> "−"; case MULTIPLY -> "×"; case DIVIDE -> "÷";
                case MAX_SIGNAL, SIGNAL_WHEN -> "↑";
            };
        }
        if (value instanceof ValueType type) {
            return switch (type) {
                case BOOL -> "✓"; case INT64 -> "#"; case DECIMAL -> ".0"; case STRING -> "Aa";
                case ITEM_KEY -> "■"; case ITEM_AMOUNT -> "■#";
                case FLUID_KEY -> "♦"; case FLUID_AMOUNT_MB -> "♦#";
                case CHEMICAL_KEY -> "◇"; case CHEMICAL_AMOUNT -> "◇#";
                case REDSTONE_LEVEL -> "R"; case FE_AMOUNT -> "⚡";
                case SOURCE_AMOUNT -> "S"; case MANA_AMOUNT -> "M";
                case ENDPOINT_REF -> "↔";
            };
        }
        return "→";
    }
    private void expressionChanged(ExpressionDraft.Node node){
        var parent=ruleDraft!=null?ruleDraft.condition:variableDraft!=null?variableDraft.definition:null;
        if(parent!=null)matchOperandUnit(parent,node);
        dirty();
    }
    private void matchOperandUnit(ExpressionDraft.Node parent,ExpressionDraft.Node edited){
        if(parent.mode!=ExpressionDraft.Mode.OPERATION)return;
        if(!parent.children.isEmpty()&&parent.children.getFirst()==edited){
            var unit=edited.resultType(this::variableType);
            if(unit!=null)parent.matchRightLiteralUnit(unit);
        }
        for(var child:parent.children)matchOperandUnit(child,edited);
    }
    private void changeMode(ExpressionDraft.Node node, ExpressionDraft.Mode next) {
            if(next==node.mode)return;
            var previousType=node.resultType(this::variableType);
            node.mode=next;
            switch(next){
                case READ -> {
                    node.selectReadType(previousType != null && readTypes().contains(previousType)
                        ? previousType : ValueType.ITEM_AMOUNT);
                    if (node.endpoint.isEmpty()) setCellReadSource(node);
                }
                case LITERAL -> node.resetLiteral(previousType==null?ValueType.INT64:previousType);
                case REFERENCE -> node.text="";
                case OPERATION -> node.ensureChildren();
            }
            expressionChanged(node);
            scroll = 0;
            closeInline();
    }
    private void setCellReadSource(ExpressionDraft.Node node) {
        var source = draftCellEndpoint(node.type, false);
        if (source != null) node.endpoint = ExpressionDraft.endpointText(source);
    }

    private EndpointRef draftCellEndpoint(ValueType type, boolean redstoneOutput) {
        var placement = draftPlacement;
        if (placement == null && variableDraft != null) placement = placements.get(variableDraft.id);
        if (placement == null && ruleDraft != null) placement = placements.get(ruleDraft.id);
        if (placement == null || placement.endpointId() == null) return null;
        for (var face : deviceFaces(false)) {
            if (placement.endpointId().equals(face.device().id()) && placement.face().equals(face.face())
                && owned(face.device()) && suitable(face, type, redstoneOutput))
                return deviceReference(face);
        }
        return null;
    }

    private List<FormRow> activeExpressionForm() {
        var node = activeExpression();
        if (node == null) return List.of();
        var rows = new ArrayList<FormRow>();
        if (!operandPath.isEmpty()) {
            rows.add(tiles(List.of(tile(tr("workspace.parent_expression", "Parent expression"), "↑", () -> {
                operandPath.pop();
                scroll = 0;
                closeInline();
            }, false))));
        }
        switch(node.mode){
            case LITERAL -> {
                rows.add(FormRow.note(tr("type", "Type: %s", UiText.type(node.type))));
                if(node.type==ValueType.BOOL)rows.add(FormRow.button(tr("boolean_value","Value: %s",friendly(node.text)),()->{node.text=node.text.equals("true")?"false":"true";dirty();rebuild();},editable));
                else if(keyType(node.type))rows.add(ghost(node.id,node.type,node.resourceMark(),node::acceptGhost));
                else if(node.type==ValueType.ENDPOINT_REF)rows.add(FormRow.button(tr("workspace.endpoint_value","Interface: %s",draftEndpoint(node.text)),()->endpointPicker(new ArrayList<>(),node.type,false,ref->{node.text=ExpressionDraft.endpointText(ref);back();}),editable));
                else rows.add(input("value","Value",()->node.text,s->node.text=s,1024));
            }
            case REFERENCE -> rows.add(FormRow.button(tr("workspace.variable_ref","Variable: %s",referenceName(node)),()->variablePicker(node),editable));
            case READ -> {
                rows.add(FormRow.note(tr("read_type", "Read: %s", UiText.type(node.type))));
                rows.add(FormRow.button(tr("matrix.source","Read device: %s",draftEndpoint(node.endpoint)),()->endpointPicker(new ArrayList<>(),node.type,false,ref->{node.endpoint=ExpressionDraft.endpointText(ref);back();}),editable));
                if(node.type==ValueType.REDSTONE_LEVEL){
                    rows.add(FormRow.button(tr("workspace.signal","Signal: %s",signalLabel(node.selector)),()->choices("Signal",List.of("redstone","redstone.strong"),this::signalLabel,node::selectResource),editable));
                }else if(node.type!=ValueType.FE_AMOUNT && node.type!=ValueType.SOURCE_AMOUNT && node.type!=ValueType.MANA_AMOUNT){
                    rows.add(ghost(node.id,node.type,node.resourceMark(),mark->{node.acceptGhost(mark);node.selector=mark==null?"":markId(mark);}));
                    rows.add(input("workspace.selector","Resource ID or #tag",()->node.selector,node::selectResource,1024));
                }
                rows.add(note("read_hint","Offline or unavailable reads pause the rule; they do not mean zero"));
            }
            case OPERATION -> {
                if (!ExpressionDraft.Node.comparisonOperator(node.operator))
                    rows.add(FormRow.note(tr("operator", "Operation: %s", operator(node.operator))));
                node.ensureChildren();
                var operands = new ArrayList<EditorTile>();
                for(int i=0;i<node.children.size();i++){
                    int index=i;var child=node.children.get(i);
                    Component label=ExpressionDraft.Node.comparisonOperator(node.operator)
                        ?tr(index==0?"workspace.left":"workspace.right",index==0?"Left value: %s":"Right value: %s",summary(child))
                        :tr("operand","Input %s: %s",index+1,summary(child));
                    operands.add(tile(label, Integer.toString(index + 1), () -> expression(child), false));
                }
                rows.add(operandRow(node, operands));
                if (ExpressionDraft.Node.comparisonOperator(node.operator)) {
                    comparisonOperands(rows, node);
                    break;
                }
                for (int index = 0; index < node.children.size(); index++) {
                    var child = node.children.get(index);
                    if (child.mode != ExpressionDraft.Mode.LITERAL || !LogicValues.ordered(child.type)) continue;
                    rows.add(FormRow.input(tr(index == 0 ? "logic.left_constant" : "logic.right_constant",
                        index == 0 ? "Left fixed · %s" : "Right fixed · %s", UiText.type(child.type)),
                        () -> child.text, value -> child.text = value, 24, editable));
                }
            }
        }
        return rows;
    }

    private void comparisonOperands(List<FormRow> rows, ExpressionDraft.Node parent) {
        for (int index = 0; index < parent.children.size(); index++) {
            var side = index == 0 ? "left" : "right";
            var child = parent.children.get(index);
            var type = child.resultType(this::variableType);
            rows.add(FormRow.note(tr("logic." + side + "_summary", index == 0 ? "Left · %s" : "Right · %s", summary(child))));
            rows.add(tiles(List.of(
                tile(tr("logic.compare_device", "Read device or signal"), "↓", () -> chooseComparisonDevice(child), child.mode == ExpressionDraft.Mode.READ),
                tile(tr("logic.compare_card", "Use a stored variable card"), "↗", () -> variablePicker(child), child.mode == ExpressionDraft.Mode.REFERENCE),
                tile(tr("logic.compare_value", "Use a fixed number"), "#", () -> {
                    child.mode = ExpressionDraft.Mode.LITERAL;
                    child.resetLiteral(type != null && LogicValues.ordered(type) ? type : ValueType.INT64);
                    expressionChanged(child);
                    rebuild();
                }, child.mode == ExpressionDraft.Mode.LITERAL))));
            if (child.mode == ExpressionDraft.Mode.READ) {
                rows.add(ghost(child.id, null, child.resourceMark(), mark -> {
                    if (mark == null) child.selectReadType(ValueType.REDSTONE_LEVEL);
                    else {
                        child.selectReadType(markAmountType(mark));
                        child.acceptGhost(mark);
                    }
                    expressionChanged(child);
                }));
            } else if (child.mode == ExpressionDraft.Mode.LITERAL && LogicValues.ordered(child.type)) {
                rows.add(FormRow.input(tr("logic." + side + "_constant", index == 0 ? "Left fixed · %s" : "Right fixed · %s", UiText.type(child.type)),
                    () -> child.text, value -> child.text = value, 24, editable));
            }
        }
    }

    private void chooseComparisonDevice(ExpressionDraft.Node child) {
        endpointPicker(new ArrayList<>(), child.mode == ExpressionDraft.Mode.READ ? child.type : ValueType.REDSTONE_LEVEL, false, ref -> {
            if (child.mode != ExpressionDraft.Mode.READ) {
                child.mode = ExpressionDraft.Mode.READ;
                child.selectReadType(ValueType.REDSTONE_LEVEL);
            }
            child.endpoint = ExpressionDraft.endpointText(ref);
            expressionChanged(child);
            closeInline();
        });
    }

    private FormRow operandRow(ExpressionDraft.Node node, List<EditorTile> operands) {
        var layout = new ArrayList<EditorTile>();
        layout.add(operands.getFirst());
        var symbol = optionIcon(node.operator);
        layout.add(tile(operator(node.operator), symbol, null, false));
        if (operands.size() == 2) layout.add(operands.get(1));
        return tiles(layout);
    }
    private Component signalLabel(String selector){
        return "redstone.strong".equals(selector)?tr("workspace.strong","Strong / direct signal"):tr("workspace.normal","Normal signal");
    }
    private void endpointPicker(List<EndpointRef> selected, ValueType type, boolean multiple, Consumer<EndpointRef> choose) {
        endpointPicker(selected, type, multiple, false, choose);
    }

    private void endpointPicker(List<EndpointRef> selected, ValueType type, boolean multiple, boolean redstoneOutput,
                                Consumer<EndpointRef> choose) {
        openInline(() -> {
            var rows = new ArrayList<FormRow>();
            rows.add(inlineSearch());
            var query = PinyinSearch.query(optionSearch);
            if (multiple) for (var ref : List.copyOf(selected)) {
                rows.add(FormRow.button(tr("remove_endpoint", "Remove %s", endpointName(ref)), () -> {
                    selected.remove(ref);
                    dirty();
                    rebuild();
                }, editable));
            }
            for (var face : deviceFaces(false)) {
                if (!owned(face.device()) || !suitable(face, type, redstoneOutput) || !matchesDevice(query, face)) continue;
                var endpoint = deviceReference(face);
                rows.add(FormRow.button(faceTooltip(face), () -> pick(selected, endpoint, multiple, choose),
                    editable && !selected.contains(endpoint)));
            }
            if (rows.size() == 1 && query.isEmpty()) rows.add(note("workspace.no_eligible_faces", "No bound device faces support this operation."));
            return rows;
        });
    }

    private static boolean supportsMainNetwork(DeviceFace face, ValueType type) {
        return switch (type) {
            case ITEM_KEY, ITEM_AMOUNT, FLUID_KEY, FLUID_AMOUNT_MB, ENDPOINT_REF -> true;
            case CHEMICAL_KEY, CHEMICAL_AMOUNT -> face.details().get("chemical").getAsBoolean();
            case SOURCE_AMOUNT -> face.details().has("source") && face.details().get("source").getAsBoolean();
            case MANA_AMOUNT -> face.details().has("mana") && face.details().get("mana").getAsBoolean();
            default -> false;
        };
    }

    private boolean suitable(DeviceFace face, ValueType type, boolean redstoneOutput) {
        if (isMainNetwork(face)) return supportsMainNetwork(face, type);
        String capability = switch (type) {
            case ITEM_KEY, ITEM_AMOUNT -> "item";
            case FLUID_KEY, FLUID_AMOUNT_MB -> "fluid";
            case CHEMICAL_KEY, CHEMICAL_AMOUNT -> "chemical";
            case FE_AMOUNT -> "fe";
            case SOURCE_AMOUNT -> "source";
            case MANA_AMOUNT -> "mana";
            case REDSTONE_LEVEL -> redstoneOutput ? "redstoneOutput" : "";
            default -> "";
        };
        return capability.isEmpty() || face.details().has(capability) && face.details().get(capability).getAsBoolean();
    }
    private void pick(List<EndpointRef> selected,EndpointRef ref,boolean multiple,Consumer<EndpointRef> choose){
        if(multiple){if(selected.size()>=256)throw new IllegalArgumentException("ENDPOINT_LIMIT");if(!selected.contains(ref))selected.add(ref);dirty();rebuild();}
        else{choose.accept(ref);dirty();}
    }
    private void variablePicker(ExpressionDraft.Node node){
        openInline(()->{
            var rows=new ArrayList<FormRow>();
            rows.add(inlineSearch());
            var query = PinyinSearch.query(optionSearch);
            for(var row:variables.values()){
                var type=variableType(row.id());
                if(type==null||variableDraft!=null&&row.id().equals(variableDraft.id))continue;
                if (!query.matches(row.name()) && !PinyinItemSearch.matchesLabel(query, UiText.type(type))) continue;
                rows.add(FormRow.button(tr("workspace.entry","%s · %s",row.name(),UiText.type(type)),()->{
                    node.useVariable(row.id(),type);expressionChanged(node);back();
                },editable));
            }
            if(rows.size()==1 && query.isEmpty())rows.add(note("workspace.no_variables","Encode a variable card and store it in the dispatcher."));
            rows.add(action("load_variables","Refresh variables",()->{pageOffset=0;queue(ManagementRequest.Operation.DEVICES,null,0);},true));
            return rows;
        });
    }
    private Component formTitle() {
        if (formTitle.equals("Device")) return tr("form.device", "Interface");
        if(formTitle.equals("Input 1"))return tr("form.input1","Input 1");if(formTitle.equals("Input 2"))return tr("form.input2","Input 2");
        return switch(formTitle){case "Definition kind"->tr("workspace.kind","Definition method");case "Value type"->tr("workspace.unit","Value type / unit");case "Operator"->tr("workspace.operator","Choose operator");case "Signal"->tr("workspace.signal_title","Signal type");case "Trigger"->tr("workspace.trigger_title","Trigger");case "Actions"->tr("workspace.actions","Choose an action");case "Connections"->tr("form.connections","Connections");case "Port"->tr("form.port","Cable port");case "Variable"->tr("form.variable","Variable");case "Rule"->tr("form.rule","Rule");case "New rule"->tr("matrix.default_rule","New rule");case "Confirm"->tr("form.confirm","Confirm");case "Definition"->tr("form.definition","Definition");case "Condition"->tr("form.condition","Condition");case "Action"->tr("form.action","Action");case "Amount per run"->tr("form.amount","Amount per run");case "Retain at source"->tr("form.retain","Retain at source");case "Redstone level"->tr("form.redstone","Redstone level");case "Source / target endpoints"->tr("form.endpoints","Source / target endpoints");case "Choose endpoint"->tr("form.endpoint","Choose endpoint");case "Choose variable"->tr("form.reference","Choose variable");case "Move entry"->tr("workspace.move_title","Move entry");case "Management"->tr("form.management","Management");case "Dispatchers"->tr("form.dispatchers","Dispatchers");case "Diagnostics"->tr("form.diagnostics","Diagnostics");case "Resources"->tr("form.resources","Resources");case "Recovery target"->tr("form.recovery_target","Recovery target");case "Rules"->tr("form.rules","Rules");default->Component.literal(formTitle);};
    }
    private Component endpointName(EndpointRef ref) {
        if (ref instanceof EndpointRef.Me) return tr("workspace.main_network", "Main ME network");
        var endpoint = (EndpointRef.Interface) ref;
        var row = endpoints.get(endpoint.endpointId());
        Component title = row == null ? shortId(endpoint.endpointId()) : Component.literal(row.name());
        if (endpoint.face() == null) return title;
        return tr("workspace.face_hint", "%s · %s", title, faceName(presentedFace(endpoint.endpointId(), endpoint.face().name().toLowerCase(Locale.ROOT))));
    }
    private Component draftEndpoint(String id) {
        try {
            return endpointName(ExpressionDraft.endpoint(id));
        } catch (IllegalArgumentException invalid) {
            return tr("pick_interface", "Choose interface");
        }
    }
    private Component referenceName(ExpressionDraft.Node node){
        try{
            UUID id=UUID.fromString(node.text);
            var row=variables.get(id);
            return row==null?shortId(id):Component.literal(row.name());
        }catch(IllegalArgumentException invalid){return tr("pick_variable","Choose a variable");}
    }
    private Component summary(ExpressionDraft.Node node){return summary(node,0);}
    private Component summary(ExpressionDraft.Node node,int depth){
        return switch(node.mode){
            case LITERAL->tr("literal_summary","%s · %s",UiText.type(node.type),keyType(node.type)?(node.resourceMark()==null?tr("matrix.drop_mark","Choose a mark"):markLabel(node.resourceMark())):node.type==ValueType.BOOL?friendly(node.text):node.type==ValueType.ENDPOINT_REF?draftEndpoint(node.text):node.text);
            case REFERENCE->tr("workspace.variable_ref","Variable: %s",referenceName(node));
            case READ->tr("workspace.read_summary","%s · %s · %s",draftEndpoint(node.endpoint),UiText.type(node.type),node.resourceMark()==null?node.selector:markLabel(node.resourceMark()));
            case OPERATION->{
                if(depth>=2||node.children.isEmpty())yield operator(node.operator);
                if(node.children.size()==1)yield tr("workspace.unary","%s (%s)",operator(node.operator),summary(node.children.getFirst(),depth+1));
                yield tr("workspace.binary","(%s %s %s)",summary(node.children.getFirst(),depth+1),operator(node.operator),summary(node.children.get(1),depth+1));
            }
        };
    }
    private Component mode(ExpressionDraft.Mode mode){return switch(mode){case LITERAL->tr("literal","Literal");case REFERENCE->tr("reference","Variable reference");case READ->tr("read","Resource read");case OPERATION->tr("operation","Nested operation");};}
    private Component operator(Program.Operator op){return tr("operator."+op.name().toLowerCase(Locale.ROOT),switch(op){case AND->"AND";case OR->"OR";case NOT->"NOT";case EQ->"Equal (=)";case NE->"Not equal (≠)";case LT->"Less than (<)";case LE->"At most (≤)";case GT->"Greater than (>)";case GE->"At least (≥)";case ADD->"Add (+)";case SUBTRACT->"Subtract (−)";case MULTIPLY->"Multiply (×)";case DIVIDE->"Divide (÷)";case MAX_SIGNAL->"Highest redstone signal";case SIGNAL_WHEN->"Conditional redstone signal";});}
    private void extractPanelBackground(GuiGraphicsExtractor graphics, float tick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos, w = panelWidth;
        int panelLeft = x - sfmSideWidth();
        int panelWidth = w + sfmSideWidth();
        ZhiziPanelTheme.frame(graphics, panelLeft, y, panelWidth, panelBottom() + 3);
        for (int dx = 0; dx < panelWidth; dx += 16) {
            int length = Math.min(16, panelWidth - dx);
            graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, AE_FRAME, panelLeft + dx, y, 8, 0, length, 4, 256, 256);
            graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, AE_FRAME, panelLeft + dx, y + panelBottom(), 8, 166, length, 4, 256, 256);
        }
        for (int dy = 4; dy < panelBottom(); dy += 16) {
            int length = Math.min(16, panelBottom() - dy);
            graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, AE_FRAME, panelLeft, y + dy, 0, 4, 4, length, 256, 256);
            graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, AE_FRAME, x + w - 4, y + dy, 191, 4, 4, length, 256, 256);
        }
        if (sfmSidebarVisible() && workspaceOpen) {
            int right = compactWidth ? x + matrixWidth() + 6 : x + 3;
            graphics.fill(panelLeft + 3, sfmTop(), right, y + panelBottom(), 0xFFCCD0DC);
            var heading = tr("sfm.labels", "SFM labels");
            graphics.text(font, heading, panelLeft + 7, sfmTop() + 6, 0xFF303340, false);
            ZhiziPanelTheme.underline(graphics, panelLeft + 7, sfmTop() + 16, font.width(heading));
        }
        var title = programmer() ? Component.translatable("menu.zhizi.integration")
            : panelName.isEmpty() ? tr("workspace.title", "Dispatch panel") : Component.literal(panelName);
        int titleY = !compactWidth && !programmer() && workspaceOpen ? y + 27 : y + 9;
        int titleWidth = !programmer() && workspaceOpen ? 61 : 140;
        graphics.text(font, font.plainSubstrByWidth(title.getString(), titleWidth), x + 9, titleY, 0xFF303340, false);
        ZhiziPanelTheme.underline(graphics, x + 9, titleY + 9, Math.min(titleWidth, font.width(title)));
        if (matrixVisible()) {
            graphics.fill(x + 7, y + 40, x + matrixWidth() + 6, y + panelBottom(), ZhiziPanelTheme.REGION);
            if (!allChannels && deviceFaceCount == 0) {
                var empty = search.isBlank() ? tr("workspace.channel_no_devices", "No configured devices. Use ∞ to show all.")
                    : tr("workspace.channel_no_matches", "No configured devices match the search.");
                graphics.text(font, font.plainSubstrByWidth(empty.getString(), matrixWidth() - 12),
                    x + 10, y + MATRIX_TOP + 4, 0xFF434D5F, false);
            }
            drawScrollbar(graphics, x + matrixWidth(), y + MATRIX_TOP,
                (visibleDeviceRows()) * MATRIX_ROW - 1, matrixScroll, deviceFaceCount, visibleDeviceRows());
            int trackWidth = CHANNEL_PITCH * visibleChannels();
            int thumbWidth = Math.max(9, trackWidth * visibleChannels() / DispatchWorkspace.CHANNEL_COUNT);
            int start = x + 32 + channelScroll * (trackWidth - thumbWidth) / (DispatchWorkspace.CHANNEL_COUNT - visibleChannels());
            ZhiziPanelTheme.scrollbar(graphics, x + 32, y + channelBarY(), trackWidth, 7);
            graphics.fill(start + 1, y + channelBarY() + 1, start + thumbWidth - 1, y + channelBarY() + 6, ZhiziPanelTheme.GREEN);
            graphics.fill(start + 2, y + channelBarY() + 2, start + thumbWidth - 2, y + channelBarY() + 5, 0xFFD9DCE6);
        }

        int inspectorX = inspectorX();
        if (programmer()) {
            graphics.fill(x + EDITOR_LIST_X - 3, y + 23, x + EDITOR_X - 5, y + panelBottom(), 0xFFCCD0DC);
            graphics.fill(x + EDITOR_X - 4, y + 23, x + editorEnd() - 6, y + panelBottom(), 0xFFD4D8E1);
        } else {
            graphics.fill(x + ioX() - 2, y + 23, x + ioX() + IO_WIDTH - 3, y + panelBottom(), ZhiziPanelTheme.REGION);
        }
        graphics.fill(x + cardAreaX() - 5, y + 23, x + w - 6, y + cardAreaY() + 78, 0xFFCCD0DC);
        var cardTitle = tr("cards.storage", "Dispatch cards");
        graphics.text(font, cardTitle, x + cardAreaX(), y + cardAreaY() - 22, 0xFF303340, false);
        ZhiziPanelTheme.underline(graphics, x + cardAreaX(), y + cardAreaY() - 12, font.width(cardTitle));
        if (!programmer() && menu.slots.get(menu.firstUpgradeSlot()).isActive()) {
            int left = x + cardAreaX() - 4;
            graphics.fill(left, y + upgradeY() - 16, x + w - 6, y + upgradeY() + 18, 0xFFCCD0DC);
            var upgradeTitle = tr("logic.group.upgrades", "Break upgrades");
            graphics.text(font, upgradeTitle, left + 4, y + upgradeY() - 12, 0xFF303340, false);
            ZhiziPanelTheme.underline(graphics, left + 4, y + upgradeY() - 2, font.width(upgradeTitle));
        }
        if (editingEntry) drawScrollbar(graphics, x + EDITOR_X - 10, y + PALETTE_TOP, visiblePaletteRows() * PALETTE_PITCH - 1,
            paletteScroll, paletteTotal, visiblePaletteRows());
        drawScrollbar(graphics, inspectorX + inspectorWidth() - 6, y + INSPECTOR_TOP,
            visibleInspectorRows() * INSPECTOR_ROW - 1, scroll, lines.size(), visibleInspectorRows());
        int inventoryX = x + menu.slots.getFirst().x;
        int inventoryY = y + menu.slots.getFirst().y;
        graphics.fill(inventoryX - 4, inventoryY - 4, inventoryX + 164, inventoryY + 78, 0xFFBEC2D0);
        for (var slot : menu.slots) {
            if (!slot.isActive()) continue;
            graphics.fill(x + slot.x - 1, y + slot.y - 1, x + slot.x + 17, y + slot.y + 17, 0xFF656775);
            graphics.fill(x + slot.x, y + slot.y, x + slot.x + 16, y + slot.y + 16, 0xFF9698A5);
            if (slot.index >= DispatcherManagementMenu.FIRST_CARD && slot.index < menu.firstStorageSlot() + DispatcherManagementMenu.STORAGE_SIZE && !slot.hasItem())
                drawCardOutline(graphics, x + slot.x, y + slot.y);
            if (!programmer() && slot.index == menu.labelGunSlot() && !slot.hasItem())
                drawLabelGunOutline(graphics, x + slot.x, y + slot.y);
        }
    }

    private static void drawLabelGunOutline(GuiGraphicsExtractor graphics, int x, int y) {
        int gray = 0xFFD2D2D2;
        graphics.fill(x + 3, y + 4, x + 13, y + 5, gray);
        graphics.fill(x + 3, y + 5, x + 4, y + 8, gray);
        graphics.fill(x + 12, y + 5, x + 13, y + 8, gray);
        graphics.fill(x + 4, y + 7, x + 6, y + 8, gray);
        graphics.fill(x + 8, y + 7, x + 12, y + 8, gray);
        graphics.fill(x + 5, y + 8, x + 6, y + 13, gray);
        graphics.fill(x + 8, y + 8, x + 9, y + 13, gray);
        graphics.fill(x + 5, y + 12, x + 9, y + 13, gray);
    }

    private static void drawCardOutline(GuiGraphicsExtractor graphics, int x, int y) {
        if (net.neoforged.fml.ModList.get().isLoaded("integrateddynamics")) {
            graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, VARIABLE_CARD_OUTLINE, x, y, 0, 0, 16, 16, 16, 16);
            return;
        }
        graphics.outline(x + 3, y + 3, 10, 10, 0xFFBCD1C2);
    }

    private boolean overCardBinding(double x, double y) {
        return !programmer() && form == null && inspectedCell != null && inspectedCell.device() != null
            && portDraft != null && portDraft.mode != null && isHovering(ioX(), footerY() + 2, 18, 18, x, y);
    }

    private void setCardBinding(UUID card) {
        if (!writable() || !owned(inspectedCell.device().device())) return;
        if (card != null) {
            boolean stored = menu.slots.stream().skip(DispatcherManagementMenu.FIRST_CARD)
                .anyMatch(slot -> card.equals(cn.blockforge.zhizi.item.DispatchCardItem.id(slot.getItem())));
            if (!stored) return;
        }
        portDraft.card = card;
        queuePort(inspectedCell, portDraft, 0);
    }

    private static void drawScrollbar(GuiGraphicsExtractor graphics, int x, int y, int height, int scroll, int total, int visible) {
        if (total <= visible) return;
        ZhiziPanelTheme.scrollbar(graphics, x, y, 5, height);
        int thumb = Math.max(9, height * visible / total);
        int start = y + scroll * (height - thumb) / (total - visible);
        graphics.fill(x + 1, start, x + 4, start + thumb, ZhiziPanelTheme.GREEN);
        graphics.fill(x + 2, start + 1, x + 3, start + thumb - 1, 0xFFD9DCE6);
    }

    private boolean hasDeviceModel(DeviceFace face, ItemStack stack) {
        return !stack.isEmpty();
    }

    private void drawDeviceIcon(GuiGraphicsExtractor graphics, DeviceIcon icon) {
        ItemStack stack = deviceStack(icon.face());
        if (hasDeviceModel(icon.face(), stack)) {
            graphics.item(stack, icon.x(), icon.y());
            return;
        }
        String label = displaySfmLabel(icon.face());
        if (!label.isEmpty() && !isMainNetwork(icon.face())) {
            int[] han = label.codePoints().filter(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN).toArray();
            String shortLabel = han.length > 0 ? new String(han, Math.max(0, han.length - 2), Math.min(2, han.length))
                : label.substring(0, label.offsetByCodePoints(0, Math.min(3, label.codePointCount(0, label.length()))));
            graphics.pose().pushMatrix();
            graphics.pose().translate(icon.x() + 8, icon.y() + 4);
            float scale = Math.min(1, 17f / Math.max(1, font.width(shortLabel)));
            graphics.pose().scale(scale, scale);
            graphics.text(font, shortLabel, -font.width(shortLabel) / 2, 0, 0xFF244637, false);
            graphics.pose().popMatrix();
        }
    }

    private boolean owned(ManagementSnapshot.Row row){if ("ME".equals(row.kind())) return row.editable();var detail=deviceDetails.get(row.id());return detail!=null&&Objects.equals(text(detail,"claim"),String.valueOf(model.selection()));}
    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x(), mouseY = event.y();
        int button = event.button();
        double mx = fromScreen(mouseX, width);
        double my = fromScreen(mouseY, height);
        if (deletion != null) {
            int x = leftPos + ioX() - 18;
            int y = topPos + 75;
            if (button == 0 && mx >= x + 6 && mx < x + 138 && my >= y + 28 && my < y + 47)
                finishDeletion(mx < x + 72);
            return true;
        }
        if (programmer() && (button == 0 || button == 1) && !event.hasShiftDown()
           ) {
            for (int i = DispatcherManagementMenu.FIRST_CARD; i < menu.firstStorageSlot(); i++) {
                var slot = menu.slots.get(i);
                if (!isHovering(slot.x, slot.y, 16, 16, mx, my)) continue;
                ghostGesture = true;
                slotClicked(slot, slot.index, button, net.minecraft.world.inventory.ContainerInput.PICKUP);
                return true;
            }
        }
        if (overCardBinding(mx, my)) {
            if (button == 1) setCardBinding(null);
            if (button == 0 && !menu.getCarried().isEmpty()) {
                var card = cn.blockforge.zhizi.item.DispatchCardItem.id(menu.getCarried());
                if (card != null) setCardBinding(card);
            }
            return true;
        }
        if (!programmer() && portDraft != null && form == null && button == 0 && !event.hasShiftDown() && menu.getCarried().isEmpty()) {
            for (int index = DispatcherManagementMenu.FIRST_CARD; index < menu.slots.size(); index++) {
                var slot = menu.slots.get(index);
                if (!slot.hasItem() || !isHovering(slot.x, slot.y, 16, 16, mx, my)) continue;
                draggedCard = slot.getItem().copy();
                cardStartX = mx;
                cardStartY = my;
                return true;
            }
        }
        if (button == 0 && scrollbarInput(mx, my, true)) return true;
        if (button == 1 && ghostAt(mx, my) != null) {
            var target = ghostAt(mx, my);
            safe(() -> {
                target.setter().accept(null);
                if (editingEntry) dirty();
                rebuild();
            });
            ghostGesture = true;
            return true;
        }
        if (button == 0 && ghostAt(mx, my) != null) {
            var target = ghostAt(mx, my);
            var mark = markFromStack(menu.getCarried(), target.type());
            if (mark != null) acceptGhost(target, mark);
            ghostGesture = true;
            return true;
        }
        if (button == 0 && !event.hasShiftDown() && menu.getCarried().isEmpty() && !ghostTargets().isEmpty()) {
            for (var slot : menu.slots) {
                if (slot.hasItem() && isHovering(slot.x, slot.y, 16, 16, mx, my)) {
                    var stack = slot.getItem();
                    if (ghostTargets().stream().noneMatch(target -> markFromStack(stack, target.type()) != null)) break;
                    draggedMark = stack.copyWithCount(1);
                    markStartX = mx;
                    markStartY = my;
                    return true;
                }
            }
        }
        ghostGesture=children().stream().anyMatch(c->c instanceof AbstractWidget widget&&widget.isMouseOver(mx,my));return super.mouseClicked(new MouseButtonEvent(mx, my, event.buttonInfo()), doubleClick);
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        double x = event.x(), y = event.y();
        int button = event.button();
        x = fromScreen(x, width);
        y = fromScreen(y, height);
        if (matrixBarDrag || inspectorBarDrag || channelBarDrag || paletteDrag) {
            matrixBarDrag = inspectorBarDrag = channelBarDrag = paletteDrag = false;
            return true;
        }
        if (button == 0 && !draggedCard.isEmpty()) {
            var card = cn.blockforge.zhizi.item.DispatchCardItem.id(draggedCard);
            draggedCard = ItemStack.EMPTY;
            if (draggingCard && overCardBinding(x, y)) setCardBinding(card);
            if (!draggingCard) {
                super.mouseClicked(new MouseButtonEvent(cardStartX, cardStartY, event.buttonInfo()), false);
                super.mouseReleased(new MouseButtonEvent(x, y, event.buttonInfo()));
            }
            draggingCard = false;
            return true;
        }
        if (button == 0 && !draggedMark.isEmpty()) {
            var stack = draggedMark;
            draggedMark = ItemStack.EMPTY;
            boolean moved = draggingMark;
            draggingMark = false;
            var target = ghostAt(x, y);
            if (target != null && moved) {
                var mark = markFromStack(stack, target.type());
                if (mark != null) acceptGhost(target, mark);
            } else if (!moved) {
                super.mouseClicked(new MouseButtonEvent(markStartX, markStartY, event.buttonInfo()), false);
                super.mouseReleased(new MouseButtonEvent(x, y, event.buttonInfo()));
            }
            return true;
        }
        if(ghostGesture){ghostGesture=false;for(var child:children())child.mouseReleased(new MouseButtonEvent(x, y, event.buttonInfo()));return true;}return super.mouseReleased(new MouseButtonEvent(x, y, event.buttonInfo()));}
    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        double x = event.x(), y = event.y();
        int button = event.button();
        x = fromScreen(x, width);
        y = fromScreen(y, height);
        if (button == 0 && !draggedCard.isEmpty()) {
            draggingCard |= Math.abs(x - cardStartX) + Math.abs(y - cardStartY) >= 4;
            return true;
        }
        if (button == 0 && (matrixBarDrag || inspectorBarDrag || channelBarDrag || paletteDrag)) return scrollbarInput(x, y, false);
        if (button == 0 && !draggedMark.isEmpty()) {
            draggingMark |= Math.abs(x - markStartX) >= 3 || Math.abs(y - markStartY) >= 3;
            return true;
        }
        return ghostGesture || super.mouseDragged(new MouseButtonEvent(x, y, event.buttonInfo()),dx / panelScale,dy / panelScale);
    }

    private GhostTarget ghostAt(double x, double y) {
        return ghostTargets().stream().filter(target -> target.area().contains((int)x, (int)y)).findFirst().orElse(null);
    }

    private boolean scrollbarInput(double x, double y, boolean begin) {
        int matrixY = topPos + MATRIX_TOP;
        int matrixHeight = (visibleDeviceRows()) * MATRIX_ROW - 1;
        int inspectorY = topPos + INSPECTOR_TOP;
        int inspectorHeight = visibleInspectorRows() * INSPECTOR_ROW - 1;
        int matrixX = leftPos + matrixWidth();
        int inspectorX = inspectorX() + inspectorWidth() - 6;
        if (begin) {
            paletteDrag = editingEntry && paletteTotal > visiblePaletteRows() && x >= leftPos + EDITOR_X - 10
                && x < leftPos + EDITOR_X - 4 && y >= topPos + PALETTE_TOP && y < topPos + PALETTE_TOP + visiblePaletteRows() * PALETTE_PITCH;
            channelBarDrag = matrixVisible() && x >= leftPos + 32 && x < leftPos + 32 + visibleChannels() * CHANNEL_PITCH
                && y >= topPos + channelBarY() && y < topPos + channelBarY() + 7;
            matrixBarDrag = matrixVisible() && deviceFaceCount > visibleDeviceRows()
                && x >= matrixX && x < matrixX + 6 && y >= matrixY && y < matrixY + matrixHeight;
            inspectorBarDrag = lines.size() > visibleInspectorRows()
                && x >= inspectorX && x < inspectorX + 6 && y >= inspectorY && y < inspectorY + inspectorHeight;
        }
        if (paletteDrag) {
            paletteScroll = scrollbarOffset(y, topPos + PALETTE_TOP, visiblePaletteRows() * PALETTE_PITCH - 1, paletteTotal, visiblePaletteRows());
            rebuildLogicPalette();
            return true;
        }
        if (channelBarDrag) {
            int next = scrollbarOffset(x, leftPos + 32, visibleChannels() * CHANNEL_PITCH,
                DispatchWorkspace.CHANNEL_COUNT, visibleChannels());
            if (next != channelScroll) {
                channelScroll = next;
                rebuildMatrix();
            }
            return true;
        }
        if (matrixBarDrag) {
            setMatrixScroll(scrollbarOffset(y, matrixY, matrixHeight, deviceFaceCount, visibleDeviceRows()));
            return true;
        }
        if (inspectorBarDrag) {
            int next = scrollbarOffset(y, inspectorY, inspectorHeight, lines.size(), visibleInspectorRows());
            if (next != scroll) {
                scroll = next;
                rebuildInspector();
            }
            return true;
        }
        return false;
    }

    private static int scrollbarOffset(double cursorY, int y, int height, int total, int visible) {
        int thumb = Math.max(9, height * visible / total);
        double fraction = Math.clamp((cursorY - y - thumb / 2.0) / (height - thumb), 0.0, 1.0);
        return (int) Math.round(fraction * (total - visible));
    }
    public List<GhostTarget> ghostTargets(){return !writable()||openingEntry!=null?List.of():ghosts.stream().map(g->new GhostTarget(g.area(),model.selection(),selectedEndpoint,selectedRule,g.field(),ghostRevision,model.revisions(),g.type(),g.setter())).toList();}

    public net.minecraft.client.renderer.Rect2i screenArea(net.minecraft.client.renderer.Rect2i area) {
        int x = (int) Math.floor(toScreen(area.getX(), width));
        int y = (int) Math.floor(toScreen(area.getY(), height));
        int right = (int) Math.ceil(toScreen(area.getX() + area.getWidth(), width));
        int bottom = (int) Math.ceil(toScreen(area.getY() + area.getHeight(), height));
        return new net.minecraft.client.renderer.Rect2i(x, y, right - x, bottom - y);
    }

    public net.minecraft.client.renderer.Rect2i slotScreenArea(net.minecraft.world.inventory.Slot slot) {
        return screenArea(new net.minecraft.client.renderer.Rect2i(leftPos + slot.x, topPos + slot.y, 16, 16));
    }

    private double panelOrigin(int extent) {
        double guiScale = minecraft.getWindow().getGuiScale();
        return Math.rint(extent * (1 - panelScale) * guiScale / 2) / guiScale;
    }
    private double fromScreen(double coordinate, int extent) { return (coordinate - panelOrigin(extent)) / panelScale; }
    private double toScreen(double coordinate, int extent) { return panelOrigin(extent) + coordinate * panelScale; }

    public net.minecraft.client.renderer.Rect2i panelArea() {
        int leftInset = sfmSideWidth() + FRAME_BORDER;
        return screenArea(new net.minecraft.client.renderer.Rect2i(leftPos - leftInset, topPos - FRAME_BORDER,
            panelWidth + leftInset + FRAME_BORDER, panelHeight + FRAME_BORDER));
    }
    public boolean acceptGhost(GhostTarget target,ResourceMark mark){
        if (!writable() || target == null || !Objects.equals(target.dispatcher(), model.selection())
            || !Objects.equals(target.endpoint(), selectedEndpoint) || !Objects.equals(target.rule(), selectedRule)
            || target.type() != null && !mark.supports(target.type())) return false;
        var live = ghosts.stream().filter(candidate -> candidate.field().equals(target.field())
            && candidate.area().getX() == target.area().getX() && candidate.area().getY() == target.area().getY()
            && candidate.area().getWidth() == target.area().getWidth() && candidate.area().getHeight() == target.area().getHeight())
            .findFirst().orElse(null);
        if (live == null || (programmer() || logicDraft != null)
            && (target.version() != ghostRevision || !target.revisions().equals(model.revisions()))) return false;
        try {
            var before = draftLogic();
            live.setter().accept(mark);
            var after = draftLogic();
            if (inspectedCell != null && after != null && !after.equals(before)) queueLogic(inspectedCell.placement(), after);
        }
        catch (IllegalArgumentException invalid) { localError = code(invalid); return false; }
        if (editingEntry) dirty();
        rebuild();
        return true;
    }
    private static ResourceMark markFromStack(net.minecraft.world.item.ItemStack stack,ValueType type){
        if (stack.isEmpty()) return null;
        if (type == null) {
            if (cn.blockforge.zhizi.item.DispatchCardItem.id(stack) != null) return null;
            var chemical = markFromStack(stack, ValueType.CHEMICAL_KEY);
            if (chemical != null) return chemical;
            var fluid = markFromStack(stack, ValueType.FLUID_KEY);
            return fluid != null ? fluid : markFromStack(stack, ValueType.ITEM_KEY);
        }
        var copy=stack.copyWithCount(1);
        if(type==ValueType.ITEM_AMOUNT||type==ValueType.ITEM_KEY){var key=appeng.api.stacks.AEItemKey.of(copy);return key==null?null:new ResourceMark(ValueType.ITEM_KEY,key);}
        if(type==ValueType.CHEMICAL_AMOUNT||type==ValueType.CHEMICAL_KEY)return cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.itemMark(copy).orElse(null);
        if(type==ValueType.FLUID_AMOUNT_MB||type==ValueType.FLUID_KEY){var content=appeng.api.behaviors.ContainerItemStrategies.getContainedStack(copy,appeng.api.stacks.AEKeyType.fluids());if(content!=null&&content.what() instanceof appeng.api.stacks.AEFluidKey key)return new ResourceMark(ValueType.FLUID_KEY,key);}return null;
    }
    private FormRow ghost(UUID id, ValueType type, ResourceMark mark, Consumer<ResourceMark> setter) {
        var keys = mark != null && (type == null || mark.supports(type)) ? List.of(mark) : List.<ResourceMark>of();
        return ghostPreview(id, type, () -> keys, () -> "", setter);
    }

    private FormRow ghostPreview(UUID id, ValueType type, Supplier<List<ResourceMark>> preview,
            Supplier<String> selector, Consumer<ResourceMark> setter) {
        var keys = preview.get();
        Component label;
        if (!keys.isEmpty()) label = markLabel(keys.getFirst());
        else if (selector.get().isBlank()) label = tr("workspace.drag_mark", "Drag a resource here");
        else label = tr("workspace.mark_no_preview", "%s has no available preview", selector.get());
        var row = FormRow.button(tr("matrix.resource_mark", "%s · %s",
            type == null ? tr("logic.mark", "Resource mark") : UiText.type(type), label), () -> {}, editable);
        ghostRows.put(row, new GhostField(id, type, preview, setter));
        return row;
    }

    private static ResourceMark rotatingMark(List<ResourceMark> keys) {
        return keys.get((int) (Util.getMillis() / 1000 % keys.size()));
    }

    private void drawResourceMark(GuiGraphicsExtractor graphics, ResourceMark mark, int iconX, int iconY) {
        if (mark.key() instanceof appeng.api.stacks.AEKey key) {
            appeng.client.api.AEKeyRendering.drawInGui(minecraft, graphics, iconX, iconY, key);
        }
        else if(mark.key() instanceof cn.blockforge.zhizi.access.ResourceKeys.Chemical){
            graphics.text(font, "?", iconX + 5, iconY + 4, 0xffd9dce6, false);
        }
    }
    @Override protected void extractLabels(GuiGraphicsExtractor graphics,int mouseX,int mouseY){}
    @Override public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        extractTransparentBackground(graphics);
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate((float)toScreen(0, width), (float)toScreen(0, height));
            graphics.pose().scale((float)panelScale, (float)panelScale);
            extractPanelBackground(graphics, partialTick, mouseX, mouseY);
        } finally {
            graphics.pose().popMatrix();
        }
    }
    @Override public void extractRenderState(GuiGraphicsExtractor graphics,int mouseX,int mouseY,float partialTick){
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate((float)toScreen(0, width), (float)toScreen(0, height));
            graphics.pose().scale((float) panelScale, (float) panelScale);
            renderPanel(graphics, (int) fromScreen(mouseX, width), (int) fromScreen(mouseY, height), partialTick);
        } finally {
            graphics.pose().popMatrix();
        }
    }

    private void renderPanel(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics,mouseX,mouseY,partialTick);
        for(var icon:deviceIcons)drawDeviceIcon(graphics,icon);
        for(var target:ghosts){
            var field=ghostRows.values().stream().filter(f->f.id().equals(target.field())).findFirst().orElse(null);
            if (field == null) continue;
            var keys = field.preview().get();
            if (keys.isEmpty()) continue;
            int iconX=target.area().getX()+1,iconY=target.area().getY()+1;
            drawResourceMark(graphics, rotatingMark(keys), iconX, iconY);
        }
        for(var label:labels){String full=label.text().getString();String clipped=font.plainSubstrByWidth(full,Math.max(4,label.width()));graphics.text(font,clipped,label.x(),label.y(),0xFF303030,false);
            if (label.y() == topPos + 28) ZhiziPanelTheme.underline(graphics, label.x(), label.y() + 10, font.width(clipped));
            if(mouseX>=label.x()&&mouseX<label.x()+label.width()&&mouseY>=label.y()-2&&mouseY<label.y()+11&&clipped.length()<full.length())graphics.setTooltipForNextFrame(label.text(), mouseX, mouseY);}
        if (!programmer() && cn.blockforge.zhizi.compat.sfm.SfmLabels.labelGunAvailable() && menu.labelGun().isEmpty()) {
            int gunX = leftPos + gunX();
            int gunY = topPos + DispatcherManagementMenu.LABEL_GUN_Y;
            if (mouseX >= gunX && mouseX < gunX + 16 && mouseY >= gunY && mouseY < gunY + 16)
                graphics.setTooltipForNextFrame(font, tr("sfm.gun_slot", "Copy panel labels to a label gun"), mouseX, mouseY);
        }
        var status = statusLine();
        if (status != null) {
            int color = localError.isEmpty() && !(model.staleDraft() && model.dirty()) ? 0xFF434D5F : 0xFF923622;
            int x = leftPos + (compactWidth ? programmer() ? cardAreaX() : 92 : 152), y = topPos + 9;
            int statusWidth = compactWidth && !programmer() ? 44 : 75;
            String full = status.getString();
            String clipped = font.plainSubstrByWidth(full, statusWidth);
            graphics.text(font, clipped, x, y, color, false);
            if (clipped.length() < full.length() && mouseX >= x && mouseX < x + statusWidth && mouseY >= y && mouseY < y + 9)
                graphics.setTooltipForNextFrame(status, mouseX, mouseY);
        }
        if (!programmer() && workspaceOpen && !panelName.isEmpty() && font.width(panelName) > 61
            && mouseX >= leftPos + 8 && mouseX < leftPos + 72
            && mouseY >= topPos + (compactWidth ? 5 : 23) && mouseY < topPos + (compactWidth ? 21 : 39))
            graphics.setTooltipForNextFrame(Component.literal(panelName), mouseX, mouseY);

        if (deletion != null) {
            int x = leftPos + ioX() - 18, y = topPos + 75;
            graphics.pose().pushMatrix();

            graphics.fill(x, y, x + 144, y + 52, 0xFF303340);
            graphics.fill(x + 2, y + 2, x + 142, y + 50, 0xFFCCD0DC);
            var prompt = deletion == Deletion.SFM ? codeText("clear_confirm", "Clear SFM data and routes?")
                : tr("workspace.delete_prompt", "Delete channel %s?", selectedChannel);
            graphics.centeredText(font, prompt, x + 72, y + 10, 0xFFFFFFFF);
            ZhiziPanelTheme.button(graphics, x + 6, y + 28, 64, 19, true,
                mouseX >= x + 6 && mouseX < x + 70 && mouseY >= y + 28 && mouseY < y + 47, false, false);
            ZhiziPanelTheme.button(graphics, x + 74, y + 28, 64, 19, true,
                mouseX >= x + 74 && mouseX < x + 138 && mouseY >= y + 28 && mouseY < y + 47, false, false);
            drawCellText(graphics, tr("workspace.delete_yes", "Yes").getString(), x + 38, y + 33, 0xFF913C3C);
            drawCellText(graphics, tr("workspace.delete_no", "No").getString(), x + 106, y + 33, ZhiziPanelTheme.BUTTON_TEXT);
            graphics.pose().popMatrix();
        }
        if (!programmer() && form == null && portDraft != null && portDraft.mode != null
            && inspectedCell != null && inspectedCell.device() != null) {
            var bound = portDraft.card;
            var stack = bound == null ? ItemStack.EMPTY : menu.slots.stream().skip(DispatcherManagementMenu.FIRST_CARD)
                .map(slot -> slot.getItem()).filter(item -> bound.equals(cn.blockforge.zhizi.item.DispatchCardItem.id(item)))
                .findFirst().orElse(ItemStack.EMPTY);
            if (stack.isEmpty()) {
                drawCardOutline(graphics, leftPos + ioX() + 1, topPos + footerY() + 3);
                if (bound != null) graphics.fill(leftPos + ioX() + 13, topPos + footerY() + 14, leftPos + ioX() + 16, topPos + footerY() + 17, 0xFFC86B56);
            } else graphics.item(stack, leftPos + ioX() + 1, topPos + footerY() + 3);
            if (overCardBinding(mouseX, mouseY) && bound != null && stack.isEmpty()) {
                graphics.setTooltipForNextFrame(font, tr("cards.missing", "Linked card is missing. This connector is paused."), mouseX, mouseY);
            }
        }
        if (programmer()) {
            for (int index = DispatcherManagementMenu.FIRST_CARD; index < menu.firstStorageSlot(); index++) {
                var slot = menu.slots.get(index);
                if (slot.hasItem() || !isHovering(slot.x, slot.y, 16, 16, mouseX, mouseY)) continue;
                graphics.setTooltipForNextFrame(font, index == DispatcherManagementMenu.FIRST_CARD
                    ? tr("programmer.paper", "Insert a blank Integrated Dynamics variable card")
                    : tr("programmer.read", "Insert a programmed variable card to read or edit"), mouseX, mouseY);
            }
        }
        if (draggingCard && !draggedCard.isEmpty())
            graphics.item(draggedCard, mouseX - 8, mouseY - 8);
        if (draggingMark && !draggedMark.isEmpty()) {
            graphics.pose().pushMatrix();
            try {

                graphics.item(draggedMark, mouseX - 8, mouseY - 8);
            } finally {
                graphics.pose().popMatrix();
            }
        }
    }
    private Component statusLine() {
        var pending = model.pending();
        if (pendingSfmImport != null || pending != null && pending.operation() == ManagementRequest.Operation.SFM_IMPORT)
            return codeText("importing", "Importing SFM…");
        if (!localError.isEmpty()) return UiText.status(localError);
        if (model.staleDraft() && model.dirty()) return tr("workspace.stale", "The saved program changed. Reload to edit it.");
        if (model.dirty() && !programmer()) return tr("workspace.draft", "Unsaved draft");
        if (!workspaceOpen || network.isEmpty()) return null;
        return tr("workspace.network_status", "Network · %s", friendly(network));
    }

    @Override public boolean keyPressed(KeyEvent input) {
        int key = input.key();
        // Focused text fields consume inventory-letter input; ESC always retains vanilla close behavior.
        if(key!=256&&getFocused() instanceof EditBox box){box.keyPressed(input);return true;}
        return super.keyPressed(input);
    }
    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        double localX = fromScreen(x, width), localY = fromScreen(y, height);
        int sfmRight = compactWidth ? leftPos + matrixWidth() + 6 : leftPos;
        if (sfmSidebarVisible() && localX >= leftPos - sfmSideWidth() && localX < sfmRight
            && localY >= sfmTop() && localY < topPos + panelBottom() && vertical != 0) {
            sfmScroll = Math.max(0, sfmScroll - (int) Math.signum(vertical));
            rebuildSfmLabels();
            return true;
        }

        x = fromScreen(x, width);
        y = fromScreen(y, height);
        if (vertical != 0) {
            int delta = vertical < 0 ? 1 : -1;
            if (editingEntry && x >= leftPos + EDITOR_LIST_X - 3 && x < leftPos + EDITOR_X - 4
                && y >= topPos + PALETTE_TOP && y < topPos + panelBottom()) {
                paletteScroll += delta;
                rebuildLogicPalette();
                return true;
            }
            if (matrixVisible() && x >= leftPos + 32 && x < leftPos + 32 + visibleChannels() * CHANNEL_PITCH
                && (y >= topPos + MATRIX_HEADER && y < topPos + MATRIX_TOP
                    || y >= topPos + channelBarY() && y < topPos + channelBarY() + 7)) {
                channelScroll = Math.clamp(channelScroll + delta, 0, DispatchWorkspace.CHANNEL_COUNT - visibleChannels());
                rebuildMatrix();
                return true;
            }
            if (matrixVisible() && x >= leftPos + 7 && x < leftPos + matrixWidth() + 8
                && y >= topPos + MATRIX_TOP && y < topPos + channelBarY()) {
                setMatrixScroll(matrixScroll + delta);
                return true;
            }
            if (x >= inspectorX() - 4 && x < inspectorX() + inspectorWidth()
                && y >= topPos + INSPECTOR_TOP && y < topPos + footerY()) {
                scroll(delta);
                return true;
            }
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    private void setMatrixScroll(int offset) {
        int next = Math.clamp(offset, 0, Math.max(0, deviceFaceCount - (visibleDeviceRows())));
        if (next != matrixScroll) {
            matrixScroll = next;
            rebuildMatrix();
        }
    }
    @Override public void removed(){rememberPage();ManagementClientInbox.clear();queued=null;super.removed();}
}
