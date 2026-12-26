package org.mcuwatcher.scenes;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Standalone, headless entry point for batch generation. Uses the bundled catalog. */
public final class ExportScenes {
    public static void main(String[] args) throws IOException {
        if (args.length<3) throw new IllegalArgumentException("OUTPUT SEED COUNT [--corner|--wide] [TASK ...]");
        Path output=Files.createDirectories(Path.of(args[0]));
        long seed=Long.parseLong(args[1]);
        int count=Integer.parseInt(args[2]);
        var select=new LinkedHashSet<>(List.of(args).subList(3,args.length));
        boolean corner=select.remove("--corner");
        boolean wide=select.remove("--wide");
        var mode=wide?SceneGenerator.Mode.WIDE:corner?SceneGenerator.Mode.CORNER:SceneGenerator.Mode.STANDARD;
        var ids=SceneGenerator.ids();
        if (count<1 || (wide && corner) || !mode.supported().containsAll(select))
            throw new IllegalArgumentException("Invalid selection");
        var target=output.resolve("watcher_scenes.json");
        var meta=output.resolve("scenes.jsonl");
        try (var tasks=Files.newBufferedWriter(target,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
             var rows=Files.newBufferedWriter(meta,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW)) {
            tasks.write("{\"schema\":1,\"minecraft\":\"26.3\",\"tasks\":[");
            boolean first=true;
            for (var id:ids) {
                if ((!select.isEmpty() && !select.contains(id)) || !mode.supported().contains(id)) continue;
                for (int i=1;i<=count;i++) {
                    SceneGenerator.Scene rec;
                    try { rec=SceneGenerator.compile(id,seed,i,mode); }
                    catch (RuntimeException ex) { throw new IllegalStateException(id+" @ "+seed+" #"+i,ex); }
                    if (!first) tasks.write(",");
                    first=false;
                    tasks.write(SceneGenerator.JSON.toJson(rec.task()));
                    rows.write(SceneGenerator.JSON.toJson(rec.meta())); rows.write("\n");
                }
            }
            tasks.write("]}\n");
        }
    }
}
