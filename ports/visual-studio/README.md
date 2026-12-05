# Activity Lab for Microsoft Visual Studio

Use [the installation tutorial](../../tutorial.md#microsoft-visual-studio) for Visual Studio 2026 on Windows x64. In the IDE, open **Tools → Activity Lab** to start or stop a session or see its status.

## Build

From this directory, run the following commands with Python 3 and the .NET 8 SDK. The extension targets .NET Framework 4.7.2 and uses the Visual Studio SDK APIs available in Visual Studio 2026.

```sh
python tests/run.py
python build.py
```

The installer is written to `../dist/`. The package adds three temporary controls to the Visual Studio Tools menu while the IDE is open. The registry entries in `ActivityLab.pkgdef` load the package in the background.
