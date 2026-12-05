using System;
using System.IO;
using System.Linq;
using System.Xml;
using System.Xml.Linq;

namespace ActivityLab.Core
{
    public sealed class Profile
    {
        public string Label, Category, Extension;
        internal readonly string Header, Footer;
        internal readonly bool Json;
        internal readonly string[] Stems, Forms;

        internal Profile(XElement p)
        {
            Label = (string)p.Attribute("label");
            Category = (string)p.Attribute("category");
            Extension = (string)p.Attribute("ext");
            Json = (bool)p.Attribute("json");
            Header = (string)p.Element("header");
            Footer = (string)p.Element("footer");
            Stems = Catalog.Strings(p, "stem");
            Forms = Catalog.Strings(p, "form");
        }
        public override string ToString() => Label;
    }

    public sealed class Mode
    {
        public string Title, Category, Summary, Icon;
        public Profile[] Profiles;
        public override string ToString() => Title;
    }

    public static class Catalog
    {
        public static readonly Profile[] Profiles;
        public static readonly Mode[] Modes;
        internal static readonly string[] Nouns, Measures;
        internal static string[] Strings(XElement element, string key) =>
            element.Elements(key).Select(e => e.Value).ToArray();

        static Catalog()
        {
            using (var stream = typeof(Catalog).Assembly.GetManifestResourceStream("ActivityLab.Core.catalog.xml"))
            using (var xml = XmlReader.Create(stream ?? throw new InvalidDataException("Bundled catalog missing."),
                       new XmlReaderSettings { DtdProcessing = DtdProcessing.Prohibit, XmlResolver = null }))
            {
                var root = XDocument.Load(xml, LoadOptions.PreserveWhitespace).Root;
                Nouns = Strings(root, "noun");
                Measures = Strings(root, "measure");
                Profiles = root.Elements("profile").Select(e => new Profile(e)).ToArray();
                var lookup = Profiles.ToDictionary(p => p.Label);
                Modes = root.Elements("mode").Select(m => new Mode {
                    Title = (string)m.Attribute("title"), Icon = (string)m.Attribute("icon"),
                    Summary = (string)m.Attribute("summary"), Category = (string)m.Attribute("category"),
                    Profiles = Strings(m, "member").Select(label => lookup[label]).ToArray()
                }).ToArray();
            }
        }
    }
}
