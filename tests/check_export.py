"""Run after 'gradlew exportScenes --args="build/scenes 1729 10"'."""
from collections import Counter, defaultdict
import json
import math
from pathlib import Path
import sys

folder = Path(sys.argv[1])
pack = json.loads((folder/'watcher_scenes.json').read_text(encoding='utf8'))
records = [json.loads(line) for line in (folder/'scenes.jsonl').read_text(encoding='utf8').splitlines()]
catalog = Path(__file__).parents[1]/'src/main/resources/microeval/watcher_catalog.json'
original = {t['id']: t for t in json.loads(catalog.read_text(encoding='utf8'))['tasks']}
groups = defaultdict(list)
seen = set()
for entry, row in zip(pack['tasks'], records, strict=True):
    tid = row['task_id']
    groups[tid].append(row)
    source = original[tid]
    assert row['sample_id'] == entry['id'] and entry['id'] not in seen
    seen.add(entry['id'])
    assert row['distraction'] != 'pressure' and not entry['scene']['corner']
    assert -9 < entry['start'][0] < 10 and -5 < entry['start'][2] < 18
    assert [(g['id'],g['hold']) for g in source['steps']] == [(g['id'],g['hold']) for g in entry['steps']]
    assert source['seconds'] == entry['seconds'] and source['scope']==entry['scope']
    slots = row['loadout_slots'] + [s[0] for s in row['clutter']]
    assert len(set(slots))==len(slots) and all(0<=slot<36 for slot in slots), row
    for a,b in zip(row['route'],row['route'][1:]):
        assert abs(a[0]-b[0])+abs(a[2]-b[2])==1 and abs(a[1]-b[1])<=1
    if row['route']:
        assert [math.floor(v) for v in entry['start']] == row['route'][0]
assert groups.keys() == original.keys()
for tid, group in groups.items():
    assert len(group)==len(set(r['theme'] for r in group))==10
    assert len(set(r['geometry_sha256'] for r in group))==10
    if 'horizontal_error' in group[0]:
        assert sum(r['horizontal_error']>0 for r in group)==5
assert set(r['lift'] for r in groups['mine_diamond_ore'])=={-1,0,1,2}
assert len(set(r['loadout_slots'][0] for r in groups['mine_diamond_ore']))==9
assert all(r['route'] for r in groups['explore_chest'])
print(len(seen), 'unique scenes',Counter(r['route_type'] for r in records))
