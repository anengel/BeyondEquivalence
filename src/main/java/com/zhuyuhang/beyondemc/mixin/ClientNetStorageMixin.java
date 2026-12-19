package com.zhuyuhang.beyondemc.mixin;

import com.wintercogs.beyonddimensions.common.menu.widget.ClientNetStorage;
import com.zhuyuhang.beyondemc.client.VirtualEntryProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Final;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.emc.EmcItemKey;
import com.zhuyuhang.beyondemc.emc.EmcStackKey;
import moze_intel.projecte.api.ItemInfo;
import java.util.Set;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 在 BD 应用存储变更和搜索条件后补齐列表。单纯滚动或排序不需要重新扫描知识表。 */
@Mixin(value = ClientNetStorage.class, remap = false)
public abstract class ClientNetStorageMixin {
    @Shadow @Final private Set<IStackKey<?>> pendingCache;
    @Shadow private boolean mustUpdateAllFromSource;
    @Unique private boolean beyondemc$all;
    @Unique private boolean beyondemc$balance;
    @Unique private final java.util.Map<ItemInfo, VirtualEntryProvider.Match>
            beyondemc$matches = new java.util.LinkedHashMap<>();
    @Unique private final Set<ItemInfo> beyondemc$delta = new java.util.HashSet<>();

    @Inject(method="resolvePendingOrAllUpdate",at=@At("HEAD"),require=1)
    private void beyondemc$capture(boolean amountsOnly, CallbackInfo ci) {
        beyondemc$delta.clear();
        beyondemc$all = mustUpdateAllFromSource;
        beyondemc$balance = pendingCache.contains(EmcStackKey.INSTANCE);
        if (!beyondemc$all) for (var key:pendingCache) {
            if (key instanceof EmcItemKey offer) beyondemc$delta.add(offer.info());
            else if (key instanceof ItemStackKey item) beyondemc$delta.add(ItemInfo.fromStack(item.getReadOnlyStack()));
        }
    }

    @Inject(method="updateViewFromStorage",at=@At("HEAD"),require=1)
    private void beyondemc$filterReset(boolean onlyAmountUpdate,CallbackInfo ci) {
        beyondemc$all=true;
    }

    @Inject(method = "resolvePendingOrAllUpdate", at = @At("RETURN"), require = 1)
    private void beyondemc$updateOffers(boolean onlyAmountUpdate, CallbackInfo ci) {
        VirtualEntryProvider.inject((ClientNetStorage) (Object) this, onlyAmountUpdate, beyondemc$all, beyondemc$delta, beyondemc$balance, beyondemc$matches);
    }
}
