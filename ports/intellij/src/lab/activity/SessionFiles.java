package lab.activity;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

/** Claims a fresh child of the selected destination; all generated paths are relative to it. */
final class SessionFiles {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuuMMdd_HHmmss",Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    final Path folder;
    final String packageName;
    private Path javaSources;
    private final Map<Path,Object> directories = new LinkedHashMap<>();
    private final Map<Path,Object> files = new LinkedHashMap<>();

    SessionFiles(Path destination) throws IOException {
        Path base = destination.toRealPath();
        if (!Files.isDirectory(base)) throw new IOException("The selected folder is unavailable.");
        String timestamp = DATE.format(Instant.now());
        Path claimed;
        String id;
        while (true) {
            id = timestamp + "_" + UUID.randomUUID().toString().replace("-", "");
            claimed = base.resolve("ActivityLab_" + id);
            try { Files.createDirectory(claimed); break; }
            catch (FileAlreadyExistsException collision) { /* Reserve a fresh name. */ }
        }
        folder = claimed;
        packageName = "activitylab.s" + id;
        rememberDirectory(folder);
    }

    private static Object key(BasicFileAttributes a) {
        return a.fileKey() == null ? a.creationTime() : a.fileKey();
    }
    private static BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
    }
    private void rememberDirectory(Path dir) throws IOException {
        var a = attributes(dir);
        if (!a.isDirectory() || !dir.equals(dir.toRealPath()))
            throw new IOException("The session directory was replaced.");
        directories.put(dir, key(a));
    }
    private void checkDirectory(Path dir) throws IOException {
        if (!dir.equals(folder)) checkDirectory(dir.getParent());
        var a = attributes(dir);
        if (!a.isDirectory() || !key(a).equals(directories.get(dir)) || !dir.equals(dir.toRealPath()))
            throw new IOException("The session directory was moved or replaced.");
    }
    private Path newDirectory(Path parent, String name) throws IOException {
        checkDirectory(parent);
        Path child = Files.createDirectory(parent.resolve(name));
        rememberDirectory(child);
        return child;
    }
    Path write(Path parent, String name, String content) throws IOException {
        checkDirectory(parent);
        Path file = parent.resolve(name);
        if (!file.getParent().equals(parent)) throw new IOException("Invalid sample filename.");
        Files.writeString(file, content, CREATE_NEW, WRITE);
        files.put(file, key(attributes(file)));
        return file;
    }

    Catalog.Profile prepareJava(Catalog.Profile original) throws IOException {
        Path src = newDirectory(folder, "src");
        Path root = newDirectory(src, "activitylab");
        javaSources = newDirectory(root, packageName.substring("activitylab.".length()));
        String declaration = "package " + packageName + ";\n\n";
        write(javaSources, "Main.java", declaration + """
                public final class Main {
                    public static void main(String[] args) {
                        System.out.println("Generated Java samples: " + Samples.class.getDeclaredClasses().length);
                    }
                }
                """);
        // The package and wrapper belong to the frame, so clearing the sample still leaves a runnable program.
        return new Catalog.Profile(original.label(), original.ext(), original.category(), false,
                declaration + original.header() + "final class Samples {\n", "}\n", original.stems(), original.forms());
    }
    Path sample(Catalog.Profile profile, String content) throws IOException {
        if (profile.label().equals("Java")) return write(javaSources, "Samples.java", content);
        for (int n = 0; n < 20; n++) {
            try { return write(folder, profile.fileName(), content); }
            catch (FileAlreadyExistsException collision) { /* Try another generated name. */ }
        }
        throw new IOException("Could not reserve a sample filename.");
    }
    void checkSample(Path file, boolean justSaved) throws IOException {
        checkDirectory(file.getParent());
        var a = attributes(file);
        if (!a.isRegularFile() || !justSaved && !key(a).equals(files.get(file)))
            throw new IOException("The sample file was moved or replaced.");
        if (file.getFileSystem().supportedFileAttributeViews().contains("unix") &&
            ((Number) Files.getAttribute(file, "unix:nlink", NOFOLLOW_LINKS)).intValue() != 1)
            throw new IOException("The sample path shares its contents with another file.");
        // A successful IDE save can replace the inode atomically.
        if (justSaved) files.put(file, key(a));
    }
}
