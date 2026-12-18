# Song information as stations send it

Metadata saved from real streams, for the player's tests of song information. Tests serve it from a local server, inside the tone fixtures; no test calls a station (docs/testing.md).

Saved once on 10 December 2026, with the app's User-Agent, from two streams of Bauer Media Portugal. Both send an XML document where the song should be, from which the player reads the song and never shows the document itself (docs/playback.md, song information).

- `xml-id3-frames.bin`: the frames of the ID3 v2.4 tag at the start of a segment of `https://stream-hls.bauermedia.pt/comercial.aac/playlist.m3u8`, Rádio Comercial in HLS as packed AAC, byte for byte: a `TIT2` frame holding the XML document in UTF-8, and a `WXXX` frame with an address. The tag holds nothing else, no timestamp. The media playlist sends the same XML as each segment's `#EXTINF` title, which Media3 does not read.
- `xml-icy-block.bin`: one ICY metadata block of `https://stream-icy.bauermedia.pt/rcdance.aac`, RC Dance, byte for byte with its padding: `StreamTitle` holding the XML document, and `StreamUrl`.
