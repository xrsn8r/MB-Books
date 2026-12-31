# Design

**Living cover.** The book you're in lights the app. Its cover, heavily blurred, fades to black behind Home, the book's page and the audiobook player. Library, Search and Settings carry a fainter glow of it.

- **One bright thing.** The main action is a white pill (dark in the light theme). Everything else is glass or plain text. The accent, taken from the cover, is only for small words: the chapter, the time left.
- **Covers are books.** Upright, square at the spine and rounded at the other side, with a soft shadow. Never cropped to a square.
- **One bar.** The dock holds what's playing, the search field and the five pages in one piece. It isn't there while you read, or among the addons.
- **Pages first.** Reading shows only the text, the chapter and how far you are. A tap in the middle brings the controls, a tap at the side turns the page, also in the margins.
- **Type.** The app speaks in MB Round. Books are set in Literata, with indented paragraphs rather than gaps, and the chapter's heading in the cover's colour.
- **Swipes, not arrows.** Books, pages and the player move with your finger.
- **Places are positions in the text,** not page numbers, so they survive another text size. Opening a book never moves your place; turning a page does.
- **Sideways,** the cover stands next to the words instead of above them.
- **Quiet when it can be.** The wave only moves while something plays and the page is open. With power saving on, glass doesn't blur.
- **What sheets blur is always marked.** `sheetBackdrop(always = true)`: marked only when a sheet opens, the page is drawn into itself for one frame and Android ends the app. `ScreensTest` draws every frame of a sheet opening, with Android's own drawing code.
- **Suggestions are pages too.** They come after your own books in the same carousel, with the same cover, and a reason where your progress would be. Wanting to read one keeps its page in front while it becomes yours. The row underneath shows only suggestions: your other books are a swipe away.
- **A series says what's next, once.** At the last page, at the end of the audiobook and on Home, one button gets, opens or plays the next book. Books that aren't out aren't offered, and numbers like 2.5 only when nothing else is left. What you fill in yourself is never changed by a lookup. A series keeps its numbers from Wikidata, then Open Library, then titles (`Series.kt`).
- **An addon's settings are never guessed at.** A note is shown as a note, and a kind the app doesn't know says so. Only real fields get a field.
- **In the car, a tap plays.** Android Auto gets three tabs (`CarBooks.kt`): the books you're in, all of them, and the chapters of the current one. Buttons for the next song skip 30 seconds instead, because the next file of a book can be hours away. The app's own buttons are session commands, or a car wouldn't show them.
- **Manga and light novels live next door.** They have their own page, and don't show up on Home or in the Library. A series is one entry with one button, for the volume you're at; its volumes are ordinary books underneath (`Reads.kt`), so downloads, sync and backups need nothing new.
- **Manga is black around the page.** No theme, no paper. Pages turn the way the series is drawn, the slider runs the same way, and a large page moves under your finger instead of turning. Side by side, the cover stands alone, and so does a picture that is two pages already.
- **Extensions are guests with a key.** Mihon's extensions can't run closed off, so the app says so in plain words before the first one from each repository, and then holds them to it: same signer, same package, never older (`Extensions.kt`). None are named or included.
- **A series is linked once.** Chapters come from one site at a time, chosen by you, even when only one has it: names alone are too often wrong. Copies of a chapter by several groups count as one (`Chapters.kt`).
- **Pages that flip** (`Flip.kt`) are still a pager's, which does the swiping. The pager's own pages are empty: those that show lie still on top of it, as a page that's moved and held back again shakes. A shader bends the one that's leaving around a cylinder: `curl()` says where the fold is, so that it goes through the finger. At rest there's no shader. It needs Android 13; before that, and for two pages side by side, they slide.
- **Chapters use the same reader.** `Leaves` is a file's pages or a site's; the reader doesn't know which. A page that fails says why and can be tried again, without losing your place.
- **Human checks get out of the way.** FlareSolverr on your own server tries first, when extensions go through it. If it can't, the site opens by itself, once, and closes when it lets you in (`Passes.kt`, `SiteScreen.kt`).
- **Through your server means only through your server.** Every way out an extension has (the app's client, one of its own, a web page) either ends at the server or fails, and names aren't looked up on the phone (`Through.kt`). A silent way back to a direct connection would be worse than an error.
- **AniList is told, not asked.** `AniList.kt` sends the highest volume you finished, never less than what's there, and leaves finished series alone. Light novels that AniList splits into parts are followed along their sequels for as long as the volumes add up. Only when no series has the same name does the page of the series ask you, once.

**Liquid glass.** The other style, chosen in Settings and synced like the theme. It shares its glass with MaterialBox (`materialbox/common/liquid`).

- **Sheets reach every edge.** Their glass runs on past the screen, where a mirror of the page is behind it: with nothing there the blur would fade out and the page would show. Their corners turn square at the top, and lists in them run on below the navigation bar (`list = true`, with `sheetEnd()` below).
- **Glass floats, pages don't.** Only the bar, the buttons that stay at the top and sheets are glass. Pages are black, and only Home and the page of a book are lit by a cover. Settings are plain dark groups.
- **Search is a button beside the tabs.** On the manga page it looks for manga, everywhere else for books, and the round button on the left leads back to where you were.
- **The player has no glass at all.** It follows Apple Music: a cover with a soft shadow that rests smaller while paused, its colours drifting so slowly that you only notice when you look again, one line without a handle, and white signs. Audiobook artwork is square; without it, the book's own cover is shown whole. Chapters replace songs, and 30 seconds back and forward stand next to play, as they're used most.
- **Reading stays as it is.** The page's paper and font don't follow the style.
