package org.mcuwatcher.scenes;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.stream.IntStream;

/** Same compiler for the live mod and the offline benchmark pack. No world reads or Python dependencies. */
public final class SceneGenerator {
    static final Gson JSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    public static final String VERSION = "scenes-2";
    public static final String WIDE_VERSION = "scenes-2-wide";
    static final List<String> THEMES = List.of("pasture","grove","quarry","gallery","riverbank",
            "outpost","badlands","mineshaft","ruins","ridge");
    public static final Set<String> CORNERS = Set.of("mine_diamond_ore","mine_iron_ore","cut_stone","throw_a_snowball",
            "drop_an_item","collect_dirt","find_melon","make_fire_with_flint_and_steel");
    static final Set<String> GUIDED = Set.of("explore_chest","explore_map","explore_the_treasure","find_bedrock",
            "find_blue_bed","find_lava","find_item_frame","find_forest","find_village");
    static final Set<String> TRACK = Set.of("explore_run","explore_climb","explore_boat");
    static final Set<String> ROCK = Set.of("mine_diamond_ore","mine_iron_ore","mine_obsidian","cut_stone");
    static final Set<String> FREE = Set.of("throw_a_snowball","drop_an_item","drink_harming_potion","craft_the_crafting_table","look_at_the_sky");
    static final Set<String> DRY = Set.of("make_fire_with_flint_and_steel","build_nether_portal","build_snow_golem",
            "combat_enderman","sleep_in_bed","find_diamond","find_bedrock");
    static final Set<String> SHOWER = Set.of("smelt_beef","smelt_iron_ingot","brew_potion_of_fire_resistance","build_a_house",
            "build_a_library","build_a_maze","build_a_garden","plant_wheats","mine_obsidian","explore_boat","find_forest","explore_the_treasure");
    private static final Map<String,JsonObject> SOURCE = load();
    public static final Set<String> EXPLORATION = SOURCE.keySet().stream()
            .filter(k->"explore".equals(SOURCE.get(k).get("family").getAsString()))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    public enum Mode {
        STANDARD, CORNER, WIDE;
        public Set<String> supported() {
            return switch(this) {case WIDE -> EXPLORATION; case CORNER -> CORNERS; default -> ids();};
        }
        public static Mode of(JsonObject scene) {
            if (Arena.of(scene)==Arena.WIDE) return WIDE;
            return scene.has("corner") && scene.get("corner").getAsBoolean() ? CORNER : STANDARD;
        }
    }
    private static Map<String,JsonObject> load() {
        var result = new LinkedHashMap<String,JsonObject>();
        try (var file = SceneGenerator.class.getResourceAsStream("/microeval/watcher_catalog.json")) {
            if (file == null) throw new IllegalStateException("Missing task catalog");
            var root = JsonParser.parseReader(new InputStreamReader(file, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var elem : root.getAsJsonArray("tasks")) {
                var obj = elem.getAsJsonObject();
                result.put(obj.get("id").getAsString(),obj);
            }
        } catch (IOException e) { throw new UncheckedIOException(e); }
        return Collections.unmodifiableMap(result);
    }

    public static Set<String> ids() { return SOURCE.keySet(); }
    public static String base(String id) {
        if (SOURCE.containsKey(id)) return id;
        var clean = id.replaceFirst("__v[0-9]+(?:_wide)?$","");
        return SOURCE.containsKey(clean) ? clean : null;
    }
    public record Scene(JsonObject task, JsonObject meta) {}
    public static Scene compile(String task, long seed, int index, boolean corner) {
        return compile(task,seed,index,corner?Mode.CORNER:Mode.STANDARD);
    }
    public static Scene compile(String task, long seed, int index, Mode mode) {
        if (index<1 || !mode.supported().contains(task))
            throw new IllegalArgumentException("Unsupported task or scene mode: " + task);
        return new SceneGenerator(task, seed, index, mode).generate();
    }

    // Separate permutations per task and per block of ten. E.g. darkness cannot
    // encode a particular turn, tool slot or distance across a training corpus.
    final String id, family, theme, group;
    final int index, y;
    final Arena arena;
    final boolean guided, track, corner, dark;
    final long seed, sample;
    final JsonObject spec;
    final Map<String,Object> meta = new LinkedHashMap<>();
    final List<String> originals = new ArrayList<>();
    final Random rng;
    int sx,sz, tx,tz, height, day, secondX,secondZ,launchZ;
    String noise, weather;
    Spatial transform;
    boolean roof, shower;
    double fx,fz;
    private SceneGenerator(String id,long seed,int index,Mode mode) {
        this.id=id; this.index=index; this.seed=seed; this.corner=mode==Mode.CORNER;
        arena=mode==Mode.WIDE?Arena.WIDE:Arena.STANDARD;
        group=VERSION+"/"+seed+"/"+id+"/"+((index-1)/10);
        sample=hash(group+"/"+index) & ((1L<<52)-1);
        rng=stream("layout");
        spec=SOURCE.get(id).deepCopy();
        family=spec.get("family").getAsString();
        y=spec.getAsJsonArray("start").get(1).getAsInt();
        theme=THEMES.get(rank("theme"));
        guided=GUIDED.contains(id); track=TRACK.contains(id); dark=id.startsWith("light_up_");
    }
    static long hash(String s) {
        try {
            return java.nio.ByteBuffer.wrap(MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(StandardCharsets.UTF_8))).getLong();
        } catch (NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
    }
    Random stream(String name) { return new Random(hash(sample+"/"+name)); }
    int rank(String name) {
        var a=new ArrayList<>(IntStream.range(0,10).boxed().toList());
        Collections.shuffle(a, new Random(hash(group+"/"+name)));
        return a.get((index-1)%10);
    }
    boolean is(String... names) { return Arrays.asList(names).contains(id); }
    boolean mob() { return family.equals("combat") || is("collect_wool"); }
    static double round(double v) { return Math.round(v*100.)/100.; }
    private int focusZ() {
        return switch(id) {
            case "find_diamond","explore_map","explore_the_treasure" -> 9;
            case "find_blue_bed","use_bow" -> 8;
            case "find_bedrock","decorate_the_wall","use_shield" -> 6;
            case "find_lava","find_item_frame" -> 7;
            case "find_forest","find_village" -> 10;
            case "make_fire_with_flint_and_steel","mine_horizontally","explore_boat" -> 3;
            case "use_lead","collect_wool" -> 4;
            case "light_up_the_surroundings_at_night","light_up_the_surroundings","build_a_garden",
                 "build_a_waterfall","explore_run" -> 5;
            default -> mob() ? 5 : 4;
        };
    }
    private void layout() {
        int focus=focusZ();
        int sign=rank("mirror") < 5 ? -1 : 1;
        int side=rank("origin") < 5 ? -1 : 1;
        int dx=side * rng.nextInt(0, is("find_forest","find_village","explore_boat","explore_run","explore_climb") ? 3 :
                (family.equals("make") || mob() || is("find_diamond","find_blue_bed")) ? 4 : 5);
        int dz;
        int dist=rank("range");
        height=0;
        if (guided) {
            dz=is("find_forest","find_village") ? rng.nextInt(0,3) : rng.nextInt(10,15)-focus;
            sx=rng.nextInt(-5,6); sz=rng.nextInt(-4,-1);
        } else if (track) {
            dz=rng.nextInt(-1,2);
            sx=dx+rng.nextInt(-4,5); sz=dz-rng.nextInt(0,5);
        } else {
            int maxZ=is("prepare_a_birthday_present_for_your_neighbor","build_a_maze","use_lead","find_diamond") ? 3 : 6;
            dz=rng.nextInt(0,maxZ+1);
            int range=(mob() ? 5+dist*2/3 : 3+(dist*8+4)/9);
            if (is("find_diamond")) range=8+dist/2;
            if (is("use_bow","use_shield")) range+=2;
            if (corner) range=5+dist/3;
            if (is("dig_three_down_and_fill_one_up")) {
                sx=dx; sz=dz;
            } else {
                int max=Math.min(5,range-1);
                if (is("find_diamond")) max=2;
                if (is("make_obsidian","mine_horizontally","find_sand")) max=Math.min(3,max);
                sx=dx+Math.clamp(rank("lateral")-5+(rng.nextBoolean()?1:0), -max, max);
                sx=Math.clamp(sx,-7,7);
                sz=Math.max(-4,dz+focus-range);
            }
            if (ROCK.contains(id)) height=new int[]{-1,0,0,0,0,1,1,1,2,2}[rank("height")];
            if (family.equals("craft") && !FREE.contains(id)) height=rank("height")<4 ? 1 : 0;
        }
        tx=dx; tz=dz+focus;
        int mirror=track ? sign : 1;
        transform=new Spatial(dx,height,dz,mirror);
        transform.move(spec,"");
        secondX=tx+sign*rng.nextInt(2,5);
        secondZ=tz+rng.nextInt(-1,3);
        secondX=Math.clamp(secondX,-7,7);
        fx=round(sx+.5+rng.nextDouble(-.135,.135));
        fz=round(sz+.5+rng.nextDouble(-.135,.135));
        if (is("dig_three_down_and_fill_one_up")) { fx=sx+.5; fz=sz+.5; }
        spec.add("start",JSON.toJsonTree(List.of(fx,y,fz)));
        meta.put("offset",List.of(dx,dz)); meta.put("relative_spawn",List.of(sx-dx,sz-dz));
        meta.put("lift",height); meta.put("mirror",mirror);
    }

    void camera(List<int[]> path) {
        double px=tx+.5, pz=tz+.5, py=y+height+(height<0?.999:.5);
        if (mob()) py=y+(is("shoot_phantom")?2.4:.92);
        if (is("lay_carpet","decorate_the_ground","build_a_wall","make_fire_with_flint_and_steel","build_pillar",
                "build_a_house","build_a_library","build_a_tower","build_a_maze","stacking_acacia_fence",
                "plant_wheats","carve_pumpkins","build_snow_golem","build_nether_portal","explore_boat")) py=y;
        if (is("explore_boat") && arena==Arena.WIDE) {
            pz=launchZ+1.5;
        }
        if (!path.isEmpty()) {
            int[] p=path.get(Math.min(3,path.size()-1));
            px=p[0]+.5; pz=p[2]+.5; py=p[1]+.1;
        }
        if (is("dig_three_down_and_fill_one_up")) { px=fx; pz=fz; py=y-1; }
        double dir=Math.toDegrees(Math.atan2(fx-px,pz-fz));
        double d=Math.hypot(px-fx,pz-fz);
        double pitch=Math.toDegrees(Math.atan2(y+1.62-py,d));
        int band=rank("screen-x");
        double yawError=new double[]{-39,-31,-23,-14,-5,5,14,23,31,39}[band]+rng.nextDouble(-2,2);
        double pitchError=(rank("screen-y")-4.5)*4.25+rng.nextDouble(-1,1);
        if (!path.isEmpty()) { yawError*=.66; pitchError*=.55; }
        // At the right edge of the frame the hand and held model can cover
        // a low target. Constrain that quadrant only, at default 70° 16:9.
        if (yawError < -23 && pitchError < -7) pitchError=-7+(pitchError+7)*.08;
        // Account for yaw when projecting a low block onto the camera plane.
        double yaw=round(dir+yawError);
        pitch=round(Math.toDegrees(Math.atan2(y+1.62-py, d*Math.cos(Math.toRadians(yawError))))+pitchError);
        if (FREE.contains(id) || d<.01) {
            yaw=round(rng.nextDouble(-179,179));
            pitch=round(d<.01 ? rng.nextDouble(12,85) : rng.nextDouble(-33,42));
        } else {
            meta.put("aim_point",List.of(px,py,pz));
            meta.put("horizontal_error",round(yaw-dir)); meta.put("range",round(d));
            meta.put("focus_kind",path.isEmpty() ? "objective" : "guide");
        }
        spec.addProperty("yaw",yaw); spec.addProperty("pitch",pitch);
    }

    private void climate() {
        boolean night=spec.getAsJsonArray("setup").asList().stream().anyMatch(c->c.getAsString().startsWith("time set ")) || is("use_bow");
        day=night ? rng.nextInt(14600,21800) : (rank("sun")*2400+rng.nextInt(300,2100))%24000;
        if (dark) day=18000;
        if (is("sleep_in_bed")) day=rng.nextInt(13000,14500);
        int rain=rank("weather");
        weather=!DRY.contains(id) && rain<3 ? "rain" : "clear";
        shower=rain==0 && SHOWER.contains(id);
        roof=y<80 || is("combat_enderman") || Set.of("gallery","mineshaft","outpost").contains(theme);
        if (is("look_at_the_sky","shoot_phantom","build_a_tower","build_nether_portal","build_a_house",
                "build_a_library","explore_climb","find_forest","find_village") || (guided && y>80)) roof=false;
        noise=switch(rank("noise")) {
            case 0,1 -> "pen";
            case 2,3 -> is("sleep_in_bed") ? "pen" : "husk_pen";
            default -> "none";
        };
        if (guided || track) noise="none";
        if (corner) { noise="pressure"; day=17300; weather="clear"; }
    }
    private void loadout() {
        var r=stream("items");
        var available=new ArrayList<>(IntStream.range(0, family.equals("craft")?36:9).boxed().toList());
        Collections.shuffle(available,r);
        if (!family.equals("craft")) {
            int first=is("drop_an_item") || corner ? 0 : rank("tool")%9;
            Collections.swap(available,0,available.indexOf(first));
        }
        var used=new ArrayList<Integer>();
        var material=new ArrayList<Integer>();
        var extra=new ArrayList<List<Object>>();
        boolean firstMob=true;
        for (var raw:spec.getAsJsonArray("setup")) {
            String cmd=raw.getAsString();
            if (cmd.startsWith("time set ")) continue;
            if (cmd.startsWith("item replace entity @s hotbar.") || cmd.startsWith("give @s ")) {
                String stack=cmd.startsWith("give ") ? cmd.substring(8) : cmd.split(" with ",2)[1];
                int count=1;
                if (stack.startsWith("minecraft:milk_bucket ")) {
                    count=Integer.parseInt(stack.split(" ")[1]); stack="minecraft:milk_bucket";
                }
                for (int i=0; i<count; i++) {
                    int slot=available.removeFirst();
                    used.add(slot);
                    if (family.equals("craft")) material.add(slot);
                    originals.add(item(slot,stack));
                }
                continue;
            }
            cmd=transform.command(cmd);
            if (mob() && cmd.startsWith("summon ") && cmd.contains("mw_target")) {
                if (!firstMob) {
                    String[] pieces=cmd.split(" ",6);
                    cmd=pieces[0]+" "+pieces[1]+" "+(secondX+.5)+" "+pieces[3]+" "+(secondZ+.5)+" "+pieces[5];
                }
                firstMob=false;
            }
            originals.add(cmd);
        }
        var props=new ArrayList<>(List.of("flint","clay_ball","rabbit_hide","paper","amethyst_shard","bone","feather",
                "bowl","leather","rotten_flesh","string","brick","charcoal"));
        Collections.shuffle(props,r);
        var free=new ArrayList<>(IntStream.range(0,36).filter(i->!used.contains(i)).boxed().toList());
        Collections.shuffle(free,r);
        if (!is("explore_map","explore_the_treasure")) {
            int n=rank("clutter");
            for (int i=0;i<n;i++) {
                int slot=free.removeFirst();
                String prop=props.get(i);
                originals.add(item(slot,"minecraft:"+prop+" "+r.nextInt(1,8)));
                extra.add(List.of(slot,prop));
            }
        }
        meta.put("loadout_slots",used); meta.put("ingredient_slots",material); meta.put("clutter",extra);
    }
    static String item(int slot,String stack) {
        return "item replace entity @s "+(slot<9 ? "hotbar."+slot : "inventory."+(slot-9))+" with "+stack;
    }

    Scene generate() {
        layout(); climate(); loadout();
        String sid=id+String.format(Locale.ROOT,"__v%02d",index);
        if (corner) sid+="_corner";
        var terrain=new Terrain(this);
        terrain.build();
        String version=VERSION;
        if (arena==Arena.WIDE) {
            version=WIDE_VERSION;
            sid+="_wide";
            terrain.extend();
        }
        camera(terrain.path);
        String biome=switch(theme) {
            case "grove" -> "forest";
            case "riverbank" -> "river";
            case "ridge" -> "windswept_hills";
            case "badlands" -> "badlands";
            default -> "plains";
        };
        if (is("build_snow_golem","find_forest","collect_grass","plant_wheats")) biome="plains";
        var setup=new ArrayList<String>();
        int bottom=Math.max(-64,y-5);
        setup.add(arena.fill("fillbiome",Math.max(-64,y-4),y+9,biome));
        setup.add("time set "+day);
        setup.add("gamerule minecraft:advance_weather "+shower);
        setup.add("weather "+weather+(shower?" 7s":" 600s"));
        setup.addAll(terrain.builds); setup.addAll(originals); setup.addAll(terrain.entities);
        setup.add("summon minecraft:item 0.5 "+(y+2)+" 0.5 {Item:{id:\"minecraft:stick\",count:1},PickupDelay:32767s}");
        setup.add(arena.clearItems(bottom,y+10));
        spec.addProperty("id",sid);
        spec.addProperty("title",(arena==Arena.WIDE?"3x ":"")+index+" "+theme+" | "+spec.get("title").getAsString());
        spec.add("setup",JSON.toJsonTree(setup));
        meta.put("generator",version); meta.put("seed",Long.toString(seed)); meta.put("sample_id",sid);
        meta.put("index",index); meta.put("sample_seed",sample); meta.put("task_id",id); meta.put("corner",corner);
        meta.put("theme",theme); meta.put("roof",roof); meta.put("weather",weather);
        meta.put("rain_stops_at_tick",shower?140:null); meta.put("time_ticks",day);
        meta.put("surface",terrain.ground); meta.put("distraction",noise); meta.put("biome_base",biome);
        meta.put("route",terrain.path); meta.put("route_type",terrain.style);
        meta.put("approach_steps",terrain.path);
        meta.put("objective",List.of(tx,y+height,tz));
        meta.put("geometry_sha256",HexFormat.of().formatHex(sha(String.join("\n",terrain.builds))));
        if (!terrain.path.isEmpty()) spec.add("route",JSON.toJsonTree(terrain.path));
        spec.add("scene",JSON.toJsonTree(Map.of("generator",version,"seed",Long.toString(seed),
                "index",index,"base",id,"corner",corner,"theme",theme,"route_type",terrain.style)));
        return new Scene(spec,JSON.toJsonTree(meta).getAsJsonObject());
    }
    static byte[] sha(String s) {
        try { return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)); }
        catch (NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
    }
}
