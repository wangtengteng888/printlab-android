"""Build the compatibility table from cited vendor identifiers and local mode facts."""

import argparse
import csv
from collections import defaultdict
from pathlib import Path


def read_csv(path):
    with path.open(encoding='utf-8', newline='') as f:
        return list(csv.DictReader(f))


def java_groups(out, grouping):
    for (table, profile), labels in sorted(grouping.items()):
        args = ', '.join(str(value).lower() if isinstance(value, bool) else str(value) for value in profile)
        out.append(f'        add({table}, new EscprModelProfile({args}),')
        sorted_labels = sorted(labels)
        lines, line = [], ''
        for name in (n + '|' for n in sorted_labels[:-1]):
            if line and len(line) + len(name) > 87:
                lines.append(line)
                line = ''
            line += name
        name = sorted_labels[-1]
        if line and len(line) + len(name) > 87:
            lines.append(line)
            line = ''
        lines.append(line + name)
        out.extend(f'                "{label}"' + (' +' if i + 1 < len(lines) else ');')
                   for i, label in enumerate(lines))


def profile_for(row):
    if row['kind'] == 'photo':
        return ('EscprPhotoPaper.' + row['photo_paper'], int(row['media_code']), int(row['tray']))
    return (row['a4'] == 'true', row['letter'] == 'true', int(row['dpi']),
            row['mono'] == 'true', int(row['tray']))


def render(vendor_names, validated_facts):
    modes = {row['ppd_sha256']: row for row in validated_facts}
    if len(modes) != len(validated_facts) or len({v['printlab_model'] for v in vendor_names}) != len(vendor_names):
        raise ValueError('Duplicate mode digest or model identifier')
    rgb, legacy, photos = defaultdict(list), defaultdict(list), defaultdict(list)
    used_modes = set()
    for item in vendor_names:
        key = item['ppd_sha256']
        mode = modes[key]
        used_modes.add(key)
        group = photos if mode['kind'] == 'photo' else (legacy if mode['command'] == 'ESCPL2' else rgb)
        table = 'ESCPL2_MODELS' if group is legacy else 'MODELS'
        group[table, profile_for(mode)].append(item['printlab_model'])
    if used_modes != set(modes):
        raise ValueError('Unused independently validated mode')
    out = ['''package org.localprint.mobile;

import java.util.HashMap;
import java.util.Map;

/** Model IDs and media settings generated from vendor identifiers and validated modes. */
final class EscprModels {
    private static final Map<String, EscprModelProfile> MODELS = new HashMap<>();
    private static final Map<String, EscprModelProfile> ESCPL2_MODELS = new HashMap<>();

    static {''']
    java_groups(out, rgb)
    java_groups(out, legacy)
    java_groups(out, photos)
    out.append(r'''    }

    private static void add(Map<String, EscprModelProfile> table, EscprModelProfile profile, String names) {
        for (String name : names.split("\\|")) table.put(name.trim(), profile);
    }

    static EscprModelProfile find(String name) {
        EscprModelProfile profile = MODELS.get(name);
        return profile == null ? ESCPL2_MODELS.get(name) : profile;
    }

    static boolean supportsEscpr2(String name) { return MODELS.containsKey(name); }

    static boolean supportsEscpl2(String name) { return ESCPL2_MODELS.containsKey(name); }
}
''')
    return '\n'.join(out)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('vendor_source_map', type=Path)
    parser.add_argument('validated_mode_facts', type=Path)
    parser.add_argument('output_java', type=Path)
    options = parser.parse_args()
    content = render(read_csv(options.vendor_source_map), read_csv(options.validated_mode_facts))
    options.output_java.write_text(content, encoding='utf-8', newline='\n')
