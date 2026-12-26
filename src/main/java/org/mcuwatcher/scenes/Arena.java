package org.mcuwatcher.scenes;

import com.google.gson.JsonObject;

/** Trusted exam footprints shared by the compiler, setup and event filtering. */
public enum Arena {
    STANDARD(10, -6), WIDE(17, -26);
    public final int radius, north;
    public static final int SOUTH=18;

    Arena(int radius, int north) {
        this.radius=radius;
        this.north=north;
    }

    public static Arena of(JsonObject scene) {
        return scene!=null && scene.has("generator") &&
                SceneGenerator.WIDE_VERSION.equals(scene.get("generator").getAsString()) ? WIDE : STANDARD;
    }

    public String fill(String command, int low, int high, String material) {
        return command+" "+(-radius)+" "+low+" "+north+" "+radius+" "+high+" "+SOUTH+" minecraft:"+material;
    }

    String clearItems(int bottom,int top) {
        return "kill @e[type=minecraft:item,x="+(-radius)+",y="+bottom+",z="+north+
                ",dx="+(2*radius)+",dy="+(top-bottom)+",dz="+(SOUTH-north)+"]";
    }
}
