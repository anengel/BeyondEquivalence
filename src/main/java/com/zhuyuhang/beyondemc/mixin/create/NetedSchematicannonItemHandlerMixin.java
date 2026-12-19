package com.zhuyuhang.beyondemc.mixin.create;

import com.zhuyuhang.beyondemc.network.Device;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.zhuyuhang.beyondemc.exchange.CanonicalExchange;
import com.zhuyuhang.beyondemc.materialize.MaterializeQuote;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * 保留蓝图接口原有清单槽位和抽取流程。显示每种材料的实物加可兑换量，
 * 不限制为一组，也不为多个清单条目预先锁定同一笔余额。
 */
@Mixin(targets = "com.wintercogs.beyonddimensions.integration.module.create.block.entity."
        + "SchematicannonPathWayBlockEntity$NetedSchematicannonItemHandler")
public abstract class NetedSchematicannonItemHandlerMixin {

    /** BD 的槽位快照（大炮 checklist 需要的 ItemStack 列表，末尾附一份火药）。 */
    @Shadow
    private List<ItemStack> stacksSnapshot;

    /** 该「蓝图接口」所连的维度网络。 */
    @Shadow
    private DimensionsNet net;

    /**
     * 清单显示单项可供数量。
     *
     * <p>Create 的 {@code updateChecklist} 会用 {@code getStackInSlot(i)} 把物品收进
     * 「已收集（gathered）」表用于界面显示。不补这一处，玩家会看到大炮认为
     * "有料可抽"但「已收集」却一直是 0。
     */
    @Inject(method = "getStackInSlot", at = @At("RETURN"), cancellable = true)
    private void beyondemc$exposeMaterializedStack(int slot, CallbackInfoReturnable<ItemStack> cir) {
        ItemStack exposed = beyondemc$materializedStack(slot);
        if (!exposed.isEmpty()) cir.setReturnValue(exposed);
    }

    // 两版原生 extractItem 均调用 UnifiedStorage.extract；保留其实际模拟结果。
    @Unique
    private ItemStack beyondemc$materializedStack(int slot) {
        try {
            if (this.net == null || this.stacksSnapshot == null) {
                return ItemStack.EMPTY;
            }
            if (slot < 0 || slot >= this.stacksSnapshot.size()) {
                return ItemStack.EMPTY;
            }
            ItemStack snap = this.stacksSnapshot.get(slot);
            if (snap == null || snap.isEmpty()) {
                return ItemStack.EMPTY;
            }
            CanonicalExchange.Resolved resolved = CanonicalExchange.resolve(snap);
            if (resolved == null) {
                return ItemStack.EMPTY;
            }
            if (!ItemStack.isSameItemSameComponents(snap,resolved.stack())) return ItemStack.EMPTY;
            long amount = MaterializeQuote.externalDeliverable(this.net, resolved.info(), Long.MAX_VALUE);
            long real=this.net.getUnifiedStorage().getStackByKey(
                    new com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey(snap)).amount();
            amount=com.zhuyuhang.beyondemc.emc.NetEmcAccessor.saturatingAdd(real,amount);
            if (amount <= 0L) {
                return ItemStack.EMPTY;
            }
            return MaterializeQuote.displayStack(resolved.info(), amount);
        } catch (Throwable t) {
            return ItemStack.EMPTY;
        }
    }

    @WrapMethod(method="getStackInSlot",require=1)
    private ItemStack beyondemc$show(int slot, Operation<ItemStack> original) {
        try(var scope=Device.CANNON.enter()) {
            return original.call(slot);
        }
    }
    @WrapMethod(method="extractItem",require=1)
    private ItemStack beyondemc$withdraw(int slot, int count, boolean simulate, Operation<ItemStack> original) {
        try(var scope=Device.CANNON.enter()) {
            return original.call(slot, count, simulate);
        }
    }
}
