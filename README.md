<p align="center"><img src="app/src/main/res/drawable-nodpi/ic_telecord_logo.png" width="128" alt="Telecord"></p>

# Telecord

A native Kotlin / Jetpack Compose Discord client with a Telegram-style layout.
Servers behave like Telegram groups with topics, DMs like chats, and your own folders sit on top as tabs.

- **Developer:** MoonWalker440
- **Version:** 3.0.0
- **Platform:** Android 5.0+ (minSdk 21)
- **Built with:** Kotlin, Jetpack Compose (Material 3), OkHttp, Coil, Media3

> Third-party Discord clients are not endorsed by Discord. Use at your own risk.

## Vision

Take the speed and calm of a Telegram client (folders, topics, swipe gestures, true-black AMOLED theme)
and put it on top of Discord's servers, channels, threads and forums, without a web view.

## Credits

Telecord is an independent project, but it learned from and borrowed ideas from the work below. Thank you to all of these authors.

| Source | Author | What it contributed |
| --- | --- | --- |
| [Lampcord](https://github.com/l6t9/Lampcord) | l6t9 | App architecture, the Discord Android client identity used for requests, and the approach to solving Discord's captcha (hCaptcha / reCAPTCHA in a WebView, then retrying with `X-Captcha-*` headers) |
| [entinyGram](https://github.com/entinyGram/android), [FAgram](https://github.com/FAgram), [Inugram](https://github.com/inugram) | Oleksii Kulinich (entinyGram) and the Inugram / FAgram authors | The Telegram-style look, appearance settings and many settings ideas |
| Plus Messenger | Plus Messenger developers | Side drawer with banner, upload bubbles with progress, coloured settings tiles |
| Revenge (revenge-bundle) | Revenge developers | Plugin and theme ideas (message logger, silent typing, gradient themes) |
| Vendroid | Vendroid developers | The earlier WebView-based app this one was rewritten from |
| Telegram | Telegram FZ-LLC | Visual reference for the chat, profile and topic screens |

Licence note: Lampcord is published under GPL-3.0 and entinyGram under the MIT licence. Telecord reuses ideas
and approaches from them, not copied source files. If you ever copy code directly from a GPL-3.0 project,
the combined work has to follow that licence as well.

## Building

Telecord is built with GitHub Actions (see `.github/workflows`). The app id is `dev.telecord.app`,
it is signed with the keystore in `app/`, and `versionCode = 100 + GITHUB_RUN_NUMBER`, so every new build installs over the old one.

## Honest limitations

- Discord has no public API for voice or video calls in third-party clients, so "Call" opens the chat in the Discord app.
- Discord has no real read receipts, so the blue double tick is inferred.
- Scheduled messages are sent by your phone, not by Discord, so the phone has to be on and online.
