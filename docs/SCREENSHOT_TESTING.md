# Screenshot testing

Trefoil renders Compose previews to PNG with Android's
[Compose Preview Screenshot Testing](https://developer.android.com/studio/preview/compose-screenshot-testing-with-testsuites),
run through AGP test suites. Rendering uses Layoutlib on the JVM, so no device or emulator is needed.

## Where things live

| What | Path |
|---|---|
| Suite config | `android/app/build.gradle.kts` → `testOptions.screenshotTests` (suite `screenshotTest`, variant `debug`) |
| Experimental flags | `android/gradle.properties`: `android.experimental.enableScreenshotTest`, `android.experimental.testSuiteSupport` |
| Preview tests and fixtures | `android/app/src/screenshotTest/kotlin/com/tajchert/trefoil/screenshots/` |
| Reference PNGs (committed) | `android/app/src/screenshotTestDefaultDebug/reference/com/tajchert/trefoil/screenshots/<File>Kt/` |
| Comparison report | `android/app/build/reports/tests/testDebugScreenshotTestDefaultTestSuite/index.html` |
| Widget renders (not committed) | `android/app/build/widget-shots/` |

AGP 9.5 replaces the `com.android.compose.screenshot` plugin with the test-suite setup above, so the plugin is not applied.

## Commands

Run from `android/`. Without `local.properties`, export `ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`.

```sh
# Record or refresh reference images
./gradlew :app:updateDebugScreenshotTestDefaultTestSuite

# Render and compare against references (this is the check)
./gradlew :app:testDebugScreenshotTestDefaultTestSuite
```

### Run only part of it

Both tasks accept `--tests`. Preview files compile to `<File>Kt` classes, and each preview function is a test method.

```sh
# One file
./gradlew :app:testDebugScreenshotTestDefaultTestSuite --tests '*UsageScreenshotsKt'

# One preview
./gradlew :app:testDebugScreenshotTestDefaultTestSuite --tests '*ThreadList_Populated_Dark'

# Every preview whose name matches
./gradlew :app:updateDebugScreenshotTestDefaultTestSuite --tests '*Conversation_*'
```

Add `--rerun` to force a run when Gradle reports the task up to date.

### Widgets

Glance widgets can't be rendered by Layoutlib. A separate Robolectric test renders them, and it is skipped unless `WIDGET_SHOTS=1` is set:

```sh
WIDGET_SHOTS=1 ./gradlew :app:testDebugUnitTest --tests '*WidgetScreenshotTest' --rerun
```

Known gaps: the background is flat, and widgets that use a Glance `LazyColumn` (usage table, full limit bars) render without their rows.

### README screenshots

`ReadmeScreenshots.kt` (data in `ReadmeFixtures.kt`) renders the README images: five full 400x880 dp phone screens, and the whole app at 1280x800 dp (tablet) and 673x841 dp (unfolded foldable). After re-recording, copy them into `docs/screenshots/` at about twice the width the README shows them: 540 px for the phones, 1560 px for the tablet and 820 px for the foldable (run from the repo root):

```sh
D=android/app/src/screenshotTestDefaultDebug/reference/com/tajchert/trefoil/screenshots/ReadmeScreenshotsKt
for n in Threads Orchestration Agents Approval Usage; do
  sips --resampleWidth 540 $D/Readme_${n}_*.png --out docs/screenshots/$(echo $n | tr A-Z a-z).png
done
sips --resampleWidth 1560 $D/Readme_Tablet_*.png --out docs/screenshots/tablet.png
sips --resampleWidth 820 $D/Readme_Foldable_*.png --out docs/screenshots/foldable.png
```

## Time

Every preview renders at one instant, `PinnedTime.NOW` (`PinnedTime.kt`), in UTC. Fixtures count back from it (`ScreenshotFixtures.ago`, usage resets, draft times), and `PinnedTheme`/`PinnedClock` hand it to the UI through `LocalFixedClock` and `LocalIssueClock`, so "3m", "resets in 2h 5m" and clock times such as "16:40" never depend on when or where the suite runs. Never read `System.currentTimeMillis()` or `Instant.now()` in a fixture; a screen that reads the wall clock itself must honour `LocalFixedClock`. A preview may still provide its own `LocalFixedClock` inside (Conversation previews freeze a run's live timer that way).

## Adding a preview test

1. Use the file for the area, or add one named after it (`UsageScreenshots.kt`). Put area-specific fake data in a matching `*Fixtures.kt`.
2. Write a top-level function with `@PreviewTest` and `@Preview`, named `<Area>_<State>[_Light|_Dark]`, for example `DownloadFileCard_Downloading_Light`.
3. Wrap it in `PinnedTheme(darkTheme = …)` (or `PinnedClock { … }` around `TrefoilApp`, which brings its own theme) and pass fixture state. Both pin the clock and zone, see "Time" below.
4. Run the update task for just that file, open the new PNG, then run the validate task.
5. Commit the Kotlin and the PNGs together.

```kotlin
@PreviewTest
@Preview(showBackground = true, widthDp = 400, heightDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun Usage_Limits_Dark() { UsageShot(0, dark = true) }  // helper in UsageScreenshots.kt wraps TrefoilTheme + fixtures
```

## Best practices

- **Fake data only.** Never real machines, hosts, tokens, threads or conversation content. Reuse the helpers in `ScreenshotFixtures.kt`.
- **Keep renders deterministic.** Anything tied to the wall clock shifts pixels between runs and fails the comparison:
  - use `ScreenshotFixtures.ago(minutes)` for relative labels;
  - use fixed dates for charts;
  - leave out elapsed timers, pace markers and other live values.
- **Render stateless composables.** UI composables take state and callbacks, never the ViewModel. When something is buried in a loader or popup, extract a small stateless composable instead of faking it. `LoadedImageContent`, `ShellMenuItems` and `MachineMenuItems` were extracted this way.
- **Some things don't render here:**
  - popups such as `DropdownMenu` (render the extracted menu items instead);
  - WebViews;
  - Glance widgets;
  - state that appears after a delay (for example the reconnecting banner, which waits 1.5 s);
  - state held in `rememberSaveable` that a preview can't set.
- **Don't set `name =` on `@Preview`.** The name then appears twice in the PNG filename.
- **Light and dark** are worth it for full screens and anything color-coded. Small components can be light only.
- **Review image diffs like code.** When a reference changes, open the old and new PNG, or the HTML report, and confirm the change is intended before committing.
- **Re-record after intended UI changes,** narrowly: update just the affected file or preview, not the whole suite, so unrelated references stay untouched.
- **Remove stale references.** Renaming or deleting a preview leaves its old PNG behind. Delete it in the same commit.
- `:app:tasks --all` fails because AGP can't create the release preview task. Run the tasks above directly.
