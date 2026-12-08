package cn.blockforge.zhizi.computer.runtime;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import static cn.blockforge.zhizi.computer.api.ComputerServices.*;
import cn.blockforge.zhizi.computer.blockentity.ComputerDeviceBlockEntity;
import cn.blockforge.zhizi.computer.block.ComputerMachineKind;
import cn.blockforge.zhizi.computer.books.BookContracts.DescriptorSnapshot;
import cn.blockforge.zhizi.computer.core.*;
import cn.blockforge.zhizi.computer.hardware.*;
import cn.blockforge.zhizi.computer.item.ComputerHardwareItem;
import cn.blockforge.zhizi.computer.network.NetworkProof;
import cn.blockforge.zhizi.computer.storage.*;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import cn.blockforge.zhizi.search.PinyinSearch;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Live AE discovery and the single fresh gate to the Overworld store. Only level Post mints proofs. */
public final class ComputerAuthority implements ComputerWorldService.Authority, DomainService,
        ComputerCatalogService, TaskService, VolumeService {
    public static final int MAX_LOADED = 512, MAX_PENDING = 256;
    private final ServerLevel level;
    private final ComputerSavedData saved;
    private final Map<UUID, ComputerEndpoint> loaded = new LinkedHashMap<>();
    private final Map<UUID, NetworkProof> proofs = new HashMap<>();
    private final Map<UUID, Long> configured = new HashMap<>();
    private final ArrayDeque<Pending> pending = new ArrayDeque<>();
    private long serviceTick = Long.MIN_VALUE;
    private int taskCursor, ingestCursor;
    private final Map<UUID,Long> ingestDue = new HashMap<>();
    private ComputerDefinitionSnapshot definitions;
    private Map<String, String> bookTitles;
    private final ComputerBookIngestService books;
    private final ComputerInferenceService inference;
    private final ComputerEncodingService encoding;
    public ComputerEncodingService encoding() { return encoding; }
    StoredTypedDocuments documents() { return saved.documents(); }
    public ComputerBookIngestService books() { return books; }
    public ComputerInferenceService inference() { return inference; }
    ComputerJobStore jobs() { return saved.jobs(); }
    ComputerEndpoint device(NetworkProof proof) { return check(proof)==ResultCode.OK ? loaded.get(proof.endpointRegistration()) : null; }
    private record Pending(UUID registration, UUID actor, Consumer<ComputerAuthority> action) {}
    public ComputerAuthority(ServerLevel level) {
        this.level = level; saved = ComputerSavedData.get(level);
        definitions = ComputerDefinitions.current();
        bookTitles = bookTitles(definitions.books());
        books = new ComputerBookIngestService(this); inference = new ComputerInferenceService(this); encoding = new ComputerEncodingService(this);
    }
    public ComputerDefinitionSnapshot definitions() { return definitions; }
    /** C2 validates the complete candidate before publishing; all prior proofs/reservations become stale. */
    public void publishDefinitions(ComputerDefinitionSnapshot next) {
        if (next.epoch() <= definitions.epoch()) throw new IllegalArgumentException("definition epoch must advance");
        for (var p : next.hardware().values()) validateProfile(p);
        definitions = next; bookTitles = bookTitles(next.books()); proofs.clear(); configured.clear();
        if (saved.writable()) for (var d : saved.store().snapshot().domains()) {
            saved.store().invalidateMount(d.id()); saved.store().pause(d.id());
        }
    }

    private static Map<String, String> bookTitles(DescriptorSnapshot books) {
        var titles = new HashMap<String, String>();
        books.byItem().values().forEach(book -> titles.put(book.typeId().value().toString(), book.fallbackTitle()));
        return Map.copyOf(titles);
    }
    private static void validateProfile(HardwareProfile p) {
        if (p.kind() != HardwareProfile.Kind.CPU && p.inferenceCompute() != 0
                || p.kind() != HardwareProfile.Kind.RAM && p.memoryRU() != 0
                || p.kind() != HardwareProfile.Kind.DISK && p.maxDataTypes() != 0
                || p.kind() == HardwareProfile.Kind.FAN && !p.features().isEmpty())
            throw new IllegalArgumentException("profile kind effects");
    }
    ComputerStore store() { return saved.store(); }
    public boolean writable() { return saved.writable(); }
    @Override public void register(ComputerEndpoint device) {
        if (loaded.size() < MAX_LOADED || loaded.containsKey(device.registration())) loaded.put(device.registration(), device);
    }
    @Override public void unregister(ComputerEndpoint device) {
        loaded.remove(device.registration()); configured.remove(device.registration()); inference.forget(device.registration());
        ingestDue.remove(device.registration()); invalidate(device);
        if (writable() && device.machineKind().isHost()) store().unregister(device.registration());
    }
    @Override public void invalidate(ComputerEndpoint device) {
        var domains = new HashSet<UUID>();
        proofs.values().removeIf(p -> {
            boolean affected = p.endpointRegistration().equals(device.registration()) || p.hostRegistration().equals(device.registration());
            if (affected) domains.add(p.computerId().value()); return affected;
        });
        if (writable()) for (var domain : domains) { store().invalidateMount(domain); store().pause(domain); }
    }
    private boolean actual(ComputerEndpoint d) {
        return d != null && d.getLevel() == level && d.actual() && loaded.get(d.registration()) == d;
    }
    private ComputerDeviceBlockEntity physicalHost(UUID registration) {
        var endpoint = loaded.get(registration);
        return endpoint instanceof ComputerDeviceBlockEntity be && be.kind().isHost() ? be : null;
    }
    private java.util.stream.Stream<ComputerDeviceBlockEntity> physicalHosts() {
        return loaded.values().stream().filter(ComputerDeviceBlockEntity.class::isInstance)
                .map(ComputerDeviceBlockEntity.class::cast).filter(d -> d.kind().isHost());
    }
    private void registerHost(ComputerDeviceBlockEntity device) {
        if (!device.machineKind().isHost() || device.ownerId().isEmpty() || device.identityBlocked()) return;
        var registered = store().register(device.hostId(), device.computerId(), device.ownerId().get(),
                device.persistentLocation(), device.hostGeneration(), device.registration());
        if (!registered.ok()) return;
        syncHardware(device);
    }
    private Optional<HardwareProfile> profile(ItemStack stack) {
        if (!(stack.getItem() instanceof ComputerHardwareItem item)) return Optional.empty();
        var p = definitions.hardware().get(item.profileId());
        return p != null && p.kind() == item.hardwareKind() && p.stage() == item.stage() ? Optional.of(p) : Optional.empty();
    }
    private Map<Integer, ComputerHardwareRules.Module> modules(ComputerDeviceBlockEntity host, int replace, ItemStack replacement) {
        var out = new HashMap<Integer, ComputerHardwareRules.Module>();
        for (int i = 0; i < host.physicalInventory().getContainerSize(); i++) {
            var stack = i == replace ? replacement : host.physicalInventory().getItem(i);
            if (stack.isEmpty()) continue;
            var p = profile(stack).orElseThrow(() -> new IllegalArgumentException("unknown hardware"));
            if (stack.getCount() != 1 || !ComputerHardwareRules.fits(i, p.kind().name())) throw new IllegalArgumentException("hardware slot");
            out.put(i, new ComputerHardwareRules.Module(p.kind().name(), p.inferenceCompute(), p.maxDataTypes(), p.memoryRU(),
                    p.features().stream().map(Object::toString).collect(java.util.stream.Collectors.toSet())));
        }
        return out;
    }
    public boolean canChangeHardware(ComputerDeviceBlockEntity host, int slot, ItemStack replacement) {
        if (!writable() || !actual(host) || host.ownerId().isEmpty() || store().conflict(host.computerId())) return false;
        try {
            var total = ComputerHardwareRules.totals(modules(host, slot, replacement));
            if (total.memory() < store().usedRU(host.computerId())) return false;
            var old = host.physicalInventory().getItem(slot).get(ZhiziRegistries.COMPUTER_VOLUME.get());
            return old == null || ItemStack.isSameItemSameComponents(host.physicalInventory().getItem(slot), replacement)
                    || store().canUnmount(host.hostId(), old.volumeId().value()) == ComputerStore.Code.OK;
        } catch (IllegalArgumentException invalid) { return false; }
    }
    public boolean unmountPhysical(ComputerDeviceBlockEntity host, VolumeReference volume) {
        if (!writable() || !actual(host)) return false;
        return store().unmount(host.hostId(), volume.volumeId().value()) == ComputerStore.Code.OK;
    }
    private VolumeReference reference(ComputerStore.Volume v) {
        return new VolumeReference(new VolumeId(v.id()), new ProfileId(ResourceLocation.parse(v.profile())), v.generation());
    }
    private void syncHardware(ComputerDeviceBlockEntity host) {
        if (configured.getOrDefault(host.registration(), -1L) == host.hardwareRevision()) return;
        var mounted = new HashSet<UUID>(); boolean valid = true;
        if (host.machineKind().fixedHardware()) {
            int stage = host.machineKind().stage().orElseThrow().ordinal();
            String suffix = host.machineKind().stage().orElseThrow().name().toLowerCase(Locale.ROOT);
            String disk = new String[]{"hdd_np", "flash_bp", "topology_dp", "topology_zmp"}[stage];
            var cpu = definitions.hardware().get(ComputerHardwareCatalog.DEFAULTS.get("cpu_" + suffix).id());
            var ram = definitions.hardware().get(ComputerHardwareCatalog.DEFAULTS.get("ram_" + suffix).id());
            var sound = definitions.hardware().get(ComputerHardwareCatalog.DEFAULTS.get("sound_card_" + suffix).id());
            var diskProfile = definitions.hardware().get(ComputerHardwareCatalog.DEFAULTS.get(disk).id());
            if (host.fixedVolume().isEmpty()) {
                var created = store().createVolume(host.ownerId().orElseThrow(), diskProfile.id().value().toString(), diskProfile.maxDataTypes());
                if (!created.ok()) return; host.fixedVolume(reference(created.value()));
            }
            var ref = host.fixedVolume().orElseThrow();
            valid = ref.profileId().equals(diskProfile.id()) && store().configure(host.hostId(), ram.memoryRU(), cpu.inferenceCompute(),
                    sound.features().stream().map(Object::toString).collect(java.util.stream.Collectors.toSet())) == ComputerStore.Code.OK;
            if (valid && store().mount(host.hostId(), host.registration(), -1, ref.volumeId().value(), ref.profileId().value().toString(), ref.generation()).ok())
                mounted.add(ref.volumeId().value());
            else valid = false;
        } else {
            final ComputerHardwareRules.Totals total;
            try { total = ComputerHardwareRules.totals(modules(host, -1, ItemStack.EMPTY)); }
            catch (IllegalArgumentException invalid) { store().invalidateMount(host.computerId()); return; }
            if (store().configure(host.hostId(), total.memory(), total.compute(), total.features()) != ComputerStore.Code.OK) {
                store().pause(host.computerId()); return;
            }
            for (int slot = 1; slot <= 2; slot++) {
                var stack = host.physicalInventory().getItem(slot); if (stack.isEmpty()) continue;
                var p = profile(stack).orElseThrow();
                var ref = stack.get(ZhiziRegistries.COMPUTER_VOLUME.get());
                if (ref == null) {
                    var created = store().createVolume(host.ownerId().orElseThrow(), p.id().value().toString(), p.maxDataTypes());
                    if (!created.ok()) { valid = false; continue; }
                    ref = reference(created.value()); stack.set(ZhiziRegistries.COMPUTER_VOLUME.get(), ref); host.physicalInventory().setChanged();
                }
                if (!ref.profileId().equals(p.id())) { valid = false; continue; }
                if (store().mount(host.hostId(), host.registration(), slot, ref.volumeId().value(), ref.profileId().value().toString(), ref.generation()).ok())
                    mounted.add(ref.volumeId().value());
                else valid = false;
            }
        }
        store().retainLeases(host.hostId(), host.registration(), mounted);
        if (valid) configured.put(host.registration(), host.hardwareRevision());
        else { configured.remove(host.registration()); store().pause(host.computerId()); }
    }
    @Override public void refreshProofs(long now, List<ComputerEndpoint> directory) {
        serviceTick = now; proofs.clear(); if (!writable()) return;
        // Only actual block entities may register hardware; parts are endpoint owners only.
        physicalHosts().filter(this::actual).forEach(this::registerHost);
        for (var endpoint : loaded.values()) {
            if (!actual(endpoint) || !endpoint.physicallyOnline() || endpoint.ownerId().isEmpty()) continue;
            var grid = endpoint.gridNode().getGrid();
            var machines = grid.getMachines(ComputerDeviceBlockEntity.class);
            if (machines.size() > MAX_LOADED) continue;
            var candidates = new ArrayList<ComputerDeviceBlockEntity>();
            for (var candidate : machines) if (candidate.machineKind().isHost() && actual(candidate)
                    && candidate.physicallyOnline() && candidate.ownerId().equals(endpoint.ownerId())
                    && candidate.gridNode().getGrid() == grid && !store().conflict(candidate.computerId())
                    && configured.getOrDefault(candidate.registration(), -1L) == candidate.hardwareRevision()
                    && store().present(candidate.hostId(), candidate.registration())) candidates.add(candidate);
            ComputerDeviceBlockEntity chosen = null;
            if (endpoint.machineKind().isHost()) chosen = candidates.stream().filter(h -> h == endpoint).findFirst().orElse(null);
            else if (endpoint.selectedHost().isPresent()) {
                chosen = candidates.stream().filter(h -> endpoint.selectedHost().get().equals(h.hostId())
                        && endpoint.selectedComputer().filter(h.computerId()::equals).isPresent()).findFirst().orElse(null);
            } else if (candidates.size() == 1) {
                chosen = candidates.getFirst(); endpoint.selectHost(chosen.computerId(), chosen.hostId());
            }
            if (chosen == null) continue;
            proofs.put(endpoint.registration(), new NetworkProof(new ComputerId(chosen.computerId()), new HostId(chosen.hostId()),
                    endpoint.ownerId().get(), endpoint.registration(), chosen.registration(), grid, endpoint.nodeEpoch(),
                    endpoint.topologyEpoch(), endpoint.selectionRevision(), store().epoch(chosen.computerId()), definitions.epoch(), now));
        }
    }
    public ResultCode check(NetworkProof proof) {
        if (!writable() || proof == null || proofs.get(proof.endpointRegistration()) != proof
                || serviceTick != level.getGameTime() || proof.serviceTick() != serviceTick) return ResultCode.STALE_PROOF;
        var endpoint = loaded.get(proof.endpointRegistration()); var host = physicalHost(proof.hostRegistration());
        if (!actual(endpoint) || !actual(host) || !endpoint.physicallyOnline() || !host.physicallyOnline()) return ResultCode.OFFLINE;
        if (store().conflict(proof.computerId().value())) return ResultCode.HOST_CONFLICT;
        if (!store().allowed(proof.computerId().value(), proof.owner()) || !endpoint.ownerId().filter(proof.owner()::equals).isPresent()
                || !host.ownerId().filter(proof.owner()::equals).isPresent()) return ResultCode.DOMAIN_DENIED;
        if (endpoint.nodeEpoch() != proof.nodeEpoch() || endpoint.topologyEpoch() != proof.topologyEpoch()
                || endpoint.selectionRevision() != proof.aclEpoch() || definitions.epoch() != proof.definitionEpoch()
                || store().epoch(host.computerId()) != proof.mountEpoch()
                || endpoint.gridNode().getGrid() != proof.grid() || host.gridNode().getGrid() != proof.grid()
                || !host.hostId().equals(proof.hostId().value()) || !host.computerId().equals(proof.computerId().value())) return ResultCode.STALE_PROOF;
        return ResultCode.OK;
    }
    public Result<NetworkProof> currentComputerProof(ComputerEndpoint device, Actor actor) {
        if (!actual(device) || !device.ownerId().filter(actor.playerId()::equals).isPresent()) return Result.refused(ResultCode.DOMAIN_DENIED);
        var p = proofs.get(device.registration());
        if (p == null) return Result.refused(device instanceof ComputerDeviceBlockEntity be && be.kind().isHost() && writable() && (be.identityBlocked() || store().conflict(be.computerId()))
                ? ResultCode.HOST_CONFLICT : device.physicallyOnline() ? ResultCode.NO_HOST : ResultCode.OFFLINE);
        var code = check(p); return code == ResultCode.OK ? ok(p) : Result.refused(code);
    }
    @Override public Result<NetworkProof> prove(Endpoint endpoint, Actor actor, long tick) {
        var device = loaded.get(endpoint.registration());
        if (tick != serviceTick || device == null || !GlobalPos.of(level.dimension(), device.getBlockPos()).equals(endpoint.position()))
            return Result.refused(ResultCode.STALE_PROOF);
        return currentComputerProof(device, actor);
    }
    @Override public Result<DomainSelection> selectHost(Endpoint endpoint, HostId selected, Actor actor, Revision expectedRevision) {
        var device = loaded.get(endpoint.registration());
        if (!actual(device) || device.machineKind().isHost() || !GlobalPos.of(level.dimension(), device.getBlockPos()).equals(endpoint.position())
                || !device.ownerId().filter(actor.playerId()::equals).isPresent()) return Result.refused(ResultCode.DOMAIN_DENIED);
        if (device.selectionRevision() != expectedRevision.value()) return Result.refused(ResultCode.STALE_REVISION);
        if (!device.physicallyOnline()) return Result.refused(ResultCode.OFFLINE);
        var grid = device.gridNode().getGrid();
        var machines = grid.getMachines(ComputerDeviceBlockEntity.class); if (machines.size() > MAX_LOADED) return Result.refused(ResultCode.BUDGET_YIELD);
        for (var host : machines) if (actual(host) && host.machineKind().isHost() && host.hostId().equals(selected.value())
                && host.ownerId().filter(actor.playerId()::equals).isPresent() && host.physicallyOnline()
                && host.gridNode().getGrid() == grid && store().allowed(host.computerId(), actor.playerId())) {
            device.selectHost(host.computerId(), host.hostId());
            return ok(new DomainSelection(new ComputerId(host.computerId()), selected, new Revision(device.selectionRevision())));
        }
        return Result.refused(ResultCode.DOMAIN_DENIED);
    }
    public List<UUID> candidateHostIds(ComputerEndpoint endpoint, Actor actor) {
        if (!actual(endpoint) || !endpoint.physicallyOnline() || !endpoint.ownerId().filter(actor.playerId()::equals).isPresent()) return List.of();
        var grid=endpoint.gridNode().getGrid();
        var machines=grid.getMachines(ComputerDeviceBlockEntity.class); if(machines.size()>MAX_LOADED)return List.of();
        return machines.stream().filter(h->(!h.machineKind().fixedHardware()||h.machineKind().stage().orElseThrow().ordinal()>=HardwareProfile.Stage.DP.ordinal())&&actual(h)&&h.machineKind().isHost()&&h.physicallyOnline()&&h.ownerId().filter(actor.playerId()::equals).isPresent()
                &&h.gridNode().getGrid()==grid&&store().allowed(h.computerId(),actor.playerId()))
                .map(ComputerDeviceBlockEntity::hostId).sorted().limit(32).toList();
    }
    public ComputerStore.Inventory volumeInventory(NetworkProof proof) {
        if (check(proof) != ResultCode.OK) throw new IllegalStateException("fresh proof required");
        return store().inventory(proof.computerId().value());
    }
    public record HardwareSnapshot(int inferenceCompute, int memoryRU, int scoreLimit, Set<ResourceLocation> features,
            long configurationRevision, boolean fixed) {}
    public HardwareSnapshot hardwareSnapshot(NetworkProof proof) {
        var inventory = volumeInventory(proof); var host = physicalHost(proof.hostRegistration()); int scoreLimit = 0;
        if (host.machineKind().fixedHardware()) {
            var id = ComputerHardwareCatalog.DEFAULTS.get("sound_card_" + host.machineKind().stage().orElseThrow().name().toLowerCase(Locale.ROOT)).id();
            scoreLimit = definitions.hardware().get(id).scoreLimit();
        } else {
            var p = profile(host.physicalInventory().getItem(6)); if (p.isPresent()) scoreLimit = p.get().scoreLimit();
        }
        return new HardwareSnapshot(inventory.compute(), inventory.memoryRU(), scoreLimit,
                inventory.features().stream().map(ResourceLocation::parse).collect(java.util.stream.Collectors.toUnmodifiableSet()),
                host.hardwareRevision(), host.machineKind().fixedHardware());
    }
    public boolean catalogHas(NetworkProof proof, DataTypeId type) {
        return check(proof) == ResultCode.OK && store().entry(proof.computerId().value(), type.value().toString()).isPresent();
    }
    public Optional<DataEntry> catalogEntry(NetworkProof proof, DataTypeId type) {
        return check(proof) == ResultCode.OK ? store().entry(proof.computerId().value(), type.value().toString()).map(ComputerAuthority::entry) : Optional.empty();
    }
    @Override public Result<CatalogPage> page(NetworkProof proof, CatalogFilter filter, Optional<String> cursor, int limit) {
        var code = check(proof); if (code != ResultCode.OK) return Result.refused(code);
        if (!loaded.get(proof.endpointRegistration()).machineKind().exposesCatalog()) return Result.refused(ResultCode.DOMAIN_DENIED);
        if (limit < 1 || limit > 32 || filter.search().length() > 128) return Result.refused(ResultCode.INVALID_COMMAND);
        long revision = store().inventory(proof.computerId().value()).revision();
        int offset = 0;
        if (cursor.isPresent()) try {
            var parts = cursor.get().split(":", 2);
            if (parts.length != 2 || Long.parseLong(parts[0]) != revision) return Result.refused(ResultCode.STALE_REVISION);
            offset = Integer.parseInt(parts[1]);
        } catch (RuntimeException invalid) { return Result.refused(ResultCode.INVALID_COMMAND); }
        var query = PinyinSearch.query(filter.search());
        var all = store().entries(proof.computerId().value()).stream().filter(e -> filter.category().isEmpty()
                || filter.category().get().name().equals(e.category()))
            .filter(e -> query.matches(e.type()) || query.matches(e.name()) || query.matches(bookTitles.getOrDefault(e.type(), "")))
            .toList();
        if (offset < 0 || offset > all.size()) return Result.refused(ResultCode.INVALID_COMMAND);
        // Entries are bounded in the core; use a byte estimate to keep the reply below 24 KiB.
        var result = new ArrayList<DataEntry>(); int bytes = 128, end = offset;
        while (end < all.size() && result.size() < limit) {
            var e = all.get(end); int estimate = (e.type().length() + e.name().length() + e.icon().length() + e.source().length())
                    * 4 + 256;
            if (bytes + estimate > 24 * 1024) break; bytes += estimate; result.add(entry(e)); end++;
        }
        return ok(new CatalogPage(result, end < all.size() && end > offset ? Optional.of(revision + ":" + end) : Optional.empty(),
                new Revision(revision), all.size()));
    }
    @Override public Result<Reservation> reserve(NetworkProof proof, DataTypeId type, OperationId operation) {
        var code = check(proof); if (code != ResultCode.OK) return Result.refused(code);
        var r = store().reserve(proof.computerId().value(), proof.owner(), type.value().toString(), operation.value());
        return convert(r, t -> new Reservation(t.token(), proof.computerId(), type, operation, new Revision(t.revision()), t.mountEpoch()));
    }
    @Override public Result<DataEntry> commit(NetworkProof proof, Reservation reservation, DataEntry value, Revision expectedRevision) {
        var code = check(proof); if (code != ResultCode.OK) return Result.refused(code);
        if (!reservation.computerId().equals(proof.computerId())) return Result.refused(ResultCode.DOMAIN_DENIED);
        var done = store().completed(proof.computerId().value(), reservation.operationId().value());
        if (done.isPresent()) return done.get().type().equals(value.typeId().value().toString())
                ? new Result<>(ResultCode.ALREADY_OWNED, Optional.of(entry(done.get().entry())), "")
                : Result.refused(ResultCode.INVALID_COMMAND);
        var t = store().ticket(reservation.token()); if (t.isEmpty()) return Result.refused(ResultCode.STALE_REVISION);
        if (!t.get().operation().equals(reservation.operationId().value()) || !t.get().type().equals(value.typeId().value().toString()))
            return Result.refused(ResultCode.INVALID_COMMAND);
        return convert(store().commit(proof.owner(), t.get(), entry(value), expectedRevision.value()), ComputerAuthority::entry);
    }
    public void releaseReservation(Reservation reservation) { if (writable()) store().release(reservation.token()); }
    /** C2 owns recipe/dependency validation and invokes this only with a fresh proof and explicit nonzero RU. */
    public Result<TaskSnapshot> startReservedWork(NetworkProof proof, DataTypeId type, OperationId operation, int ru, long duration) {
        var code = check(proof); if (code != ResultCode.OK) return Result.refused(code);
        var endpoint = loaded.get(proof.endpointRegistration());
        return convert(store().start(proof.computerId().value(), proof.owner(), endpoint.instanceId(), type.value().toString(), operation.value(),
                ru, duration, serviceTick), ComputerAuthority::task);
    }
    @Override public Result<TaskSnapshot> start(DataTypeId type, TaskParameters parameters, OperationId operation, NetworkProof proof) {
        var code = check(proof); if (code != ResultCode.OK) return Result.refused(code);
        var document = encoding.document(proof, type);
        if (document.isEmpty()) return Result.refused(ResultCode.DEFINITION_UNAVAILABLE);
        if (!parameters.values().isEmpty()) return Result.refused(ResultCode.INVALID_COMMAND);
        var draft = document.get();
        try { TypedDocumentCodec.validate(draft); } catch (RuntimeException invalid) { return Result.refused(ResultCode.INVALID_COMMAND); }
        var hardware = hardwareSnapshot(proof);
        for (var ref : draft.refs()) {
            var owned = catalogEntry(proof, ref.typeId());
            if (owned.isEmpty() || !owned.get().revision().equals(ref.revision())) return Result.refused(ResultCode.STALE_REVISION);
        }
        if (draft instanceof SoftwareDraft software && !hardware.features().containsAll(software.requiredFeatures()))
            return Result.refused(ResultCode.INVALID_PROFILE);
        if (draft instanceof ScoreDraft score && (score.events().size() > hardware.scoreLimit()
                || !hardware.features().contains(ResourceLocation.parse("zhizi:score")))) return Result.refused(ResultCode.INVALID_PROFILE);
        int ru = draft instanceof SoftwareDraft software ? software.memoryRU() : 1;
        if (ru <= 0) return Result.refused(ResultCode.INVALID_COMMAND);
        long duration = draft instanceof SoftwareDraft software ? Long.parseLong(software.parameters().getOrDefault("duration","200"))
                : draft instanceof ScoreDraft score ? Math.max(20,score.events().stream().mapToLong(e -> (long)e.tick()+e.duration()).max().orElse(20)) : 200;
        return startReservedWork(proof, type, operation, ru, duration);
    }
    @Override public Result<TaskSnapshot> stop(TaskId id, Actor actor) {
        if (!writable()) return Result.refused(ResultCode.DEFINITION_UNAVAILABLE);
        var result = convert(store().stop(id.value(), actor.playerId()), ComputerAuthority::task);
        if (result.code() == ResultCode.OK) inference.stopped(id.value());
        return result;
    }
    public List<TaskSnapshot> taskSnapshots(NetworkProof proof) {
        if (check(proof) != ResultCode.OK) return List.of();
        return store().tasks().stream().filter(t -> t.computer().equals(proof.computerId().value())).map(ComputerAuthority::task).toList();
    }
    public ResultCode queuePost(ComputerEndpoint anchor, Actor actor, Consumer<ComputerAuthority> command) {
        if (!actual(anchor) || !anchor.ownerId().filter(actor.playerId()::equals).isPresent()) return ResultCode.DOMAIN_DENIED;
        if (pending.size() >= MAX_PENDING) return ResultCode.BUDGET_YIELD;
        pending.addLast(new Pending(anchor.registration(), actor.playerId(), Objects.requireNonNull(command))); return ResultCode.OK;
    }
    @Override public void runDue(long now, ComputerBudget budget) {
        int commands = pending.size();
        while (commands-- > 0 && !pending.isEmpty() && budget.takeCommand()) {
            var command = pending.removeFirst(); var anchor = loaded.get(command.registration());
            if (actual(anchor) && anchor.ownerId().filter(command.actor()::equals).isPresent()) command.action().accept(this);
        }
        if (writable()) {
            var devices = new ArrayList<>(loaded.values()); int visited = 0, worked = 0;
            while (visited++ < devices.size() && worked < 16 && budget.remainingWork() > 0) {
                if (ingestCursor >= devices.size()) ingestCursor = 0;
                var endpoint = devices.get(ingestCursor++);
                if (!(endpoint instanceof ComputerDeviceBlockEntity device) || !actual(device) || device.machineKind() != ComputerMachineKind.BOOK_INGESTOR
                        || ingestDue.getOrDefault(device.registration(), 0L) > now) continue;
                if (!budget.takeWork()) break; worked++; ingestDue.put(device.registration(), now + 20);
                var proof = proofs.get(device.registration());
                if (check(proof) == ResultCode.OK) books.due(device, proof);
                else device.ingestStatus(proof == null ? ResultCode.OFFLINE : check(proof));
            }
        }
        advance(now, budget);
    }
    @Override public Progress advance(long now, ComputerBudget budget) {
        if (!writable() || now != serviceTick || now != level.getGameTime()) return new Progress(ResultCode.STALE_PROOF, 0, now + 1);
        var tasks = store().tasks(); int visited = 0, done = 0; var perHost = new HashMap<UUID, Integer>();
        while (visited++ < tasks.size() && budget.remainingWork() > 0) {
            if (taskCursor >= tasks.size()) taskCursor = 0;
            var t = tasks.get(taskCursor++);
            if (!Set.of("STARTING", "RUNNING", "PAUSED").contains(t.state())) { inference.stopped(t.id()); continue; }
            if (t.nextDue() > now || perHost.getOrDefault(t.computer(), 0) >= 8) continue;
            if (!budget.takeWork()) break; perHost.merge(t.computer(), 1, Integer::sum);
            var proof = proofs.values().stream().filter(p -> p.computerId().value().equals(t.computer())
                    && loaded.get(p.endpointRegistration()).instanceId().equals(t.endpoint())).findFirst().orElse(null);
            boolean ready = inference.beforeAdvance(t, proof, now) && encoding.beforeAdvance(t, proof);
            store().advance(t.id(), now, check(proof) == ResultCode.OK && ready); done++;
        }
        return new Progress(budget.remainingWork() == 0 ? ResultCode.BUDGET_YIELD : ResultCode.OK, done, now + 1);
    }
    @Override public Result<VolumeReference> mount(HostReference host, VolumeReference ref, Actor actor) {
        var d = hostDevice(host, actor); if (d == null) return Result.refused(ResultCode.DOMAIN_DENIED);
        // Service cannot invent installed disks: it must refer to an actual physical slot or intrinsic fixed volume.
        if (d.machineKind().fixedHardware()) {
            if (!d.fixedVolume().filter(ref::equals).isPresent()) return Result.refused(ResultCode.INVALID_PROFILE);
            return convert(store().mount(d.hostId(), d.registration(), -1, ref.volumeId().value(), ref.profileId().value().toString(), ref.generation()), this::reference);
        }
        for (int slot = 1; slot <= 2; slot++) if (ref.equals(d.physicalInventory().getItem(slot).get(ZhiziRegistries.COMPUTER_VOLUME.get())))
            return convert(store().mount(d.hostId(), d.registration(), slot, ref.volumeId().value(), ref.profileId().value().toString(), ref.generation()), this::reference);
        return Result.refused(ResultCode.INVALID_PROFILE);
    }
    @Override public Result<VolumeReference> prepareUnmount(HostReference host, VolumeId volume, Actor actor) {
        var d = hostDevice(host, actor); if (d == null || d.machineKind().fixedHardware()) return Result.refused(ResultCode.DOMAIN_DENIED);
        var v = store().volume(volume.value()); if (v.isEmpty()) return Result.refused(ResultCode.INVALID_PROFILE);
        var code = store().canUnmount(d.hostId(), volume.value());
        // Preparation only; actual extraction releases the lease after a real destination is available.
        return code == ComputerStore.Code.OK ? ok(reference(v.get())) : Result.refused(code(code));
    }
    private ComputerDeviceBlockEntity hostDevice(HostReference ref, Actor actor) {
        if (!writable()) return null;
        return physicalHosts().filter(d -> actual(d) && d.machineKind().isHost() && d.hostId().equals(ref.hostId().value())
                && d.computerId().equals(ref.computerId().value()) && d.hostGeneration() == ref.generation()
                && GlobalPos.of(level.dimension(), d.getBlockPos()).equals(ref.position())
                && d.ownerId().filter(actor.playerId()::equals).isPresent() && store().allowed(d.computerId(), actor.playerId())).findFirst().orElse(null);
    }
    public Result<HostReference> sealForRemoval(ComputerDeviceBlockEntity device) {
        if (!writable() || !actual(device) || !device.machineKind().isHost()) return Result.refused(ResultCode.DOMAIN_DENIED);
        registerHost(device);
        return convert(store().seal(device.hostId(), device.registration(), device.persistentLocation()), h ->
                new HostReference(new ComputerId(h.computer()), new HostId(h.host()), GlobalPos.of(level.dimension(), device.getBlockPos()), h.generation()));
    }
    @Override public Result<HostReference> recoverHost(HostReference ref, Actor actor) {
        if (!writable() || !ref.position().dimension().equals(level.dimension())) return Result.refused(ResultCode.DOMAIN_DENIED);
        var device = physicalHosts().filter(d -> actual(d) && d.machineKind().isHost() && d.getBlockPos().equals(ref.position().pos())
                && d.ownerId().filter(actor.playerId()::equals).isPresent()).findFirst().orElse(null);
        if (device == null) return Result.refused(ResultCode.DOMAIN_DENIED);
        var result = store().recover(ref.hostId().value(), ref.computerId().value(), actor.playerId(), ref.generation(), device.persistentLocation(), device.registration());
        if (!result.ok()) return Result.refused(code(result.code()));
        var h = result.value(); device.restoreHostIdentity(h.computer(), h.host(), h.generation()); configured.remove(device.registration());
        return ok(new HostReference(new ComputerId(h.computer()), new HostId(h.host()), ref.position(), h.generation()));
    }
    private static ResultCode code(ComputerStore.Code c) { return ResultCode.valueOf(c.name()); }
    private static <T> Result<T> ok(T value) { return new Result<>(ResultCode.OK, Optional.of(value), ""); }
    private static <A, B> Result<B> convert(ComputerStore.Answer<A> answer, java.util.function.Function<A, B> mapper) {
        return new Result<>(code(answer.code()), answer.value() == null ? Optional.empty() : Optional.of(mapper.apply(answer.value())), "");
    }
    private static ComputerStore.Entry entry(DataEntry e) {
        return new ComputerStore.Entry(e.typeId().value().toString(), e.category().name(), e.nameRef(), e.iconRef().toString(), e.revision().value(),
                e.sourceDefinition().toString(), e.payloadHash(), e.payloadRef().toString(), e.owner());
    }
    private static DataEntry entry(ComputerStore.Entry e) {
        return new DataEntry(new DataTypeId(ResourceLocation.parse(e.type())), DataCategory.valueOf(e.category()), e.name(), ResourceLocation.parse(e.icon()),
                new Revision(e.revision()), ResourceLocation.parse(e.source()), e.hash(), ResourceLocation.parse(e.payload()), e.owner());
    }
    private static TaskSnapshot task(ComputerStore.Task t) {
        return new TaskSnapshot(new TaskId(t.id()), new DataTypeId(ResourceLocation.parse(t.type())), TaskState.valueOf(t.state()), t.ru(), t.work());
    }
}
