package com.zhuyuhang.beyondemc.craft;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import com.zhuyuhang.beyondemc.network.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import java.util.*;

import com.zhuyuhang.beyondemc.config.BeyondEmcConfig;
import com.zhuyuhang.beyondemc.exchange.ExchangeService;
import net.minecraft.world.level.saveddata.SavedData;
import static com.zhuyuhang.beyondemc.craft.Batch.*;

/** 一个网络一个任务表。长期补货自身就是唯一的补货订单。 */
public final class Workshop {
    static final String KEY="beyondemc:crafting";
    private static final Map<DimensionsNet,Workshop> data=new WeakHashMap<>();
    private static final Set<Integer> active=new LinkedHashSet<>();
    private static boolean boot;
    final List<Job> jobs=new ArrayList<>();

    private static final class Index extends SavedData {
        int[] ids={};
        static Index read(CompoundTag tag,HolderLookup.Provider access) {
            var i=new Index();
            i.ids=tag.getIntArray("networks");
            return i;
        }
        @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider access) {
            tag.putIntArray("networks",ids);
            return tag;
        }
    }

    public static void reset() {
        active.clear();data.clear();boot=false;Plan.reset();
    }
    public static Workshop of(DimensionsNet net) { return data.computeIfAbsent(net,n->new Workshop()); }
    static void wake(DimensionsNet net) {
        net.setDirty();
        if(net.getId()>=0) active.add(net.getId());
    }
    public static void tick(MinecraftServer server) {
        var idx=server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Index::new,Index::read),"beyondemc_workshops");
        if(!boot) {
            for(int id:idx.ids) active.add(id);
            boot=true;
        }
        for(int id:List.copyOf(active)) {
            var net=DimensionsNet.getNetFromId(id);
            if(net==null || of(net).jobs.isEmpty()) {active.remove(id);continue;}
            of(net).process(net,server);
        }
        if(idx.ids.length!=active.size() || !Arrays.stream(idx.ids).allMatch(active::contains)) {
            idx.ids=active.stream().mapToInt(i->i).toArray();
            idx.setDirty();
        }
    }

    static final class Job {
        UUID id=UUID.randomUUID(),owner;
        ItemStackKey target;
        CompoundTag pins;
        int amount,low,retry;
        boolean bag,paused,refill;
        Batch batch;
        String status="排队中";
        boolean auto(){return low>0;}
        Device device(){return auto()?Device.SUPPLY:Device.CRAFT;}
        boolean ending(){return batch!=null && batch.steps.isEmpty();}
        Job(UUID owner,ItemStackKey target,int amount,int low,CompoundTag pins,boolean bag) {
            this.target=target; this.owner=owner; this.amount=amount;this.low=low;this.pins=pins.copy();this.bag=bag;
        }
        CompoundTag summary(HolderLookup.Provider access) {
            var tag=new CompoundTag();
            tag.putUUID("id",id);tag.putUUID("owner",owner);
            tag.put("item",stack(access,target));tag.putInt("n",amount);
            tag.putInt("low",low);tag.putBoolean("bag",bag);tag.putBoolean("paused",paused);
            tag.putString("status",paused?"已暂停":status);
            if(batch!=null){
                tag.putInt("done",batch.done);tag.putInt("total",batch.total);tag.putLong("reserved",batch.escrow);
            }
            return tag;
        }
    }

    public static long retention(DimensionsNet net,ItemStackKey item,long keep) {
        if(keep<0 || net==null) return keep;
        var w=data.get(net);
        if(w!=null) for(var job:w.jobs) if(job.auto() && !job.paused && job.target.equals(item))
            keep=Math.max(keep,job.amount);
        return keep;
    }

    public static String stationSupply(DimensionsNet net,UUID owner,ItemStackKey target,int amount,int low) {
        var w=of(net);
        for(var job:w.jobs)if(job.auto() && job.target.equals(target))
            return "已有常备 "+job.low+" → "+job.amount+"，请在合成队列修改";
        if(amount==0)return "尚未设置常备";
        if(amount<1 || amount>Plan.LIMIT || low<1 || low>amount)throw new IllegalArgumentException("常备数量或触发线无效");
        w.order(net,owner,target,amount,low,new CompoundTag(),false);
        return "已设置常备 "+low+" → "+amount;
    }

    public static boolean canSupply(net.minecraft.server.level.ServerLevel level,ItemStackKey target) {
        return !Plan.recipes(level,target).isEmpty();
    }

    void order(DimensionsNet net,UUID who,ItemStackKey target,int n,int low,CompoundTag pins,boolean bag) {
        if(low>0) {
            for(var job:jobs) if(job.auto() && job.target.equals(target)) {
                job.amount=n;job.low=low;job.pins=pins.copy();job.paused=false;job.retry=0;job.refill=false;
                wake(net);return;
            }
        }
        if(jobs.size()>=128) throw new IllegalArgumentException("网络任务已满");
        jobs.add(new Job(who,target,n,low,pins,bag && low==0));
        wake(net);
    }

    void cancel(Job job) {
        if(job.batch==null) jobs.remove(job);
        else {
            job.low=0;job.bag=false;job.paused=false;job.retry=0;
            job.batch.cancel();job.status="退还材料";
        }
    }

    private boolean start(Job job,DimensionsNet net,MinecraftServer server) {
        int count=job.amount;
        if(job.auto()) {
            long ready=net.getUnifiedStorage().getStackByKey(job.target).amount();
            for(var other:jobs) if(other!=job && !other.bag && other.target.equals(job.target)
                    && (other.batch==null || !other.batch.cancelled)) ready=NetEmcAccessor.saturatingAdd(ready,other.amount);
            boolean filling=job.refill;
            if(ready>=job.amount) job.refill=false;
            if(ready<job.low) job.refill=true;
            if(job.refill!=filling) net.setDirty();
            if(!job.refill) {job.status="库存充足";return false;}
            count-=(int)ready;
        }
        var plan=Plan.calculate(server.overworld(),net,job.target,count,job.pins,job.device(),job.auto());
        if(!plan.complete && job.auto() && plan.max>0)
            plan=Plan.calculate(server.overworld(),net,job.target,plan.max,job.pins,job.device(),false);
        if(!plan.complete) {
            job.status=plan.nodes.stream().filter(n->n.missing>0).findFirst()
                    .map(n->"缺 "+Plan.id(n.key)+" ×"+n.missing).orElse("等待材料");
            return false;
        }
        job.batch=new Batch();
        net.setDirty();
        if(!job.batch.reserve(net,plan)) {
            job.batch.cancel();
            job.status="预留失败，退回材料";
        } else job.status="制作中";
        return true;
    }

    void process(DimensionsNet net,MinecraftServer server) {
        int now=server.getTickCount();
        int remaining=BeyondEmcConfig.craftRate();
        // 每刻限制新的规划次数，缺料任务轮转，已开工任务不用重新规划。
        var ordered=new ArrayList<>(jobs);
        ordered.sort(Comparator.comparing(Job::auto));
        int attempts=0;
        for(var job:ordered) {
            if(job.paused || job.retry>now) continue;
            try {
                if(job.batch==null) {
                    if(remaining<=0 || attempts++>=3) continue;
                    if(!start(job,net,server)) {
                        // 每刻尝试三个任务。满队列也给后排任务留出检查机会。
                        job.retry=now+Math.max(20,(ordered.size()+2)/3);
                        continue;
                    }
                }
                var batch=job.batch;
                if(!job.ending() && batch.escrow>0 && (!NetworkData.of(net).allows(job.device())
                        || !BeyondEmcConfig.allowInterfaceWithdraw())) {
                    job.status="等待兑换权限";continue;
                }
                while(!job.ending() && remaining>0) {
                    remaining--;
                    net.setDirty();
                    if(!batch.execute(server.overworld(),net,job.device())) {
                        batch.cancel();job.status="配方已变，退回材料";break;
                    }
                    job.status="制作中";
                }
                if(!job.ending()) continue;
                net.setDirty();
                var player=job.bag?server.getPlayerList().getPlayer(job.owner):null;
                if(player!=null && !ExchangeService.canAccess(player,net)) player=null;
                if(!batch.flush(net,job.target,player)) {
                    job.status="等待入库";job.retry=now+20;continue;
                }
                if(!job.auto()) jobs.remove(job);
                else {
                    if(net.getUnifiedStorage().getStackByKey(job.target).amount()>=job.amount) job.refill=false;
                    job.batch=null;
                    job.status=batch.cancelled?"配方变化，等待重试":"检查库存";
                    job.retry=now+(batch.cancelled?100:1);
                }
            } catch(Plan.Complex e) {
                job.status="配方过于复杂";job.retry=now+200;
            } catch(RuntimeException e) {
                job.paused=true;
                net.setDirty();
                BeyondEmc.LOGGER.error("合成任务 {} 已暂停",job.id,e);
            }
        }
    }

    public static void save(DimensionsNet net,CompoundTag tag,HolderLookup.Provider access) {
        var w=data.get(net);
        if(w==null || w.jobs.isEmpty()) {tag.remove(KEY);return;}
        var list=new ListTag();
        for(var job:w.jobs) {
            var t=job.summary(access);
            t.put("pins",job.pins.copy());
            t.putBoolean("refill",job.refill);
            t.putString("status",job.status);
            if(job.batch!=null)t.put("batch",job.batch.save(access));
            list.add(t);
        }
        tag.put(KEY,list);
    }

    public static void load(DimensionsNet net,CompoundTag tag,HolderLookup.Provider access) {
        if(!tag.contains(KEY))return;
        var w=of(net);
        for(var row:tag.getList(KEY,10)) {
            var t=(CompoundTag)row;
            var job=new Job(t.getUUID("owner"),key(access,t.getCompound("item")),t.getInt("n"),
                    t.getInt("low"),t.getCompound("pins"),t.getBoolean("bag"));
            job.status=t.getString("status");
            job.id=t.getUUID("id");job.paused=t.getBoolean("paused");
            job.refill=t.getBoolean("refill");
            if(t.contains("batch")) job.batch=Batch.read(access,t.getCompound("batch"));
            if(job.target.isEmpty()) {if(job.batch==null) continue;job.batch.cancel();job.low=0;job.paused=false;}
            w.jobs.add(job);
        }
        if(!w.jobs.isEmpty() && net.getId()>=0) active.add(net.getId());
    }

    public static void merge(DimensionsNet target,DimensionsNet source) {
        if(target==source) return;
        var old=data.remove(source);
        if(old==null)return;
        var w=of(target);
        for(var job:old.jobs) {
            if(w.jobs.stream().anyMatch(j->j.id.equals(job.id)))continue;
            if(job.auto() && w.jobs.stream().anyMatch(j->j.auto() && j.target.equals(job.target))) {
                if(job.batch==null) continue;
                job.low=0;
            }
            w.jobs.add(job);
        }
        wake(target);
    }
}
