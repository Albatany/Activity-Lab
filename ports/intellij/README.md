# Activity Lab for IntelliJ IDEA

Activity Lab opens generated samples in the current project window and edits the visible document. This 5.2.0 package targets IntelliJ IDEA 2026.2.3, build IU-262.10968.63. The plugin runs locally using the IDE runtime.

## Install and run

1. In **Settings → Plugins**, open the gear menu and choose **Install Plugin from Disk**.
2. Select the installer named `activity-lab-intellij-5.2.0.zip`. Keep it zipped. Apply the change and restart if IDEA asks.
3. Open a project. Click **Activity Lab** in the status bar or choose **Tools → Activity Lab → Activity Lab: Start Session**.
4. Choose **Pick Languages**, check **Python**, then select **Use Once**. For a first run, choose **Automatic Deleted**, **5 minutes** and **15 seconds**.
5. Select a destination to start. Watch the first sample appear and the next visit clear it. Click the status bar item to stop. **Open Report** shows the local JSON summary.

## How a session works

| Choice | Result |
| --- | --- |
| Pick Languages | Select one or more of 141 built-in profiles. Use the search field to find a name, extension or category. Your checked profiles stay selected as you search. |
| Use Once | Use Last Selection recalls the manual selection after Stop in the same project window. |
| Save Preset | Give the selection a name and reopen it from Saved Presets after an IDE restart. You can also delete a preset there. |
| Professional Modes | Search 44 roles by name, description or language. Each role lists the profiles in rotation order. Manual selections and presets use shuffled rounds. |
| Automatic Deleted | The first visit writes a sample. The second visit restores the header and format structure. The third writes a new sample. |
| Typed | Balanced (1:1) adds four and removes up to four earlier lines, Steady growth (4:1) adds four and removes one, and Fast growth (8:1) adds eight and removes one. Choose Instant or Animated Writing. |

JSON counts entries and Whitespace counts instruction samples. A new file starts with an addition. Each completed step is saved through the IDE. Stopping during animation restores the previous completed step if the plugin still owns the last edit. A manual edit ends the session when detected.

The last picker shows the project roots and the home directory option `.vscode-activity-lab`. Samples use new filenames directly in your chosen directory. Intervals are 15, 30, 60 and 120 seconds. Choose up to eight hours or **Until stopped**. The limits are 2 MB per file and 10 MB per session. **Show Status** displays the active mode, language, counts, elapsed time and output directory. The JSON report is created in that directory when the session ends.

## Development and verification

From this directory, run `python tests/run.py` with a JDK 17 or newer to run the standalone engine and session tests. They compare output against the original JavaScript generator and exercise file creation, reporting, cancellation and manual edits. The tests use real temporary files and an editor adapter.

To build against the exact IntelliJ SDK, put JDK 25 `javac` on PATH and point the builder to the IDEA installation. On macOS, pass the application bundle. On Windows you can use `py -3` for Python.

```sh
python build.py --ide "/path/to/IntelliJ IDEA 2026.2.3"
```

The build writes `../dist/activity-lab-intellij-5.2.0.zip`. The included **Verify Activity Lab ports** workflow downloads that exact IDE, compiles the plugin against its libraries, and checks both the rebuilt and supplied installers using JetBrains Plugin Verifier. Successful runs also provide the SDK-built installer.

The supplied offline binary was compiled against declarations of the IDE APIs it calls. Those declarations are excluded from the plugin. The local tests cover the engine and filesystem. Binary verification against the full JetBrains SDK and interactive installation are pending.

[JetBrains plugin installation](https://www.jetbrains.com/help/idea/managing-plugins.html#install_plugin_from_disk) · [Project repository](https://github.com/Albatany/Activity-Lab)
