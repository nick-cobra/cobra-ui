"""Is a recording continuous? usage: count.py <recording.mp4> <track csv> <out.csv>
For these recordings the page shows a number that Compose raises by one for every frame it draws, as ten black or white blocks at the
bottom edge. So the screen changes with every frame, and the recorder has to write every one.
A fling is continuous when, from its first to its last movement, each frame follows the frame before within 20 ms and no number is
skipped. The screen shows 60 pictures a second, so nothing between two such frames can be missing. A number shown twice means that the
app had not drawn a new frame yet; the recorder wrote that picture too, so it is not a gap. The rest between the flings is left out."""
import csv, subprocess, sys
import numpy as np
S = 3; path, track, out = sys.argv[1:]
H = int(subprocess.check_output(["ffprobe", "-v", "error", "-select_streams", "v", "-show_entries", "stream=height", "-of", "csv=p=0", path], text=True).strip().strip(","))
raw = subprocess.run(["ffmpeg", "-v", "fatal", "-i", path, "-fps_mode", "passthrough", "-vf", f"crop={60*S}:{6*S}:{60*S}:{H-9*S}", "-f", "rawvideo", "-pix_fmt", "gray", "-"], stdout=subprocess.PIPE).stdout
f = np.frombuffer(raw, np.uint8).reshape(-1, 6 * S, 60 * S).astype(float)
n = [sum(int(x[4:14, b*6*S+6:b*6*S+12].mean() > 128) << b for b in range(10)) for x in f]
r = list(csv.DictReader(open(track))); m = [float(x["row_move_pt"]) for x in r]; rows = []; text = []
for i, x in enumerate(r): x["number"] = n[int(x["frame_index"])]; x["numbers_since_previous"] = (x["number"] - n[int(r[i-1]["frame_index"])]) % 1024 if i else ""
back = next(i for i in range(len(m)) if m[i] > 4)  # the second fling, back down, has begun
for way, moving in (("up", [i for i in range(1, back) if m[i] < 0]), ("down", [i for i in range(back - 5, len(r)) if m[i] > 0])):
    own = range(moving[0], moving[-1] + 1)
    late = [i for i in own if float(r[i]["ms_since_previous"]) > 20]; skipped = [i for i in own if r[i]["numbers_since_previous"] > 1]; same = [i for i in own if r[i]["numbers_since_previous"] == 0]
    offs = [abs(float(r[i]["offset_pt"])) for i in own if r[i]["offset_pt"]]
    text.append(f"{way}: {len(own)} frames, over 20 ms {len(late)}, numbers skipped {len(skipped)}, shown twice {len(same)}, largest offset {max(offs):.2f} pt, missing {sum(int(r[i]['missing']) for i in own)}, {'CONTINUOUS' if not late and not skipped else 'gaps'}")
with open(out, "w") as o: w = csv.DictWriter(o, r[0].keys(), lineterminator="\n"); w.writeheader(); w.writerows(r)
print(f"{path.split('/')[-1][:-4]:12} {' | '.join(text)}")
