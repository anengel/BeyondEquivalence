package com.zhuyuhang.beyondemc;

public final class DimensionHooks {
    public static final boolean MODERN = false;

    public static String formatCount(long count) {
        return com.wintercogs.beyonddimensions.util.StringFormat.formatCount(count);
    }

    public static void cycleEmitter(net.minecraft.server.level.ServerPlayer player,int menuId) {
    }

    static void register() {
        // 旧版的 beforeInsert 不区分模拟，改由 LegacyDepositMixin 拦截。
    }
}
