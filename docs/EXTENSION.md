# Activity Lab

Choose a language, pick a folder, and watch a sample take shape in the current editor. Activity Lab creates and saves local files. You can run the entire session offline.

## Your first session

Click **Activity Lab** in the status bar or open the Command Palette and run **Activity Lab: Start Session**.

1. Open **Pick Languages**, check one or more profiles, and press Enter. **Use Once** keeps the selection in this window. **Save Preset** gives it a name you can reuse after reopening VS Code.
2. Choose **Automatic Deleted** for a repeating write-and-clear cycle. Choose **Typed** to keep generated code and select a ratio and typing style.
3. Choose a duration and an interval.
4. Select **Current Workspace** or the **.vscode-activity-lab** folder in your home directory. Activity Lab creates a new dated folder there and starts the first edit. In a multi-root workspace, each local folder appears separately.

## Choose how the file changes

| Behavior | What you see |
| --- | --- |
| **Automatic Deleted** | A sample appears. On the next visit to that language, the editor clears the sample. The file and its header stay in place. |
| **Typed · Balanced (1:1)** | Adds four lines, removing up to four earlier lines when available. |
| **Typed · Steady growth (4:1)** | Adds four lines and removes one earlier line when available. |
| **Typed · Fast growth (8:1)** | Adds eight lines and removes one earlier line when available. |

With **Typed**, choose **Instant** to apply a whole batch at once or **Animated Writing** to see each character. JSON counts entries and Whitespace counts instruction samples.

## Repeat or change a selection

After Stop, choose **Use Last Selection** to repeat your last manually picked languages in this window. Open **Pick Languages** to change them. **Saved Presets** holds your named selections. **Professional Modes** offers 44 roles with predefined language rotations. The picker shows which languages each role uses.

## Stop and inspect the results

Click the running status bar item or run **Activity Lab: Stop Session**. Each file keeps its last completed state. Choose **Open Report** in the notification to inspect the filenames and edit counts.

For a live snapshot, run **Activity Lab: Show Status**. Its dialog includes the active language, elapsed time, step count and destination folder. Each session stores all its samples and its report in the same new folder. For C# inside an existing C# project, the folder has a dot prefix so the default .NET SDK build excludes it. If the sample changes outside the session, the extension preserves the change and stops when it detects it.

[Project and issue tracker](https://github.com/Albatany/Activity-Lab)
