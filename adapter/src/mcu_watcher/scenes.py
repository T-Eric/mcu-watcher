"""Play exported Watcher Scenes v2 using the Java 8 entry point in the same JAR.

All scene files are trusted exam fixtures. Python maps version-specific IDs
and sends ONE setup to the integrated server. No score is computed in Python.
"""
from pathlib import Path
import json, os, re, time

HARVEST = {'mine_diamond_ore','mine_iron_ore','mine_obsidian','cut_stone','find_melon',
           'collect_dirt','collect_wood','find_sand','craft_bell'}
ACTIONS = {'throw_a_snowball':'throw', 'drop_an_item':'drop',
           'make_fire_with_flint_and_steel':'ignite','explore_run':'navigate','explore_climb':'navigate'}
SUPPORTED = HARVEST | ACTIONS.keys()
MAPPING = {'tuff':'andesite','moss_block':'grass_block','deepslate':'stone','cobbled_deepslate':'cobblestone',
           'copper_ore':'gold_ore','amethyst_shard':'prismarine_shard','short_grass':'grass',
           'raw_iron':'iron_ore','rooted_dirt':'coarse_dirt','polished_basalt':'stone_bricks'}

def load_scenes(path):
    catalog=json.loads(Path(path).read_text(encoding='utf8'))
    return {t['id']:t for t in catalog['tasks'] if t.get('scene',{}).get('base') in SUPPORTED
            and not t.get('scene',{}).get('corner')}

def legacy(cmd):
    if cmd.startswith(('fillbiome ','summon minecraft:item ','kill ','gamerule ')):
        return None
    if cmd.startswith('item replace entity '):
        cmd=cmd.replace('item replace entity','replaceitem entity').replace(' with ',' ')
    if cmd.startswith('weather '):
        cmd=cmd.removesuffix('s')
    return re.sub(r'minecraft:([a-z_]+)',lambda m:'minecraft:'+MAPPING.get(m[1],m[1]),cmd)

def translate(t):
    meta=t['scene']
    tid=meta['base']
    wide=meta.get('generator')=='scenes-2-wide' and tid in ('explore_run','explore_climb')
    if (meta.get('generator')!='scenes-2' and not wide) or meta['corner'] or tid not in SUPPORTED:
        raise ValueError('Unsupported Watcher 1.16.5 trial '+t['id'])
    mode='harvest' if tid in HARVEST else ACTIONS[tid]
    radius,north=(17,-26) if wide else (10,-6)
    bounds=f'x={-radius},y=87,z={north},dx={2*radius},dy=15,dz={18-north}'
    commands=['gamerule sendCommandFeedback false','gamerule doDaylightCycle false',
              'gamerule announceAdvancements false','gamerule doWeatherCycle false','gamerule doMobSpawning false','gamerule mobGriefing false',
              'gamemode survival @s','tp @s 0.5 103 0.5','effect clear @s','clear @s',
              f'kill @e[type=!player,{bounds}]',
              f'fill {-radius} 87 {north} {radius} 102 18 minecraft:air',
              f'fill {-radius} 88 {north} {radius} 91 18 minecraft:stone']
    commands.extend(c for cmd in t['setup'] if (c:=legacy(cmd)))
    commands+=[f'kill @e[type=item,{bounds}]',
               'tp @s '+' '.join(map(str, [*t['start'],t['yaw'],t['pitch']]))]
    target=[0,92,0]
    block=drop=tool='minecraft:air'
    regions=[]
    if mode=='harvest':
        first=t['steps'][0]['checks'][0]
        target=first['pos']
        block=first['block']
        drop=t['steps'][2]['checks'][0]['filters']['drop_items']['contains']
        if drop=='minecraft:raw_iron': drop='minecraft:iron_ore'
        tool=next(c['item'] for c in t['ready'] if c['kind']=='inventory')
    elif mode=='navigate':
        for step in t['steps']:
            region=next(c for c in step['checks'] if c['kind']=='region')
            minimum=next((c['min'] for c in step['checks'] if c.get('field')=='travel'),0)
            regions.append(dict(lo=region['lo'],hi=region['hi'],travel=minimum))
    elif mode=='ignite':
        block='minecraft:netherrack'
        target=next(c['pos'] for c in t['ready'] if c.get('states')==[block])
        tool='minecraft:flint_and_steel'
    elif mode=='throw': tool='minecraft:snowball'
    elif mode=='drop': tool='minecraft:stone'
    return dict(id=t['id'],scene=meta,mode=mode,target=target,block=block,tool=tool,drop=drop,regions=regions,
                commands=commands,goals=[step['id'] for step in t['steps']],timeout=t['seconds']*20,
                supports=t.get('route',[]))

class SceneSession:
    """An isolated instance owns one session. Call env.reset() before the first start."""
    def __init__(self,work,env):
        self.work=Path(work)
        self.env=env
        self.run=0
    def state(self):
        try:
            state=json.loads((self.work/'watcher-state.json').read_text(encoding='utf8'))
        except (FileNotFoundError, PermissionError, json.JSONDecodeError):
            return {}
        return state if state['run']==self.run else {}
    def start(self,scene):
        request=translate(scene)
        if not self.run:
            # The very first episode may start far from the origin. Let the
            # client acquire the chunks before constructing the scored exam.
            self.env.env.execute_cmd('/gamerule sendCommandFeedback false')
            self.env.env.execute_cmd('/tp @s 0.5 101 0.5')
            for _ in range(16):
                self.env.step(self.env.noop_action())
            self.env.env.execute_cmd('/fill -2 99 -2 2 99 2 minecraft:stone')
            self.env.env.execute_cmd('/tp @s 0.5 100 0.5')
            for _ in range(12):
                self.env.step(self.env.noop_action())
        for attempt in range(3):
            try:
                return self._launch(scene,request)
            except TimeoutError:
                if attempt==2: raise
    def _launch(self,scene,request):
        self.run+=1
        settled=0
        target=self.work/'watcher-request.json'
        pending=self.work/'watcher-request.tmp'
        pending.write_text(json.dumps(dict(request,run=self.run)),encoding='utf8')
        os.replace(pending,target)
        for _ in range(80):
            obs,_,done,truncated,info=self.step(self.env.noop_action())
            event=info['watcher']
            if event.get('status')=='failed' or done or truncated:
                raise RuntimeError((event,info.get('error')))
            pose=info.get('player_pos',{})
            if event.get('status')=='running' and pose and all(abs(pose[k]-v)<.2 for k,v in zip('xyz',scene['start'])):
                if abs(pose['pitch']-scene['pitch'])<.2 and abs((pose['yaw']-scene['yaw']+180)%360-180)<.2:
                    settled+=1
                    if settled>=10: return obs,info
                    continue
            settled=0
            time.sleep(.01)
        raise TimeoutError((scene['id'],event,pose))
    def step(self,action):
        obs,reward,done,truncated,info=self.env.step(action)
        return obs,reward,done,truncated,{**info,'watcher':self.state()}
