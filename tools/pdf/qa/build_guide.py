from pathlib import Path
from xml.sax.saxutils import escape
import json
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.lib.styles import getSampleStyleSheet,ParagraphStyle
from reportlab.lib.enums import TA_LEFT
from reportlab.lib import colors
from reportlab.lib.pagesizes import A4
from reportlab.platypus import SimpleDocTemplate,Paragraph,Spacer,Table,TableStyle,PageBreak,Image,KeepTogether
ROOT=Path(__file__).resolve().parent.parent
pdfmetrics.registerFont(TTFont('CN','C:/Windows/Fonts/msyh.ttc'))
pdfmetrics.registerFont(TTFont('CNBold','C:/Windows/Fonts/msyhbd.ttc'))
styles=getSampleStyleSheet()
styles.add(ParagraphStyle(name='CNBody',fontName='CN',fontSize=10.7,leading=17,spaceAfter=7,wordWrap='CJK'))
styles.add(ParagraphStyle(name='CNHead',fontName='CNBold',fontSize=19,leading=26,spaceAfter=13))
styles.add(ParagraphStyle(name='CNSub',fontName='CNBold',fontSize=12,leading=18,spaceBefore=10,spaceAfter=6))
styles.add(ParagraphStyle(name='CNTitle',fontName='CNBold',fontSize=25,leading=34,spaceAfter=12))
styles.add(ParagraphStyle(name='SmallCN',fontName='CN',fontSize=8.5,leading=13,textColor=colors.HexColor('#566475'),spaceAfter=6,wordWrap='CJK'))
styles.add(ParagraphStyle(name='CellCN',fontName='CN',fontSize=9.2,leading=14,wordWrap='CJK'))
styles.add(ParagraphStyle(name='CellHead',fontName='CNBold',fontSize=9.2,leading=14,textColor=colors.white,wordWrap='CJK'))
story=[];plain=[]
def p(text,style='CNBody'):
 story.append(Paragraph(escape(text).replace('\n','<br/>'),styles[style]));plain.append(text)
def h(text):p(text,'CNHead')
def sub(text):p(text,'CNSub')
def step(number,text):p(str(number)+'　'+text)
def table(headers,rows,widths):
 data=[[Paragraph(escape(x),styles['CellHead']) for x in headers]]+[[Paragraph(escape(str(x)),styles['CellCN']) for x in row] for row in rows]
 t=Table(data,colWidths=widths,hAlign='LEFT',repeatRows=1)
 t.setStyle(TableStyle([('BACKGROUND',(0,0),(-1,0),colors.HexColor('#284b4b')),('VALIGN',(0,0),(-1,-1),'TOP'),('LEFTPADDING',(0,0),(-1,-1),8),('RIGHTPADDING',(0,0),(-1,-1),8),('TOPPADDING',(0,0),(-1,-1),7),('BOTTOMPADDING',(0,0),(-1,-1),7),('ROWBACKGROUNDS',(0,1),(-1,-1),[colors.HexColor('#f2f6f5'),colors.white]),('LINEBELOW',(0,0),(-1,0),.5,colors.HexColor('#284b4b')),('LINEBELOW',(0,1),(-1,-1),.3,colors.HexColor('#dce4e4'))]))
 story.append(t);story.append(Spacer(1,8));plain.append(' | '.join(headers));plain.extend(' | '.join(map(str,row)) for row in rows)
def new():story.append(PageBreak());plain.append('\n'+'='*30+'\n')

p('建筑组工作台使用说明','CNTitle')
p('适用于 SAODG 建筑细节调整台　2026 年 11 月 2 日','SmallCN')
p('这份说明给负责看图、换材质、做旧和修改建筑的组员使用。你不需要写代码。跟着按钮操作，就能保存一份新的建筑版本。')
sub('先记住这四件事')
table(['你点的按钮','实际得到什么'],[
('保存调整设置','一份 JSON 设置文件。用来恢复比例、方块搭配和范围。不是可导入游戏的建筑。'),
('生成修改方案','一份操作清单和估算。普通调参可以先不点，主要交给工具负责人处理。'),
('导出建筑下一版','真正输出主模型、NBT 切片和相关文件。导出前要先看当前效果。'),
('保存这条意见','把当前图片上的文字意见和位置标记存下来。不会自动替你修改建筑。')],[113,398])
sub('第一次使用照着做')
step(1,'打开负责人提供的工作台。首次用自己的电脑，先让负责人准备好程序环境和建筑库。')
step(2,'在“查找建筑”中输入中文名，从“建筑文件”选择“中文名-形状”。需要时点“打开建筑和预览图”。')
step(3,'进入左侧的“方块混搭”，勾选“启用”。例如原方块选“石砖”，把覆盖比例先设为 10%。')
step(4,'确认“调参后自动预览”已勾选。停止操作约 1.4 秒后开始计算；建筑大时还要多等一会。')
step(5,'用“看原建筑”和“看调整效果”来回比较。看清楚后，先保存设置，再点“导出建筑下一版”。')
step(6,'在“方案与运行详情”中看新版本保存位置，把整个新版本文件夹交给负责人。')
p('如果只是调比例、换方块，不用给 AI 写提示词。网页处理不了的结构需求，再通过图片意见说明。','SmallCN')
new()

h('02 打开工作台并认识页面')
sub('怎么打开')
p('本机已安装好程序时，到 SAODG 的 .agents/skills/minecraft-nbt-modeler 文件夹，双击“启动网页细节控制台.cmd”。浏览器通常会自动打开。启动后不要关掉承载服务的窗口；关掉后页面就不能继续计算。')
p('负责人已经在你的电脑上打开服务时，直接用他提供的当前地址即可。地址可能变化，不要死记端口号。127.0.0.1 表示“这台电脑”，不是一个发给同事后人人都能打开的网站。')
image=Path('D:/Documents/Coding/Game/Minecraft/SAODG/nbt_models/_migration/library-webpage.png')
if image.exists():
 from PIL import Image as PILImage
 with PILImage.open(image) as im:w,height=im.size
 story.append(Image(str(image),width=511,height=511*height/w));story.append(Spacer(1,5))
 p('页面示意　以实际页面上的按钮文字为准。小图只用于认位置，不需要读清图中每个数字。','SmallCN')
table(['位置','用来做什么'],[
('左上','选建筑、搜索中文名、切换历史版本。'),('左侧中间','换材质、做旧、框选范围、取材、局部结构编辑。'),('右上和右中','切图片、看 3D、看范围框、比较原稿和调整效果。'),('右下','给当前图片写修改意见。输入框上方会写清对应建筑和图片。'),('信息按钮','查看详细解释、统计和保存位置。平时不用一直展开。')],[90,421])
new()

h('03 换材质和直接在三维里取材')
sub('例子 少量石砖变成苔石砖')
step(1,'在“方块混搭”中勾选“启用”。“要替换的原方块”选“石砖”。')
step(2,'“原方块中有多少参与混搭”先填 10%。这表示只让一部分匹配的石砖参与处理，不是全房间有 10% 变苔。')
step(3,'材质列表填“石砖 7 份、裂纹石砖 2 份、苔石砖 1 份”。参与混搭的方块按 70%、20%、10% 分配。份数不用凑到 100。')
step(4,'想要分散的小变化，选“零散混搭”；想要一片一片的变化，选“成片混搭”。先看预览，再决定要不要加大比例。')
p('按整体强度 100%、零散混搭举例：如果有 1000 块符合范围的石砖，大致有 100 块参与混搭，其中约 70 块保持石砖、20 块变裂纹石砖、10 块变苔石砖。随机结果和保护区会让数量有所变化。')
sub('不会找方块时 用三维取材')
step(1,'点“打开 3D”，再点“3D 取材”。')
step(2,'直接点击建筑上想用的方块。黄色框表示取材位置，左侧显示名称、状态和坐标。点空白处不会取到方块。')
step(3,'在左侧选择用途，例如“精确换块的原方块”或“精确换块的目标”，再点“填入所选位置”。想加入混搭列表，就点“加入混搭材质”。')
p('“保留朝向、半砖等状态”勾选时，会连楼梯朝向、半砖类型等状态一起带过去。只想用方块种类时取消勾选。取材本身不会改动参数，要点“填入”或“加入”才会生效。')
sub('下拉列表怎么用')
p('输入中文名或方块 ID，列表会跟着筛选。点击输入框右侧的下拉箭头可展开；方向键上下选择，Tab 或回车确认，Esc 收起。需要多种原方块时，用英文分号 ; 分开。')
sub('其他材质工具')
table(['工具','适合什么时候'],[('精确换块','指定方块统一换成另一种。匹配范围内全部替换，保留保护区，不受整体强度影响。先换块，再混搭和做旧。'),('长苔与裂纹','让表面增加苔痕或开裂效果。先用小比例，避免整片颜色太花。'),('建筑取材','查看当前建筑已经用过哪些方块，点“加入混搭”可直接复用。'),('撤销参数和重做参数','撤回当前页面的参数修改。不是撤销已经导出的建筑文件；刷新前先保存设置。')],[114,397])
new()

h('04 只改一小块区域')
p('先选范围，再开结构工具。刚开始先拿一小块区域试，不要一上来改整座建筑。')
sub('用白模三视图框选')
step(1,'进入“修改范围”，点“白模三视图框选范围”。三张白模图会出现在左侧，右边 3D 仍可以操作。')
step(2,'在俯视图拖出一个框，确定 X 和 Z，也就是平面上的范围。')
step(3,'再在正视图或侧视图拖框，调整 Y，也就是高度。每张图会修改它标出的两个轴，另一个轴保留。')
step(4,'看右边绿色范围框，确认你框住的是正确位置。需要微调时，直接改 XYZ 起点和终点。选择局部后，“整座建筑”会取消勾选。')
p('绿色框表示修改范围；黄色框表示刚取材的方块，两者不是同一个用途。“范围框”勾选可以控制绿色框显示。框选只确定范围，本身不会填方块或挖空。')
sub('三维怎么转动')
table(['鼠标操作','效果'],[('左键拖动','旋转观察角度。开启取材时，左键点击用于取材。'),('中键按住拖动','平移画面，让建筑向左、右、上、下移动。'),('滚轮','放大或缩小。'),('只显示到第几层','临时隐藏高处，方便看内部。不会真的删除屋顶。')],[130,381])
sub('局部结构编辑四种操作')
table(['操作','会发生什么'],[('填充区域','把选中的范围填成指定方块。会影响选区里原有的内容。'),('挖空区域','把选中范围改为空气。'),('保留外壳 挖空内部','按填写的厚度保留外壳，清空内部。尺寸必须能容得下外壳和内部空间。'),('移动构件','按照 X、Y、Z 偏移移动选区里的方块。原位置会清空，目标位置需要腾空。')],[130,381])
p('这些工具必须明确选择局部范围。遇到“触及保护区”“目标已有方块”“超出边界”，先缩小或调整选区，不要取消门口和通路保护。','SmallCN')
new()

h('05 保存设置和导出真正的建筑')
sub('保存左侧设置')
step(1,'展开“效果文件保存位置与名称”。')
step(2,'点“选择文件夹…”或填写完整路径，然后点“使用此位置”。这个位置会被记住。')
step(3,'填写容易认的效果名称，例如“抄经院 轻度长苔”。')
step(4,'点“保存调整设置”。完成后会得到一份 JSON。以后点“读取调整设置”，选择这份 JSON 即可恢复。')
p('设置文件主要记录比例、方块搭配、范围、随机编号和工具开关，以及它对应的源建筑位置。它不等于完整建筑，也不会把浏览器页面和当前旋转角度一起保存。把设置交给别人时，还要让对方拿到对应的源建筑文件夹；只发 JSON，对方可能找不到原稿。')
sub('导出下一版建筑')
step(1,'点“更新效果预览”，等计算完成。确认右边确实是这次设置的效果。')
step(2,'点“导出建筑下一版”。如果提示设置与预览不一致，先更新预览，再导出。')
step(3,'完成后展开“方案与运行详情”，查看“已保存下一版”的实际位置。不要凭自己猜的目录找文件。')
step(4,'交付时发整个新版本文件夹，保留原有层级。不要只发一张截图，也不要只拿一片 NBT 当整间房。')
table(['新版本里的东西','普通组员怎么理解'],[('master 里的 .json.gz','完整建筑主稿，供工具继续编辑。请保留。'),('runtime/parts 里的 .nbt','完整切片，可能有一片或多片。由负责人按清单导入。'),('delivery 里的 body 和 walls 文件','分开的主体和墙体制作层。不要随意单独覆盖到现有建筑。'),('coordinates 和 cameras 等 JSON','配套的坐标、观察角度、设置和检查记录。一起交付。')],[160,351])
p('修改意见放在建筑工作文件夹下的“修改意见”目录，不一定在新版本文件夹内。需要交接意见时，把意见文件也一起发过去。')
p('正式建筑保存在 SAODG/nbt_models/形状/中文房间名 下的新版本目录。导出会保留旧版。新的 NBT 不会自动进入游戏或房间池，交给负责人检查后再接入。','SmallCN')
new()

h('06 留修改意见和给豆包说明需求')
sub('只在需要结构修改时留言')
p('“楼梯挪到右边”“拱顶加高两格”“门边保留三格通路”这类需求适合留言。只调苔痕比例、换材质，直接用左侧工具就够了。左侧“效果备注”只是记录文字，不会自动让 AI 施工。')
step(1,'先选择要说的图片。需要时点“看图与提意见”，回到图片模式。')
step(2,'确认留言框上方写的是正确建筑和图片。点击大图，可给下一条意见带上位置标记。')
step(3,'写清“哪里、改什么、保留什么”。例如：“标记处的坑缩小到两格，保留右侧三格宽通路。”')
step(4,'点“保存这条意见”。页面上只是出现新标记，还不代表已经保存。')
step(5,'要交给别人时，点“下载这张图的修改意见”。导出的内容包含已经保存的文字和位置。')
sub('怎么引用已经保存的效果文件')
p('先把效果 JSON 保存到左侧指定的文件夹。在留言框输入 @，接着输入文件名；用方向键选文件，按 Tab 确认。出现文件引用标签后，再保存意见。新保存的文件搜不到时，点“刷新 @ 文件”。文件放在别的目录时，先把左侧默认保存文件夹切到那里。')
p('修改意见默认放在对应建筑工作文件夹的“修改意见”下。标记是图片上的位置，不是游戏方块坐标。意见显示“已解决”，只表示留言状态改了，不证明建筑真的改完。')
sub('可以直接复制给豆包或工具负责人')
p('我在使用 SAODG 建筑细节调整台。\n建筑名称：______\n原版本路径：______\n我想改成：______\n必须保留：______\n效果设置 JSON：______\n修改意见文件：______\n\n请先分清这是参数设置、图片意见还是完整建筑数据。不要把设置 JSON 改个后缀就当成 NBT。如果缺原稿或配套文件，请直接告诉我缺什么；不要猜文件路径。需要转换时，使用项目现有转换工具，另存下一版，并保留检查结果。')
p('豆包或其他 AI 只能读取你实际提供的文件。文字里写了一个本机路径，不代表对方就拿到了这个文件。发需求时，把相关文件一起传过去。','SmallCN')
new()

h('07 遇到问题先看这里')
table(['你遇到的情况','先这样处理'],[
('右边还是原建筑','确认工具已勾选“启用”，比例不是 0，原方块选对了。点“更新效果预览”，再点“看调整效果”。'),
('换方块了却没变化','检查选区里是否真的有这种原方块。可先用“3D 取材”取一个确定存在的方块，再填入来源。'),
('滑块调小 旧化没有消失','预览从所选原稿重新计算；原稿里本来就有的坑和旧化，不会被滑块反向修好。要消除旧效果，选择更早的版本。'),
('导出按钮不能用或导出失败','先更新当前效果。报保护区、数量上限或边界问题时调整范围和设置；报缺配套文件、墙体归属或不支持的方块检查时，把报错和版本位置交给负责人。'),
('没有图片 只有空白','可能这个版本还没出图。点“打开 3D”，或点“为原建筑生成预览图”。生成新图可能需要等待。'),
('取材时不能旋转','取材模式把左键点击留给选方块。点“结束取材”后再旋转；取材时中键平移仍可用。'),
('页面卡顿','先关“调参后自动预览”，少量调整后手动更新。需要看形状时用“简易 3D”，看材质时用“材质 3D”。不用时关闭 3D。'),
('刷新后设置不见了','未保存的页面编辑和参数撤销历史不会可靠地跨刷新保留。用“读取调整设置”打开之前保存的 JSON。'),
('列表里找不到旧建筑','勾选“显示较早版本”，再用中文名、日期或路径搜索。bugged 是待核对区域，不在普通列表中自动展示。'),
('同事打开网址却连不上','127.0.0.1 只能访问自己的电脑。请负责人提供本机启动方式或另行安排访问，不是把本机网址转发过去就能用。')],[134,377])
sub('交付前最后核对')
p('建筑名和版本选对了；看过原稿与调整效果的对比；设置 JSON 已保存；新版本已成功导出；交付的是整份新版本文件夹；特殊改动和未解决报错已经说明。')
p('记不住所有按钮也没关系：先选对建筑，做小范围试改，看清效果，再保存设置和导出下一版。')

W,H=A4
def footer(canvas,doc):
 canvas.setStrokeColor(colors.HexColor('#dce4e4'));canvas.line(42,32,W-42,32)
 canvas.setFont('CN',8);canvas.setFillColor(colors.HexColor('#566475'));canvas.drawString(42,20,'SAODG 建筑组工作台使用说明  2026年11月2日');canvas.drawRightString(W-42,20,str(doc.page))
file=ROOT/'建筑组工作台使用说明_2026-11-02.pdf'
doc=SimpleDocTemplate(str(file),pagesize=A4,rightMargin=42,leftMargin=42,topMargin=38,bottomMargin=43,title='SAODG 建筑组工作台使用说明',author='SAODG')
doc.build(story,onFirstPage=footer,onLaterPages=footer)
(ROOT/'建筑组工作台使用说明_2026-11-02.txt').write_text('\n\n'.join(plain),encoding='utf-8-sig')
print(file)
