"""Coarse road corridors for offscreen relief. Source: the bundled Futian street columns."""
import gzip
import json
import struct
from pathlib import Path

root = Path(__file__).resolve().parents[1]/'src/main/resources/data/blacklight/city/futian'
palette = [p['Name'] for p in json.loads((root/'map.json').read_text('utf8'))['palette']]
paving = {'minecraft:'+n for n in ('gray_concrete_powder','gray_concrete','cyan_terracotta','white_concrete')}
width = 360
samples = bytearray(width*308)
for path in root.glob('*.bin.gz'):
    cx,cz = map(int,path.name.split('.')[0].split('_'))
    raw = gzip.decompress(path.read_bytes()); off=4
    for i in range(256):
        count, = struct.unpack_from('>H', raw, off); off+=2
        surface='';height=63
        for y,n,k in struct.iter_unpack('>HHH',raw[off:off+count*6]):
            if palette[k]!='minecraft:air':surface=palette[k];height=y+n-1
        off+=count*6
        if height<=68 and surface in paving:samples[(cz*4+(i//16)//4)*width+cx*4+(i%16)//4]+=1
(root.parent/'relief_roads.bin').write_bytes(bytes(int(n>=4) for n in samples))
