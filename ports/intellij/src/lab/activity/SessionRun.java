package lab.activity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static java.nio.file.StandardOpenOption.*;

/** All callbacks run on the IDE event thread. A queued timer also checks its session identity. */
public final class SessionRun {
    public record Settings(List<Catalog.Profile> profiles, String mode, boolean shuffle, boolean automatic,
                           int add, int remove, boolean animated, int minutes, int seconds) {
        public Settings {
            profiles = List.copyOf(profiles);
            if (profiles.isEmpty() || new HashSet<>(profiles).size() != profiles.size() ||
                minutes < 0 || minutes > 480 || !List.of(15, 30, 60, 120).contains(seconds))
                throw new IllegalArgumentException("Invalid session settings.");
            if (!automatic && !(add == 4 && (remove == 4 || remove == 1) || add == 8 && remove == 1))
                throw new IllegalArgumentException("Unknown edit ratio.");
        }
        String pattern() {
            return remove == 4 ? "Balanced (1:1)" : add == 4 ? "Steady growth (4:1)" : "Fast growth (8:1)";
        }
    }
    public interface Host {
        Buffer open(Path path) throws IOException;
        Runnable later(int ms, Runnable task);
        void changed();
        void finished(String reason, Path report, Exception error);
    }
    public interface Buffer {
        default boolean available() { return true; }
        String text();
        long stamp();
        void replace(int from, int to, String text) throws IOException;
        void save() throws IOException;
        void reveal(int offset);
    }
    private static final Runnable NONE = () -> {};
    private record Sample(Path path, Engine model) {}
    private final Settings cfg;
    private final Host host;
    private final Path folder;
    private final Map<Catalog.Profile,Sample> files = new LinkedHashMap<>();
    private final List<Catalog.Profile> round = new ArrayList<>();
    private long bytes, steps, added, removed, started, deadline;
    private int sequence;
    private boolean running;
    private Catalog.Profile current;
    private Edit pending;
    private Runnable cancelTick = NONE, cancelEnd = NONE, cancelFrame = NONE;

    public SessionRun(Settings cfg, Path folder, Host host) { this.cfg = cfg; this.folder = folder; this.host = host; }
    public boolean running() { return running; }

    public void start() throws IOException {
        if (started != 0) throw new IllegalStateException("This session has already started.");
        if (!Files.isDirectory(folder)) throw new IOException("The selected folder is unavailable.");
        try {
            for (var profile : cfg.profiles()) {
                Engine model = new Engine(profile);
                Path file = create(profile, model.text());
                files.put(profile, new Sample(file, model));
                bytes += size(model.text());
            }
        } catch (IOException | RuntimeException ex) {
            for (Sample f : files.values()) {
                try {
                    if (Files.isRegularFile(f.path, LinkOption.NOFOLLOW_LINKS) && Files.readString(f.path).equals(f.model.text()))
                        Files.delete(f.path);
                } catch (IOException cleanup) { ex.addSuppressed(cleanup); }
            }
            throw ex;
        }
        started = System.currentTimeMillis();
        running = true;
        if (cfg.minutes != 0) {
            deadline = started + cfg.minutes * 60000L;
            cancelEnd = host.later(cfg.minutes * 60000, () -> stop("Time limit reached."));
        }
        tick();
    }
    private Path create(Catalog.Profile profile, String content) throws IOException {
        for (int n = 0; n < 20; n++) {
            Path file = folder.resolve(profile.fileName());
            try { return Files.writeString(file, content, CREATE_NEW, WRITE); }
            catch (FileAlreadyExistsException collision) { /* Try a new filename. */ }
        }
        throw new IOException("Could not reserve a sample filename.");
    }
    private Catalog.Profile next() {
        if (!cfg.shuffle) return cfg.profiles.get((int)(steps % cfg.profiles.size()));
        if (round.isEmpty()) {
            round.addAll(cfg.profiles);
            Collections.shuffle(round);
            int last = round.size() - 1;
            if (last > 0 && round.get(last).equals(current)) Collections.swap(round, 0, last);
        }
        return round.remove(round.size() - 1);
    }
    private void tick() {
        if (!running) return;
        if (deadline != 0 && System.currentTimeMillis() >= deadline) { stop("Time limit reached."); return; }
        cancelTick = host.later(cfg.seconds * 1000, this::tick);
        if (pending != null) return;
        try {
            current = next();
            Sample f = files.get(current);
            if (!Files.isRegularFile(f.path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("The sample file was moved or replaced.");
            if (f.path.getFileSystem().supportedFileAttributeViews().contains("unix") &&
                ((Number)Files.getAttribute(f.path,"unix:nlink",LinkOption.NOFOLLOW_LINKS)).intValue() > 1)
                throw new IOException("The sample path now shares its contents with another file.");
            Buffer buffer = host.open(f.path);
            if (!buffer.text().equals(f.model.text())) throw changedFile();
            Engine.Batch batch = f.model.next(cfg.automatic, cfg.add, cfg.remove, () -> ++sequence);
            if (size(batch.text()) > 2_000_000 || bytes - size(f.model.text()) + size(batch.text()) > 10_000_000)
                throw new IOException("The session reached its size limit (2 MB per file or 10 MB total).");
            pending = new Edit(buffer, f.model, batch);
            host.changed();
            pending.begin();
        } catch (Exception ex) { finish("Editing stopped.", ex); }
    }
    private static IOException changedFile() { return new IOException("The sample changed outside Activity Lab. Your edits were kept."); }
    private static int size(String text) { return text.getBytes(StandardCharsets.UTF_8).length; }
    private record Patch(int from, int to, String insert) {
        static Patch between(String before, String after) {
            int start = 0, end = before.length(), tail = after.length();
            while (start < end && start < tail && before.charAt(start) == after.charAt(start)) start++;
            while (end > start && tail > start && before.charAt(end-1) == after.charAt(tail-1)) { end--; tail--; }
            return new Patch(start, end, after.substring(start, tail));
        }
    }

    private final class Edit {
        final Buffer buffer;
        final Engine model;
        final Engine.Batch batch;
        final String original;
        long stamp;
        Patch addition;
        int position;
        String base;
        boolean owned;
        Edit(Buffer buffer, Engine model, Engine.Batch batch) {
            this.buffer = buffer; this.model = model; this.batch = batch;
            original = model.text(); stamp = buffer.stamp(); base = original;
        }
        void ensureOwned() throws IOException { if (buffer.stamp() != stamp) throw changedFile(); }
        void replace(Patch p) throws IOException {
            ensureOwned();
            if (p.from == p.to && p.insert.isEmpty()) return;
            buffer.replace(p.from, p.to, p.insert);
            stamp = buffer.stamp(); owned = true;
        }
        void begin() throws IOException {
            boolean animate = cfg.automatic ? batch.added() > 0 && !current.json() : cfg.animated;
            if (!animate) {
                replace(Patch.between(original, batch.text()));
                base = batch.text();
                commit();
                return;
            }
            replace(Patch.between(original, batch.base()));
            base = batch.base();
            if (!buffer.text().equals(base)) throw changedFile();
            addition = Patch.between(base, batch.text());
            frame();
        }
        void frame() {
            if (pending != this || !running) return;
            try {
                if (!buffer.available()) throw new IOException("The sample editor closed during typing.");
                ensureOwned();
                if (position < addition.insert.length()) {
                    int end = Math.min(addition.insert.length(), position + (cfg.automatic ? 8 : 1));
                    if (end < addition.insert.length() && Character.isHighSurrogate(addition.insert.charAt(end-1))) end++;
                    int from = addition.from + position;
                    replace(new Patch(from, position == 0 ? addition.to : from, addition.insert.substring(position,end)));
                    position = end;
                    buffer.reveal(addition.from + position);
                } else if (position == 0 && addition.to != addition.from) {
                    replace(addition);
                    base = batch.text(); addition = null;
                }
                if (addition == null || position == addition.insert.length()) { commit(); return; }
                int delay = cfg.automatic ? 60 : ThreadLocalRandom.current().nextInt(16,46);
                cancelFrame = host.later(delay, this::frame);
            } catch (Exception ex) { finish("Editing stopped.", ex); }
        }
        void commit() throws IOException {
            ensureOwned();
            if (!buffer.text().equals(batch.text())) throw changedFile();
            buffer.save();
            if (!buffer.text().equals(batch.text())) throw changedFile();
            bytes += size(batch.text()) - size(original);
            model.commit(batch); steps++; added += batch.added(); removed += batch.removed();
            pending = null; host.changed();
        }
        void rollback() throws IOException {
            if (!owned || buffer.stamp() != stamp) return;
            String expected = addition == null || position == 0 ? base :
                base.substring(0,addition.from) + addition.insert.substring(0,position) + base.substring(addition.to);
            if (buffer.text().equals(expected) && !expected.equals(original)) {
                replace(Patch.between(expected,original));
                buffer.save();
            }
        }
    }
    public void stop(String reason) { finish(reason, null); }
    private void finish(String reason, Exception error) {
        if (!running) return;
        running = false;
        cancelTick.run(); cancelEnd.run(); cancelFrame.run();
        Path report = null;
        try { if (pending != null) pending.rollback(); }
        catch (Exception ex) { if (error == null) error = ex; else error.addSuppressed(ex); }
        pending = null;
        try { report = report(reason); } catch (Exception ex) { if (error == null) error = ex; else error.addSuppressed(ex); }
        host.changed(); host.finished(reason, report, error);
    }
    public String currentLabel() { return current == null ? cfg.profiles.get(0).label() : current.label(); }
    public String details() {
        long elapsed = Math.max(0,System.currentTimeMillis()-started)/1000;
        String left = deadline == 0 ? "Until stopped" : Math.max(0,(deadline-System.currentTimeMillis()+59999)/60000) + " min left";
        String behavior = cfg.automatic ? "Automatic Deleted" : "Typed · " + cfg.pattern() + " · " + (cfg.animated ? "Animated Writing" : "Instant");
        return String.join("\n", cfg.mode, behavior, "Language: "+currentLabel(), "Steps: "+steps+"   +"+added+" / −"+removed,
            "Elapsed: "+elapsed/60+"m "+elapsed%60+"s · "+left, "Interval: "+cfg.seconds+"s", folder.toString());
    }
    private Path report(String reason) throws IOException {
        long stopped = System.currentTimeMillis();
        var list = new StringJoiner(",\n    ", "[\n    ", "\n  ]");
        files.forEach((p,f) -> list.add("{\"language\": "+quote(p.label())+", \"name\": "+quote(f.path.getFileName().toString())+"}"));
        String content = "{\n  \"type\": \"LOCAL_SYNTHETIC_TEST_REPORT\",\n  \"simulated_mode\": "+quote(cfg.mode)+
            ",\n  \"behavior\": "+quote(cfg.automatic?"automatic":"typed")+
            (cfg.automatic?"":",\n  \"pattern\": "+quote(cfg.pattern())+",\n  \"typing_style\": "+quote(cfg.animated?"character":"instant"))+
            ",\n  \"files\": "+list+",\n  \"interval_seconds\": "+cfg.seconds+
            ",\n  \"started_at\": "+quote(Instant.ofEpochMilli(started).toString())+",\n  \"stopped_at\": "+quote(Instant.ofEpochMilli(stopped).toString())+
            ",\n  \"elapsed_wall_clock_seconds\": "+(stopped-started)/1000+",\n  \"synthetic_steps\": "+steps+
            ",\n  \"synthetic_additions\": "+added+",\n  \"synthetic_deletions\": "+removed+",\n  \"reason\": "+quote(reason)+"\n}\n";
        return Files.writeString(folder.resolve("activity-lab-"+UUID.randomUUID()+"-report.json"),content,CREATE_NEW,WRITE);
    }
    private static String quote(String s) {
        var out = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32) out.append(String.format("\\u%04x",(int)c));
            else out.append(c);
        }
        return out.append('"').toString();
    }
}
