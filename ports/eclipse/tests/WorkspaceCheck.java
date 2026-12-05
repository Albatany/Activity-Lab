package lab.activity.eclipse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import lab.activity.Catalog;
import lab.activity.SessionRun;
import org.eclipse.core.resources.*;
import org.eclipse.equinox.app.IApplication;
import org.eclipse.equinox.app.IApplicationContext;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jface.text.*;

/** Runs in the tested bundle's class loader, inside an installed Eclipse IDE. */
public final class WorkspaceCheck implements IApplication {
    private final ArrayDeque<Runnable> frames = new ArrayDeque<>();
    private Runnable tick;
    private IProject project;
    private Path report;
    private Exception failure;

    public Object start(IApplicationContext context) throws Exception {
        Path workspace = ResourcesPlugin.getWorkspace().getRoot().getLocation().toFile().toPath().toRealPath();
        Path home = Path.of(System.getProperty("activitylab.test.home")).toRealPath();
        Path baseline = Files.createDirectory(workspace.resolve("Original"));
        Path src = Files.createDirectory(baseline.resolve("src"));
        Files.writeString(src.resolve("Main.java"),
                "public class Main {public static void main(String[] args){System.out.println(42);}}");
        IProject original = SessionProject.open(baseline,true);
        check("42".equals(run(original,"Main")), "original Java program");
        var originalFiles = snapshot(baseline);
        var javaProfile = Catalog.profiles().stream().filter(p -> p.label().equals("Java")).findFirst().orElseThrow();
        check(Catalog.profiles().size() == 141 && Catalog.modes().size() == 44, "catalog");
        for (Path base : List.of(workspace, home)) {
            Map<String,byte[]> previous = Map.of();
            Path last = null;
            for (boolean automatic : List.of(false,true)) {
                var cfg = new SessionRun.Settings(List.of(javaProfile),"Pick Languages",false,automatic,4,1,false,0,15);
                var session = new SessionRun(cfg,base,host());
                var before = names(base);
                session.start();
                drain();
                check(session.running() && project.isOpen() && project.hasNature(JavaCore.NATURE_ID),"JDT project");
                if (automatic) { tick.run(); drain(); }
                session.stop("Session stopped.");
                if (failure != null) throw failure;
                Path folder = session.folder();
                check(folder.getParent().equals(base) && folder.equals(project.getLocation().toFile().toPath()),"destination");
                var after = names(base);
                after.removeAll(before);
                check(after.equals(java.util.Set.of(folder.getFileName().toString())),"one new session, no loose files");
                check(report != null && report.getParent().equals(folder) && Files.readString(report).contains("Samples.java"),"report");
                check(Files.isRegularFile(folder.resolve(".project")) && Files.isRegularFile(folder.resolve(".classpath")),"project metadata");
                Path main;
                try (var paths = Files.walk(folder.resolve("src"))) {
                    main = paths.filter(p -> p.getFileName().toString().equals("Main.java")).findFirst().orElseThrow();
                }
                String pkg = Files.readAllLines(main).get(0).replace("package ","").replace(";","");
                String text = run(project, pkg + ".Main");
                check(text.startsWith("Generated Java samples: "),text);
                int count = Integer.parseInt(text.substring(text.lastIndexOf(' ') + 1));
                check(automatic ? count == 0 : count > 0, text);
                if (last != null) same(previous, snapshot(last));
                previous = snapshot(folder);
                last = folder;
                check("42".equals(run(original,"Main")),"baseline build after simulation");
                same(originalFiles,snapshot(baseline));
                System.out.println("PASS: " + (base.equals(home)?"home":"workspace") + " / " + (automatic?"clear":"typed") + " / " + text);
            }
        }
        return IApplication.EXIT_OK;
    }
    private SessionRun.Host host() {
        frames.clear(); tick = null; report = null; failure = null;
        return new SessionRun.Host() {
            public void prepared(Path folder,boolean java) throws IOException { project = SessionProject.open(folder,java); }
            public Runnable later(int ms,Runnable task) {
                if (ms == 15000) { tick = task; return () -> {}; }
                frames.add(task); return () -> frames.remove(task);
            }
            public void changed() {}
            public void finished(String reason,Path path,Exception error) { report = path; failure = error; }
            public SessionRun.Buffer open(Path file) throws IOException {
                Document document = new Document(Files.readString(file));
                return new SessionRun.Buffer() {
                    public String text() { return document.get(); }
                    public long stamp() { return document.getModificationStamp(); }
                    public void replace(int from,int to,String value) throws IOException {
                        try { document.replace(from,to-from,value); }
                        catch (BadLocationException e) { throw new IOException(e); }
                    }
                    public void save() throws IOException { Files.writeString(file,document.get()); }
                    public void reveal(int index) {}
                };
            }
        };
    }
    private void drain() { while (!frames.isEmpty()) frames.removeFirst().run(); }
    private static java.util.Set<String> names(Path root) throws IOException {
        try (var files = Files.list(root)) {
            return files.map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toSet());
        }
    }
    private static Map<String,byte[]> snapshot(Path root) throws IOException {
        Map<String,byte[]> files = new TreeMap<>();
        try (var paths = Files.walk(root)) {
            for (var p : paths.filter(Files::isRegularFile).toList()) files.put(root.relativize(p).toString(), Files.readAllBytes(p));
        }
        return files;
    }
    private static void same(Map<String,byte[]> expected, Map<String,byte[]> actual) {
        check(expected.keySet().equals(actual.keySet()),"previous files");
        expected.forEach((key,value) -> check(Arrays.equals(value,actual.get(key)),key));
    }
    private static void check(boolean ok,String label) { if (!ok) throw new AssertionError(label); }
    private String run(IProject p,String name) throws Exception {
        p.refreshLocal(IResource.DEPTH_INFINITE,null);
        p.build(IncrementalProjectBuilder.FULL_BUILD,null);
        for (var marker : p.findMarkers(IMarker.PROBLEM,true,IResource.DEPTH_INFINITE))
            check(marker.getAttribute(IMarker.SEVERITY,0) != IMarker.SEVERITY_ERROR, marker.getAttribute(IMarker.MESSAGE,"compiler error"));
        String cmd = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin",cmd).toString(),
                    "-cp",p.getFolder("bin").getLocation().toOSString(),name).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim();
        check(process.waitFor() == 0,output);
        return output;
    }
    public void stop() {}
}
