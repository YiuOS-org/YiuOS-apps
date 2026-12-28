"""Makes src/main/assets/towns.bin from https://download.geonames.org/export/dump/cities1000.zip (GeoNames, CC BY 4.0).
Use: python3 towns.py cities1000.zip ../src/main/assets/towns.bin"""
import gzip, math, struct, sys, zipfile

rows = [line.split('\t') for line in zipfile.ZipFile(sys.argv[1]).read('cities1000.txt').decode().splitlines()]
rows = [r for r in rows if r[7] not in ('PPLX', 'PPLH', 'PPLQ', 'PPLW')]
rows.sort(key=lambda r: float(r[4]))
out = bytearray(struct.pack('>i', len(rows)))
for r in rows:  # south to north: latitude, longitude, size, country, name
    out += struct.pack('>hhB', round(float(r[4]) * 364), round(float(r[5]) * 182), min(255, round(20 * math.log10(max(int(r[14]), 1)))))
# Names stay together, which packs better. Greek places have their usual English letters.
out += '\n'.join(r[2] if r[8] == 'GR' else r[1] for r in rows).encode()
with open(sys.argv[2], 'wb') as file: file.write(gzip.compress(bytes(out), 9, mtime=0))
print(len(rows), 'places')
