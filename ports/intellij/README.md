# Activity Lab for IntelliJ IDEA

Activity Lab 5.3.0 targets IntelliJ IDEA 2026.2.3, build IU-262.10968.63. Each session creates a new folder for its samples and JSON report. When you select Java, the session also contains a Maven project with its own package and runnable main class.

[Install the plugin and run a Java example](../../tutorial.md#intellij-idea)

## Build and test

With JDK 25 on `PATH`, run these commands from this directory.

```sh
python tests/run.py
python build.py --ide "/path/to/IntelliJ IDEA 2026.2.3"
```

The builder produces [the IntelliJ plugin ZIP](../dist/activity-lab-intellij-5.3.0.zip). Release 5.3.0 was built against the specified IntelliJ SDK. JetBrains Plugin Verifier reported **Compatible** on that build. The session tests compiled and ran Java from two consecutive sessions in each destination alongside an existing project that already contained a class named `Main`. Interactive testing on the target desktop remains pending.
