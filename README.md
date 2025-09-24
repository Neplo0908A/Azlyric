![](genius.png)
# AZLyrics plugin for [Echo](https://github.com/brahmkshatriya/echo)
Fetches lyrics from AZLyrics for the currently playing track in Echo. No synced timestamps.

## How it works
- Searches AZLyrics using their public search endpoint.
- Picks the best match (exact/closest by title and artist).
- Scrapes the lyrics block from the song page and converts `<br>` to new lines.

## Build
- This module mirrors the Genius plugin layout. It implements `ExtensionClient`, `LyricsClient`, and `LyricsSearchClient`.
- Build with Gradle: `./gradlew :ext:shadowJar` or import into the Echo extensions workspace.

## Notes
- AZLyrics has no public API. This plugin performs simple HTML parsing; structure may change in the future.
- Be kind: rate-limit requests (one search + one page fetch per lookup).