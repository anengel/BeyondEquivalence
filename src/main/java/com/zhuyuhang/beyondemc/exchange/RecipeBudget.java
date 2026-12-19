package com.zhuyuhang.beyondemc.exchange;

import com.wintercogs.beyonddimensions.api.storage.key.*;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.client.ClientKnowledgeCache;
import com.zhuyuhang.beyondemc.emc.*;
import com.zhuyuhang.beyondemc.network.Device;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** 每次规划使用一个只读库存快照。先消耗同组件实物，所有缺口共用同一笔可支配余额。 */
public final class RecipeBudget {
    public record Input(List<ItemStackKey> choices,long count,boolean catalyst) {}
    public record Plan(List<IStackKey<?>> keys,List<Long> amounts,int batches,long cost) {}
    private final Map<ItemStackKey,Long> stock;
    private final long money;
    private final ClientKnowledgeCache.Entry entry;

    public RecipeBudget(Map<ItemStackKey,Long> stock,long balance,ClientKnowledgeCache.Entry entry) {
        this.stock=stock;
        this.entry=entry;
        money=entry!=null && entry.settings.allows(Device.JEI)?Math.max(0,balance-entry.settings.reserve()):0;
    }

    public long price(ItemStackKey key) {
        if(entry==null || money==0) return 0;
        var offer=entry.offer(key);
        return offer!=null && entry.automated(offer.info()) ? offer.price():0;
    }

    public static void add(Map<ItemStackKey,Long> stock,ItemStack stack) {
        if(!stack.isEmpty()) stock.merge(new ItemStackKey(stack),(long)stack.getCount(),NetEmcAccessor::saturatingAdd);
    }

    public Plan plan(List<Input> inputs,int requested) {
        if(inputs.size()>4096 || requested<=0) return null;
        var order=new ArrayList<Integer>();
        int high=requested;
        for(int i=0;i<inputs.size();i++) {
            Input in=inputs.get(i);
            if(in.count==0) continue;
            if(in.count<0 || in.choices.isEmpty()) return null;
            long max=0;
            for(var key:in.choices) max=Math.max(max,key.getVanillaMaxStackSize());
            high=Math.min(high,in.catalyst?1:(int)Math.max(1,max/in.count));
            order.add(i);
        }
        if(order.isEmpty()) return null;
        order.sort(Comparator.comparingInt(i->inputs.get(i).choices.size()));
        int low=1;
        Plan best=null;
        while(low<=high) {
            int batches=low+(high-low)/2;
            var search=new Search(inputs,order,batches);
            if(search.solve()) {
                best=new Plan(search.keys,search.amounts,batches,money-search.left);
                low=batches+1;
            } else high=batches-1;
        }
        return best;
    }

    private final class Search {
        final List<Input> inputs;
        final List<Integer> order;
        final int batches;
        final Map<ItemStackKey,Long> used=new HashMap<>();
        final List<IStackKey<?>> keys=new ArrayList<>();
        final List<Long> amounts=new ArrayList<>();
        long left=money;
        int attempts;
        Search(List<Input> inputs,List<Integer> order,int batches) {
            this.inputs=inputs;
            this.order=order;
            this.batches=batches;
            for(var in:inputs) {
                keys.add(ItemStackKey.EMPTY);
                amounts.add(0L);
            }
        }

        record Choice(ItemStackKey key,long real,long cost) {}
        List<Choice> options(Input in,long count) {
            List<Choice> choices=new ArrayList<>();
            for(var key:in.choices) {
                if(batches>1 && key.getVanillaMaxStackSize()<count) continue;
                long real=Math.min(count,stock.getOrDefault(key,0L)-used.getOrDefault(key,0L));
                long missing=count-real;
                long unit=price(key);
                if(missing>0 && (unit<=0 || missing>left/unit)) continue;
                choices.add(new Choice(key,real,missing*unit));
            }
            choices.sort(Comparator.comparingLong(Choice::cost).thenComparing(Comparator.comparingLong(Choice::real).reversed()));
            return choices;
        }

        boolean solve() {
            // 迭代回溯，避免大工作台耗尽 Java 调用栈。限制替代选择的重复搜索。
            var alternatives=new ArrayList<Iterator<Choice>>();
            var selected=new ArrayList<Choice>();
            int at=0;
            while(at<order.size() && ++attempts<=order.size()+2048) {
                int i=order.get(at);
                var in=inputs.get(i);
                if(in.count>Long.MAX_VALUE/batches) return false;
                long count=in.count*batches;
                if(alternatives.size()==at) alternatives.add(options(in,count).iterator());
                var choices=alternatives.get(at);
                if(choices.hasNext()) {
                    var next=choices.next();
                    selected.add(next);
                    used.merge(next.key,next.real,Long::sum);
                    left-=next.cost;
                    keys.set(i,next.key);
                    amounts.set(i,count);
                    at++;
                } else {
                    alternatives.remove(at);
                    if(at==0) return false;
                    var previous=selected.remove(--at);
                    used.merge(previous.key,-previous.real,Long::sum);
                    left+=previous.cost;
                }
            }
            return at==order.size();
        }
    }
}
