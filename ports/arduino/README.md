# Activity Lab for Arduino IDE

Run a local editing demonstration in Arduino IDE 2.3.11. Pick one or more of the 141 file profiles, or choose one of 44 professional roles. Activity Lab opens a tab for each sample it visits and saves completed edits to the folder you select. You can run a session offline without connecting a board.

## Install and run

With Arduino IDE closed, copy the VSIX into the `.arduinoIDE/plugins` folder in your home directory, then reopen the IDE. Follow the [Arduino installation and first-session guide](https://github.com/Albatany/Activity-Lab/blob/main/tutorial.md#arduino-ide). Each run creates a dated sketch under the current sketch or your Activity Lab home folder. Open its matching `.ino` file and select **Verify** to compile that session for your board.

Activity Lab shows each edit live in the current IDE window. C and C++ samples live beside the generated `.ino`. Other formats live in `data/`. Your original sketch and its source files remain separate.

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
