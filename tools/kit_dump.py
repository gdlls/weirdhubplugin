import sys, io, json, yaml

class Loader(yaml.SafeLoader):
    pass

def unknown(loader, tag_suffix, node):
    if isinstance(node, yaml.MappingNode):
        return loader.construct_mapping(node, deep=True)
    if isinstance(node, yaml.SequenceNode):
        return loader.construct_sequence(node, deep=True)
    return loader.construct_scalar(node)

Loader.add_multi_constructor('', unknown)

FLAGS = ['displayName','icon','color','mapDamaging','requiresIsolation','isolationRadius',
         'barrierEnabled','arenaShape','floorY','floorThickness','showHp','naturalRegen',
         'hungerLocked','expAbsorption','attributeSwap','shieldStun','undying',
         'voidEliminationEnabled','voidY','layout']

def short(it):
    if it is None:
        return None
    if not isinstance(it, dict):
        return str(it)
    return it

def sig(path):
    with io.open(path, encoding='utf-8') as f:
        data = yaml.load(f, Loader=Loader) or {}
    if not isinstance(data, dict):
        raise ValueError(f"Expected mapping in {path}")
    out = {}
    for kid, sec in data.items():
        if not isinstance(sec, dict):
            continue
        d = {'flags': {k: sec.get(k) for k in FLAGS if k in sec}}
        d['armor'] = [short(x) for x in (sec.get('armor') or [])]
        d['items'] = [short(x) for x in (sec.get('items') or [])]
        d['offHand'] = short(sec.get('offHand'))
        out[kid] = d
    return out

if __name__ == '__main__':
    if len(sys.argv) < 3 or len(sys.argv) > 4:
        sys.stderr.write("Usage: kit_dump.py <kits_a.yml> [kits_b.yml] <out.pkl>\n")
        sys.exit(2)
    a = sig(sys.argv[1])
    b = sig(sys.argv[2]) if len(sys.argv) == 4 else None
    out_pkl = sys.argv[3] if len(sys.argv) == 4 else sys.argv[2]
    print(json.dumps({'kits_a': list(a), 'kits_b': list(b) if b is not None else None}, ensure_ascii=False))
    import pickle
    with open(out_pkl, 'wb') as f:
        pickle.dump({'a': a, 'b': b}, f)
