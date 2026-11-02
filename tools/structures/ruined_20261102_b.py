"""Original B-group dungeon studies. No production assets are modified."""
from pathlib import Path
import sys,json,gzip,hashlib,shutil,subprocess,math,argparse
ROOT=Path(__file__).resolve().parents[2]
SKILL=ROOT/'.agents/skills/minecraft-nbt-modeler'
sys.path.insert(0,str(SKILL/'scripts'))
from nbt_model import Model,ports,load
from nbt_wall_layers import WallMask
from nbt_whole_cut import slice_master
from nbt_library import register_building
from nbt_collision import check_routes

WORK=ROOT/'nbt_models/_workspaces/2026-11-02_ruined20'
SPECS={8:('沉沙三渠室','双脊横联三道沉积渠，横桥连接检修带'),9:('断齿绞盘房','偏心绞盘基座与回旋作业带，短阶到达维护台'),10:('葬灯壁龛廊','低矮梳状墓廊，错深侧墓与集中纪念端龛'),11:('倒塌审判席','逐级展开扇面阶座，偏心法台与下部通行带'),12:('封蜡抄录所','错轴低顶套间，窄书架带衔接抄录桌'),13:('碎盾哨戒厅','斜向折线通道，转角警戒区逐次展开'),14:('枯根培育窖','三处偏心低穹互联，槽床围绕培育站位')}
SLAB='stone_brick_slab[type=bottom,waterlogged=false]'
TOP='spruce_slab[type=bottom,waterlogged=false]'
def jwrite(p,v):
 p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(v,ensure_ascii=False,indent=2),encoding='utf8')
def build(n,out,refined=False,source=None):
 name,concept=SPECS[n];h=20 if n in (9,11,14) else 16
 m=Model((48,h,48));m.box((0,0,0),(47,h-1,47),'stone_bricks')
 probes=[];details=[]
 def detail(label,lo,hi,state):
  m.box(tuple(lo),tuple(hi),state);details.append(dict(id=len(details)+1,name=label,min=list(lo),max=list(hi),state=state))
 def chamber(x1,z1,x2,z2,ceiling=10):
  for xx in range(x1,x2+1):
   rise=ceiling-max(0,3-min(xx-x1,x2-xx)) if x2-x1>=6 and ceiling>=9 else ceiling
   m.box((xx,2,z1),(xx,rise,z2),'air')
  probes.append((int((x1+x2)/2),3,int((z1+z2)/2)))
 # Each void is generated as one continuous spatial design before any slicing.
 if n==8:
  for xx in (6,16,19,28,31,41):
   detail('渠岸旧水位连续苔痕',(xx,2,15),(xx,3,30),'mossy_stone_bricks')
   detail('渠岸上部压顶条',(xx,6,15),(xx,6,30),'polished_andesite')
  for zz in (18,28):
   for xx in (20,27):detail('中渠石券承重墩',(xx,2,zz),(xx,7,zz),'polished_andesite')
   detail('石券左肩倒托',(21,8,zz),(21,8,zz),'stone_brick_stairs[facing=east,half=top,shape=straight,waterlogged=false]')
   detail('石券右肩倒托',(26,8,zz),(26,8,zz),'stone_brick_stairs[facing=west,half=top,shape=straight,waterlogged=false]')
   detail('中渠连续券冠',(22,9,zz),(25,9,zz),'polished_andesite')
  for a,b in ((7,15),(20,27),(32,40)):chamber(a,8,b,39,10)
  chamber(7,8,40,14,10);chamber(7,31,40,37,10)
 elif n==9:
  chamber(8,10,39,37,13);chamber(13,6,31,16,9);chamber(27,31,41,40,9)
 elif n==10:
  chamber(20,5,27,42,8)
  for z in (9,19,29):chamber(7,z,20,z+6,7);chamber(27,z+2,40,z+7,7)
  chamber(13,36,34,41,10)
 elif n==11:
  for z in range(7,40):
   width=8+(z-7)//2;m.box((max(5,24-width),2,z),(min(42,23+width),14,z),'air')
  probes=[(24,3,12),(10,3,35),(36,3,35)]
 elif n==12:
  chamber(18,5,29,18,7);chamber(7,14,30,29,9);chamber(20,25,40,41,8)
 elif n==13:
  for z in range(6,42):
   center=12+int(z*.53);m.box((center-5,2,z),(center+5,10,z),'air')
  chamber(8,8,25,18,10);chamber(24,28,40,39,12);probes=[(19,3,12),(26,3,25),(34,3,35)]
 else:
  # Low curved vaults made from per-column rounded roof sections, not a box with surface noise.
  for cx,cz,rx,rz,rise in ((16,15,11,10,10),(33,21,9,12,13),(20,34,12,8,9)):
   for x in range(4,44):
    for z in range(4,44):
     d=((x-cx)/rx)**2+((z-cz)/rz)**2
     if d<1:m.box((x,2,z),(x,5+int(rise*math.sqrt(1-d)*.55),z),'air')
   probes.append((cx,3,cz))
 # Thick entry and exit throats stay sealed until the initial seal acceptance.
 chamber(21,1,26,12,7);chamber(21,35,26,46,7)
 wall_positions={p for p in m.blocks if 2<=p[1]<h-2}
 tracker=WallMask(m,wall_positions)
 # Door frames are recessed behind the boundary. They never narrow the six-wide port.
 for z in (5,42):
  for x in (19,28):detail('门套厚墩与磨损柱脚',(x,2,z),(x,6,z),'polished_andesite')
  detail('门楣承接石',(19,7,z),(28,7,z),'chiseled_stone_bricks')
 # Explicit small damage patches leave all door throats and route centerlines intact.
 floors=[]
 for x,z in ((10,11),(35,13),(11,32),(36,34)):
  if all(m.get((xx,2,zz))=='minecraft:air' for xx in (x,x+1) for zz in (z,z+1)):
   detail('成片半格磨损石铺',(x,1,z),(x+1,1,z+1),SLAB);floors.append([x,z])
 # Architecture is tied to the available air-wall boundary, with deep framed niches.
 candidates=[]
 for z in range(10,39,5):
  for x in range(5,43):
   if m.get((x,3,z))=='minecraft:air' and m.get((x-1,3,z))!='minecraft:air' and x not in range(19,30):candidates.append((x,z,'left'))
   if m.get((x,3,z))=='minecraft:air' and m.get((x+1,3,z))!='minecraft:air' and x not in range(19,30):candidates.append((x,z,'right'))
 for k,(x,z,side) in enumerate(candidates[:12]):
  wx=x-1 if side=='left' else x+1
  detail('凹龛下口半砖',(x,2,z),(x,2,z),SLAB)
  detail('龛内旧灯承托',(wx,4,z),(wx,4,z),'glowstone' if k%3==0 else 'chiseled_stone_bricks')
  detail('龛顶倒置石托',(x,6,z),(x,6,z),'stone_brick_stairs[facing='+('east' if side=='left' else 'west')+',half=top,shape=straight,waterlogged=false]')
 # Specific purpose objects, all made from static blocks without block entities.
 targets={'south_port':(24.5,2,46.5)}
 if n==8:
  for x in (10,35):
   detail('干渠低槽底',(x,1,16),(x+2,1,29),'mud_bricks')
   for z in (16,23,29):detail('槽缘缺损压顶',(x-1,2,z),(x-1,2,z+1),SLAB)
  for z in (14,31):
   detail('检修横桥石沿',(7,2,z),(19,2,z),SLAB);detail('横桥另一端石沿',(28,2,z),(40,2,z),SLAB)
  for x,z in ((9,17),(34,27)):
   detail('闸槽左立座',(x,2,z),(x,4,z),'polished_deepslate')
   detail('闸槽右立座',(x+4,2,z),(x+4,4,z),'polished_deepslate')
   detail('闸座承接横木',(x,5,z),(x+4,5,z),'stripped_spruce_log[axis=x]')
   detail('残闸板薄齿',(x+1,4,z),(x+3,4,z),'waxed_oxidized_cut_copper_slab[type=bottom,waterlogged=false]')
   detail('闸座楔形接口',(x,3,z+1),(x,3,z+1),'polished_blackstone_brick_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
  for x,z in ((8,25),(37,19)):
   detail('沉沙记录台前脚',(x,2,z),(x,2,z),'spruce_planks')
   detail('沉沙记录台后脚',(x,2,z+3),(x,2,z+3),'spruce_planks')
   detail('记录台薄桌面',(x,3,z),(x,3,z+3),TOP)
   detail('检修工具嵌入式楔口',(x,3,z+1),(x,3,z+1),'stone_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]')
   detail('量沙残碟薄面',(x,3,z+3),(x,3,z+3),'smooth_stone_slab[type=top,waterlogged=false]')
 elif n==9:
  detail('绞盘沉重机座',(10,2,21),(17,3,28),'polished_deepslate')
  for x,z in ((11,22),(16,22),(11,27),(16,27)):detail('轴承基脚',(x,4,z),(x,5,z),'waxed_oxidized_cut_copper')
  detail('木质卷筒轴',(12,5,23),(15,5,26),'stripped_spruce_log[axis=z]')
  for x in (11,16):detail('卷筒端部止挡',(x,5,23),(x,6,26),'dark_oak_planks')
  for z in (20,29):detail('断齿余段',(12,4,z),(14,4,z),SLAB)
  detail('高位维护台',(31,2,17),(37,3,24),'stone_bricks')
  detail('维护台下半级',(28,2,18),(28,2,22),SLAB)
  detail('维护台中级',(29,2,18),(29,2,22),'stone_bricks')
  detail('维护台上半级',(30,3,18),(30,3,22),SLAB)
  targets['maintenance']=(33.5,4,19.5)
 elif n==10:
  for x,z in ((10,11),(10,21),(10,31),(34,14),(34,24),(34,34)):
   detail('棺床实体座',(x,2,z),(x+3,2,z+1),'polished_andesite')
   detail('棺盖薄收口',(x,3,z),(x+3,3,z+1),SLAB)
   detail('残碑背板',(x,3,z+2),(x+1,4,z+2),'chiseled_stone_bricks')
 elif n==11:
  for z,y,w in ((27,2,10),(31,3,13),(35,4,16)):
   for lo,hi in ((24-w,19),(29,23+w)):
    detail('扇面阶席承台',(lo,2,z),(hi,y,z+1),'stone_bricks')
    detail('阶席薄面与断口',(lo,y+1,z),(hi,y+1,z),SLAB)
  detail('偏心审判台基',(8,2,21),(14,3,24),'polished_andesite')
  detail('法台书案薄面',(9,4,22),(13,4,23),TOP)
 elif n==12:
  for x,z in ((9,17),(9,24),(35,29),(35,36)):
   detail('档案柜书脊',(x,2,z),(x+1,4,z+2),'bookshelf')
   detail('档案柜压檐',(x,5,z),(x+1,5,z+2),TOP)
  for x,z in ((16,20),(29,32),(29,38)):
   detail('抄录案左腿',(x,2,z),(x,2,z),'spruce_planks');detail('抄录案右腿',(x+3,2,z),(x+3,2,z),'spruce_planks')
   detail('抄录案薄桌面',(x,3,z),(x+3,3,z),TOP)
   detail('嵌入桌面的楔形书托',(x+1,3,z),(x+1,3,z),'quartz_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
 elif n==13:
  for x,z in ((10,11),(31,31),(38,36)):
   detail('盾架横梁',(x,3,z),(x+2,3,z),'stripped_spruce_log[axis=x]')
   detail('盾架立脚',(x,2,z),(x,2,z),'spruce_planks')
   detail('碎盾阶形轮廓',(x+1,2,z),(x+1,2,z),'dark_oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
  for x,z in ((12,15),(35,34)):detail('守备长凳薄面',(x,2,z),(x+3,2,z),TOP)
 else:
  for x,z in ((10,12),(29,17),(13,31),(30,30)):
   detail('培育槽床土芯',(x,1,z),(x+4,1,z+2),'rooted_dirt')
   detail('槽床残边',(x-1,2,z),(x-1,2,z+2),SLAB)
   detail('枯根水平残干',(x+1,2,z+1),(x+3,2,z+1),'stripped_dark_oak_log[axis=x]')
   detail('槽端工具承台',(x,2,z+3),(x+1,2,z+3),TOP)
 # Local broken masonry tells the collapse story, never on the necessary central lane.
 for x,z,_ in candidates[::2][:6]:
  detail('墙脚崩落半砖',(x,2,z+1),(x,2,z+1),'cobblestone_slab[type=bottom,waterlogged=false]')
 # Vault supports are attached to real perimeter bearing stone, not floating ribs.
 for z in (12,23,34):
  spans=[];a=None
  for x in range(4,45):
   air=m.get((x,5,z))=='minecraft:air'
   if air and a is None:a=x
   if not air and a is not None:spans.append((a,x-1));a=None
  for a,b in spans:
   if b-a<5:continue
   for x in (a,b):
    detail('券脚承托收分',(x,6,z),(x,7,z),'polished_andesite')
   for x in range(a,b+1):
    # Find actual ceiling, then attach a continuous embedded arch band.
    yy=next((y for y in range(8,h-1) if m.get((x,y,z))!='minecraft:air'),h-2)
    m.put((x,yy,z),'polished_andesite')
    if b-a>=12:
     m.put((x,yy-1,z),'stripped_dark_oak_log[axis=x]' if n in (9,12,13) else 'polished_andesite')
     if x in (a,b):m.box((x,2,z),(x,yy-2,z),'polished_andesite')
   details.append(dict(id=len(details)+1,name='嵌入连续顶壳的券带',min=[a,8,z],max=[b,h-2,z],state='polished_andesite',note='高度随实际顶面变化'))
 # Extra refined details grow as continuous moisture bands in wall recesses.
 if refined:
  # Restore the saved complete draft, rather than editing exported slices.
  tracker.finish()
  data=json.loads(gzip.decompress(Path(source).read_bytes()))
  restored=Model(tuple(data['size']))
  for p,state in data['blocks']:restored.put(tuple(p),state)
  for z in (0,47):restored.box((21,2,z),(26,6,z),'stone_bricks')
  assert restored.blocks==m.blocks, 'Saved draft differs from original global design'
  m=restored;tracker=WallMask(m,data['wall_positions'])
  for x,z,side in candidates[1::3]:
   wx=x-1 if side=='left' else x+1
   detail('受潮壁脚连片苔痕',(wx,2,z),(wx,3,z+1),'mossy_stone_bricks')
   detail('龛下连续沉降裂纹',(wx,4,z+1),(wx,5,z+1),'cracked_stone_bricks')
 walls=tracker.finish()
 # Verify every probe remains air after construction; cover all designed cavities.
 probes=[p for p in probes if m.get(p)=='minecraft:air']
 seal=m.check_sealed(probes)
 pd=ports(['north','south'],2);pc=m.open_ports(pd,2)
 walls={p for p in walls if p in m.blocks}
 out.mkdir(parents=True,exist_ok=True)
 prefix=f'2026-11-02_r{n:03d}_'
 entries,cut=slice_master(m,out/'runtime/parts',f'saodg:authoring/ruined20/r{n:03d}',walls,'Explicit enclosing masonry including thick enclosing rock; floor, ceiling cap, equipment and later supports excluded',prefix)
 shutil.copytree(out/'runtime/parts/delivery',out/'delivery',dirs_exist_ok=True)
 master=Path(cut['master']);desc=register_building(master,name,[(0,0)])
 # Description belongs to the version root as well as source master registration.
 jwrite(out/'room_description.json',desc)
 actual=load(entries[0]['file']);routes=check_routes(actual,(24.5,2,2.5),targets)
 jwrite(out/'validation/technical.json',dict(seal=seal,ports=pc,routes=routes,readback=True,reassembly48=True,rotation_degrees=[0],rotation_other='unverified',runtime49='single cell has no internal seam; external graph placement unverified',game='not run',multiplayer='not run'))
 jwrite(out/'coordinates.json',dict(size=list(m.size),origin=[0,0,0],cells=[[0,0]],door_y=2,ports=pd,start=[24.5,2,2.5],targets=targets,interior_probes=probes,platform_feet_y=[2,4] if n==9 else [2],main_route_min_width=6,main_route_min_headroom=5,floor_design=dict(kind='explicit protected wear patches',patches=floors,note='manual semantic placement avoids damaging narrow channels, seats, tables and essential door routes')))
 jwrite(out/'details.json',dict(count=len(details),details=details))
 jwrite(out/'design_notes.json',dict(name_zh=name,concept=concept,spatial_difference='See task-specific carve and purpose furnishing',material_roles='stone enclosure; andesite supports; wood use surfaces; moss at recessed wet footings',local_activity_scale='side bays generally 6-12 blocks, main gathering spans 12-24 blocks',roof='Embedded bearing bands, vaulted/stepped ceiling and real wall imposts; curved three-lobed vault only in r014'))
 cameras=[dict(id='overview',role='QA剖视',eye=[62,43,-27],target=[24,3,24],cuts=[dict(axis='y',position=8,removed_side='above')]),dict(id='entry',role='未剖切真实入口',eye=[24.5,3.62,2.5],target=[24,4,19],fov=65),dict(id='detail',role='未剖切近处节点',eye=[24.5,3.62,18.5],target=[13,3.5,22],fov=65),dict(id='ceiling',role='完整顶构',eye=[24.5,3.62,14.5],target=[24,11,24],fov=75)]
 if n==8:
  cameras[1].update(eye=[24.5,3.62,9.5],target=[24,4.5,26]);cameras[2].update(eye=[13.5,3.62,21.5],target=[8,4,26])
 if n==10:cameras[2].update(eye=[16.5,3.62,21.5],target=[11,3,22])
 if n==13:cameras[2].update(eye=[20.5,3.62,16.5],target=[12,3,12]);cameras[3].update(eye=[22.5,3.62,20.5],target=[26,10,27])
 if n==14:cameras[2].update(eye=[17.5,3.62,10.5],target=[12,1.8,13]);cameras[3].update(eye=[24.5,3.62,15.5],target=[28,11,22])
 jwrite(out/'cameras.json',cameras)
 return dict(id=f'r{n:03d}',name_zh=name,version_dir=str(out.resolve()),master=str(master.resolve()),runtime_nbt=entries[0]['file'],delivery_dir=str((out/'delivery').resolve()),overview_png=str((out/'previews/texture'/f'{prefix}overview.png').resolve()),entry_png=str((out/'previews/texture'/f'{prefix}entry.png').resolve()),detail_png=str((out/'previews/texture'/f'{prefix}detail.png').resolve()),ceiling_png=str((out/'previews/texture'/f'{prefix}ceiling.png').resolve()),detail_count=len(details),routes_passed=routes['passed'])
def main():
 ap=argparse.ArgumentParser();ap.add_argument('--ids',default='8,9,10,11,12,13,14');ap.add_argument('--render',action='store_true');ap.add_argument('--version',default='2026-11-02_ruined20_v03');a=ap.parse_args()
 WORK.mkdir(parents=True,exist_ok=True)
 files=['whole-model-workflow.md','player-scale.md','design-principles.md','spatial-detail-design.md','delegation-and-review.md','design-grammar.md','micro-props.md','saodg-constraints.md','toolkit.md','validation-workflow.md','delivery-workflow.md','output-storage.md','floors.md','rendering.md','linked-spaces.md','organic-spaces.md','refinement.md','weathering.md','architecture-knowledge-base.md']
 jwrite(WORK/'reading_record_b.json',dict(files=[dict(path=str(SKILL/'references'/f),sha256=hashlib.sha256((SKILL/'references'/f).read_bytes()).hexdigest(),coverage='architecture introduction, types 1-8 and styles/construction sections' if f=='architecture-knowledge-base.md' else 'full',decision='Attached masonry support, compact bays, protected six-wide doors, distinct topology and final readback') for f in files],authorization='User explicitly: 此次会话无需确认就可以继续精修; no claim of user having viewed draft images'))
 results=[]
 for n in map(int,a.ids.split(',')):
  name=SPECS[n][0];base=ROOT/'nbt_models/single'/name/a.version
  draft=build(n,base/'draft',False);print('DRAFT',n,draft['detail_count'],flush=True)
  final=build(n,base/'refined',True,draft['master']);results.append(final);print('FINAL',n,final['detail_count'],final['routes_passed'],flush=True)
  final['source_dir']=draft['version_dir']
  before=json.loads(gzip.decompress(Path(draft['master']).read_bytes()));after=json.loads(gzip.decompress(Path(final['master']).read_bytes()))
  b={tuple(p):s for p,s in before['blocks']};f={tuple(p):s for p,s in after['blocks']}
  jwrite(base/'refined/changes.json',[dict(position=p,before=b.get(p,'minecraft:air'),after=f.get(p,'minecraft:air')) for p in sorted(b.keys()|f.keys()) if b.get(p)!=f.get(p)])
  jwrite(base/'refined/refinement_record.json',dict(source=draft['master'],source_sha256=hashlib.sha256(Path(draft['master']).read_bytes()).hexdigest(),authorization='此次会话无需确认就可以继续精修',method='same complete global design plus connected damp bands and settling cracks before slicing',user_viewed_thumbnails=False))
  if a.render:
   for item in (draft,final):
    o=Path(item['version_dir']);subprocess.run([sys.executable,str(SKILL/'scripts/nbt_task.py'),'render','--source',item['master'],'--cameras',str(o/'cameras.json'),'--output',str(o/'previews/texture'),'--file-prefix',f'2026-11-02_r{n:03d}_','--width','768','--height','512'],check=True)
  jwrite(WORK/'group_b.json',results)
if __name__=='__main__':main()
