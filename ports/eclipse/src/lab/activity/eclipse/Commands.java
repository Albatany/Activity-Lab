package lab.activity.eclipse;

import org.eclipse.core.commands.*;
import org.eclipse.ui.handlers.HandlerUtil;

public final class Commands extends AbstractHandler {
    @Override public Object execute(ExecutionEvent event) throws ExecutionException {
        WorkbenchSession host = WorkbenchSession.of(HandlerUtil.getActiveWorkbenchWindowChecked(event));
        switch (event.getCommand().getId()) {
            case "activitylab.start" -> host.start();
            case "activitylab.stop" -> host.stop();
            case "activitylab.status" -> host.status();
        }
        return null;
    }
}
