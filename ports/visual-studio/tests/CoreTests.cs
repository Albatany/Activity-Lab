using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text;
using ActivityLab.Core;

class CoreTests
{
    static void Check(bool condition,string message) { if (!condition) throw new Exception(message); }
    sealed class Buffer : IBuffer
    {
        internal readonly string Path;
        internal Buffer(string path) { Path=path; Text=File.ReadAllText(path); }
        public string Text {get; private set;}
        public long Stamp {get; private set;}
        public bool Available => true;
        public void Replace(int start,int end,string text) { Text=Text.Remove(start,end-start).Insert(start,text); Stamp++; }
        public void Save() { File.WriteAllText(Path,Text); }
        public void Reveal(int offset) {}
    }
    sealed class Timer : IDisposable
    {
        internal int Ms;
        internal Action Task;
        internal bool Live=true;
        public void Dispose() { Live=false; }
    }
    sealed class Host : IHost
    {
        internal readonly List<Timer> Timers=new List<Timer>();
        internal readonly Dictionary<string,Buffer> Buffers=new Dictionary<string,Buffer>();
        internal string Report; internal Exception Error;
        public IBuffer Open(string path)
        {
            if (!Buffers.ContainsKey(path)) Buffers[path]=new Buffer(path);
            return Buffers[path];
        }
        public IDisposable Later(int ms,Action callback) {
            var t=new Timer{Ms=ms,Task=callback}; Timers.Add(t); return t;
        }
        public void Changed() {}
        public void Finished(string reason,string report,Exception error) { Report=report; Error=error; }
        public void Fire(int ms)
        {
            var t=Timers.First(x=>x.Live && x.Ms==ms);
            t.Dispose(); t.Task();
        }
        public void FinishFrames()
        {
            for (int limit=0; limit<10000; limit++)
            {
                var t=Timers.FirstOrDefault(x=>x.Live&&x.Ms<1000);
                if (t==null) return;
                t.Dispose();t.Task();
            }
            throw new Exception("Animation did not end.");
        }
    }
    static Settings Config(bool automatic,string label="C#") => new Settings{ Profiles=new[]{Catalog.Profiles.Single(p=>p.Label==label)},
        Mode="Test \"local\"", Automatic=automatic, Animated=false, Add=4,Remove=1, Minutes=0,Seconds=15 };
    static void Content()
    {
        Check(Catalog.Profiles.Length==141 && Catalog.Modes.Length==44,"Catalog sizes");
        using var hash=IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        foreach(var p in Catalog.Profiles)
        {
            for(int i=0;i<16;i++)
            {
                var m=new Engine(p,n=>(int)(n*((i+0.5)/16.0)));
                var initial=m.Text;
                var b=m.Plan(true,0,0,()=>i+1);
                hash.AppendData(Encoding.UTF8.GetBytes(b.Text));hash.AppendData(new byte[]{0});
                m.Commit(b);
                Check(m.Plan(true,0,0,()=>throw new Exception()).Text==initial,"Clear frame");
            }
            foreach(var ratio in new[]{(4,4),(4,1),(8,1)})
            {
                var m=new Engine(p,new Random(52).Next);
                int seq=0;
                for(int i=0;i<4;i++)
                {
                    var b=m.Plan(false,ratio.Item1,ratio.Item2,()=>++seq);
                    Check(b.Added==ratio.Item1 && b.Removed==(i==0?0:ratio.Item2),"Ratio "+p.Label);
                    m.Commit(b);
                }
            }
        }
        Check(Convert.ToHexString(hash.GetHashAndReset()).ToLowerInvariant()=="a493188eb96ea4c365d8848444446e893a16acb5d71c8a3fea6bfbf8d81b23c9","VS Code fingerprint");
    }
    static string Hash(string path) => Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(path)));
    static Dictionary<string,string> Snapshot(string folder) => Directory.GetFiles(folder,"*",SearchOption.AllDirectories).ToDictionary(p=>p,Hash);

    static void Matrix(string root)
    {
        string project=Directory.CreateDirectory(Path.Combine(root,"workspace")).FullName;
        string home=Directory.CreateDirectory(Path.Combine(root,"home",".vscode-activity-lab")).FullName;
        Check(File.Exists(Path.Combine(project,"Program.cs")), "Expected the prebuilt parent from run.py");
        foreach(string dest in new[]{project,home})
        for(int i=0;i<2;i++)
        {
            var before=Snapshot(dest);var priorDirs=Directory.GetDirectories(dest);
            var host=new Host();
            var cfg=Config(automatic:i==0);
            var run=new SessionRun(cfg,dest,host);run.Start();host.FinishFrames();host.Fire(15000);host.FinishFrames();run.Stop();
            Check(host.Error==null && host.Report!=null,"Host error "+host.Error);
            Check(Directory.GetDirectories(dest).Except(priorDirs).Single()==run.Folder,"Own new folder only");
            foreach(var pair in before)Check(Hash(pair.Key)==pair.Value,"Unchanged "+pair.Key);
            Check(Snapshot(dest).Keys.Except(before.Keys).All(p=>p.StartsWith(run.Folder+Path.DirectorySeparatorChar,StringComparison.Ordinal)),"Leak");
            var report=JsonDocument.Parse(File.ReadAllText(host.Report)).RootElement;
            Check(report.GetProperty("synthetic_steps").GetInt32()==2 && report.GetProperty("simulated_mode").GetString()==cfg.Mode,"Report content");
            string sample=report.GetProperty("files")[0].GetProperty("name").GetString();
            Check(File.Exists(Path.Combine(run.Folder,sample)),"Sample path");
        }

        var unsafeRoot=Directory.CreateDirectory(Path.Combine(root,"custom")).FullName;
        File.WriteAllText(Path.Combine(unsafeRoot,"Custom.csproj"),"<Project Sdk=\"Microsoft.NET.Sdk\"><ItemGroup><Compile Include=\"**/*.cs\"/></ItemGroup></Project>");
        var snapshot=Snapshot(unsafeRoot);
        try {new SessionRun(Config(false),unsafeRoot,new Host()).Start();throw new Exception("Accepted broad parent compile includes");}
        catch(UnsafeDestinationException) {}
        Check(Directory.GetDirectories(unsafeRoot).Length==0 && snapshot.All(p=>Hash(p.Key)==p.Value),"Rejected before writing");
    }
    static void Interruptions(string root)
    {
        string dest=Directory.CreateDirectory(Path.Combine(root,"behavior")).FullName;
        var cfg=Config(false,"Python");cfg.Animated=true;
        var host=new Host();var run=new SessionRun(cfg,dest,host);run.Start();
        var buf=host.Buffers.Values.Single();
        string original=File.ReadAllText(buf.Path);
        Check(buf.Text!=original,"First frame shown");
        run.Stop();Check(File.ReadAllText(buf.Path)==original && buf.Text==original,"Rollback");
        host=new Host();run=new SessionRun(cfg,dest,host);run.Start();buf=host.Buffers.Values.Single();
        buf.Replace(0,buf.Text.Length,"manual\n");buf.Save();host.FinishFrames();
        Check(!run.Running && File.ReadAllText(buf.Path)=="manual\n" && host.Error!=null,"Retain manual edit");
        host=new Host();cfg.Animated=false;cfg.Minutes=1;run=new SessionRun(cfg,dest,host);run.Start();
        host.Fire(60000);Check(!run.Running && !host.Timers.Any(t=>t.Live),"Deadline cancels timers");
        host=new Host();run=new SessionRun(cfg,dest,host);run.Start();buf=host.Buffers.Values.Single();
        string stash=buf.Path+".stash";File.Move(buf.Path,stash);File.WriteAllText(buf.Path,File.ReadAllText(stash));
        host.Fire(15000);Check(!run.Running && host.Error!=null && File.ReadAllText(buf.Path)==File.ReadAllText(stash),"Equal-content replacement preserved");
    }
    static void Main(string[] args)
    {
        Content();Matrix(args[0]);Interruptions(args[0]);
        Console.WriteLine("PASS 141 profiles, 44 modes, 2,256 parity fixtures; 4 isolated C# sessions; parent guard, reports, rollback, external edits and deadline.");
    }
}
