using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;

namespace ActivityLab.Core
{
    internal sealed class Engine
    {
        internal sealed class Row
        {
            internal string Text;
            internal int Units;
        }
        internal sealed class Batch
        {
            internal List<Row> Rows;
            internal string Base, Text;
            internal int Added, Removed;
        }

        private readonly Profile profile;
        private readonly Func<int,int> next;
        private List<Row> rows = new List<Row>();
        internal string Text { get; private set; }

        internal Engine(Profile profile, Func<int,int> next)
        {
            this.profile = profile;
            this.next = next;
            Text = Render(rows);
        }

        internal Batch Plan(bool automatic, int add, int remove, Func<int> sequence)
        {
            var remaining = new List<Row>(rows);
            int units = rows.Sum(row => row.Units);
            if (automatic || remove >= units) remaining.Clear();
            else remaining.RemoveAt(remaining.FindIndex(row => row.Units == 1));
            var batch = new Batch { Rows = remaining, Base = Render(remaining), Removed = units - remaining.Sum(r => r.Units) };
            while (automatic ? rows.Count == 0 && batch.Added == 0 : batch.Added < add)
            {
                int budget = automatic ? int.MaxValue : remove == 1 && batch.Added == 0 ? 1 : add - batch.Added;
                Row row = Generate(sequence(), budget);
                remaining.Add(row);
                batch.Added += row.Units;
            }
            batch.Text = Render(remaining);
            return batch;
        }

        internal void Commit(Batch batch)
        {
            rows = batch.Rows;
            Text = batch.Text;
        }

        private string Render(List<Row> items)
        {
            if (!profile.Json)
                return profile.Header + string.Concat(items.Select(r => r.Text)) + profile.Footer;
            var json = new StringBuilder("{\n  \"_activity_lab\": \"Activity Lab generated this sample for a local simulation.\",\n  \"entries\": [");
            for (int i = 0; i < items.Count; i++)
            {
                if (i > 0) json.Append(',');
                json.Append("\n    {\n      \"index\": ").Append(i+1).Append(",\n")
                    .Append(items[i].Text).Append("\n    }");
            }
            return json.Append(items.Count == 0 ? "]\n}\n" : "\n  ]\n}\n").ToString();
        }

        private string Pick(string[] items) => items[next(items.Length)];
        private static string Cap(string value) => char.ToUpperInvariant(value[0]) + value.Substring(1);
        static int Lines(string value) => 1 + value.Count(c => c == '\n');
        private static readonly Regex Field = new Regex(@"\{(snake|camel|type|upper|kebab|title|words|n|a|b|plus|bits)\}");

        private Row Generate(int sequence, int budget)
        {
            string noun = Pick(Catalog.Nouns), measure = Pick(Catalog.Measures);
            int a = 12 + next(80), b = 2 + next(9);
            string id = sequence.ToString(CultureInfo.InvariantCulture);
            string snake = noun + "_" + measure + "_" + id, camel = noun + Cap(measure) + id;
            if (profile.Json)
            {
                int kind = next(3);
                string field = kind == 0 ? "\"limit\": " + a :
                    kind == 1 ? "\"samples\": [\n        " + b + ",\n        " + a + "\n      ]" :
                    "\"enabled\": " + (b % 2 == 0 ? "true" : "false");
                return new Row { Units = 1, Text = "      \"label\": \"" + (kind == 1 ? camel : snake) + "\",\n      " + field };
            }
            bool whitespace = profile.Label == "Whitespace";
            string form = Pick(profile.Forms.Where(f => whitespace || Lines(f) <= budget).ToArray());
            string text = Field.Replace(form, m => {
                switch (m.Groups[1].Value)
                {
                    case "snake": return snake;
                    case "camel": return camel;
                    case "type": return Cap(camel);
                    case "upper": return snake.ToUpperInvariant();
                    case "kebab": return snake.Replace('_','-');
                    case "title": return Cap(noun) + " " + measure;
                    case "words": return noun + " " + measure;
                    case "n": return id;
                    case "a": return a.ToString(CultureInfo.InvariantCulture);
                    case "b": return b.ToString(CultureInfo.InvariantCulture);
                    case "plus": return new string('+',b);
                    default: return " " + Convert.ToString(a,2).Replace('0',' ').Replace('1','\t');
                }
            });
            return new Row { Text = whitespace ? text : text + "\n", Units = whitespace ? 1 : Lines(form) };
        }
    }
}
