package cn.blockforge.zhizi.logic;

/** An immutable native identity. Quantities are separate and ghost input never consumes a stack. */
public record ResourceMark(ValueType type,Object key) {
    public ResourceMark {
        if(type!=ValueType.ITEM_KEY&&type!=ValueType.FLUID_KEY&&type!=ValueType.CHEMICAL_KEY||!LogicValues.valid(type,key))
            throw new IllegalArgumentException("INVALID_RESOURCE_MARK");
    }
    public boolean supports(ValueType amount){return type==ValueType.ITEM_KEY&&(amount==ValueType.ITEM_AMOUNT||amount==ValueType.ITEM_KEY)
        ||type==ValueType.FLUID_KEY&&(amount==ValueType.FLUID_AMOUNT_MB||amount==ValueType.FLUID_KEY)
        ||type==ValueType.CHEMICAL_KEY&&(amount==ValueType.CHEMICAL_AMOUNT||amount==ValueType.CHEMICAL_KEY);}
}
