import urllib.request as u,re,json,collections,html
from pathlib import Path
root=Path('app/src/main/assets')
s=json.load(u.urlopen('https://api.steampowered.com/ISteamNews/GetNewsForApp/v2/?appid=1954420&count=1000',timeout=30))['appnews']['newsitems']
d=u.urlopen('https://www.mahjong-jp.com/js/index.440b96ad.js',timeout=20).read().decode()
def labels(n):return dict(re.findall(r'p(\d+):"([^"]+)"',d.split('character:{p2:')[n].split('},')[0]))
en,zh=labels(2),labels(4)
cn='一色清美 三宅环奈 东方凪 五十岚纱子 九鬼莲心 天海汐月 天宫健一 雀丸 五月女百合香 赤羽雅典娜 夏海真凛 五月女直哉 深濑爱丽丝 梅妮亚 AU.RO.RA 不二一气 白羽飞鸟 原道雪 音无郁子 榎宫澪 小仓奏 不破真昼 犬饲阳菜 立花薰 钰烛 萌木原葵 风间雫 艾尔茜 如月璃纱 冷泉绘芽子 森流歌 白子&黑子 银 翡月 洛蕾莱 薇乐 艾拉 崔孝琳 塞拉菲娜 刃椿 空蝉月海 希瓦尼 米雷耶 琼仙 御华柊 西园寺洛琪娅 薄井铃音 俞秀恩'.split()
keys=[3,7,11,15,19,23]+list(range(28,193,4));assert len(keys)==len(cn)
roles={en[str(i)]:n for n,i in zip(cn,keys)}
slots={'Tabletop':'桌布','Tiles':'牌背','Lobby Background':'大厅背景','Lobby BGM':'大厅音乐','In-Game BGM':'对局音乐','Riichi BGM':'立直音乐','Winning Animation':'和牌特效','Call Indicator':'鸣牌提示','Touch Effect':'点击特效','Riichi Animation':'立直特效','Table Frame':'牌桌边框','Riichi Stick':'立直棒','Special Emote':'表情','Avatar':'头像','Avatar Frame':'头像框','Title':'称号','Hand':'手部','Tiles (Front)':'牌面'}
x=collections.defaultdict(dict)
for a in s:
 if a['feedname']!='steam_community_announcements':continue
 for v in re.split(r'[\n◆■●]|\[[^\]]{1,150}\]',html.unescape(a['contents'])):
  line=v.strip().lstrip('▼★●✧•▶►✦ ').split('CV')[0].strip(' (\\\t（').replace('‑','-').replace('（','(').replace('）',')'); pair=re.split(r'\s+[-–—]\s+|・',line,1)
  if len(pair)!=2:continue
  group=pair[0].replace('Animated ','').replace(' (Animated)','').strip();name=pair[1].split(' (Obtainable')[0].strip(' \\');
  if group not in roles and group not in slots:continue
  if not 2<=len(name)<52 or any(i in name for i in ['<','[','http','©','※','\t',']','◆']):continue
  sig=name.lower().replace(' (sp)','').replace('(sp)','').strip();
  if sig not in x[group] or '(SP)' in name:x[group][sig]=(name,a['gid'])
lines=[]
for (eng,role),i in zip(roles.items(),keys):
 lines.append(('R',role,eng,zh[str(i)],zh[str(i+2)]))
 print(role,','.join(a[0] for a in x[eng].values()))
 for name,gid in x[eng].values():lines.append(('S',role,name,gid))
for k,slot in slots.items():
 for name,gid in x[k].values():lines.append(('D',slot,name,gid))
print(collections.Counter(a[0] for a in lines));print([a for a in lines if a[0]=='D' and (len(a[2])>30 or any(i in a[2] for i in [':','!','/','*']))][:25]);
(root/'catalog.tsv').write_text(''.join('\t'.join(a)+'\n' for a in lines));
for item in [a for a in s if '・' in a['contents'] and 'CV' in a['contents'] and len(a['contents'])<650][:2]:print(item['title'],item['contents'][:320]);
