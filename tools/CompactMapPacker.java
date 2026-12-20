import com.codex.blacklight.util.*;
import java.io.*;
import java.nio.file.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import org.tukaani.xz.*;

/** Reproducible source-to-resource compression, with exhaustive raw map equality. */
public final class CompactMapPacker {
    private record Result(List<String> names, String physical, byte[] packed, long originalBytes, long rawBytes) {}
    private static String logical(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }
    private static List<Path> inputs(Path root)throws IOException{
        var paths=new ArrayList<Path>();
        for(String name:List.of("data/blacklight/worldmap","data/blacklight/city/futian","data/blacklight/city/los_angeles")){
            Path folder=root.resolve(name);if(!Files.isDirectory(folder))continue;
            try(var files=Files.walk(folder)){files.filter(Files::isRegularFile).filter(p->MapResources.supported(root.relativize(p).toString().replace('\\','/'))).forEach(paths::add);}
        }
        paths.sort(Comparator.comparing(p->root.relativize(p).toString()));return paths;
    }
    private static int deflated(byte[] raw)throws IOException{
        var bytes=new ByteArrayOutputStream();var deflater=new Deflater(6,true);
        try(var out=new DeflaterOutputStream(bytes,deflater)){out.write(raw);}finally{deflater.end();}return bytes.size();
    }
    private static byte[] compress(byte[] raw) throws IOException {
        int dictionary=65536;while(dictionary<raw.length&&dictionary<2*1024*1024)dictionary*=2;
        var options=new LZMA2Options(6);options.setDictSize(dictionary);options.setPb(0);options.setLcLp(1,0);var bytes=new ByteArrayOutputStream();
        try(var stream=new XZOutputStream(bytes,options,XZ.CHECK_CRC64)){stream.write(raw);}
        return bytes.toByteArray();
    }
    private static Result encode(Path root,Path file)throws Exception{
        String name=root.relativize(file).toString().replace('\\','/');byte[] original=Files.readAllBytes(file);
        byte[] raw=MapResources.decode(new ByteArrayInputStream(original),false);
        byte[] packed = compress(MapResources.isAtlasTile(name) ? AtlasTileFilter.encode(raw) : raw);
        byte[] selected = deflated(packed) < deflated(original) ? packed : null;
        byte[] check = MapResources.read(name, path -> path.equals(name) ? new ByteArrayInputStream(original)
                : selected == null ? null : new ByteArrayInputStream(selected));
        if(!Arrays.equals(raw,check))throw new IOException("Map restoration differs: "+name);
        return new Result(List.of(name), MapResources.compactName(name), selected, original.length, raw.length);
    }

    private static List<Result> batch(Path root, List<Path> group) throws Exception {
        if (group.size() > 1) {
            Result combined = packRegion(root, group);
            if (combined != null) return List.of(combined);
        }
        var results = new ArrayList<Result>();
        for (Path path : group) results.add(encode(root, path));
        return results;
    }

    private static Result packRegion(Path root, List<Path> group) throws Exception {
        var tiles = new byte[MapResources.SLOTS][];
        var names = new ArrayList<String>();
        int bytes = 4 + MapResources.SLOTS * 4;
        long old = 0, decoded = 0;
        String physical = MapResources.region(logical(root, group.get(0))).name();
        for (Path file : group) {
            String name = logical(root, file);
            var key = MapResources.region(name);
            if (!physical.equals(key.name()) || tiles[key.slot()] != null) throw new IOException("Tile collision: " + name);
            byte[] raw = MapResources.decode(Files.newInputStream(file), false);
            byte[] tile = MapResources.isAtlasTile(name) ? AtlasTileFilter.encode(raw) : raw;
            if (tile.length == 0 || tile.length > MapResources.REGION_LIMIT - bytes) return null;
            tiles[key.slot()] = tile;
            names.add(name);
            bytes += tile.length;
            decoded += raw.length;
            old += Files.size(file);
        }
        ByteBuffer block = ByteBuffer.allocate(bytes).putInt(MapResources.REGION_MAGIC);
        for (byte[] tile : tiles) block.putInt(tile == null ? 0 : tile.length);
        for (byte[] tile : tiles) if (tile != null) block.put(tile);
        byte[] packed = compress(block.array());
        if (packed.length >= old) return null;
        var reader = new MapResources.Reader(p -> p.equals(physical) ? new ByteArrayInputStream(packed) : null);
        for (Path file : group) {
            String name = logical(root, file);
            byte[] original = MapResources.decode(Files.newInputStream(file), false);
            if (!Arrays.equals(original, reader.read(name))) throw new IOException("Region restoration differs: " + name);
        }
        return new Result(names, physical, packed, old, decoded);
    }
    public static void main(String[] args)throws Exception{
        if(args.length==3&&args[0].equals("--verify")){verify(Path.of(args[1]),Path.of(args[2]));return;}
        if(args.length!=2)throw new IllegalArgumentException("sourceResources outputResources");
        Path root=Path.of(args[0]).toRealPath(),output=Path.of(args[1]).toAbsolutePath().normalize();
        if(output.startsWith(root)||root.startsWith(output))throw new IOException("Keep compressed maps separate from source resources");
        Files.createDirectories(output);var files=inputs(root);if(files.isEmpty())throw new IOException("No source maps");
        var groups = new TreeMap<String, List<Path>>();
        for (Path file : files) {
            String name = logical(root, file);
            var region = MapResources.region(name);
            groups.computeIfAbsent(region == null ? name : region.name(), key -> new ArrayList<>()).add(file);
        }
        var selected = new TreeSet<String>();
        var written = new HashSet<String>();
        long old = 0, next = 0, raw = 0;
        int count = 0;
        var workers = Executors.newFixedThreadPool(Math.min(4, Runtime.getRuntime().availableProcessors()));
        try {
            var pending = new ArrayDeque<Future<List<Result>>>();
            var cursor = groups.values().iterator();
            while (cursor.hasNext() || !pending.isEmpty()) {
                while (cursor.hasNext() && pending.size() < 6) {
                    var group = cursor.next();
                    pending.add(workers.submit(() -> batch(root, group)));
                }
                for (var result : pending.removeFirst().get()) {
                    old += result.originalBytes;
                    raw += result.rawBytes;
                    count += result.names.size();
                    if (result.packed == null) {
                        next += result.originalBytes;
                        continue;
                    }
                    if (!written.add(result.physical)) throw new IOException("Duplicate region " + result.physical);
                    selected.addAll(result.names);
                    Path target = output.resolve(result.physical);
                    Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
                    Files.createDirectories(target.getParent());
                    Files.write(temporary, result.packed);
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                    next += result.packed.length;
                }
            }
        } finally {
            workers.shutdownNow();
        }
        try(var generated=Files.walk(output)){
            for(var path:generated.filter(Files::isRegularFile).toList()){
                String name=output.relativize(path).toString().replace('\\','/');
                if((name.endsWith(".xz") || name.endsWith(".bmr")) && !written.contains(name))Files.delete(path);
            }
        }
        var manifest=new StringBuilder("{\"schema\":1,\"originalBytes\":").append(old).append(",\"selectedBytes\":").append(next)
                .append(",\"decodedBytesVerified\":").append(raw).append(",\"filesVerified\":").append(count).append(",\"converted\":[");
        boolean first=true;for(var name:selected){if(!first)manifest.append(',');manifest.append('"').append(name).append('"');first=false;}
        manifest.append("]}");Files.writeString(output.resolveSibling("compactMapManifest.json"),manifest);
        System.out.println("VERIFIED exactMaps="+count+" xzFiles="+selected.size()+" originalBytes="+old+" selectedBytes="+next);
    }
    private static void verify(Path jar,Path root)throws Exception{
        int count=0,compact=0;long bytes=0;var expected=new HashSet<String>();
        try(var archive=new ZipFile(jar.toFile())){
            var reader = new MapResources.Reader(path -> {
                var entry = archive.getEntry(path);
                return entry == null ? null : archive.getInputStream(entry);
            });
            for(var file:inputs(root)){
                String name=root.relativize(file).toString().replace('\\','/'),encoded=MapResources.compactName(name);
                boolean xz=archive.getEntry(encoded)!=null;
                if(xz&&archive.getEntry(name)!=null)throw new IOException("Both map encodings shipped: "+name);
                var region = MapResources.region(name);
                boolean grouped = region != null && archive.getEntry(region.name()) != null;
                if (grouped && (xz || archive.getEntry(name)!=null)) throw new IOException("Duplicate grouped tile: " + name);
                expected.add(grouped ? region.name() : xz ? encoded : name);
                byte[] original=MapResources.decode(Files.newInputStream(file),false);
                byte[] restored=reader.read(name);
                if(!Arrays.equals(original,restored))throw new IOException("Packaged map differs: "+name);
                if(xz || grouped)compact++;count++;bytes+=original.length;
            }
            var entries=archive.entries();while(entries.hasMoreElements()){
                String name=entries.nextElement().getName();
                if((name.endsWith(".xz")||name.endsWith(".bmr")||MapResources.supported(name))&&!expected.contains(name))throw new IOException("Unexpected compressed map: "+name);
            }
        }
        System.out.println("VERIFIED exactMaps="+count+" xzFiles="+compact+" decodedBytes="+bytes);
    }
}
