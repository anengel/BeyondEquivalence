package com.zhuyuhang.beyondemc.mixin;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.zhuyuhang.beyondemc.emc.EmcItemKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.zhuyuhang.beyondemc.exchange.InterfaceWithdrawService;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = UnifiedStorage.class, remap = false)
public abstract class UnifiedStorageExtractMixin {

    /**
     * ⚠️ **必须写完整描述符**：{@code UnifiedStorage} 有三个同名重载
     * （`extract(int,long,boolean)`、`extract(IStackKey,long,boolean,boolean)`、
     * `extract(TagKey,long,boolean)`）。只写 {@code method = "extract"} 时 Mixin 会匹配到
     * 3 参数的那个，于是认为 handler 签名不合法并抛出 <b>InvalidInjectionException</b> ——
     * 那是**致命错误**，会直接中断启动。
     *
     * <p>另需记住：{@code require = 0} 只覆盖"注入点找不到"这一种情况，
     * <b>不覆盖 handler 签名错误</b>。所以这里的描述符不能简化。
     */
    private static final String EXTRACT_BY_KEY =
            "extract(Lcom/wintercogs/beyonddimensions/api/storage/key/IStackKey;JZZ)"
                    + "Lcom/wintercogs/beyonddimensions/api/storage/key/KeyAmount;";

    // 直接传递本次调用的模拟标记，嵌套抽取不会继承上一层的扣费状态。
    @WrapMethod(method = EXTRACT_BY_KEY, require = 1)
    private KeyAmount beyondemc$extract(IStackKey<?> key, long amount, boolean simulate, boolean fuzzy,
                                       Operation<KeyAmount> original) {
        if (amount <= 0 || (!(key instanceof ItemStackKey) && !(key instanceof EmcItemKey))) {
            return original.call(key, amount, simulate, fuzzy);
        }
        UnifiedStorage storage = (UnifiedStorage) (Object) this;
        if (key instanceof ItemStackKey item && storage.getNet()!=null) {
            long stock = storage.getStackByKey(key).amount();
            if (stock > 0 && stock < amount) {
                KeyAmount actual = original.call(key,stock,simulate,false);
                if (actual.amount()!=stock || !actual.key().equals(key)) return actual;
                if (!simulate) com.zhuyuhang.beyondemc.materialize.ItemMaterializer.scheduleRefresh(storage.getNet());
                long extra = InterfaceWithdrawService.supplement(storage.getNet(),item,amount-stock,simulate);
                return new KeyAmount(key,stock+extra);
            }
        }
        var decision = InterfaceWithdrawService.beforeExtract(new KeyAmount(key, amount), storage.getNet(), simulate);
        if (decision.direct()) return decision.keyAmount();
        KeyAmount adjusted = decision.keyAmount();
        return original.call(adjusted.key(), adjusted.amount(), simulate, fuzzy && adjusted.key() == key);
    }
}
