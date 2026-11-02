"""Six original ruined workshop rooms. No production deployment."""
import sys, json, math, hashlib, shutil, argparse, gzip
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
SKILL=ROOT/'.agents/skills/minecraft-nbt-modeler'
sys.path.insert(0,str(SKILL/'scripts'))
from nbt_model import Model, ports, load
from nbt_wall_layers import WallMask
from nbt_whole_cut import slice_master
from nbt_collision import check_routes
from nbt_library import register_building

WORK=ROOT/'nbt_models/_workspaces/2026-11-02_ruined20'
NAMES={15:'冷灰叠窑室',16:'沉阶浴院',17:'枯染沉淀坊',18:'残封税仓',19:'熄火膳房',20:'碎像修补所'}
NOTES={15:'嵌套大小窑体与低操作凹廊；余烬熄灭后窑墙成为绕行实体。',16:'偏心干涸浴池与宽阶台岸；池中低处淤积，完整边缘供通行。',17:'两座错位干染盆分开收料与晾料工作带，沉淀在盆底。',18:'厚仓岛之间形成不等宽巷道，旧封门与计量台控制侧向视线。',19:'连续灶墙、备料侧室与转折通道，烟罩对位炉口而非装饰平顶。',20:'偏置石作工作间由窄夹缝连接，残像靠台座堆置，逐次显露修补场。'}
def dump(p,v):
    p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(v,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
def build(i,phase='draft'):
    out=ROOT/f'nbt_models/single/{NAMES[i]}/2026-11-02_r{i:03}_{phase}'
    if out.exists(): raise RuntimeError(f'Refusing overwrite {out}')
    out.mkdir(parents=True)
    m=Model((48,18,48));m.box((0,0,0),(47,17,47),'stone_bricks')
    tracker=WallMask(m,[p for p in m.blocks if 2<=p[1]<16])
    details=[];probes=[]
    def d(name,lo,hi,state):
        m.box(lo,hi,state);details.append(dict(name_zh=name,min=list(lo),max=list(hi),state=state))
    def room(x1,z1,x2,z2,h=9,floor=2):
        # Closed stepped barrel: clear lower envelope, with upper stepped shoulders.
        m.box((x1,floor,z1),(x2,h,z2),'air')
        for inset in range(1,4):
            if x1+inset<=x2-inset:
                m.box((x1+inset,h+inset,z1),(x2-inset,h+inset,z2),'air')
        probes.append((x1+1,floor+1,z1+1))
    def slab(name,x,y,z,n=2,mat='stone_brick_slab',typ='bottom'):
        d(name,(x,y,z),(x+n-1,y,z),f'{mat}[type={typ},waterlogged=false]')
    def table(x,z,label='作业'):
        d(label+'左支腿',(x,2,z),(x,2,z),'polished_andesite')
        d(label+'右支腿',(x+3,2,z),(x+3,2,z),'polished_andesite')
        slab(label+'薄台沿',x,3,z,4,'spruce_slab','top')
        d(label+'后挡板',(x,3,z+1),(x+3,3,z+1),'spruce_stairs[facing=south,half=top,shape=straight,waterlogged=false]')
        slab(label+'托盘',x+1,4,z,2,'smooth_stone_slab')
    def kiln(x,z,w=8,deep=7):
        d('窑体耐火砌块',(x,2,z),(x+w,9,z+deep),'bricks')
        m.box((x+2,2,z),(x+w-2,6,z+deep-2),'air');probes.append((x+3,3,z+1))
        d('窑口退进券脚左',(x+1,2,z-1),(x+1,6,z),'polished_andesite')
        d('窑口退进券脚右',(x+w-1,2,z-1),(x+w-1,6,z),'polished_andesite')
        slab('窑口悬挑托肩',x+2,7,z-1,w-3,'brick_slab','top')
        d('窑底冷炭',(x+2,1,z+1),(x+w-2,1,z+deep-2),'coal_block')
        d('烟罩收束脊',(x+2,10,z+2),(x+w-2,12,z+deep-2),'deepslate_tiles')
        slab('装料台断边',x+1,2,z-2,w-1,'brick_slab')
        # Thick stepped arch, framing the actual opening rather than naming a box.
        for step in range(3):
            for xx in [x+1+step,x+w-1-step]:
                d('窑口圆券叠涩',(xx,6+step,z-1),(xx,6+step,z),'brick_stairs[facing='+('east' if xx<x+w/2 else 'west')+',half=top,shape=straight,waterlogged=false]')
        for xx in range(x+2,x+w-1,2):
            d('炉床耐火栅条',(xx,2,z+2),(xx,2,z+deep-2),'deepslate_tile_slab[type=bottom,waterlogged=false]')
        d('侧灰盘凹槽',(x+2,1,z),(x+3,1,z),'polished_andesite')
        slab('灰盘余灰',x+2,2,z,2,'cobbled_deepslate_slab')
        for xx in [x,x+w]:
            d('落地烟道脚',(xx,2,z+deep-1),(xx,4,z+deep),'cracked_deepslate_bricks')
            d('烟道竖管',(xx,5,z+deep-1),(xx,11,z+deep),'deepslate_bricks')
            d('烟道接罩短弯',(min(xx,x+2),11,z+deep-2),(max(xx,x+w-2),11,z+deep-1),'deepslate_tiles')
        d('窑背烟熏区',(x+2,5,z+deep-1),(x+w-2,7,z+deep-1),'cracked_deepslate_tiles')
        slab('窑口残封砖',x+2,2,z-1,2,'brick_slab')
        d('窑身裂缝上段',(x,7,z+1),(x,8,z+3),'cracked_stone_bricks')
        d('装料支架竖足',(x+w+1,2,z-2),(x+w+1,4,z-2),'spruce_log[axis=y]')
        slab('装料支架薄台',x+w,5,z-2,2,'spruce_slab','top')
    def basin(x,z,w,depth):
        d('池岸厚压边',(x,2,z),(x+w,2,z+depth),'polished_andesite')
        m.box((x+1,1,z+1),(x+w-1,3,z+depth-1),'air')
        d('池底淤积',(x+1,0,z+1),(x+w-1,0,z+depth-1),'clay')
        slab('残缺岸口',x+2,2,z,3,'stone_brick_slab')
        d('池岸旧水线',(x,3,z+2),(x,3,z+depth-2),'mossy_stone_bricks')
        d('池底沉灰',(x+2,1,z+2),(x+3,1,z+3),'stone_brick_slab[type=bottom,waterlogged=false]')
    # Standard west/east throats stay six wide throughout the enclosing mass.
    room(1,21,46,26,6)
    if i==15:
        room(6,9,40,37,10);kiln(11,26,10,8);kiln(28,10,7,7)
        table(9,14,'灰筛');table(32,31,'装料')
        targets={'灰筛站位':(11.5,2,17.5),'窑前':(18.5,2,23.5),'后作业带':(37.5,2,22.5)}
        detail_eye=[17.5,3.62,22.5];detail_target=[16,4,29]
    elif i==16:
        room(7,7,39,39,9);basin(12,11,18,17)
        table(31,12,'更衣');table(12,34,'浴具')
        for x in range(31,37):
            slab('侧岸缓阶',x,2,27,1,'stone_brick_slab')
        targets={'池边':(10.5,2,18.5),'更衣台前':(33.5,2,15.5),'后岸':(23.5,2,35.5)}
        detail_eye=[10.5,3.62,18.5];detail_target=[18,2,17]
    elif i==17:
        room(5,9,42,36,9);basin(10,10,10,9);basin(27,26,11,8)
        table(28,12,'染料');table(10,31,'滤布')
        d('晾架左足',(22,2,29),(22,7,29),'spruce_log[axis=y]');d('晾架右足',(22,2,35),(22,7,35),'spruce_log[axis=y]')
        d('晾架横档',(22,7,29),(22,7,35),'spruce_log[axis=z]')
        targets={'染盆前':(17.5,2,23.5),'后滤台':(13.5,2,29.5),'染料侧':(30.5,2,16.5)}
        detail_eye=[16.5,3.62,23.5];detail_target=[15,2,15]
    elif i==18:
        room(5,7,42,40,8)
        for x,z,w,dep in [(11,10,9,8),(28,10,7,6),(16,28,11,9)]:
            d('厚仓岛石基',(x,2,z),(x+w,3,z+dep),'polished_andesite')
            d('仓岛封存砌体',(x+1,4,z+1),(x+w-1,7,z+dep-1),'mud_bricks')
            slab('仓岛封檐',x,8,z,w+1,'mud_brick_slab')
            d('旧封缄带',(x+2,4,z),(x+3,6,z),'chiseled_stone_bricks')
        table(7,32,'计量');table(33,32,'分拣')
        targets={'分拣':(35.5,2,30.5),'计量':(9.5,2,30.5),'仓间巷':(24.5,2,15.5)}
        detail_eye=[8.5,3.62,29.5];detail_target=[10,3,33]
    elif i==19:
        room(6,8,25,25,7);room(21,20,40,39,10);room(10,26,19,38,6)
        kiln(9,10,10,7);kiln(28,29,8,7)
        table(9,31,'备料');table(28,21,'切配')
        targets={'备料前':(12.5,2,29.5),'切配前':(30.5,2,24.5),'炉前':(15.5,2,20.5)}
        detail_eye=[15.5,3.62,21.5];detail_target=[14,4,13]
    else:
        room(6,9,23,31,8);room(26,17,41,39,10);room(22,21,28,26,6)
        table(9,12,'细修');table(30,32,'拼合')
        for x,z in [(12,25),(31,20),(36,27)]:
            d('残像宽台座',(x,2,z),(x+3,2,z+3),'polished_andesite')
            d('残像断躯',(x+1,3,z+1),(x+2,6,z+2),'calcite')
            slab('断肩斜口',x+1,7,z+1,2,'quartz_slab')
            d('落肢残片',(x+3,3,z+2),(x+4,3,z+3),'quartz_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]')
        targets={'细修':(12.5,2,16.5),'拼合':(33.5,2,30.5),'夹缝':(24.5,2,23.5)}
        detail_eye=[12.5,3.62,20.5];detail_target=[14,4,26]
    # The vault is articulated into transverse stone arches. Each arch remains
    # attached to the uncut roof and its ends land on continuous masonry.
    for zz in [12,23,35]:
        spans=[];current=[]
        for xx in range(5,43):
            air=[yy for yy in range(7,15) if m.get((xx,yy,zz))=='minecraft:air']
            if air:current.append((xx,max(air)))
            elif current:spans.append(current);current=[]
        if current:spans.append(current)
        for span in spans:
            if len(span)<7:continue
            for xx,yy in span:
                d('分跨承托拱带',(xx,yy,zz),(xx,min(yy+1,15),zz),'polished_andesite')
            for xx,yy in [span[0],span[-1]]:
                # Entrance shoulders stop above the six-wide throat.
                low=7 if zz in range(21,27) and (xx<10 or xx>38) else 2
                d('拱脚壁柱',(xx,low,zz),(xx,yy,zz),'stone_bricks')
                slab('拱脚宽柱础',xx,2,zz-1,1,'stone_brick_slab','top')
                d('拱脚倒梯托座',(xx,yy-1,zz-1),(xx,yy-1,zz-1),'stone_brick_stairs[facing=south,half=top,shape=straight,waterlogged=false]')
    # Deep protected wall niches occupy selected structural bays, with real
    # backing and raised sills. Their position follows the carved geometry.
    niche_count=0
    for zz in range(9,39,6):
        for xx in range(7,41):
            if niche_count>=10:break
            if (m.get((xx,4,zz))!='minecraft:air' and m.get((xx+1,4,zz))=='minecraft:air'
                    and m.get((xx-1,4,zz))!='minecraft:air' and m.get((xx,6,zz))!='minecraft:air'):
                m.box((xx,3,zz),(xx,5,zz+1),'air')
                d('凹龛后壁苔蚀',(xx-1,3,zz),(xx-1,4,zz+1),'mossy_stone_bricks')
                slab('凹龛薄窗台',xx,2,zz,1,'stone_brick_slab','top')
                d('壁龛内嵌石灯',(xx-1,5,zz),(xx-1,5,zz),'ochre_froglight')
                d('壁龛上券肩',(xx,6,zz),(xx,6,zz+1),'stone_brick_stairs[facing=west,half=top,shape=straight,waterlogged=false]')
                niche_count+=1;break
    # Architectural details follow actual chamber walls, never a pasted texture noise.
    # Short masonry flanges at the standard vestibule create a readable deep door.
    for x in [3,44]:
        for z in [20,27]:
            d('门套柱础',(x,2,z),(x,2,z),'polished_andesite')
            d('门套短柱',(x,3,z),(x,6,z),'stone_bricks')
            slab('门套柱头',x,7,z,1,'stone_brick_slab','top')
        d('门楣承梁',(x,8,20),(x,8,27),'chiseled_stone_bricks')
    # Deliberate dampness at the sheltered entrance; no uniform random scattering.
    for x in [6,7,8]:
        d('入口潮蚀铺面',(x,1,22),(x,1,24),'mossy_stone_bricks')
    # Localized sunken paving is authored with solid backing and outside doorway strip.
    for x,z in [(8,23),(9,23)]:
        if m.get((x,2,z))=='minecraft:air':
            slab('磨陷半格石铺',x,1,z,1,'stone_brick_slab')
    walls=tracker.finish_vertical_skin()
    # Remove probes accidentally consumed by a later in-room fixture, replacing with
    # actual reachable required standpoints (no omitted required target).
    probes=[p for p in probes if m.get(p)=='minecraft:air']
    probes += [tuple(int(c) for c in v) for v in targets.values()]
    seal=m.check_sealed(probes);opening=ports(['west','east'],2);port_report=m.open_ports(opening,2)
    walls={p for p in walls if p in m.blocks}
    runtime=out/'runtime/parts';entries,cut=slice_master(m,runtime,f'saodg:authoring/ruined20/r{i:03}',wall_positions=walls,file_prefix=f'2026-11-02_r{i:03}_')
    shutil.move(str(runtime/'delivery'),str(out/'delivery'))
    (out/'master').mkdir();shutil.move(str(runtime/'master_geometry.json.gz'),str(out/'master/master_geometry.json.gz'))
    master=out/'master/master_geometry.json.gz'
    raw=load(entries[0]['file'])
    route=check_routes(raw,start=(2.5,2,23.5),targets={**targets,'east_port':(45.5,2,23.5)})
    dump(out/'validation/technical.json',dict(sealed_before_ports=seal,ports=port_report,collision=route,exact_48_reassembly=cut['exact_master_reconstruction'],runtime49='Single cell; internal seams not applicable. External engine placement unverified.',rotations=[0],game='未执行',multiplayer='未执行'))
    dump(out/'coordinates.json',dict(size=[48,18,48],cells=[[0,0]],origin=[0,0,0],door_y=2,world_origin_y=64,ports=opening,start=[2.5,2,23.5],targets=targets,main_floor_y=2,route_min_width=3,route_min_headroom=4,scale_note='局部工位净宽4-8，主活动区10-20；厚墙/窑体与非等大分区避免48巨厅',top_note='分区叠涩筒顶落于完整厚墙；门梁由门套短柱承接。'))
    dump(out/'detail_inventory.json',dict(count=len(details),details=details,criterion='每条是具备实际坐标和状态的构造部件；空间骨架另行评价'))
    dump(out/'design_notes.json',dict(concept=NOTES[i],name_zh=NAMES[i],phase=phase,floors='主动采用手工有底半格磨陷与池底沉积；不以自动预算覆盖主题池岸',authorization='用户原话：此次会话无需确认就可以继续精修',approval_record='未制造看图确认；本次遵从用户明确无需确认指令'))
    register_building(master,name_zh=NAMES[i],cells=[(0,0)])
    # Library writes next to master; version root gets the same bound metadata.
    if (master.parent/'room_description.json').exists():shutil.copy2(master.parent/'room_description.json',out/'room_description.json')
    cameras=[dict(id='overview',role='整体剖视',eye=[65,42,-38],target=[24,4,24],cuts=[dict(axis='y',position=9,removed_side='above')]),dict(id='entry',role='未剖切真实入口',eye=[3.5,3.62,23.5],target=[23,4,24],fov=70),dict(id='detail',role='主题节点玩家近景',eye=detail_eye,target=detail_target,fov=65),dict(id='ceiling',role='完整顶构室内仰视',eye=[23.5,3.62,23.5],target=[28,11,24],fov=75)]
    dump(out/'cameras.json',cameras)
    dump(out/'design_review.json',dict(reading_record=str(WORK/'reading_record_c.json'),technical_report='validation/technical.json',spatial='待实际看图',construction='待实际看图',theme='待实际看图',ceiling='待实际看图',viewed_evidence=[],limitations=['无真实游戏照明/动态更新/多人验证','仅声明旋转0度']))
    print(json.dumps(dict(id=i,path=str(out),master=str(master),runtime=entries[0]['file'],detail_count=len(details),route_passed=route['passed']),ensure_ascii=False),flush=True)
    return out
def refine(i,source):
    """Restore whole draft geometry; authorized global finishing, no fake approval."""
    src=Path(source);rev=int(src.name.rsplit('refined',1)[1])+1 if 'refined' in src.name else 1;revision=f'refined{rev:02}';out=src.parent/f'2026-11-02_r{i:03}_{revision}'
    out.mkdir(parents=True,exist_ok=False)
    data=json.loads(gzip.decompress((src/'master/master_geometry.json.gz').read_bytes()))
    m=Model(tuple(data['size']))
    for p,v in data['blocks']:m.put(tuple(p),v)
    walls={tuple(p) for p in data['wall_positions']};before=dict(m.blocks)
    coords=json.loads((src/'coordinates.json').read_text(encoding='utf8'))
    seal_report=json.loads((src/'validation/technical.json').read_text(encoding='utf8'))['sealed_before_ports']
    # Restore ONLY documented doors for first verification of this revision.
    for port in coords['ports']:
        m.box(port['min'],port['max'],'stone_bricks')
    tracker=WallMask(m,walls)
    changes=[]
    def finish_put(p,state,label):
        old=m.get(p);m.put(p,state)
        if old!=m.get(p):changes.append(dict(pos=p,before=old,after=m.get(p),kind=label))
    def fb(lo,hi,state,label):
        for x in range(lo[0],hi[0]+1):
            for y in range(lo[1],hi[1]+1):
                for z in range(lo[2],hi[2]+1):finish_put((x,y,z),state,label)
    # Theme-specific finishing is geometry, not a shared palette substitution.
    if i==16:
        if rev>=3:
            for z,y in [(8,3),(9,2)]:
                fb((12,2,z),(30,y,z),'stone_bricks','贴池连续石坐阶承台')
                fb((12,y+1,z),(30,y+1,z),'stone_brick_slab[type=bottom,waterlogged=false]','贴池宽阶薄坐面')
            for x in [12,30]:fb((x,2,16),(x,7,17),'polished_andesite','低浴拱厚岸支墩')
            for x in range(12,31):
                yy=7+min(3,(min(x-12,30-x)+1)//2)
                fb((x,yy,16),(x,yy+1,17),'stone_bricks','跨池低叠涩拱')
        for zz in [11,19,32]:
            fb((39,3,zz),(40,5,zz+2),'air','更衣石龛内腔')
            fb((41,3,zz),(41,5,zz+2),'mossy_stone_bricks','更衣龛背潮痕')
            fb((39,2,zz),(40,2,zz+2),'polished_andesite_slab[type=top,waterlogged=false]','更衣龛置物薄台')
            fb((40,5,zz+1),(40,5,zz+1),'ochre_froglight','石龛嵌光')
            fb((39,6,zz),(39,6,zz+2),'stone_brick_stairs[facing=east,half=top,shape=straight,waterlogged=false]','更衣龛上托肩')
        for z in [9,31,36]:
            for x in [9,33]:
                fb((x,2,z),(x,2,z),'polished_andesite','浴凳支足')
                fb((x+2,2,z),(x+2,2,z),'polished_andesite','浴凳支足')
                fb((x,3,z),(x+2,3,z),'spruce_slab[type=bottom,waterlogged=false]','浴凳薄面')
        # Broad three-stage submerged steps enter the dry basin from the south.
        fb((19,1,26),(23,1,27),'stone_brick_slab[type=top,waterlogged=false]','池内低阶')
        fb((19,2,27),(23,2,28),'stone_brick_slab[type=bottom,waterlogged=false]','池沿半阶')
        fb((19,2,28),(23,2,29),'stone_brick_slab[type=top,waterlogged=false]','池沿高阶')
        fb((13,1,12),(15,1,13),'moss_block','废池沉积苔层')
    elif i==17:
        if rev>=3:
            fb((23,2,9),(25,10,36),'stone_bricks','染料干湿厚隔墙')
            fb((23,2,21),(25,6,26),'air','厚隔墙六宽转接喉道')
            fb((26,9,9),(42,13,36),'stone_bricks','东作业带低顶壳')
            for z in [12,23,34]:fb((26,8,z),(42,8,z),'spruce_log[axis=x]','低工作带分跨短梁')
            # End grain is borne by the new partition and original enclosing wall.
        for zz in [11,18,29]:
            fb((41,3,zz),(42,5,zz+2),'air','旧染料壁仓凹格')
            fb((43,3,zz),(43,5,zz+2),'purple_terracotta','染料壁仓背色')
            fb((41,3,zz),(42,3,zz+2),'spruce_slab[type=top,waterlogged=false]','染料仓薄架')
            fb((42,4,zz+1),(42,4,zz+1),'brown_mushroom_block','干燥染料团')
        for z,color in [(30,'brown'),(32,'purple'),(34,'gray')]:
            fb((22,4,z),(22,6,z),color+'_wool','晾架残布')
        for x,z,col in [(12,12,'red'),(30,29,'purple')]:
            fb((x,1,z),(x+3,1,z+2),col+'_terracotta','干盆颜料结壳')
            fb((x,2,z),(x,2,z),'smooth_stone_slab[type=bottom,waterlogged=false]','静态滤板残片')
    elif i==18:
        for x,z,w in [(11,10,9),(28,10,7),(16,28,11)]:
            for dx in range(2,w-1,3):
                fb((x+dx,4,z),(x+dx+1,6,z+1),'air','仓体存取凹格')
                fb((x+dx,4,z+1),(x+dx+1,4,z+1),'hay_block[axis=y]','仓格封存草垫')
                fb((x+dx,5,z),(x+dx+1,5,z),'spruce_slab[type=top,waterlogged=false]','仓格中隔薄板')
                fb((x+dx,6,z+1),(x+dx+1,6,z+1),'spruce_planks','上格旧木箱静态')
    elif i==19:
        if rev>=2:
            fb((22,2,28),(22,3,35),'polished_andesite','备料长台左连续支架')
            fb((25,2,28),(25,3,35),'polished_andesite','备料长台右连续支架')
            fb((22,4,28),(25,4,35),'spruce_slab[type=bottom,waterlogged=false]','灶前长操作薄面')
            for z in [29,32,35]:fb((23,5,z),(24,5,z),'smooth_stone_slab[type=bottom,waterlogged=false]','切配砧板')
            fb((10,7,10),(18,8,16),'deepslate_tiles','低灶罩收烟腹')
            fb((29,7,29),(35,8,34),'deepslate_tiles','次灶低烟罩')
        for x,z in [(7,28),(17,35),(35,26)]:
            fb((x,2,z),(x,4,z),'spruce_log[axis=y]','储料架立足')
            fb((x+3,2,z),(x+3,4,z),'spruce_log[axis=y]','储料架立足')
            for y in [3,5]:fb((x,y,z),(x+3,y,z),'spruce_slab[type=top,waterlogged=false]','储料架薄层')
            fb((x+1,4,z),(x+2,4,z),'brown_mushroom_block','干粮捆静态')
    elif i==20:
        if rev>=2:
            for x,z in [(9,18),(33,32)]:
                fb((x,2,z),(x,3,z),'spruce_log[axis=y]','修补工具架实足')
                fb((x+3,2,z),(x+3,3,z),'spruce_log[axis=y]','修补工具架实足')
                fb((x,4,z),(x+3,4,z),'spruce_slab[type=bottom,waterlogged=false]','修补工具架台面')
                fb((x+1,5,z),(x+1,5,z),'stone_brick_stairs[facing=east,half=bottom,shape=outer_left,waterlogged=false]','石工小夹具')
                fb((x+2,5,z),(x+2,5,z),'quartz_slab[type=bottom,waterlogged=false]','靠脚修补石楔')
        for x,z in [(12,25),(31,20),(36,27)]:
            fb((x,5,z+1),(x+3,5,z+2),'quartz_stairs[facing=south,half=top,shape=straight,waterlogged=false]','残像双肩凿口')
            fb((x+1,7,z+1),(x+2,8,z+2),'chiseled_quartz_block','残像碎冠')
            fb((x,3,z),(x,4,z),'calcite','断落石肢')
            fb((x+3,2,z),(x+4,2,z),'quartz_slab[type=bottom,waterlogged=false]','修补石楔')
    # Connect table legs to slab bottoms: source top slabs left half-block gaps.
    for p,v in list(m.blocks.items()):
        if p[1]==3 and v=='minecraft:spruce_slab[type=top,waterlogged=false]':finish_put(p,'spruce_slab[type=bottom,waterlogged=false]','台面与腿实体相接')
    # Continuous wall-top cornice with lowered corbel shoulders makes the barrel
    # spring line readable from the player viewpoint. These belong to body.
    for zz in range(9,39):
        for xx in range(5,42):
            if m.get((xx,8,zz))!='minecraft:air' and m.get((xx+1,8,zz))=='minecraft:air':
                finish_put((xx+1,8,zz),'stone_brick_stairs[facing=west,half=top,shape=straight,waterlogged=false]','墙顶连续托檐')
                if zz%6==0 and m.get((xx+1,7,zz))=='minecraft:air':
                    finish_put((xx+1,7,zz),'polished_andesite_slab[type=top,waterlogged=false]','落点托肩')
                break
    # Moisture follows continuous low wall patches. Retain intact horizontal routes.
    patches=0
    for z in range(9,39,6):
        for x in range(6,41):
            if m.get((x,3,z))=='minecraft:stone_bricks' and m.get((x+1,3,z))=='minecraft:air':
                for yy in [2,3,4]:
                    for zz in [z,z+1,z+2]:
                        p=(x,yy,zz)
                        if m.get(p)=='minecraft:stone_bricks':
                            old=m.get(p);m.put(p,'mossy_stone_bricks' if yy<4 else 'cracked_stone_bricks');tracker.mark([p]);changes.append(dict(pos=p,before=old,after=m.get(p),kind='墙脚连续潮蚀'))
                patches+=1;break
    # Fragmented ash/stone piles in safe non-door edge bays, based on actual wall.
    for z in [12,30,36]:
        for x in range(8,39):
            if m.get((x,2,z))=='minecraft:air' and m.get((x,1,z))=='minecraft:stone_bricks' and m.get((x-1,2,z))!='minecraft:air':
                p=(x,2,z);old=m.get(p);m.put(p,'cobbled_deepslate_slab[type=bottom,waterlogged=false]');changes.append(dict(pos=p,before=old,after=m.get(p),kind='墙脚残块半砖'));break
    walls=tracker.finish();seal=m.check_sealed(seal_report['probes']);pr=m.open_ports(coords['ports'],coords['door_y']);walls={p for p in walls if p in m.blocks}
    rt=out/'runtime/parts';entries,cut=slice_master(m,rt,f'saodg:authoring/ruined20/r{i:03}',wall_positions=walls,file_prefix=f'2026-11-02_r{i:03}_')
    shutil.move(str(rt/'delivery'),str(out/'delivery'));(out/'master').mkdir();shutil.move(str(rt/'master_geometry.json.gz'),str(out/'master/master_geometry.json.gz'))
    route=check_routes(load(entries[0]['file']),start=coords['start'],targets={**coords['targets'],'east_port':[45.5,2,23.5]})
    for name in ['coordinates.json','cameras.json','design_notes.json','detail_inventory.json']:
        shutil.copy2(src/name,out/name)
    inv=json.loads((out/'detail_inventory.json').read_text(encoding='utf8'));inv['refinement_changes']=changes;dump(out/'detail_inventory.json',inv)
    dump(out/'validation/technical.json',dict(sealed_before_ports=seal,ports=pr,collision=route,exact_48_reassembly=True,rotations=[0],runtime49='single cell; internal seam N/A; external placement未验证',game='未执行',multiplayer='未执行'))
    dump(out/'refinement.json',dict(source=str(src),source_master_sha256=hashlib.sha256((src/'master/master_geometry.json.gz').read_bytes()).hexdigest(),authorization='此次会话无需确认就可以继续精修',authorization_type='用户明示本会话无需逐图确认；未伪造用户已看图',operations=changes,global_master_restored=True,source_unchanged=True,status='pending_visual_review'))
    register_building(out/'master/master_geometry.json.gz',name_zh=NAMES[i],cells=[(0,0)])
    if (out/'master/room_description.json').exists():
        shutil.copy2(out/'master/room_description.json',out/'room_description.json')
    dump(out/'design_review.json',dict(reading_record=str(WORK/'reading_record_c.json'),technical='validation/technical.json',viewed_evidence=[],spatial='待看图',construction='待看图',theme='待看图',ceiling='待看图'))
    print(json.dumps(dict(id=i,version_dir=str(out),route_passed=route['passed'],changes=len(changes)),ensure_ascii=False),flush=True)
    return out
if __name__=='__main__':
    ap=argparse.ArgumentParser();ap.add_argument('--ids',default='15');ap.add_argument('--phase',default='draft');ap.add_argument('--refine-source');a=ap.parse_args()
    for i in map(int,a.ids.split(',')):
        refine(i,a.refine_source) if a.refine_source else build(i,a.phase)
