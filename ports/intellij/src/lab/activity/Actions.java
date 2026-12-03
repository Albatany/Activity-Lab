package lab.activity;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAware;

public final class Actions {
    private Actions() {}
    public static final class Start extends AnAction implements DumbAware {
        @Override public void actionPerformed(AnActionEvent e) { var p=e.getProject(); if(p!=null) LabService.of(p).start(); }
    }
    public static final class Stop extends AnAction implements DumbAware {
        @Override public void actionPerformed(AnActionEvent e) { var p=e.getProject(); if(p!=null) LabService.of(p).stop(); }
    }
    public static final class Status extends AnAction implements DumbAware {
        @Override public void actionPerformed(AnActionEvent e) { var p=e.getProject(); if(p!=null) LabService.of(p).showStatus(); }
    }
}
