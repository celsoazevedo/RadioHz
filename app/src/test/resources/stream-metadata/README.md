# Song information as stations send it

Metadata saved from real streams, for the tests of song information. The player's tests serve the `.bin` files from a local server, inside the tone fixtures; no test calls a station (docs/testing.md).

The two `.bin` files were saved once on 10 December 2026, with the app's User-Agent, from two streams of Bauer Media Portugal. Both send an XML document where the song should be, from which the player reads the song and never shows the document itself (docs/playback.md, song information).

- `xml-id3-frames.bin`: the frames of the ID3 v2.4 tag at the start of a segment of `https://stream-hls.bauermedia.pt/comercial.aac/playlist.m3u8`, Rádio Comercial in HLS as packed AAC, byte for byte: a `TIT2` frame holding the XML document in UTF-8, and a `WXXX` frame with an address. The tag holds nothing else, no timestamp. The media playlist sends the same XML as each segment's `#EXTINF` title, which Media3 does not read.
- `xml-icy-block.bin`: one ICY metadata block of `https://stream-icy.bauermedia.pt/rcdance.aac`, RC Dance, byte for byte with its padding: `StreamTitle` holding the XML document, and `StreamUrl`.

The two lists hold song information of many stations, saved once on 29 December 2026, one JSON object on each line: the station's name and website as radio-browser has them; the ICY `StreamTitle` as sent (`title`), with its `StreamUrl` (`url`) where the station sent one, or the text and link frames of an ID3 tag (`frames`: each frame's name, description and value); and the song the app makes of them (`song`), empty when it is not a song. Characters that do not show are written as JSON escapes. Most of the samples in `artwork/` are in the lists too, without a website, and the lines without a station were written by hand. `SongTextsTest` reads both.

- `songs-read.jsonl`: texts that a rule of docs/playback.md or docs/data.md reads, trims or tells as no song, one or more for each rule.
- `songs-kept.jsonl`: texts that the rules must leave as they are but for the station's own parts: ordinary ones, and ones that hold a rule's words or marks without being its case.

## Song artwork

`artwork/` holds metadata as sent by stations in December 2026, for the tests of the address of a song's picture (docs/playback.md, song artwork). A `.icy` file is one ICY metadata block without its zero padding, a `.id3` file one whole ID3 tag from the start of an HLS segment, both byte for byte.

`artwork/expected.tsv` has a line for each file: its name, the station that sent it, and the address the app must read from it, or `-` where it must read none. The columns are separated by tabs.
