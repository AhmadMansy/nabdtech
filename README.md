<div align="center">

<img src="desktopApp/icons/nabd.png" width="112" alt="NabdTech icon">

# NabdTech · نبض التقنية

**Tech and AI news, without the noise.**<br>
A bilingual reader for Android and desktop that collects the news on your own device.

[![License: MIT + NO CLAUDE](https://img.shields.io/badge/License-MIT_%2B_NO_CLAUDE-FF7355?style=for-the-badge&labelColor=0B1210)](LICENSE)
![Android 8+](https://img.shields.io/badge/Android-8%2B-1F5F52?style=for-the-badge&labelColor=0B1210)
![Windows, macOS, Linux](https://img.shields.io/badge/Windows_·_macOS_·_Linux-1F5F52?style=for-the-badge&labelColor=0B1210)
![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-1F5F52?style=for-the-badge&labelColor=0B1210)

**[⬇ Download](https://github.com/AhmadMansy/nabdtech/releases/latest)** · [Website](https://sanabelapps.com/en/opensource/nabdtech/) · [العربية](README.ar.md)

<img src="docs/screenshots/desktop-en.png" width="860" alt="The NabdTech desktop app showing a grid of tech stories">

</div>

NabdTech pulls in tech and AI news from 37 English and Arabic sources, puts reports of the same story together, and shows you what most of them are covering. There is no account, no ads and no tracking. There isn't even a server: each device fetches the feeds itself and keeps its own data.

## Screens

| | | |
|:---:|:---:|:---:|
| <img src="store/graphics/en-US/phoneScreenshots/1-news.png" width="250" alt="News feed"> | <img src="store/graphics/en-US/phoneScreenshots/2-reader.png" width="250" alt="Article with a summary"> | <img src="store/graphics/en-US/phoneScreenshots/3-today.png" width="250" alt="Daily briefing"> |
| <img src="store/graphics/en-US/phoneScreenshots/4-cards.png" width="250" alt="Swipe cards"> | <img src="store/graphics/en-US/phoneScreenshots/5-following.png" width="250" alt="Followed words and topics"> | <img src="store/graphics/en-US/phoneScreenshots/6-on-device.png" width="250" alt="On-device AI settings"> |

<sub>These are the real screens with sample stories.</sub>

## What it does

- **One story, all its coverage.** Reports of the same event are grouped, with a count of how many outlets carry it.
- **Clean reading.** Articles open as plain text and pictures, without menus or pop-ups. When a site only shares a preview, NabdTech says so and links to the original.
- **Add almost any source.** Paste a website, RSS link, YouTube channel, subreddit, Bluesky or Mastodon account, GitHub repository, or just some words.
- **Follow what matters.** Get notified about a word, a topic, one source, or how a single story develops. Mute the rest.
- **Arabic and English.** The whole app works in both, with proper right-to-left layout.
- **Your data moves with you.** Back up your sources, settings and saved stories to one file, and restore it on another device.

### Optional AI

The app is complete without AI, and it's off until you turn it on. It can summarise articles, write a daily briefing, translate stories, answer questions about an article, and move stories up that match interests you describe in your own words.

| Choice | Where article text goes | Cost |
|---|---|---|
| **On this phone** (Android, 64-bit) | Nowhere. Gemma 4 E2B runs on the phone after a 2.5 GB download. | Free |
| **Claude or Gemini** | To that service, with your own API key | Billed to your account |
| **OpenAI-compatible** | To the address you choose, including a model on your own network | Depends on the service |

AI can get details wrong, so check anything important against the article. On-device models are slower and make more mistakes than online ones; a phone with 8 GB of memory or more is recommended.

## Install

Get the latest files from [Releases](https://github.com/AhmadMansy/nabdtech/releases/latest):

- **Android 8 or later:** open the `.apk` on your phone and allow the installation.
- **Windows:** run the `.msi`. It isn't code-signed yet, so Windows may ask you to confirm.
- **macOS and Linux:** [build it from source](#build-it-yourself). These builds haven't been tested yet.

## Build it yourself

You need JDK 21 and, for Android, the Android SDK.

```sh
./gradlew :desktopApp:run                 # run on this computer
./gradlew :androidApp:assembleRelease     # Android APK
./gradlew :desktopApp:packageMsi          # Windows installer (packageDmg on macOS, packageDeb on Linux)
```

```sh
./gradlew :shared:jvmTest                 # quick tests, no network
NABD_LIVE=1 ./gradlew :shared:jvmTest     # also checks the real feeds
NABD_STORE=1 ./gradlew :shared:jvmTest    # redraws the pictures on this page
```

Without a `keystore.properties` file, release builds are signed with your own debug key. That's fine for personal use.

## How it's built

Kotlin Multiplatform and Compose Multiplatform, with almost everything in one shared module.

| Path | What's there |
|---|---|
| `shared/` | The app itself: `Repo.kt` holds data and refreshing, `Stories.kt` groups coverage, `Extractor.kt` cleans articles, `Ai.kt` talks to AI models, `Sources.kt` lists the default feeds |
| `androidApp/` | Android storage, notifications, background checks and the on-device model |
| `desktopApp/` | Desktop window, tray and storage |
| `store/` | Google Play listing and pictures |

**API keys** are encrypted with the Android Keystore on phones and with your Windows account on Windows. On macOS and Linux they sit in a file only your user account can read. Backups never include them.

## Contributing

Bug reports, new sources and pull requests are welcome. Please run the quick tests first. For a new default source, add one line to `Sources.kt` and check it with `NABD_LIVE=1`.

## License

[MIT + NO CLAUDE (MITNC-1.0)](LICENSE) © 2026 Ahmed Mansy ([SanabelApps](https://sanabelapps.com)).

Everyone may use, change, share and sell this code, as with MIT, except Anthropic and its affiliates. That exception makes it source-available rather than OSI open source.

The IBM Plex Sans Arabic typeface has its own [license](FONT-LICENSE.txt). The optional Gemma model is downloaded separately under its own terms. News articles belong to their publishers.
