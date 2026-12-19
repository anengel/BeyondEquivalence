package com.zhuyuhang.beyondemc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.network.NetworkData;
import net.minecraft.core.registries.BuiltInRegistries;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(targets="com.wintercogs.beyonddimensions.api.dimensionnet.StorageTransaction",remap=false)
abstract class BallContentsMixin {
    @Shadow @Final private UnifiedStorage storage;
    @Shadow abstract long amountOf(IStackKey<?> key);
    @Shadow private long add(IStackKey<?> key,long amount) { throw new AssertionError(); }

    // 解包子项没有再次经过 UnifiedStorage.insert。用同一事务的库存和日志，
    // 让上游在试算、空间不足和二分重试时自动撤销实物和折算两部分。
    @WrapOperation(method="applyUnits",require=1,at=@At(value="INVOKE",
            target="Lcom/wintercogs/beyonddimensions/api/dimensionnet/StorageTransaction;insert(Lcom/wintercogs/beyonddimensions/api/storage/key/IStackKey;JLcom/wintercogs/beyonddimensions/api/dimensionnet/StorageTransaction$Path;)J"))
    private long beyondemc$contents(@Coerce Object txn,IStackKey<?> key,long count,@Coerce Object path,Operation<Long> original) {
        if (!(key instanceof ItemStackKey item) || storage.getNet()==null) return original.call(txn,key,count,path);
        long target=NetworkData.of(storage.getNet()).keep(BuiltInRegistries.ITEM.getKey(item.getSource()).toString());
        target=com.zhuyuhang.beyondemc.craft.Workshop.retention(storage.getNet(),item,target);
        long held=target<0 ? count : Math.min(count,Math.max(0,target-amountOf(key)));
        if (held==0) return original.call(txn,key,count,path);
        long accepted=add(key,held);
        return accepted<held || count==held ? accepted : held+original.call(txn,key,count-held,path);
    }
}
