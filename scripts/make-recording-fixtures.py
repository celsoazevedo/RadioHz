#!/usr/bin/env python3
"""Makes the tone fixtures for the playback and recording tests.

Run from the repository root: python3 scripts/make-recording-fixtures.py
Needs ffmpeg with the aac, aac_at (macOS AudioToolbox, for HE-AAC), libmp3lame, mp2, libopus,
vorbis (FFmpeg's own) and flac encoders.
The output is committed, so the tests and CI never need ffmpeg.

Every file is a 440 Hz sine tone, with noise under it in one. Each AAC stream is encoded once, as
ADTS, and the HLS fixtures copy its frames without re-encoding, so a test can compare every
captured frame with the frames of the ADTS file byte for byte.

app/src/test/resources/recording/
  mp3-44k.mp3        MPEG-1 Layer III, 44.1 kHz stereo, 128 kbit/s CBR, 2 s; no ID3 tag, no Xing
                     frame, so the file is nothing but audio frames
  mp3-22k.mp3        MPEG-2 Layer III, 22.05 kHz mono, 32 kbit/s, 2 s (576 samples per frame)
  mp3-mono.mp3       MPEG-1 Layer III, 44.1 kHz mono, 64 kbit/s, 1 s
  lc.aac             AAC-LC in ADTS, 44.1 kHz stereo, 96 kbit/s, 3 s
  lc64.aac           AAC-LC in ADTS, 44.1 kHz stereo, 64 kbit/s, 3 s (second HLS variant)
  aac-change.aac     lc.aac, then AAC-LC in ADTS at 48 kHz mono, 64 kbit/s, 1 s, joined: a stream
                     whose rate and channels change within one connection, as when an advert is
                     spliced in
  he.aac             HE-AAC v1 in ADTS (implicit SBR: LC at the 22.05 kHz core rate), 2 s
  hev2.aac           HE-AAC v2 in ADTS (implicit SBR and PS: mono LC core), 2 s
  mp2-44k.mp2        MPEG-1 Layer II, 44.1 kHz stereo, 128 kbit/s, 2 s: a format the app cannot
                     record, which reaches the player through the same extractor as MP3
  opus.ogg           Opus in Ogg, 48 kHz stereo, 64 kbit/s, 2 s
  opus-chained.ogg   three Ogg Opus streams one after the other (chained Ogg), each 1 s with its own
                     serial number: two stereo with the same identification header, then one mono
  vorbis.ogg         Vorbis in Ogg, 44.1 kHz stereo, 2 s (FFmpeg's own encoder)
  vorbis-chained.ogg three Ogg Vorbis streams one after the other, each 1 s with its own serial
                     number: two at 44.1 kHz with the same headers, then one at 48 kHz
  flac.flac          native FLAC, 44.1 kHz stereo, 16-bit, 2 s, fixed blocks of 1,024 samples
  flac.oga           the same FLAC frames in Ogg
  flac-chained.oga   three Ogg FLAC streams one after the other, each 0.5 s with its own serial
                     number: two at 44.1 kHz stereo with the same headers, then one at 48 kHz mono
  flac-big.oga       FLAC in Ogg, 48 kHz stereo, 24-bit, 2 s, blocks of 16,384 samples, with noise
                     under the tone so that a whole block's frame is over 32,768 bytes, the size of
                     the buffers Android's decoder takes frames in where it is told no other
  pcm.wav            16-bit PCM in WAV, 32 kHz stereo, 2 s: a format no writer holds, which every
                     phone can decode, so it is recorded by conversion
  pcm-51.wav         16-bit PCM in WAV, 16 kHz, six channels (5.1), 2 s: converted, mixed down
                     to stereo
  hls-ts/            lc.aac in MPEG-TS segments, media playlist only
  hls-fmp4/          lc.aac in fragmented MP4 segments, media playlist only
  hls-packed/        lc.aac as HLS packed audio: ADTS segments, each starting with an ID3 tag
                     holding its MPEG-TS timestamp
  hls-variants/      master playlist with two variants: hls-ts (96 kbit/s) and lc64 in TS
  hls-he-ts/         he.aac in TS; the master playlist declares CODECS="mp4a.40.5"
  hls-he-fmp4/       he.aac in fMP4 whose AudioSpecificConfig signals SBR explicitly (object
                     type 5); the master playlist declares CODECS="mp4a.40.5"
  hls-hev2-fmp4/     hev2.aac in fMP4 whose AudioSpecificConfig signals PS explicitly (object
                     type 29); the master playlist declares CODECS="mp4a.40.29"
  hls-flac-fmp4/     flac.flac in fMP4 segments, media playlist only
  hls-opus-fmp4/     opus.ogg in fMP4 segments, media playlist only
"""

import os
import shutil
import struct
import subprocess
import sys

OUT = os.path.join("app", "src", "test", "resources", "recording")
FFMPEG = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-bitexact"]


def tone(seconds, rate):
    return ["-f", "lavfi", "-i", f"sine=frequency=440:sample_rate={rate}:duration={seconds}"]


def run(args):
    subprocess.run(FFMPEG + args, check=True)


def path(*parts):
    return os.path.join(OUT, *parts)


def chained(name, seconds, codec, streams):
    """Chained Ogg: one stream for each (rate, channels), one after the other, each with the serial
    number of its own that a chain needs."""
    links = []
    for n, (rate, channels) in enumerate(streams):
        link = path(f"link{n}.ogg")
        run(tone(seconds, rate) + ["-ac", str(channels)] + codec +
            ["-serial_offset", str(n), "-fflags", "+bitexact", "-f", "ogg", link])
        with open(link, "rb") as f:
            links.append(f.read())
        os.remove(link)
    with open(path(name), "wb") as f:
        f.write(b"".join(links))


def big_flac():
    sides = [f"0.125*sin(2*PI*440*t)+0.006*(random({n})-0.5)" for n in range(2)]
    run(["-f", "lavfi", "-i", "aevalsrc=" + "|".join(sides) + ":s=48000:d=2", "-c:a", "flac",
         "-sample_fmt", "s32", "-bits_per_raw_sample", "24", "-frame_size", "16384",
         "-fflags", "+bitexact", "-f", "ogg", path("flac-big.oga")])


def encode():
    mp3 = ["-c:a", "libmp3lame", "-write_xing", "0", "-id3v2_version", "0", "-f", "mp3"]
    run(tone(2, 44100) + ["-ac", "2", "-b:a", "128k"] + mp3 + [path("mp3-44k.mp3")])
    run(tone(2, 22050) + ["-ac", "1", "-b:a", "32k"] + mp3 + [path("mp3-22k.mp3")])
    run(tone(1, 44100) + ["-ac", "1", "-b:a", "64k"] + mp3 + [path("mp3-mono.mp3")])
    adts = ["-f", "adts"]
    run(tone(3, 44100) + ["-ac", "2", "-c:a", "aac", "-b:a", "96k"] + adts + [path("lc.aac")])
    run(tone(3, 44100) + ["-ac", "2", "-c:a", "aac", "-b:a", "64k"] + adts + [path("lc64.aac")])
    mono = path("mono48k.aac")
    run(tone(1, 48000) + ["-ac", "1", "-c:a", "aac", "-b:a", "64k"] + adts + [mono])
    with open(path("aac-change.aac"), "wb") as f:
        for part in [path("lc.aac"), mono]:
            with open(part, "rb") as p:
                f.write(p.read())
    os.remove(mono)
    # In FFmpeg's numbering, profile 4 is HE-AAC and 28 is HE-AAC v2.
    he = ["-ac", "2", "-c:a", "aac_at", "-aac_at_mode", "cbr"]
    run(tone(2, 44100) + he + ["-profile:a", "4", "-b:a", "48k"] + adts + [path("he.aac")])
    run(tone(2, 44100) + he + ["-profile:a", "28", "-b:a", "32k"] + adts + [path("hev2.aac")])
    run(tone(2, 44100) + ["-ac", "2", "-c:a", "mp2", "-b:a", "128k", "-f", "mp2",
                          path("mp2-44k.mp2")])
    # Without the muxer's bitexact flag, Ogg gets a random stream serial number on every run.
    ogg = ["-fflags", "+bitexact", "-f", "ogg"]
    opus = ["-c:a", "libopus", "-b:a", "64k"]
    run(tone(2, 48000) + ["-ac", "2"] + opus + ogg + [path("opus.ogg")])
    chained("opus-chained.ogg", 1, opus, [(48000, 2), (48000, 2), (48000, 1)])
    run(tone(2, 44100) + ["-ac", "2", "-c:a", "vorbis", "-strict", "experimental"] + ogg +
        [path("vorbis.ogg")])
    # FFmpeg's own Vorbis encoder makes stereo only.
    chained("vorbis-chained.ogg", 1, ["-c:a", "vorbis", "-strict", "experimental"],
            [(44100, 2), (44100, 2), (48000, 2)])
    run(tone(2, 44100) + ["-ac", "2", "-c:a", "flac", "-sample_fmt", "s16", "-f", "flac",
                          path("flac.flac")])
    run(["-i", path("flac.flac"), "-c", "copy"] + ogg + [path("flac.oga")])
    chained("flac-chained.oga", 0.5, ["-c:a", "flac", "-sample_fmt", "s16"],
            [(44100, 2), (44100, 2), (48000, 1)])
    big_flac()
    wav = ["-c:a", "pcm_s16le", "-f", "wav"]
    run(tone(2, 32000) + ["-ac", "2"] + wav + [path("pcm.wav")])
    run(tone(2, 16000) + ["-af", "pan=5.1|c0=c0|c1=c0|c2=c0|c3=c0|c4=c0|c5=c0"] + wav +
        [path("pcm-51.wav")])


def hls(source, folder, segment_type, extension):
    os.makedirs(path(folder))
    # MP4 holds raw AAC frames and an AudioSpecificConfig, so the ADTS headers come off for fMP4;
    # TS carries the ADTS frames as they are.
    bsf = ["-bsf:a", "aac_adtstoasc"] if segment_type == "fmp4" and source.endswith(".aac") else []
    run(
        ["-i", path(source), "-c", "copy"] + bsf + ["-f", "hls", "-hls_time", "1",
         "-hls_playlist_type", "vod", "-hls_segment_type", segment_type,
         "-hls_fmp4_init_filename", "init.mp4",
         "-hls_segment_filename", path(folder, "seg%d." + extension),
         path(folder, "index.m3u8")]
    )


def adts_frames(data):
    """Splits an ADTS stream into whole frames, header included."""
    frames, i = [], 0
    while i < len(data):
        if data[i] != 0xFF or data[i + 1] & 0xF0 != 0xF0:
            sys.exit(f"Lost ADTS sync at byte {i}")
        length = ((data[i + 3] & 0x03) << 11) | (data[i + 4] << 3) | (data[i + 5] >> 5)
        frames.append(data[i:i + length])
        i += length
    return frames


def synchsafe(n):
    return bytes([(n >> 21) & 0x7F, (n >> 14) & 0x7F, (n >> 7) & 0x7F, n & 0x7F])


def timestamp_id3(pts):
    """An ID3v2.4 tag with the PRIV frame that HLS packed audio uses for its timestamp."""
    owner = b"com.apple.streaming.transportStreamTimestamp\x00"
    payload = owner + struct.pack(">Q", pts & ((1 << 33) - 1))
    frame = b"PRIV" + synchsafe(len(payload)) + b"\x00\x00" + payload
    return b"ID3\x04\x00\x00" + synchsafe(len(frame)) + frame


def packed_audio(source, folder, frames_per_segment=43, sample_rate=44100):
    os.makedirs(path(folder))
    with open(path(source), "rb") as f:
        frames = adts_frames(f.read())
    lines = ["#EXTM3U", "#EXT-X-VERSION:3", "#EXT-X-TARGETDURATION:1",
             "#EXT-X-PLAYLIST-TYPE:VOD", "#EXT-X-MEDIA-SEQUENCE:0"]
    samples = 0
    for n, start in enumerate(range(0, len(frames), frames_per_segment)):
        group = frames[start:start + frames_per_segment]
        pts = samples * 90000 // sample_rate
        with open(path(folder, f"seg{n}.aac"), "wb") as f:
            f.write(timestamp_id3(pts) + b"".join(group))
        lines += [f"#EXTINF:{len(group) * 1024 / sample_rate:.6f},", f"seg{n}.aac"]
        samples += len(group) * 1024
    lines.append("#EXT-X-ENDLIST")
    write_text(path(folder, "index.m3u8"), lines)


def write_text(file, lines):
    with open(file, "w", newline="\n") as f:
        f.write("\n".join(lines) + "\n")


def master(folder, variants):
    lines = ["#EXTM3U", "#EXT-X-VERSION:3"]
    for bandwidth, codecs, uri in variants:
        lines += [f'#EXT-X-STREAM-INF:BANDWIDTH={bandwidth},CODECS="{codecs}"', uri]
    write_text(path(folder, "master.m3u8"), lines)


# ISO/IEC 14496-12 boxes whose payload is only child boxes, and the two sample-description boxes
# whose children follow a fixed-size header: stsd (version, flags, entry count) and mp4a (the
# 28-byte audio sample entry).
CONTAINERS = {b"moov", b"trak", b"mdia", b"minf", b"stbl", b"mvex", b"edts", b"dinf"}
HEADER_BEFORE_CHILDREN = {b"stsd": 8, b"mp4a": 28}


def parse_boxes(data):
    boxes, i = [], 0
    while i < len(data):
        size, kind = struct.unpack(">I4s", data[i:i + 8])
        body = data[i + 8:i + size]
        if kind in CONTAINERS:
            boxes.append((kind, b"", parse_boxes(body)))
        elif kind in HEADER_BEFORE_CHILDREN:
            n = HEADER_BEFORE_CHILDREN[kind]
            boxes.append((kind, body[:n], parse_boxes(body[n:])))
        else:
            boxes.append((kind, body, None))
        i += size
    return boxes


def write_boxes(boxes):
    out = b""
    for kind, head, children in boxes:
        body = head + (write_boxes(children) if children is not None else b"")
        out += struct.pack(">I4s", 8 + len(body), kind) + body
    return out


def descriptor(tag, payload):
    n = len(payload)
    return bytes([tag, 0x80 | (n >> 21) & 0x7F, 0x80 | (n >> 14) & 0x7F, 0x80 | (n >> 7) & 0x7F,
                  n & 0x7F]) + payload


def read_descriptor(data, i):
    tag, i, n = data[i], i + 1, 0
    while True:
        b = data[i]
        i += 1
        n = (n << 7) | (b & 0x7F)
        if not b & 0x80:
            return tag, data[i:i + n], i + n


def esds_with(esds_body, asc):
    """Rebuilds an esds box body with a new DecoderSpecificInfo (the AudioSpecificConfig)."""
    version_flags = esds_body[:4]
    tag, es, _ = read_descriptor(esds_body, 4)
    assert tag == 0x03
    es_head, i = es[:3], 3
    rebuilt = b""
    while i < len(es):
        tag, payload, i = read_descriptor(es, i)
        if tag == 0x04:
            config_head, j, inner = payload[:13], 13, b""
            while j < len(payload):
                inner_tag, inner_payload, j = read_descriptor(payload, j)
                inner += descriptor(inner_tag, asc if inner_tag == 0x05 else inner_payload)
            rebuilt += descriptor(0x04, config_head + inner)
        else:
            rebuilt += descriptor(tag, payload)
    return version_flags + descriptor(0x03, es_head + rebuilt)


def replace_esds(boxes, asc):
    out = []
    for kind, head, children in boxes:
        if kind == b"esds":
            head = esds_with(head, asc)
        out.append((kind, head, replace_esds(children, asc) if children is not None else None))
    return out


def bits(*fields):
    """Packs (value, width) pairs into bytes, padding the end with zero bits."""
    value, width = 0, 0
    for v, w in fields:
        value, width = (value << w) | v, width + w
    pad = -width % 8
    return (value << pad).to_bytes((width + pad) // 8, "big")


def explicit_asc(object_type, core_index, channels, extension_index):
    """Hierarchical explicit signalling (ISO/IEC 14496-3 1.6.2.1): SBR (5) or PS (29) first,
    then the extension sampling frequency, then the core object type (2, AAC-LC) and its
    GASpecificConfig (three zero bits)."""
    return bits((object_type, 5), (core_index, 4), (channels, 4), (extension_index, 4), (2, 5),
                (0, 3))


def patch_init(folder, asc):
    file = path(folder, "init.mp4")
    with open(file, "rb") as f:
        boxes = parse_boxes(f.read())
    with open(file, "wb") as f:
        f.write(write_boxes(replace_esds(boxes, asc)))


def main():
    if not os.path.isfile("settings.gradle.kts"):
        sys.exit("Run from the repository root.")
    shutil.rmtree(OUT, ignore_errors=True)
    os.makedirs(OUT)
    encode()
    hls("lc.aac", "hls-ts", "mpegts", "ts")
    hls("lc.aac", "hls-fmp4", "fmp4", "m4s")
    packed_audio("lc.aac", "hls-packed")
    hls("lc64.aac", os.path.join("hls-variants", "lc64"), "mpegts", "ts")
    master("hls-variants", [(140000, "mp4a.40.2", "../hls-ts/index.m3u8"),
                            (90000, "mp4a.40.2", "lc64/index.m3u8")])
    hls("he.aac", os.path.join("hls-he-ts", "he"), "mpegts", "ts")
    master("hls-he-ts", [(64000, "mp4a.40.5", "he/index.m3u8")])
    hls("he.aac", os.path.join("hls-he-fmp4", "he"), "fmp4", "m4s")
    # Core 22.05 kHz (index 7), two channels, output 44.1 kHz (index 4).
    patch_init(os.path.join("hls-he-fmp4", "he"), explicit_asc(5, 7, 2, 4))
    master("hls-he-fmp4", [(64000, "mp4a.40.5", "he/index.m3u8")])
    hls("hev2.aac", os.path.join("hls-hev2-fmp4", "hev2"), "fmp4", "m4s")
    # Core 22.05 kHz, one channel (PS makes it stereo), output 44.1 kHz.
    patch_init(os.path.join("hls-hev2-fmp4", "hev2"), explicit_asc(29, 7, 1, 4))
    master("hls-hev2-fmp4", [(48000, "mp4a.40.29", "hev2/index.m3u8")])
    hls("flac.flac", "hls-flac-fmp4", "fmp4", "m4s")
    hls("opus.ogg", "hls-opus-fmp4", "fmp4", "m4s")


if __name__ == "__main__":
    main()
