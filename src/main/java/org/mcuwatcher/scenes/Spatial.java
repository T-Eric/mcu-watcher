package org.mcuwatcher.scenes;

import com.google.gson.*;
import java.util.*;
import java.util.regex.Pattern;

/** Spatial edits only. Slot numbers, quantities, tick thresholds and IDs are invariant. */
record Spatial(int originX, int lift, int originZ, int mirror) {
    private static final Set<String> POINTS = Set.of("pos","positions","lo","hi","near","support","frame","map_marker");
    private static final Pattern XYZ = Pattern.compile("\\((-?\\d+), (-?\\d+), (-?\\d+)\\)");

    int x(int v) { return originX + mirror * v; }
    int y(int v) { return lift + v; }
    int z(int v) { return originZ + v; }

    void move(JsonElement element, String key) {
        if (element.isJsonObject()) {
            var obj = element.getAsJsonObject();
            for (var e : obj.entrySet()) {
                var field = e.getKey();
                var value = e.getValue();
                if (Set.of("label","condition","note").contains(field) && value.isJsonPrimitive()) {
                    e.setValue(new JsonPrimitive(XYZ.matcher(value.getAsString()).replaceAll(m ->
                        "(" + x(Integer.parseInt(m.group(1))) + ", " + y(Integer.parseInt(m.group(2))) +
                        ", " + z(Integer.parseInt(m.group(3))) + ")")));
                } else move(value, field.equals("in") ? key : field);
            }
            if (mirror < 0 && obj.has("lo") && obj.has("hi")) {
                var lo = obj.getAsJsonArray("lo");
                var hi = obj.getAsJsonArray("hi");
                var tmp = lo.get(0);
                lo.set(0, hi.get(0));
                hi.set(0, tmp);
            }
        } else if (element.isJsonArray()) {
            var a = element.getAsJsonArray();
            if (POINTS.contains(key) && a.size() == 3 && a.get(0).isJsonPrimitive() && a.get(0).getAsJsonPrimitive().isNumber()) {
                a.set(0, new JsonPrimitive(x(a.get(0).getAsInt())));
                a.set(1, new JsonPrimitive(y(a.get(1).getAsInt())));
                a.set(2, new JsonPrimitive(z(a.get(2).getAsInt())));
            } else for (var child : a) move(child, key);
        }
    }

    private void position(String[] t, int i) {
        double px = Double.parseDouble(t[i]), py = Double.parseDouble(t[i+1]), pz = Double.parseDouble(t[i+2]);
        double nx = originX + (mirror == 1 ? px : (px == Math.floor(px) ? -px : 1 - px));
        double nz = originZ + pz;
        if (nx < -10 || nx >= 11 || nz < -6 || nz >= 19 || py + lift < -64)
            throw new IllegalArgumentException("Outside the exam area " + Arrays.toString(t));
        t[i] = number(nx);
        t[i+1] = number(py + lift);
        t[i+2] = number(nz);
    }

    static String number(double v) {
        return v == (int)v ? String.valueOf((int)v) : Double.toString(v);
    }

    String command(String cmd) {
        String[] t = cmd.split(" ");
        switch (t[0]) {
            case "setblock" -> position(t, 1);
            case "fill", "fillbiome" -> { position(t, 1); position(t, 4); }
            case "summon" -> position(t, 2);
            case "item" -> {
                if ("block".equals(t[2])) position(t, 3);
                else if (!"entity".equals(t[2])) throw new IllegalArgumentException(cmd);
            }
            case "give", "experience", "attribute", "time", "gamerule" -> { }
            default -> throw new IllegalArgumentException("Unknown setup command " + cmd);
        }
        return String.join(" ",t);
    }
}
