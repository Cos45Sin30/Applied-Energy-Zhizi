package cn.blockforge.zhizi.management;

import cn.blockforge.zhizi.access.EndpointRef;
import cn.blockforge.zhizi.ae.*;
import cn.blockforge.zhizi.blockentity.*;
import cn.blockforge.zhizi.compat.mekanism.MekanismMachineDisplay;
import cn.blockforge.zhizi.logic.*;
import cn.blockforge.zhizi.membership.*;
import cn.blockforge.zhizi.menu.DispatcherManagementMenu;
import cn.blockforge.zhizi.runtime.DispatcherRuntime.TransferFailure;
import cn.blockforge.zhizi.search.PinyinSearch;
import com.google.gson.*;
import java.util.*;
import net.minecraft.core.Direction;
import net.minecraft.server.level.*;
import static cn.blockforge.zhizi.management.AccessPolicy.Permission.*;

/** Actual menu boundary. World/ACL/Grid proofs are read anew, on the server thread, for every call. */
public final class WorldManagementService implements ManagementService {
    private final ServerPlayer player;
    private final ServerLevel level;
    private final ManagementAnchor anchor;
    private final WorldClaimService claims;
    private final ManagementSavedData config;
    private final SessionGate gate;
    private final ManagementCommandCodec commands;
    private record CodeExport(UUID id, UUID dispatcher, Set<UUID> devices, long expires, byte[] bytes) {}
    private CodeExport dispatchDownload;
    public WorldManagementService(ServerPlayer player,int container,ZhiziDeviceBlockEntity anchor){
        this(player,container,ManagementAnchor.of(anchor));
    }
    public WorldManagementService(ServerPlayer player,int container,cn.blockforge.zhizi.part.PanelPart anchor){
        this(player,container,ManagementAnchor.of(anchor));
    }
    private WorldManagementService(ServerPlayer player,int container,ManagementAnchor anchor){
        this.player=Objects.requireNonNull(player);this.level=player.serverLevel();this.anchor=Objects.requireNonNull(anchor);
        if(!canOpen(player,anchor))throw new IllegalArgumentException("NOT_AUTHORIZED");
        this.claims=new WorldClaimService(level);this.config=ManagementSavedData.get(level);
        gate=new SessionGate(new ManagementSession(UUID.randomUUID(),container,player.getUUID(),anchor.sessionAnchor(),Optional.empty(),level.getGameTime()+12000));
        autoSelect();
        commands=new ManagementCommandCodec(new JsonProgramCodec(new AeKeyJsonCodec(level.registryAccess())));
    }
    private void autoSelect(){
        if(session().selectedDispatcherId().isPresent())return;
        var candidates=discoveries().stream().filter(c->claims.loaded(c.deviceId()) instanceof DispatcherBlockEntity d && d.primaryActive() && anchor.reaches(d)).toList();
        UUID preferred=config.lastSelected(player.getUUID(),anchor.instanceId());
        if(candidates.size()==1){
            var selected=candidates.getFirst().deviceId();
            gate.select(selected);config.remember(player.getUUID(),anchor.instanceId(),selected);
        }
        else if(preferred!=null && candidates.stream().anyMatch(c->c.deviceId().equals(preferred)))gate.select(preferred);
    }
    public boolean programmer(){return anchor.integrates();}
    public DispatcherBlockEntity cardDispatcher(boolean edit){
        return authorize(session(),edit)?selected():null;
    }
    public boolean acceptsStoredCard(net.minecraft.world.item.ItemStack stack) {
        var dispatcher = cardDispatcher(true);
        if (dispatcher == null) return false;
        var content = cn.blockforge.zhizi.item.DispatchCardItem.read(stack, level.registryAccess());
        return content != null && expressionAuthority(cardExpression(content), EDIT, 1)
            && !dispatcher.cardContents().containsKey(content.id());
    }
    private static Program.Expression cardExpression(cn.blockforge.zhizi.item.DispatchCardItem.Content content) {
        return content.variable() != null ? content.variable().definition() : content.rule().condition();
    }
    public ManagementSession session(){return gate.session();}
    public void close(){dispatchDownload = null;gate.close();}
    private boolean anchorAllowed(AccessPolicy.Permission permission){
        return ZhiziMembershipSavedData.get(level).writable() && anchor.allowed(player.getUUID(),permission);
    }
    private boolean allowed(UUID instance,AccessPolicy.Permission permission){
        if(anchor.instanceId().equals(instance))return anchorAllowed(permission);
        var data=ZhiziMembershipSavedData.get(level);return data.writable() && data.access().allowed(player.getUUID(),instance,permission);
    }
    public static boolean canOpen(ServerPlayer player,ZhiziDeviceBlockEntity anchor){
        if(!(anchor instanceof DispatchPanelBlockEntity) || !(anchor.getLevel() instanceof ServerLevel))return false;
        return canOpen(player,ManagementAnchor.of(anchor));
    }
    public static boolean canOpen(ServerPlayer player,cn.blockforge.zhizi.part.PanelPart anchor){
        if(anchor==null || anchor.kind()==cn.blockforge.zhizi.part.PanelPart.Kind.DISPLAY || anchor.hostEntity()==null
            || !(anchor.hostEntity().getLevel() instanceof ServerLevel))return false;
        return canOpen(player,ManagementAnchor.of(anchor));
    }
    private static boolean canOpen(ServerPlayer player,ManagementAnchor anchor){
        var level=player.serverLevel();double distance=player.distanceToSqr(anchor.pos().getCenter());
        if(!level.getServer().isSameThread() || !player.isAlive() || player.isSpectator() || anchor.level()!=level
            || !anchor.isPanel() || !Double.isFinite(distance) || distance<0 || distance>64 || !anchor.registerLegacy())return false;
        var data=ZhiziMembershipSavedData.get(level);
        return data.writable() && anchor.actual() && anchor.allowed(player.getUUID(),VIEW);
    }
    private DispatcherBlockEntity selected(){
        UUID id=session().selectedDispatcherId().orElse(null);
        return id!=null && claims.loaded(id) instanceof DispatcherBlockEntity d?d:null;
    }
    private SessionGate.Frame frame(){
        var d=selected();boolean actual=anchor.level()==level && anchor.actual();
        var grid=anchor.grid().orElse(null);
        return new SessionGate.Frame(player.serverLevel().dimension().location().toString(),actual?anchor.instanceId():null,
            player.isAlive(),player.isSpectator(),actual,player.distanceToSqr(anchor.pos().getCenter()),
            anchorAllowed(VIEW),anchorAllowed(EDIT),d!=null&&allowed(d.instanceId(),VIEW),d!=null&&allowed(d.instanceId(),EDIT),
            anchor.ready(),d!=null&&d.primaryActive(),d!=null&&anchor.reaches(d));
    }
    private boolean actualMenu(){return level.getServer().isSameThread() && player.containerMenu instanceof DispatcherManagementMenu menu
        && menu.serverService()==this && menu.containerId==session().containerId();}
    public boolean stillValid(){return actualMenu() && gate.valid(player.getUUID(),session().containerId(),session().sessionId(),session().selectedDispatcherId().orElse(null),frame(),false,level.getGameTime());}
    private boolean authorize(ManagementSession request,boolean edit){return actualMenu() && request!=null
        && gate.valid(player.getUUID(),request.containerId(),request.sessionId(),request.selectedDispatcherId().orElse(null),frame(),edit,level.getGameTime());}
    /** Recovery-only live check used immediately before provider effects; no supplied frame is trusted. */
    public boolean recoveryOwnerAuthorized(UUID dispatcher){
        var d=selected();return d!=null&&d.dispatcherId().equals(dispatcher)&&authorize(session(),true)
            &&allowed(d.instanceId(),OWNER)&&d.ownerId().filter(player.getUUID()::equals).isPresent();
    }
    private boolean rate(boolean edit){return config.rate(player).allow(edit,System.nanoTime()/1_000_000L);}
    @Override public ManagementSession open(UUID actor,int container,ManagementSession.Anchor requested){
        if(!player.getUUID().equals(actor)||container!=session().containerId()||!session().anchor().equals(requested)||!stillValid())throw new IllegalArgumentException("INVALID_SESSION");return session();
    }
    private Revisions revisions(){var d=selected();return new Revisions(d==null?0:d.programs().revision(),d==null?0:claims.snapshot(d.dispatcherId()).membershipRevision(),config.revision());}
    private EditResult result(EditResult.Code code){var r=revisions();return new EditResult(code,r.program(),r.membership(),r.config(),List.of(code.name()),Optional.empty());}
    private List<ManagementDiscovery.Candidate> discoveries(){
        List<DispatcherBlockEntity> hosts=anchor.candidates();
        var list=new ArrayList<ManagementDiscovery.Candidate>();int scanned=0;
        for(var d:hosts){if(++scanned>256)break;
            if(d.getLevel()==level && claims.loaded(d.dispatcherId())==d && allowed(d.instanceId(),VIEW))
                list.add(new ManagementDiscovery.Candidate(d.dispatcherId(),d.instanceId(),config.name(d.instanceId(),"Dispatcher")));}
        list.sort(Comparator.comparing(ManagementDiscovery.Candidate::deviceId));return list;
    }
    @Override public EditResult select(ManagementSession request,UUID dispatcher){
        if(!authorize(request,false))return result(EditResult.Code.INVALID_SESSION);
        if(!rate(false))return result(EditResult.Code.RATE_LIMIT);return selectInternal(dispatcher);
    }
    private EditResult selectInternal(UUID dispatcher){
        if(dispatcher==null || discoveries().stream().noneMatch(c->c.deviceId().equals(dispatcher)))return result(EditResult.Code.NOT_AUTHORIZED);
        var d=claims.loaded(dispatcher);
        if(!(d instanceof DispatcherBlockEntity host) || !allowed(host.instanceId(),VIEW))return result(EditResult.Code.NOT_AUTHORIZED);
        if(!anchor.reaches(host))return result(EditResult.Code.OFFLINE);
        var previous = selected();
        if (previous != null && previous != host && player.containerMenu instanceof DispatcherManagementMenu menu)
            menu.selectUpgrades(previous, null);
        if (previous != host) dispatchDownload = null;
        gate.select(dispatcher);config.remember(player.getUUID(),anchor.instanceId(),dispatcher);gate.touch(level.getGameTime());return result(EditResult.Code.OK);
    }
    private LinkedHashMap<UUID, MembershipStore.DeviceRecord> endpoints() {
        var dispatcher = selected();
        return dispatcher == null ? new LinkedHashMap<>() : SfmDispatch.endpoints(dispatcher, level, claims, id -> allowed(id, VIEW));
    }

    private SfmDispatch sfmDispatch() { return new SfmDispatch(level, player.getUUID()); }

    @Override public DevicePage list(ManagementSession request,int offset,int limit,String search){
        if(offset<0||limit<1||limit>32||search==null||search.length()>128)throw new IllegalArgumentException("INVALID_PAGE");
        if(!authorize(request,false)||!rate(false))throw new IllegalArgumentException("NOT_AUTHORIZED");
        var d=selected();if(d==null)return new DevicePage(new UUID(0,0),config.revision(),0,0,offset,0,List.of());
        var records=filteredEndpoints(search);var rows=new ArrayList<MembershipSnapshot.Endpoint>();
        records.stream().skip(offset).limit(limit).forEach(r->{var be=claims.loaded(r.deviceId());var claim=Optional.ofNullable(r.claim()).filter(id->{
            var record=ZhiziMembershipSavedData.get(level).core().record(id).orElse(null);return record!=null&&allowed(record.instanceId(),VIEW);});
            rows.add(new MembershipSnapshot.Endpoint(r.deviceId(),r.instanceId(),claim,
            be==null?MembershipSnapshot.Availability.OFFLINE:MembershipSnapshot.Availability.UNKNOWN,be==null?"UNLOADED":"LOADED"));});
        var rev=revisions();return new DevicePage(d.dispatcherId(),rev.config(),rev.program(),rev.membership(),offset,records.size(),rows);
    }
    private List<MembershipStore.DeviceRecord> filteredEndpoints(String search){var query = PinyinSearch.query(search);
        return endpoints().values().stream().filter(r -> query.matches(config.name(r.instanceId(), "Interface")))
            .sorted(Comparator.comparing(MembershipStore.DeviceRecord::deviceId)).toList();}
    private boolean programCommand(EditCommand command){return command instanceof EditCommand.SetProgramEnabled
        || command instanceof EditCommand.DeleteWorkspaceChannel || command instanceof EditCommand.SetWorkspaceLogic || command instanceof EditCommand.CopyWorkspaceChannel || command instanceof EditCommand.SetWorkspaceChannel || command instanceof EditCommand.SetWorkspacePort
        || command instanceof EditCommand.FillWorkspacePorts
        || command instanceof EditCommand.SetDeviceDirections;}
    @Override public EditResult apply(ManagementSession request,Revisions expected,EditCommand command){
        if(!authorize(request,true))return result(EditResult.Code.INVALID_SESSION);
        if(!rate(true))return result(EditResult.Code.RATE_LIMIT);return applyInternal(expected,command);
    }
    private EditResult applyInternal(Revisions expected,EditCommand command){
        var d=selected();if(d==null||expected==null||command==null)return result(EditResult.Code.INVALID_COMMAND);
        var current=revisions();
        if(command instanceof EditCommand.ClaimRecovery || command instanceof EditCommand.DeliverRecovered){
            if(!expected.equals(current))return result(EditResult.Code.REVISION_CONFLICT);
            if(!allowed(d.instanceId(),OWNER)||!d.ownerId().filter(player.getUUID()::equals).isPresent())return result(EditResult.Code.NOT_AUTHORIZED);
            if(command instanceof EditCommand.ClaimRecovery c){
                var answer=cn.blockforge.zhizi.recovery.WorldRecoveryService.claimOrphanTrusted(d,player.getUUID(),c.recordId(),c.nonce());
                if(!answer.success())return result(EditResult.Code.VALIDATION_ERROR);
                if(!d.installRecovery(answer.attachment()))return result(EditResult.Code.UNKNOWN);
                gate.touch(level.getGameTime());return result(EditResult.Code.OK);
            }
            var c=(EditCommand.DeliverRecovered)command;
            if(!endpointAuthority(c.target(),EDIT))return result(EditResult.Code.NOT_AUTHORIZED);
            var request=new cn.blockforge.zhizi.recovery.RecoveryRetargetService.Request(c.operation(),c.action(),c.expectedPending(),c.target());
            var answer=new cn.blockforge.zhizi.recovery.WorldRecoveryRetargetService().deliverBoundedTo(player,d,request,new Evaluator.LimitedBudget(1024,64,128));
            if(answer.success()){gate.touch(level.getGameTime());return result(EditResult.Code.OK);}
            return result("REVISION_CONFLICT".equals(answer.code())?EditResult.Code.REVISION_CONFLICT:
                "NOT_AUTHORIZED".equals(answer.code())||"TARGET_NOT_AUTHORIZED".equals(answer.code())?EditResult.Code.NOT_AUTHORIZED:EditResult.Code.VALIDATION_ERROR);
        }
        if (command instanceof EditCommand.OpenBreakUpgrades upgrade) {
            if (programmer() || !canConfigureCell(d, upgrade.cell())) return result(EditResult.Code.NOT_AUTHORIZED);
            var ws = d.programs().compiled().map(plan -> plan.source().workspace()).orElse(DispatchWorkspace.EMPTY);
            if (!(ws.logic().get(upgrade.cell()) instanceof LogicChannel.Trigger trigger) || trigger.action() != LogicChannel.Action.BREAK)
                return result(EditResult.Code.VALIDATION_ERROR);
            return result(((DispatcherManagementMenu) player.containerMenu).selectUpgrades(d, upgrade.cell())
                ? EditResult.Code.OK : EditResult.Code.NOT_AUTHORIZED);
        }
        if (command instanceof EditCommand.ClearSfmData) {
            if (programmer() || !cn.blockforge.zhizi.compat.sfm.SfmLabels.available()) return result(EditResult.Code.INVALID_COMMAND);
            if (!expected.equals(current)) return result(EditResult.Code.REVISION_CONFLICT);
            var saved = d.programs().compiled().map(ProgramValidator.CompiledPlan::source).orElse(null);
            var imported = d.sfmImportedChannels();
            if (saved == null && !imported.isEmpty() && d.programs().raw().length != 0)
                return result(EditResult.Code.VALIDATION_ERROR);
            if (saved != null && !imported.isEmpty()) {
                var workspace = saved.workspace();
                var cells = new ArrayList<>(workspace.ports().keySet());
                cells.addAll(workspace.logic().keySet());
                if (cells.stream().anyMatch(cell -> imported.contains(cell.channel()) && !canConfigureCell(d, cell))
                    || imported.stream().anyMatch(number -> d.hasBreakUpgrades(number) && !d.ownsBreakUpgrades(player.getUUID())))
                    return result(EditResult.Code.NOT_AUTHORIZED);
                for (int number : imported) workspace = workspace.deleteChannel(number);
                if (!sfmDispatch().publish(d, saved, workspace)) return result(EditResult.Code.VALIDATION_ERROR);
                for (int number : imported) d.releaseBreakUpgrades(player, number);
            }
            d.clearSfmData();
            gate.touch(level.getGameTime());
            return result(EditResult.Code.OK);
        }
        if (command instanceof EditCommand.SetSfmIcon icon) {
            if (!cn.blockforge.zhizi.compat.sfm.SfmLabels.available() || programmer()
                || !canConfigureCell(d, new DispatchWorkspace.Placement(1, icon.endpointId(), DispatchWorkspace.BASE_FACE))
                || !(claims.loaded(icon.endpointId()) instanceof LogicEndpoint endpoint))
                return result(EditResult.Code.NOT_AUTHORIZED);
            if (!icon.label().isEmpty() && !displayedSfmLabels(d, endpoint, endpoint.instanceId()).contains(icon.label()))
                return result(EditResult.Code.VALIDATION_ERROR);
            endpoint.logic().setDisplaySfmLabel(icon.label());
            return result(EditResult.Code.OK);
        }
        if (command instanceof EditCommand.EditSfmLabel label) {
            if (!cn.blockforge.zhizi.compat.sfm.SfmLabels.available() || programmer()) return result(EditResult.Code.INVALID_COMMAND);
            if (!canConfigureCell(d, new DispatchWorkspace.Placement(1, label.endpointId(), DispatchWorkspace.BASE_FACE))
                || !(claims.loaded(label.endpointId()) instanceof LogicEndpoint endpoint)) return result(EditResult.Code.NOT_AUTHORIZED);
            endpoint.logic().editSfmLabel(label.label(), label.remove());
            if (allowed(anchor.instanceId(), EDIT)) sfmDispatch().reconcile(d, false);
            gate.touch(level.getGameTime());
            return result(EditResult.Code.OK);
        }
        if (command instanceof EditCommand.PutVariable put && put.placement() == null && programmer())
            return expected.program() == current.program() ? encodeCard(d, put.variable(), null) : result(EditResult.Code.REVISION_CONFLICT);
        if (command instanceof EditCommand.PutRule put && put.placement() == null && programmer())
            return expected.program() == current.program() ? encodeCard(d, null, put.rule()) : result(EditResult.Code.REVISION_CONFLICT);
        if (command instanceof EditCommand.PutVariable || command instanceof EditCommand.PutRule
            || command instanceof EditCommand.RemoveVariable || command instanceof EditCommand.RemoveRule)
            return result(EditResult.Code.INVALID_COMMAND);
        if(programCommand(command)){
            if(expected.program()!=current.program())return result(EditResult.Code.REVISION_CONFLICT);
            UUID device = command instanceof EditCommand.SetWorkspacePort port ? port.cell().endpointId()
                : command instanceof EditCommand.SetDeviceDirections directions ? directions.endpointId() : null;
            if (command instanceof EditCommand.SetWorkspacePort port && DispatchWorkspace.MAIN_NETWORK.equals(port.cell().face())) {
                if (!d.dispatcherId().equals(device)) return result(EditResult.Code.NOT_AUTHORIZED);
            } else if(device!=null) {
                var record=endpoints().get(device);
                if(record==null || !d.dispatcherId().equals(record.claim()) || !allowed(record.instanceId(),EDIT))
                    return result(EditResult.Code.NOT_AUTHORIZED);
            }
            if (command instanceof EditCommand.SetWorkspacePort change && change.port() != null && change.port().card() != null) {
                var saved = d.programs().compiled().map(plan -> plan.source().workspace().port(change.cell())).orElse(null);
                if (saved == null || !Objects.equals(saved.card(), change.port().card())) {
                    var card = d.cardContents().get(change.port().card());
                    if (card == null || card.variable() != null && card.variable().type() != ValueType.BOOL
                        || !expressionAuthority(cardExpression(card), EDIT, 1)) return result(EditResult.Code.VALIDATION_ERROR);
                }
            }
            if (command instanceof EditCommand.SetWorkspaceLogic change) {
                if (d.isBreakUpgradeCell(change.cell()) && !d.ownsBreakUpgrades(player.getUUID()))
                    return result(EditResult.Code.NOT_AUTHORIZED);
                var result = authorizeLogic(d, change);
                if (result != EditResult.Code.OK) return result(result);
            }
            if (command instanceof EditCommand.DeleteWorkspaceChannel delete) {
                var workspace = d.programs().compiled().map(plan -> plan.source().workspace()).orElse(DispatchWorkspace.EMPTY);
                if (delete.channel() < 1 || delete.channel() > DispatchWorkspace.CHANNEL_COUNT || !workspace.configured(delete.channel()))
                    return result(EditResult.Code.VALIDATION_ERROR);
                if (d.hasBreakUpgrades(delete.channel()) && !d.ownsBreakUpgrades(player.getUUID()))
                    return result(EditResult.Code.NOT_AUTHORIZED);
                // Owners can remove local references to interfaces that are no longer bound or present.
                if (!allowed(d.instanceId(), OWNER)) {
                    var cells = new ArrayList<>(workspace.ports().keySet());
                    cells.addAll(workspace.logic().keySet());
                    if (cells.stream().anyMatch(cell -> cell.channel() == delete.channel() && !canConfigureCell(d, cell)))
                        return result(EditResult.Code.NOT_AUTHORIZED);
                }
            }
            if (command instanceof EditCommand.CopyWorkspaceChannel copy) {
                var workspace = d.programs().compiled().map(plan -> plan.source().workspace()).orElse(DispatchWorkspace.EMPTY);
                try {
                    if (!workspace.configured(copy.source()) || workspace.configured(copy.destination()))
                        return result(EditResult.Code.VALIDATION_ERROR);
                    for (var cell : workspace.ports().keySet()) {
                        if (cell.channel() == copy.source() && !canConfigureCell(d, cell))
                            return result(EditResult.Code.NOT_AUTHORIZED);
                    }
                    for (var entry : workspace.logic().entrySet()) {
                        if (entry.getKey().channel() != copy.source()) continue;
                        if (!canConfigureCell(d, entry.getKey()) || !canReferenceLogic(d, entry.getValue()))
                            return result(EditResult.Code.NOT_AUTHORIZED);
                    }
                    workspace.copyChannel(copy.source(), copy.destination());
                } catch (IllegalArgumentException invalid) {
                    return result(EditResult.Code.VALIDATION_ERROR);
                }
            }
            EditCommand authorizedCommand = command instanceof EditCommand.FillWorkspacePorts fill
                ? authorizeFill(d, fill) : command;
            boolean success=ProgramEdits.apply(d.programs(),player.getUUID(),expected.program(),authorizedCommand,p->d.legacyProgramming() || programAuthority(p,EDIT));
            if (success) {
                if (!programmer() && player.containerMenu instanceof DispatcherManagementMenu menu) {
                    if (command instanceof EditCommand.DeleteWorkspaceChannel delete) d.forgetSfmDraftChannel(delete.channel());
                    if (command instanceof EditCommand.SetWorkspaceLogic change) {
                        if (change.setting() instanceof LogicChannel.Trigger trigger && trigger.action() == LogicChannel.Action.BREAK)
                            menu.selectUpgrades(d, change.cell());
                        else if (d.isBreakUpgradeCell(change.cell())) menu.selectUpgrades(d, null);
                    } else if (command instanceof EditCommand.DeleteWorkspaceChannel delete) {
                        d.releaseBreakUpgrades(player, delete.channel());
                    }
                }
                gate.touch(level.getGameTime());
            }
            return result(success?EditResult.Code.OK:EditResult.Code.VALIDATION_ERROR);
        }
        if(command instanceof EditCommand.Bind || command instanceof EditCommand.Release || command instanceof EditCommand.Transfer){
            if(expected.membership()!=current.membership())return result(EditResult.Code.REVISION_CONFLICT);
            UUID endpoint=command instanceof EditCommand.Bind c?c.endpointId():command instanceof EditCommand.Release c?c.endpointId():((EditCommand.Transfer)command).endpointId();
            if(!endpoints().containsKey(endpoint))return result(EditResult.Code.NOT_AUTHORIZED);
            ClaimService.Result answer;
            if(command instanceof EditCommand.Bind)answer=claims.bind(player.getUUID(),d.dispatcherId(),endpoint,expected.membership());
            else if(command instanceof EditCommand.Release)answer=claims.release(player.getUUID(),d.dispatcherId(),endpoint,expected.membership());
            else {var c=(EditCommand.Transfer)command;
                if(discoveries().stream().noneMatch(row->row.deviceId().equals(c.nextDispatcherId())))return result(EditResult.Code.NOT_AUTHORIZED);
                answer=claims.transfer(player.getUUID(),d.dispatcherId(),c.nextDispatcherId(),endpoint,expected.membership(),c.expectedNextMembership());}
            if(answer.code()==ClaimService.Code.OK){gate.touch(level.getGameTime());return result(EditResult.Code.OK);}
            return result(switch(answer.code()){
                case REVISION_CONFLICT->EditResult.Code.REVISION_CONFLICT;
                case NOT_AUTHORIZED->EditResult.Code.NOT_AUTHORIZED;
                case UNLOADED->EditResult.Code.UNLOADED;
                case GRID_MISMATCH->EditResult.Code.GRID_MISMATCH;
                case CLAIM_CONFLICT,OWNER_MISMATCH->EditResult.Code.CLAIM_CONFLICT;
                // No identity/physical proof is not evidence that another owner claimed the device.
                default->EditResult.Code.UNKNOWN;
            });
        }
        if(expected.config()!=current.config())return result(EditResult.Code.REVISION_CONFLICT);
        if(!config.canAdvance(expected.config()))return result(EditResult.Code.UNKNOWN);
        if(command instanceof EditCommand.SelectTarget choice) {
            var record=endpoints().get(choice.endpointId());
            if(record==null || !allowed(record.instanceId(),EDIT) || record.claim()!=null && !d.dispatcherId().equals(record.claim()))
                return result(EditResult.Code.NOT_AUTHORIZED);
            if(!expected.equals(current))return result(EditResult.Code.REVISION_CONFLICT);
            if(!(claims.loaded(choice.endpointId()) instanceof LogicInterfaceBlockEntity legacy) || !legacy.selectTarget(choice.machineFace()))
                return result(EditResult.Code.INVALID_COMMAND);
            config.advance();gate.touch(level.getGameTime());return result(EditResult.Code.OK);
        }
        UUID target=command instanceof EditCommand.Rename c?c.deviceId():command instanceof EditCommand.GrantAccess c?c.deviceId():command instanceof EditCommand.RevokeAccess c?c.deviceId():null;
        if(target==null)return result(EditResult.Code.INVALID_COMMAND);
        MembershipStore.DeviceRecord record;
        if(target.equals(d.dispatcherId()))record=MembershipRuntime.descriptor(d);
        else if(target.equals(anchor.instanceId()) && command instanceof EditCommand.Rename rename)
            return result(allowed(anchor.instanceId(), EDIT) && config.rename(target, rename.name(), expected.config())
                ? EditResult.Code.OK : EditResult.Code.VALIDATION_ERROR);
        else if(target.equals(anchor.instanceId()))record=anchor.descriptor().orElse(null);
        else record=endpoints().get(target);
        if(record==null || !allowed(record.instanceId(),EDIT))return result(EditResult.Code.NOT_AUTHORIZED);
        boolean success=false;
        if(command instanceof EditCommand.Rename c)success=config.rename(record.instanceId(),c.name(),expected.config());
        else {
            if(!allowed(record.instanceId(),OWNER))return result(EditResult.Code.NOT_AUTHORIZED);
            MembershipStore.Code code;
            if(command instanceof EditCommand.GrantAccess c){
                if(c.targetPlayerId()==null||c.permission()==null||c.permission()==OWNER)return result(EditResult.Code.INVALID_COMMAND);
                code=claims.grant(player.getUUID(),record.instanceId(),c.targetPlayerId(),c.permission());
            }else if(command instanceof EditCommand.RevokeAccess c){
                if(c.targetPlayerId()==null)return result(EditResult.Code.INVALID_COMMAND);code=claims.revoke(player.getUUID(),record.instanceId(),c.targetPlayerId());
            }else return result(EditResult.Code.INVALID_COMMAND);
            success=code==MembershipStore.Code.OK;if(success)config.advance();
        }
        if(success)gate.touch(level.getGameTime());return result(success?EditResult.Code.OK:EditResult.Code.VALIDATION_ERROR);
    }
    public ManagementSnapshot handle(ManagementRequest request){
        return reserve(request)?handleAdmitted(request):null;
    }
    /** Queue admission charges even invalid nonce/container traffic; never renews authorization. */
    boolean reserve(ManagementRequest request){return request!=null && actualMenu() && rate(request.mutation());}
    /** Queue calls only after the level's normal BE ticks. All world/session/CAS checks run now. */
    ManagementSnapshot handleAdmitted(ManagementRequest supplied){
        if(supplied==null)return null;
        var request = openingRequest(supplied);
        var requestSession=new ManagementSession(request.sessionId(),request.containerId(),player.getUUID(),session().anchor(),Optional.ofNullable(request.selection()),session().expiresAtTick());
        if(!authorize(requestSession,request.mutation()))return empty(request,"INVALID_SESSION",false);
        try{
            if(request.operation()==ManagementRequest.Operation.SELECT){var result=selectInternal(request.target());return empty(request,result.code().name(),true);}
            if (request.operation() == ManagementRequest.Operation.CODE_EXPORT) return dispatchCode(request);
            if (request.operation() == ManagementRequest.Operation.SFM_IMPORT || request.operation() == ManagementRequest.Operation.SFM_EXPORT)
                return sfm(request);
            if (request.operation() == ManagementRequest.Operation.SFM_LABELS) return sfmLabelCatalog(request);
            if (request.operation() == ManagementRequest.Operation.APPLY) {
                var command = commands.decode(request.command());
                var result = applyInternal(request.expected(), command);
                var reply = empty(request, result.code().name(), true);
                if (result.code() != EditResult.Code.OK || !(command instanceof EditCommand.ClearSfmData
                    || command instanceof EditCommand.EditSfmLabel)) return reply;
                var dispatcher = selected();
                var workspace = dispatcher.programs().compiled().map(plan -> plan.source().workspace()).orElse(DispatchWorkspace.EMPTY);
                var details = new JsonObject();
                details.addProperty("enabled", dispatcher.programs().enabled());
                details.add("channels", encodeChannels(workspace));
                appendInitialPorts(workspace, details, 14_000);
                return new ManagementSnapshot(reply.containerId(), reply.sessionId(), reply.requestId(), reply.selection(),
                    reply.operation(), reply.status(), reply.revisions(), 0, 0, reply.canEdit(), reply.canOwn(), List.of(), details);
            }
            var snapshot=snapshot(request);gate.touch(level.getGameTime());return snapshot;
        }catch(RuntimeException invalid){return empty(request,"INVALID_COMMAND",true);}
    }
    private ManagementRequest openingRequest(ManagementRequest request) {
        // Request zero from the screen is a read-only retry of the automatic opening snapshot.
        if (request.requestId() == 0 && request.operation() == ManagementRequest.Operation.DISCOVER
            && request.selection() == null && request.offset() == 0 && request.target() == null
            && request.containerId() == session().containerId() && request.sessionId().equals(session().sessionId())) {
            var selection = session().selectedDispatcherId().orElse(null);
            if (selection != null) return new ManagementRequest(request.containerId(), request.sessionId(), 0, selection,
                ManagementRequest.Operation.DEVICES, request.expected(), 0, request.limit(), "", null, new JsonObject());
        }
        return request;
    }

    private ManagementSnapshot dispatchCode(ManagementRequest request) {
        var dispatcher = selected();
        if (dispatcher == null || programmer()) return empty(request, "NOT_AUTHORIZED", true);
        if (request.target() == null) {
            if (request.offset() != 0) return empty(request, "INVALID_CODE_PAGE", true);
            dispatchDownload = null;
            var saved = dispatcher.programs().compiled().map(ProgramValidator.CompiledPlan::source).orElse(null);
            if (saved == null) {
                if (dispatcher.programs().raw().length != 0) return empty(request, "PROGRAM_UNAVAILABLE", true);
                saved = new Program(1, dispatcher.dispatcherId(), 0, false, List.of(), List.of(), DispatchWorkspace.EMPTY);
            }
            var cards = List.copyOf(dispatcher.cardContents().values());
            if (!programAuthority(saved, VIEW) || cards.stream().anyMatch(card -> !expressionAuthority(cardExpression(card), VIEW, 1)))
                return empty(request, "ENTRY_NOT_AUTHORIZED", true);
            var workspace = saved.workspace();
            var ids = new TreeSet<>(workspace.devices().keySet());
            var cells = new ArrayList<>(workspace.ports().keySet());
            cells.addAll(workspace.placements().values());
            cells.addAll(workspace.logic().keySet());
            for (var setting : workspace.logic().values()) {
                var other = LogicChannel.other(setting);
                if (other != null) cells.add(other);
                if (setting instanceof LogicChannel.Trigger trigger && trigger.supply() != null) cells.add(trigger.supply());
            }
            for (var cell : cells) if (cell.endpointId() != null) ids.add(cell.endpointId());
            var references = new HashSet<>(cn.blockforge.zhizi.runtime.DispatcherRuntime.references(saved));
            for (var card : cards) {
                var cardProgram = new Program(1, card.id(), 0, false,
                    card.variable() == null ? List.of() : List.of(card.variable()),
                    card.rule() == null ? List.of() : List.of(card.rule()));
                references.addAll(cn.blockforge.zhizi.runtime.DispatcherRuntime.references(cardProgram));
            }
            for (var ref : references) if (ref instanceof EndpointRef.Interface endpoint) ids.add(endpoint.endpointId());
            ids.addAll(endpoints().keySet());
            ids.remove(dispatcher.dispatcherId());
            if (!canReadCodeDevices(ids)) return empty(request, "ENTRY_NOT_AUTHORIZED", true);

            var devices = new JsonObject();
            var main = new JsonObject();
            main.addProperty("kind", "me");
            main.add("labels", codeStrings(new TreeSet<>(dispatcher.primarySfmLabels())));
            devices.add(dispatcher.dispatcherId().toString(), main);
            var membership = ZhiziMembershipSavedData.get(level).core();
            for (var id : ids) {
                var record = membership.record(id).orElseThrow();
                var device = new JsonObject();
                device.addProperty("kind", "interface");
                device.addProperty("name", config.name(record.instanceId(), ""));
                if (claims.loaded(id) instanceof LogicEndpoint endpoint) {
                    device.add("labels", codeStrings(new TreeSet<>(displayedSfmLabels(dispatcher, endpoint, record.instanceId()))));
                    endpoint.logic().displaySfmLabel().ifPresent(label -> device.addProperty("iconLabel", label));
                }
                devices.add(id.toString(), device);
            }
            var sfm = new JsonObject();
            sfm.add("labels", codeStrings(dispatcher.sfmLabels()));
            sfm.add("source", codeStrings(dispatcher.sfmDraftScript()));
            var draftChannels = new JsonArray();
            dispatcher.sfmDraftChannels().forEach(draftChannels::add);
            sfm.add("draftChannels", draftChannels);
            var importedChannels = new JsonArray();
            new TreeSet<>(dispatcher.sfmImportedChannels()).forEach(importedChannels::add);
            sfm.add("importedChannels", importedChannels);

            var upgrades = new JsonArray();
            if (dispatcher.ownsBreakUpgrades(player.getUUID())) {
                for (var cell : workspace.logic().keySet()) {
                    var items = dispatcher.breakUpgradeItems(cell);
                    if (items.stream().allMatch(net.minecraft.world.item.ItemStack::isEmpty)) continue;
                    for (int slot = 0; slot < items.size(); slot++) {
                        var item = items.get(slot);
                        if (item.isEmpty()) continue;
                        var entry = new JsonObject();
                        entry.addProperty("channel", cell.channel());
                        entry.addProperty("endpoint", cell.endpointId().toString());
                        entry.addProperty("face", cell.face());
                        entry.addProperty("slot", slot);
                        entry.addProperty("item", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem()).toString());
                        upgrades.add(entry);
                    }
                }
            }
            byte[] bytes;
            try {
                bytes = DispatchCode.write(new JsonProgramCodec(new AeKeyJsonCodec(level.registryAccess())), saved,
                    config.name(anchor.instanceId(), ""), cards, devices, sfm, upgrades, dispatcher.legacyProgramming());
            } catch (IllegalArgumentException tooLarge) {
                return empty(request, "CODE_TOO_LARGE", true);
            }
            dispatchDownload = new CodeExport(UUID.randomUUID(), dispatcher.dispatcherId(), Set.copyOf(ids),
                level.getGameTime() + 1200, bytes);
        }
        var download = dispatchDownload;
        if (download == null || !download.dispatcher().equals(dispatcher.dispatcherId())
            || level.getGameTime() > download.expires()
            || request.target() != null && !download.id().equals(request.target()))
            return empty(request, "INVALID_CODE_PAGE", true);
        if (!canReadCodeDevices(download.devices())) {
            dispatchDownload = null;
            return empty(request, "ENTRY_NOT_AUTHORIZED", true);
        }
        var details = DispatchCode.page(download.id(), download.bytes(), request.offset());
        gate.touch(level.getGameTime());
        var base = empty(request, "OK", true);
        if (download.bytes().length - request.offset() <= DispatchCode.PAGE_BYTES) dispatchDownload = null;
        return new ManagementSnapshot(base.containerId(), base.sessionId(), base.requestId(), base.selection(), base.operation(),
            base.status(), base.revisions(), request.offset(), 0, base.canEdit(), base.canOwn(), List.of(), details);
    }

    private boolean canReadCodeDevices(Set<UUID> ids) {
        return ids.stream().allMatch(id -> endpointAuthority(new EndpointRef.Interface(id), VIEW));
    }

    private static JsonArray codeStrings(Collection<String> values) {
        var result = new JsonArray();
        values.forEach(result::add);
        return result;
    }

    private ManagementSnapshot sfmLabelCatalog(ManagementRequest request) {
        var dispatcher = selected();
        if (dispatcher == null || programmer() || !cn.blockforge.zhizi.compat.sfm.SfmLabels.available())
            return empty(request, "INVALID_COMMAND", true);
        var details = new JsonObject();
        var labels = new JsonArray();
        dispatcher.sfmLabels().forEach(labels::add);
        details.add("sfmScriptLabels", labels);
        var base = empty(request, "OK", true);
        return new ManagementSnapshot(base.containerId(), base.sessionId(), base.requestId(), base.selection(), base.operation(),
            base.status(), base.revisions(), 0, 0, base.canEdit(), base.canOwn(), List.of(), details);
    }

    private Set<String> displayedSfmLabels(DispatcherBlockEntity dispatcher, LogicEndpoint endpoint, UUID instance) {
        var labels = cn.blockforge.zhizi.compat.sfm.SfmLabels.effectiveLabels(endpoint, dispatcher);
        if (endpoint.ownerClaim().filter(dispatcher.dispatcherId()::equals).isPresent()
            && labels.stream().noneMatch(dispatcher::hasSfmLabel)) {
            String name = sfmDispatch().matchingName(dispatcher::hasSfmLabel, endpoint, instance);
            if (!name.isEmpty()) labels.add(name);
        }
        return labels;
    }

    private ManagementSnapshot sfm(ManagementRequest request) {
        var dispatcher = selected();
        if (dispatcher == null || programmer() || !cn.blockforge.zhizi.compat.sfm.SfmLabels.available())
            return empty(request, "INVALID_COMMAND", true);
        boolean importing = request.operation() == ManagementRequest.Operation.SFM_IMPORT;
        if (importing && request.expected().program() != dispatcher.programs().revision())
            return empty(request, "REVISION_CONFLICT", true);
        var saved = dispatcher.programs().compiled().map(ProgramValidator.CompiledPlan::source).orElse(null);
        if (saved == null && dispatcher.programs().raw().length != 0) return empty(request, "PROGRAM_UNAVAILABLE", true);
        var ws = saved == null ? DispatchWorkspace.EMPTY : saved.workspace();
        var details = new JsonObject();
        try {
            if (importing) {
                var sfm = sfmDispatch();
                sfm.refreshClaims(dispatcher);
                var lines = request.command().getAsJsonArray("lines");
                if (lines == null || lines.size() > 100) return empty(request, "INVALID_COMMAND", true);
                var input = new ArrayList<String>();
                for (var line : lines) {
                    if (!line.isJsonPrimitive() || !line.getAsJsonPrimitive().isString() || line.getAsString().length() > 512)
                        return empty(request, "INVALID_COMMAND", true);
                    input.add(line.getAsString());
                }
                var scriptLabels = new java.util.LinkedHashSet<>(cn.blockforge.zhizi.compat.sfm.SfmChannels.labelsIn(input));
                scriptLabels.addAll(cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.labelsIn(input));
                var labels = sfm.bindings(dispatcher, EDIT, label -> scriptLabels.contains(label) || dispatcher.hasSfmLabel(label));
                if (input.stream().noneMatch(line -> line.stripLeading().matches("(?i)^IF\\\\b.*"))) {
                    var current = ws;
                    var draft = cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.parse(input, binding -> {
                        if (!binding.sides().contains(DispatchWorkspace.BASE_FACE)) return;
                        if (labels.getOrDefault(binding.label(), List.of()).stream()
                            .anyMatch(id -> !id.equals(dispatcher.dispatcherId())
                                && !DispatchWorkspace.BASE_FACE.equals(current.directions(id).defaultFace())))
                            throw new cn.blockforge.zhizi.compat.sfm.SfmChannels.TranslationError(binding.line(), "CONTACT_FACE_CONFLICT");
                    });
                    if (!draft.name().isEmpty() && !ManagementSavedData.validName(draft.name()))
                        throw new cn.blockforge.zhizi.compat.sfm.SfmChannels.TranslationError(1, "NAME");
                    if (input.equals(dispatcher.sfmDraftScript()) && !unboundLegacyDraft(ws, dispatcher)) {
                        sfm.reconcile(dispatcher, true);
                        details.addProperty("sfmWaitingChannels", dispatcher.sfmDraftChannels().stream().filter(channel -> channel < 0).count());
                        details.addProperty("sfmStaged", true);
                        details.addProperty("sfmPending", draft.labels().stream().filter(label -> !labels.containsKey(label)).count());
                        return sfmResponse(request, details);
                    }
                    if (input.equals(dispatcher.sfmDraftScript())) {
                        var previous = dispatcher.sfmDraftChannels().stream().filter(channel -> channel > 0).distinct().toList();
                        for (int channel : previous) ws = ws.deleteChannel(channel);
                    }
                    var emptyChannels = new ArrayList<Integer>();
                    for (int channel = 1; channel <= DispatchWorkspace.CHANNEL_COUNT; channel++)
                        if (!ws.configured(channel)) emptyChannels.add(channel);
                    var groups = cn.blockforge.zhizi.compat.sfm.SfmRouteDraft.channelGroups(draft);
                    var channels = new ArrayList<>(Collections.nCopies(draft.routes().size(), -1));
                    var staged = ws;
                    for (int i = 0; i < Math.min(groups.size(), emptyChannels.size()); i++) {
                        var group = groups.get(i);
                        var route = draft.routes().get(group.getFirst());
                        int channel = emptyChannels.get(i);
                        staged = staged.setChannel(channel, SfmDispatch.sfmChannel(route));
                        for (int routeIndex : group) channels.set(routeIndex, channel);
                    }
                    details.addProperty("sfmWaitingChannels", groups.size() - Math.min(groups.size(), emptyChannels.size()));
                    staged = SfmDispatch.separateCollidingRoutes(staged, draft, channels, labels);
                    var attached = sfm.bindRoutes(dispatcher, staged, draft, channels, labels, false);
                    if (!sfm.publish(dispatcher, saved, attached)) return empty(request, "VALIDATION_ERROR", true);
                    if (input.equals(dispatcher.sfmDraftScript())) {
                        var previous = dispatcher.sfmDraftChannels().stream().filter(channel -> channel > 0).distinct().toList();
                        for (int channel : previous) dispatcher.forgetSfmDraftChannel(channel);
                    }
                    dispatcher.saveSfmDraft(input, channels);
                    if (!draft.name().isEmpty()) config.rename(anchor.instanceId(), draft.name(), config.revision());
                    details.addProperty("sfmStaged", true);
                    details.addProperty("sfmPending", draft.labels().stream().filter(label -> !labels.containsKey(label)).count());
                } else {
                var next = cn.blockforge.zhizi.compat.sfm.SfmChannels.importWithCards(ws, input, label -> labels.getOrDefault(label, List.of()), dispatcher.dispatcherId());
                var inventory = dispatcher.dispatchCards();
                var freeSlots = new ArrayList<Integer>();
                for (int slot = 0; slot < inventory.getContainerSize(); slot++) if (inventory.getItem(slot).isEmpty()) freeSlots.add(slot);
                if (next.cards().size() > freeSlots.size())
                    throw new cn.blockforge.zhizi.compat.sfm.SfmChannels.TranslationError(1, "CARD_STORAGE_FULL");
                var cards = new ArrayList<net.minecraft.world.item.ItemStack>();
                for (var card : next.cards()) {
                    if (!expressionAuthority(card.rule().condition(), EDIT, 1))
                        throw new cn.blockforge.zhizi.compat.sfm.SfmChannels.TranslationError(1, "CARD_NOT_AUTHORIZED");
                    cards.add(cn.blockforge.zhizi.item.DispatchCardItem.create(card, level.registryAccess()));
                }
                var program = new Program(1, saved == null ? UUID.randomUUID() : saved.programId(), dispatcher.programs().revision(),
                    saved != null && saved.enabled(), saved == null ? List.of() : saved.variables(), saved == null ? List.of() : saved.rules(), next.workspace());
                if (!dispatcher.publishProgram(player.getUUID(), program.revision(), program))
                    return empty(request, "VALIDATION_ERROR", true);
                var beforeImport = ws;
                dispatcher.rememberSfmChannels(next.workspace().channels().keySet().stream()
                    .filter(channel -> !beforeImport.configured(channel)).toList());
                for (int i = 0; i < cards.size(); i++) inventory.setItem(freeSlots.get(i), cards.get(i));
                }
                dispatcher.rememberSfmLabels(scriptLabels);
                var found = new JsonArray();
                dispatcher.sfmLabels().forEach(found::add);
                details.add("sfmScriptLabels", found);
            } else {
                var labels = sfmDispatch().bindings(dispatcher, VIEW);
                var lines = cn.blockforge.zhizi.compat.sfm.SfmChannels.export(ws, id -> labels.entrySet().stream()
                    .filter(entry -> entry.getValue().equals(List.of(id))).map(Map.Entry::getKey).sorted().findFirst().orElse(null), id -> {
                        var card = dispatcher.cardContents().get(id);
                        return card != null && expressionAuthority(cardExpression(card), VIEW, 1) ? card : null;
                    });
                var json = new JsonArray();
                lines.forEach(json::add);
                details.add("lines", json);
            }
        } catch (cn.blockforge.zhizi.compat.sfm.SfmChannels.TranslationError error) {
            details.addProperty("line", error.line);
            details.addProperty("reason", error.reason);
            if (importing) {
                var reasonsByLine = new LinkedHashMap<Integer, Set<String>>();
                for (var issue : error.issues())
                    reasonsByLine.computeIfAbsent(issue.line, unused -> new LinkedHashSet<>()).add(issue.reason);
                var issues = new JsonArray();
                reasonsByLine.forEach((line, reasons) -> {
                    var row = new JsonObject();
                    row.addProperty("line", line);
                    row.addProperty("reason", String.join(" / ", reasons));
                    issues.add(row);
                });
                details.add("issues", issues);
            }
        }
        return sfmResponse(request, details);
    }

    private static boolean unboundLegacyDraft(DispatchWorkspace workspace, DispatcherBlockEntity dispatcher) {
        var channels = dispatcher.sfmDraftChannels().stream().filter(channel -> channel > 0).distinct().toList();
        return !channels.isEmpty() && channels.stream().allMatch(channel ->
            workspace.channel(channel).name().matches("SFM [0-9]+")
                && workspace.ports().keySet().stream().noneMatch(cell -> cell.channel() == channel)
                && workspace.placements().values().stream().noneMatch(cell -> cell.channel() == channel));
    }

    private ManagementSnapshot sfmResponse(ManagementRequest request, JsonObject details) {
        if (request.operation() == ManagementRequest.Operation.SFM_IMPORT && !details.has("line")) {
            var dispatcher = selected();
            var workspace = dispatcher.programs().compiled().map(plan -> plan.source().workspace()).orElse(DispatchWorkspace.EMPTY);
            details.addProperty("panelName", config.name(anchor.instanceId(), ""));
            details.addProperty("enabled", dispatcher.programs().enabled());
            details.add("channels", encodeChannels(workspace));
            int detailsBytes = details.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            appendInitialPorts(workspace, details, Math.min(14_000, 22_000 - detailsBytes));
        }
        var base = empty(request, details.has("line") ? "SFM_TRANSLATION_ERROR" : "OK", true);
        return new ManagementSnapshot(base.containerId(), base.sessionId(), base.requestId(), base.selection(), base.operation(),
            base.status(), base.revisions(), 0, 0, base.canEdit(), base.canOwn(), List.of(), details);
    }

    private static void putLocation(JsonObject details, net.minecraft.core.BlockPos pos) {
        details.addProperty("x", pos.getX());
        details.addProperty("y", pos.getY());
        details.addProperty("z", pos.getZ());
    }

    private ManagementSnapshot empty(ManagementRequest request,String status,boolean authorized){
        var d=authorized?selected():null;return new ManagementSnapshot(session().containerId(),session().sessionId(),request.requestId(),authorized?session().selectedDispatcherId().orElse(null):null,
            request.operation().name(),status,authorized?revisions():new Revisions(0,0,0),request.offset(),0,d!=null&&allowed(anchor.instanceId(),EDIT)&&allowed(d.instanceId(),EDIT),
            d!=null&&allowed(d.instanceId(),OWNER),List.of(),new JsonObject());
    }
    private ManagementSnapshot snapshot(ManagementRequest request){
        if(request.operation()==ManagementRequest.Operation.DISCOVER)autoSelect();
        var d=selected();var rows=new ArrayList<ManagementSnapshot.Row>();var details=new JsonObject();int total=0;String status="OK";
        switch(request.operation()){
            case LOCATE_DEVICE -> {
                var id = request.target();
                if (d == null || id == null) return empty(request, "NOT_AUTHORIZED", true);
                if (id.equals(d.dispatcherId())) {
                    details.addProperty("dimension", level.dimension().location().toString());
                    putLocation(details, d.getBlockPos());
                } else {
                    var record = endpoints().get(id);
                    if (record == null || !allowed(record.instanceId(), VIEW)
                        || !(claims.loaded(id) instanceof LogicEndpoint endpoint) || !endpoint.targetResolved()
                        || !level.isLoaded(endpoint.targetPosition())) return empty(request, "TARGET_UNAVAILABLE", true);
                    details.addProperty("dimension", level.dimension().location().toString());
                    putLocation(details, endpoint.targetPosition());
                }
                details.addProperty("id", id.toString());
            }
            case DISCOVER->{var candidates=discoveries();
                details.addProperty("panelConnected",anchor.ready());
                details.addProperty("panelStatus",!anchor.ready()?"DISCONNECTED":candidates.isEmpty()?"NO_DISPATCHER":"READY");
                // Total counts only authorized, matching candidates. Page again at requested offset.
                var query = PinyinSearch.query(request.search());
                total=(int)candidates.stream().filter(c -> query.matches(c.name())).count();
                for(var c:ManagementDiscovery.page(player.getUUID(),ZhiziMembershipSavedData.get(level).access(),candidates,request.offset(),request.limit(),request.search())){
                    var be=claims.loaded(c.deviceId());if(be!=null){var p=be.getBlockPos();rows.add(new ManagementSnapshot.Row(c.deviceId(),c.instanceId(),c.name(),"DISPATCHER",((DispatcherBlockEntity)be).primaryActive()?"ONLINE":"OFFLINE",
                        allowed(c.instanceId(),EDIT),level.dimension().location().toString(),p.getX(),p.getY(),p.getZ()));}}
            }
            case DEVICES->{if(d==null)return empty(request,"NO_SELECTION",true);
                if (request.offset() == 0 && allowed(anchor.instanceId(), EDIT)) sfmDispatch().refreshClaims(d);
                if (!programmer() && request.offset() == 0) {
                    if (allowed(anchor.instanceId(), EDIT)) sfmDispatch().reconcile(d, false);
                    details.addProperty("panelName", config.name(anchor.instanceId(), ""));
                }
                var workspace = d.programs().compiled().map(plan -> plan.source().workspace()).orElse(DispatchWorkspace.EMPTY);
                var transferFailures = programmer() ? Map.<DispatchWorkspace.Placement, TransferFailure>of() : d.transferFailures();
                if (programmer() && request.offset() == 0) {
                    var cards = new JsonArray();
                    for (var content : d.cardContents().values().stream().sorted(Comparator.comparing(c -> c.id().toString())).toList()) {
                        if (content.variable() == null || !expressionAuthority(cardExpression(content), VIEW, 1)) continue;
                        var row = new JsonObject();
                        row.addProperty("id", content.id().toString());
                        row.addProperty("name", shortText(content.name(), 64));
                        row.addProperty("type", content.variable().type().name());
                        cards.add(row);
                    }
                    details.add("cardVariables", cards);
                }
                var records=filteredEndpoints(request.search());total=records.size();
                for(var r:records.stream().skip(request.offset()).limit(Math.min(request.limit(), programmer() ? 12 : 6)).toList()){
                    var be=claims.loaded(r.deviceId());String state="OFFLINE:UNLOADED:"+(r.claim()==null?"UNBOUND":r.claim().equals(d.dispatcherId())?"OWNED":"OTHER_CLAIM");
                    if(be instanceof LogicEndpoint e)state=e.connectionMode().name()+":"+e.resourceGate(d).fault().name()+":"+(r.claim()==null?"UNBOUND":r.claim().equals(d.dispatcherId())?"OWNED":"OTHER_CLAIM");
                    rows.add(new ManagementSnapshot.Row(r.deviceId(),r.instanceId(),config.name(r.instanceId(),"Interface"),"INTERFACE",state,
                        allowed(r.instanceId(),EDIT)&&allowed(d.instanceId(),EDIT)&&allowed(anchor.instanceId(),EDIT),r.dimension(),r.x(),r.y(),r.z()));}
                details.addProperty("meEndpoint",d.dispatcherId().toString());details.addProperty("meScope","PRIMARY");
                details.addProperty("meConnected", d.physicallyConnected(NodeRole.PRIMARY));
                details.addProperty("meActive", d.primaryActive());
                details.addProperty("meChemical", cn.blockforge.zhizi.compat.mekanism.MekanismMeKeys.available());
                details.addProperty("meSource", cn.blockforge.zhizi.compat.magic.MagicMeKeys.supportsMainStorage(DispatchWorkspace.ChannelKind.SOURCE));
                details.addProperty("meMana", cn.blockforge.zhizi.compat.magic.MagicMeKeys.supportsMainStorage(DispatchWorkspace.ChannelKind.MANA));
                if (request.offset() == 0 && cn.blockforge.zhizi.compat.sfm.SfmLabels.available()) {
                    var labels = new JsonArray();
                    d.primarySfmLabels().forEach(labels::add);
                    details.add("meSfmLabels", labels);
                }
                details.addProperty("subnetId",d.subnetId().toString());var physical=new JsonArray();
                for(var row:rows){
                    var record=ZhiziMembershipSavedData.get(level).core().record(row.id()).orElse(null);
                    if(record==null)continue;var info=new JsonObject();info.addProperty("id",row.id().toString());
                    var directions=workspace.directions(row.id());
                    info.addProperty("defaultFace",directions.defaultFace());
                    if (!programmer()) info.add("transferFailures", encodeTransferFailures(transferFailures, row.id()));
                    var addedFaces=new JsonArray();directions.addedFaces().stream().sorted().forEach(addedFaces::add);
                    info.add("addedFaces",addedFaces);
                    info.addProperty("owner",record.owner()==null?"":record.owner().toString());
                    var claimed=record.claim()==null?null:ZhiziMembershipSavedData.get(level).core().record(record.claim()).orElse(null);
                    info.addProperty("claim",claimed!=null&&allowed(claimed.instanceId(),VIEW)?record.claim().toString():"");
                    var current=claims.loaded(row.id());
                    if(current instanceof LogicEndpoint endpoint){
                        if(endpoint.targetResolved())info.addProperty("machineFace",endpoint.targetFace().getName());
                        info.addProperty("aePort",endpoint.port(NodeRole.PRIMARY).getName());
                        info.addProperty("channelRequired",endpoint.requiresChannelNow());
                        var node=endpoint.node(NodeRole.PRIMARY);info.addProperty("nodeReady",node!=null);
                        if(node!=null){info.addProperty("booted",node.hasGridBooted());info.addProperty("powered",node.isPowered());info.addProperty("channelSatisfied",node.meetsChannelRequirements());
                            if (d.primaryGrid().filter(grid -> grid == node.getGrid()).isPresent()) info.addProperty("onMainNetwork", true);
                        }
                        if (cn.blockforge.zhizi.compat.sfm.SfmLabels.available()) {
                            var sfm = new JsonArray();
                            var effective = displayedSfmLabels(d, endpoint, row.instanceId());
                            effective.stream().sorted().limit(256).forEach(sfm::add);
                            info.add("sfmLabels", sfm);
                            info.addProperty("sfmLabelCount", effective.size());
                            endpoint.logic().displaySfmLabel().filter(effective::contains).ifPresent(label -> info.addProperty("sfmIconLabel", label));
                        }
                        if(endpoint.targetResolved() && level.isLoaded(endpoint.targetPosition())){
                            var machine=endpoint.targetPosition();var face=endpoint.targetFace();
                            var host = appeng.api.networking.GridHelper.getNodeHost(level, machine);
                            if (host != null && d.primaryGrid().filter(grid -> Arrays.stream(Direction.values())
                                .map(host::getGridNode).anyMatch(target -> target != null && target.getGrid() == grid)).isPresent()) {
                                info.addProperty("onMainNetwork", true);
                            }
                            info.addProperty("targetX",machine.getX());
                            info.addProperty("targetY",machine.getY());
                            info.addProperty("targetZ",machine.getZ());
                            var state = level.getBlockState(machine);
                            info.addProperty("targetAir", state.isAir());
                            info.addProperty("environmentProbe", state.isAir() && face == Direction.DOWN);
                            var displayPos = MekanismMachineDisplay.position(level, machine, state);
                            boolean boundingTarget = !machine.equals(displayPos);
                            if (boundingTarget) info.addProperty("boundingTarget", true);
                            var displayState = boundingTarget && displayPos != null ? level.getBlockState(displayPos) : state;
                            var item = displayPos == null ? net.minecraft.world.item.Items.AIR : displayState.getBlock().asItem();
                            if (displayPos != null && item == net.minecraft.world.item.Items.AIR && !displayState.isAir()) {
                                var representative = displayState.getCloneItemStack(new net.minecraft.world.phys.BlockHitResult(
                                    displayPos.getCenter(), face, displayPos, false), level, displayPos, player);
                                if (!representative.isEmpty()) item = representative.getItem();
                            }
                            info.addProperty("itemId", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString());
                            info.addProperty("blockName", displayState.getBlock().getName().getString());
                            info.addProperty("blockDescriptionId", displayState.getBlock().getDescriptionId());
                            info.addProperty("item",level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,machine,face)!=null);
                            info.addProperty("fluid",level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK,machine,face)!=null);
                            info.addProperty("fe",level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK,machine,face)!=null);
                            info.add("faces",machineFaces(endpoint,machine,directions));
                        }
                    }
                    physical.add(info);
                }
                details.add("devices",physical);
                if (request.offset() == 0 && !programmer()) {
                    details.add("meTransferFailures", encodeTransferFailures(transferFailures, d.dispatcherId()));
                    if (cn.blockforge.zhizi.compat.sfm.SfmLabels.available()) {
                        var scriptLabels = new JsonArray();
                        d.sfmLabels().forEach(scriptLabels::add);
                        details.add("sfmScriptLabels", scriptLabels);
                    }
                    details.addProperty("enabled", d.programs().enabled());
                    details.add("channels", encodeChannels(workspace));
                }
                if (!programmer() && (request.requestId() == 0 || request.expected().program() != d.programs().revision()
                    || new com.google.gson.JsonPrimitive(true).equals(request.command().get("initialPorts")))) {
                    int detailsBytes = details.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                    int portBudget = Math.max(0, 21_000 - detailsBytes - 260 * rows.size());
                    var priority = rows.stream().map(ManagementSnapshot.Row::id).collect(java.util.stream.Collectors.toSet());
                    priority.add(d.dispatcherId());
                    appendInitialPorts(workspace, details, Math.min(portBudget, 14_000), priority);
                }
            }
            case VARIABLES,RULES->{if(d==null)return empty(request,"NO_SELECTION",true);var p=d.programs().compiled().map(ProgramValidator.CompiledPlan::source).orElse(null);
                details.addProperty("programStatus",d.programs().status());details.addProperty("enabled",d.programs().enabled());
                var workspace=p==null?DispatchWorkspace.EMPTY:p.workspace();
                var channels=new JsonArray();
                for(int number=1;number<=DispatchWorkspace.CHANNEL_COUNT;number++){
                    var channel=workspace.channel(number);var data=new JsonObject();
                    data.addProperty("channel",number);data.addProperty("name",channel.name());data.addProperty("enabled",channel.enabled());
                    data.addProperty("interval",channel.interval());
                    data.addProperty("unit",channel.unit());
                    if (channel.orderedOutputs()) data.addProperty("orderedOutputs", true);
                    if(channel.kind()!=null)data.addProperty("kind",channel.kind().name());
                    channels.add(data);
                }
                details.add("channels",channels);
                var placements=new JsonArray();details.add("workspace",placements);
                if(p!=null){details.addProperty("programId",p.programId().toString());boolean vars=request.operation()==ManagementRequest.Operation.VARIABLES;
                    total=vars?p.variables().size():p.rules().size();for(int i=request.offset();i<Math.min(total,(long)request.offset()+request.limit());i++){
                        UUID id=vars?p.variables().get(i).id():p.rules().get(i).id();String name=vars?p.variables().get(i).name():p.rules().get(i).name();
                        String kind=vars?"VARIABLE":"RULE";
                        rows.add(new ManagementSnapshot.Row(id,id,shortText(name,64),kind,vars?p.variables().get(i).type().name():p.rules().get(i).enabled()?"ENABLED":"DISABLED",allowed(d.instanceId(),EDIT),"",0,0,0));
                        var placement=workspace.placements().get(id);
                        if(placement!=null){
                            if(placement.endpointId()!=null && !endpointAuthority(placementEndpoint(placement),VIEW))
                                placement=new DispatchWorkspace.Placement(placement.channel(),null,null);
                            var data=ManagementCommandCodec.encodePlacement(placement);
                            data.addProperty("id",id.toString());data.addProperty("kind",kind);placements.add(data);
                        }
                    }}
            }
            case WORKSPACE_PORTS->{if(d==null)return empty(request,"NO_SELECTION",true);
                var workspace=d.programs().compiled().map(plan->plan.source().workspace()).orElse(DispatchWorkspace.EMPTY);
                if (request.offset() == 0) details.add("channels", encodeChannels(workspace));
                var visible = visibleWorkspaceCells(workspace);
                var ports = new JsonArray();
                total = visible.size();
                for (var cell : visible.stream().skip(request.offset()).limit(Math.min(request.limit(), 8)).toList()) {
                    ports.add(encodeWorkspaceCell(workspace, cell));
                    try {
                        var payload = new JsonObject();
                        payload.add("ports", ports);
                        BoundedManagementJson.encode(payload, 18000);
                    }
                    catch (IllegalArgumentException tooLarge) {
                        ports.remove(ports.size() - 1);
                        if (ports.isEmpty()) return empty(request, "ENTRY_TOO_LARGE", true);
                        break;
                    }
                }
                details.add("ports",ports);details.addProperty("count",ports.size());
            }
            case GET_VARIABLE,GET_RULE->{if(d==null)return empty(request,"NO_SELECTION",true);var p=d.programs().compiled().map(ProgramValidator.CompiledPlan::source).orElse(null);
                if(p==null)return empty(request,"PROGRAM_UNAVAILABLE",true);if(!programAuthority(p,VIEW))return empty(request,"ENTRY_NOT_AUTHORIZED",true);JsonObject entry=null;
                try{
                    if(request.operation()==ManagementRequest.Operation.GET_VARIABLE){for(var v:p.variables())if(v.id().equals(request.target()))entry=commands.encodeVariable(v);}
                    else for(var r:p.rules())if(r.id().equals(request.target()))entry=commands.encodeRule(r);
                }catch(IllegalArgumentException tooLarge){return empty(request,"ENTRY_TOO_LARGE",true);}
                if(entry==null)return empty(request,"ENTRY_UNAVAILABLE",true);
                // Validate page size before installing the entry; never pretend an oversized rule is empty.
                try{BoundedManagementJson.encode(entry,22000);}catch(IllegalArgumentException tooLarge){return empty(request,"ENTRY_TOO_LARGE",true);}details.add("entry",entry);
            }
            case DIAGNOSTICS->{if(d==null)return empty(request,"NO_SELECTION",true);details.addProperty("primaryActive",d.primaryActive());details.addProperty("primaryConnected",d.physicallyConnected(NodeRole.PRIMARY));
                details.addProperty("secondaryConnected",d.physicallyConnected(NodeRole.SECONDARY));details.addProperty("primaryEpoch",d.primaryEpoch());details.addProperty("secondaryEpoch",d.secondaryEpoch());
                details.addProperty("network",d.networkGate().fault().name());details.addProperty("program",d.programs().status());
                details.addProperty("subnetId",d.subnetId().toString());
                var faces=new JsonArray();
                for(var port:d.facePortStatus()){
                    var face=new JsonObject();face.addProperty("face",port.face().getSerializedName());
                    face.addProperty("role",port.role());face.addProperty("connected",port.connected());
                    face.addProperty("booted",port.booted());face.addProperty("powered",port.powered());
                    face.addProperty("requiresChannel",port.requiresChannel());face.addProperty("channelSatisfied",port.channelSatisfied());
                    face.addProperty("fault",port.fault());faces.add(face);
                }
                details.add("ports",faces);
                for(var role:List.of(NodeRole.PRIMARY,NodeRole.SECONDARY)){
                    String prefix=role==NodeRole.PRIMARY?"primary":"secondary";var node=d.node(role);
                    details.addProperty(prefix+"Ready",node!=null);
                    if(node!=null){details.addProperty(prefix+"Booted",node.hasGridBooted());details.addProperty(prefix+"Powered",node.isPowered());details.addProperty(prefix+"ChannelSatisfied",node.meetsChannelRequirements());details.addProperty(prefix+"RequiresChannel",node.hasFlag(appeng.api.networking.GridFlags.REQUIRE_CHANNEL));}
                }
                var array=new JsonArray();
                for(var item:d.runtimeDiagnostics().stream().skip(request.offset()).limit(Math.min(16,request.limit())).toList())array.add(safeCode(item.code()));details.add("runtime",array);total=d.runtimeDiagnostics().size();
            }
            case RESOURCES->{if(d==null)return empty(request,"NO_SELECTION",true);
                total=cn.blockforge.zhizi.recovery.RecoveryResourceDetails.append(level,d,player.getUUID(),
                    allowed(d.instanceId(),OWNER)&&d.ownerId().filter(player.getUUID()::equals).isPresent(),request.offset(),request.limit(),details);
                var targets=new JsonArray();
                // Display choices are bounded references only. Every actual delivery re-proves its target.
                if(d.ownerId().filter(player.getUUID()::equals).isPresent()&&allowed(d.instanceId(),OWNER)) {
                    var me=new JsonObject();me.addProperty("kind","me");me.addProperty("id",d.dispatcherId().toString());
                    me.addProperty("name","PRIMARY ME");me.addProperty("available",d.runtimeGate());targets.add(me);
                    for(var record:endpoints().values().stream().filter(r->d.dispatcherId().equals(r.claim()))
                        .sorted(Comparator.comparing(MembershipStore.DeviceRecord::deviceId)).skip(request.offset()).limit(32).toList()) {
                        if(!allowed(record.instanceId(),EDIT))continue;
                        var be=claims.loaded(record.deviceId());if(!(be instanceof LogicEndpoint endpoint)||!endpoint.resourceGate(d).permitsExecution())continue;
                        var target=new JsonObject();target.addProperty("kind","interface");target.addProperty("id",record.deviceId().toString());
                        target.addProperty("name",shortText(config.name(record.instanceId(),"Interface"),24));target.addProperty("available",true);targets.add(target);
                    }
                }
                details.add("targets",targets);
                cn.blockforge.zhizi.recovery.RecoveryResourceDetails.boundAncillary(details);
                if(d.ownerId().filter(player.getUUID()::equals).isPresent())total=Math.max(total,endpoints().size());
            }
            default->{return empty(request,"INVALID_COMMAND",true);}
        }
        var result=new ManagementSnapshot(session().containerId(),session().sessionId(),request.requestId(),session().selectedDispatcherId().orElse(null),request.operation().name(),status,revisions(),request.offset(),total,
            d!=null&&allowed(anchor.instanceId(),EDIT)&&allowed(d.instanceId(),EDIT),d!=null&&allowed(d.instanceId(),OWNER),rows,details);
        try {
            result.encode();
            return result;
        } catch (IllegalArgumentException tooLarge) {
            if (request.operation() != ManagementRequest.Operation.DEVICES)
                return empty(request, "PAGE_TOO_LARGE", true);
            if (rows.size() < 2) {
                // A single row can carry many maximum-length labels. Keep the device page usable
                // when the transport cannot hold the full list and its other data together.
                trimLabels(details, "sfmScriptLabels", 32);
                trimLabels(details, "meSfmLabels", 32);
                for (var row : details.getAsJsonArray("devices")) trimLabels(row.getAsJsonObject(), "sfmLabels", 32);
                details.remove("initialPorts");
                details.remove("initialPortsComplete");
                try { result.encode(); return result; }
                catch (IllegalArgumentException overflow) { return empty(request, "PAGE_TOO_LARGE", true); }
            }
            return snapshot(new ManagementRequest(request.containerId(), request.sessionId(), request.requestId(),
                request.selection(), request.operation(), request.expected(), request.offset(), rows.size() / 2,
                request.search(), request.target(), request.command()));
        }
    }
    private static void trimLabels(JsonObject details, String field, int max) {
        var labels = details.getAsJsonArray(field);
        if (labels != null) while (labels.size() > max) labels.remove(labels.size() - 1);
    }

    private EditResult encodeCard(DispatcherBlockEntity dispatcher, Program.Variable variable, Program.Rule rule) {
        var menu = (DispatcherManagementMenu) player.containerMenu;
        try {
            var id = variable != null ? variable.id() : rule.id();
            var contents = new cn.blockforge.zhizi.item.DispatchCardItem.Content(id, variable, rule);
            var current = cn.blockforge.zhizi.item.DispatchCardItem.read(menu.readCard(), level.registryAccess());
            boolean rewrite = current != null && id.equals(current.id());
            if (!rewrite && !cn.blockforge.zhizi.item.DispatchCardItem.canEncode(menu.paper()))
                return result(EditResult.Code.VALIDATION_ERROR);
            if (dispatcher.cardContents().containsKey(id) || !expressionAuthority(cardExpression(contents), EDIT, 1))
                return result(EditResult.Code.NOT_AUTHORIZED);
            var inputs = new ArrayList<>(CardProgram.dependencies(cardExpression(contents), dispatcher.cardContents()));
            if (inputs.stream().anyMatch(input -> !expressionAuthority(input.definition(), EDIT, 1)))
                return result(EditResult.Code.NOT_AUTHORIZED);
            if (variable != null) inputs.add(variable);
            var program = new Program(1, UUID.randomUUID(), 0, true, inputs, rule == null ? List.of() : List.of(rule));
            if (new LogicValidator().validate(program, ProgramValidator.Catalog.standard(dispatcher.dispatcherId()),
                cn.blockforge.zhizi.config.ExecutionLimits.DEFAULT).plan().isEmpty())
                return result(EditResult.Code.VALIDATION_ERROR);
            var basis = rewrite ? menu.readCard() : menu.paper();
            menu.encodeCard(cn.blockforge.zhizi.item.DispatchCardItem.create(contents, basis, level.registryAccess()), rewrite);
            gate.touch(level.getGameTime());
            return result(EditResult.Code.OK);
        } catch (IllegalArgumentException invalid) {
            return result(EditResult.Code.VALIDATION_ERROR);
        }
    }

    private EditCommand.FillWorkspacePorts authorizeFill(DispatcherBlockEntity dispatcher, EditCommand.FillWorkspacePorts fill) {
        var workspace = dispatcher.programs().compiled().map(ProgramValidator.CompiledPlan::source)
            .map(Program::workspace).orElse(DispatchWorkspace.EMPTY);
        var kind = workspace.channel(fill.channel()).kind();
        var cells = new ArrayList<DispatchWorkspace.Placement>();
        if (kind == null) return fill;
        if (dispatcher.primaryActive() && cn.blockforge.zhizi.compat.magic.MagicMeKeys.supportsMainStorage(kind)) {
            cells.add(new DispatchWorkspace.Placement(fill.channel(), dispatcher.dispatcherId(), DispatchWorkspace.MAIN_NETWORK));
        }
        for (var record : endpoints().values().stream().sorted(Comparator.comparing(MembershipStore.DeviceRecord::deviceId)).toList()) {
            if (!dispatcher.dispatcherId().equals(record.claim()) || !allowed(record.instanceId(), EDIT)
                || !(claims.loaded(record.deviceId()) instanceof LogicEndpoint endpoint) || !endpoint.targetResolved()
                || !level.isLoaded(endpoint.targetPosition())) continue;
            var names = new TreeSet<>(workspace.directions(record.deviceId()).addedFaces());
            names.add(DispatchWorkspace.BASE_FACE);
            for (String name : names) {
                var cell = new DispatchWorkspace.Placement(fill.channel(), record.deviceId(), name);
                var ref = (EndpointRef.Interface) workspace.endpoint(cell);
                var side = endpoint.machineFace(ref.face());
                var target = endpoint.targetPosition();
                boolean supported = switch (kind) {
                    case ITEM -> level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, target, side) != null;
                    case FLUID -> level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK, target, side) != null;
                    case CHEMICAL -> cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.hasPort(level, target, side);
                    case ENERGY -> level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK, target, side) != null;
                    case SOURCE, MANA -> magicPort(kind == DispatchWorkspace.ChannelKind.SOURCE
                        ? cn.blockforge.zhizi.access.ResourceKeys.Magic.SOURCE : cn.blockforge.zhizi.access.ResourceKeys.Magic.MANA, target, side);
                    case LOGIC -> false;
                    case REDSTONE -> fill.mode() == DispatchWorkspace.IoMode.EXTRACT || side == endpoint.targetFace();
                };
                if (supported) cells.add(cell);
            }
        }
        return new EditCommand.FillWorkspacePorts(fill.channel(), fill.mode(), fill.unit(), cells);
    }

    private boolean magicPort(cn.blockforge.zhizi.access.ResourceKeys.Magic kind, net.minecraft.core.BlockPos pos,
                             net.minecraft.core.Direction side) {
        return cn.blockforge.zhizi.compat.magic.MagicSupport.hasPort(kind, level, pos, side);
    }

    private JsonArray machineFaces(LogicEndpoint endpoint, net.minecraft.core.BlockPos pos,
                                   DispatchWorkspace.DeviceDirections directions) {
        var faces=new JsonArray();
        for(var side:cn.blockforge.zhizi.access.EndpointRef.Face.values()) {
            if (side.name().length() == 1 && !directions.addedFaces().contains(side.name().toLowerCase(Locale.ROOT))
                && !directions.defaultFace().equalsIgnoreCase(side.name())) continue;
            var direction = endpoint.machineFace(side == EndpointRef.Face.NORTH ? null : side);
            boolean contact=direction==endpoint.targetFace();
            var face=new JsonObject();
            face.addProperty("face",side.name().toLowerCase(Locale.ROOT));
            face.addProperty("direction",direction.getName());
            face.addProperty("contact",contact);
            face.addProperty("item",level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,pos,direction)!=null);
            face.addProperty("fluid",level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK,pos,direction)!=null);
            face.addProperty("fe",level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK,pos,direction)!=null);
            face.addProperty("chemical",cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.hasPort(level,pos,direction));
            face.addProperty("source", magicPort(cn.blockforge.zhizi.access.ResourceKeys.Magic.SOURCE, pos, direction));
            face.addProperty("mana", magicPort(cn.blockforge.zhizi.access.ResourceKeys.Magic.MANA, pos, direction));
            face.addProperty("redstoneOutput",contact&&!level.getBlockState(pos).isAir());
            face.addProperty("redstoneInput", level.getSignal(pos, direction.getOpposite()));
            if (contact) face.addProperty("redstoneLevel", endpoint.runtimeSignal());
            faces.add(face);
        }
        return faces;
    }
    private static EndpointRef placementEndpoint(DispatchWorkspace.Placement placement) {
        return DispatchWorkspace.MAIN_NETWORK.equals(placement.face()) ? new EndpointRef.Me(placement.endpointId())
            : new EndpointRef.Interface(placement.endpointId());
    }

    private EditResult.Code authorizeLogic(DispatcherBlockEntity dispatcher, EditCommand.SetWorkspaceLogic change) {
        var cell = change.cell();
        var ws = dispatcher.programs().compiled().map(plan -> plan.source().workspace()).orElse(DispatchWorkspace.EMPTY);
        boolean main = DispatchWorkspace.MAIN_NETWORK.equals(cell.face());
        var record = main ? null : endpoints().get(cell.endpointId());
        if (main ? !dispatcher.dispatcherId().equals(cell.endpointId()) : record == null || !allowed(record.instanceId(), EDIT)
            || record.claim() != null && !record.claim().equals(dispatcher.dispatcherId())) return EditResult.Code.NOT_AUTHORIZED;
        if (ws.channel(cell.channel()).kind() != DispatchWorkspace.ChannelKind.LOGIC) return EditResult.Code.VALIDATION_ERROR;
        var setting = change.setting();
        if (setting == null) return EditResult.Code.OK;
        if (!canReferenceLogic(dispatcher, setting)) return EditResult.Code.NOT_AUTHORIZED;
        boolean air = false;
        if (!main) {
            if (!(claims.loaded(record.deviceId()) instanceof LogicEndpoint endpoint)
                || !level.isLoaded(endpoint.targetPosition())) return EditResult.Code.VALIDATION_ERROR;
            air = level.getBlockState(endpoint.targetPosition()).isAir();
            if (setting.mode() == LogicChannel.Mode.ENVIRONMENT && (!air || endpoint.targetFace() != Direction.DOWN)
                || air && (setting.mode() == LogicChannel.Mode.DEVICE || setting.mode() == LogicChannel.Mode.RESOURCE
                    || setting.mode() == LogicChannel.Mode.SUPPLY || setting.mode() == LogicChannel.Mode.SAMPLE))
                return EditResult.Code.VALIDATION_ERROR;
        }
        if (setting instanceof LogicChannel.Detector detector && detector.other() != null) {
            if (!(ws.logic().get(detector.other()) instanceof LogicChannel.Detector sample) || sample.mode() != LogicChannel.Mode.SAMPLE
                || sample.test() != detector.test() || sample.resource() != detector.resource())
                return EditResult.Code.VALIDATION_ERROR;
        }
        if (setting instanceof LogicChannel.Trigger trigger) {
            if (trigger.supply() != null && !(ws.logic().get(trigger.supply()) instanceof LogicChannel.Supply)
                || trigger.supply() != null && trigger.stopWhenOccupied() && !air)
                return EditResult.Code.VALIDATION_ERROR;
            if (trigger.source() != null && (!(ws.logic().get(trigger.source()) instanceof LogicChannel.Detector detector)
                || (trigger.output() == LogicChannel.Output.REDSTONE ? detector.signal() == null : !detector.logic())))
                return EditResult.Code.VALIDATION_ERROR;
            if (trigger.resourceChannel() > 0) {
                var kind = ws.channel(trigger.resourceChannel()).kind();
                if (kind == null || !LogicValues.quantity(kind.type()) || !DispatchWorkspace.units(kind).contains(trigger.unit())
                    || ws.port(LogicChannel.moved(cell, trigger.resourceChannel())) == null)
                    return EditResult.Code.VALIDATION_ERROR;
            }
        }
        try {
            var updated = ws.setLogic(cell, setting);
            var candidate = dispatcher.programs().compiled().map(ProgramValidator.CompiledPlan::source).orElse(null);
            if (candidate != null && new LogicValidator().validate(new Program(1, candidate.programId(), candidate.revision(),
                candidate.enabled(), candidate.variables(), candidate.rules(), updated), ProgramValidator.Catalog.standard(dispatcher.dispatcherId()),
                cn.blockforge.zhizi.config.ExecutionLimits.DEFAULT).plan().isEmpty()) return EditResult.Code.VALIDATION_ERROR;
            if (setting instanceof LogicChannel.Trigger trigger && trigger.resourceChannel() > 0
                && updated.logic().entrySet().stream().anyMatch(entry -> !entry.getKey().equals(cell)
                    && entry.getValue() instanceof LogicChannel.Trigger existing && existing.resourceChannel() == trigger.resourceChannel()
                    && LogicChannel.moved(entry.getKey(), trigger.resourceChannel()).equals(LogicChannel.moved(cell, trigger.resourceChannel()))))
                return EditResult.Code.VALIDATION_ERROR;
        } catch (IllegalArgumentException invalid) { return EditResult.Code.VALIDATION_ERROR; }
        if (record != null && record.claim() == null && claims.bind(player.getUUID(), dispatcher.dispatcherId(), record.deviceId(),
            revisions().membership()).code() != ClaimService.Code.OK) return EditResult.Code.NOT_AUTHORIZED;
        return EditResult.Code.OK;
    }

    private List<DispatchWorkspace.Placement> visibleWorkspaceCells(DispatchWorkspace workspace) {
        var cells = new ArrayList<>(workspace.logic().keySet());
        cells.addAll(workspace.ports().keySet());
        return cells.stream().filter(cell -> endpointAuthority(workspace.endpoint(cell), VIEW))
            .filter(cell -> {
                var setting = workspace.logic().get(cell);
                var other = setting == null ? null : LogicChannel.other(setting);
                return other == null || endpointAuthority(workspace.endpoint(other), VIEW);
            }).sorted(Comparator.comparing((DispatchWorkspace.Placement cell) -> !workspace.logic().containsKey(cell))
                .thenComparing(DispatchWorkspace.Placement::toString)).toList();
    }

    private JsonArray encodeChannels(DispatchWorkspace workspace) {
        var settings = new JsonArray();
        var occupied = new HashSet<Integer>();
        visibleWorkspaceCells(workspace).forEach(cell -> occupied.add(cell.channel()));
        workspace.channels().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(channel -> {
            var entry = new JsonObject();
            var value = channel.getValue();
            entry.addProperty("channel", channel.getKey());
            entry.addProperty("name", value.name());
            entry.addProperty("enabled", value.enabled());
            entry.addProperty("interval", value.interval());
            entry.addProperty("unit", value.unit());
            if (occupied.contains(channel.getKey())) entry.addProperty("hasCells", true);
            if (value.orderedOutputs()) entry.addProperty("orderedOutputs", true);
            if (value.kind() != null) entry.addProperty("kind", value.kind().name());
            settings.add(entry);
        });
        return settings;
    }

    private static JsonArray encodeTransferFailures(Map<DispatchWorkspace.Placement, TransferFailure> failures, UUID device) {
        var entries = new JsonArray();
        failures.entrySet().stream().filter(entry -> device.equals(entry.getKey().endpointId()))
            .sorted(Comparator.comparingInt((Map.Entry<DispatchWorkspace.Placement, TransferFailure> entry) -> entry.getKey().channel())
                .thenComparing(entry -> entry.getKey().face()))
            .forEach(entry -> {
                var data = new JsonObject();
                data.addProperty("channel", entry.getKey().channel());
                data.addProperty("face", entry.getKey().face());
                data.addProperty("state", entry.getValue().name());
                entries.add(data);
            });
        return entries;
    }

    private void appendInitialPorts(DispatchWorkspace workspace, JsonObject details, int byteLimit) {
        appendInitialPorts(workspace, details, byteLimit, Set.of());
    }

    private void appendInitialPorts(DispatchWorkspace workspace, JsonObject details, int byteLimit, Set<UUID> priority) {
        var cells = visibleWorkspaceCells(workspace);
        var first = new ArrayList<>(cells);
        first.sort(Comparator.comparing(cell -> !priority.contains(cell.endpointId())));
        var ports = new JsonArray();
        int bytes = 12;
        for (var key : first) {
            var row = encodeWorkspaceCell(workspace, key);
            int length = row.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 1;
            if (length > byteLimit - bytes) continue;
            bytes += length;
            ports.add(row);
        }
        details.add("initialPorts", ports);
        details.addProperty("initialPortsComplete", ports.size() == cells.size());
    }

    private JsonObject encodeWorkspaceCell(DispatchWorkspace workspace, DispatchWorkspace.Placement cell) {
        var data = ManagementCommandCodec.encodePlacement(cell);
        var setting = workspace.logic().get(cell);
        if (setting == null) data.add("port", commands.encodePort(workspace.port(cell)));
        else data.add("logic", commands.encodeLogic(setting));
        return data;
    }

    private boolean canReferenceLogic(DispatcherBlockEntity dispatcher, LogicChannel.Setting setting) {
        var other = LogicChannel.other(setting);
        return (other == null || canConfigureCell(dispatcher, other))
            && (!(setting instanceof LogicChannel.Trigger trigger) || trigger.supply() == null || canConfigureCell(dispatcher, trigger.supply()));
    }

    private boolean canConfigureCell(DispatcherBlockEntity dispatcher, DispatchWorkspace.Placement cell) {
        if (DispatchWorkspace.MAIN_NETWORK.equals(cell.face())) return dispatcher.dispatcherId().equals(cell.endpointId());
        var record = endpoints().get(cell.endpointId());
        return record != null && dispatcher.dispatcherId().equals(record.claim()) && allowed(record.instanceId(), EDIT);
    }

    private boolean endpointAuthority(cn.blockforge.zhizi.access.EndpointRef endpoint,AccessPolicy.Permission permission){
        if(endpoint instanceof cn.blockforge.zhizi.access.EndpointRef.Me me)return session().selectedDispatcherId().filter(me.dispatcherId()::equals).isPresent();
        if(!(endpoint instanceof cn.blockforge.zhizi.access.EndpointRef.Interface ref))return false;
        var data=ZhiziMembershipSavedData.get(level);if(!data.writable())return false;
        var record=data.core().record(ref.endpointId()).orElse(null);return record!=null&&allowed(record.instanceId(),permission);
    }
    private boolean expressionAuthority(Program.Expression expression,AccessPolicy.Permission permission,int depth){
        if(expression==null||depth>32)return false;
        if(expression instanceof Program.Read read)return endpointAuthority(read.endpoint(),permission);
        if(expression instanceof Program.Literal literal && literal.value() instanceof cn.blockforge.zhizi.access.EndpointRef endpoint)return endpointAuthority(endpoint,permission);
        if(expression instanceof Program.Operation op)for(var child:op.arguments())if(!expressionAuthority(child,permission,depth+1))return false;
        return true;
    }
    private boolean programAuthority(Program program,AccessPolicy.Permission permission){
        if(program.variables().size()>64||program.rules().size()>64)return false;
        for(var variable:program.variables())if(!expressionAuthority(variable.definition(),permission,1))return false;
        for(var rule:program.rules()){
            if(rule.actions().size()>16||!expressionAuthority(rule.condition(),permission,1))return false;
            for(var action:rule.actions()){
                if(action instanceof Program.SetRedstone rs){if(!endpointAuthority(new cn.blockforge.zhizi.access.EndpointRef.Interface(rs.interfaceId()),permission)
                    ||!expressionAuthority(rs.level(),permission,1))return false;}
                else if(action instanceof Program.Transfer transfer){
                    if(transfer.sources().size()>256||transfer.targets().size()>256||!expressionAuthority(transfer.amountPerRun(),permission,1)
                        ||!expressionAuthority(transfer.retainAtSource(),permission,1))return false;
                    for(var endpoint:transfer.sources())if(!endpointAuthority(endpoint,permission))return false;
                    for(var endpoint:transfer.targets())if(!endpointAuthority(endpoint,permission))return false;
                }else return false;
            }
        }return true;
    }
    private static String safeCode(String code){
        // Runtime diagnostics can contain UUID-bearing paths; only finite known categories cross the wire.
        if(code==null)return "ERROR";if(code.contains("Unavailable"))return "UNAVAILABLE";
        if(code.contains("BUDGET"))return "BUDGET_EXHAUSTED";if(code.contains("GATE"))return "GATE_REJECTED";
        if(code.contains("VALID"))return "VALIDATION_ERROR";return "RUNTIME_ERROR";
    }
    private static String shortText(String value,int max){return value.length()<=max?value:value.substring(0,max);}
}
