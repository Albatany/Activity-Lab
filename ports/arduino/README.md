# Activity Lab for Arduino IDE

Run a local editing demonstration in Arduino IDE 2.3.11. Pick one or more of the 141 file profiles, or choose one of 44 professional roles. Activity Lab opens a tab for each sample it visits and saves completed edits to the folder you select. You can run a session offline without connecting a board.

## Install the Arduino edition

1. Quit all Arduino IDE windows.
2. Create the user plugin folder from the table below if it does not exist.
3. Copy `release/activity-lab-arduino-5.2.0.vsix` into that folder. Keep the VSIX as a single file.
4. Start Arduino IDE. Click **Activity Lab** on the status bar, or open the Command Palette with **Ctrl+Shift+P** (**Cmd+Shift+P** on macOS) and run **Activity Lab: Start Session**.

| Operating system | User plugin folder |
| --- | --- |
| Windows | `%USERPROFILE%\.arduinoIDE\plugins` |
| Linux or macOS | `~/.arduinoIDE/plugins` |

To uninstall, quit the IDE, remove this edition’s VSIX from the plugin folder, and reopen Arduino IDE. This edition uses the plugin host in Arduino IDE 2.x. [Arduino IDE plugin directory](https://github.com/arduino/arduino-ide/blob/main/docs/advanced-usage.md#installation)

## First session

1. Open **Pick Languages**, select **C++** and press Enter. **Use Once** remembers the selection in this window. **Save Preset** stores a named selection for future launches. After Stop, **Use Last Selection** repeats your last manual selection.
2. Choose **Automatic Deleted** for a repeating write-and-clear cycle. Choose **Typed** to retain code and pick a ratio and writing style.
3. Set a duration and the interval between visits. The first edit starts when you choose the destination in the last picker.
4. Click the running status bar item to stop. Choose **Open Report** to see the completed steps and filenames. **Activity Lab: Show Status** displays the current language, elapsed time and counts.

| Behavior | What happens on each visit to a file |
| --- | --- |
| Automatic Deleted | Writes a sample, then clears that sample on the next visit. The file and its header remain. |
| Typed, 1:1 | Adds four lines and removes up to four earlier lines. |
| Typed, 4:1 | Adds four lines and removes one earlier line when available. |
| Typed, 8:1 | Adds eight lines and removes one earlier line when available. |

Typed offers **Instant** and **Animated Writing**. JSON counts entries and Whitespace counts instruction samples. Each professional mode visits its profiles in order. Manually selected languages rotate in shuffled rounds.

## Where the samples go

**Current Sketch** creates uniquely named files directly in the sketch folder reported by Arduino IDE. The full path appears in the picker. Arduino may include generated C/C++ sources when compiling that sketch. Select **.vscode-activity-lab** to keep a demonstration outside your sketch. This folder lives in your home directory and remains available when the IDE has no active sketch.

Arduino can show editable C and C++ source tabs in the current sketch. It treats files outside the sketch as read-only. For the home folder and other file formats, Activity Lab opens a read-only text preview inside the IDE, animates it and writes each completed step to the named file on disk. Language highlighting depends on the grammars installed in Arduino IDE. Stop and the preview returns to the last completed step. When Activity Lab detects a manual change to a sample, it stops and preserves the change. [Arduino editor behavior](https://github.com/arduino/arduino-ide/issues/743)

## Build and verify

From this directory, use Node.js 18+ and Python 3.8+.

```sh
npm run check
npm test
python3 scripts/build.py
python3 tests/package_test.py
```

On Windows, use `py -3` for the Python commands. The automated suite exercises the Arduino integration with simulated IDE APIs and real temporary files on disk. To check a desktop installation, start a **C++** session in **Current Sketch**, stop it, choose **Use Last Selection**, and repeat in **.vscode-activity-lab**. Open the report after each run to verify both destinations.

Copyright 2026 Albatany. [MIT license](LICENSE)
