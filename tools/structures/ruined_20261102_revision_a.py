"""Restore delivered complete masters, add causal ruin and human-use scenes."""
from pathlib import Path
import json,gzip,sys,hashlib,math,argparse,subprocess,shutil
ROOT=Path(__file__).resolve().parents[2];SKILL=ROOT/'.agents/skills/minecraft-nbt-modeler';sys.path.insert(0,str(SKILL/'scripts'))
from nbt_model import Model,load
from nbt_whole_cut import slice_master
from nbt_wall_layers import WallMask
from nbt_collision import check_routes,collision_cells
from nbt_library import register_building
from nbt_weathering import weathering_plan
WORK=ROOT/'nbt_models/_workspaces/2026-11-02_ruined20_revision'
def write(p,v):
 p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(v,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
def read(p):return json.loads(Path(p).read_text(encoding='utf8'))
def slab(s):return s+'_slab[type=bottom,waterlogged=false]'
def stair(s,f='north',h='bottom'):return s+f'_stairs[facing={f},half={h},shape=straight,waterlogged=false]'
class Revision:
 def __init__(self,source):
  self.source=source;self.src=Path(source['version_dir']);data=json.loads(gzip.decompress(Path(source['master']).read_bytes()));self.m=Model(data['size'])
  for p,s in data['blocks']:self.m.put(tuple(p),s)
  assert self.m.fingerprint()==data['geometry_sha256'];self.before=dict(self.m.blocks);self.mask=WallMask(self.m,data['wall_positions']);self.c=read(self.src/'coordinates.json');self.scenes=[];self.details=[];self.skipped=[]
  vr=read(self.src/'validation/validation.json')['routes'];self.protect=set()
  for t in vr['targets']:
   for x,y,z in t['path']:
    for xx in range(math.floor(x-.35),math.floor(x+.35)+1):
     for yy in range(math.floor(y)-1,math.ceil(y+1.8)):
      for zz in range(math.floor(z-.35),math.floor(z+.35)+1):self.protect.add((xx,yy,zz))
  for port in self.c['ports']:
   self.m.box(tuple(port['min']),tuple(port['max']),'stone_bricks')
 def put(self,p,s):
  p=tuple(p)
  if p in self.protect:self.skipped.append(p);return
  assert self.m.in_bounds(p) and all(1<=p[k]<=self.m.size[k]-2 for k in (0,2))
  assert not collision_cells('minecraft:'+s if not s.startswith('minecraft:') else s)[1],s
  self.m.put(p,s)
 def box(self,name,lo,hi,s):
  for x in range(lo[0],hi[0]+1):
   for y in range(lo[1],hi[1]+1):
    for z in range(lo[2],hi[2]+1):self.put((x,y,z),s)
  self.details.append(dict(name=name,min=lo,max=hi,state=s))
 def scene(self,name,x,z,kind):
  begin=len(self.details);y=2
  # Every scene has authored function and a distinct object assembly, no entities.
  if kind=='bench':
   self.box('翻倒长凳·斜侧座板',(x,y,z),(x+4,y,z),stair('spruce','south'))
   self.box('翻倒长凳·断腿',(x+1,y,z+1),(x+1,y,z+1),slab('spruce'))
   self.box('翻倒长凳·倒伏靠背',(x+1,y,z+2),(x+3,y,z+2),slab('dark_oak'))
   self.box('旁置布包',(x+4,y,z+2),(x+4,y,z+2),'brown_wool')
  elif kind=='prayer':
   self.box('临时跪垫底',(x,y,z),(x+2,y,z+1),slab('spruce'))
   self.box('破损帷布',(x,y+1,z),(x+1,y+1,z),'red_wool')
   self.box('祷告小台',(x+3,y,z),(x+4,y,z+1),stair('stone_brick','west'))
   self.box('残烛托盘',(x+3,y+1,z),(x+3,y+1,z),slab('polished_andesite'))
   self.box('残礼器',(x+4,y+1,z+1),(x+4,y+1,z+1),stair('quartz','east'))
  elif kind=='vessel':
   self.box('遗弃礼器盘',(x,y,z),(x+2,y,z+2),slab('polished_andesite'))
   self.box('破杯·残壁',(x,y+1,z),(x,y+1,z),slab('quartz'))
   self.box('破杯·碎底',(x+2,y,z+3),(x+2,y,z+3),slab('quartz'))
   self.box('收拾一半的礼布',(x+3,y,z),(x+3,y,z),'white_wool')
  elif kind=='repair':
   self.box('修补板堆·下托',(x,y,z),(x+4,y,z),slab('dark_oak'))
   self.box('修补板堆·交叠短板',(x+1,y,z+1),(x+3,y,z+1),slab('spruce'))
   self.box('检修架·一侧',(x,y,z+2),(x,y+3,z+2),'stripped_spruce_log[axis=y]')
   self.box('检修架·横级',(x+1,y+1,z+2),(x+3,y+1,z+2),slab('spruce'))
   self.box('搁置工具头',(x+4,y,z+2),(x+4,y,z+2),stair('polished_andesite','west'))
  elif kind=='slate':
   self.box('拆下碑片·薄背',(x,y,z),(x+2,y,z),slab('stone_brick'))
   self.box('拆下碑片·刻印残块',(x,y+1,z),(x,y+1,z),'chiseled_stone_bricks')
   self.box('搬运木托',(x,y,z+1),(x+3,y,z+1),slab('spruce'))
   self.box('撬杆与石楔',(x+3,y,z),(x+3,y,z),stair('polished_andesite','east'))
  elif kind=='bed':
   self.box('铺盖·木垫',(x,y,z),(x+2,y,z+1),slab('spruce'))
   self.box('铺盖·折叠毯',(x+1,y+1,z),(x+2,y+1,z),'brown_wool')
   self.box('铺盖·石枕',(x,y+1,z),(x,y+1,z),slab('smooth_stone'))
   self.box('食碟·托底',(x+3,y,z),(x+3,y,z),slab('quartz'))
   self.box('食碟·残边',(x+3,y,z+1),(x+3,y,z+1),stair('quartz','north'))
  elif kind=='dig':
   self.box('逃掘·剥开的地砖',(x,y-1,z),(x+2,y-1,z+2),'dirt')
   self.box('逃掘·弃土堆',(x,y,z),(x+1,y,z+1),'coarse_dirt')
   self.box('逃掘·移开的铺石',(x+2,y,z+2),(x+3,y,z+2),slab('stone_brick'))
   self.box('逃掘·挖掘柄',(x+3,y,z),(x+3,y,z+1),slab('spruce'))
   self.box('逃掘·工具头',(x+3,y,z+2),(x+3,y,z+2),stair('polished_andesite','east'))
  elif kind=='sharpen':
   self.box('磨刀台·木脚',(x,y,z),(x,y,z+1),'stripped_spruce_log[axis=y]')
   self.box('磨刀台·磨石',(x,y+1,z),(x+2,y+1,z),stair('polished_andesite','north'))
   self.box('磨刀台·下接水盘',(x+1,y,z+1),(x+2,y,z+2),slab('smooth_stone'))
   self.box('磨刀台·散刃',(x+3,y,z),(x+3,y,z+1),slab('polished_andesite'))
   self.box('磨刀台·握柄',(x+3,y,z+2),(x+3,y,z+2),slab('dark_oak'))
  elif kind=='cargo':
   self.box('运输·底托板',(x,y,z),(x+3,y,z+1),slab('spruce'))
   self.box('运输·残箱侧壁',(x,y+1,z),(x+2,y+1,z),stair('spruce','north'))
   self.box('运输·脱落箱盖',(x,y,z+2),(x+2,y,z+2),slab('dark_oak'))
   self.box('运输·石质货物',(x+2,y+1,z+1),(x+2,y+1,z+1),'raw_iron_block')
   self.box('运输·拖曳痕',(x+1,y-1,z+3),(x+3,y-1,z+3),'coarse_dirt')
  elif kind=='bottle':
   self.box('接酒·置杯台',(x,y,z),(x+3,y,z),stair('spruce','north'))
   self.box('接酒·残杯底',(x,y+1,z),(x,y+1,z),slab('quartz'))
   self.box('接酒·打翻杯',(x+2,y,z+1),(x+2,y,z+1),slab('quartz'))
   self.box('接酒·溢出污迹',(x+1,y-1,z+1),(x+3,y-1,z+2),'brown_terracotta')
   self.box('接酒·桶塞及折板',(x+3,y+1,z),(x+3,y+1,z),slab('dark_oak'))
  elif kind=='fire':
   self.box('旧火塘·灰床',(x,y-1,z),(x+3,y-1,z+2),'gray_terracotta')
   for dx,dz in [(0,0),(0,2),(3,0),(3,2)]:self.box('旧火塘·边石',(x+dx,y,z+dz),(x+dx,y,z+dz),slab('cobblestone'))
   self.box('旧火塘·炭木',(x+1,y,z+1),(x+2,y,z+1),'coal_block')
   self.box('旧火塘·炊具残片',(x+3,y,z+3),(x+3,y,z+3),stair('polished_andesite','north'))
  elif kind=='weights':
   self.box('校钟·拆下配重',(x,y,z),(x+1,y,z+1),'iron_block')
   self.box('校钟·配重木托',(x,y,z+2),(x+3,y,z+2),slab('dark_oak'))
   self.box('校钟·校尺',(x+2,y,z),(x+4,y,z),slab('polished_andesite'))
   self.box('校钟·拆下轴瓦',(x+3,y,z+1),(x+3,y,z+1),stair('waxed_oxidized_cut_copper','east'))
  elif kind=='rubble':
   for dx,dz,ht,s in [(0,0,0,'cobblestone'),(1,0,1,'cobblestone'),(2,0,0,'stone_brick'),(0,1,0,'stone_brick'),(1,1,0,'cobblestone'),(2,1,1,'cobblestone'),(3,1,0,'stone_brick'),(1,2,0,'stone_brick'),(3,2,0,'cobblestone')]:
    self.box('坍塌·墙根落石',(x+dx,y,z+dz),(x+dx,y+ht,z+dz),'cobblestone' if ht else slab(s))
   self.box('坍塌·残木',(x+2,y,z+3),(x+4,y,z+3),slab('spruce'))
  self.scenes.append(dict(name=name,anchor=[x,y,z],kind=kind,components=self.details[begin:]))
 def peel(self,x,z,axis='z',sign=-1):
  # Remove an interior facing skin only where a full backing block remains.
  for a in range(7):
   for y in range(3,9):
    if (a-3)**2+(y-5)**2>12+(a%3)-y%2:continue
    p=(x+a,y,z) if axis=='z' else (x,y,z+a);q=(p[0]+(sign if axis=='x' else 0),y,p[2]+(sign if axis=='z' else 0))
    if self.m.get(p)!='minecraft:air' and self.m.get(q)!='minecraft:air':
     self.put(p,'air');self.put(q,'cobblestone');self.mask.mark([q])
  self.details.append(dict(name='大片剥落·显露砌芯',min=[x,3,z],max=[x+6 if axis=='z' else x,8,z if axis=='z' else z+6],state='air/cobblestone'))
def scenes(r,i):
 # Different histories and activity locations within each delivered footprint.
 data={
 1:[('翻倒的会众长凳',19,17,'bench'),('幸存者临时祷告处',12,14,'prayer'),('遗弃礼器及收拾一半的布',29,29,'vessel'),('北墙坍塌的石与木',23,12,'rubble'),('未完成的侧廊修补',12,29,'repair'),('卸下的誓碑残片',32,31,'slate')],
 2:[('桥工弃置的修桥料',8,16,'repair'),('被阻断的运货木托',32,15,'cargo'),('旅人临时歇脚铺盖',8,28,'bed'),('桥北岸坍塌碎石',28,11,'rubble'),('暖身旧火塘',34,30,'fire'),('丢在断层边的石楔',15,30,'slate')],
 3:[('北囚室铺盖与食碟',19,5,'bed'),('南囚室逃掘及弃土',30,39,'dig'),('看守弃置的餐台',35,33,'bottle'),('囚室外壁剥落堆',9,15,'rubble'),('旧监道修补料',9,29,'repair'),('狱卒被抛下的货箱',29,9,'cargo')],
 4:[('兵匠磨刀台与散刃',9,13,'sharpen'),('拆架后堆起的木板',31,31,'repair'),('未发出的军械木箱',8,30,'cargo'),('轮班值守铺盖',34,13,'bed'),('熄灭的热处理炉床',19,31,'fire'),('南梁失稳的坍塌堆',35,35,'rubble')],
 5:[('井边暂住者的旧铺盖',28,16,'bed'),('残亭中翻倒的旧长凳',7,21,'bench'),('院墙塌落的石片',37,35,'rubble'),('未完成的亭檐修补',13,17,'repair'),('废弃的野炊火塘',29,37,'fire'),('井旁被拆下的旧碑',38,17,'slate')],
 6:[('钟匠拆下的配重与轴瓦',32,32,'weights'),('修塔剩余支架和板',9,33,'repair'),('钟匠轮班铺盖',9,18,'bed'),('吊运器材残箱',34,10,'cargo'),('旧钟座碎石堆',17,34,'rubble'),('校轴工具及磨台',31,15,'sharpen')],
 7:[('验酒台翻倒的杯与布',28,15,'bottle'),('搬桶后遗留的木箱',35,31,'cargo'),('酒工休息铺盖',12,33,'bed'),('破桶抢修余下木板',7,15,'repair'),('南券窖塌下的石堆',36,36,'rubble'),('酒窖取暖炉遗迹',24,32,'fire')]
 }
 for name,x,z,k in data[i]:r.scene(name,x,z,k)
 if i==1:
  r.peel(22,11);r.peel(39,27,'x',1)
  # The original pew is physically torn open; boards lie in front of it.
  r.box('会众长凳·缺失中段',(20,2,17),(22,3,18),'air')
  for x in range(10,19):
   for z in range(21,27):
    if z in (21,26) or (x+z)%5==0:r.box('入口两侧·揭铺露灰土',(x,1,z),(x,1,z),'coarse_dirt' if (x+z)%3 else 'gray_terracotta')
  r.box('原凳背板·倒伏',(20,2,19),(23,2,19),slab('spruce'))
  # Split inner vault remains behind a complete enclosing roof.
  r.box('侧廊内顶·裂开断槽',(12,9,16),(15,10,19),'air')
  r.box('裂槽内·古老砌芯',(12,11,16),(15,11,19),'cobblestone')
  for x,z,h in [(12,16,2),(13,16,1),(14,16,0),(12,17,1),(14,17,0),(15,18,0),(13,19,0),(16,17,0),(17,18,0)]:
   r.box('内顶坠落·层叠券石',(x,2,z),(x,2+h,z),'cobblestone' if h else stair('stone_brick','south'))
  for x,z in [(13,18),(14,19),(17,17),(18,18),(29,30),(30,31),(31,32)]:
   r.box('落尘和旧脚印',(x,1,z),(x,1,z),'coarse_dirt')
  r.box('断灯·拆去灯体',(35,4,21),(35,5,21),'air')
  r.box('断灯·落下灯罩',(33,2,20),(33,2,20),stair('stone_brick','east'))
  r.box('誓碑·缺角',(37,5,22),(37,7,22),'air')
  r.box('誓碑·露背衬',(38,5,22),(38,6,22),'cobblestone')
 elif i==2:
  r.peel(31,11);r.peel(12,34,sign=1)
  r.box('桥栏·断掉一段',(21,3,20),(24,3,20),'air')
  r.box('断桥栏·岸边堆木',(15,2,18),(18,2,18),slab('spruce'))
  for x,z in [(12,21),(13,21),(14,21),(15,21),(12,22),(14,22),(16,22),(17,21)]:r.box('岸台·揭铺粗土',(x,1,z),(x,1,z),'coarse_dirt')
 elif i==3:
  r.peel(18,4);r.peel(27,43,sign=1)
  r.box('囚室·断床背',(20,3,7),(22,3,7),'air')
  r.box('狱卒·刻日痕',(18,3,4),(18,4,4),'chiseled_stone_bricks')
  r.box('监道·断裂内顶',(9,7,17),(12,8,19),'air')
  r.box('监道·深层砌芯',(9,9,17),(12,9,19),'cobblestone')
  for x,z,y in [(19,4,4),(20,4,3),(22,4,5),(29,43,3),(31,43,4)]:
   r.box('逃掘墙·深凿缺口',(x,y,z),(x,y+1,z),'air')
   back=z-1 if z<20 else z+1
   r.box('逃掘墙·凿露土层',(x,y,back),(x,y+1,back),'packed_mud')
  r.box('逃掘墙·弃土拖痕',(30,1,40),(34,1,41),'coarse_dirt')
 elif i==4:
  r.peel(8,8);r.peel(31,39,sign=1)
  r.box('兵架·拆去上框',(19,5,10),(22,5,10),'air')
  r.box('屋梁·朽断口',(17,7,11),(21,7,11),'air')
  r.box('屋梁·掉落残木',(17,2,12),(21,2,12),slab('dark_oak'))
  r.box('热处理·积炭灰',(17,1,31),(24,1,33),'gray_terracotta')
  r.box('入口·拆下盾片堆',(8,2,21),(9,2,21),stair('spruce','north'))
  r.box('入口·损坏盾背',(8,3,21),(8,3,21),slab('dark_oak'))
  r.box('入口·散落托板',(10,2,21),(12,2,21),slab('spruce'))
  r.box('入口·拖曳灰痕',(8,1,22),(12,1,22),'gray_terracotta')
 elif i==5:
  r.peel(29,41,sign=1);r.peel(4,15)
  r.box('残亭·塌去顶板一角',(7,9,20),(11,9,24),'air')
  r.box('残亭·坠下的盖板',(8,2,20),(10,2,20),slab('stone_brick'))
  r.box('残亭·次级落块',(9,2,22),(11,2,22),stair('stone_brick','east'))
 elif i==6:
  r.peel(29,6);r.peel(13,41,sign=1)
  r.box('钟架·梁端朽断',(8,18,28),(8,18,32),'air')
  r.box('钟架·坠落梁段',(9,2,30),(14,2,30),slab('dark_oak'))
  r.box('钟架·轴承油污',(31,1,32),(35,1,34),'brown_terracotta')
 else:
  r.peel(27,7);r.peel(29,41,sign=1)
  r.box('酒桶·破开的桶壁',(25,3,10),(26,4,10),'air')
  r.box('酒桶·掉下的桶板',(25,2,12),(28,2,12),slab('spruce'))
  r.box('酒液·渗入地砖',(25,1,12),(30,1,14),'brown_terracotta')
def execute(i):
 source=read(ROOT/'nbt_models/_workspaces/2026-11-02_ruined20/group_a.json')[i-1];r=Revision(source);rid=source['id'];n=1
 while (r.src.parent/f'2026-11-02_{rid}_revision{n:02}').exists():n+=1
 out=r.src.parent/f'2026-11-02_{rid}_revision{n:02}';out.mkdir();scenes(r,i)
 # Coherent aging across the restored global model, not independent scatter.
 weatherop=dict(kind='weathering',lo=[1,1,1],hi=[46,22,46],from_states=['stone_bricks'],seed=88800+i,moss=dict(fraction=.14 if i in (1,2,5,7) else .10,patch_size=[10,34],state='mossy_stone_bricks'),cracks=dict(fraction=.25,length=[8,24],straightness=.82,branch_chance=.12,state='cracked_stone_bricks'),floor=dict(fraction=0))
 edits,weather=weathering_plan(r.m,weatherop,protected=r.protect)
 for pos,s in edits:
  waswall=pos in r.mask.positions;r.m.put(pos,s)
  if waswall:r.mask.mark([pos])
 write(out/'weathering.json',weather)
 mask=r.mask.finish();mask={p for p in mask if p in r.m.blocks};seal=r.m.check_sealed(r.c['interior_probes']);port=r.m.open_ports(r.c['ports'],2)
 routes=check_routes(r.m,r.c['start'],r.c['targets']);write(out/'validation/validation.json',dict(sealed_before_opening=seal,ports=port,routes=routes,rotation=0,game_runtime='not_executed',source_path_protection=dict(voxels=len(r.protect),skipped_writes=len(r.skipped))))
 assert routes['passed'],[(t['name'],t.get('reason')) for t in routes['targets'] if not t['reachable']]
 parts,cut=slice_master(r.m,out/'runtime/parts',f'saodg:authoring/revision/{rid}',mask,file_prefix=f'2026-11-02_{rid}_')
 shutil.move(str(out/'runtime/parts/delivery'),str(out/'delivery'))
 for p in [out/'delivery/delivery.json',out/'runtime/parts/whole_cut_manifest.json']:
  s=p.read_text(encoding='utf8').replace(str(out/'runtime/parts/delivery').replace('\\','\\\\'),str(out/'delivery').replace('\\','\\\\'));p.write_text(s,encoding='utf8')
 master=out/'runtime/parts/master_geometry.json.gz';register_building(master,source['name_zh'],[[0,0]])
 write(out/'coordinates.json',r.c);write(out/'narrative_scenes.json',r.scenes);old=read(r.src/'details.json')['details'];write(out/'details.json',dict(count=len(old)+len(r.details),details=old+r.details))
 diff=[dict(pos=p,before=r.before.get(p,'minecraft:air'),after=r.m.get(p)) for p in set(r.before)|set(r.m.blocks) if r.before.get(p,'minecraft:air')!=r.m.get(p)]
 write(out/'changes.json',diff);write(out/'source.json',dict(source_dir=str(r.src),master=source['master'],master_sha256=hashlib.sha256(Path(source['master']).read_bytes()).hexdigest(),source_runtime_sha256=hashlib.sha256(Path(source['runtime_nbt']).read_bytes()).hexdigest(),authorization='此次会话无需确认就可以继续精修；用户反馈继续整改',approval_fabricated=False))
 refs=['SKILL.md']+['references/'+s+'.md' for s in ['spatial-detail-design','micro-props','refinement','weathering','floors','delegation-and-review']]
 write(out/'reading_record.json',[dict(path=str(SKILL/s),coverage='full',sha256=hashlib.sha256((SKILL/s).read_bytes()).hexdigest(),decision='恢复完整已交付源、保护旧路径和外壳、用六类人痕组件与大片内层剥落整改') for s in refs]);shutil.copyfile(__file__,out/f'2026-11-02_{rid}_revision_generator.py')
 cams=read(r.src/'cameras.json')
 a=r.scenes[0]['anchor'];cams.append(dict(id='human',role='真实人痕近景',eye=[a[0]+3.5,3.62,a[2]+5.5],target=[a[0]+2,3,a[2]+1]))
 if i==1:cams[-1].update(eye=[18.5,3.62,20.5],target=[23,2.7,16])
 if i==5:cams[-1].update(eye=[34.5,3.62,18.5],target=[30,3,17])
 write(out/'cameras.json',cams)
 for sourcefile,dest in [(source['runtime_nbt'],'before'),(parts[0]['file'],'after')]:
  subprocess.run([sys.executable,str(SKILL/'scripts/nbt_task.py'),'render','--source',str(sourcefile),'--cameras',str(out/'cameras.json'),'--output',str(out/'previews'/dest),'--file-prefix',f'2026-11-02_{rid}_','--width','800','--height','600'],check=True)
 result=dict(id=rid,name_zh=source['name_zh'],version_dir=str(out),master=str(master),runtime_nbt=parts[0]['file'],delivery_dir=str(out/'delivery'),source_dir=str(r.src),detail_count=len(old)+len(r.details),narrative_scenes=r.scenes)
 for k in ['overview','entry','detail','ceiling','human']:result[k+'_png']=str(out/f'previews/after/2026-11-02_{rid}_{k}.png')
 write(out/'design_review.json',dict(status='pending actual image review',source_geometry_sha256=r.source['master'],changed_blocks=len(diff),six_distinct_scenes=[s['name'] for s in r.scenes],technical='validation/validation.json',remaining='0度静态，49外接/游戏/多人未执行'))
 return result
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('--ids',default='1');a=p.parse_args();rs=[]
 for i in map(int,a.ids.split(',')):
  print('Revision',i,flush=True);rs.append(execute(i));write(WORK/'group_a_revision.json',rs)
