package com.zhuyuhang.beyondemc.mixin;

import androidx.compose.runtime.Composer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wintercogs.beyonddimensions.client.ui.base.*;
import com.wintercogs.beyonddimensions.client.ui.storage.StorageScreenKt;
import com.zhuyuhang.beyondemc.client.GuideButton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=StorageScreenKt.class, remap=false)
abstract class NavigationMixin {
    @WrapOperation(method="StorageView$lambda$14$8", require=1, at=@At(value="INVOKE",
            target="Lcom/wintercogs/beyonddimensions/client/ui/base/BdPageHostKt;InjectedTabs(Lcom/wintercogs/beyonddimensions/client/ui/base/BdPageHost;Lcom/wintercogs/beyonddimensions/client/ui/base/BdPageSelection;Landroidx/compose/runtime/Composer;I)V"))
    private static void beyondemc$rail(BdPageHost host, BdPageSelection page, Composer c, int flags, Operation<Void> original) {
        original.call(host,page,c,flags);
        GuideButton.add(c,true);
        GuideButton.add(c,false);
    }
}
