package com.zhuyuhang.beyondemc.mixin;

import com.wintercogs.beyonddimensions.common.menu.widget.ClientNetStorage;
import com.zhuyuhang.beyondemc.client.VirtualEntryProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 在 BD 应用存储变更和搜索条件后补齐列表。单纯滚动或排序不需要重新扫描知识表。 */
@Mixin(value = ClientNetStorage.class, remap = false)
public abstract class ClientNetStorageMixin {
    @Inject(method = "resolvePendingOrAllUpdate", at = @At("RETURN"), require = 1)
    private void beyondemc$updateOffers(boolean onlyAmountUpdate, CallbackInfo ci) {
        VirtualEntryProvider.inject((ClientNetStorage) (Object) this, onlyAmountUpdate);
    }
}
