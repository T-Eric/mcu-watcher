"""Compare two ExportScenes folders produced with the same seed and count."""
import json
import math
from pathlib import Path
import sys
from statistics import median

def pack(folder):
    folder=Path(folder)
    specs=json.loads((folder/'watcher_scenes.json').read_text(encoding='utf8'))['tasks']
    lines=folder/('scenes.jsonl' if (folder/'scenes.jsonl').exists() else 'manifest.jsonl')
    records=[json.loads(s) for s in lines.read_text(encoding='utf8').splitlines()]
    result={}
    for task,rec in zip(specs,records,strict=True):
        assert task['id']==rec['sample_id'] and task['id'] not in result
        result[task['id']]=(task,rec)
    return result

def compare(base, extended):
    expected={k+'_wide' for k,(task,_) in base.items() if task['family']=='explore'}
    assert expected==extended.keys() and expected, 'Mismatch in selected exploration tasks'
    lengths=[]
    for sid,(spec,meta) in extended.items():
        before,old=base[sid.removesuffix('_wide')]
        assert meta['generator']=='scenes-2-wide' and meta['arena_xz']==[-17,-26,17,18]
        assert spec['scene']['generator']==meta['generator'] and not spec['scene']['corner']
        for key in ('steps','ready','hud','map_marker','frame','scope','seconds','note'):
            assert spec.get(key)==before.get(key),(sid,key)
        for key in ('task_id','index','sample_seed','seed','loadout_slots','clutter','theme','time_ticks',
                    'weather','rain_stops_at_tick','roof','distraction','objective','mirror'):
            assert meta[key]==old[key],(sid,key)
        pos=list(map(math.floor,spec['start']))
        assert -15<=pos[0]<=15 and -25<=pos[2]<-6
        for line in spec['setup']:
            words=line.split()
            if words[0] not in ('fill','setblock','fillbiome'): continue
            for off in ([1] if words[0]=='setblock' else [1,4]):
                x,y,z=map(int,words[off:off+3])
                assert -17<=x<=17 and max(-64,pos[1]-5)<=y<=pos[1]+10 and -26<=z<=18,(sid,line)
        route=meta['route']
        assert spec.get('route',[])==route
        if old['route']:
            assert route[-len(old['route']):]==old['route'] and len(route)>len(old['route'])
            lengths.append((len(old['route'])-1,len(route)-1))
        if route:
            assert pos==route[0]
            for a,b in zip(route,route[1:]):
                assert abs(a[0]-b[0])+abs(a[2]-b[2])==1 and abs(a[1]-b[1])<=1, sid
        elif meta['task_id']=='explore_boat':
            assert meta['extra_water_rows']>=19
            assert meta['water_start'][2]>pos[2]
        else:
            assert meta['task_id']=='look_at_the_sky' and not meta['roof']
    print(len(expected),'paired scenes, median guided moves',list(map(median,zip(*lengths))))

if __name__=='__main__':
    compare(pack(sys.argv[1]),pack(sys.argv[2]))
