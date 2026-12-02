<img src="media/activity-lab.png" width="72" height="72" alt="Activity Lab flask with a terminal prompt">

# Activity Lab

Run a local editing session in Visual Studio Code. Activity Lab opens a file for each language you choose, writes examples into the visible editor, and saves each completed step. It runs in the window you already have open.

## Try it

1. In desktop VS Code 1.85 or later, open **Extensions**. From the **…** menu, choose **Install from VSIX** and select `activity-lab-synthetic-5.2.0.vsix`.
2. Click **Activity Lab** in the status bar or run **Activity Lab: Start Session** from the Command Palette.
3. Choose **Pick Languages**, select **Python**, and press Enter. Choose **Use Once**, then **Automatic Deleted**.
4. Choose a duration and edit interval. The final picker shows the full path of each available destination. Selecting one starts the session.
5. Watch the Python tab. The first visit writes a sample, the second clears it, and the third writes a new one. Click the status bar item again to stop.

The installer is included in the source bundle under `release/`. Published installers are available from [GitHub Releases](https://github.com/Albatany/Activity-Lab/releases).

## What stays in the file?

| Behavior | On the next visit to the same file |
| --- | --- |
| **Automatic Deleted** | Alternates between writing a sample and clearing it. The file keeps its header and any structure the format requires. Text appears in short bursts. JSON updates in one edit. |
| **Typed** | Applies the selected ratio to earlier samples and new code. **Instant** applies the batch in one edit. **Animated Writing** shows the new text one character at a time. |

![Two visits to Python files. Automatic Deleted returns to the header on the second visit. Typed at 4:1 retains seven generated lines.](media/sample-output.png)

For **Typed**, each file starts with an addition. Its later visits follow the ratio you select.

| Pattern | Added per visit | Removed per visit when available |
| --- | ---: | ---: |
| Balanced (1:1) | 4 | 4 |
| Steady growth (4:1) | 4 | 1 |
| Fast growth (8:1) | 8 | 1 |

These counts refer to generated lines. JSON counts entries, and Whitespace counts instruction samples. Stop during animated typing and the file returns to its last completed step. If you edit the sample yourself, Activity Lab keeps your change and stops when it detects it.

## Languages and modes

**Pick Languages** includes 141 built-in language and file profiles. Select one or several. With multiple selections, each profile gets a turn before the next round starts.

| Choice | When to use it |
| --- | --- |
| **Use Once** | Keep the selection handy while this window stays open. On the next Start, choose **Use Last Selection**, or reopen **Pick Languages** to edit the preselected list. |
| **Save Preset** | Name a selection you want after closing or reloading VS Code. Reopen it from **Saved Presets**. Named selections from v4.1.1 use the same storage format. |
| **Professional Modes** | Pick one of 44 roles. Search by role or language. Each mode lists its languages in rotation order. |

## Files, timing and status

The last picker offers **Current Workspace** and **.vscode-activity-lab** in your home directory. If you have several local workspace folders, select the one you want. With an empty window or a virtual workspace, the home directory is available. Activity Lab creates each sample directly in the chosen folder using a new filename.

The first edit starts immediately. Choose a 15, 30, 60 or 120 second interval for later edits. A timed session accepts 1–480 minutes. **Until stopped** keeps going until you stop, close the extension host, or reach a file limit. Files are limited to 2 MB each and 10 MB per session. If a long animation is still running at the next interval, the next step waits for a later tick.

While a session runs, the status bar shows the current language. Hover for the edit counts, elapsed time at the last update, and output path. **Activity Lab: Show Status** gives a fresh reading. When you stop, **Open Report** opens the local JSON report. It lists the filenames, settings and counts for completed steps. You can keep or remove the samples afterward.

## Work on the extension

Use Node.js 18 or later and Python 3.8 or later. The extension and the local test suite use the standard libraries.

```sh
npm run check
npm test
python scripts/build.py
python -B tests/release_test.py
```

Use `python3` if that is the name of your Python executable. The build writes the VSIX to `release/`. Press **F5** in the source folder to try it in an Extension Development Host.

On push or pull request, **Verify Activity Lab** runs the offline tests on Windows and Linux. A separate Linux job launches desktop VS Code, exercises real editor documents, and captures the Start picker. A successful run provides the image under the artifact **activity-lab-vscode-screenshot**. To publish the installer and GitHub package, use the **Publish Activity Lab** workflow. [Release guide](docs/RELEASING.md)

Copyright 2026 Albatany. [MIT license](LICENSE)
