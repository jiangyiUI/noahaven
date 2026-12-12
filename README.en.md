<div align="center">

[简体中文](README.md) | **English**

</div>

<p align="center">
  <img src="logo.png" alt="Noa Haven" width="192">
</p>

<h1 align="center">Noa Haven</h1>

<p align="center">
  A native Android local media hub covering video, music, images, comics, and book reading.<br>
  Forked from <a href="https://github.com/anilbeesetti/nextplayer">Next Player</a>, with Material You design, no ads, and no tracking.
</p>

<p align="center">
  <a href="https://github.com/jiangyiUI/noahaven/releases">Releases</a>
  ·
  <a href="https://github.com/anilbeesetti/nextplayer">Upstream</a>
  ·
  Package <code>dev.jiangyiui.noaplayer</code>
  ·
  <a href="LICENSE">GPL v3.0</a>
</p>

## Features

### 📚 Bookshelf & Reading

- **Formats**: Scans **TXT / EPUB / PDF** under whitelisted folders.
- **Groups**: Create, move, rename, and delete groups.
- **Sorting**: Sort by recent read or recent activity.
- **Reading status**: **All / Unread / Reading / Finished**, with status-bar filters and per-status counts.
- **Removed category**: Missing files move to **Removed**, while reading progress, bookmarks, and chapter overrides are preserved.
- **Multi-select actions**: Mark as read / unread, rename, copy files, move files, share, move to another group, or remove from shelf; removing only deletes the shelf entry, never the file on disk.
- **Search**: In-shelf search, global book search, and full-text search; browse search can locate the file's folder, and results support long-press multi-select.
- **Grid scrollbar**: Drag to jump quickly; auto-hidden when everything fits on one screen.
- **Reader**: Custom themes and fonts, adjustable font size, line height, margins, and background, automatic progress and last-read memory, and bookmark management.
- **Page-turn modes**: **Slide / Cover / Curl / Vertical / None**; tap the text to hide the top and bottom bars.
- **TOC panel**: Auto-locate the current chapter, dim read chapters, reverse order, and use the chapter scrollbar.
- **Chapter operations**: Unified chapter detection, rule-based re-chaptering, and chapter removal for TXT / EPUB / PDF.
- **Format features**: EPUB covers and TOC; PDF password protection, body images, and scanned-page fallback.

### 🎬 Video & Playback

- **Video library**: **Tree / Folder / File** browsing modes with grid / list / grid-of-nine layouts.
- **Player**: Based on Media3, with audio and subtitle track selection, external subtitles, dual subtitles, subtitle delay, and playback speed control.
- **Picture & sound**: Fit / stretch / crop / 100% ratios, volume boost, and brightness gestures on the left / volume gestures on the right.
- **Playback & history**: Playback controls lock, picture-in-picture, background playback, playlists, and playback history.
- **Watched marks**: Automatically tracks viewing progress and supports manually toggling watched status.

### 🖼️ Images & Comics

- **Image viewer**: Swipe to turn pages, pinch to zoom, double-tap to magnify, and drag to pan.
- **Categories & ordering**: Images / Comics dual tabs; long-press drag to reorder and the order is remembered.
- **Comic library**: Scans local **CBZ / ZIP / PDF** archives and image folders, with natural page sorting and password support for encrypted ZIP / CBZ.
- **Comic reader**: Paging and zooming, wide images shown half-width by default, swipe past the edge to turn pages, inertial fling, a snap-to-page progress bar, single-tap to toggle the top and bottom bars, and left / right reading directions.

### 🎵 Music

- **Music playback**: Browse and play music (Media3), sharing the playlist and history system with video.
- **Lyrics**: LRC lyric subtitles are supported in audio mode.

### ⚙️ General

- **Bottom bar**: Drag to reorder tabs, configure button visibility, and keep **More** pinned to the end.
- **Network storage**: Supports SMB / FTP / SFTP / WebDAV.
- **Media browsing**: Search history, favorite folders, and `.nomedia` ignore rules.
- **Appearance**: Material 3 (Material You) dynamic theming.
- **Platform**: Android TV support.
- **Privacy**: No ads, no tracking, and no excessive permissions.

### 💾 Settings & Backup

- **Backup & restore**: Export and import complete backups as ZIP files.
- **Backup contents**: App settings, player and reader preferences, bookshelf and groups, network connections and SSH keys, watch history and watched marks, book / comic reading progress, and encrypted-document passwords.
- **Legacy compatibility**: Older JSON settings backups can still be imported.
- **Reading settings**: Reader themes and reading preferences are centrally managed in Settings.

## Building

Requires JDK 17 and the Android SDK.

```bash
./gradlew assembleDebug
```

Release builds require your own signing configuration; the repository does not ship any release keys.

## Player Intent API

Supports an MX Player–compatible VIEW intent. See [PLAYER_API.md](PLAYER_API.md) for details.

## Acknowledgements

- **Upstream project**: [Next Player](https://github.com/anilbeesetti/nextplayer).
- **Other projects**: The open-source projects listed in the README history, including Findroid, Just (Video) Player, LibreTube, ReadYou, Seal, and others.

## License

This project is licensed under the GNU General Public License v3.0. As a derivative work of Next Player, distribution must comply with GPL-3.0 as well.
