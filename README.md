<p align="center">
  <a href="https://github.com/usedataplot/dataplot-kotlin">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/usedataplot/dataplot-kotlin/main/.github/assets/logo-on-dark.png">
      <img alt="DataPlot" src="https://raw.githubusercontent.com/usedataplot/dataplot-kotlin/main/.github/assets/logo-on-light.png" width="260">
    </picture>
  </a>
</p>

<h1 align="center">DataPlot for Kotlin</h1>

<p align="center">Know what people do in your app, with privacy rules built in.<br>For Android apps.</p>

<p align="center">
  <a href="https://github.com/usedataplot/dataplot-kotlin/tags"><img alt="Version" src="https://img.shields.io/github/v/tag/usedataplot/dataplot-kotlin?style=flat-square&color=5e6ad2&labelColor=1f2937&label=version"></a>
  <a href="https://github.com/usedataplot/dataplot-kotlin/actions/workflows/ci.yml"><img alt="Tests" src="https://img.shields.io/github/actions/workflow/status/usedataplot/dataplot-kotlin/ci.yml?branch=main&style=flat-square&label=tests&labelColor=1f2937"></a>
  <a href="https://developer.android.com"><img alt="Android 6 or later" src="https://img.shields.io/badge/Android-6%2B-5e6ad2?style=flat-square&labelColor=1f2937"></a>
  <a href="https://github.com/usedataplot/dataplot-kotlin/blob/main/LICENSE"><img alt="MIT license" src="https://img.shields.io/badge/license-MIT-5e6ad2?style=flat-square&labelColor=1f2937"></a>
</p>

> **Early days.** DataPlot is in development and not open to everybody yet. Until 1.0, a new minor version
> may change the API. The [changelog](CHANGELOG.md) says what to do then.

- **Private by default.** It asks your project what it may collect, before it reads or stores
  anything. It never uses the advertising ID.
- **Reliable.** Events survive restarts and lost connections, and are never counted twice.
- **Out of the way.** Every method returns at once, may be called from any thread, and none throws.
- **No dependencies.** Works with Compose, views and any navigation library.

## Install

It is on Maven Central, which new Android projects already use. In the `build.gradle.kts` of your app:

```kotlin
dependencies {
    implementation("io.github.usedataplot:dataplot-android:0.1.0")
}
```

It needs Android 6 (API level 23) and Kotlin 2.1.

## Quick start

The key and the host are on the setup page of your project.

```kotlin
import io.github.usedataplot.DataPlot

class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DataPlot.initialize(this, apiKey = "dp_…", host = "https://…")
    }
}
```

Name the class in your manifest, with `<application android:name=".MyApp">`. Then, from anywhere:

```kotlin
DataPlot.screen("Pricing")
DataPlot.track("upgrade_clicked", mapOf("plan" to "pro"))
DataPlot.identify("user_123", mapOf("plan" to "pro"))
```

In Compose, `LaunchedEffect(Unit) { DataPlot.screen("Pricing") }` records each time a screen appears.

Properties can be text, numbers, booleans, dates, enums, `UUID`, `URL`, and lists and maps of them.
Anything else is left out.

An emulator reaches your computer's `localhost` at `http://10.0.2.2`. Android only allows `http://`
where a [network security configuration](example/src/main/res/xml/network.xml) says so.

[`example`](example) is a small app that uses all of it.

## Events with a name

```kotlin
DataPlot.track(
    name = "Checkout completed",            // what your team reads
    id = "checkout_completed",              // what reports use: never change it
    description = "The payment went through",
    properties = mapOf("total" to 49),
)
```

Leave out `id` and it is made from the name.

## What it collects

Each project has a data policy, chosen in DataPlot under **Data and privacy**. The SDK asks for it
when it starts. Code can make it stricter, never looser:

```kotlin
DataPlot.initialize(this, apiKey, host) {
    policy = DataPolicy.EU
    // or: DataPolicy(location = DataPolicy.Location.COUNTRY, technical = false, blocked = listOf("email"))
}
```

Until it knows the policy, the SDK reads nothing about the device, stores nothing and sends nothing.
What you track in the meantime waits in memory. It never uses the advertising ID. The version and
build of your app are always sent. What it stores is left out of backups.

The only permission it adds is `INTERNET`. Your answers under **Data safety** in the Play Console have
to cover what your policy collects, and what you send yourself.

### Asking for consent

Where the policy asks people first (visitors from Europe, unless you turn that off), nothing is
stored or sent until they agree:

```kotlin
// In the screen that can ask
override fun onStart() {
    super.onStart()
    DataPlot.configure { onConsentNeeded = ::showBanner } // on the main thread
}

override fun onStop() {
    super.onStop()
    DataPlot.configure { onConsentNeeded = null }
}
```

It is called right away if they still have to be asked, so also after the phone is turned. Then, from
the buttons:

```kotlin
DataPlot.grantConsent() // also sends what waited
DataPlot.denyConsent()  // stops, and forgets who they are
```

The answer is remembered. `DataPlot.consent` says `GRANTED`, `DENIED`, `NEEDED`, `NOT_NEEDED` or
`UNKNOWN`.

A policy helps you follow the law. It does not do it for you: what you must ask and tell people
depends on where they are and what you use the data for.

## Methods

Every method returns at once and may be called from any thread. None throws.

| Method | Does |
|---|---|
| `screen(name, properties)` | Sends `screen_viewed` |
| `track(event, properties)`, `track(name = …)` | Records an event. Properties are copied when you call it |
| `identify(userId, traits)` | Sends `$identify`; later events carry `user_id` |
| `group(groupId, traits)` | Sends `$group`; later events carry `context.group_id` |
| `reset()` | Forgets the user and group and starts a new anonymous ID. Call it on sign-out |
| `grantConsent()`, `denyConsent()`, `consent` | The person's answer, and whether to ask |
| `optOut()`, `optIn()`, `hasOptedOut` | Stops and restarts collection on this device. Remembered |
| `flush { … }` | Sends everything waiting now, then calls back |
| `shutdown { … }` | Sends what is left and stops |
| `configure { flushAt = 50 }` | Changes options after `initialize` |
| `debug()` | Logs what the SDK does, under `DataPlot` in Logcat |

`DataPlotClient(context, apiKey, host)` makes a client of your own, for several projects in one app.
Give each its own `storage`.

## Options

| Option | Default | |
|---|---|---|
| `policy` | the project's | A preset or single settings. Only makes it stricter |
| `remotePolicy` | `true` | Ask DataPlot for the project's policy. When off, only `policy` decides here |
| `onConsentNeeded` | | Called when this person has to be asked |
| `context` | | Sent with every event |
| `flushAt` | `20` | Send once this many events are waiting (at most 500) |
| `flushInterval` | `5.seconds` | Send waiting events after this long |
| `maxQueueSize` | `1000` | Most events kept while offline; the oldest are dropped first |
| `timeout` | `10.seconds` | Give up on a request after this long and retry it |
| `storage` | `Storage.Device()` | `Storage.Device("name")`, or `Storage.Memory` to keep nothing |
| `debug` | `false` | Log what the SDK does |

## How it sends

- Sends batches of up to 500 events to `POST {host}/v1/events`.
- Retries `5xx`, `408`, `429` (after `Retry-After`) and network errors with exponential backoff and
  jitter, keeping each event's `event_id` so the server can deduplicate. `413` splits the batch,
  `401` stops sending until `configure` gives a new key, `402` drops the batch and pauses for five
  minutes, and other `4xx` drop it.
- Sends what is waiting when the app goes to the background, and keeps what could not be sent.

## Other platforms

There are SDKs for [browsers](https://github.com/usedataplot/dataplot-web),
[Node.js](https://github.com/usedataplot/dataplot-server), [React
Native](https://github.com/usedataplot/dataplot-react-native),
[Swift](https://github.com/usedataplot/dataplot-swift),
[Flutter](https://github.com/usedataplot/dataplot-flutter),
[Python](https://github.com/usedataplot/dataplot-python),
[Go](https://github.com/usedataplot/dataplot-go), [PHP](https://github.com/usedataplot/dataplot-php),
[Ruby](https://github.com/usedataplot/dataplot-ruby),
[Java](https://github.com/usedataplot/dataplot-java),
[.NET](https://github.com/usedataplot/dataplot-dotnet),
[Unity](https://github.com/usedataplot/dataplot-unity) and [Unreal
Engine](https://github.com/usedataplot/dataplot-unreal) too.

## Help and contributing

Found a bug, or missing something? [Open an issue](https://github.com/usedataplot/dataplot-kotlin/issues).
Pull requests are welcome: [how to contribute](CONTRIBUTING.md).
What changed in each version is in the
[changelog](CHANGELOG.md).

## License

[MIT](LICENSE)
