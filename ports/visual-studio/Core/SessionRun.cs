using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;

namespace ActivityLab.Core
{
    public sealed class Settings
    {
        public Profile[] Profiles;
        public string Mode;
        public bool Shuffle, Automatic, Animated;
        public int Add, Remove, Minutes, Seconds;
        internal string Pattern => Remove == 4 ? "Balanced (1:1)" : Add == 4 ? "Steady growth (4:1)" : "Fast growth (8:1)";
    }

    // The host calls these methods on its editor thread. Positions refer to LF-normalized text.
    public interface IBuffer
    {
        string Text { get; }
        long Stamp { get; }
        bool Available { get; }
        void Replace(int start, int end, string text);
        void Save();
        void Reveal(int offset);
    }

    public interface IHost
    {
        IBuffer Open(string filename);
        IDisposable Later(int milliseconds, Action callback);
        void Changed();
        void Finished(string reason, string reportPath, Exception error);
    }

    public sealed class SessionRun
    {
        private readonly Settings settings;
        private readonly string destination;
        private readonly IHost host;
        private readonly Random random = new Random();
        private readonly List<Profile> round = new List<Profile>();
        private readonly Dictionary<Profile,Sample> samples = new Dictionary<Profile,Sample>();
        private SessionFiles storage;
        private IDisposable timer, deadlineTimer, animation;
        private DateTime started, deadline;
        private long bytes, steps, additions, deletions;
        private int sequence;
        private Profile current;
        private Edit edit;

        private sealed class Sample { internal string Path; internal Engine Model; internal string Prefix = ""; }
        private sealed class Edit
        {
            internal IBuffer Buffer;
            internal Sample File;
            internal Engine.Batch Batch;
            internal string Original, Base, Target, Expected;
            internal long Stamp;
            internal int Start, End, Count, Written;
        }

        public SessionRun(Settings settings, string destination, IHost host)
        {
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));
            this.destination = destination;
            this.host = host ?? throw new ArgumentNullException(nameof(host));
        }

        public bool Running { get; private set; }
        public string Folder => storage?.Folder;
        public string Language => current?.Label ?? settings.Profiles?.FirstOrDefault()?.Label;
        public string Details
        {
            get
            {
                int elapsed = (int)Math.Max(0,(DateTime.UtcNow-started).TotalSeconds);
                string duration = settings.Minutes == 0 ? "Until stopped" : Math.Max(0, (int)Math.Ceiling((deadline-DateTime.UtcNow).TotalMinutes)) + " min left";
                return string.Join("\n", settings.Mode, settings.Automatic ? "Automatic Deleted" :
                    "Typed · " + settings.Pattern + " · " + (settings.Animated ? "Animated Writing" : "Instant"),
                    "Language: " + Language, "Steps: " + steps + "   +" + additions + " / −" + deletions,
                    "Elapsed: " + elapsed/60 + "m " + elapsed%60 + "s · " + duration, "Interval: " + settings.Seconds + "s", Folder);
            }
        }
        public void Start()
        {
            if (storage != null) throw new InvalidOperationException("This session has already been started.");
            if (settings.Profiles == null || settings.Profiles.Length == 0 || settings.Profiles.Any(p => !Catalog.Profiles.Contains(p)) ||
                settings.Profiles.Distinct().Count() != settings.Profiles.Length || settings.Minutes < 0 || settings.Minutes > 480 ||
                !new[]{15,30,60,120}.Contains(settings.Seconds) ||
                (!settings.Automatic && !(settings.Add == 4 && (settings.Remove == 4 || settings.Remove == 1) ||
                    settings.Add == 8 && settings.Remove == 1))) throw new ArgumentException("Invalid session settings.");
            storage = new SessionFiles(destination);
            foreach (var profile in settings.Profiles)
            {
                var model = new Engine(profile,random.Next);
                string name = profile.Stems[random.Next(profile.Stems.Length)] + "_" + Guid.NewGuid().ToString("N").Substring(0,8) + profile.Extension;
                string prefix = "";
                if (profile.Label == "C#")
                {
                    string ns = "ActivityLab.Session_" + Guid.NewGuid().ToString("N");
                    prefix = "namespace " + ns + ";\n\n";
                    storage.WriteNew("ActivityLab.Session.csproj",
                        "<Project Sdk=\"Microsoft.NET.Sdk\">\n  <PropertyGroup><OutputType>Exe</OutputType><TargetFramework>net8.0</TargetFramework>" +
                        "<EnableDefaultCompileItems>false</EnableDefaultCompileItems></PropertyGroup>\n  <ItemGroup>" +
                        "<Compile Include=\"Program.cs\"/><Compile Include=\"" + name + "\"/></ItemGroup>\n</Project>\n");
                    storage.WriteNew("Program.cs",prefix +
                        "internal static class Program\n{\n    public static void Main()\n    {\n" +
                        "        int count = System.Array.FindAll(typeof(Program).Assembly.GetTypes(), t => t.Namespace == typeof(Program).Namespace && t != typeof(Program) && !t.IsNested).Length;\n" +
                        "        System.Console.WriteLine(\"Generated C# samples: \" + count);\n    }\n}\n");
                }
                var sample = new Sample { Model = model, Prefix = prefix, Path = storage.WriteNew(name,prefix + model.Text) };
                samples.Add(profile,sample);
                bytes += Size(prefix + model.Text);
            }
            started = DateTime.UtcNow;
            deadline = settings.Minutes == 0 ? DateTime.MaxValue : started.AddMinutes(settings.Minutes);
            Running = true;
            if (settings.Minutes > 0) deadlineTimer = host.Later(settings.Minutes * 60000, () => Stop("Time limit reached."));
            Tick();
        }

        private Profile Next()
        {
            if (!settings.Shuffle) return settings.Profiles[(int)(steps % settings.Profiles.Length)];
            if (round.Count == 0)
            {
                round.AddRange(settings.Profiles);
                for (int i = round.Count-1; i > 0; i--)
                {
                    int j = random.Next(i+1);
                    var tmp = round[j]; round[j] = round[i]; round[i] = tmp;
                }
                if (round.Count > 1 && round[0] == current)
                {
                    var tmp = round[1]; round[1] = round[0]; round[0] = tmp;
                }
            }
            var result = round[0]; round.RemoveAt(0); return result;
        }

        private void Tick()
        {
            if (!Running) return;
            if (DateTime.UtcNow >= deadline) { Stop("Time limit reached."); return; }
            try
            {
                timer = host.Later(settings.Seconds * 1000,Tick);
                if (edit != null) return;
                current = Next();
                Sample sample = samples[current];
                storage.Verify(sample.Path);
                var buffer = host.Open(sample.Path);
                string original = sample.Prefix + sample.Model.Text;
                if (buffer.Text != original || DiskText(sample.Path) != original) throw ChangedFile();
                var batch = sample.Model.Plan(settings.Automatic,settings.Add,settings.Remove,() => ++sequence);
                string target = sample.Prefix + batch.Text;
                if (Size(target) > 2000000 || bytes - Size(original) + Size(target) > 10000000)
                    throw new IOException("The session reached its size limit (2 MB per file or 10 MB total).");
                var step = new Edit { Buffer=buffer,File=sample,Batch=batch,Original=original,Expected=original,
                    Base=sample.Prefix + batch.Base,Target=target,Stamp=buffer.Stamp };
                edit = step;
                bool animated = settings.Automatic ? batch.Added > 0 && !current.Json : settings.Animated;
                if (!animated) { Apply(step,target); Commit(step); return; }
                Apply(step,step.Base);
                Difference(step.Base,target,out step.Start,out step.End,out step.Count);
                Frame(step);
            }
            catch (Exception e) { Finish("Editing stopped.",e); }
        }
        private static long Size(string s) => SessionFiles.Utf8.GetByteCount(s);
        private static string DiskText(string path) => File.ReadAllText(path).Replace("\r\n","\n");
        private static IOException ChangedFile() => new IOException("The sample changed outside Activity Lab. Your changes were kept.");
        private static void Difference(string from, string to, out int start, out int end, out int count)
        {
            start = 0;
            while (start < from.Length && start < to.Length && from[start] == to[start]) start++;
            end = from.Length;
            int right = to.Length;
            while (end > start && right > start && from[end-1] == to[right-1]) { end--; right--; }
            count = right-start;
        }
        private static void VerifyBuffer(Edit step)
        {
            if (!step.Buffer.Available || step.Buffer.Stamp != step.Stamp || step.Buffer.Text != step.Expected) throw ChangedFile();
        }
        private static void Replace(Edit step, int start, int end, string value)
        {
            VerifyBuffer(step);
            if (start == end && value.Length == 0) return;
            string next = step.Expected.Remove(start,end-start).Insert(start,value);
            step.Buffer.Replace(start,end,value);
            if (step.Buffer.Text != next) throw ChangedFile();
            step.Expected = next;
            step.Stamp = step.Buffer.Stamp;
        }
        private static void Apply(Edit step,string text)
        {
            Difference(step.Expected,text,out int start,out int end,out int count);
            Replace(step,start,end,text.Substring(start,count));
        }
        private void Frame(Edit step)
        {
            if (!Running || edit != step) return;
            try
            {
                int cursor = step.Start + step.Written;
                int size = Math.Min(settings.Automatic ? 8 : 1,step.Count-step.Written);
                if (step.Written+size < step.Count && char.IsHighSurrogate(step.Target[cursor+size-1])) size++;
                Replace(step,cursor,step.Written == 0 ? step.End : cursor,step.Target.Substring(cursor,size));
                step.Written += size;
                step.Buffer.Reveal(cursor+size);
                if (step.Written >= step.Count) Commit(step);
                else animation = host.Later(settings.Automatic ? 60 : random.Next(16,46),() => Frame(step));
            }
            catch (Exception e) { Finish("Editing stopped.",e); }
        }
        private void Save(Edit step)
        {
            VerifyBuffer(step);
            storage.Verify(step.File.Path);
            string disk = DiskText(step.File.Path);
            if (disk != step.Original && disk != step.Expected) throw ChangedFile();
            step.Buffer.Save();
            storage.Verify(step.File.Path,true);
            if (step.Buffer.Text != step.Expected || DiskText(step.File.Path) != step.Expected) throw ChangedFile();
            step.Stamp = step.Buffer.Stamp;
        }
        private void Commit(Edit step)
        {
            Save(step);
            bytes += Size(step.Target)-Size(step.Original);
            step.File.Model.Commit(step.Batch);
            steps++; additions += step.Batch.Added; deletions += step.Batch.Removed;
            edit = null;
            host.Changed();
        }
        public void Stop(string reason = "Session stopped.") { Finish(reason,null); }
        private void Finish(string reason,Exception error)
        {
            if (!Running) return;
            Running = false;
            timer?.Dispose(); deadlineTimer?.Dispose(); animation?.Dispose();
            try
            {
                if (edit != null && edit.Expected != edit.Original && edit.Buffer.Available && edit.Buffer.Stamp == edit.Stamp && edit.Buffer.Text == edit.Expected)
                {
                    storage.Verify(edit.File.Path);
                    string disk = DiskText(edit.File.Path);
                    if (disk != edit.Original && disk != edit.Expected) throw ChangedFile();
                    // Autosave may have persisted the partial frame before Stop.
                    Apply(edit,edit.Original);
                    edit.Buffer.Save();
                    storage.Verify(edit.File.Path,true);
                }
            }
            catch (Exception e) { if (error == null) error = e; }
            edit = null;
            string report = null;
            try { report = Report(reason); } catch (Exception e) { if (error == null) error = e; }
            host.Changed();
            host.Finished(reason,report,error);
        }

        private static string Quote(string s)
        {
            var b = new StringBuilder("\"");
            foreach (char c in s ?? "")
            {
                if (c == '"' || c == '\\') b.Append('\\').Append(c);
                else if (c < ' ') b.Append("\\u").Append(((int)c).ToString("x4",CultureInfo.InvariantCulture));
                else b.Append(c);
            }
            return b.Append('"').ToString();
        }
        private string Report(string reason)
        {
            DateTime stopped = DateTime.UtcNow;
            string list = string.Join(",\n    ",settings.Profiles.Select(p => "{\"language\": " + Quote(p.Label) +
                ", \"name\": " + Quote(Path.GetFileName(samples[p].Path)) + "}"));
            string json = "{\n  \"type\": \"LOCAL_SYNTHETIC_TEST_REPORT\",\n  \"simulated_mode\": " + Quote(settings.Mode) +
                ",\n  \"behavior\": " + Quote(settings.Automatic ? "automatic" : "typed") +
                (settings.Automatic ? "" : ",\n  \"pattern\": " + Quote(settings.Pattern) + ",\n  \"typing_style\": " + Quote(settings.Animated ? "character" : "instant")) +
                ",\n  \"files\": [\n    " + list + "\n  ],\n  \"interval_seconds\": " + settings.Seconds +
                ",\n  \"started_at\": " + Quote(started.ToString("O")) + ",\n  \"stopped_at\": " + Quote(stopped.ToString("O")) +
                ",\n  \"elapsed_wall_clock_seconds\": " + (long)(stopped-started).TotalSeconds +
                ",\n  \"synthetic_steps\": " + steps + ",\n  \"synthetic_additions\": " + additions +
                ",\n  \"synthetic_deletions\": " + deletions + ",\n  \"reason\": " + Quote(reason) + "\n}\n";
            return storage.WriteNew("activity-lab-" + Guid.NewGuid().ToString() + "-report.json",json);
        }
    }
}
