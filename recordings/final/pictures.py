"""Could a recording have missed a picture? usage: pictures.py <csv>...
The recorder writes a frame when the screen changes, at up to 60 a second. If it misses a picture, the row moves clearly further in one
step than it usually does at that point. This lists every such step, whatever its interval: more than 1.4 times the median of the
nearest moving frames, up to three on each side within the same fling. A long step can also mean that the app itself skipped a frame,
which the recording cannot tell apart. The smallest step that the tracker reads is 2 pixels (0.67 pt); steps up to 2 pt, at the slow
end of a fling, are that rounding and are not listed. Each recording has two flings, up and down."""
import csv, statistics, sys
clean = {"up": [], "down": []}
for p in sys.argv[1:]:
    r = list(csv.DictReader(open(p))); m = [float(x["row_move_pt"]) for x in r]; name = p.split("/")[-1][:-4]; out = []
    turn = max(i for i in range(len(m)) if m[i] < -4) + 1
    for way, own in (("up", [i for i in range(turn) if m[i] < 0]), ("down", [i for i in range(turn, len(m)) if m[i] > 0])):
        long = []
        for k, i in enumerate(own):
            usual = statistics.median([abs(m[j]) for j in own[max(0, k - 3):k] + own[k + 1:k + 4]])
            if abs(m[i]) > 2 and abs(m[i]) > 1.4 * usual: long.append(f"frame {r[i]['frame_index']}: {abs(m[i]):.1f} pt against {usual:.1f}")
        slow = sum(float(r[i]["ms_since_previous"]) > 20 and abs(m[i]) > 2 for i in own)
        out.append(f"{way}: {len(long)} long steps{' (' + '; '.join(long) + ')' if long else ''}, {slow} late frames above 2 pt"); clean[way] += [] if long else [name]
    print(f"{name:12} {' | '.join(out)}")
for way, names in clean.items(): print(f"{way}, flings without a long step: {len(names)} of {len(sys.argv) - 1}: {', '.join(names)}")
