using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using EnvDTE;
using Microsoft.VisualStudio.CommandBars;
using Microsoft.VisualStudio.Shell;

namespace ActivityLab.VisualStudio
{
    internal sealed class TemporaryToolsMenu : IDisposable
    {
        readonly List<CommandBarButton> buttons = new List<CommandBarButton>();
        readonly List<_CommandBarButtonEvents_ClickEventHandler> handlers = new List<_CommandBarButtonEvents_ClickEventHandler>();
        CommandBarPopup menu;
        internal TemporaryToolsMenu(DTE ide, Action start, Action stop, Action status)
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            var bars = (CommandBars)ide.CommandBars;
            var tools = bars["Tools"];
            try {
                menu = (CommandBarPopup)tools.Controls.Add(MsoControlType.msoControlPopup, Type.Missing, Type.Missing, Type.Missing, true);
                menu.Caption = "Activity Lab";
                Add("Start Session",start);
                Add("Stop Session",stop);
                Add("Show Status",status);
            }
            catch { Dispose(); throw; }
        }

        void Add(string caption, Action action)
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            var button = (CommandBarButton)menu.Controls.Add(MsoControlType.msoControlButton, Type.Missing, Type.Missing, Type.Missing,true);
            button.Caption = caption;
            button.Style = MsoButtonStyle.msoButtonCaption;
            _CommandBarButtonEvents_ClickEventHandler handler = (CommandBarButton sender, ref bool cancel) => {
                ThreadHelper.ThrowIfNotOnUIThread();
                cancel = true;
                action();
            };
            button.Click += handler;
            buttons.Add(button);
            handlers.Add(handler);
        }

        public void Dispose()
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            for (int i=0; i<buttons.Count;i++)
                try { buttons[i].Click -= handlers[i]; } catch(COMException) { /* IDE shutdown */ }
            buttons.Clear();
            handlers.Clear();
            if(menu != null) {
                try { menu.Delete(true); } catch(COMException) { /* The shell already released the temporary menu. */ }
                menu=null;
            }
        }
    }
}
