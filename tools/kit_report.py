import itertools, pickle, io, json, re, sys

if len(sys.argv) < 2:
    sys.stderr.write("Usage: kit_report.py <out.md> [mode: seed|run] [kits.pkl]\n")
    sys.exit(2)

pkl_path = sys.argv[3] if len(sys.argv) > 3 else 'cache/kits.pkl'
with open(pkl_path, 'rb') as f:
    d = pickle.load(f)
A, B = d.get('a') or {}, d.get('b') or {}

def ench(comp):
    e = comp.get('minecraft:enchantments')
    if not e:
        return ''
    if isinstance(e, str):
        try:
            e = json.loads(e)
        except Exception:
            return e
    if not isinstance(e, dict):
        return str(e)
    if 'levels' in e and isinstance(e['levels'], dict):
        e = e['levels']
    order = ['sharpness','sweeping_edge','fire_aspect','knockback','smite','looting',
             'protection','blast_protection','feather_falling','unbreaking','mending',
             'respiration','aqua_affinity','thorns','soul_speed','swift_sneak',
             'depth_strider','frost_walker','efficiency','fortune','silk_touch',
             'power','punch','flame','infinity','multishot','quick_charge','piercing',
             'density','breach','wind_burst','impaling','riptide','loyalty','channeling']
    def key(k):
        n = k.split(':')[-1]
        return (order.index(n) if n in order else 99, n)
    return ','.join(f"{k.split(':')[-1]}{v}" for k, v in sorted(e.items(), key=lambda kv: key(kv[0])))

def pot(comp):
    p = comp.get('minecraft:potion_contents')
    if not p:
        return ''
    if isinstance(p, str):
        try:
            p = json.loads(p)
        except Exception:
            m = re.search(r'potion:"([^"]+)"', p)
            return m.group(1).replace('minecraft:','') if m else p
    if isinstance(p, dict):
        return str(p.get('potion','')).replace('minecraft:','')
    return str(p)

def name(comp):
    for k in ('minecraft:custom_name',):
        v = comp.get(k)
        if isinstance(v, str):
            m = re.findall(r'text:"([^"]*)"', v)
            if m:
                return m[-1] if len(m)==1 else ','.join(m)
    return ''

def extra(comp):
    bits = []
    if 'minecraft:container' in comp:
        c = comp['minecraft:container']
        cnt = c.count('{item:') if isinstance(c, str) else len(c)
        bits.append(f"내용물 {cnt}칸")
    if 'minecraft:charged_projectiles' in comp:
        c = comp['minecraft:charged_projectiles']
        cnt = c.count('count:') if isinstance(c, str) else len(c)
        bits.append(f"장전 {cnt}발")
    if 'minecraft:profile' in comp:
        bits.append("커스텀 머리")
    return '; '.join(bits)

def item_line(it):
    if it is None:
        return None
    if not isinstance(it, dict):
        return str(it)
    iid = str(it.get('id','?')).replace('minecraft:','')
    n = it.get('count', 1)
    comp = it.get('components') or {}
    s = f"{iid}" + (f" x{n}" if n != 1 else '')
    e = ench(comp)
    if e:
        s += f" [{e}]"
    p = pot(comp)
    if p:
        s += f" ({p})"
    nm = name(comp)
    if nm:
        s += f" «{nm}»"
    ex = extra(comp)
    if ex:
        s += f" ({ex})"
    return s

def dump(kid, sec, out):
    f = sec['flags']
    out.append(f"### {kid} — {f.get('displayName')} (icon {f.get('icon')}, color {f.get('color')})")
    flags = []
    for k in ['naturalRegen','hungerLocked','showHp','mapDamaging','requiresIsolation','isolationRadius',
              'barrierEnabled','arenaShape','floorY','floorThickness','undying','voidEliminationEnabled',
              'voidY','attributeSwap','shieldStun','expAbsorption']:
        if k in f:
            flags.append(f"{k}={f[k]}")
    out.append("설정: " + ', '.join(flags))
    armor = [item_line(x) for x in sec['armor']]
    if armor:
        out.append("방어구: " + " / ".join(f"{n}={x}" for n,x in zip(['투구','갑옷','각반','부츠'], armor) if x))
    slots = []
    for i, it in enumerate(sec['items']):
        line = item_line(it)
        if line:
            where = '핫바' if i >= 27 else f"인벤 {i//9+1}행"
            slots.append(f"  - slot {i:2d} ({where} {i%9+1}번째): {line}")
    out.append("인벤토리:")
    out.extend(slots if slots else ["  (없음)"])
    oh = item_line(sec['offHand'])
    out.append("왼손: " + (oh if oh else "(없음)"))
    out.append("")

# differences between file A and file B
def norm_items(sec):
    return [item_line(x) for x in sec['items']], [item_line(x) for x in sec['armor']], item_line(sec['offHand'])

out = []
mode = sys.argv[2] if len(sys.argv) > 2 else 'seed'
if mode == 'run':
    out.append("## run kits dump")
    for kid in A:
        dump(kid, A[kid], out)
else:
    out.append("## seedcheck kits dump")
    for kid in B:
        dump(kid, B[kid], out)

diff = []
seen_b = set()
for kid in A:
    other = 'CRYSTAL' if kid == 'VANILLA' else kid
    if other not in B:
        diff.append(f"[{kid}] missing in B")
        continue
    seen_b.add(other)
    ia, aa, oa = norm_items(A[kid])
    ib, ab, ob = norm_items(B[other])
    fa, fb = A[kid]['flags'], B[other]['flags']
    if ia != ib or aa != ab or oa != ob:
        diff.append(f"[{kid} vs {other}] inventory differs")
        for i, (x, y) in enumerate(itertools.zip_longest(ia, ib)):
            if x != y:
                diff.append(f"  slot {i}: run={x} | seed={y}")
        for i, (x, y) in enumerate(itertools.zip_longest(aa, ab)):
            if x != y:
                diff.append(f"  armor {i}: run={x} | seed={y}")
        if oa != ob:
            diff.append(f"  offHand: run={oa} | seed={ob}")
    for k in fa:
        if k == 'layout':
            continue
        if fb.get(k) != fa.get(k):
            diff.append(f"[{kid}] {k}: run={fa.get(k)} | seed={fb.get(k)}")
for other in B:
    if other not in seen_b:
        diff.append(f"[{other}] missing in A")

out.append("## run vs seedcheck 차이")
out.extend(diff if diff else ["(내용 동일)"])

with io.open(sys.argv[1], 'w', encoding='utf-8') as f:
    f.write('\n'.join(out))
print("written", sys.argv[1], len(out), "lines")
