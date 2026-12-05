package lab.activity.eclipse;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.menus.WorkbenchWindowControlContribution;

public final class StatusWidget extends WorkbenchWindowControlContribution {
    @Override protected Control createControl(Composite parent) {
        var session = WorkbenchSession.of(getWorkbenchWindow());
        var button = new Button(parent, SWT.FLAT);
        Runnable update = () -> {
            if (button.isDisposed()) return;
            button.setText(session.label());
            button.setToolTipText(session.details());
            button.requestLayout();
        };
        update.run();
        session.listeners.add(update);
        button.addDisposeListener(e -> session.listeners.remove(update));
        button.addListener(SWT.Selection, e -> { if (session.running()) session.stop(); else session.start(); });
        return button;
    }
}
