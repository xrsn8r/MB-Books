# MB Books

A reader and audiobook player for Android, in one app and in one place in the book. It belongs with [MaterialBox](https://github.com/xrsn8r/MaterialBox) and [MB Music](https://github.com/xrsn8r/MaterialBox-Music).

![Home, a book, reading, listening, the library and search, with made-up books](docs/screens.webp)

- **Read:** EPUB books with real pages. Turn them with a tap or a swipe, or scroll instead. Pages can be black, grey, like paper or in the colour of the cover, with the text size and line spacing you like. Hold a word to choose text, then highlight, copy or share it.
- **Listen:** audiobooks with chapters, the speed you like for each book, and a sleep timer that can wait for the end of the chapter. It plays on with the screen off, and headphones start it again.
- **Both together:** with the text and the audiobook of the same book, **Listen from here** and **Read here** take you to the same chapter, at roughly the same spot.
- **Your own files:** add EPUB files and audiobooks (M4B, MP3 and others, also in a ZIP) from your phone, or open an EPUB from another app.
- **Addons:** paste a repository link under **Settings → Addons**. Addons in the [Cinder format](https://github.com/TrexxyMon/Cinder-Extensions) can look for copies of a book. The app comes with none. One that works with OPDS connects it to your own book server. They run closed off from your phone, your files and the other addons, so a few that need Cinder's own browser don't work. Addons are made by others, and what they find is up to them: only get books you have the right to.
- **TorBox:** some addons find links that need [TorBox](https://torbox.app). Connect your account in Settings.
- **Book details** come from Google Books (with your own free API key), Apple's audiobooks and [Open Library](https://openlibrary.org). Drag them into the order you trust. They get the titles you search for and the ones in your library, nothing else.
- **Living cover:** every page takes its light from the cover of the book you're in.

What it can't do yet: open PDF or Kindle files, stream an audiobook before it's downloaded, or sync between devices.

## Install

Download the APK from [Releases](https://github.com/xrsn8r/MaterialBox-Books/releases/latest) on a phone with Android 12 or newer. After that, the app offers its own updates.

## Build

```bash
git clone --recurse-submodules https://github.com/xrsn8r/MaterialBox-Books
```

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

It needs JDK 21 and Android SDK 37. Code shared with the other apps comes from the `materialbox` submodule. [RELEASING.md](RELEASING.md) explains releases, and [docs/DESIGN.md](docs/DESIGN.md) how it looks and why.

The reading font is [Literata](https://github.com/googlefonts/literata), under the [SIL Open Font License](licenses/Literata-OFL.txt).
