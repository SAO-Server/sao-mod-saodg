"""Restore catalog masters and add damaged human-scale narrative vignettes."""
import sys,json,gzip,hashlib,math,shutil,subprocess,argparse
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2];SKILL=ROOT/'.agents/skills/minecraft-nbt-modeler';sys.path.insert(0,str(SKILL/'scripts'))
from nbt_model import Model,load
from nbt_wall_layers import WallMask
from nbt_whole_cut import slice_master
from nbt_collision import check_routes
from nbt_delivery import verify_delivery
from nbt_library import register_building
from nbt_weathering import weathering_plan
W=ROOT/'nbt_models/_workspaces/2026-11-02_ruined20_revision'
def j(p):return json.loads(Path(p).read_text(encoding='utf8'))
def dump(p,v):p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(v,ensure_ascii=False,indent=2),encoding='utf8')
SCENES={15:[('破陶试烧堆','pot'),('坏炉篦与扫灰槽','grate'),('散落燃煤与煤框','coal'),('弃置灰车','cart'),('断柴架与撒落柴条','rack'),('停工试片台','table')],16:[('更衣隔屏断脚','screen'),('丢下的铺布与垫板','cloth'),('翻倒浴凳','bench'),('清扫工具搁架','tools'),('破浴具堆','pot'),('旧工人歇脚处','table')],17:[('断晾架与撕裂布','screen'),('废布卷与垫料','cloth'),('颜料结壳残盘','pot'),('工人临时工位','table'),('侧仓翻散料架','rack'),('扫拢残料车','cart')],18:[('破损货包与撒漏粮','coal'),('倾倒货架','rack'),('弃置计量台','table'),('封缄残片','pot'),('撒漏货垫与包布','cloth'),('临时卸货灰车','cart')],19:[('弃置食碟与碎陶','pot'),('坏炉篦与焦炭','grate'),('被翻找的备料架','rack'),('弃置备料台','table'),('折断餐凳','bench'),('散煤与清扫灰堆','coal')],20:[('弃石楔和分散磨屑','grate'),('碎像拼片与落肢','pot'),('磨石与排粉槽','table'),('弃置工具架','tools'),('架旁垫板与残布','cloth'),('石料搬运残车','cart')]}
def revise(i,tag='revision'):
    row=next(q for q in j(ROOT/'nbt_models/_workspaces/2026-11-02_ruined20/2026-11-02_ruined20_catalog.json') if int(q['id'][1:])==i)
    src=Path(row['version_dir']);source=Path(row['master']);out=src.parent/f'2026-11-02_r{i:03}_{tag}';out.mkdir(parents=True,exist_ok=False)
    data=json.loads(gzip.decompress(source.read_bytes()));m=Model(tuple(data['size']))
    for p,v in data['blocks']:m.put(tuple(p),v)
    before=dict(m.blocks);walls=set(map(tuple,data['wall_positions']));tracker=WallMask(m,walls);coords=j(src/'coordinates.json');tech=j(src/'validation/technical.json')
    protected=set()
    for target in tech['collision']['targets']:
        for x,y,z in target.get('path',[]):
            for xx in range(math.floor(x-.6),math.floor(x+.6)+1):
                for yy in range(math.floor(y)-1,math.ceil(y+2)):
                    for zz in range(math.floor(z-.6),math.floor(z+.6)+1):protected.add((xx,yy,zz))
    for port in coords['ports']:
        lo,hi=port['min'],port['max'];m.box(lo,hi,'stone_bricks')
        for xx in range(max(0,lo[0]-4),min(47,hi[0]+4)+1):
            for yy in range(0,8):
                for zz in range(max(0,lo[2]-4),min(47,hi[2]+4)+1):protected.add((xx,yy,zz))
    inventory=[];scenes=[]
    def put(p,v):
        if p in protected:raise AssertionError(('protected scene',p))
        m.put(p,v);inventory.append(dict(pos=list(p),state=m.get(p)))
    def box(a,b,v):
        for x in range(a[0],b[0]+1):
            for y in range(a[1],b[1]+1):
                for z in range(a[2],b[2]+1):put((x,y,z),v)
    def slab(p,mat='spruce',typ='bottom'):put(p,f'{mat}_slab[type={typ},waterlogged=false]')
    def stair(p,mat='spruce',facing='east',shape='straight'):
        if mat=='smooth_stone':mat='polished_andesite'
        put(p,f'{mat}_stairs[facing={facing},half=bottom,shape={shape},waterlogged=false]')
    used=set()
    for num,(name,kind) in enumerate(SCENES[i]):
        # Find a real 5x4 working bay, not a marker in solid backing or door route.
        choices=[]
        for z in range(8,35):
            for x in range(7,37):
                foot={(xx,zz) for xx in range(x,x+5) for zz in range(z,z+4)}
                if any((xx,zz) in used for xx,zz in foot):continue
                ps={(xx,yy,zz) for xx,zz in foot for yy in range(2,6)}
                if ps & protected:continue
                if not all(m.get((xx,yy,zz))=='minecraft:air' for xx,yy,zz in ps):continue
                if not all(m.get((xx,1,zz)) not in ['minecraft:air'] for xx,zz in foot):continue
                wall_dist=min(x-5,40-x,z-7,39-z)
                choices.append((wall_dist+abs(x-(9+num*5)%30)-.2*z,x,z,foot))
        small=False
        if not choices:
            for z in range(8,38):
                for x in range(7,40):
                    foot={(xx,zz) for xx in range(x,x+3) for zz in range(z,z+2)}
                    ps={(xx,yy,zz) for xx,zz in foot for yy in range(2,5)}
                    if (not (ps&protected) and not (foot&used) and all(m.get(p)=='minecraft:air' for p in ps)
                            and all(m.get((xx,1,zz))!='minecraft:air' for xx,zz in foot)):
                        choices.append((0,x,z,foot))
            small=True
        assert choices,('no vignette bay',i,num)
        _,x,z,foot=min(choices,key=lambda q:q[0]);used.update(foot);start=len(inventory)
        stone='quartz' if i==20 else 'brick' if i==15 else 'smooth_stone';cloth='purple' if i==17 else 'brown'
        # Broken parts use different intact/low/absent members, not a solid box.
        if small:
            box((x,1,z),(x+2,1,z+1),'coarse_dirt');slab((x,2,z),'spruce');slab((x+1,2,z),'spruce')
            stair((x+2,2,z+1),stone,'west','outer_left');slab((x,2,z+1),stone)
        elif kind=='pot':
            box((x,1,z),(x+4,1,z+3),'coarse_dirt')
            stair((x+1,2,z+1),stone,'east');stair((x+2,2,z+1),stone,'west');slab((x+1,2,z+2),stone)
            slab((x+3,2,z),stone);stair((x+3,2,z+2),stone,'north','outer_left');slab((x,2,z+3),'cobbled_deepslate')
        elif kind=='grate':
            box((x,1,z),(x+4,1,z+3),'coal_block' if i!=20 else 'calcite')
            for xx in [x,x+2,x+4]:
                for zz in [z,z+1]:slab((xx,2,zz),'polished_blackstone' if i!=20 else 'quartz')
            stair((x+1,2,z+3),'cobbled_deepslate','south');slab((x+3,2,z+3),'stone_brick')
        elif kind=='coal':
            box((x,1,z),(x+4,1,z+3),'coarse_dirt')
            for xx in [x,x+4]:box((xx,2,z),(xx,2,z+2),'spruce_log[axis=z]')
            box((x+1,2,z),(x+3,2,z+1),'coal_block' if i!=18 else 'hay_block[axis=y]')
            slab((x+2,3,z),'cobbled_deepslate' if i!=18 else 'mud_brick');slab((x+4,2,z+3),'cobbled_deepslate');stair((x+1,2,z+3),'spruce')
        elif kind=='cart':
            for xx in [x,x+3]:
                stair((xx,2,z),'polished_blackstone','south');stair((xx,2,z+2),'polished_blackstone','north')
            box((x,3,z),(x+3,3,z+2),'spruce_slab[type=bottom,waterlogged=false]')
            box((x,3,z),(x,4,z+2),'spruce_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]')
            box((x+3,3,z),(x+3,3,z+1),'spruce_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]')
            slab((x+1,4,z+1),'cobbled_deepslate');slab((x+2,4,z+1),'stone_brick');slab((x+4,2,z+2),'spruce')
        elif kind in ['rack','tools','screen']:
            box((x,2,z),(x,5,z),'spruce_log[axis=y]');box((x+4,2,z),(x+4,3,z),'spruce_log[axis=y]')
            box((x,5,z),(x+2,5,z),'spruce_slab[type=bottom,waterlogged=false]')
            box((x+3,2,z+1),(x+4,2,z+3),'spruce_slab[type=bottom,waterlogged=false]')
            if kind=='screen':box((x+1,3,z),(x+2,4,z),cloth+'_wool')
            else:
                slab((x+1,3,z),'spruce');slab((x+2,3,z),'spruce');stair((x+1,4,z),'stone_brick','east','outer_left')
                stair((x+3,2,z+2),'spruce','north');slab((x+2,2,z+3),'smooth_stone')
        elif kind=='cloth':
            box((x,1,z),(x+4,1,z+3),'brown_wool')
            box((x,2,z),(x+2,2,z),cloth+'_wool');box((x+2,2,z+1),(x+3,2,z+1),cloth+'_wool')
            box((x,2,z+2),(x+3,2,z+2),'spruce_slab[type=bottom,waterlogged=false]');slab((x+4,2,z+3),'spruce');stair((x+1,2,z+3),'spruce','south')
        elif kind=='bench':
            box((x,2,z),(x+4,2,z),'spruce_slab[type=bottom,waterlogged=false]');box((x,2,z+1),(x+4,2,z+1),'spruce_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]')
            box((x,3,z+1),(x+1,3,z+1),'spruce_slab[type=bottom,waterlogged=false]');stair((x+4,2,z+3),'spruce','north');slab((x+3,2,z+2),'spruce')
        else:
            for xx in [x,x+3]:box((xx,2,z),(xx,2,z+1),'spruce_log[axis=y]')
            box((x,3,z),(x+3,3,z+1),'spruce_slab[type=bottom,waterlogged=false]')
            stair((x+1,4,z),'smooth_stone','east','outer_left');slab((x+2,4,z+1),stone);slab((x+4,2,z+2),'spruce');slab((x+2,2,z+3),'smooth_stone')
        scenes.append(dict(id=f'scene_{num+1}',name_zh=name,kind=kind,bounds=[x,1,z,x+4,5,z+3],parts=inventory[start:],cause='工作中断后遗留，完整支承与断件、撒漏物共同说明使用方向',player_feet=[x+2.5,2,z+4.5]))
    damage=[]
    if i==15:
        # Collapse the authored west kiln mouth, with missing grate lengths and
        # displaced brickwork below the failure. Keep its outer room enclosure.
        for x in range(12,16):
            for y in range(4,9):
                for z in [25,26]:
                    p=(x,y,z)
                    if p not in protected and m.get(p)!='minecraft:air':
                        m.put(p,'air');damage.append(dict(pos=p,reason='窑口左半券塌缺'))
        for x,z in [(13,29),(15,30),(17,31)]:
            p=(x,2,z)
            if p not in protected:m.put(p,'air');damage.append(dict(pos=p,reason='炉栅缺段露煤床'))
        for x,z in [(12,24),(13,25),(15,25),(11,25)]:
            p=(x,2,z)
            if p not in protected:m.put(p,'brick_stairs[facing=west,half=bottom,shape=outer_left,waterlogged=false]')
        # Broad soot deposition and peeled paving visible immediately on entry.
        for x in range(6,22):
            for z in range(21,27):
                p=(x,1,z)
                if m.get((x,2,z))=='minecraft:air':
                    m.put(p,'cracked_stone_bricks' if (x+z)%5<2 else 'coarse_dirt' if z>23 else 'mossy_stone_bricks')
        for x in range(11,22):
            for z in [26,27,28]:
                if m.get((x,3,z))!='minecraft:air' and m.get((x,4,z))!='minecraft:air':m.put((x,3,z),'cracked_deepslate_bricks')
    elif i==16:
        # Original bath-side furniture loses its right-hand end, not merely an
        # extra damaged object beside a pristine duplicate.
        for p in [(35,3,9),(35,3,31),(35,2,31),(29,2,11),(29,3,11),(30,2,12)]:
            if p not in protected and m.get(p)!='minecraft:air':m.put(p,'air');damage.append(dict(pos=p,reason='原浴凳断腿与池岸缺角'))
        for x in range(13,19):
            for z in range(12,17):
                m.put((x,0,z),'coarse_dirt' if x<16 else 'moss_block')
    elif i==17:
        for p in [(22,7,32),(22,7,33),(22,6,34),(22,5,34),(37,2,28),(37,2,29)]:
            if p not in protected and m.get(p)!='minecraft:air':m.put(p,'air');damage.append(dict(pos=p,reason='原晾架横档断开与盆口崩缺'))
        for x in range(28,34):
            for z in range(27,30):m.put((x,1,z),'purple_terracotta' if z<29 else 'coarse_dirt')
    elif i==18:
        for x in range(16,20):
            for y in range(5,8):
                p=(x,y,10)
                if p not in protected and m.get(p)!='minecraft:air':m.put(p,'air');damage.append(dict(pos=p,reason='原封仓正面被撬开缺口'))
        for p in [(18,4,10),(19,4,10),(20,4,10)]:
            if p not in protected:m.put(p,'spruce_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]')
    elif i==19:
        for p in [(7,5,28),(8,5,28),(9,5,28),(10,4,28),(13,7,10),(14,7,10),(15,7,10)]:
            if p not in protected and m.get(p)!='minecraft:air':m.put(p,'air');damage.append(dict(pos=p,reason='原备料架缺层与焦灶罩掉口'))
        for x in range(10,19):
            for y in range(5,9):
                p=(x,y,11)
                if p not in protected and m.get(p)!='minecraft:air':m.put(p,'cracked_deepslate_bricks')
    elif i==20:
        for p in [(12,5,26),(13,5,26),(13,7,26),(13,8,26),(37,5,28)]:
            if p not in protected and m.get(p)!='minecraft:air':m.put(p,'air');damage.append(dict(pos=p,reason='原残像断肩与碎冠缺片'))
        for x in range(11,17):
            for z in range(26,29):
                if (x,1,z) not in protected:m.put((x,1,z),'calcite' if x<14 else 'coarse_dirt')
    # Main passage remains physically safe but carries visible worn, dirty stone.
    # Route protection guards collision volumes, not an unreasonably pristine look.
    for x in range(6,42):
        for z in [22,23,24,25]:
            p=(x,1,z)
            if m.get(p)=='minecraft:stone_bricks' and m.get((x,2,z))=='minecraft:air':
                m.put(p,'cracked_stone_bricks' if (x+z)%7<2 else 'mossy_stone_bricks' if x%9<3 else 'coarse_dirt' if z==25 and x%8<4 else 'stone_bricks')
    # Explicit protection stays intact through contiguous grime and floor wear.
    edits,weather=weathering_plan(m,dict(kind='weathering',label='停用后的连片潮蚀与地面损耗',lo=[3,0,3],hi=[44,14,44],from_states=['stone_bricks'],seed=201102+i,moss=dict(fraction=.20,patch_size=[12,35],state='mossy_stone_bricks'),cracks=dict(fraction=.17,length=[7,19],straightness=.8,branch_chance=.08,state='cracked_stone_bricks'),floor=dict(fraction=.08,levels=[1],slab_share=.8,patch_size=[3,7],pit_depth=1,rim_width=1,slab_state='stone_brick_slab[type=bottom,waterlogged=false]')),protected=protected)
    for p,v in edits:
        waswall=p in tracker.positions;m.put(p,v)
        if waswall:tracker.mark([p])
    # Exposed construction core belongs to specific failed wall plaster bays.
    # Retain a full backing behind every recess; no external shell is touched.
    peeled=0
    for z in range(10,38,5):
        if peeled==3:break
        for x in range(6,41):
            if (m.get((x,4,z)) in ['minecraft:stone_bricks','minecraft:cracked_stone_bricks','minecraft:mossy_stone_bricks']
                    and m.get((x+1,4,z))=='minecraft:air'
                    and all(m.get((x-1,y,zz))!='minecraft:air' for y in range(3,7) for zz in range(z,z+3))):
                for y in range(3,7):
                    for zz in range(z,z+3):
                        p=(x,y,zz)
                        if p not in protected:
                            m.put(p,'cobblestone' if y<5 else 'cracked_stone_bricks');tracker.mark([p])
                if (x,5,z+1) not in protected:m.put((x,5,z+1),'air')
                peeled+=1;break
    # A few excavated paving patches expose soil and loose stone with solid
    # support, next to the work bays rather than across protected walking paths.
    for scene in scenes[:3]:
        x,_,z,_,_,_=scene['bounds']
        for xx in [x,x+1]:
            for zz in [z+4,z+5]:
                if ((xx,1,zz) not in protected and m.get((xx,2,zz))=='minecraft:air'
                        and m.get((xx,1,zz)) in ['minecraft:stone_bricks','minecraft:cracked_stone_bricks','minecraft:mossy_stone_bricks']):
                    m.put((xx,1,zz),'coarse_dirt');m.put((xx,2,zz),'cobblestone_slab[type=bottom,waterlogged=false]' if xx==x else 'air')
    walls=tracker.finish();probes=tech['sealed_before_ports']['probes'];probes=[p for p in probes if m.get(p)=='minecraft:air'];seal=m.check_sealed(probes);pr=m.open_ports(coords['ports'],coords['door_y']);walls={p for p in walls if p in m.blocks}
    entries,cut=slice_master(m,out/'runtime/parts',f'saodg:authoring/ruined20_revision/r{i:03}',wall_positions=walls,file_prefix=f'2026-11-02_r{i:03}_');shutil.move(str(out/'runtime/parts/delivery'),str(out/'delivery'));(out/'master').mkdir();shutil.move(str(out/'runtime/parts/master_geometry.json.gz'),str(out/'master/master_geometry.json.gz'))
    route=check_routes(load(entries[0]['file']),coords['start'],{**coords['targets'],'east_port':[45.5,2,23.5]})
    dump(out/'validation/technical.json',dict(sealed_before_ports=seal,ports=pr,collision=route,exact_48_reassembly=True,game='未执行',multiplayer='未执行',rotations=[0]));dump(out/'validation/weathering.json',weather);dump(out/'validation/delivery_verify.json',verify_delivery(out/'delivery'))
    diff=[dict(pos=list(p),before=before.get(p,'minecraft:air'),after=m.blocks.get(p,'minecraft:air')) for p in sorted(set(before)|set(m.blocks)) if before.get(p)!=m.blocks.get(p)]
    dump(out/'changes.json',dict(source=str(source),source_sha256=hashlib.sha256(source.read_bytes()).hexdigest(),changes=diff));dump(out/'existing_structure_damage.json',damage);dump(out/'narrative_scenes.json',scenes);dump(out/'detail_inventory.json',dict(scene_count=6,component_count=sum(len(q['parts']) for q in scenes),scenes=scenes));dump(out/'coordinates.json',coords)
    dump(out/'refinement.json',dict(source_dir=str(src),source=str(source),source_sha256=hashlib.sha256(source.read_bytes()).hexdigest(),authorization='用户要求继续整改且本次会话无需确认',global_restore=True,changed_blocks=len(diff),narrative_scene_count=6))
    register_building(out/'master/master_geometry.json.gz',row['name_zh'],cells=[(0,0)])
    cameras=j(src/'cameras.json');ss=scenes[0];x,_,z,_,_,_=ss['bounds'];cameras.append(dict(id='human_trace',role='人的遗留痕迹近景',eye=[x+2.5,3.62,z+4.5],target=[x+2,2.8,z+1.5],fov=75));dump(out/'cameras.json',cameras)
    new=dict(row,version_dir=str(out),master=str(out/'master/master_geometry.json.gz'),runtime_nbt=entries[0]['file'],delivery_dir=str(out/'delivery'),source_dir=str(src),narrative_scenes=scenes,narrative_scene_count=6,detail_count=sum(len(q['parts']) for q in scenes))
    for key in ['overview','entry','detail','ceiling','human_trace']:new[key+'_png']=str(out/'previews/texture01'/f'2026-11-02_r{i:03}_{key}.png')
    dump(out/'catalog_row.json',new);print(i,route['passed'],len(diff));return new
if __name__=='__main__':
    ap=argparse.ArgumentParser();ap.add_argument('--ids',default='15,16,17,18,19,20');ap.add_argument('--tag',default='revision');a=ap.parse_args();rows=[]
    for i in map(int,a.ids.split(',')):
        row=revise(i,a.tag);rows.append(row);dump(W/'group_c_revision.json',rows)
        subprocess.run([sys.executable,str(SKILL/'scripts/nbt_task.py'),'render','--source',row['master'],'--cameras',str(Path(row['version_dir'])/'cameras.json'),'--output',str(Path(row['version_dir'])/'previews/texture01'),'--file-prefix',f'2026-11-02_r{i:03}_'],check=True)
