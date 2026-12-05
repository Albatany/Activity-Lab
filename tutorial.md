# Install and use Activity Lab

Extract the GitHub ZIP once. It contains the source and the installers linked below. When your IDE asks for a ZIP or VSIX, select the installer itself, still compressed. VS Code, Arduino IDE and Visual Studio each have their own VSIX. Match the filename to the editor.

## Visual Studio Code

1. Open **Extensions** in desktop VS Code 1.85 or later. In the **…** menu, choose **Install from VSIX…** and select [the VS Code installer](release/activity-lab-synthetic-5.3.0.vsix).
2. Open a local workspace, then click **Activity Lab** in the status bar or run **Activity Lab: Start Session** from the Command Palette.
3. Try **Pick Languages → Python → Use Once → Automatic Deleted**. Choose an interval of 15 seconds, then select your destination. Watch the file for two visits. Click the status item to stop and choose **Open Report**.

The destination picker lists each local root in a multi-root workspace. If no local workspace is open, the home destination is available. With C# selected in a detected C# project, the session uses a dot-prefixed folder to respect standard .NET SDK source exclusions. For a project with custom source globs, use the home destination.

## IntelliJ IDEA

1. In IntelliJ IDEA 2026.2.3, open **Settings → Plugins → ⚙ → Install Plugin from Disk…**. Choose [the IntelliJ plugin ZIP](ports/dist/activity-lab-intellij-5.3.0.zip) and restart if prompted.
2. Open your project. Use **Tools → Activity Lab → Activity Lab: Start Session**, or click **Activity Lab** in the status bar. Select **Java** to create a runnable Java example.
3. Stop the session and use the folder path shown in the status or report. To run the result independently, open the session's `pom.xml` as a project and select a JDK 17 or newer. Open `src/activitylab/s…/Main.java` and run its `main` method.

The Java program prints the number of sample declarations currently in that session. Zero is a valid result after the clear step. The package name contains the session ID, so multiple sessions can each have a class named `Main`.

## Arduino IDE

1. Quit Arduino IDE 2.3.11. Copy [the Arduino VSIX](ports/dist/activity-lab-arduino-5.3.0.vsix) into `%USERPROFILE%\.arduinoIDE\plugins\` on Windows or `~/.arduinoIDE/plugins/` on Linux and macOS. Create the `plugins` folder if needed, then reopen the IDE.
2. Open your sketch. Click **Activity Lab** in the status bar or run **Activity Lab: Start Session** from the Command Palette. Select **C++** and choose **Current Sketch** or the home destination.
3. The session appears in a live preview in the active window. To compile it, stop the session, open the generated `.ino` with **File → Open**, select your board and click **Verify**. Use **Boards Manager** first if the core for your board is missing. A board connection is only needed for Upload.

The sketch folder and its primary `.ino` have exactly the same name. C and C++ samples sit beside that file. Other profiles, such as JSON and Python, go in `data/`. When you verify the parent sketch, the generated sketch sits outside its compiled `src/` tree.

## Eclipse IDE for Java Developers

1. Open **Help → Install New Software… → Add… → Archive…**. Select [the Eclipse update-site ZIP](ports/dist/activity-lab-eclipse-5.3.0.zip) and enter **Activity Lab** as the site name. Check **Activity Lab**, complete the wizard and restart Eclipse when prompted.
2. Choose **Activity Lab → Start Session** from the main menu. Select **Java**, then **Current Workspace**. The new project appears in Package Explorer alongside your existing projects.
3. Stop the session. Expand the new project's `src` folder, open `Main.java`, and choose **Run As → Java Application**. Eclipse uses the session project's own classpath and build output. With the home destination, Eclipse registers a project in the same workbench and keeps the files in your home folder.

## Microsoft Visual Studio

1. Close Visual Studio 2026. In Windows File Explorer, double-click [the Visual Studio installer](ports/dist/activity-lab-visual-studio-5.3.0.vsix). Select your x64 Visual Studio 2026 installation in VSIX Installer, finish, then reopen Visual Studio.
2. Open the solution or folder you want to work in. From **Tools → Activity Lab → Start Session**, choose **C#** for a runnable console project. Select the output behavior, timing and destination. **Show Status** gives the session path.
3. After **Stop Session**, use **File → Open → Project/Solution** to open the generated `ActivityLab.Session.csproj`. Press **Ctrl+F5** to build and run it. You can also use `dotnet run --project ActivityLab.Session.csproj` from the session directory. The generated project targets .NET 8. Install the .NET 8 SDK if Visual Studio requests it.

The session project uses a new folder starting with `.activity-lab-`. With custom build rules that may include the generated files, choose the home destination. Activity Lab leaves the parent solution and project files in place.

## Repeat a session

**Use Once** remembers the last manual selection in the current window. After Stop, choose **Use Last Selection** to use it again. Choose **Save Preset** to keep a named selection across restarts. For a predefined rotation, choose **Professional Modes**.

**Automatic Deleted** writes on the first visit to a file and clears the generated sample on the next visit. **Typed** keeps a growing or balanced sample. It offers **1:1**, **4:1** and **8:1**, with either **Instant** or **Animated Writing**. Language-specific headers and the files needed to start Java, Arduino or C# stay in the session folder. Documentation and data profiles such as Markdown and JSON can be opened in the editor.

After Stop, open the JSON report to see the completed edit counts and generated sample paths. Choose the same destination on the next Start to see a second session folder alongside the first.

[VS Code extension installation](https://code.visualstudio.com/docs/configure/extensions/extension-marketplace#_install-from-a-vsix) · [IntelliJ plugins](https://www.jetbrains.com/help/idea/managing-plugins.html) · [Arduino sketch layout](https://docs.arduino.cc/arduino-cli/sketch-specification/) · [Eclipse software installation](https://help.eclipse.org/latest/topic/org.eclipse.platform.doc.user/tasks/tasks-124.htm) · [Visual Studio extensions](https://learn.microsoft.com/en-us/visualstudio/ide/finding-and-using-visual-studio-extensions)
