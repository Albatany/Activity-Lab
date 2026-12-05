"""Test the Visual Studio simulation and build each generated Console App with the .NET SDK."""
import os
from pathlib import Path
import subprocess
import tempfile

tests = Path(__file__).resolve().parent
dotnet = os.environ.get("DOTNET", "dotnet")

def run(*args):
    process = subprocess.run([dotnet, *map(str, args)], text=True, stdout=subprocess.PIPE,
                             stderr=subprocess.STDOUT)
    if process.returncode:
        raise RuntimeError(process.stdout)
    return process.stdout

with tempfile.TemporaryDirectory(prefix="activitylab-vs-") as temp:
    root = Path(temp)
    parent = root / "workspace" / "Parent.csproj"
    parent.parent.mkdir()
    parent.write_text('<Project Sdk="Microsoft.NET.Sdk"><PropertyGroup><OutputType>Exe</OutputType>'
                      '<TargetFramework>net8.0</TargetFramework></PropertyGroup></Project>', encoding="utf-8")
    parent.with_name("Program.cs").write_text(
        'internal class Program { static void Main() => System.Console.WriteLine("parent"); }', encoding="utf-8")
    assert run("run", "--project", parent).strip().endswith("parent")
    print(run("run", "--project", tests / "CoreTests.csproj", "--", root))
    for destination in (parent.parent, root / "home" / ".vscode-activity-lab"):
        projects = sorted(destination.glob(".activity-lab-*/ActivityLab.Session.csproj"))
        assert len(projects) == 2
        counts = [int(run("run", "--project", p).split("Generated C# samples: ")[-1].strip()) for p in projects]
        assert min(counts) == 0 and max(counts) > 0, counts
    assert run("run", "--project", parent).strip().endswith("parent")
    print("PASS .NET SDK compiled and ran all four generated projects and the original parent before and after.")
