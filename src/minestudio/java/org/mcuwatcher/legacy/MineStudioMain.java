package org.mcuwatcher.legacy;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.Main;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.command.CommandSource;
import net.minecraft.item.Item;
import net.minecraft.block.Block;
import net.minecraft.stats.Stats;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.*;
import net.minecraft.util.registry.Registry;

/**
 * Optional Java 8 entry point for the MCP-based MineStudio 6.13 engine.
 * Runs in the engine JVM. No Fabric loader, mixins or modified game classes.
 * The launcher creates a private working directory for each local instance.
 */
public final class MineStudioMain {
    private static final Gson JSON = new Gson();
    private static final Path REQUEST=Paths.get("watcher-request.json"), STATUS=Paths.get("watcher-state.json");
    private static final Path LOG=Paths.get("watcher-native.jsonl");
    private final AtomicBoolean queued=new AtomicBoolean();
    private volatile boolean active;
    private JsonObject request;
    private String id;
    private String mode;
    private BlockPos pos;
    private Item tool,drop;
    private Block target;
    private int mined,picked,inventory,used,start,lastTick,step;
    private double x,y,z,travel;
    private String[] goals;
    private long startMs;
    private final List<String> completed=new ArrayList<>();

    public static void main(String[] args) throws Exception {
        if (!Boolean.getBoolean("mcuwatcher.malmo.local")) throw new IllegalArgumentException("Use open_native_sim with watcher_jar");
        MineStudioMain bridge = new MineStudioMain();
        Files.write(LOG,("{\"event\":\"engine_loaded\",\"backend\":\"mcprec-6.13\",\"java\":\""+
                System.getProperty("java.version")+"\"}\n").getBytes(StandardCharsets.UTF_8));
        Thread thread=new Thread(bridge::poll,"MCU Watcher - local exam");
        thread.setDaemon(true);
        thread.start();
        Main.main(args);
    }

    private void poll() {
        for (;;) {
            try {
                Thread.sleep(active ? 4 : 15);
                if (queued.get() || (!active && !Files.isRegularFile(REQUEST))) continue;
                Minecraft mc=Minecraft.getInstance();
                if (mc==null) continue;
                IntegratedServer server=mc.getIntegratedServer();
                if (server==null || !queued.compareAndSet(false,true)) continue;
                server.execute(() -> {
                    try {
                        List<ServerPlayerEntity> players=server.getPlayerList().getPlayers();
                        if (players.size()!=1) return;
                        ServerPlayerEntity player=players.get(0);
                        if (Files.isRegularFile(REQUEST)) {
                            String text=new String(Files.readAllBytes(REQUEST), StandardCharsets.UTF_8);
                            Files.delete(REQUEST);
                            begin(server,player,JSON.fromJson(text,JsonObject.class));
                        }
                        int now=server.getTickCounter();
                        if (active && now!=lastTick) inspect(player,now);
                    } catch (Exception error) {
                        active=false;
                        error.printStackTrace();
                        try { emit("failed",error.toString(),null); } catch (Exception ex) {ex.printStackTrace();}
                    } finally { queued.set(false); }
                });
            } catch (Exception e) { queued.set(false); e.printStackTrace(); }
        }
    }

    private void begin(IntegratedServer server, ServerPlayerEntity player, JsonObject input) throws Exception {
        if (active) {
            active=false;
            emit("aborted","new_run",null);
        }
        request=input; completed.clear(); step=0; travel=0;
        id=input.get("id").getAsString(); mode=input.get("mode").getAsString();
        startMs=System.nanoTime(); start=lastTick=server.getTickCounter();
        goals=JSON.fromJson(input.get("goals"),String[].class);
        if (mode.equals("abort")) { emit("aborted","client_reset",null); return; }
        if (!Arrays.asList("harvest","throw","navigate","ignite","drop").contains(mode))
            throw new IllegalArgumentException("Missing native judge for "+mode);
        CommandSource source=player.getCommandSource().withFeedbackDisabled();
        int applied=0;
        for (JsonElement line: input.getAsJsonArray("commands")) {
            String cmd=line.getAsString();
            if (!cmd.matches("(fill|setblock|weather|time|gamerule|clear|tp|kill|replaceitem|summon|effect|gamemode) [^\\r\\n]+"))
                throw new IllegalArgumentException("Unsupported setup command "+cmd);
            int changed=server.getCommandManager().handleCommand(source,cmd);
            if (changed==0 && cmd.matches("(tp|replaceitem|summon) .*"))
                throw new IllegalStateException("Setup failed at "+cmd);
            applied++;
        }
        int[] t=JSON.fromJson(input.get("target"),int[].class);
        pos=new BlockPos(t[0],t[1],t[2]);
        target=Registry.BLOCK.getOrDefault(new ResourceLocation(input.get("block").getAsString()));
        tool=Registry.ITEM.getOrDefault(new ResourceLocation(input.get("tool").getAsString()));
        drop=Registry.ITEM.getOrDefault(new ResourceLocation(input.get("drop").getAsString()));
        if (player.getServerWorld().getBlockState(pos).getBlock()!=target && (mode.equals("harvest") || mode.equals("ignite")))
            throw new IllegalStateException("Incorrect target at "+pos);
        if (!mode.equals("navigate") && count(player,tool)<1) throw new IllegalStateException("No tool");
        for (JsonElement p:input.getAsJsonArray("supports")) {
            int[] xyz=JSON.fromJson(p,int[].class);
            BlockPos place=new BlockPos(xyz[0],xyz[1],xyz[2]);
            if (player.getServerWorld().isAirBlock(place.down()) || !player.getServerWorld().isAirBlock(place)
                    || !player.getServerWorld().isAirBlock(place.up())) throw new IllegalStateException("Blocked trail "+place);
        }
        if (player.getServerWorld().isAirBlock(player.getPosition().down()))
            throw new IllegalStateException("No supporting block under spawn");
        player.setHealth(player.getMaxHealth());
        player.getFoodStats().setFoodLevel(20);
        player.fallDistance=0;
        player.inventory.currentItem=0;
        player.connection.sendPacket(new net.minecraft.network.play.server.SHeldItemChangePacket(0));
        x=player.getPosX(); y=player.getPosY(); z=player.getPosZ();
        mined=player.getStats().getValue(Stats.BLOCK_MINED,target);
        picked=player.getStats().getValue(Stats.ITEM_PICKED_UP,drop);
        inventory=count(player,drop);
        used=player.getStats().getValue(mode.equals("drop")?Stats.ITEM_DROPPED:Stats.ITEM_USED,tool);
        active=true;
        Map<String,Object> state=new LinkedHashMap<>();
        state.put("commands",applied);state.put("position",new double[]{x,y,z});
        state.put("yaw",player.rotationYaw);state.put("pitch",player.rotationPitch);
        state.put("block",Registry.BLOCK.getKey(player.getServerWorld().getBlockState(pos).getBlock()).toString());
        state.put("tool_count",count(player,tool));
        emit("started","",state);
    }

    private int count(ServerPlayerEntity player,Item item) {
        int n=0;
        for(int i=0;i<36;i++) if(player.inventory.getStackInSlot(i).getItem()==item) n+=player.inventory.getStackInSlot(i).getCount();
        return n;
    }

    private void inspect(ServerPlayerEntity p,int now) throws Exception {
        lastTick=now;
        if (now-start>=request.get("timeout").getAsInt() || !p.isAlive()) {
            active=false;emit("failed","timeout_or_death",null);return;
        }
        double dx=p.getPosX()-x, dy=p.getPosY()-y, dz=p.getPosZ()-z;
        double motion=Math.sqrt(dx*dx+dy*dy+dz*dz);
        if (motion<1.25) travel+=motion;
        x=p.getPosX(); y=p.getPosY(); z=p.getPosZ();
        Item held=p.getHeldItemMainhand().getItem();
        Block block=p.getServerWorld().getBlockState(pos).getBlock();
        RayTraceResult ray=p.pick(4.5,1F,false);
        boolean aimed=ray.getType()==RayTraceResult.Type.BLOCK && pos.equals(((BlockRayTraceResult)ray).getPos());
        int broken=p.getStats().getValue(Stats.BLOCK_MINED,target)-mined;
        int collected=p.getStats().getValue(Stats.ITEM_PICKED_UP,drop)-picked;
        int gain=count(p,drop)-inventory;
        int uses=p.getStats().getValue(mode.equals("drop")?Stats.ITEM_DROPPED:Stats.ITEM_USED,tool)-used;
        while(step<goals.length) {
            boolean ok=false;
            if (mode.equals("harvest")) {
                if (step==0) ok=aimed && block==target;
                if (step==1) ok=aimed && held==tool && block==target;
                if (step==2) ok=broken>0 && held==tool && p.getServerWorld().isAirBlock(pos);
                if (step==3) ok=collected>0 && gain>0;
            } else if (mode.equals("navigate")) {
                JsonObject region=request.getAsJsonArray("regions").get(step).getAsJsonObject();
                double[] lo=JSON.fromJson(region.get("lo"),double[].class);
                double[] hi=JSON.fromJson(region.get("hi"),double[].class);
                ok=x>=lo[0] && x<=hi[0] && y>=lo[1] && y<=hi[1] && z>=lo[2] && z<=hi[2]
                        && travel>=region.get("travel").getAsDouble();
            } else if (step==0) ok=held==tool;
            else if (step==1) ok=uses>0;
            else if (mode.equals("ignite")) ok="minecraft:fire".equals(
                        Registry.BLOCK.getKey(p.getServerWorld().getBlockState(pos.up()).getBlock()).toString());
            if (!ok) return;
            Map<String,Object> proof=new LinkedHashMap<>();
            proof.put("position",new double[]{x,y,z}); proof.put("travel",travel);
            proof.put("block",Registry.BLOCK.getKey(block).toString());proof.put("aim",aimed);
            proof.put("mainhand",Registry.ITEM.getKey(held).toString());
            proof.put("mined",broken);proof.put("picked_up",collected);proof.put("count_delta",gain);proof.put("uses",uses);
            completed.add(goals[step++]);emit("split","",proof);
        }
        active=false;
        emit("passed","all_goals_met",null);
    }

    private void emit(String status,String reason,Map<String,Object> state) throws Exception {
        Map<String,Object> event=new LinkedHashMap<>();
        event.put("schema",1); event.put("backend","mcprec-6.13"); event.put("clock","server_tick");
        event.put("task",id); event.put("run",request.get("run").getAsInt());
        event.put("scene",request.get("scene")); event.put("status",active?"running":status);
        event.put("step",step); event.put("completed",completed); event.put("total",goals.length);
        event.put("elapsed_ticks",lastTick-start); event.put("elapsed_ms",(System.nanoTime()-startMs)/1000000);
        event.put("server_tick",lastTick); event.put("event",active?status:"finished");
        if (!reason.isEmpty()) event.put("reason",reason);
        if (state!=null) event.put("proof",state);
        if ("split".equals(status)) event.put("goal",goals[step-1]);
        if (step<goals.length) event.put("next",goals[step]);
        byte[] data=(JSON.toJson(event)+"\n").getBytes(StandardCharsets.UTF_8);
        Files.write(LOG,data,StandardOpenOption.APPEND);
        Path temp=Paths.get("watcher-state.tmp");
        Files.write(temp,data);
        // Windows can briefly hold the destination open while Python reads.
        for (int i=0;;i++) {
            try { Files.move(temp,STATUS,StandardCopyOption.REPLACE_EXISTING); return; }
            catch (AccessDeniedException busy) { if (i>=4) throw busy; Thread.sleep(1); }
        }
    }
}
