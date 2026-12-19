package com.zhuyuhang.beyondemc.mixedtest;

import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.client.recipe.RecipeFillPlan;
import java.util.*;

final class RecipeCheck {
    // 在客户端启动测试中无本地玩家，使用 Mixin 注入到 Pool.capture 的实际材料列表变换方法。
    @SuppressWarnings("unchecked")
    static boolean accepts(List<KeyAmount> base,ItemStackKey key) throws Exception {
        var method=Arrays.stream(RecipeFillPlan.Pool.class.getDeclaredMethods())
                .filter(m->m.getName().contains("beyondemc$availability")).findFirst().orElseThrow();
        method.setAccessible(true);
        var materials=(List<KeyAmount>)method.invoke(null,base);
        var pool=new RecipeFillPlan.Pool();
        for(var row:materials) if(row.key() instanceof ItemStackKey id) pool.add(id,row.amount());
        var one=new RecipeFillPlan.Input(List.of(key),1,false);
        return pool.plan(List.of(one,one),1).complete();
    }
}
