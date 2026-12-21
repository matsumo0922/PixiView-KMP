
<h1 align="center">PixiView</h1>

<p align="center">
Enjoy a comfortable FANBOX life with PixiView!<br>
PixiView is an unofficial Android & iOS client app for pixivFANBOX.
</p>

<div align="center">
  <a href="./LICENSE">
    <img alt="LICENSE" src="https://img.shields.io/badge/license-CC--BY--NC%204.0-lightgrey" />
  </a>
  <a href="">
    <img src="https://img.shields.io/badge/supports-Android%208+-AD2A5A">
  </a>
  <a href="https://open.vscode.dev/matsumo0922/PixiView-KMP">
    <img alt="Open in VSCode" src="https://img.shields.io/static/v1?logo=visualstudiocode&label=&message=Open%20in%20Visual%20Studio%20Code&labelColor=2c2c32&color=007acc&logoColor=007acc" />
  </a>
</div>

<hr>

<p align="center">
    <img src="media/google_play/screenshots.png" width="2048" alt="screenshots">
</p>

<p align="center">Do you speak Japanese? Japanese <a href="./README-JA.md">READEME</a> is Here!</p>

## Status
#### Ready!! :rocket:

Now available on GooglePlay and AppStore! Please download from the link below.
Or, if you're an mobile developer, you can build the app and install it yourself.
Contributions are always welcome. Try building your app by following the section below.

#### [Download](https://apps.apple.com/jp/app/fanviewer/id6476085758) from AppStore
#### [Download](https://play.google.com/store/apps/details?id=caios.android.fanbox) from GooglePlay
#### [Download](https://github.com/matsumo0922/PixiView-KMP/releases) from GitHub

## Why?

There was only a web version of FANBOX, which was a bit inconvenient for viewing posts on smartphones. By developing natively for smartphones, we have been able to include several convenient features such as the ability to download posts and receive new notifications.

## Tech Stack

- [Kotlin](https://kotlinlang.org/)
- [Kotlin Coroutines](https://kotlinlang.org/docs/coroutines-overview.html)
- [Kotlin Flow](https://kotlinlang.org/docs/flow.html)
- [Kotlin Multiplatform](https://www.jetbrains.com/ja-jp/kotlin-multiplatform/)
- [Jetpack Compose](https://developer.android.com/jetpack/compose?hl=ja)
- [Jetpack Compose Multiplatform](https://www.jetbrains.com/ja-jp/lp/compose-multiplatform/)
- [Material3](https://m3.material.io)

## Feature
#### Ready!!

- FANBOX
  - Accounts with no followed creators or supported plans start in Search. Follow a creator to restore the navigation bar without leaving Search. Notifications, messages, bookmarks and payment history remain available in the drawer.
  - Display posts from followed creators in chronological order.
  - Display posts from supported creators in chronological order.
  - Display followed creators.
  - Display supported creators.
  - Follow/Unfollow creators.
  - Like posts.
  - Search for creators.
  - Search by tags.
  - Search plans.
  - Display notifications.
  - Notify new posts from supported and followed creators.
  - Notify new messages from supported and followed creators.
    - On iOS, allow notifications to enable background checks. The first check establishes a baseline. iOS chooses when checks run, so notifications may arrive late or miss updates.
    - Notifications can include post titles, cover images and message text. Use iOS notification preview settings to control lock screen visibility.
  - Display messages.
- Download
  - Download in image/file/GIF format.
  - Download all images included in a post.
  - Download fan cards.
  - Bulk download function for individual creators.
- Ads
  - AdMob Native Ads

#### Not Ready...

- Pixiv integration feature.
- Widget functionality.

## Architecture
Shows the architecture diagram of the app. It's quite complex, so I've omitted some modules and dependencies to give you an overview.

```mermaid
%%{
init: {
'theme': 'neutral'
}
}%%

graph LR
  subgraph gradle
    build-logic
  end
  subgraph application
    androidApp
    iosApp
    shared
  end
  subgraph core
    common
    datastore
    model
    repository
    ui
  end
  subgraph feature
    library
    creator
    post
  end
  androidApp --> shared
  iosApp --> shared
  shared --> library
  shared --> creator
  shared --> post
  library --> ui
  library --> repository
  post --> ui
  post --> repository
  creator --> ui
  creator --> repository
  ui --> model
  repository --> datastore
  datastore --> model
  model --> common
```

The FANBOX models the screens work with are owned by this app and live in `core/model`. The
`fankt` library has its own models, and `core/repository` converts between the two. A change to a
`fankt` model therefore stops at that conversion layer instead of reaching the screens.

`core/datastore` writes bookmarks with `fankt`'s own serializer, so bookmarks saved by an earlier
version stay readable. That is a persistence boundary, not a screen one.

Contracts that are not models still come straight from `fankt`, wherever they are needed: the
exception type the network layer throws, the cookie and session storage `fankt` requires, and the
client entry point itself. Those are not part of the conversion described above.

## Remote parsing updates
When FANBOX changes its API, the app stops being able to talk to it, and a fix would otherwise reach
you only through a store update. To close that gap, the app fetches a signed bundle that builds every
FANBOX request and interprets every response, and runs it instead of code shipped in the release.
This applies to both Android and iOS.

This is used only to keep up with changes to the FANBOX API. It does not add features, and it does
not change what the app does with your data. The bundle never sees your cookies: the app sends every
request itself, after checking that it goes to FANBOX.

The bundle is verified against public keys compiled into the app. One that fails verification is
not executed. A verified bundle is cached on the device, so later launches download only what
changed, and a launch that cannot reach the delivery target runs the cached one. When there is no
bundle to run, as on a first launch that cannot reach the delivery target, the app uses the same
code as it was when the release was built. Fixes published since then apply the next time the app
starts and loads a bundle.

What the app fetches is not whatever was published most recently. A bundle reaches the delivery
target the app reads only when someone promotes it there deliberately; work that has not been
promoted stays on a separate target the app does not read. Turning on developer mode switches the app
to that separate target, which is how a bundle gets checked before it is promoted. The change applies
the next time the app starts. Each target has its own cache, so a bundle cached from one never runs
in place of the other. A faulty bundle is fixed by publishing a corrected one or by rolling
the delivery target back to the previous one.

Both Android and iOS report bundle loads and versions to Firebase Analytics. Both platforms
report bundle load and response handling failures to Firebase Crashlytics. These reports
carry neither response contents nor credentials. The Information section of the settings screen
shows which bundle is handling FANBOX: the commit it was built from, followed by `(cache)` when it was
loaded from the cache, or `Native` when the app is using the code it was released with.

## Static analysis

Static analysis uses detekt 2.0.0-alpha.6, its ktlint wrapper, and Compose rules 0.6.8.
The root task checks root/build-logic Kotlin files; module tasks check each module's Kotlin files.

```bash
./gradlew detekt reportMerge --continue
./gradlew :androidApp:lintDebug
```

Run `./gradlew detekt --auto-correct --continue` to format code, then rerun without auto-correction.
The merged Checkstyle report is `build/reports/detekt/merge.xml`; module HTML reports are under each module's `build/reports/detekt/detekt.html`.
Merging includes only plain detekt reports.

Functions and constructors use separate parameter lines for three or more parameters, or whenever a parameter has a default value.
`FunctionSignature` and `ClassSignature` enforce the parameter-count threshold.
Review default-parameter wrapping, named arguments and wrapping at call sites, placing `modifier` first, and composable PascalCase names and screen prefixes manually.
Method chains allow two calls per line, excluding property accesses.
`MaxChainedCallsOnSameLine` is disabled because it also counts properties; review method chains and per-link Modifier wrapping manually.
Line length does not determine wrapping.

`config/detekt/detekt.yml` matches the shared Agents template.
Complexity and function-count thresholds use detekt defaults; function-count limits are 11.
Only declarations with a concrete reason to stay together use `@Suppress`, with that reason directly above the annotation.
Exceptions cover flows requiring initial cursor fetching, screen event handlers, declarative UI builders, and effects whose navigation or focus timing must be preserved.
Cleanup of the unused fork is tracked in the [Pager/Snapper migration](https://github.com/matsumo0922/PixiView-KMP/issues/163) issue.
The [iOS entry point migration](https://github.com/matsumo0922/PixiView-KMP/issues/164) requires coordinated Swift changes; [Modifier double application](https://github.com/matsumo0922/PixiView-KMP/issues/165) preserves existing layouts until its separate cleanup.
Cyclomatic complexity checks include composables.
Modifier checks cover all visibilities, excluding previews and wrappers without their own layout.

Full mode covers Android main, host tests, and app debug; type-dependent rules do not cover iosMain.
iOS is checked with light mode and actual compilation.
Type-dependent rules run separately from the merged plain detekt report:

```bash
./gradlew detektMainAndroid detektHostTestAndroid :androidApp:detektDebug :androidApp:detektDebugUnitTest :androidApp:detektDebugAndroidTest --continue
```

Module `check` tasks and CI also run the corresponding full-mode tasks.
These tasks preserve the source sets generated by detekt and exclude generated files under build directories.
When KMP `expect`/`actual` compiler-analysis diagnostics occur, distinguish rule findings, analysis diagnostics, and actual Android/iOS compilation results.
The log-event template in `scripts/daifuku/templates/LogCategory.kt.erb` is maintained together with the generated declarations.
After generation, check formatting with `./gradlew :core:logs:detekt --auto-correct`.
Log events and their parameters are listed in `scripts/daifuku/log_definitions/`, one Markdown file per category. Definitions that are no longer sent are kept in `scripts/daifuku/log_definitions/obsoleted/`, which the generator does not read.
Each event is sent to Firebase Analytics as `<category>_<event>`, for example `billing_paywall_shown`.
Both platforms strip the query and fragment from the URL in `navigation_open_url` and open the original URL. On iOS, success means Safari View Controller finished presenting or the system accepted an external URL. Automatic links in post content do not emit this event.
The iOS device field contains the model family, such as iPhone. The machine identifier stays in `device_abis`. The user-assigned device name is excluded.
Firebase Analytics accepts up to 25 parameters per event. `pop_attempted` uses all 25, including the common fields.

On both platforms, `application_open` is sent once the root screen is at least STARTED and logging is configured. If an open was sent, stopping or disposing the screen sends `application_close` with `stay_time` in whole seconds since the open.

## iOS builds and telemetry

For both Debug and Release builds in Xcode, the Crashlytics script uploads dSYMs in the background to symbolicate crash reports.
Firebase initializes at launch. Android initializes AdMob at launch. After login and app unlock, iOS checks consent through UMP and initializes AdMob when ads can be requested. Publish the IDFA message in AdMob to let UMP present its explanation and the ATT prompt. Where required, privacy options appear next to the privacy policy in Settings. Automatic data collection for Firebase Analytics and Crashlytics is enabled in Debug builds as well.
For Kotlin non-fatal reports, iOS sends the outer exception's class name and stack addresses. It includes the full message for app-generated diagnostics passed to `recordDiagnostic`, including redacted redirect URLs for HTTP 403 errors. It omits the message for exceptions passed to `recordException`. Custom keys are sent as supplied, so callers must exclude sensitive data.

## Contribute

This app uses Gradle's Convention Plugins to standardize the build logic, and all the logic is written in a module called `build-logic`. For information on this approach, see [nowinandroid](https://github.com/matsumo0922/nowinandroid/tree/main/build-logic).

If you find a bug, want to improve a feature, or want to develop a new feature, please first write an issue. Then assign yourself and work on the development. Pull requests are always welcome :smile:

This app is monetized using AdMob. When building Android manually from GitHub, you need to write the AdMob App ID in `local.properties`. By default it contains a dummy ID, which causes it to crash on startup. Alternatively, please delete the AdMob code and build the app. In addition, various IDs are described in `local.properties`. See `androidApp/build.gradle.kts`, `shared/build.gradle.kts`, or `core/common/src/commonMain/kotlin/me/matsumo/fanbox/core/common/PixiViewConfig.kt` for details.

On iOS, the SDK reads its application ID from `GADApplicationIdentifier` in `iosApp/iosApp/Info.plist`. The iOS ad units use `ADMOB_IOS_*_AD_UNIT_ID` from `local.properties` or environment variables. Missing values fall back to Google’s iOS demo units. Demo IDs produce a build warning, including in Release.

Release builds (`bundleRelease` / `assembleRelease`) fail if any of the following Android AdMob IDs is unset or still a test ID. The error message lists the keys to set in `local.properties`. Debug builds use test IDs for unset keys.

- `ADMOB_ANDROID_APP_ID`
- `ADMOB_ANDROID_BANNER_AD_UNIT_ID`
- `ADMOB_ANDROID_NATIVE_AD_UNIT_ID`
- `ADMOB_ANDROID_REWARD_AD_UNIT_ID`
- `ADMOB_ANDROID_INTERSTITIAL_AD_UNIT_ID`

## License

```text
PixiView
Copyright 2025 daichi-matsumoto

Licensed under the Creative Commons NonCommercial License (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

https://creativecommons.org/licenses/by-nc/4.0/

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
