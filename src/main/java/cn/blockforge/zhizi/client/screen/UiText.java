package cn.blockforge.zhizi.client.screen;

import net.minecraft.network.chat.Component;

/** C8 owns shared language resources. C7 keys are exclusively gui.zhizi.c7.<explicit suffix>. */
public final class UiText {
    private UiText(){}
    public static Component tr(String key,String fallback,Object... args){return Component.translatableWithFallback("gui.zhizi.c7."+key,fallback,args);}
    public static Component type(cn.blockforge.zhizi.logic.ValueType type){return tr("type."+type.name().toLowerCase(java.util.Locale.ROOT),switch(type){
        case BOOL->"Boolean";case INT64->"Integer";case DECIMAL->"Decimal";case STRING->"Text";
        case ITEM_AMOUNT->"Items";case FLUID_AMOUNT_MB->"Fluid (mB)";case FE_AMOUNT->"Energy (FE)";case REDSTONE_LEVEL->"Redstone (0–15)";
        case SOURCE_AMOUNT->"Source";case MANA_AMOUNT->"Mana";
        case ENDPOINT_REF->"Endpoint";case ITEM_KEY->"Item key";case FLUID_KEY->"Fluid key";case CHEMICAL_KEY->"Chemical key";case CHEMICAL_AMOUNT->"Chemical (units)";
    });}
    public static Component status(String code){return tr("status."+code.toLowerCase(java.util.Locale.ROOT),switch(code){
        case "OK"->"Server confirmed";case "WAITING","WAITING_RESPONSE"->"Waiting for server…";
        case "REVISION_CONFLICT"->"Revision changed. Reload the saved entry to edit its latest version.";
        case "RESPONSE_TIMEOUT"->"No response. Draft kept; refresh explicitly.";
        case "REFRESH_COOLDOWN"->"Refresh available once per second";
        case "INVALID_SESSION"->"Session ended. Close and reopen.";
        case "NOT_AUTHORIZED","UNAUTHORIZED","ENTRY_NOT_AUTHORIZED"->"Permission denied. Draft kept.";
        case "PROGRAM_UNAVAILABLE"->"Program unavailable. Draft kept.";
        case "ENTRY_TOO_LARGE","PAGE_TOO_LARGE","BYTE_LIMIT"->"Entry exceeds the request/page size limit";
        case "INVALID_COMMAND","INVALID_IR"->"Server rejected this edit. Check its fields.";
        case "VARIABLE_CARD_REQUIRED"->"Insert a blank Integrated Dynamics variable card to encode this entry.";
        default->"Cannot complete this operation. Check details.";
    });}
}
