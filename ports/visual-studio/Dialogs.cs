using System;
using System.Collections.Generic;
using System.Drawing;
using System.Linq;
using System.Windows.Forms;
using System.Xml.Linq;
using ActivityLab.Core;
using Microsoft.VisualStudio.Settings;

namespace ActivityLab.VisualStudio
{
    internal sealed class Dialogs
    {
        private const string Collection = "ActivityLab";
        private readonly IWin32Window owner;
        private readonly WritableSettingsStore store;
        internal Profile[] Last = Array.Empty<Profile>();
        internal Dialogs(IWin32Window owner, WritableSettingsStore store)
        {
            this.owner = owner;
            this.store = store;
        }

        private Form Window(string title, string prompt, Control body)
        {
            var form = new Form {
                Text = title, StartPosition = FormStartPosition.CenterParent, MinimizeBox = false,
                MaximizeBox = false, ShowInTaskbar = false, ClientSize = new Size(530, 370),
                MinimumSize = new Size(390, 260), Font = SystemFonts.MessageBoxFont,
                AutoScaleMode = AutoScaleMode.Font, Padding = new Padding(12)
            };
            var table = new TableLayoutPanel { Dock = DockStyle.Fill, RowCount = 3, ColumnCount = 1 };
            table.RowStyles.Add(new RowStyle(SizeType.AutoSize));
            table.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
            table.RowStyles.Add(new RowStyle(SizeType.AutoSize));
            table.Controls.Add(new Label { AutoSize = true, Text = prompt, Margin = new Padding(0,0,0,8) },0,0);
            body.Dock = DockStyle.Fill;
            table.Controls.Add(body,0,1);
            var buttons = new FlowLayoutPanel { FlowDirection = FlowDirection.RightToLeft, Dock = DockStyle.Fill, AutoSize = true };
            var ok = new Button { Text = "OK", DialogResult = DialogResult.OK, AutoSize = true };
            var cancel = new Button { Text = "Cancel", DialogResult = DialogResult.Cancel, AutoSize = true };
            buttons.Controls.Add(cancel);
            buttons.Controls.Add(ok);
            table.Controls.Add(buttons,0,2);
            form.AcceptButton = ok;
            form.CancelButton = cancel;
            form.Controls.Add(table);
            return form;
        }

        private string Choose(string title, string prompt, IEnumerable<string> options)
        {
            var list = new ListBox { IntegralHeight = false };
            list.Items.AddRange(options.ToArray());
            if (list.Items.Count == 0) return null;
            list.SelectedIndex = 0;
            using (var form = Window(title, prompt, list))
            {
                list.DoubleClick += (_, __) => form.DialogResult = DialogResult.OK;
                return form.ShowDialog(owner) == DialogResult.OK ? list.SelectedItem as string : null;
            }
        }

        private string NamePreset()
        {
            var input = new TextBox { MaxLength = 120 };
            using (var form = Window("Save Preset", "Enter a name for this language selection.", input))
            {
                form.ClientSize = new Size(450,145);
                return form.ShowDialog(owner) == DialogResult.OK ? input.Text.Trim() : null;
            }
        }

        private T[] Search<T>(string title, T[] all, Func<T,string> label, bool multi, IEnumerable<T> initial)
        {
            var selected = new HashSet<T>(initial);
            var panel = new Panel();
            var search = new TextBox { Dock = DockStyle.Top, AccessibleName = "Search" };
            var rows = new CheckedListBox { Dock = DockStyle.Fill, IntegralHeight = false, CheckOnClick = multi };
            var single = new ListBox { Dock = DockStyle.Fill, IntegralHeight = false };
            ListBox list = multi ? (ListBox)rows : single;
            panel.Controls.Add(list);
            panel.Controls.Add(search);
            bool refreshing = false;
            var visible = new List<T>();
            Action refresh = () => {
                refreshing = true;
                list.BeginUpdate();
                try {
                    list.Items.Clear();
                    visible.Clear();
                    foreach (var item in all.Where(x => label(x).IndexOf(search.Text, StringComparison.CurrentCultureIgnoreCase) >= 0))
                    {
                        visible.Add(item);
                        if (multi) rows.Items.Add(label(item), selected.Contains(item));
                        else list.Items.Add(label(item));
                    }
                    if (visible.Count > 0) list.SelectedIndex = 0;
                } finally { list.EndUpdate(); refreshing = false; }
            };
            rows.ItemCheck += (_, e) => {
                if (refreshing) return;
                if (e.NewValue == CheckState.Checked) selected.Add(visible[e.Index]);
                else selected.Remove(visible[e.Index]);
            };
            search.TextChanged += (_, __) => refresh();
            refresh();
            using (var form = Window(title, multi ? "Search and check one or more languages." : "Search by role or language.", panel))
            {
                single.DoubleClick += (_, __) => form.DialogResult = DialogResult.OK;
                if (form.ShowDialog(owner) != DialogResult.OK) return Array.Empty<T>();
                return multi ? all.Where(selected.Contains).ToArray() :
                    (list.SelectedIndex < 0 ? Array.Empty<T>() : new[]{visible[list.SelectedIndex]});
            }
        }

        private XElement Presets()
        {
            if (!store.CollectionExists(Collection) || !store.PropertyExists(Collection,"Presets")) return new XElement("presets");
            return XElement.Parse(store.GetString(Collection,"Presets"));
        }
        private void Save(XElement presets)
        {
            if (!store.CollectionExists(Collection)) store.CreateCollection(Collection);
            store.SetString(Collection,"Presets",presets.ToString(SaveOptions.DisableFormatting));
        }
        private bool SelectLanguages(Settings cfg, out bool remember)
        {
            remember = false;
            var choices = new List<string> {"Pick Languages","Saved Presets","Professional Modes"};
            if (Last.Length > 0) choices.Insert(0,"Use Last Selection");
            string source = Choose("Activity Lab", "Choose your languages.", choices);
            if (source == null) return false;
            if (source == "Professional Modes")
            {
                var mode = Search("Professional Modes",Catalog.Modes,
                    x => x.Title+"  ·  "+x.Category+"  ·  "+string.Join(", ",x.Profiles.Select(p=>p.Label)),false,Array.Empty<Mode>()).FirstOrDefault();
                if (mode == null) return false;
                cfg.Mode=mode.Title; cfg.Profiles=mode.Profiles;
                return true;
            }
            if (source == "Use Last Selection") cfg.Profiles=Last;
            else if (source == "Saved Presets")
            {
                var presets = Presets();
                var entries = presets.Elements().OrderBy(x=>(string)x.Attribute("name"),StringComparer.OrdinalIgnoreCase).ToArray();
                if (entries.Length==0) { MessageBox.Show(owner,"Save a selection from Pick Languages first.","Activity Lab"); return false; }
                string name=Choose("Saved Presets","Choose a named selection.",entries.Select(x=>(string)x.Attribute("name")));
                if (name==null) return false;
                var entry=entries.First(x=>(string)x.Attribute("name")==name);
                var action=Choose("Saved Presets",name,new[]{"Use Preset","Delete Preset"});
                if (action=="Delete Preset" && MessageBox.Show(owner,"Delete “"+name+"”?","Delete Preset",MessageBoxButtons.YesNo)==DialogResult.Yes)
                { entry.Remove(); Save(presets); }
                if (action!="Use Preset") return false;
                cfg.Profiles=entry.Elements("language").Select(x=>Catalog.Profiles.Single(p=>p.Label==x.Value)).ToArray();
                cfg.Shuffle=cfg.Profiles.Length>1; cfg.Mode=name;
                return true;
            }
            else
            {
                cfg.Profiles = Search("Pick Languages",Catalog.Profiles,
                    p=>p.Label+"  ·  "+p.Extension+"  ·  "+p.Category,true,Last);
                if (cfg.Profiles.Length==0) return false;
                var action=Choose("Language selection","Choose how to keep this selection.",new[]{"Use Once","Save Preset"});
                if (action==null) return false;
                if (action=="Save Preset")
                {
                    var presets=Presets();
                    while (true)
                    {
                        var name=NamePreset();
                        if (name==null) return false;
                        if (name.Length!=0 && !presets.Elements().Any(x=>string.Equals((string)x.Attribute("name"),name,StringComparison.OrdinalIgnoreCase)))
                        {
                            presets.Add(new XElement("preset",new XAttribute("name",name),cfg.Profiles.Select(p=>new XElement("language",p.Label))));
                            Save(presets);
                            break;
                        }
                        MessageBox.Show(owner,"Enter a new, nonempty preset name.","Save Preset");
                    }
                }
            }
            cfg.Mode=cfg.Profiles.Length==1?"Single language":"Multiple languages";
            cfg.Shuffle=cfg.Profiles.Length>1; remember=true;
            return true;
        }

        internal Settings Configure(string current, string home, out string destination, out bool remember)
        {
            destination=null;
            var cfg=new Settings();
            if (!SelectLanguages(cfg,out remember)) return null;
            var output=Choose("Output behavior","What should happen on each visit?",new[]{"Automatic Deleted","Typed"});
            if (output==null) return null;
            cfg.Automatic=output=="Automatic Deleted";
            if (!cfg.Automatic)
            {
                var ratio=Choose("Edit pattern","Choose the growth ratio.",new[]{"Balanced (1:1)","Steady growth (4:1)","Fast growth (8:1)"});
                if (ratio==null) return null;
                cfg.Add=ratio.StartsWith("Fast",StringComparison.Ordinal)?8:4;
                cfg.Remove=ratio.StartsWith("Balanced",StringComparison.Ordinal)?4:1;
                var style=Choose("Typing style","How should new code appear?",new[]{"Instant","Animated Writing"});
                if (style==null) return null;
                cfg.Animated=style=="Animated Writing";
            }
            var duration=Choose("Session duration","Choose a time limit.",new[]{"5 minutes","15 minutes","30 minutes","60 minutes","120 minutes","240 minutes","360 minutes","480 minutes","Custom duration","Until stopped"});
            if (duration==null) return null;
            if (duration=="Custom duration")
            {
                var count=new NumericUpDown {Minimum=1,Maximum=480,Value=15};
                using (var form=Window("Custom duration","Minutes (1–480)",count))
                {
                    form.ClientSize=new Size(430,145);
                    if (form.ShowDialog(owner)!=DialogResult.OK) return null;
                    cfg.Minutes=(int)count.Value;
                }
            }
            else cfg.Minutes=duration=="Until stopped"?0:int.Parse(duration.Split(' ')[0]);
            var interval=Choose("Edit interval","Time between visits in seconds.",new[]{"15","30","60","120"});
            if (interval==null) return null;
            cfg.Seconds=int.Parse(interval);
            var currentChoice="Current Workspace  ·  "+current;
            var homeChoice=".vscode-activity-lab  ·  "+home;
            var selected=Choose("Start session in…","Select the parent folder for the new session.",current==null?new[]{homeChoice}:new[]{currentChoice,homeChoice});
            destination=selected==homeChoice?home:selected==currentChoice?current:null;
            return destination==null?null:cfg;
        }
    }
}
