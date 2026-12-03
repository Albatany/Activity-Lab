package lab.activity;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.*;
import java.awt.*;
import javax.swing.*;
import java.net.URL;

public final class LabWidgetFactory implements StatusBarWidgetFactory {
    private static final String ID = "ActivityLabSession";
    public String getId() { return ID; }
    public String getDisplayName() { return "Activity Lab"; }
    public boolean isAvailable(Project project) { return true; }
    public boolean canBeEnabledOn(StatusBar bar) { return true; }
    public StatusBarWidget createWidget(Project project) { return new Widget(LabService.of(project)); }
    public void disposeWidget(StatusBarWidget widget) { widget.dispose(); }
    private static final class Widget implements CustomStatusBarWidget {
        final LabService service;
        final JButton button = new JButton();
        final Runnable update = this::refresh;
        Widget(LabService service) {
            this.service = service;
            URL icon = Widget.class.getResource("status.png");
            if (icon != null) button.setIcon(new ImageIcon(icon));
            button.setMargin(new Insets(0,3,0,3)); button.setBorderPainted(false); button.setContentAreaFilled(false);
            button.addActionListener(e -> com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(service::toggle));
        }
        public String ID() { return ID; }
        public JComponent getComponent() { return button; }
        public void install(StatusBar statusBar) { service.onChange(update); refresh(); }
        public void dispose() { service.unsubscribe(update); }
        public StatusBarWidget.WidgetPresentation getPresentation() { return null; }
        void refresh() {
            button.setText(service.label());
            button.setToolTipText("<html>"+Setup.escape(service.details()).replace("\n","<br>")+"</html>");
            button.getAccessibleContext().setAccessibleName(service.running() ? "Stop Activity Lab session" : "Start Activity Lab session");
        }
    }
}
