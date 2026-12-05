# Activity Lab for Eclipse

Activity Lab 5.3.0 runs local editing sessions in Eclipse IDE for Java Developers 2026-09. Install the [Eclipse update-site ZIP](../dist/activity-lab-eclipse-5.3.0.zip) through **Help → Install New Software… → Add… → Archive…**. Open **Activity Lab → Start Session**. See the [installation and first-session guide](../../tutorial.md#eclipse-ide-for-java-developers).

Choosing Java creates a separate JDT project with a session-specific package, an entry point in `Main.java`, and its own build output in `bin/`. The home destination registers the project in the current workbench while keeping its files under `~/.vscode-activity-lab`.

## Build and test

From the repository root, run the following commands with Python 3. Point `--ide` to the installed Eclipse directory that contains `plugins/`. The builder uses the Java compiler bundled with the Eclipse Java package.

```sh
python3 ports/eclipse/build.py --ide "/path/to/eclipse"
python3 ports/eclipse/tests/workspace.py --ide "/path/to/eclipse"
```

The second command copies the IDE to a temporary directory, installs the shipped ZIP with the p2 director, and builds and runs four generated projects with JDT. It checks the workspace and home destinations, the write-and-clear cycle, and a separate project that already has its own `Main`. Allow space for a copy of your Eclipse installation.
