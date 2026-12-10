from collections import defaultdict
import argparse
import csv
import hashlib
import re
import tarfile
from pathlib import Path


def normalize(s):
    return ' '.join(s.upper().strip('( )').split())


def unadorn(s):
    return re.sub(r' SERIES$', '', re.sub(r'^EPSON ', '', s))


def vendor_fields(text):
    for line in text.splitlines():
        match = re.match(r'^\*(ModelName|ShortNickName|1284DeviceID|Product):\s*"([^"]+)', line, re.I)
        if not match:
            continue
        field, val = match.groups()
        if field.lower() == '1284deviceid':
            found = re.search(r'\bMDL:([^;]+)', val, re.I)
            if not found:
                continue
            field, val = '1284DeviceID.MDL', found.group(1)
        yield field, normalize(val)


parser = argparse.ArgumentParser()
parser.add_argument('catalog', type=Path)
parser.add_argument('vendor_archives', type=Path)
parser.add_argument('output', type=Path)
args = parser.parse_args()
text = args.catalog.read_text(encoding='utf-8')
text = text[text.index('    static {'):text.index('    private static void add(')]
names = set(n for group in re.findall(r'"([A-Z0-9. /|_-]+)"', text) for n in group.split('|') if n)
by_value, by_alias = defaultdict(set), defaultdict(set)
for archive in sorted(args.vendor_archives.glob('epson-inkjet-printer-escpr_*.orig.tar.gz')):
    version = re.search(r'_(\d+\.\d+\.\d+)\.orig\.tar\.gz$', archive.name).group(1)
    with tarfile.open(archive) as tar:
        for member in tar:
            if not member.isfile() or not member.name.endswith('.ppd'):
                continue
            data = tar.extractfile(member).read()
            digest = hashlib.sha256(data).hexdigest()
            for field, value in vendor_fields(data.decode('latin-1')):
                item = (version, Path(member.name).name, digest, field, value)
                by_value[value].add(item)
                by_alias[unadorn(value)].add(item)
priority = {'1284DeviceID.MDL': 0, 'ModelName': 1, 'ShortNickName': 2, 'Product': 3}
rows = []
for name in sorted(names):
    hits = by_value[name] or by_alias[unadorn(name)]
    if not hits:
        raise ValueError(f'No Epson archive source for {name}')
    def ranking(h):
        version, basename, digest, field, val = h
        return (priority.get(field, 4), val != name, tuple(-int(v) for v in version.split('.')), basename, val)
    version, basename, digest, field, value = min(hits, key=ranking)
    rule = 'exact-normalized' if name == value else f'{value} -> {name}'
    rows.append((name, version, basename, digest, field, rule))
with args.output.open('w', newline='', encoding='utf-8') as out:
    writer = csv.writer(out, lineterminator='\n')
    writer.writerow(('printlab_model','archive_version','ppd_basename','ppd_sha256','identity_field','normalization_or_alias'))
    writer.writerows(rows)
print(f'{len(rows)} labels, {sum(row[-1] == "exact-normalized" for row in rows)} exact vendor fields')
for row in rows:
    if row[-1] != 'exact-normalized':
        print(*row, sep=' | ')
