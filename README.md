# MB Books

A reader for books, manga and light novels, and an audiobook player, for Android, in one app and in one place in the book. It belongs with [MaterialBox](https://github.com/xrsn8r/MaterialBox) and [MB Music](https://github.com/xrsn8r/MaterialBox-Music).

![Home, a book, reading, listening, the library and search, with made-up books](docs/screens.webp)

- **Read:** EPUB books with real pages. Turn them with a tap or a swipe: the page bends over like paper and follows your finger, from the corner you hold. Or let them slide, or scroll instead (**Aa** while reading, or **Settings → Pages**). Pages can be black, grey, like paper or in the colour of the cover, with the text size and line spacing you like. Hold a word to choose text, then highlight, copy or share it.
- **Listen:** audiobooks with chapters, the speed you like for each book, and a sleep timer that can wait for the end of the chapter. It plays on with the screen off, and headphones start it again.
- **Android Auto:** go on with a book where you stopped, choose another or jump to a chapter, also by voice. The skip buttons on the steering wheel move 30 seconds. It needs [one setting](#android-auto) first.
- **Manga and light novels:** a page of their own to find series, see their volumes and go on with the next one. The ones you keep are in the library too, one entry for each series, with a filter for **Books**, **Manga** and **Light novels**. Manga opens from CBZ files: right to left, left to right or as one long strip, remembered for each series, with zoom, and two pages side by side when you turn the phone. Its pages flip too, in the direction you read. Details come from [AniList](https://anilist.co) and [RanobeDB](https://ranobedb.org), whose data is under the [Open Database License](https://opendatacommons.org/licenses/odbl/1-0/).
- **Manga by the chapter:** add a repository of [Mihon](https://mihon.app) extensions under **Settings → Addons → Manga extensions**, open a manga and choose **Chapters**. The app looks for it on the sites your extensions know, you pick one once, and from then on its chapters open in the same reader, one after the other. The app comes with no extensions and no repositories. See [Extensions](#extensions).
- **Light novels by the chapter:** the same with plugins made for [LNReader](https://github.com/LNReader/lnreader-plugins), under **Settings → Addons → Light novel plugins**. Chapters open in the reader your books use, with the same page, font and page turn, and lead on to the next one. The app comes with no plugins and no lists. See [Light novel plugins](#light-novel-plugins).
- **AniList:** sign in under **Settings → AniList**, and the manga and light novels you read are marked there as being read or completed, with the volume or chapter you're at (for light novels only the volume, as every site counts their chapters its own way). It only goes that way: AniList changes nothing in the app, and counts there never go down. The sign-in is locked to your phone, and isn't in backups or the sync. Sign in on each device you read on.
- **At home with [MaterialBox](https://github.com/xrsn8r/MaterialBox) and [MB Music](https://github.com/xrsn8r/MaterialBox-Music)** on the same phone (2.5.0 and 2.10.0 or later): continue with the account and OpenRouter key you use there, and open the book, manga or light novel behind a film or show from its page in MaterialBox. Your picture in Settings leads to the other apps.
- **Both together:** with the text and the audiobook of the same book, **Listen from here** and **Read here** take you to the same chapter, at roughly the same spot.
- **Your own files:** add EPUB and CBZ files and audiobooks (M4B, MP3 and others, also in a ZIP) from your phone, or open an EPUB from another app.
- **Addons:** paste a repository link under **Settings → Addons**. Addons in the [Cinder format](https://github.com/TrexxyMon/Cinder-Extensions) can look for copies of a book. The app comes with none. One that works with OPDS connects it to your own book server. They run closed off from your phone, your files and the other addons, so a few that need Cinder's own browser don't work. Addons are made by others, and what they find is up to them: only get books you have the right to.
- **TorBox:** some addons find links that need [TorBox](https://torbox.app). Sign in once, under **Settings → Addons** or in Settings, and all of them can use it.
- **Opens where you want:** Home, Library, Manga or Light novels, under **Settings → Open the app on**. Back from the other tabs leads there as well.
- **Series:** the page of a book shows which series it's in, with all of its books in order and how far you are. The library has a **Series** tab, and when you finish a book, the next one is offered: on the last page, in the player and on Home. Series are looked up on [Wikidata](https://www.wikidata.org) and Open Library, or read from titles. If one is missing or wrong, fill it in under **Series** in the menu of the book.
- **Collections:** when a copy turns out to hold several books, you choose which to download, and each becomes a book of its own. This works for copies that come through TorBox. With your OpenRouter key, AI sorts collections whose file names aren't clear.
- **Sync:** your library, places, bookmarks, highlights, addons and settings on all your devices, through your own [MaterialBox server](https://github.com/xrsn8r/MaterialBox/tree/main/server) (1.21.0 or later). See [Sync](#sync).
- **Backup:** the same in one file, under **Settings → Backup**. Keys only go in when you ask for it, sign-ins never.
- **Languages:** hide copies in languages you don't read, and choose the only ones audiobooks may be in, under **Settings → Languages**. Many addons don't say what a copy is in; those stay, below the ones that do, unless you hide them too.
- **What you watch and play:** with this switch on, under **Settings → Recommendations**, titles from MaterialBox and artists from MB Music count for your suggestions as well. They go to OpenRouter along with your books, so it's off until you turn it on.
- **Recommendations:** with your own [OpenRouter](https://openrouter.ai) key, an AI model you choose suggests books on Home, each with a reason. Swipe to one, then add it to **Want to read** or turn it down. **Ask for a book** takes a wish in your own words. Only books that Google Books or Open Library know are shown. Each request sends the titles and authors in your library, the ones you turned down and what you write about your taste to OpenRouter and the model's maker. Nothing is sent without a key and a model.
- **Book details** come from Google Books (with your own free API key), Apple's audiobooks and [Open Library](https://openlibrary.org). Drag them into the order you trust. They, and Wikidata for series, AniList and RanobeDB for manga and light novels, get the titles and authors you search for and the ones in your library, nothing else.
- **Two styles:** in **Material**, every page takes its light from the cover of the book you're in. **Liquid glass** (Settings → Look) has black pages, floating glass that bends what's behind it, and an audiobook player like the one of Apple Music: a large cover on its own slowly drifting colours. The glass needs Android 13; before that it's dark panes.

What it can't do yet: open PDF, Kindle or CBR files, keep chapters for reading offline, or play an audiobook before it's downloaded.

## Install

Download the APK from [Releases](https://github.com/xrsn8r/MB-Books/releases/latest) on a phone with Android 12 or newer. After that, the app offers its own updates.

## Sync

1. Update your server to 1.21.0 or later.
2. In MaterialBox, open **Settings → Accounts → Sign in a device** to get a code.
3. In MB Books, open **Settings → Sync**, enter your server's address and the code, and choose your profile.
4. For the next device, use **Add a device** there: its code also hands over the key that opens your books.

Everything is encrypted on your phone first, so the server can't read it. Keep the **sync key** somewhere safe; without it or another signed-in device, nobody can open what was synced. The files of books aren't sent: on another device a book shows how far you are, and you download a copy there. Places are fitted to that copy when it's another edition or recording. Removing a book removes it on every device, with its files.

Your OpenRouter key is shared with MaterialBox, and that one the server can read. You can turn it off in the same place. Your TorBox sign-in stays on each device.

## Extensions

Mihon extensions are small Android apps made by others. Unlike addons, they can't be closed off: they run as a part of MB Books and can do what it can, so only add ones from people you trust. The app asks you before the first one from each repository. After that it checks that every extension and every update is signed by the same people, and never puts an older version over a newer one.

- Extensions have to be made for version 1.6 of Mihon's extension library, the one Mihon itself uses now. Others are listed, but can't be added.
- If an extension can't start, its page in the list says what it's missing. **Copy details** gives you the whole report, without your repositories in it.
- When a site wants to check that you're human, FlareSolverr on your server can pass it (see below). Otherwise the site opens in the app by itself, and closes again once it lets you in.
- Extensions, their repositories and their settings stay on each device. Which site you read a manga on, and which chapters you've read, are synced and backed up.

### Through your server

With **Through your server** on (**Settings → Addons → Manga extensions**), everything extensions load goes through your own [MaterialBox server](https://github.com/xrsn8r/MaterialBox/tree/main/server) (1.22.0 or later): searches, covers, pages, and the sites themselves when they open in the app. Your internet provider sees a connection to your server, and not which sites you visit. It needs **Sync**, and is off until you turn it on, on each device.

- **Check that it works**, right below the switch and under **Settings → Sites through your server**, tries your server, the address that sites see, and FlareSolverr. It opens a page of Cloudflare's for that, which tells your address.
- If the server can't be reached, nothing loads. It never goes back to the direct way by itself.
- It covers what extensions and light novel plugins do in this app. Your browser, other apps, addons and downloads through TorBox go their usual way.
- The sites, and whoever hosts your server, see your server's address instead of yours. Some sites don't let servers in.
- Your server can also run [FlareSolverr](https://github.com/FlareSolverr/FlareSolverr), which passes many "I am human" checks for you. [How to turn it on](https://github.com/xrsn8r/MaterialBox/blob/main/server/README.md#human-checks-for-mb-books). A pass only counts for the address that earned it, so it's only used while **Through your server** is on.

The interface that extensions expect comes from Mihon, under the Apache License 2.0; see [mihon/README.md](mihon/README.md).

## Light novel plugins

Plugins are small scripts made by others, each for one site. Unlike Mihon's extensions they run closed off, the way addons do: a plugin can load pages from the internet and keep its own settings, and sees nothing of your phone, your files, your sign-ins or other plugins.

- Paste the link of a plugin list (a file called `plugins.min.json`), or the GitHub page of a project that's set up like LNReader's. Then add the ones you want.
- Those at the top of your list are asked first. **Update all** is in the menu at the top.
- Chapters you've opened, with their pictures, are kept for a while, and the next one is loaded while you read.
- **Through your server** and the human checks work for them as well. The switch is the same one.
- Plugins, their lists and their settings stay on each device. Which site you read a novel on, and which chapters you've read, are synced and backed up.
- What a plugin finds is up to the people who made it: only read what you have the right to.

The libraries that plugins expect are built into the app from [plugins](plugins); their licences are in [licenses/novels.txt](licenses/novels.txt).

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

The reading font is [Literata](https://github.com/googlefonts/literata), under the [SIL Open Font License](licenses/Literata-OFL.txt). The Liquid glass style is set in [Inter](https://github.com/rsms/inter), under the [same license](licenses/Inter-OFL.txt), and its glass is drawn with [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) (Apache 2.0).
