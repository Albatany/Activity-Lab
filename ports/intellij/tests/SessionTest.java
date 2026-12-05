package lab.activity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.function.IntPredicate;

public final class SessionTest {
    private static final int INTERVAL = 15_000;
    private static final String MODE = "Test \"mode\"\\local\nrotation";

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static Catalog.Profile profile(String name) {
        return Catalog.profiles().stream().filter(p -> p.label().equals(name)).findFirst().orElseThrow();
    }

    private static final class Buffer implements SessionRun.Buffer {
        final Path file;
        final String original;
        String text;
        long stamp;
        int saves;

        Buffer(Path file) throws IOException {
            this.file = file;
            original = Files.readString(file);
            text = original;
        }
        public String text() { return text; }
        public long stamp() { return stamp; }
        public void replace(int from, int to, String insert) {
            text = text.substring(0, from) + insert + text.substring(to);
            stamp++;
        }
        public void save() throws IOException {
            Files.writeString(file, text);
            saves++;
        }
        public void reveal(int offset) { check(offset >= 0 && offset <= text.length(), "cursor out of bounds"); }
    }

    private static final class Timer {
        final int ms;
        final Runnable run;
        boolean enabled = true;
        Timer(int ms, Runnable run) { this.ms = ms; this.run = run; }
    }

    private static final class Host implements SessionRun.Host {
        final Map<Path, Buffer> buffers = new LinkedHashMap<>();
        final List<Path> visits = new ArrayList<>();
        final List<Timer> timers = new ArrayList<>();
        Path report;
        Exception error;
        int finished;

        public Buffer open(Path file) throws IOException {
            visits.add(file);
            if (!buffers.containsKey(file)) buffers.put(file, new Buffer(file));
            return buffers.get(file);
        }
        public Runnable later(int ms, Runnable action) {
            Timer timer = new Timer(ms, action);
            timers.add(timer);
            return () -> timer.enabled = false;
        }
        public void changed() {}
        public void finished(String reason, Path report, Exception ex) {
            finished++;
            this.report = report;
            error = ex;
        }
        void fire(IntPredicate due) {
            Timer timer = timers.stream().filter(t -> t.enabled && due.test(t.ms)).findFirst().orElseThrow();
            timer.enabled = false;
            timer.run.run();
        }
        void next() { fire(ms -> ms == INTERVAL); }
        void frame() { fire(ms -> ms < INTERVAL); }
        void drainFrames() {
            int frames = 0;
            while (timers.stream().anyMatch(t -> t.enabled && t.ms < INTERVAL)) {
                check(++frames < 10_000, "animation failed to finish");
                frame();
            }
        }
        Buffer current() { return buffers.get(visits.getLast()); }
        void verifyStopped(SessionRun run, Path folder, boolean failed) throws IOException {
            check(!run.running() && finished == 1, "session did not end exactly once");
            check((error != null) == failed, "unexpected session error state: " + error);
            check(report != null && Files.isRegularFile(report) && report.getParent().equals(run.folder()) && run.folder().getParent().equals(folder), "missing report");
            check(timers.stream().noneMatch(t -> t.enabled), "a timer remained active");
            int opens = visits.size();
            var snapshots = buffers.values().stream().map(Buffer::text).toList();
            // The event queue can deliver an already-cancelled callback.
            List.copyOf(timers).forEach(t -> t.run.run());
            run.stop("duplicate");
            check(visits.size() == opens && finished == 1, "stale callback reopened a session");
            check(buffers.values().stream().map(Buffer::text).toList().equals(snapshots), "edit after stop");
        }
    }

    private static SessionRun start(Path folder, Host host, List<Catalog.Profile> profiles, boolean shuffle,
                                    boolean automatic, boolean animated, int add, int remove, int minutes) throws IOException {
        var cfg = new SessionRun.Settings(profiles, MODE, shuffle, automatic, add, remove, animated, minutes, 15);
        var session = new SessionRun(cfg, folder, host);
        session.start();
        return session;
    }

    private static void automatic(Path folder) throws IOException {
        Files.createDirectory(folder);
        Path userSource = Files.writeString(folder.resolve("existing.py"), "print('keep')\n");
        Path userReport = Files.writeString(folder.resolve("session-report.json"), "{}\n");
        Host host = new Host();
        var run = start(folder, host, List.of(profile("JSON"), profile("SQL")), false, true, false, 4, 1, 0);
        check(host.visits.size() == 1, "first file should open immediately");
        Buffer json = host.current();
        check(!json.text.equals(json.original) && json.saves == 1, "first JSON visit");
        host.next();
        Buffer sql = host.current();
        check(!sql.file.equals(json.file), "second file should rotate");
        host.drainFrames();
        check(sql.text.contains("SELECT") && sql.saves == 1, "SQL should be written in visible chunks");
        host.next();
        check(Files.readString(json.file).equals(json.original), "JSON was not cleared");
        host.next();
        check(Files.readString(sql.file).equals(sql.original), "SQL was not cleared");
        run.stop("Done");
        host.verifyStopped(run, folder, false);
        check(Files.readString(userSource).equals("print('keep')\n"), "existing source changed");
        check(Files.readString(userReport).equals("{}\n"), "existing report changed");
        check(host.visits.stream().allMatch(f -> f.getParent().equals(run.folder())), "sample outside its session folder");
    }

    private static void typed(Path folder, int add, int remove) throws IOException {
        Files.createDirectory(folder);
        Host host = new Host();
        var run = start(folder, host, List.of(profile("JSON")), false, false, false, add, remove, 0);
        host.next();
        run.stop("Done");
        host.verifyStopped(run, folder, false);
        check(host.current().saves == 2, "both typed visits must be saved");
    }

    private static void shuffled(Path folder) throws IOException {
        Files.createDirectory(folder);
        Host host = new Host();
        var run = start(folder, host, List.of(profile("JSON"), profile("SQL"), profile("Python")), true, false, false, 4, 1, 1);
        for (int i = 1; i < 6; i++) host.next();
        check(new HashSet<>(host.visits.subList(0, 3)).size() == 3, "duplicate within first round");
        check(new HashSet<>(host.visits.subList(3, 6)).size() == 3, "duplicate within second round");
        check(!host.visits.get(2).equals(host.visits.get(3)), "immediate repeat at round boundary");
        host.fire(ms -> ms == 60_000);
        host.verifyStopped(run, folder, false);
    }

    private static void interrupted(Path folder, boolean userEdit) throws IOException {
        Files.createDirectory(folder);
        Host host = new Host();
        var run = start(folder, host, List.of(profile("Python")), false, false, true, 4, 1, 0);
        host.frame();
        Buffer buffer = host.current();
        check(!buffer.text.equals(buffer.original) && buffer.saves == 0, "expected a partial edit");
        if (userEdit) {
            buffer.replace(buffer.text.length(), buffer.text.length(), "\n# user edit\n");
            String before = buffer.text;
            host.frame();
            check(buffer.text.equals(before) && buffer.saves == 0, "manual unsaved edit was reverted or saved");
        } else {
            run.stop("Stopped during animation");
            check(buffer.text.equals(buffer.original) && Files.readString(buffer.file).equals(buffer.original), "partial edit remained");
        }
        host.verifyStopped(run, folder, userEdit);
    }

    private static void oversized(Path folder) throws IOException {
        Files.createDirectory(folder);
        var huge = new Catalog.Profile("Large sample", ".txt", "Test", false, "Header\n", "",
                List.of("large"), List.of("é".repeat(300_000)));
        Host host = new Host();
        var run = start(folder, host, List.of(huge), false, false, false, 4, 1, 0);
        host.verifyStopped(run, folder, true);
        check(host.error.getMessage().contains("size limit"), "unexpected error: " + host.error);
        check(Files.readString(host.current().file).equals("Header\n"), "oversized content reached disk");
    }

    private static Map<Path,String> snapshot(Path directory) throws IOException {
        var result = new LinkedHashMap<Path,String>();
        try (var stream = Files.walk(directory)) {
            for (Path path : stream.filter(Files::isRegularFile).toList()) result.put(path, Files.readString(path));
        }
        return result;
    }

    private static void isolate(Path base) throws IOException {
        Files.createDirectory(base);
        Path existing = Files.writeString(base.resolve("Main.java"), "public class Main { public static void main(String[] args) { System.out.println(42); } }");
        Set<Path> folders = new HashSet<>();
        for (int i = 0; i < 2; i++) {
            var before = snapshot(base);
            Host host = new Host();
            boolean auto = i == 0;
            SessionRun session = start(base, host, List.of(profile("Java"), profile("JSON")), false, auto, false, 4, 1, 0);
            host.drainFrames();
            host.next(); host.next(); host.drainFrames();
            session.stop("Done");
            host.verifyStopped(session, base, false);
            check(folders.add(session.folder()), "folder reused");
            check(host.visits.stream().allMatch(p -> p.startsWith(session.folder())), "sample outside session");
            var after = snapshot(base);
            check(after.entrySet().containsAll(before.entrySet()), "a pre-existing file changed");
            check(after.keySet().stream().allMatch(p -> before.containsKey(p) || p.startsWith(session.folder())), "stray file");
        }
        try (var direct = Files.list(base)) {
            check(direct.allMatch(p -> p.equals(existing) || folders.contains(p)), "stray root entry");
        }
    }
    private static void replacedDirectory(Path base) throws IOException {
        Files.createDirectory(base);
        Host host = new Host();
        SessionRun session = start(base, host, List.of(profile("Python")), false, false, true, 4, 1, 0);
        Path active = session.folder();
        Path moved = Files.move(active, base.resolve("moved"));
        Files.createDirectory(active);
        Path replacement = Files.copy(moved.resolve(host.current().file.getFileName()), host.current().file);
        String original = Files.readString(replacement);
        host.drainFrames();
        check(!session.running() && host.error != null && host.report == null, "write into replaced folder");
        check(Files.readString(replacement).equals(original), "replacement was overwritten");
    }

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args[0]);
        isolate(root.resolve("workspace"));
        isolate(root.resolve(".vscode-activity-lab"));
        replacedDirectory(root.resolve("changed"));
        automatic(root.resolve("automatic"));
        typed(root.resolve("typed-balanced"), 4, 4);
        typed(root.resolve("typed-steady"), 4, 1);
        typed(root.resolve("typed-fast"), 8, 1);
        shuffled(root.resolve("rotation"));
        interrupted(root.resolve("stop"), false);
        interrupted(root.resolve("manual"), true);
        oversized(root.resolve("oversized"));
        System.out.println("Session tests passed for rotation, saves, deadlines, rollback, user edits and size limits.");
    }
}
