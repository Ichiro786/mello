<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="branding/logo/final/tubio-wordmark-white.svg">
    <img alt="Tubio" src="branding/logo/final/tubio-wordmark-black.svg" width="260">
  </picture>
</p>

<p align="center"><b>A calm, cinematic YouTube and YouTube Music client for Android TV.</b></p>

<p align="center">
  <a href="https://github.com/abdoatsss/tubio/releases/latest/download/Tubio.apk"><b>⬇ Download Tubio.apk</b></a> ·
  <a href="https://github.com/abdoatsss/tubio/releases/latest">All downloads and release notes</a>
</p>

<p align="center">
  <img src="screenshots/home.jpg" alt="Home screen" width="100%">
</p>

<table>
  <tr>
    <td><img src="screenshots/who-is-watching.jpg" alt="Who's watching"></td>
    <td><img src="screenshots/sidebar.jpg" alt="Sidebar"></td>
  </tr>
  <tr>
    <td><img src="screenshots/player.jpg" alt="Player with speed menu"></td>
    <td><img src="screenshots/playlist.jpg" alt="Playlist"></td>
  </tr>
</table>

## Music

<p align="center">
  <img src="screenshots/music.jpg" alt="Tubio Music: Listen Now with Quick Picks" width="100%">
</p>

Open the **♪** tab. Tubio Music is built for the remote:

- **Listen Now, Explore, Library, Stats**, plus search for songs, artists, albums, videos and playlists.
- **A full-screen song player** with Up Next, synced lyrics, speed and sleep timer.
- **Hold OK** on anything to play next, add to the queue, save to a playlist, start a radio or jump to the artist.
- **One sign-in.** The same QR code as the video side brings in your liked music and playlists.

## Features

- **Feels like a streaming service.** Full-screen artwork, big titles and rows of cards floating over the picture.
- **Only the essentials.** Home, Subscriptions, History and Playlists up front. Shorts, Live, Gaming, Music, News and the rest wait in **More**.
- **Who's watching?** A profile per account, plus Guest. Add one by scanning a QR code with your phone.
- **A quiet player.** Thin progress bar, small icons, quick menus for subtitles, audio language and speed. SponsorBlock built in.
- **Cast from your phone.** Tubio shows up in the YouTube app's cast menu, or link once with a TV code.
- **Make it yours.** Colour schemes, card size, a big title on every row, tab bar on or off.
- **Light on old boxes.** The glass look is drawn with cheap gradients, and playback starts fast.

## Install

| Download | For |
|---|---|
| [**Tubio.apk**](https://github.com/abdoatsss/tubio/releases/latest/download/Tubio.apk) | Any device (universal). Use this link in the **Downloader** app on Fire TV |
| [Tubio-armv7.apk](https://github.com/abdoatsss/tubio/releases/latest/download/Tubio-armv7.apk) | Most TV boxes and sticks, smaller download |
| [Tubio-arm64.apk](https://github.com/abdoatsss/tubio/releases/latest/download/Tubio-arm64.apk) | 64-bit devices |

Android TV / Google TV 8.0 or newer. Tubio updates itself from GitHub Releases (Settings › About).

<details>
<summary>Phone can't find the TV in the cast menu?</summary>

Make sure the phone and the TV are on the same Wi-Fi. If the TV runs a VPN app, exclude Tubio from the VPN (split tunneling) or allow LAN connections in the VPN app: Android blocks local connections to apps while a full VPN is on. Linking with a TV code (Settings › Link phone & remote) works in every case.
</details>

<details>
<summary>Installed 1.0.0?</summary>

It was signed with a temporary key. Uninstall it once, then install the latest release; updates work normally from then on.
</details>

## Build

JDK 21 and the Android SDK:

```bash
git clone --recurse-submodules https://github.com/abdoatsss/tubio.git
cd tubio
git -C MediaServiceCore apply ../patches/MediaServiceCore.patch
git -C SharedModules apply ../patches/SharedModules.patch
./gradlew :smarttubetv:assembleDebug
```

Debug builds install as `app.tubio.debug`, next to the official app. If playback breaks after an unusual build, run `./gradlew clean` first. Pull requests are welcome.

## Credits

Tubio is an independent fork of [SmartTube](https://github.com/yuliskov/SmartTube). Its YouTube libraries ([MediaServiceCore](https://github.com/yuliskov/MediaServiceCore), [SharedModules](https://github.com/yuliskov/SharedModules)), player engine and most features come from SmartTube. Many thanks to [yuliskov](https://github.com/yuliskov) and all SmartTube contributors.

The music engine (playback, YouTube Music access, lyrics) comes from Convx, GPL-3.0; see [music/LICENSE](music/LICENSE) and [music/NOTICE](music/NOTICE). Icons are from [Lucide](https://lucide.dev), ISC.

## Privacy

No servers, no accounts of its own, no ads, no analytics, no crash reporting. See [PRIVACY.md](PRIVACY.md).

## License

[GNU AGPL v3.0](LICENSE). SmartTube code keeps its MIT notice in [LICENSE-SMARTTUBE](LICENSE-SMARTTUBE); third-party components keep their own licenses ([NOTICE](NOTICE)).

Tubio is not affiliated with, endorsed by or sponsored by Google or YouTube. "YouTube" and "Android TV" are trademarks of Google LLC. Tubio does not host any content; use it in line with YouTube's Terms of Service and your local laws. Provided "as is", without warranty.
