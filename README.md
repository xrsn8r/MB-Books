# MB Books

A reader and audiobook player for Android, in one app and in one place in the book. It belongs with [MaterialBox](https://github.com/xrsn8r/MaterialBox) and [MB Music](https://github.com/xrsn8r/MaterialBox-Music).

![Home, a book, reading, listening, the library and search, with made-up books](docs/screens.webp)

- **Read:** EPUB books with real pages. Turn them with a tap or a swipe, or scroll instead. Pages can be black, grey, like paper or in the colour of the cover, with the text size and line spacing you like. Hold a word to choose text, then highlight, copy or share it.
- **Listen:** audiobooks with chapters, the speed you like for each book, and a sleep timer that can wait for the end of the chapter. It plays on with the screen off, and headphones start it again.
- **Android Auto:** go on with a book where you stopped, choose another or jump to a chapter, also by voice. The skip buttons on the steering wheel move 30 seconds. It needs [one setting](#android-auto) first.
- **Both together:** with the text and the audiobook of the same book, **Listen from here** and **Read here** take you to the same chapter, at roughly the same spot.
- **Your own files:** add EPUB files and audiobooks (M4B, MP3 and others, also in a ZIP) from your phone, or open an EPUB from another app.
- **Addons:** paste a repository link under **Settings → Addons**. Addons in the [Cinder format](https://github.com/TrexxyMon/Cinder-Extensions) can look for copies of a book. The app comes with none. One that works with OPDS connects it to your own book server. They run closed off from your phone, your files and the other addons, so a few that need Cinder's own browser don't work. Addons are made by others, and what they find is up to them: only get books you have the right to.
- **TorBox:** some addons find links that need [TorBox](https://torbox.app). Sign in once, under **Settings → Addons** or in Settings, and all of them can use it.
- **Whole series:** when a copy turns out to hold several books, you choose which to download, and each becomes a book of its own. This works for copies that come through TorBox. With your OpenRouter key, AI sorts collections whose file names aren't clear.
- **OpenRouter key:** can be shared with MaterialBox through your own sync server, so it only has to be entered once.
- **Languages:** hide copies in languages you don't read, and choose the only ones audiobooks may be in, under **Settings → Languages**. Many addons don't say what a copy is in; those stay, below the ones that do, unless you hide them too.
- **Recommendations:** with your own [OpenRouter](https://openrouter.ai) key, an AI model you choose suggests books on Home, each with a reason. Swipe to one, then add it to **Want to read** or turn it down. **Ask for a book** takes a wish in your own words. Only books that Google Books or Open Library know are shown. Each request sends the titles and authors in your library, the ones you turned down and what you write about your taste to OpenRouter and the model's maker. Nothing is sent without a key and a model.
- **Book details** come from Google Books (with your own free API key), Apple's audiobooks and [Open Library](https://openlibrary.org). Drag them into the order you trust. They get the titles you search for and the ones in your library, nothing else.
- **Living cover:** every page takes its light from the cover of the book you're in.

What it can't do yet: open PDF or Kindle files, stream an audiobook before it's downloaded, or sync between devices.

## Install

Download the APK from [Releases](https://github.com/xrsn8r/MB-Books/releases/latest) on a phone with Android 12 or newer. After that, the app offers its own updates.

## Android Auto

Android Auto hides apps that don't come from the Play Store until you allow them, once:

1. On your phone, open **Settings → Connected devices → Connection preferences → Android Auto**.
2. At the bottom, tap **Version**, then tap **Version and permission info** ten times and choose **OK**.
3. Open the three-dot menu there, choose **Developer settings**, and turn on **Unknown sources**.
4. Connect to the car again. If the app isn't there yet, add it under **Customize launcher** on the same page.

## Build

```bash
git clone --recurse-submodules https://github.com/xrsn8r/MB-Books
```

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

It needs JDK 21 and Android SDK 37. Code shared with the other apps comes from the `materialbox` submodule. [RELEASING.md](RELEASING.md) explains releases, and [docs/DESIGN.md](docs/DESIGN.md) how it looks and why.

The reading font is [Literata](https://github.com/googlefonts/literata), under the [SIL Open Font License](licenses/Literata-OFL.txt).
