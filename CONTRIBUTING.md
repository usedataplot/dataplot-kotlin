# Contributing

Thank you for helping. Bug reports, questions and pull requests are all welcome.

## Before you start

For anything larger than a small fix, [open an issue](https://github.com/usedataplot/dataplot-kotlin/issues) first,
so nobody works on something that cannot be merged.

DataPlot is developed in a private repository, and each release is copied here as one commit. So a pull
request is not merged with the button: we bring your change over, credit you in the commit, and it
appears here with the next release. We tell you in the pull request when that happens.

## Work on it

You need Java 17 and the Android SDK. Android Studio has both.

```sh
./gradlew check        # tests, lint and formatting
./gradlew ktfmtFormat  # formats the code
```

[`example`](example) is a small app to try a change in. The key and the host are on the setup page of
your project:

```sh
./gradlew :example:installRelease -PapiKey=dp_… -Phost=https://…
```

| Where | |
|---|---|
| `DataPlot.kt` | The functions most apps call |
| `DataPlotClient.kt` | One client. Hands over what it is asked, in order, and returns at once |
| `Core.kt` | What happens on the thread behind it: policy, consent and identity |
| `Sender.kt`, `Retry.kt` | Sending, and what to do when that fails |
| `Queue.kt`, `Store.kt` | Events that wait, and the files on the device |
| `DataPolicy.kt`, `Rules.kt` | What may be collected |
| `Surroundings.kt`, `Device.kt` | Everything that is Android. Tests use a stand-in |

## What we look for

- **It never breaks the app that uses it.** Public methods do not throw, and nothing waits on the
  network.
- **It collects nothing by surprise.** Whatever is read from a device goes through the data policy
  first.
- **All SDKs behave the same.** The cases in [`src/test/protocol`](src/test/protocol) run against
  every SDK, in every language, and against the server.
- **No dependencies.**
- **Plain words.** Names and comments say what something is for. A comment explains why, not what.
- **A test** for every change in behavior.
