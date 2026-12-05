using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Xml;
using System.Xml.Linq;
using Microsoft.Win32.SafeHandles;

namespace ActivityLab.Core
{
    public sealed class UnsafeDestinationException : IOException
    {
        public UnsafeDestinationException(string message) : base(message) { }
    }

    internal static class ParentBuild
    {
        // Use the SDK's default dot-folder exclusion only where the project still uses that rule.
        // The guard reads XML; it never invokes an existing project's imports or build targets.
        internal static void Check(string root)
        {
            var examined = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            var projects = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            for (var dir = new DirectoryInfo(root); dir != null; dir = dir.Parent)
                foreach (var project in dir.GetFiles("*.csproj")) projects.Add(project.FullName);
            var folders = new Stack<DirectoryInfo>();
            folders.Push(new DirectoryInfo(root));
            while (folders.Count != 0)
            {
                var folder = folders.Pop();
                foreach (var project in folder.GetFiles("*.csproj")) projects.Add(project.FullName);
                foreach (var child in folder.GetDirectories())
                    if (!child.Name.StartsWith(".", StringComparison.Ordinal) &&
                        !child.Name.Equals("bin",StringComparison.OrdinalIgnoreCase) &&
                        !child.Name.Equals("obj",StringComparison.OrdinalIgnoreCase) &&
                        (child.Attributes & FileAttributes.ReparsePoint) == 0) folders.Push(child);
            }
            foreach (string project in projects)
            {
                bool parentProject = IsBelow(root, Path.GetDirectoryName(project));
                if (!Inspect(project, parentProject))
                    throw Unsafe(project);
                for (var dir = Directory.GetParent(project); dir != null; dir = dir.Parent)
                {
                    foreach (string name in new[]{"Directory.Build.props","Directory.Build.targets"})
                    {
                        string settings = Path.Combine(dir.FullName,name);
                        if (File.Exists(settings) && examined.Add(settings) && !Inspect(settings,false))
                            throw Unsafe(settings);
                    }
                }
            }
        }

        private static bool IsBelow(string path, string parent) =>
            path.Equals(parent,StringComparison.OrdinalIgnoreCase) ||
            path.StartsWith(parent.TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar,
                            StringComparison.OrdinalIgnoreCase);

        private static UnsafeDestinationException Unsafe(string source) =>
            new UnsafeDestinationException("Activity Lab could not verify source-file exclusions in " +
                Path.GetFileName(source) + ". Choose the Activity Lab home folder to keep the build separate.");

        private static bool Inspect(string path, bool enclosingProject)
        {
            try
            {
                using (var reader = XmlReader.Create(path,new XmlReaderSettings { DtdProcessing=DtdProcessing.Prohibit, XmlResolver=null }))
                {
                    var root = XDocument.Load(reader).Root;
                    if (root == null) return false;
                    if (enclosingProject && (string)root.Attribute("Sdk") != "Microsoft.NET.Sdk" &&
                        (string)root.Attribute("Sdk") != "Microsoft.NET.Sdk.Web" &&
                        (string)root.Attribute("Sdk") != "Microsoft.NET.Sdk.WindowsDesktop" &&
                        (string)root.Attribute("Sdk") != "Microsoft.NET.Sdk.Worker") return false;
                    foreach (var e in root.Descendants())
                    {
                        string key = e.Name.LocalName;
                        if (key.Equals("Import",StringComparison.OrdinalIgnoreCase) ||
                            key.Equals("Target",StringComparison.OrdinalIgnoreCase) ||
                            key.StartsWith("DefaultItemExcludes", StringComparison.OrdinalIgnoreCase) ||
                            key.Equals("DefaultExcludesInProjectFolder", StringComparison.OrdinalIgnoreCase)) return false;
                        if (key.Equals("Compile",StringComparison.OrdinalIgnoreCase) &&
                            e.Attribute("Include") != null)
                        {
                            string include = e.Attribute("Include").Value;
                            if (include.IndexOfAny(new[]{'*','?','$','@','%'}) >= 0) return false;
                        }
                    }
                    return true;
                }
            }
            catch (XmlException) { return false; }
        }
    }

    internal sealed class SessionFiles
    {
        internal readonly string Folder;
        private readonly Identity folderId;
        private readonly Dictionary<string, Identity> samples = new Dictionary<string,Identity>();
        internal static readonly UTF8Encoding Utf8 = new UTF8Encoding(false,true);

        internal SessionFiles(string destination)
        {
            string root = Path.GetFullPath(destination);
            CheckParents(root);
            ParentBuild.Check(root);
            for (int i = 0; i < 20; i++)
            {
                string name = ".activity-lab-" + DateTime.UtcNow.ToString("yyyyMMdd_HHmmss",
                    System.Globalization.CultureInfo.InvariantCulture) + "_" + Guid.NewGuid().ToString("N").Substring(0,12);
                string folder = Path.Combine(root,name);
                if (!Identity.CreateDirectoryExclusively(folder)) continue;
                Folder = folder;
                folderId = Identity.Read(folder,true);
                return;
            }
            throw new IOException("Could not reserve a new session folder.");
        }

        private static void CheckParents(string folder)
        {
            for (var dir = new DirectoryInfo(folder); dir != null; dir = dir.Parent)
            {
                if (!dir.Exists || (dir.Attributes & FileAttributes.ReparsePoint) != 0)
                    throw new IOException("The destination is unavailable or includes a linked directory: " + dir.FullName);
            }
        }

        private void CheckFolder()
        {
            CheckParents(Folder);
            if (!folderId.Same(Identity.Read(Folder,true)))
                throw new IOException("The session folder was moved or replaced.");
        }

        internal string WriteNew(string name, string text)
        {
            CheckFolder();
            if (name != Path.GetFileName(name) || name == "." || name == "..") throw new IOException("Invalid sample name.");
            string path = Path.Combine(Folder, name);
            using (var stream = new FileStream(path, FileMode.CreateNew,FileAccess.Write,FileShare.Read))
            {
                byte[] data = Utf8.GetBytes(text);
                stream.Write(data,0,data.Length);
            }
            samples.Add(path,Identity.Read(path,false));
            return path;
        }

        internal void Verify(string path, bool afterSave = false)
        {
            CheckFolder();
            var actual = Identity.Read(path,false);
            if (!samples.ContainsKey(path) || (!afterSave && !actual.Same(samples[path])))
                throw new IOException("The sample was moved or replaced. Your changes were kept.");
            if (afterSave) samples[path] = actual;
        }

        // Windows is the target host. The Linux path supports the same filesystem checks in CI.
        private struct Identity
        {
            private ulong device, inode;
            private static bool Windows => Path.DirectorySeparatorChar == '\\';
            public bool Same(Identity other) => device==other.device && inode==other.inode;
            internal static bool CreateDirectoryExclusively(string name)
            {
                bool success = Windows ? CreateDirectoryW(name,IntPtr.Zero) : mkdir(name,448) == 0;
                if (success) return true;
                int error=Marshal.GetLastWin32Error();
                if (error == (Windows ? 183 : 17)) return false;
                throw new IOException("Cannot create the session directory: " + new Win32Exception(error).Message);
            }

            internal static Identity Read(string path, bool directory)
            {
                var attrs=File.GetAttributes(path);
                if ((attrs & FileAttributes.ReparsePoint)!=0 || ((attrs & FileAttributes.Directory)!=0)!=directory)
                    throw new IOException("The generated path now points to a different type of file.");
                if (Windows)
                {
                    using (var handle=CreateFileW(path,0,7,IntPtr.Zero,3,0x02200000,IntPtr.Zero))
                    {
                        WinInfo info;
                        if (handle.IsInvalid || !GetFileInformationByHandle(handle,out info))
                            throw new IOException("Could not check the identity of " + path,new Win32Exception());
                        if ((info.Attributes & 0x400) != 0 || (!directory && info.Links != 1))
                            throw new IOException("The generated file is linked to another path.");
                        return new Identity { device=info.Volume, inode=((ulong)info.High << 32) | info.Low };
                    }
                }
                IntPtr stat=Marshal.AllocHGlobal(256);
                try
                {
                    if (statx(-100,path,0x100,0x7ff,stat)!=0) throw new IOException("Could not check " + path,new Win32Exception());
                    int mode=Marshal.ReadInt16(stat,28) & 0xf000;
                    if (mode!=(directory ? 0x4000 : 0x8000) || (!directory && Marshal.ReadInt32(stat,16)!=1))
                        throw new IOException("The generated file is linked to another path.");
                    return new Identity { device=((ulong)(uint)Marshal.ReadInt32(stat,136) <<32) | (uint)Marshal.ReadInt32(stat,140),
                        inode=unchecked((ulong)Marshal.ReadInt64(stat,32)) };
                }
                finally { Marshal.FreeHGlobal(stat); }
            }

            [StructLayout(LayoutKind.Sequential)]
            struct WinInfo {
                internal uint Attributes, C1,C2,A1,A2,W1,W2, Volume,Size1,Size2,Links,High,Low;
            }
            [DllImport("kernel32", CharSet=CharSet.Unicode, ExactSpelling=true, SetLastError=true)]
            static extern bool CreateDirectoryW(string path, IntPtr security);
            [DllImport("kernel32", CharSet=CharSet.Unicode, ExactSpelling=true, SetLastError=true)]
            static extern SafeFileHandle CreateFileW(string path,uint access,uint share,IntPtr security,uint disposition,uint flags,IntPtr template);
            [DllImport("kernel32",SetLastError=true)]
            static extern bool GetFileInformationByHandle(SafeFileHandle handle,out WinInfo info);
            [DllImport("libc",SetLastError=true)]
            static extern int mkdir(string path,uint mode);
            [DllImport("libc",SetLastError=true)]
            static extern int statx(int dirfd,string path,int flags,uint mask,IntPtr stat);
        }
    }
}
