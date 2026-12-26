"""Check in-engine native evidence against a scene pack, independently of demo status."""
import argparse
from collections import Counter, defaultdict
from hashlib import sha256
import json
from pathlib import Path
from .scenes import load_scenes, translate

def verify(folder,pack,jar):
    planned=load_scenes(pack)
    tests=json.loads((folder/'tests.json').read_text())
    trace=[json.loads(l) for l in (folder/'watcher-native.jsonl').read_text().splitlines()]
    assert trace[0]['event']=='engine_loaded' and trace[0]['java'].startswith('1.8')
    groups=defaultdict(list)
    for rec in trace[1:]:
        assert rec['backend']=='mcprec-6.13' and rec['clock']=='server_tick'
        groups[rec['run']].append(rec)
    assert Counter(t['task'] for t in tests)==Counter(planned.keys())
    totals=Counter()
    attempts=set()
    steps=0
    for t in tests:
        sid=t['task']
        spec=planned[sid]
        request=translate(spec)
        state=t['state']
        assert state['status']=='passed' and state['run'] not in attempts, sid
        attempts.add(state['run'])
        msgs=groups[state['run']]
        goals=request['goals']
        assert all(r['task']==sid and r['scene']==spec['scene'] for r in msgs)
        assert [m['event'] for m in msgs]==['started']+['split']*len(goals)+['finished']
        assert msgs[-1]==state
        assert all(a['server_tick']<=b['server_tick'] for a,b in zip(msgs,msgs[1:]))
        assert all(abs(t['start'][k]-v)<.2 for k,v in zip('xyz',spec['start']))
        assert all(abs(v-w)<.2 for v,w in zip(msgs[0]['proof']['position'],spec['start']))
        assert msgs[0]['proof']['commands']==len(request['commands'])
        assert (folder/(sid+'.jpg')).stat().st_size>1000
        splits=msgs[1:-1]
        assert [m['goal'] for m in splits]==goals==state['completed']
        assert all(e['proof'] and e['step']==i+1 for i,e in enumerate(splits))
        proofs=[m['proof'] for m in splits]
        mode=request['mode']
        if mode=='harvest':
            assert proofs[0]['aim'] and proofs[0]['block']==request['block']
            assert proofs[1]['mainhand']==request['tool'] and proofs[1]['aim']
            assert proofs[2]['mined']>=1 and proofs[2]['block']=='minecraft:air'
            assert proofs[3]['picked_up']>0 and proofs[3]['count_delta']>0
        elif mode=='navigate':
            for region,proof in zip(request['regions'],proofs):
                assert proof['travel']>=region['travel']
                assert all(lo<=v<=hi for lo,v,hi in zip(region['lo'],proof['position'],region['hi']))
        else:
            assert proofs[0]['mainhand']==request['tool'] and proofs[1]['uses']>0
        totals[spec['scene']['base']]+=1
        steps+=len(splits)
    idle=json.loads((folder/'idle.json').read_text())
    assert idle['state']['status']=='running' and idle['actions']>=22
    idle_events=groups[idle['state']['run']]
    assert idle['task'] in planned and idle_events and idle_events[0]['task']==idle['task']
    assert not idle['state']['completed']
    assert all(r['event']!='split' and r['status']!='passed' for r in idle_events)
    report=dict(backend='mcprec-6.13',engine=trace[0],jar_sha256=sha256(jar.read_bytes()).hexdigest(),
                file_sha256=sha256(pack.read_bytes()).hexdigest(),passed=len(tests),splits=steps,
                scope='Restricted Java 8 profiles. Event-driven sampling, no Fabric UUID binding.',
                idle_rejected=True,idle_actions=idle['actions'],by_task=dict(totals),
                aborted_runs=[{'run':r['run'],'scene':r['task'],'reason':r['reason']} for r in trace if r.get('status')=='aborted'])
    (folder/'validation.json').write_text(json.dumps(report,indent=2)+'\n')
    print(report['passed'],report['splits'],len(report['aborted_runs']),report['by_task'])

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    for name in ('out','pack','jar'):p.add_argument('--'+name,type=Path,required=True)
    a=p.parse_args()
    verify(a.out,a.pack,a.jar)
