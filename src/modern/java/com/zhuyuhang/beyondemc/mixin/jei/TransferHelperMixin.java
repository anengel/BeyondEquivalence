package com.zhuyuhang.beyondemc.mixin.jei;

import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.client.recipe.RecipeFillPlan;
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu;
import com.zhuyuhang.beyondemc.client.ClientKnowledgeCache;
import com.zhuyuhang.beyondemc.emc.EmcStackKey;
import com.zhuyuhang.beyondemc.exchange.*;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import java.util.*;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=RecipeFillPlan.Pool.class,remap=false)
abstract class TransferHelperMixin implements BudgetPool {
    @Shadow @Final private Map<ItemStackKey,Long> totals;
    @Unique private RecipeBudget beyondemc$budget;

    @Inject(method="capture",at=@At("RETURN"),require=1)
    private static void beyondemc$capture(DimensionsNetMenu menu,List<Slot> slots,CallbackInfoReturnable<RecipeFillPlan.Pool> cir) {
        ((BudgetPool)(Object)cir.getReturnValue()).beyondemc$bind(menu.storage.getStackByKey(EmcStackKey.INSTANCE).amount());
    }

    public void beyondemc$bind(long balance) {
        var entry=ClientKnowledgeCache.get();
        if(entry!=null) {
            EmcAvailabilityInjector.noteMixinInvoked();
            beyondemc$budget=new RecipeBudget(totals,balance,entry);
        }
    }

    @Inject(method="matching",at=@At("RETURN"),cancellable=true,require=1)
    private void beyondemc$matches(Collection<Item> items,Predicate<ItemStackKey> matcher,CallbackInfoReturnable<List<ItemStackKey>> cir) {
        var entry=ClientKnowledgeCache.get();
        if(entry==null || beyondemc$budget==null) return;
        var results=new LinkedHashSet<>(cir.getReturnValue());
        for(var item:items) for(var key:entry.variants(item))
            if(beyondemc$budget.price(key)>0 && matcher.test(key)) results.add(key);
        cir.setReturnValue(List.copyOf(results));
    }

    @Inject(method="plan",at=@At("HEAD"),cancellable=true,require=1)
    private void beyondemc$plan(List<RecipeFillPlan.Input> inputs,int count,CallbackInfoReturnable<RecipeFillPlan> cir) {
        if(beyondemc$budget==null || inputs.size()>4096 || count<1) return;
        var plan=beyondemc$budget.plan(inputs.stream().map(in->new RecipeBudget.Input(in.choices(),in.count(),in.catalyst())).toList(),count);
        if(plan!=null) cir.setReturnValue(new RecipeFillPlan(plan.keys(),plan.amounts(),List.of()));
        else cir.setReturnValue(new RecipeFillPlan(Collections.nCopies(inputs.size(),ItemStackKey.EMPTY),
                Collections.nCopies(inputs.size(),0L),java.util.stream.IntStream.range(0,inputs.size())
                .filter(i->inputs.get(i).count()>0).boxed().toList()));
    }
}
