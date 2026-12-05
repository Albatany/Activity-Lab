package lab.activity.eclipse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;

import org.eclipse.core.resources.*;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.jdt.core.*;
import org.eclipse.jdt.launching.JavaRuntime;

/** A new project, with its own classpath and output directory, in the selected destination. */
final class SessionProject {
    static IProject open(Path folder, boolean java) throws IOException {
        var workspace = ResourcesPlugin.getWorkspace();
        IWorkspaceRoot root = workspace.getRoot();
        IProject project = root.getProject(folder.getFileName().toString());
        if (project.exists() || Files.exists(folder.resolve(".project")))
            throw new IOException("A project already exists with the new session name.");
        try {
            var description = workspace.newProjectDescription(project.getName());
            if (!root.getLocation().toFile().toPath().toRealPath().equals(folder.getParent()))
                description.setLocationURI(folder.toUri());
            if (java) {
                description.setNatureIds(new String[]{JavaCore.NATURE_ID});
                var builder = description.newCommand();
                builder.setBuilderName(JavaCore.BUILDER_ID);
                description.setBuildSpec(new ICommand[]{builder});
            }
            workspace.run(monitor -> {
                project.create(description, monitor);
                project.open(monitor);
                project.refreshLocal(IResource.DEPTH_INFINITE, monitor);
                if (java) {
                    var jp = JavaCore.create(project);
                    var options = new HashMap<String,String>();
                    JavaCore.setComplianceOptions(JavaCore.VERSION_17, options);
                    jp.setOptions(options);
                    var entries = new IClasspathEntry[]{
                        JavaCore.newSourceEntry(project.getFolder("src").getFullPath()),
                        JavaCore.newContainerEntry(JavaRuntime.newDefaultJREContainerPath())
                    };
                    jp.setRawClasspath(entries, project.getFolder("bin").getFullPath(), monitor);
                }
            }, root, IWorkspace.AVOID_UPDATE, null);
            return project;
        } catch (CoreException e) {
            throw new IOException(e.getStatus().getMessage(), e);
        }
    }
    private SessionProject() {}
}
