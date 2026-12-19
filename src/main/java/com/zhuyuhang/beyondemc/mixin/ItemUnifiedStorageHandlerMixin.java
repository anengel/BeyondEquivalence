package com.zhuyuhang.beyondemc.mixin;

import com.zhuyuhang.beyondemc.network.Device;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.wintercogs.beyonddimensions.api.capability.helper.unordered.ItemUnifiedStorageHandler;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.emc.EmcItemKey;
import com.zhuyuhang.beyondemc.materialize.MaterializeQuote;
import moze_intel.projecte.api.ItemInfo;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 在原有物品槽和预留槽之后追加只读物化槽。按键取料不要求物化。
 * 模拟和实际取出都调用 UnifiedStorage.extract，由同一条路径校验权限、保底和满槽限制。
 */
@Mixin(ItemUnifiedStorageHandler.class)
public abstract class ItemUnifiedStorageHandlerMixin {

    @Shadow
    @Final
    private UnifiedStorage storage;

    // ---------------------------------------------------------------
    // getSlots: 原生值 + 物化区段长度
    // ---------------------------------------------------------------

    /** 在原生返回值之后追加物化区段。原生为 0 时（无 item 桶）也照样追加。 */
    @Inject(method = "getSlots", at = @At("RETURN"), cancellable = true)
    private void beyondemc$appendMaterializedSlots(CallbackInfoReturnable<Integer> cir) {
        int emc = this.beyondemc$emcCount();
        if (emc <= 0) {
            return;
        }
        cir.setReturnValue(cir.getReturnValueI() + emc);
    }

    // ---------------------------------------------------------------
    // getStackInSlot: 仅当外来 slot 落在物化区段内
    // ---------------------------------------------------------------

    @Inject(method = "getStackInSlot", at = @At("RETURN"), cancellable = true)
    private void beyondemc$exposeMaterialized(int slot, CallbackInfoReturnable<ItemStack> cir) {
        if (!cir.getReturnValue().isEmpty()) {
            return; // 原生已有真实库存 → 一律不动
        }
        int raw = this.beyondemc$materializedIndex(slot);
        if (raw < 0) {
            return;
        }
        ItemStack shown = this.beyondemc$materializedDisplay(raw);
        if (!shown.isEmpty()) {
            cir.setReturnValue(shown);
        }
    }

    // ---------------------------------------------------------------
    // extractItem: 模拟报量 / 真抽取导回收费链
    // ---------------------------------------------------------------

    @Inject(method = "extractItem", at = @At("RETURN"), cancellable = true)
    private void beyondemc$extractMaterialized(int slot, int count, boolean sim,
                                              CallbackInfoReturnable<ItemStack> cir) {
        if (!cir.getReturnValue().isEmpty()) {
            return; // 原生已有真实库存 → 一律不动
        }
        int raw = this.beyondemc$materializedIndex(slot);
        if (raw < 0) {
            return;
        }
        ItemStack taken = this.beyondemc$takeMaterialized(raw, count, sim);
        if (!taken.isEmpty()) {
            cir.setReturnValue(taken);
        }
    }

    // ---------------------------------------------------------------
    // 共用的私有逻辑（@Unique：不会与目标类成员冲突）
    // ---------------------------------------------------------------

    /** 物化桶当前的槽位数量。 */
    @Unique
    private int beyondemc$emcCount() {
        try {
            if (this.storage == null) {
                return 0;
            }
            return this.storage.getBucket(EmcItemKey.ID)
                    .map(bucket -> bucket.size())
                    .orElse(0);
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * 把外部 slot 映射到「物化区段内的索引」；不在区段内返回 -1。
     *
     * <p>{@code base} 用 {@code getSlots() - emcCount} 反推 —— 而 {@code getSlots()}
     * 已被本 Mixin 注入（返回值 = 原生 base + emcCount）。这样 {@code base} 的唯一来源
     * 就是 <b>BD 自己的算式</b>，我们不去复制它，BD 改了也不会错位。
     */
    @Unique
    private int beyondemc$materializedIndex(int slot) {
        int emc = this.beyondemc$emcCount();
        if (emc <= 0) {
            return -1;
        }
        int all = ((IItemHandler) (Object) this).getSlots();
        int idx = slot - (all - emc);
        return (idx >= 0 && idx < emc) ? idx : -1;
    }

    /** 物化区段第 {@code raw} 个槽对应的键；不是本模组的键则返回 null。 */
    @Unique
    private EmcItemKey beyondemc$emcKeyAt(int raw) {
        try {
            if (this.storage == null) {
                return null;
            }
            return this.storage.getBucket(EmcItemKey.ID)
                    .map(bucket -> (raw >= 0 && raw < bucket.size()) ? bucket.get(raw) : null)
                    .filter(key -> key instanceof EmcItemKey)
                    .map(key -> (EmcItemKey) key)
                    .orElse(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 某个物化槽的展示栈；不可交付则为空栈。
     *
     * <p><b>数量不按堆叠数夹取</b>（0.3.2 第二轮实测缺陷）：BD 原生的
     * {@code getStackInSlot} 对真实库存返回 {@code clampLongToInt(全量)}——
     * 300 万就报 300 万。这里与之对齐，否则"真实库存"与"物化条目"两条行
     * 对同一个网络会报出不同的数量口径。
     */
    @Unique
    private ItemStack beyondemc$materializedDisplay(int raw) {
        try {
            EmcItemKey key = this.beyondemc$emcKeyAt(raw);
            if (key == null) {
                return ItemStack.EMPTY;
            }
            DimensionsNet net = this.beyondemc$net();
            if (net == null) {
                return ItemStack.EMPTY;
            }
            ItemInfo info = key.info();
            // 与「能不能真取出来」用同一套判据：不可交付就不显示，避免"看得见取不到"的假象
            long amount = MaterializeQuote.externalDeliverable(net, info, Long.MAX_VALUE);
            if (amount <= 0L) {
                return ItemStack.EMPTY;
            }
            return MaterializeQuote.displayStack(info, amount);
        } catch (Throwable t) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * 抽取物化槽。
     *
     * <p>模拟使用网络原生的模拟抽取。
     * <br>真实：导回 {@code UnifiedStorage.extract(ItemStackKey, …)} → 命中扣费铸造链。
     */
    @Unique
    private ItemStack beyondemc$takeMaterialized(int raw, int count, boolean sim) {
        if (count <= 0) {
            return ItemStack.EMPTY;
        }
        try {
            EmcItemKey key = this.beyondemc$emcKeyAt(raw);
            if (key == null) {
                return ItemStack.EMPTY;
            }
            DimensionsNet net = this.beyondemc$net();
            if (net == null) {
                return ItemStack.EMPTY;
            }
            UnifiedStorage unified = net.getUnifiedStorage();
            if (unified == null) {
                return ItemStack.EMPTY;
            }
            ItemInfo info = key.info();

            ItemStack request = info.createStack();
            if (request.isEmpty()) {
                return ItemStack.EMPTY;
            }
            KeyAmount taken = unified.extract(new ItemStackKey(request), count, sim, false);
            if (taken == null || taken.isEmpty()) {
                return ItemStack.EMPTY;
            }
            Object out = taken.toStack();
            return (out instanceof ItemStack is && !is.isEmpty()) ? is : ItemStack.EMPTY;
        } catch (Throwable t) {
            return ItemStack.EMPTY;
        }
    }

    /** 该存储所属的维度网络；取不到就一律不暴露（宁可没有，也不给零扣费的口子）。 */
    @Unique
    private DimensionsNet beyondemc$net() {
        try {
            return this.storage == null ? null : this.storage.getNet();
        } catch (Throwable t) {
            return null;
        }
    }

    @WrapMethod(method="getStackInSlot",require=1)
    private ItemStack beyondemc$show(int slot, Operation<ItemStack> original) {
        try(var scope=Device.PATHWAY.enter()) {
            return original.call(slot);
        }
    }
    @WrapMethod(method="extractItem",require=1)
    private ItemStack beyondemc$withdraw(int slot, int count, boolean simulate, Operation<ItemStack> original) {
        try(var scope=Device.PATHWAY.enter()) {
            return original.call(slot, count, simulate);
        }
    }
}
