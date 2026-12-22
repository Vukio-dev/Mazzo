#!/usr/bin/env python3
"""Replays the third test's counting with other rules. Usage: replay.py results/log-v3.tsv
need: recognitions to count; gone: ms unseen before the same card counts again."""
import sys
R = [l.rstrip('\n').split('\t') for l in open(sys.argv[1])]
F = [(int(r[0]), r[8] if len(r) > 8 else '') for r in R if r[1] == 'F']
def count(a, b, need, gone, window=1500):
    active, seen, out = {}, {}, []
    for t, n in F:
        if not (a <= t <= b and n): continue
        if n in active and t - active[n] <= gone: active[n] = t; continue
        active.pop(n, None)
        seen[n] = [x for x in seen.get(n, []) if t - x <= window] + [t]
        if len(seen[n]) >= need: active[n] = t; seen[n] = []; out.append(n)
    return out
if __name__ == '__main__':
    M = [r for r in R if r[1] == 'M']
    start, stop = (int(next(r[0] for r in M if r[2] == k)) for k in ('count-start', 'count-stop'))
    first = int(F[0][0])
    for need in (2, 3):
        for gone in (400, 600, 800, 1000, 1500):
            c, s = count(start, stop, need, gone), count(first, start - 1, need, gone)
            print(f'need {need} gone {gone}: count test {len(c)} (OP13-042 x{c.count("OP13-042")}, EB05-022 x{c.count("EB05-022")}); single cards {len(s)} (OP13-042 x{s.count("OP13-042")})')
