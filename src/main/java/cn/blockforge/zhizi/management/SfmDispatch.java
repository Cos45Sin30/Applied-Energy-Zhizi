package cn.blockforge.zhizi.management;

import cn.blockforge.zhizi.ae.AeGridDirectory;
import cn.blockforge.zhizi.ae.InterfaceConnectionMode;
import cn.blockforge.zhizi.ae.NodeRole;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.blockentity.LogicEndpoint;
import cn.blockforge.zhizi.logic.DispatchWorkspace;
import cn.blockforge.zhizi.logic.Program;
import cn.blockforge.zhizi.logic.ProgramValidator;
import cn.blockforge.zhizi.membership.MembershipStore;
import cn.blockforge.zhizi.membership.WorldClaimService;
import cn.blockforge.zhizi.membership.ZhiziMembershipSavedData;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import static cn.blockforge.zhizi.management.AccessPolicy.Permission.*;

/** Binds staged SFM routes using the same world and ACL checks with or without a menu. */
public final class SfmDispatch {
    private final ServerLevel level;
    private final UUID actor;
    private final WorldClaimService claims;
    private final ManagementSavedData config;
    private final ZhiziMembershipSavedData membership;

    SfmDispatch(ServerLevel level, UUID actor) {
        this.level = level;
        this.actor = actor;
        claims = new WorldClaimService(level);
        config = ManagementSavedData.get(level);
        membership = ZhiziMembershipSavedData.get(level);
    }

    private boolean allowed(UUID instance, AccessPolicy.Permission permission) {
        return membership.writable() && membership.access().allowed(actor, instance, permission);
    }

    public static void refreshStagedRoutes(ServerLevel level, DispatcherBlockEntity dispatcher, UUID actor) {
        var service = new SfmDispatch(level, actor);
        service.refreshClaims(dispatcher);
        service.reconcile(dispatcher, false);
    }

    static LinkedHashMap<UUID, MembershipStore.DeviceRecord> endpoints(DispatcherBlockEntity d, ServerLevel level,
            WorldClaimService claims, java.util.function.Predicate<UUID> visible) {
        var result=new LinkedHashMap<UUID,MembershipStore.DeviceRecord>();if(d==null)return result;
        var data=ZhiziMembershipSavedData.get(level);if(!data.writable())return result;
        var ids=new LinkedHashSet<UUID>();for(var e:data.core().snapshot(d.dispatcherId()).ownedEndpoints())ids.add(e.endpointId());
        var grids=new LinkedHashSet<appeng.api.networking.IGrid>(d.donorGrids());grids.addAll(d.secondaryGrids());
        for(var grid:grids){int seen=0;
            for(var e:AeGridDirectory.interfaces(grid)){
                if(++seen>256)break;
                if(e.getLevel()==level && claims.loaded(e.endpointId())==e && e.node(NodeRole.PRIMARY)!=null && e.currentGrid(NodeRole.PRIMARY).orElse(null)==grid
                    && (d.isSecondaryGrid(grid) || e.connectionMode()==InterfaceConnectionMode.DIRECT_COUNTED))ids.add(e.endpointId());
            }
        }
        for(UUID id:ids){var record=data.core().record(id).orElse(null);
            if(record!=null && !record.removed() && !record.quarantined() && visible.test(record.instanceId()))result.put(id,record);}
        return result;
    }
    String matchingName(java.util.function.Predicate<String> known, LogicEndpoint endpoint, UUID instance) {
        String name = config.name(instance, "");
        if (known.test(name)) return name;
        if (!endpoint.targetResolved() || !level.isLoaded(endpoint.targetPosition())) return "";
        var at = endpoint.targetPosition();
        if (level.getBlockEntity(at) instanceof net.minecraft.world.Nameable named) {
            name = named.getName().getString();
            if (known.test(name)) return name;
        }
        name = level.getBlockState(at).getBlock().getName().getString();
        return known.test(name) ? name : "";
    }

    Map<String, List<UUID>> bindings(DispatcherBlockEntity dispatcher, AccessPolicy.Permission permission) {
        return bindings(dispatcher, permission, dispatcher::hasSfmLabel);
    }

    Map<String, List<UUID>> bindings(DispatcherBlockEntity dispatcher, AccessPolicy.Permission permission,
                                                java.util.function.Predicate<String> known) {
        var labels = new HashMap<String, List<UUID>>();
        var matchingNames = new HashMap<String, List<UUID>>();
        for (var entry : endpoints(dispatcher, level, claims, id -> allowed(id, VIEW)).values()) {
            if (!dispatcher.dispatcherId().equals(entry.claim()) || !allowed(entry.instanceId(), permission)
                || !(claims.loaded(entry.deviceId()) instanceof LogicEndpoint endpoint)) continue;
            var explicit = cn.blockforge.zhizi.compat.sfm.SfmLabels.effectiveLabels(endpoint, dispatcher);
            for (var label : explicit) labels.computeIfAbsent(label, unused -> new ArrayList<>()).add(entry.deviceId());
            if (explicit.stream().noneMatch(known)) {
                var name = matchingName(known, endpoint, entry.instanceId());
                if (!name.isEmpty()) matchingNames.computeIfAbsent(name, unused -> new ArrayList<>()).add(entry.deviceId());
            }
        }
        if (allowed(dispatcher.instanceId(), permission)) {
            for (String name : dispatcher.primarySfmLabels())
                labels.computeIfAbsent(name, unused -> new ArrayList<>()).add(dispatcher.dispatcherId());
        }
        matchingNames.forEach(labels::putIfAbsent);
        labels.values().forEach(ids -> ids.sort(UUID::compareTo));
        return labels;
    }

    void refreshClaims(DispatcherBlockEntity dispatcher) {
        if (!allowed(dispatcher.instanceId(), EDIT)) return;
        for (var record : endpoints(dispatcher, level, claims, id -> allowed(id, VIEW)).values()) {
            if (!dispatcher.dispatcherId().equals(record.claim()) && allowed(record.instanceId(), EDIT)
                && claims.loaded(record.deviceId()) instanceof LogicEndpoint endpoint)
                claims.autoBind(actor, dispatcher, endpoint);
        }
    }

    boolean publish(DispatcherBlockEntity dispatcher, Program saved, DispatchWorkspace workspace) {
        if (saved != null && workspace.equals(saved.workspace())) return true;
        var revision = dispatcher.programs().revision();
        return dispatcher.publishProgram(actor, revision, new Program(1,
            saved == null ? UUID.randomUUID() : saved.programId(), revision, saved != null && saved.enabled(),
            saved == null ? List.of() : saved.variables(), saved == null ? List.of() : saved.rules(), workspace));
    }

    void reconcile(DispatcherBlockEntity dispatcher, boolean refillEmptyFilters) {
        if (dispatcher.sfmDraftScript().isEmpty() || !allowed(dispatcher.instanceId(), EDIT)) return;
        var saved = dispatcher.programs().compiled().map(ProgramValidator.CompiledPlan::source).orElse(null);
        if (saved == null) return;
        try {
            var draft = cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.parse(dispatcher.sfmDraftScript());
            var channels = new ArrayList<>(dispatcher.sfmDraftChannels());
            var workspace = saved.workspace();
            for (var group : cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.channelGroups(draft)) {
                var pending = group.stream().filter(index -> index < channels.size() && channels.get(index) == -1).toList();
                if (pending.isEmpty()) continue;
                int channel = 1;
                while (channel <= DispatchWorkspace.CHANNEL_COUNT && workspace.configured(channel)) channel++;
                if (channel > DispatchWorkspace.CHANNEL_COUNT) break;
                workspace = workspace.setChannel(channel, sfmChannel(draft.routes().get(pending.getFirst())));
                for (int index : pending) channels.set(index, channel);
            }
            var bindings = bindings(dispatcher, EDIT);
            workspace = separateCollidingRoutes(workspace, draft, channels, bindings);
            var attached = bindRoutes(dispatcher, workspace, draft, channels, bindings, refillEmptyFilters);
            if (publish(dispatcher, saved, attached) && !channels.equals(dispatcher.sfmDraftChannels()))
                dispatcher.saveSfmDraft(dispatcher.sfmDraftScript(), channels);
        } catch (IllegalArgumentException invalid) {
            // An older saved draft may need to be re-imported after editing its channels.
        }
    }

    static DispatchWorkspace.Channel sfmChannel(cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.Route route) {
        boolean ordered = route.fromFilter().empty() || route.destinations().size() > 1
            || route.destinations().stream().anyMatch(binding -> binding.each() || binding.sides().size() > 1);
        return new DispatchWorkspace.Channel("", true, route.kind(), ordered, route.ticks());
    }

    static DispatchWorkspace separateCollidingRoutes(DispatchWorkspace workspace,
            cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.Plan draft, List<Integer> channels, Map<String, List<UUID>> labels) {
        var used = new HashMap<Integer, List<cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.Route>>();
        for (int i = 0; i < Math.min(channels.size(), draft.routes().size()); i++) {
            int channel = channels.get(i);
            if (channel < 1) continue;
            var route = draft.routes().get(i);
            var occupants = used.computeIfAbsent(channel, unused -> new ArrayList<>());
            if (occupants.stream().allMatch(other -> cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.canShare(
                    other, route, binding -> Set.copyOf(labels.getOrDefault(binding.label(), List.of()))))) {
                occupants.add(route);
                continue;
            }
            int free = 1;
            while (free <= DispatchWorkspace.CHANNEL_COUNT && workspace.configured(free)) free++;
            var old = workspace.ports().entrySet().stream().filter(entry -> entry.getKey().channel() == channel
                && entry.getValue().route() != null && entry.getValue().route().accepts(route.line())).toList();
            if (free > DispatchWorkspace.CHANNEL_COUNT) {
                for (var entry : old) {
                    var port = entry.getValue();
                    var remaining = port.route().withoutBlock(route.line());
                    workspace = workspace.setPort(entry.getKey(), remaining == null ? null : port.withRoute(remaining));
                }
                channels.set(i, -1);
                continue;
            }
            workspace = workspace.setChannel(free, sfmChannel(route));
            channels.set(i, free);
            used.put(free, new ArrayList<>(List.of(route)));
            for (var entry : old) {
                var port = entry.getValue();
                var link = port.route();
                var remaining = link.withoutBlock(route.line());
                if (remaining == null || workspace.ports().size() < 128) {
                    workspace = workspace.setPort(entry.getKey(), remaining == null ? null : port.withRoute(remaining));
                    workspace = workspace.setPort(new DispatchWorkspace.Placement(free, entry.getKey().endpointId(),
                        entry.getKey().face()), port.withRoute(new DispatchWorkspace.RouteLink(route.line(), link.label(),
                            link.interval(), link.outputLine(), link.sharedInput())));
                } else {
                    workspace = workspace.setPort(entry.getKey(), port.withRoute(remaining));
                }
            }
        }
        return workspace;
    }

    DispatchWorkspace bindRoutes(DispatcherBlockEntity dispatcher, DispatchWorkspace workspace, cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.Plan draft,
                                            List<Integer> channels, Map<String, List<UUID>> labels, boolean refillEmptyFilters) {
        var sharedOutputs = new HashSet<cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.Binding>();
        var seenOutputs = new HashSet<cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.Binding>();
        for (var route : draft.routes()) for (var output : route.destinations())
            if (!seenOutputs.add(output)) sharedOutputs.add(output);
        for (int i = 0; i < Math.min(channels.size(), draft.routes().size()); i++) {
            var route = draft.routes().get(i);
            int channel = channels.get(i);
            if (channel < 1 || channel > DispatchWorkspace.CHANNEL_COUNT || workspace.channel(channel).kind() != route.kind()) continue;
            int configuredChannel = channel;
            boolean legacy = workspace.ports().entrySet().stream().anyMatch(entry ->
                entry.getKey().channel() == configuredChannel && entry.getValue().route() == null)
                && workspace.channel(channel).name().startsWith("SFM ");
            boolean sharedLegacy = legacy && Collections.frequency(channels, channel) > 1;
            var sourceFilter = route.fromFilter();
            if (sharedLegacy) sourceFilter = route.toFilters().getFirst();
            Boolean tagOutput = route.kind() == DispatchWorkspace.ChannelKind.ENERGY || legacy ? null : !sourceFilter.empty();
            var from = new DispatchWorkspace.Port(DispatchWorkspace.IoMode.EXTRACT, null, route.amount(), route.retain(),
                0, 1, null, null, sourceFilter, false, legacy ? null : new DispatchWorkspace.RouteLink(
                    route.line(), route.from().label(), route.ticks(), 0, !route.from().each()), null, tagOutput);
            workspace = bindSfmPort(dispatcher, workspace, channel, route.from(), labels, from, refillEmptyFilters);
            for (int index = 0; index < route.destinations().size(); index++) {
                var binding = route.destinations().get(index);
                var targetFilter = route.toFilters().get(index);
                if (!legacy && targetFilter.empty() && !sharedOutputs.contains(binding)) targetFilter = route.fromFilter();
                var port = new DispatchWorkspace.Port(DispatchWorkspace.IoMode.INSERT, null, 1, 0,
                    route.destinations().size() - 1 - index, 1, null, null, targetFilter,
                    route.pulse(), legacy ? null : new DispatchWorkspace.RouteLink(route.line(), binding.label(), route.ticks(),
                        route.orderedStatements() ? binding.line() : 0));
                workspace = bindSfmPort(dispatcher, workspace, channel, binding, labels, port, refillEmptyFilters);
            }
        }
        return workspace;
    }

    private DispatchWorkspace bindSfmPort(DispatcherBlockEntity dispatcher, DispatchWorkspace workspace, int channel,
            cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.Binding binding, Map<String, List<UUID>> labels, DispatchWorkspace.Port port, boolean refillEmptyFilters) {
        var ids = labels.getOrDefault(binding.label(), List.of());
        for (var id : ids) {
            if (id.equals(dispatcher.dispatcherId())) {
                var kind = workspace.channel(channel).kind();
                var cell = new DispatchWorkspace.Placement(channel, id, DispatchWorkspace.MAIN_NETWORK);
                if ((kind == DispatchWorkspace.ChannelKind.ITEM || kind == DispatchWorkspace.ChannelKind.FLUID
                    || kind == DispatchWorkspace.ChannelKind.CHEMICAL && cn.blockforge.zhizi.compat.mekanism.MekanismMeKeys.available()))
                    workspace = configureSfmPort(workspace, cell, port, refillEmptyFilters);
                continue;
            }
            if (!(claims.loaded(id) instanceof LogicEndpoint endpoint) || !endpoint.targetResolved()
                || !level.isLoaded(endpoint.targetPosition())) continue;
            for (String side : binding.sides()) {
                var directions = workspace.directions(id);
                if (DispatchWorkspace.BASE_FACE.equals(side) && !directions.defaultFace().equals(side)) continue;
                if (!DispatchWorkspace.BASE_FACE.equals(side)) {
                    var face = endpoint.machineFace(cn.blockforge.zhizi.access.EndpointRef.Face.valueOf(side.toUpperCase(Locale.ROOT)));
                    var pos = endpoint.targetPosition();
                    boolean capable = switch (workspace.channel(channel).kind()) {
                        case ITEM -> level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, pos, face) != null;
                        case FLUID -> level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK, pos, face) != null;
                        case ENERGY -> level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK, pos, face) != null;
                        default -> true;
                    };
                    if (!capable) continue;
                    var sides = new java.util.HashSet<>(directions.addedFaces());
                    sides.add(side);
                    workspace = workspace.setDirections(id, new DispatchWorkspace.DeviceDirections(directions.defaultFace(), sides));
                }
                var cell = new DispatchWorkspace.Placement(channel, id, side);
                workspace = configureSfmPort(workspace, cell, port, refillEmptyFilters);
            }
        }
        return workspace;
    }

    private static DispatchWorkspace configureSfmPort(DispatchWorkspace workspace, DispatchWorkspace.Placement cell,
            DispatchWorkspace.Port imported, boolean refillEmptyFilters) {
        var saved = workspace.port(cell);
        if (saved == null) return workspace.ports().size() < 128 ? workspace.setPort(cell, imported) : workspace;
        var link = saved.route();
        var template = imported.route();
        if (link == null || template == null || !link.label().equals(template.label())
            || saved.mode() != imported.mode()) return workspace;
        if (!link.accepts(template.block())) {
            if (saved.mode() != DispatchWorkspace.IoMode.INSERT || template.outputLine() == 0
                || link.outputLine() != template.outputLine())
                return workspace;
            return workspace.setPort(cell, saved.withRoute(link.withBlock(template.block())));
        }
        var updated = saved;
        if (template.sharedInput() && !link.sharedInput())
            updated = saved.withRoute(new DispatchWorkspace.RouteLink(link.block(), link.label(), link.interval(),
                link.outputLine(), true, link.additionalBlocks()));
        // Backfill imports made before both ends received the script's selectors. Keep manual settings.
        if (!refillEmptyFilters || saved.tagOutput() != null || !saved.filter().empty() || imported.filter().empty())
            return updated == saved ? workspace : workspace.setPort(cell, updated);
        return workspace.setPort(cell, new DispatchWorkspace.Port(saved.mode(), saved.mark(), saved.amount(), saved.retain(),
            saved.priority(), saved.unit(), saved.card(), saved.signalLevel(), imported.additional(),
            saved.redstoneDispatch(), updated.route(), saved.mainInsertLimit(), imported.tagOutput()));
    }

}
