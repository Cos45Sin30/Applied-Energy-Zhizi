package cn.blockforge.zhizi.recovery;

import cn.blockforge.zhizi.access.*;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.transfer.*;
import com.google.gson.*;
import java.util.*;
import net.minecraft.server.level.ServerLevel;

/** Bounded display-only resource summaries. Native component data is never serialized into a label. */
public final class RecoveryResourceDetails {
    private RecoveryResourceDetails() { }
    public static String unit(ResourcePort.Key key) {
        return switch(key.kind()){case ITEM->"items";case FLUID->"mB";case FE->"FE";case SOURCE->"Source";case MANA->"Mana";case CHEMICAL->"units";default->key.kind().name();};
    }
    public static String key(ResourcePort.Key key) {
        if(key==ResourceKeys.Energy.FE)return "FE";
        if(key instanceof ResourceKeys.Chemical c)return c.id().toString();
        try {String value=ResourceKeys.nativeKey(key).getId().toString();return value.length()<=64?value:value.substring(0,64);}
        catch(RuntimeException invalid){return key.kind().name();}
    }
    private static void key(JsonObject row,ResourcePort.Key key) {
        row.addProperty("resourceKind",key.kind().name());row.addProperty("unit",unit(key));row.addProperty("key",key(key));
    }
    public static void boundAncillary(JsonObject details) {
        // Never shrink owner record/pending pages or turn them into silent partial pages.
        // Receipts/obligations are ancillary summaries with explicit authoritative counts.
        while(details.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>22500) {
            var receipts=details.getAsJsonArray("receipts");var obligations=details.getAsJsonArray("obligations");
            if(receipts!=null&&!receipts.isEmpty())receipts.remove(receipts.size()-1);
            else if(obligations!=null&&!obligations.isEmpty())obligations.remove(obligations.size()-1);
            else break;
        }
    }
    /** Caller already proved actual menu/session/anchor VIEW. owner flag must reflect actual host OWNER. */
    public static int append(ServerLevel level,DispatcherBlockEntity host,UUID actor,boolean owner,int offset,int limit,JsonObject details) {
        var saved=RecoverySavedData.get(level);var diagnostic=host.resourceDiagnostics();
        details.addProperty("status",diagnostic.status());details.addProperty("pendingCount",diagnostic.pending().size());
        details.addProperty("obligationCount",diagnostic.obligations().size());
        details.addProperty("itemSlots",RecoveryLedger.ITEM_SLOTS);details.addProperty("fluidPartitions",RecoveryLedger.FLUID_PARTITIONS);
        details.addProperty("chemicalPartitions",RecoveryLedger.CHEMICAL_PARTITIONS);details.addProperty("chemicalPartitionUnits",RecoveryLedger.UNITS_PER_CHEMICAL_PARTITION);
        details.addProperty("fluidPartitionMB",RecoveryLedger.MB_PER_PARTITION);details.addProperty("feCapacity",RecoveryLedger.FE_CAPACITY);
        var ae=new JsonObject();var power=host.powerState();ae.addProperty("unit","AE");ae.addProperty("status",power==null?"UNAVAILABLE":power.fault()?"FAULT":"AVAILABLE");
        if(power!=null){ae.addProperty("extracted",power.extracted());ae.addProperty("accepted",power.accepted());ae.addProperty("refunded",power.refunded());ae.addProperty("pending",power.pending());}
        details.add("ae",ae);
        var pending=new JsonArray();var receipts=new JsonArray();var records=new JsonArray();var obligations=new JsonArray();
        var all=new LinkedHashMap<UUID,TransferReceipt>();
        // Persistent pending survives BE/runtime recreation; recent ring alone is not authoritative.
        if(saved.writable()&&host.resourceLedgerId().isPresent()
            &&saved.core().matches(host.resourceLedgerId().orElseThrow(),host.dispatcherId(),host.instanceId())) {
            UUID ledger=host.resourceLedgerId().orElseThrow();boolean quarantined=saved.core().faulted(ledger);
            for(var balance:diagnostic.pending()) {
                var receipt=saved.core().receipt(ledger,balance.opId());if(receipt!=null)all.put(receipt.opId(),receipt);
            }
            for(var balance:diagnostic.pending().stream().skip(offset).limit(Math.min(32,limit)).toList()) {
                var row=new JsonObject();row.addProperty("opId",balance.opId().toString());key(row,balance.key());
                row.addProperty("amount",balance.amount());row.addProperty("quarantined",quarantined);pending.add(row);
            }
            for(var obligation:diagnostic.obligations().stream().limit(8).toList()) {
                var row=new JsonObject();row.addProperty("opId",obligation.operation().toString());key(row,obligation.key());
                row.addProperty("amount",obligation.amount());row.addProperty("quarantined",true);obligations.add(row);
            }
        }
        for(var receipt:host.recentReceipts())all.putIfAbsent(receipt.opId(),receipt);
        for(var receipt:all.values().stream().skip(offset).limit(Math.min(8,limit)).toList()) {
            var row=new JsonObject();row.addProperty("operation",receipt.opId().toString());key(row,receipt.key());
            row.addProperty("requested",receipt.requested());row.addProperty("extracted",receipt.extracted());row.addProperty("delivered",receipt.delivered());
            row.addProperty("returned",receipt.returned());row.addProperty("pending",receipt.pending());receipts.add(row);
        }
        var recordData=RecoveryRecordSavedData.get(level);
        int recordCount=0;
        if(owner&&actor!=null&&host.ownerId().filter(actor::equals).isPresent()&&recordData.writable()) {
            // Page store itself is owner-filtered. Offset is shared with the existing RESOURCES wire.
            int page=offset/CoreRecordStore.PAGE_SIZE;
            for(var summary:WorldRecoveryService.pageTrusted(host,actor,page)) {
                var row=new JsonObject();row.addProperty("recordId",summary.recordId().toString());row.addProperty("nonce",summary.nonce().toString());
                row.addProperty("oldDispatcher",summary.oldDispatcher().toString());row.addProperty("revision",summary.programRevision());
                row.addProperty("originalBytes",summary.originalBytes());records.add(row);
            }
            // Only count this owner's orphan records; never leak world totals or other owners.
            for(var row:recordData.core().state().records())if(!row.consumed()&&actor.equals(row.owner()))recordCount++;
        }
        details.addProperty("recordCount",recordCount);details.add("records",records);details.add("pending",pending);
        details.add("obligations",obligations);details.add("receipts",receipts);
        return Math.max(recordCount,Math.max(diagnostic.pending().size(),all.size()));
    }
}
