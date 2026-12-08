package cn.blockforge.zhizi.computer.api;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import cn.blockforge.zhizi.computer.network.NetworkProof;
import cn.blockforge.zhizi.computer.storage.VolumeReference;
import java.util.*;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceLocation;

/** C1-C3 service seams. No default success path. */
public final class ComputerServices {
    private ComputerServices() {}
    public record Endpoint(UUID registration, GlobalPos position) {}
    public record HostReference(ComputerId computerId, HostId hostId, GlobalPos position, long generation) {}
    public record DomainSelection(ComputerId computerId, HostId hostId, Revision revision) {}
    public interface DomainService {
        Result<DomainSelection> selectHost(Endpoint endpoint, HostId host, Actor actor, Revision expectedRevision);
        Result<NetworkProof> prove(Endpoint endpoint, Actor actor, long tick);
    }
    /** Data is reachable only through this API, never MEStorage. */
    public interface ComputerCatalogService {
        Result<CatalogPage> page(NetworkProof proof, CatalogFilter filter, Optional<String> cursor, int limit);
        Result<Reservation> reserve(NetworkProof proof, DataTypeId type, OperationId operation);
        Result<DataEntry> commit(NetworkProof proof, Reservation reservation, DataEntry entry, Revision expectedRevision);
    }
    public interface VolumeService {
        Result<VolumeReference> mount(HostReference host, VolumeReference volume, Actor actor);
        Result<VolumeReference> prepareUnmount(HostReference host, VolumeId volume, Actor actor);
        Result<HostReference> recoverHost(HostReference host, Actor actor);
    }
    public interface IngestService {
        Result<DataTypeId> step(Endpoint ingestor, NetworkProof proof, OperationId operation);
    }
    public record InferencePreview(ResourceLocation recipeId, ResultCode code, List<Integer> missingPositions,
            int requiredCompute, int memoryRU, int durationTicks, DataTypeId resultType) {
        public InferencePreview { missingPositions = List.copyOf(missingPositions); }
    }
    public interface InferenceService {
        Result<InferencePreview> preview(NetworkProof proof, Grid9<DataRef> grid, ResourceLocation recipe);
        Result<TaskSnapshot> start(NetworkProof proof, Revision draftRevision, OperationId operation);
        Result<TaskSnapshot> cancel(TaskId task, Actor actor);
    }
    public interface EncodingService {
        Result<TypedDraft> validate(EncodingMode mode, TypedDraft draft, NetworkProof proof);
        Result<DataEntry> save(EncodingMode mode, TypedDraft draft, Revision expectedEntryRevision,
                OperationId operation, NetworkProof proof);
    }
    public interface TaskService {
        Result<TaskSnapshot> start(DataTypeId type, TaskParameters parameters, OperationId operation, NetworkProof proof);
        Result<TaskSnapshot> stop(TaskId task, Actor actor);
        Progress advance(long now, ComputerBudget budget);
    }
}
