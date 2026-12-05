package lab.activity;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import java.awt.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.Timer;

/** One controller and remembered language selection per project window. */
public final class LabService implements SessionRun.Host, Disposable {
    private final Project project;
    private SessionRun active;
    private List<Catalog.Profile> last = List.of();
    private final Set<Runnable> listeners = new HashSet<>();
    private boolean choosing, disposed;
    public LabService(Project project) { this.project = project; }
    static LabService of(Project p) { return p.getService(LabService.class); }
    boolean running() { return active != null && active.running(); }
    Component owner() { return KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow(); }
    void toggle() { if (running()) stop(); else start(); }
    void start() {
        if (disposed || choosing) return;
        if (running()) { showStatus(); return; }
        choosing = true;
        try {
            var roots = new LinkedHashSet<Path>();
            if (project.getBasePath() != null) roots.add(Path.of(project.getBasePath()));
            for (VirtualFile root : ProjectRootManager.getInstance(project).getContentRoots()) {
                if (root.isInLocalFileSystem()) roots.add(Path.of(root.getPath()));
            }
            var request = new Setup(owner(),last).run(roots.stream().filter(Files::isDirectory).toList());
            if (request == null || disposed || project.isDisposed()) return;
            Path folder = request.folder();
            if (request.home()) {
                Files.createDirectories(folder);
                if (Files.isSymbolicLink(folder)) throw new IOException("The Activity Lab home folder is a symbolic link.");
            }
            SessionRun session = new SessionRun(request.settings(),folder.toRealPath(),this);
            active = session;
            session.start();
            if (request.remember() && session.running()) last = request.settings().profiles();
        } catch (Exception ex) {
            if (active != null && active.running()) active.stop("Setup error.");
            active = null; changed();
            JOptionPane.showMessageDialog(owner(),ex.getMessage(),"Activity Lab could not start",JOptionPane.ERROR_MESSAGE);
        } finally { choosing = false; }
    }
    void stop() { if (running()) active.stop("Session stopped."); else showStatus(); }
    void showStatus() { JOptionPane.showMessageDialog(owner(),details(),"Activity Lab",JOptionPane.INFORMATION_MESSAGE); }
    String label() { return running() ? "Activity Lab · "+active.currentLabel() : "Activity Lab"; }
    String details() { return running() ? active.details() : "Activity Lab is idle. Click Activity Lab to start a local editing session."; }
    void onChange(Runnable listener) { listeners.add(listener); }
    void unsubscribe(Runnable listener) { listeners.remove(listener); }
    public void changed() { for (Runnable r : List.copyOf(listeners)) r.run(); }
    public Runnable later(int ms, Runnable action) {
        boolean[] live = {true};
        var timer = new Timer(ms, e -> ApplicationManager.getApplication().invokeLater(() -> {
            if (live[0] && !disposed && !project.isDisposed()) action.run();
        }));
        timer.setRepeats(false); timer.start(); return () -> { live[0] = false; timer.stop(); };
    }
    private Editor showFile(Path path) throws IOException {
        VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(path.toFile());
        if (file == null) throw new IOException("The IDE could not find "+path.getFileName()+".");
        Editor editor = FileEditorManager.getInstance(project).openTextEditor(new OpenFileDescriptor(project,file),true);
        if (editor == null) throw new IOException("The IDE could not open a text editor for "+path.getFileName()+".");
        return editor;
    }
    public void prepared(Path folder, boolean hasJava) throws IOException {
        if (hasJava) writeJavaProject(folder);
    }
    static void writeJavaProject(Path folder) throws IOException {
        Files.writeString(folder.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>activitylab</groupId><artifactId>session</artifactId><version>1</version>
                  <properties>
                    <maven.compiler.source>17</maven.compiler.source><maven.compiler.target>17</maven.compiler.target>
                    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
                  </properties>
                  <build><sourceDirectory>src</sourceDirectory></build>
                </project>
                """, StandardOpenOption.CREATE_NEW);
    }
    public SessionRun.Buffer open(Path path) throws IOException {
        Editor editor = showFile(path);
        Document doc = editor.getDocument();
        if (!doc.isWritable()) throw new IOException("The sample is read-only: "+path.getFileName());
        return new SessionRun.Buffer() {
            public boolean available() { return !editor.isDisposed(); }
            public String text() { return doc.getText(); }
            public long stamp() { return doc.getModificationStamp(); }
            public void replace(int from,int to,String text) throws IOException {
                if (!doc.isWritable()) throw new IOException("The sample became read-only.");
                WriteCommandAction.runWriteCommandAction(project,"Activity Lab edit",null,() -> doc.replaceString(from,to,text));
            }
            public void save() throws IOException {
                var manager = FileDocumentManager.getInstance();
                manager.saveDocument(doc);
                if (manager.isDocumentUnsaved(doc)) throw new IOException("The IDE could not save "+path.getFileName()+".");
            }
            public void reveal(int offset) {
                if (!editor.isDisposed()) { editor.getCaretModel().moveToOffset(offset); editor.getScrollingModel().scrollToCaret(ScrollType.RELATIVE); }
            }
        };
    }
    public void finished(String reason, Path report, Exception error) {
        active = null; changed();
        if (disposed || project.isDisposed()) return;
        String text = error == null ? reason : reason+" "+error.getMessage();
        Object[] buttons = report == null ? new Object[]{"Close"} : new Object[]{"Close","Open Report"};
        var pane = new JOptionPane(text,error == null ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE,
                                   JOptionPane.DEFAULT_OPTION,null,buttons,buttons[0]);
        var dialog = pane.createDialog(owner(),"Activity Lab");
        dialog.setModal(false); dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        pane.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY,e -> {
            if (!dialog.isVisible()) return;
            Object value = e.getNewValue(); dialog.dispose();
            if (report != null && "Open Report".equals(value)) ApplicationManager.getApplication().invokeLater(() -> {
                if (disposed || project.isDisposed()) return;
                try { showFile(report); } catch (IOException ex) { JOptionPane.showMessageDialog(owner(),ex.getMessage()); }
            });
        });
        dialog.setVisible(true);
    }
    @Override public void dispose() {
        disposed = true;
        Runnable close = () -> { if (running()) active.stop("Extension closed."); listeners.clear(); };
        if (SwingUtilities.isEventDispatchThread()) close.run();
        else ApplicationManager.getApplication().invokeAndWait(close);
    }
}
