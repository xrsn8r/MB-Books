# Design

**Living cover.** The book you're in lights the app. Its cover, heavily blurred, fades to black behind Home, the book's page and the audiobook player. Library, Search and Settings carry a fainter glow of it.

- **One bright thing.** The main action is a white pill (dark in the light theme). Everything else is glass or plain text. The accent, taken from the cover, is only for small words: the chapter, the time left.
- **Covers are books.** Upright, square at the spine and rounded at the other side, with a soft shadow. Never cropped to a square.
- **One bar.** The dock holds what's playing, the search field and the four pages in one piece. It isn't there while you read, or among the addons.
- **Pages first.** Reading shows only the text, the chapter and how far you are. A tap in the middle brings the controls, a tap at the side turns the page, also in the margins.
- **Type.** The app speaks in MB Round. Books are set in Literata, with indented paragraphs rather than gaps, and the chapter's heading in the cover's colour.
- **Swipes, not arrows.** Books, pages and the player move with your finger.
- **Places are positions in the text,** not page numbers, so they survive another text size. Opening a book never moves your place; turning a page does.
- **Sideways,** the cover stands next to the words instead of above them.
- **Quiet when it can be.** The wave only moves while something plays and the page is open. With power saving on, glass doesn't blur.
- **What sheets blur is always marked.** `sheetBackdrop(always = true)`: marked only when a sheet opens, the page is drawn into itself for one frame and Android ends the app. `ScreensTest` draws every frame of a sheet opening, with Android's own drawing code.
