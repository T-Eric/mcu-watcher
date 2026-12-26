"""Exercise exported v2 scenes in a MineStudio engine with the in-JVM judge."""
from pathlib import Path
import argparse, json, math
from .native import open_native_sim
from .scenes import translate, load_scenes

def exercise(sim, spec, output, play=True, idle=False):
    import numpy as np
    import cv2
    session=sim.watcher_scenes
    request=translate(spec)
    obs, info=session.start(spec)
    steps=0
    def act(*keys, camera=None, repeat=1):
        nonlocal info,steps
        for _ in range(repeat):
            a=sim.noop_action()
            for k in keys: a[k]=1
            if camera is not None: a['camera']=np.array(camera, dtype=np.float32)
            _,_,done,truncated,info=session.step(a)
            steps+=1
            if done or truncated: raise RuntimeError('unexpected MineStudio episode boundary')
            if info['watcher'].get('status') in ('failed','passed'): return
    def aim(px,py,pz,*keys):
        p=info['player_pos']
        dx=px-p['x']; dz=pz-p['z']; dy=py-p['y']-1.62
        yaw=math.degrees(math.atan2(-dx,dz)); pitch=-math.degrees(math.atan2(dy, math.hypot(dx,dz)))
        act(*keys,camera=(pitch-p['pitch'],(yaw-p['yaw']+180)%360-180))
    act(repeat=6)
    image=output/(spec['id']+('-idle' if idle else '')+'.jpg')
    if not cv2.imwrite(str(image),cv2.cvtColor(info['pov'],cv2.COLOR_RGB2BGR)): raise IOError(image)
    start=info['player_pos'].copy()
    if any(abs(start[k]-v)>.2 for k,v in zip('xyz',spec['start'])): raise ValueError(('spawn_drift',spec['id'],start))
    def result():
        return dict(task=spec['id'], start=start, actions=steps, state=info['watcher'], position=info['player_pos'])
    if not play: return result()
    if idle:
        act(repeat=22)
        return result()
    mode=request['mode']
    if mode!='navigate':
        loadout=next(c for c in spec['setup'] if c.startswith('item replace entity @s hotbar.') and ' with '+request['tool'] in c)
        slot=int(loadout.split('hotbar.')[1].split()[0])
        act('hotbar.'+str(slot+1),repeat=2)
        act(repeat=4)
    if mode in ('throw','drop'):
        act('use' if mode=='throw' else 'drop',repeat=3)
    elif mode in ('harvest','ignite'):
        x,y,z=request['target']
        px=x+.5;py=y+(.996 if y<92 else .5);pz=z+.5
        for _ in range(90):
            p=info['player_pos']
            if math.hypot(px-p['x'],pz-p['z'])<3.18: break
            aim(px,py,pz,'forward')
        act(repeat=6)
        for _ in range(5): aim(px,py,pz)
        act(repeat=3)
        if mode=='harvest':
            for _ in range(38 if request['block']=='minecraft:obsidian' else 15):
                act('attack',repeat=7)
                if info['watcher'].get('step',0)>=3: break
            for _ in range(36):
                p=info['player_pos']
                if math.hypot(px-p['x'],pz-p['z'])<.29: break
                aim(px,py,pz,'forward')
                if info['watcher'].get('status')=='passed': break
        else: act('use',repeat=4)
    elif mode=='navigate':
        route=spec['route']
        for i,(x,y,z) in enumerate(route[1:],start=1):
            if i+1<len(route) and route[i+1][0]-x==x-route[i-1][0] and route[i+1][2]-z==z-route[i-1][2]: continue
            # Longest straight in the extended approach can exceed 15 blocks.
            for _ in range(140 if spec['scene']['generator']=='scenes-2-wide' else 70):
                p=info['player_pos']
                if math.hypot(x+.5-p['x'],z+.5-p['z'])<.38: break
                aim(x+.5,p['y']+1.62,z+.5,'forward',*(['jump'] if y>p['y']+.3 else []))
                if info['watcher'].get('status')=='passed': break
            act(repeat=4)
            if info['watcher'].get('status')=='passed': break
    act(repeat=16)
    return result()

def main():
    p=argparse.ArgumentParser(description=__doc__)
    for k in ['java','engine-dir','jar','pack','out']: p.add_argument('--'+k,type=Path,required=True)
    p.add_argument('--case',action='append',default=[])
    p.add_argument('--audit-only',action='store_true')
    a=p.parse_args()
    scenes=load_scenes(a.pack)
    cases=a.case or list(scenes)
    if not cases: p.error('No supported scenes in this pack')
    a.out.mkdir(parents=True,exist_ok=False)
    report=[]
    with open_native_sim(a.java,a.engine_dir,a.out/'engine.log',watcher_jar=a.jar) as sim:
        sim.reset()
        for sid in cases:
            try:
                result=exercise(sim,scenes[sid],a.out,play=not a.audit_only)
            except (TimeoutError,ValueError,RuntimeError) as error:
                result=dict(task=sid,position=None,state={'status':'error'},error=str(error))
            report.append(result)
            status=result['state'].get('status')
            print(sid,status,result['state'].get('completed'),result['position'],flush=True)
            (a.out/'tests.json').write_text(json.dumps(report,indent=2),encoding='utf8')
        if not a.audit_only:
            idle_spec=scenes.get('throw_a_snowball__v01',scenes[cases[0]])
            control=exercise(sim,idle_spec,a.out,idle=True)
            assert control['state']['status']=='running' and not control['state']['completed']
            (a.out/'idle.json').write_text(json.dumps(control,indent=2),encoding='utf8')
    errors=[r['task'] for r in report if r['state'].get('status')!=('running' if a.audit_only else 'passed')]
    if errors: raise RuntimeError(errors)

if __name__=='__main__': main()
