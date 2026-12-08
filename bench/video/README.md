# Video engines bench (3.0.16)

Subtitled clips drawn from scratch (nothing copyrighted) with every line's first and last frame known,
and every video engine run on the same decoded frames.

    python3 bench/video/make_clips.py /tmp/clips      # 13 clips, 1280x216, 23.976 fps, x264 + truth.json
    kotlinc ... app/src/main/java/com/abdulrahman/hardsubocr/core/*.kt bench/video/VideoBench.kt
    java ... VideoBenchKt /tmp/clips

The clips: a line over legs walking, hair swaying, a car and its plate passing, crew names changing, a
camera pan, a white flash, a hard cut behind it; a line replaced in place on a still scene; a line added
above another; the same line twice with two frames between; two lines fading in and out; a CRF-30 release.

Result at 3.0.16 (19 lines):

| engine | lines found | one piece | extra pieces in a line | exact to the frame | mean start error | mean end error |
|---|---|---|---|---|---|---|
| 2.1 (split repair on) | 15/19 | 8/19 | 87 | 6/19 | 3.40 | 10.73 |
| 2.1 (split repair off) | 15/19 | 7/19 | 98 | 7/19 | 0.53 | 7.40 |
| 2.2 | 18/19 | 8/19 | 67 | 6/19 | 5.61 | 4.22 |
| letters (GlyphTrack) | 19/19 | 19/19 | 0 | 17/19 | 0.11 | 0.11 |

The two lines not exact to the frame are the fading ones (one frame of the fade counted on each side).
