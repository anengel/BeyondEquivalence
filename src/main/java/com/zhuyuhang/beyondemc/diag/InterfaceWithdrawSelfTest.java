package com.zhuyuhang.beyondemc.diag;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.config.BeyondEmcConfig;
import com.zhuyuhang.beyondemc.emc.EmcItemKey;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import moze_intel.projecte.api.ItemInfo;
import com.zhuyuhang.beyondemc.core.MintingGuard;
import com.zhuyuhang.beyondemc.exchange.CanonicalExchange;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** 抽取模拟、实际交付与物品身份的隔离检查。 */
public final class InterfaceWithdrawSelfTest {

    private InterfaceWithdrawSelfTest() {
    }

    public static List<String> run() {
        List<String> out = new ArrayList<>();
        int ok = 0;

        // ---- 1. MintingGuard：嵌套语义正确，退出后复位 ----
        try {
            boolean before = MintingGuard.isMinting();
            MintingGuard.enter();
            boolean outer = MintingGuard.isMinting();
            MintingGuard.enter();
            MintingGuard.exit();
            boolean stillInside = MintingGuard.isMinting();
            MintingGuard.exit();
            boolean after = MintingGuard.isMinting();

            if (!before && outer && stillInside && !after) {
                out.add("OK   铸造守卫：进入前=false → 外层=true → 内层退出后仍=true → 全部退出=false"
                        + "（保证接口兑换铸造的物品不会被存入折算钩子变回 EMC）");
                ok++;
            } else {
                out.add("FAIL 铸造守卫：before=" + before + " outer=" + outer
                        + " stillInside=" + stillInside + " after=" + after);
            }
        } catch (Throwable t) {
            out.add("FAIL 铸造守卫：" + t);
        }

        try {
            UnifiedStorage storage = new DimensionsNet(true).getUnifiedStorage();
            ItemStackKey key = new ItemStackKey(new ItemStack(Items.DIAMOND));
            MintingGuard.enter();
            try {
                storage.insert(key, 2, false);
            } finally {
                MintingGuard.exit();
            }
            if (storage.extract(key, 1, true, false).amount() == 1 && storage.getStackByKey(key).amount() == 2
                    && storage.extract(key, 1, false, false).amount() == 1 && storage.getStackByKey(key).amount() == 1) {
                out.add("OK   模拟抽取不改真实库存，实际抽取只扣一次");
                ok++;
            } else out.add("FAIL 真实库存的模拟与实际抽取不一致");

            var diamond = ItemInfo.fromItem(Items.DIAMOND);
            var net = new DimensionsNet(true);
            var entry = new EmcItemKey(diamond);
            ItemMaterializer.applyWant(net, java.util.Map.of(diamond, 2L));
            var preview = net.getUnifiedStorage().extract(entry, 1, true, false);
            var taken = net.getUnifiedStorage().extract(entry, 1, false, false);
            if (preview.amount() == 0
                    && taken.amount() == 0 && net.getUnifiedStorage().getStackByKey(entry).amount() == 2) {
                out.add("OK   物化条目模拟查询不改库存，余额为零时禁止实际交付");
                ok++;
            } else out.add("FAIL 物化条目抽取护栏");
        } catch (Throwable t) {
            out.add("FAIL 抽取路径：" + t);
        }

        // ---- 4. 配置默认值 ----
        try {
            boolean allowed = BeyondEmcConfig.allowInterfaceWithdraw();
            if (allowed) {
                out.add("OK   配置：allowInterfaceWithdraw=true（网络接口可兑换）。"
                        + "注意接口必须显式配置过滤器才会抽取，故不存在\"把网络抽干\"的隐患");
                ok++;
            } else {
                out.add("FAIL 配置：allowInterfaceWithdraw 默认应为 true（本次用户需求）");
            }
        } catch (Throwable t) {
            out.add("FAIL 配置 allowInterfaceWithdraw：" + t);
        }

        // ---- 5. ★ 刷物品漏洞的核心不变式：绝不铸造"带组件的请求对象" ----
        // 漏洞回顾：判定"已学习/价格"用的是归一化身份（附魔剑 → 普通剑），
        // 而最初铸造的是原始请求对象（附魔剑）→ 按普通剑的价拿到附魔剑。
        // 现在的契约：铸造对象必须由归一化身份重建，绝不等于带组件的请求对象。
        try {
            ItemStack plain = new ItemStack(Items.DIAMOND_SWORD);
            ItemStack named = new ItemStack(Items.DIAMOND_SWORD);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("测试之剑"));

            CanonicalExchange.Resolved plainResolved = CanonicalExchange.resolve(plain);
            CanonicalExchange.Resolved namedResolved = CanonicalExchange.resolve(named);

            ItemStackKey plainKey = new ItemStackKey(plain);
            ItemStackKey namedKey = new ItemStackKey(named);

            // 5a. 普通物品仍能正常兑换（不能因为修漏洞把正常路径也拒了）
            boolean plainOk = plainResolved != null
                    && new ItemStackKey(plainResolved.stack()).equals(plainKey);

            // 5b. 带组件的物品绝不能被铸造出来：要么解析失败，要么重建出的堆叠与请求对象不同
            boolean namedBlocked = namedResolved == null
                    || !new ItemStackKey(namedResolved.stack()).equals(namedKey);

            if (plainOk && namedBlocked) {
                out.add("OK   身份一致性：普通钻石剑可正常归一化兑换；"
                        + "改名/带组件物品【绝不会】被铸造出来"
                        + (namedResolved == null ? "（归一化直接失败）"
                                                 : "（归一化身份=" + namedResolved.info() + "，与请求对象不同）"));
                ok++;
            } else if (!plainOk) {
                out.add("FAIL 身份一致性：普通物品也无法归一化（plainResolved=" + plainResolved
                        + "）→ 正常兑换会被误拒");
            } else {
                out.add("FAIL 身份一致性：带组件的请求对象竟然能被原样铸造 → **存在刷物品漏洞**"
                        + "（namedResolved=" + namedResolved.info() + "）");
            }
        } catch (Throwable t) {
            out.add("FAIL 身份一致性：" + t);
        }

        // ---- 6. 买不起时必须拒绝而不是交半份 ----
        // （无法无头覆盖：需要 EMC 表就绪才能得到真实价格。留作实机验证项，此处只声明契约）
        out.add("SKIP 接口兑换的完整链路（扣费 + 铸造 + 取出）需要 EMC 表就绪，"
                + "须在游戏内用网络接口验证");

        out.add("---- 网络接口兑换自检结果：" + ok + "/5 项通过 ----");
        return out;
    }
}
