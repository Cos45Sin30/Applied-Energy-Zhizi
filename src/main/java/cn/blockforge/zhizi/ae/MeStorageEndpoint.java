package cn.blockforge.zhizi.ae;

import cn.blockforge.zhizi.access.ResourcePort;

/** C4/C5 adapters use AEItemKey/AEFluidKey and StorageHelper powered operations. */
public interface MeStorageEndpoint<K extends ResourcePort.Key> extends ResourcePort<K> {
    AeDispatcherAccess dispatcher();
    // FE/redstone/chemical return UNSUPPORTED; simulate has no resource side effects.
}
