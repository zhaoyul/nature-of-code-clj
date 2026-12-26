"""Render the trusted notebook cells exported by scripts/offline_cells.clj."""
from pathlib import Path
from html import escape as h
from urllib.parse import quote
import json, re, shutil, subprocess

root = Path('offline')
root.mkdir(exist_ok=True)
for name in ('answers.html','force-lab.html'):
    shutil.copy(name, root/name)
shutil.copytree('public/js/images', root/'js/images',dirs_exist_ok=True)
for name in ('sketch.html','noc.js'):
    shutil.copy(Path('public/js')/name,root/'js'/name)
answers = {a['id']:a for a in json.loads(Path('answers.html').read_text().split('application/json">')[1].split('</script>')[0])}
css = """
*{box-sizing:border-box}body{margin:0;color:#203635;background:#fbfbf7;font:17px/1.85 system-ui,"PingFang SC",sans-serif;overflow-wrap:anywhere}
main,nav{max-width:820px;margin:auto;padding:18px 24px}nav{display:flex;gap:18px;flex-wrap:wrap;font-size:14px;padding:10px 24px}
header{position:sticky;top:0;background:#f0f5ed;border-bottom:1px solid #cfdbd6;z-index:1}
a{color:#096b62;text-underline-offset:4px}h1,h2,h3{line-height:1.45;scroll-margin-top:94px}h1{font-size:30px}h2{margin-top:42px}img{display:block;max-width:100%;height:auto;margin:auto;max-height:82vh}
pre,code{font:14px/1.65 Menlo,monospace}code{background:#e6efe8;border-radius:4px;padding:2px 4px}pre{white-space:pre;overflow:auto;padding:17px;border-radius:9px;background:#183438;color:#effaf4;max-height:560px}pre code{background:none;padding:0}.result{background:#e3f0e9;color:#143f32;max-height:360px}details{background:white;border-left:3px solid #168477;margin:12px 0;padding:10px 15px}summary{cursor:pointer;font-weight:600;color:#14554b}
iframe{display:block;border:1px solid #cadbd1;border-radius:12px;margin:20px auto;width:100%;background:white}
table{display:block;overflow:auto;border-collapse:collapse;font-size:15px}th,td{border:1px solid #cadbd1;padding:6px 10px;text-align:left}th{background:#e6efe8}blockquote{margin:1em 0;padding-left:1.2em;border-left:3px solid #c9d9cc}math[display=block]{overflow:auto;padding:10px}
.links{display:grid;grid-template-columns:repeat(auto-fit,minmax(210px,1fr));gap:8px}.links a{padding:10px 12px;background:#edf4ee;border-radius:8px;text-decoration:none}
@media(max-width:600px){main,nav{padding:10px 14px}body{font-size:16px}nav{gap:10px}pre{padding:10px}}
"""
def pre(s,kind=''):
    return f'<pre class="{kind}">{h(s.strip())}</pre>'
def solution(i):
    a=answers[i]
    return f'<details id="q{i}"><summary>参考答案　{i}　{h(a["title"])}</summary><p>{h(a["answer"])}</p>'+pre(a['code'])+pre(a['result'],'result')+'</details>'
def block(c):
    kind=c['kind']
    if kind=='links':
        return '<div class="links">'+''.join(f'<a href="{Path(f).stem}.html">{h(t)}</a>' for f,t in c['links'])+'</div>'
    if kind=='answers':return ''.join(map(solution,c['ids']))
    if kind=='lab':return '<iframe title="力的对照实验" src="force-lab.html" height="730" loading="lazy"></iframe>'
    if kind=='source':return '<details><summary>查看本章模型源码</summary>'+pre(c['code'])+'</details>'
    if kind=='table':
        rows=c['rows']
        if not rows:return ''
        return '<table><tr>'+''.join('<th>'+h(k)+'</th>' for k in rows[0])+'</tr>'+''.join('<tr>'+''.join('<td>'+h(str(row.get(k,'')))+'</td>' for k in rows[0])+'</tr>' for row in rows)+'</table>'
    src=pre(c['source'])
    if kind=='result':return src+pre(c['result'],'result')
    if kind=='sketch':
        url='?id='+quote(c['id'])+'&config='+quote(json.dumps(c['config']))
        src='<h3 id="ex'+c['id']+'">'+h(c['id']+' · '+c['title'])+'</h3>'
    elif kind=='scene':
        url='#scene='+quote(json.dumps(c['commands'],ensure_ascii=False,separators=(',',':')))+'&width='+str(c['width'])+'&height='+str(c['height'])
    else:raise ValueError(kind)
    height=c['height']+(225 if kind=='sketch' else 80)
    return src+f'<iframe title="{h(c.get("title","Quil 绘图"))}" loading="lazy" height="{height}" src="js/sketch.html{h(url)}"></iframe>'
def render(path):
    cells=json.loads(path.read_text())
    title=cells[0]['text'].strip('# \n')
    parts=[]
    for i,c in enumerate(cells):
        if c['kind']=='md':
            txt=c['text'].strip()
            if i:txt=txt.removeprefix('# '+title+'\n')
            parts.append(txt)
        else:parts.append(f'<!--noc-cell-{i}-->')
    md='\n\n'.join(parts)
    body=subprocess.run(['pandoc','-f','markdown+tex_math_single_backslash-implicit_figures','-t','html5','--mathml','--wrap=none'],input=md,text=True,capture_output=True,check=True).stdout
    assert body.count('<!--noc-cell-')==sum(c['kind']!='md' for c in cells),path
    body=re.sub(r'<!--noc-cell-(\d+)-->',lambda m:block(cells[int(m[1])]),body)
    out=root/(path.name.split('.')[0]+'.html')
    out.write_text(f'''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>{h(title)}</title><style>{css}</style><header><nav><b>代码本色</b><a href="index.html">全书目录</a><a href="ch02.html#ex2.3">力的实验</a><a href="laboratory.html">实验台</a><a href="answers.html">练习答案</a></nav></header><main>{body}<p><a href="#">回到页首</a></p></main></html>''')
    print(out,flush=True)
for path in sorted(Path('target/offline').glob('*.clj.json')):render(path)
