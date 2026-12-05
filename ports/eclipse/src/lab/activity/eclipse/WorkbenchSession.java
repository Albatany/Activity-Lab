package lab.activity.eclipse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import lab.activity.Catalog;
import lab.activity.SessionRun;
import org.eclipse.core.resources.*;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.text.*;
import org.eclipse.ui.*;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.texteditor.ITextEditor;

final class WorkbenchSession implements SessionRun.Host {
    private static final Map<IWorkbenchWindow,WorkbenchSession> windows = new IdentityHashMap<>();
    final Set<Runnable> listeners = new HashSet<>();
    private final IWorkbenchWindow window;
    private List<Catalog.Profile> last = List.of();
    private IProject project;
    private SessionRun active;
    private boolean choosing, closing;

    static WorkbenchSession of(IWorkbenchWindow window) {
        return windows.computeIfAbsent(window, WorkbenchSession::new);
    }
    private WorkbenchSession(IWorkbenchWindow window) {
        this.window = window;
        window.getShell().addDisposeListener(e -> {
            closing = true;
            if (running()) active.stop("Extension closed.");
            listeners.clear();
            windows.remove(window);
        });
    }
    boolean running() { return active != null && active.running(); }
    String label() { return running() ? "Activity Lab · " + active.currentLabel() : "Activity Lab"; }
    String details() { return running() ? active.details() : "Start a local editing session"; }
    void start() {
        if (choosing || closing) return;
        if (running()) { status(); return; }
        choosing = true;
        try {
            var setup = new Setup(window.getShell(), last).choose();
            if (setup == null || closing) return;
            Path base = setup.home() ? Path.of(System.getProperty("user.home"), ".vscode-activity-lab")
                    : ResourcesPlugin.getWorkspace().getRoot().getLocation().toFile().toPath();
            if (setup.home()) {
                Files.createDirectories(base);
                if (Files.isSymbolicLink(base)) throw new IOException("The Activity Lab home folder is a symbolic link.");
            }
            var session = new SessionRun(setup.settings(), base, this);
            active = session;
            session.start();
            if (session.running() && setup.remember()) last = setup.settings().profiles();
        } catch (Exception e) {
            if (running()) active.stop("Setup failed.");
            active = null; changed();
            if (!closing) MessageDialog.openError(window.getShell(),"Activity Lab",e.getMessage());
        } finally { choosing = false; }
    }
    void stop() { if (running()) active.stop("Session stopped."); else status(); }
    void status() { MessageDialog.openInformation(window.getShell(), "Activity Lab", details()); }
    @Override public void prepared(Path folder, boolean java) throws IOException { project = SessionProject.open(folder,java); }
    @Override public Runnable later(int ms, Runnable task) {
        var display = window.getShell().getDisplay();
        display.timerExec(ms, task);
        return () -> { if (!display.isDisposed()) display.timerExec(-1, task); };
    }
    @Override public void changed() { for (var listener : List.copyOf(listeners)) listener.run(); }
    private ITextEditor openEditor(Path path) throws IOException {
        var page = window.getActivePage();
        if (page == null) throw new IOException("The workbench window has no active page.");
        IFile resource = project.getFile(project.getLocation().toFile().toPath().relativize(path).toString().replace('\\','/'));
        try {
            resource.refreshLocal(IResource.DEPTH_ZERO, null);
            String id = path.toString().endsWith(".java") ? "org.eclipse.jdt.ui.CompilationUnitEditor" : "org.eclipse.ui.DefaultTextEditor";
            IEditorPart part = IDE.openEditor(page, resource, id, true);
            if (part instanceof ITextEditor editor) return editor;
            throw new IOException("Eclipse could not open a text editor for " + path.getFileName());
        } catch (CoreException e) { throw new IOException(e.getStatus().getMessage(),e); }
    }
    @Override public SessionRun.Buffer open(Path path) throws IOException {
        var editor = openEditor(path);
        if (editor.isDirty()) throw new IOException("The sample has unsaved edits.");
        var page = window.getActivePage();
        var input = editor.getEditorInput();
        IDocument doc = editor.getDocumentProvider().getDocument(input);
        if (!(doc instanceof IDocumentExtension4 revision)) throw new IOException("The editor cannot track document revisions.");
        return new SessionRun.Buffer() {
            public boolean available() { return page.findEditor(input) == editor; }
            public String text() { return doc.get(); }
            public long stamp() { return revision.getModificationStamp(); }
            public void replace(int from,int to,String value) throws IOException {
                if (!available() || !editor.isEditable()) throw new IOException("The sample editor closed or became read-only.");
                try { doc.replace(from,to-from,value); }
                catch (BadLocationException e) { throw new IOException("The sample changed during editing.", e); }
            }
            public void save() throws IOException {
                if (!available()) throw new IOException("The sample editor closed.");
                editor.doSave(null);
                if (editor.isDirty()) throw new IOException("Eclipse could not save the sample.");
            }
            public void reveal(int offset) { editor.selectAndReveal(offset,0); }
        };
    }
    @Override public void finished(String reason, Path report, Exception error) {
        active = null; changed();
        if (closing || window.getShell().isDisposed()) return;
        var title = "Activity Lab";
        String summary = error == null ? reason : reason + "\n" + error.getMessage();
        if (report == null) { MessageDialog.openWarning(window.getShell(),title,summary); return; }
        try {
            project.refreshLocal(IResource.DEPTH_ONE,null);
            var dialog = new MessageDialog(window.getShell(),title,null,summary + "\n\n" + report,
                    error == null ? MessageDialog.INFORMATION : MessageDialog.WARNING,
                    new String[]{"Close","Open Report"},0);
            if (dialog.open() == 1) openEditor(report);
        } catch (Exception ex) { MessageDialog.openError(window.getShell(),title,ex.getMessage()); }
    }
}
