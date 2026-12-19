package com.zhuyuhang.beyondemc.craft;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.materialize.*;
import com.zhuyuhang.beyondemc.network.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import java.util.*;

import moze_intel.projecte.api.ItemInfo;

/** 所有计划在服务端只读计算。输出按精确组件匹配，客户端只能建议材料和配方。 */
public final class Plan {
    public static final int LIMIT=65536;
    static final int MAX_NODES=256;
    static final class Complex extends RuntimeException {}
    private static final Map<ItemStackKey,List<RecipeHolder<CraftingRecipe>>> index=new HashMap<>();
    private static RecipeManager manager;

    public static void reset() {
        manager=null;
        index.clear();
    }

    static List<RecipeHolder<CraftingRecipe>> recipes(ServerLevel level,ItemStackKey key) {
        var rm=level.getRecipeManager();
        if (manager!=rm) {
            reset();
            for(var h:rm.getAllRecipesFor(RecipeType.CRAFTING)) {
                var r=h.value();
                if (!(r instanceof ShapedRecipe || r instanceof ShapelessRecipe) || r.isSpecial()
                        || r.getIngredients().size()>9 || r.getIngredients().isEmpty()) continue;
                ItemStack out=r.getResultItem(level.registryAccess());
                if (!out.isEmpty() && out.isItemEnabled(level.enabledFeatures())) index.computeIfAbsent(new ItemStackKey(out),k->new ArrayList<>()).add(h);
            }
            index.values().forEach(list->list.sort(Comparator.comparing(h->h.id().toString())));
            manager=rm;
        }
        return index.getOrDefault(key,List.of());
    }

    public static String id(ItemStackKey k) { return BuiltInRegistries.ITEM.getKey(k.getSource()).toString(); }
    static void add(Map<ItemStackKey,Long> map,ItemStackKey key,long n) {
        if(n==0) return;
        long next=Math.addExact(map.getOrDefault(key,0L),n);
        if(next==0) map.remove(key);
        else map.put(key,next);
    }
    static long take(Map<ItemStackKey,Long> map,ItemStackKey key,long n) {
        long used=Math.min(n,map.getOrDefault(key,0L));
        add(map,key,-used);
        return used;
    }

    record Step(ResourceLocation recipe,List<ItemStackKey> slots,ItemStackKey out,int per,int times) {
        CraftingInput input(CraftingRecipe r) {
            int w=r instanceof ShapedRecipe shaped?shaped.getWidth():Math.min(slots.size(),3);
            var stacks=new ArrayList<ItemStack>();
            for(var k:slots) stacks.add(k.isEmpty()?ItemStack.EMPTY:k.copyStackWithCount(1));
            while(stacks.size()%w!=0) stacks.add(ItemStack.EMPTY);
            return CraftingInput.of(w,stacks.size()/w,stacks);
        }
        List<ItemStack> validate(ServerLevel level,CraftingRecipe r) {
            if(!(r instanceof ShapedRecipe || r instanceof ShapelessRecipe) || r.isSpecial()
                    || r.getIngredients().size()!=slots.size() || !out.getReadOnlyStack().isItemEnabled(level.enabledFeatures())) return null;
            var grid=input(r);
            if(!r.matches(grid,level)) return null;
            var result=r.assemble(grid,level.registryAccess());
            if(result.getCount()!=per || !ItemStack.isSameItemSameComponents(result,out.getReadOnlyStack())) return null;
            return r.getRemainingItems(grid);
        }
    }

    static final class Node {
        String path,recipe="";
        ItemStackKey key;
        long n,stock,extra,bought,missing,cost,made;
        List<String> choices=List.of(),recipes=List.of();
        Node(String path,ItemStackKey key,long n){this.path=path;this.key=key;this.n=n;}
    }
    final List<Node> nodes=new ArrayList<>();
    final List<Step> steps=new ArrayList<>();
    final Map<ItemStackKey,Long> real=new LinkedHashMap<>(),buys=new LinkedHashMap<>(),extra=new HashMap<>();
    long cost;
    boolean complete;
    int max;
    private final Context ctx;
    private final Set<ItemStackKey> chain=new HashSet<>();

    static final class Context {
        final ServerLevel level;
        final DimensionsNet net;
        final CompoundTag pins;
        final long budget;
        final Map<ItemStackKey,Long> prices=new HashMap<>();
        final Map<Ingredient,List<ItemStackKey>> options=new IdentityHashMap<>();
        final Set<ItemStackKey> deferPurchase=new HashSet<>();
        int visits;
        Context(ServerLevel l,DimensionsNet n,CompoundTag pins) {
            level=l; net=n; this.pins=pins;
            budget=Math.max(0,NetEmcAccessor.getEmc(n)-NetworkData.of(n).reserve());
        }
        long price(ItemStackKey k) {
            return prices.computeIfAbsent(k,key->{
                var info=ItemInfo.fromStack(key.getReadOnlyStack());
                if(!ItemStack.isSameItemSameComponents(info.createStack(),key.getReadOnlyStack())) return 0L;
                var p=MaterializeQuote.policy(net,info);
                return p!=null && MaterializeQuote.externalDeliverable(net,info,1)>0?p.unitPrice():0L;
            });
        }
        List<ItemStackKey> options(Ingredient ing) {
            return options.computeIfAbsent(ing,i->{
                Set<ItemStackKey> keys=new LinkedHashSet<>();
                for(var s:i.getItems()) if(!s.isEmpty() && i.test(s)) keys.add(new ItemStackKey(s.copyWithCount(1)));
                return List.copyOf(keys);
            });
        }
    }

    private Plan(Context ctx,ItemStackKey k,int n) {
        this.ctx=ctx;
        complete=need(k,n,"0");
        if(complete) max=n;
    }

    // 首选直接兑换中间件。若因此耗尽其他材料的预算，尝试改用配方制作中间件。
    private static Plan search(Context ctx,ItemStackKey key,int n) {
        Plan first=new Plan(ctx,key,n);
        if(first.complete || first.buys.isEmpty())return first;
        try {
            for(var purchased:first.buys.keySet()){
                if(recipes(ctx.level,purchased).isEmpty())continue;
                ctx.deferPurchase.add(purchased);
                var alternate=new Plan(ctx,key,n);
                if(alternate.complete)return alternate;
                if(ctx.deferPurchase.size()>=8)break;
            }
            return first;
        } finally {ctx.deferPurchase.clear();}
    }

    /** 在请求范围内找最大完整数量。所有分支、二分探测共用搜索上限。 */
    static Plan calculate(ServerLevel level,DimensionsNet net,ItemStackKey k,int n,CompoundTag pins,Device device,boolean findMax) {
        if(n<1 || n>LIMIT) throw new IllegalArgumentException("数量超限");
        try(var scope=device.enter()) {
            var ctx=new Context(level,net,pins);
            var plan=search(ctx,k,n);
            if(!plan.complete && findMax && !plan.nodes.getFirst().recipe.isEmpty()) {
                int lo=1,hi=n-1;
                while(lo<=hi) {
                    int mid=(lo+hi)>>>1;
                    if(search(ctx,k,mid).complete){plan.max=mid;lo=mid+1;}
                    else hi=mid-1;
                }
            }
            return plan;
        }
    }

    long available(ItemStackKey k) {
        return ctx.net.getUnifiedStorage().getStackByKey(k).amount()-real.getOrDefault(k,0L);
    }

    // 只在有备选分支时拷贝，回退会同时恢复实物、预算、余料和步骤。
    private final class Mark {
        final int a=nodes.size(),b=steps.size();
        final long spent=cost;
        final Map<ItemStackKey,Long> r=new LinkedHashMap<>(real),p=new LinkedHashMap<>(buys),e=new HashMap<>(extra);
        void restore(){
            nodes.subList(a,nodes.size()).clear(); steps.subList(b,steps.size()).clear();
            cost=spent; real.clear();real.putAll(r); buys.clear();buys.putAll(p);extra.clear();extra.putAll(e);
        }
    }

    private long onHand(ItemStackKey k){return NetEmcAccessor.saturatingAdd(available(k),extra.getOrDefault(k,0L));}

    /** 按相同网格连续执行的次数编码。切换材料才分段，不为每件成品分配对象。 */
    private static final class Grids {
        final TreeMap<Integer,List<ItemStackKey>> runs=new TreeMap<>();
        final int times;
        Grids(int times,int slots){
            this.times=times;
            runs.put(0,new ArrayList<>(Collections.nCopies(slots,ItemStackKey.EMPTY)));
        }
        boolean assigned(int i){return !runs.firstEntry().getValue().get(i).isEmpty();}
        void split(int at){
            if(at<times && !runs.containsKey(at)) runs.put(at,new ArrayList<>(runs.floorEntry(at).getValue()));
        }
        void fill(List<Integer> slots,long from,long n,ItemStackKey k){
            while(n>0){
                int slot=slots.get((int)(from/times));
                int start=(int)(from%times);
                int count=(int)Math.min(n,times-start);
                split(start);split(start+count);
                for(var grid:runs.subMap(start,start+count).values())grid.set(slot,k);
                from+=count;n-=count;
            }
        }
    }

    private boolean need(ItemStackKey k,long n,String path) {
        if(++ctx.visits>16000 || nodes.size()>=MAX_NODES || chain.size()>=24 || n>1000000) throw new Complex();
        var node=new Node(path,k,n);
        nodes.add(node);
        boolean root=path.equals("0");
        String pin=ctx.pins.getString("r"+path);
        var alternatives=recipes(ctx.level,k);
        node.recipes=alternatives.stream().map(h->h.id().toString()).toList();
        if(chain.contains(k)) {node.missing=n;return false;}
        if(!root) {
            node.extra=take(extra,k,n);
            n-=node.extra;
            node.stock=Math.min(available(k),n);
            add(real,k,node.stock);
            n-=node.stock;
            if(n==0) return true;
        }
        chain.add(k);
        try {
            long price=root || !pin.isEmpty() || ctx.deferPurchase.contains(k)?0:ctx.price(k);
            long buy=price>0?Math.min(n,(ctx.budget-cost)/price):0;
            if(buy>0) {
                node.bought=buy;
                node.cost=price*buy;
                cost+=node.cost;
                add(buys,k,buy);
                n-=buy;
                if(n==0) return true;
            }
            var candidates=alternatives.stream().filter(h->pin.isEmpty() || pin.equals(h.id().toString()))
                    .filter(h->h.value().getIngredients().stream().noneMatch(ing->!ing.isEmpty()
                            && ctx.options(ing).stream().allMatch(chain::contains))).toList();
            if(candidates.isEmpty()) {node.missing=n;return false;}
            Mark start=candidates.size()>1?new Mark():null;
            for(int j=0;j<candidates.size();j++) {
                if(j>0) start.restore();
                var holder=candidates.get(j);
                var r=holder.value();
                node.recipe=holder.id().toString();
                int per=r.getResultItem(ctx.level.registryAccess()).getCount();
                int times=(int)((n+per-1)/per);
                var grids=new Grids(times,r.getIngredients().size());
                boolean ok=true;
                for(int i=0;i<r.getIngredients().size();i++) {
                    var ing=r.getIngredients().get(i);
                    if(ing.isEmpty() || grids.assigned(i))continue;
                    String child=path+"."+i;
                    var all=ctx.options(ing);
                    // 合并相同材料的槽位。锁定时对这一组统一生效。
                    var slots=new ArrayList<Integer>();
                    for(int q=i;q<r.getIngredients().size();q++){
                        var next=r.getIngredients().get(q);
                        if(!next.isEmpty() && ctx.options(next).equals(all))slots.add(q);
                    }
                    String selected=ctx.pins.getString("i"+child);
                    String recipe=ctx.pins.getString("r"+child);
                    var keys=new ArrayList<ItemStackKey>();
                    for(var choice:all) {
                        if(chain.contains(choice) || !selected.isEmpty() && !selected.equals(id(choice)))continue;
                        if(!recipe.isEmpty() && recipes(ctx.level,choice).stream().noneMatch(h->recipe.equals(h.id().toString())))continue;
                        keys.add(choice);
                    }
                    if(keys.isEmpty()){ok=false;node.missing=n;break;}
                    long demand=(long)times*slots.size();
                    keys.sort(Comparator.comparingLong((ItemStackKey key)->Math.min(demand,onHand(key))).reversed()
                            .thenComparingLong(key->ctx.price(key)>0?ctx.price(key):Long.MAX_VALUE));
                    long left=demand;
                    int part=0;
                    // 先耗尽各变体实物，跨批次切换网格，避免把可混用的木板误报为缺料。
                    if(keys.size()>1 && onHand(keys.getFirst())<left){
                        for(var key:keys){
                            long used=Math.min(left,onHand(key));
                            if(used==0)break;
                            if(used==left){keys=new ArrayList<>(List.of(key));break;}
                            if(!need(key,used,child+"~"+(++part)))throw new IllegalStateException();
                            grids.fill(slots,demand-left,used,key);
                            left-=used;
                        }
                    }
                    int at=nodes.size();
                    var mark=keys.size()>1?new Mark():null;
                    boolean found=false;
                    ItemStackKey chosen=keys.getFirst();
                    for(int t=0;t<keys.size();t++) {
                        if(t>0) mark.restore();
                        chosen=keys.get(t);
                        if(need(chosen,left,child)){found=true;break;}
                    }
                    nodes.get(at).choices=all.stream().map(Plan::id).distinct().toList();
                    grids.fill(slots,demand-left,left,chosen);
                    ok &= found;
                }
                if(!ok) continue;
                var additions=new ArrayList<Step>();
                for(var entry:grids.runs.entrySet()){
                    int startAt=entry.getKey();
                    var end=grids.runs.higherKey(startAt);
                    int repetitions=(end==null?times:end)-startAt;
                    var step=new Step(holder.id(),entry.getValue(),k,per,repetitions);
                    var remains=step.validate(ctx.level,r);
                    if(remains==null){node.missing=n;ok=false;break;}
                    for(var stack:remains) if(!stack.isEmpty()) add(extra,new ItemStackKey(stack),(long)stack.getCount()*repetitions);
                    additions.add(step);
                }
                if(!ok)continue;
                node.missing=0;
                node.made=(long)times*per;
                if(!root) add(extra,k,node.made-n);
                steps.addAll(additions);
                return true;
            }
            return false;
        } finally {chain.remove(k);}
    }

    long price(ItemStackKey k) { return ctx.prices.getOrDefault(k,0L); }
}
