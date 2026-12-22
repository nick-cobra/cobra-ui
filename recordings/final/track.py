"""Follow the whole button in every recorded frame, without using its row.

usage: track.py <recording.mp4> <out.csv>

Button: a 6 pt wide strip near the button's end edge, compared at every height with the row colour in the left margin
at the same height. The rows have one colour across the page, so the strip differs from the margin only where the
button is. The first and last such pixels between 62 pt (below the status bar) and the bottom of the screen are its
top and bottom, wherever it is: inside its row, across a boundary or in another row.
Rows: any whole 96 pt row in the margin gives the position of the pattern of four colours, which repeats every 384 pt.
The button belongs to row 6. In every frame in which its label can be read, row 6 is found by its label: the blue row whose label
looks like the one at rest ("Row 6" and not "Row 2", "Row 10" or "Row 14"). In the other frames it is followed from the frame before.
"By label" counts the first kind, and "corrected" counts frames in which the label showed another row than following did.
The offset is the distance between the button and its place in row 6, whatever its size.
A frame is "missing" when at least 3 pt of the button's place is on the screen and the strip shows no button at any height.
The script finds a button of which 2 pt shows. "Off the screen" counts frames in which less than 3 pt of the place shows; a button
seen in one of those anywhere else would be reported as an offset.
"""
import csv, subprocess, sys
import numpy as np
S = 3; path = sys.argv[1]
probe = lambda e: subprocess.check_output(["ffprobe", "-v", "error", "-select_streams", "v", "-show_entries", e, "-of", "csv=p=0", path], text=True)
W, H = [int(v) for v in probe("stream=width,height").strip().strip(",").split(",")[:2]]
pts = [float(v.strip(",")) for v in probe("frame=pts_time").split()]
TOP = 62 * S; COLOURS = np.array([[213, 0, 0], [26, 75, 255], [255, 196, 0], [0, 137, 61]])
p = subprocess.Popen(["ffmpeg", "-v", "fatal", "-i", path, "-fps_mode", "passthrough", "-vf", f"split=3[a][b][c];[a]crop={6*S}:{H}:{6*S}:0[l];[b]crop={6*S}:{H}:{352*S}:0[r];[c]crop={56*S}:{H}:{24*S}:0[t];[l][r][t]hstack=3", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], stdout=subprocess.PIPE)
frames = []
for i, t in enumerate(pts):
    raw = p.stdout.read(68 * S * H * 3)
    if len(raw) < 68 * S * H * 3: break
    f = np.frombuffer(raw, np.uint8).reshape(H, 68 * S, 3).astype(int); left = f[:, S:5*S].mean(1); strip = f[:, 7*S:11*S].mean(1)
    cuts = [0] + [k + 1 for k in np.where(np.abs(np.diff(left, axis=0)).sum(1) > 60)[0]] + [H]
    phase = None
    for a, b in zip(cuts, cuts[1:]):
        if abs((b - a) - 96 * S) <= 2:
            c = int(np.abs(COLOURS - left[(a + b) // 2]).sum(1).argmin())
            phase = a - (c - 1) * 96 * S; break  # the top of a blue row
    # A row boundary can be one pixel apart in the two columns, so single rows of pixels do not count.
    d = np.abs(strip - left).sum(1) > 24; d[:TOP] = False; d &= np.roll(d, 1) & np.roll(d, 2) | np.roll(d, -1) & np.roll(d, -2) | np.roll(d, 1) & np.roll(d, -1)
    k = np.where(d)[0]; found = (k[0], k[-1] + 1) if len(k) >= 2 * S else None
    labels = {}  # the label area, 40 pt high, of every blue row in which it is wholly on the screen
    if phase is not None:
        for y in range(phase % (384 * S) - 384 * S, H, 384 * S):
            if y + 28 * S >= TOP and y + 68 * S <= H: labels[y] = np.abs(f[y + 28*S:y + 68*S, 12*S:] - np.median(f[y + 28*S:y + 68*S, 60*S:], axis=(0, 1))).sum(2) > 150
    frames.append((t, i, phase, found, labels))
assert len(frames) == len(pts); frames.sort()
frames = [f for f in frames if f[2] is not None]
rest = next(f for f in frames if f[3]); start = None
for a in frames:  # the flings start after the first rest of at least 0.5 s
    if a[3] and abs(a[2] - rest[2]) <= 1: last = a; continue
    if a[0] - rest[0] >= 0.5: start = a; break
    rest = a if a[3] else rest
size = rest[3][1] - rest[3][0]; base = rest[3][0] - rest[2]
hidden = 0; turn = lambda x: (x + 192 * S) % (384 * S) - 192 * S
base = turn(base); rows = []; row_y = rest[3][0] - base; prev = last; mine = rest[4][min(rest[4], key=lambda y: abs(y - row_y))]
assert abs(min(rest[4], key=lambda y: abs(y - row_y)) - row_y) <= 1
by_label = corrected = 0
like = lambda a: 1 - (a ^ mine).sum() / max((a | mine).sum(), 1)
for f in frames:
    if f[0] < start[0]: continue
    t, i, ph, b, labels = f; move = turn(ph - prev[2]); before = row_y; row_y += move
    alike = {y: max(like(np.roll(a, s, 0)) for s in (-1, 0, 1)) for y, a in labels.items()}; best = max(alike, key=alike.get, default=None)
    if best is not None and alike[best] > 0.8 and sum(v > 0.8 for v in alike.values()) == 1:
        by_label += 1; corrected += abs(best - row_y) > 2; row_y = best; move = row_y - before
    place = row_y + base; visible = min(place + size, H) - max(place, TOP) >= 3 * S; off = None
    if b:
        top_hidden, bottom_hidden = b[0] <= TOP, b[1] >= H
        e = ([] if top_hidden else [b[0] - place]) + ([] if bottom_hidden else [b[1] - place - size])
        off = max(e, key=abs) if e else None
    hidden += not visible
    rows.append([f"{t:.4f}", f"{(t-prev[0])*1000:.1f}", f"{move/S:.2f}", f"{row_y/S:.2f}", f"{b[0]/S:.2f}" if b else "", f"{b[1]/S:.2f}" if b else "", f"{off/S:.2f}" if off is not None else "", int(visible and not b), i]); prev = f
while rows and float(rows[-1][2]) == 0: rows.pop()
rows[0][1] = "0"
with open(sys.argv[2], "w") as o: w = csv.writer(o, lineterminator="\n"); w.writerow("time_s ms_since_previous row_move_pt row_top_pt button_top_pt button_bottom_pt offset_pt missing frame_index".split()); w.writerows(rows)
mv = [r for r in rows if float(r[2])]; late = [r for r in mv if float(r[1]) > 20]; big = [r for r in late if abs(float(r[2])) > 1]; offs = [abs(float(r[6])) for r in rows if r[6]]
print(f"{path.split('/')[-1]:18} button {size/S:.2f} pt; frames {len(rows)}, moved {len(mv)}, missing {sum(r[7] for r in rows)}, measured {len(offs)}, off the screen {hidden}, by label {by_label}, corrected {corrected}; largest offset {max(offs):.2f} pt, over 2 pt in {sum(x > 2 for x in offs)}; "
      f"intervals over 20 ms with movement {len(late)}, with over 1 pt {len(big)}, longest of those {max([float(r[1]) for r in big] or [0]):.0f} ms; fastest {max(abs(float(r[2])) for r in mv):.0f} pt per frame")
