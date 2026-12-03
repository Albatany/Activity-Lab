# Activity Lab 5.2.0 for IntelliJ IDEA and Arduino IDE

Choose the installer that matches your editor. Each edition runs in the current IDE window and saves generated samples locally.

| Desktop application | Installer | Guide |
| --- | --- | --- |
| IntelliJ IDEA 2026.2.3 (IU-262.10968.63) | [IntelliJ plugin ZIP](dist/activity-lab-intellij-5.2.0.zip) | [Install, run and build](intellij/README.md) |
| Arduino IDE 2.3.11 | [Arduino VSIX](dist/activity-lab-arduino-5.2.0.vsix) | [Install, run and build](arduino/README.md) |

Both editions carry 141 local file profiles, 44 role rotations, named presets, the current window’s last manual selection, Automatic Deleted, and Typed with all three ratios and both writing styles. The final picker offers the active project or sketch folder and the existing Activity Lab home folder.

In Arduino IDE, generated C/C++ source inside a sketch opens in a native editable tab. Samples in the home directory and formats outside the sketch source tabs appear in a live read-only preview. Completed output is written to the selected folder. A board connection is unnecessary.

## Using this archive with the VS Code repository

Extract the source archive into the repository root. It contributes this `ports/` directory and `.github/workflows/verify-ports.yml`. Commit both, including the workflow. The original VS Code manifest and source stay at the repository root. The port-specific `.gitignore` includes the supplied release archives even in repositories that normally ignore VSIX and ZIP files.

**Verify Activity Lab ports** runs the language and session tests, checks IntelliJ binary compatibility against the specified SDK, and opens the Arduino extension menu in the specified desktop IDE. The local build passed the engine, file and package checks. Full IDE verification requires a run of the workflow or an installation on the target desktop. See the individual guides for test and build commands.
