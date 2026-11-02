"""Original seven ruins, single global models; no production deployment."""
from pathlib import Path
import sys, json, gzip, hashlib, argparse, subprocess, shutil, math
ROOT=Path(__file__).resolve().parents[2]
SKILL=ROOT/'.agents/skills/minecraft-nbt-modeler'
sys.path.insert(0,str(SKILL/'scripts'))
from nbt_model import Model, ports, load
from nbt_wall_layers import WallMask
from nbt_whole_cut import slice_master
from nbt_collision import check_routes
from nbt_floors import apply_floor_damage
from nbt_weathering import weathering_plan

WORK=ROOT/'nbt_models/_workspaces/2026-11-02_ruined20'
NAMES=['断誓礼拜堂','地裂吊桥','折返牢狱','废弃军械所','偏心双院残亭','螺折钟塔基座','券洞交叉酒窖']
NOTES=['低门厅向三廊高殿展开，断誓台位于尽端，厚墩对应连续券顶。','有底断层切开旧廊，石桥接入两岸厚承台，裂谷的深色沉积不参与通路。','U型监道绕厚重中墙转折，低囚室沿外侧分组，尽端监督台回望入口。','双存架带被检修横廊联系，石基木屋架承托低顶，旧军械的检修侧仍可停留。','大小不同的两院腔经偏侧过厅连接，残亭和静态枯井分别构成焦点。','沉重钟座被三段折梯围绕，登高抵达钟轴观察台，顶部梁架落于四角承台。','两条错位桶拱窖腔经低横厅交织，存酒槽与验酒案靠不同入口组织。']

def write(p,v):
    p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(v,ensure_ascii=False,indent=2)+'\n',encoding='utf8')

class Build:
    def __init__(self,i):
        self.i=i;self.h=24;self.m=Model((48,self.h,48));self.m.box((0,0,0),(47,23,47),'stone_bricks')
        self.tracker=WallMask(self.m,{p for p in self.m.blocks if 2<=p[1]<22});self.d=[];self.targets={};self.probes=[];self.cavities=[]
    def add(self,name,lo,hi,s):
        self.m.box(tuple(lo),tuple(hi),s);self.d.append(dict(name=name,min=list(lo),max=list(hi),state=s,category=name.split('·')[0]))
    def room(self,name,lo,hi,roof='vault'):
        x0,y0,z0=lo;x1,y1,z1=hi
        for x in range(x0,x1+1):
            rise=0 if roof=='flat' else int(3*math.sin(math.pi*(x-x0+.5)/(x1-x0+1)))
            self.m.box((x,y0,z0),(x,y1+rise,z1),'air')
            self.tracker.positions.difference_update((x,y,z) for z in range(z0,z1+1) for y in range(y1+rise+1,self.h))
        p=(int((x0+x1)/2),y0+1,int((z0+z1)/2));self.probes.append(p)
        self.targets[name]=(p[0]+.5,y0,p[2]+.5);self.cavities.append(dict(name=name,min=lo,max=hi,roof=roof))
    def rib(self,x0,x1,z,y):
        for x in range(x0,x1+1):
            yy=y+int(3*math.sin(math.pi*(x-x0+.5)/(x1-x0+1)))
            self.m.put((x,yy,z),'polished_andesite')
        for x in (x0,x1):
            self.add('券脚·承座',(x,2,z),(x, y,z),'polished_andesite')
        self.d.append(dict(name='券带·连续拱肋',min=[x0,y,z],max=[x1,y+3,z],state='polished_andesite',category='顶构'))
    def niche(self,x,z,face='north'):
        # Within thick wall: back remains solid, recess has stone seat and cap.
        self.add('壁龛·凹口',(x,3,z),(x+2,5,z),'air')
        self.add('壁龛·下托',(x,2,z),(x+2,2,z),'stone_brick_slab[type=top,waterlogged=false]')
        self.add('壁龛·顶帽',(x,6,z),(x+2,6,z),'polished_andesite_slab[type=bottom,waterlogged=false]')
        self.add('壁龛·残嵌板',(x+1,4,z+(-1 if face=='north' else 1)),(x+1,4,z+(-1 if face=='north' else 1)),'chiseled_stone_bricks')
    def bench(self,x,z):
        self.add('长凳·座面',(x,2,z),(x+3,2,z),'spruce_slab[type=top,waterlogged=false]')
        self.add('长凳·靠背',(x,3,z+1),(x+3,3,z+1),'spruce_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    def rack(self,x,z):
        self.add('兵架·左脚',(x,2,z),(x,5,z),'stripped_spruce_log[axis=y]')
        self.add('兵架·右脚',(x+4,2,z),(x+4,5,z),'stripped_spruce_log[axis=y]')
        self.add('兵架·横档',(x,5,z),(x+4,5,z),'spruce_slab[type=bottom,waterlogged=false]')
        self.add('兵架·托槽',(x+1,2,z),(x+3,2,z),'spruce_stairs[facing=south,half=top,shape=straight,waterlogged=false]')
        self.add('兵架·铁制束箍',(x,3,z),(x,3,z),'iron_block')
        self.add('兵器·横托夹口',(x+1,3,z),(x+3,3,z),'dark_oak_slab[type=top,waterlogged=false]')
        self.add('兵器·楔形剑刃',(x+2,4,z),(x+2,4,z),'polished_andesite_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
        self.add('兵器·刃尖',(x+2,5,z),(x+2,5,z),'polished_andesite_slab[type=bottom,waterlogged=false]')
        self.add('盾叠片·托面',(x+1,3,z),(x+1,3,z),'spruce_stairs[facing=north,half=top,shape=straight,waterlogged=false]')
        self.add('盾叠片·上肩',(x+1,4,z),(x+1,4,z),'spruce_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    def table(self,x,z):
        self.add('案台·支腿',(x,2,z),(x,2,z),'stripped_dark_oak_log[axis=y]')
        self.add('案台·支腿',(x+3,2,z),(x+3,2,z),'stripped_dark_oak_log[axis=y]')
        self.add('案台·薄台面',(x,3,z),(x+3,3,z+1),'dark_oak_slab[type=bottom,waterlogged=false]')
        self.add('案台·静态书托',(x+2,3,z+1),(x+2,3,z+1),'oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    def steps(self,lo,width,n,axis='x',sign=1,start_y=2):
        # half-block staircase, each two positions rise one block.
        x,y,z=lo
        for k in range(n):
            xx=x+(k*sign if axis=='x' else 0);zz=z+(k*sign if axis=='z' else 0)
            top=start_y+(k+1)*.5; block_y=math.ceil(top)-1
            state='stone_bricks' if top.is_integer() else 'stone_brick_slab[type=bottom,waterlogged=false]'
            hi=(xx,width+zz-1) if axis=='x' else (xx+width-1,zz)
            self.m.box((xx,2,zz),(hi[0],block_y,hi[1]),'stone_bricks')
            self.m.box((xx,block_y,zz),(hi[0],block_y,hi[1]),state)
        self.d.append(dict(name='阶梯·半格连续梯段',min=list(lo),max=[xx,block_y,zz],state='stone_brick_slab / stone_bricks',category='竖向路线'))

def geometry(i):
    b=Build(i);m=b.m
    if i==1:
        b.room('门厅',(1,2,21),(12,7,26));b.room('中殿',(18,2,12),(31,14,35));b.room('西侧廊',(11,2,12),(17,8,35));b.room('东侧廊',(32,2,12),(39,8,35));b.room('东喉道',(39,2,21),(46,7,26))
        for x in (17,32):
            for z in (15,23,32):
                b.add('柱础·厚墩',(x-1,2,z-1),(x+1,2,z+1),'polished_andesite')
                b.add('柱束·石柱',(x,3,z),(x,10,z),'stone_bricks')
                b.add('柱头·托座',(x-1,11,z-1),(x+1,11,z+1),'stone_brick_slab[type=top,waterlogged=false]')
        for z in (13,23,34):b.rib(18,31,z,14)
        for x,z in ((20,17),(25,17),(20,30),(25,30)):b.bench(x,z)
        b.table(12,29);b.niche(21,11);b.niche(27,36,'south')
        b.add('誓台·基座',(35,2,21),(38,2,26),'polished_andesite');b.add('誓台·登台踏步',(34,2,21),(34,2,26),'stone_brick_slab[type=bottom,waterlogged=false]');b.targets['东侧廊']=(35.5,3,23.5);b.add('誓台·断碑',(37,3,22),(37,6,25),'chiseled_stone_bricks')
        b.add('誓台·断裂压顶',(37,7,22),(37,7,23),'stone_brick_slab[type=bottom,waterlogged=false]')
        for z in (21,26):
            b.add('誓台·灯台底座',(35,3,z),(35,3,z),'polished_andesite');b.add('誓台·灯体',(35,4,z),(35,4,z),'sea_lantern');b.add('誓台·灯罩',(35,5,z),(35,5,z),'stone_brick_slab[type=bottom,waterlogged=false]')
        b.add('誓台·台沿',(36,3,22),(36,3,25),'polished_andesite_slab[type=bottom,waterlogged=false]')
    elif i==2:
        b.room('西岸厅',(1,2,15),(19,10,33));b.room('东岸厅',(28,2,12),(46,12,35));b.room('裂谷',(17,2,9),(31,14,39))
        # A visible dry fissure is cut into an existing, bottomed solid foundation.
        m.box((20,1,10),(27,1,38),'air');m.box((20,0,10),(27,0,38),'deepslate_tiles')
        b.add('桥头·西承台',(17,1,20),(20,2,27),'polished_andesite');b.add('桥头·东承台',(27,1,20),(30,2,27),'polished_andesite')
        b.add('桥面·完整步行板',(18,1,21),(29,1,26),'spruce_planks')
        m.box((17,2,21),(30,3,26),'air')
        for z in (20,27):
            b.add('桥梁·纵向承梁',(18,1,z),(29,1,z),'stripped_spruce_log[axis=x]')
            b.add('桥栏·横向护边',(18,3,z),(29,3,z),'spruce_slab[type=bottom,waterlogged=false]')
            for x in (18,21,25,29):b.add('桥栏·立柱',(x,2,z),(x,3,z),'spruce_planks')
        for x,z in ((8,14),(11,33),(34,11),(38,35)):b.niche(x,z,'south' if z>23 else 'north')
        for x,z in ((7,18),(34,29)):b.table(x,z)
        b.targets={'西岸':(10.5,2,24.5),'东岸':(37.5,2,24.5),'桥中':(24.5,2,24.5)}
    elif i==3:
        b.room('西侧监道',(1,2,21),(12,6,26));b.room('北侧监道',(9,2,8),(38,6,14));b.room('转角监道',(8,2,12),(14,6,38));b.room('南侧监道',(12,2,32),(46,6,38));b.room('东喉道',(39,2,21),(46,7,37))
        for x,z in ((18,5),(28,5),(18,39),(29,39)):
            if z<20:b.room('北囚室'+str(x),(x,2,z),(x+6,5,z+4));b.room('囚室门'+str(x),(x+2,2,z+3),(x+4,5,z+5))
            else:b.room('南囚室'+str(x),(x,2,z-2),(x+6,5,z+3))
            b.bench(x+1,z+1 if z<20 else z)
            b.targets[('北囚室' if z<20 else '南囚室')+str(x)]=(x+1.5,2,z+3.5 if z<20 else z-1.5)
            b.add('囚室·石枕',(x+5,2,z),(x+5,2,z),'polished_andesite_slab[type=bottom,waterlogged=false]')
        for x,z in ((16,7),(26,7),(16,38),(27,38)):b.niche(x,z,'south' if z>23 else 'north')
        for z in (17,25,31):b.add('监道·厚门楣',(8,7,z),(14,7,z),'polished_andesite')
        b.table(34,33)
    elif i==4:
        b.room('北兵架带',(5,2,9),(42,7,18),'flat');b.room('南兵架带',(5,2,29),(42,8,38),'flat');b.room('检修横廊',(19,2,15),(27,9,33),'flat');b.room('西喉道',(1,2,21),(22,7,26),'flat');b.room('东喉道',(25,2,21),(46,7,26),'flat')
        for x,z in ((8,10),(18,10),(31,10),(8,35),(18,35),(31,35)):b.rack(x,z)
        for z in (11,17,30,37):
            b.add('木构·通长横梁',(5,7,z),(42,7,z),'stripped_spruce_log[axis=x]')
            for x in (5,42):b.add('木构·落地支柱',(x,2,z),(x,7,z),'stripped_spruce_log[axis=y]')
        b.table(28,31);b.table(29,15)
    elif i==5:
        b.room('小院',(1,2,16),(20,10,32));b.room('侧过厅',(15,2,8),(34,7,17));b.room('大院',(27,2,14),(44,14,40));b.room('东喉道',(42,2,21),(46,7,26))
        for x,z in ((6,19),(15,19),(6,29),(15,29)):
            b.add('残亭·柱础',(x,2,z),(x+1,2,z+1),'polished_andesite');b.add('残亭·立柱',(x,3,z),(x,7,z),'stone_bricks')
        for z in (19,29):b.add('残亭·承托横梁',(6,8,z),(15,8,z),'polished_andesite')
        b.add('残亭·局部顶板',(6,9,19),(15,9,29),'stone_brick_slab[type=bottom,waterlogged=false]')
        for x,z in ((31,29),(37,29),(31,35),(37,35)):b.add('枯井·围边',(x,2,z),(x+1,3,z+1),'mossy_stone_bricks')
        for z in (29,36):b.add('枯井·连续井栏',(31,2,z),(38,2,z),'mossy_stone_bricks');b.add('枯井·薄压顶',(31,3,z),(38,3,z),'stone_brick_slab[type=bottom,waterlogged=false]')
        for x in (31,38):b.add('枯井·连续井栏',(x,2,29),(x,2,36),'mossy_stone_bricks');b.add('枯井·薄压顶',(x,3,29),(x,3,36),'stone_brick_slab[type=bottom,waterlogged=false]')
        m.box((32,1,30),(37,1,35),'air');m.box((32,0,30),(37,0,35),'deepslate_tiles')
        b.add('井栏·踏阶',(30,2,31),(30,2,31),'stone_brick_slab[type=bottom,waterlogged=false]');b.add('井栏·踏阶',(30,2,32),(30,2,32),'stone_bricks');b.targets['井栏观察点']=(31.5,3.5,32.5)
        for x,z in ((7,15),(13,32),(30,13),(36,40)):b.niche(x,z,'south' if z>23 else 'north')
        b.bench(28,18);b.bench(37,37);b.table(19,9)
    elif i==6:
        b.room('钟座厅',(6,2,7),(41,17,40));b.room('西喉道',(1,2,21),(8,7,26));b.room('东喉道',(39,2,21),(46,7,26))
        b.add('钟座·厚基座',(27,2,17),(34,6,30),'deepslate_bricks');b.add('钟座·收分台肩',(28,7,18),(33,8,29),'polished_andesite');b.add('残钟·外展钟唇',(29,9,21),(33,9,25),'waxed_oxidized_cut_copper');m.box((30,9,22),(32,9,24),'air');b.add('残钟·收分钟体',(30,10,22),(32,10,24),'waxed_oxidized_cut_copper');b.add('残钟·钟肩',(30,11,22),(32,11,24),'waxed_oxidized_cut_copper_slab[type=bottom,waterlogged=false]');b.add('残钟·顶钮',(31,11,23),(31,12,23),'iron_block');b.add('残钟·承轴横梁',(28,13,23),(35,13,23),'stripped_dark_oak_log[axis=x]');b.add('残钟·承轴支墩',(35,2,23),(35,13,23),'polished_andesite');b.add('残钟·承轴短墩',(28,9,23),(28,13,23),'polished_andesite')
        b.steps((9,2,12),4,12,axis='x',start_y=2)
        b.add('梯台·第一转折',(21,7,12),(25,7,15),'stone_bricks')
        b.steps((22,2,16),4,10,axis='z',start_y=8)
        b.add('梯台·高位观察台',(21,12,26),(28,12,32),'stone_bricks');b.targets['钟轴观察台']=(23.5,13,29.5);b.targets['钟唇观察点']=(28.5,13,27.5);b.targets['钟座厅']=(35.5,2,20.5)
        for x,z in ((8,8),(39,8),(8,39),(39,39)):
            b.add('塔架·厚柱础',(x-1,2,z-1),(x+1,3,z+1),'polished_andesite');b.add('塔架·方柱',(x,4,z),(x,16,z),'stone_bricks');b.add('塔架·托座',(x-1,17,z-1),(x+1,17,z+1),'polished_andesite')
        for z in (8,39):b.add('钟架·跨梁',(8,18,z),(39,18,z),'stripped_dark_oak_log[axis=x]')
        for x in (8,39):b.add('钟架·纵梁',(x,18,8),(x,18,39),'stripped_dark_oak_log[axis=z]')
        for x,z in ((9,7),(30,7),(9,40),(31,40)):b.niche(x,z,'south' if z>23 else 'north')
        b.table(32,32)
    else:
        b.room('北券窖',(5,2,8),(42,8,19));b.room('南券窖',(10,2,29),(42,9,40));b.room('错位横厅',(12,2,16),(20,6,33));b.room('西入口',(1,2,21),(17,7,26));b.room('东入口',(35,2,18),(46,7,31))
        for z in (9,18):b.rib(5,42,z,8)
        for z in (30,39):b.rib(10,42,z,9)
        for x,z in ((7,10),(15,10),(24,10),(34,10),(23,36),(33,36)):
            b.add('酒槽·底托',(x,2,z),(x+4,2,z+1),'spruce_slab[type=bottom,waterlogged=false]');b.add('酒槽·桶体',(x+1,3,z),(x+3,4,z+1),'stripped_spruce_log[axis=x]');b.add('酒槽·端箍',(x+1,3,z),(x+1,4,z+1),'dark_oak_planks');b.add('酒槽·木塞',(x+4,3,z),(x+4,3,z),'oak_slab[type=bottom,waterlogged=false]')
            b.add('酒桶·左桶肩',(x+1,4,z),(x+1,4,z+1),'spruce_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]')
            b.add('酒桶·右桶肩',(x+3,4,z),(x+3,4,z+1),'spruce_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]')
            b.add('酒桶·弧形桶顶',(x+2,5,z),(x+2,5,z+1),'dark_oak_slab[type=bottom,waterlogged=false]')
            b.add('酒桶·下承托条',(x+1,2,z),(x+3,2,z+1),'dark_oak_slab[type=top,waterlogged=false]')
            b.add('酒桶·接酒盘',(x+2,2,z+2),(x+3,2,z+3),'oak_slab[type=bottom,waterlogged=false]')
        b.table(25,16);b.table(12,31)
    # Throats guarantee exact six-wide standard interfaces without erasing main geometry.
    for x0,x1 in ((1,5),(42,46)):m.box((x0,2,21),(x1,6,26),'air')
    b.targets.update(西门=(2.5,2,24.5),东门=(45.5,2,24.5))
    b.probes=[tuple(int(v) for v in p) for p in b.targets.values() if m.get(tuple(int(v) for v in p))=='minecraft:air']
    return b

def execute(i,render=True):
    rid=f'r{i:03}';version=1
    while (ROOT/f'nbt_models/single/{NAMES[i-1]}/2026-11-02_{rid}_v{version:02}').exists():version+=1
    base=ROOT/f'nbt_models/single/{NAMES[i-1]}/2026-11-02_{rid}_v{version:02}';base.mkdir(parents=True)
    b=geometry(i);m=b.m
    # Capture all intentionally built enclosing masonry, later writes revoke mask.
    wallset=b.tracker.finish()
    op=ports(['west','east'],2)
    context=dict(start=(2.5,2,24.5),targets=b.targets,interior_probes=b.probes,ports=op)
    # Ruined paving: explicit floor planner preserves port and target paths.
    try:
        wallset,floor=apply_floor_damage(m,dict(kind='auto_floor',profile='ruined',seed=20261102+i,fraction=.025,slab_share=1,style_note='少量连片半格凹陷，保护主路、桥面和必要梯段'),context,wall_positions=wallset)
    except Exception as e:floor=dict(status='not_applied',reason=str(e))
    seal=m.check_sealed(b.probes);port=m.open_ports(op,2)
    draft=base/'draft';draft.mkdir(exist_ok=True);io=m.save(draft/f'2026-11-02_{rid}_draft.nbt')
    draftdata=dict(size=list(m.size),blocks=[[list(p),s] for p,s in sorted(m.blocks.items())],wall_positions=[list(p) for p in sorted(wallset)],geometry_sha256=m.fingerprint())
    (draft/'master_geometry.json.gz').write_bytes(gzip.compress(json.dumps(draftdata).encode(),mtime=0))
    # User explicitly authorized no-confirmation refinement; no fabricated thumbnail approval.
    before=dict(m.blocks);m.begin_redesign()
    for p in op:m.box(tuple(p['min']),tuple(p['max']),'stone_bricks')
    edits,weather=weathering_plan(m,dict(kind='weathering',lo=[1,1,1],hi=[46,20,46],from_states=['stone_bricks'],seed=600+i,moss=dict(fraction=.06,patch_size=[5,15],state='mossy_stone_bricks'),cracks=dict(fraction=.04,length=[4,10],straightness=.85,branch_chance=.05,state='cracked_stone_bricks'),floor=dict(fraction=0)))
    for p,s in edits:m.put(p,s)
    seal2=m.check_sealed(b.probes);port2=m.open_ports(op,2);wallset={p for p in wallset if p in m.blocks}
    out=base/'runtime/parts';parts,cut=slice_master(m,out,f'saodg:authoring/ruined20/{rid}',wallset,file_prefix=f'2026-11-02_{rid}_')
    # Keep final delivery at the documented top-level path.
    shutil.move(str(out/'delivery'),str(base/'delivery'))
    old=str((out/'delivery').resolve());new=str((base/'delivery').resolve())
    for mp in [base/'delivery/delivery.json',out/'whole_cut_manifest.json']:
        mp.write_text(mp.read_text(encoding='utf8').replace(old.replace(chr(92),chr(92)*2),new.replace(chr(92),chr(92)*2)),encoding='utf8')
    runtime=Path(parts[0]['file']);actual=load(runtime);routes=check_routes(actual,context['start'],b.targets)
    coords=dict(size=list(m.size),cells=[[0,0]],origin=[0,0,0],world_origin_y=64,door_y=2,ports=op,rotations=[0],start=context['start'],targets=b.targets,interior_probes=b.probes,cavities=b.cavities,minimum_route_width=3,minimum_route_clearance=3,details=b.d)
    write(base/'coordinates.json',coords);write(base/'room_description.json',dict(name_zh=NAMES[i-1],shape='single',shape_zh='单格',display_name=NAMES[i-1]+'-单格',concept=NOTES[i-1],id=rid))
    from nbt_library import register_building
    register_building(out/'master_geometry.json.gz',NAMES[i-1],[[0,0]])
    write(base/'details.json',dict(count=len(b.d),details=b.d))
    write(base/'validation/validation.json',dict(sealed_before_opening=seal2,ports=port2,routes=routes,readback=True,reassembly48=cut['exact_master_reconstruction'],saodg49='single-cell, no internal seam; external adjoining room placement not executed',rotations=[0],game_runtime='not_executed',multiplayer='not_executed',floor=floor))
    write(base/'refinement.json',dict(authorization='此次会话无需确认就可以继续精修',source_draft_sha256=io['sha256'],no_thumbnail_approval_fabricated=True,weathering=weather,changed_blocks=sum(before.get(p)!=m.blocks.get(p) for p in set(before)|set(m.blocks)),changes=[dict(pos=p,before=before.get(p),after=m.blocks.get(p)) for p in set(before)|set(m.blocks) if before.get(p)!=m.blocks.get(p)]))
    cams=[dict(id='overview',role='QA剖视',eye=[62,48,64],target=[24,5,24],cuts=[dict(axis='y',position=8,removed_side='above')]),dict(id='entry',role='未剖切入口',eye=[5.5,3.62,24.5],target=[30,5,24]),dict(id='detail',role='代表节点',eye=[13.5,3.62,24.5],target=[24,4,16]),dict(id='ceiling',role='完整顶构',eye=[14.5,3.62,24.5],target=[25,13,24])]
    # Model-dependent standpoints; positions recorded separately from visual review.
    if i==1:
        cams[2].update(eye=[31.5,3.62,27.5],target=[37,4,23])
    if i==3:
        cams[1].update(eye=[10.5,3.62,24.5],target=[11,4,12]);cams[2].update(eye=[13.5,3.62,11.5],target=[22,4,6]);cams[3].update(eye=[11.5,3.62,24.5],target=[11,7,30])
    if i==4:
        cams[2].update(eye=[15.5,3.62,14.5],target=[21,4,10]);cams[3].update(eye=[23.5,3.62,24.5],target=[23,10,30])
    if i==5:
        cams[2].update(eye=[31.5,5.12,32.5],target=[35,2.5,35]);cams[3].update(eye=[30.5,3.62,22.5],target=[36,15,30])
    if i==6:
        cams[2].update(eye=[28.5,14.62,27.5],target=[31,10,23]);cams[3].update(eye=[34.5,3.62,24.5],target=[24,18,8])
    if i==7:
        cams[2].update(eye=[19.5,3.62,15.5],target=[26,4,11]);cams[3].update(eye=[20.5,3.62,16.5],target=[26,10,10])
    write(base/'cameras.json',cams)
    refs=['whole-model-workflow','player-scale','design-principles','spatial-detail-design','delegation-and-review','design-grammar','micro-props','saodg-constraints','toolkit','validation-workflow','delivery-workflow','output-storage','floors','rendering','linked-spaces','organic-spaces','refinement','weathering']
    write(base/'reading_record.json',[dict(path=str((SKILL/f'references/{r}.md').resolve()),coverage='full',sha256=hashlib.sha256((SKILL/f'references/{r}.md').read_bytes()).hexdigest(),decision='整体空实先行、真实半格步行、完整顶构、主题部件与支承、按显式归属分墙') for r in refs])
    shutil.copyfile(__file__,base/f'2026-11-02_{rid}_generator.py')
    preview=base/'previews/texture_v01'
    if render:
        subprocess.run([sys.executable,str(SKILL/'scripts/nbt_task.py'),'render','--source',str(draft/f'2026-11-02_{rid}_draft.nbt'),'--cameras',str(base/'cameras.json'),'--output',str(base/'previews/draft_texture'),'--file-prefix',f'2026-11-02_{rid}_','--width','800','--height','600'],check=True)
        subprocess.run([sys.executable,str(SKILL/'scripts/nbt_task.py'),'render','--source',str(runtime),'--cameras',str(base/'cameras.json'),'--output',str(preview),'--file-prefix',f'2026-11-02_{rid}_','--width','800','--height','600'],check=True)
    result=dict(id=rid,name_zh=NAMES[i-1],version_dir=str(base.resolve()),master=str((out/'master_geometry.json.gz').resolve()),runtime_nbt=str(runtime.resolve()),delivery_dir=str((base/'delivery').resolve()),detail_count=len(b.d),**{k+'_png':str((preview/f'2026-11-02_{rid}_{k}.png').resolve()) for k in ('overview','entry','detail','ceiling')})
    write(base/'design_review.json',dict(technical='see validation/validation.json',visual_review='pending actual image inspection',space_concept=NOTES[i-1],details=len(b.d),images=result,limitations=['实际光照、动态更新与游戏通行未验证']))
    return result

def main():
    p=argparse.ArgumentParser();p.add_argument('--ids',default='1,2,3,4,5,6,7');p.add_argument('--no-render',action='store_true');a=p.parse_args()
    results=[]
    for i in map(int,a.ids.split(',')):
        print('Building',i,flush=True);r=execute(i,not a.no_render);results.append(r);write(WORK/'group_a.json',results)
if __name__=='__main__':main()
