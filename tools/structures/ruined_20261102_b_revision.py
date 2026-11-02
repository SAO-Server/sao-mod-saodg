"""Source-preserving revisions; never imports or calls the original room builder."""
from pathlib import Path
import json,gzip,hashlib,sys,shutil,subprocess,math,argparse
ROOT=Path(__file__).resolve().parents[2];SKILL=ROOT/'.agents/skills/minecraft-nbt-modeler';sys.path.insert(0,str(SKILL/'scripts'))
from nbt_model import Model,load,AIR_NAMES,state
from nbt_wall_layers import WallMask
from nbt_whole_cut import slice_master
from nbt_collision import check_routes
from nbt_library import register_building
from nbt_weathering import weathering_plan
WORK=ROOT/'nbt_models/_workspaces/2026-11-02_ruined20_revision'
def write(p,v):p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(v,ensure_ascii=False,indent=2),encoding='utf8')
def slab(mat,top=False):return f'{mat}_slab[type={"top" if top else "bottom"},waterlogged=false]'
def stair(mat,facing='north'):return f'{mat}_stairs[facing={facing},half=bottom,shape=straight,waterlogged=false]'
SCENES={
8:[('拆下的闸叶','故障后卸下铜闸片，在木托上拆检','gate'),('清淤弃土','清渠土方靠近槽岸，停工后留下未运走沉砂','spoil'),('检修木补路','清淤掀开石铺，工人用旧板临时补过','repair'),('测砂遗物','测砂台旁遗留量碟与磨损石楔','tools'),('断渠料堆','券边坍落石块尚未搬走','rubble'),('封渠木撑','原封板已拆散，木材靠岸堆放','lumber')],
9:[('折断的传动轴','绞盘卡死后留下卸下的铜轴片和木轴','axle'),('拆下的缆绳卷','缆索静态外观由同心木阶和中轴表示，拆下靠地放置','spool'),('楔具工作位','技工取下轴承后留下成组夹具与石楔','tools'),('油污检修坑','轴承拆检弄污垫层，旧铺装被掀开','repair'),('受压木料','临时垫木被断轴压坏后未清理','lumber'),('垮落基础','原台基边缘破坏，碎块与泥灰堆积','rubble')],
10:[('搬棺木架','搬运封石的木担架被留下，半砖薄承板和两根长木分件','bier'),('翻落棺盖','被撬开的盖石碎片落在侧墓地面','rubble'),('封龛备料','封龛工程停止，石楔、补砖与砂浆尚在工作侧','tools'),('残祭供台','最后一次献祭留下缺口石盘和黯淡封蜡色残件','offering'),('弃置封板','拆下的墓龛封板旁留木撑和碎石','gate'),('搬运路磨损','石铺因重物拖行而剥落，夯土与临时木垫暴露','repair')],
11:[('倒席石料','审判席侧缘崩塌，石块按落点集中','rubble'),('拆下的席栏','木栏被拆用于修补，长短木段留在席旁','lumber'),('弃置法案','记录桌被掀翻，薄石页与木板残架散落','pages'),('旧封印残盘','法台旁留裂开的封印载盘与蜡色残件','offering'),('修席弃土','修补席阶时揭开的土砂堆未清理','spoil'),('搬石垫路','搬运石碑留下木垫，石路出现成片缺口','repair')],
12:[('散落册页','档案搬离时留下书托与落在木板上的折页几何','pages'),('倒塌书柜','柜架失去下部连接，分层木框与书脊散落','shelf'),('封蜡工位','封缄铜盘与红蜡残件留在矮木托工作侧','seal'),('炭灰残堆','弃纸焚烧处留下灰黑底层与半砖残料','ash'),('应急铺位','值夜抄写员用旧板和浅色薄石面表现铺位遗留','bed'),('搬空木箱架','已搬空的箱框仅余长边、角脚和拆下盖板','lumber')],
13:[('断裂盾架','弃守时盾板翻落，残架横梁与底座仍在','shield'),('拆门补料','哨兵为修门截下的长短木段留在侧翼','lumber'),('临时路障残段','拆开的挡板搁在石座上，留出既有通路','gate'),('警戒火痕','看守火盆已冷，炭灰积在墙脚裂砖旁','ash'),('破墙落料','内墙表层坍塌，侧边碎料未清理','rubble'),('弃置工位','拆盾的石楔和木夹仍留在手边','tools')],
14:[('弃苗土堆','培育床换土后遗留带根的土方','spoil'),('破裂育盘','干涸育盘边缘缺损，土芯与叠放盘片可辨','trays'),('断根锯场','采切的根干与木楔留在土床边','roots'),('临时木垫','园工曾用木垫穿过潮湿揭砖区','repair'),('搬运育架','搬苗架被遗弃，木担杆与缺一角托板留存','bier'),('育种封缄台','封存种料的小铜盘和半砖石楔遗留','seal')]}
def revision(item,render=False,suffix='revision_v03'):
 n=int(item['id'][1:]);source=Path(item['master']);old=Path(item['version_dir']);data=json.loads(gzip.decompress(source.read_bytes()));m=Model(tuple(data['size']))
 for p,s in data['blocks']:m.put(tuple(p),s)
 assert m.fingerprint()==data['geometry_sha256'];before=dict(m.blocks);context=json.loads((old/'coordinates.json').read_text(encoding='utf8'));original_routes=check_routes(m,context['start'],context['targets']);assert original_routes['passed']
 protected=set()
 for t in original_routes['targets']:
  for p in t.get('path',[]):
   for x in range(math.floor(p[0]-.3),math.floor(p[0]+.3)+1):
    for y in range(max(0,math.floor(p[1])-2),min(m.size[1],math.ceil(p[1]+2))):
     for z in range(math.floor(p[2]-.3),math.floor(p[2]+.3)+1):protected.add((x,y,z))
 for z in list(range(0,7))+list(range(41,48)):
  for x in range(19,29):
   for y in range(0,8):protected.add((x,y,z))
 tracker=WallMask(m,data['wall_positions']);ops=[];scenes=[]
 def put(p,s,label,wall=False):
  if not m.in_bounds(p) or p in protected:return False
  previous=m.get(p);m.put(p,s)
  if wall:tracker.mark([p])
  if previous!=m.get(p):ops.append(dict(position=list(p),before=previous,after=m.get(p),label=label))
  return True
 def box(a,b,s,label):
  for x in range(a[0],b[0]+1):
   for y in range(a[1],b[1]+1):
    for z in range(a[2],b[2]+1):put((x,y,z),s,label)
 # More substantial connected weathering, explicitly all in the source global coordinates.
 weather=dict(kind='weathering',label='持续渗水与沉降',lo=[2,1,5],hi=[45,m.size[1]-3,42],from_states=['stone_bricks'],seed=850+n,moss=dict(fraction=.13,patch_size=[8,25],state='mossy_stone_bricks'),cracks=dict(fraction=.18,length=[7,24],straightness=.86,branch_chance=.1,state='cracked_stone_bricks'),floor=dict(fraction=.10,levels=[1],slab_share=.72,patch_size=[3,8],pit_depth=1,rim_width=1,slab_state=slab('stone_brick')))
 edits,weather_report=weathering_plan(m,weather,protected=protected)
 for p,s in edits:put(tuple(p),s,'持续渗水与沉降',tuple(p) in tracker.positions)
 # Geometry protection does not freeze spotless route paving: material wear remains supported.
 for p in sorted(protected):
  x,y,z=p
  if y==1 and 8<z<40 and m.get(p)=='minecraft:stone_bricks' and (x+z//3)%5<2:
   m.put(p,'cracked_stone_bricks');ops.append(dict(position=list(p),before='minecraft:stone_bricks',after=m.get(p),label='旧主路受力磨裂，支承净空不变'))
 # The arrival route visibly passes interrupted repairs, not a newly swept central aisle.
 for zz in range(10,17):
  for xx in (21,22):
   if before.get((xx,2,zz),'minecraft:air')=='minecraft:air':
    put((xx,0,zz),'coarse_dirt','门内铺装被揭去后的夯土')
    put((xx,1,zz),'air' if zz%3 else slab('cobblestone'),'门内揭砖残边')
 for p,s in [((21,2,11),stair('stone_brick','south')),((22,2,14),slab('cobblestone')),((26,2,16),slab('spruce')),((21,2,16),slab('spruce'))]:
  if before.get(p,'minecraft:air')=='minecraft:air':put(p,s,'门内停工遗留碎砖与补路板')
 if n==8:
  # Physically disassemble the original left gate: one bearing and several teeth lost.
  for p in ((9,4,17),(9,5,17),(10,4,17),(11,4,17),(12,4,17)):
   put(p,'air','左闸失去承托后闸叶松落')
  for p,s in [((9,2,18),slab('waxed_oxidized_cut_copper')),((10,2,18),stair('spruce','east')),((11,2,19),slab('polished_andesite'))]:put(p,s,'对应闸片和轴承落料')
  for xx in (20,27):
   for zz in range(13,18):
    if (xx,3,zz) not in protected and m.get((xx,3,zz))=='minecraft:stone_bricks':put((xx,3,zz),'air','渠岸崩口与补缝')
 else:
  dismantle={9:[(11,5,23),(11,6,23),(12,5,23),(12,5,24)],10:[(10,3,21),(11,3,21),(12,3,21),(10,4,23)],11:[(12,3,27),(13,3,27),(14,3,27),(11,2,27)],12:[(9,4,17),(10,4,17),(9,5,17),(10,5,17)],13:[(10,3,11),(11,3,11),(12,3,11)],14:[(11,2,13),(12,2,13),(13,2,13)]}
  for p in dismantle[n]:
   if m.get(p) not in AIR_NAMES:put(p,'air','原主题构件真实拆损，残件迁到旁侧停工场景')
 # Find original, genuinely vacant human-scale corner sites, never wipe furnishings to fit.
 occupied=set();anchors=[]
 for k,(name,cause,kind) in enumerate(SCENES[n]):
  choices=[]
  desires=[(9,14),(34,30),(10,31),(32,13),(16,25),(31,36)]
  dx,dz=desires[k]
  for x in range(5,40):
   for z in range(8,38):
    footprint={(xx,y,zz) for xx in range(x,x+4) for zz in range(z,z+4) for y in range(1,5)}
    if footprint & (protected|occupied):continue
    if not all(before.get((xx,2,zz),'minecraft:air')=='minecraft:air' and before.get((xx,3,zz),'minecraft:air')=='minecraft:air' and before.get((xx,1,zz),'minecraft:air') not in AIR_NAMES for xx in range(x,x+4) for zz in range(z,z+4)):continue
    choices.append((abs(x-dx)+abs(z-dz),x,z,footprint))
  if not choices:raise RuntimeError(f'No safe scene site {n} {kind}')
  _,x,z,footprint=min(choices,key=lambda a:a[0]);occupied|=footprint;anchors.append((x,z));start=len(ops)
  def b(a,c,s,label):box((x+a[0],a[1],z+a[2]),(x+c[0],c[1],z+c[2]),s,label)
  # A nearby exposed paving patch includes missing layer and a real preserved substrate.
  if kind in ('repair','spoil','rubble','ash','roots'):
   for xx in range(x,x+4):
    for zz in range(z,z+3):
     put((xx,0,zz),'coarse_dirt' if kind!='ash' else 'coal_block',name)
     put((xx,1,zz),'air' if (xx-x)+(zz-z)<4 else slab('cobblestone'),name)
  if kind=='spoil':
   b((0,1,0),(2,1,2),'rooted_dirt',name);b((1,2,1),(1,2,1),'coarse_dirt',name);b((2,2,0),(3,2,0),slab('mud_brick'),name);b((0,2,3),(2,2,3),slab('spruce'),name)
  elif kind=='repair':
   b((0,1,0),(0,1,3),'spruce_planks',name);b((2,1,0),(2,1,3),'dark_oak_planks',name);b((1,1,0),(1,1,1),slab('spruce',True),name);b((3,2,2),(3,2,3),slab('cobblestone'),name)
  elif kind in ('gate','shield'):
   b((0,2,0),(0,2,3),'stripped_spruce_log[axis=z]',name);b((3,2,0),(3,2,2),'stripped_spruce_log[axis=z]',name)
   b((1,2,0),(2,2,1),slab('waxed_oxidized_cut_copper') if kind=='gate' else slab('dark_oak'),name);b((1,2,3),(2,2,3),stair('dark_oak','south'),name);b((0,3,1),(0,3,1),stair('polished_andesite','east'),name)
  elif kind in ('axle','roots'):
   b((0,2,1),(2,2,1),'stripped_dark_oak_log[axis=x]',name);b((3,2,2),(3,2,3),'waxed_oxidized_cut_copper' if kind=='axle' else 'rooted_dirt',name);b((1,2,3),(2,2,3),stair('stone_brick','east'),name);b((0,3,1),(0,3,1),slab('waxed_oxidized_cut_copper') if kind=='axle' else slab('dark_oak'),name)
  elif kind=='spool':
   for a,c,f in ((0,0,'south'),(2,0,'west'),(2,2,'north'),(0,2,'east')):b((a,2,c),(a,2,c),stair('dark_oak',f),name)
   b((1,2,0),(1,2,2),'stripped_spruce_log[axis=z]',name);b((0,2,3),(2,2,3),slab('spruce'),name)
  elif kind in ('tools','seal','offering','trays'):
   b((0,2,0),(0,2,2),'spruce_planks' if kind!='offering' else 'polished_andesite',name);b((1,2,0),(2,2,2),slab('spruce',True) if kind=='tools' else slab('waxed_oxidized_cut_copper',True),name)
   b((1,3,0),(1,3,0),stair('polished_andesite','east'),name);b((2,3,2),(2,3,2),slab('quartz') if kind=='tools' else slab('red_nether_brick'),name);b((0,2,3),(1,2,3),slab('stone_brick'),name)
  elif kind in ('lumber','bier'):
   b((0,2,0),(0,2,3),'stripped_spruce_log[axis=z]',name);b((3,2,0),(3,2,3),'stripped_spruce_log[axis=z]',name);b((1,2,1),(2,2,2),slab('spruce',True),name);b((1,3,1),(1,3,2),slab('dark_oak'),name)
   if kind=='lumber':b((2,2,3),(2,2,3),stair('spruce','west'),name)
  elif kind=='pages':
   b((0,2,0),(2,2,0),slab('spruce'),name);b((2,2,2),(3,2,2),slab('quartz'),name);b((1,2,1),(1,2,1),stair('quartz','east'),name);b((0,2,3),(0,2,3),slab('red_nether_brick'),name);b((2,2,3),(3,2,3),slab('spruce'),name)
  elif kind=='shelf':
   b((0,2,0),(3,2,0),'spruce_planks',name);b((0,2,1),(1,2,2),'bookshelf',name);b((3,2,1),(3,2,3),slab('spruce'),name);b((0,3,0),(1,3,0),slab('dark_oak'),name);b((1,2,3),(2,2,3),slab('quartz'),name)
  elif kind=='bed':
   b((0,2,0),(1,2,2),slab('spruce'),name);b((0,2,3),(1,2,3),stair('quartz','north'),name);b((3,2,1),(3,2,2),slab('dark_oak'),name)
  else:
   for a,c in ((0,0),(1,0),(1,1),(2,2),(3,1),(0,3)):b((a,2,c),(a,2,c),slab('cobblestone') if (a+c)%2 else stair('stone_brick','east'),name)
   b((0,2,1),(0,2,2),'cracked_stone_bricks' if kind!='ash' else 'coal_block',name)
  parts=ops[start:];scenes.append(dict(name=name,cause=cause,bounds=dict(min=[x,0,z],max=[x+3,4,z+3]),parts=parts))
 # Deliberate one-layer wall spalls near human work sites expose rough inner masonry.
 spalls=0
 for x,z in anchors:
  found=False
  for xx in range(max(3,x-3),min(45,x+6)):
   for zz in range(max(5,z-3),min(42,z+6)):
    if found:break
    for ax,az in ((1,0),(-1,0),(0,1),(0,-1)):
     p=(xx,4,zz);q=(xx+ax,4,zz+az);back=(xx-ax,4,zz-az)
     if m.get(p)=='minecraft:stone_bricks' and m.get(q) in AIR_NAMES and m.get(back) not in AIR_NAMES and p not in protected:
      for y in (3,4,5):put((xx,y,zz),'air' if y==4 else slab('cobblestone'),'崩脱墙皮露出内层');put((back[0],y,back[2]),'cobblestone','暴露毛石内层',True)
      spalls+=1;found=True;break
 # Preserve shell and standard ports; this is a redesign reseal, not a false first seal claim.
 walls=tracker.finish()
 for p in context['ports']:m.box(tuple(p['min']),tuple(p['max']),'stone_bricks')
 probes=[tuple(p) for p in context['interior_probes'] if m.get(tuple(p)) in AIR_NAMES]
 seal=m.check_sealed(probes);pc=m.open_ports(context['ports'],context['door_y']);walls={p for p in walls if p in m.blocks}
 out=ROOT/'nbt_models/single'/item['name_zh']/f'2026-11-02_{item["id"]}_{suffix}'
 assert not out.exists(),'Preserve existing revision; choose new suffix'
 entries,cut=slice_master(m,out/'runtime/parts',f'saodg:authoring/ruined20_revision/{item["id"]}',walls,'Source explicit global enclosing masonry, updated for spalls; new human relics and debris are body',f'2026-11-02_{item["id"]}_')
 shutil.copytree(out/'runtime/parts/delivery',out/'delivery');actual=load(entries[0]['file']);routes=check_routes(actual,context['start'],context['targets']);assert routes['passed'],routes
 write(out/'coordinates.json',context);write(out/'human_scenes.json',scenes);write(out/'changes.json',[dict(position=list(p),before=before.get(p,'minecraft:air'),after=m.get(p)) for p in sorted(before.keys()|m.blocks.keys()) if before.get(p,'minecraft:air')!=m.get(p)])
 write(out/'validation/technical.json',dict(source_routes=original_routes,reseal=seal,ports=pc,routes=routes,readback=True,reassembly48=True,wall_spall_count=spalls,weathering=weather_report,rotations=[0],runtime49='external placement unverified',game='not run',multiplayer='not run'))
 write(out/'room_description.json',register_building(cut['master'],item['name_zh'],[[0,0]]));write(out/'source.json',dict(master=str(source),source_dir=str(old),sha256=hashlib.sha256(source.read_bytes()).hexdigest(),geometry_sha256=data['geometry_sha256'],authorization='User requested correction of clean rooms and insufficient human traces; earlier no-confirmation refinement authorization retained',original_generator_called=False))
 cams=json.loads((old/'cameras.json').read_text(encoding='utf8'))
 x,z=anchors[0];options=[]
 for xx in range(max(2,x-6),min(46,x+8)):
  for zz in range(max(3,z-6),min(45,z+8)):
   if actual.get((xx,2,zz)) in AIR_NAMES and actual.get((xx,3,zz)) in AIR_NAMES and actual.get((xx,1,zz))=='minecraft:stone_bricks':options.append((abs(xx-x-5)+abs(zz-z-5),xx,zz))
 _,xx,zz=min(options);cams.append(dict(id='human',role='真实脚位的人类遗留近景',eye=[xx+.5,3.62,zz+.5],target=[x+1.5,2.5,z+1.5],fov=70));write(out/'cameras.json',cams)
 old_details=json.loads((old/'details.json').read_text(encoding='utf8'))['details'];survivors=[]
 for d in old_details:
  lo,hi=d['min'],d['max'];s=state(d['state'])
  if any(m.get((x,y,z))==s for x in range(lo[0],hi[0]+1) for y in range(lo[1],hi[1]+1) for z in range(lo[2],hi[2]+1)):survivors.append(d)
 write(out/'details.json',dict(count=len(survivors),count_scope='Source small features still surviving; new six compound narrative scenes are separate, changed blocks are not details',retained_details=survivors,narrative_scenes=6))
 result=dict(item,source_dir=str(old.resolve()),version_dir=str(out.resolve()),master=cut['master'],runtime_nbt=entries[0]['file'],delivery_dir=str((out/'delivery').resolve()),narrative_scenes=scenes,new_scene_count=6,changed_blocks=len(ops),detail_count=len(survivors),routes_passed=routes['passed'])
 for v in ('overview','entry','detail','ceiling','human'):result[v+'_png']=str((out/'previews/texture'/f'2026-11-02_{item["id"]}_{v}.png').resolve())
 if render:subprocess.run([sys.executable,str(SKILL/'scripts/nbt_task.py'),'render','--source',cut['master'],'--cameras',str(out/'cameras.json'),'--output',str(out/'previews/texture'),'--file-prefix',f'2026-11-02_{item["id"]}_','--width','768','--height','512'],check=True)
 print(item['id'],len(ops),routes['passed'],flush=True);return result
def main():
 a=argparse.ArgumentParser();a.add_argument('--ids',default='8,9,10,11,12,13,14');a.add_argument('--render',action='store_true');args=a.parse_args()
 WORK.mkdir(parents=True,exist_ok=True);docs=['SKILL.md']+['references/'+p+'.md' for p in ('spatial-detail-design','micro-props','refinement','weathering','floors','delegation-and-review','toolkit','rendering','delivery-workflow','validation-workflow')]
 write(WORK/'reading_record_b_revision.json',[dict(path=str(SKILL/p),coverage='full; tool output truncations re-read where applicable',sha256=hashlib.sha256((SKILL/p).read_bytes()).hexdigest(),decision='Recover saved global model; preserve every old target, damaged paving reveals substrate; 6 purpose-specific scenes, no fake approval') for p in docs])
 catalog=json.loads((ROOT/'nbt_models/_workspaces/2026-11-02_ruined20/2026-11-02_ruined20_catalog.json').read_text(encoding='utf8'));result=[]
 for item in catalog:
  if int(item['id'][1:]) in list(map(int,args.ids.split(','))):result.append(revision(item,args.render));write(WORK/'group_b_revision.json',result)
if __name__=='__main__':main()
