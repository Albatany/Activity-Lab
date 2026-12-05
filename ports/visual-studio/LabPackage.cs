using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;
using ActivityLab.Core;
using EnvDTE;
using Microsoft.VisualStudio;
using Microsoft.VisualStudio.Shell;
using Microsoft.VisualStudio.Shell.Interop;
using Microsoft.VisualStudio.Shell.Settings;
using Microsoft.VisualStudio.Settings;
using Timer = System.Windows.Forms.Timer;

namespace ActivityLab.VisualStudio
{
    [PackageRegistration(UseManagedResourcesOnly=true, AllowsBackgroundLoading=true)]
    [ProvideAutoLoad(UIContextGuids80.NoSolution, PackageAutoLoadFlags.BackgroundLoad)]
    [ProvideAutoLoad(UIContextGuids80.SolutionExists, PackageAutoLoadFlags.BackgroundLoad)]
    [Guid("F69760B2-C9E7-4EB3-8027-5CB0B405F424")]
    public sealed class LabPackage : AsyncPackage, IHost
    {
        private DTE ide;
        private TemporaryToolsMenu toolsMenu;
        private IVsSolution solution;
        private Dialogs dialogs;
        private Owner owner;
        private SessionRun current;
        private bool choosing, closing;

        private sealed class Owner : IWin32Window
        {
            public IntPtr Handle { get; }
            internal Owner(IntPtr handle) { Handle = handle; }
        }

        protected override async Task InitializeAsync(CancellationToken token, IProgress<ServiceProgressData> progress)
        {

            var automation = await GetServiceAsync(typeof(SDTE));
            var solutionService = await GetServiceAsync(typeof(SVsSolution));
            var shellService = await GetServiceAsync(typeof(SVsUIShell));
            await JoinableTaskFactory.SwitchToMainThreadAsync(token);
            ide = automation as DTE ?? throw new InvalidOperationException("Visual Studio automation is unavailable.");
            solution = solutionService as IVsSolution;
            var shell = shellService as IVsUIShell ?? throw new InvalidOperationException("The Visual Studio shell is unavailable.");
            ErrorHandler.ThrowOnFailure(shell.GetDialogOwnerHwnd(out IntPtr hwnd));
            owner = new Owner(hwnd);
            var store = new ShellSettingsManager(this).GetWritableSettingsStore(SettingsScope.UserSettings);
            dialogs = new Dialogs(owner,store);
            toolsMenu = new TemporaryToolsMenu(ide, Start,
                () => { if (current?.Running == true) current.Stop(); else Status(); }, Status);
        }

        private string Root()
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            if (solution != null && ErrorHandler.Succeeded(solution.GetSolutionInfo(out string directory,out _,out _))
                && !string.IsNullOrEmpty(directory) && Directory.Exists(directory)) return Path.GetFullPath(directory);
            string file = ide.Solution.FullName;
            if (string.IsNullOrEmpty(file)) return null;
            return Directory.Exists(file) ? Path.GetFullPath(file) : Path.GetDirectoryName(file);
        }

        private void Start()
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            if (choosing) return;
            if (current?.Running==true) { Status(); return; }
            choosing=true;
            try
            {
                string home = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),".vscode-activity-lab");
                var cfg=dialogs.Configure(Root(),home,out string destination,out bool remember);
                if (cfg==null) return;
                while (true)
                {
                    bool isHome=string.Equals(home,destination,StringComparison.OrdinalIgnoreCase);
                    if (isHome) Directory.CreateDirectory(home);
                    var run=new SessionRun(cfg,destination,this);
                    current=run;
                    try { run.Start(); }
                    catch (UnsafeDestinationException e) when (!isHome)
                    {
                        current=null;
                        if (MessageBox.Show(owner,e.Message+"\n\nUse "+home+" instead?","Activity Lab",
                            MessageBoxButtons.YesNo,MessageBoxIcon.Question)!=DialogResult.Yes) return;
                        destination=home;
                        continue;
                    }
                    if (remember && run.Running) dialogs.Last=(Profile[])cfg.Profiles.Clone();
                    break;
                }
            }
            catch (Exception e)
            {
                if (current?.Running!=true) current=null;
                MessageBox.Show(owner,e.Message,"Could not start Activity Lab",MessageBoxButtons.OK,MessageBoxIcon.Warning);
            }
            finally { choosing=false; }
        }

        private void Status()
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            MessageBox.Show(owner,current?.Running==true?current.Details:"Activity Lab is idle.","Activity Lab");
        }

        IBuffer IHost.Open(string path)
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            var window=ide.ItemOperations.OpenFile(path,EnvDTE.Constants.vsViewKindTextView);
            window.Activate();
            return new EditorBuffer(window.Document);
        }
        IDisposable IHost.Later(int milliseconds,Action callback)
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            var timer=new Timer {Interval=milliseconds};
            timer.Tick+=(_,__)=>{ timer.Dispose(); callback(); };
            timer.Start();
            return timer;
        }
        void IHost.Changed()
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            if (!closing) ide.StatusBar.Text=current?.Running==true ? "Activity Lab · "+current.Language : "Activity Lab · Idle";
        }
        void IHost.Finished(string reason,string reportPath,Exception error)
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            current=null;
            if (closing) return;
            var message=reason+(error==null?"":"\n"+error.Message);
            if (reportPath==null) { MessageBox.Show(owner,message,"Activity Lab"); return; }
            if (MessageBox.Show(owner,message+"\n\nOpen the session report?\n"+reportPath,"Activity Lab",
                MessageBoxButtons.YesNo,MessageBoxIcon.Information)==DialogResult.Yes)
            {
                try { ide.ItemOperations.OpenFile(reportPath,EnvDTE.Constants.vsViewKindTextView); }
                catch (Exception e) { MessageBox.Show(owner,e.Message,"Could not open the report"); }
            }
        }
        protected override void Dispose(bool disposing)
        {
            if (disposing && (toolsMenu != null || current?.Running == true))
            {
                JoinableTaskFactory.Run(async ()=>{
                    await JoinableTaskFactory.SwitchToMainThreadAsync();
                    closing=true;
                    current?.Stop("IDE closed.");
                    toolsMenu?.Dispose();
                    toolsMenu=null;
                });
            }
            base.Dispose(disposing);
        }
    }

    internal sealed class EditorBuffer : IBuffer
    {
        private readonly Document document;
        private readonly TextDocument text;
        private string observed;
        private long revision;
        internal EditorBuffer(Document document)
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            this.document=document;
            text=(TextDocument)document.Object("TextDocument");
            if (document.ReadOnly) throw new IOException("The session file is read-only.");
        }
        public string Text {
            get {
                ThreadHelper.ThrowIfNotOnUIThread();
                var value=text.StartPoint.CreateEditPoint().GetText(text.EndPoint).Replace("\r\n","\n");
                if (observed!=value) { observed=value; revision++; }
                return value;
            }
        }
        public long Stamp {
            get {
                ThreadHelper.ThrowIfNotOnUIThread();
                _ = Text;
                return revision;
            }
        }
        public bool Available {
            get { ThreadHelper.ThrowIfNotOnUIThread(); try { return document.Windows.Count>0; } catch (COMException) { return false; } }
        }
        private static void Location(string snapshot,int offset,out int line,out int column)
        {
            line=1;column=1;
            for (int i=0;i<offset;i++)
            { if(snapshot[i]=='\n') {line++;column=1;} else column++; }
        }
        public void Replace(int start,int end,string value)
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            string snapshot=Text;
            Location(snapshot,start,out int l1,out int c1);
            Location(snapshot,end,out int l2,out int c2);
            var a=text.StartPoint.CreateEditPoint();
            var b=text.StartPoint.CreateEditPoint();
            a.MoveToLineAndOffset(l1,c1);b.MoveToLineAndOffset(l2,c2);
            a.ReplaceText(b,value,(int)vsEPReplaceTextOptions.vsEPReplaceTextKeepMarkers);
        }
        public void Save()
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            if (document.Save()!=vsSaveStatus.vsSaveSucceeded) throw new IOException("Visual Studio could not save the session file.");
        }
        public void Reveal(int offset)
        {
            ThreadHelper.ThrowIfNotOnUIThread();
            Location(Text,offset,out int line,out int column);
            text.Selection.MoveToLineAndOffset(line,column);
            text.Selection.ActivePoint.TryToShow();
        }
    }
}
