package cn.saodg.domain.reward;

import java.util.Set;

/** Binding is supported only for SAODG's own materials; native SAO equipment keeps its original owner. */
public final class MaterialBinding {
    private static final Set<String> ITEMS = Set.of("saodg:ruins_fragment", "saodg:seal_core");
    public static boolean supports(String item) { return ITEMS.contains(item); }
    private MaterialBinding() {}
}
