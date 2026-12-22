#!/usr/bin/env python3
"""Reads log.tsv: accuracy and time per condition, and the count test replayed from numbers only (see replay.py for the final rule).
Usage: report.py results/log.tsv | report.py --check"""
import collections, statistics, sys

def replay(frames, gone, agree=2):
    """Counts appearances: read `agree` frames in a row to count, unseen for `gone` ms before counting again."""
    current, last_seen, previous, run, total = None, 0, None, 0, 0
    for t, numbers in frames:
        n = current if current in numbers else (numbers[0] if numbers else None)
        if current and n != current and t - last_seen > gone: current = None
        run = run + 1 if n and n == previous else (1 if n else 0)
        previous = n
        if n and n == current: last_seen = t
        elif n and run >= agree: current, last_seen, total = n, t, total + 1
    return total

def report(lines):
    rows = [l.rstrip('\n').split('\t') for l in lines]
    marks, times, frames, cost, tests = collections.defaultdict(collections.Counter), collections.defaultdict(list), [], [], []
    last_count = start = None
    for r in rows:
        t, kind = int(r[0]), r[1]
        if kind == 'F':
            cost.append(int(r[2])); frames.append((t, [n for n in r[5].split(',') if n]))
        elif kind == 'C': last_count = r
        elif kind == 'M' and r[2] in ('right', 'wrong', 'unread'):
            marks[r[4]][r[2]] += 1
            if r[2] == 'right' and last_count: times[r[4]].append(int(last_count[3]))
        elif kind == 'M' and r[2] == 'count-start': start = t
        elif kind == 'M' and r[2] == 'count-stop': stop, shown = t, int(r[3])
        elif kind == 'M' and r[2] == 'count-real' and r[3]:
            tests.append((r[4], int(r[3]), shown, [f for f in frames if start <= f[0] <= stop]))
    if cost: print(f'{len(cost)} frames, {statistics.median(cost):.0f} ms each (median)')
    for c, m in marks.items():
        took = f', read in {statistics.median(times[c]):.0f} ms (slowest {max(times[c])})' if times[c] else ''
        print(f'{c}: {m["right"]} right, {m["wrong"]} wrong, {m["unread"]} not read, of {sum(m.values())}{took}')
    for c, real, shown, fr in tests:
        print(f'count ({c}): really {real}, app said {shown}; with other gone times:',
              ', '.join(f'{g} ms -> {replay(fr, g)}' for g in (200, 400, 800, 1200, 2000)))

def check():
    a, b = ['OP01-016'], ['OP01-025']
    seq = lambda *ns: [(i * 100, n) for i, n in enumerate(ns)]
    assert replay(seq(a, a, a, a), 200) == 1
    assert replay(seq(a, a, [], a, a), 800) == 1, 'a flicker is not a new card'
    assert replay(seq(a, a, [], [], [], [], a, a), 200) == 2, 'the same card shown again'
    assert replay(seq(a, a, b, b), 800) == 2, 'another card straight after'
    assert replay(seq(a, b, a, b), 200) == 0, 'single readings do not count'
    print('ok')

check() if sys.argv[1] == '--check' else report(open(sys.argv[1]))
