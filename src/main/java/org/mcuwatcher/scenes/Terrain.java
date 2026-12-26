package org.mcuwatcher.scenes;

import java.util.*;
import static org.mcuwatcher.scenes.SceneGenerator.*;

/** Geometry in world XZ and relative Y. Task blocks are installed last. */
final class Terrain {
    final SceneGenerator s;
    final List<String> builds=new ArrayList<>(), entities=new ArrayList<>();
    final List<int[]> path=new ArrayList<>();
    private final Random r;
    private final int x,z;
    final String ground,rock,accent;
    String style="approach";

    Terrain(SceneGenerator s) {
        this.s=s; r=s.stream("land"); x=s.tx; z=s.tz;
        String[] palette=switch(s.theme) {
            case "grove" -> new String[]{"grass_block","mossy_cobblestone","podzol"};
            case "quarry" -> new String[]{"andesite","stone","tuff"};
            case "gallery" -> new String[]{"tuff","deepslate","cobbled_deepslate"};
            case "riverbank" -> new String[]{"grass_block","andesite","clay"};
            case "outpost" -> new String[]{"spruce_planks","cobblestone","stone_bricks"};
            case "badlands" -> new String[]{"red_sandstone","terracotta","orange_terracotta"};
            case "mineshaft" -> new String[]{"stone","cobbled_deepslate","andesite"};
            case "ruins" -> new String[]{"moss_block","stone_bricks","mossy_stone_bricks"};
            case "ridge" -> new String[]{"grass_block","andesite","coarse_dirt"};
            default -> new String[]{"grass_block","stone","moss_block"};
        };
        if (s.y<80 && palette[0].equals("grass_block")) palette=new String[]{"tuff","stone","deepslate"};
        if (s.is("cut_stone")) palette=new String[]{"andesite","tuff","deepslate"};
        if (s.is("collect_grass","collect_dirt","mine_horizontally","dig_three_down_and_fill_one_up"))
            palette=new String[]{"coarse_dirt","tuff","moss_block"};
        if (fiery() && palette[0].endsWith("planks")) palette[0]="bricks";
        ground=palette[0]; rock=palette[1]; accent=palette[2];
    }

    private boolean fiery() {
        return s.is("make_fire_with_flint_and_steel","make_obsidian","build_nether_portal","find_lava");
    }
    private String pos(int a,int h,int b) {
        if (Math.abs(a)>s.arena.radius || b<s.arena.north || b>Arena.SOUTH || h < -4 || h>10 || s.y+h < -64)
            throw new IllegalArgumentException(s.id+" outside exam area "+a+","+h+","+b);
        return a+" "+(s.y+h)+" "+b;
    }
    void box(int a,int h,int b,int u,int k,int v,String block) {
        String start=pos(a,h,b), end=pos(u,k,v);
        builds.add((start.equals(end)?"setblock "+start:"fill "+start+" "+end)+" minecraft:"+block);
    }
    void put(int a,int h,int b,String block) { box(a,h,b,a,h,b,block); }

    void build() {
        box(-10,-1,-6,10,-1,18,ground);
        for (int i=0;i<32;i++) {
            int a=r.nextInt(-10,9), b=r.nextInt(-6,17);
            box(a,-1,b,a+r.nextInt(3),-1,b+r.nextInt(3),r.nextBoolean()?accent:rock);
        }
        backdrop();
        if (s.guided) guided();
        else if (s.track) track();
        else workzone();
        animals();
    }

    void backdrop() {
        boolean forest=ground.equals("grass_block") && !fiery() && !s.roof;
        boolean posts=Set.of("mineshaft","outpost","ruins").contains(s.theme);
        int top=r.nextInt(7,10);
        if (s.roof || s.corner) {
            for (int a : new int[]{-10,10}) box(a,0,-6,a,top,18,rock);
            for (int b : new int[]{-6,18}) box(-10,0,b,10,top,b,rock);
            if (s.roof) {
                box(-10,top,-6,10,top,18,rock);
                for(int i=0;i<19;i++) {
                    int a=r.nextInt(-10,8), b=r.nextInt(-6,16);
                    box(a,top-1,b,a+3,top-1,b+3,r.nextBoolean()?rock:accent);
                }
            }
        }
        int width=s.track || s.guided || s.mob() ? 6 : s.family.equals("make") ? 4 : 2;
        for (int side:new int[]{-1,1}) {
            int wall=Math.clamp(Math.max(Math.max(side*s.sx+2,side*x+width+1),5),5,9);
            for (int b=-5;b<=16;b+=3) {
                int edge=side*r.nextInt(wall,10);
                int h=r.nextInt(1,(s.roof || s.theme.equals("ridge"))?7:5);
                int end=Math.min(18,b+r.nextInt(2,5));
                box(edge,0,b,side*10,h-1,end,rock);
                box(edge,h-1,b,side*10,h-1,end,forest?ground:accent);
                if (forest && r.nextBoolean()) {
                    int tree=side*9;
                    box(tree,h,b+1,tree,h+3,b+1,"birch_log");
                    box(tree-1,h+3,b,tree+1,h+4,Math.min(18,b+2),"birch_leaves[persistent=true]");
                    put(tree,Math.min(h+5,10),b+1,"birch_leaves[persistent=true]");
                }
                if (h>=3) put(edge,1,b+1,r.nextBoolean()?"copper_ore":"coal_ore");
            }
            int border=side*(wall-1);
            if (s.theme.equals("riverbank") && !s.track && !s.guided && !s.mob())
                box(border,-1,0,border,-1,13,"water");
            if (forest && !s.track && !s.guided && !s.mob() && !s.theme.equals("riverbank")) {
                for (int i=0;i<7;i++) {
                    int b=r.nextInt(-2,14);
                    put(border,-1,b,"grass_block");
                    put(border,0,b,r.nextInt(3)==0?"cornflower":"short_grass");
                }
            }
            if (posts) {
                String timber=fiery()?"polished_basalt":s.theme.equals("ruins")?"mossy_stone_bricks":"stripped_spruce_log";
                for (int b=r.nextInt(0,4);b<=14;b+=5) {
                    box(side*8,0,b,side*8,4,b,timber);
                    if (side>0 && (s.roof || b!=s.sz) && !s.is("build_a_tower","shoot_phantom","build_nether_portal","build_a_house","build_a_library",
                            "explore_climb","find_forest","look_at_the_sky","find_village") && !s.guided)
                        box(-8,5,b,8,5,b,timber);
                }
            }
        }
        int rear=s.guided || s.track ? 17 : Math.min(17,s.transform.originZ()+
            (s.is("prepare_a_birthday_present_for_your_neighbor","build_a_maze","use_lead","find_diamond")?14:
                s.family.equals("make") || s.mob()?11:7));
        if (s.mob()) rear=Math.max(rear,Math.min(17,s.secondZ+2));
        for (int a=-10; a<10; a+=3) {
            int b=r.nextInt(rear,19), h=r.nextInt(2,7);
            box(a,0,b,Math.min(10,a+3),h-1,18,rock);
            box(a,h-1,b,Math.min(10,a+3),h-1,18,forest?ground:accent);
        }
        if (!s.dark && (s.roof || s.day>11700 || s.weather.equals("rain") || s.track || s.guided)) {
            for (int a:new int[]{-6,6}) for(int b=-2;b<18;b+=6)
                put(a,-1,b,"sea_lantern");
            if (!s.track) {
                for (int i=0;i<4;i++) put(r.nextInt(-4,5),-1,r.nextInt(-2,14),"sea_lantern");
            }
        }
    }

    private void workzone() {
        int base=s.transform.originZ();
        if (s.dark && s.roof) {
            for (int[] p:new int[][]{{-3,3},{3,3},{0,11}}) {
                box(x+p[0],5,base+p[1],x+p[0],9,base+p[1],"polished_blackstone");
                put(x+p[0],4,base+p[1],"soul_lantern[hanging=true]");
            }
        }
        if (s.is("build_a_maze")) {
            for (var step:s.spec.getAsJsonArray("steps").asList().subList(0,2))
                for (var point:step.getAsJsonObject().getAsJsonArray("checks").get(0).getAsJsonObject().getAsJsonArray("positions")) {
                    var v=point.getAsJsonArray();
                    put(v.get(0).getAsInt(),-1,v.get(2).getAsInt(),"polished_blackstone");
                }
            put(x,-1,base+4,"gold_block"); put(x+2,-1,base+10,"gold_block");
        }
        if (s.is("build_gate")) box(x-1,-1,base+6,x+1,-1,base+6,"gold_block");
        if (s.is("build_nether_portal")) box(x,-1,base+6,x+1,-1,base+6,"gold_block");
        if (s.is("build_snow_golem")) put(x,-1,base+4,"gold_block");
        if (s.is("build_a_tower")) box(x-1,-1,base+4,x+1,-1,base+6,"quartz_block");
        if (s.is("plant_wheats")) put(x-1,-1,z,"sea_lantern");
        if (s.is("collect_grass")) put(x+1,0,z,"sea_lantern");
        if (ROCK.contains(s.id) || s.is("find_diamond")) {
            String matte=s.is("cut_stone")?"tuff":List.of("stone","andesite","deepslate","tuff").get(r.nextInt(4));
            if (s.height<0) {
                box(x-2,-1,z-1,x+2,-1,z+2,matte);
                put(x+(r.nextBoolean()?1:-1),-1,z+1,"copper_ore");
            } else {
                int mode=s.rank("vein");
                int left=r.nextInt(1,4), right=r.nextInt(1,4);
                for (int i=-left;i<=right;i++) {
                    int h=mode<2?0:r.nextInt(1,5);
                    if (i==0) h=Math.max(h,s.height+1);
                    if (h!=0) box(x+i,0,z,x+i,h-1,z+r.nextInt(1,3),matte);
                    if (i!=0 && h>1 && r.nextBoolean()) put(x+i,r.nextInt(h),z,r.nextBoolean()?"copper_ore":"coal_ore");
                }
            }
        }
        if (s.family.equals("craft") && !FREE.contains(s.id)) {
            if (s.height>0) put(x,0,z,r.nextBoolean()?"stone_bricks":"spruce_planks");
            for (int i=0;i<s.rank("workshop")%4;i++) {
                int a=x+(i%2==0?1:-1)*(1+i/2);
                put(a,0,z+1,List.of("barrel","chiseled_stone_bricks","cauldron","bookshelf","hay_block").get(r.nextInt(5)));
            }
        }
        if (!s.dark && !s.is("find_diamond","look_at_the_sky","dig_three_down_and_fill_one_up") && !s.mob()) {
            int space=s.family.equals("make") || s.is("find_sand")?4:3;
            for (int side:new int[]{-1,1}) {
                int a=x+side*space, b=Math.clamp(z+r.nextInt(0,3),1,16);
                if (s.is("build_a_house","build_a_library","build_a_maze")) b=z;
                if (s.roof || s.day>11500 || r.nextBoolean()) {
                    put(a,0,b,rock);
                    put(a,1,b,r.nextBoolean()?"torch":"lantern");
                }
            }
        }
        if (s.mob()) {
            for (int side:new int[]{-1,1}) {
                // Short, asymmetric cover outside both marked approaches.
                int a=side*6;
                if (Math.abs(a-s.sx)<2 || Math.abs(a-x)<2 || Math.abs(a-s.secondX)<2) continue;
                int b=r.nextInt(s.sz+2,z+1);
                box(a,0,b,a+side,r.nextInt(0,3),b+1,accent);
                put(a,-1,z,"sea_lantern");
            }
            if (s.roof || s.day>11700) {
                put(x,-1,z-1,"sea_lantern");
                put(s.secondX,-1,s.secondZ,"sea_lantern");
            }
        }
    }

    // A contiguous polyline of certified player foot cells; each turn includes
    // the corner exactly once. The last cell leaves room for interaction.
    private void segment(int a,int b) {
        if (path.isEmpty()) path.add(new int[]{s.sx,s.y,s.sz});
        int[] last=path.getLast();
        int u=last[0],v=last[2];
        while (u!=a || v!=b) {
            if (u!=a) u+=Integer.signum(a-u); else v+=Integer.signum(b-v);
            path.add(new int[]{u,s.y,v});
        }
    }
    private void mark() {
        for (int i=0;i<path.size();i++) {
            int[] p=path.get(i);
            put(p[0],p[1]-s.y-1,p[2],i==path.size()-1?"gold_block":i%3==1?"sea_lantern":"cyan_concrete");
        }
    }
    private void guided() {
        int n=s.rank("route");
        style=List.of("ravine","tunnel","summit","gorge","cavern","pass","tunnel","summit","ravine","cavern").get(n);
        int side=s.rank("bend")<5?-1:1;
        int bend=side*r.nextInt(4,7);
        int entry=s.sz+3, exit=z-5;
        int length=exit-entry;
        boolean tunnel=style.equals("tunnel") || style.equals("cavern");
        boolean valley=style.equals("ravine") || style.equals("gorge");
        int high=Math.min(style.equals("summit")?3:2,length/2);
        segment(s.sx,entry); segment(bend,entry); segment(bend,exit); segment(x,exit); segment(x,z-2);
        // Consecutive flat landings at the two turns plus a stepped ridge,
        // below-grade ravine or tunnel in between. The goal is behind the ridge.
        for (int b=entry+2;b<=exit-2;b++) {
            int crest=r.nextInt(4,7);
            box(-9,0,b,9,crest-1,b,rock);
            for(int a=-9;a<=7;a+=3) {
                int h=r.nextInt(crest-2,crest+2);
                box(a,h,b,a+2,crest+1,b,"air");
                put(a,h-1,b,accent);
            }
            int w=style.equals("cavern")?2:1;
            box(bend-w,0,b,bend+w,8,b,"air");
            if (tunnel) {
                int h=style.equals("cavern")?5:4;
                box(bend-w,h,b,bend+w,h+1,b,rock);
                if (b%3==0) put(bend,h,b,"sea_lantern");
            }
        }
        for (int[] p:path) {
            int a=p[0], b=p[2], h=0;
            if (b>entry && b<exit) {
                int step=Math.min(high,Math.min(b-entry,exit-b));
                h=tunnel?0:valley?-step:step;
                if (h>0) box(a-1,0,b,a+1,h-1,b,rock);
                if (h<0) {
                    box(a-1,h,b,a+1,0,b,"air");
                    box(a-1,h-1,b,a+1,h-1,b,accent);
                }
            }
            p[1]+=h;
            box(a,h,b,a,h+3,b,"air");
        }
        // Distinct exit chamber, including tunnel portals, well-lit alcoves
        // and two irregular shoulders. Keep the final interaction ray open.
        for(int sideWall:new int[]{-1,1}) {
            int a=x+sideWall*3;
            int h=r.nextInt(2,5);
            box(a,0,z-3,a,h,z+1,rock);
            put(x+sideWall*2,-1,z-1,"sea_lantern");
        }
        if (tunnel && !s.is("find_forest","find_village")) {
            box(x-3,4,z-3,x+3,4,z+1,rock);
            put(x,4,z-1,"sea_lantern");
        }
        mark();
    }
    private void track() {
        int d=s.transform.originZ(), m=s.transform.mirror();
        if (s.is("explore_boat")) {
            style="canal";
            for (int side:new int[]{-1,1}) {
                for (int b=3;b<=14;b+=3) {
                    int a=x+side*5;
                    box(a,0,d+b,a+side,r.nextInt(1,5),d+b+2,rock);
                    put(a,0,d+b,"sea_lantern");
                }
            }
            if (s.rank("bridge")<6) box(x-5,4,d+9,x+5,5,d+10,rock);
            for(int b=4;b<15;b+=2) put(x,-2,d+b,"sea_lantern");
            return;
        }
        if (s.is("explore_climb")) {
            style="ascent";
            for(int side:new int[]{-1,1}) for(int b=4;b<=14;b+=2) {
                int h=r.nextInt(3,8);
                box(x+side*4,0,d+b,x+side*6,h-1,d+b+1,rock);
                put(x+side*4,h-1,d+b,ground);
            }
            segment(s.sx,d+2); segment(x,d+2); segment(x,d+10); segment(x+2*m,d+10); segment(x+2*m,d+12);
            for (var p:path) {
                int dz=p[2]-d;
                p[1]+=Math.clamp(dz-3,0,4);
                if (dz>=4) s.originals.add("setblock "+pos(p[0],p[1]-s.y-1,p[2])+" minecraft:"+(dz%3==0?"sea_lantern":"cyan_concrete"));
            }
            // Preserve the checked stone at the crown.
            s.originals.add("setblock "+pos(x,3,d+8)+" minecraft:stone");
            mark();
            return;
        }
        style="switchback";
        int a=x-2*m,b=x+2*m;
        segment(s.sx,d+2); segment(a,d+2); segment(a,d+6);
        segment(b,d+6); segment(b,d+10); segment(x,d+10); segment(x,d+13);
        for (int i=0;i<3;i++) {
            int gate=new int[]{a,b,x}[i], v=d+new int[]{4,8,12}[i];
            int h=r.nextInt(2,6);
            box(-9,0,v,9,h,v,rock);
            box(gate-1,0,v,gate+1,h,v,"air");
            if (s.rank("bridge")<5 || i==1) box(gate-1,3,v,gate+1,4,v,accent);
            put(gate-2,1,v,"sea_lantern"); put(gate+2,1,v,"sea_lantern");
        }
        mark();
    }
    // Extend the approach only. The original final chamber, interactions,
    // scoring volumes, time limits and inventory stay paired to the short seed.
    void extend() {
        var random=s.stream("north-approach");
        var old=new ArrayList<>(path);
        int joinX=s.sx,joinZ=s.sz;
        path.clear();
        int side=s.rank("wide-side")<5?-1:1;
        int bend=-16+random.nextInt(6);
        int delta=random.nextInt(5,11);
        s.sx=Math.clamp(joinX+side*delta,-14,14);
        s.sz=-24+random.nextInt(4);
        boolean boat=s.is("explore_boat"), gaze=s.is("look_at_the_sky");
        if (s.is("sleep_in_bed")) { joinX=x; joinZ=z-2; }
        if (boat) s.sx=x+random.nextInt(-2,3);
        s.fx=round(s.sx+.5+random.nextDouble(-.13,.13));
        s.fz=round(s.sz+.5+random.nextDouble(-.13,.13));
        s.spec.add("start",JSON.toJsonTree(List.of(s.fx,s.y,s.fz)));
        s.meta.put("relative_spawn",List.of(s.sx-s.transform.originX(),s.sz-s.transform.originZ()));
        s.meta.put("arena_xz",List.of(-17,-26,17,18));
        s.meta.put("short_route_cells",old.size());
        box(-17,-1,-26,17,-1,-7,ground);
        for (int edge:new int[]{-1,1}) {
            box(edge*11,-1,-6,edge*17,-1,18,ground);
            for(int b=-26;b<=18;b+=4) {
                int a=edge*random.nextInt(b<-6?14:11,17);
                int h=random.nextInt(2,7);
                box(a,0,b,edge*17,h-1,Math.min(18,b+3),rock);
                box(a,h-1,b,edge*17,h-1,Math.min(18,b+3),accent);
            }
        }
        for (int i=0;i<33;i++) {
            int a=random.nextInt(-15,14), b=random.nextInt(-25,-9);
            box(a,-1,b,a+random.nextInt(3),-1,b+random.nextInt(3),random.nextBoolean()?rock:accent);
        }
        if (s.roof) box(-17,8,-26,17,8,-6,rock);
        if (boat) {
            // An uninterrupted 9-block-wide channel leads to the original
            // orange and blue markers. Preserve dry land at the launch.
            int shore=s.sz+random.nextInt(2,5);
            box(x-5,0,shore,x+5,3,z-1,"air");
            box(x-4,-1,shore,x+4,-1,z-1,"water");
            for (int b=shore;b<z;b+=3) {
                for(int bank:new int[]{x-5,x+5}) {
                    box(bank,0,b,bank,random.nextInt(1,4),Math.min(z-1,b+2),rock);
                    put(bank,0,b,"sea_lantern");
                }
                put(x,-2,b,"sea_lantern");
            }
            box(x-5,4,-9,x+5,5,-8,accent);
            s.meta.put("water_start",List.of(x,s.y-1,shore));
            s.meta.put("extra_water_rows",z-shore);
            // Center the view at the near launch, not the distant finish.
            s.launchZ=shore;
            style="long_canal";
        } else if (!gaze) {
            boolean crossFirst=s.rank("wide-entry")<5;
            if (crossFirst) {
                // A side entrance and second bend avoid a fixed initial heading.
                int lane=joinX-side*random.nextInt(3,7);
                segment(lane,s.sz); segment(lane,bend); segment(joinX,bend);
            } else {
                segment(s.sx,bend); segment(joinX,bend);
            }
            segment(joinX,joinZ);
            int ridgeZ=crossFirst ? bend+3 : bend-3;
            box(-15,0,ridgeZ-1,15,random.nextInt(3,7),ridgeZ+1,rock);
            for(int a=-14;a<=14;a+=3) {
                int h=random.nextInt(1,5);
                box(a,0,ridgeZ-2,a+1,h,ridgeZ-2,accent);
            }
            // The checked polyline is continuous through the original north
            // wall. A three-wide passage leaves room for turns off center.
            for (int[] p:path) {
                int a=p[0], b=p[2];
                box(a-1,0,b,a+1,3,b,"air");
            }
            if (!old.isEmpty()) path.addAll(old.subList(1,old.size()));
            mark();
            style=(crossFirst?"traverse_":"cut_")+style;
        }
        // Open-air starts near the boundary must also clear ridge overhangs.
        box(s.sx-1,0,s.sz-1,s.sx+1,(!s.roof && Math.abs(s.sx)>=13)?7:3,s.sz+1,"air");
        if (boat || gaze) put(s.sx,-1,s.sz,"sea_lantern");
    }

    private void animals() {
        if ("none".equals(s.noise)) return;
        int side=x>0?-1:1;
        int a=side*8,b=Math.clamp(z+r.nextInt(-2,2),1,13);
        String kind="pen".equals(s.noise)?(s.is("hunt_pigs")?"cow":"pig"):"husk";
        if (s.corner) {
            a=s.sx; b=s.sz+2;
        } else {
            if (s.mob() && Math.abs(a-s.secondX)<2) b=Math.max(1,s.secondZ-5);
            box(a-1,0,b-1,a+1,4,b+2,"air");
            box(a-1,-1,b-1,a+1,-1,b+2,"polished_andesite");
            String fence=fiery()?"cobblestone_wall":"oak_fence";
            for(int col:new int[]{a-1,a+1}) box(col,0,b-1,col,0,b+2,fence);
            for(int row:new int[]{b-1,b+2}) put(a,0,row,fence);
        }
        entities.add("summon minecraft:"+kind+" "+(a+.5)+" "+s.y+" "+(b+.5)+
                " {Tags:[\"scene_noise\"],PersistenceRequired:1b,CanPickUpLoot:0b,IsBaby:0b}");
    }
}
